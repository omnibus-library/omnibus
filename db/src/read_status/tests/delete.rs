//! `delete_read_tx` and read handles: the status follows the reads left, the
//! position never moves, deletes are reader-scoped and idempotent, and a
//! handle's tombstone stops a write queued before the delete from opening it.

use super::*;

use ReadingStatus as S;

/// Ids of the non-deleted reads, oldest first.
async fn read_ids(pool: &SqlitePool, user: i64, uuid: &str) -> Vec<i64> {
    sqlx::query_scalar(
        "SELECT id FROM reading_attempts
          WHERE user_id = ? AND book_uuid = ? AND deleted_at IS NULL ORDER BY id",
    )
    .bind(user)
    .bind(uuid)
    .fetch_all(pool)
    .await
    .unwrap()
}

async fn tombstoned(pool: &SqlitePool, user: i64, handle: &str) -> bool {
    sqlx::query_scalar(
        "SELECT EXISTS(SELECT 1 FROM reading_attempt_tombstones
                        WHERE user_id = ? AND client_id = ?)",
    )
    .bind(user)
    .bind(handle)
    .fetch_one(pool)
    .await
    .unwrap()
}

async fn delete(pool: &SqlitePool, user: i64, read: ReadRef) {
    delete_read(pool, user, &read).await.unwrap();
}

/// The newest read's id.
async fn newest(pool: &SqlitePool, user: i64, uuid: &str) -> i64 {
    *read_ids(pool, user, uuid).await.last().unwrap()
}

#[tokio::test]
async fn delete_open_reread_returns_to_finished() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;
    choose(&pool, user, &uuid, S::Reading, T + 100).await;

    delete(&pool, user, ReadRef::Id(newest(&pool, user, &uuid).await)).await;

    let record = get_read_status(&pool, user, &uuid).await.unwrap().unwrap();
    assert_eq!(
        (record.reading_status, record.finished_at),
        (S::Finished, Some(T))
    );
    assert_eq!(record.read_count, 1);
}

#[tokio::test]
async fn delete_only_read_returns_to_unread() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;

    delete(&pool, user, ReadRef::Id(newest(&pool, user, &uuid).await)).await;

    let record = get_read_status(&pool, user, &uuid).await.unwrap().unwrap();
    assert_eq!((record.reading_status, record.read_count), (S::Unread, 0));
    assert!(!record.has_finished_read);
}

#[tokio::test]
async fn delete_open_read_after_dnf_returns_to_dnf() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Dnf, T).await;
    choose(&pool, user, &uuid, S::Reading, T + 100).await;

    delete(&pool, user, ReadRef::Id(newest(&pool, user, &uuid).await)).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Dnf);
}

#[tokio::test]
async fn delete_read_falls_back_to_chosen_want_to_read() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::WantToRead, T).await;
    position(&pool, user, &uuid, 10, T + 100).await;
    assert_eq!(status_of(&pool, user, &uuid).await, S::Reading);

    delete(&pool, user, ReadRef::Id(newest(&pool, user, &uuid).await)).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::WantToRead);
}

#[tokio::test]
async fn delete_never_moves_position() {
    let (pool, uuid, user) = fixture().await;
    position(&pool, user, &uuid, 40, T).await;

    delete(&pool, user, ReadRef::Id(newest(&pool, user, &uuid).await)).await;

    assert_eq!(stored_position(&pool, user, &uuid).await, (Some(40), T));
    assert_eq!(status_of(&pool, user, &uuid).await, S::Unread);
}

#[tokio::test]
async fn delete_unknown_or_deleted_read_changes_nothing() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;
    let id = newest(&pool, user, &uuid).await;
    delete(&pool, user, ReadRef::Id(id)).await;
    let before = get_read_status(&pool, user, &uuid).await.unwrap();

    delete(&pool, user, ReadRef::Id(id)).await;
    delete(&pool, user, ReadRef::Id(9_999)).await;

    assert_eq!(get_read_status(&pool, user, &uuid).await.unwrap(), before);
}

#[tokio::test]
async fn delete_by_unknown_handle_writes_tombstone() {
    let (pool, _uuid, user) = fixture().await;

    delete(&pool, user, ReadRef::Client("never-seen".into())).await;

    assert!(tombstoned(&pool, user, "never-seen").await);
}

#[tokio::test]
async fn start_after_delete_with_same_handle_opens_nothing_but_applies_position() {
    let (pool, uuid, user) = fixture().await;
    delete(&pool, user, ReadRef::Client("h1".into())).await;

    position_with(&pool, user, &uuid, 10, T, Some("h1")).await;

    assert!(reads_of(&pool, user, &uuid).await.is_empty());
    assert_eq!(status_of(&pool, user, &uuid).await, S::Unread);
    assert_eq!(stored_position(&pool, user, &uuid).await, (Some(10), T));
}

#[tokio::test]
async fn handle_on_write_with_read_already_open_is_ignored() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Reading, T).await;

    position_with(&pool, user, &uuid, 10, T + 10, Some("h1")).await;
    delete(&pool, user, ReadRef::Client("h1".into())).await;

    assert_eq!(reads_of(&pool, user, &uuid).await.len(), 1);
    assert_eq!(status_of(&pool, user, &uuid).await, S::Reading);
}

#[tokio::test]
async fn handle_on_a_finished_read_opens_a_later_read_without_it() {
    let (pool, uuid, user) = fixture().await;
    choose_with(&pool, user, &uuid, S::Reading, T, Some("h1")).await;
    session_with(&pool, user, &uuid, T + 10, 600, Some("h1")).await;
    choose_with(&pool, user, &uuid, S::Finished, T + 1_000, Some("h1")).await;

    choose_with(&pool, user, &uuid, S::Rereading, T + 2_000, Some("h1")).await;
    session_with(&pool, user, &uuid, T + 2_100, 400, Some("h1")).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Rereading);
    let handles: Vec<Option<String>> = sqlx::query_scalar(
        "SELECT client_id FROM reading_attempts WHERE user_id = ? AND book_uuid = ? ORDER BY id",
    )
    .bind(user)
    .bind(&uuid)
    .fetch_all(&pool)
    .await
    .unwrap();
    assert_eq!(handles, vec![Some("h1".to_owned()), None]);
}

#[tokio::test]
async fn delete_by_handle_removes_the_read_it_opened() {
    let (pool, uuid, user) = fixture().await;
    choose_with(&pool, user, &uuid, S::Reading, T, Some("h1")).await;

    delete(&pool, user, ReadRef::Client("h1".into())).await;

    assert!(reads_of(&pool, user, &uuid).await.is_empty());
    assert_eq!(status_of(&pool, user, &uuid).await, S::Unread);
}

#[tokio::test]
async fn empty_read_removal_tombstones_its_handle() {
    let (pool, uuid, user) = fixture().await;
    choose_with(&pool, user, &uuid, S::Reading, T, Some("h1")).await;

    choose(&pool, user, &uuid, S::Unread, T + 60).await;

    assert!(tombstoned(&pool, user, "h1").await);
    assert!(reads_of(&pool, user, &uuid).await.is_empty());
}

#[tokio::test]
async fn delete_leaves_another_readers_read_alone() {
    let (pool, uuid, a) = fixture().await;
    let b = seed_user(&pool, "other").await;
    choose(&pool, a, &uuid, S::Finished, T).await;
    let id = newest(&pool, a, &uuid).await;

    delete(&pool, b, ReadRef::Id(id)).await;

    assert_eq!(reads_of(&pool, a, &uuid).await.len(), 1);
    assert_eq!(status_of(&pool, a, &uuid).await, S::Finished);
}

#[tokio::test]
async fn delete_changes_updated_at_only_when_the_status_changes() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;
    choose(&pool, user, &uuid, S::Reading, T + 100).await;
    session(&pool, user, &uuid, T + 110, 600).await;
    choose(&pool, user, &uuid, S::Finished, T + 1_000).await;
    let ids = read_ids(&pool, user, &uuid).await;

    delete(&pool, user, ReadRef::Id(ids[0])).await;
    let kept = get_read_status(&pool, user, &uuid).await.unwrap().unwrap();
    assert_eq!(
        (kept.reading_status, kept.updated_at),
        (S::Finished, T + 1_000)
    );

    delete(&pool, user, ReadRef::Id(ids[1])).await;
    let moved = get_read_status(&pool, user, &uuid).await.unwrap().unwrap();
    assert_eq!(moved.reading_status, S::Unread);
    assert!(moved.updated_at > T + 1_000);
}

#[tokio::test]
async fn delete_read_tx_returns_sqlx_when_the_reads_table_is_gone() {
    let (pool, _uuid, user) = fixture().await;
    sqlx::query("DROP TABLE reading_attempts")
        .execute(&pool)
        .await
        .unwrap();

    let err = delete_read(&pool, user, &ReadRef::Id(1)).await.unwrap_err();

    assert!(matches!(err, ReadStatusError::Sqlx(_)));
}
