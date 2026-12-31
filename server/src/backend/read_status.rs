//! Reading-status REST handlers (`/api/read-status*`, `/api/reads/*`): set and
//! get a reader's status on a book, list their reads of it with each read's
//! sittings, and delete a read. Every status is worked out on the server from
//! the reader's reads (`db::read_status`); the uuid is validated at the boundary
//! (400 blank, 404 unindexed book). Deletes always answer 204, so a replayed or
//! queued delete never reads as a sync failure.

use axum::{
    extract::{Path, State},
    http::StatusCode,
    response::{IntoResponse, Response},
    Json,
};
use omnibus_db::{
    self as db,
    read_status::{ReadRef, ReadStatusError},
};
use omnibus_shared::{
    validate_read_client_id, ReadStatusRecord, ReadingAttempt, SessionLogEntry, SetReadStatus,
};

use super::{internal, AppState};
use crate::auth::AuthUser;

/// Set a book's read status
///
/// Chooses a status for you on a book. Send `status` (older clients), `reading_status` or
/// both; `reading_status` wins. The status stored is worked out from your reads, so it can
/// differ from the one you chose: `reading` on a finished book gives `rereading`;
/// `finished`, `unread` or `want_to_read` remove an open read with no reading in it;
/// `unread` and `want_to_read` close an open read as DNF; choosing `finished` again keeps
/// the earlier finish. Starting a book you hadn't started brings back a series you hid
/// from your home page. The response is the status as stored.
#[utoipa::path(
    put,
    path = "/api/read-status",
    tag = "Read status",
    request_body = SetReadStatus,
    responses(
        (status = 200, description = "The status as stored.", body = ReadStatusRecord),
        (status = 400, description = "`book_uuid` is blank or over 64 bytes, neither `status` nor `reading_status` is sent, `read_client_id` is blank or over 64 characters, or `at` is negative."),
        (status = 404, description = "No book has that `book_uuid`."),
    ),
)]
pub(super) async fn put_read_status(
    user: AuthUser,
    State(state): State<AppState>,
    Json(update): Json<SetReadStatus>,
) -> Response {
    if let Err(msg) = update.validate() {
        return (StatusCode::BAD_REQUEST, msg).into_response();
    }
    match db::read_status::set_read_status(&state.pool, user.id, &update).await {
        Ok(rec) => Json(rec).into_response(),
        Err(ReadStatusError::BookNotFound) => {
            (StatusCode::NOT_FOUND, "book not found").into_response()
        }
        Err(ReadStatusError::Sqlx(e)) => internal("set_read_status", e),
    }
}

/// Get a book's read status
///
/// Your read status for the book, with the date the reads line shows and how many reads
/// you have. A position that moves on a book you haven't started starts it. The body is
/// `null` when you have neither set a status nor saved a position, or no book has the
/// uuid; treat that as `unread`.
#[utoipa::path(
    get,
    path = "/api/read-status/{uuid}",
    tag = "Read status",
    params(("uuid" = String, Path, description = "The book's uuid.")),
    responses((status = 200, description = "Your status, or `null`.", body = Option<ReadStatusRecord>)),
)]
pub(super) async fn get_read_status(
    user: AuthUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
) -> Response {
    match db::read_status::get_read_status(&state.pool, user.id, &uuid).await {
        Ok(rec) => Json(rec).into_response(),
        Err(e) => internal("get_read_status", e),
    }
}

/// List your reads of a book
///
/// Every read you have of the book, newest first. Each is numbered from your oldest read,
/// which is 1, and carries its start and end, how it ended, and the reading and listening
/// time recorded in it. Deleted reads are left out, and the numbers close up after one.
#[utoipa::path(
    get,
    path = "/api/read-status/{uuid}/reads",
    tag = "Read status",
    params(("uuid" = String, Path, description = "The book's uuid.")),
    responses(
        (status = 200, description = "Your reads, newest first.", body = Vec<ReadingAttempt>),
        (status = 404, description = "No book has that uuid."),
    ),
)]
pub(super) async fn get_reads(
    user: AuthUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
) -> Response {
    match db::read_status::list_reads(&state.pool, user.id, &uuid).await {
        Ok(reads) => Json(reads).into_response(),
        Err(ReadStatusError::BookNotFound) => {
            (StatusCode::NOT_FOUND, "book not found").into_response()
        }
        Err(ReadStatusError::Sqlx(e)) => internal("list_reads", e),
    }
}

/// List a read's sessions
///
/// Every sitting in one of your reads, newest first, unpaged. A sitting is recorded time
/// on the book with no break over 15 minutes, and sittings under a minute are left out,
/// as in the session log. A sitting belongs to the read whose start and end it falls
/// between.
#[utoipa::path(
    get,
    path = "/api/reads/{id}/sessions",
    tag = "Read status",
    params(("id" = i64, Path, description = "The read's id.")),
    responses(
        (status = 200, description = "The read's sittings, newest first.", body = Vec<SessionLogEntry>),
        (status = 404, description = "You have no read with that id, or it was deleted."),
    ),
)]
pub(super) async fn get_read_sessions(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
) -> Response {
    match db::read_status::read_sessions(&state.pool, user.id, id).await {
        Ok(Some(entries)) => Json(entries).into_response(),
        Ok(None) => (StatusCode::NOT_FOUND, "read not found").into_response(),
        Err(e) => internal("read_sessions", e),
    }
}

/// Delete a read
///
/// Deletes one of your reads. Your status is worked out again from the reads left and
/// the `unread` or `want_to_read` you last chose; your positions don't move. A deleted
/// finished read no longer counts toward books finished, and its reading time still
/// counts. Answers 204 whether or not you had such a read.
#[utoipa::path(
    delete,
    path = "/api/reads/{id}",
    tag = "Read status",
    params(("id" = i64, Path, description = "The read's id.")),
    responses((status = 204, description = "The read is gone, or never was yours.")),
)]
pub(super) async fn delete_read(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
) -> Response {
    deleted(db::read_status::delete_read(&state.pool, user.id, &ReadRef::Id(id)).await)
}

/// Delete a read by its handle
///
/// Deletes the read a device opened with this `read_client_id`, as `DELETE /api/reads/{id}`
/// does, for a device that queued the delete before it learned the read's id. The handle
/// is remembered even when no read has it yet, so a write that would open that read and
/// arrives later opens nothing. Answers 204 whether or not a read had the handle.
#[utoipa::path(
    delete,
    path = "/api/reads/client/{client_id}",
    tag = "Read status",
    params(("client_id" = String, Path, description = "The `read_client_id` the device sent.")),
    responses(
        (status = 204, description = "The read is gone, or no read had the handle."),
        (status = 400, description = "`client_id` is blank or over 64 characters."),
    ),
)]
pub(super) async fn delete_read_by_client_id(
    user: AuthUser,
    State(state): State<AppState>,
    Path(client_id): Path<String>,
) -> Response {
    if let Err(msg) = validate_read_client_id(Some(&client_id)) {
        return (StatusCode::BAD_REQUEST, msg).into_response();
    }
    let read = ReadRef::Client(client_id);
    deleted(db::read_status::delete_read(&state.pool, user.id, &read).await)
}

/// A delete's answer: 204 on success, whatever was there.
fn deleted(result: Result<(), ReadStatusError>) -> Response {
    match result {
        Ok(()) => StatusCode::NO_CONTENT.into_response(),
        Err(e) => internal("delete_read", e),
    }
}

#[cfg(test)]
mod tests;
