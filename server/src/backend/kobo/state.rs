//! Kobo reading-state write path: `PUT v1/library/{uuid}/state`. Splits a
//! device's batch into status evidence (`db::kobo::status`, where only a
//! `Finished` sets a status) and bookmark plus statistics writes
//! (`reading_progress`), sharing one transaction across the batch.

use std::collections::HashSet;
use std::sync::{Mutex, OnceLock};

use axum::{
    extract::{Path, State},
    http::StatusCode,
    response::{IntoResponse, Response},
    Json,
};
use omnibus_db::{self as db};
use omnibus_shared::{ProgressFormat, ProgressUpdate, ReadOrigin};
use sqlx::{Sqlite, Transaction};

use super::{dto, extractor::KoboAuthUser, reject_oversized_uuid, AppState};
use crate::http_errors::internal;

/// Cap a `state` PUT body at [`dto::StateRequest::MAX_READING_STATES`] entries
/// before any DB work, mirroring [`super::reject_oversized_uuid`].
/// `Some(response)` is the rejection.
fn reject_oversized_state_request(body: &dto::StateRequest) -> Option<Response> {
    (body.reading_states.len() > dto::StateRequest::MAX_READING_STATES)
        .then(|| StatusCode::BAD_REQUEST.into_response())
}

/// `PUT library/<uuid>/state` — persist the device's reading state: `StatusInfo` as reread
/// evidence or a finish, the `CurrentBookmark` into `reading_progress` (percent, verbatim
/// `KoboSpan`, a derived `epub_cfi` when the cached KEPUB allows) at the device's event
/// time (else server-now), and `Statistics` for echo only (never aggregated into `db::stats`).
/// One transaction covers the batch: a DB failure rolls back all; `BookNotFound` is skipped.
pub async fn put_state(
    auth: KoboAuthUser,
    State(state): State<AppState>,
    Path((_token, uuid)): Path<(String, String)>,
    Json(body): Json<dto::StateRequest>,
) -> Response {
    if let Some(rejected) = reject_oversized_uuid(&uuid) {
        return rejected;
    }
    if let Some(rejected) = reject_oversized_state_request(&body) {
        return rejected;
    }
    // BEGIN IMMEDIATE avoids a stale-snapshot 517 on concurrent writers (#1862).
    let mut tx = match state.pool().begin_with("BEGIN IMMEDIATE").await {
        Ok(tx) => tx,
        Err(e) => return internal("kobo put_state begin", e),
    };
    for entry in &body.reading_states {
        if let Err(rejected) = apply_reading_state_entry(&state, &mut tx, &auth, &uuid, entry).await
        {
            return rejected;
        }
    }
    if let Err(e) = tx.commit().await {
        return internal("kobo put_state commit", e);
    }
    // The status writes invalidate inside the transaction; again after commit, so a
    // reader racing the write can't re-cache it stale.
    db::stats::invalidate_user(auth.user_id);
    Json(dto::StateResponse::success(uuid)).into_response()
}

/// Apply one `reading_states` entry's status/bookmark/statistics writes
/// within the batch transaction. `Err` carries the response [`put_state`]
/// should return immediately (a DB failure); a per-entry `BookNotFound` is
/// logged and treated as `Ok` so the rest of the batch still applies.
async fn apply_reading_state_entry(
    state: &AppState,
    tx: &mut Transaction<'_, Sqlite>,
    auth: &KoboAuthUser,
    uuid: &str,
    entry: &dto::StateEntry,
) -> Result<(), Response> {
    let user_id = auth.user_id;
    if let Some(info) = &entry.status_info {
        log_status_keys_once(auth.device_id, info);
        apply_status_info(tx, auth, uuid, entry, info).await?;
    }
    if let Some(bookmark) = &entry.current_bookmark {
        apply_current_bookmark(state, tx, user_id, uuid, entry, bookmark).await?;
    }
    if let Some(stats) = &entry.statistics {
        apply_statistics(tx, user_id, uuid, stats).await?;
    }
    // After the bookmark, which creates the position row the count is kept on.
    if let Some(count) = entry
        .status_info
        .as_ref()
        .and_then(|i| i.times_started_reading)
        .filter(|n| *n >= 0)
    {
        store_times_started(tx, auth.device_id, uuid, count).await?;
    }
    Ok(())
}

/// Log the keys a device's `StatusInfo` carries, names only, the first time each device
/// sends one this process: which reread evidence a firmware sends is only known from
/// hardware (see `docs/kobo.md`).
fn log_status_keys_once(device_id: i64, info: &dto::StatusInfo) {
    static LOGGED: OnceLock<Mutex<HashSet<i64>>> = OnceLock::new();
    let first = LOGGED
        .get_or_init(Default::default)
        .lock()
        .map(|mut seen| seen.insert(device_id))
        .unwrap_or(false);
    if first {
        tracing::info!(
            device_id,
            keys = ?info.received_keys(),
            "kobo StatusInfo keys received"
        );
    }
}

/// Apply a `StatusInfo` block, dated by its own `LastModified`, else the entry's stamp,
/// else now; every clock is clamped to now.
async fn apply_status_info(
    tx: &mut Transaction<'_, Sqlite>,
    auth: &KoboAuthUser,
    uuid: &str,
    entry: &dto::StateEntry,
    info: &dto::StatusInfo,
) -> Result<(), Response> {
    let now = time::OffsetDateTime::now_utc().unix_timestamp();
    let status_at = info
        .last_modified
        .as_deref()
        .and_then(dto::parse_kobo_timestamp)
        .map(|at| at.min(now));
    let entry_at = entry
        .last_modified
        .as_deref()
        .or(entry.priority_timestamp.as_deref())
        .and_then(dto::parse_kobo_timestamp);
    let report = db::kobo::status::StatusReport {
        device_id: auth.device_id,
        status: db::kobo::status::KoboStatus::from_token(&info.status),
        status_at,
        at: status_at.or(entry_at).unwrap_or(now).min(now),
        times_started: info.times_started_reading.filter(|n| *n >= 0),
        last_started: info
            .last_time_started_reading
            .as_deref()
            .and_then(dto::parse_kobo_timestamp)
            .map(|at| at.min(now)),
    };
    match db::kobo::status::apply_status_tx(tx, auth.user_id, uuid, &report).await {
        Ok(()) => Ok(()),
        // A state push for a book the server never indexed is not fatal
        // to the sync — log and keep the success envelope.
        Err(db::read_status::ReadStatusError::BookNotFound) => {
            tracing::warn!(%uuid, "kobo state PUT for unknown book");
            Ok(())
        }
        Err(db::read_status::ReadStatusError::Sqlx(e)) => Err(internal("kobo apply_status", e)),
    }
}

/// Keep the device's `TimesStartedReading`, so its next rise past it reads as a reread.
async fn store_times_started(
    tx: &mut Transaction<'_, Sqlite>,
    device_id: i64,
    uuid: &str,
    count: i64,
) -> Result<(), Response> {
    match db::kobo::status::store_times_started_tx(tx, device_id, uuid, count).await {
        Ok(_) | Err(db::read_status::ReadStatusError::BookNotFound) => Ok(()),
        Err(db::read_status::ReadStatusError::Sqlx(e)) => {
            Err(internal("kobo store_times_started", e))
        }
    }
}

/// Log and persist a `CurrentBookmark` block.
async fn apply_current_bookmark(
    state: &AppState,
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    uuid: &str,
    entry: &dto::StateEntry,
    bookmark: &dto::CurrentBookmark,
) -> Result<(), Response> {
    // Capture data for the one open question about this field: whether
    // the content-source percent really is per-chapter (as
    // `persist_bookmark` assumes) or just echoes the whole-book one.
    // Nothing in this repo has ever recorded a real device's answer,
    // and sync-out can't emit the field until it is known.
    tracing::info!(
        %uuid,
        whole_book = ?bookmark.progress_percent,
        content_source = ?bookmark.content_source_progress_percent,
        "kobo bookmark percents received"
    );
    // Device event time, most-specific first: the bookmark's own
    // stamp, then the entry-level ones. Absent/unparseable → None,
    // which `persist_bookmark` treats as server-now (pre-existing
    // behaviour for firmware that sends no clock).
    let event_ts = bookmark
        .last_modified
        .as_deref()
        .or(entry.last_modified.as_deref())
        .or(entry.priority_timestamp.as_deref())
        .and_then(dto::parse_kobo_timestamp);
    match persist_bookmark(state, tx, user_id, uuid, bookmark, event_ts).await {
        Ok(()) => Ok(()),
        Err(db::progress::ProgressError::BookNotFound) => {
            tracing::warn!(%uuid, "kobo position PUT for unknown book");
            Ok(())
        }
        Err(db::progress::ProgressError::Sqlx(e)) => Err(internal("kobo upsert_progress", e)),
    }
}

/// Log and persist a `Statistics` block.
async fn apply_statistics(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    uuid: &str,
    stats: &dto::Statistics,
) -> Result<(), Response> {
    // Kept from #1652's capture pass — the shape came from the
    // reference impls, not from hardware.
    tracing::info!(
        %uuid,
        spent_reading_minutes = ?stats.spent_reading_minutes,
        remaining_time_minutes = ?stats.remaining_time_minutes,
        last_modified = ?stats.last_modified,
        "kobo statistics received"
    );
    // No entry-level fallback, unlike the bookmark: an entry clock is
    // still a device clock, but it would date counters the device did
    // not date itself, and this stamp decides whether the device
    // overwrites its own totals with our echo. Unstamped is safe —
    // sync-out omits it and the device keeps what it has.
    let event_ts = stats
        .last_modified
        .as_deref()
        .and_then(dto::parse_kobo_timestamp);
    match persist_statistics(tx, user_id, uuid, stats, event_ts).await {
        Ok(()) => Ok(()),
        Err(db::progress::ProgressError::BookNotFound) => {
            tracing::warn!(%uuid, "kobo statistics PUT for unknown book");
            Ok(())
        }
        Err(db::progress::ProgressError::Sqlx(e)) => Err(internal("kobo set_kobo_statistics", e)),
    }
}

/// Persist a device's `CurrentBookmark` as an epub position. The `KoboSpan` location
/// rides verbatim in its own column, plus a derived CFI in `epub_cfi` when the cached
/// KEPUB allows. The percent is the device's own and never overwritten by a derived
/// one; `event_ts` is the device's clock (`None` → server-now). A bookmark with
/// neither percent nor location is a no-op, not a validation error.
async fn persist_bookmark(
    state: &AppState,
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    uuid: &str,
    bookmark: &dto::CurrentBookmark,
    event_ts: Option<i64>,
) -> Result<(), db::progress::ProgressError> {
    // The device reports whole-book percent in `ProgressPercent`; the
    // content-source variant is per-chapter and not comparable across surfaces.
    //
    // An out-of-range value is *dropped*, not clamped: clamping would turn
    // data we plainly don't understand into a confident-looking resume point
    // (101 → "finished"), and a silently wrong position is worse than none.
    let percent = bookmark.progress_percent.filter(|p| (0..=100).contains(p));
    let location = bookmark
        .location
        .as_ref()
        .map(|l| serde_json::to_string(l).unwrap_or_default())
        .filter(|s| !s.is_empty());
    if percent.is_none() && location.is_none() {
        return Ok(());
    }
    // The CFI derivation only reads (via `state.pool()`), so it stays outside the
    // transaction rather than blocking it; only the final write goes through `tx`.
    let epub_cfi = match &location {
        Some(loc) => derive_cfi_for_location(state, uuid, loc).await,
        None => None,
    };
    let update = ProgressUpdate {
        book_uuid: uuid.to_owned(),
        format: ProgressFormat::Epub,
        epub_cfi,
        audio_position_seconds: None,
        progress_percent: percent,
        kobo_location: location,
        // Epub-format position; `book_file_id` selects among multiple audio
        // files and has no meaning here.
        book_file_id: None,
        client_updated_at: Some(
            event_ts.unwrap_or_else(|| time::OffsetDateTime::now_utc().unix_timestamp()),
        ),
        read_client_id: None,
    };
    // A location with no percent (and no derived CFI) can't satisfy the epub
    // position rule, and there is nothing to store for any reader either.
    if update.validate().is_err() {
        tracing::debug!(%uuid, "kobo bookmark carried no usable position");
        return Ok(());
    }
    db::progress::upsert_progress_from_tx(tx, user_id, &update, ReadOrigin::Kobo).await?;
    Ok(())
}

/// Mirror a device's `Statistics` block so sync-out can hand the same numbers back
/// with the device's own clock. A negative counter is dropped, not clamped, like an
/// out-of-range percent: there is nothing safe to clamp toward, and the row CHECK
/// would abort the whole batch rather than this one entry.
async fn persist_statistics(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    uuid: &str,
    stats: &dto::Statistics,
    event_ts: Option<i64>,
) -> Result<(), db::progress::ProgressError> {
    let update = db::progress::KoboStatistics {
        spent_reading_minutes: stats.spent_reading_minutes.filter(|m| *m >= 0),
        remaining_time_minutes: stats.remaining_time_minutes.filter(|m| *m >= 0),
        updated_at: event_ts,
    };
    if update.is_empty() {
        tracing::debug!(%uuid, "kobo statistics carried no usable counter");
        return Ok(());
    }
    if !db::progress::set_kobo_statistics_tx(tx, user_id, uuid, &update).await? {
        // Either the book has no epub position row yet (statistics annotate a
        // position, they don't create one) or a newer block is already stored.
        tracing::debug!(%uuid, "kobo statistics not stored");
    }
    Ok(())
}

/// Best-effort KoboSpan→CFI derivation for a state PUT. Uses the cached KEPUB **even
/// when stale**: the snippet check inside `span_to_cfi` guards a replaced source. No
/// staleness check, no worker enqueue, so the state PUT stays fast; a `None` means the
/// row stores percent + span only.
async fn derive_cfi_for_location(
    state: &AppState,
    uuid: &str,
    location_json: &str,
) -> Option<String> {
    let loc = db::kobo_position::parse_location(location_json)?;
    let book_id = db::resolve_book_id_by_uuid(state.pool(), uuid)
        .await
        .ok()??;
    let kepub = db::kepub_path(book_id);
    if !tokio::fs::try_exists(&kepub).await.unwrap_or(false) {
        return None;
    }
    let source = db::book_file_path(state.pool(), book_id, "EPUB")
        .await
        .ok()??;
    let result =
        tokio::task::spawn_blocking(move || db::kobo_position::span_to_cfi(&kepub, &source, &loc))
            .await;
    match result {
        Ok(Ok(cfi)) => cfi,
        Ok(Err(e)) => {
            tracing::warn!(%uuid, error = %e, "kobo span→cfi derivation failed");
            None
        }
        Err(e) => {
            tracing::warn!(%uuid, error = %e, "kobo span→cfi task panicked");
            None
        }
    }
}
