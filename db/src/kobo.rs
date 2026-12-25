//! Book listing that feeds native Kobo wireless sync
//! (`/kobo/v1/library/sync`). Scoped to the requesting user's shelves that are
//! flagged `sync_to_kobo` — never the whole library. [`delta`] turns that set
//! into the per-device add/change/remove diff the protocol expects; [`status`]
//! decides what a device's `StatusInfo` may change.

use omnibus_shared::ReadingStatus;
use serde::Serialize;
use sqlx::{Row, SqlitePool};

use crate::resolve_canonical_book_uuid;

pub mod annotations;
pub mod delta;
pub mod status;

pub use delta::{fresh_sync_delta, record_synced, sync_delta, SyncChange, SyncDelta};

/// SELECT list shared by [`sync_books`] and [`book_for_sync`]. `b` is the
/// `books` alias; `authors_json` carries every author in `position` order and
/// `series_name` the same series pick `books::projection` shows the web.
const SELECT_COLS: &str = "b.id AS id,
                b.uuid,
                COALESCE(b.title, '') AS title,
                (SELECT json_group_array(name) FROM (
                    SELECT a.name AS name
                    FROM books_authors_link bal
                    JOIN authors a ON a.id = bal.author
                    WHERE bal.book = b.id
                    ORDER BY bal.position ASC, a.name ASC
                )) AS authors_json,
                b.description AS description,
                (SELECT s.name FROM books_series_link bsl
                   JOIN series s ON s.id = bsl.series
                  WHERE bsl.book = b.id ORDER BY s.name LIMIT 1) AS series_name,
                b.series_index AS series_index,
                CAST(COALESCE(b.last_modified, 0) AS INTEGER) AS last_modified_epoch,
                COALESCE((
                    SELECT bf.size_bytes
                    FROM book_files bf
                    WHERE bf.book_id = b.id AND bf.format = 'EPUB'
                    ORDER BY bf.ordinal ASC
                    LIMIT 1
                ), (
                    SELECT bf.size_bytes
                    FROM book_files bf
                    WHERE bf.book_id = b.id AND bf.format = 'CBZ'
                    ORDER BY bf.ordinal ASC
                    LIMIT 1
                ), (
                    SELECT bf.size_bytes
                    FROM book_files bf
                    WHERE bf.book_id = b.id AND bf.format = 'PDF'
                    ORDER BY bf.ordinal ASC
                    LIMIT 1
                ), 0) AS download_size_bytes,
                EXISTS(
                    SELECT 1 FROM book_files bf
                    WHERE bf.book_id = b.id AND bf.format = 'EPUB'
                ) AS has_epub,
                EXISTS(
                    SELECT 1 FROM book_files bf
                    WHERE bf.book_id = b.id AND bf.format = 'CBZ'
                ) AS has_cbz";

/// A book only belongs in the sync set if the download route can serve it:
/// `resources::download` resolves EPUB, else CBZ, else PDF, else 404s.
// Without it, an audiobook-only book on a `sync_to_kobo` shelf is advertised
// with `download_size_bytes = 0` and 404s on every download, retried forever.
const DOWNLOADABLE_PREDICATE: &str = "EXISTS(
                    SELECT 1 FROM book_files bf
                    WHERE bf.book_id = b.id AND bf.format IN ('EPUB', 'CBZ', 'PDF')
                )";

/// One book shaped for the Kobo sync endpoint: durable uuid, display title,
/// authors, and the last-modified epoch that drives the device's
/// metadata-freshness check.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct KoboBookRow {
    /// `books.id` — lets sync-out reach the kepub cache and source file for
    /// span derivation without a second lookup.
    pub id: i64,
    pub uuid: String,
    pub title: String,
    /// Every author in `books_authors_link` position order, overrides applied.
    pub authors: Vec<String>,
    /// The blurb the device shows, `metadata_overrides` applied and HTML
    /// sanitized the same way `db::get_book` sanitizes it. Empty when the
    /// book has none — Kobo tolerates a blank description.
    pub description: String,
    /// The series the web shows for this book, overrides applied.
    pub series: Option<KoboSeries>,
    /// `books.series_index` as stored, kept even with no linked series so an
    /// override that only names one still finds it.
    pub series_index: Option<f64>,
    pub last_modified_epoch: i64,
    /// Size of the file the download route would serve: the lowest-ordinal
    /// EPUB, else CBZ, else PDF, `0` when the book has none. Advertised on
    /// the download entitlement — a best-effort figure (the served KEPUB
    /// differs slightly), consumed only by device-side progress UI, never
    /// for validation.
    pub download_size_bytes: i64,
    /// Whether the book has any EPUB file — the first rung of the advertised
    /// download format (`KEPUB`), mirroring the branch `download` takes.
    pub has_epub: bool,
    /// Whether the book has any CBZ file — the second rung (`CBZ`); a book
    /// with neither advertises `PDF`.
    pub has_cbz: bool,
}

/// The series a book syncs under, overrides applied.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct KoboSeries {
    pub name: String,
    /// `None` when the index is unknown.
    pub index: Option<f64>,
    /// UUIDv5 of the trimmed, whitespace-collapsed, lowercased name, so a
    /// series groups on every device.
    pub id: String,
}

impl KoboSeries {
    /// Build a series, deriving `id` from `name`.
    pub fn new(name: String, index: Option<f64>) -> Self {
        // Frozen: a device keys its series shelf on this id, so the fold must not
        // follow `normalize_title`, which has changed before.
        let key = name
            .split_whitespace()
            .collect::<Vec<_>>()
            .join(" ")
            .to_lowercase();
        let id = uuid::Uuid::new_v5(
            &uuid::Uuid::NAMESPACE_URL,
            format!("omnibus:series:{key}").as_bytes(),
        )
        .to_string();
        Self { name, index, id }
    }
}

impl KoboBookRow {
    /// The format of the file a device download serves, on the one ladder:
    /// EPUB, else CBZ, else PDF.
    pub fn file_format(&self) -> &'static str {
        if self.has_epub {
            "EPUB"
        } else if self.has_cbz {
            "CBZ"
        } else {
            "PDF"
        }
    }

    /// The `DownloadUrl.Format` the entitlement advertises: [`Self::file_format`],
    /// with the EPUB rung served to a Kobo as `KEPUB`.
    pub fn download_format(&self) -> &'static str {
        match self.file_format() {
            "EPUB" => "KEPUB",
            other => other,
        }
    }
}

/// Failure space for the wireless-sync reads: a shelf-membership resolution
/// that no longer parses, or the underlying SQL.
#[derive(Debug, thiserror::Error)]
pub enum KoboError {
    /// Resolving the opted-in shelf membership failed for a non-DB reason —
    /// in practice a stored `kind`/`visibility`/rule that no longer parses.
    /// Kept distinct from [`Self::Sqlx`] so the real cause survives into the
    /// log instead of being disguised as a protocol error.
    #[error("shelf membership lookup failed: {0}")]
    Shelf(String),
    /// A non-database failure surfaced from another data-layer module, for
    /// the same reason [`Self::Shelf`] exists: the real cause survives into
    /// the log instead of being disguised as a `Sqlx` error.
    #[error("{0}")]
    Other(String),
    #[error(transparent)]
    Sqlx(#[from] sqlx::Error),
}

impl From<crate::shelves::ShelfError> for KoboError {
    fn from(e: crate::shelves::ShelfError) -> Self {
        match e {
            crate::shelves::ShelfError::Sqlx(inner) => Self::Sqlx(inner),
            other => Self::Shelf(other.to_string()),
        }
    }
}

impl From<crate::books::BooksError> for KoboError {
    fn from(e: crate::books::BooksError) -> Self {
        match e {
            crate::books::BooksError::Db(inner) => Self::Sqlx(inner),
            // `resolve_canonical_book_uuid` never reads overrides, so these
            // arms are unreachable in practice; fold them rather than
            // panicking, mirroring `ratings`/`read_status`.
            crate::books::BooksError::OverridesJson(inner) => {
                Self::Sqlx(sqlx::Error::Decode(Box::new(inner)))
            }
            crate::books::BooksError::Other(msg) => Self::Other(msg),
        }
    }
}

impl From<crate::metadata_overrides::MetadataOverridesError> for KoboError {
    fn from(e: crate::metadata_overrides::MetadataOverridesError) -> Self {
        match e {
            crate::metadata_overrides::MetadataOverridesError::Db(inner) => Self::Sqlx(inner),
            crate::metadata_overrides::MetadataOverridesError::Serialization(inner) => {
                Self::Sqlx(sqlx::Error::Decode(Box::new(inner)))
            }
            crate::metadata_overrides::MetadataOverridesError::Io(inner) => {
                Self::Sqlx(sqlx::Error::Io(inner))
            }
            // Bulk-write-only variants that can't arise on the sync read
            // path; folded with their message preserved rather than
            // panicking (mirrors `BooksError`'s `From<MetadataOverridesError>`).
            other @ (crate::metadata_overrides::MetadataOverridesError::BookNotFound(_)
            | crate::metadata_overrides::MetadataOverridesError::TooManyValues {
                ..
            }) => Self::Other(other.to_string()),
        }
    }
}

/// The books `user_id`'s Kobo devices may sync, newest-modified first: the
/// union of membership across that user's shelves flagged `sync_to_kobo`. Never
/// whole-library: no opted-in shelf means an empty set. Members failing
/// [`DOWNLOADABLE_PREDICATE`] are filtered out, so `delta::sync_delta` reports
/// such a book as a removal to a device already holding it.
pub async fn sync_books(pool: &SqlitePool, user_id: i64) -> Result<Vec<KoboBookRow>, KoboError> {
    let uuids = crate::shelves::kobo_synced_book_uuids(pool, user_id).await?;
    if uuids.is_empty() {
        return Ok(Vec::new());
    }
    // Bind the uuids rather than interpolating them: the values are
    // server-derived, but a parameterized IN list keeps the query plan on the
    // `books.uuid` UNIQUE index and never risks a quoting bug.
    //
    // Chunked at 900 because a single `IN (...)` would otherwise blow SQLite's
    // 999 bound-parameter ceiling — the exact failure the "no cap" goal exists
    // to avoid, just relocated from the protocol to the driver. Mirrors
    // `resolve_book_ids_bulk` in `books/get.rs` (chunked at 499 there because
    // it binds each uuid twice).
    let mut rows = Vec::with_capacity(uuids.len());
    for chunk in uuids.chunks(900) {
        let placeholders = std::iter::repeat_n("?", chunk.len())
            .collect::<Vec<_>>()
            .join(",");
        let sql = format!(
            "SELECT {SELECT_COLS}
             FROM books b
             WHERE b.uuid IS NOT NULL AND b.uuid != ''
               AND {DOWNLOADABLE_PREDICATE}
               AND b.uuid IN ({placeholders})"
        );
        let mut q = sqlx::query(&sql);
        for uuid in chunk {
            q = q.bind(uuid);
        }
        for row in q.fetch_all(pool).await? {
            rows.push(row_to_book(&row)?);
        }
    }
    // Ordering moves out of SQL because the result set is now assembled across
    // chunks; sorting here keeps newest-modified-first over the whole set
    // rather than within each chunk.
    rows.sort_by_key(|r| std::cmp::Reverse(r.last_modified_epoch));
    apply_row_overrides(pool, &mut rows).await?;
    Ok(rows)
}

/// Fetch a single book for the Kobo `library/<uuid>/metadata` endpoint,
/// resolving `uuid` through the merged-uuid ledger so a format-merged id still
/// finds the surviving book. `Ok(None)` for an unknown/ghosted uuid.
pub async fn book_for_sync(
    pool: &SqlitePool,
    uuid: &str,
) -> Result<Option<KoboBookRow>, KoboError> {
    let Some(canonical) = resolve_canonical_book_uuid(pool, uuid).await? else {
        return Ok(None);
    };
    let sql = format!("SELECT {SELECT_COLS} FROM books b WHERE b.uuid = ?");
    let row = sqlx::query(&sql)
        .bind(&canonical)
        .fetch_optional(pool)
        .await?;
    let Some(row) = row else {
        return Ok(None);
    };
    let mut book = row_to_book(&row)?;
    apply_row_overrides(pool, std::slice::from_mut(&mut book)).await?;
    Ok(Some(book))
}

/// Overlay each row's title/authors/series/description with its saved
/// `metadata_overrides` (the same [`crate::metadata_overrides::apply_overrides`]
/// merge `db::get_book` runs for every other book-detail surface), gated by
/// the owning scan root's configured source precedence. A no-op for
/// rows whose uuid has no override row.
async fn apply_row_overrides(pool: &SqlitePool, rows: &mut [KoboBookRow]) -> Result<(), KoboError> {
    let uuids: Vec<String> = rows.iter().map(|r| r.uuid.clone()).collect();
    let overrides = crate::metadata_overrides::load_overrides_bulk(pool, &uuids).await?;
    if overrides.is_empty() {
        return Ok(());
    }
    let overridden_uuids: Vec<String> = overrides.keys().cloned().collect();
    let precedence = crate::settings::metadata_precedence_by_uuid(pool, &overridden_uuids).await?;
    for row in rows.iter_mut() {
        let Some((ov, has_cover_override)) = overrides.get(&row.uuid) else {
            continue;
        };
        let prec = precedence
            .get(&row.uuid)
            .cloned()
            .unwrap_or_else(|| omnibus_shared::DEFAULT_METADATA_PRECEDENCE.to_vec());
        // A throwaway `EbookMetadata` seeded with this row's current
        // title/authors/series lets `apply_overrides` do the real merge (title
        // replace, precedence gate, creators-list replace) instead of
        // re-deriving those rules here.
        let mut book = omnibus_shared::EbookMetadata {
            title: Some(row.title.clone()),
            description: (!row.description.is_empty()).then(|| row.description.clone()),
            series: row.series.as_ref().map(|s| s.name.clone()),
            series_index: row.series_index.map(crate::helpers::format_series_index),
            creators: row
                .authors
                .iter()
                .map(|name| omnibus_shared::Contributor {
                    name: name.clone(),
                    ..Default::default()
                })
                .collect(),
            ..Default::default()
        };
        crate::metadata_overrides::apply_overrides(
            &mut book,
            &row.uuid,
            ov,
            *has_cover_override,
            &prec,
        );
        if let Some(title) = book.title {
            row.title = title;
        }
        row.authors = book.creators.into_iter().map(|c| c.name).collect();
        row.description = book.description.unwrap_or_default();
        row.series = book.series.map(|name| {
            let index = book
                .series_index
                .as_deref()
                .and_then(crate::helpers::parse_series_index);
            KoboSeries::new(name, index)
        });
    }
    Ok(())
}

fn row_to_book(row: &sqlx::sqlite::SqliteRow) -> Result<KoboBookRow, sqlx::Error> {
    let series_index: Option<f64> = row.get("series_index");
    Ok(KoboBookRow {
        id: row.get("id"),
        uuid: row.get("uuid"),
        title: row.get("title"),
        authors: crate::books::parse_json_array(row.get("authors_json"))?,
        description: crate::books::sanitize_description(row.get("description")).unwrap_or_default(),
        series: row
            .get::<Option<String>, _>("series_name")
            .map(|name| KoboSeries::new(name, series_index)),
        series_index,
        last_modified_epoch: row.get("last_modified_epoch"),
        download_size_bytes: row.get("download_size_bytes"),
        has_epub: row.get("has_epub"),
        has_cbz: row.get("has_cbz"),
    })
}

/// One book's per-user reading state, as the Kobo protocol wants it: a read
/// status, plus the position halves a device can act on.
#[derive(Debug, Clone, PartialEq)]
pub struct KoboBookState {
    /// The full status; each device maps it down to its own vocabulary.
    pub status: ReadingStatus,
    pub percent: Option<i64>,
    /// Opaque `CurrentBookmark.Location` JSON, echoed back verbatim.
    pub kobo_location: Option<String>,
    /// The stored CFI, when the freshest position came from the web/iOS
    /// reader. Sync-out derives a KoboSpan from it when `kobo_location`
    /// is absent; it is never emitted to the device directly.
    pub epub_cfi: Option<String>,
    /// The XPointer a KOReader device last wrote, verbatim; any newer
    /// position from another surface clears it.
    pub koreader_xpointer: Option<String>,
    /// The exact fraction KOReader sent through kosync beside that XPointer, cleared with it.
    pub koreader_percentage: Option<f64>,
    /// The `book_files` edition the position was taken in, when the writer named one.
    pub book_file_id: Option<i64>,
    /// Newest of the read-status and progress timestamps (the audio row's too
    /// on a follow link) — the value the per-device delta compares against its
    /// snapshot to decide whether a device's state is stale.
    pub state_updated_at: i64,
    /// The progress row's own event time (`COALESCE(client_updated_at,
    /// updated_at)`), 0 when the book has no progress row; the Kobo follow
    /// lane swaps in the listening position's time with its span. This — not
    /// [`Self::state_updated_at`], which is MAXed with the read-status
    /// clock — is the optimistic token for
    /// `progress::attach_derived_kobo_location`.
    pub progress_updated_at: i64,
    /// The read-status row's own event time, 0 when the book has no status
    /// row. Kept separate from [`Self::progress_updated_at`] because the
    /// device arbitrates `StatusInfo` and `CurrentBookmark` independently,
    /// each against its own clock — the MAXed value would claim the status
    /// moved every time only the position did.
    pub status_updated_at: i64,
    /// The device's last-reported `Statistics`, echoed back untouched.
    /// Absent from [`Self::state_updated_at`] on purpose: a
    /// stats-only change is no reason to re-push a book the device agrees
    /// with, and the block carries its own clock regardless.
    pub statistics: Option<crate::progress::KoboStatistics>,
}

/// Per-user reading state for `uuids`, keyed by book uuid. Books with neither a
/// read-status nor a progress row are absent; treat a miss as "unread, no
/// position", which is what a fresh book is.
pub async fn reading_state_for(
    pool: &SqlitePool,
    user_id: i64,
    uuids: &[String],
) -> Result<std::collections::HashMap<String, KoboBookState>, KoboError> {
    Ok(reading_state_read(pool, user_id, uuids).await?.0)
}

/// [`reading_state_for`] plus the server second the states were read in, taken from the same
/// statement as the rows (SQLite's `now` is fixed within one), so no stamp is later than it.
/// `record_synced` takes it as `read_at`. It is 0 when no state was read, and the earliest
/// statement's second when `uuids` spans chunks, which a sync page (100 books) never does.
pub async fn reading_state_read(
    pool: &SqlitePool,
    user_id: i64,
    uuids: &[String],
) -> Result<(std::collections::HashMap<String, KoboBookState>, i64), KoboError> {
    let mut out = std::collections::HashMap::with_capacity(uuids.len());
    let mut read_at: Option<i64> = None;
    // Each uuid binds twice, so half of `sync_books`'s 900 under SQLite's bind cap.
    for chunk in uuids.chunks(450) {
        for row in fetch_reading_state_chunk(pool, user_id, chunk).await? {
            let (uuid, state) = row_to_kobo_state(&row)?;
            let chunk_read_at: i64 = row.try_get("read_at")?;
            read_at = Some(read_at.map_or(chunk_read_at, |r| r.min(chunk_read_at)));
            out.insert(uuid, state);
        }
    }
    Ok((out, read_at.unwrap_or(0)))
}

/// The per-chunk union-and-join query text: `book_read_status` and
/// `reading_progress` can each have a row independently, so the two key
/// sets are unioned and both sides are left-joined onto it (SQLite has no
/// `FULL OUTER JOIN`). `placeholders` is shared by the two `IN (...)`
/// clauses that scope the union to this chunk's uuids. On a follow link the
/// audio row's clock joins the state's, so a listening move re-announces the
/// book to a device that already holds it.
fn reading_state_sql(placeholders: &str) -> String {
    format!(
        "WITH keys(book_uuid) AS (
             SELECT book_uuid FROM book_read_status
              WHERE user_id = ? AND book_uuid IN ({placeholders})
             UNION
             SELECT book_uuid FROM reading_progress
              WHERE user_id = ? AND format = 'epub' AND book_uuid IN ({placeholders})
         )
         SELECT k.book_uuid,
                rs.status AS status,
                rp.progress_percent AS progress_percent,
                rp.kobo_location AS kobo_location,
                rp.epub_cfi AS epub_cfi,
                rp.koreader_xpointer AS koreader_xpointer,
                rp.koreader_percentage AS koreader_percentage,
                rp.book_file_id AS book_file_id,
                rp.kobo_spent_reading_minutes AS kobo_spent_reading_minutes,
                rp.kobo_remaining_time_minutes AS kobo_remaining_time_minutes,
                rp.kobo_statistics_updated_at AS kobo_statistics_updated_at,
                COALESCE(rp.client_updated_at, rp.updated_at, 0)
                    AS progress_updated_at,
                COALESCE(rs.updated_at, 0) AS status_updated_at,
                MAX(
                    COALESCE(rs.updated_at, 0),
                    COALESCE(rp.client_updated_at, rp.updated_at, 0),
                    COALESCE(ap.client_updated_at, ap.updated_at, 0)
                ) AS state_updated_at,
                CAST(strftime('%s','now') AS INTEGER) AS read_at
           FROM keys k
           LEFT JOIN book_read_status rs
                  ON rs.book_uuid = k.book_uuid AND rs.user_id = ?
           LEFT JOIN reading_progress rp
                  ON rp.book_uuid = k.book_uuid AND rp.user_id = ? AND rp.format = 'epub'
           LEFT JOIN cross_format_links cl
                  ON cl.book_uuid = k.book_uuid AND cl.user_id = ? AND cl.follow = 1
           LEFT JOIN reading_progress ap
                  ON cl.id IS NOT NULL AND ap.book_uuid = k.book_uuid
                 AND ap.user_id = cl.user_id AND ap.format = 'audio'"
    )
}

/// Run [`reading_state_sql`] for one chunk of uuids, binding `user_id` and
/// the chunk into each of the query's parameter slots.
async fn fetch_reading_state_chunk(
    pool: &SqlitePool,
    user_id: i64,
    chunk: &[String],
) -> Result<Vec<sqlx::sqlite::SqliteRow>, KoboError> {
    let placeholders = std::iter::repeat_n("?", chunk.len())
        .collect::<Vec<_>>()
        .join(",");
    let sql = reading_state_sql(&placeholders);
    let mut q = sqlx::query(&sql).bind(user_id);
    for uuid in chunk {
        q = q.bind(uuid);
    }
    q = q.bind(user_id);
    for uuid in chunk {
        q = q.bind(uuid);
    }
    q = q.bind(user_id).bind(user_id).bind(user_id);
    Ok(q.fetch_all(pool).await?)
}

/// Parse one joined row into its `(uuid, state)` pair.
fn row_to_kobo_state(row: &sqlx::sqlite::SqliteRow) -> Result<(String, KoboBookState), KoboError> {
    let uuid: String = row.try_get("book_uuid")?;
    let status = row
        .try_get::<Option<String>, _>("status")?
        .map(|s| ReadingStatus::from_db(&s))
        .unwrap_or_default();
    let statistics = crate::progress::KoboStatistics {
        spent_reading_minutes: row.try_get("kobo_spent_reading_minutes")?,
        remaining_time_minutes: row.try_get("kobo_remaining_time_minutes")?,
        updated_at: row.try_get("kobo_statistics_updated_at")?,
    };
    let state = KoboBookState {
        status,
        // A row of NULLs is "no device ever reported": collapse it so
        // sync-out omits the block rather than emitting empties.
        statistics: (!statistics.is_empty()).then_some(statistics),
        percent: row.try_get::<Option<i64>, _>("progress_percent")?,
        kobo_location: row.try_get::<Option<String>, _>("kobo_location")?,
        epub_cfi: row.try_get::<Option<String>, _>("epub_cfi")?,
        koreader_xpointer: row.try_get::<Option<String>, _>("koreader_xpointer")?,
        koreader_percentage: row.try_get::<Option<f64>, _>("koreader_percentage")?,
        book_file_id: row.try_get::<Option<i64>, _>("book_file_id")?,
        state_updated_at: row.try_get::<i64, _>("state_updated_at")?,
        progress_updated_at: row.try_get::<i64, _>("progress_updated_at")?,
        status_updated_at: row.try_get::<i64, _>("status_updated_at")?,
    };
    Ok((uuid, state))
}

#[cfg(test)]
mod tests;
