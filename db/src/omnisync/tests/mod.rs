//! Tests for the Omnisync map store, pair validation, map selection and the
//! status reads, split by topic; the dual-format book fixture they share
//! lives here.

mod manifest;
mod model;
mod pair;
mod select;
mod status;
mod store;

use sqlx::SqlitePool;

use super::{enqueue, finish, mark_running, resolve_pair, AudioChoice, MapRow, RunShares};

/// A dual-format book: EPUB files named by `epubs`, then one M4B per
/// entry of `durations`, in ordinal order. Returns `(book_id, uuid, epub
/// ids, audio ids)`.
pub(super) async fn seed_book(
    pool: &SqlitePool,
    uuid: &str,
    epubs: &[&str],
    durations: &[f64],
) -> (i64, String, Vec<i64>, Vec<i64>) {
    sqlx::query("INSERT OR IGNORE INTO scan_roots (path, display_name) VALUES ('/lib', 'lib')")
        .execute(pool)
        .await
        .unwrap();
    let library_id: i64 = sqlx::query_scalar("SELECT id FROM scan_roots WHERE path = '/lib'")
        .fetch_one(pool)
        .await
        .unwrap();
    let book_id: i64 = sqlx::query_scalar(
        "INSERT INTO books (uuid, scan_key, library_id, path, title, sort)
         VALUES (?, ?, ?, '/lib/b', ?, ?) RETURNING id",
    )
    .bind(uuid)
    .bind(format!("{uuid}.epub"))
    .bind(library_id)
    .bind(format!("Title {uuid}"))
    .bind(format!("title {uuid}"))
    .fetch_one(pool)
    .await
    .unwrap();
    let mut epub_ids = Vec::new();
    for (i, name) in epubs.iter().enumerate() {
        epub_ids.push(
            sqlx::query_scalar(
                "INSERT INTO book_files
                    (book_id, format, filename, size_bytes, mtime_epoch, scan_key, ordinal)
                 VALUES (?, 'EPUB', ?, 10, 10, ?, ?) RETURNING id",
            )
            .bind(book_id)
            .bind(name)
            .bind(format!("{uuid}/{name}.epub"))
            .bind(i as i64)
            .fetch_one(pool)
            .await
            .unwrap(),
        );
    }
    let mut audio_ids = Vec::new();
    for (i, duration) in durations.iter().enumerate() {
        audio_ids.push(
            add_audio(
                pool,
                book_id,
                &format!("{uuid}/part{i}"),
                i as i64,
                *duration,
            )
            .await,
        );
    }
    (book_id, uuid.to_string(), epub_ids, audio_ids)
}

/// Add one single-part M4B to the book at `ordinal`.
pub(super) async fn add_audio(
    pool: &SqlitePool,
    book_id: i64,
    name: &str,
    ordinal: i64,
    duration: f64,
) -> i64 {
    let id: i64 = sqlx::query_scalar(
        "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch, scan_key, ordinal)
         VALUES (?, 'M4B', ?, 100, 1000, ?, ?) RETURNING id",
    )
    .bind(book_id)
    .bind(name)
    .bind(format!("{name}.m4b"))
    .bind(ordinal)
    .fetch_one(pool)
    .await
    .unwrap();
    sqlx::query(
        "INSERT INTO book_file_parts
            (book_file_id, ordinal, filename, size_bytes, mtime_epoch, duration_seconds)
         VALUES (?, 0, ?, 100, 1000, ?)",
    )
    .bind(id)
    .bind(name)
    .bind(duration)
    .execute(pool)
    .await
    .unwrap();
    id
}

/// Queue, run and finish a map for `(epub, audio)` with no segments.
pub(super) async fn ready_map_for(
    pool: &SqlitePool,
    book_id: i64,
    epub: i64,
    audio: AudioChoice,
) -> MapRow {
    let pair = resolve_pair(pool, book_id, epub, audio).await.unwrap();
    let (row, _) = enqueue(pool, book_id, &pair, None).await.unwrap();
    assert!(mark_running(pool, row.id, "model-v1").await.unwrap());
    assert!(finish(
        pool,
        row.id,
        RunShares {
            text: 0.97,
            audio: 0.97
        }
    )
    .await
    .unwrap());
    super::map_by_id(pool, row.id).await.unwrap().unwrap()
}
