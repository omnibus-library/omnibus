//! What a Kobo's `StatusInfo` may change. The device reports `ReadyToRead` for any
//! book it hasn't opened and `Reading` for any it has, so neither can mean a status
//! the reader chose: only `Finished` sets one, newest-wins on the device's clock.
//! Positions and sessions open reads on their own, through the common rules.
//!
//! A finished book reopens by status only on a device's own evidence of a reread:
//! its `TimesStartedReading` rising past the count that same device last sent, or a
//! `LastTimeStartedReading` after the latest finish. With neither, a `Reading` dated
//! after the finish counts only once the device has been delivered the finish, so a
//! Kobo that hasn't synced yet can't turn an Omnibus finish into a reread. Counts are
//! kept per device because two Kobos count separately. A reread evidenced in the
//! same report as `Finished` is recorded as one finished read, not opened and closed.

use omnibus_shared::{ReadOrigin, ReadingStatus, SetReadStatus};
use sqlx::{Sqlite, Transaction};

use crate::read_status::{self, Activity, PastFinish, ReadStatusError};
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

/// One `StatusInfo` block from one device, its clocks already parsed and clamped to now.
#[derive(Debug, Clone, Copy)]
pub struct StatusReport {
    /// The `kobo_devices` row that sent it: counts and deliveries are per device.
    pub device_id: i64,
    pub status: Option<KoboStatus>,
    /// The block's own `LastModified`, when it sent one.
    pub status_at: Option<i64>,
    /// When the change happened: `status_at`, else the entry's stamp, else now.
    pub at: i64,
    /// `TimesStartedReading`, when it sent one.
    pub times_started: Option<i64>,
    /// `LastTimeStartedReading`, when it sent one that parses.
    pub last_started: Option<i64>,
}

/// What a finished book's stored state tells [`reread_evidence`].
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct FinishFacts {
    /// The latest finished read's end; `None` for a finish of unknown date.
    pub ended_at: Option<i64>,
    /// The count this device last sent, `None` until it sends one.
    pub stored_count: Option<i64>,
    /// This device was already sent the state holding the finish.
    pub delivered: bool,
}

/// Apply a Kobo's `StatusInfo` for `book_uuid`: record or open a reread on the
/// device's evidence, else finish the book if the device says `Finished`.
/// `BookNotFound` for a uuid no book has. Never sets Unread or Reading.
pub async fn apply_status_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    report: &StatusReport,
) -> Result<(), ReadStatusError> {
    let canonical = resolve_canonical_book_uuid_exec(&mut **tx, book_uuid)
        .await?
        .ok_or(ReadStatusError::BookNotFound)?;
    let stored = stored_status(tx, user_id, &canonical).await?;
    if let Some((ReadingStatus::Finished, finished_at, changed_at)) = stored {
        let facts = FinishFacts {
            ended_at: finished_at,
            stored_count: stored_times_started(tx, report.device_id, book_uuid, &canonical).await?,
            delivered: delivered_since(tx, report.device_id, book_uuid, &canonical, changed_at)
                .await?,
        };
        if let Some(started_at) = reread_evidence(report, &facts) {
            return apply_reread(tx, user_id, &canonical, report, started_at).await;
        }
    }
    if report.status != Some(KoboStatus::Finished) {
        return Ok(());
    }
    // A finished book has nothing to add, and rewriting it would move its clock.
    if matches!(stored, Some((ReadingStatus::Finished, _, _))) {
        return Ok(());
    }
    let finish = SetReadStatus::new(canonical, ReadingStatus::Finished);
    read_status::set_read_status_at_from_tx(tx, user_id, &finish, report.at, ReadOrigin::Kobo)
        .await?;
    Ok(())
}

/// Act on evidence of a reread that began at `started_at` (when known): a `Finished`
/// in the same report is a whole read, recorded as one; anything else opens it.
async fn apply_reread(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    report: &StatusReport,
    started_at: Option<i64>,
) -> Result<(), ReadStatusError> {
    if report.status == Some(KoboStatus::Finished) {
        let finish = PastFinish {
            started_at,
            ended_at: report.at,
            new_read: true,
        };
        read_status::record_past_finish_tx(tx, user_id, book_uuid, &finish, ReadOrigin::Kobo)
            .await?;
        return Ok(());
    }
    let reread = Activity {
        at: started_at.unwrap_or(report.at),
        moved: false,
        forward: false,
        percent: None,
        session_recorded: false,
        device_reread: true,
        handle: None,
        origin: ReadOrigin::Kobo,
    };
    read_status::record_activity_tx(tx, user_id, book_uuid, &reread).await
}

/// Whether `report` shows the device started a finished book again, and if so when
/// that read began, when the evidence says (`Some(None)`: began, time unknown). A
/// count is evidence only against one the same device sent before.
pub fn reread_evidence(report: &StatusReport, facts: &FinishFacts) -> Option<Option<i64>> {
    let after_finish = |t: i64| facts.ended_at.is_some_and(|end| t > end);
    let last_started = report.last_started.filter(|&t| after_finish(t));
    let count = report.times_started.zip(facts.stored_count);
    if count.is_some_and(|(n, s)| n > s) || last_started.is_some() {
        return Some(last_started);
    }
    // With no count to compare and no start time, a dated `Reading` stands in, but
    // only from a device that knew the book was finished.
    let undecided = count.is_none() && report.last_started.is_none();
    let reading_since = report.status == Some(KoboStatus::Reading)
        && facts.delivered
        && report.status_at.is_some_and(after_finish);
    (undecided && reading_since).then_some(report.status_at)
}

/// Keep `count` as the `TimesStartedReading` device `device_id` last sent for
/// `book_uuid`, on its sync row; returns whether a row was updated. A book the
/// device was never delivered has no row, and keeps no count.
pub async fn store_times_started_tx(
    tx: &mut Transaction<'_, Sqlite>,
    device_id: i64,
    book_uuid: &str,
    count: i64,
) -> Result<bool, ReadStatusError> {
    let canonical = resolve_canonical_book_uuid_exec(&mut **tx, book_uuid)
        .await?
        .ok_or(ReadStatusError::BookNotFound)?;
    let result = sqlx::query(
        "UPDATE kobo_books_sync SET times_started_reading = ?1
          WHERE device_id = ?2 AND book_uuid IN (?3, ?4)",
    )
    .bind(count)
    .bind(device_id)
    .bind(book_uuid)
    .bind(&canonical)
    .execute(&mut **tx)
    .await?;
    Ok(result.rows_affected() > 0)
}

/// The stored status, the latest finish's end and when the status last changed;
/// `None` for a book never touched.
async fn stored_status(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
) -> Result<Option<(ReadingStatus, Option<i64>, i64)>, sqlx::Error> {
    let row: Option<(String, Option<i64>, i64)> = sqlx::query_as(
        "SELECT status, finished_at, updated_at FROM book_read_status
          WHERE user_id = ? AND book_uuid = ?",
    )
    .bind(user_id)
    .bind(book_uuid)
    .fetch_optional(&mut **tx)
    .await?;
    Ok(row.map(|(status, at, changed)| (ReadingStatus::from_db(&status), at, changed)))
}

/// The `TimesStartedReading` device `device_id` last sent for the book, under the
/// uuid it knows it by or the canonical one; `None` until it sends one.
async fn stored_times_started(
    tx: &mut Transaction<'_, Sqlite>,
    device_id: i64,
    book_uuid: &str,
    canonical: &str,
) -> Result<Option<i64>, sqlx::Error> {
    let stored: Option<Option<i64>> = sqlx::query_scalar(
        "SELECT MAX(times_started_reading) FROM kobo_books_sync
          WHERE device_id = ? AND book_uuid IN (?, ?)",
    )
    .bind(device_id)
    .bind(book_uuid)
    .bind(canonical)
    .fetch_optional(&mut **tx)
    .await?;
    Ok(stored.flatten())
}

/// Whether device `device_id` was sent a state at least as new as `changed_at`:
/// `kobo_books_sync.synced_at` holds the stamp of the state last delivered.
async fn delivered_since(
    tx: &mut Transaction<'_, Sqlite>,
    device_id: i64,
    book_uuid: &str,
    canonical: &str,
    changed_at: i64,
) -> Result<bool, sqlx::Error> {
    sqlx::query_scalar(
        "SELECT EXISTS(SELECT 1 FROM kobo_books_sync
                        WHERE device_id = ? AND book_uuid IN (?, ?) AND synced_at >= ?)",
    )
    .bind(device_id)
    .bind(book_uuid)
    .bind(canonical)
    .bind(changed_at)
    .fetch_one(&mut **tx)
    .await
}

#[cfg(test)]
mod tests;
