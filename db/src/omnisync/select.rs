//! Which map a reader's position may use. A book's ready map applies when it
//! isn't stale, the position comes from the map's EPUB file, and the
//! reader's link plays exactly the map's audio files in the same order.
//! Staleness watches only the map's own files, through the same
//! `(scan_key, etag)` snapshots links use.

use sqlx::SqlitePool;

use crate::cross_format::{audio_files, snapshot_json, AudioTimeline};

use super::pair::ebook_snapshot;
use super::{ready_map, AudioChoice, MapRow, OmnisyncError};

/// Whether the map's EPUB, or any audio it covers, changed after it was
/// made. An all-files map also goes stale when the book's audio set changes.
pub async fn map_is_stale(pool: &SqlitePool, map: &MapRow) -> Result<bool, OmnisyncError> {
    if ebook_snapshot(pool, map.ebook_file_id).await?.as_deref() != Some(&map.ebook_snapshot) {
        return Ok(true);
    }
    let all = audio_files(pool, map.book_id).await?;
    let current = match map.audio {
        AudioChoice::All => snapshot_json(&all),
        AudioChoice::File(id) => {
            let one: Vec<_> = all.into_iter().filter(|f| f.book_file_id == id).collect();
            if one.is_empty() {
                return Ok(true);
            }
            snapshot_json(&one)
        }
    };
    Ok(current != map.audio_snapshot)
}

/// The book's map, when a position read from `ebook_file_id` on `timeline`
/// may map through it.
pub async fn applicable_map(
    pool: &SqlitePool,
    book_id: i64,
    ebook_file_id: i64,
    timeline: &AudioTimeline,
) -> Result<Option<MapRow>, OmnisyncError> {
    let Some(map) = ready_map(pool, book_id).await? else {
        return Ok(None);
    };
    if map.ebook_file_id != ebook_file_id {
        return Ok(None);
    }
    let plays: Vec<i64> = timeline.files.iter().map(|f| f.book_file_id).collect();
    if plays != map.audio_file_ids {
        return Ok(None);
    }
    if map_is_stale(pool, &map).await? {
        return Ok(None);
    }
    Ok(Some(map))
}
