//! `choose_tx`, one test per scenario of the `reading-status` choice
//! requirements: Reading and Rereading open a read, Finished and DNF close it,
//! Unread and Want to read close it as DNF, a read with no reading in it is
//! removed on a switch away, and an explicit finish overrides an older choice.

use super::*;

use ReadOutcome::{Dnf, Finished, Open};
use ReadingStatus as S;

#[tokio::test]
async fn choose_want_to_read_leaves_another_readers_status_alone() {
    let (pool, uuid, a) = fixture().await;
    let b = seed_user(&pool, "other").await;
    choose(&pool, b, &uuid, S::Finished, T).await;

    choose(&pool, a, &uuid, S::WantToRead, T + 10).await;

    assert_eq!(status_of(&pool, a, &uuid).await, S::WantToRead);
    assert_eq!(status_of(&pool, b, &uuid).await, S::Finished);
}

#[tokio::test]
async fn finishing_a_reread_leaves_two_finished_reads_with_their_own_times() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Reading, T).await;
    session(&pool, user, &uuid, T + 10, 600).await;
    choose(&pool, user, &uuid, S::Finished, T + 1_000).await;

    choose(&pool, user, &uuid, S::Reading, T + 5_000).await;
    session(&pool, user, &uuid, T + 5_010, 600).await;
    let record = choose(&pool, user, &uuid, S::Finished, T + 6_000).await;

    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![
            (Finished, Some(T), Some(T + 1_000)),
            (Finished, Some(T + 5_000), Some(T + 6_000)),
        ]
    );
    assert_eq!((record.reading_status, record.read_count), (S::Finished, 2));
}

#[tokio::test]
async fn choose_reading_while_a_read_is_open_adds_no_read() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Reading, T).await;

    let record = choose(&pool, user, &uuid, S::Reading, T + 60).await;

    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Open, Some(T), None)]
    );
    assert_eq!(record.started_at, Some(T));
}

#[tokio::test]
async fn choose_unread_on_finished_book_keeps_the_finished_read() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;

    let record = choose(&pool, user, &uuid, S::Unread, T + 60).await;

    assert_eq!(record.reading_status, S::Unread);
    assert_eq!(record.status, ReadStatus::Unread);
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Finished, None, Some(T))]
    );
    assert!(record.has_finished_read);
}

#[tokio::test]
async fn choose_reading_on_finished_book_opens_reread() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;

    let record = choose(&pool, user, &uuid, S::Reading, T + 60).await;

    assert_eq!(record.reading_status, S::Rereading);
    assert_eq!(record.status, ReadStatus::Reading);
    assert_eq!(reads_of(&pool, user, &uuid).await.len(), 2);
}

#[tokio::test]
async fn choose_rereading_without_finish_opens_reading() {
    let (pool, uuid, user) = fixture().await;

    let record = choose(&pool, user, &uuid, S::Rereading, T).await;

    assert_eq!(record.reading_status, S::Reading);
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Open, Some(T), None)]
    );
}

#[tokio::test]
async fn choose_finished_closes_the_open_read_now() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Reading, T).await;
    session(&pool, user, &uuid, T + 10, 600).await;

    let record = choose(&pool, user, &uuid, S::Finished, T + 1_000).await;

    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Finished, Some(T), Some(T + 1_000))]
    );
    assert_eq!(
        (record.reading_status, record.finished_at),
        (S::Finished, Some(T + 1_000))
    );
}

#[tokio::test]
async fn choose_finished_twice_reuses_latest_finished_read() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;
    choose(&pool, user, &uuid, S::Unread, T + 60).await;

    let record = choose(&pool, user, &uuid, S::Finished, T + 120).await;

    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Finished, None, Some(T))]
    );
    assert_eq!(
        (record.reading_status, record.finished_at),
        (S::Finished, Some(T))
    );
    assert_eq!(record.chosen, None);
}

#[tokio::test]
async fn choose_dnf_on_untouched_book_records_an_unstarted_dnf_read() {
    let (pool, uuid, user) = fixture().await;

    let record = choose(&pool, user, &uuid, S::Dnf, T).await;

    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Dnf, None, Some(T))]
    );
    assert_eq!(
        (record.reading_status, record.stopped_at),
        (S::Dnf, Some(T))
    );
    assert_eq!(record.status, ReadStatus::Reading);
}

#[tokio::test]
async fn choose_unread_closes_open_read_as_dnf() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Reading, T).await;
    session(&pool, user, &uuid, T + 10, 600).await;

    let record = choose(&pool, user, &uuid, S::Unread, T + 1_000).await;

    assert_eq!(record.reading_status, S::Unread);
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Dnf, Some(T), Some(T + 1_000))]
    );
}

#[tokio::test]
async fn choose_want_to_read_keeps_finished_reads() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;

    let record = choose(&pool, user, &uuid, S::WantToRead, T + 60).await;

    assert_eq!(record.reading_status, S::WantToRead);
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Finished, None, Some(T))]
    );
    assert_eq!((record.finished_at, record.started_at), (None, None));
    assert_eq!(record.read_count, 1);
}

#[tokio::test]
async fn choose_finished_on_reread_with_no_reading_restores_earlier_finish() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;
    choose(&pool, user, &uuid, S::Reading, T + 60).await;

    let record = choose(&pool, user, &uuid, S::Finished, T + 120).await;

    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Finished, None, Some(T))]
    );
    assert_eq!(
        (record.reading_status, record.finished_at),
        (S::Finished, Some(T))
    );
}

#[tokio::test]
async fn choose_finished_right_after_reading_with_a_handle_records_a_finished_read() {
    let (pool, uuid, user) = fixture().await;
    choose_with(&pool, user, &uuid, S::Reading, T, Some("h1")).await;

    let record = choose_with(&pool, user, &uuid, S::Finished, T + 30, Some("h1")).await;

    assert_eq!(
        (record.reading_status, record.finished_at),
        (S::Finished, Some(T + 30))
    );
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Finished, None, Some(T + 30))]
    );
    // The removed read's handle stays spent: a replayed start with it opens nothing.
    choose_with(&pool, user, &uuid, S::Reading, T + 60, Some("h1")).await;
    assert_eq!(reads_of(&pool, user, &uuid).await.len(), 1);
}

#[tokio::test]
async fn choose_finished_with_a_fresh_handle_over_an_empty_read_keeps_that_handle() {
    let (pool, uuid, user) = fixture().await;
    choose_with(&pool, user, &uuid, S::Reading, T, Some("h1")).await;

    choose_with(&pool, user, &uuid, S::Finished, T + 30, Some("h2")).await;

    let handles: Vec<Option<String>> = sqlx::query_scalar(
        "SELECT client_id FROM reading_attempts WHERE user_id = ? AND book_uuid = ?",
    )
    .bind(user)
    .bind(&uuid)
    .fetch_all(&pool)
    .await
    .unwrap();
    assert_eq!(handles, vec![Some("h2".to_owned())]);
}

#[tokio::test]
async fn choose_finished_on_a_handled_reread_with_no_reading_restores_earlier_finish() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;
    choose_with(&pool, user, &uuid, S::Reading, T + 60, Some("h2")).await;

    let record = choose_with(&pool, user, &uuid, S::Finished, T + 120, Some("h2")).await;

    assert_eq!(
        (record.reading_status, record.finished_at),
        (S::Finished, Some(T))
    );
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Finished, None, Some(T))]
    );
}

#[tokio::test]
async fn choose_unread_on_read_with_no_reading_leaves_no_read() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Reading, T).await;

    let record = choose(&pool, user, &uuid, S::Unread, T + 60).await;

    assert!(reads_of(&pool, user, &uuid).await.is_empty());
    assert_eq!((record.reading_status, record.read_count), (S::Unread, 0));
}

#[tokio::test]
async fn choose_unread_after_a_session_keeps_the_read_as_dnf() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Reading, T).await;
    session(&pool, user, &uuid, T + 10, 600).await;

    choose(&pool, user, &uuid, S::Unread, T + 1_000).await;

    assert_eq!(reads_of(&pool, user, &uuid).await.len(), 1);
    assert_eq!(reads_of(&pool, user, &uuid).await[0].0, Dnf);
}

#[tokio::test]
async fn choose_unread_after_a_twenty_second_session_removes_the_read() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Reading, T).await;
    session(&pool, user, &uuid, T + 10, 20).await;

    let record = choose(&pool, user, &uuid, S::Unread, T + 1_000).await;

    assert!(reads_of(&pool, user, &uuid).await.is_empty());
    assert_eq!(record.reading_status, S::Unread);
}

#[tokio::test]
async fn choose_finished_keeps_an_older_want_to_read_choice_for_later() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::WantToRead, T).await;

    let record = choose(&pool, user, &uuid, S::Finished, T + 60).await;

    assert_eq!(record.reading_status, S::Finished);
    assert_eq!(record.chosen, Some(S::WantToRead));
}

#[tokio::test]
async fn choose_finished_overrides_a_choice_made_in_the_same_second() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::WantToRead, T).await;

    let record = choose(&pool, user, &uuid, S::Finished, T).await;

    assert_eq!((record.reading_status, record.chosen), (S::Finished, None));
}

#[tokio::test]
async fn choose_dnf_closes_an_empty_open_read() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Reading, T).await;

    choose(&pool, user, &uuid, S::Dnf, T + 60).await;

    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Dnf, Some(T), Some(T + 60))]
    );
}

#[tokio::test]
async fn choose_finished_over_an_empty_read_after_a_dnf_records_a_finish() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Dnf, T).await;
    choose(&pool, user, &uuid, S::Reading, T + 60).await;

    let record = choose(&pool, user, &uuid, S::Finished, T + 120).await;

    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Dnf, None, Some(T)), (Finished, None, Some(T + 120))]
    );
    assert_eq!(record.reading_status, S::Finished);
}

#[tokio::test]
async fn choose_dnf_dated_before_the_read_began_leaves_it_open() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Reading, T).await;
    session(&pool, user, &uuid, T + 10, 600).await;

    let record = choose(&pool, user, &uuid, S::Dnf, T - 500).await;

    assert_eq!(record.reading_status, S::Reading);
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Open, Some(T), None)]
    );
}

/// A book a position opened at `T + 500` and moved on at `T + 600`.
async fn opened_by_positions(pool: &SqlitePool, user: i64, uuid: &str) {
    position(pool, user, uuid, 10, T + 500).await;
    position(pool, user, uuid, 20, T + 600).await;
}

#[tokio::test]
async fn set_read_status_dated_before_the_open_read_leaves_it_open() {
    let (pool, uuid, user) = fixture().await;
    opened_by_positions(&pool, user, &uuid).await;
    let mut unread = SetReadStatus::new(uuid.clone(), S::Unread);
    unread.at = Some(T + 100);

    let record = set_read_status(&pool, user, &unread).await.unwrap();

    assert_eq!(
        (record.reading_status, record.updated_at),
        (S::Reading, T + 500)
    );
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Open, Some(T + 500), None)]
    );
}

#[tokio::test]
async fn stale_koreader_write_loses_after_a_choice_dated_before_the_read() {
    let (pool, uuid, user) = fixture().await;
    opened_by_positions(&pool, user, &uuid).await;
    let mut unread = SetReadStatus::new(uuid.clone(), S::Unread);
    unread.at = Some(T + 100);
    set_read_status(&pool, user, &unread).await.unwrap();
    let before = get_read_status(&pool, user, &uuid).await.unwrap();

    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    let finished = SetReadStatus::new(uuid.clone(), S::Finished);
    set_read_status_at_from_tx(&mut tx, user, &finished, T + 200, ReadOrigin::Koreader)
        .await
        .unwrap();
    tx.commit().await.unwrap();

    assert_eq!(get_read_status(&pool, user, &uuid).await.unwrap(), before);
    assert_eq!(reads_of(&pool, user, &uuid).await.len(), 1);
}

#[tokio::test]
async fn koreader_finish_dated_before_a_read_positions_opened_records_its_own_read() {
    let (pool, uuid, user) = fixture().await;
    opened_by_positions(&pool, user, &uuid).await;

    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    let finished = SetReadStatus::new(uuid.clone(), S::Finished);
    let record =
        set_read_status_at_from_tx(&mut tx, user, &finished, T + 200, ReadOrigin::Koreader)
            .await
            .unwrap();
    tx.commit().await.unwrap();

    assert_eq!(record.reading_status, S::Rereading);
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Open, Some(T + 500), None), (Finished, None, Some(T + 200))]
    );
    let log = list_reads(&pool, user, &uuid).await.unwrap();
    assert_eq!(
        log.iter()
            .map(|r| (r.number, r.outcome))
            .collect::<Vec<_>>(),
        vec![(2, Open), (1, Finished)]
    );
}

#[tokio::test]
async fn set_read_status_finish_dated_before_the_open_read_records_a_read_before_it() {
    let (pool, uuid, user) = fixture().await;
    opened_by_positions(&pool, user, &uuid).await;
    let mut finished = SetReadStatus::new(uuid.clone(), S::Finished);
    finished.at = Some(T + 200);

    let record = set_read_status(&pool, user, &finished).await.unwrap();

    assert_eq!(
        (record.reading_status, record.has_finished_read),
        (S::Rereading, true)
    );
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Open, Some(T + 500), None), (Finished, None, Some(T + 200))]
    );
}

#[tokio::test]
async fn late_finish_already_covered_by_a_finished_read_adds_nothing() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;
    choose(&pool, user, &uuid, S::Reading, T + 1_000).await;
    let mut echo = SetReadStatus::new(uuid.clone(), S::Finished);
    echo.at = Some(T + 500);

    let record = set_read_status(&pool, user, &echo).await.unwrap();

    assert_eq!(record.reading_status, S::Rereading);
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Finished, None, Some(T)), (Open, Some(T + 1_000), None)]
    );
}

#[tokio::test]
async fn choose_finished_on_a_mistaken_reread_ignores_reading_from_before_it() {
    let (pool, uuid, user) = fixture().await;
    choose(&pool, user, &uuid, S::Finished, T).await;
    session(&pool, user, &uuid, T + 1_000, 180).await;
    choose(&pool, user, &uuid, S::Rereading, T + 1_200).await;
    session(&pool, user, &uuid, T + 1_300, 20).await;

    let record = choose(&pool, user, &uuid, S::Finished, T + 1_400).await;

    assert_eq!(record.reading_status, S::Finished);
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Finished, None, Some(T))]
    );
}

#[tokio::test]
async fn set_read_status_keeps_the_client_time_of_an_offline_finish() {
    let (pool, uuid, user) = fixture().await;
    let mut finish = SetReadStatus::new(uuid.clone(), S::Finished);
    finish.at = Some(T);

    let record = set_read_status(&pool, user, &finish).await.unwrap();

    assert_eq!(record.finished_at, Some(T));
    assert_eq!(
        reads_of(&pool, user, &uuid).await,
        vec![(Finished, None, Some(T))]
    );
}

#[tokio::test]
async fn set_read_status_clamps_a_future_client_time_to_now() {
    let (pool, uuid, user) = fixture().await;
    let now = crate::auth::now_unix();
    let mut finish = SetReadStatus::new(uuid.clone(), S::Finished);
    finish.at = Some(now + 3_600);

    let record = set_read_status(&pool, user, &finish).await.unwrap();

    assert!(record.finished_at.is_some_and(|t| t <= now + 5));
}
