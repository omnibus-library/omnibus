//! Follow mode for synced devices: whether a Kobo or KOReader should be served
//! the reader's newer listening position as its reading position. One decision
//! for every device lane, so they never disagree about when a device follows.

use omnibus_shared::cross_format::CrossFormatResumeState;
use omnibus_shared::ProgressFormat;
use sqlx::SqlitePool;

use super::link::get_link;
use super::resume::resume_candidate;
use super::CrossFormatError;

/// A newer listening position mapped onto the served EPUB, for a device to follow.
#[derive(Debug, Clone, PartialEq)]
pub struct FollowPosition {
    /// How far through the book, from 0 to 1, at full precision.
    pub fraction: f64,
    /// `fraction` as a whole percent, floored.
    pub percent: i64,
    /// The listening position's own event time in Unix seconds — the clock a device
    /// arbitrates the followed position on, so it outranks the older reading position.
    pub event_at: i64,
}

/// The position a device should follow for `book_uuid` (canonical), or `None` when it keeps
/// the stored reading position: no follow link, nothing newer, or already aligned. Read-only;
/// the epub row keeps its provenance, so callers serve this in the response alone.
pub async fn follow_position(
    pool: &SqlitePool,
    user_id: i64,
    book_uuid: &str,
) -> Result<Option<FollowPosition>, CrossFormatError> {
    // Cheap pre-filter: most synced books have no follow link, and one indexed read
    // skips the timeline, progress and structure reads for all of them.
    if !get_link(pool, user_id, book_uuid)
        .await?
        .is_some_and(|link| link.follow)
    {
        return Ok(None);
    }
    let resume = resume_candidate(pool, user_id, book_uuid, ProgressFormat::Epub).await?;
    if !(resume.follow && resume.state == CrossFormatResumeState::Candidate) {
        return Ok(None);
    }
    Ok(resume.candidate.and_then(|c| {
        let fraction = c.fraction?;
        Some(FollowPosition {
            fraction,
            percent: c
                .percent
                .unwrap_or_else(|| ((100.0 * fraction).floor() as i64).clamp(0, 100)),
            event_at: c.source_client_updated_at,
        })
    }))
}
