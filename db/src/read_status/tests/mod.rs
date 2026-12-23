//! Tests for the reading-status rules engine, one file per entry point, plus
//! the shared fixtures: a seeded book and reader, choices at a fixed time,
//! positions and sessions through the public write paths, and readers for the
//! stored reads and status.

use omnibus_shared::{
    EbookMetadata, ProgressFormat, ProgressUpdate, ReadOutcome, ReadStatus, ReadingStatus,
    SessionReport, SetReadStatus,
};

use super::*;
use crate::{init_db, replace_books};

mod activity;
mod choose;
mod delete;
mod derive;
mod finish;
mod log;
mod manual;
mod migration;

/// A late-2023 anchor, safely in the past so no clamp to now applies.
const T: i64 = 1_700_000_000;

async fn seed(pool: &SqlitePool, library: &str, title: &str) -> (i64, String) {
    replace_books(
        pool,
        library,
        vec![crate::ebook::IndexedBook {
            metadata: EbookMetadata {
                filename: format!("{title}.epub").to_lowercase(),
                title: Some(title.to_string()),
                ..Default::default()
            },
            cover: None,
            mtime_epoch: 0,
            size_bytes: 0,
            word_count: None,
        }],
    )
    .await
    .expect("seed book");
    let books = crate::list_books(pool, library).await.unwrap();
    let book = books
        .into_iter()
        .find(|b| b.title.as_deref() == Some(title))
        .unwrap();
    (book.id, book.unique_identifier.clone().unwrap())
}

async fn seed_user(pool: &SqlitePool, name: &str) -> i64 {
    sqlx::query_scalar::<_, i64>(
        "INSERT INTO users (username, password_hash, is_admin, can_upload, can_edit, can_download)
         VALUES (?, '!x', 0, 0, 0, 1) RETURNING id",
    )
    .bind(name)
    .fetch_one(pool)
    .await
    .unwrap()
}

async fn seed_merged_uuid(pool: &SqlitePool, uuid: &str, book_id: i64, format: &str) {
    sqlx::query(
        "INSERT OR REPLACE INTO merged_uuids (uuid, book_id, format, library_path)
         VALUES (?, ?, ?, ?)",
    )
    .bind(uuid)
    .bind(book_id)
    .bind(format)
    .bind("/lib")
    .execute(pool)
    .await
    .expect("seed merged uuid");
}

fn set(uuid: &str, status: ReadStatus) -> SetReadStatus {
    SetReadStatus::legacy(uuid.to_string(), status)
}

/// Run [`set_read_status_at_tx`] in its own committed transaction.
async fn set_at(
    pool: &SqlitePool,
    user: i64,
    uuid: &str,
    status: ReadStatus,
    event_at: i64,
) -> ReadStatusRecord {
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    let record = set_read_status_at_tx(&mut tx, user, &set(uuid, status), event_at)
        .await
        .unwrap();
    tx.commit().await.unwrap();
    record
}

/// A fresh database with one book and one reader: `(pool, book uuid, user id)`.
async fn fixture() -> (SqlitePool, String, i64) {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (_, uuid) = seed(&pool, "/lib", "Dune").await;
    let user = seed_user(&pool, "reader").await;
    (pool, uuid, user)
}

/// [`choose_tx`] at `at`, in its own committed transaction.
async fn choose(
    pool: &SqlitePool,
    user: i64,
    uuid: &str,
    status: ReadingStatus,
    at: i64,
) -> ReadStatusRecord {
    choose_with(pool, user, uuid, status, at, None).await
}

/// [`choose`] carrying read handle `handle`.
async fn choose_with(
    pool: &SqlitePool,
    user: i64,
    uuid: &str,
    status: ReadingStatus,
    at: i64,
    handle: Option<&str>,
) -> ReadStatusRecord {
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    let record = choose_tx(&mut tx, user, uuid, status, at, handle, ReadOrigin::Manual)
        .await
        .unwrap();
    tx.commit().await.unwrap();
    record
}

/// `(outcome, started_at, ended_at)` of every non-deleted read, oldest id first.
async fn reads_of(
    pool: &SqlitePool,
    user: i64,
    uuid: &str,
) -> Vec<(ReadOutcome, Option<i64>, Option<i64>)> {
    let rows: Vec<(Option<String>, Option<i64>, Option<i64>)> = sqlx::query_as(
        "SELECT outcome, started_at, ended_at FROM reading_attempts
          WHERE user_id = ? AND book_uuid = ? AND deleted_at IS NULL ORDER BY id",
    )
    .bind(user)
    .bind(uuid)
    .fetch_all(pool)
    .await
    .unwrap();
    rows.into_iter()
        .map(|(o, s, e)| (ReadOutcome::from_db(o.as_deref()), s, e))
        .collect()
}

/// The stored status, unread for a book with no row.
async fn status_of(pool: &SqlitePool, user: i64, uuid: &str) -> ReadingStatus {
    get_read_status(pool, user, uuid)
        .await
        .unwrap()
        .map_or(ReadingStatus::Unread, |r| r.reading_status)
}

/// Record a reading session of `secs` seconds starting at `started_at`.
async fn session(pool: &SqlitePool, user: i64, uuid: &str, started_at: i64, secs: i64) {
    session_with(pool, user, uuid, started_at, secs, None).await;
}

/// [`session`] carrying read handle `handle`.
async fn session_with(
    pool: &SqlitePool,
    user: i64,
    uuid: &str,
    started_at: i64,
    secs: i64,
    handle: Option<&str>,
) {
    let report = SessionReport {
        book_uuid: uuid.to_owned(),
        format: ProgressFormat::Epub,
        started_at,
        ended_at: started_at + secs,
        progress_units: secs,
        device_id: None,
        client_id: None,
        utc_offset_minutes: None,
        time_zone: None,
        read_client_id: handle.map(str::to_owned),
    };
    crate::progress::record_session(pool, user, &report)
        .await
        .unwrap();
}

/// Save an epub position at `percent`, client time `at`, through the public write path.
async fn position(pool: &SqlitePool, user: i64, uuid: &str, percent: i64, at: i64) {
    position_with(pool, user, uuid, percent, at, None).await;
}

/// [`position`] carrying read handle `handle`.
async fn position_with(
    pool: &SqlitePool,
    user: i64,
    uuid: &str,
    percent: i64,
    at: i64,
    handle: Option<&str>,
) {
    let update = ProgressUpdate {
        book_uuid: uuid.to_owned(),
        format: ProgressFormat::Epub,
        epub_cfi: None,
        audio_position_seconds: None,
        progress_percent: Some(percent),
        kobo_location: None,
        book_file_id: None,
        client_updated_at: Some(at),
        read_client_id: handle.map(str::to_owned),
    };
    crate::progress::upsert_progress(pool, user, &update)
        .await
        .unwrap();
}

/// The stored epub `(progress_percent, client_updated_at)`.
async fn stored_position(pool: &SqlitePool, user: i64, uuid: &str) -> (Option<i64>, i64) {
    sqlx::query_as(
        "SELECT progress_percent, client_updated_at FROM reading_progress
          WHERE user_id = ? AND book_uuid = ? AND format = 'epub'",
    )
    .bind(user)
    .bind(uuid)
    .fetch_one(pool)
    .await
    .unwrap()
}
