//! Review share links: `/api/reviews/{uuid}/share` makes, reads and stops the
//! reader's public link to their own review, and `/share/reviews/{token}` is the
//! page the link opens, outside the `/api/*` auth gate, with the book's cover and
//! the review's own images served beside it under the same token.
//!
//! Links resolve only while an admin has set the server's public URL. It is the
//! address every link is built on (the one the browser used may be a LAN address
//! the recipient can't reach), and setting it is what says the server is meant to
//! be reached from outside, so clearing it turns every link off at once. A token
//! that opens nothing answers exactly like one never minted, and the public routes
//! carry their own per-IP budget, the only limit an anonymous reader meets.

use std::{sync::Arc, time::Duration};

use axum::{
    extract::{Path, State},
    http::{header, HeaderMap, StatusCode},
    response::{IntoResponse, Response},
    routing::get,
    Json, Router,
};
use omnibus_db::{
    self as db,
    journals::markdown::{plain_text, IMAGE_URL_PREFIX},
    reviews::shares::{self, ShareError, SharedReview},
};
use omnibus_shared::ReviewShare;

use crate::auth::AuthUser;
use crate::rate_limit::{rate_limit_by_ip, RateLimiter};

use super::{covers, internal, journals, AppState};

mod page;
#[cfg(test)]
mod tests;

/// Window of the public pages' per-IP budget.
pub const SHARE_RATE_LIMIT_WINDOW: Duration = Duration::from_secs(60);
/// Requests per [`SHARE_RATE_LIMIT_WINDOW`] per IP: one view is the page, its cover and
/// the review's images, so this is a few dozen views a minute.
pub const SHARE_RATE_LIMIT_MAX: u32 = 120;

/// Where the public pages live, under the server's public URL.
const SHARE_PATH: &str = "/share/reviews";

/// Get your review's share link
///
/// Whether this server hands out links to reviews, and the link to your review of the
/// book if you made one. A server hands links out once an admin sets its public URL.
#[utoipa::path(
    get,
    path = "/api/reviews/{uuid}/share",
    tag = "Reviews",
    params(("uuid" = String, Path, description = "The book's uuid.")),
    responses(
        (status = 200, description = "Whether links are available, and your review's link if it has one.", body = ReviewShare),
    ),
)]
pub(super) async fn get_review_share(
    user: AuthUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
) -> Response {
    let base = match public_url(&state).await {
        Ok(Some(base)) => base,
        Ok(None) => return Json(unavailable()).into_response(),
        Err(response) => return response,
    };
    match shares::get_share_token(&state.pool, user.id, &uuid).await {
        Ok(token) => Json(ReviewShare {
            available: true,
            url: token.map(|t| link(&base, &t)),
        })
        .into_response(),
        Err(e) => internal("get_share_token", e),
    }
}

/// Share your review
///
/// Makes a link anyone can open, without an account, to read your review's stars and
/// text, with your name and the book's title, authors and cover. Your private notes are
/// never shown. A review keeps one link, so sharing it again returns the same one. The
/// link stops working when you stop sharing, delete the review, or leave it holding only
/// private notes, and while the server has no public URL.
#[utoipa::path(
    post,
    path = "/api/reviews/{uuid}/share",
    tag = "Reviews",
    params(("uuid" = String, Path, description = "The book's uuid.")),
    responses(
        (status = 200, description = "Your review's link.", body = ReviewShare),
        (status = 404, description = "No book has that uuid."),
        (status = 409, description = "The server has no public URL for links to use, or your review of the book has no stars or text to share."),
    ),
)]
pub(super) async fn post_review_share(
    user: AuthUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
) -> Response {
    let base = match public_url(&state).await {
        Ok(Some(base)) => base,
        Ok(None) => return (
            StatusCode::CONFLICT,
            "this server has no public URL; an admin sets one in Administration › Notifications",
        )
            .into_response(),
        Err(response) => return response,
    };
    let fresh = match shares::new_token() {
        Ok(token) => token,
        Err(e) => return internal("new share token", e),
    };
    match shares::share_review(&state.pool, user.id, &uuid, &fresh).await {
        Ok(token) => Json(ReviewShare {
            available: true,
            url: Some(link(&base, &token)),
        })
        .into_response(),
        Err(ShareError::BookNotFound) => (StatusCode::NOT_FOUND, "book not found").into_response(),
        Err(e @ ShareError::NothingToShare) => {
            (StatusCode::CONFLICT, e.to_string()).into_response()
        }
        Err(ShareError::Sqlx(e)) => internal("share_review", e),
    }
}

/// Stop sharing your review
///
/// Your review's link stops working for good; sharing again makes a new one. Succeeds
/// whether or not the review was shared.
#[utoipa::path(
    delete,
    path = "/api/reviews/{uuid}/share",
    tag = "Reviews",
    params(("uuid" = String, Path, description = "The book's uuid.")),
    responses((status = 204, description = "Your review has no link.")),
)]
pub(super) async fn delete_review_share(
    user: AuthUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
) -> Response {
    match shares::unshare_review(&state.pool, user.id, &uuid).await {
        Ok(()) => StatusCode::NO_CONTENT.into_response(),
        Err(e) => internal("unshare_review", e),
    }
}

/// The public review pages: the page a link opens, its book's cover and the review's
/// images, under their own per-IP budget.
pub fn share_router(state: AppState) -> Router {
    let limiter = RateLimiter::with_policy(SHARE_RATE_LIMIT_WINDOW, SHARE_RATE_LIMIT_MAX)
        .with_limits(state.rate_limits());
    Router::new()
        .route("/share/reviews/{token}", get(review_page))
        .route("/share/reviews/{token}/cover", get(review_cover))
        .route("/share/reviews/{token}/images/{name}", get(review_image))
        .layer(axum::middleware::from_fn_with_state(
            Arc::new(limiter),
            rate_limit_by_ip,
        ))
        .with_state(state)
}

/// `GET /share/reviews/{token}`: the review, or the one page every dead link gets.
async fn review_page(State(state): State<AppState>, Path(token): Path<String>) -> Response {
    let (base, review) = match shared(&state, &token).await {
        Ok(Some(found)) => found,
        Ok(None) => return html(StatusCode::NOT_FOUND, page::gone_page()),
        Err(response) => return response,
    };
    let book = match db::get_book_by_uuid(&state.pool, &review.book_uuid).await {
        Ok(Some(book)) => book,
        Ok(None) => return html(StatusCode::NOT_FOUND, page::gone_page()),
        Err(e) => return internal("get_book_by_uuid", e),
    };
    let authors = book
        .creators
        .iter()
        .map(|c| c.name.as_str())
        .collect::<Vec<_>>()
        .join(", ");
    let body_html = review.body_html.as_deref().map(|h| images_under(h, &token));
    let plain = review.body_md.as_deref().map(plain_text);
    let page_url = link(&base, &token);
    let view = page::PageView {
        reviewer: &review.reviewer,
        title: book
            .title
            .as_deref()
            .filter(|t| !t.trim().is_empty())
            .unwrap_or("Untitled"),
        authors: &authors,
        half_stars: review.half_stars,
        body_html: body_html.as_deref(),
        plain_text: plain.as_deref(),
        spoiler: review.spoiler,
        updated_at: review.updated_at,
        page_url: &page_url,
        has_cover: book.cover_url.is_some(),
    };
    html(StatusCode::OK, page::review_page(&view))
}

/// `GET /share/reviews/{token}/cover`: the shared review's book cover.
async fn review_cover(
    State(state): State<AppState>,
    Path(token): Path<String>,
    headers: HeaderMap,
) -> Response {
    match shared(&state, &token).await {
        Ok(Some((_, review))) => covers::cover_response(&state, &review.book_uuid, &headers).await,
        Ok(None) => StatusCode::NOT_FOUND.into_response(),
        Err(response) => response,
    }
}

/// `GET /share/reviews/{token}/images/{name}`: an image the shared review's text shows.
/// Any other name is a 404, so a token opens no image the review doesn't.
async fn review_image(
    State(state): State<AppState>,
    Path((token, name)): Path<(String, String)>,
) -> Response {
    match shared(&state, &token).await {
        Ok(Some((_, review)))
            if review.body_md.as_deref().is_some_and(|md| {
                db::journal_images::referenced_image_names(md).contains(&name)
            }) =>
        {
            journals::journal_image_response(name).await
        }
        Ok(_) => StatusCode::NOT_FOUND.into_response(),
        Err(response) => response,
    }
}

/// The public URL and the review `token` names, or `None` while sharing is off or the
/// token opens nothing.
async fn shared(state: &AppState, token: &str) -> Result<Option<(String, SharedReview)>, Response> {
    let Some(base) = public_url(state).await? else {
        return Ok(None);
    };
    match shares::load_shared_review(&state.pool, token).await {
        Ok(review) => Ok(review.map(|r| (base, r))),
        Err(e) => Err(internal("load_shared_review", e)),
    }
}

/// The server's public URL, `None` while an admin hasn't set one.
async fn public_url(state: &AppState) -> Result<Option<String>, Response> {
    db::effective_public_url(&state.pool)
        .await
        .map_err(|e| internal("effective_public_url", e))
}

fn unavailable() -> ReviewShare {
    ReviewShare {
        available: false,
        url: None,
    }
}

/// The link to a shared review, on the server's public URL.
fn link(public_url: &str, token: &str) -> String {
    format!("{public_url}{SHARE_PATH}/{token}")
}

/// Point the review's embedded images at this token's image route, relative to the
/// page, since the `/api` route they name needs a session the viewer doesn't have.
fn images_under(html: &str, token: &str) -> String {
    html.replace(
        &format!("\"{IMAGE_URL_PREFIX}"),
        &format!("\"{}/images/", page::escape(token)),
    )
}

/// A page response: never stored, since the next view must see an edit or a stop, and
/// never indexed.
fn html(status: StatusCode, body: String) -> Response {
    (
        status,
        [
            (header::CONTENT_TYPE, "text/html; charset=utf-8"),
            (header::CACHE_CONTROL, "no-store"),
            (
                header::HeaderName::from_static("x-robots-tag"),
                "noindex, nofollow",
            ),
        ],
        body,
    )
        .into_response()
}
