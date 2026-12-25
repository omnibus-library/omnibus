//! `follow_position`: the one decision every device sync makes about serving a newer
//! listening position as the reading position.

use omnibus_shared::cross_format::CrossFormatLinkMode;

use crate::init_db;

use super::super::*;
use super::{audio_update, epub_percent_update, seed_dual_book, seed_user};

/// A linked single-file book read to 20 % at 1000, then listened to 850 s of 1000 at 2000.
async fn read_then_listened() -> (sqlx::SqlitePool, i64, String) {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "alice").await;
    let (_, uuid, audio) = seed_dual_book(&pool, &[1_000.0]).await;
    upsert_link(&pool, user, &uuid, CrossFormatLinkMode::Sequence, None)
        .await
        .unwrap();
    progress::upsert_progress(&pool, user, &epub_percent_update(&uuid, 20, 1_000))
        .await
        .unwrap();
    progress::upsert_progress(
        &pool,
        user,
        &audio_update(&uuid, 850.0, Some(audio[0]), 2_000),
    )
    .await
    .unwrap();
    (pool, user, uuid)
}

#[tokio::test]
async fn follow_position_maps_a_newer_listening_position_dated_by_the_listening() {
    let (pool, user, uuid) = read_then_listened().await;

    let follow = follow_position(&pool, user, &uuid).await.unwrap().unwrap();

    assert!((follow.fraction - 0.85).abs() < 1e-9, "{follow:?}");
    assert_eq!(follow.percent, 85);
    assert_eq!(follow.event_at, 2_000);
}

#[tokio::test]
async fn follow_position_is_none_when_follow_is_off_or_the_book_is_unlinked() {
    let (pool, user, uuid) = read_then_listened().await;

    set_follow(&pool, user, &uuid, false).await.unwrap();
    assert_eq!(follow_position(&pool, user, &uuid).await.unwrap(), None);
    delete_link(&pool, user, &uuid).await.unwrap();
    assert_eq!(follow_position(&pool, user, &uuid).await.unwrap(), None);
}

#[tokio::test]
async fn follow_position_is_none_when_the_reading_position_is_newer() {
    let (pool, user, uuid) = read_then_listened().await;
    progress::upsert_progress(&pool, user, &epub_percent_update(&uuid, 30, 3_000))
        .await
        .unwrap();

    assert_eq!(follow_position(&pool, user, &uuid).await.unwrap(), None);
}

#[tokio::test]
async fn follow_position_propagates_db_error_when_pool_is_closed() {
    let (pool, user, uuid) = read_then_listened().await;
    pool.close().await;

    let err = follow_position(&pool, user, &uuid).await.unwrap_err();

    assert!(matches!(err, CrossFormatError::Sqlx(_)), "{err:?}");
}
