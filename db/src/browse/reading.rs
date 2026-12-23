//! Per-reader overlays on the browse surfaces: how far one reader is through
//! each author ([`author_reading`]) and each series ([`series_reading`]), and
//! where they are in each of a set of books ([`book_reading`]). Kept apart from the library-wide rows in the
//! parent module, which every reader shares and other surfaces reuse.
//!
//! A book's status is the stored one; with none stored, a saved position
//! counts as reading, the rule the Continue rail already applies. Rereading
//! counts as finished, Want to read as unread, and DNF on its own.

use omnibus_shared::{
    AuthorReading, BookReading, EbookMetadata, ProgressFormat, ReadStatus, ReadingStatus,
    SeriesReading,
};
use sqlx::{Row, SqlitePool};

use crate::metadata_overrides::sql::{
    effective_authors_sql, effective_series_sql, override_present_sql, overrides_win_sql,
};
use crate::progress::{resolve_listening, ProgressError};

use super::{numbered_placeholders, visible, BrowseError};

/// The latest position per book for the reader bound as `?1`, by client
/// event time. SQLite takes the bare columns from the row holding the MAX.
const LATEST_POSITION_CTE: &str = "pos AS (
    SELECT rp.book_uuid,
           rp.progress_percent AS percent,
           rp.format,
           rp.book_file_id,
           rp.audio_position_seconds,
           MAX(COALESCE(rp.client_updated_at, rp.updated_at)) AS at
      FROM reading_progress rp
     WHERE rp.user_id = ?1
     GROUP BY rp.book_uuid
)";

/// Finished/reading/DNF counts and the latest read time for every author with a
/// book the reader `user_id` has opened or marked, over the same visible,
/// override-aware membership [`super::list_authors`] counts.
pub async fn author_reading(
    pool: &SqlitePool,
    user_id: i64,
    library_paths: &[&str],
) -> Result<Vec<AuthorReading>, BrowseError> {
    let sql = reading_sql(library_paths.len(), effective_authors_sql!(), "author_id");
    let rows = fetch_reading(pool, &sql, user_id, library_paths).await?;
    Ok(rows
        .iter()
        .map(|r| AuthorReading {
            author_id: r.get("group_id"),
            finished: count(r.get("finished")),
            reading: count(r.get("reading")),
            dnf: count(r.get("dnf")),
            last_read_at: r.get("last_read_at"),
        })
        .collect())
}

/// [`author_reading`] for series: the counts per series over the membership
/// [`super::list_series`] counts.
pub async fn series_reading(
    pool: &SqlitePool,
    user_id: i64,
    library_paths: &[&str],
) -> Result<Vec<SeriesReading>, BrowseError> {
    let rows = series_reading_counts(pool, user_id, library_paths).await?;
    Ok(rows.into_iter().map(|(counts, _)| counts).collect())
}

/// [`series_reading`] with how many of each series' books are being reread, which its
/// `finished` already counts and the series list needs apart.
pub async fn series_reading_counts(
    pool: &SqlitePool,
    user_id: i64,
    library_paths: &[&str],
) -> Result<Vec<(SeriesReading, usize)>, BrowseError> {
    let sql = reading_sql(library_paths.len(), effective_series_sql!(), "series_id");
    let rows = fetch_reading(pool, &sql, user_id, library_paths).await?;
    Ok(rows
        .iter()
        .map(|r| {
            let counts = SeriesReading {
                series_id: r.get("group_id"),
                finished: count(r.get("finished")),
                reading: count(r.get("reading")),
                dnf: count(r.get("dnf")),
                last_read_at: r.get("last_read_at"),
            };
            (counts, count(r.get("rereading")))
        })
        .collect())
}

/// Runs a [`reading_sql`] query: `?1` is the reader, `?2..` the paths.
async fn fetch_reading(
    pool: &SqlitePool,
    sql: &str,
    user_id: i64,
    library_paths: &[&str],
) -> Result<Vec<sqlx::sqlite::SqliteRow>, BrowseError> {
    let mut q = sqlx::query(sql).bind(user_id);
    for path in library_paths {
        q = q.bind(*path);
    }
    Ok(q.fetch_all(pool).await?)
}

/// Per-group reading counts over `effective`, a membership query yielding
/// `book_id` and the `group` id column; each row's id comes back as `group_id`.
fn reading_sql(n: usize, effective: &str, group: &str) -> String {
    let ph = numbered_placeholders(2, n);
    let vis = visible("b", "l");
    format!(
        r"
        WITH {LATEST_POSITION_CTE},
        lib_paths(p) AS (VALUES {ph}),
        effective AS (
            SELECT e.{group} AS group_id, e.book_id
              FROM ({effective}) e
              JOIN books b ON b.id = e.book_id
              JOIN scan_roots l ON l.id = b.library_id
             WHERE {vis}
        ),
        state AS (
            SELECT b.id AS book_id,
                   COALESCE(rs.status, 'reading') AS status,
                   COALESCE(pos.at,
                            CASE WHEN rs.status NOT IN ('unread', 'want_to_read')
                                 THEN rs.updated_at END) AS at
              FROM books b
              LEFT JOIN book_read_status rs
                     ON rs.user_id = ?1 AND rs.book_uuid = b.uuid
              LEFT JOIN pos ON pos.book_uuid = b.uuid
             WHERE rs.book_uuid IS NOT NULL OR pos.book_uuid IS NOT NULL
        )
        SELECT e.group_id,
               SUM(s.status IN ('finished', 'rereading')) AS finished,
               SUM(s.status = 'reading') AS reading,
               SUM(s.status = 'dnf') AS dnf,
               SUM(s.status = 'rereading') AS rereading,
               MAX(CASE WHEN s.status NOT IN ('unread', 'want_to_read') THEN s.at END)
                   AS last_read_at
          FROM effective e
          JOIN state s ON s.book_id = e.book_id
         GROUP BY e.group_id
        "
    )
}

/// The reader `user_id`'s state on each of `book_uuids` they have opened or
/// marked; the rest are left out, which reads as unread with no position.
pub async fn book_reading(
    pool: &SqlitePool,
    user_id: i64,
    book_uuids: &[String],
) -> Result<Vec<BookReading>, BrowseError> {
    if book_uuids.is_empty() {
        return Ok(Vec::new());
    }
    let wanted = serde_json::to_string(book_uuids).unwrap_or_else(|_| "[]".into());
    let sql = format!(
        "WITH {LATEST_POSITION_CTE}
         SELECT w.value AS book_uuid, rs.status, rs.updated_at AS status_at,
                pos.percent, pos.format, pos.book_file_id, pos.audio_position_seconds,
                pos.at AS pos_at
           FROM json_each(?2) w
           LEFT JOIN book_read_status rs
                  ON rs.user_id = ?1 AND rs.book_uuid = w.value
           LEFT JOIN pos ON pos.book_uuid = w.value
          WHERE rs.book_uuid IS NOT NULL OR pos.book_uuid IS NOT NULL"
    );
    let rows = sqlx::query(&sql)
        .bind(user_id)
        .bind(wanted)
        .fetch_all(pool)
        .await?;
    let mut out = Vec::with_capacity(rows.len());
    for row in &rows {
        let mut reading = map_book_reading(row);
        if reading.format == Some(ProgressFormat::Audio) {
            resolve_audio(pool, &mut reading, row.get("audio_position_seconds")).await?;
        }
        out.push(reading);
    }
    Ok(out)
}

/// An audio position stores no percent, and its file id can name a file the
/// reindex has since replaced, so both come from [`resolve_listening`] — the
/// Continue rail's resolution — rather than the row.
async fn resolve_audio(
    pool: &SqlitePool,
    reading: &mut BookReading,
    position_seconds: Option<f64>,
) -> Result<(), BrowseError> {
    let point = match resolve_listening(
        pool,
        &reading.book_uuid,
        reading.book_file_id,
        position_seconds,
    )
    .await
    {
        Ok(point) => point,
        Err(ProgressError::Sqlx(e)) => return Err(BrowseError::Db(e)),
        // Only an upsert raises this; a read of a vanished book has nothing to resume.
        Err(ProgressError::BookNotFound) => None,
    };
    reading.book_file_id = point.map(|p| p.book_file_id);
    reading.percent = point.and_then(|p| p.percent);
    Ok(())
}

/// The uuids [`book_reading`] takes, from a list of books.
pub fn book_uuids(books: &[EbookMetadata]) -> Vec<String> {
    books
        .iter()
        .filter_map(|b| b.unique_identifier.clone())
        .collect()
}

/// One [`book_reading`] row to the wire type.
fn map_book_reading(r: &sqlx::sqlite::SqliteRow) -> BookReading {
    let reading_status = r
        .get::<Option<String>, _>("status")
        .map_or(ReadingStatus::Reading, |s| ReadingStatus::from_db(&s));
    let status = ReadStatus::from(reading_status);
    // The position's client time, as the Continue rail orders by: a status
    // stamps server receipt, so a replayed offline write would read as today.
    // A book marked unread hasn't been read lately, whatever it kept.
    let pos_at: Option<i64> = r.get("pos_at");
    let status_at: Option<i64> = r.get("status_at");
    let last_read_at = (status != ReadStatus::Unread)
        .then(|| pos_at.or(status_at))
        .flatten();
    BookReading {
        book_uuid: r.get("book_uuid"),
        status,
        reading_status,
        percent: r.get("percent"),
        format: r
            .get::<Option<String>, _>("format")
            .map(|f| crate::progress::parse_format(&f)),
        book_file_id: r.get("book_file_id"),
        last_read_at,
    }
}

/// A SQL `SUM` (an `i64`, never negative here) as a count.
fn count(n: i64) -> usize {
    usize::try_from(n).unwrap_or(0)
}

#[cfg(test)]
mod tests;
