//! Shared-note wire types: who can see a highlight (its audience), the bodies
//! that set it, and the notes other readers shared, as a reader may see them.
//! A shared note unlocks for a reader once their own furthest place in the
//! book reaches the note's; until then it is only counted.

use serde::{Deserialize, Serialize};

use crate::{ClubPerson, HighlightColor, UpdateHighlightNote};

/// Max length of the quote an assistant-written note anchors on, in characters.
pub const QUOTE_MAX_LEN: usize = 2_000;

/// Max highlights one bulk audience change takes.
pub const MAX_AUDIENCE_HIGHLIGHTS: usize = 1_000;

/// Max distinct clubs one audience names.
pub const MAX_AUDIENCE_CLUBS: usize = 100;

/// Who can see a highlight: only you, one or more clubs you're in, or every reader
/// on the server. `everyone` and `private` never combine with clubs.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
#[serde(rename_all = "snake_case")]
pub enum NoteAudience {
    #[default]
    Private,
    Club,
    Everyone,
}

impl NoteAudience {
    /// Stable DB/wire token.
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Private => "private",
            Self::Club => "club",
            Self::Everyone => "everyone",
        }
    }

    /// Parse a DB token; anything unknown reads as private, the safer side.
    pub fn from_db(s: &str) -> Self {
        match s {
            "club" => Self::Club,
            "everyone" => Self::Everyone,
            _ => Self::Private,
        }
    }
}

/// Whose shared highlights the EPUB reader marks on the page. It never changes what
/// the book page or a club's page lists.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[serde(rename_all = "snake_case")]
pub enum OthersHighlights {
    /// None are marked.
    None,
    /// Those shared with a book club you're in.
    Clubs,
    /// Those shared with a book club you're in, or with every reader.
    #[default]
    Everyone,
}

impl OthersHighlights {
    /// Stable DB/wire token.
    pub fn as_str(self) -> &'static str {
        match self {
            Self::None => "none",
            Self::Clubs => "clubs",
            Self::Everyone => "everyone",
        }
    }

    /// Parse a DB token; anything unknown reads as the default.
    pub fn from_db(s: &str) -> Self {
        match s {
            "none" => Self::None,
            "clubs" => Self::Clubs,
            _ => Self::Everyone,
        }
    }
}

/// An audience to give a highlight.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct SetAudience {
    pub audience: NoteAudience,
    /// The clubs, when `audience` is `club`: at least one and at most 100, each one
    /// you're in that is reading the book now or has read it. A club the highlight is
    /// already shared with stays allowed after you leave it. Repeats count once.
    /// Ignored, and dropped, for `private` and `everyone`, which never combine with
    /// clubs.
    #[serde(default)]
    pub club_ids: Vec<i64>,
}

impl SetAudience {
    /// A club audience must name at least one club, and not too many.
    pub fn validate(&self) -> Result<(), String> {
        if self.audience != NoteAudience::Club {
            return Ok(());
        }
        let clubs = self.clubs();
        if clubs.is_empty() {
            return Err("a club audience needs at least one id in club_ids".into());
        }
        if clubs.len() > MAX_AUDIENCE_CLUBS {
            return Err(format!("at most {MAX_AUDIENCE_CLUBS} clubs"));
        }
        Ok(())
    }

    /// The clubs this audience shares with, sorted and de-duplicated; none unless
    /// `audience` is `club`.
    pub fn clubs(&self) -> Vec<i64> {
        if self.audience != NoteAudience::Club {
            return Vec::new();
        }
        let mut ids = self.club_ids.clone();
        ids.sort_unstable();
        ids.dedup();
        ids
    }
}

/// The body of `PUT /api/highlights/audience`: one audience for several of your
/// highlights at once.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct BulkSetAudience {
    /// Your highlights' ids, up to 1,000.
    pub highlight_ids: Vec<i64>,
    pub audience: NoteAudience,
    /// The clubs, when `audience` is `club`, under the same rules as
    /// `PUT /api/highlights/{id}/audience`.
    #[serde(default)]
    pub club_ids: Vec<i64>,
}

impl BulkSetAudience {
    /// The audience this sets.
    pub fn target(&self) -> SetAudience {
        SetAudience {
            audience: self.audience,
            club_ids: self.club_ids.clone(),
        }
    }

    /// Check the id count and the audience.
    pub fn validate(&self) -> Result<(), String> {
        if self.highlight_ids.is_empty() {
            return Err("name at least one highlight".into());
        }
        if self.highlight_ids.len() > MAX_AUDIENCE_HIGHLIGHTS {
            return Err(format!("at most {MAX_AUDIENCE_HIGHLIGHTS} highlights"));
        }
        self.target().validate()
    }
}

/// A club a note is shared with.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct NoteClub {
    pub id: i64,
    pub name: String,
}

/// Another reader's highlight shared with you, unlocked because you have read past it.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct SharedNote {
    /// The highlight's id.
    pub id: i64,
    pub book_uuid: String,
    pub author: ClubPerson,
    /// Whether the author's assistant wrote it for them.
    pub by_assistant: bool,
    pub audience: NoteAudience,
    /// The clubs it is shared with that you are in, by name; empty unless `audience`
    /// is `club`. Clubs of the author's you aren't in are never listed.
    pub clubs: Vec<NoteClub>,
    pub color: HighlightColor,
    /// The highlighted passage.
    pub text: Option<String>,
    /// The author's note on it, as Markdown. Null when they wrote none.
    pub note: Option<String>,
    /// `note` rendered to HTML, with unsafe markup removed.
    pub note_html: Option<String>,
    /// The passage's stored EPUB CFI, usually a range, in the file its author read. It
    /// places the highlight in an EPUB reader; check that the text there matches `text`
    /// first, since another file of the book can hold other words. Null when none was
    /// recorded.
    #[serde(default)]
    pub epub_cfi_range: Option<String>,
    /// The spine document it is in, as `GET /api/ebooks/{uuid}/chapters` numbers them.
    pub spine_index: Option<i64>,
    /// The chapter it is in, from the book's table of contents.
    pub chapter_title: Option<String>,
    /// Where the passage ends, in hundredths of a percent of the whole book (0 to
    /// 10,000), rounded up. Notes are listed in this order.
    pub book_position_bp: i64,
    /// When the highlight was made, in Unix seconds.
    pub created_at: i64,
}

/// Query parameters of `GET /api/books/{uuid}/shared-notes`.
#[derive(Debug, Clone, Default, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::IntoParams))]
#[cfg_attr(feature = "openapi", into_params(parameter_in = Query))]
pub struct SharedNotesQuery {
    /// Where the page an EPUB reader is showing ends, as a CFI. Notes up to it are
    /// returned too, whatever your saved place.
    pub through: Option<String>,
    /// The EPUB `through` is in, by its `id` in the book's `book_files`. Leave it out for
    /// the one `GET /api/ebooks/{uuid}/file` serves by default. Notes are measured in that
    /// default file, so `through` is ignored for any other.
    pub file_id: Option<i64>,
}

/// The shared notes you can read, and how many more are ahead of you.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct SharedNotes {
    /// Notes you have read past, or that `through` reaches, in book order.
    pub notes: Vec<SharedNote>,
    /// Notes shared with you that lie past both. Nothing else about them is given. Your place unknown counts every note as ahead.
    pub locked_count: i64,
}

/// The body of `POST /api/books/{uuid}/notes/quoted`: a note on a passage named by
/// quoting it, which the server finds in the chapter.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[cfg_attr(feature = "schemars", derive(schemars::JsonSchema))]
pub struct QuotedNoteRequest {
    /// The spine document to search, as `GET /api/ebooks/{uuid}/chapters` numbers them.
    pub spine_index: i64,
    /// The passage, exactly as the book has it, up to 2,000 characters. Runs of
    /// whitespace match any run. It must occur exactly once in that spine document.
    pub quote: String,
    /// The note, as Markdown, up to 4,096 characters.
    pub note: String,
    /// Amber when left out.
    #[serde(default)]
    pub color: Option<HighlightColor>,
    pub audience: NoteAudience,
    /// The clubs, when `audience` is `club`, under the same rules as
    /// `PUT /api/highlights/{id}/audience`.
    #[serde(default)]
    pub club_ids: Vec<i64>,
}

impl QuotedNoteRequest {
    /// The audience this note is written with.
    pub fn target(&self) -> SetAudience {
        SetAudience {
            audience: self.audience,
            club_ids: self.club_ids.clone(),
        }
    }

    /// Check the lengths and the audience.
    pub fn validate(&self) -> Result<(), String> {
        if self.spine_index < 0 {
            return Err("spine_index must not be negative".into());
        }
        let quote_len = self.quote.trim().chars().count();
        if quote_len == 0 {
            return Err("quote is required".into());
        }
        if quote_len > QUOTE_MAX_LEN {
            return Err(format!("quote exceeds {QUOTE_MAX_LEN} characters"));
        }
        if self.note.trim().is_empty() {
            return Err("note is required".into());
        }
        // Capped as every highlight note is, so the note stays editable.
        let max = UpdateHighlightNote::NOTE_MAX_LEN;
        if self.note.chars().count() > max {
            return Err(format!("note exceeds {max} characters"));
        }
        self.target().validate()
    }
}

#[cfg(test)]
mod tests;
