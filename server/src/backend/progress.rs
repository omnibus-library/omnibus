//! Progress-sync REST handlers (`/api/progress*`).
//!
//! Accepts a discriminated `{ format: "epub" | "audio" }` payload and fans
//! out to per-format write paths in `omnibus_db::progress`.

use std::collections::BTreeMap;

use axum::{
    extract::{Path, Query, State},
    response::{IntoResponse, Response},
    Json,
};
use omnibus_db::{self as db, progress::ProgressError};
use omnibus_shared::{
    BookProgress, ProgressQuery, ProgressRecord, ProgressUpdate, ReadOrigin, RecentProgressQuery,
    ResumePoint, SessionReport, SessionsRecorded, SESSION_BATCH_CAP,
};

use super::{internal, stats::viewer_error, AppState};
use crate::auth::AuthUser;

/// Ceiling on `?limit=` for `GET /api/progress/recent` — the surface is a
/// small "pick up where you left off" strip, not a history browser.
const RECENT_LIMIT_CAP: i64 = 20;

/// Save a position
///
/// Records where you are in a book in one format: `epub` with an `epub_cfi`, a
/// `progress_percent` or both, or `audio` with `audio_position_seconds`. The latest
/// position wins, judged by `client_updated_at` (the server's clock when absent), so a
/// write older than the stored position changes nothing. An `audio` position without
/// `book_file_id` also loses to a stored one that names a file of a multi-file audiobook.
/// For an EPUB `epub_cfi` the server stores its own `progress_percent` for that position, where
/// it has measured the book, in place of the one you sent. The response is the position the
/// server kept, yours or the stored one. A position that moves on a book that is `unread` or
/// `want_to_read` opens a read, so the book becomes `reading`; a finished or DNF book reopens
/// only on real reading (see `POST /api/progress/sessions`). `read_client_id` names a read this
/// write opens. Starting a book you hadn't started this way brings back a series you hid from
/// your home page.
#[utoipa::path(
    post,
    path = "/api/progress",
    tag = "Progress",
    request_body = ProgressUpdate,
    responses(
        (status = 200, description = "The position the server kept.", body = ProgressRecord),
        (status = 400, description = "The position doesn't fit its format: it is missing or blank, sets a field of the other format, has `progress_percent` outside 0 to 100, a `book_file_id` below 1 or a negative `client_updated_at`, `book_uuid` is blank, or `read_client_id` is blank or over 64 characters."),
        (status = 404, description = "No book has that `book_uuid`."),
    ),
)]
pub(super) async fn post_progress(
    user: AuthUser,
    State(state): State<AppState>,
    Json(mut update): Json<ProgressUpdate>,
) -> Response {
    if let Err(msg) = update.validate() {
        return (axum::http::StatusCode::BAD_REQUEST, msg).into_response();
    }
    let place_bp = db::progress::scale_epub_percent(&state.pool, &mut update).await;
    match db::progress::upsert_progress_at(&state.pool, user.id, &update, place_bp).await {
        Ok(rec) => {
            // A book without spine stats keeps the client's percent, or gets
            // one derived off-path when it sent none; the response is as stored.
            db::progress::spawn_epub_percent_derivation(state.pool.clone(), user.id, &rec);
            Json(rec).into_response()
        }
        Err(ProgressError::BookNotFound) => {
            (axum::http::StatusCode::NOT_FOUND, "book not found").into_response()
        }
        Err(ProgressError::Sqlx(e)) => internal("upsert_progress", e),
    }
}

/// Get your positions in a book
///
/// Every position you hold in the book, one per format, with which one is furthest and the
/// cross-format link state. The body is `null` when no book has the uuid, and has empty
/// `records` when you have never opened the book.
#[utoipa::path(
    get,
    path = "/api/progress/{uuid}",
    tag = "Progress",
    params(("uuid" = String, Path, description = "The book's uuid."), ProgressQuery),
    responses(
        (status = 200, description = "Your positions, or `null` when no book has that uuid.", body = Option<BookProgress>),
        (status = 400, description = "`format` is not `epub` or `audio`."),
    ),
)]
pub(super) async fn get_progress(
    user: AuthUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
    Query(q): Query<ProgressQuery>,
) -> Response {
    match db::progress::book_progress(&state.pool, user.id, &uuid, q.format).await {
        Ok(progress) => Json(progress).into_response(),
        Err(ProgressError::BookNotFound) => Json(None::<BookProgress>).into_response(),
        Err(ProgressError::Sqlx(e)) => internal("book_progress", e),
    }
}

/// List the books you were last in
///
/// Your most recent positions, newest first, each with its book: a "pick up where you left
/// off" list. Each book appears once, for the format you used last. Send `format` to list only
/// that format's positions, and `user_id` for another reader's list.
#[utoipa::path(
    get,
    path = "/api/progress/recent",
    tag = "Progress",
    params(RecentProgressQuery),
    responses(
        (status = 200, description = "One position per book, in the format you used last (or in `format`), newest first.", body = Vec<ResumePoint>),
        (status = 400, description = "`limit` or `user_id` isn't a whole number, or `format` isn't `epub` or `audio`."),
        (status = 404, description = "`user_id` names no reader, or one who doesn't share their stats."),
    ),
)]
pub(super) async fn get_recent_progress(
    user: AuthUser,
    State(state): State<AppState>,
    Query(q): Query<RecentProgressQuery>,
) -> Response {
    // Rows whose book has vanished are skipped in the db layer.
    let limit = q.limit.clamp(1, RECENT_LIMIT_CAP);
    match db::stats::recent_progress_for_viewer(&state.pool, user.id, q.user_id, limit, q.format)
        .await
    {
        Ok(points) => Json(points).into_response(),
        Err(e) => viewer_error("get_recent_progress", e),
    }
}

/// Record reading sessions
///
/// Stores a batch of up to 500 reading or listening sessions, each a stretch of time spent
/// in one book. Sessions for a book the server doesn't know are dropped. Give each session a
/// `client_id` and a batch is safe to send again: a repeated `client_id` isn't stored twice.
/// The batch is stored whole or not at all. Real reading reopens a finished or DNF book: a
/// sitting (sessions with no break over 15 minutes) of five minutes, which on a finished
/// book also needs the position to have moved since the finish, or a percentage point gained
/// since the book was last closed. A sitting of a minute or more marks reading in an open
/// read. `read_client_id` names a read a session opens.
#[utoipa::path(
    post,
    path = "/api/progress/sessions",
    tag = "Progress",
    request_body = Vec<SessionReport>,
    responses(
        (status = 200, description = "The batch is stored.", body = SessionsRecorded),
        (status = 400, description = "A session is invalid: `book_uuid` is blank, a time is negative, `ended_at` is before `started_at`, `progress_units` is negative, `client_id`, `time_zone` or `read_client_id` is blank or too long, or `utc_offset_minutes` is outside -720 to 840."),
        (status = 422, description = "The batch holds more than 500 sessions."),
    ),
)]
pub(super) async fn post_sessions(
    user: AuthUser,
    State(state): State<AppState>,
    Json(reports): Json<Vec<SessionReport>>,
) -> Response {
    // Checked before any DB work. The batch runs in one transaction, so a mid-loop DB error
    // rolls back every row and the client can retry.
    if reports.len() > SESSION_BATCH_CAP {
        let msg = format!(
            "batch too large: {} records exceeds maximum of {}",
            reports.len(),
            SESSION_BATCH_CAP
        );
        return (axum::http::StatusCode::UNPROCESSABLE_ENTITY, msg).into_response();
    }
    for r in &reports {
        if let Err(msg) = r.validate() {
            return (axum::http::StatusCode::BAD_REQUEST, msg).into_response();
        }
    }
    // BEGIN IMMEDIATE avoids a stale-snapshot 517 on concurrent batches (#1862).
    let mut tx = match state.pool.begin_with("BEGIN IMMEDIATE").await {
        Ok(tx) => tx,
        Err(e) => return internal("begin", e),
    };
    // Pre-resolve every uuid in the batch in one round-trip (chunked at 499)
    // so the insert loop below performs only INSERTs — no per-row
    // `SELECT ... FROM books UNION merged_uuids` fires. Worst-case shrinks
    // from 2N to `chunks + N` queries per request (issue #633).
    let batch_uuids: Vec<String> = reports.iter().map(|r| r.book_uuid.clone()).collect();
    let resolved = match db::resolve_canonical_book_uuids_bulk_exec(&mut tx, &batch_uuids).await {
        Ok(m) => m,
        Err(e) => return internal("resolve_bulk", e),
    };
    let mut inserted = 0usize;
    // Per book, the latest end among the rows actually inserted and one read handle:
    // a replayed batch inserts nothing and so reopens nothing.
    let mut landed: BTreeMap<&str, (i64, Option<&str>)> = BTreeMap::new();
    for r in &reports {
        // Missing entry = uuid unknown in both `books` and `merged_uuids`.
        // Same best-effort skip semantics `record_session_tx` used to enforce
        // with its per-row resolve — the row is silently dropped so the
        // client's `recorded` count reflects what actually landed.
        let Some(canonical) = resolved.get(&r.book_uuid) else {
            continue;
        };
        match db::progress::insert_session_tx(&mut tx, user.id, r, canonical).await {
            Ok(true) => {
                let entry = landed.entry(canonical).or_insert((r.ended_at, None));
                entry.0 = entry.0.max(r.ended_at);
                entry.1 = entry.1.or(r.read_client_id.as_deref());
            }
            Ok(false) => {}
            Err(e) => return internal("insert_session", e),
        }
        inserted += 1;
    }
    for (book_uuid, (ended_at, handle)) in landed {
        let activity = db::read_status::Activity::session(ended_at, handle, ReadOrigin::Web);
        if let Err(e) =
            db::read_status::record_activity_tx(&mut tx, user.id, book_uuid, &activity).await
        {
            return internal("record_session_activity", e);
        }
    }
    if let Err(e) = tx.commit().await {
        return internal("commit", e);
    }
    Json(SessionsRecorded { recorded: inserted }).into_response()
}

#[cfg(test)]
mod tests;
