//! Book club wire types for `/api/clubs*`, `/api/club-invitations*` and the
//! admin switch at `/api/settings/clubs`. A club is a small group of readers on
//! one server, open (anyone can find and join it) or private (members,
//! invitees and admins only); its one owner runs it. `ClubRole` is always the
//! caller's own relation to the club, so a client never works it out itself.

use serde::{Deserialize, Serialize};

use crate::EbookMetadata;

/// Max length of a club name, in characters.
pub const CLUB_NAME_MAX_LEN: usize = 80;

/// Max length of a club description, in characters.
pub const CLUB_DESCRIPTION_MAX_LEN: usize = 1000;

/// Max number of uuids `PUT /api/clubs/{id}/suggestions/order` takes.
pub const MAX_CLUB_SUGGESTIONS: usize = 500;

/// Max length of the `q` a reader search for an invitation takes, in characters.
pub const CLUB_INVITE_QUERY_MAX_LEN: usize = 100;

/// The body a club route answers with while an admin has turned clubs off, beside
/// a 403. Clients hide clubs when they see it.
pub const CLUBS_DISABLED: &str = "clubs_disabled";

/// Who can find a club. `open` clubs are listed to everyone and joined directly;
/// `private` clubs are seen only by their members, the readers invited to them and
/// admins.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
#[serde(rename_all = "snake_case")]
pub enum ClubVisibility {
    Open,
    #[default]
    Private,
}

impl ClubVisibility {
    /// Stable DB/wire token.
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Open => "open",
            Self::Private => "private",
        }
    }

    /// Parse a DB token; anything but `open` reads as private, the safer side.
    pub fn from_db(s: &str) -> Self {
        if s == "open" {
            Self::Open
        } else {
            Self::Private
        }
    }
}

/// Your relation to a club. `admin` means you are a server admin outside the club,
/// which gives you its owner's powers; `none` means an open club you haven't joined.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
#[serde(rename_all = "snake_case")]
pub enum ClubRole {
    Owner,
    Member,
    Invitee,
    Admin,
    None,
}

/// A reader as clubs show one.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct ClubPerson {
    pub user_id: i64,
    /// Their display name, or their username when they have none.
    pub name: String,
    /// Whether `GET /api/users/{user_id}/avatar` has an image to serve.
    pub has_avatar: bool,
}

/// A club as the Clubs page lists it.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct ClubSummary {
    pub id: i64,
    pub name: String,
    /// Empty when the club has none.
    pub description: String,
    pub visibility: ClubVisibility,
    pub owner: ClubPerson,
    pub member_count: i64,
    /// Your relation to the club.
    pub your_role: ClubRole,
    /// When the club was made, in Unix seconds.
    pub created_at: i64,
    /// The book the club is reading. Null between books. Its cover stands for the
    /// club; a club has no picture of its own.
    pub current_book: Option<ClubBook>,
    /// How many books the club has finished.
    pub books_read: i64,
    /// Where each member is in the current book. Empty unless you are a member and
    /// the club has a current book.
    pub progress: Vec<ClubMemberProgress>,
}

/// A book a club is reading or has read.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct ClubBook {
    /// The book, without its description or `book_files`. A book with no files, which
    /// the library knows from a physical copy or a wishlist, has empty `formats`.
    pub book: EbookMetadata,
    /// When the club started it, in Unix seconds.
    pub started_at: i64,
    /// When the club finished it, in Unix seconds. Null for the current book.
    pub finished_at: Option<i64>,
}

/// A book on a club's up-next list.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct ClubSuggestion {
    /// The book, without its description or `book_files`.
    pub book: EbookMetadata,
    /// Who suggested it. Null once that reader's account is gone.
    pub suggested_by: Option<ClubPerson>,
}

/// Where a member is in the club's current book.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
#[serde(rename_all = "snake_case")]
pub enum ClubReadingState {
    /// They have a position in the book; `percent` says how far.
    Reading,
    /// They marked the book read.
    Finished,
    /// No position is known: they may be reading a paper copy, or haven't started.
    NotTracked,
}

/// One member's place in the club's current book.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct ClubMemberProgress {
    pub user_id: i64,
    pub state: ClubReadingState,
    /// How far they are, as a whole-book percent from 0 to 100, from whichever format
    /// they are furthest in, rounded down. Null when no position is known.
    pub percent: Option<i64>,
    /// When they last moved their place in this book, in Unix seconds. Null when no
    /// position is known.
    pub last_read_at: Option<i64>,
}

/// One member of a club.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct ClubMember {
    #[serde(flatten)]
    pub person: ClubPerson,
    pub is_owner: bool,
    /// When they joined, in Unix seconds.
    pub joined_at: i64,
}

/// A reader invited to a club who hasn't answered yet.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct ClubPendingInvitation {
    #[serde(flatten)]
    pub person: ClubPerson,
    /// Who invited them. Null once that reader's account is gone.
    pub invited_by: Option<i64>,
    /// When they were invited, in Unix seconds.
    pub invited_at: i64,
}

/// One club in full: what the Clubs page lists, its members, and, for its members
/// and admins, the invitations still waiting for an answer.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct Club {
    #[serde(flatten)]
    pub summary: ClubSummary,
    /// Every member, the owner first, then in the order they joined.
    pub members: Vec<ClubMember>,
    /// Empty unless you are a member or an admin.
    pub invitations: Vec<ClubPendingInvitation>,
    /// The books the club has finished, the latest first.
    pub past_books: Vec<ClubBook>,
    /// The up-next list, in the owner's order.
    pub up_next: Vec<ClubSuggestion>,
}

/// An invitation waiting for your answer.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct ClubInvitation {
    pub club: ClubSummary,
    /// Who invited you. Null once that reader's account is gone.
    pub invited_by: Option<ClubPerson>,
    /// When you were invited, in Unix seconds.
    pub invited_at: i64,
}

/// The body of `POST /api/clubs`.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct CreateClubRequest {
    /// Up to 80 characters, not blank.
    pub name: String,
    /// Up to 1000 characters.
    #[serde(default)]
    pub description: Option<String>,
    /// Private when left out.
    #[serde(default)]
    pub visibility: ClubVisibility,
}

impl CreateClubRequest {
    /// Check the name and description limits.
    pub fn validate(&self) -> Result<(), String> {
        validate_name(&self.name)?;
        validate_description(self.description.as_deref())
    }
}

/// The body of `PATCH /api/clubs/{id}`: only the fields sent change.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct UpdateClubRequest {
    #[serde(default)]
    pub name: Option<String>,
    /// An empty string clears it.
    #[serde(default)]
    pub description: Option<String>,
    #[serde(default)]
    pub visibility: Option<ClubVisibility>,
}

impl UpdateClubRequest {
    /// Check the name and description limits on the fields sent.
    pub fn validate(&self) -> Result<(), String> {
        if let Some(name) = &self.name {
            validate_name(name)?;
        }
        validate_description(self.description.as_deref())
    }
}

/// Names one reader: who to invite, or who takes over the club.
#[derive(Debug, Clone, Copy, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct ClubUserRequest {
    pub user_id: i64,
}

/// Names one book: the one to start, or to suggest for up next.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct ClubBookRequest {
    /// The book's uuid.
    pub book_uuid: String,
}

/// The body of `PUT /api/clubs/{id}/suggestions/order`.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct ReorderSuggestionsRequest {
    /// Every book on the up-next list, by uuid, in the new order.
    pub book_uuids: Vec<String>,
}

impl ReorderSuggestionsRequest {
    /// Check the list's length and each uuid's.
    pub fn validate(&self) -> Result<(), String> {
        if self.book_uuids.len() > MAX_CLUB_SUGGESTIONS {
            return Err(format!("at most {MAX_CLUB_SUGGESTIONS} books"));
        }
        if self
            .book_uuids
            .iter()
            .any(|u| u.len() > crate::BOOK_UUID_MAX_LEN)
        {
            return Err("a book uuid is too long".into());
        }
        Ok(())
    }
}

/// Your answer to an invitation.
#[derive(Debug, Clone, Copy, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct ClubInvitationAnswer {
    /// True joins the club; false declines and removes the invitation.
    pub accept: bool,
}

/// Query parameters of `GET /api/clubs/{id}/invitable`.
#[derive(Debug, Clone, Default, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::IntoParams))]
#[cfg_attr(feature = "openapi", into_params(parameter_in = Query))]
pub struct InvitableQuery {
    /// Part of a reader's name or username, ignoring case. Leave it out to list
    /// everyone.
    pub q: Option<String>,
}

/// Whether book clubs are on. `GET /api/settings/clubs` returns it and
/// `POST /api/settings/clubs` takes it.
#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct ClubsStatus {
    pub enabled: bool,
}

fn validate_name(name: &str) -> Result<(), String> {
    let trimmed = name.trim();
    if trimmed.is_empty() {
        return Err("a club needs a name".into());
    }
    if trimmed.chars().count() > CLUB_NAME_MAX_LEN {
        return Err(format!(
            "a club name is at most {CLUB_NAME_MAX_LEN} characters"
        ));
    }
    Ok(())
}

fn validate_description(description: Option<&str>) -> Result<(), String> {
    match description {
        Some(d) if d.trim().chars().count() > CLUB_DESCRIPTION_MAX_LEN => Err(format!(
            "a club description is at most {CLUB_DESCRIPTION_MAX_LEN} characters"
        )),
        _ => Ok(()),
    }
}

#[cfg(test)]
mod tests;
