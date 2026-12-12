//! The reading log's reads: each read numbered from the oldest, its total time,
//! and the sittings that fall inside it. Nothing here is stored — numbers and
//! spans are worked out on every read, so a delete closes the gaps for free.
//!
//! A sitting belongs to the read whose span holds its start. A read with an
//! unknown start begins where the previous one ended; an undated close ends where
//! the next one begins. Reads overlap only after a merge or backfill, and then
//! the later-started read takes the sitting.

use omnibus_shared::{ReadingAttempt, SessionLogEntry};
use sqlx::{Row, SqliteConnection};

use crate::stats::{book_sittings, BookSitting};

use super::attempts::Attempt;

/// One read with its working span, as [`assign_sittings`] places sittings in it.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Span {
    pub id: i64,
    pub start: i64,
    pub end: i64,
}

/// Order `reads` oldest first, by start, or end when the start is unknown, then id.
pub fn numbered(reads: &mut [Attempt]) {
    reads.sort_by_key(|r| (r.started_at.or(r.ended_at), r.id));
}

/// The span of each read in `reads`, which must already be [`numbered`].
pub fn spans(reads: &[Attempt]) -> Vec<Span> {
    let starts: Vec<i64> = reads
        .iter()
        .enumerate()
        .map(|(i, r)| {
            r.started_at
                .or_else(|| i.checked_sub(1).and_then(|p| reads[p].ended_at))
                .unwrap_or(i64::MIN)
        })
        .collect();
    reads
        .iter()
        .enumerate()
        .map(|(i, r)| {
            let end = match (r.ended_at, r.outcome) {
                (Some(end), _) => end,
                (None, omnibus_shared::ReadOutcome::Open) => i64::MAX,
                // An undated close: up to where the next read begins, if one does.
                (None, _) => starts.get(i + 1).copied().unwrap_or(i64::MAX),
            };
            Span {
                id: r.id,
                start: starts[i],
                end,
            }
        })
        .collect()
}

/// For each sitting, the id of the read it belongs to (`None`: no read holds it).
pub fn assign_sittings(spans: &[Span], sittings: &[BookSitting]) -> Vec<Option<i64>> {
    sittings
        .iter()
        .map(|s| {
            spans
                .iter()
                .filter(|r| r.start <= s.started_at && s.started_at <= r.end)
                .max_by_key(|r| (r.start, r.id))
                .map(|r| r.id)
        })
        .collect()
}

/// A book's reads for the log, newest first, with numbers, total times and, per
/// read id, its sittings newest first.
pub async fn reads_with_sittings(
    conn: &mut SqliteConnection,
    user_id: i64,
    book_uuid: &str,
    mut reads: Vec<Attempt>,
) -> Result<Vec<(ReadingAttempt, Vec<BookSitting>)>, sqlx::Error> {
    numbered(&mut reads);
    let spans = spans(&reads);
    let sittings: Vec<BookSitting> = book_sittings(conn, user_id, book_uuid, i64::MIN)
        .await?
        .into_iter()
        .filter(|s| s.secs >= crate::stats::sessionize::MIN_SITTING_SECS)
        .collect();
    let owners = assign_sittings(&spans, &sittings);
    let mut out: Vec<(ReadingAttempt, Vec<BookSitting>)> = reads
        .into_iter()
        .enumerate()
        .map(|(i, r)| {
            let mine: Vec<BookSitting> = sittings
                .iter()
                .zip(&owners)
                .filter(|(_, owner)| **owner == Some(r.id))
                .map(|(s, _)| s.clone())
                .rev()
                .collect();
            let attempt = ReadingAttempt {
                id: r.id,
                client_id: r.client_id,
                number: i64::try_from(i + 1).unwrap_or(i64::MAX),
                started_at: r.started_at,
                ended_at: r.ended_at,
                outcome: r.outcome,
                furthest_percent: r.furthest_percent,
                seconds: mine.iter().map(|s| s.secs).sum(),
                origin: r.origin,
                started_at_iso: None,
                ended_at_iso: None,
            }
            .with_iso();
            (attempt, mine)
        })
        .collect();
    out.reverse();
    Ok(out)
}

/// `sittings` as session-log entries on `book_uuid`, titled from the book.
pub async fn as_log_entries(
    conn: &mut SqliteConnection,
    book_uuid: &str,
    sittings: Vec<BookSitting>,
) -> Result<Vec<SessionLogEntry>, sqlx::Error> {
    let title: Option<String> = sqlx::query("SELECT title FROM books WHERE uuid = ?")
        .bind(book_uuid)
        .fetch_optional(&mut *conn)
        .await?
        .map(|r| r.try_get::<Option<String>, _>("title"))
        .transpose()?
        .flatten();
    let title = title.unwrap_or_else(|| "Untitled".to_owned());
    Ok(sittings
        .into_iter()
        .map(|s| {
            SessionLogEntry {
                book_uuid: book_uuid.to_owned(),
                title: title.clone(),
                format: s.format,
                started_at: s.started_at,
                ended_at: s.ended_at,
                seconds: s.secs,
                started_at_iso: None,
                ended_at_iso: None,
            }
            .with_iso()
        })
        .collect())
}
