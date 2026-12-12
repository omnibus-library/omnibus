//! Tests for the reading-status REST handlers: the legacy `status` round trip,
//! `reading_status` winning, the reads list, a read's sessions, and deletes.

use axum::{
    body::{to_bytes, Body},
    http::{header::AUTHORIZATION, Request, StatusCode},
};
use omnibus_shared::{
    ReadOutcome, ReadStatus, ReadStatusRecord, ReadingAttempt, ReadingStatus, SessionLogEntry,
};
use tower::ServiceExt;

use crate::auth::test_support as auth_test_support;
use crate::backend::test_support::*;

fn put_status_req(token: &str, body: serde_json::Value) -> Request<Body> {
    Request::builder()
        .uri("/api/read-status")
        .method("PUT")
        .header("content-type", "application/json")
        .header(AUTHORIZATION, format!("Bearer {token}"))
        .body(Body::from(body.to_string()))
        .unwrap()
}

#[tokio::test]
async fn api_put_read_status_requires_auth() {
    let (app, _state, _pool) = fixture().await;
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/read-status")
                .method("PUT")
                .header("content-type", "application/json")
                .body(Body::from(
                    serde_json::json!({ "book_uuid": "x", "status": "reading" }).to_string(),
                ))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn api_put_read_status_rejects_blank_uuid() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let res = app
        .oneshot(put_status_req(
            &token,
            serde_json::json!({ "book_uuid": "  ", "status": "reading" }),
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}

#[tokio::test]
async fn api_put_read_status_rejects_an_oversized_uuid() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let oversized = "u".repeat(omnibus_shared::BOOK_UUID_MAX_LEN + 1);
    let res = app
        .oneshot(put_status_req(
            &token,
            serde_json::json!({ "book_uuid": oversized, "status": "reading" }),
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}

#[tokio::test]
async fn api_put_read_status_returns_404_for_unknown_book() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let res = app
        .oneshot(put_status_req(
            &token,
            serde_json::json!({ "book_uuid": "no-such-book", "status": "finished" }),
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn api_read_status_round_trip_last_write_wins() {
    let (app, _state, pool) = fixture().await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    for status in ["reading", "finished"] {
        let res = app
            .clone()
            .oneshot(put_status_req(
                &token,
                serde_json::json!({ "book_uuid": uuid, "status": status }),
            ))
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::OK);
    }

    let res = app
        .oneshot(get_with_bearer(&format!("/api/read-status/{uuid}"), &token))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    let rec: Option<ReadStatusRecord> = serde_json::from_slice(&bytes).unwrap();
    let rec = rec.unwrap();
    assert_eq!(rec.status, ReadStatus::Finished);
    assert!(rec.finished_at.is_some());
}

#[tokio::test]
async fn api_get_read_status_returns_null_when_unset() {
    let (app, _state, pool) = fixture().await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    let res = app
        .oneshot(get_with_bearer(&format!("/api/read-status/{uuid}"), &token))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    let rec: Option<ReadStatusRecord> = serde_json::from_slice(&bytes).unwrap();
    assert!(rec.is_none());
}

#[tokio::test]
async fn api_read_status_is_isolated_per_user() {
    let (app, _state, pool) = fixture().await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let alice = auth_test_support::create_user(&pool, "alice").await;
    let alice_token = auth_test_support::bearer_token(&pool, alice.id).await;
    let bob = auth_test_support::create_user(&pool, "bob").await;
    let bob_token = auth_test_support::bearer_token(&pool, bob.id).await;

    app.clone()
        .oneshot(put_status_req(
            &alice_token,
            serde_json::json!({ "book_uuid": uuid, "status": "finished" }),
        ))
        .await
        .unwrap();

    let res = app
        .oneshot(get_with_bearer(
            &format!("/api/read-status/{uuid}"),
            &bob_token,
        ))
        .await
        .unwrap();
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    let rec: Option<ReadStatusRecord> = serde_json::from_slice(&bytes).unwrap();
    assert!(rec.is_none(), "bob sees no read state from alice");
}

#[tokio::test]
async fn api_get_read_status_returns_500_on_db_failure() {
    let (app, _state, pool) = fixture().await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let alice = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, alice.id).await;
    sqlx::query("DROP TABLE book_read_status")
        .execute(&pool)
        .await
        .unwrap();

    let res = app
        .oneshot(get_with_bearer(&format!("/api/read-status/{uuid}"), &token))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
}

/// A late-2023 anchor, safely in the past.
const T: i64 = 1_700_000_000;

/// `(app, pool, user id, token, book uuid)` for one reader and one book.
async fn reader_with_book() -> (axum::Router, sqlx::SqlitePool, i64, String, String) {
    let (app, _state, pool) = fixture().await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    (app, pool, user.id, token, uuid)
}

async fn put(app: &axum::Router, token: &str, body: serde_json::Value) -> axum::response::Response {
    app.clone()
        .oneshot(put_status_req(token, body))
        .await
        .unwrap()
}

async fn record_of(app: &axum::Router, token: &str, uuid: &str) -> serde_json::Value {
    let res = app
        .clone()
        .oneshot(get_with_bearer(&format!("/api/read-status/{uuid}"), token))
        .await
        .unwrap();
    body_json(res).await
}

async fn reads_of(app: &axum::Router, token: &str, uuid: &str) -> Vec<ReadingAttempt> {
    let res = app
        .clone()
        .oneshot(get_with_bearer(
            &format!("/api/read-status/{uuid}/reads"),
            token,
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    body_json(res).await
}

async fn session(pool: &sqlx::SqlitePool, user: i64, uuid: &str, started_at: i64, secs: i64) {
    let report = omnibus_shared::SessionReport {
        book_uuid: uuid.to_owned(),
        format: omnibus_shared::ProgressFormat::Epub,
        started_at,
        ended_at: started_at + secs,
        progress_units: secs,
        device_id: None,
        client_id: None,
        utc_offset_minutes: None,
        time_zone: None,
        read_client_id: None,
    };
    omnibus_db::progress::record_session(pool, user, &report)
        .await
        .unwrap();
}

#[tokio::test]
async fn put_read_status_round_trips_every_legacy_status() {
    let (app, _pool, _user, token, uuid) = reader_with_book().await;

    for status in ["reading", "finished", "unread"] {
        let res = put(
            &app,
            &token,
            serde_json::json!({ "book_uuid": uuid, "status": status }),
        )
        .await;
        assert_eq!(res.status(), StatusCode::OK);
        let rec: ReadStatusRecord = body_json(res).await;
        assert_eq!(rec.status.as_str(), status);
        assert_eq!(record_of(&app, &token, &uuid).await["status"], status);
    }
}

#[tokio::test]
async fn get_read_status_reports_legacy_reading_for_a_dnf_book() {
    let (app, _pool, _user, token, uuid) = reader_with_book().await;
    put(
        &app,
        &token,
        serde_json::json!({ "book_uuid": uuid, "reading_status": "dnf" }),
    )
    .await;

    let rec = record_of(&app, &token, &uuid).await;

    assert_eq!(rec["status"], "reading");
    assert_eq!(rec["reading_status"], "dnf");
    // An older client's strict three-value enum still decodes it.
    let legacy: ReadStatus = serde_json::from_value(rec["status"].clone()).unwrap();
    assert_eq!(legacy, ReadStatus::Reading);
}

#[tokio::test]
async fn put_read_status_prefers_reading_status() {
    let (app, _pool, _user, token, uuid) = reader_with_book().await;

    let res = put(
        &app,
        &token,
        serde_json::json!({ "book_uuid": uuid, "status": "unread", "reading_status": "want_to_read" }),
    )
    .await;

    let rec: ReadStatusRecord = body_json(res).await;
    assert_eq!(rec.reading_status, ReadingStatus::WantToRead);
    assert_eq!(rec.status, ReadStatus::Unread);
}

#[tokio::test]
async fn put_read_status_applies_the_finished_rule_for_a_legacy_finished() {
    let (app, _pool, _user, token, uuid) = reader_with_book().await;
    let finished = serde_json::json!({ "book_uuid": uuid, "status": "finished" });

    put(&app, &token, finished.clone()).await;
    put(&app, &token, finished).await;

    let reads = reads_of(&app, &token, &uuid).await;
    assert_eq!(reads.len(), 1);
    assert_eq!(reads[0].outcome, ReadOutcome::Finished);
}

#[tokio::test]
async fn put_read_status_rejects_a_body_with_neither_field() {
    let (app, _pool, _user, token, uuid) = reader_with_book().await;

    let res = put(&app, &token, serde_json::json!({ "book_uuid": uuid })).await;

    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}

#[tokio::test]
async fn put_read_status_keeps_the_client_time_of_a_finish() {
    let (app, _pool, _user, token, uuid) = reader_with_book().await;

    let res = put(
        &app,
        &token,
        serde_json::json!({ "book_uuid": uuid, "reading_status": "finished", "at": T }),
    )
    .await;

    let rec: ReadStatusRecord = body_json(res).await;
    assert_eq!(rec.finished_at, Some(T));
}

#[tokio::test]
async fn put_read_status_finish_dated_before_a_read_positions_opened_records_it_first() {
    let (app, pool, user, token, uuid) = reader_with_book().await;
    for (percent, at) in [(10, T + 500), (20, T + 600)] {
        let update = omnibus_shared::ProgressUpdate {
            book_uuid: uuid.clone(),
            format: omnibus_shared::ProgressFormat::Epub,
            epub_cfi: None,
            audio_position_seconds: None,
            progress_percent: Some(percent),
            kobo_location: None,
            book_file_id: None,
            client_updated_at: Some(at),
            read_client_id: None,
        };
        omnibus_db::progress::upsert_progress(&pool, user, &update)
            .await
            .unwrap();
    }

    let res = put(
        &app,
        &token,
        serde_json::json!({ "book_uuid": uuid, "reading_status": "finished", "at": T + 200 }),
    )
    .await;

    let rec: ReadStatusRecord = body_json(res).await;
    assert_eq!(rec.reading_status, ReadingStatus::Rereading);
    let shape: Vec<_> = reads_of(&app, &token, &uuid)
        .await
        .iter()
        .map(|r| (r.number, r.outcome, r.ended_at))
        .collect();
    assert_eq!(
        shape,
        vec![
            (2, ReadOutcome::Open, None),
            (1, ReadOutcome::Finished, Some(T + 200)),
        ]
    );
}

#[tokio::test]
async fn get_reads_lists_newest_first() {
    let (app, _pool, _user, token, uuid) = reader_with_book().await;
    put(
        &app,
        &token,
        serde_json::json!({ "book_uuid": uuid, "status": "finished", "at": T }),
    )
    .await;
    put(
        &app,
        &token,
        serde_json::json!({ "book_uuid": uuid, "status": "reading" }),
    )
    .await;

    let reads = reads_of(&app, &token, &uuid).await;

    let shape: Vec<(i64, ReadOutcome)> = reads.iter().map(|r| (r.number, r.outcome)).collect();
    assert_eq!(
        shape,
        vec![(2, ReadOutcome::Open), (1, ReadOutcome::Finished)]
    );
}

#[tokio::test]
async fn get_reads_returns_404_for_unknown_book() {
    let (app, _pool, _user, token, _uuid) = reader_with_book().await;

    let res = app
        .oneshot(get_with_bearer(
            "/api/read-status/no-such-book/reads",
            &token,
        ))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn get_reads_requires_auth() {
    let (app, _pool, _user, _token, uuid) = reader_with_book().await;

    let res = app
        .oneshot(get_anon(&format!("/api/read-status/{uuid}/reads")))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn get_reads_returns_500_when_the_reads_table_is_gone() {
    let (app, pool, _user, token, uuid) = reader_with_book().await;
    sqlx::query("DROP TABLE reading_attempts")
        .execute(&pool)
        .await
        .unwrap();

    let res = app
        .oneshot(get_with_bearer(
            &format!("/api/read-status/{uuid}/reads"),
            &token,
        ))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
}

#[tokio::test]
async fn get_read_sessions_lists_newest_first() {
    let (app, pool, user, token, uuid) = reader_with_book().await;
    put(
        &app,
        &token,
        serde_json::json!({ "book_uuid": uuid, "status": "reading", "at": T }),
    )
    .await;
    session(&pool, user, &uuid, T + 10, 600).await;
    session(&pool, user, &uuid, T + 3_000, 600).await;
    let read = reads_of(&app, &token, &uuid).await.remove(0);

    let res = app
        .oneshot(get_with_bearer(
            &format!("/api/reads/{}/sessions", read.id),
            &token,
        ))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::OK);
    let entries: Vec<SessionLogEntry> = body_json(res).await;
    let starts: Vec<i64> = entries.iter().map(|e| e.started_at).collect();
    assert_eq!(starts, vec![T + 3_000, T + 10]);
}

#[tokio::test]
async fn get_read_sessions_returns_404_for_another_readers_read() {
    let (app, pool, _user, token, uuid) = reader_with_book().await;
    put(
        &app,
        &token,
        serde_json::json!({ "book_uuid": uuid, "status": "finished" }),
    )
    .await;
    let read = reads_of(&app, &token, &uuid).await.remove(0);
    let bob = auth_test_support::create_user(&pool, "bob").await;
    let bob_token = auth_test_support::bearer_token(&pool, bob.id).await;

    let res = app
        .oneshot(get_with_bearer(
            &format!("/api/reads/{}/sessions", read.id),
            &bob_token,
        ))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn delete_read_answers_204_for_replayed_and_unknown() {
    let (app, _pool, _user, token, uuid) = reader_with_book().await;
    put(
        &app,
        &token,
        serde_json::json!({ "book_uuid": uuid, "status": "finished" }),
    )
    .await;
    let read = reads_of(&app, &token, &uuid).await.remove(0);
    let uri = format!("/api/reads/{}", read.id);

    for target in [uri.as_str(), uri.as_str(), "/api/reads/99999"] {
        let res = app
            .clone()
            .oneshot(request("DELETE", target, Some(&token), None))
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::NO_CONTENT, "{target}");
    }
    assert!(reads_of(&app, &token, &uuid).await.is_empty());
    assert_eq!(
        record_of(&app, &token, &uuid).await["reading_status"],
        "unread"
    );
}

#[tokio::test]
async fn delete_read_by_client_id_answers_204() {
    let (app, _pool, _user, token, uuid) = reader_with_book().await;
    put(
        &app,
        &token,
        serde_json::json!({ "book_uuid": uuid, "reading_status": "reading", "read_client_id": "h1" }),
    )
    .await;

    for _ in 0..2 {
        let res = app
            .clone()
            .oneshot(request(
                "DELETE",
                "/api/reads/client/h1",
                Some(&token),
                None,
            ))
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::NO_CONTENT);
    }
    assert!(reads_of(&app, &token, &uuid).await.is_empty());
}

#[tokio::test]
async fn delete_read_by_client_id_rejects_an_oversized_handle() {
    let (app, _pool, _user, token, _uuid) = reader_with_book().await;
    let uri = format!("/api/reads/client/{}", "h".repeat(65));

    let res = app
        .oneshot(request("DELETE", &uri, Some(&token), None))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}

#[tokio::test]
async fn delete_read_leaves_another_readers_read() {
    let (app, pool, _user, token, uuid) = reader_with_book().await;
    put(
        &app,
        &token,
        serde_json::json!({ "book_uuid": uuid, "status": "finished" }),
    )
    .await;
    let read = reads_of(&app, &token, &uuid).await.remove(0);
    let bob = auth_test_support::create_user(&pool, "bob").await;
    let bob_token = auth_test_support::bearer_token(&pool, bob.id).await;

    let res = app
        .clone()
        .oneshot(request(
            "DELETE",
            &format!("/api/reads/{}", read.id),
            Some(&bob_token),
            None,
        ))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    assert_eq!(reads_of(&app, &token, &uuid).await.len(), 1);
}

#[tokio::test]
async fn delete_read_requires_auth() {
    let (app, _pool, _user, _token, _uuid) = reader_with_book().await;

    let res = app
        .oneshot(request("DELETE", "/api/reads/1", None, None))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::UNAUTHORIZED);
}
