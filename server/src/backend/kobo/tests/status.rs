//! The six statuses over the Kobo wire: what each sends to the device, and which of
//! a device's `StatusInfo` tokens may change one.

use omnibus_db::{self as db, test_support::seed_synced_ebook};
use omnibus_shared::{ProgressFormat, ProgressUpdate, ReadingStatus, SetReadStatus};
use serde_json::Value;
use tower::ServiceExt;

use super::{body_json, fixture, get, opt_in};

/// The reader chooses `status` on the web, now.
async fn choose(pool: &sqlx::SqlitePool, uid: i64, uuid: &str, status: ReadingStatus) {
    db::read_status::set_read_status(pool, uid, &SetReadStatus::new(uuid, status))
        .await
        .unwrap();
}

/// A web position of `percent` on `uuid`.
async fn web_position(pool: &sqlx::SqlitePool, uid: i64, uuid: &str, percent: i64) {
    let update = ProgressUpdate {
        book_uuid: uuid.to_owned(),
        format: ProgressFormat::Epub,
        epub_cfi: None,
        audio_position_seconds: None,
        progress_percent: Some(percent),
        kobo_location: None,
        book_file_id: None,
        client_updated_at: None,
        read_client_id: None,
    };
    db::progress::upsert_progress(pool, uid, &update)
        .await
        .unwrap();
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
