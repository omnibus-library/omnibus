//! Reads across a merge: both books' reads land on the survivor and the status
//! is worked out from all of them, two open reads leave the later-started one
//! open, undo puts each book's reads and status back, and a delete by handle
//! still finds a read the merge moved.

use omnibus_shared::{ProgressFormat, ReadOrigin, ReadingStatus, SessionReport};

use crate::merge::{merge_books, undo_merge};
use crate::pool::init_db;
use crate::read_status::{choose_tx, delete_read, get_read_status, ReadRef};
use crate::test_support::{
    seed_synced_audiobook as seed_audiobook, seed_synced_ebook as seed_ebook, seed_user,
};

const T: i64 = 1_700_000_000;

async fn choose(pool: &sqlx::SqlitePool, user: i64, uuid: &str, status: ReadingStatus, at: i64) {
    choose_with(pool, user, uuid, status, at, None).await;
}

async fn choose_with(
    pool: &sqlx::SqlitePool,
    user: i64,
    uuid: &str,
    status: ReadingStatus,
    at: i64,
    handle: Option<&str>,
) {
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    choose_tx(&mut tx, user, uuid, status, at, handle, ReadOrigin::Manual)
        .await
        .unwrap();
    tx.commit().await.unwrap();
}

/// Ten minutes of reading starting at `at`, which puts reading in an open read.
async fn read_for_a_while(pool: &sqlx::SqlitePool, user: i64, uuid: &str, at: i64) {
    let report = SessionReport {
        book_uuid: uuid.to_owned(),
        format: ProgressFormat::Epub,
        started_at: at,
        ended_at: at + 600,
        progress_units: 600,
        device_id: None,
        client_id: None,
        utc_offset_minutes: None,
        time_zone: None,
        read_client_id: None,
    };
    crate::progress::record_session(pool, user, &report)
        .await
        .unwrap();
}

async fn status_of(pool: &sqlx::SqlitePool, user: i64, uuid: &str) -> ReadingStatus {
    get_read_status(pool, user, uuid)
        .await
        .unwrap()
        .map_or(ReadingStatus::Unread, |r| r.reading_status)
}

/// `(outcome, started_at)` of each non-deleted read on `uuid`, oldest id first.
async fn reads_on(pool: &sqlx::SqlitePool, uuid: &str) -> Vec<(Option<String>, Option<i64>)> {
    sqlx::query_as(
        "SELECT outcome, started_at FROM reading_attempts
          WHERE book_uuid = ? AND deleted_at IS NULL ORDER BY id",
    )
    .bind(uuid)
    .fetch_all(pool)
    .await
    .unwrap()
}

async fn two_books(pool: &sqlx::SqlitePool) -> (String, String) {
    let target = seed_ebook(pool, "A/Dracula.epub", "Dracula", "Bram Stoker").await;
    let source = seed_audiobook(pool, "B/Drakula.m4b", "Drakula", "Bram Stoker").await;
    (source, target)
}

#[tokio::test]
async fn merge_moves_reads_and_derives_rereading() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "reader").await;
    let (source, target) = two_books(&pool).await;
    choose(&pool, user, &source, ReadingStatus::Finished, T).await;
    choose(&pool, user, &target, ReadingStatus::Reading, T + 1_000).await;

    merge_books(&pool, &source, &target, Some(user))
        .await
        .unwrap();

    assert_eq!(reads_on(&pool, &target).await.len(), 2);
    assert_eq!(
        status_of(&pool, user, &target).await,
        ReadingStatus::Rereading
    );
}

#[tokio::test]
async fn undo_merge_restores_each_books_reads() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "reader").await;
    let (source, target) = two_books(&pool).await;
    choose(&pool, user, &source, ReadingStatus::Finished, T).await;
    choose(&pool, user, &target, ReadingStatus::Reading, T + 1_000).await;
    let out = merge_books(&pool, &source, &target, Some(user))
        .await
        .unwrap();

    undo_merge(&pool, out.merge_log_id).await.unwrap();

    assert_eq!(
        reads_on(&pool, &source).await,
        vec![(Some("finished".into()), None)]
    );
    assert_eq!(
        reads_on(&pool, &target).await,
        vec![(None, Some(T + 1_000))]
    );
    assert_eq!(
        status_of(&pool, user, &source).await,
        ReadingStatus::Finished
    );
    assert_eq!(
        status_of(&pool, user, &target).await,
        ReadingStatus::Reading
    );
}

#[tokio::test]
async fn merge_with_two_open_reads_keeps_later_open() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "reader").await;
    let (source, target) = two_books(&pool).await;
    choose(&pool, user, &target, ReadingStatus::Reading, T).await;
    choose(&pool, user, &source, ReadingStatus::Reading, T + 1_000).await;

    merge_books(&pool, &source, &target, Some(user))
        .await
        .unwrap();

    let reads = reads_on(&pool, &target).await;
    assert!(reads.contains(&(Some("dnf".into()), Some(T))), "{reads:?}");
    assert!(reads.contains(&(None, Some(T + 1_000))), "{reads:?}");
    assert_eq!(
        status_of(&pool, user, &target).await,
        ReadingStatus::Reading
    );
}

#[tokio::test]
async fn undo_merge_reopens_the_read_the_merge_closed() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "reader").await;
    let (source, target) = two_books(&pool).await;
    choose(&pool, user, &target, ReadingStatus::Reading, T).await;
    read_for_a_while(&pool, user, &target, T + 10).await;
    choose(&pool, user, &source, ReadingStatus::Reading, T + 1_000).await;
    let out = merge_books(&pool, &source, &target, Some(user))
        .await
        .unwrap();

    undo_merge(&pool, out.merge_log_id).await.unwrap();

    assert_eq!(reads_on(&pool, &target).await, vec![(None, Some(T))]);
    assert_eq!(
        reads_on(&pool, &source).await,
        vec![(None, Some(T + 1_000))]
    );
    assert_eq!(
        status_of(&pool, user, &target).await,
        ReadingStatus::Reading
    );
}

#[tokio::test]
async fn delete_after_merge_still_finds_the_read() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "reader").await;
    let (source, target) = two_books(&pool).await;
    choose_with(&pool, user, &source, ReadingStatus::Reading, T, Some("h1")).await;
    merge_books(&pool, &source, &target, Some(user))
        .await
        .unwrap();

    delete_read(&pool, user, &ReadRef::Client("h1".into()))
        .await
        .unwrap();

    assert!(reads_on(&pool, &target).await.is_empty());
    assert_eq!(status_of(&pool, user, &target).await, ReadingStatus::Unread);
}

/// Rewrite merge `merge_log_id`'s snapshot as a merge from before reads existed
/// wrote it, and leave the survivor with the one read the upgrade made from the
/// merged status.
async fn as_pre_reads_merge(pool: &sqlx::SqlitePool, merge_log_id: i64) {
    let json: String = sqlx::query_scalar("SELECT source_metadata FROM merge_log WHERE id = ?")
        .bind(merge_log_id)
        .fetch_one(pool)
        .await
        .unwrap();
    let mut snap: serde_json::Value = serde_json::from_str(&json).unwrap();
    snap["relocation"]["moved"]
        .as_object_mut()
        .unwrap()
        .remove("reading_attempts");
    let curation = snap["curation"].as_object_mut().unwrap();
    curation.remove("closed_open_reads");
    for rows in ["source_status", "target_status", "merged_status"] {
        for row in curation[rows].as_array_mut().unwrap() {
            let row = row.as_object_mut().unwrap();
            for key in [
                "chosen",
                "chosen_at",
                "started_at",
                "stopped_at",
                "read_count",
            ] {
                row.remove(key);
            }
        }
    }
    sqlx::query("UPDATE merge_log SET source_metadata = ? WHERE id = ?")
        .bind(snap.to_string())
        .bind(merge_log_id)
        .execute(pool)
        .await
        .unwrap();
    sqlx::query("UPDATE reading_attempts SET origin = 'migration'")
        .execute(pool)
        .await
        .unwrap();
}

#[tokio::test]
async fn undo_of_a_merge_from_before_reads_puts_the_finish_back_on_its_book() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "reader").await;
    let (source, target) = two_books(&pool).await;
    choose(&pool, user, &source, ReadingStatus::Finished, T).await;
    let out = merge_books(&pool, &source, &target, Some(user))
        .await
        .unwrap();
    as_pre_reads_merge(&pool, out.merge_log_id).await;

    undo_merge(&pool, out.merge_log_id).await.unwrap();

    assert_eq!(
        status_of(&pool, user, &source).await,
        ReadingStatus::Finished
    );
    assert_eq!(
        reads_on(&pool, &source).await,
        vec![(Some("finished".into()), None)]
    );
    assert_eq!(status_of(&pool, user, &target).await, ReadingStatus::Unread);
    assert!(reads_on(&pool, &target).await.is_empty());
}

#[tokio::test]
async fn undo_of_a_merge_from_before_reads_gives_both_finished_books_a_read() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "reader").await;
    let (source, target) = two_books(&pool).await;
    choose(&pool, user, &target, ReadingStatus::Finished, T).await;
    choose(&pool, user, &source, ReadingStatus::Finished, T + 1_000).await;
    let out = merge_books(&pool, &source, &target, Some(user))
        .await
        .unwrap();
    as_pre_reads_merge(&pool, out.merge_log_id).await;
    // The upgrade made one read, from the merged (newer) status.
    sqlx::query("DELETE FROM reading_attempts WHERE ended_at = ?")
        .bind(T)
        .execute(&pool)
        .await
        .unwrap();

    undo_merge(&pool, out.merge_log_id).await.unwrap();

    let finished_at = |uuid: String| {
        let pool = pool.clone();
        async move {
            get_read_status(&pool, user, &uuid)
                .await
                .unwrap()
                .and_then(|r| r.finished_at)
        }
    };
    assert_eq!(finished_at(source.clone()).await, Some(T + 1_000));
    assert_eq!(finished_at(target.clone()).await, Some(T));
}
