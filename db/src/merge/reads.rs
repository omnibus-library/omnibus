//! Reads across a merge and its undo. `reading_attempts` rows follow the book
//! like any other retargeted row; what needs settling is the one-open-read rule
//! and the summary row each reader's status is cached in.
//!
//! A reader with a read open on both books keeps the later-started one open and
//! the other closes as DNF, recorded so undo can reopen it. The surviving
//! summary is then worked out again from the merged reads rather than trusted
//! to the latest-wins dedupe, keeping the newer of the two Unread / Want to read
//! choices.
//!
//! A snapshot written before reads existed names none: the upgrade made one read
//! on the survivor from the merged status. Undo then gives each book a read that
//! matches the status the snapshot restores to it, so working the status out again
//! keeps that status.

use sqlx::Transaction;

use crate::read_status::{resummarize_tx, ReadStatusError};

use super::curation::{ClosedRead, CurationSnapshot, ReadStatusRow};
use super::MergeError;

impl From<ReadStatusError> for MergeError {
    fn from(e: ReadStatusError) -> Self {
        match e {
            ReadStatusError::BookNotFound => Self::BookNotFound("read status".into()),
            ReadStatusError::Sqlx(inner) => Self::Db(inner),
        }
    }
}

/// Before the retarget: for each reader with an open read on both books, close
/// the earlier-started one (an unknown start counts as earliest; a tie closes the
/// source's) as DNF at the merge time, never before it began.
pub(super) async fn settle_open_reads(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    source_uuid: &str,
    target_uuid: &str,
) -> Result<Vec<ClosedRead>, sqlx::Error> {
    let pairs: Vec<(i64, Option<i64>, i64, Option<i64>)> = sqlx::query_as(
        "SELECT s.id, s.started_at, t.id, t.started_at
           FROM reading_attempts s
           JOIN reading_attempts t
             ON t.user_id = s.user_id AND t.book_uuid = ?2
            AND t.outcome IS NULL AND t.deleted_at IS NULL
          WHERE s.book_uuid = ?1 AND s.outcome IS NULL AND s.deleted_at IS NULL",
    )
    .bind(source_uuid)
    .bind(target_uuid)
    .fetch_all(&mut **tx)
    .await?;
    let now = crate::auth::now_unix();
    let mut closed = Vec::new();
    for (source_id, source_start, target_id, target_start) in pairs {
        let (id, start) = if source_start <= target_start {
            (source_id, source_start)
        } else {
            (target_id, target_start)
        };
        let ended_at = start.map_or(now, |s| s.max(now));
        sqlx::query("UPDATE reading_attempts SET outcome = 'dnf', ended_at = ? WHERE id = ?")
            .bind(ended_at)
            .bind(id)
            .execute(&mut **tx)
            .await?;
        closed.push(ClosedRead { id, ended_at });
    }
    Ok(closed)
}

/// After the retarget: give each reader on the target the newer of the two
/// pre-merge choices and work their status out again from the merged reads.
pub(super) async fn settle_summaries(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    target_uuid: &str,
    source_pre: &[ReadStatusRow],
    target_pre: &[ReadStatusRow],
) -> Result<(), MergeError> {
    for user in readers_of(tx, &[target_uuid]).await? {
        let newest = source_pre
            .iter()
            .chain(target_pre)
            .filter(|r| r.user_id == user && r.chosen.is_some())
            .max_by_key(|r| r.chosen_at);
        if let Some(row) = newest {
            sqlx::query(
                "UPDATE book_read_status SET chosen = ?, chosen_at = ?
                  WHERE user_id = ? AND book_uuid = ?",
            )
            .bind(&row.chosen)
            .bind(row.chosen_at)
            .bind(user)
            .bind(target_uuid)
            .execute(&mut **tx)
            .await?;
        }
        resummarize_tx(tx, user, target_uuid).await?;
    }
    Ok(())
}

/// During undo, once the reads are back on their books: reopen each read the merge
/// closed that still ends where the merge ended it (a reader who changed it since
/// keeps their change), give a snapshot from before reads its matching reads, then
/// work every reader's status out again on both books.
pub(super) async fn restore_reads(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    source_uuid: &str,
    target_uuid: &str,
    snap: &CurationSnapshot,
) -> Result<(), MergeError> {
    for read in &snap.closed_open_reads {
        sqlx::query(
            "UPDATE reading_attempts SET outcome = NULL, ended_at = NULL
              WHERE id = ?1 AND outcome = 'dnf' AND ended_at = ?2 AND deleted_at IS NULL
                AND NOT EXISTS (
                    SELECT 1 FROM reading_attempts o
                     WHERE o.user_id = reading_attempts.user_id
                       AND o.book_uuid = reading_attempts.book_uuid
                       AND o.outcome IS NULL AND o.deleted_at IS NULL)",
        )
        .bind(read.id)
        .bind(read.ended_at)
        .execute(&mut **tx)
        .await?;
    }
    restore_pre_reads_status(tx, source_uuid, target_uuid, snap).await?;
    for book in [source_uuid, target_uuid] {
        for user in readers_of(tx, &[book]).await? {
            resummarize_tx(tx, user, book).await?;
        }
    }
    Ok(())
}

/// The read a pre-reads summary row stood for.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum PreRead {
    /// A finished read ending at the row's `finished_at`, which may be unknown.
    Finished(Option<i64>),
    Open,
}

impl PreRead {
    fn ended_at(self) -> Option<i64> {
        match self {
            Self::Finished(end) => end,
            Self::Open => None,
        }
    }
}

/// The read a summary row from before reads existed stood for; `None` for a row
/// with no read behind it, or one written since, which carries its count.
fn pre_reads_read(row: &ReadStatusRow) -> Option<PreRead> {
    match row.status.as_str() {
        _ if row.read_count > 0 => None,
        "finished" => Some(PreRead::Finished(row.finished_at)),
        "reading" => Some(PreRead::Open),
        _ => None,
    }
}

/// Hand each book a read matching the pre-reads status undo restored to it: the
/// source takes the read the upgrade made on the survivor unless the target's own
/// status needs it too, and whichever book still lacks one gets one made up.
async fn restore_pre_reads_status(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    source_uuid: &str,
    target_uuid: &str,
    snap: &CurationSnapshot,
) -> Result<(), sqlx::Error> {
    for row in &snap.source_status {
        let Some(read) = pre_reads_read(row) else {
            continue;
        };
        if !restored(tx, source_uuid, row).await?
            || matching_read(tx, row.user_id, source_uuid, read)
                .await?
                .is_some()
        {
            continue;
        }
        let target_needs_it = snap
            .target_status
            .iter()
            .any(|t| t.user_id == row.user_id && pre_reads_read(t) == Some(read));
        let found = if target_needs_it {
            None
        } else {
            matching_read(tx, row.user_id, target_uuid, read).await?
        };
        match found {
            Some(id) => {
                sqlx::query("UPDATE reading_attempts SET book_uuid = ? WHERE id = ?")
                    .bind(source_uuid)
                    .bind(id)
                    .execute(&mut **tx)
                    .await?;
            }
            None => insert_pre_reads_read(tx, row.user_id, source_uuid, read).await?,
        }
    }
    for row in &snap.target_status {
        let Some(read) = pre_reads_read(row) else {
            continue;
        };
        if restored(tx, target_uuid, row).await?
            && matching_read(tx, row.user_id, target_uuid, read)
                .await?
                .is_none()
        {
            insert_pre_reads_read(tx, row.user_id, target_uuid, read).await?;
        }
    }
    Ok(())
}

/// Whether undo left `row`'s status on `book_uuid`: it skips readers a later merge
/// or a deleted account claimed.
async fn restored(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    book_uuid: &str,
    row: &ReadStatusRow,
) -> Result<bool, sqlx::Error> {
    let status: Option<String> = sqlx::query_scalar(
        "SELECT status FROM book_read_status WHERE user_id = ? AND book_uuid = ?",
    )
    .bind(row.user_id)
    .bind(book_uuid)
    .fetch_optional(&mut **tx)
    .await?;
    Ok(status.as_deref() == Some(row.status.as_str()))
}

/// A live read of `user_id` on `book_uuid` like `read` (see [`pre_reads_read`]).
async fn matching_read(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    user_id: i64,
    book_uuid: &str,
    read: PreRead,
) -> Result<Option<i64>, sqlx::Error> {
    sqlx::query_scalar(
        "SELECT id FROM reading_attempts
          WHERE user_id = ?1 AND book_uuid = ?2 AND deleted_at IS NULL
            AND CASE WHEN ?3 THEN outcome = 'finished' AND ended_at IS ?4
                     ELSE outcome IS NULL END
          ORDER BY id LIMIT 1",
    )
    .bind(user_id)
    .bind(book_uuid)
    .bind(read != PreRead::Open)
    .bind(read.ended_at())
    .fetch_optional(&mut **tx)
    .await
}

/// Make up the read the upgrade would have made for a pre-reads status.
async fn insert_pre_reads_read(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    user_id: i64,
    book_uuid: &str,
    read: PreRead,
) -> Result<(), sqlx::Error> {
    sqlx::query(
        "INSERT INTO reading_attempts (user_id, book_uuid, ended_at, outcome, origin)
         VALUES (?, ?, ?, ?, 'migration')",
    )
    .bind(user_id)
    .bind(book_uuid)
    .bind(read.ended_at())
    .bind((read != PreRead::Open).then_some("finished"))
    .execute(&mut **tx)
    .await?;
    Ok(())
}

/// Every reader with a summary row or a read on any of `books`.
async fn readers_of(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    books: &[&str],
) -> Result<Vec<i64>, sqlx::Error> {
    let mut users = Vec::new();
    for book in books {
        let found: Vec<i64> = sqlx::query_scalar(
            "SELECT user_id FROM book_read_status WHERE book_uuid = ?1
             UNION
             SELECT user_id FROM reading_attempts WHERE book_uuid = ?1",
        )
        .bind(book)
        .fetch_all(&mut **tx)
        .await?;
        users.extend(found);
    }
    users.sort_unstable();
    users.dedup();
    Ok(users)
}
