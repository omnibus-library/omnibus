//! The six statuses over the Kobo wire: what each sends to the device, and which of
//! a device's `StatusInfo` tokens may change one. Only `Finished` sets a status;
//! positions open reads, and a rising start count or a `Reading` dated after the
//! finish reopens a finished book.

use axum::{body::Body, http::Request};
use omnibus_db::{self as db, test_support::seed_synced_ebook};
use omnibus_shared::{
    ProgressFormat, ProgressUpdate, ReadOrigin, ReadOutcome, ReadStatusRecord, ReadingStatus,
    SetReadStatus,
};
use serde_json::{json, Value};
use sqlx::SqlitePool;
use tower::ServiceExt;

use super::{body_json, fixture, get, opt_in, state_put};

fn now() -> i64 {
    time::OffsetDateTime::now_utc().unix_timestamp()
}

/// `epoch` as the RFC 3339 stamp a Kobo sends.
fn stamp(epoch: i64) -> String {
    time::OffsetDateTime::from_unix_timestamp(epoch)
        .unwrap()
        .format(&time::format_description::well_known::Rfc3339)
        .unwrap()
}

/// The reader chooses `status` on the web, now.
async fn choose(pool: &SqlitePool, uid: i64, uuid: &str, status: ReadingStatus) {
    choose_at(pool, uid, uuid, status, now()).await;
}

/// The reader chooses `status` on the web at `at`.
async fn choose_at(pool: &SqlitePool, uid: i64, uuid: &str, status: ReadingStatus, at: i64) {
    let update = SetReadStatus {
        at: Some(at),
        ..SetReadStatus::new(uuid, status)
    };
    db::read_status::set_read_status(pool, uid, &update)
        .await
        .unwrap();
}

/// A web position of `percent` on `uuid`, now.
async fn web_position(pool: &SqlitePool, uid: i64, uuid: &str, percent: i64) {
    web_position_at(pool, uid, uuid, percent, now()).await;
}

/// A web position of `percent` on `uuid` at `at`.
async fn web_position_at(pool: &SqlitePool, uid: i64, uuid: &str, percent: i64, at: i64) {
    let update = ProgressUpdate {
        book_uuid: uuid.to_owned(),
        format: ProgressFormat::Epub,
        epub_cfi: None,
        audio_position_seconds: None,
        progress_percent: Some(percent),
        kobo_location: None,
        book_file_id: None,
        client_updated_at: Some(at),
        read_client_id: None,
    };
    db::progress::upsert_progress(pool, uid, &update)
        .await
        .unwrap();
}

/// PUT one `ReadingStates` entry for `uuid` and assert the device was told it landed.
async fn kobo_put(app: &axum::Router, token: &str, uuid: &str, entry: Value) {
    let body = json!({ "ReadingStates": [entry] });
    let res = app
        .clone()
        .oneshot(state_put(token, uuid, body))
        .await
        .unwrap();
    assert_eq!(body_json(res).await["RequestResult"], "Success");
}

async fn summary(pool: &SqlitePool, uid: i64, uuid: &str) -> ReadStatusRecord {
    db::read_status::get_read_status(pool, uid, uuid)
        .await
        .unwrap()
        .unwrap()
}

/// Each read's outcome and origin, oldest first.
async fn reads(pool: &SqlitePool, uid: i64, uuid: &str) -> Vec<(ReadOutcome, ReadOrigin)> {
    let mut reads = db::read_status::list_reads(pool, uid, uuid).await.unwrap();
    reads.sort_by_key(|r| r.number);
    reads.into_iter().map(|r| (r.outcome, r.origin)).collect()
}

/// A book the reader finished on the web well before now, with the Kobo's position
/// row in place (so a start count has somewhere to be kept).
async fn finished_book(app: &axum::Router, pool: &SqlitePool, token: &str, uid: i64) -> String {
    let uuid = seed_synced_ebook(pool, "dune.epub", "Dune", "Herbert").await;
    let at = now() - 5_000;
    kobo_put(
        app,
        token,
        &uuid,
        json!({ "CurrentBookmark": { "ProgressPercent": 99, "LastModified": stamp(at) } }),
    )
    .await;
    choose_at(pool, uid, &uuid, ReadingStatus::Finished, at).await;
    uuid
}

#[tokio::test]
async fn library_sync_maps_each_status_to_the_kobo_vocabulary() {
    let (app, pool, token, uid) = fixture().await;
    let cases = [
        (ReadingStatus::Unread, "ReadyToRead"),
        (ReadingStatus::WantToRead, "ReadyToRead"),
        (ReadingStatus::Reading, "Reading"),
        (ReadingStatus::Rereading, "Reading"),
        (ReadingStatus::Finished, "Finished"),
        (ReadingStatus::Dnf, "Reading"),
    ];
    let mut expected = std::collections::HashMap::new();
    for (status, token_out) in cases {
        let file = format!("{}.epub", status.as_str());
        let uuid = seed_synced_ebook(&pool, &file, status.as_str(), "Author").await;
        if status == ReadingStatus::Rereading {
            choose(&pool, uid, &uuid, ReadingStatus::Finished).await;
        }
        if status == ReadingStatus::Dnf {
            web_position(&pool, uid, &uuid, 37).await;
        }
        choose(&pool, uid, &uuid, status).await;
        expected.insert(uuid, (status, token_out));
    }
    let uuids: Vec<String> = expected.keys().cloned().collect();
    opt_in(&pool, uid, &uuids).await;

    let res = app
        .oneshot(get(format!("/kobo/{token}/v1/library/sync")))
        .await
        .unwrap();

    let items = body_json(res).await;
    let items = items.as_array().unwrap();
    assert_eq!(items.len(), expected.len());
    for item in items {
        let state: &Value = &item["NewEntitlement"]["ReadingState"];
        let uuid = state["EntitlementId"].as_str().unwrap();
        let (status, token_out) = expected[uuid];
        let stored = db::read_status::get_read_status(&pool, uid, uuid)
            .await
            .unwrap()
            .map_or(ReadingStatus::Unread, |r| r.reading_status);
        assert_eq!(stored, status, "seeded {}", status.as_str());
        assert_eq!(
            state["StatusInfo"]["Status"],
            token_out,
            "{}",
            status.as_str()
        );
        if status == ReadingStatus::Dnf {
            // Sent as Reading so the device keeps its bookmark.
            assert_eq!(state["CurrentBookmark"]["ProgressPercent"], 37);
        }
    }
}

#[tokio::test]
async fn kobo_reading_echo_leaves_dnf() {
    let (app, pool, token, uid) = fixture().await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    let at = now() - 100;
    web_position_at(&pool, uid, &uuid, 37, at).await;
    choose(&pool, uid, &uuid, ReadingStatus::Dnf).await;

    kobo_put(
        &app,
        &token,
        &uuid,
        json!({
            "StatusInfo": { "Status": "Reading", "LastModified": stamp(now()) },
            "CurrentBookmark": { "ProgressPercent": 37, "LastModified": stamp(at) }
        }),
    )
    .await;

    assert_eq!(
        summary(&pool, uid, &uuid).await.reading_status,
        ReadingStatus::Dnf
    );
}

#[tokio::test]
async fn kobo_ready_to_read_leaves_want_to_read() {
    let (app, pool, token, uid) = fixture().await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    choose_at(&pool, uid, &uuid, ReadingStatus::WantToRead, now() - 100).await;

    kobo_put(
        &app,
        &token,
        &uuid,
        json!({ "StatusInfo": { "Status": "ReadyToRead", "LastModified": stamp(now()) } }),
    )
    .await;

    let record = summary(&pool, uid, &uuid).await;
    assert_eq!(record.reading_status, ReadingStatus::WantToRead);
    assert_eq!(record.read_count, 0);
}

#[tokio::test]
async fn kobo_ready_to_read_leaves_finished() {
    let (app, pool, token, uid) = fixture().await;
    let uuid = finished_book(&app, &pool, &token, uid).await;

    kobo_put(
        &app,
        &token,
        &uuid,
        json!({ "StatusInfo": { "Status": "ReadyToRead", "LastModified": stamp(now()) } }),
    )
    .await;

    assert_eq!(
        summary(&pool, uid, &uuid).await.reading_status,
        ReadingStatus::Finished
    );
}

#[tokio::test]
async fn kobo_reading_want_to_read_book_opens_read() {
    let (app, pool, token, uid) = fixture().await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    choose_at(&pool, uid, &uuid, ReadingStatus::WantToRead, now() - 100).await;

    kobo_put(
        &app,
        &token,
        &uuid,
        json!({
            "StatusInfo": { "Status": "Reading", "LastModified": stamp(now()) },
            "CurrentBookmark": { "ProgressPercent": 4, "LastModified": stamp(now()) }
        }),
    )
    .await;

    assert_eq!(
        summary(&pool, uid, &uuid).await.reading_status,
        ReadingStatus::Reading
    );
    assert_eq!(
        reads(&pool, uid, &uuid).await,
        vec![(ReadOutcome::Open, ReadOrigin::Kobo)]
    );
}

#[tokio::test]
async fn kobo_finished_closes_reread() {
    let (app, pool, token, uid) = fixture().await;
    let uuid = finished_book(&app, &pool, &token, uid).await;
    choose_at(&pool, uid, &uuid, ReadingStatus::Reading, now() - 500).await;
    // Read forward from the start, so the reread has reading in it.
    for (percent, at) in [(1, now() - 450), (30, now() - 400)] {
        let bookmark = json!({ "ProgressPercent": percent, "LastModified": stamp(at) });
        kobo_put(&app, &token, &uuid, json!({ "CurrentBookmark": bookmark })).await;
    }

    let at = now() - 10;
    kobo_put(
        &app,
        &token,
        &uuid,
        json!({ "StatusInfo": { "Status": "Finished", "LastModified": stamp(at) } }),
    )
    .await;

    let record = summary(&pool, uid, &uuid).await;
    assert_eq!(record.reading_status, ReadingStatus::Finished);
    assert_eq!(record.finished_at, Some(at));
    let outcomes: Vec<_> = reads(&pool, uid, &uuid)
        .await
        .into_iter()
        .map(|r| r.0)
        .collect();
    assert_eq!(outcomes, vec![ReadOutcome::Finished, ReadOutcome::Finished]);
}

#[tokio::test]
async fn kobo_finished_echo_adds_no_read() {
    let (app, pool, token, uid) = fixture().await;
    let uuid = finished_book(&app, &pool, &token, uid).await;
    let before = summary(&pool, uid, &uuid).await;

    kobo_put(
        &app,
        &token,
        &uuid,
        json!({ "StatusInfo": { "Status": "Finished", "LastModified": stamp(now() - 5) } }),
    )
    .await;

    let after = summary(&pool, uid, &uuid).await;
    assert_eq!(
        (after.reading_status, after.read_count, after.updated_at),
        (ReadingStatus::Finished, 1, before.updated_at)
    );
}

#[tokio::test]
async fn kobo_stale_finished_leaves_a_newer_reread_open() {
    let (app, pool, token, uid) = fixture().await;
    let uuid = finished_book(&app, &pool, &token, uid).await;
    choose_at(&pool, uid, &uuid, ReadingStatus::Reading, now() - 100).await;

    kobo_put(
        &app,
        &token,
        &uuid,
        json!({ "StatusInfo": { "Status": "Finished", "LastModified": stamp(now() - 900) } }),
    )
    .await;

    assert_eq!(
        summary(&pool, uid, &uuid).await.reading_status,
        ReadingStatus::Rereading
    );
}

#[tokio::test]
async fn kobo_higher_times_started_opens_reread() {
    let (app, pool, token, uid) = fixture().await;
    let uuid = finished_book(&app, &pool, &token, uid).await;
    let first = json!({ "StatusInfo": { "Status": "Finished", "TimesStartedReading": 1 } });
    kobo_put(&app, &token, &uuid, first).await;

    // No status clock, so only the count can say the book started again.
    let restarted = json!({ "StatusInfo": { "Status": "Reading", "TimesStartedReading": 2 } });
    kobo_put(&app, &token, &uuid, restarted).await;

    assert_eq!(
        summary(&pool, uid, &uuid).await.reading_status,
        ReadingStatus::Rereading
    );
    assert_eq!(
        reads(&pool, uid, &uuid).await.last(),
        Some(&(ReadOutcome::Open, ReadOrigin::Kobo))
    );
}

#[tokio::test]
async fn kobo_first_times_started_is_not_a_reread() {
    let (app, pool, token, uid) = fixture().await;
    let uuid = finished_book(&app, &pool, &token, uid).await;

    let first = json!({ "StatusInfo": { "Status": "Reading", "TimesStartedReading": 3 } });
    kobo_put(&app, &token, &uuid, first).await;

    assert_eq!(
        summary(&pool, uid, &uuid).await.reading_status,
        ReadingStatus::Finished
    );
    let stored: Option<i64> = sqlx::query_scalar(
        "SELECT kobo_times_started_reading FROM reading_progress WHERE book_uuid = ?",
    )
    .bind(&uuid)
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(stored, Some(3));
}

#[tokio::test]
async fn kobo_reading_dated_after_the_finish_opens_reread() {
    let (app, pool, token, uid) = fixture().await;
    let uuid = finished_book(&app, &pool, &token, uid).await;

    let at = now() - 20;
    kobo_put(
        &app,
        &token,
        &uuid,
        json!({ "StatusInfo": { "Status": "Reading", "LastModified": stamp(at) } }),
    )
    .await;

    let record = summary(&pool, uid, &uuid).await;
    assert_eq!(record.reading_status, ReadingStatus::Rereading);
    assert_eq!(record.started_at, Some(at));
}

#[tokio::test]
async fn kobo_stale_reading_before_finish_opens_nothing() {
    let (app, pool, token, uid) = fixture().await;
    let uuid = finished_book(&app, &pool, &token, uid).await;

    kobo_put(
        &app,
        &token,
        &uuid,
        json!({ "StatusInfo": { "Status": "Reading", "LastModified": stamp(now() - 9_000) } }),
    )
    .await;

    let record = summary(&pool, uid, &uuid).await;
    assert_eq!(
        (record.reading_status, record.read_count),
        (ReadingStatus::Finished, 1)
    );
}

#[tokio::test]
async fn kobo_meaningful_session_on_dnf_book_opens_read() {
    let (app, pool, token, uid) = fixture().await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    choose_at(&pool, uid, &uuid, ReadingStatus::Dnf, now() - 1_000).await;
    let event = json!({
        "Events": [{
            "Id": "evt-dnf",
            "EventType": "LeaveContent",
            "Timestamp": stamp(now() - 10),
            "Metrics": { "SecondsRead": 600 },
            "Attributes": { "volumeid": uuid }
        }]
    });
    let request = Request::builder()
        .uri(format!("/kobo/{token}/v1/analytics/event"))
        .method("POST")
        .header("host", "omni.test")
        .header("content-type", "application/json")
        .body(Body::from(event.to_string()))
        .unwrap();

    let res = app.oneshot(request).await.unwrap();

    assert_eq!(body_json(res).await["Result"], "Success");
    assert_eq!(
        summary(&pool, uid, &uuid).await.reading_status,
        ReadingStatus::Reading
    );
    assert_eq!(
        reads(&pool, uid, &uuid).await,
        vec![
            (ReadOutcome::Dnf, ReadOrigin::Manual),
            (ReadOutcome::Open, ReadOrigin::Kobo)
        ]
    );
}
