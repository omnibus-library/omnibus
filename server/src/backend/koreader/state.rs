//! `GET`/`PUT /koreader/v1/books/{uuid}/state` — one book's reading position and read
//! status, newest-wins on the event time the device recorded. A position is a whole-book
//! percent plus, for a reflowable book, the device's XPointer: stored verbatim, and
//! converted to a CFI when the converter can prove it (else web and iOS open at the
//! percent). The reverse conversion fills the XPointer for a position another surface
//! wrote, and places a newer listening position on a follow link. Position and status
//! arbitrate independently, each against their own stored clock. The wire speaks
//! KOReader's status tokens and is not part of the REST contract.

use std::path::{Path as FsPath, PathBuf};

use axum::{
    extract::{Path, State},
    http::StatusCode,
    response::{IntoResponse, Response},
    Json,
};
use omnibus_db::read_status::ReadStatusError;
use omnibus_db::{self as db, kobo::KoboBookState, progress::ProgressError};
use omnibus_shared::{
    ProgressFormat, ProgressUpdate, ReadOrigin, ReadingStatus, SetReadStatus, EPUB_CFI_MAX_LEN,
};
use serde::{Deserialize, Serialize};
use sqlx::SqlitePool;

use super::extractor::KoreaderDevice;
use crate::backend::kobo::reject_oversized_uuid;
use crate::backend::AppState;
use crate::http_errors::internal;

#[cfg(test)]
mod tests;

/// What the device reports about a book: the field(s) that changed, at one event time.
#[derive(Deserialize)]
pub struct StatePut {
    /// Whole-book percent, 0 to 100, floored on the device.
    #[serde(default)]
    percent: Option<i64>,
    /// KOReader's `summary.status`: `reading`, `complete` and `abandoned` (On hold) sync.
    #[serde(default)]
    status: Option<String>,
    /// When the device recorded them, in Unix seconds on the device's clock.
    event_at: i64,
    /// The device's crengine XPointer for the position, absent for paged formats.
    #[serde(default)]
    xpointer: Option<String>,
}

/// What the server holds for a book, in the device's vocabulary.
#[derive(Serialize)]
struct StateBody {
    position: Option<Position>,
    status: Option<StatusAt>,
}

#[derive(Serialize)]
struct Position {
    percent: i64,
    event_at: i64,
    #[serde(skip_serializing_if = "Option::is_none")]
    xpointer: Option<String>,
}

#[derive(Serialize)]
struct StatusAt {
    status: &'static str,
    event_at: i64,
}

/// The status a KOReader token chooses; `None` for one that does not sync. On hold
/// (`abandoned`) is DNF.
fn read_status_for(koreader: &str) -> Option<ReadingStatus> {
    match koreader {
        "reading" => Some(ReadingStatus::Reading),
        "complete" => Some(ReadingStatus::Finished),
        "abandoned" => Some(ReadingStatus::Dnf),
        _ => None,
    }
}

impl StateBody {
    /// The body for a stored state; `xpointer` is the exact position, when one is known.
    fn new(stored: Option<KoboBookState>, xpointer: Option<String>) -> Self {
        let Some(s) = stored else {
            return Self {
                position: None,
                status: None,
            };
        };
        // KOReader has no token for a book not started, wishlisted or not.
        let status = match s.status {
            ReadingStatus::Unread | ReadingStatus::WantToRead => None,
            ReadingStatus::Reading | ReadingStatus::Rereading => Some("reading"),
            ReadingStatus::Finished => Some("complete"),
            ReadingStatus::Dnf => Some("abandoned"),
        };
        Self {
            position: s.percent.map(|percent| Position {
                percent,
                event_at: s.progress_updated_at,
                xpointer,
            }),
            status: status.map(|status| StatusAt {
                status,
                event_at: s.status_updated_at,
            }),
        }
    }
}

/// The book's source EPUB, the edition every stored CFI is in: its `book_files` id and path.
/// `Ok(None)` for a book that has none, `Err` when the lookup itself fails, which a caller
/// must not mistake for a book without an EPUB.
pub(in crate::backend) async fn epub_source(
    pool: &SqlitePool,
    uuid: &str,
) -> anyhow::Result<Option<(i64, PathBuf)>> {
    let Some(book_id) = db::resolve_book_id_by_uuid(pool, uuid).await? else {
        return Ok(None);
    };
    Ok(db::book_file_with_id(pool, book_id, "EPUB").await?)
}

/// Convert between an XPointer and a CFI against the book's source EPUB, off the async
/// runtime. A book with no EPUB, an unreadable file or a panic is a `None`, never a 5xx.
pub(in crate::backend) async fn convert(
    pool: &SqlitePool,
    uuid: &str,
    run: impl FnOnce(&FsPath) -> anyhow::Result<Option<String>> + Send + 'static,
) -> Option<String> {
    let (_, source) = epub_source(pool, uuid).await.ok().flatten()?;
    match tokio::task::spawn_blocking(move || run(&source)).await {
        Ok(Ok(converted)) => converted,
        Ok(Err(e)) => {
            tracing::warn!(%uuid, error = %e, "koreader position conversion failed");
            None
        }
        Err(e) => {
            tracing::warn!(%uuid, error = %e, "koreader position conversion panicked");
            None
        }
    }
}

/// The exact position to report to a device holding the source edition: a KOReader's own
/// XPointer when it was taken in that edition, else one derived from the CFI another surface
/// stored. A stored XPointer naming no edition is the plugin's, which only ever holds the source.
pub(in crate::backend) async fn position_xpointer(
    pool: &SqlitePool,
    uuid: &str,
    stored: &KoboBookState,
) -> Option<String> {
    if let Some(xpointer) = &stored.koreader_xpointer {
        let in_source = match stored.book_file_id {
            None => true,
            Some(edition) => epub_source(pool, uuid)
                .await
                .ok()
                .flatten()
                .is_some_and(|(source, _)| source == edition),
        };
        if in_source {
            return Some(xpointer.clone());
        }
    }
    let cfi = stored.epub_cfi.clone()?;
    convert(pool, uuid, move |source| {
        db::koreader_position::cfi_to_xpointer(source, &cfi)
    })
    .await
}

/// The newer listening position a device should follow for `uuid` (canonical), the
/// decision the Kobo lane shares. A failed lookup is logged and keeps the stored position.
pub(in crate::backend) async fn follow_position(
    pool: &SqlitePool,
    user_id: i64,
    uuid: &str,
) -> Option<db::cross_format::FollowPosition> {
    match db::cross_format::follow_position(pool, user_id, uuid).await {
        Ok(follow) => follow,
        Err(e) => {
            tracing::warn!(%uuid, error = %e, "koreader follow position failed");
            None
        }
    }
}

/// A followed position's XPointer in the source edition, through the CFI at its fraction;
/// `None` when the fraction can't be placed or proven.
pub(in crate::backend) async fn follow_xpointer(
    pool: &SqlitePool,
    uuid: &str,
    fraction: f64,
) -> Option<String> {
    let cfi = db::cross_format::derive_candidate_cfi(pool, uuid, fraction).await?;
    convert(pool, uuid, move |source| {
        db::koreader_position::cfi_to_xpointer(source, &cfi)
    })
    .await
}

/// The state held for `uuid`, or `None` when no book has it (a merged-away uuid resolves).
/// On a follow link a newer listening position stands in for the reading one, dated by its
/// own event time so the device takes it; the stored row is left as it was.
async fn stored_state(
    pool: &SqlitePool,
    user_id: i64,
    uuid: &str,
) -> anyhow::Result<Option<StateBody>> {
    let Some(canonical) = db::resolve_canonical_book_uuid(pool, uuid).await? else {
        return Ok(None);
    };
    let mut states =
        db::kobo::reading_state_for(pool, user_id, std::slice::from_ref(&canonical)).await?;
    let stored = states.remove(&canonical);
    if let Some(follow) = follow_position(pool, user_id, &canonical).await {
        let mut body = StateBody::new(stored, None);
        body.position = Some(Position {
            percent: follow.percent,
            event_at: follow.event_at,
            xpointer: follow_xpointer(pool, &canonical, follow.fraction).await,
        });
        return Ok(Some(body));
    }
    let xpointer = match &stored {
        Some(s) if s.percent.is_some() => position_xpointer(pool, &canonical, s).await,
        _ => None,
    };
    Ok(Some(StateBody::new(stored, xpointer)))
}

/// The state the server holds for a book; 404 when no book has the uuid.
pub async fn get_state(
    device: KoreaderDevice,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
) -> Response {
    if let Some(rejected) = reject_oversized_uuid(&uuid) {
        return rejected;
    }
    answer(StatusCode::OK, state.pool(), device.user_id, &uuid).await
}

/// Store the device's position and/or status; 200 with the resulting state when the position
/// landed, 409 with the stored state when it was older than the stored position.
pub async fn put_state(
    device: KoreaderDevice,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
    Json(body): Json<StatePut>,
) -> Response {
    if let Some(rejected) = reject_oversized_uuid(&uuid) {
        return rejected;
    }
    // A device clock ahead of ours must not outrank every later write.
    let event_at = body
        .event_at
        .min(time::OffsetDateTime::now_utc().unix_timestamp());
    if body.percent.is_none() && body.status.is_none() {
        return (StatusCode::BAD_REQUEST, "percent or status is required").into_response();
    }
    // The XPointer is part of the position: it needs the percent it rides with.
    let xpointer = body
        .xpointer
        .as_deref()
        .filter(|x| body.percent.is_some() && !x.trim().is_empty());
    if xpointer.is_some_and(|x| x.chars().count() > EPUB_CFI_MAX_LEN) {
        return (
            StatusCode::BAD_REQUEST,
            format!("xpointer exceeds {EPUB_CFI_MAX_LEN} characters"),
        )
            .into_response();
    }
    // Read-only, so it stays outside the transaction; a miss stores the percent alone.
    let epub_cfi = match xpointer {
        Some(xp) => {
            let xp = xp.to_owned();
            convert(state.pool(), &uuid, move |source| {
                db::koreader_position::xpointer_to_cfi(source, &xp)
            })
            .await
        }
        None => None,
    };
    let position = body.percent.map(|percent| ProgressUpdate {
        book_uuid: uuid.clone(),
        format: ProgressFormat::Epub,
        epub_cfi,
        audio_position_seconds: None,
        progress_percent: Some(percent),
        kobo_location: None,
        book_file_id: None,
        client_updated_at: Some(event_at),
        read_client_id: None,
    });
    let valid = match &position {
        Some(update) => update.validate(),
        None if event_at < 0 => Err("event_at must be non-negative".to_owned()),
        None => Ok(()),
    };
    if let Err(msg) = valid {
        return (StatusCode::BAD_REQUEST, msg).into_response();
    }
    // BEGIN IMMEDIATE avoids a stale-snapshot 517 on concurrent writers (#1862).
    let mut tx = match state.pool().begin_with("BEGIN IMMEDIATE").await {
        Ok(tx) => tx,
        Err(e) => return internal("koreader put_state begin", e),
    };
    let status = body.status.as_deref().and_then(read_status_for);
    if let Some(status) = status {
        let update = SetReadStatus::new(uuid.clone(), status);
        let set = db::read_status::set_read_status_at_from_tx(
            &mut tx,
            device.user_id,
            &update,
            event_at,
            ReadOrigin::Koreader,
        );
        match set.await {
            Ok(_) => {}
            Err(ReadStatusError::BookNotFound) => return StatusCode::NOT_FOUND.into_response(),
            Err(ReadStatusError::Sqlx(e)) => return internal("koreader set_read_status", e),
        }
    }
    // A won write stores exactly the clamped time, so a larger stored one is a newer position.
    let mut stale = false;
    if let Some(position) = &position {
        let upsert = db::progress::upsert_koreader_progress_tx(
            &mut tx,
            device.user_id,
            position,
            xpointer,
            None,
            ReadOrigin::Koreader,
        );
        let stored = match upsert.await {
            Ok(stored) => stored,
            Err(ProgressError::BookNotFound) => return StatusCode::NOT_FOUND.into_response(),
            Err(ProgressError::Sqlx(e)) => return internal("koreader upsert_progress", e),
        };
        stale = stored.client_updated_at > event_at;
    }
    if let Err(e) = tx.commit().await {
        return internal("koreader put_state commit", e);
    }
    if status.is_some() {
        // A status moves the stats summary's finished list.
        db::stats::invalidate_user(device.user_id);
    }
    let code = if stale {
        StatusCode::CONFLICT
    } else {
        StatusCode::OK
    };
    answer(code, state.pool(), device.user_id, &uuid).await
}

/// The stored state under `code`, or 404 when no book has the uuid.
async fn answer(code: StatusCode, pool: &SqlitePool, user_id: i64, uuid: &str) -> Response {
    match stored_state(pool, user_id, uuid).await {
        Ok(Some(body)) => (code, Json(body)).into_response(),
        Ok(None) => StatusCode::NOT_FOUND.into_response(),
        Err(e) => internal("koreader stored_state", e),
    }
}
