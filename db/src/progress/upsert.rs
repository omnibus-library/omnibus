//! Write-path validation for [`upsert_progress`]: most-recent-wins conflict
//! resolution by client event time, the audio multi-file guard, and the two
//! WARN-only checks that flag a rejected write or a large backward
//! jump without changing what gets stored.
//!
//! An accepted position also reports to the read-status rules in the same
//! transaction (`read_status::record_activity_tx`): a position that moves opens a
//! read on an Unread or Want to read book, so "no status" means untouched on every
//! surface. The server does it because clients write status as a separate request,
//! which a lost request or an offline open skips.

use omnibus_shared::{ProgressFormat, ProgressRecord, ProgressUpdate, ReadOrigin};
use sqlx::{Row, Sqlite, SqlitePool, Transaction};

use crate::epub_structure::floor_bp;
use crate::read_status::Activity;
use crate::resolve_canonical_book_uuid_exec;

use super::{format_str, ledger, ProgressError};

/// Backward jump in an accepted audio position write that's worth a WARN
/// (~10 minutes). A normal skip-back or chapter re-listen is well under
/// this; the 2026-08-11 chapter-19-to-13 revert was hours.
const AUDIO_BACKWARD_JUMP_THRESHOLD_SECONDS: f64 = 600.0;

/// A near-zero audio write against a row this far into the book is the
/// teardown signature, not a listen (see the refusal in
/// [`upsert_progress_tx`]).
const AUDIO_TEARDOWN_ZERO_CUTOFF_SECONDS: f64 = 1.0;
const AUDIO_TEARDOWN_ZERO_MIN_STORED_SECONDS: f64 = 600.0;

/// Read the current row back as a [`ProgressRecord`] — shared by the
/// normal post-write read-back and the teardown-signature early return.
async fn read_progress_row(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: String,
    format: ProgressFormat,
    fmt: &str,
) -> Result<ProgressRecord, ProgressError> {
    let row = sqlx::query(
        "SELECT epub_cfi, audio_position_seconds, progress_percent, kobo_location,
                book_file_id, updated_at,
                COALESCE(client_updated_at, updated_at) AS client_updated_at
         FROM reading_progress
         WHERE user_id = ? AND book_uuid = ? AND format = ?",
    )
    .bind(user_id)
    .bind(&book_uuid)
    .bind(fmt)
    .fetch_one(&mut **tx)
    .await?;
    Ok(ProgressRecord {
        book_uuid,
        format,
        epub_cfi: row.try_get::<Option<String>, _>("epub_cfi")?,
        audio_position_seconds: row.try_get::<Option<f64>, _>("audio_position_seconds")?,
        progress_percent: row.try_get::<Option<i64>, _>("progress_percent")?,
        kobo_location: row.try_get::<Option<String>, _>("kobo_location")?,
        book_file_id: row.try_get::<Option<i64>, _>("book_file_id")?,
        updated_at: row.try_get::<i64, _>("updated_at")?,
        client_updated_at: row.try_get::<i64, _>("client_updated_at")?,
        // The write echo carries positions, not enrichment: resolving a
        // chapter costs an archive walk that a page-turn write should not
        // pay for. The read paths fill these.
        total_duration_seconds: None,
        resolved: None,
        derived_epub_cfi: None,
    })
}

/// Upsert a position row for `(user, book, format)` and return the **surviving**
/// record, keyed on the **canonical** `books.uuid` (`BookNotFound` if never indexed).
/// A write wins only if its `client_updated_at` (clamped to now; absent = now) is `>=`
/// the stored one, replacing the whole position; a fileless audio write over a multi-file
/// book's file loses too and returns the winner. A position that moves on an unread book
/// opens a read.
pub async fn upsert_progress(
    pool: &SqlitePool,
    user_id: i64,
    update: &ProgressUpdate,
) -> Result<ProgressRecord, ProgressError> {
    upsert_progress_at(pool, user_id, update, None).await
}

/// [`upsert_progress`] with the place in basis points that
/// [`super::scale_epub_percent`] measured. A write with none clears the stored one,
/// which may be further on than the place just written.
pub async fn upsert_progress_at(
    pool: &SqlitePool,
    user_id: i64,
    update: &ProgressUpdate,
    progress_bp: Option<i64>,
) -> Result<ProgressRecord, ProgressError> {
    // BEGIN IMMEDIATE avoids a stale-snapshot 517 on concurrent writes (#1862).
    let mut tx = pool.begin_with("BEGIN IMMEDIATE").await?;
    let measured = Measured {
        progress_bp,
        ..Measured::default()
    };
    let record = upsert_measured_tx(&mut tx, user_id, update, measured, ReadOrigin::Web).await?;
    tx.commit().await?;
    Ok(record)
}

/// What a write knows about its place that [`ProgressUpdate`] doesn't carry. Each
/// field replaces the stored one, `None` included, in the newest-wins statement.
#[derive(Debug, Clone, Copy, Default)]
struct Measured<'a> {
    xpointer: Option<&'a str>,
    percentage: Option<f64>,
    progress_bp: Option<i64>,
}

/// Transaction-scoped [`upsert_progress`], for callers that batch it with
/// other writes (e.g. the Kobo `put_state` handler) inside one shared
/// `Transaction` so a mid-batch failure rolls back every entry, not just the
/// one that failed. The caller is responsible for committing or rolling back.
pub async fn upsert_progress_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    update: &ProgressUpdate,
) -> Result<ProgressRecord, ProgressError> {
    upsert_progress_from_tx(tx, user_id, update, ReadOrigin::Web).await
}

/// [`upsert_progress_tx`] for a device, recording `origin` on any read the position opens.
pub async fn upsert_progress_from_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    update: &ProgressUpdate,
    origin: ReadOrigin,
) -> Result<ProgressRecord, ProgressError> {
    upsert_measured_tx(tx, user_id, update, Measured::default(), origin).await
}

/// [`upsert_progress_tx`] for a KOReader write: also stores the device's XPointer
/// verbatim and its exact fraction (each NULL when `None`), the fraction in basis points too.
pub async fn upsert_koreader_progress_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    update: &ProgressUpdate,
    xpointer: Option<&str>,
    percentage: Option<f64>,
    origin: ReadOrigin,
) -> Result<ProgressRecord, ProgressError> {
    let measured = Measured {
        xpointer,
        percentage,
        progress_bp: percentage.map(floor_bp),
    };
    upsert_measured_tx(tx, user_id, update, measured, origin).await
}

async fn upsert_measured_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    update: &ProgressUpdate,
    measured: Measured<'_>,
    origin: ReadOrigin,
) -> Result<ProgressRecord, ProgressError> {
    let book_uuid = resolve_canonical_book_uuid_exec(&mut **tx, &update.book_uuid)
        .await?
        .ok_or(ProgressError::BookNotFound)?;
    let fmt = format_str(update.format);

    // Snapshot the row this write would land on: for the two WARNs this function
    // logs (#1861), and to tell the read-status rules whether the position moved.
    let existing = existing_progress_snapshot(tx, user_id, &book_uuid, fmt).await?;
    let (stored_at, stored_audio, stored_file) =
        existing.as_ref().map_or((None, None, None), |e| {
            (
                Some(e.client_updated_at),
                e.audio_position_seconds,
                e.book_file_id,
            )
        });
    warn_if_rejected_by_timestamp_guard(&book_uuid, update.client_updated_at, stored_at);

    if update.format == ProgressFormat::Audio
        && is_audio_teardown_zero_write(update, stored_audio, stored_file)
    {
        tracing::warn!(
            book_uuid = %book_uuid,
            old_position_seconds = stored_audio,
            new_position_seconds = update.audio_position_seconds,
            client_updated_at = update.client_updated_at,
            "refused near-zero audio write against a far-advanced row (teardown signature)"
        );
        return read_progress_row(tx, user_id, book_uuid, update.format, fmt).await;
    }

    execute_upsert_query(tx, user_id, &book_uuid, fmt, update, measured).await?;
    let record = read_progress_row(tx, user_id, book_uuid, update.format, fmt).await?;

    // Ledger the *surviving* position, not the offered one: a write the
    // timestamp guard rejected leaves the row — and so the mark — where it was,
    // which is exactly the accrual a rejected write deserves.
    let mut forward = false;
    if let Some(percent) = record.progress_percent {
        forward = ledger::observe_percent_tx(
            tx,
            user_id,
            &record.book_uuid,
            record.format,
            percent,
            record.client_updated_at,
        )
        .await?;
    }
    let position = PositionFields::of(&record);
    let moved = existing
        .as_ref()
        .is_none_or(|e| e.position.anchor(update) != position.anchor(update));
    forward |= audio_moved_forward(existing.as_ref(), &record);
    let activity = Activity::position(
        record.client_updated_at,
        moved,
        forward,
        record.progress_percent,
        update.read_client_id.as_deref(),
        origin,
    );
    crate::read_status::record_activity_tx(tx, user_id, &record.book_uuid, &activity).await?;

    // If this write was rejected (by either guard above), the row is
    // unchanged, so `new` equals the pre-write snapshot and this can't
    // fire — only a genuinely *accepted* jump ever crosses the threshold.
    if update.format == ProgressFormat::Audio {
        warn_if_audio_jumped_backward(&record, stored_audio);
    }

    Ok(record)
}

/// Whether an audio position moved later within the same file. Audio carries no
/// percent, so this is its only forward signal.
fn audio_moved_forward(existing: Option<&ExistingRow>, record: &ProgressRecord) -> bool {
    let Some(existing) = existing else {
        return false;
    };
    let same_file = existing.book_file_id == record.book_file_id;
    match (
        existing.audio_position_seconds,
        record.audio_position_seconds,
    ) {
        (Some(old), Some(new)) => same_file && new > old,
        _ => false,
    }
}

/// Teardown signature, last line of defense: a dying page's media element
/// flushes its reset clock (audio position ~0) with a fresh event time. Scoped
/// to the SAME file as the stored row: a near-zero write in a *different* file
/// is a real file switch that must not be refused.
fn is_audio_teardown_zero_write(
    update: &ProgressUpdate,
    stored_position: Option<f64>,
    stored_file: Option<i64>,
) -> bool {
    let same_file = match (update.book_file_id, stored_file) {
        (Some(new_file), Some(old_file)) => new_file == old_file,
        // A file-less write can't prove it's a switch — treat as the
        // stored file, keeping the guard for single-file books.
        _ => true,
    };
    let (Some(new), Some(old)) = (update.audio_position_seconds, stored_position) else {
        return false;
    };
    same_file
        && new < AUDIO_TEARDOWN_ZERO_CUTOFF_SECONDS
        && old > AUDIO_TEARDOWN_ZERO_MIN_STORED_SECONDS
}

/// Run the `INSERT ... ON CONFLICT` upsert. Most-recent-wins conflict resolution
/// and the audio multi-file guard both live in the `WHERE` clause, so a rejected
/// write is a no-op `DO UPDATE`; the caller re-reads the row to learn which won.
/// `strftime('%s','now')` is TEXT, which SQLite ranks above every INTEGER, so the
/// explicit CAST is what lets `MIN` clamp a fast client clock.
async fn execute_upsert_query(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    fmt: &str,
    update: &ProgressUpdate,
    measured: Measured<'_>,
) -> Result<(), ProgressError> {
    // Guard: a fileless audio write over a file-naming row on a multi-file book is
    // rejected whole, since audio seconds only mean something within one file.
    sqlx::query(
        "INSERT INTO reading_progress
            (user_id, book_uuid, format, epub_cfi, audio_position_seconds,
             progress_percent, kobo_location, book_file_id, koreader_xpointer,
             koreader_percentage, progress_bp, updated_at, client_updated_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, strftime('%s','now'),
             MIN(
                 COALESCE(?, CAST(strftime('%s','now') AS INTEGER)),
                 CAST(strftime('%s','now') AS INTEGER)
             ))
         ON CONFLICT(user_id, book_uuid, format) DO UPDATE SET
             epub_cfi = excluded.epub_cfi,
             audio_position_seconds = excluded.audio_position_seconds,
             progress_percent = excluded.progress_percent,
             kobo_location = excluded.kobo_location,
             book_file_id = excluded.book_file_id,
             koreader_xpointer = excluded.koreader_xpointer,
             koreader_percentage = excluded.koreader_percentage,
             progress_bp = excluded.progress_bp,
             updated_at = strftime('%s','now'),
             client_updated_at = excluded.client_updated_at
         WHERE excluded.client_updated_at >=
             COALESCE(reading_progress.client_updated_at, reading_progress.updated_at)
           AND NOT (
             excluded.format = 'audio'
             AND excluded.book_file_id IS NULL
             AND reading_progress.book_file_id IS NOT NULL
             AND (SELECT COUNT(*) FROM book_files bf
                    JOIN books b ON b.id = bf.book_id
                   WHERE b.uuid = excluded.book_uuid
                     AND bf.format IN ('M4B', 'M4A', 'MP3')) > 1
           )",
    )
    .bind(user_id)
    .bind(book_uuid)
    .bind(fmt)
    // Blank-to-NULL at the bind, not just at `validate` — the row CHECK
    // treats any non-NULL as a real position, so a whitespace CFI reaching
    // an internal caller that skipped validation would store as an anchor.
    .bind(update.epub_cfi.as_deref().filter(|s| !s.trim().is_empty()))
    .bind(update.audio_position_seconds)
    .bind(update.progress_percent)
    .bind(
        update
            .kobo_location
            .as_deref()
            .filter(|s| !s.trim().is_empty()),
    )
    .bind(update.book_file_id)
    .bind(measured.xpointer)
    .bind(measured.percentage)
    .bind(measured.progress_bp)
    .bind(update.client_updated_at)
    .execute(&mut **tx)
    .await?;
    Ok(())
}

/// The stored position fields a write's anchor is read from.
#[derive(Debug, Clone, PartialEq)]
struct PositionFields {
    epub_cfi: Option<String>,
    audio_position_seconds: Option<f64>,
    progress_percent: Option<i64>,
    book_file_id: Option<i64>,
    kobo_location: Option<String>,
}

impl PositionFields {
    fn of(record: &ProgressRecord) -> Self {
        Self {
            epub_cfi: record.epub_cfi.clone(),
            audio_position_seconds: record.audio_position_seconds,
            progress_percent: record.progress_percent,
            book_file_id: record.book_file_id,
            kobo_location: record.kobo_location.clone(),
        }
    }

    /// The part of the row that `update`'s own anchor lands on. Fields the server
    /// attaches off the request path (a derived Kobo location or percent) are left
    /// out, or a re-sent unchanged position would read as a move.
    fn anchor(&self, update: &ProgressUpdate) -> Anchor {
        let carries =
            |field: &Option<String>| field.as_deref().is_some_and(|s| !s.trim().is_empty());
        if carries(&update.epub_cfi) {
            Anchor::Cfi(self.epub_cfi.clone())
        } else if carries(&update.kobo_location) {
            Anchor::Kobo(self.kobo_location.clone())
        } else if update.audio_position_seconds.is_some() {
            Anchor::Audio(self.audio_position_seconds, self.book_file_id)
        } else {
            Anchor::Percent(self.progress_percent)
        }
    }
}

/// One write's anchor as stored, compared before and after the upsert.
#[derive(Debug, Clone, PartialEq)]
enum Anchor {
    Cfi(Option<String>),
    Kobo(Option<String>),
    Audio(Option<f64>, Option<i64>),
    Percent(Option<i64>),
}

/// A `(user, book, format)` row as it stood immediately before an upsert.
struct ExistingRow {
    client_updated_at: i64,
    audio_position_seconds: Option<f64>,
    book_file_id: Option<i64>,
    position: PositionFields,
}

/// The row a `(user, book, format)` upsert would land on, `None` when there is none
/// yet. Read-only: it feeds the two WARNs below and the read-status rules.
async fn existing_progress_snapshot(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    fmt: &str,
) -> Result<Option<ExistingRow>, ProgressError> {
    let Some(row) = sqlx::query(
        "SELECT COALESCE(client_updated_at, updated_at) AS client_updated_at,
                epub_cfi, audio_position_seconds, progress_percent, book_file_id, kobo_location
         FROM reading_progress
         WHERE user_id = ? AND book_uuid = ? AND format = ?",
    )
    .bind(user_id)
    .bind(book_uuid)
    .bind(fmt)
    .fetch_optional(&mut **tx)
    .await?
    else {
        return Ok(None);
    };
    let position = PositionFields {
        epub_cfi: row.try_get("epub_cfi")?,
        audio_position_seconds: row.try_get("audio_position_seconds")?,
        progress_percent: row.try_get("progress_percent")?,
        book_file_id: row.try_get("book_file_id")?,
        kobo_location: row.try_get("kobo_location")?,
    };
    Ok(Some(ExistingRow {
        client_updated_at: row.try_get("client_updated_at")?,
        audio_position_seconds: position.audio_position_seconds,
        book_file_id: position.book_file_id,
        position,
    }))
}

/// Warn when a write is about to lose to the timestamp guard: the offered stamp
/// (clamped forward to server-now, as in the SQL) is older than the stamp on the
/// row. Predicted in Rust purely for logging; the guard itself is unmodified.
fn warn_if_rejected_by_timestamp_guard(
    book_uuid: &str,
    client_updated_at: Option<i64>,
    stored_client_updated_at: Option<i64>,
) {
    let Some(stored_ts) = stored_client_updated_at else {
        return;
    };
    let now = crate::auth::now_unix();
    let offered = client_updated_at.unwrap_or(now).min(now);
    if offered < stored_ts {
        tracing::warn!(
            book_uuid,
            stored_client_updated_at = stored_ts,
            offered_client_updated_at = offered,
            "progress write rejected by timestamp guard"
        );
    }
}

/// Warn on an *accepted* audio write whose new position lands more
/// than [`AUDIO_BACKWARD_JUMP_THRESHOLD_SECONDS`] behind the old one — a
/// rejected write leaves `record.audio_position_seconds` equal to the old
/// value, so this can only fire for a write that actually landed.
fn warn_if_audio_jumped_backward(
    record: &ProgressRecord,
    stored_audio_position_seconds: Option<f64>,
) {
    let (Some(old), Some(new)) = (stored_audio_position_seconds, record.audio_position_seconds)
    else {
        return;
    };
    if old - new > AUDIO_BACKWARD_JUMP_THRESHOLD_SECONDS {
        tracing::warn!(
            book_uuid = %record.book_uuid,
            old_position_seconds = old,
            new_position_seconds = new,
            client_updated_at = record.client_updated_at,
            "accepted audio write moved position backward past threshold"
        );
    }
}
