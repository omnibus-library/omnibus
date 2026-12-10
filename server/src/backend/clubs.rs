//! Book club REST handlers: `/api/clubs*` (clubs, members, ownership, the
//! invitations a club sends, its books and up-next list),
//! `/api/club-invitations*` (the caller's own) and the admin switch at
//! `/api/settings/clubs`. Every rule lives in `db::clubs`,
//! which resolves the caller's access once per call; these handlers only map
//! its typed errors, with `clubs_disabled` beside a 403 while the switch is off.

use axum::{
    extract::{Path, Query, State},
    http::StatusCode,
    response::{IntoResponse, Response},
    Json,
};
use omnibus_db::{self as db, clubs::ClubError, Viewer};
use omnibus_shared::{
    Club, ClubBookRequest, ClubInvitation, ClubInvitationAnswer, ClubPerson, ClubSummary,
    ClubUserRequest, ClubsStatus, CreateClubRequest, InvitableQuery, ReorderSuggestionsRequest,
    UpdateClubRequest, BOOK_UUID_MAX_LEN, CLUBS_DISABLED,
};

use super::{internal, AppState};
use crate::auth::{AdminUser, AuthUser};

/// List your clubs
///
/// The clubs you belong to, by name.
#[utoipa::path(
    get,
    path = "/api/clubs",
    tag = "Clubs",
    responses(
        (status = 200, description = "Your clubs.", body = Vec<ClubSummary>),
        (status = 403, description = "An admin has turned clubs off; the body is `clubs_disabled`."),
    ),
)]
pub(super) async fn list_my_clubs(user: AuthUser, State(state): State<AppState>) -> Response {
    match db::clubs::list_my_clubs(&state.pool, viewer(&user)).await {
        Ok(clubs) => Json(clubs).into_response(),
        Err(e) => map_err(e),
    }
}

/// Create a club
///
/// Creates a club you own and are the first member of. A club is private unless
/// `visibility` says `open`.
#[utoipa::path(
    post,
    path = "/api/clubs",
    tag = "Clubs",
    request_body = CreateClubRequest,
    responses(
        (status = 201, description = "The new club.", body = Club),
        (status = 400, description = "The name is blank or too long, or the description is too long."),
        (status = 403, description = "An admin has turned clubs off; the body is `clubs_disabled`."),
    ),
)]
pub(super) async fn create_club(
    user: AuthUser,
    State(state): State<AppState>,
    Json(req): Json<CreateClubRequest>,
) -> Response {
    match db::clubs::create_club(&state.pool, viewer(&user), &req).await {
        Ok(club) => (StatusCode::CREATED, Json(club)).into_response(),
        Err(e) => map_err(e),
    }
}

/// Browse open clubs
///
/// Open clubs you aren't in, the busiest first. Private clubs are never listed.
#[utoipa::path(
    get,
    path = "/api/clubs/browse",
    tag = "Clubs",
    responses(
        (status = 200, description = "Open clubs you could join.", body = Vec<ClubSummary>),
        (status = 403, description = "An admin has turned clubs off; the body is `clubs_disabled`."),
    ),
)]
pub(super) async fn browse_clubs(user: AuthUser, State(state): State<AppState>) -> Response {
    match db::clubs::list_open_clubs(&state.pool, viewer(&user)).await {
        Ok(clubs) => Json(clubs).into_response(),
        Err(e) => map_err(e),
    }
}

/// Get a club
///
/// One club with its members. Members and admins also see the invitations still
/// waiting for an answer. A reader invited to a private club, or anyone looking at
/// an open club, sees it without them.
#[utoipa::path(
    get,
    path = "/api/clubs/{id}",
    tag = "Clubs",
    params(("id" = i64, Path, description = "The club's id.")),
    responses(
        (status = 200, description = "The club.", body = Club),
        (status = 403, description = "An admin has turned clubs off; the body is `clubs_disabled`."),
        (status = 404, description = "No club has that id, or it is a private club you aren't in or invited to."),
    ),
)]
pub(super) async fn get_club(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
) -> Response {
    match db::clubs::get_club(&state.pool, viewer(&user), id).await {
        Ok(club) => Json(club).into_response(),
        Err(e) => map_err(e),
    }
}

/// Update a club
///
/// Changes the name, description or visibility you send and leaves the rest. Only
/// the club's owner or an admin can.
#[utoipa::path(
    patch,
    path = "/api/clubs/{id}",
    tag = "Clubs",
    params(("id" = i64, Path, description = "The club's id.")),
    request_body = UpdateClubRequest,
    responses(
        (status = 200, description = "The updated club.", body = Club),
        (status = 400, description = "The name is blank or too long, or the description is too long."),
        (status = 403, description = "You don't own the club, or clubs are off (the body is then `clubs_disabled`)."),
        (status = 404, description = "No club has that id, or it is a private club you aren't in or invited to."),
    ),
)]
pub(super) async fn update_club(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
    Json(req): Json<UpdateClubRequest>,
) -> Response {
    match db::clubs::update_club(&state.pool, viewer(&user), id, &req).await {
        Ok(club) => Json(club).into_response(),
        Err(e) => map_err(e),
    }
}

/// Delete a club
///
/// Deletes the club with its members and invitations. Only the club's owner or an
/// admin can.
#[utoipa::path(
    delete,
    path = "/api/clubs/{id}",
    tag = "Clubs",
    params(("id" = i64, Path, description = "The club's id.")),
    responses(
        (status = 204, description = "The club is deleted."),
        (status = 403, description = "You don't own the club, or clubs are off (the body is then `clubs_disabled`)."),
        (status = 404, description = "No club has that id, or it is a private club you aren't in or invited to."),
    ),
)]
pub(super) async fn delete_club(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
) -> Response {
    no_content(db::clubs::delete_club(&state.pool, viewer(&user), id).await)
}

/// Join an open club
///
/// Makes you a member of an open club. Members see how far you are in the club's
/// current book. Joining a club you're already in changes nothing.
#[utoipa::path(
    post,
    path = "/api/clubs/{id}/join",
    tag = "Clubs",
    params(("id" = i64, Path, description = "The club's id.")),
    responses(
        (status = 204, description = "You are a member."),
        (status = 400, description = "The club is private: accept an invitation to it instead."),
        (status = 403, description = "An admin has turned clubs off; the body is `clubs_disabled`."),
        (status = 404, description = "No club has that id, or it is a private club you aren't in or invited to."),
    ),
)]
pub(super) async fn join_club(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
) -> Response {
    no_content(db::clubs::join_club(&state.pool, viewer(&user), id).await)
}

/// Leave a club
///
/// Takes you out of the club. What you shared with it stays, under your name. The
/// owner can't leave until they hand the club to another member or delete it.
#[utoipa::path(
    post,
    path = "/api/clubs/{id}/leave",
    tag = "Clubs",
    params(("id" = i64, Path, description = "The club's id.")),
    responses(
        (status = 204, description = "You are no longer a member."),
        (status = 400, description = "You own the club."),
        (status = 403, description = "An admin has turned clubs off; the body is `clubs_disabled`."),
        (status = 404, description = "No club has that id, you aren't in it, or it is private and you can't see it."),
    ),
)]
pub(super) async fn leave_club(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
) -> Response {
    no_content(db::clubs::leave_club(&state.pool, viewer(&user), id).await)
}

/// Remove a member
///
/// Takes another reader out of the club. Only the club's owner or an admin can, and
/// the owner can't be removed.
#[utoipa::path(
    delete,
    path = "/api/clubs/{id}/members/{user_id}",
    tag = "Clubs",
    params(
        ("id" = i64, Path, description = "The club's id."),
        ("user_id" = i64, Path, description = "The member's user id."),
    ),
    responses(
        (status = 204, description = "They are no longer a member."),
        (status = 400, description = "They own the club."),
        (status = 403, description = "You don't own the club, or clubs are off (the body is then `clubs_disabled`)."),
        (status = 404, description = "No club has that id, it is private and you can't see it, or they aren't a member."),
    ),
)]
pub(super) async fn remove_member(
    user: AuthUser,
    State(state): State<AppState>,
    Path((id, member_id)): Path<(i64, i64)>,
) -> Response {
    no_content(db::clubs::remove_member(&state.pool, viewer(&user), id, member_id).await)
}

/// Hand over ownership
///
/// Makes another member the club's owner. The former owner stays a member. Only the
/// club's owner or an admin can.
#[utoipa::path(
    put,
    path = "/api/clubs/{id}/owner",
    tag = "Clubs",
    params(("id" = i64, Path, description = "The club's id.")),
    request_body = ClubUserRequest,
    responses(
        (status = 204, description = "They own the club."),
        (status = 400, description = "They aren't a member."),
        (status = 403, description = "You don't own the club, or clubs are off (the body is then `clubs_disabled`)."),
        (status = 404, description = "No club has that id, or it is a private club you aren't in or invited to."),
    ),
)]
pub(super) async fn transfer_ownership(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
    Json(req): Json<ClubUserRequest>,
) -> Response {
    no_content(db::clubs::transfer_ownership(&state.pool, viewer(&user), id, req.user_id).await)
}

/// Invite a reader
///
/// Invites another reader on the server to the club. They join only if they accept.
/// Any member can invite.
#[utoipa::path(
    post,
    path = "/api/clubs/{id}/invitations",
    tag = "Clubs",
    params(("id" = i64, Path, description = "The club's id.")),
    request_body = ClubUserRequest,
    responses(
        (status = 204, description = "They are invited."),
        (status = 400, description = "They are already in the club or already invited."),
        (status = 403, description = "You aren't a member, or clubs are off (the body is then `clubs_disabled`)."),
        (status = 404, description = "No club has that id, it is private and you can't see it, or no reader has that id."),
    ),
)]
pub(super) async fn invite(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
    Json(req): Json<ClubUserRequest>,
) -> Response {
    no_content(db::clubs::invite(&state.pool, viewer(&user), id, req.user_id).await)
}

/// Cancel an invitation
///
/// Withdraws an invitation the reader hasn't answered. Whoever sent it, the club's
/// owner or an admin can.
#[utoipa::path(
    delete,
    path = "/api/clubs/{id}/invitations/{user_id}",
    tag = "Clubs",
    params(
        ("id" = i64, Path, description = "The club's id."),
        ("user_id" = i64, Path, description = "The invited reader's user id."),
    ),
    responses(
        (status = 204, description = "The invitation is withdrawn."),
        (status = 403, description = "You didn't send it and don't own the club, or clubs are off (the body is then `clubs_disabled`)."),
        (status = 404, description = "No club has that id, it is private and you can't see it, or that reader has no invitation."),
    ),
)]
pub(super) async fn cancel_invitation(
    user: AuthUser,
    State(state): State<AppState>,
    Path((id, invitee_id)): Path<(i64, i64)>,
) -> Response {
    no_content(db::clubs::cancel_invitation(&state.pool, viewer(&user), id, invitee_id).await)
}

/// Find readers to invite
///
/// Readers on the server who aren't in the club or invited to it, matching `q` on
/// their name or username. Up to 20. Any member can search.
#[utoipa::path(
    get,
    path = "/api/clubs/{id}/invitable",
    tag = "Clubs",
    params(("id" = i64, Path, description = "The club's id."), InvitableQuery),
    responses(
        (status = 200, description = "Readers you could invite.", body = Vec<ClubPerson>),
        (status = 403, description = "You aren't a member, or clubs are off (the body is then `clubs_disabled`)."),
        (status = 404, description = "No club has that id, or it is a private club you aren't in or invited to."),
    ),
)]
pub(super) async fn invitable_users(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
    Query(q): Query<InvitableQuery>,
) -> Response {
    match db::clubs::invitable_users(&state.pool, viewer(&user), id, q.q.as_deref()).await {
        Ok(people) => Json(people).into_response(),
        Err(e) => map_err(e),
    }
}

/// List your invitations
///
/// The club invitations waiting for your answer, newest first.
#[utoipa::path(
    get,
    path = "/api/club-invitations",
    tag = "Clubs",
    responses(
        (status = 200, description = "Your pending invitations.", body = Vec<ClubInvitation>),
        (status = 403, description = "An admin has turned clubs off; the body is `clubs_disabled`."),
    ),
)]
pub(super) async fn my_invitations(user: AuthUser, State(state): State<AppState>) -> Response {
    match db::clubs::my_invitations(&state.pool, viewer(&user)).await {
        Ok(invitations) => Json(invitations).into_response(),
        Err(e) => map_err(e),
    }
}

/// Answer an invitation
///
/// Accepting makes you a member, and members see how far you are in the club's
/// current book. Declining removes the invitation. Either way it is gone after.
#[utoipa::path(
    post,
    path = "/api/club-invitations/{id}",
    tag = "Clubs",
    params(("id" = i64, Path, description = "The club's id.")),
    request_body = ClubInvitationAnswer,
    responses(
        (status = 204, description = "Your answer is saved."),
        (status = 403, description = "An admin has turned clubs off; the body is `clubs_disabled`."),
        (status = 404, description = "You have no invitation to that club."),
    ),
)]
pub(super) async fn answer_invitation(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
    Json(answer): Json<ClubInvitationAnswer>,
) -> Response {
    no_content(db::clubs::answer_invitation(&state.pool, viewer(&user), id, answer.accept).await)
}

/// Start a book
///
/// Makes the book the club's current book and takes it off up next. The library must
/// hold the book as a file, a physical copy or a wishlist entry. A club reads one book
/// at a time, so finish the current one first. Only the club's owner or an admin can.
#[utoipa::path(
    post,
    path = "/api/clubs/{id}/books",
    tag = "Clubs",
    params(("id" = i64, Path, description = "The club's id.")),
    request_body = ClubBookRequest,
    responses(
        (status = 204, description = "It is the club's current book."),
        (status = 400, description = "The club already has a current book, or the uuid is too long."),
        (status = 403, description = "You don't own the club, or clubs are off (the body is then `clubs_disabled`)."),
        (status = 404, description = "No club has that id, it is private and you can't see it, or the library holds no such book."),
    ),
)]
pub(super) async fn start_book(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
    Json(req): Json<ClubBookRequest>,
) -> Response {
    if let Some(resp) = uuid_too_long(&req.book_uuid) {
        return resp;
    }
    no_content(db::clubs::start_book(&state.pool, viewer(&user), id, &req.book_uuid).await)
}

/// Finish the current book
///
/// Moves the club's current book to its past books. The club has no current book until
/// the next is started. Only the club's owner or an admin can.
#[utoipa::path(
    post,
    path = "/api/clubs/{id}/books/finish",
    tag = "Clubs",
    params(("id" = i64, Path, description = "The club's id.")),
    responses(
        (status = 204, description = "The book is in the club's past books."),
        (status = 403, description = "You don't own the club, or clubs are off (the body is then `clubs_disabled`)."),
        (status = 404, description = "No club has that id, it is private and you can't see it, or it has no current book."),
    ),
)]
pub(super) async fn finish_book(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
) -> Response {
    no_content(db::clubs::finish_book(&state.pool, viewer(&user), id).await)
}

/// Suggest a book
///
/// Adds a book the library holds to the end of the club's up-next list, under your
/// name. A book is on the list at most once. Any member can suggest.
#[utoipa::path(
    post,
    path = "/api/clubs/{id}/suggestions",
    tag = "Clubs",
    params(("id" = i64, Path, description = "The club's id.")),
    request_body = ClubBookRequest,
    responses(
        (status = 204, description = "The book is on up next."),
        (status = 400, description = "It is already on up next, the club is reading it now, or the uuid is too long."),
        (status = 403, description = "You aren't a member, or clubs are off (the body is then `clubs_disabled`)."),
        (status = 404, description = "No club has that id, it is private and you can't see it, or the library holds no such book."),
    ),
)]
pub(super) async fn suggest_book(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
    Json(req): Json<ClubBookRequest>,
) -> Response {
    if let Some(resp) = uuid_too_long(&req.book_uuid) {
        return resp;
    }
    no_content(db::clubs::suggest_book(&state.pool, viewer(&user), id, &req.book_uuid).await)
}

/// Remove a suggestion
///
/// Takes a book off up next. A member can remove their own suggestions; the club's
/// owner or an admin can remove any.
#[utoipa::path(
    delete,
    path = "/api/clubs/{id}/suggestions/{uuid}",
    tag = "Clubs",
    params(
        ("id" = i64, Path, description = "The club's id."),
        ("uuid" = String, Path, description = "The book's uuid."),
    ),
    responses(
        (status = 204, description = "The book is off up next."),
        (status = 403, description = "Someone else suggested it and you don't own the club, or clubs are off (the body is then `clubs_disabled`)."),
        (status = 404, description = "No club has that id, it is private and you can't see it, or the book isn't on up next."),
    ),
)]
pub(super) async fn remove_suggestion(
    user: AuthUser,
    State(state): State<AppState>,
    Path((id, uuid)): Path<(i64, String)>,
) -> Response {
    if let Some(resp) = uuid_too_long(&uuid) {
        return resp;
    }
    no_content(db::clubs::remove_suggestion(&state.pool, viewer(&user), id, &uuid).await)
}

/// Reorder up next
///
/// Puts the up-next list in the order given, which must name every book on it exactly
/// once. Only the club's owner or an admin can.
#[utoipa::path(
    put,
    path = "/api/clubs/{id}/suggestions/order",
    tag = "Clubs",
    params(("id" = i64, Path, description = "The club's id.")),
    request_body = ReorderSuggestionsRequest,
    responses(
        (status = 204, description = "Up next is in the new order."),
        (status = 400, description = "The order leaves out a book on up next, names one twice or names one not on it."),
        (status = 403, description = "You don't own the club, or clubs are off (the body is then `clubs_disabled`)."),
        (status = 404, description = "No club has that id, it is private and you can't see it, or a uuid matches no book."),
    ),
)]
pub(super) async fn reorder_suggestions(
    user: AuthUser,
    State(state): State<AppState>,
    Path(id): Path<i64>,
    Json(req): Json<ReorderSuggestionsRequest>,
) -> Response {
    if let Err(msg) = req.validate() {
        return (StatusCode::BAD_REQUEST, msg).into_response();
    }
    no_content(
        db::clubs::reorder_suggestions(&state.pool, viewer(&user), id, &req.book_uuids).await,
    )
}

/// Check whether clubs are on
///
/// Whether readers may use book clubs. Needs an admin account.
#[utoipa::path(
    get,
    path = "/api/settings/clubs",
    tag = "Admin",
    responses(
        (status = 200, description = "Whether clubs are on.", body = ClubsStatus),
        (status = 403, description = "You aren't an admin."),
    ),
)]
pub(super) async fn get_clubs_setting(
    _admin: AdminUser,
    State(state): State<AppState>,
) -> Response {
    match db::clubs_enabled(&state.pool).await {
        Ok(enabled) => Json(ClubsStatus { enabled }).into_response(),
        Err(error) => internal("read clubs enabled", error),
    }
}

/// Turn clubs on or off
///
/// On is the default. Off hides clubs from every reader and every client and deletes
/// nothing, so turning them back on restores every club as it was. Needs an admin
/// account.
#[utoipa::path(
    post,
    path = "/api/settings/clubs",
    tag = "Admin",
    request_body = ClubsStatus,
    responses(
        (status = 204, description = "The setting is saved."),
        (status = 403, description = "You aren't an admin."),
    ),
)]
pub(super) async fn post_clubs_setting(
    _admin: AdminUser,
    State(state): State<AppState>,
    Json(status): Json<ClubsStatus>,
) -> Response {
    match db::set_clubs_enabled(&state.pool, status.enabled).await {
        Ok(()) => StatusCode::NO_CONTENT.into_response(),
        Err(error) => internal("set clubs enabled", error),
    }
}

fn viewer(user: &AuthUser) -> Viewer {
    Viewer {
        user_id: user.id,
        is_admin: user.is_admin,
    }
}

/// A 400 for a uuid no book could carry, before it reaches a lookup.
fn uuid_too_long(uuid: &str) -> Option<Response> {
    (uuid.len() > BOOK_UUID_MAX_LEN)
        .then(|| (StatusCode::BAD_REQUEST, "book uuid is too long").into_response())
}

fn no_content(result: Result<(), ClubError>) -> Response {
    match result {
        Ok(()) => StatusCode::NO_CONTENT.into_response(),
        Err(e) => map_err(e),
    }
}

/// Map a [`ClubError`] to its HTTP response.
fn map_err(e: ClubError) -> Response {
    match e {
        ClubError::NotFound(_) => (StatusCode::NOT_FOUND, e.to_string()).into_response(),
        ClubError::Forbidden => (StatusCode::FORBIDDEN, e.to_string()).into_response(),
        ClubError::Invalid(msg) => (StatusCode::BAD_REQUEST, msg).into_response(),
        ClubError::Disabled => (StatusCode::FORBIDDEN, CLUBS_DISABLED).into_response(),
        ClubError::Sqlx(e) => internal("club operation", e),
    }
}

#[cfg(test)]
mod tests;
