//! Members' progress on a club's current book: furthest floored percent across
//! formats, finished from the read status, and when they last read it. Joining
//! the club is the consent, so this deliberately ignores `share_stats`, and it
//! exposes nothing about any other book.

use omnibus_shared::{ClubMemberProgress, ClubReadingState};
use sqlx::SqlitePool;

use crate::content_fts::{reader_position_percent, ContentFtsError};

use super::ClubError;

/// Each member's place in `book_uuid`, members in join order.
pub async fn member_progress(
    pool: &SqlitePool,
    club_id: i64,
    book_uuid: &str,
) -> Result<Vec<ClubMemberProgress>, ClubError> {
    let rows: Vec<(i64, bool, Option<i64>)> = sqlx::query_as(
        "SELECT m.user_id,
                EXISTS(SELECT 1 FROM book_read_status rs
                       WHERE rs.user_id = m.user_id AND rs.book_uuid = ?2
                         AND rs.status IN ('finished', 'rereading')),
                (SELECT MAX(rp.updated_at) FROM reading_progress rp
                 WHERE rp.user_id = m.user_id AND rp.book_uuid = ?2)
         FROM club_members m
         WHERE m.club_id = ?1
         ORDER BY m.joined_at, m.user_id",
    )
    .bind(club_id)
    .bind(book_uuid)
    .fetch_all(pool)
    .await?;
    let mut out = Vec::with_capacity(rows.len());
    for (user_id, finished, last_read_at) in rows {
        let percent = reader_position_percent(pool, user_id, book_uuid)
            .await
            .map_err(|ContentFtsError::Db(e)| ClubError::Sqlx(e))?
            // Already floored at the source; the cast drops no fraction.
            .map(|p| p as i64);
        let state = if finished {
            ClubReadingState::Finished
        } else if percent.is_some() {
            ClubReadingState::Reading
        } else {
            ClubReadingState::NotTracked
        };
        out.push(ClubMemberProgress {
            user_id,
            state,
            percent,
            last_read_at: percent.and(last_read_at),
        });
    }
    Ok(out)
}
