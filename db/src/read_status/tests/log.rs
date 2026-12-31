//! `list_reads` and `read_sessions`: numbering from the oldest, newest first,
//! numbers closing up after a delete, and each sitting placed in the read whose
//! span holds its start.

use omnibus_shared::SessionFormat;

use super::*;

use ReadingStatus as S;

/// Insert a read directly, for spans the rules engine never produces itself.
async fn raw_read(
    pool: &SqlitePool,
    user: i64,
    uuid: &str,
    started_at: Option<i64>,
    ended_at: Option<i64>,
    outcome: &str,
) -> i64 {
    sqlx::query_scalar(
        "INSERT INTO reading_attempts (user_id, book_uuid, started_at, ended_at, outcome, origin)
         VALUES (?, ?, ?, ?, ?, 'migration') RETURNING id",
    )
    .bind(user)
    .bind(uuid)
    .bind(started_at)
    .bind(ended_at)
    .bind(outcome)
    .fetch_one(pool)
    .await
    .unwrap()
}

/// Start times of the sittings in read `id`, newest first.
async fn sitting_starts(pool: &SqlitePool, user: i64, id: i64) -> Vec<i64> {
    read_sessions(pool, user, id)
        .await
        .unwrap()
        .unwrap()
        .iter()
        .map(|e| e.started_at)
        .collect()
}

/// A finished read with a session, then an open reread with a session.
async fn two_reads(pool: &SqlitePool, user: i64, uuid: &str) -> Vec<ReadingAttempt> {
    choose(pool, user, uuid, S::Reading, T).await;
    session(pool, user, uuid, T + 10, 600).await;
    choose(pool, user, uuid, S::Finished, T + 1_000).await;
    choose(pool, user, uuid, S::Reading, T + 5_000).await;
    session(pool, user, uuid, T + 5_010, 600).await;
    list_reads(pool, user, uuid).await.unwrap()
}

#[tokio::test]
async fn sessions_are_assigned_to_the_read_spanning_them() {
    let (pool, uuid, user) = fixture().await;
    let reads = two_reads(&pool, user, &uuid).await;

    assert_eq!(sitting_starts(&pool, user, reads[1].id).await, vec![T + 10]);
    assert_eq!(
        sitting_starts(&pool, user, reads[0].id).await,
        vec![T + 5_010]
    );
    assert_eq!((reads[0].seconds, reads[1].seconds), (600, 600));
}

#[tokio::test]
async fn ebook_and_audio_sessions_share_a_read() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Reading, T).await;
    session(&pool, user, &uuid, T + 10, 600).await;
    let audio = SessionReport {
        book_uuid: uuid.clone(),
        format: ProgressFormat::Audio,
        started_at: T + 3_000,
        ended_at: T + 3_600,
        progress_units: 600,
        device_id: None,
        client_id: None,
        utc_offset_minutes: None,
        time_zone: None,
        read_client_id: None,
    };
    crate::progress::record_session(&pool, user, &audio)
        .await
        .unwrap();

    let read = list_reads(&pool, user, &uuid).await.unwrap().remove(0);
    let entries = read_sessions(&pool, user, read.id).await.unwrap().unwrap();

    let formats: Vec<SessionFormat> = entries.iter().map(|e| e.format).collect();
    assert_eq!(
        formats,
        vec![SessionFormat::Listening, SessionFormat::Reading]
    );
    assert_eq!(read.seconds, 1_200);
}

#[tokio::test]
async fn session_outside_every_read_is_in_no_read_and_still_counts() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;

    session(&pool, user, &uuid, T + 1_000, 120).await;

    let read = list_reads(&pool, user, &uuid).await.unwrap().remove(0);
    assert!(sitting_starts(&pool, user, read.id).await.is_empty());
    assert_eq!(read.seconds, 0);
    let rows: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM reading_sessions WHERE user_id = ?")
        .bind(user)
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(rows, 1);
}

#[tokio::test]
async fn read_with_unknown_start_begins_where_the_previous_ended() {
    let (pool, uuid, user) = fixture().await;
    raw_read(&pool, user, &uuid, None, Some(T), "dnf").await;
    let second = raw_read(&pool, user, &uuid, None, Some(T + 5_000), "finished").await;

    session(&pool, user, &uuid, T + 1_000, 600).await;

    assert_eq!(sitting_starts(&pool, user, second).await, vec![T + 1_000]);
}

#[tokio::test]
async fn overlapping_reads_give_the_sitting_to_the_later_started() {
    let (pool, uuid, user) = fixture().await;
    let earlier = raw_read(&pool, user, &uuid, Some(T), Some(T + 5_000), "finished").await;
    let later = raw_read(&pool, user, &uuid, Some(T + 1_000), Some(T + 6_000), "dnf").await;

    session(&pool, user, &uuid, T + 2_000, 600).await;

    assert_eq!(sitting_starts(&pool, user, later).await, vec![T + 2_000]);
    assert!(sitting_starts(&pool, user, earlier).await.is_empty());
}

#[tokio::test]
async fn read_numbers_close_up_after_delete() {
    let (pool, uuid, user) = fixture().await;
    raw_read(&pool, user, &uuid, Some(T), Some(T + 100), "finished").await;
    let second = raw_read(&pool, user, &uuid, Some(T + 200), Some(T + 300), "dnf").await;
    let third = raw_read(&pool, user, &uuid, Some(T + 400), Some(T + 500), "finished").await;

    delete_read(&pool, user, &ReadRef::Id(second))
        .await
        .unwrap();

    let reads = list_reads(&pool, user, &uuid).await.unwrap();
    let numbered: Vec<(i64, i64)> = reads.iter().map(|r| (r.id, r.number)).collect();
    assert_eq!(numbered[0], (third, 2));
    assert_eq!(numbered.len(), 2);
}

#[tokio::test]
async fn list_reads_returns_newest_first() {
    let (pool, uuid, user) = fixture().await;
    raw_read(&pool, user, &uuid, None, Some(T), "finished").await;
    sqlx::query(
        "INSERT INTO reading_attempts
             (user_id, book_uuid, started_at, ended_at, outcome, furthest_percent, origin)
         VALUES (?, ?, ?, ?, 'dnf', 34, 'manual')",
    )
    .bind(user)
    .bind(&uuid)
    .bind(T + 1_000)
    .bind(T + 2_000)
    .execute(&pool)
    .await
    .unwrap();
    choose(&pool, user, &uuid, S::Reading, T + 5_000).await;

    let reads = list_reads(&pool, user, &uuid).await.unwrap();

    let shape: Vec<(i64, ReadOutcome, Option<i64>)> = reads
        .iter()
        .map(|r| (r.number, r.outcome, r.furthest_percent))
        .collect();
    assert_eq!(
        shape,
        vec![
            (3, ReadOutcome::Open, None),
            (2, ReadOutcome::Dnf, Some(34)),
            (1, ReadOutcome::Finished, None),
        ]
    );
    assert_eq!(reads[2].started_at_iso, None);
}

#[tokio::test]
async fn list_reads_returns_book_not_found_for_unknown_uuid() {
    let (pool, _uuid, user) = fixture().await;

    let err = list_reads(&pool, user, "nope").await.unwrap_err();

    assert!(matches!(err, ReadStatusError::BookNotFound));
}

#[tokio::test]
async fn read_sessions_returns_none_for_another_readers_read() {
    let (pool, uuid, a) = fixture().await;
    let b = seed_user(&pool, "other").await;
    let reads = two_reads(&pool, a, &uuid).await;

    assert_eq!(read_sessions(&pool, b, reads[0].id).await.unwrap(), None);
}
