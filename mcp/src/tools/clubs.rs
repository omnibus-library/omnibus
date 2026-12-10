//! The book club tool family: read the signed-in user's clubs, a club's
//! members, books and progress, and the shared notes they have unlocked; and
//! act as a member on their behalf — join, leave, answer an invitation,
//! suggest a book or withdraw their suggestion, share their highlights, and
//! write a note on a quoted passage. Owner and admin powers have no tool on
//! purpose. Every tool wraps one REST route, so club visibility and spoiler
//! gating are the server's, not re-implemented here; the two sharing tools
//! refuse without `confirm`.

use reqwest::Method;
use rmcp::handler::server::wrapper::Parameters;
use rmcp::{tool, tool_router, ErrorData, Json};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};

use omnibus_shared::{
    Club, ClubInvitation, ClubSummary, Highlight, HighlightColor, NoteAudience, SharedNotes,
    CLUBS_DISABLED,
};

use crate::client::ClientError;
use crate::server::OmnibusMcp;

/// The user's clubs, the invitations waiting for them, and open clubs they could join.
#[derive(Debug, Serialize, JsonSchema)]
pub struct ClubList {
    pub clubs: Vec<ClubSummary>,
    pub invitations: Vec<ClubInvitation>,
    pub open_clubs: Vec<ClubSummary>,
}

/// Names one club.
#[derive(Debug, Deserialize, JsonSchema)]
pub struct ClubRef {
    /// The club's id, from list_clubs.
    pub club_id: i64,
}

/// Names one book.
#[derive(Debug, Deserialize, JsonSchema)]
pub struct NotesBookRef {
    /// The book's uuid, from the listing and search tools.
    pub uuid: String,
}

/// An answer to an invitation.
#[derive(Debug, Deserialize, JsonSchema)]
pub struct AnswerInvitationParams {
    /// The club's id, from the invitations list_clubs returns.
    pub club_id: i64,
    /// True joins the club; false declines.
    pub accept: bool,
}

/// A book to suggest for a club's up-next list.
#[derive(Debug, Deserialize, JsonSchema)]
pub struct SuggestBookParams {
    pub club_id: i64,
    /// The book's uuid. The library must hold it as a file, a physical copy or a
    /// wishlist entry.
    pub book_uuid: String,
}

/// One of the user's suggestions to take back off a club's up-next list.
#[derive(Debug, Deserialize, JsonSchema)]
pub struct RemoveSuggestionParams {
    pub club_id: i64,
    /// The suggested book's uuid, from get_club's up-next list.
    pub book_uuid: String,
}

/// Who should see a set of the user's highlights.
#[derive(Debug, Deserialize, JsonSchema)]
pub struct ShareHighlightsParams {
    /// The user's own highlight ids, from book_highlights (up to 1,000).
    pub highlight_ids: Vec<i64>,
    /// Exactly one of `private` (only the user), `club` (the clubs in club_ids), or
    /// `everyone` on the server. `everyone` already reaches every club member, so it
    /// never combines with clubs.
    pub audience: NoteAudience,
    /// The clubs, when audience is `club`: one or more (up to 100), each one the user
    /// is in that is reading or has read the book. A club every one of the highlights
    /// is already shared with stays allowed after the user leaves it. One that fails
    /// refuses the whole call. This replaces the highlights' clubs, so list every
    /// club they should keep. Leave empty for `private` and `everyone`.
    #[serde(default)]
    pub club_ids: Vec<i64>,
    /// Must be `true` for any audience but `private`, and only after the user approved
    /// sharing these highlights with that audience.
    #[serde(default)]
    pub confirm: bool,
}

/// A note on a passage quoted from an EPUB.
#[derive(Debug, Deserialize, JsonSchema)]
pub struct WriteSharedNoteParams {
    /// The book's uuid.
    pub book_uuid: String,
    /// The spine document holding the passage, from list_chapters.
    pub spine_index: i64,
    /// The passage exactly as read_chapter_text gave it (up to 2,000 characters). It
    /// must occur exactly once in that spine document; quote more if it repeats.
    pub quote: String,
    /// The note, as Markdown (up to 4,096 characters).
    pub note: String,
    /// Amber when left out.
    pub color: Option<HighlightColor>,
    /// Exactly one of `private`, `club` (the clubs in club_ids), or `everyone`, which
    /// never combines with clubs.
    pub audience: NoteAudience,
    /// The clubs, when audience is `club`: one or more (up to 100), each one the user
    /// is in that is reading or has read the book. Leave empty otherwise.
    #[serde(default)]
    pub club_ids: Vec<i64>,
    /// Must be `true` for any audience but `private`, and only after the user approved
    /// the note's exact text and audience.
    #[serde(default)]
    pub confirm: bool,
}

/// Acknowledgement for a club write the server answers with no content.
#[derive(Debug, Serialize, JsonSchema)]
pub struct ClubAck {
    /// Always `true`: an unsuccessful write is a tool error instead.
    pub done: bool,
}

/// Turn a club or note failure into an error the model can act on: the
/// switch-off answer is named, other 4xx carry the server's own message.
fn club_error(e: ClientError) -> ErrorData {
    match &e {
        ClientError::WriteStatus {
            status: 403,
            message,
            ..
        } if message.trim() == CLUBS_DISABLED => ErrorData::invalid_params(
            "an admin has turned book clubs off on this server".to_string(),
            None,
        ),
        ClientError::WriteStatus {
            status: status @ (400 | 403 | 404),
            message,
            ..
        } => ErrorData::invalid_params(format!("HTTP {status}: {message}"), None),
        // A read's error carries no body, so a 403 is either rule.
        ClientError::Status { status: 403, .. } => ErrorData::invalid_params(
            "forbidden: the user isn't a member of that club, or an admin has turned \
             book clubs off"
                .to_string(),
            None,
        ),
        ClientError::Status { status: 404, .. } => ErrorData::invalid_params(
            "not found: no such club or book, or a private club the user can't see".to_string(),
            None,
        ),
        _ => e.into(),
    }
}

/// Refuse a sharing write that would reach anyone but the user, until confirmed.
fn require_confirm(audience: NoteAudience, confirm: bool, what: &str) -> Result<(), ErrorData> {
    if audience == NoteAudience::Private || confirm {
        return Ok(());
    }
    Err(ErrorData::invalid_params(
        format!(
            "refusing to share: {what} would be visible to others. Show the user exactly \
             what will be shared and with whom, and call again with confirm: true only \
             after they approve."
        ),
        None,
    ))
}

#[tool_router(router = club_tools, vis = "pub(crate)")]
impl OmnibusMcp {
    #[tool(
        description = "List the signed-in user's book clubs (with each club's current book and, for members, where every member is in it), the club invitations waiting for their answer, and open clubs they could join. Private clubs the user isn't in or invited to never appear."
    )]
    pub async fn list_clubs(&self) -> Result<Json<ClubList>, ErrorData> {
        let clubs = self
            .client
            .get_json("/api/clubs", &[])
            .await
            .map_err(club_error)?;
        let invitations = self
            .client
            .get_json("/api/club-invitations", &[])
            .await
            .map_err(club_error)?;
        let open_clubs = self
            .client
            .get_json("/api/clubs/browse", &[])
            .await
            .map_err(club_error)?;
        Ok(Json(ClubList {
            clubs,
            invitations,
            open_clubs,
        }))
    }

    #[tool(
        description = "Read one club: name, description, visibility, owner, the user's role, members, the current book with each member's progress in it (percent read from their furthest format, Finished, or not tracked, and when they last read), past books, and the up-next list in order."
    )]
    pub async fn get_club(
        &self,
        Parameters(p): Parameters<ClubRef>,
    ) -> Result<Json<Club>, ErrorData> {
        let path = format!("/api/clubs/{}", p.club_id);
        let club: Club = self.client.get_json(&path, &[]).await.map_err(club_error)?;
        Ok(Json(club))
    }

    #[tool(
        description = "Other readers' notes on a book that the signed-in user has unlocked (shared with everyone, or with any club they're in, and placed at or before their furthest position), in book order, plus locked_count for notes still ahead of them. Never reveal or hint at what a locked note says: the count is all there is."
    )]
    pub async fn book_shared_notes(
        &self,
        Parameters(p): Parameters<NotesBookRef>,
    ) -> Result<Json<SharedNotes>, ErrorData> {
        let uuid = crate::tools::path_segment(&p.uuid, "uuid")?;
        let path = format!("/api/books/{uuid}/shared-notes");
        let notes = self.client.get_json(&path, &[]).await.map_err(club_error)?;
        Ok(Json(notes))
    }

    #[tool(
        description = "Other members' notes shared with one club (possibly among other clubs) on its current book, unlocked the same way as book_shared_notes, plus locked_count. Each note's clubs lists only clubs the user is in. Members only."
    )]
    pub async fn club_shared_notes(
        &self,
        Parameters(p): Parameters<ClubRef>,
    ) -> Result<Json<SharedNotes>, ErrorData> {
        let path = format!("/api/clubs/{}/notes", p.club_id);
        let notes = self.client.get_json(&path, &[]).await.map_err(club_error)?;
        Ok(Json(notes))
    }

    #[tool(
        description = "Join an open club for the user. Joining shares the user's progress on the club's current book with its members; tell them so before joining. A private club takes an invitation instead (answer_club_invitation)."
    )]
    pub async fn join_club(
        &self,
        Parameters(p): Parameters<ClubRef>,
    ) -> Result<Json<ClubAck>, ErrorData> {
        let path = format!("/api/clubs/{}/join", p.club_id);
        self.post_no_content(&path, None).await
    }

    #[tool(
        description = "Take the user out of a club. Notes they shared with it stay, under their name, and its remaining members still see them; the user stops seeing the club's notes. The owner can't leave; point them to the app to hand ownership on or delete the club."
    )]
    pub async fn leave_club(
        &self,
        Parameters(p): Parameters<ClubRef>,
    ) -> Result<Json<ClubAck>, ErrorData> {
        let path = format!("/api/clubs/{}/leave", p.club_id);
        self.post_no_content(&path, None).await
    }

    #[tool(
        description = "Accept or decline one of the user's club invitations. Accepting makes them a member and shares their progress on the club's current book with its members; tell them so before accepting."
    )]
    pub async fn answer_club_invitation(
        &self,
        Parameters(p): Parameters<AnswerInvitationParams>,
    ) -> Result<Json<ClubAck>, ErrorData> {
        let path = format!("/api/club-invitations/{}", p.club_id);
        let body = serde_json::json!({ "accept": p.accept });
        self.post_no_content(&path, Some(&body)).await
    }

    #[tool(
        description = "Add a library book to a club's up-next list as the user's suggestion. A book is on the list at most once. Starting books, finishing them and ordering the list are the owner's, in the app."
    )]
    pub async fn suggest_club_book(
        &self,
        Parameters(p): Parameters<SuggestBookParams>,
    ) -> Result<Json<ClubAck>, ErrorData> {
        let path = format!("/api/clubs/{}/suggestions", p.club_id);
        let body = serde_json::json!({ "book_uuid": p.book_uuid });
        self.post_no_content(&path, Some(&body)).await
    }

    #[tool(
        description = "Take a book the user suggested back off a club's up-next list. Use it only for the user's own suggestions: removing someone else's is the owner's, in the app, and the server refuses it for a member."
    )]
    pub async fn remove_club_suggestion(
        &self,
        Parameters(p): Parameters<RemoveSuggestionParams>,
    ) -> Result<Json<ClubAck>, ErrorData> {
        let uuid = crate::tools::path_segment(&p.book_uuid, "book_uuid")?;
        let path = format!("/api/clubs/{}/suggestions/{uuid}", p.club_id);
        self.client
            .write_no_content::<()>(Method::DELETE, &path, None)
            .await
            .map_err(club_error)?;
        Ok(Json(ClubAck { done: true }))
    }

    #[tool(
        description = "Set who can see some of the user's own highlights, by the ids book_highlights returns; its audience and clubs show who each one is shared with now. The audience is exactly one of: private (only them), club with one or more clubs in club_ids (several at once is fine; each must be one they're in that is reading or has read the book, and one that isn't refuses the whole call), or everyone on the server, which never combines with clubs. The call replaces each highlight's audience, so to add a club, send it with the clubs they already have. EPUB highlights only; highlights a Kobo or KOReader made can be shared too, and the devices see no change. Others see a shared note only once they have read past it. Requires confirm: true for any audience but private, set only after the user approved exactly which highlights go to whom."
    )]
    pub async fn share_highlights(
        &self,
        Parameters(p): Parameters<ShareHighlightsParams>,
    ) -> Result<Json<ClubAck>, ErrorData> {
        require_confirm(p.audience, p.confirm, "these highlights")?;
        let body = serde_json::json!({
            "highlight_ids": p.highlight_ids,
            "audience": p.audience,
            "club_ids": p.club_ids,
        });
        self.client
            .write_no_content(Method::PUT, "/api/highlights/audience", Some(&body))
            .await
            .map_err(club_error)?;
        Ok(Json(ClubAck { done: true }))
    }

    #[tool(
        description = "Write a new note for the user on a passage of an EPUB, named by quoting it: the server finds the quote in the given spine document and anchors the note there, refusing a quote it finds zero times or more than once. The note is saved as the user's highlight and labelled everywhere as written by their assistant. It can be private, shared with one or more of the user's clubs reading or having read the book (club_ids), or shared with everyone, which never combines with clubs. Draft the note and show it to the user first; requires confirm: true for any audience but private, set only after they approved its text and audience."
    )]
    pub async fn write_shared_note(
        &self,
        Parameters(p): Parameters<WriteSharedNoteParams>,
    ) -> Result<Json<Highlight>, ErrorData> {
        require_confirm(p.audience, p.confirm, "this note")?;
        let uuid = crate::tools::path_segment(&p.book_uuid, "book_uuid")?;
        let path = format!("/api/books/{uuid}/notes/quoted");
        let body = serde_json::json!({
            "spine_index": p.spine_index,
            "quote": p.quote,
            "note": p.note,
            "color": p.color,
            "audience": p.audience,
            "club_ids": p.club_ids,
        });
        let highlight: Highlight = self
            .client
            .write_json(Method::POST, &path, Some(&body))
            .await
            .map_err(club_error)?;
        Ok(Json(highlight))
    }
}

impl OmnibusMcp {
    async fn post_no_content(
        &self,
        path: &str,
        body: Option<&serde_json::Value>,
    ) -> Result<Json<ClubAck>, ErrorData> {
        self.client
            .write_no_content(Method::POST, path, body)
            .await
            .map_err(club_error)?;
        Ok(Json(ClubAck { done: true }))
    }
}
