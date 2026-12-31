//! Shared-note REST handlers: setting a highlight's audience (one or many),
//! reading the notes other readers shared on a book or with a club, and the
//! quote-anchored note an assistant writes. Every rule, and the one gate on
//! who sees which note, lives in `db::shared_notes`; these map its errors.

use axum::{
    extract::{Path, Query, State},
    http::StatusCode,
    response::{IntoResponse, Response},
    Json,
};
use omnibus_db::{
    self as db,
    shared_notes::{Screen, SharedNoteError},
    Viewer,
};
use omnibus_shared::{
    BulkSetAudience, Highlight, QuotedNoteRequest, SetAudience, SharedNotes, SharedNotesQuery,
    CLUBS_DISABLED,
};

use super::{internal, AppState};
use crate::auth::AuthUser;

/// Set who can see a highlight
///
/// Shares one of your highlights with one or more clubs or with every reader, or makes
/// it yours alone again. The audience is exactly one of `private`, `club` with the clubs
/// in `club_ids`, or `everyone`; `everyone` and `private` never combine with clubs, and
/// any `club_ids` sent with them are dropped. Each call replaces the whole audience, so
/// send every club it should keep. Each club must be one you're in that is reading the
/// book or has read it, or one the highlight is already shared with: a note stays with
/// a club after you leave it. One club that fails refuses the whole request.
///
/// Works on any of your highlights, including ones a Kobo or KOReader made; your devices
/// see no change. Only highlights in EPUB books can be shared. A member of any of its
/// clubs sees the note once they have read past it.
#[utoipa::path(
    put,
    path = "/api/highlights/{id}/audience",
    tag = "Annotations",
    params(("id" = String, Path, description = "The highlight's id, or the `client_id` it was created with.")),
    request_body = SetAudience,
    responses(
        (status = 204, description = "The audience is saved."),
        (status = 400, description = "The book isn't an EPUB, a club in `club_ids` isn't reading it or you aren't in it and the highlight isn't already shared with it, or a club audience names no club or more than 100."),
        (status = 403, description = "An admin has turned clubs off and the audience is a club; the body is `clubs_disabled`."),
        (status = 404, description = "You have no highlight with that id, or a club in `club_ids` is a private club you can't see."),
    ),
)]
pub(super) async fn put_highlight_audience(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<String>,
    Json(target): Json<SetAudience>,
) -> Response {
    if let Err(msg) = target.validate() {
        return (StatusCode::BAD_REQUEST, msg).into_response();
    }
    let id = match resolve_id(&state, user.id, &id).await {
        Ok(id) => id,
        Err(resp) => return resp,
    };
    no_content(db::shared_notes::set_audience(&state.pool, user.id, id, target).await)
}

/// Set who can see several highlights
///
/// Gives up to 1,000 of your highlights one audience at once, under the same rules as
/// one: `private`, `club` with every club in `club_ids`, or `everyone`. Each highlight's
/// audience is replaced, not added to. All or nothing: if any highlight isn't yours, or
/// any club can't take any of them, none change.
#[utoipa::path(
    put,
    path = "/api/highlights/audience",
    tag = "Annotations",
    request_body = BulkSetAudience,
    responses(
        (status = 204, description = "Every highlight has the audience."),
        (status = 400, description = "No ids or more than 1,000, a book isn't an EPUB, a club in `club_ids` isn't reading it or you aren't in it and not every highlight is already shared with it, or a club audience names no club or more than 100."),
        (status = 403, description = "An admin has turned clubs off and the audience is a club; the body is `clubs_disabled`."),
        (status = 404, description = "One of the ids is not a highlight of yours, or a club in `club_ids` is a private club you can't see."),
    ),
)]
pub(super) async fn put_highlights_audience(
    user: AuthUser,
    State(state): State<AppState>,
    Json(body): Json<BulkSetAudience>,
) -> Response {
    if let Err(msg) = body.validate() {
        return (StatusCode::BAD_REQUEST, msg).into_response();
    }
    no_content(
        db::shared_notes::set_audience_bulk(
            &state.pool,
            user.id,
            &body.highlight_ids,
            body.target(),
        )
        .await,
    )
}

/// List the notes others shared on a book
///
/// Other readers' highlights on the book shared with every reader, or with any club you're
/// in, that you have read past, in book order, and a count of those still ahead of you.
/// A club note's `clubs` lists only the clubs you're in.
/// A note unlocks once your furthest place in the book, across formats and rounded
/// down, reaches it, or once you mark the book read. With no place known, every note
/// counts as ahead. Your own highlights aren't listed.
///
/// An EPUB reader passes `through`, the end of the page it is showing, to get the notes
/// up to there as well, whatever the saved place. That holds for this answer only: it
/// saves no position and unlocks nothing anywhere else. A `through` the server can't
/// place in the file its notes are measured in changes nothing.
#[utoipa::path(
    get,
    path = "/api/books/{uuid}/shared-notes",
    tag = "Annotations",
    params(("uuid" = String, Path, description = "The book's uuid."), SharedNotesQuery),
    responses(
        (status = 200, description = "The notes you can read and how many are ahead.", body = SharedNotes),
        (status = 404, description = "No book has that uuid."),
    ),
)]
pub(super) async fn get_book_shared_notes(
    user: AuthUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
    Query(query): Query<SharedNotesQuery>,
) -> Response {
    let screen = query.through.map(|through| Screen {
        through,
        file_id: query.file_id,
    });
    match db::shared_notes::book_shared_notes_on_screen(&state.pool, user.id, &uuid, screen).await {
        Ok(notes) => Json(notes).into_response(),
        Err(e) => map_err(e),
    }
}

/// List a club's notes
///
/// Other members' notes shared with the club, among any others, on its current book,
/// unlocked the same way as on the book page, and a count of those still ahead of you.
/// Each note's `clubs` lists only the clubs you're in. Notes shared with every reader
/// aren't listed here. Members only.
#[utoipa::path(
    get,
    path = "/api/clubs/{id}/notes",
    tag = "Clubs",
    params(("id" = i64, Path, description = "The club's id.")),
    responses(
        (status = 200, description = "The notes you can read and how many are ahead.", body = SharedNotes),
        (status = 403, description = "You aren't a member, or clubs are off (the body is then `clubs_disabled`)."),
        (status = 404, description = "No club has that id, or it is a private club you aren't in or invited to."),
    ),
)]
pub(super) async fn get_club_notes(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
) -> Response {
    let viewer = Viewer {
        user_id: user.id,
        is_admin: user.is_admin,
    };
    match db::shared_notes::club_shared_notes(&state.pool, viewer, id).await {
        Ok(notes) => Json(notes).into_response(),
        Err(e) => map_err(e),
    }
}

/// Write a note on a quoted passage
///
/// Makes a new highlight of yours with a note, on a passage named by quoting it: the
/// server finds the quote in the given spine document and anchors the note there. The
/// quote must occur exactly once in that document. The note is marked as written by your
/// assistant wherever it is shown. Sharing follows the same rules as
/// `PUT /api/highlights/{id}/audience`.
#[utoipa::path(
    post,
    path = "/api/books/{uuid}/notes/quoted",
    tag = "Annotations",
    params(("uuid" = String, Path, description = "The book's uuid.")),
    request_body = QuotedNoteRequest,
    responses(
        (status = 201, description = "The new highlight.", body = Highlight),
        (status = 400, description = "The quote isn't in that spine document or appears more than once, the book isn't an EPUB, a field is too long, or the audience is refused."),
        (status = 403, description = "An admin has turned clubs off and the audience is a club; the body is `clubs_disabled`."),
        (status = 404, description = "No book has that uuid."),
    ),
)]
pub(super) async fn post_quoted_note(
    user: AuthUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
    Json(req): Json<QuotedNoteRequest>,
) -> Response {
    if let Err(msg) = req.validate() {
        return (StatusCode::BAD_REQUEST, msg).into_response();
    }
    match db::shared_notes::write_quoted_note(&state.pool, user.id, &uuid, &req).await {
        Ok(h) => {
            // Reaches the user's own Kobo like any of their highlights.
            db::annotations::spawn_kobo_downsync(
                state.pool.clone(),
                Some(state.worker().clone()),
                user.id,
                h.book_uuid.clone(),
            );
            (StatusCode::CREATED, Json(h)).into_response()
        }
        Err(e) => map_err(e),
    }
}

/// A `{id}` segment as a row id, or a `client_id` resolved to one.
async fn resolve_id(state: &AppState, user_id: i64, raw: &str) -> Result<i64, Response> {
    if let Ok(id) = raw.parse::<i64>() {
        return Ok(id);
    }
    match db::annotations::highlight_id_for_client_id(&state.pool, user_id, raw).await {
        Ok(Some(id)) => Ok(id),
        Ok(None) => Err((StatusCode::NOT_FOUND, "highlight not found").into_response()),
        Err(e) => Err(internal("resolve highlight id", e)),
    }
}

fn no_content(result: Result<(), SharedNoteError>) -> Response {
    match result {
        Ok(()) => StatusCode::NO_CONTENT.into_response(),
        Err(e) => map_err(e),
    }
}

/// Map a [`SharedNoteError`] to its HTTP response.
pub(super) fn map_err(e: SharedNoteError) -> Response {
    match e {
        SharedNoteError::NotFound(_) => (StatusCode::NOT_FOUND, e.to_string()).into_response(),
        SharedNoteError::Forbidden => (StatusCode::FORBIDDEN, e.to_string()).into_response(),
        SharedNoteError::Invalid(msg) => (StatusCode::BAD_REQUEST, msg).into_response(),
        SharedNoteError::Disabled => (StatusCode::FORBIDDEN, CLUBS_DISABLED).into_response(),
        SharedNoteError::Sqlx(e) => internal("shared note operation", e),
    }
}

#[cfg(test)]
mod tests;
