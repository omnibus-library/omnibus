//! Book clubs data layer: clubs, members, invitations and ownership. Every
//! function that touches one club resolves the caller's access through
//! [`access::resolve`] first, so the private-club rule, the admin override and
//! the `clubs_enabled` switch hold identically for the REST routes and MCP.
//! A private club an outsider can't see answers [`ClubError::NotFound`], the
//! same as a club that doesn't exist, so private clubs can't be probed.

use crate::settings::SettingsError;

mod access;
mod books;
mod invitations;
mod progress;
mod read;
mod write;

#[cfg(test)]
mod tests;

pub use access::{ensure_enabled, resolve, ClubAccess};
pub use books::{
    current_book_uuid, finish_book, remove_suggestion, reorder_suggestions, start_book,
    suggest_book,
};
pub use invitations::{answer_invitation, cancel_invitation, invite, my_invitations};
pub use progress::member_progress;
pub use read::{get_club, invitable_users, list_my_clubs, list_open_clubs};
pub use write::{
    create_club, delete_club, join_club, leave_club, remove_member, transfer_ownership, update_club,
};

/// Errors from the clubs data layer.
#[derive(Debug, thiserror::Error)]
pub enum ClubError {
    /// No such club, or a private club the caller can't see; or the named
    /// reader, member or invitation doesn't exist.
    #[error("{0} not found")]
    NotFound(&'static str),
    /// The caller can see the club but lacks the power to do this.
    #[error("you can't do that in this club")]
    Forbidden,
    /// The request breaks a club rule; the message says which.
    #[error("{0}")]
    Invalid(String),
    /// An admin has turned clubs off.
    #[error("clubs are turned off")]
    Disabled,
    #[error(transparent)]
    Sqlx(#[from] sqlx::Error),
}

impl From<SettingsError> for ClubError {
    fn from(e: SettingsError) -> Self {
        match e {
            SettingsError::Db(inner) => Self::Sqlx(inner),
            // Reading a switch never validates or parses JSON; fold defensively.
            other => Self::Sqlx(sqlx::Error::Decode(other.to_string().into())),
        }
    }
}
