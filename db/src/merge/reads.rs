//! Reads across a merge and its undo. `reading_attempts` rows follow the book
//! like any other retargeted row; what needs settling is the one-open-read rule
//! and the summary row each reader's status is cached in.
//!
//! A reader with a read open on both books keeps the later-started one open and
//! the other closes as DNF, recorded so undo can reopen it. The surviving
//! summary is then worked out again from the merged reads rather than trusted
//! to the latest-wins dedupe, keeping the newer of the two Unread / Want to read
//! choices.

use sqlx::Transaction;

use crate::read_status::{resummarize_tx, ReadStatusError};

use super::curation::{ClosedRead, ReadStatusRow};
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
/// keeps their change), then work every reader's status out again on both books.
pub(super) async fn restore_reads(
    tx: &mut Transaction<'_, sqlx::Sqlite>,
    source_uuid: &str,
    target_uuid: &str,
    closed: &[ClosedRead],
) -> Result<(), MergeError> {
    for read in closed {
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
    for book in [source_uuid, target_uuid] {
        for user in readers_of(tx, &[book]).await? {
            resummarize_tx(tx, user, book).await?;
        }
    }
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
