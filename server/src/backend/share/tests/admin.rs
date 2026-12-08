//! The admin's side: the switch that allows review links, the list of shared
//! reviews and the stop.

use super::*;

const LINKS: &str = "/api/settings/review-links";
const SHARES: &str = "/api/admin/review-shares";

impl World {
    async fn admin(&self) -> String {
        admin_token(&self.pool).await
    }

    async fn as_user(
        &self,
        method: &str,
        uri: &str,
        token: &str,
        body: Option<serde_json::Value>,
    ) -> axum::response::Response {
        self.app
            .clone()
            .oneshot(request(method, uri, Some(token), body))
            .await
            .unwrap()
    }
}

#[tokio::test]
async fn review_links_setting_is_admin_only() {
    let w = world(Some(PUBLIC)).await;
    let on = Some(serde_json::json!({ "enabled": true }));

    for (method, body) in [("GET", None), ("POST", on)] {
        let anon = w
            .app
            .clone()
            .oneshot(request(method, LINKS, None, body.clone()))
            .await
            .unwrap();
        assert_eq!(anon.status(), StatusCode::UNAUTHORIZED, "{method}");
        let reader = w.as_user(method, LINKS, &w.token, body).await;
        assert_eq!(reader.status(), StatusCode::FORBIDDEN, "{method}");
    }
}

#[tokio::test]
async fn review_links_setting_round_trips_and_gates_sharing() {
    let w = world(Some(PUBLIC)).await;
    let admin = w.admin().await;
    w.write(review(4.0, "Good.")).await;

    let off = Some(serde_json::json!({ "enabled": false }));
    let res = w.as_user("POST", LINKS, &admin, off).await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);

    let status: ReviewLinksStatus = body_json(w.as_user("GET", LINKS, &admin, None).await).await;
    assert_eq!(status, ReviewLinksStatus { enabled: false });
    assert_eq!(w.call("POST").await.status(), StatusCode::CONFLICT);

    let on = Some(serde_json::json!({ "enabled": true }));
    w.as_user("POST", LINKS, &admin, on).await;
    assert_eq!(w.call("POST").await.status(), StatusCode::OK);
}

#[tokio::test]
async fn review_links_setting_answers_500_when_the_db_fails() {
    let w = world(Some(PUBLIC)).await;
    let admin = w.admin().await;
    sqlx::query("DROP TABLE settings")
        .execute(&w.pool)
        .await
        .unwrap();

    let res = w.as_user("GET", LINKS, &admin, None).await;

    assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
}

#[tokio::test]
async fn shared_reviews_list_is_admin_only() {
    let w = world(Some(PUBLIC)).await;

    let anon = w
        .app
        .clone()
        .oneshot(request("GET", SHARES, None, None))
        .await
        .unwrap();
    let reader = w.as_user("GET", SHARES, &w.token, None).await;
    let stop = w
        .as_user("DELETE", &format!("{SHARES}/1"), &w.token, None)
        .await;

    assert_eq!(anon.status(), StatusCode::UNAUTHORIZED);
    assert_eq!(reader.status(), StatusCode::FORBIDDEN);
    assert_eq!(stop.status(), StatusCode::FORBIDDEN);
}

#[tokio::test]
async fn shared_reviews_list_names_the_reviewer_the_book_and_the_link() {
    let w = world(Some(PUBLIC)).await;
    let admin = w.admin().await;
    w.write(review(4.0, "Good.")).await;
    let path = w.share().await;

    let res = w.as_user("GET", SHARES, &admin, None).await;

    assert_eq!(res.status(), StatusCode::OK);
    let list: Vec<SharedReviewListing> = body_json(res).await;
    assert_eq!(list.len(), 1);
    let listing = &list[0];
    assert_eq!(listing.user_id, w.user);
    assert_eq!(listing.username, "alice");
    assert_eq!(listing.book_uuid, w.uuid);
    assert_eq!(listing.book_title.as_deref(), Some("Piranesi"));
    assert_eq!(listing.url, Some(format!("{PUBLIC}{path}")));
    assert_eq!(
        listing.shared_at_iso,
        omnibus_shared::to_iso8601(listing.shared_at)
    );
}

#[tokio::test]
async fn shared_reviews_list_keeps_a_link_but_not_its_address_while_links_cannot_open() {
    let w = world(Some(PUBLIC)).await;
    let admin = w.admin().await;
    w.write(review(4.0, "Good.")).await;
    w.share().await;

    db::set_review_links_enabled(&w.pool, false).await.unwrap();
    let off: Vec<SharedReviewListing> =
        body_json(w.as_user("GET", SHARES, &admin, None).await).await;
    db::set_review_links_enabled(&w.pool, true).await.unwrap();
    db::set_public_url(&w.pool, None).await.unwrap();
    let no_url: Vec<SharedReviewListing> =
        body_json(w.as_user("GET", SHARES, &admin, None).await).await;

    assert_eq!(off.len(), 1);
    assert_eq!(off[0].url, None);
    assert_eq!(no_url.len(), 1);
    assert_eq!(no_url[0].url, None);
}

#[tokio::test]
async fn an_admin_stops_a_readers_link_and_the_reader_can_share_again() {
    let w = world(Some(PUBLIC)).await;
    let admin = w.admin().await;
    w.write(review(4.0, "Good.")).await;
    let path = w.share().await;
    let list: Vec<SharedReviewListing> =
        body_json(w.as_user("GET", SHARES, &admin, None).await).await;
    let stop = format!("{SHARES}/{}", list[0].review_id);

    let res = w.as_user("DELETE", &stop, &admin, None).await;

    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    let (status, _, _) = w.open(&path).await;
    assert_eq!(status, StatusCode::NOT_FOUND);
    let after: Vec<SharedReviewListing> =
        body_json(w.as_user("GET", SHARES, &admin, None).await).await;
    assert_eq!(after, []);
    // A second stop finds nothing, and the reader's next share is a new link.
    let again = w.as_user("DELETE", &stop, &admin, None).await;
    assert_eq!(again.status(), StatusCode::NOT_FOUND);
    assert_ne!(w.share().await, path);
}

#[tokio::test]
async fn shared_reviews_list_answers_500_when_the_db_fails() {
    let w = world(Some(PUBLIC)).await;
    let admin = w.admin().await;
    sqlx::query("DROP TABLE review_shares")
        .execute(&w.pool)
        .await
        .unwrap();

    let res = w.as_user("GET", SHARES, &admin, None).await;

    assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
}
