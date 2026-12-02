//! Making, reading and stopping a link through `/api/reviews/{uuid}/share`, and the
//! two things a link needs: the admin's switch and the public URL.

use super::*;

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
            blocked_by: None,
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
            blocked_by: Some(ReviewShareBlock::NoPublicUrl),
            url: None
        }
    );
}

#[tokio::test]
async fn get_review_share_says_links_are_disabled_until_an_admin_turns_them_on() {
    let w = world(Some(PUBLIC)).await;
    w.write(review(4.0, "Good.")).await;
    let path = w.share().await;

    db::set_review_links_enabled(&w.pool, false).await.unwrap();
    let share: ReviewShare = body_json(w.call("GET").await).await;

    // The switch outranks the address, and the link made earlier isn't handed out.
    assert_eq!(
        share,
        ReviewShare {
            available: false,
            blocked_by: Some(ReviewShareBlock::Disabled),
            url: None
        }
    );
    let (status, _, _) = w.open(&path).await;
    assert_eq!(status, StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn review_links_are_off_on_a_fresh_server() {
    let _env = EnvVarGuard::set("OMNIBUS_PUBLIC_URL", None);
    let (app, _state, pool) = fixture().await;
    db::set_public_url(&pool, Some(PUBLIC)).await.unwrap();
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Piranesi").await;
    let (_, token) = reader(&pool, "alice").await;

    let res = app
        .oneshot(request(
            "GET",
            &format!("/api/reviews/{uuid}/share"),
            Some(&token),
            None,
        ))
        .await
        .unwrap();

    let share: ReviewShare = body_json(res).await;
    assert_eq!(share.blocked_by, Some(ReviewShareBlock::Disabled));
}

#[tokio::test]
async fn post_review_share_refuses_with_409_while_links_are_off() {
    let w = world(Some(PUBLIC)).await;
    w.write(review(4.0, "Good.")).await;
    db::set_review_links_enabled(&w.pool, false).await.unwrap();

    let res = w.call("POST").await;

    assert_eq!(res.status(), StatusCode::CONFLICT);
    assert_eq!(
        body_text(res).await,
        "review links are turned off on this server"
    );
    assert_eq!(shares::list_shares(&w.pool).await.unwrap(), []);
}

#[tokio::test]
async fn share_page_comes_back_when_links_are_turned_on_again() {
    let w = world(Some(PUBLIC)).await;
    w.write(review(4.0, "Good.")).await;
    let path = w.share().await;

    db::set_review_links_enabled(&w.pool, false).await.unwrap();
    let (off, _, _) = w.open(&path).await;
    let (cover_off, _, _) = w.open(&format!("{path}/cover")).await;
    db::set_review_links_enabled(&w.pool, true).await.unwrap();
    let (on, _, _) = w.open(&path).await;

    assert_eq!(off, StatusCode::NOT_FOUND);
    assert_eq!(cover_off, StatusCode::NOT_FOUND);
    assert_eq!(on, StatusCode::OK);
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
