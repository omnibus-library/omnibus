//! `record_activity_tx`, driven through the real position and session write
//! paths: a moving position opens a read on an Unread or Want to read book,
//! only real reading reopens a finished or DNF book, backlog joins the read it
//! belongs to, and an open read is updated in one statement.

use super::*;

use ReadingStatus as S;

/// `(last_activity_at, furthest_percent)` of the open read.
async fn open_read(pool: &SqlitePool, user: i64, uuid: &str) -> (Option<i64>, Option<i64>) {
    sqlx::query_as(
        "SELECT last_activity_at, furthest_percent FROM reading_attempts
          WHERE user_id = ? AND book_uuid = ? AND outcome IS NULL AND deleted_at IS NULL",
    )
    .bind(user)
    .bind(uuid)
    .fetch_one(pool)
    .await
    .unwrap()
}

/// A book read to 100% and marked finished at `T + 10`.
async fn finished_at_the_end(pool: &SqlitePool, user: i64, uuid: &str) {
    position(pool, user, uuid, 100, T).await;
    choose(pool, user, uuid, S::Finished, T + 10).await;
}

/// A book read to 34% and marked DNF at `T + 10`.
async fn dnf_at_34(pool: &SqlitePool, user: i64, uuid: &str) {
    position(pool, user, uuid, 34, T).await;
    choose(pool, user, uuid, S::Dnf, T + 10).await;
}

#[tokio::test]
async fn moving_position_opens_read_on_want_to_read_book() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::WantToRead, T).await;

    position(&pool, user, &uuid, 10, T + 100).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Reading);
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(ReadOutcome::Open, Some(T + 100), None)]
    );
}

#[tokio::test]
async fn moving_position_opens_read_on_untouched_book_dated_by_the_position() {
    let (pool, uuid, user) = fixture().await;

    position(&pool, user, &uuid, 10, T).await;

    let record = get_read_status(&pool, user, &uuid).await.unwrap().unwrap();
    assert_eq!((record.reading_status, record.updated_at), (S::Reading, T));
    assert_eq!(record.started_at, Some(T));
}

#[tokio::test]
async fn position_newer_than_an_unread_choice_marks_it_reading_at_the_position_time() {
    let (pool, uuid, user) = fixture().await;
    set_at(&pool, user, &uuid, ReadStatus::Unread, 1_000).await;

    position(&pool, user, &uuid, 10, 2_000).await;

    let stored = get_read_status(&pool, user, &uuid).await.unwrap().unwrap();
    assert_eq!(
        (stored.status, stored.updated_at),
        (ReadStatus::Reading, 2_000)
    );
}

#[tokio::test]
async fn position_older_than_an_unread_choice_opens_nothing() {
    let (pool, uuid, user) = fixture().await;
    set_at(&pool, user, &uuid, ReadStatus::Unread, 2_000).await;

    position(&pool, user, &uuid, 10, 1_000).await;

    let stored = get_read_status(&pool, user, &uuid).await.unwrap().unwrap();
    assert_eq!(
        (stored.status, stored.updated_at),
        (ReadStatus::Unread, 2_000)
    );
    assert!(reads_of(&pool, user, &uuid).await.is_empty());
}

#[tokio::test]
async fn position_leaves_a_finished_book_finished() {
    let (pool, uuid, user) = fixture().await;
    set_at(&pool, user, &uuid, ReadStatus::Finished, 1_000).await;

    position(&pool, user, &uuid, 10, 2_000).await;

    let stored = get_read_status(&pool, user, &uuid).await.unwrap().unwrap();
    assert_eq!(
        (stored.status, stored.updated_at),
        (ReadStatus::Finished, 1_000)
    );
}

#[tokio::test]
async fn unchanged_position_leaves_dnf() {
    let (pool, uuid, user) = fixture().await;
    dnf_at_34(&pool, user, &uuid).await;

    position(&pool, user, &uuid, 34, T + 200).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Dnf);
    assert_eq!(reads_of(&pool, user, &uuid).await.len(), 1);
}

#[tokio::test]
async fn moving_back_then_reading_five_minutes_on_finished_book_opens_reread() {
    let (pool, uuid, user) = fixture().await;
    finished_at_the_end(&pool, user, &uuid).await;

    position(&pool, user, &uuid, 2, T + 1_000).await;
    session(&pool, user, &uuid, T + 1_000, 300).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Rereading);
}

#[tokio::test]
async fn reading_five_minutes_then_moving_on_finished_book_opens_reread() {
    let (pool, uuid, user) = fixture().await;
    finished_at_the_end(&pool, user, &uuid).await;

    session(&pool, user, &uuid, T + 1_000, 400).await;
    assert_eq!(status_of(&pool, user, &uuid).await, S::Finished);
    position(&pool, user, &uuid, 2, T + 1_200).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Rereading);
    assert_eq!(
        reads_of(&pool, user, &uuid).await[1],
        (ReadOutcome::Open, Some(T + 1_000), None)
    );
}

#[tokio::test]
async fn leaving_the_last_page_open_after_finishing_opens_nothing() {
    let (pool, uuid, user) = fixture().await;
    finished_at_the_end(&pool, user, &uuid).await;

    for i in 0..10 {
        position(&pool, user, &uuid, 100, T + 1_000 + i * 60).await;
        session(&pool, user, &uuid, T + 1_000 + i * 60, 60).await;
    }

    assert_eq!(status_of(&pool, user, &uuid).await, S::Finished);
    assert_eq!(reads_of(&pool, user, &uuid).await.len(), 1);
}

#[tokio::test]
async fn finishing_then_a_trailing_session_on_the_last_page_opens_nothing() {
    let (pool, uuid, user) = fixture().await;
    position(&pool, user, &uuid, 80, T).await;
    session(&pool, user, &uuid, T, 60).await;
    position(&pool, user, &uuid, 100, T + 100).await;
    choose(&pool, user, &uuid, S::Finished, T + 110).await;

    session(&pool, user, &uuid, T + 120, 40).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Finished);
    assert_eq!(reads_of(&pool, user, &uuid).await.len(), 1);
}

#[tokio::test]
async fn a_move_a_day_after_a_long_sitting_on_finished_book_opens_nothing() {
    let (pool, uuid, user) = fixture().await;
    finished_at_the_end(&pool, user, &uuid).await;
    session(&pool, user, &uuid, T + 1_000, 400).await;

    position(&pool, user, &uuid, 40, T + 90_000).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Finished);
}

#[tokio::test]
async fn resent_unchanged_cfi_after_a_derived_kobo_location_opens_nothing() {
    let (pool, uuid, user) = fixture().await;
    let cfi_at = |at: i64| ProgressUpdate {
        book_uuid: uuid.clone(),
        format: ProgressFormat::Epub,
        epub_cfi: Some("epubcfi(/6/4!/4/2:0)".into()),
        audio_position_seconds: None,
        progress_percent: Some(10),
        kobo_location: None,
        book_file_id: None,
        client_updated_at: Some(at),
        read_client_id: None,
    };
    crate::progress::upsert_progress(&pool, user, &cfi_at(T))
        .await
        .unwrap();
    let location = r#"{"Value":"kobo.1.1","Type":"KoboSpan","Source":"ch1.html"}"#;
    crate::progress::attach_derived_kobo_location(&pool, user, &uuid, location, Some(10), T)
        .await
        .unwrap();
    choose(&pool, user, &uuid, S::WantToRead, T + 10).await;

    crate::progress::upsert_progress(&pool, user, &cfi_at(T + 20))
        .await
        .unwrap();

    assert_eq!(status_of(&pool, user, &uuid).await, S::WantToRead);
}

#[tokio::test]
async fn short_session_on_finished_book_opens_nothing() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;

    session(&pool, user, &uuid, T + 1_000, 120).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Finished);
    assert_eq!(reads_of(&pool, user, &uuid).await.len(), 1);
}

#[tokio::test]
async fn highlight_jump_on_finished_book_opens_nothing() {
    let (pool, uuid, user) = fixture().await;
    finished_at_the_end(&pool, user, &uuid).await;

    position(&pool, user, &uuid, 40, T + 2_000).await;
    session(&pool, user, &uuid, T + 2_000, 60).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Finished);
}

#[tokio::test]
async fn jump_away_and_back_in_one_session_opens_nothing() {
    let (pool, uuid, user) = fixture().await;
    finished_at_the_end(&pool, user, &uuid).await;

    position(&pool, user, &uuid, 40, T + 2_000).await;
    position(&pool, user, &uuid, 100, T + 2_060).await;
    session(&pool, user, &uuid, T + 2_000, 100).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Finished);
    assert_eq!(reads_of(&pool, user, &uuid).await.len(), 1);
}

#[tokio::test]
async fn highlight_jump_on_dnf_book_opens_nothing() {
    let (pool, uuid, user) = fixture().await;
    dnf_at_34(&pool, user, &uuid).await;

    position(&pool, user, &uuid, 60, T + 2_000).await;
    session(&pool, user, &uuid, T + 2_000, 60).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Dnf);
}

#[tokio::test]
async fn meaningful_session_on_dnf_book_opens_read() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Dnf, T).await;

    session(&pool, user, &uuid, T + 1_000, 300).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Reading);
}

#[tokio::test]
async fn session_that_gains_a_point_on_dnf_book_opens_read() {
    let (pool, uuid, user) = fixture().await;
    dnf_at_34(&pool, user, &uuid).await;

    position(&pool, user, &uuid, 34, T + 2_000).await;
    position(&pool, user, &uuid, 36, T + 2_060).await;
    session(&pool, user, &uuid, T + 2_000, 100).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Reading);
}

#[tokio::test]
async fn small_forward_move_on_finished_book_opens_nothing() {
    let (pool, uuid, user) = fixture().await;
    finished_at_the_end(&pool, user, &uuid).await;

    position(&pool, user, &uuid, 40, T + 2_000).await;
    position(&pool, user, &uuid, 45, T + 2_060).await;
    session(&pool, user, &uuid, T + 2_000, 100).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Finished);
}

#[tokio::test]
async fn checkpoint_rows_that_stitch_to_five_minutes_open_a_reread() {
    let (pool, uuid, user) = fixture().await;
    finished_at_the_end(&pool, user, &uuid).await;
    position(&pool, user, &uuid, 2, T + 1_000).await;

    for i in 0..4 {
        session(&pool, user, &uuid, T + 1_000 + i * 80, 70).await;
    }
    assert_eq!(
        status_of(&pool, user, &uuid).await,
        S::Finished,
        "280 s so far"
    );
    session(&pool, user, &uuid, T + 1_320, 70).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Rereading);
}

#[tokio::test]
async fn percent_arriving_after_its_session_still_opens_the_read() {
    let (pool, uuid, user) = fixture().await;
    dnf_at_34(&pool, user, &uuid).await;

    session(&pool, user, &uuid, T + 2_000, 100).await;
    assert_eq!(status_of(&pool, user, &uuid).await, S::Dnf);
    position(&pool, user, &uuid, 34, T + 2_000).await;
    position(&pool, user, &uuid, 36, T + 2_060).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Reading);
}

#[tokio::test]
async fn backlog_session_before_finish_opens_nothing() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T + 5_000).await;

    session(&pool, user, &uuid, T, 600).await;

    assert_eq!(status_of(&pool, user, &uuid).await, S::Finished);
    assert_eq!(reads_of(&pool, user, &uuid).await.len(), 1);
}

#[tokio::test]
async fn read_opened_by_real_reading_starts_at_its_sitting() {
    let (pool, uuid, user) = fixture().await;
    finished_at_the_end(&pool, user, &uuid).await;
    position(&pool, user, &uuid, 2, T + 1_100).await;

    session(&pool, user, &uuid, T + 1_000, 200).await;
    session(&pool, user, &uuid, T + 1_300, 200).await;

    let reads = reads_of(&pool, user, &uuid).await;
    assert_eq!(reads[1], (ReadOutcome::Open, Some(T + 1_000), None));
}

#[tokio::test]
async fn device_reread_on_finished_book_opens_reread() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    let mut reread = Activity::position(T + 100, false, false, None, None, ReadOrigin::Kobo);
    reread.device_reread = true;

    record_activity_tx(&mut tx, user, &uuid, &reread)
        .await
        .unwrap();
    tx.commit().await.unwrap();

    assert_eq!(status_of(&pool, user, &uuid).await, S::Rereading);
}

#[tokio::test]
async fn forward_move_sets_last_activity_and_backward_move_does_not() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Reading, T).await;

    position(&pool, user, &uuid, 0, T + 10).await;
    assert_eq!(open_read(&pool, user, &uuid).await.0, None);
    position(&pool, user, &uuid, 10, T + 20).await;
    assert_eq!(open_read(&pool, user, &uuid).await.0, Some(T + 20));
    position(&pool, user, &uuid, 5, T + 30).await;

    assert_eq!(open_read(&pool, user, &uuid).await.0, Some(T + 20));
}

#[tokio::test]
async fn furthest_percent_tracks_high_water_mark() {
    let (pool, uuid, user) = fixture().await;

    position(&pool, user, &uuid, 10, T).await;
    position(&pool, user, &uuid, 30, T + 10).await;
    position(&pool, user, &uuid, 20, T + 20).await;

    assert_eq!(open_read(&pool, user, &uuid).await.1, Some(30));
}

// The hot path's budget is one statement on `reading_attempts`. Counting sqlx's
// log events can't prove it (sqlite runs statements on a worker thread a
// thread-scoped subscriber never sees), so this proves it by removing every
// other table the slow path reads.
#[tokio::test]
async fn position_write_with_an_open_read_touches_only_the_open_read() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Reading, T).await;
    for table in [
        "book_read_status",
        "reading_progress_marks",
        "reading_sessions",
        "listening_sessions",
        "reading_attempt_tombstones",
    ] {
        sqlx::query(&format!("DROP TABLE {table}"))
            .execute(&pool)
            .await
            .unwrap();
    }
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    let forward = Activity::position(T + 10, true, true, Some(12), None, ReadOrigin::Web);

    record_activity_tx(&mut tx, user, &uuid, &forward)
        .await
        .unwrap();
    tx.commit().await.unwrap();

    assert_eq!(
        open_read(&pool, user, &uuid).await,
        (Some(T + 10), Some(12))
    );
}

#[tokio::test]
async fn record_activity_tx_returns_sqlx_when_the_reads_table_is_gone() {
    let (pool, uuid, user) = fixture().await;
    sqlx::query("DROP TABLE reading_attempts")
        .execute(&pool)
        .await
        .unwrap();
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    let moved = Activity::position(T, true, true, Some(10), None, ReadOrigin::Web);

    let err = record_activity_tx(&mut tx, user, &uuid, &moved)
        .await
        .unwrap_err();

    assert!(matches!(err, ReadStatusError::Sqlx(_)));
}
