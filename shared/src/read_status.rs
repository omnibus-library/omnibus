//! Per-user reading-status wire types shared between web and mobile clients.
//! A book carries one [`ReadingStatus`] per user, worked out on the server from
//! the reader's reads of it ([`ReadingAttempt`]) and the Unread or Want to read
//! they last chose. [`ReadStatus`] is the older three-valued form, kept on the
//! wire for clients that decode a strict three-value enum; a missing stored row
//! reads as unread everywhere.

use serde::{Deserialize, Serialize};

mod attempt;
#[cfg(test)]
mod tests;

pub use attempt::*;

/// Longest read handle (`read_client_id`) a write may carry, in characters.
pub const READ_CLIENT_ID_MAX_LEN: usize = crate::highlight::CreateHighlight::CLIENT_ID_MAX_LEN;

/// Check an optional read handle: non-blank and at most [`READ_CLIENT_ID_MAX_LEN`]
/// characters. Shared by every write body that carries one.
pub fn validate_read_client_id(handle: Option<&str>) -> Result<(), String> {
    let Some(handle) = handle else {
        return Ok(());
    };
    if handle.trim().is_empty() {
        return Err("read_client_id must not be blank".into());
    }
    if handle.chars().count() > READ_CLIENT_ID_MAX_LEN {
        return Err(format!(
            "read_client_id exceeds {READ_CLIENT_ID_MAX_LEN} characters"
        ));
    }
    Ok(())
}

/// Where one user is with a book, in the three values older clients know. Newer
/// clients read `reading_status` instead.
#[derive(Debug, Clone, Copy, Default, Serialize, Deserialize, PartialEq, Eq)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
#[serde(rename_all = "lowercase")]
pub enum ReadStatus {
    /// Not started, or set back to unread; also sent for Want to read. A book with no
    /// status set is unread.
    #[default]
    Unread,
    /// Being read; also sent for Rereading and DNF.
    Reading,
    /// Read to the end.
    Finished,
}

impl ReadStatus {
    /// The lowercase token for this status.
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Unread => "unread",
            Self::Reading => "reading",
            Self::Finished => "finished",
        }
    }

    /// Parse a wire token; `None` if unrecognized. Named `from_str`
    /// for symmetry with `as_str` — not the fallible `FromStr` trait.
    #[allow(clippy::should_implement_trait)]
    pub fn from_str(s: &str) -> Option<Self> {
        Some(match s {
            "unread" => Self::Unread,
            "reading" => Self::Reading,
            "finished" => Self::Finished,
            _ => return None,
        })
    }

    /// Parse a stored `book_read_status.status`, which holds all six tokens, mapping the
    /// newer ones down; an unrecognized string reads as `Unread`.
    pub fn from_db(s: &str) -> Self {
        ReadingStatus::from_db(s).into()
    }
}

/// Where one user is with a book.
#[derive(Debug, Clone, Copy, Default, Serialize, Deserialize, PartialEq, Eq, Hash)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
#[serde(rename_all = "snake_case")]
pub enum ReadingStatus {
    /// Not started, or set back to unread. A book with no status set is unread.
    #[default]
    Unread,
    /// Not started, and on the reader's list to read.
    WantToRead,
    /// A read is open and the book has never been finished.
    Reading,
    /// A read is open and the book has been finished before.
    Rereading,
    /// The latest read ended at the end of the book.
    Finished,
    /// Did not finish: the latest read ended before the end.
    Dnf,
}

impl ReadingStatus {
    /// Every status, in the order the status menu lists them.
    pub const ALL: [Self; 6] = [
        Self::Unread,
        Self::WantToRead,
        Self::Reading,
        Self::Rereading,
        Self::Finished,
        Self::Dnf,
    ];

    /// The snake_case token stored in `book_read_status.status` and sent on the wire.
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Unread => "unread",
            Self::WantToRead => "want_to_read",
            Self::Reading => "reading",
            Self::Rereading => "rereading",
            Self::Finished => "finished",
            Self::Dnf => "dnf",
        }
    }

    /// Parse a stored or wire token; `None` if unrecognized. Named `from_str`
    /// for symmetry with `as_str` — not the fallible `FromStr` trait.
    #[allow(clippy::should_implement_trait)]
    pub fn from_str(s: &str) -> Option<Self> {
        Self::ALL.into_iter().find(|v| v.as_str() == s)
    }

    /// Parse a column value, defaulting unrecognized strings to `Unread` (fail-open
    /// matches the column's CHECK and the "missing row = unread" convention).
    pub fn from_db(s: &str) -> Self {
        Self::from_str(s).unwrap_or(Self::Unread)
    }

    /// Whether a read is open in this status.
    pub fn is_open(self) -> bool {
        matches!(self, Self::Reading | Self::Rereading)
    }
}

impl From<ReadingStatus> for ReadStatus {
    fn from(s: ReadingStatus) -> Self {
        match s {
            ReadingStatus::Unread | ReadingStatus::WantToRead => Self::Unread,
            ReadingStatus::Reading | ReadingStatus::Rereading | ReadingStatus::Dnf => Self::Reading,
            ReadingStatus::Finished => Self::Finished,
        }
    }
}

impl From<ReadStatus> for ReadingStatus {
    fn from(s: ReadStatus) -> Self {
        match s {
            ReadStatus::Unread => Self::Unread,
            ReadStatus::Reading => Self::Reading,
            ReadStatus::Finished => Self::Finished,
        }
    }
}

/// The read status `PUT /api/read-status` sets for you on a book. Send `status`,
/// `reading_status` or both; `reading_status` wins.
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct SetReadStatus {
    pub book_uuid: String,
    /// The status in the three values older clients know. Ignored when `reading_status`
    /// is sent.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub status: Option<ReadStatus>,
    /// The status to choose. The stored status may differ: choosing `reading` on a
    /// finished book gives `rereading`, and `rereading` on a book never finished gives
    /// `reading`.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reading_status: Option<ReadingStatus>,
    /// The device's handle for the read this choice opens, up to 64 characters, so a
    /// later `DELETE /api/reads/client/{client_id}` can name it before the device knows
    /// its id. Stored only on a read this write opens. A handle already used, or
    /// deleted, opens no read; the rest of the choice still applies.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub read_client_id: Option<String>,
    /// When the reader made the choice, in Unix seconds; a time in the future counts as
    /// now. Left out, the server uses the time the request arrives. A finish made offline
    /// sends it so the read keeps its real end time.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub at: Option<i64>,
}

impl SetReadStatus {
    /// A choice of `status` on `book_uuid`, sending both status fields and nothing else.
    pub fn new(book_uuid: impl Into<String>, status: ReadingStatus) -> Self {
        Self {
            book_uuid: book_uuid.into(),
            status: Some(status.into()),
            reading_status: Some(status),
            read_client_id: None,
            at: None,
        }
    }

    /// A choice an older client would send: the three-valued `status` alone.
    pub fn legacy(book_uuid: impl Into<String>, status: ReadStatus) -> Self {
        Self {
            book_uuid: book_uuid.into(),
            status: Some(status),
            reading_status: None,
            read_client_id: None,
            at: None,
        }
    }

    /// The status this body chooses: `reading_status` when sent, else `status`.
    pub fn resolved(&self) -> ReadingStatus {
        self.reading_status
            .or(self.status.map(Into::into))
            .unwrap_or_default()
    }

    /// Reject an empty or oversized `book_uuid`, a body with neither status field, a
    /// bad `read_client_id` and a negative `at`. Handlers translate `Err(_)` into 400.
    pub fn validate(&self) -> Result<(), String> {
        if self.book_uuid.trim().is_empty() {
            return Err("book_uuid is required".into());
        }
        if self.book_uuid.len() > crate::BOOK_UUID_MAX_LEN {
            return Err(format!(
                "book uuid must be ≤ {} bytes",
                crate::BOOK_UUID_MAX_LEN
            ));
        }
        if self.status.is_none() && self.reading_status.is_none() {
            return Err("status or reading_status is required".into());
        }
        if self.at.is_some_and(|at| at < 0) {
            return Err("at must be non-negative".into());
        }
        validate_read_client_id(self.read_client_id.as_deref())
    }
}

/// Your read status for a book, as the server stores it.
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct ReadStatusRecord {
    pub book_uuid: String,
    /// The status in the three values older clients know: Want to read is `unread`,
    /// Rereading and DNF are `reading`.
    pub status: ReadStatus,
    /// The full status, worked out from your reads.
    #[serde(default)]
    pub reading_status: ReadingStatus,
    /// When the status last changed, in Unix seconds.
    pub updated_at: i64,
    // Absent only on a value a client built itself.
    /// The same moment as `updated_at`, as an ISO 8601 string in UTC.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub updated_at_iso: Option<String>,
    /// When the latest finished read ended, in Unix seconds. Absent unless the status is
    /// `finished`, or when that time isn't known.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub finished_at: Option<i64>,
    /// When the open read started, in Unix seconds. Absent unless the status is
    /// `reading` or `rereading`, or when that time isn't known.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub started_at: Option<i64>,
    /// When the latest DNF read ended, in Unix seconds. Absent unless the status is
    /// `dnf`, or when that time isn't known.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub stopped_at: Option<i64>,
    /// How many reads the book has: open, finished and DNF.
    #[serde(default)]
    pub read_count: i64,
    /// Whether any of your reads finished, whatever the status is now.
    #[serde(default)]
    pub has_finished_read: bool,
    /// The `unread` or `want_to_read` you last chose. It is the status once no read is
    /// open, unless a read closed after you chose it. Absent when you never chose one.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub chosen: Option<ReadingStatus>,
    /// When you chose `chosen`, in Unix seconds.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub chosen_at: Option<i64>,
}

impl ReadStatusRecord {
    /// Fill [`Self::updated_at_iso`] from the epoch already on the record.
    #[must_use]
    pub fn with_iso(mut self) -> Self {
        self.updated_at_iso = Some(crate::to_iso8601(self.updated_at));
        self
    }
}
