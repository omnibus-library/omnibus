//! Wire DTOs for the Kobo wireless protocol, PascalCase-shaped to match what
//! the device sends and expects. Models the entitlement envelope emitted by
//! `library/sync` plus the request/response for the `state` PUT.

use omnibus_db::kobo::{KoboBookRow, KoboBookState, KoboSeries};
use omnibus_shared::ReadingStatus;
use serde::{Deserialize, Serialize};

/// Format an epoch-seconds instant as the RFC 3339 string Kobo expects.
/// Falls back to the Unix epoch for an out-of-range value rather than erroring.
pub fn rfc3339(epoch: i64) -> String {
    time::OffsetDateTime::from_unix_timestamp(epoch)
        .unwrap_or(time::OffsetDateTime::UNIX_EPOCH)
        .format(&time::format_description::well_known::Rfc3339)
        .unwrap_or_else(|_| "1970-01-01T00:00:00Z".to_owned())
}

/// The `v1/auth/device` / `v1/auth/refresh` response envelope.
#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub struct AuthEnvelope {
    pub access_token: String,
    pub refresh_token: String,
    pub token_type: String,
    pub tracking_id: String,
    pub user_key: String,
}

/// Build the auth envelope for a device. The values are **derived from the path token,
/// not random**: nothing validates them (the `/kobo/<TOKEN>/` path token is the real
/// credential), and a stable answer needs no storage and cannot drift between the
/// initial exchange and a later refresh.
pub fn auth_envelope(token: &str) -> AuthEnvelope {
    AuthEnvelope {
        access_token: derive_opaque(token, "access"),
        refresh_token: derive_opaque(token, "refresh"),
        token_type: "Bearer".to_owned(),
        tracking_id: derive_opaque(token, "tracking"),
        user_key: derive_opaque(token, "user"),
    }
}

/// A stable opaque hex value for `(token, purpose)`. Not a secret and not treated as
/// one — it exists to fill a field shape the device requires. SHA-256, not
/// `DefaultHasher`, whose output is not stable across Rust toolchain versions: a
/// compiler bump would silently rotate every device's envelope.
fn derive_opaque(token: &str, purpose: &str) -> String {
    use sha2::{Digest, Sha256};
    let mut hasher = Sha256::new();
    // NUL can't appear in either input, so it's an unambiguous separator — no
    // other `(purpose, token)` split can produce the same pre-image.
    hasher.update(purpose.as_bytes());
    hasher.update([0u8]);
    hasher.update(token.as_bytes());
    let digest = hasher.finalize();
    digest.iter().map(|b| format!("{b:02x}")).collect()
}

/// One element of the `library/sync` array. Externally tagged, so each serializes as
/// `{"<Shape>": { … }}`, the envelope names the device parses. Maps 1:1 onto
/// `db::kobo::SyncChange`: an add is `NewEntitlement`; a change is `ChangedProductMetadata`
/// (file not re-downloaded) plus `ChangedReadingState`; a removal is a `ChangedEntitlement`
/// with `IsRemoved`, which archives the book without touching annotations.
#[derive(Debug, Serialize)]
pub enum SyncItem {
    NewEntitlement(Entitlement),
    ChangedEntitlement(Entitlement),
    ChangedProductMetadata(ChangedProductMetadata),
    ChangedReadingState(ChangedReadingState),
}

/// `ChangedProductMetadata` payload: just the refreshed metadata block.
#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub struct ChangedProductMetadata {
    pub book_metadata: BookMetadata,
}

/// `ChangedReadingState` payload: just the reading-state block.
#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub struct ChangedReadingState {
    pub reading_state: ReadingState,
}

/// A full entitlement: the ownership record, book metadata, and reading state.
#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub struct Entitlement {
    pub book_entitlement: BookEntitlement,
    pub book_metadata: BookMetadata,
    pub reading_state: ReadingState,
}

/// The ownership record for one book: its ids, timestamps, and the removal /
/// visibility / lock flags the device reads.
#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub struct BookEntitlement {
    pub id: String,
    pub cross_revision_id: String,
    pub revision_id: String,
    pub created: String,
    pub last_modified: String,
    pub status: &'static str,
    pub accessibility: &'static str,
    pub is_removed: bool,
    pub is_hidden_from_archive: bool,
    pub is_locked: bool,
    pub origin_category: &'static str,
}

/// The bibliographic half of an entitlement, plus the download and cover
/// pointers the device follows.
#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub struct BookMetadata {
    pub entitlement_id: String,
    pub cross_revision_id: String,
    pub revision_id: String,
    pub title: String,
    pub description: String,
    pub language: String,
    pub cover_image_id: String,
    pub slug: String,
    pub download_urls: Vec<DownloadUrl>,
    pub contributors: Vec<String>,
    pub contributor_roles: Vec<Contributor>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub series: Option<Series>,
}

/// A book's series, shaped like Calibre-Web's.
#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub struct Series {
    pub name: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub number: Option<f64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub number_float: Option<f64>,
    pub id: String,
}

impl From<&KoboSeries> for Series {
    fn from(series: &KoboSeries) -> Self {
        Self {
            name: series.name.clone(),
            number: series.index,
            number_float: series.index,
            id: series.id.clone(),
        }
    }
}

/// One credited name and the role it is credited under.
#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub struct Contributor {
    pub name: String,
    pub role: &'static str,
}

/// Where and in what form the device can fetch this book's bytes.
#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub struct DownloadUrl {
    pub format: &'static str,
    pub size: u64,
    pub url: String,
    pub platform: &'static str,
    pub drm_type: &'static str,
}

/// Server-side reading state for one book, as the device consumes it:
/// status, bookmark, and the device's own echoed statistics.
#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub struct ReadingState {
    pub entitlement_id: String,
    pub created: String,
    pub last_modified: String,
    /// Mirrors [`Self::last_modified`] — the two are always observed equal on
    /// a real store response.
    pub priority_timestamp: String,
    pub status_info: StatusInfo,
    pub current_bookmark: CurrentBookmark,
    /// The device's own last-reported totals, echoed back. Omitted for a book
    /// no device has reported on — safer than emitting a zeroed block.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub statistics: Option<Statistics>,
}

/// Where the reader is in the book's lifecycle, and when that last moved.
#[derive(Debug, Serialize, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub struct StatusInfo {
    /// `ReadyToRead` | `Reading` | `Finished`.
    pub status: String,
    /// When the status last moved. `Option` for the inbound PUT (firmware
    /// need not send it); always stamped on sync-out, where the device
    /// arbitrates it against its own status clock.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub last_modified: Option<String>,
    /// How many times the device has started the book; inbound only. A rise past the
    /// count the same device sent before, on a finished book, is a reread.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub times_started_reading: Option<i64>,
    /// When the device last started the book; inbound only, and not every firmware
    /// is known to send it. Later than the latest finish, it is a reread.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub last_time_started_reading: Option<String>,
    /// Every other key the device sent, kept by name only so the received set can
    /// be logged; never sent back.
    #[serde(flatten, skip_serializing)]
    pub other: std::collections::BTreeMap<String, serde::de::IgnoredAny>,
}

impl StatusInfo {
    /// The keys this block arrived with, names only.
    pub fn received_keys(&self) -> Vec<&str> {
        let known = [
            ("Status", true),
            ("LastModified", self.last_modified.is_some()),
            ("TimesStartedReading", self.times_started_reading.is_some()),
            (
                "LastTimeStartedReading",
                self.last_time_started_reading.is_some(),
            ),
        ];
        known
            .into_iter()
            .filter_map(|(key, present)| present.then_some(key))
            .chain(self.other.keys().map(String::as_str))
            .collect()
    }
}

/// The device's position in a book: percentages, the `KoboSpan` anchor, and
/// the event time the device arbitrates freshness on.
#[derive(Debug, Serialize, Deserialize, Default)]
#[serde(rename_all = "PascalCase")]
pub struct CurrentBookmark {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub progress_percent: Option<i64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub content_source_progress_percent: Option<i64>,
    /// `KoboSpan` position anchor (`kobo.N.M`). Stored verbatim and echoed
    /// back for exact device resume; sync-in also derives an `epub_cfi`
    /// from it via `db::kobo_position` so the web/iOS readers resume at the
    /// same sentence.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub location: Option<serde_json::Value>,
    /// The bookmark's own event time — the field the device arbitrates
    /// against its local bookmark, keeping whichever is newer. Stamped on
    /// **both** directions: parsed for freshness on the state PUT, and
    /// emitted on sync-out, without which a server position can never win
    /// and the device silently keeps its own.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub last_modified: Option<String>,
}

/// Build a first-connect `NewEntitlement` for `book`. `base` is the absolute
/// origin (e.g. `https://host`) and `token` the device path token, so the
/// download URL points back at this server's Kobo route.
pub fn new_entitlement(
    base: &str,
    token: &str,
    book: &KoboBookRow,
    state: Option<&KoboBookState>,
) -> SyncItem {
    let ts = rfc3339(book.last_modified_epoch);
    let uuid = book.uuid.clone();
    SyncItem::NewEntitlement(Entitlement {
        book_entitlement: BookEntitlement {
            id: uuid.clone(),
            cross_revision_id: uuid.clone(),
            revision_id: uuid.clone(),
            created: ts.clone(),
            last_modified: ts.clone(),
            status: "Active",
            accessibility: "Full",
            is_removed: false,
            is_hidden_from_archive: false,
            is_locked: false,
            origin_category: "Imported",
        },
        book_metadata: book_metadata(base, token, book),
        reading_state: reading_state(&uuid, &ts, state),
    })
}

/// The device-facing reading state for one book: real status and position when the user
/// has any, an untouched book's defaults otherwise. The device reconciles `StatusInfo` and
/// `CurrentBookmark` independently against their own clocks, so each carries its own
/// timestamp. A zero clock means "no such row" and stays unstamped, not `1970-01-01`;
/// `Statistics` is omitted for a book no device has reported totals for.
pub fn reading_state(uuid: &str, book_ts: &str, state: Option<&KoboBookState>) -> ReadingState {
    // An unstamped sub-object loses the device's comparison and is silently dropped.
    let last_modified = state
        .map(|s| rfc3339(s.state_updated_at))
        .unwrap_or_else(|| book_ts.to_owned());
    ReadingState {
        entitlement_id: uuid.to_owned(),
        created: book_ts.to_owned(),
        priority_timestamp: last_modified.clone(),
        last_modified,
        status_info: StatusInfo {
            status: kobo_status(state).to_owned(),
            last_modified: state.and_then(|s| stamp(s.status_updated_at)),
            times_started_reading: None,
            last_time_started_reading: None,
            other: Default::default(),
        },
        current_bookmark: state
            .map(|s| CurrentBookmark {
                progress_percent: s.percent,
                content_source_progress_percent: None,
                // Round-tripped verbatim; a value we did not store parses back
                // to nothing rather than being invented.
                location: s
                    .kobo_location
                    .as_deref()
                    .and_then(|raw| serde_json::from_str(raw).ok()),
                last_modified: stamp(s.progress_updated_at),
            })
            .unwrap_or_default(),
        // The device's own clock, never `now`. Unstamped when we hold none,
        // which loses arbitration rather than overwriting its totals.
        statistics: state
            .and_then(|s| s.statistics.as_ref())
            .map(|st| Statistics {
                spent_reading_minutes: st.spent_reading_minutes,
                remaining_time_minutes: st.remaining_time_minutes,
                last_modified: st.updated_at.and_then(stamp),
            }),
    }
}

/// Format a sub-object clock, treating the `0` sentinel (no such row) as
/// unstamped rather than as the Unix epoch.
fn stamp(epoch: i64) -> Option<String> {
    (epoch > 0).then(|| rfc3339(epoch))
}

/// Map the reader's status onto the device's three tokens. DNF goes out as
/// `Reading` so the device keeps its bookmark; Kobo has no unread or wishlist token.
fn kobo_status(state: Option<&KoboBookState>) -> &'static str {
    match state.map(|s| s.status) {
        Some(ReadingStatus::Finished) => "Finished",
        Some(ReadingStatus::Reading | ReadingStatus::Rereading | ReadingStatus::Dnf) => "Reading",
        Some(ReadingStatus::Unread | ReadingStatus::WantToRead) | None => "ReadyToRead",
    }
}

/// The `SyncItem`s for one `db::kobo::SyncChange`. A change fans out into two
/// items (metadata + reading state); an add or removal is one.
pub fn sync_items(
    base: &str,
    token: &str,
    change: &omnibus_db::kobo::SyncChange,
    state: Option<&KoboBookState>,
) -> Vec<SyncItem> {
    use omnibus_db::kobo::SyncChange;
    match change {
        SyncChange::New(book) => vec![new_entitlement(base, token, book, state)],
        SyncChange::Changed(book) => {
            let ts = rfc3339(book.last_modified_epoch);
            vec![
                SyncItem::ChangedProductMetadata(ChangedProductMetadata {
                    book_metadata: book_metadata(base, token, book),
                }),
                SyncItem::ChangedReadingState(ChangedReadingState {
                    reading_state: reading_state(&book.uuid, &ts, state),
                }),
            ]
        }
        // Metadata is already current on the device; only the state moved.
        SyncChange::StateChanged(book) => {
            let ts = rfc3339(book.last_modified_epoch);
            vec![SyncItem::ChangedReadingState(ChangedReadingState {
                reading_state: reading_state(&book.uuid, &ts, state),
            })]
        }
        SyncChange::Removed { book_uuid } => vec![removed_entitlement(book_uuid)],
    }
}

/// A `ChangedEntitlement` that archives `book_uuid` on the device
/// (`IsRemoved: true`). Metadata is a minimal shell — the device only needs
/// the ids to find what to drop.
fn removed_entitlement(book_uuid: &str) -> SyncItem {
    let uuid = book_uuid.to_owned();
    let ts = rfc3339(0);
    SyncItem::ChangedEntitlement(Entitlement {
        book_entitlement: BookEntitlement {
            id: uuid.clone(),
            cross_revision_id: uuid.clone(),
            revision_id: uuid.clone(),
            created: ts.clone(),
            last_modified: ts.clone(),
            status: "Deleted",
            accessibility: "Full",
            is_removed: true,
            is_hidden_from_archive: false,
            is_locked: false,
            origin_category: "Imported",
        },
        book_metadata: BookMetadata {
            entitlement_id: uuid.clone(),
            cross_revision_id: uuid.clone(),
            revision_id: uuid.clone(),
            title: String::new(),
            description: String::new(),
            language: "en".to_owned(),
            cover_image_id: uuid.clone(),
            slug: uuid.clone(),
            download_urls: Vec::new(),
            contributors: Vec::new(),
            contributor_roles: Vec::new(),
            series: None,
        },
        reading_state: ReadingState {
            entitlement_id: uuid,
            created: ts.clone(),
            priority_timestamp: ts.clone(),
            last_modified: ts,
            status_info: StatusInfo {
                status: "ReadyToRead".to_owned(),
                // The archive carries no state to arbitrate — `IsRemoved`
                // is the whole message.
                last_modified: None,
                times_started_reading: None,
                last_time_started_reading: None,
                other: Default::default(),
            },
            current_bookmark: CurrentBookmark::default(),
            statistics: None,
        },
    })
}

/// The `CoverImageId` for `book`: its uuid versioned by `last_modified`.
pub fn cover_image_id(book: &KoboBookRow) -> String {
    format!("{}-{}", book.uuid, book.last_modified_epoch)
}

/// The book uuid a cover `ImageId` names: strips a `-<digits>` version only when a 36-char uuid remains.
pub fn cover_image_uuid(image_id: &str) -> &str {
    match image_id.rsplit_once('-') {
        Some((uuid, version))
            if uuid.len() == 36
                && !version.is_empty()
                && version.bytes().all(|b| b.is_ascii_digit()) =>
        {
            uuid
        }
        _ => image_id,
    }
}

/// Build the `BookMetadata` for `book`, with a `DownloadUrl` pointing back at
/// this server's Kobo download route. Shared by `library/sync` and the
/// `library/<uuid>/metadata` endpoint so the two never drift.
pub fn book_metadata(base: &str, token: &str, book: &KoboBookRow) -> BookMetadata {
    let uuid = book.uuid.clone();
    BookMetadata {
        entitlement_id: uuid.clone(),
        cross_revision_id: uuid.clone(),
        revision_id: uuid.clone(),
        title: book.title.clone(),
        description: book.description.clone(),
        language: "en".to_owned(),
        cover_image_id: cover_image_id(book),
        slug: uuid.clone(),
        download_urls: vec![DownloadUrl {
            // Mirrors the ladder `download` takes: KEPUB (or its plain-EPUB
            // fallback) when the book has an EPUB, the raw archive for a
            // CBZ-only book, the PDF for a PDF-only one — Kobo firmware
            // reads both sideloaded formats natively.
            format: book.download_format(),
            // Best-effort: the source file's size (the served KEPUB differs
            // slightly). Only drives device-side progress UI.
            size: u64::try_from(book.download_size_bytes.max(0)).unwrap_or(0),
            url: format!("{base}/kobo/{token}/v1/download/{uuid}"),
            platform: "Generic",
            drm_type: "None",
        }],
        contributors: book.authors.clone(),
        contributor_roles: book
            .authors
            .iter()
            .map(|name| Contributor {
                name: name.clone(),
                role: "Author",
            })
            .collect(),
        series: book.series.as_ref().map(Series::from),
    }
}

/// Cumulative per-book stats, echoed and never invented: the device
/// arbitrates this block newest-wins like every other sub-object, so
/// zeroes stamped `now` would overwrite its real totals.
/// Feeds nothing else: `reading_sessions` already holds the same time as discrete
/// `LeaveContent` rows.
#[derive(Debug, Serialize, Deserialize, Default)]
#[serde(rename_all = "PascalCase")]
pub struct Statistics {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub spent_reading_minutes: Option<i64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub remaining_time_minutes: Option<i64>,
    /// The block's own event time — the device's, always. Omitted when we
    /// hold none, which makes the device drop the block and keep its totals.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub last_modified: Option<String>,
}

/// The `PUT library/<uuid>/state` request body. Kobo batches one or more
/// reading states; `StatusInfo` and `CurrentBookmark` persist (the latter
/// with a derived CFI when possible), and `Statistics` is mirrored onto the
/// position row so sync-out can echo it back (see its doc).
#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub struct StateRequest {
    #[serde(default)]
    pub reading_states: Vec<StateEntry>,
}

impl StateRequest {
    /// Maximum number of `reading_states` entries accepted per `state` PUT.
    pub const MAX_READING_STATES: usize = 128;
}

/// One book's worth of an inbound `state` PUT. Every field is optional —
/// firmware sends only what changed.
#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub struct StateEntry {
    #[serde(default)]
    pub status_info: Option<StatusInfo>,
    #[serde(default)]
    pub current_bookmark: Option<CurrentBookmark>,
    #[serde(default)]
    pub statistics: Option<Statistics>,
    /// Entry-level device event time; fallback when the bookmark carries none.
    #[serde(default)]
    pub last_modified: Option<String>,
    /// Older firmware stamps this instead of `LastModified`.
    #[serde(default)]
    pub priority_timestamp: Option<String>,
}

/// Parse a device timestamp: strict RFC 3339 first, then the offset-less
/// `YYYY-MM-DDThh:mm:ss[.fff]` some firmware emits, re-tried with a `Z`
/// appended (assumed UTC). `None` sends the caller to the next source /
/// server-now.
pub fn parse_kobo_timestamp(raw: &str) -> Option<i64> {
    use time::format_description::well_known::Rfc3339;
    let raw = raw.trim();
    time::OffsetDateTime::parse(raw, &Rfc3339)
        .or_else(|_| time::OffsetDateTime::parse(&format!("{raw}Z"), &Rfc3339))
        .ok()
        .map(|t| t.unix_timestamp())
}

/// The `state` PUT response. Kobo checks each sub-result is `Success`.
#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub struct StateResponse {
    pub request_result: &'static str,
    pub update_results: Vec<UpdateResult>,
}

/// Per-book outcome of a `state` PUT, one sub-result per updated block.
#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub struct UpdateResult {
    pub entitlement_id: String,
    pub status_info_result: ResultTag,
    pub current_bookmark_result: ResultTag,
}

/// A single `{"Result": ...}` tag; Kobo checks each one reads `Success`.
#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub struct ResultTag {
    pub result: &'static str,
}

impl StateResponse {
    /// A blanket `Success` response for `entitlement_id`.
    pub fn success(entitlement_id: String) -> Self {
        Self {
            request_result: "Success",
            update_results: vec![UpdateResult {
                entitlement_id,
                status_info_result: ResultTag { result: "Success" },
                current_bookmark_result: ResultTag { result: "Success" },
            }],
        }
    }
}
