//! A shared note's stored place: where its passage ends, in basis points of the
//! whole book, rounded up. Computed once, when a highlight is shared, by the
//! same visible-text walk as every reader position, opening the book once per
//! batch. Each fallback lands later in the book, never earlier: the passage's
//! end, else its spine document's end, else the book's end. A book whose
//! structure isn't extracted yet places nothing (`None`); the gate places
//! such notes once it is, rather than parking them at the end for good.

use std::path::PathBuf;

use sqlx::SqlitePool;

use crate::epub_structure::{get_spine_stats, SpineStatRow};
use crate::kobo_position::{
    annotation_cfis, cfi_spine_index, parse_annotation_location, passage_end_offsets,
};

use super::SharedNoteError;

/// The end of the book: a note placed here unlocks only for readers who finished.
pub const BOOK_END_BP: i64 = 10_000;

/// A highlight's anchors, as stored.
#[derive(Debug, Clone, Default)]
pub struct NoteAnchor {
    pub cfi: Option<String>,
    pub kobo_location: Option<String>,
}

/// Where one highlight's passage ends, in basis points (0..=10000), rounded up;
/// `None` while the book's structure isn't extracted yet.
pub async fn note_position_bp(
    pool: &SqlitePool,
    book_id: i64,
    anchor: NoteAnchor,
) -> Result<Option<i64>, SharedNoteError> {
    Ok(note_positions_bp(pool, book_id, vec![anchor])
        .await?
        .pop()
        .flatten())
}

/// [`note_position_bp`] for several highlights in one book. A Kobo highlight
/// with no CFI is placed from its location. Never fails toward an earlier
/// place: an unopenable book or unknown chapter yields [`BOOK_END_BP`]. Every
/// slot is `None` while the book has no spine stats to measure against.
pub async fn note_positions_bp(
    pool: &SqlitePool,
    book_id: i64,
    anchors: Vec<NoteAnchor>,
) -> Result<Vec<Option<i64>>, SharedNoteError> {
    let unplaced = vec![None; anchors.len()];
    let Some(source) = crate::book_text_source(pool, book_id).await? else {
        return Ok(vec![Some(BOOK_END_BP); anchors.len()]);
    };
    let stats = get_spine_stats(pool, source.file_id)
        .await
        .map_err(|e| SharedNoteError::Sqlx(sqlx::Error::Decode(e.to_string().into())))?;
    let total: i64 = stats.iter().map(|s| s.visible_chars.max(0)).sum();
    if total == 0 {
        // Not extracted yet (a fresh scan's backfill hasn't reached it).
        return Ok(unplaced);
    }

    let mut cfis = Vec::with_capacity(anchors.len());
    for anchor in &anchors {
        cfis.push(match &anchor.cfi {
            Some(cfi) => Some(cfi.clone()),
            None => {
                kobo_cfi(
                    book_id,
                    source.path.clone(),
                    anchor.kobo_location.as_deref(),
                )
                .await
            }
        });
    }
    let walked = walk_ends(source.path.clone(), &cfis).await;

    Ok(anchors
        .iter()
        .zip(cfis.iter().zip(walked))
        .map(|(anchor, (cfi, walked))| Some(place(&stats, total, anchor, cfi.as_deref(), walked)))
        .collect())
}

/// The best place one anchor supports, falling back toward the book's end.
fn place(
    stats: &[SpineStatRow],
    total: i64,
    anchor: &NoteAnchor,
    cfi: Option<&str>,
    walked: Option<(usize, u64)>,
) -> i64 {
    if let Some((spine_index, offset)) = walked {
        if let Some(row) = row_at(stats, spine_index as i64) {
            let through = row.chars_before + (offset as i64).min(row.visible_chars);
            return ceil_bp(through, total);
        }
    }
    let chapter = cfi
        .and_then(cfi_spine_index)
        .and_then(|i| row_at(stats, i as i64))
        .or_else(|| {
            let loc = parse_annotation_location(anchor.kobo_location.as_deref()?)?;
            stats.iter().find(|s| {
                !s.href.is_empty()
                    && (loc.source.ends_with(&s.href) || s.href.ends_with(&loc.source))
            })
        });
    match chapter {
        Some(row) => ceil_bp(row.chars_before + row.visible_chars, total),
        None => BOOK_END_BP,
    }
}

/// Each CFI's passage end, walked off the async runtime with the book opened once.
async fn walk_ends(path: PathBuf, cfis: &[Option<String>]) -> Vec<Option<(usize, u64)>> {
    let owned: Vec<String> = cfis.iter().map(|c| c.clone().unwrap_or_default()).collect();
    let count = owned.len();
    tokio::task::spawn_blocking(move || {
        let refs: Vec<&str> = owned.iter().map(String::as_str).collect();
        passage_end_offsets(&path, &refs)
    })
    .await
    .ok()
    .and_then(Result::ok)
    .unwrap_or_else(|| vec![None; count])
}

/// A Kobo-only highlight's range CFI, derived from its location through the
/// cached kepub the way the boot backfill does. `None` on any miss.
async fn kobo_cfi(book_id: i64, source: PathBuf, kobo_location: Option<&str>) -> Option<String> {
    let range = parse_annotation_location(kobo_location?)?;
    let kepub = crate::kepub_path(book_id);
    if !tokio::fs::try_exists(&kepub).await.unwrap_or(false) {
        return None;
    }
    tokio::task::spawn_blocking(move || annotation_cfis(&kepub, &source, &[range]))
        .await
        .ok()?
        .ok()?
        .pop()
        .flatten()
}

fn row_at(stats: &[SpineStatRow], spine_index: i64) -> Option<&SpineStatRow> {
    stats.iter().find(|s| s.spine_index == spine_index)
}

/// `through / total` in basis points, rounded up and clamped.
fn ceil_bp(through: i64, total: i64) -> i64 {
    let through = through.clamp(0, total);
    (through * BOOK_END_BP + total - 1) / total
}

#[cfg(test)]
mod tests {
    use super::ceil_bp;

    #[test]
    fn ceil_bp_rounds_any_fraction_up() {
        assert_eq!(ceil_bp(4500, 10_000), 4500);
        assert_eq!(ceil_bp(1, 3), 3334);
        assert_eq!(ceil_bp(20_000, 10_000), 10_000);
    }
}
