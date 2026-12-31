//! Reverse-chronological reading-session log — the per-sitting detail behind
//! the aggregates the rest of `db::stats` reports. Reads the same
//! `reading_sessions` / `listening_sessions` tables, stitched into sittings by
//! [`sessionize`], for one user and optionally one book.

use omnibus_shared::{SessionCursor, SessionFormat, SessionLogEntry, SessionLogPage};
use sqlx::{Row, SqliteConnection, SqlitePool};

use super::{sessionize, StatsError};

#[cfg(test)]
mod tests;

/// Page size when a caller names none.
pub const SESSION_LOG_DEFAULT_LIMIT: i64 = 25;

/// Hard ceiling on a page. The log grows for as long as the reader does, so
/// the bound is the server's to set, not the caller's — a client asking for
/// more gets this many.
pub const SESSION_LOG_MAX_LIMIT: i64 = 100;

/// One `(book_uuid, started_at, ended_at, secs, is_audio)` union of every
/// checkpoint row a user recorded, in either table; `kept_only` leaves out the
/// books the reader excludes from their stats. Bind order is `user_id, user_id`.
// `book_uuid` is read straight off the row, not resolved through the merge ledger:
// `record_session_tx` and `merge::transaction`'s `RETARGET_TABLES` already keep it
// canonical, and resolving would defeat the `(user_id, book_uuid)` index.
fn user_session_rows(kept_only: bool) -> String {
    let (kept_r, kept_l) = if kept_only {
        (
            format!("AND {}", kept!("reading_sessions")),
            format!("AND {}", kept!("listening_sessions")),
        )
    } else {
        (String::new(), String::new())
    };
    format!(
        "SELECT book_uuid, started_at, ended_at, seconds_read AS secs, 0 AS is_audio \
           FROM reading_sessions WHERE user_id = ? {kept_r} \
         UNION ALL \
         SELECT book_uuid, started_at, ended_at, seconds_listened, 1 \
           FROM listening_sessions WHERE user_id = ? {kept_l}"
    )
}

/// The page query. `book_scoped` adds the canonical-uuid filter, `cursored`
/// the keyset predicate; both are threaded as binds by [`session_log`], which
/// owns the matching bind order.
fn page_sql(book_scoped: bool, cursored: bool) -> String {
    // A book's own log keeps its excluded sittings; only the all-books log leaves them out.
    let rows = if book_scoped {
        format!(
            "SELECT * FROM ({}) WHERE book_uuid = ?",
            user_session_rows(false)
        )
    } else {
        user_session_rows(true)
    };
    let sittings = sessionize::stitched(&rows);
    let min_secs = sessionize::MIN_SITTING_SECS;
    // Keyset, not offset: a session landing mid-scroll shifts every later
    // page under an offset, which repeats or skips a sitting. Ordering and
    // predicate name the same `(started_at, book_uuid)` pair, so a tie
    // between two books that started in the same second still advances.
    let keyset = if cursored {
        "AND (s.started_at < ? OR (s.started_at = ? AND s.book_uuid < ?)) "
    } else {
        ""
    };
    format!(
        "SELECT s.book_uuid AS book_uuid, s.started_at AS started_at, \
                s.ended_at AS ended_at, s.secs AS secs, \
                s.min_audio AS min_audio, s.max_audio AS max_audio, \
                COALESCE(b.title, 'Untitled') AS title \
         FROM ({sittings}) s \
         LEFT JOIN books b ON b.uuid = s.book_uuid \
         WHERE s.secs >= {min_secs} {keyset}\
         ORDER BY s.started_at DESC, s.book_uuid DESC \
         LIMIT ?"
    )
}

/// One page of a user's session log, newest sitting first. `book_uuid` scopes the log
/// to one book, resolved to the canonical `books.uuid` first; an unresolvable uuid
/// yields an empty page, not an error. `before` continues a previous page (`None`:
/// newest); `limit` is clamped into `1..=`[`SESSION_LOG_MAX_LIMIT`]. Entries are stitched
/// sittings of at least [`sessionize::MIN_SITTING_SECS`], as [`super::book_insights`] counts.
pub async fn session_log(
    pool: &SqlitePool,
    user_id: i64,
    book_uuid: Option<&str>,
    before: Option<&SessionCursor>,
    limit: i64,
) -> Result<SessionLogPage, StatsError> {
    let limit = limit.clamp(1, SESSION_LOG_MAX_LIMIT);
    if book_uuid.is_none() {
        super::refresh_exclusions(pool, user_id).await?;
    }
    let canonical = match book_uuid {
        Some(uuid) => match crate::books::resolve_canonical_book_uuid(pool, uuid).await? {
            Some(resolved) => Some(resolved),
            None => return Ok(SessionLogPage::default()),
        },
        None => None,
    };

    let sql = page_sql(canonical.is_some(), before.is_some());
    let mut query = sqlx::query(&sql).bind(user_id).bind(user_id);
    if let Some(uuid) = &canonical {
        query = query.bind(uuid);
    }
    if let Some(cursor) = before {
        query = query
            .bind(cursor.started_at)
            .bind(cursor.started_at)
            .bind(&cursor.book_uuid);
    }
    // One row past the page so "is there more" is answered by what came back
    // rather than by whether the page filled — which would hand out a cursor
    // to an empty final page on an exact multiple.
    let rows = query.bind(limit + 1).fetch_all(pool).await?;

    let has_more = i64::try_from(rows.len()).unwrap_or(i64::MAX) > limit;
    let mut entries: Vec<SessionLogEntry> = rows
        .into_iter()
        .map(|r| {
            let min_audio: i64 = r.get("min_audio");
            let max_audio: i64 = r.get("max_audio");
            SessionLogEntry {
                book_uuid: r.get("book_uuid"),
                title: r.get("title"),
                format: session_format(min_audio, max_audio),
                started_at: r.get("started_at"),
                ended_at: r.get("ended_at"),
                seconds: r.get("secs"),
                started_at_iso: None,
                ended_at_iso: None,
            }
            .with_iso()
        })
        .collect();
    entries.truncate(usize::try_from(limit).unwrap_or(usize::MAX));

    let next_before = has_more
        .then(|| entries.last().map(|e| e.cursor().encode()))
        .flatten();
    Ok(SessionLogPage {
        entries,
        next_before,
    })
}

/// One stitched sitting on one book, whatever its length.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct BookSitting {
    pub started_at: i64,
    pub ended_at: i64,
    pub secs: i64,
    pub format: SessionFormat,
}

/// Every stitched sitting `user_id` recorded on canonical `book_uuid`, built from the
/// session rows starting at or after `since`, oldest first and unfiltered by length.
/// Takes a connection so a write transaction can ask mid-write.
pub async fn book_sittings(
    conn: &mut SqliteConnection,
    user_id: i64,
    book_uuid: &str,
    since: i64,
) -> Result<Vec<BookSitting>, sqlx::Error> {
    let rows = "SELECT book_uuid, started_at, ended_at, seconds_read AS secs, 0 AS is_audio \
                  FROM reading_sessions WHERE user_id = ?1 AND book_uuid = ?2 AND started_at >= ?3 \
                UNION ALL \
                SELECT book_uuid, started_at, ended_at, seconds_listened, 1 \
                  FROM listening_sessions \
                 WHERE user_id = ?1 AND book_uuid = ?2 AND started_at >= ?3";
    let sql = format!(
        "SELECT started_at, ended_at, secs, min_audio, max_audio FROM ({}) ORDER BY started_at",
        sessionize::stitched(rows)
    );
    let rows = sqlx::query(&sql)
        .bind(user_id)
        .bind(book_uuid)
        .bind(since)
        .fetch_all(conn)
        .await?;
    Ok(rows
        .into_iter()
        .map(|r| BookSitting {
            started_at: r.get("started_at"),
            ended_at: r.get("ended_at"),
            secs: r.get("secs"),
            format: session_format(r.get("min_audio"), r.get("max_audio")),
        })
        .collect())
}

/// Which tables fed a stitched sitting, from the stitch's `is_audio` bounds.
fn session_format(min_audio: i64, max_audio: i64) -> SessionFormat {
    match (min_audio, max_audio) {
        (0, 0) => SessionFormat::Reading,
        (0, _) => SessionFormat::Mixed,
        _ => SessionFormat::Listening,
    }
}
