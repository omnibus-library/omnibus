//! Shared notes: a highlight's audience (only its author, one or more clubs,
//! or every reader), the place in the book the server stores when it is
//! shared, the one gating function every read of other readers' notes goes
//! through, and the quote-anchored note an assistant writes. Every rounding
//! here errs toward hiding (`.claude/rules/11-spoiler-boundary.md`): a note's
//! place rounds up, a reader's rounds down, and an unknown place unlocks
//! nothing. Audience writes never touch `updated_at`, so device sync never
//! sees them.

use crate::books::BooksError;
use crate::clubs::ClubError;

mod audience;
mod gating;
mod position;
mod quoted;

#[cfg(test)]
mod tests;

pub use audience::{apply_create_audience, set_audience, set_audience_bulk};
pub use gating::{book_shared_notes, book_shared_notes_on_screen, club_shared_notes};
pub use position::{note_position_bp, note_positions_bp, NoteAnchor, Screen, BOOK_END_BP};
pub use quoted::write_quoted_note;

/// Errors from the shared-notes data layer.
#[derive(Debug, thiserror::Error)]
pub enum SharedNoteError {
    /// No such book, highlight of yours, or club you can see.
    #[error("{0} not found")]
    NotFound(&'static str),
    /// The caller can see the club but isn't one of its members.
    #[error("only the club's members can do that")]
    Forbidden,
    /// The request breaks a sharing rule; the message says which.
    #[error("{0}")]
    Invalid(String),
    /// An admin has turned clubs off, so nothing can be shared with a club.
    #[error("clubs are turned off")]
    Disabled,
    #[error(transparent)]
    Sqlx(#[from] sqlx::Error),
}

impl From<BooksError> for SharedNoteError {
    fn from(e: BooksError) -> Self {
        match e {
            BooksError::Db(inner) => Self::Sqlx(inner),
            other => Self::Sqlx(sqlx::Error::Decode(other.to_string().into())),
        }
    }
}

impl From<ClubError> for SharedNoteError {
    fn from(e: ClubError) -> Self {
        match e {
            ClubError::NotFound(what) => Self::NotFound(what),
            ClubError::Forbidden => Self::Forbidden,
            ClubError::Invalid(msg) => Self::Invalid(msg),
            ClubError::Disabled => Self::Disabled,
            ClubError::Sqlx(inner) => Self::Sqlx(inner),
        }
    }
}
