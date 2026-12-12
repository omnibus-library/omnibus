//! Finished books: a completion comes from a 100% journal entry or a finished
//! read and counts once when both exist, every finished read counts (a reread
//! twice, a deleted or undated one never, a DNF one neither), the twelve-month
//! `books_per_month` spine, the rail's cover and rating fields and its cap,
//! a completion that outlives its book, and the windowed list of DNF reads.

use omnibus_shared::StatsRange;

use super::super::*;
use super::{
    book_id, drop_book_row, finish_journal, finish_read_status, link_author, months_ago_secs,
    rate_book, seed_user, this_month_secs, T0,
};
use crate::init_db;
use crate::test_support::seed_minimal_books;

#[tokio::test]
async fn finished_books_come_from_hundred_percent_journal_entries() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 2).await;
    let user = seed_user(&pool, "alice").await;
    let b1 = book_id(&pool, "uuid-1").await;
    link_author(&pool, b1, "Ursula K. Le Guin").await;

    // A 100% entry finishes book 1; a partial entry on book 2 does not count.
    finish_journal(&pool, user, "uuid-1", T0).await;
    sqlx::query(
        "INSERT INTO journal_entries (user_id, book_uuid, body_md, progress, created_at)
         VALUES (?, 'uuid-2', 'partway', 40, ?)",
    )
    .bind(user)
    .bind(T0)
    .execute(&pool)
    .await
    .unwrap();

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    assert_eq!(s.books_finished, 1);
    assert_eq!(s.finished_books.len(), 1);
    assert_eq!(s.finished_books[0].book_uuid, "uuid-1");
    assert_eq!(
        s.finished_books[0].author.as_deref(),
        Some("Ursula K. Le Guin")
    );
    // T0 (2023) predates the trailing-12-month window, so this fixture
    // finish doesn't land in it — just confirm the shape is always 12.
    assert_eq!(s.books_per_month.len(), 12);
}

#[tokio::test]
async fn finished_books_count_explicit_read_status_finishes() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 3).await;
    let user = seed_user(&pool, "alice").await;

    // book 1: finished via read-status only; book 2: journal only; book 3:
    // read-status 'reading' (must not count).
    finish_read_status(&pool, user, "uuid-1", T0).await;
    finish_journal(&pool, user, "uuid-2", T0).await;
    sqlx::query(
        "INSERT INTO book_read_status (user_id, book_uuid, status, updated_at)
         VALUES (?, 'uuid-3', 'reading', ?)",
    )
    .bind(user)
    .bind(T0)
    .execute(&pool)
    .await
    .unwrap();

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    assert_eq!(s.books_finished, 2);
    let uuids: Vec<&str> = s
        .finished_books
        .iter()
        .map(|b| b.book_uuid.as_str())
        .collect();
    assert!(uuids.contains(&"uuid-1"));
    assert!(uuids.contains(&"uuid-2"));
    assert!(!uuids.contains(&"uuid-3"));
}

#[tokio::test]
async fn book_finished_both_ways_counts_once() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let user = seed_user(&pool, "alice").await;

    finish_journal(&pool, user, "uuid-1", T0).await;
    finish_read_status(&pool, user, "uuid-1", T0 + 100).await;

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    assert_eq!(s.books_finished, 1);
    assert_eq!(s.finished_books.len(), 1);
    // The rail's finish time is the newest completion moment across sources.
    assert_eq!(s.finished_books[0].finished_at, T0 + 100);
}

#[tokio::test]
async fn books_per_month_returns_twelve_months_with_zeroed_gaps_and_excludes_older_finishes() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 3).await;
    let user = seed_user(&pool, "alice").await;

    let now = months_ago_secs(&pool, 0).await;
    let five_back = months_ago_secs(&pool, 5).await;
    let thirteen_back = months_ago_secs(&pool, 13).await;
    finish_journal(&pool, user, "uuid-1", now).await;
    finish_journal(&pool, user, "uuid-2", five_back).await;
    // Outside the trailing-12 window — must not appear or widen it.
    finish_journal(&pool, user, "uuid-3", thirteen_back).await;

    let months = books_per_month(&pool, user, 0).await.unwrap();

    assert_eq!(months.len(), 12);
    assert_eq!(months.iter().map(|m| m.books).sum::<i64>(), 2);
    assert_eq!(
        months.last().unwrap().books,
        1,
        "current month has 1 finish"
    );
    assert!(
        months.iter().any(|m| m.books == 0),
        "months without a finish still appear, zeroed: {months:?}"
    );
    let mut sorted = months.clone();
    sorted.sort_by(|a, b| a.month.cmp(&b.month));
    assert_eq!(months, sorted, "months come back oldest-first");
}

#[tokio::test]
async fn books_per_month_counts_a_journal_finish_beside_a_years_old_finished_read() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let user = seed_user(&pool, "alice").await;
    let now = this_month_secs(&pool).await;
    finish_read_status(&pool, user, "uuid-1", months_ago_secs(&pool, 36).await).await;
    finish_journal(&pool, user, "uuid-1", now).await;

    let months = books_per_month(&pool, user, 0).await.unwrap();

    let thirty_days = finished_count(&pool, user, now - 30 * 86_400)
        .await
        .unwrap();
    assert_eq!(thirty_days, 1);
    assert_eq!(months.iter().map(|m| m.books).sum::<i64>(), 1);
    assert_eq!(months.last().unwrap().books, 1);
}

#[tokio::test]
async fn books_per_month_never_includes_a_future_month() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let user = seed_user(&pool, "alice").await;

    let months = books_per_month(&pool, user, 0).await.unwrap();

    let current: String = sqlx::query_scalar("SELECT strftime('%Y-%m', 'now')")
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(months.len(), 12);
    assert_eq!(
        months.last().unwrap().month,
        current,
        "trailing window ends at the current month"
    );
    assert!(
        months.iter().all(|m| m.month <= current),
        "no bucket is ahead of the current month: {months:?}"
    );
}

#[tokio::test]
async fn books_per_month_counts_only_hundred_percent_journal_entries() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 2).await;
    let user = seed_user(&pool, "alice").await;
    let now = months_ago_secs(&pool, 0).await;

    finish_journal(&pool, user, "uuid-1", now).await;
    sqlx::query(
        "INSERT INTO journal_entries (user_id, book_uuid, body_md, progress, created_at)
         VALUES (?, 'uuid-2', 'partway', 40, ?)",
    )
    .bind(user)
    .bind(now)
    .execute(&pool)
    .await
    .unwrap();

    let months = books_per_month(&pool, user, 0).await.unwrap();
    assert_eq!(months.last().unwrap().books, 1);
}

#[tokio::test]
async fn books_per_month_is_empty_of_finishes_for_a_user_with_no_activity() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "loner").await;

    let months = books_per_month(&pool, user, 0).await.unwrap();
    assert_eq!(months.len(), 12);
    assert_eq!(months.iter().map(|m| m.books).sum::<i64>(), 0);
}

#[tokio::test]
async fn finished_books_carry_cover_url_only_when_the_book_has_a_cover() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 2).await;
    let user = seed_user(&pool, "alice").await;
    sqlx::query("UPDATE books SET has_cover = 1 WHERE uuid = 'uuid-1'")
        .execute(&pool)
        .await
        .unwrap();

    finish_journal(&pool, user, "uuid-1", T0).await;
    finish_journal(&pool, user, "uuid-2", T0).await;

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    let by_uuid = |u: &str| s.finished_books.iter().find(|b| b.book_uuid == u).unwrap();
    assert_eq!(
        by_uuid("uuid-1").cover_url.as_deref(),
        Some("/api/covers/uuid-1")
    );
    assert_eq!(by_uuid("uuid-2").cover_url, None);
}

#[tokio::test]
async fn finished_books_carry_the_users_rating_when_rated() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let user = seed_user(&pool, "alice").await;
    rate_book(&pool, user, "uuid-1", 9, T0).await;
    finish_journal(&pool, user, "uuid-1", T0).await;

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    assert_eq!(s.finished_books[0].rating, Some(4.5));
}

#[tokio::test]
async fn finished_books_rating_is_none_when_unrated() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let user = seed_user(&pool, "alice").await;
    finish_journal(&pool, user, "uuid-1", T0).await;

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    assert_eq!(s.finished_books[0].rating, None);
}

#[tokio::test]
async fn finished_books_rail_is_capped_but_count_is_not() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, FINISHED_BOOKS_LIMIT + 5).await;
    let user = seed_user(&pool, "finisher").await;
    for i in 1..=(FINISHED_BOOKS_LIMIT + 5) {
        finish_journal(&pool, user, &format!("uuid-{i}"), T0 + i).await;
    }

    let rail = finished_books(&pool, user, 0).await.unwrap();
    let total = finished_count(&pool, user, 0).await.unwrap();

    assert_eq!(rail.len() as i64, FINISHED_BOOKS_LIMIT);
    assert_eq!(total, FINISHED_BOOKS_LIMIT + 5);
    // Newest completions win the capped rail.
    assert_eq!(
        rail[0].book_uuid,
        format!("uuid-{}", FINISHED_BOOKS_LIMIT + 5)
    );
}

#[tokio::test]
async fn finished_metrics_agree_when_a_completion_outlives_its_book() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 2).await;
    let user = seed_user(&pool, "alice").await;
    let at = this_month_secs(&pool).await;
    finish_read_status(&pool, user, "uuid-1", at).await;
    finish_read_status(&pool, user, "uuid-2", at).await;
    drop_book_row(&pool, "uuid-2").await;

    // The headline count, the rail and the trailing-12 chart are three reads
    // of one definition; before the shared liveness filter the chart reported
    // 2 while the tile above it reported 1, for the same month.
    let headline = finished_count(&pool, user, 0).await.unwrap();
    let rail = finished_books(&pool, user, 0).await.unwrap();
    let months = books_per_month(&pool, user, 0).await.unwrap();
    assert_eq!(headline, 1);
    assert_eq!(rail.len(), 1);
    assert_eq!(months.last().unwrap().books, 1);
}

#[tokio::test]
async fn finished_books_name_a_cleared_title_untitled_rather_than_the_scanned_one() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let user = seed_user(&pool, "alice").await;
    sqlx::query("INSERT INTO metadata_overrides (book_uuid, overrides) VALUES ('uuid-1', ?)")
        .bind(r#"{"title":""}"#)
        .execute(&pool)
        .await
        .unwrap();
    finish_journal(&pool, user, "uuid-1", T0).await;

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    assert_eq!(s.finished_books[0].title, "Untitled");
}

/// `choose_tx` at `at`, committed.
async fn choose_at(
    pool: &SqlitePool,
    user: i64,
    uuid: &str,
    status: omnibus_shared::ReadingStatus,
    at: i64,
) {
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await.unwrap();
    crate::read_status::choose_tx(
        &mut tx,
        user,
        uuid,
        status,
        at,
        None,
        omnibus_shared::ReadOrigin::Manual,
    )
    .await
    .unwrap();
    tx.commit().await.unwrap();
}

/// A read of `uuid` from `start` with a ten-minute session in it, finished at
/// `start + 1_000`.
async fn read_through(pool: &SqlitePool, user: i64, uuid: &str, start: i64) {
    use omnibus_shared::ReadingStatus as S;
    choose_at(pool, user, uuid, S::Reading, start).await;
    let report = omnibus_shared::SessionReport {
        book_uuid: uuid.to_owned(),
        format: omnibus_shared::ProgressFormat::Epub,
        started_at: start + 10,
        ended_at: start + 610,
        progress_units: 600,
        device_id: None,
        client_id: None,
        utc_offset_minutes: None,
        time_zone: None,
        read_client_id: None,
    };
    crate::progress::record_session(pool, user, &report)
        .await
        .unwrap();
    choose_at(pool, user, uuid, S::Finished, start + 1_000).await;
}

#[tokio::test]
async fn reread_in_same_year_counts_twice() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let user = seed_user(&pool, "alice").await;

    read_through(&pool, user, "uuid-1", T0).await;
    read_through(&pool, user, "uuid-1", T0 + 100_000).await;

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    assert_eq!(s.books_finished, 2);
    let finishes: Vec<i64> = s.finished_books.iter().map(|b| b.finished_at).collect();
    assert_eq!(finishes, vec![T0 + 101_000, T0 + 1_000]);
}

#[tokio::test]
async fn unread_after_finish_still_counts() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let user = seed_user(&pool, "alice").await;
    read_through(&pool, user, "uuid-1", T0).await;

    choose_at(
        &pool,
        user,
        "uuid-1",
        omnibus_shared::ReadingStatus::Unread,
        T0 + 5_000,
    )
    .await;

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    assert_eq!(s.books_finished, 1);
}

#[tokio::test]
async fn undated_finished_read_not_counted() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let user = seed_user(&pool, "alice").await;
    sqlx::query(
        "INSERT INTO reading_attempts (user_id, book_uuid, outcome, origin)
         VALUES (?, 'uuid-1', 'finished', 'migration')",
    )
    .bind(user)
    .execute(&pool)
    .await
    .unwrap();

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    assert_eq!(s.books_finished, 0);
}

#[tokio::test]
async fn deleted_finished_read_leaves_stats_and_keeps_time() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let user = seed_user(&pool, "alice").await;
    read_through(&pool, user, "uuid-1", T0).await;
    let id: i64 = sqlx::query_scalar("SELECT id FROM reading_attempts")
        .fetch_one(&pool)
        .await
        .unwrap();

    crate::read_status::delete_read(&pool, user, &crate::read_status::ReadRef::Id(id))
        .await
        .unwrap();

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    assert_eq!(s.books_finished, 0);
    assert_eq!(s.reading_seconds, 600);
}

#[tokio::test]
async fn mistaken_reread_undone_leaves_books_finished_unchanged() {
    use omnibus_shared::ReadingStatus as S;
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let user = seed_user(&pool, "alice").await;
    read_through(&pool, user, "uuid-1", T0).await;

    choose_at(&pool, user, "uuid-1", S::Reading, T0 + 5_000).await;
    choose_at(&pool, user, "uuid-1", S::Finished, T0 + 5_060).await;

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    assert_eq!(s.books_finished, 1);
    assert_eq!(s.finished_books[0].finished_at, T0 + 1_000);
}

#[tokio::test]
async fn dnf_read_is_not_a_completion_and_its_time_counts() {
    use omnibus_shared::ReadingStatus as S;
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let user = seed_user(&pool, "alice").await;
    choose_at(&pool, user, "uuid-1", S::Reading, T0).await;
    super::reading_session(&pool, user, "uuid-1", T0 + 10, 3_600).await;

    choose_at(&pool, user, "uuid-1", S::Dnf, T0 + 4_000).await;

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    assert_eq!((s.books_finished, s.reading_seconds), (0, 3_600));
    assert_eq!(s.dnf_reads.len(), 1);
    assert_eq!(s.dnf_reads[0].ended_at, T0 + 4_000);
}

#[tokio::test]
async fn dnf_reads_carry_furthest_percent() {
    use omnibus_shared::ReadingStatus as S;
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let user = seed_user(&pool, "alice").await;
    choose_at(&pool, user, "uuid-1", S::Reading, T0).await;
    crate::test_support::place_position(&pool, user, "uuid-1", 34, T0 + 100).await;

    choose_at(&pool, user, "uuid-1", S::Dnf, T0 + 200).await;

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    let read = &s.dnf_reads[0];
    assert_eq!(
        (read.book_uuid.as_str(), read.furthest_percent),
        ("uuid-1", Some(34))
    );
    assert_eq!(read.ended_at_iso.as_deref(), Some("2023-11-14T22:16:40Z"));
}

#[tokio::test]
async fn dnf_read_with_no_position_has_no_percent() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let user = seed_user(&pool, "alice").await;

    choose_at(
        &pool,
        user,
        "uuid-1",
        omnibus_shared::ReadingStatus::Dnf,
        T0,
    )
    .await;

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    assert_eq!(s.dnf_reads.len(), 1);
    assert_eq!(s.dnf_reads[0].furthest_percent, None);
}

/// A DNF read of `uuid` ending at `ended_at`, deleted when `deleted`.
async fn seed_dnf_read(
    pool: &SqlitePool,
    user: i64,
    uuid: &str,
    ended_at: Option<i64>,
    deleted: bool,
) {
    sqlx::query(
        "INSERT INTO reading_attempts (user_id, book_uuid, ended_at, outcome, origin, deleted_at)
         VALUES (?, ?, ?, 'dnf', 'manual', CASE WHEN ? THEN ? END)",
    )
    .bind(user)
    .bind(uuid)
    .bind(ended_at)
    .bind(deleted)
    .bind(ended_at)
    .execute(pool)
    .await
    .unwrap();
}

#[tokio::test]
async fn dnf_reads_respect_the_window_on_the_readers_calendar() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 2).await;
    let user = seed_user(&pool, "alice").await;
    // Ten hours east of UTC: the month opens at the reader's midnight, not UTC's.
    let start = window_start(&pool, StatsRange::Month, 600).await.unwrap();
    seed_dnf_read(&pool, user, "uuid-1", Some(start), false).await;
    seed_dnf_read(&pool, user, "uuid-2", Some(start - 1), false).await;

    let s = compute(&pool, user, StatsRange::Month, 600).await.unwrap();
    let listed: Vec<&str> = s.dnf_reads.iter().map(|r| r.book_uuid.as_str()).collect();
    assert_eq!(listed, ["uuid-1"]);
}

#[tokio::test]
async fn dnf_reads_leave_out_deleted_and_undated_reads() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 3).await;
    let user = seed_user(&pool, "alice").await;
    seed_dnf_read(&pool, user, "uuid-1", Some(T0), true).await;
    seed_dnf_read(&pool, user, "uuid-2", None, false).await;
    seed_dnf_read(&pool, user, "uuid-3", Some(T0 + 10), false).await;

    let s = compute(&pool, user, StatsRange::AllTime, 0).await.unwrap();
    let listed: Vec<&str> = s.dnf_reads.iter().map(|r| r.book_uuid.as_str()).collect();
    assert_eq!(listed, ["uuid-3"]);
}
