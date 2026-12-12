//! What a Kobo's `StatusInfo` may change. The device reports `ReadyToRead` for any
//! book it hasn't opened and `Reading` for any it has, so neither can mean a status
//! the reader chose: only `Finished` sets one, newest-wins on the device's clock.
//! Positions open reads on their own, through the progress upsert.
//!
//! A finished book with no open read reopens as a reread on device evidence: its
//! `TimesStartedReading` rising past the highest count stored, or `Reading` dated
//! after the latest finish. The date check stops a Kobo that hasn't synced yet from
//! turning an Omnibus finish into a reread.

use omnibus_shared::{ReadOrigin, ReadingStatus, SetReadStatus};
use sqlx::{Sqlite, Transaction};

use crate::read_status::{self, Activity, ReadStatusError};
use crate::resolve_canonical_book_uuid_exec;

/// A Kobo `StatusInfo.Status` token.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum KoboStatus {
    ReadyToRead,
    Reading,
    Finished,
}

impl KoboStatus {
    /// Parse a device token; `None` for one the firmware isn't known to send.
    pub fn from_token(token: &str) -> Option<Self> {
        match token {
            "ReadyToRead" => Some(Self::ReadyToRead),
            "Reading" => Some(Self::Reading),
            "Finished" => Some(Self::Finished),
            _ => None,
        }
    }
}

/// One `StatusInfo` block, with its clocks already parsed and clamped to now.
#[derive(Debug, Clone, Copy)]
pub struct StatusReport {
    pub status: Option<KoboStatus>,
    /// The block's own `LastModified`, when it sent one.
    pub status_at: Option<i64>,
    /// When the change happened: `status_at`, else the entry's stamp, else now.
    pub at: i64,
    /// `TimesStartedReading`, when it sent one.
    pub times_started: Option<i64>,
}

/// Apply a Kobo's `StatusInfo` for `book_uuid`: open a reread on device evidence,
/// then finish the book if the device says `Finished`. `BookNotFound` for a uuid no
/// book has. Never sets Unread or Reading.
pub async fn apply_status_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    report: &StatusReport,
) -> Result<(), ReadStatusError> {
    let book_uuid = resolve_canonical_book_uuid_exec(&mut **tx, book_uuid)
        .await?
        .ok_or(ReadStatusError::BookNotFound)?;
    if let Some((ReadingStatus::Finished, finished_at)) =
        stored_status(tx, user_id, &book_uuid).await?
    {
        let stored = stored_times_started(tx, user_id, &book_uuid).await?;
        if reread_evidence(report, finished_at, stored) {
            let reread = Activity {
                at: report.at,
                moved: false,
                forward: false,
                percent: None,
                session_recorded: false,
                device_reread: true,
                handle: None,
                origin: ReadOrigin::Kobo,
            };
            read_status::record_activity_tx(tx, user_id, &book_uuid, &reread).await?;
        }
    }
    if report.status != Some(KoboStatus::Finished) {
        return Ok(());
    }
    // A finished book has nothing to add, and rewriting it would move its clock.
    let current = stored_status(tx, user_id, &book_uuid).await?;
    if matches!(current, Some((ReadingStatus::Finished, _))) {
        return Ok(());
    }
    let finish = SetReadStatus::new(book_uuid, ReadingStatus::Finished);
    read_status::set_read_status_at_from_tx(tx, user_id, &finish, report.at, ReadOrigin::Kobo)
        .await?;
    Ok(())
}

/// Whether `report` says the device started a finished book again. A first count
/// (none stored) is not evidence, and neither is a finish of unknown date.
fn reread_evidence(report: &StatusReport, finished_at: Option<i64>, stored: Option<i64>) -> bool {
    let restarted = matches!((report.times_started, stored), (Some(n), Some(s)) if n > s);
    let reading_since = report.status == Some(KoboStatus::Reading)
        && matches!((report.status_at, finished_at), (Some(at), Some(end)) if at > end);
    restarted || reading_since
}

/// Raise the stored `TimesStartedReading` for `book_uuid` to `count`; returns whether a
/// row was updated. UPDATE, not upsert: the count annotates the epub position row,
/// which a Kobo's bookmark creates.
pub async fn store_times_started_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    count: i64,
) -> Result<bool, ReadStatusError> {
    let book_uuid = resolve_canonical_book_uuid_exec(&mut **tx, book_uuid)
        .await?
        .ok_or(ReadStatusError::BookNotFound)?;
    let result = sqlx::query(
        "UPDATE reading_progress
            SET kobo_times_started_reading = MAX(COALESCE(kobo_times_started_reading, ?1), ?1)
          WHERE user_id = ?2 AND book_uuid = ?3 AND format = 'epub'",
    )
    .bind(count)
    .bind(user_id)
    .bind(&book_uuid)
    .execute(&mut **tx)
    .await?;
    Ok(result.rows_affected() > 0)
}

/// The stored status and the latest finish's end, `None` for a book never touched.
async fn stored_status(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
) -> Result<Option<(ReadingStatus, Option<i64>)>, sqlx::Error> {
    let row: Option<(String, Option<i64>)> = sqlx::query_as(
        "SELECT status, finished_at FROM book_read_status WHERE user_id = ? AND book_uuid = ?",
    )
    .bind(user_id)
    .bind(book_uuid)
    .fetch_optional(&mut **tx)
    .await?;
    Ok(row.map(|(status, at)| (ReadingStatus::from_db(&status), at)))
}

/// The highest `TimesStartedReading` stored for the book, `None` until one arrives.
async fn stored_times_started(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
) -> Result<Option<i64>, sqlx::Error> {
    let stored: Option<Option<i64>> = sqlx::query_scalar(
        "SELECT kobo_times_started_reading FROM reading_progress
          WHERE user_id = ? AND book_uuid = ? AND format = 'epub'",
    )
    .bind(user_id)
    .bind(book_uuid)
    .fetch_optional(&mut **tx)
    .await?;
    Ok(stored.flatten())
}

#[cfg(test)]
mod tests;
