//! The map store: the migration's cascades, the one-pending-one-ready
//! invariants, regeneration swapping atomically, removal, and the packed
//! word timings.

use crate::init_db;
use crate::omnisync::*;

use super::{ready_map_for, seed_book};

fn segment(spine: i64, start: i64, file: i64, audio: f64) -> SegmentRow {
    SegmentRow {
        spine_index: spine,
        char_start: start,
        char_end: start + 20,
        audio_file_id: file,
        audio_start: audio,
        audio_end: audio + 2.0,
        confidence: 0.9,
        words: vec![WordTiming::new(0, Some(0.0)), WordTiming::new(6, Some(0.4))],
    }
}

#[tokio::test]
async fn migration_creates_omnisync_tables_with_cascades() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, audio) = seed_book(&pool, "b1", &["Book"], &[100.0]).await;
    let map = ready_map_for(&pool, book_id, epubs[0], AudioChoice::File(audio[0])).await;
    insert_segments(&pool, map.id, &[segment(0, 0, audio[0], 1.0)])
        .await
        .unwrap();

    sqlx::query("DELETE FROM books WHERE id = ?")
        .bind(book_id)
        .execute(&pool)
        .await
        .unwrap();

    let maps: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM omnisync_maps")
        .fetch_one(&pool)
        .await
        .unwrap();
    let segments: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM omnisync_segments")
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!((maps, segments), (0, 0));
}

#[tokio::test]
async fn finish_replaces_previous_map_atomically() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, audio) = seed_book(&pool, "b1", &["Book"], &[100.0, 50.0]).await;
    let old = ready_map_for(&pool, book_id, epubs[0], AudioChoice::All).await;
    insert_segments(&pool, old.id, &[segment(0, 0, audio[0], 1.0)])
        .await
        .unwrap();

    let pair = resolve_pair(&pool, book_id, epubs[0], AudioChoice::File(audio[1]))
        .await
        .unwrap();
    let (new, created) = enqueue(&pool, book_id, &pair, None).await.unwrap();
    assert!(created);
    assert!(mark_running(&pool, new.id, "model-v1").await.unwrap());
    // While the regeneration runs, the old map is still the book's ready map.
    assert_eq!(ready_map(&pool, book_id).await.unwrap().unwrap().id, old.id);

    assert!(finish(
        &pool,
        new.id,
        RunShares {
            text: 0.95,
            audio: 0.95
        }
    )
    .await
    .unwrap());
    let ready = ready_map(&pool, book_id).await.unwrap().unwrap();
    assert_eq!(ready.id, new.id);
    assert_eq!(ready.audio, AudioChoice::File(audio[1]));
    assert!(map_by_id(&pool, old.id).await.unwrap().is_none());
    assert_eq!(segment_count(&pool, old.id).await.unwrap(), 0);
}

#[tokio::test]
async fn failed_regenerate_keeps_previous_map() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, audio) = seed_book(&pool, "b1", &["Book"], &[100.0]).await;
    let old = ready_map_for(&pool, book_id, epubs[0], AudioChoice::File(audio[0])).await;

    let pair = resolve_pair(&pool, book_id, epubs[0], AudioChoice::File(audio[0]))
        .await
        .unwrap();
    let (new, _) = enqueue(&pool, book_id, &pair, None).await.unwrap();
    mark_running(&pool, new.id, "model-v1").await.unwrap();
    insert_segments(&pool, new.id, &[segment(0, 0, audio[0], 1.0)])
        .await
        .unwrap();
    fail(
        &pool,
        new.id,
        "only 41% of the text lined up",
        Some(RunShares {
            text: 0.41,
            audio: 0.9,
        }),
    )
    .await
    .unwrap();

    assert_eq!(ready_map(&pool, book_id).await.unwrap().unwrap().id, old.id);
    let failed = map_by_id(&pool, new.id).await.unwrap().unwrap();
    assert_eq!(failed.status, MapStatus::Failed);
    assert_eq!(
        (failed.coverage, failed.audio_coverage),
        (Some(0.41), Some(0.9))
    );
    assert_eq!(segment_count(&pool, new.id).await.unwrap(), 0);
}

#[tokio::test]
async fn enqueue_returns_existing_request_when_already_queued() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, audio) = seed_book(&pool, "b1", &["Book"], &[100.0, 20.0]).await;
    let all = resolve_pair(&pool, book_id, epubs[0], AudioChoice::All)
        .await
        .unwrap();
    let one = resolve_pair(&pool, book_id, epubs[0], AudioChoice::File(audio[1]))
        .await
        .unwrap();

    let (first, created) = enqueue(&pool, book_id, &all, None).await.unwrap();
    assert!(created);
    let (again, created) = enqueue(&pool, book_id, &one, None).await.unwrap();
    assert!(!created);
    assert_eq!(again.id, first.id);
    assert_eq!(again.audio, AudioChoice::All);
}

#[tokio::test]
async fn remove_deletes_queued_and_ready_rows_with_segments() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, audio) = seed_book(&pool, "b1", &["Book"], &[100.0]).await;
    let ready = ready_map_for(&pool, book_id, epubs[0], AudioChoice::File(audio[0])).await;
    insert_segments(&pool, ready.id, &[segment(0, 0, audio[0], 1.0)])
        .await
        .unwrap();
    let pair = resolve_pair(&pool, book_id, epubs[0], AudioChoice::File(audio[0]))
        .await
        .unwrap();
    let (queued, _) = enqueue(&pool, book_id, &pair, None).await.unwrap();
    mark_running(&pool, queued.id, "model-v1").await.unwrap();

    let running = remove_for_book(&pool, book_id).await.unwrap();

    assert_eq!(running, vec![queued.id]);
    assert!(maps_for_book(&pool, book_id).await.unwrap().is_empty());
    assert_eq!(segment_count(&pool, ready.id).await.unwrap(), 0);
}

#[tokio::test]
async fn cancel_drops_the_pending_request_and_keeps_the_ready_map() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, audio) = seed_book(&pool, "b1", &["Book"], &[100.0]).await;
    let ready = ready_map_for(&pool, book_id, epubs[0], AudioChoice::File(audio[0])).await;
    insert_segments(&pool, ready.id, &[segment(0, 0, audio[0], 1.0)])
        .await
        .unwrap();
    let pair = resolve_pair(&pool, book_id, epubs[0], AudioChoice::File(audio[0]))
        .await
        .unwrap();
    let (queued, _) = enqueue(&pool, book_id, &pair, None).await.unwrap();
    mark_running(&pool, queued.id, "model-v1").await.unwrap();

    let running = cancel_for_book(&pool, book_id).await.unwrap();

    assert_eq!(running, vec![queued.id]);
    let left: Vec<i64> = maps_for_book(&pool, book_id)
        .await
        .unwrap()
        .iter()
        .map(|m| m.id)
        .collect();
    assert_eq!(left, vec![ready.id]);
    assert_eq!(segment_count(&pool, ready.id).await.unwrap(), 1);
}

#[test]
fn segment_words_round_trip_through_packed_blob() {
    let words = vec![
        WordTiming::new(0, Some(0.0)),
        WordTiming::new(4, None),
        WordTiming::new(9, Some(1.234)),
        WordTiming::new(15, Some(0.5)),
    ];
    let back = unpack_words(&pack_words(&words)).unwrap();
    assert_eq!(back, words);
    assert_eq!(back[1].start_seconds(), None);
    assert!((back[2].start_seconds().unwrap() - 1.23).abs() < 1e-9);
}

#[test]
fn unpack_words_rejects_unknown_version() {
    let mut blob = pack_words(&[WordTiming::new(0, Some(0.1))]);
    blob[0] = WORDS_VERSION + 1;
    assert!(matches!(unpack_words(&blob), Err(OmnisyncError::Words(_))));
}

#[tokio::test]
async fn requeue_running_returns_running_map_to_the_queue() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (book_id, _, epubs, audio) = seed_book(&pool, "b1", &["Book"], &[100.0]).await;
    let pair = resolve_pair(&pool, book_id, epubs[0], AudioChoice::File(audio[0]))
        .await
        .unwrap();
    let (row, _) = enqueue(&pool, book_id, &pair, None).await.unwrap();
    mark_running(&pool, row.id, "model-v1").await.unwrap();
    insert_segments(&pool, row.id, &[segment(0, 0, audio[0], 1.0)])
        .await
        .unwrap();

    assert_eq!(requeue_running(&pool).await.unwrap(), 1);

    let next = next_queued(&pool).await.unwrap().unwrap();
    assert_eq!(next.id, row.id);
    assert_eq!(segment_count(&pool, row.id).await.unwrap(), 0);
}
