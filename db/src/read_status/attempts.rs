//! Row-level queries on `reading_attempts` and its tombstones: loading a
//! book's reads, opening, closing and removing one, and the read-handle rule
//! every opening write shares. `rules` and `activity` decide *when*; this
//! module only knows *how*, and never touches `book_read_status`.

use omnibus_shared::{ReadOrigin, ReadOutcome};
use sqlx::{Row, Sqlite, Transaction};

use super::derive::ReadFact;

/// One non-deleted `reading_attempts` row.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Attempt {
    pub id: i64,
    pub started_at: Option<i64>,
    pub ended_at: Option<i64>,
    pub outcome: ReadOutcome,
    pub furthest_percent: Option<i64>,
    pub last_activity_at: Option<i64>,
    pub client_id: Option<String>,
    pub origin: ReadOrigin,
}

impl Attempt {
    /// The facts [`super::derive::derive`] reads.
    pub fn fact(&self) -> ReadFact {
        ReadFact {
            id: self.id,
            outcome: self.outcome,
            ended_at: self.ended_at,
        }
    }
}

const ATTEMPT_COLUMNS: &str = "id, started_at, ended_at, outcome, furthest_percent, \
                               last_activity_at, client_id, origin";

fn attempt_from_row(r: &sqlx::sqlite::SqliteRow) -> Result<Attempt, sqlx::Error> {
    Ok(Attempt {
        id: r.try_get("id")?,
        started_at: r.try_get("started_at")?,
        ended_at: r.try_get("ended_at")?,
        outcome: ReadOutcome::from_db(r.try_get::<Option<String>, _>("outcome")?.as_deref()),
        furthest_percent: r.try_get("furthest_percent")?,
        last_activity_at: r.try_get("last_activity_at")?,
        client_id: r.try_get("client_id")?,
        origin: ReadOrigin::from_db(&r.try_get::<String, _>("origin")?),
    })
}

/// Every non-deleted read `user_id` has of canonical `book_uuid`, oldest id first.
pub async fn load_reads(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
) -> Result<Vec<Attempt>, sqlx::Error> {
    let sql = format!(
        "SELECT {ATTEMPT_COLUMNS} FROM reading_attempts
          WHERE user_id = ? AND book_uuid = ? AND deleted_at IS NULL ORDER BY id"
    );
    sqlx::query(&sql)
        .bind(user_id)
        .bind(book_uuid)
        .fetch_all(&mut **tx)
        .await?
        .iter()
        .map(attempt_from_row)
        .collect()
}

/// A read about to be inserted.
pub struct NewRead<'a> {
    pub started_at: Option<i64>,
    pub ended_at: Option<i64>,
    pub outcome: ReadOutcome,
    pub furthest_percent: Option<i64>,
    pub last_activity_at: Option<i64>,
    pub client_id: Option<&'a str>,
    pub origin: ReadOrigin,
}

/// Insert `read` for `(user, book)` and return its id.
pub async fn insert_read(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    read: &NewRead<'_>,
) -> Result<i64, sqlx::Error> {
    let outcome = (read.outcome != ReadOutcome::Open).then(|| read.outcome.as_str());
    sqlx::query_scalar(
        "INSERT INTO reading_attempts
             (user_id, book_uuid, started_at, ended_at, outcome, furthest_percent,
              last_activity_at, client_id, origin)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
    )
    .bind(user_id)
    .bind(book_uuid)
    .bind(read.started_at)
    .bind(read.ended_at)
    .bind(outcome)
    .bind(read.furthest_percent.map(|p| p.clamp(0, 100)))
    .bind(read.last_activity_at)
    .bind(read.client_id)
    .bind(read.origin.as_str())
    .fetch_one(&mut **tx)
    .await
}

/// Close open read `read` with `outcome` at `at`, never before the read began (the
/// table's CHECK), so an event-time close older than the start ends at the start.
/// Its `last_activity_at` is held to the end, so a later value means a move after
/// the close (see [`note_move_after_close`]).
pub async fn close_read(
    tx: &mut Transaction<'_, Sqlite>,
    read: &Attempt,
    outcome: ReadOutcome,
    at: i64,
) -> Result<(), sqlx::Error> {
    let ended_at = read.started_at.map_or(at, |start| at.max(start));
    sqlx::query(
        "UPDATE reading_attempts
            SET outcome = ?1, ended_at = ?2, last_activity_at = MIN(last_activity_at, ?2),
                updated_at = strftime('%s','now')
          WHERE id = ?3",
    )
    .bind(outcome.as_str())
    .bind(ended_at)
    .bind(read.id)
    .execute(&mut **tx)
    .await?;
    Ok(())
}

/// Record that the position moved at `at`, after closed read `read_id` ended, on that
/// read's `last_activity_at`: a finished book's five minutes count only with such a
/// move, which may land before the sitting that completes them.
pub async fn note_move_after_close(
    tx: &mut Transaction<'_, Sqlite>,
    read_id: i64,
    at: i64,
) -> Result<(), sqlx::Error> {
    sqlx::query(
        "UPDATE reading_attempts SET last_activity_at = MAX(COALESCE(last_activity_at, 0), ?)
          WHERE id = ?",
    )
    .bind(at)
    .bind(read_id)
    .execute(&mut **tx)
    .await?;
    Ok(())
}

/// Remove an open read nothing was read in, as if it had never opened. Hard
/// delete: nothing in it is worth keeping. Its handle is tombstoned so a write
/// still queued on a device can't open it again.
pub async fn remove_empty_read(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    read: &Attempt,
    at: i64,
) -> Result<(), sqlx::Error> {
    sqlx::query("DELETE FROM reading_attempts WHERE id = ?")
        .bind(read.id)
        .execute(&mut **tx)
        .await?;
    if let Some(handle) = &read.client_id {
        tombstone(tx, user_id, handle, at).await?;
    }
    Ok(())
}

/// Record `handle` as deleted for `user_id`; a second record is a no-op.
pub async fn tombstone(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    handle: &str,
    at: i64,
) -> Result<(), sqlx::Error> {
    sqlx::query(
        "INSERT OR IGNORE INTO reading_attempt_tombstones (user_id, client_id, deleted_at)
         VALUES (?, ?, ?)",
    )
    .bind(user_id)
    .bind(handle)
    .bind(at)
    .execute(&mut **tx)
    .await?;
    Ok(())
}

/// What a write's read handle allows it to open.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum HandleUse<'a> {
    /// No handle, or one a live read already carries: the write may open a read with
    /// none.
    None,
    /// An unused handle: the read the write opens carries it.
    Fresh(&'a str),
    /// A deleted handle: the write opens no read.
    Spent,
}

impl<'a> HandleUse<'a> {
    /// The handle to store (`Some(None)` for none), or `None` when the write must open
    /// no read.
    pub fn store(self) -> Option<Option<&'a str>> {
        match self {
            Self::None => Some(None),
            Self::Fresh(h) => Some(Some(h)),
            Self::Spent => None,
        }
    }
}

/// Classify `handle` for `user_id`. Spent when it is tombstoned or on a deleted read,
/// so a queued start and a queued delete land the same way in either order. A handle
/// a live read already carries never moves to a new read, but doesn't stop one
/// opening either: the device kept its handle past a finish, and the read it opens
/// next is still a read.
pub async fn handle_use<'a>(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    handle: Option<&'a str>,
) -> Result<HandleUse<'a>, sqlx::Error> {
    let Some(handle) = handle else {
        return Ok(HandleUse::None);
    };
    let (spent, live): (bool, bool) = sqlx::query_as(
        "SELECT EXISTS(SELECT 1 FROM reading_attempt_tombstones
                        WHERE user_id = ?1 AND client_id = ?2)
             OR EXISTS(SELECT 1 FROM reading_attempts
                        WHERE user_id = ?1 AND client_id = ?2 AND deleted_at IS NOT NULL),
                EXISTS(SELECT 1 FROM reading_attempts
                        WHERE user_id = ?1 AND client_id = ?2 AND deleted_at IS NULL)",
    )
    .bind(user_id)
    .bind(handle)
    .fetch_one(&mut **tx)
    .await?;
    Ok(match (spent, live) {
        (true, _) => HandleUse::Spent,
        (false, true) => HandleUse::None,
        (false, false) => HandleUse::Fresh(handle),
    })
}
