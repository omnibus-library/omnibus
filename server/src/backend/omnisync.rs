//! Omnisync REST endpoints: a book's word-level map status (anyone who can
//! see the book), an admin's generate, regenerate and remove, the generate
//! dialog's choices, and the admin switch. Every check lives in
//! `omnibus_db::omnisync`; these handlers map its errors to statuses and
//! poke the worker's queue runner.

use axum::extract::{Path, State};
use axum::http::StatusCode;
use axum::response::{IntoResponse, Response};
use axum::Json;
use omnibus_db::omnisync::{self, OmnisyncError};
use omnibus_shared::omnisync::{
    OmnisyncGenerateRequest, OmnisyncPairChoices, OmnisyncSettings, OmnisyncSettingsUpdate,
    OmnisyncStatus,
};

use super::{internal, AppState};
use crate::auth::{AdminUser, AuthUser};

#[cfg(test)]
mod tests;

/// 404 for an unknown book, 409 while Omnisync can't run, 422 for a request
/// naming a pair the book can't have, 500 for the rest.
fn error_response(op: &'static str, e: OmnisyncError) -> Response {
    match e {
        OmnisyncError::BookNotFound => (StatusCode::NOT_FOUND, "book not found").into_response(),
        e @ OmnisyncError::Unavailable => (StatusCode::CONFLICT, e.to_string()).into_response(),
        e @ (OmnisyncError::NotOnBook(_)
        | OmnisyncError::MissingFormat
        | OmnisyncError::UnsupportedLanguage) => {
            (StatusCode::UNPROCESSABLE_ENTITY, e.to_string()).into_response()
        }
        e @ OmnisyncError::Words(_) => internal(op, e),
        OmnisyncError::Sqlx(e) => internal(op, e),
    }
}

/// Get a book's word-by-word match status
///
/// Whether the book's ebook and audiobook are matched word by word, and for which ebook
/// file and audio. A reader whose link plays that audio and who reads that ebook file
/// resumes across formats on the matched word. Also says whether a generation is waiting,
/// running or failed, and whether an admin could ask for one now.
#[utoipa::path(
    get,
    path = "/api/books/{uuid}/omnisync",
    tag = "Progress",
    params(("uuid" = String, Path, description = "The book's uuid.")),
    responses(
        (status = 200, description = "The book's status.", body = OmnisyncStatus),
        (status = 404, description = "No book has that uuid."),
    ),
)]
pub(super) async fn get_omnisync(
    _user: AuthUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
) -> Response {
    match omnisync::book_status(&state.pool, &uuid).await {
        Ok(status) => Json(status).into_response(),
        Err(e) => error_response("omnisync status", e),
    }
}

/// Generate a book's word-by-word match
///
/// Queues a generation for the ebook file and audio in the body, or regenerates the
/// book's existing map with them. Requests run one at a time in the order made; a book
/// already waiting or running answers with that request. A map in use stays in use until
/// the new one is ready, and a failed run never replaces it. Needs an admin account.
#[utoipa::path(
    post,
    path = "/api/books/{uuid}/omnisync",
    tag = "Progress",
    params(("uuid" = String, Path, description = "The book's uuid.")),
    request_body = OmnisyncGenerateRequest,
    responses(
        (status = 202, description = "Queued. The book's status follows.", body = OmnisyncStatus),
        (status = 403, description = "You aren't an admin."),
        (status = 404, description = "No book has that uuid."),
        (status = 409, description = "Omnisync is off, or its model isn't installed."),
        (status = 422, description = "The book lacks an EPUB or audio, isn't in English, a file named isn't one of its EPUB or audio files, or `all` was asked of a book with one audio file."),
    ),
)]
pub(super) async fn post_omnisync(
    admin: AdminUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
    Json(body): Json<OmnisyncGenerateRequest>,
) -> Response {
    let queued = omnisync::request_map(
        &state.pool,
        &uuid,
        body.ebook_file_id,
        body.audio,
        admin.0.id,
    )
    .await;
    if let Err(e) = queued {
        return error_response("omnisync request", e);
    }
    state.worker.omnisync_wake();
    match omnisync::book_status(&state.pool, &uuid).await {
        Ok(status) => (StatusCode::ACCEPTED, Json(status)).into_response(),
        Err(e) => error_response("omnisync status", e),
    }
}

/// Remove a book's word-by-word match
///
/// Deletes the book's map and cancels its generation if one is waiting or running. The
/// book then syncs as it did before it was matched, until an admin generates a map again.
/// Needs an admin account.
#[utoipa::path(
    delete,
    path = "/api/books/{uuid}/omnisync",
    tag = "Progress",
    params(("uuid" = String, Path, description = "The book's uuid.")),
    responses(
        (status = 204, description = "Removed."),
        (status = 403, description = "You aren't an admin."),
        (status = 404, description = "No book has that uuid."),
    ),
)]
pub(super) async fn delete_omnisync(
    _admin: AdminUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
) -> Response {
    match omnisync::remove_map(&state.pool, &uuid).await {
        Ok(running) => {
            state.worker.omnisync_cancel(&running);
            state.worker.omnisync_wake();
            StatusCode::NO_CONTENT.into_response()
        }
        Err(e) => error_response("omnisync remove", e),
    }
}

/// Cancel a book's waiting or running match
///
/// Stops the book's generation if one is waiting or running, and takes it out of the
/// queue. A finished map stays in use. Does nothing when no generation is pending. Needs
/// an admin account.
#[utoipa::path(
    delete,
    path = "/api/books/{uuid}/omnisync/request",
    tag = "Progress",
    params(("uuid" = String, Path, description = "The book's uuid.")),
    responses(
        (status = 204, description = "Cancelled, or nothing was pending."),
        (status = 403, description = "You aren't an admin."),
        (status = 404, description = "No book has that uuid."),
    ),
)]
pub(super) async fn cancel_omnisync_request(
    _admin: AdminUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
) -> Response {
    match omnisync::cancel_request(&state.pool, &uuid).await {
        Ok(running) => {
            state.worker.omnisync_cancel(&running);
            state.worker.omnisync_wake();
            StatusCode::NO_CONTENT.into_response()
        }
        Err(e) => error_response("omnisync cancel", e),
    }
}

/// List what a book's match can be generated from
///
/// The book's EPUB files and audio sources for the generate dialog: each audio file on
/// its own and, when there are several, all of them played in order. Needs an admin
/// account.
#[utoipa::path(
    get,
    path = "/api/books/{uuid}/omnisync/choices",
    tag = "Progress",
    params(("uuid" = String, Path, description = "The book's uuid.")),
    responses(
        (status = 200, description = "The choices.", body = OmnisyncPairChoices),
        (status = 403, description = "You aren't an admin."),
        (status = 404, description = "No book has that uuid."),
    ),
)]
pub(super) async fn get_omnisync_choices(
    _admin: AdminUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
) -> Response {
    match omnisync::choices(&state.pool, &uuid).await {
        Ok(choices) => Json(choices).into_response(),
        Err(e) => error_response("omnisync choices", e),
    }
}

/// Get the Omnisync settings
///
/// Whether Omnisync is on, the speech model's install state and credit, the book being
/// matched and how many are waiting. Needs an admin account.
#[utoipa::path(
    get,
    path = "/api/admin/omnisync",
    tag = "Admin",
    responses(
        (status = 200, description = "The settings.", body = OmnisyncSettings),
        (status = 403, description = "You aren't an admin."),
    ),
)]
pub(super) async fn get_admin_omnisync(
    _admin: AdminUser,
    State(state): State<AppState>,
) -> Response {
    match omnisync::admin_view(&state.pool).await {
        Ok(view) => Json(view).into_response(),
        Err(e) => error_response("omnisync settings", e),
    }
}

/// Turn Omnisync on or off
///
/// On downloads the speech model if it isn't installed; generating is offered once it is.
/// Turning it on never generates a map by itself. Off cancels every waiting and running
/// generation, and keeps finished maps in use. Needs an admin account.
#[utoipa::path(
    put,
    path = "/api/admin/omnisync",
    tag = "Admin",
    request_body = OmnisyncSettingsUpdate,
    responses(
        (status = 200, description = "Saved. The settings follow.", body = OmnisyncSettings),
        (status = 403, description = "You aren't an admin."),
    ),
)]
pub(super) async fn put_admin_omnisync(
    _admin: AdminUser,
    State(state): State<AppState>,
    Json(body): Json<OmnisyncSettingsUpdate>,
) -> Response {
    if let Err(e) = state.worker.omnisync_set_enabled(body.enabled).await {
        return error_response("omnisync switch", e);
    }
    match omnisync::admin_view(&state.pool).await {
        Ok(view) => Json(view).into_response(),
        Err(e) => error_response("omnisync settings", e),
    }
}

/// Retry the speech model download
///
/// Starts the download again after it failed. Does nothing when the model is already
/// installed or downloading. Needs an admin account.
#[utoipa::path(
    post,
    path = "/api/admin/omnisync/model/retry",
    tag = "Admin",
    responses(
        (status = 200, description = "The download was started, or wasn't needed. The settings follow.", body = OmnisyncSettings),
        (status = 403, description = "You aren't an admin."),
        (status = 409, description = "Omnisync is off."),
    ),
)]
pub(super) async fn retry_omnisync_model(
    _admin: AdminUser,
    State(state): State<AppState>,
) -> Response {
    if let Err(e) = state.worker.omnisync_retry_install().await {
        return error_response("omnisync model retry", e);
    }
    match omnisync::admin_view(&state.pool).await {
        Ok(view) => Json(view).into_response(),
        Err(e) => error_response("omnisync settings", e),
    }
}
