//! Tests for review share links: making, reading and stopping a link through
//! `/api/reviews/{uuid}/share`, and the public page a signed-out visitor opens:
//! what it shows and never shows, its cover and image routes, the one answer
//! every dead link gets, the public-URL switch and the per-IP budget.

use axum::http::{HeaderMap, StatusCode};
use axum::Router;
use omnibus_db::journal_images::journal_images_dir;
use omnibus_db::test_support::EnvVarGuard;
use omnibus_shared::{ReviewPatch, ReviewShare};
use tower::ServiceExt;

use crate::backend::test_support::*;
use crate::rate_limit::RateLimits;

use super::*;

const PUBLIC: &str = "https://books.example.com";
const IMAGE: &str = "6f1c2b9a-3d4e-4f5a-8b6c-7d8e9f0a1b2c.png";

/// One server with a book, a reader and the public URL `public`.
struct World {
    app: Router,
    pages: Router,
    pool: sqlx::SqlitePool,
    uuid: String,
    user: i64,
    token: String,
    // Pins the env fallback, so a developer's `.env` can't turn links on or off.
    _env: EnvVarGuard,
}

async fn world(public: Option<&str>) -> World {
    let env = EnvVarGuard::set("OMNIBUS_PUBLIC_URL", None);
    let (app, state, pool) = fixture().await;
    let pages = share_router(state.with_rate_limits(RateLimits::Disabled));
    db::set_public_url(&pool, public).await.unwrap();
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

fn review(stars: f32, body: &str) -> ReviewPatch {
    ReviewPatch {
        stars: Some(Some(stars)),
        body_md: Some(Some(body.to_string())),
        notes_md: Some(Some("Lend to Sam once he finishes.".into())),
        ..Default::default()
    }
}

#[tokio::test]
async fn get_review_share_requires_auth() {
    let w = world(Some(PUBLIC)).await;
    let res = w
        .app
        .clone()
        .oneshot(request(
            "GET",
            &format!("/api/reviews/{}/share", w.uuid),
            None,
            None,
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn get_review_share_is_available_with_no_link_until_shared() {
    let w = world(Some(PUBLIC)).await;
    w.write(review(4.0, "Good.")).await;

    let res = w.call("GET").await;

    assert_eq!(res.status(), StatusCode::OK);
    let share: ReviewShare = body_json(res).await;
    assert_eq!(
        share,
        ReviewShare {
            available: true,
            url: None
        }
    );
}

#[tokio::test]
async fn get_review_share_returns_the_link_once_shared() {
    let w = world(Some(PUBLIC)).await;
    w.write(review(4.0, "Good.")).await;
    let path = w.share().await;

    let share: ReviewShare = body_json(w.call("GET").await).await;

    assert_eq!(share.url, Some(format!("{PUBLIC}{path}")));
    assert!(path.starts_with("/share/reviews/"), "got: {path}");
}

#[tokio::test]
async fn get_review_share_says_links_are_unavailable_without_a_public_url() {
    let w = world(None).await;
    w.write(review(4.0, "Good.")).await;

    let share: ReviewShare = body_json(w.call("GET").await).await;

    assert_eq!(
        share,
        ReviewShare {
            available: false,
            url: None
        }
    );
}

#[tokio::test]
async fn post_review_share_returns_the_same_link_every_time() {
    let w = world(Some(PUBLIC)).await;
    w.write(review(4.0, "Good.")).await;

    assert_eq!(w.share().await, w.share().await);
}

#[tokio::test]
async fn post_review_share_refuses_with_409_without_a_public_url() {
    let w = world(None).await;
    w.write(review(4.0, "Good.")).await;

    let res = w.call("POST").await;

    assert_eq!(res.status(), StatusCode::CONFLICT);
    assert!(body_text(res).await.contains("no public URL"));
}

#[tokio::test]
async fn post_review_share_refuses_with_409_for_a_review_of_only_notes() {
    let w = world(Some(PUBLIC)).await;
    w.write(ReviewPatch {
        notes_md: Some(Some("Mine.".into())),
        ..Default::default()
    })
    .await;

    let res = w.call("POST").await;

    assert_eq!(res.status(), StatusCode::CONFLICT);
    assert_eq!(
        body_text(res).await,
        "your review has no stars or text to share"
    );
}

#[tokio::test]
async fn post_review_share_answers_404_for_an_unknown_book() {
    let w = world(Some(PUBLIC)).await;
    let res = w
        .app
        .clone()
        .oneshot(request(
            "POST",
            "/api/reviews/no-such-book/share",
            Some(&w.token),
            None,
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn post_review_share_answers_500_when_the_db_fails() {
    let w = world(Some(PUBLIC)).await;
    w.write(review(4.0, "Good.")).await;
    // Fails the write while the reads before it still answer.
    sqlx::query("DROP TABLE review_shares")
        .execute(&w.pool)
        .await
        .unwrap();

    assert_eq!(
        w.call("POST").await.status(),
        StatusCode::INTERNAL_SERVER_ERROR
    );
}

#[tokio::test]
async fn delete_review_share_ends_the_link() {
    let w = world(Some(PUBLIC)).await;
    w.write(review(4.0, "Good.")).await;
    let path = w.share().await;

    assert_eq!(w.call("DELETE").await.status(), StatusCode::NO_CONTENT);

    let (status, _, _) = w.open(&path).await;
    assert_eq!(status, StatusCode::NOT_FOUND);
    let share: ReviewShare = body_json(w.call("GET").await).await;
    assert_eq!(share.url, None);
    // Stopping twice is fine.
    assert_eq!(w.call("DELETE").await.status(), StatusCode::NO_CONTENT);
}

#[tokio::test]
async fn share_page_shows_the_review_to_a_signed_out_visitor_without_its_notes() {
    let w = world(Some(PUBLIC)).await;
    sqlx::query("UPDATE users SET display_name = 'Alice Liddell' WHERE id = ?")
        .bind(w.user)
        .execute(&w.pool)
        .await
        .unwrap();
    w.write(review(4.5, "The **House** is *immeasurable*."))
        .await;
    let path = w.share().await;

    let (status, headers, html) = w.open(&path).await;

    assert_eq!(status, StatusCode::OK);
    assert_eq!(headers[header::CONTENT_TYPE], "text/html; charset=utf-8");
    assert_eq!(headers[header::CACHE_CONTROL], "no-store");
    assert_eq!(headers["x-robots-tag"], "noindex, nofollow");
    assert!(html.contains("<h1>Piranesi</h1>"), "{html}");
    assert!(html.contains("<strong>Alice Liddell</strong>"), "{html}");
    assert!(html.contains("aria-label=\"Rated 4.5 out of 5\""), "{html}");
    assert!(html.contains("The <strong>House</strong> is <em>immeasurable</em>."));
    assert!(!html.contains("Lend to Sam"), "notes leaked: {html}");
    // The link preview: who, what, the stars and the opening words.
    assert!(html
        .contains("<meta property=\"og:title\" content=\"Alice Liddell’s review of Piranesi\">"));
    assert!(html.contains(
        "<meta property=\"og:description\" content=\"★★★★½ · The House is immeasurable.\">"
    ));
    assert!(html.contains(&format!(
        "<meta property=\"og:url\" content=\"{PUBLIC}{path}\">"
    )));
}

#[tokio::test]
async fn share_page_escapes_what_readers_typed_outside_the_review() {
    let w = world(Some(PUBLIC)).await;
    sqlx::query("UPDATE users SET display_name = '<b>Mallory</b>' WHERE id = ?")
        .bind(w.user)
        .execute(&w.pool)
        .await
        .unwrap();
    w.write(review(3.0, "<script>alert(1)</script> Fine."))
        .await;
    let path = w.share().await;

    let (_, _, html) = w.open(&path).await;

    assert!(html.contains("&lt;b&gt;Mallory&lt;/b&gt;"), "{html}");
    assert!(!html.contains("<b>Mallory"), "{html}");
    assert!(!html.contains("alert(1)"), "{html}");
}

#[tokio::test]
async fn share_page_hides_a_spoiler_review_and_keeps_it_out_of_the_preview() {
    let w = world(Some(PUBLIC)).await;
    let mut patch = review(3.0, "The captain was the signal all along.");
    patch.spoiler = Some(true);
    w.write(patch).await;
    let path = w.share().await;

    let (_, _, html) = w.open(&path).await;

    assert!(html.contains("<details class=\"veil\">"), "{html}");
    assert!(html.contains("This review gives away the story."));
    assert!(
        html.contains("content=\"★★★ · Contains spoilers.\""),
        "{html}"
    );
    let head = &html[..html.find("</head>").unwrap()];
    assert!(!head.contains("signal"), "spoiler in the preview: {head}");
}

#[tokio::test]
async fn share_page_veils_an_inline_spoiler_in_the_preview() {
    let w = world(Some(PUBLIC)).await;
    w.write(review(4.0, "The captain ||was the signal|| all along."))
        .await;
    let path = w.share().await;

    let (_, _, html) = w.open(&path).await;

    assert!(html.contains("content=\"★★★★ · The captain [spoiler] all along.\""));
    assert!(html.contains("class=\"spoiler\""), "{html}");
}

#[tokio::test]
async fn share_page_gives_every_dead_link_the_same_404() {
    let w = world(Some(PUBLIC)).await;
    w.write(review(4.0, "Good.")).await;
    let path = w.share().await;
    let (_, _, never) = w.open("/share/reviews/never-minted").await;

    db::reviews::delete_review(&w.pool, w.user, &w.uuid)
        .await
        .unwrap();

    let (status, headers, deleted) = w.open(&path).await;
    assert_eq!(status, StatusCode::NOT_FOUND);
    assert_eq!(headers["x-robots-tag"], "noindex, nofollow");
    assert_eq!(deleted, never);
    assert!(deleted.contains("Nothing to read here"));
}

#[tokio::test]
async fn share_page_stops_opening_while_the_public_url_is_unset() {
    let w = world(Some(PUBLIC)).await;
    w.write(review(4.0, "Good.")).await;
    let path = w.share().await;

    db::set_public_url(&w.pool, None).await.unwrap();
    let (off, _, _) = w.open(&path).await;
    db::set_public_url(&w.pool, Some(PUBLIC)).await.unwrap();
    let (on, _, _) = w.open(&path).await;

    assert_eq!(off, StatusCode::NOT_FOUND);
    assert_eq!(on, StatusCode::OK);
}

#[tokio::test]
async fn share_cover_serves_the_books_cover_and_the_page_links_it() {
    let w = world(Some(PUBLIC)).await;
    let _covers = CoversDirGuard::new("share_cover");
    seed_override_cover(&w.pool, &w.uuid, w.user).await;
    w.write(review(4.0, "Good.")).await;
    let path = w.share().await;

    let res = w
        .pages
        .clone()
        .oneshot(get_anon(&format!("{path}/cover")))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    assert_eq!(res.headers()[header::CONTENT_TYPE], "image/png");

    let (_, _, html) = w.open(&path).await;
    let token = path.rsplit('/').next().unwrap();
    assert!(html.contains(&format!("<img class=\"cover\" src=\"{token}/cover\"")));
    assert!(html.contains(&format!(
        "<meta property=\"og:image\" content=\"{PUBLIC}{path}/cover\">"
    )));
}

#[tokio::test]
async fn share_cover_answers_404_for_a_token_that_opens_nothing() {
    let w = world(Some(PUBLIC)).await;
    let (status, _, _) = w.open("/share/reviews/never-minted/cover").await;
    assert_eq!(status, StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn share_image_serves_only_the_images_the_review_shows() {
    let w = world(Some(PUBLIC)).await;
    let _data = DataDirGuard::new("share_images");
    let other = "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.png";
    std::fs::create_dir_all(journal_images_dir()).unwrap();
    for name in [IMAGE, other] {
        std::fs::write(journal_images_dir().join(name), TINY_PNG).unwrap();
    }
    let mut patch = review(4.0, &format!("Look: ![map](/api/journals/images/{IMAGE})"));
    // An image only the notes show stays private too.
    patch.notes_md = Some(Some(format!("![x](/api/journals/images/{other})")));
    w.write(patch).await;
    let path = w.share().await;
    let token = path.rsplit('/').next().unwrap();

    let image = |name: &str| {
        w.pages
            .clone()
            .oneshot(get_anon(&format!("{path}/images/{name}")))
    };
    let shown = image(IMAGE).await.unwrap().status();
    let unshown = image(other).await.unwrap().status();
    let (_, _, html) = w.open(&path).await;

    assert_eq!(shown, StatusCode::OK);
    assert_eq!(unshown, StatusCode::NOT_FOUND);
    assert!(
        html.contains(&format!("src=\"{token}/images/{IMAGE}\"")),
        "{html}"
    );
    assert!(!html.contains("/api/journals/images/"), "{html}");
}

#[tokio::test]
async fn share_router_holds_each_visitor_to_a_budget() {
    let _env = EnvVarGuard::set("OMNIBUS_PUBLIC_URL", None);
    let (_, state, _) = fixture().await;
    let pages = share_router(state);

    for _ in 0..SHARE_RATE_LIMIT_MAX {
        let res = pages
            .clone()
            .oneshot(get_anon("/share/reviews/x"))
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::NOT_FOUND);
    }
    let res = pages.oneshot(get_anon("/share/reviews/x")).await.unwrap();
    assert_eq!(res.status(), StatusCode::TOO_MANY_REQUESTS);
}

#[test]
fn excerpt_cuts_at_a_word_and_marks_the_cut() {
    assert_eq!(page::excerpt("short", 10), "short");
    assert_eq!(
        page::excerpt("The House is immeasurable, its kindness infinite", 30),
        "The House is immeasurable…"
    );
}

#[test]
fn star_glyphs_spell_halves_with_a_half_sign() {
    assert_eq!(page::star_glyphs(9), "★★★★½");
    assert_eq!(page::star_glyphs(1), "½");
    assert_eq!(page::star_glyphs(10), "★★★★★");
}
