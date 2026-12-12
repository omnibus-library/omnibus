//! Map selection: which readers a map serves, and when its own files'
//! changes take it out of use.

use omnibus_shared::cross_format::CrossFormatLinkMode;
use sqlx::SqlitePool;

use crate::cross_format::{audio_timeline, AudioTimeline, CrossFormatLink};
use crate::init_db;
use crate::omnisync::*;

use super::{add_audio, ready_map_for, seed_book};

async fn timeline(
    pool: &SqlitePool,
    book_id: i64,
    mode: CrossFormatLinkMode,
    primary: Option<i64>,
) -> AudioTimeline {
    let link = CrossFormatLink {
        mode,
        primary_book_file_id: primary,
        audio_snapshot: String::new(),
        confirmed_at: 0,
        follow: true,
        user_anchors: Vec::new(),
    };
    audio_timeline(pool, book_id, &link).await.unwrap().unwrap()
}

#[tokio::test]
async fn applicable_map_requires_matching_ebook_file_id() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, _) = seed_book(&pool, "b1", &["A", "B"], &[10.0, 20.0]).await;
    ready_map_for(&pool, book_id, epubs[0], AudioChoice::All).await;
    let seq = timeline(&pool, book_id, CrossFormatLinkMode::Sequence, None).await;

    assert!(applicable_map(&pool, book_id, epubs[0], &seq)
        .await
        .unwrap()
        .is_some());
    assert!(applicable_map(&pool, book_id, epubs[1], &seq)
        .await
        .unwrap()
        .is_none());
}

#[tokio::test]
async fn sequence_link_matches_all_files_map() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, audio) = seed_book(&pool, "b1", &["A"], &[10.0, 20.0, 30.0]).await;
    ready_map_for(&pool, book_id, epubs[0], AudioChoice::All).await;

    let seq = timeline(&pool, book_id, CrossFormatLinkMode::Sequence, None).await;
    assert!(applicable_map(&pool, book_id, epubs[0], &seq)
        .await
        .unwrap()
        .is_some());
    let narration = timeline(
        &pool,
        book_id,
        CrossFormatLinkMode::Narrations,
        Some(audio[0]),
    )
    .await;
    assert!(applicable_map(&pool, book_id, epubs[0], &narration)
        .await
        .unwrap()
        .is_none());
}

#[tokio::test]
async fn narrations_link_matches_single_file_map_over_its_primary() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, audio) = seed_book(&pool, "b1", &["A"], &[10.0, 20.0]).await;
    ready_map_for(&pool, book_id, epubs[0], AudioChoice::File(audio[1])).await;

    let narration = timeline(
        &pool,
        book_id,
        CrossFormatLinkMode::Narrations,
        Some(audio[1]),
    )
    .await;
    assert!(applicable_map(&pool, book_id, epubs[0], &narration)
        .await
        .unwrap()
        .is_some());
    let seq = timeline(&pool, book_id, CrossFormatLinkMode::Sequence, None).await;
    assert!(applicable_map(&pool, book_id, epubs[0], &seq)
        .await
        .unwrap()
        .is_none());
}

#[tokio::test]
async fn narrations_link_on_another_file_gets_no_map() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, audio) = seed_book(&pool, "b1", &["A"], &[10.0, 20.0]).await;
    ready_map_for(&pool, book_id, epubs[0], AudioChoice::File(audio[0])).await;

    let other = timeline(
        &pool,
        book_id,
        CrossFormatLinkMode::Narrations,
        Some(audio[1]),
    )
    .await;
    assert!(applicable_map(&pool, book_id, epubs[0], &other)
        .await
        .unwrap()
        .is_none());
}

#[tokio::test]
async fn single_file_map_survives_another_audio_file_being_added() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, audio) = seed_book(&pool, "b1", &["A"], &[10.0]).await;
    let map = ready_map_for(&pool, book_id, epubs[0], AudioChoice::File(audio[0])).await;

    add_audio(&pool, book_id, "narration-b", 1, 12.0).await;

    assert!(!map_is_stale(&pool, &map).await.unwrap());
    let narration = timeline(
        &pool,
        book_id,
        CrossFormatLinkMode::Narrations,
        Some(audio[0]),
    )
    .await;
    assert!(applicable_map(&pool, book_id, epubs[0], &narration)
        .await
        .unwrap()
        .is_some());
}

#[tokio::test]
async fn all_files_map_is_stale_when_an_audio_file_is_added() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, _) = seed_book(&pool, "b1", &["A"], &[10.0, 20.0]).await;
    let map = ready_map_for(&pool, book_id, epubs[0], AudioChoice::All).await;

    add_audio(&pool, book_id, "part2", 2, 12.0).await;

    assert!(map_is_stale(&pool, &map).await.unwrap());
}

#[tokio::test]
async fn map_is_stale_when_its_own_audio_etag_changes() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, audio) = seed_book(&pool, "b1", &["A"], &[10.0, 20.0]).await;
    let map = ready_map_for(&pool, book_id, epubs[0], AudioChoice::File(audio[0])).await;

    // The other file changing leaves a single-file map alone…
    sqlx::query("UPDATE book_files SET mtime_epoch = 5555 WHERE id = ?")
        .bind(audio[1])
        .execute(&pool)
        .await
        .unwrap();
    assert!(!map_is_stale(&pool, &map).await.unwrap());
    // …its own file changing does not.
    sqlx::query("UPDATE book_files SET mtime_epoch = 5555 WHERE id = ?")
        .bind(audio[0])
        .execute(&pool)
        .await
        .unwrap();
    assert!(map_is_stale(&pool, &map).await.unwrap());
}

#[tokio::test]
async fn map_is_stale_when_its_epub_changes() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, audio) = seed_book(&pool, "b1", &["A"], &[10.0]).await;
    let map = ready_map_for(&pool, book_id, epubs[0], AudioChoice::File(audio[0])).await;

    sqlx::query("UPDATE book_files SET size_bytes = 99 WHERE id = ?")
        .bind(epubs[0])
        .execute(&pool)
        .await
        .unwrap();

    assert!(map_is_stale(&pool, &map).await.unwrap());
}
