//! Tests for the account preferences: hidden formats (set/normalize/validate
//! via `POST /api/account/hidden-formats`), the book-detail scroll-stops,
//! Stack series, and share-stats switches, whose highlights the reader marks, and the stats exclusion filter. The `/api/auth/me` round trip is
//! covered in `crate::auth::handlers::tests` (the route lives on that router).

use axum::{
    body::Body,
    extract::State,
    http::{header::AUTHORIZATION, Request, StatusCode},
    Json,
};
use tower::ServiceExt;

use omnibus_db::{self as db, auth::SessionKind};
use omnibus_shared::{
    FilterClause, FilterField, FilterMode, OthersHighlights, StatsSummary, UserSummary, ViewFilters,
};

use crate::auth::test_support as auth_test_support;
use crate::auth::AuthUser;
use crate::backend::test_support::*;
use crate::backend::AppState;

use super::{
    post_share_stats, post_stack_series, post_stats_exclusions, SetShareStats, SetStackSeries,
};

/// Build an authenticated JSON POST request.
fn post_json(uri: &str, token: &str, body: serde_json::Value) -> Request<Body> {
    Request::builder()
        .uri(uri)
        .method("POST")
        .header("content-type", "application/json")
        .header(AUTHORIZATION, format!("Bearer {token}"))
        .body(Body::from(body.to_string()))
        .unwrap()
}

#[tokio::test]
async fn post_hidden_formats_saves_normalized_list_for_the_caller() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "reader").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    let response = app
        .oneshot(post_json(
            "/api/account/hidden-formats",
            &token,
            serde_json::json!({ "formats": ["CBZ", " m4b ", "cbz"] }),
        ))
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::OK);

    let stored = db::auth::get_hidden_formats(&pool, user.id).await.unwrap();
    assert_eq!(stored, vec!["cbz".to_string(), "m4b".to_string()]);
}

#[tokio::test]
async fn post_hidden_formats_rejects_malformed_token_with_422() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "reader").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    let response = app
        .oneshot(post_json(
            "/api/account/hidden-formats",
            &token,
            serde_json::json!({ "formats": ["not a format!"] }),
        ))
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::UNPROCESSABLE_ENTITY);
}

#[tokio::test]
async fn post_hidden_formats_without_session_returns_401() {
    let (app, _, _) = fixture().await;
    let response = app
        .oneshot(
            Request::builder()
                .uri("/api/account/hidden-formats")
                .method("POST")
                .header("content-type", "application/json")
                .body(Body::from(r#"{"formats":["cbz"]}"#))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn post_book_detail_scroll_stops_saves_the_flag_for_the_caller() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "reader").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    assert!(!db::auth::get_book_detail_scroll_stops(&pool, user.id)
        .await
        .unwrap());

    let response = app
        .oneshot(post_json(
            "/api/account/book-detail-scroll-stops",
            &token,
            serde_json::json!({ "enabled": true }),
        ))
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::OK);

    assert!(db::auth::get_book_detail_scroll_stops(&pool, user.id)
        .await
        .unwrap());
}

#[tokio::test]
async fn post_book_detail_scroll_stops_turns_the_flag_back_off() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "reader").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    db::auth::set_book_detail_scroll_stops(&pool, user.id, true)
        .await
        .unwrap();

    let response = app
        .oneshot(post_json(
            "/api/account/book-detail-scroll-stops",
            &token,
            serde_json::json!({ "enabled": false }),
        ))
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::OK);

    assert!(!db::auth::get_book_detail_scroll_stops(&pool, user.id)
        .await
        .unwrap());
}

#[tokio::test]
async fn post_book_detail_scroll_stops_without_session_returns_401() {
    let (app, _, _) = fixture().await;
    let response = app
        .oneshot(
            Request::builder()
                .uri("/api/account/book-detail-scroll-stops")
                .method("POST")
                .header("content-type", "application/json")
                .body(Body::from(r#"{"enabled":true}"#))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn post_stack_series_saves_and_clears_the_flag_for_the_caller() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "reader").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    for enabled in [true, false] {
        let response = app
            .clone()
            .oneshot(post_json(
                "/api/account/stack-series",
                &token,
                serde_json::json!({ "enabled": enabled }),
            ))
            .await
            .unwrap();
        assert_eq!(response.status(), StatusCode::OK);
        let saved = db::auth::get_user_by_id(&pool, user.id)
            .await
            .unwrap()
            .unwrap()
            .stack_series;
        assert_eq!(saved, enabled);
    }
}

#[tokio::test]
async fn post_stack_series_without_session_returns_401() {
    let (app, _, _) = fixture().await;
    let response = app
        .oneshot(
            Request::builder()
                .uri("/api/account/stack-series")
                .method("POST")
                .header("content-type", "application/json")
                .body(Body::from(r#"{"enabled":true}"#))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::UNAUTHORIZED);
}

// Invoked directly: a closed pool would fail the bearer extractor before the handler ran.
#[tokio::test]
async fn post_stack_series_returns_500_when_the_db_is_unavailable() {
    let (_app, state, pool) = fixture().await;
    pool.close().await;
    let user = AuthUser {
        id: 1,
        username: "reader".to_string(),
        is_admin: false,
        can_upload: false,
        can_edit: false,
        can_download: false,
        can_start_requests: false,
        can_choose_request_versions: false,
        kindle_email: None,
        display_name: None,
        has_avatar: false,
        hidden_formats: Vec::new(),
        book_detail_scroll_stops: false,
        stack_series: false,
        share_stats: true,
        others_highlights: Default::default(),
        stats_exclusions: Default::default(),
        session_id: 1,
        session_kind: SessionKind::Bearer,
        impersonator_id: None,
        session_expires_at: i64::MAX,
    };

    let res = post_stack_series(user, State(state), Json(SetStackSeries { enabled: true })).await;

    assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
}

#[tokio::test]
async fn post_share_stats_saves_both_directions_with_an_empty_200() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "reader").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    for enabled in [false, true] {
        let response = app
            .clone()
            .oneshot(post_json(
                "/api/account/share-stats",
                &token,
                serde_json::json!({ "enabled": enabled }),
            ))
            .await
            .unwrap();
        assert_eq!(response.status(), StatusCode::OK);
        let body = axum::body::to_bytes(response.into_body(), usize::MAX)
            .await
            .unwrap();
        assert!(body.is_empty());
        assert_eq!(
            db::auth::get_share_stats(&pool, user.id).await.unwrap(),
            enabled
        );
    }
}

#[tokio::test]
async fn post_share_stats_without_session_returns_401() {
    let (app, _, _) = fixture().await;
    let response = app
        .oneshot(
            Request::builder()
                .uri("/api/account/share-stats")
                .method("POST")
                .header("content-type", "application/json")
                .body(Body::from(r#"{"enabled":true}"#))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn post_share_stats_rejects_a_body_without_enabled_with_422() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "reader").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    let response = app
        .oneshot(post_json(
            "/api/account/share-stats",
            &token,
            serde_json::json!({}),
        ))
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::UNPROCESSABLE_ENTITY);
    // The value default readers arrive with — the rejected write must not
    // have landed as a false negative.
    assert!(db::auth::get_share_stats(&pool, user.id).await.unwrap());
}

// Invoked directly: a closed pool would fail the bearer extractor before the handler ran.
#[tokio::test]
async fn post_share_stats_returns_500_when_the_db_is_unavailable() {
    let (_app, state, pool) = fixture().await;
    pool.close().await;
    let user = AuthUser {
        id: 1,
        username: "reader".to_string(),
        is_admin: false,
        can_upload: false,
        can_edit: false,
        can_download: false,
        can_start_requests: false,
        can_choose_request_versions: false,
        kindle_email: None,
        display_name: None,
        has_avatar: false,
        hidden_formats: Vec::new(),
        book_detail_scroll_stops: false,
        stack_series: false,
        share_stats: true,
        others_highlights: Default::default(),
        stats_exclusions: Default::default(),
        session_id: 1,
        session_kind: SessionKind::Bearer,
        impersonator_id: None,
        session_expires_at: i64::MAX,
    };

    let res = post_share_stats(user, State(state), Json(SetShareStats { enabled: false })).await;

    assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
}

#[tokio::test]
async fn post_others_highlights_starts_on_everyone_and_returns_each_choice_on_me() {
    let (app, state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "reader").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    assert_eq!(
        me(&state, &token).await.others_highlights,
        OthersHighlights::Everyone
    );

    for (value, saved) in [
        ("none", OthersHighlights::None),
        ("clubs", OthersHighlights::Clubs),
        ("everyone", OthersHighlights::Everyone),
    ] {
        let response = app
            .clone()
            .oneshot(post_json(
                "/api/account/others-highlights",
                &token,
                serde_json::json!({ "others_highlights": value }),
            ))
            .await
            .unwrap();
        assert_eq!(response.status(), StatusCode::OK);
        assert_eq!(me(&state, &token).await.others_highlights, saved);
    }
}

#[tokio::test]
async fn post_others_highlights_refuses_an_unknown_value_and_an_anonymous_caller() {
    let (app, state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "reader").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    db::auth::set_others_highlights(&pool, user.id, OthersHighlights::None)
        .await
        .unwrap();

    for (token, body, status) in [
        (
            token.as_str(),
            serde_json::json!({ "others_highlights": "friends" }),
            StatusCode::UNPROCESSABLE_ENTITY,
        ),
        (
            token.as_str(),
            serde_json::json!({}),
            StatusCode::UNPROCESSABLE_ENTITY,
        ),
        (
            "not-a-token",
            serde_json::json!({ "others_highlights": "clubs" }),
            StatusCode::UNAUTHORIZED,
        ),
    ] {
        let response = app
            .clone()
            .oneshot(post_json("/api/account/others-highlights", token, body))
            .await
            .unwrap();
        assert_eq!(response.status(), status);
    }
    assert_eq!(
        me(&state, &token).await.others_highlights,
        OthersHighlights::None
    );
}

fn sports_clause() -> serde_json::Value {
    serde_json::json!({ "field": "tag", "mode": "include", "values": ["Sports"] })
}

/// `GET /api/auth/me`, which lives on the auth router rather than the REST one.
async fn me(state: &AppState, token: &str) -> UserSummary {
    let res = crate::auth::auth_router(state.clone())
        .oneshot(get_with_bearer("/api/auth/me", token))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    body_json(res).await
}

#[tokio::test]
async fn post_stats_exclusions_saves_filter_and_returns_it_on_me() {
    let (app, state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "reader").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    let response = app
        .clone()
        .oneshot(post_json(
            "/api/account/stats-exclusions",
            &token,
            serde_json::json!({ "clauses": [sports_clause()] }),
        ))
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::OK);

    let expected = ViewFilters {
        clauses: vec![FilterClause::new(
            FilterField::Tag,
            FilterMode::Include,
            &["Sports"],
        )],
    };
    assert_eq!(me(&state, &token).await.stats_exclusions, expected);
}

#[tokio::test]
async fn post_stats_exclusions_rejects_filter_over_clause_limit() {
    let (app, state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "reader").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let clauses = vec![sports_clause(); 17];

    let response = app
        .clone()
        .oneshot(post_json(
            "/api/account/stats-exclusions",
            &token,
            serde_json::json!({ "clauses": clauses }),
        ))
        .await
        .unwrap();

    assert_eq!(response.status(), StatusCode::UNPROCESSABLE_ENTITY);
    assert_eq!(
        body_text(response).await,
        "a filter may have at most 16 clauses"
    );
    assert!(me(&state, &token).await.stats_exclusions.is_empty());
}

#[tokio::test]
async fn post_stats_exclusions_rejects_a_status_clause() {
    let (app, state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "reader").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    let response = app
        .clone()
        .oneshot(post_json(
            "/api/account/stats-exclusions",
            &token,
            serde_json::json!({ "clauses": [
                { "field": "status", "mode": "include", "values": ["dnf"] }
            ] }),
        ))
        .await
        .unwrap();

    assert_eq!(response.status(), StatusCode::UNPROCESSABLE_ENTITY);
    assert_eq!(
        body_text(response).await,
        "stats exclusions cannot filter by reading status"
    );
    assert!(me(&state, &token).await.stats_exclusions.is_empty());
}

#[tokio::test]
async fn post_stats_exclusions_refreshes_cached_stats_after_save() {
    let (app, _state, pool) = fixture().await;
    let (book_id, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    sqlx::query("INSERT INTO tags (name) VALUES ('Sports')")
        .execute(&pool)
        .await
        .unwrap();
    sqlx::query("INSERT INTO books_tags_link (book, tag) SELECT ?, id FROM tags")
        .bind(book_id)
        .execute(&pool)
        .await
        .unwrap();
    let user = auth_test_support::create_user(&pool, "reader").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    // Late-2023, so the all-time window holds it. The offset is this test's own
    // cache key: the cache is process-wide and every fixture pool restarts user ids at 1.
    sqlx::query(
        "INSERT INTO reading_sessions (user_id, book_uuid, started_at, ended_at, seconds_read)
         VALUES (?, ?, 1700000000, 1700000600, 600)",
    )
    .bind(user.id)
    .bind(&uuid)
    .execute(&pool)
    .await
    .unwrap();
    let stats_uri = "/api/stats?range=all_time&utc_offset_minutes=317";
    let before: StatsSummary = body_json(
        app.clone()
            .oneshot(get_with_bearer(stats_uri, &token))
            .await
            .unwrap(),
    )
    .await;
    assert_eq!(before.reading_seconds, 600);

    let saved = app
        .clone()
        .oneshot(post_json(
            "/api/account/stats-exclusions",
            &token,
            serde_json::json!({ "clauses": [sports_clause()] }),
        ))
        .await
        .unwrap();
    assert_eq!(saved.status(), StatusCode::OK);

    // `/api/stats` refreshes on its own, so only the stored set proves the handler did.
    let excluded: Vec<String> =
        sqlx::query_scalar("SELECT book_uuid FROM stats_excluded_books WHERE user_id = ?")
            .bind(user.id)
            .fetch_all(&pool)
            .await
            .unwrap();
    assert_eq!(excluded, [uuid]);

    let after: StatsSummary = body_json(
        app.clone()
            .oneshot(get_with_bearer(stats_uri, &token))
            .await
            .unwrap(),
    )
    .await;
    assert_eq!(after.reading_seconds, 0);
}

// Invoked directly: a closed pool would fail the bearer extractor before the handler ran.
#[tokio::test]
async fn post_stats_exclusions_returns_500_when_the_db_is_unavailable() {
    let (_app, state, pool) = fixture().await;
    pool.close().await;
    let user = AuthUser {
        id: 1,
        username: "reader".to_string(),
        is_admin: false,
        can_upload: false,
        can_edit: false,
        can_download: false,
        can_start_requests: false,
        can_choose_request_versions: false,
        kindle_email: None,
        display_name: None,
        has_avatar: false,
        hidden_formats: Vec::new(),
        book_detail_scroll_stops: false,
        stack_series: false,
        share_stats: true,
        others_highlights: Default::default(),
        stats_exclusions: Default::default(),
        session_id: 1,
        session_kind: SessionKind::Bearer,
        impersonator_id: None,
        session_expires_at: i64::MAX,
    };

    let res = post_stats_exclusions(user, State(state), Json(ViewFilters::default())).await;

    assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
}
