//! Tests for review share links, by topic: `links` (making, reading and stopping a
//! link, and the two things a link needs), `visitor` (what a visitor with no account
//! sees and never sees, and the routes beside it), `dress` (how the page dresses a
//! review) and `admin` (the switch, the list of shared reviews and the stop). The
//! one-server fixture they share lives here.

use axum::http::{HeaderMap, StatusCode};
use axum::Router;
use omnibus_db::journal_images::journal_images_dir;
use omnibus_db::test_support::EnvVarGuard;
use omnibus_shared::{
    ReviewLinksStatus, ReviewPatch, ReviewShare, ReviewShareBlock, SharedReviewListing,
};
use tower::ServiceExt;

use crate::backend::test_support::*;
use crate::rate_limit::RateLimits;

use super::*;

pub(super) const PUBLIC: &str = "https://books.example.com";
pub(super) const IMAGE: &str = "6f1c2b9a-3d4e-4f5a-8b6c-7d8e9f0a1b2c.png";

/// One server with review links on, a book, a reader and the public URL `public`.
pub(super) struct World {
    app: Router,
    pages: Router,
    pool: sqlx::SqlitePool,
    uuid: String,
    user: i64,
    token: String,
    // Pins the env fallback, so a developer's `.env` can't turn links on or off.
    _env: EnvVarGuard,
}

pub(super) async fn world(public: Option<&str>) -> World {
    let env = EnvVarGuard::set("OMNIBUS_PUBLIC_URL", None);
    let (app, state, pool) = fixture().await;
    let pages = share_router(state.with_rate_limits(RateLimits::Disabled));
    db::set_public_url(&pool, public).await.unwrap();
    db::set_review_links_enabled(&pool, true).await.unwrap();
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Piranesi").await;
    let (user, token) = reader(&pool, "alice").await;
    World {
        app,
        pages,
        pool,
        uuid,
        user,
        token,
        _env: env,
    }
}

impl World {
    async fn write(&self, patch: ReviewPatch) {
        db::reviews::update_review(&self.pool, self.user, &self.uuid, &patch)
            .await
            .unwrap();
    }

    async fn call(&self, method: &str) -> axum::response::Response {
        self.app
            .clone()
            .oneshot(request(
                method,
                &format!("/api/reviews/{}/share", self.uuid),
                Some(&self.token),
                None,
            ))
            .await
            .unwrap()
    }

    /// Share the review through the API and return the link's path on the server.
    async fn share(&self) -> String {
        let res = self.call("POST").await;
        assert_eq!(res.status(), StatusCode::OK);
        let share: ReviewShare = body_json(res).await;
        assert!(share.available);
        let url = share.url.expect("a link");
        url.strip_prefix(PUBLIC)
            .expect("the link is on the public URL")
            .to_string()
    }

    async fn open(&self, path: &str) -> (StatusCode, HeaderMap, String) {
        let res = self.pages.clone().oneshot(get_anon(path)).await.unwrap();
        let (status, headers) = (res.status(), res.headers().clone());
        (status, headers, body_text(res).await)
    }
}

pub(super) fn review(stars: f32, body: &str) -> ReviewPatch {
    ReviewPatch {
        stars: Some(Some(stars)),
        body_md: Some(Some(body.to_string())),
        notes_md: Some(Some("Lend to Sam once he finishes.".into())),
        ..Default::default()
    }
}

mod admin;
mod dress;
mod links;
mod visitor;
