//! A listening move on a follow-linked book is a reading-state change for a Kobo that
//! already holds the book: the follow lane serves it, so the delta has to announce it.

use super::*;

/// A device holding a book read to 40 % at `now - 100`, synced since; returns the user,
/// device and uuid.
async fn device_synced_past_a_reading_position(pool: &SqlitePool) -> (i64, i64, String) {
    let user = make_user(pool, "reader").await;
    let device = make_device(pool, user, "Clara").await;
    let uuid = seed_synced_ebook(pool, "dune.epub", "Dune", "Herbert").await;
    synced_shelf(pool, user, "Kobo", std::slice::from_ref(&uuid)).await;
    let now = server_now(pool).await;
    place_position(pool, user, &uuid, 40, now - 100).await;
    sync_once(pool, user, device).await;
    assert!(sync_delta(pool, user, device).await.unwrap().is_empty());
    (user, device, uuid)
}

/// A listening position dated `at`.
async fn listen(pool: &SqlitePool, user: i64, uuid: &str, at: i64) {
    let update = omnibus_shared::ProgressUpdate {
        book_uuid: uuid.to_owned(),
        format: omnibus_shared::ProgressFormat::Audio,
        epub_cfi: None,
        audio_position_seconds: Some(30.0),
        progress_percent: None,
        kobo_location: None,
        book_file_id: None,
        client_updated_at: Some(at),
        read_client_id: None,
    };
    crate::progress::upsert_progress(pool, user, &update)
        .await
        .unwrap();
}

#[tokio::test]
async fn sync_delta_announces_a_listening_move_on_a_follow_linked_book() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (user, device, uuid) = device_synced_past_a_reading_position(&pool).await;
    crate::cross_format::upsert_link(
        &pool,
        user,
        &uuid,
        omnibus_shared::cross_format::CrossFormatLinkMode::Sequence,
        None,
    )
    .await
    .unwrap();
    let at = server_now(&pool).await - 50;

    listen(&pool, user, &uuid, at).await;

    let delta = sync_delta(&pool, user, device).await.unwrap();
    assert_eq!(delta.len(), 1, "got {:?}", delta.changes);
    assert!(matches!(&delta.changes[0], SyncChange::StateChanged(b) if b.uuid == uuid));
    let states = page_states(&pool, user, &delta.changes).await;
    assert_eq!(states[&uuid].state_updated_at, at);
}

#[tokio::test]
async fn sync_delta_ignores_a_listening_move_on_an_unlinked_book() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let (user, device, uuid) = device_synced_past_a_reading_position(&pool).await;

    listen(&pool, user, &uuid, server_now(&pool).await - 50).await;

    assert!(sync_delta(&pool, user, device).await.unwrap().is_empty());
}
