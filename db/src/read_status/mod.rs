//! Per-reader reading status, worked out from every read of a book. Each read
//! is a `reading_attempts` row; `book_read_status` caches the derived status
//! plus the reader's last Unread / Want to read, so list queries never join the
//! reads. Every writer — REST, positions, sessions, Kobo, KOReader, kosync and
//! merge — goes through the entry points here, which end by rewriting that
//! summary row: [`choose_tx`], [`finish_tx`], [`record_activity_tx`] and
//! [`delete_read_tx`].
//!
//! Books are soft-referenced by canonical `books.uuid` (resolved through the
//! merged-uuid ledger), so a pruned book detaches its reads rather than deleting
//! them. A status that starts a book brings back a series the reader hid.

use omnibus_shared::{
    ReadOrigin, ReadStatusRecord, ReadingAttempt, SessionLogEntry, SetReadStatus,
};
use sqlx::{Row, Sqlite, SqlitePool, Transaction};

use crate::{resolve_canonical_book_uuid, resolve_canonical_book_uuid_exec};

mod activity;
mod attempts;
mod derive;
mod log;
mod rules;

pub use activity::Activity;
pub use derive::{derive, latest_closed, ReadFact};
pub use log::{assign_sittings, Span};
pub use rules::PastFinish;

/// Failure space for the read-status reads and writes.
#[derive(Debug, thiserror::Error)]
pub enum ReadStatusError {
    #[error("book not found")]
    BookNotFound,
    #[error(transparent)]
    Sqlx(#[from] sqlx::Error),
}

impl From<crate::books::BooksError> for ReadStatusError {
    fn from(e: crate::books::BooksError) -> Self {
        match e {
            crate::books::BooksError::Db(inner) => Self::Sqlx(inner),
            // `resolve_canonical_book_uuid` is the only `BooksError`-returning
            // call this module makes and it never reads overrides, so neither
            // remaining variant is reachable here. Fold them into a decode
            // error rather than panicking, mirroring `ratings`/`progress`.
            crate::books::BooksError::OverridesJson(inner) => {
                Self::Sqlx(sqlx::Error::Decode(Box::new(inner)))
            }
            crate::books::BooksError::Other(msg) => Self::Sqlx(sqlx::Error::Decode(msg.into())),
        }
    }
}

/// A read named by its server id or by the handle the device gave it.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ReadRef {
    Id(i64),
    Client(String),
}

async fn canonical_tx(
    tx: &mut Transaction<'_, Sqlite>,
    book_uuid: &str,
) -> Result<String, ReadStatusError> {
    resolve_canonical_book_uuid_exec(&mut **tx, book_uuid)
        .await?
        .ok_or(ReadStatusError::BookNotFound)
}

/// Apply `update` (the reader's choice, at its `at` or now) on its own transaction and
/// return the new summary, keyed on the **canonical** uuid (`BookNotFound` if never
/// indexed). The stored status may differ from the choice; see [`choose_tx`].
pub async fn set_read_status(
    pool: &SqlitePool,
    user_id: i64,
    update: &SetReadStatus,
) -> Result<ReadStatusRecord, ReadStatusError> {
    // Same BEGIN IMMEDIATE reasoning as `progress::upsert_progress` (#1862).
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await?;
    let record = set_read_status_tx(&mut tx, user_id, update).await?;
    tx.commit().await?;
    // Invalidated again after commit, so a reader racing the write can't re-cache it stale.
    crate::stats::invalidate_user(user_id);
    Ok(record)
}

/// Transaction-scoped [`set_read_status`]: a reader's own choice, applied in arrival
/// order. The caller commits or rolls back.
pub async fn set_read_status_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    update: &SetReadStatus,
) -> Result<ReadStatusRecord, ReadStatusError> {
    set_read_status_from_tx(tx, user_id, update, ReadOrigin::Manual).await
}

/// [`set_read_status_tx`] for a device, recording `origin` on any read it opens.
pub async fn set_read_status_from_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    update: &SetReadStatus,
    origin: ReadOrigin,
) -> Result<ReadStatusRecord, ReadStatusError> {
    let book_uuid = canonical_tx(tx, &update.book_uuid).await?;
    let now = crate::auth::now_unix();
    let at = update.at.map_or(now, |at| at.min(now));
    let handle = update.read_client_id.as_deref();
    Ok(rules::choose_tx(
        tx,
        user_id,
        &book_uuid,
        update.resolved(),
        at,
        handle,
        origin,
    )
    .await?)
}

/// [`set_read_status_tx`], but newest-wins on `event_at` (unix seconds, clamped to now):
/// the choice applies only if it is `>=` the stored `updated_at`, or the stored status
/// is one a position started, which no explicit status loses to. A lost write returns
/// the stored record untouched.
pub async fn set_read_status_at_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    update: &SetReadStatus,
    event_at: i64,
) -> Result<ReadStatusRecord, ReadStatusError> {
    set_read_status_at_from_tx(tx, user_id, update, event_at, ReadOrigin::Manual).await
}

/// [`set_read_status_at_tx`] for a device, recording `origin` on any read it opens.
pub async fn set_read_status_at_from_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    update: &SetReadStatus,
    event_at: i64,
    origin: ReadOrigin,
) -> Result<ReadStatusRecord, ReadStatusError> {
    let book_uuid = canonical_tx(tx, &update.book_uuid).await?;
    let at = event_at.min(crate::auth::now_unix());
    if let Some(prior) = rules::load_prior(tx, user_id, &book_uuid).await? {
        if at < prior.updated_at && !prior.auto_started {
            return stored_record(tx, user_id, &book_uuid).await;
        }
    }
    let handle = update.read_client_id.as_deref();
    Ok(rules::choose_tx(
        tx,
        user_id,
        &book_uuid,
        update.resolved(),
        at,
        handle,
        origin,
    )
    .await?)
}

/// Apply the reader's choice of `status` on canonical `book_uuid` at `at` (unix
/// seconds, clamped to now by the caller). Choosing Reading on a finished book gives
/// Rereading; Finished, Unread or Want to read first remove an open read with no
/// reading in it. `handle` names a read this choice opens or records.
pub async fn choose_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    status: omnibus_shared::ReadingStatus,
    at: i64,
    handle: Option<&str>,
    origin: ReadOrigin,
) -> Result<ReadStatusRecord, ReadStatusError> {
    Ok(rules::choose_tx(tx, user_id, book_uuid, status, at, handle, origin).await?)
}

/// Finish canonical `book_uuid` at `at`: close the open read as finished, or record
/// a finished read unless the latest read already finished.
pub async fn finish_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    at: i64,
    handle: Option<&str>,
    origin: ReadOrigin,
) -> Result<ReadStatusRecord, ReadStatusError> {
    Ok(rules::finish_tx(tx, user_id, book_uuid, at, handle, origin).await?)
}

/// Report an accepted position or recorded session on canonical `book_uuid`; may
/// open a read. One statement when a read is already open.
pub async fn record_activity_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    activity: &Activity<'_>,
) -> Result<(), ReadStatusError> {
    Ok(activity::record_activity_tx(tx, user_id, book_uuid, activity).await?)
}

/// Record `finish` on canonical `book_uuid` as a finished read of its own, leaving
/// every other read as it is, unless a finished read already covers its end: what a
/// device reports when its own evidence shows a whole read the server never saw.
pub async fn record_past_finish_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    finish: &PastFinish,
    origin: ReadOrigin,
) -> Result<ReadStatusRecord, ReadStatusError> {
    let prior = rules::load_prior(tx, user_id, book_uuid).await?;
    let reads = attempts::load_reads(tx, user_id, book_uuid).await?;
    rules::record_past_finish(tx, user_id, book_uuid, &reads, finish, None, origin).await?;
    crate::progress::rebaseline_sittings_tx(tx, user_id, book_uuid).await?;
    let chosen = rules::ChosenRule::ClearIfWinning(prior.as_ref().and_then(|p| p.chosen));
    Ok(rules::rewrite_summary_tx(
        tx,
        user_id,
        book_uuid,
        prior.as_ref(),
        chosen,
        finish.ended_at,
        true,
    )
    .await?)
}

/// Work canonical `book_uuid`'s status out again from its reads and stored choice,
/// for writers that changed them directly (merge and its undo).
pub async fn resummarize_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
) -> Result<ReadStatusRecord, ReadStatusError> {
    let prior = rules::load_prior(tx, user_id, book_uuid).await?;
    let chosen = rules::ChosenRule::Keep(prior.as_ref().and_then(|p| p.chosen));
    let now = crate::auth::now_unix();
    Ok(
        rules::rewrite_summary_tx(tx, user_id, book_uuid, prior.as_ref(), chosen, now, false)
            .await?,
    )
}

/// Delete one of `user_id`'s reads, on its own transaction; see [`delete_read_tx`].
pub async fn delete_read(
    pool: &SqlitePool,
    user_id: i64,
    read: &ReadRef,
) -> Result<(), ReadStatusError> {
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await?;
    delete_read_tx(&mut tx, user_id, read).await?;
    tx.commit().await?;
    crate::stats::invalidate_user(user_id);
    Ok(())
}

/// Soft-delete one of `user_id`'s reads and work the book's status out again;
/// positions never move. Scoped to the reader, not a book, so a merge between a
/// device queueing the delete and sending it can't strand it. A handle is
/// tombstoned even when no read carries it, so a start queued before the delete
/// opens nothing. An unknown or already deleted read changes nothing.
pub async fn delete_read_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    read: &ReadRef,
) -> Result<(), ReadStatusError> {
    let now = crate::auth::now_unix();
    let found: Option<(i64, String, Option<String>)> = match read {
        ReadRef::Id(id) => {
            sqlx::query_as(
                "SELECT id, book_uuid, client_id FROM reading_attempts
                  WHERE id = ? AND user_id = ? AND deleted_at IS NULL",
            )
            .bind(id)
            .bind(user_id)
            .fetch_optional(&mut **tx)
            .await?
        }
        ReadRef::Client(handle) => {
            attempts::tombstone(tx, user_id, handle, now).await?;
            sqlx::query_as(
                "SELECT id, book_uuid, client_id FROM reading_attempts
                  WHERE user_id = ? AND client_id = ? AND deleted_at IS NULL",
            )
            .bind(user_id)
            .bind(handle)
            .fetch_optional(&mut **tx)
            .await?
        }
    };
    let Some((id, book_uuid, client_id)) = found else {
        return Ok(());
    };
    sqlx::query("UPDATE reading_attempts SET deleted_at = ?, updated_at = ? WHERE id = ?")
        .bind(now)
        .bind(now)
        .bind(id)
        .execute(&mut **tx)
        .await?;
    if let Some(handle) = client_id {
        attempts::tombstone(tx, user_id, &handle, now).await?;
    }
    resummarize_tx(tx, user_id, &book_uuid).await?;
    Ok(())
}

/// `user_id`'s reads of a book, newest first, numbered from the oldest, each with
/// its total session time. `BookNotFound` for a uuid no book has.
pub async fn list_reads(
    pool: &SqlitePool,
    user_id: i64,
    book_uuid: &str,
) -> Result<Vec<ReadingAttempt>, ReadStatusError> {
    let canonical = resolve_canonical_book_uuid(pool, book_uuid)
        .await?
        .ok_or(ReadStatusError::BookNotFound)?;
    let mut tx = pool.begin().await?;
    let reads = attempts::load_reads(&mut tx, user_id, &canonical).await?;
    let listed = log::reads_with_sittings(&mut tx, user_id, &canonical, reads).await?;
    Ok(listed.into_iter().map(|(read, _)| read).collect())
}

/// Every sitting in one of `user_id`'s reads, newest first; `None` when the read
/// is not theirs or is deleted.
pub async fn read_sessions(
    pool: &SqlitePool,
    user_id: i64,
    read_id: i64,
) -> Result<Option<Vec<SessionLogEntry>>, ReadStatusError> {
    let mut tx = pool.begin().await?;
    let book: Option<String> = sqlx::query_scalar(
        "SELECT book_uuid FROM reading_attempts
          WHERE id = ? AND user_id = ? AND deleted_at IS NULL",
    )
    .bind(read_id)
    .bind(user_id)
    .fetch_optional(&mut *tx)
    .await?;
    let Some(book_uuid) = book else {
        return Ok(None);
    };
    let reads = attempts::load_reads(&mut tx, user_id, &book_uuid).await?;
    let listed = log::reads_with_sittings(&mut tx, user_id, &book_uuid, reads).await?;
    let sittings = listed
        .into_iter()
        .find(|(read, _)| read.id == read_id)
        .map(|(_, sittings)| sittings)
        .unwrap_or_default();
    Ok(Some(
        log::as_log_entries(&mut tx, &book_uuid, sittings).await?,
    ))
}

/// The stored summary for `(user, canonical book)`, which a lost newest-wins write
/// answers with. A book with no row reads as untouched unread.
async fn stored_record(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
) -> Result<ReadStatusRecord, ReadStatusError> {
    let row = sqlx::query(&summary_sql())
        .bind(user_id)
        .bind(book_uuid)
        .fetch_one(&mut **tx)
        .await?;
    Ok(record_from_row(book_uuid.to_owned(), &row)?)
}

fn summary_sql() -> String {
    "SELECT rs.status, rs.updated_at, rs.finished_at, rs.started_at, rs.stopped_at,
            rs.read_count, rs.chosen, rs.chosen_at,
            EXISTS(SELECT 1 FROM reading_attempts ra
                    WHERE ra.user_id = rs.user_id AND ra.book_uuid = rs.book_uuid
                      AND ra.outcome = 'finished' AND ra.deleted_at IS NULL)
                AS has_finished_read
       FROM book_read_status rs WHERE rs.user_id = ? AND rs.book_uuid = ?"
        .to_owned()
}

/// Summary row → record, reading the stored tokens fail-open.
fn record_from_row(
    book_uuid: String,
    row: &sqlx::sqlite::SqliteRow,
) -> Result<ReadStatusRecord, sqlx::Error> {
    let status = omnibus_shared::ReadingStatus::from_db(&row.try_get::<String, _>("status")?);
    let chosen: Option<String> = row.try_get("chosen")?;
    Ok(ReadStatusRecord {
        book_uuid,
        status: status.into(),
        reading_status: status,
        updated_at: row.try_get("updated_at")?,
        updated_at_iso: None,
        finished_at: row.try_get("finished_at")?,
        started_at: row.try_get("started_at")?,
        stopped_at: row.try_get("stopped_at")?,
        read_count: row.try_get("read_count")?,
        has_finished_read: row.try_get("has_finished_read")?,
        chosen: chosen.map(|c| omnibus_shared::ReadingStatus::from_db(&c)),
        chosen_at: row.try_get("chosen_at")?,
    }
    .with_iso())
}

/// Fetch the current read state for `(user, book_uuid)`. Returns `Ok(None)` for
/// an unknown book uuid or for a book the user has no row for yet — callers
/// treat the absence as unread.
pub async fn get_read_status(
    pool: &SqlitePool,
    user_id: i64,
    book_uuid: &str,
) -> Result<Option<ReadStatusRecord>, ReadStatusError> {
    let Some(canonical) = resolve_canonical_book_uuid(pool, book_uuid).await? else {
        return Ok(None);
    };
    let Some(row) = sqlx::query(&summary_sql())
        .bind(user_id)
        .bind(&canonical)
        .fetch_optional(pool)
        .await?
    else {
        return Ok(None);
    };
    Ok(Some(record_from_row(canonical, &row)?))
}

#[cfg(test)]
mod tests;
