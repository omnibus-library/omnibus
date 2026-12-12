use omnibus_shared::{ReadOutcome, ReadStatusRecord};
use sqlx::SqlitePool;

use super::*;
use crate::init_db;
use crate::test_support::{place_position, seed_synced_ebook, seed_user};

const MISSING: &str = "99999999-9999-9999-9999-999999999999";

async fn seeded() -> (SqlitePool, i64, String) {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "kobo-reader").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    (pool, user, uuid)
}

fn report(status: Option<KoboStatus>, at: i64, times_started: Option<i64>) -> StatusReport {
    StatusReport {
        status,
        status_at: Some(at),
        at,
        times_started,
    }
}

async fn apply(pool: &SqlitePool, user: i64, uuid: &str, report: &StatusReport) {
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    apply_status_tx(&mut tx, user, uuid, report).await.unwrap();
    tx.commit().await.unwrap();
}

async fn summary(pool: &SqlitePool, user: i64, uuid: &str) -> ReadStatusRecord {
    read_status::get_read_status(pool, user, uuid)
        .await
        .unwrap()
        .unwrap()
}

async fn store(pool: &SqlitePool, user: i64, uuid: &str, count: i64) -> bool {
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    let stored = store_times_started_tx(&mut tx, user, uuid, count)
        .await
        .unwrap();
    tx.commit().await.unwrap();
    stored
}

#[tokio::test]
async fn apply_status_tx_finishes_the_book_on_finished() {
    let (pool, user, uuid) = seeded().await;

    apply(
        &pool,
        user,
        &uuid,
        &report(Some(KoboStatus::Finished), 1_700_000_000, None),
    )
    .await;

    let record = summary(&pool, user, &uuid).await;
    assert_eq!(record.reading_status, ReadingStatus::Finished);
    assert_eq!(record.finished_at, Some(1_700_000_000));
}

#[tokio::test]
async fn apply_status_tx_writes_nothing_for_reading_or_ready_to_read() {
    let (pool, user, uuid) = seeded().await;

    apply(
        &pool,
        user,
        &uuid,
        &report(Some(KoboStatus::Reading), 1_700_000_000, Some(1)),
    )
    .await;
    apply(
        &pool,
        user,
        &uuid,
        &report(Some(KoboStatus::ReadyToRead), 1_700_000_100, None),
    )
    .await;

    assert!(read_status::get_read_status(&pool, user, &uuid)
        .await
        .unwrap()
        .is_none());
}

#[tokio::test]
async fn apply_status_tx_opens_a_reread_when_the_count_rises_past_the_stored_one() {
    let (pool, user, uuid) = seeded().await;
    place_position(&pool, user, &uuid, 100, 1_700_000_000).await;
    apply(
        &pool,
        user,
        &uuid,
        &report(Some(KoboStatus::Finished), 1_700_000_000, None),
    )
    .await;
    assert!(store(&pool, user, &uuid, 1).await);

    let restart = StatusReport {
        status_at: None,
        ..report(Some(KoboStatus::ReadyToRead), 1_700_000_500, Some(2))
    };
    apply(&pool, user, &uuid, &restart).await;

    let record = summary(&pool, user, &uuid).await;
    assert_eq!(record.reading_status, ReadingStatus::Rereading);
    let reads = read_status::list_reads(&pool, user, &uuid).await.unwrap();
    assert!(reads.iter().any(|r| r.outcome == ReadOutcome::Open));
}

#[tokio::test]
async fn apply_status_tx_returns_book_not_found_for_an_unknown_uuid() {
    let (pool, user, _uuid) = seeded().await;
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();

    let err = apply_status_tx(&mut tx, user, MISSING, &report(None, 1, None))
        .await
        .unwrap_err();

    assert!(matches!(err, ReadStatusError::BookNotFound), "{err:?}");
}

#[tokio::test]
async fn store_times_started_tx_keeps_the_highest_count_seen() {
    let (pool, user, uuid) = seeded().await;
    place_position(&pool, user, &uuid, 10, 1_700_000_000).await;

    assert!(store(&pool, user, &uuid, 3).await);
    assert!(store(&pool, user, &uuid, 1).await);

    let mut tx = pool.begin().await.unwrap();
    let stored = stored_times_started(&mut tx, user, &uuid).await.unwrap();
    assert_eq!(stored, Some(3));
}

#[tokio::test]
async fn store_times_started_tx_stores_nothing_without_a_position_row() {
    let (pool, user, uuid) = seeded().await;

    assert!(!store(&pool, user, &uuid, 2).await);
}

#[tokio::test]
async fn store_times_started_tx_returns_book_not_found_for_an_unknown_uuid() {
    let (pool, user, _uuid) = seeded().await;
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();

    let err = store_times_started_tx(&mut tx, user, MISSING, 1)
        .await
        .unwrap_err();

    assert!(matches!(err, ReadStatusError::BookNotFound), "{err:?}");
}

#[test]
fn reread_evidence_needs_a_stored_count_or_a_dated_finish() {
    let reading = |at, n| report(Some(KoboStatus::Reading), at, n);
    let cases = [
        (reading(50, Some(2)), Some(100), Some(1), true),
        (reading(50, Some(1)), Some(100), Some(1), false),
        (reading(50, Some(5)), Some(100), None, false),
        (reading(150, None), Some(100), None, true),
        (reading(150, None), None, None, false),
        (
            report(Some(KoboStatus::ReadyToRead), 150, None),
            Some(100),
            None,
            false,
        ),
    ];
    for (i, (report, finished_at, stored, want)) in cases.into_iter().enumerate() {
        assert_eq!(
            reread_evidence(&report, finished_at, stored),
            want,
            "case {i}"
        );
    }
}

#[test]
fn kobo_status_from_token_parses_the_three_device_tokens() {
    assert_eq!(
        KoboStatus::from_token("Finished"),
        Some(KoboStatus::Finished)
    );
    assert_eq!(KoboStatus::from_token("Reading"), Some(KoboStatus::Reading));
    assert_eq!(
        KoboStatus::from_token("ReadyToRead"),
        Some(KoboStatus::ReadyToRead)
    );
    assert_eq!(KoboStatus::from_token("Abandoned"), None);
}
