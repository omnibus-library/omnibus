//! Omnisync wire types: a book's word-level map status, the choices and
//! request an admin generates one with, and the admin switch, plus the bars
//! a run's shares are judged against and the judgement itself, so the
//! aligner's eval and the worker that stores a run give the same verdict and
//! reason. The aligner's own manifest and output protocol live in `protocol`,
//! shared by the worker that writes it and the `omnisync` binary that reads it.

use serde::{Deserialize, Serialize};

pub mod protocol;

/// Text matched at or above which a map is matched word by word. A run that
/// passes below it is used as an abridged map.
pub const OMNISYNC_COVERAGE_FLOOR: f64 = 0.9;

/// The least text matched a run may have and be used.
pub const OMNISYNC_TEXT_MATCHED_MIN: f64 = 0.5;

/// The least audio matched a run may have and be used.
pub const OMNISYNC_AUDIO_MATCHED_MIN: f64 = 0.8;

/// Audio matched counts the timeline in stretches this long, in seconds.
pub const OMNISYNC_AUDIO_STRETCH_SECONDS: f64 = 30.0;

/// The most of the body words an unnarrated tail may hold and be left out of
/// text matched. Past it the recording stops early, and the run fails.
pub const OMNISYNC_UNNARRATED_TAIL_MAX: f64 = 0.15;

/// Which audio a map covers. In JSON, `{"all": true}` for every audio file of the book
/// played in order, or `{"file": <book_file_id>}` for one file on its own.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[serde(rename_all = "snake_case")]
pub enum OmnisyncAudioSource {
    /// Every audio file of the book, played in their stored order. Must be `true`, and
    /// the book must have more than one audio file.
    All(bool),
    /// One audio file, by the `book_file_id` the book's files list.
    File(i64),
}

/// The ebook file and the audio a map covers.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct OmnisyncPair {
    /// The EPUB file's `book_file_id`.
    pub ebook_file_id: i64,
    /// The EPUB file's name, such as `Book.epub`.
    pub ebook_label: String,
    pub audio: OmnisyncAudioSource,
    /// The audio file's name for a single-file map. Absent for a map over all files.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub audio_label: Option<String>,
    /// How many audio files the map covers.
    pub audio_file_count: i64,
}

/// The headline of a book's Omnisync status, in the order a client should describe it.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[serde(rename_all = "snake_case")]
pub enum OmnisyncState {
    /// The book has never been matched.
    None,
    /// A generation is waiting its turn. `request.queue_position` says how many are ahead.
    Queued,
    /// A generation is running. `request.progress` says how far along it is.
    Running,
    /// The formats are matched, for the pair in `map`: word by word, or with gaps
    /// where `map.abridged` says the recording leaves text out.
    Ready,
    /// The map's files changed after it was made, so it is no longer used.
    Stale,
    /// The last generation failed. `request` says why.
    Failed,
    /// The book isn't in English, which is all Omnisync matches for now.
    UnsupportedLanguage,
}

/// A finished map.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct OmnisyncMapInfo {
    pub pair: OmnisyncPair,
    /// Text coverage: the share of the ebook's narrated words the map matched, from 0
    /// to 1.
    pub coverage: f64,
    /// Audio coverage: the share of the audio, in 30-second stretches, holding a matched
    /// word, from 0 to 1. Absent for a map made before it was measured.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub audio_coverage: Option<f64>,
    /// Whether the map is abridged: under 90% of the text matched, because the recording
    /// leaves text out. A position in a gap maps to the next matched word.
    pub abridged: bool,
    /// The model the map was made with.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub model_id: Option<String>,
    /// Whether the map's files changed after it was made. A stale map is not used.
    pub stale: bool,
    /// When the map finished, in Unix seconds.
    pub finished_at: i64,
}

/// Where a generation request stands.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[serde(rename_all = "snake_case")]
pub enum OmnisyncRequestState {
    Queued,
    Running,
    Failed,
}

/// The book's latest generation request that hasn't become its map.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct OmnisyncRequestInfo {
    pub pair: OmnisyncPair,
    pub state: OmnisyncRequestState,
    /// How far along a running generation is, from 0 to 1.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub progress: Option<f64>,
    /// How many requests will run before a queued one.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub queue_position: Option<i64>,
    /// Why a failed generation failed, in plain words.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reason: Option<String>,
    /// Text coverage of a run that failed for falling short of the bars, from 0 to 1.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub coverage: Option<f64>,
    /// Audio coverage of a run that failed for falling short of the bars, from 0 to 1.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub audio_coverage: Option<f64>,
    /// When the request was made, in Unix seconds.
    pub requested_at: i64,
}

/// A book's Omnisync status, as `GET /api/books/{uuid}/omnisync` returns it.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct OmnisyncStatus {
    pub state: OmnisyncState,
    /// The book's finished map, in use unless `stale`. A failed regeneration leaves it in
    /// place.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub map: Option<OmnisyncMapInfo>,
    /// The latest request that hasn't replaced the map: queued, running or failed.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub request: Option<OmnisyncRequestInfo>,
    /// Whether an admin could ask for a map now: Omnisync is on, its model is installed,
    /// and the book is in English with both an EPUB and audio.
    pub can_generate: bool,
}

/// One EPUB file the generate dialog lists.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct OmnisyncEbookChoice {
    pub book_file_id: i64,
    /// The file's name, such as `Book.epub`.
    pub label: String,
    pub size_bytes: i64,
}

/// One audio source the generate dialog lists.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct OmnisyncAudioChoice {
    pub source: OmnisyncAudioSource,
    /// The file's name, or absent for all files played in order.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub label: Option<String>,
    pub file_count: i64,
    pub duration_seconds: f64,
}

/// What an admin can generate a book's map from, as
/// `GET /api/books/{uuid}/omnisync/choices` returns it.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct OmnisyncPairChoices {
    /// The book's EPUB files.
    pub ebooks: Vec<OmnisyncEbookChoice>,
    /// All files played in order, listed first and only when the book has more than one
    /// audio file, then each audio file on its own.
    pub audio: Vec<OmnisyncAudioChoice>,
    /// The pair of the book's current map, for the dialog to start from when regenerating.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub current: Option<OmnisyncPair>,
}

/// The pair `POST /api/books/{uuid}/omnisync` generates a map for.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct OmnisyncGenerateRequest {
    /// One of the book's EPUB files.
    pub ebook_file_id: i64,
    pub audio: OmnisyncAudioSource,
}

/// Where the speech model stands.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
#[serde(rename_all = "snake_case")]
pub enum OmnisyncModelStatus {
    /// Not downloaded.
    Missing,
    Downloading,
    Installed,
    /// The download or its checksum failed. `error` says why.
    Failed,
}

/// The speech model Omnisync matches with.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct OmnisyncModel {
    pub id: String,
    pub status: OmnisyncModelStatus,
    /// How much of the download is done, from 0 to 1, while downloading.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub progress: Option<f64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub error: Option<String>,
    /// The credit the model's licence asks for.
    pub attribution: String,
}

/// The book Omnisync is matching.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct OmnisyncBookRef {
    pub book_uuid: String,
    pub title: String,
    /// How far along a running generation is, from 0 to 1.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub progress: Option<f64>,
}

/// The admin view of Omnisync, as `GET /api/admin/omnisync` returns it.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct OmnisyncSettings {
    pub enabled: bool,
    pub model: OmnisyncModel,
    /// The book being matched now.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub running: Option<OmnisyncBookRef>,
    /// How many requests are waiting.
    pub queued: i64,
}

/// The body of `PUT /api/admin/omnisync`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "openapi", derive(utoipa::ToSchema))]
pub struct OmnisyncSettingsUpdate {
    pub enabled: bool,
}

/// How a run that passes may be used.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum OmnisyncFit {
    WordByWord,
    /// Under the coverage floor: used as an abridged map.
    Abridged,
}

/// Judge a run by its text matched, audio matched and unnarrated tail, each
/// from 0 to 1: how its map may be used, or `Err` with the reason a reader
/// sees. When more than one share falls short, text wins, then audio, then the tail.
pub fn judge_run(text: f64, audio: f64, tail: f64) -> Result<OmnisyncFit, String> {
    if text < OMNISYNC_TEXT_MATCHED_MIN {
        return Err(format!("only {}% of the text lined up", percent(text)));
    }
    if audio < OMNISYNC_AUDIO_MATCHED_MIN {
        return Err(format!("only {}% of the audio lined up", percent(audio)));
    }
    if tail > OMNISYNC_UNNARRATED_TAIL_MAX {
        // Where the audio ends: the share of the body words before the tail.
        return Err(format!(
            "the audio ends at {}% of the text",
            percent(1.0 - tail)
        ));
    }
    Ok(if text >= OMNISYNC_COVERAGE_FLOOR {
        OmnisyncFit::WordByWord
    } else {
        OmnisyncFit::Abridged
    })
}

/// Whole percent, rounded down; the nudge keeps 0.29 from reading 28.
fn percent(share: f64) -> i64 {
    (share * 100.0 + 1e-9).floor() as i64
}

#[cfg(test)]
mod tests;
