//! `finish_tx`: the end of a reread closes its read, a DNF book read to the end
//! records a finish, and finishing a finished book adds nothing.

use super::*;

async fn finish(pool: &SqlitePool, user: i64, uuid: &str, at: i64) -> ReadStatusRecord {
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    let record = finish_tx(&mut tx, user, uuid, at, None, ReadOrigin::Web)
        .await
        .unwrap();
    tx.commit().await.unwrap();
    record
}

#[tokio::test]
async fn finish_closes_open_reread() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, ReadingStatus::Finished, T).await;
    choose(&pool, user, &uuid, ReadingStatus::Reading, T + 100).await;
    session(&pool, user, &uuid, T + 110, 600).await;

    let record = finish(&pool, user, &uuid, T + 1_000).await;

    assert_eq!(record.reading_status, ReadingStatus::Finished);
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![
            (ReadOutcome::Finished, None, Some(T)),
            (ReadOutcome::Finished, Some(T + 100), Some(T + 1_000)),
        ]
    );
}

#[tokio::test]
async fn finish_on_dnf_book_records_finished_read() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, ReadingStatus::Dnf, T).await;

    let record = finish(&pool, user, &uuid, T + 100).await;

    assert_eq!(record.reading_status, ReadingStatus::Finished);
    assert_eq!(reads_of(&pool, user, &uuid).await.len(), 2);
}

#[tokio::test]
async fn finish_on_finished_book_adds_nothing() {
    let (pool, uuid, user) = fixture().await;
    finish(&pool, user, &uuid, T).await;

    let record = finish(&pool, user, &uuid, T + 100).await;

    assert_eq!(record.finished_at, Some(T));
    assert_eq!(reads_of(&pool, user, &uuid).await.len(), 1);
}

#[tokio::test]
async fn finish_tx_returns_sqlx_when_the_reads_table_is_gone() {
    let (pool, uuid, user) = fixture().await;
    sqlx::query("DROP TABLE reading_attempts")
        .execute(&pool)
        .await
        .unwrap();
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();

    let err = finish_tx(&mut tx, user, &uuid, T, None, ReadOrigin::Web)
        .await
        .unwrap_err();

    assert!(matches!(err, ReadStatusError::Sqlx(_)));
}
