//! Migration 0127's backfill: migrate to 0126, seed the pre-change statuses,
//! sessions and ledger slots, apply 0127 alone, and assert each status became
//! the read the spec says, with its start taken from the earliest activity.

use crate::test_support::count_rows as count;

/// Version of `0127_reading_attempts.sql`.
const READS_VERSION: i64 = 127;

/// 2026-02-01 and 2026-03-10, noon UTC: the spec's "Finished book with sessions".
const FEB_1: i64 = 1_769_947_200;
const MAR_10: i64 = 1_773_144_000;

/// A one-connection pool migrated to just below [`READS_VERSION`], with a reader
/// and two books.
async fn pool_before_reads() -> sqlx::SqlitePool {
    static MIGRATOR: sqlx::migrate::Migrator = sqlx::migrate!("./migrations");
    let pool = sqlx::sqlite::SqlitePoolOptions::new()
        .max_connections(1)
        .connect("sqlite::memory:")
        .await
        .unwrap();
    for m in MIGRATOR.iter().filter(|m| m.version < READS_VERSION) {
        sqlx::raw_sql(&m.sql).execute(&pool).await.unwrap();
    }
    sqlx::raw_sql(
        "INSERT INTO users (id, username, password_hash, is_admin) VALUES (1, 'u', 'x', 1);
         INSERT INTO scan_roots (id, path, display_name) VALUES (1, '/lib', 'Lib');
         INSERT INTO books (id, uuid, library_id, path, title)
              VALUES (1, 'b1', 1, '/lib/a.epub', 'Dracula'),
                     (2, 'b2', 1, '/lib/b.epub', 'Carmilla');",
    )
    .execute(&pool)
    .await
    .unwrap();
    pool
}

async fn apply_reads_migration(pool: &sqlx::SqlitePool) {
    static MIGRATOR: sqlx::migrate::Migrator = sqlx::migrate!("./migrations");
    let m = MIGRATOR
        .iter()
        .find(|m| m.version == READS_VERSION)
        .expect("0127 must exist");
    sqlx::raw_sql(&m.sql).execute(pool).await.unwrap();
}

async fn seed(pool: &sqlx::SqlitePool, sql: &str) {
    sqlx::raw_sql(sql).execute(pool).await.unwrap();
}

/// `(started_at, ended_at, outcome, furthest_percent)` of the one read of `book`.
async fn only_read(
    pool: &sqlx::SqlitePool,
    book: &str,
) -> (Option<i64>, Option<i64>, Option<String>, Option<i64>) {
    sqlx::query_as(
        "SELECT started_at, ended_at, outcome, furthest_percent FROM reading_attempts
          WHERE user_id = 1 AND book_uuid = ?",
    )
    .bind(book)
    .fetch_one(pool)
    .await
    .unwrap()
}

#[tokio::test]
async fn migration_backfills_finished_row_as_finished_read_with_earliest_session_start() {
    let pool = pool_before_reads().await;
    seed(
        &pool,
        &format!(
            "INSERT INTO book_read_status (user_id, book_uuid, status, updated_at, finished_at)
                  VALUES (1, 'b1', 'finished', {MAR_10}, {MAR_10});
             INSERT INTO reading_sessions (user_id, book_uuid, started_at, ended_at, seconds_read)
                  VALUES (1, 'b1', {FEB_1}, {FEB_1} + 600, 600),
                         (1, 'b1', {FEB_1} + 86400, {FEB_1} + 87000, 600);"
        ),
    )
    .await;

    apply_reads_migration(&pool).await;

    let read = only_read(&pool, "b1").await;
    assert_eq!(
        read,
        (Some(FEB_1), Some(MAR_10), Some("finished".into()), None)
    );
    let (status, finished_at, read_count): (String, Option<i64>, i64) = sqlx::query_as(
        "SELECT status, finished_at, read_count FROM book_read_status WHERE book_uuid = 'b1'",
    )
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(
        (status.as_str(), finished_at, read_count),
        ("finished", Some(MAR_10), 1)
    );
}

#[tokio::test]
async fn migration_backfills_reading_row_as_open_read_with_current_percent() {
    let pool = pool_before_reads().await;
    seed(
        &pool,
        &format!(
            "INSERT INTO book_read_status (user_id, book_uuid, status, updated_at)
                  VALUES (1, 'b1', 'reading', {MAR_10});
             INSERT INTO reading_progress (user_id, book_uuid, format, progress_percent, updated_at)
                  VALUES (1, 'b1', 'epub', 42, {MAR_10});
             INSERT INTO listening_sessions
                  (user_id, book_uuid, started_at, ended_at, seconds_listened)
                  VALUES (1, 'b1', {FEB_1}, {FEB_1} + 600, 600);"
        ),
    )
    .await;

    apply_reads_migration(&pool).await;

    assert_eq!(
        only_read(&pool, "b1").await,
        (Some(FEB_1), None, None, Some(42))
    );
    let (started_at, last_activity): (Option<i64>, Option<i64>) = sqlx::query_as(
        "SELECT rs.started_at, ra.last_activity_at FROM book_read_status rs
           JOIN reading_attempts ra ON ra.user_id = rs.user_id AND ra.book_uuid = rs.book_uuid",
    )
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!((started_at, last_activity), (Some(FEB_1), Some(MAR_10)));
}

#[tokio::test]
async fn migration_leaves_start_unknown_when_no_session_or_slot() {
    let pool = pool_before_reads().await;
    seed(
        &pool,
        "INSERT INTO book_read_status (user_id, book_uuid, status, updated_at)
              VALUES (1, 'b1', 'reading', 5000);",
    )
    .await;

    apply_reads_migration(&pool).await;

    assert_eq!(only_read(&pool, "b1").await, (None, None, None, None));
    let last_activity: Option<i64> =
        sqlx::query_scalar("SELECT last_activity_at FROM reading_attempts")
            .fetch_one(&pool)
            .await
            .unwrap();
    assert_eq!(last_activity, None);
}

#[tokio::test]
async fn migration_leaves_start_unknown_when_first_activity_is_after_the_finish() {
    let pool = pool_before_reads().await;
    seed(
        &pool,
        &format!(
            "INSERT INTO book_read_status (user_id, book_uuid, status, updated_at, finished_at)
                  VALUES (1, 'b1', 'finished', {FEB_1}, {FEB_1});
             INSERT INTO reading_sessions (user_id, book_uuid, started_at, ended_at, seconds_read)
                  VALUES (1, 'b1', {MAR_10}, {MAR_10} + 600, 600);"
        ),
    )
    .await;

    apply_reads_migration(&pool).await;

    assert_eq!(
        only_read(&pool, "b1").await,
        (None, Some(FEB_1), Some("finished".into()), None)
    );
}

#[tokio::test]
async fn migration_takes_the_earlier_of_session_and_ledger_slot() {
    let pool = pool_before_reads().await;
    let slot = (FEB_1 - 86_400) / 900;
    seed(
        &pool,
        &format!(
            "INSERT INTO book_read_status (user_id, book_uuid, status, updated_at, finished_at)
                  VALUES (1, 'b1', 'finished', {MAR_10}, {MAR_10});
             INSERT INTO reading_sessions (user_id, book_uuid, started_at, ended_at, seconds_read)
                  VALUES (1, 'b1', {FEB_1}, {FEB_1} + 600, 600);
             INSERT INTO reading_progress_slots (user_id, book_uuid, format, slot, percent_gained)
                  VALUES (1, 'b1', 'epub', {slot}, 3);"
        ),
    )
    .await;

    apply_reads_migration(&pool).await;

    assert_eq!(only_read(&pool, "b1").await.0, Some(slot * 900));
}

#[tokio::test]
async fn migration_keeps_an_unread_choice_as_chosen() {
    let pool = pool_before_reads().await;
    seed(
        &pool,
        "INSERT INTO book_read_status (user_id, book_uuid, status, updated_at)
              VALUES (1, 'b1', 'unread', 7000);",
    )
    .await;

    apply_reads_migration(&pool).await;

    let row: (String, Option<String>, Option<i64>, i64) = sqlx::query_as(
        "SELECT status, chosen, chosen_at, read_count FROM book_read_status WHERE book_uuid = 'b1'",
    )
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(row, ("unread".into(), Some("unread".into()), Some(7000), 0));
    assert_eq!(
        count(&pool, "SELECT COUNT(*) FROM reading_attempts").await,
        0
    );
}

#[tokio::test]
async fn migration_leaves_journal_completions_alone() {
    let pool = pool_before_reads().await;
    seed(
        &pool,
        "INSERT INTO journal_entries (user_id, book_uuid, body_md, progress, created_at, updated_at)
              VALUES (1, 'b1', 'done', 100, 3000, 3000);",
    )
    .await;

    apply_reads_migration(&pool).await;

    assert_eq!(
        count(&pool, "SELECT COUNT(*) FROM reading_attempts").await,
        0
    );
    assert_eq!(
        count(&pool, "SELECT COUNT(*) FROM journal_entries").await,
        1
    );
}

#[tokio::test]
async fn migration_keeps_auto_started_and_updated_at() {
    let pool = pool_before_reads().await;
    seed(
        &pool,
        "INSERT INTO book_read_status (id, user_id, book_uuid, status, updated_at, auto_started)
              VALUES (9, 1, 'b1', 'reading', 4321, 1);",
    )
    .await;

    apply_reads_migration(&pool).await;

    let row: (i64, i64, i64) = sqlx::query_as(
        "SELECT id, updated_at, auto_started FROM book_read_status WHERE book_uuid = 'b1'",
    )
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(row, (9, 4321, 1));
}

#[tokio::test]
async fn migration_creates_at_most_one_open_read_per_reader_and_book() {
    let pool = pool_before_reads().await;
    seed(
        &pool,
        "INSERT INTO users (id, username, password_hash) VALUES (2, 'v', 'x');
         INSERT INTO book_read_status (user_id, book_uuid, status, updated_at)
              VALUES (1, 'b1', 'reading', 1), (1, 'b2', 'reading', 1), (2, 'b1', 'reading', 1);",
    )
    .await;

    apply_reads_migration(&pool).await;

    assert_eq!(
        count(
            &pool,
            "SELECT COUNT(*) FROM reading_attempts WHERE outcome IS NULL"
        )
        .await,
        3
    );
    // The partial unique index refuses a second open read for the same pair.
    let dup = sqlx::query(
        "INSERT INTO reading_attempts (user_id, book_uuid, origin) VALUES (1, 'b1', 'manual')",
    )
    .execute(&pool)
    .await;
    assert!(dup.is_err());
}
