//! Review share links: `/api/reviews/{uuid}/share` makes, reads and stops the
//! reader's public link to their own review, and `/share/reviews/{token}` is the
//! page the link opens, outside the `/api/*` auth gate, with the book's cover and
//! the review's own images served beside it under the same token. The admin's
//! half is here too: the switch that allows links, and the list of every shared
//! review with a stop for each.
//!
//! Links resolve only while an admin has turned them on **and** the server has a
//! public URL. The switch is the decision that reviews may be read from outside;
//! the URL is only the address links are built on (the one the browser used may
//! be a LAN address the recipient can't reach). Either one missing turns every
//! link off at once without forgetting it. A token that opens nothing answers
//! exactly like one never minted, and the public routes carry their own per-IP
//! budget, the only limit an anonymous reader meets.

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
use omnibus_shared::{ReviewLinksStatus, ReviewShare, ReviewShareBlock, SharedReviewListing};

use crate::auth::{AdminUser, AuthUser};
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
/// book if you made one. A server hands links out once an admin has turned review links
/// on and set its public URL; `blocked_by` says which of the two is missing.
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
    let base = match sharing(&state).await {
        Ok(Ok(base)) => base,
        Ok(Err(block)) => return Json(blocked(block)).into_response(),
        Err(response) => return response,
    };
    match shares::get_share_token(&state.pool, user.id, &uuid).await {
        Ok(token) => Json(open(token.map(|t| link(&base, &t)))).into_response(),
        Err(e) => internal("get_share_token", e),
    }
}

/// Share your review
///
/// Makes a link anyone can open, without an account, to read your review's stars and
/// text, with your name and the book's title, authors and cover. Your private notes are
/// never shown. A review keeps one link, so sharing it again returns the same one. The
/// link stops working when you or an admin stop sharing it, when you delete the review or
/// leave it holding only private notes, and while review links are off or the server has
/// no public URL.
#[utoipa::path(
    post,
    path = "/api/reviews/{uuid}/share",
    tag = "Reviews",
    params(("uuid" = String, Path, description = "The book's uuid.")),
    responses(
        (status = 200, description = "Your review's link.", body = ReviewShare),
        (status = 404, description = "No book has that uuid."),
        (status = 409, description = "Review links are off, the server has no public URL for links to use, or your review of the book has no stars or text to share."),
    ),
)]
pub(super) async fn post_review_share(
    user: AuthUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
) -> Response {
    let base = match sharing(&state).await {
        Ok(Ok(base)) => base,
        Ok(Err(block)) => return (StatusCode::CONFLICT, refusal(block)).into_response(),
        Err(response) => return response,
    };
    let fresh = match shares::new_token() {
        Ok(token) => token,
        Err(e) => return internal("new share token", e),
    };
    match shares::share_review(&state.pool, user.id, &uuid, &fresh).await {
        Ok(token) => Json(open(Some(link(&base, &token)))).into_response(),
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

/// Check whether review links are on
///
/// Whether readers may share a review by public link. Needs an admin account.
#[utoipa::path(
    get,
    path = "/api/settings/review-links",
    tag = "Admin",
    responses(
        (status = 200, description = "Whether review links are on.", body = ReviewLinksStatus),
        (status = 403, description = "You aren't an admin."),
    ),
)]
pub(super) async fn get_review_links(_admin: AdminUser, State(state): State<AppState>) -> Response {
    match db::review_links_enabled(&state.pool).await {
        Ok(enabled) => Json(ReviewLinksStatus { enabled }).into_response(),
        Err(error) => internal("read review links enabled", error),
    }
}

/// Turn review links on or off
///
/// Chooses whether readers may share a review by public link. Off is the default. Turning
/// links off stops every link from opening at once and keeps each one, so turning them
/// back on restores the links nobody stopped. Links also need the server's public URL,
/// which `POST /api/settings/public-url` sets. Needs an admin account.
#[utoipa::path(
    post,
    path = "/api/settings/review-links",
    tag = "Admin",
    request_body = ReviewLinksStatus,
    responses(
        (status = 204, description = "The setting is saved."),
        (status = 403, description = "You aren't an admin."),
    ),
)]
pub(super) async fn post_review_links(
    _admin: AdminUser,
    State(state): State<AppState>,
    Json(status): Json<ReviewLinksStatus>,
) -> Response {
    match db::set_review_links_enabled(&state.pool, status.enabled).await {
        Ok(()) => StatusCode::NO_CONTENT.into_response(),
        Err(error) => internal("set review links enabled", error),
    }
}

/// List shared reviews
///
/// Every review a reader has shared by link, newest link first: who wrote it, the book,
/// when the link was made and the link itself. A review whose link would open nothing,
/// because its book is gone, isn't listed. Needs an admin account.
#[utoipa::path(
    get,
    path = "/api/admin/review-shares",
    tag = "Admin",
    responses(
        (status = 200, description = "The shared reviews, newest link first.", body = Vec<SharedReviewListing>),
        (status = 403, description = "You aren't an admin."),
    ),
)]
pub(super) async fn get_shared_reviews(
    _admin: AdminUser,
    State(state): State<AppState>,
) -> Response {
    // A link is shown only while it would open, so the list never hands out a dead one.
    let base = match sharing(&state).await {
        Ok(base) => base.ok(),
        Err(response) => return response,
    };
    let shares = match shares::list_shares(&state.pool).await {
        Ok(shares) => shares,
        Err(e) => return internal("list_shares", e),
    };
    let mut listings = Vec::with_capacity(shares.len());
    for share in shares {
        // One read per link, for the title with its metadata edits; a household has few.
        let book_title = match db::get_book_by_uuid(&state.pool, &share.book_uuid).await {
            Ok(book) => book.and_then(|b| b.title),
            Err(e) => return internal("get_book_by_uuid", e),
        };
        listings.push(SharedReviewListing {
            review_id: share.review_id,
            user_id: share.user_id,
            username: share.reviewer,
            book_uuid: share.book_uuid,
            book_title,
            shared_at: share.shared_at,
            shared_at_iso: omnibus_shared::to_iso8601(share.shared_at),
            url: base.as_deref().map(|b| link(b, &share.token)),
        });
    }
    Json(listings).into_response()
}

/// Stop sharing a reader's review
///
/// Ends one reader's link for good, whoever made it. Their review stays as it is, and
/// they can share it again, which makes a new link. Needs an admin account.
#[utoipa::path(
    delete,
    path = "/api/admin/review-shares/{review_id}",
    tag = "Admin",
    params(("review_id" = i64, Path, description = "The shared review's `review_id`, from `GET /api/admin/review-shares`.")),
    responses(
        (status = 204, description = "The link no longer opens."),
        (status = 403, description = "You aren't an admin."),
        (status = 404, description = "No shared review has that id."),
    ),
)]
pub(super) async fn delete_shared_review(
    _admin: AdminUser,
    State(state): State<AppState>,
    Path(review_id): Path<i64>,
) -> Response {
    match shares::stop_share(&state.pool, review_id).await {
        Ok(true) => StatusCode::NO_CONTENT.into_response(),
        Ok(false) => (StatusCode::NOT_FOUND, "no shared review has that id").into_response(),
        Err(e) => internal("stop_share", e),
    }
}

/// The public review pages: the page a link opens, its book's cover, the review's
/// images and the stoat that signs it, under their own per-IP budget.
pub fn share_router(state: AppState) -> Router {
    let limiter = RateLimiter::with_policy(SHARE_RATE_LIMIT_WINDOW, SHARE_RATE_LIMIT_MAX)
        .with_limits(state.rate_limits());
    Router::new()
        .route("/share/stoat.svg", get(stoat))
        .route("/share/reviews/{token}", get(review_page))
        .route("/share/reviews/{token}/cover", get(review_cover))
        .route("/share/reviews/{token}/images/{name}", get(review_image))
        .layer(axum::middleware::from_fn_with_state(
            Arc::new(limiter),
            rate_limit_by_ip,
        ))
        .with_state(state)
}

/// Omnibus's mark, the one file the web client's sign-in pages show too.
const STOAT_SVG: &[u8] = include_bytes!(concat!(
    env!("CARGO_MANIFEST_DIR"),
    "/../frontend-js/src/assets/omnibus-stoat.svg"
));

/// `GET /share/stoat.svg`: the stoat that signs the pages off. Not gated: it is the
/// brand mark, the same for every link and for none.
async fn stoat() -> Response {
    (
        [
            (header::CONTENT_TYPE, "image/svg+xml"),
            (header::CACHE_CONTROL, "public, max-age=86400"),
            (header::X_CONTENT_TYPE_OPTIONS, "nosniff"),
        ],
        STOAT_SVG,
    )
        .into_response()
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
        accent: book.accent.as_deref(),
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
    let Ok(base) = sharing(state).await? else {
        return Ok(None);
    };
    match shares::load_shared_review(&state.pool, token).await {
        Ok(review) => Ok(review.map(|r| (base, r))),
        Err(e) => Err(internal("load_shared_review", e)),
    }
}

/// The public URL links are built on, or what stops this server handing links out:
/// the admin's switch first, since without it the address doesn't matter.
async fn sharing(state: &AppState) -> Result<Result<String, ReviewShareBlock>, Response> {
    let enabled = db::review_links_enabled(&state.pool)
        .await
        .map_err(|e| internal("review_links_enabled", e))?;
    if !enabled {
        return Ok(Err(ReviewShareBlock::Disabled));
    }
    let base = db::effective_public_url(&state.pool)
        .await
        .map_err(|e| internal("effective_public_url", e))?;
    Ok(base.ok_or(ReviewShareBlock::NoPublicUrl))
}

fn open(url: Option<String>) -> ReviewShare {
    ReviewShare {
        available: true,
        blocked_by: None,
        url,
    }
}

fn blocked(block: ReviewShareBlock) -> ReviewShare {
    ReviewShare {
        available: false,
        blocked_by: Some(block),
        url: None,
    }
}

/// Why a share was refused, as the reader is told.
fn refusal(block: ReviewShareBlock) -> &'static str {
    match block {
        ReviewShareBlock::Disabled => "review links are turned off on this server",
        ReviewShareBlock::NoPublicUrl => "this server has no public URL for review links to use",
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
