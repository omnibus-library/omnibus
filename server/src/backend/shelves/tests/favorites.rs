//! `PUT` / `DELETE /api/shelves/{id}/favorite` and the `favorite` flag on
//! shelf responses: who may favorite what, idempotence, privacy from the
//! owner, the create default, and the auth and DB-failure paths.

use axum::{
    extract::{Path, State},
    http::StatusCode,
    Router,
};
use omnibus_shared::ShelfSummary;
use tower::ServiceExt;

use super::{direct_user, req, shelf_from, smart_body};
use crate::auth::test_support as auth_test_support;
use crate::backend::test_support::*;

/// Create a smart shelf as `token` and return its id.
async fn create(app: &Router, token: &str, name: &str, visibility: &str) -> i64 {
    let res = app
        .clone()
        .oneshot(req(
            "POST",
            "/api/shelves",
            Some(token),
            Some(smart_body(name, visibility)),
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::CREATED);
    shelf_from(res).await.id
}

/// Send `method` to the favorite route for `id` and return the status.
async fn toggle(app: &Router, method: &str, id: i64, token: Option<&str>) -> StatusCode {
    app.clone()
        .oneshot(req(
            method,
            &format!("/api/shelves/{id}/favorite"),
            token,
            None,
        ))
        .await
        .unwrap()
        .status()
}

/// `GET /api/shelves/{id}`'s `favorite` for `token`.
async fn favorite_of(app: &Router, id: i64, token: &str) -> bool {
    let res = app
        .clone()
        .oneshot(req("GET", &format!("/api/shelves/{id}"), Some(token), None))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    shelf_from(res).await.favorite
}

/// `GET /api/shelves` for `token`, as `(id, favorite)` pairs.
async fn listed(app: &Router, token: &str) -> Vec<(i64, bool)> {
    let res = app
        .clone()
        .oneshot(req("GET", "/api/shelves", Some(token), None))
        .await
        .unwrap();
    let bytes = axum::body::to_bytes(res.into_body(), usize::MAX)
        .await
        .unwrap();
    let shelves: Vec<ShelfSummary> = serde_json::from_slice(&bytes).unwrap();
    shelves.into_iter().map(|s| (s.id, s.favorite)).collect()
}

#[tokio::test]
async fn api_create_shelf_favorites_it_unless_told_not_to() {
    let (app, _s, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    let default = create(&app, &token, "Default", "private").await;
    let mut body = smart_body("Opted out", "private");
    body["favorite"] = serde_json::json!(false);
    let res = app
        .clone()
        .oneshot(req("POST", "/api/shelves", Some(&token), Some(body)))
        .await
        .unwrap();
    let opted_out = shelf_from(res).await;

    assert!(!opted_out.favorite);
    assert_eq!(
        listed(&app, &token).await,
        [(default, true), (opted_out.id, false)]
    );
}

#[tokio::test]
async fn api_favorite_toggles_an_own_shelf_and_repeats_harmlessly() {
    let (app, _s, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let id = create(&app, &token, "Mine", "private").await;

    assert_eq!(
        toggle(&app, "DELETE", id, Some(&token)).await,
        StatusCode::NO_CONTENT
    );
    assert_eq!(
        toggle(&app, "DELETE", id, Some(&token)).await,
        StatusCode::NO_CONTENT
    );
    assert!(!favorite_of(&app, id, &token).await);

    assert_eq!(
        toggle(&app, "PUT", id, Some(&token)).await,
        StatusCode::NO_CONTENT
    );
    assert_eq!(
        toggle(&app, "PUT", id, Some(&token)).await,
        StatusCode::NO_CONTENT
    );
    assert!(favorite_of(&app, id, &token).await);
}

#[tokio::test]
async fn api_favorite_on_a_public_shelf_stays_private_to_the_reader() {
    let (app, _s, pool) = fixture().await;
    let alice = auth_test_support::create_user(&pool, "alice").await;
    let alice_token = auth_test_support::bearer_token(&pool, alice.id).await;
    let bob = auth_test_support::create_user(&pool, "bob").await;
    let bob_token = auth_test_support::bearer_token(&pool, bob.id).await;
    let id = create(&app, &alice_token, "Shared", "public").await;
    assert_eq!(
        toggle(&app, "DELETE", id, Some(&alice_token)).await,
        StatusCode::NO_CONTENT
    );

    assert_eq!(
        toggle(&app, "PUT", id, Some(&bob_token)).await,
        StatusCode::NO_CONTENT
    );

    assert!(favorite_of(&app, id, &bob_token).await);
    assert_eq!(listed(&app, &alice_token).await, [(id, false)]);
}

#[tokio::test]
async fn api_admin_can_favorite_another_accounts_private_shelf() {
    let (app, _s, pool) = fixture().await;
    let alice = auth_test_support::create_user(&pool, "alice").await;
    let alice_token = auth_test_support::bearer_token(&pool, alice.id).await;
    let admin = auth_test_support::create_admin(&pool, "admin").await;
    let admin_token = auth_test_support::bearer_token(&pool, admin.id).await;
    let id = create(&app, &alice_token, "Secret", "private").await;

    assert_eq!(
        toggle(&app, "PUT", id, Some(&admin_token)).await,
        StatusCode::NO_CONTENT
    );

    assert!(favorite_of(&app, id, &admin_token).await);
}

#[tokio::test]
async fn api_favorite_is_404_for_a_private_shelf_the_reader_cannot_see() {
    let (app, _s, pool) = fixture().await;
    let alice = auth_test_support::create_user(&pool, "alice").await;
    let alice_token = auth_test_support::bearer_token(&pool, alice.id).await;
    let bob = auth_test_support::create_user(&pool, "bob").await;
    let bob_token = auth_test_support::bearer_token(&pool, bob.id).await;
    let id = create(&app, &alice_token, "Secret", "private").await;

    assert_eq!(
        toggle(&app, "PUT", id, Some(&bob_token)).await,
        StatusCode::NOT_FOUND
    );
    assert_eq!(
        toggle(&app, "DELETE", id, Some(&bob_token)).await,
        StatusCode::NOT_FOUND
    );

    assert!(!omnibus_db::is_favorite(&pool, bob.id, id).await.unwrap());
}

#[tokio::test]
async fn api_favorite_is_404_for_an_unknown_shelf() {
    let (app, _s, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    assert_eq!(
        toggle(&app, "PUT", 999, Some(&token)).await,
        StatusCode::NOT_FOUND
    );
    assert_eq!(
        toggle(&app, "DELETE", 999, Some(&token)).await,
        StatusCode::NOT_FOUND
    );
}

#[tokio::test]
async fn api_favorite_requires_authentication() {
    let (app, _s, _pool) = fixture().await;

    assert_eq!(toggle(&app, "PUT", 1, None).await, StatusCode::UNAUTHORIZED);
    assert_eq!(
        toggle(&app, "DELETE", 1, None).await,
        StatusCode::UNAUTHORIZED
    );
}

// Invoked directly: a closed pool would fail the bearer extractor before the handler ran.
#[tokio::test]
async fn api_favorite_returns_500_when_the_db_is_unavailable() {
    let (_app, state, pool) = fixture().await;
    pool.close().await;

    let res = super::super::favorite_shelf(direct_user(1), State(state), Path(1)).await;

    assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
}

#[tokio::test]
async fn api_unfavorite_returns_500_when_the_db_is_unavailable() {
    let (_app, state, pool) = fixture().await;
    pool.close().await;

    let res = super::super::unfavorite_shelf(direct_user(1), State(state), Path(1)).await;

    assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
}
