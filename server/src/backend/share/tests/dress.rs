//! How the page dresses a review: the book's colour, the burst, the stoat, how the
//! text is set, and holding still under reduced motion.

use super::*;

impl World {
    /// Share a review of `patch` and return the page a visitor gets.
    async fn page_of(&self, patch: ReviewPatch) -> String {
        self.write(patch).await;
        let path = self.share().await;
        self.open(&path).await.2
    }
}

fn stars_only(stars: f32) -> ReviewPatch {
    ReviewPatch {
        stars: Some(Some(stars)),
        ..Default::default()
    }
}

#[tokio::test]
async fn share_page_takes_the_books_own_colour() {
    let w = world(Some(PUBLIC)).await;
    sqlx::query("UPDATE books SET accent_color = 'oklch(0.550 0.060 82.7)'")
        .execute(&w.pool)
        .await
        .unwrap();

    let html = w.page_of(review(4.0, "Good.")).await;

    assert!(
        html.contains("<html lang=\"en\" style=\"--accent:oklch(0.550 0.060 82.7)\">"),
        "{}",
        &html[..200]
    );
}

#[tokio::test]
async fn share_page_keeps_the_house_colour_for_an_accent_it_cannot_trust() {
    let w = world(Some(PUBLIC)).await;
    sqlx::query("UPDATE books SET accent_color = 'red\" onload=\"alert(1)'")
        .execute(&w.pool)
        .await
        .unwrap();

    let html = w.page_of(review(4.0, "Good.")).await;

    assert!(html.contains("<html lang=\"en\">"), "{}", &html[..200]);
    assert!(!html.contains("alert(1)"));
}

#[test]
fn safe_accent_takes_only_an_oklch_of_numbers() {
    for good in ["oklch(0.550 0.060 82.7)", "oklch(55% 0.06 82)"] {
        assert_eq!(page::safe_accent(good), Some(good));
    }
    for bad in [
        "",
        "red",
        "oklch()",
        "oklch(0.5 0.1 80);color:red",
        "oklch(0.5 0.1 80)\" onload=\"x",
        "oklch(var(--x))",
        "oklch(0.5 0.1 80)</style>",
        "url(https://evil.example/x)",
    ] {
        assert_eq!(page::safe_accent(bad), None, "{bad}");
    }
}

#[tokio::test]
async fn share_page_opens_with_a_burst_from_four_stars_up() {
    let w = world(Some(PUBLIC)).await;

    let four = w.page_of(stars_only(4.0)).await;
    let three_and_a_half = w.page_of(stars_only(3.5)).await;

    assert!(four.contains("<svg class=\"burst\""), "four stars burst");
    // The burst's ribbons are pieces; the one bookmark is the only thing the script swings.
    assert_eq!(four.matches("class=\"bookmark\"").count(), 1);
    assert!(!four.contains("class=\"ribbon"));
    assert!(
        !three_and_a_half.contains("<svg class=\"burst\""),
        "a lukewarm review gets no confetti"
    );
}

#[tokio::test]
async fn share_page_shows_a_rating_alone_as_one() {
    let w = world(Some(PUBLIC)).await;

    let html = w.page_of(stars_only(3.5)).await;

    assert!(html.contains("aria-label=\"Rated 3.5 out of 5\""), "{html}");
    assert!(html.contains("Rated, with no written review."));
    assert!(!html.contains("class=\"endmark\""));
}

#[tokio::test]
async fn share_page_sets_a_few_words_large_and_a_long_review_on_a_drop_cap() {
    let w = world(Some(PUBLIC)).await;
    let long = "Every thread pays off in the end. ".repeat(14);

    let short = w.page_of(review(5.0, "Every thread pays off.")).await;
    let middling = w.page_of(review(5.0, &long[..200])).await;
    let long_page = w.page_of(review(5.0, &long)).await;
    // A list is never a pull quote, and a spoiler never lends its first letter.
    let list = w.page_of(review(5.0, "- one\n- two")).await;
    let veiled = w
        .page_of(review(5.0, &format!("||It was the butler.|| {long}")))
        .await;

    assert!(short.contains("<div class=\"text is-short\">"), "{short}");
    assert!(middling.contains("<div class=\"text\">"));
    assert!(long_page.contains("<div class=\"text has-dropcap\">"));
    assert!(list.contains("<div class=\"text\">"));
    assert!(veiled.contains("<div class=\"text\">"));
}

#[tokio::test]
async fn share_page_draws_the_neutral_plate_for_a_book_with_no_cover() {
    let w = world(Some(PUBLIC)).await;

    let html = w.page_of(review(4.0, "Good.")).await;

    assert!(html.contains("<div class=\"plate\">"), "{html}");
    assert!(html.contains("<span class=\"plate-title\">Piranesi</span>"));
    assert!(html.contains("<div class=\"drift is-plain\">"));
    assert!(!html.contains("<img class=\"cover\""));
    assert!(!html.contains("og:image"));
}

#[tokio::test]
async fn share_page_carries_the_reviewers_initial_and_the_stoat() {
    let w = world(Some(PUBLIC)).await;

    let html = w.page_of(review(4.0, "Good.")).await;
    let (_, _, gone) = w.open("/share/reviews/never-minted").await;

    assert!(html.contains("<span class=\"monogram\" aria-hidden=\"true\">A</span>"));
    for page in [&html, &gone] {
        assert!(page.contains("<img class=\"stoat\" src=\"../stoat.svg\" alt=\"\""));
    }
}

#[tokio::test]
async fn share_stoat_serves_the_mark_without_a_link() {
    let w = world(None).await;

    let res = w
        .pages
        .clone()
        .oneshot(get_anon("/share/stoat.svg"))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::OK);
    assert_eq!(res.headers()[header::CONTENT_TYPE], "image/svg+xml");
    let bytes = axum::body::to_bytes(res.into_body(), usize::MAX)
        .await
        .unwrap();
    assert!(bytes.starts_with(b"<svg "), "the brand mark's own bytes");
}

#[test]
fn share_page_moves_nothing_outside_the_reduced_motion_guard() {
    let css = include_str!("../page.css");
    let (still, moving) = css
        .split_once("@media (prefers-reduced-motion: no-preference)")
        .expect("the stylesheet guards its motion");

    // Every animation and transition sits behind the guard; only keyframes follow it.
    for moves in ["animation", "transition"] {
        assert!(!still.contains(moves), "`{moves}` outside the guard");
    }
    assert!(moving.contains("animation: settle"));
}
