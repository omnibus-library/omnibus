//! The status a book's reads work out to: a pure function of the reader's
//! non-deleted reads and the Unread / Want to read they last chose, so the
//! rule the `reading-status` spec states can be table-tested without a
//! database. `rules::rewrite_summary_tx` stores its answer.

use omnibus_shared::{ReadOutcome, ReadingStatus};

/// What [`derive`] needs to know about one read.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ReadFact {
    pub id: i64,
    pub outcome: ReadOutcome,
    pub ended_at: Option<i64>,
}

/// The status `reads` (non-deleted only) and the reader's last `chosen` Unread or
/// Want to read, with when they chose it, work out to.
pub fn derive(reads: &[ReadFact], chosen: Option<(ReadingStatus, i64)>) -> ReadingStatus {
    let has_finished = reads.iter().any(|r| r.outcome == ReadOutcome::Finished);
    if reads.iter().any(|r| r.outcome == ReadOutcome::Open) {
        return if has_finished {
            ReadingStatus::Rereading
        } else {
            ReadingStatus::Reading
        };
    }
    let latest = latest_closed(reads);
    if let Some((status, chosen_at)) = chosen {
        // `>=`: choosing Unread closes the open read as DNF in the same second, and
        // the choice has to win that tie.
        let after_latest = latest.is_none_or(|r| r.ended_at.is_none_or(|end| chosen_at >= end));
        if after_latest {
            return status;
        }
    }
    match latest.map(|r| r.outcome) {
        Some(ReadOutcome::Finished) => ReadingStatus::Finished,
        Some(_) => ReadingStatus::Dnf,
        None => ReadingStatus::Unread,
    }
}

/// The closed read that ended last, by `(ended_at, id)` with an unknown end
/// sorting before every known one.
pub fn latest_closed(reads: &[ReadFact]) -> Option<&ReadFact> {
    reads
        .iter()
        .filter(|r| r.outcome != ReadOutcome::Open)
        .max_by_key(|r| (r.ended_at.is_some(), r.ended_at, r.id))
}
