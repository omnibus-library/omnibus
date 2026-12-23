use omnibus_shared::{DeviceKind, ReadOutcome, ReadStatusRecord};
use sqlx::SqlitePool;

use super::*;
use crate::init_db;
use crate::test_support::{seed_synced_ebook, seed_user};

const MISSING: &str = "99999999-9999-9999-9999-999999999999";
const T: i64 = 1_700_000_000;

/// A reader, a book and one Kobo already delivered the book: `(pool, user, uuid, device)`.
async fn seeded() -> (SqlitePool, i64, String, i64) {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "kobo-reader").await;
    let uuid = seed_synced_ebook(&pool, "dune.epub", "Dune", "Herbert").await;
    let device = add_kobo(&pool, user, "Kobo A", &uuid).await;
    (pool, user, uuid, device)
}

/// A Kobo of `user` holding `uuid`, delivered the state as of `T`.
async fn add_kobo(pool: &SqlitePool, user: i64, name: &str, uuid: &str) -> i64 {
    let device = crate::kobo_devices::create_device(pool, user, name, DeviceKind::Kobo)
        .await
        .unwrap();
    sqlx::query("INSERT INTO kobo_books_sync (device_id, book_uuid, synced_at) VALUES (?, ?, ?)")
        .bind(device.id)
        .bind(uuid)
        .bind(T)
        .execute(pool)
        .await
        .unwrap();
    device.id
}

fn report(device_id: i64, status: Option<KoboStatus>, at: i64, n: Option<i64>) -> StatusReport {
    StatusReport {
        device_id,
        status,
        status_at: Some(at),
        at,
        times_started: n,
        last_started: None,
    }
}

async fn apply(pool: &SqlitePool, user: i64, uuid: &str, report: &StatusReport) {
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    apply_status_tx(&mut tx, user, uuid, report).await.unwrap();
    if let Some(n) = report.times_started {
        store_times_started_tx(&mut tx, report.device_id, uuid, n)
            .await
            .unwrap();
    }
    tx.commit().await.unwrap();
}

async fn summary(pool: &SqlitePool, user: i64, uuid: &str) -> ReadStatusRecord {
    read_status::get_read_status(pool, user, uuid)
        .await
        .unwrap()
        .unwrap()
}

async fn outcomes(pool: &SqlitePool, user: i64, uuid: &str) -> Vec<ReadOutcome> {
    let mut reads = read_status::list_reads(pool, user, uuid).await.unwrap();
    reads.sort_by_key(|r| r.number);
    reads.into_iter().map(|r| r.outcome).collect()
}

#[tokio::test]
async fn apply_status_tx_finishes_the_book_on_finished() {
    let (pool, user, uuid, device) = seeded().await;

    apply(
        &pool,
        user,
        &uuid,
        &report(device, Some(KoboStatus::Finished), T, None),
    )
    .await;

    let record = summary(&pool, user, &uuid).await;
    assert_eq!(record.reading_status, ReadingStatus::Finished);
    assert_eq!(record.finished_at, Some(T));
}

#[tokio::test]
async fn apply_status_tx_writes_nothing_for_reading_or_ready_to_read() {
    let (pool, user, uuid, device) = seeded().await;

    apply(
        &pool,
        user,
        &uuid,
        &report(device, Some(KoboStatus::Reading), T, Some(1)),
    )
    .await;
    let ready = report(device, Some(KoboStatus::ReadyToRead), T + 100, None);
    apply(&pool, user, &uuid, &ready).await;

    assert!(read_status::get_read_status(&pool, user, &uuid)
        .await
        .unwrap()
        .is_none());
}

#[tokio::test]
async fn apply_status_tx_opens_an_empty_reread_when_the_devices_count_rises() {
    let (pool, user, uuid, device) = seeded().await;
    apply(
        &pool,
        user,
        &uuid,
        &report(device, Some(KoboStatus::Finished), T, Some(1)),
    )
    .await;

    let restart = StatusReport {
        status_at: None,
        ..report(device, Some(KoboStatus::ReadyToRead), T + 500, Some(2))
    };
    apply(&pool, user, &uuid, &restart).await;

    let record = summary(&pool, user, &uuid).await;
    assert_eq!(
        (record.reading_status, record.started_at),
        (ReadingStatus::Rereading, Some(T + 500))
    );
    // Nothing read in it yet: a switch back to Finished removes it.
    read_status::set_read_status(
        &pool,
        user,
        &SetReadStatus::new(uuid.clone(), ReadingStatus::Finished),
    )
    .await
    .unwrap();
    assert_eq!(
        outcomes(&pool, user, &uuid).await,
        vec![ReadOutcome::Finished]
    );
}

#[tokio::test]
async fn apply_status_tx_records_one_finished_read_for_finished_with_a_risen_count() {
    let (pool, user, uuid, device) = seeded().await;
    apply(
        &pool,
        user,
        &uuid,
        &report(device, Some(KoboStatus::Finished), T, Some(1)),
    )
    .await;

    let reread = StatusReport {
        last_started: Some(T + 1_000),
        ..report(device, Some(KoboStatus::Finished), T + 9_000, Some(2))
    };
    apply(&pool, user, &uuid, &reread).await;

    let record = summary(&pool, user, &uuid).await;
    assert_eq!(
        (record.reading_status, record.finished_at),
        (ReadingStatus::Finished, Some(T + 9_000))
    );
    let reads = read_status::list_reads(&pool, user, &uuid).await.unwrap();
    let spans: Vec<_> = reads.iter().map(|r| (r.started_at, r.ended_at)).collect();
    assert_eq!(
        spans,
        vec![(Some(T + 1_000), Some(T + 9_000)), (None, Some(T))]
    );
}

#[tokio::test]
async fn apply_status_tx_keys_the_count_per_device() {
    let (pool, user, uuid, a) = seeded().await;
    let b = add_kobo(&pool, user, "Kobo B", &uuid).await;
    apply(
        &pool,
        user,
        &uuid,
        &report(b, Some(KoboStatus::Finished), T, Some(1)),
    )
    .await;
    apply(
        &pool,
        user,
        &uuid,
        &report(a, Some(KoboStatus::Finished), T, Some(3)),
    )
    .await;

    // Kobo B rereads offline: its own count goes 1 -> 2, still below Kobo A's.
    let reread = report(b, Some(KoboStatus::Finished), T + 5_000, Some(2));
    apply(&pool, user, &uuid, &reread).await;

    assert_eq!(
        outcomes(&pool, user, &uuid).await,
        vec![ReadOutcome::Finished, ReadOutcome::Finished]
    );
}

#[tokio::test]
async fn apply_status_tx_returns_book_not_found_for_an_unknown_uuid() {
    let (pool, user, _uuid, device) = seeded().await;
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();

    let err = apply_status_tx(&mut tx, user, MISSING, &report(device, None, 1, None))
        .await
        .unwrap_err();

    assert!(matches!(err, ReadStatusError::BookNotFound), "{err:?}");
}

#[tokio::test]
async fn store_times_started_tx_keeps_the_devices_last_count() {
    let (pool, _user, uuid, device) = seeded().await;
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();

    assert!(store_times_started_tx(&mut tx, device, &uuid, 3)
        .await
        .unwrap());
    assert!(store_times_started_tx(&mut tx, device, &uuid, 1)
        .await
        .unwrap());

    let stored = stored_times_started(&mut tx, device, &uuid, &uuid)
        .await
        .unwrap();
    assert_eq!(stored, Some(1));
}

#[tokio::test]
async fn store_times_started_tx_stores_nothing_for_a_book_never_delivered() {
    let (pool, _user, _uuid, device) = seeded().await;
    let other = seed_synced_ebook(&pool, "emma.epub", "Emma", "Austen").await;
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();

    assert!(!store_times_started_tx(&mut tx, device, &other, 2)
        .await
        .unwrap());
}

#[tokio::test]
async fn store_times_started_tx_returns_book_not_found_for_an_unknown_uuid() {
    let (pool, _user, _uuid, device) = seeded().await;
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();

    let err = store_times_started_tx(&mut tx, device, MISSING, 1)
        .await
        .unwrap_err();

    assert!(matches!(err, ReadStatusError::BookNotFound), "{err:?}");
}

#[test]
fn reread_evidence_weighs_the_devices_count_start_time_and_delivery() {
    let reading = |at, n| report(1, Some(KoboStatus::Reading), at, n);
    let facts = |stored, delivered| FinishFacts {
        ended_at: Some(100),
        stored_count: stored,
        delivered,
    };
    let started = |t| StatusReport {
        last_started: Some(t),
        ..reading(150, None)
    };
    let cases = [
        (
            "count rose",
            reading(50, Some(2)),
            facts(Some(1), false),
            Some(None),
        ),
        (
            "count unchanged",
            reading(150, Some(1)),
            facts(Some(1), true),
            None,
        ),
        (
            "first count",
            reading(50, Some(5)),
            facts(None, false),
            None,
        ),
        (
            "started after",
            started(120),
            facts(None, false),
            Some(Some(120)),
        ),
        ("started before", started(80), facts(None, true), None),
        (
            "dated, delivered",
            reading(150, None),
            facts(None, true),
            Some(Some(150)),
        ),
        (
            "dated, not delivered",
            reading(150, None),
            facts(None, false),
            None,
        ),
        ("dated, before", reading(90, None), facts(None, true), None),
        (
            "ready to read",
            report(1, Some(KoboStatus::ReadyToRead), 150, None),
            facts(None, true),
            None,
        ),
    ];
    for (name, report, facts, want) in cases {
        assert_eq!(reread_evidence(&report, &facts), want, "{name}");
    }
    let undated = FinishFacts {
        ended_at: None,
        ..facts(None, true)
    };
    assert_eq!(reread_evidence(&reading(150, None), &undated), None);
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
