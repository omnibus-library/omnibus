//! Reads opened by reading rather than by choice: every accepted position and
//! every recorded session reports here. A moving position opens a read on an
//! Unread or Want to read book; a finished or DNF book reopens only on real
//! reading — a sitting of five minutes, or one that ends a point past where it
//! began — or a device reporting a reread.
//!
//! Real reading is judged on the stitched *sitting*, not the row: clients flush
//! checkpoint rows on a timer, so one sitting arrives as many short ones. Both
//! triggers (a session landing, a percent landing) evaluate the same stored
//! state, so the answer doesn't depend on which arrives first.

use omnibus_shared::{ReadOrigin, ReadOutcome, ReadingStatus};
use sqlx::{Sqlite, Transaction};

use crate::stats::sessionize::{IDLE_GAP_SECS, MIN_SITTING_SECS};
use crate::stats::{book_sittings, BookSitting};

use super::attempts::{self, NewRead};
use super::derive::latest_closed;
use super::rules::{self, ChosenRule};

/// A sitting this long reopens a finished or DNF book on its own.
const REAL_READING_SECS: i64 = 300;

/// What one accepted position or session says about a book.
#[derive(Debug, Clone, Copy)]
pub struct Activity<'a> {
    /// When it happened, in unix seconds: the position's or session's own time.
    pub at: i64,
    /// The stored position changed.
    pub moved: bool,
    /// The position moved forward.
    pub forward: bool,
    /// The whole-book percent the position now holds, when known.
    pub percent: Option<i64>,
    /// A session row was just inserted, ending at `at`.
    pub session_recorded: bool,
    /// A device reported starting the book again.
    pub device_reread: bool,
    /// The device's handle for a read this opens.
    pub handle: Option<&'a str>,
    pub origin: ReadOrigin,
}

impl<'a> Activity<'a> {
    /// An accepted position write.
    pub fn position(
        at: i64,
        moved: bool,
        forward: bool,
        percent: Option<i64>,
        handle: Option<&'a str>,
        origin: ReadOrigin,
    ) -> Self {
        Self {
            at,
            moved,
            forward,
            percent,
            session_recorded: false,
            device_reread: false,
            handle,
            origin,
        }
    }

    /// A session row that was just inserted, ending at `ended_at`.
    pub fn session(ended_at: i64, handle: Option<&'a str>, origin: ReadOrigin) -> Self {
        Self {
            at: ended_at,
            moved: false,
            forward: false,
            percent: None,
            session_recorded: true,
            device_reread: false,
            handle,
            origin,
        }
    }
}

/// Report `activity` on canonical `book_uuid`. With a read open this is one
/// statement: it raises the read's furthest percent and marks reading in it. With
/// none, it may open one under the position or real-reading rule.
pub async fn record_activity_tx(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    activity: &Activity<'_>,
) -> Result<(), sqlx::Error> {
    // A session counts as reading in a read only once its sitting holds a minute,
    // the floor the session log draws, so a read whose log would be empty is the
    // one a switch-away removes.
    let reading_in = activity.forward
        || (activity.session_recorded
            && sitting_holding(tx, user_id, book_uuid, activity.at)
                .await?
                .is_some_and(|s| s.secs >= MIN_SITTING_SECS));
    if note_on_open_read(tx, user_id, book_uuid, activity, reading_in).await? {
        return Ok(());
    }
    let prior = rules::load_prior(tx, user_id, book_uuid).await?;
    let status = prior.as_ref().map_or(ReadingStatus::Unread, |p| p.status);
    let opened = match status {
        ReadingStatus::Unread | ReadingStatus::WantToRead => {
            let chosen_at = prior.as_ref().and_then(|p| p.chosen).map(|(_, t)| t);
            // An in-flight older write must not reopen a book the reader just marked
            // Unread; one stamped the same second wins, as an explicit status does.
            let opens = activity.moved && chosen_at.is_none_or(|t| activity.at >= t);
            opens.then_some(Opening {
                started_at: activity.at,
                last_activity_at: reading_in.then_some(activity.at),
            })
        }
        ReadingStatus::Finished | ReadingStatus::Dnf => {
            reopening(tx, user_id, book_uuid, status, activity).await?
        }
        // A read is open in these, so the statement above already caught it.
        ReadingStatus::Reading | ReadingStatus::Rereading => None,
    };
    let Some(opening) = opened else {
        return Ok(());
    };
    let read = NewRead {
        started_at: Some(opening.started_at),
        ended_at: None,
        outcome: ReadOutcome::Open,
        furthest_percent: activity.percent,
        last_activity_at: opening.last_activity_at,
        client_id: None,
        origin: activity.origin,
    };
    rules::record_with_handle(tx, user_id, book_uuid, read, activity.handle).await?;
    let chosen = ChosenRule::Keep(prior.as_ref().and_then(|p| p.chosen));
    rules::rewrite_summary_tx(
        tx,
        user_id,
        book_uuid,
        prior.as_ref(),
        chosen,
        activity.at,
        false,
    )
    .await?;
    Ok(())
}

/// Where a read opened by reading starts, and whether reading is in it yet.
struct Opening {
    started_at: i64,
    last_activity_at: Option<i64>,
}

/// The hot path: fold `activity` into the open read, if there is one.
async fn note_on_open_read(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    activity: &Activity<'_>,
    reading_in: bool,
) -> Result<bool, sqlx::Error> {
    let open: Option<i64> = sqlx::query_scalar(
        "UPDATE reading_attempts
            SET furthest_percent = CASE WHEN ?1 IS NULL THEN furthest_percent
                                        ELSE MAX(COALESCE(furthest_percent, 0), ?1) END,
                last_activity_at = CASE WHEN ?2 THEN MAX(COALESCE(last_activity_at, 0), ?3)
                                        ELSE last_activity_at END,
                updated_at = strftime('%s','now')
          WHERE user_id = ?4 AND book_uuid = ?5 AND outcome IS NULL AND deleted_at IS NULL
      RETURNING id",
    )
    .bind(activity.percent.map(|p| p.clamp(0, 100)))
    .bind(reading_in)
    .bind(activity.at)
    .bind(user_id)
    .bind(book_uuid)
    .fetch_optional(&mut **tx)
    .await?;
    Ok(open.is_some())
}

/// Whether `activity` reopens a finished or DNF book, and where the read starts.
async fn reopening(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    status: ReadingStatus,
    activity: &Activity<'_>,
) -> Result<Option<Opening>, sqlx::Error> {
    let reads = attempts::load_reads(tx, user_id, book_uuid).await?;
    let facts: Vec<_> = reads.iter().map(|r| r.fact()).collect();
    let last_close = latest_closed(&facts).and_then(|r| r.ended_at).unwrap_or(0);
    // Backlog from a device that was offline belongs to the read it happened in.
    if activity.at <= last_close {
        return Ok(None);
    }
    if activity.device_reread && status == ReadingStatus::Finished {
        return Ok(Some(Opening {
            started_at: activity.at,
            last_activity_at: Some(activity.at),
        }));
    }
    if !(activity.session_recorded || activity.forward) {
        return Ok(None);
    }
    // A position alone, with no sitting behind it, is never real reading.
    let sittings = book_sittings(tx, user_id, book_uuid, last_close).await?;
    let Some(sitting) = sittings.last() else {
        return Ok(None);
    };
    let real = sitting.secs >= REAL_READING_SECS
        || gained_a_point(tx, user_id, book_uuid, sitting).await?;
    Ok(real.then(|| Opening {
        // So the sitting that reopened the book shows under the new read.
        started_at: sitting.started_at.max(last_close),
        last_activity_at: Some(activity.at),
    }))
}

/// Whether the ledger's sitting around `sitting` ended at least one point past
/// where it began. A jump to a highlight and back ends where it began.
async fn gained_a_point(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    sitting: &BookSitting,
) -> Result<bool, sqlx::Error> {
    sqlx::query_scalar(
        "SELECT EXISTS(SELECT 1 FROM reading_progress_marks
                        WHERE user_id = ? AND book_uuid = ? AND format = 'epub'
                          AND sitting_observed_at BETWEEN ? AND ?
                          AND sitting_max_percent
                              - COALESCE(sitting_base_percent, sitting_max_percent) >= 1)",
    )
    .bind(user_id)
    .bind(book_uuid)
    .bind(sitting.started_at - IDLE_GAP_SECS)
    .bind(sitting.ended_at + IDLE_GAP_SECS)
    .fetch_one(&mut **tx)
    .await
}

/// The stitched sitting holding the moment `at`, if any.
async fn sitting_holding(
    tx: &mut Transaction<'_, Sqlite>,
    user_id: i64,
    book_uuid: &str,
    at: i64,
) -> Result<Option<BookSitting>, sqlx::Error> {
    let sittings = book_sittings(tx, user_id, book_uuid, 0).await?;
    Ok(sittings
        .into_iter()
        .find(|s| s.started_at <= at && at <= s.ended_at))
}
