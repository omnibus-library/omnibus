//! One read of a book: the wire form of a `reading_attempts` row, as the reading
//! log and MCP list them, with how it ended and where it came from.

use serde::{Deserialize, Serialize};

/// How a read ended, or that it hasn't.
#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq, Hash)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
#[serde(rename_all = "snake_case")]
pub enum ReadOutcome {
    /// Still being read.
    Open,
    /// Read to the end.
    Finished,
    /// Did not finish: stopped before the end.
    Dnf,
}

impl ReadOutcome {
    /// The snake_case token, as stored in `reading_attempts.outcome` (where open is NULL).
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Open => "open",
            Self::Finished => "finished",
            Self::Dnf => "dnf",
        }
    }

    /// The outcome a stored `reading_attempts.outcome` names: NULL is open, and an
    /// unrecognized token reads as DNF, the outcome that claims the least.
    pub fn from_db(s: Option<&str>) -> Self {
        match s {
            None => Self::Open,
            Some("finished") => Self::Finished,
            Some(_) => Self::Dnf,
        }
    }
}

/// What recorded a read.
#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq, Hash)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
#[serde(rename_all = "snake_case")]
pub enum ReadOrigin {
    /// A status the reader chose.
    Manual,
    /// Reading in the web app.
    Web,
    /// Reading in the iOS app.
    Ios,
    /// A Kobo e-reader.
    Kobo,
    /// KOReader through the Omnibus plugin.
    Koreader,
    /// KOReader through its built-in progress sync.
    Kosync,
    /// Carried over from the status the book had before reads were recorded.
    Migration,
    /// Created while merging two books.
    Merge,
}

impl ReadOrigin {
    /// The snake_case token stored in `reading_attempts.origin`.
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Manual => "manual",
            Self::Web => "web",
            Self::Ios => "ios",
            Self::Kobo => "kobo",
            Self::Koreader => "koreader",
            Self::Kosync => "kosync",
            Self::Migration => "migration",
            Self::Merge => "merge",
        }
    }

    /// Parse a stored token, reading an unrecognized one as `Manual`.
    pub fn from_db(s: &str) -> Self {
        [
            Self::Manual,
            Self::Web,
            Self::Ios,
            Self::Kobo,
            Self::Koreader,
            Self::Kosync,
            Self::Migration,
            Self::Merge,
        ]
        .into_iter()
        .find(|o| o.as_str() == s)
        .unwrap_or(Self::Manual)
    }
}

/// One of your reads of a book, from `GET /api/read-status/{uuid}/reads`.
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct ReadingAttempt {
    /// The read's id, which `DELETE /api/reads/{id}` and `GET /api/reads/{id}/sessions`
    /// take.
    pub id: i64,
    /// The handle the device that opened the read gave it, if any.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub client_id: Option<String>,
    /// The read's place among your reads of the book, 1 for the oldest. Reads are ordered
    /// by start, or by end when the start isn't known. Numbers close up after a delete.
    pub number: i64,
    /// When the read started, in Unix seconds. Absent when it isn't known.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub started_at: Option<i64>,
    /// When the read ended, in Unix seconds. Absent while it is open, or when it isn't
    /// known.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub ended_at: Option<i64>,
    pub outcome: ReadOutcome,
    /// The furthest whole-book percent reached during the read, from 0 to 100. Absent
    /// when no position was recorded in it.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub furthest_percent: Option<i64>,
    /// Seconds of reading and listening recorded in the read's sessions.
    pub seconds: i64,
    pub origin: ReadOrigin,
    // Absent only on a value a client built itself.
    /// The same moment as `started_at`, as an ISO 8601 string in UTC.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub started_at_iso: Option<String>,
    // Absent only on a value a client built itself.
    /// The same moment as `ended_at`, as an ISO 8601 string in UTC.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub ended_at_iso: Option<String>,
}

impl ReadingAttempt {
    /// Fill the ISO siblings from the epochs already on the read.
    #[must_use]
    pub fn with_iso(mut self) -> Self {
        self.started_at_iso = crate::to_iso8601_opt(self.started_at);
        self.ended_at_iso = crate::to_iso8601_opt(self.ended_at);
        self
    }
}
