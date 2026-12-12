//! `DELETE /api/auth/account`: a reader deletes their own account with their password,
//! and every other way in dies with it. A wrong password, an impersonating admin, an API
//! token or Basic caller, the only administrator and a locked account are each refused
//! without deleting anything, and only a wrong password counts toward the lockout.

use axum::{
    body::Body,
    http::{header, Request},
};
use omnibus_db::{self as db, auth::SessionKind};
use serde_json::json;
use sqlx::SqlitePool;
use tower::ServiceExt;

use crate::auth::test_support::{
    bearer_token, create_admin, create_user_with_password, fake_auth_user, set_request_flags,
};
use crate::backend::test_support::body_text;

use super::super::*;
use super::{app, bearer_req, login_status};

const PASSWORD: &str = "correct horse battery 1";
/// Wrong passwords it takes to lock an account.
const LOCKOUT_AFTER: usize = 5;

fn delete_req(token: Option<&str>, password: &str) -> Request<Body> {
    let builder = Request::builder()
        .uri("/api/auth/account")
        .method("DELETE")
        .header(header::CONTENT_TYPE, "application/json");
    let builder = match token {
        Some(token) => builder.header(header::AUTHORIZATION, format!("Bearer {token}")),
        None => builder,
    };
    builder
        .body(Body::from(json!({ "password": password }).to_string()))
        .unwrap()
}

async fn me_status(app: &Router, token: &str) -> StatusCode {
    app.clone()
        .oneshot(bearer_req("GET", "/api/auth/me", token))
        .await
        .unwrap()
        .status()
}

async fn user_exists(pool: &SqlitePool, user_id: i64) -> bool {
    db::auth::get_user_by_id(pool, user_id)
        .await
        .unwrap()
        .is_some()
}

async fn failed_logins(pool: &SqlitePool, user_id: i64) -> i64 {
    sqlx::query_scalar("SELECT failed_login_count FROM users WHERE id = ?")
        .bind(user_id)
        .fetch_one(pool)
        .await
        .unwrap()
}

#[tokio::test]
async fn delete_account_deletes_user_and_clears_cookie_when_password_correct() {
    let (app, pool) = app().await;
    let user = create_user_with_password(&pool, "alice", PASSWORD).await;
    let caller = bearer_token(&pool, user.id).await;
    let other_session = bearer_token(&pool, user.id).await;
    let api_token = db::auth::create_api_token(&pool, user.id, "mcp")
        .await
        .unwrap()
        .raw_token;
    assert_eq!(me_status(&app, &other_session).await, StatusCode::OK);
    assert_eq!(me_status(&app, &api_token).await, StatusCode::OK);

    let res = app
        .clone()
        .oneshot(delete_req(Some(&caller), PASSWORD))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    let cookie = res.headers()[header::SET_COOKIE].to_str().unwrap();
    assert!(cookie.contains("Max-Age=0"), "cookie not cleared: {cookie}");
    assert!(!user_exists(&pool, user.id).await);
    assert_eq!(
        me_status(&app, &other_session).await,
        StatusCode::UNAUTHORIZED
    );
    assert_eq!(me_status(&app, &api_token).await, StatusCode::UNAUTHORIZED);
    assert_eq!(login_status(&app, PASSWORD).await, StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn delete_account_returns_403_and_keeps_user_when_password_wrong() {
    let (app, pool) = app().await;
    let user = create_user_with_password(&pool, "alice", PASSWORD).await;
    let token = bearer_token(&pool, user.id).await;

    let res = app
        .clone()
        .oneshot(delete_req(Some(&token), "not my password"))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::FORBIDDEN);
    assert_eq!(body_text(res).await, "Password is incorrect.");
    assert!(user_exists(&pool, user.id).await);
    assert_eq!(me_status(&app, &token).await, StatusCode::OK);
}

#[tokio::test]
async fn delete_account_returns_401_when_unauthenticated() {
    let (app, _pool) = app().await;

    let res = app.oneshot(delete_req(None, PASSWORD)).await.unwrap();

    assert_eq!(res.status(), StatusCode::UNAUTHORIZED);
}

/// Refused before the password is looked at, so no guess counts against the target.
#[tokio::test]
async fn delete_account_returns_403_when_impersonating() {
    let (app, pool) = app().await;
    let admin = create_admin(&pool, "root").await;
    let user = create_user_with_password(&pool, "alice", PASSWORD).await;
    let impersonation =
        db::auth::create_impersonation_session(&pool, user.id, admin.id, 3600, None)
            .await
            .unwrap()
            .raw_token;

    for password in [PASSWORD, "not my password"] {
        let res = app
            .clone()
            .oneshot(delete_req(Some(&impersonation), password))
            .await
            .unwrap();

        assert_eq!(res.status(), StatusCode::FORBIDDEN);
        assert_eq!(
            body_text(res).await,
            "End the impersonation before deleting this account."
        );
    }
    assert!(user_exists(&pool, user.id).await);
    assert_eq!(failed_logins(&pool, user.id).await, 0);
}

#[tokio::test]
async fn delete_account_returns_403_for_api_token_caller() {
    let (app, pool) = app().await;
    let user = create_user_with_password(&pool, "alice", PASSWORD).await;
    let api_token = db::auth::create_api_token(&pool, user.id, "mcp")
        .await
        .unwrap()
        .raw_token;

    for password in [PASSWORD, "not my password"] {
        let res = app
            .clone()
            .oneshot(delete_req(Some(&api_token), password))
            .await
            .unwrap();

        assert_eq!(res.status(), StatusCode::FORBIDDEN);
        assert_eq!(
            body_text(res).await,
            "Sign in with your password to delete your account."
        );
    }
    assert!(user_exists(&pool, user.id).await);
    assert_eq!(failed_logins(&pool, user.id).await, 0);
}

// Called directly: `AuthUser` never yields Basic, so no routed request reaches this arm.
#[tokio::test]
async fn delete_account_returns_403_for_basic_caller() {
    let (_app, pool) = app().await;
    let user = create_user_with_password(&pool, "alice", PASSWORD).await;
    let basic = AuthUser {
        session_kind: SessionKind::Basic,
        ..fake_auth_user(user.id, 1)
    };
    let body = DeleteAccountRequest {
        password: PASSWORD.to_string(),
    };

    let res = delete_account_handler(basic, State(AppState::new(pool.clone())), Json(body)).await;

    assert_eq!(res.status(), StatusCode::FORBIDDEN);
    assert_eq!(
        body_text(res).await,
        "Sign in with your password to delete your account."
    );
    assert!(user_exists(&pool, user.id).await);
}

#[tokio::test]
async fn delete_account_returns_409_cannot_remove_last_administrator() {
    let (app, pool) = app().await;
    let user = create_user_with_password(&pool, "alice", PASSWORD).await;
    set_request_flags(&pool, user.id, true, false, false).await;
    let token = bearer_token(&pool, user.id).await;

    let res = app
        .oneshot(delete_req(Some(&token), PASSWORD))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::CONFLICT);
    assert_eq!(body_text(res).await, "Cannot remove the last administrator");
    assert!(user_exists(&pool, user.id).await);
}

#[tokio::test]
async fn delete_account_returns_429_with_retry_after_for_any_password_while_locked() {
    let (app, pool) = app().await;
    let user = create_user_with_password(&pool, "alice", PASSWORD).await;
    let token = bearer_token(&pool, user.id).await;
    db::test_support::lock_account(&pool, user.id).await;

    for password in [PASSWORD, "not my password"] {
        let res = app
            .clone()
            .oneshot(delete_req(Some(&token), password))
            .await
            .unwrap();

        assert_eq!(res.status(), StatusCode::TOO_MANY_REQUESTS);
        let retry_after: i64 = res.headers()[header::RETRY_AFTER]
            .to_str()
            .unwrap()
            .parse()
            .unwrap();
        assert!(retry_after > 0, "Retry-After {retry_after}");
        assert_eq!(
            body_text(res).await,
            "Account locked after too many failed password attempts"
        );
    }
    assert!(user_exists(&pool, user.id).await);
}

#[tokio::test]
async fn delete_account_wrong_passwords_lock_sign_in() {
    let (app, pool) = app().await;
    let user = create_user_with_password(&pool, "alice", PASSWORD).await;
    let token = bearer_token(&pool, user.id).await;
    for _ in 0..LOCKOUT_AFTER {
        app.clone()
            .oneshot(delete_req(Some(&token), "not my password"))
            .await
            .unwrap();
    }

    assert_eq!(
        login_status(&app, PASSWORD).await,
        StatusCode::TOO_MANY_REQUESTS
    );
}

#[tokio::test]
async fn delete_account_allowed_when_registration_disabled() {
    let (app, pool) = app().await;
    let user = create_user_with_password(&pool, "alice", PASSWORD).await;
    let token = bearer_token(&pool, user.id).await;
    db::auth::set_registration_enabled(&pool, false)
        .await
        .unwrap();

    let res = app
        .oneshot(delete_req(Some(&token), PASSWORD))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::NO_CONTENT);
}

// Called directly: closing the pool first would fail the `AuthUser` extractor itself.
#[tokio::test]
async fn delete_account_returns_500_when_pool_closed() {
    let (_app, pool) = app().await;
    pool.close().await;
    let user = fake_auth_user(1, 1);
    let body = DeleteAccountRequest {
        password: PASSWORD.to_string(),
    };

    let res = delete_account_handler(user, State(AppState::new(pool)), Json(body)).await;

    assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
}
