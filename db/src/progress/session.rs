//! Session-report recording: batched inserts into the per-format
//! `reading_sessions` / `listening_sessions` tables, replay-idempotent via
//! the `(user_id, client_id)` partial unique index (migration 0052). The
//! device's capture-time UTC offset rides along (migration 0080) — NULL when
//! the client sends none, which `db::stats::patterns` reads as "can't place
//! this on a local clock" rather than as UTC. An inserted session reports to the
//! read-status rules, which may reopen a finished or DNF book on real reading.

use omnibus_shared::{ProgressFormat, ReadOrigin, SessionReport};
use sqlx::{Sqlite, SqlitePool, Transaction};

use crate::read_status::Activity;
use crate::resolve_canonical_book_uuid_exec;

use super::ProgressError;

/// Append one session row inside an existing transaction. Returns `Ok(true)`
/// when inserted and `Ok(false)` when skipped because `book_uuid` resolves to
/// neither a `books` row nor a `merged_uuids` entry (best-effort telemetry).
/// The caller commits or rolls back. Batch writers that pre-resolved every uuid
/// should call [`insert_session_tx`] directly to avoid the per-row SELECT.
pub async fn record_session_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    report: &SessionReport,
) -> Result<bool, ProgressError> {
    record_session_from_tx(tx, user_id, report, ReadOrigin::Web).await
}

/// [`record_session_tx`] for a device, recording `origin` on any read the session opens.
pub async fn record_session_from_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    report: &SessionReport,
    origin: ReadOrigin,
) -> Result<bool, ProgressError> {
    // Resolve through the same merged-uuid-aware path as `upsert_progress`,
    // so a uuid that was format-merged or auto-attached after the session
    // started still records against the surviving book instead of being
    // silently dropped. `Ok(false)` now means "unknown in neither `books`
    // nor `merged_uuids`".
    let Some(book_uuid) = resolve_canonical_book_uuid_exec(&mut **tx, &report.book_uuid).await?
    else {
        return Ok(false);
    };
    if insert_session_tx(tx, user_id, report, &book_uuid).await? {
        let activity = Activity::session(report.ended_at, report.read_client_id.as_deref(), origin);
        crate::read_status::record_activity_tx(tx, user_id, &book_uuid, &activity).await?;
    }
    Ok(true)
}

/// Insert one session row into the correct per-format table using a
/// **pre-resolved** canonical `books.uuid`: the INSERT-only half of
/// [`record_session_tx`], so batch writers can pre-resolve every uuid in bulk and
/// loop pure inserts. The caller commits or rolls back, owns the "skip on unknown
/// uuid" branch (an entry missing from the bulk map), and reports each inserted
/// book to `read_status::record_activity_tx`. Returns whether a row was inserted
/// (`false`: a replay of a stored `client_id`).
pub async fn insert_session_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    report: &SessionReport,
    canonical_uuid: &str,
) -> Result<bool, ProgressError> {
    // OR IGNORE against the partial-unique `(user_id, client_id)` index from
    // migration 0052: a report the client replayed because it never saw the
    // reply collapses onto the row it already wrote instead of doubling the
    // reading time it represents. Reports without a client id are
    // unconstrained and insert as before.
    let inserted = match report.format {
        ProgressFormat::Epub => {
            sqlx::query(
                "INSERT OR IGNORE INTO reading_sessions
                    (user_id, book_uuid, started_at, ended_at, seconds_read, device_id,
                     client_id, utc_offset_minutes, time_zone)
                 VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            )
            .bind(user_id)
            .bind(canonical_uuid)
            .bind(report.started_at)
            .bind(report.ended_at)
            .bind(report.progress_units)
            .bind(report.device_id)
            .bind(report.client_id.as_deref())
            .bind(report.utc_offset_minutes)
            .bind(zone_or_null(report))
            .execute(&mut **tx)
            .await?
        }
        ProgressFormat::Audio => {
            sqlx::query(
                "INSERT OR IGNORE INTO listening_sessions
                    (user_id, book_uuid, started_at, ended_at, seconds_listened, device_id,
                     client_id, utc_offset_minutes, time_zone)
                 VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            )
            .bind(user_id)
            .bind(canonical_uuid)
            .bind(report.started_at)
            .bind(report.ended_at)
            .bind(report.progress_units)
            .bind(report.device_id)
            .bind(report.client_id.as_deref())
            .bind(report.utc_offset_minutes)
            .bind(zone_or_null(report))
            .execute(&mut **tx)
            .await?
        }
    };
    Ok(inserted.rows_affected() > 0)
}

/// The report's capture-time zone name, blank-to-NULL at the bind rather than
/// only at `validate` — an internal caller that skipped validation must not be
/// able to store an empty string, or "absent" grows a second representation the
/// read path would have to know about.
fn zone_or_null(report: &SessionReport) -> Option<&str> {
    report
        .time_zone
        .as_deref()
        .map(str::trim)
        .filter(|z| !z.is_empty())
}

/// Append one session row to the per-format table. Returns `Ok(true)` when a row
/// was inserted and `Ok(false)` when skipped because the `book_uuid` is unknown,
/// so a client can tell which queued reports persisted. For batch inserts,
/// pre-resolve every uuid via [`crate::resolve_canonical_book_uuids_bulk_exec`]
/// and loop [`insert_session_tx`] in one caller-managed transaction.
pub async fn record_session(
    pool: &SqlitePool,
    user_id: i64,
    report: &SessionReport,
) -> Result<bool, ProgressError> {
    record_session_from(pool, user_id, report, ReadOrigin::Web).await
}

/// [`record_session`] for a device, recording `origin` on any read the session opens.
pub async fn record_session_from(
    pool: &SqlitePool,
    user_id: i64,
    report: &SessionReport,
    origin: ReadOrigin,
) -> Result<bool, ProgressError> {
    // Same BEGIN IMMEDIATE reasoning as `upsert_progress` above (#1862).
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await?;
    let result = record_session_from_tx(&mut tx, user_id, report, origin).await?;
    tx.commit().await?;
    Ok(result)
}
