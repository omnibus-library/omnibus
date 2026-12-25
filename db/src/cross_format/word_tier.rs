//! The Omnisync tier: map a position through a book's word-level map,
//! snapping to word starts in both directions. A position inside a matched
//! sentence lands on its word; one on an unmatched word, between sentences,
//! or before the first one takes the next matched word; text after the last
//! one maps to the end of the audio, and audio after it to the end of the
//! text. In a complete map, an interior gap holding a whole chapter answers
//! `Fallback`, so that stretch maps through the existing tiers. In an
//! abridged map gaps are the recording's cuts, and one of any length takes
//! the next matched word. Lookups find the sentence by index and scan at
//! most its 40 packed words.

use std::path::PathBuf;

use omnibus_shared::ProgressRecord;
use sqlx::SqlitePool;

use crate::epub_structure::SpineStatRow;
use crate::omnisync::{applicable_map, MapRow, SegmentRow};

use super::AudioTimeline;

/// An applicable map plus the ruler its text offsets live on.
pub(super) struct WordMap {
    map: MapRow,
    stats: Vec<SpineStatRow>,
    epub_path: PathBuf,
    /// Whole-book visible chars of the map's EPUB.
    total_chars: i64,
    /// Chapter starts in whole-book chars, ending with the book's end.
    chapter_bounds: Vec<i64>,
}

/// Where the tier lands, or that the position falls in a long unmatched
/// stretch the existing tiers should map.
#[derive(Debug, Clone, Copy, PartialEq)]
pub(super) enum Landing<T> {
    Word(T),
    Fallback,
}

/// A text position: inside a spine document, or past the last narrated word.
#[derive(Debug, Clone, Copy, PartialEq)]
pub(super) enum TextPoint {
    At { spine_index: i64, offset: u64 },
    End,
}

/// The book's map, when a position read from `ebook_file_id` on `timeline`
/// may use it and its EPUB's spine stats are extracted. Errors degrade to
/// `None`: the existing tiers then answer, which is less precise, not wrong.
pub(super) async fn word_map(
    pool: &SqlitePool,
    book_id: i64,
    ebook_file_id: i64,
    timeline: &AudioTimeline,
) -> Option<WordMap> {
    let map = match applicable_map(pool, book_id, ebook_file_id, timeline).await {
        Ok(map) => map?,
        Err(e) => {
            tracing::warn!(book_id, error = %e, "omnisync map lookup failed");
            return None;
        }
    };
    let stats = crate::epub_structure::get_spine_stats(pool, ebook_file_id)
        .await
        .ok()?;
    let total_chars = stats
        .iter()
        .fold(0i64, |a, s| a.saturating_add(s.visible_chars.max(0)));
    if total_chars <= 0 {
        return None;
    }
    let epub_path = crate::book_file_path_by_id(pool, book_id, ebook_file_id, Some("EPUB"))
        .await
        .ok()??;
    let mut chapter_bounds: Vec<i64> = crate::epub_structure::get_chapters(pool, ebook_file_id)
        .await
        .ok()?
        .iter()
        .map(|c| c.start_chars)
        .collect();
    chapter_bounds.push(total_chars);
    chapter_bounds.sort_unstable();
    chapter_bounds.dedup();
    Some(WordMap {
        map,
        stats,
        epub_path,
        total_chars,
        chapter_bounds,
    })
}

impl WordMap {
    fn global_chars(&self, spine_index: i64, offset: i64) -> Option<i64> {
        let row = self.stats.iter().find(|s| s.spine_index == spine_index)?;
        Some(row.chars_before.max(0).saturating_add(offset.max(0)))
    }

    /// The fraction of a text point, centred on its character so flooring
    /// it back onto the same ruler (Kobo spans, kosync, `derive=cfi`) lands
    /// on that character rather than the one before.
    pub(super) fn fraction(&self, point: TextPoint) -> Option<f64> {
        match point {
            TextPoint::End => Some(1.0),
            TextPoint::At {
                spine_index,
                offset,
            } => {
                let at = self.global_chars(spine_index, offset as i64)?;
                Some(((at as f64 + 0.5) / self.total_chars as f64).clamp(0.0, 1.0))
            }
        }
    }

    /// `chars` as a fraction of the map's EPUB, the ruler [`Self::fraction`] uses.
    pub(super) fn chars_fraction(&self, chars: f64) -> f64 {
        chars / self.total_chars as f64
    }

    /// Whether the text between two whole-book char positions holds a whole
    /// chapter. Never in an abridged map, whose gaps are the recording's cuts.
    fn text_gap_holds_chapter(&self, from: i64, to: i64) -> bool {
        !self.map.is_abridged()
            && self
                .chapter_bounds
                .windows(2)
                .any(|w| w[0] >= from && w[1] <= to)
    }
}

/// The source row's position on the map's ruler: its CFI when it resolves
/// in the map's EPUB, else its percent.
pub(super) async fn source_text_point(wm: &WordMap, source: &ProgressRecord) -> Option<(i64, u64)> {
    if let Some(cfi) = source.epub_cfi.clone() {
        let path = wm.epub_path.clone();
        let resolved = tokio::task::spawn_blocking(move || {
            crate::kobo_position::cfi_spine_offset(&path, &cfi)
        })
        .await
        .ok()
        .and_then(Result::ok)
        .flatten();
        if let Some((spine, offset)) = resolved {
            return Some((spine as i64, offset));
        }
    }
    let percent = source.progress_percent.filter(|p| (0..=100).contains(p))?;
    crate::epub_structure::position_at_fraction(&wm.stats, percent as f64 / 100.0)
}

/// Text → audio: the timeline second the word at `(spine_index, offset)` starts.
pub(super) async fn text_to_audio(
    pool: &SqlitePool,
    wm: &WordMap,
    timeline: &AudioTimeline,
    spine_index: i64,
    offset: u64,
) -> Result<Landing<f64>, sqlx::Error> {
    let offset = offset as i64;
    let prev = segment_at_or_before(pool, wm.map.id, spine_index, offset).await?;
    let next = segment_after(pool, wm.map.id, spine_index, offset).await?;
    if let Some(seg) = prev
        .as_ref()
        .filter(|s| s.spine_index == spine_index && offset < s.char_end)
    {
        let rel = offset - seg.char_start;
        // The word holding the position: the last one starting at or before it.
        let holding = seg.words.iter().rposition(|w| i64::from(w.offset) <= rel);
        let from = match holding {
            Some(k) if seg.words[k].start_steps.is_some() => {
                return Ok(word_seconds(timeline, seg, k).map_or(Landing::Fallback, Landing::Word));
            }
            Some(k) => k + 1,
            None => 0,
        };
        if let Some(k) = (from..seg.words.len()).find(|&k| seg.words[k].start_steps.is_some()) {
            return Ok(word_seconds(timeline, seg, k).map_or(Landing::Fallback, Landing::Word));
        }
    }
    let Some(next) = next else {
        return Ok(Landing::Word(timeline.total_seconds));
    };
    if let Some(prev) = prev {
        let (Some(from), Some(to)) = (
            wm.global_chars(prev.spine_index, prev.char_end),
            wm.global_chars(next.spine_index, next.char_start),
        ) else {
            return Ok(Landing::Fallback);
        };
        if wm.text_gap_holds_chapter(from, to) {
            return Ok(Landing::Fallback);
        }
    }
    Ok(first_word_seconds(timeline, &next).map_or(Landing::Fallback, Landing::Word))
}

/// Audio → text: the word being spoken at timeline second `t`.
pub(super) async fn audio_to_text(
    pool: &SqlitePool,
    wm: &WordMap,
    timeline: &AudioTimeline,
    t: f64,
) -> Result<Landing<TextPoint>, sqlx::Error> {
    let (prev, next) = segments_around(pool, wm.map.id, timeline, t).await?;
    if let Some(seg) = &prev {
        let start = segment_start(timeline, seg).unwrap_or(f64::INFINITY);
        let end = start + (seg.audio_end - seg.audio_start).max(0.0);
        if t <= end {
            let k = seg
                .words
                .iter()
                .rposition(|w| w.start_seconds().is_some_and(|s| start + s <= t))
                .or_else(|| seg.words.iter().position(|w| w.start_steps.is_some()));
            if let Some(k) = k {
                return Ok(Landing::Word(word_point(seg, k)));
            }
        }
    }
    let Some(next) = next else {
        return Ok(Landing::Word(TextPoint::End));
    };
    if let Some(prev) = prev.as_ref().filter(|_| !wm.map.is_abridged()) {
        let end = segment_start(timeline, prev).map(|s| s + (prev.audio_end - prev.audio_start));
        let begin = segment_start(timeline, &next);
        let (Some(end), Some(begin)) = (end, begin) else {
            return Ok(Landing::Fallback);
        };
        if audio_gap_holds_chapter(pool, timeline, end, begin).await? {
            return Ok(Landing::Fallback);
        }
    }
    let k = next.words.iter().position(|w| w.start_steps.is_some());
    Ok(k.map_or(Landing::Fallback, |k| Landing::Word(word_point(&next, k))))
}

fn word_point(seg: &SegmentRow, k: usize) -> TextPoint {
    TextPoint::At {
        spine_index: seg.spine_index,
        offset: (seg.char_start + i64::from(seg.words[k].offset)).max(0) as u64,
    }
}

/// Where a segment starts on the timeline; `None` for a file the timeline lacks.
fn segment_start(timeline: &AudioTimeline, seg: &SegmentRow) -> Option<f64> {
    timeline
        .files
        .iter()
        .find(|f| f.book_file_id == seg.audio_file_id)
        .map(|f| f.start_seconds + seg.audio_start)
}

fn word_seconds(timeline: &AudioTimeline, seg: &SegmentRow, k: usize) -> Option<f64> {
    Some(segment_start(timeline, seg)? + seg.words[k].start_seconds()?)
}

fn first_word_seconds(timeline: &AudioTimeline, seg: &SegmentRow) -> Option<f64> {
    let k = seg.words.iter().position(|w| w.start_steps.is_some())?;
    word_seconds(timeline, seg, k)
}

const SEGMENT_COLUMNS: &str =
    "spine_index, char_start, char_end, audio_file_id, audio_start, audio_end, confidence, words";

/// A bind value for the segment lookups, which mix ids and seconds.
#[derive(Clone, Copy)]
enum Bind {
    Int(i64),
    Real(f64),
}

async fn one_segment(
    pool: &SqlitePool,
    sql: &str,
    binds: &[Bind],
    map_id: i64,
) -> Result<Option<SegmentRow>, sqlx::Error> {
    let mut q = sqlx::query(sql).bind(map_id);
    for b in binds {
        q = match *b {
            Bind::Int(v) => q.bind(v),
            Bind::Real(v) => q.bind(v),
        };
    }
    match q.fetch_optional(pool).await? {
        Some(row) => crate::omnisync::segment_row(&row).map(Some).map_err(|e| {
            // A row this build can't decode reads as a missing sentence.
            tracing::warn!(map_id, error = %e, "omnisync segment unreadable");
            sqlx::Error::Decode(e.to_string().into())
        }),
        None => Ok(None),
    }
}

async fn segment_at_or_before(
    pool: &SqlitePool,
    map_id: i64,
    spine_index: i64,
    offset: i64,
) -> Result<Option<SegmentRow>, sqlx::Error> {
    let sql = format!(
        "SELECT {SEGMENT_COLUMNS} FROM omnisync_segments
         WHERE map_id = ? AND (spine_index, char_start) <= (?, ?)
         ORDER BY spine_index DESC, char_start DESC LIMIT 1"
    );
    one_segment(
        pool,
        &sql,
        &[Bind::Int(spine_index), Bind::Int(offset)],
        map_id,
    )
    .await
}

async fn segment_after(
    pool: &SqlitePool,
    map_id: i64,
    spine_index: i64,
    offset: i64,
) -> Result<Option<SegmentRow>, sqlx::Error> {
    let sql = format!(
        "SELECT {SEGMENT_COLUMNS} FROM omnisync_segments
         WHERE map_id = ? AND (spine_index, char_start) > (?, ?)
         ORDER BY spine_index, char_start LIMIT 1"
    );
    one_segment(
        pool,
        &sql,
        &[Bind::Int(spine_index), Bind::Int(offset)],
        map_id,
    )
    .await
}

/// The segments starting at or before, and after, timeline second `t`.
/// Segments are ordered by their file's place on the timeline, then by
/// their start within it.
async fn segments_around(
    pool: &SqlitePool,
    map_id: i64,
    timeline: &AudioTimeline,
    t: f64,
) -> Result<(Option<SegmentRow>, Option<SegmentRow>), sqlx::Error> {
    let last = timeline.files.len().saturating_sub(1);
    let here = timeline
        .files
        .iter()
        .position(|f| t < f.start_seconds + f.duration_seconds)
        .unwrap_or(last);
    let before = format!(
        "SELECT {SEGMENT_COLUMNS} FROM omnisync_segments
         WHERE map_id = ? AND audio_file_id = ? AND audio_start <= ?
         ORDER BY audio_start DESC LIMIT 1"
    );
    let after = format!(
        "SELECT {SEGMENT_COLUMNS} FROM omnisync_segments
         WHERE map_id = ? AND audio_file_id = ? AND audio_start > ?
         ORDER BY audio_start LIMIT 1"
    );
    let mut prev = None;
    for (i, f) in timeline.files.iter().enumerate().take(here + 1).rev() {
        let within = if i == here {
            t - f.start_seconds
        } else {
            f64::INFINITY
        };
        let binds = [Bind::Int(f.book_file_id), Bind::Real(within)];
        if let Some(seg) = one_segment(pool, &before, &binds, map_id).await? {
            prev = Some(seg);
            break;
        }
    }
    let mut next = None;
    for (i, f) in timeline.files.iter().enumerate().skip(here) {
        let within = if i == here {
            t - f.start_seconds
        } else {
            f64::NEG_INFINITY
        };
        let binds = [Bind::Int(f.book_file_id), Bind::Real(within)];
        if let Some(seg) = one_segment(pool, &after, &binds, map_id).await? {
            next = Some(seg);
            break;
        }
    }
    Ok((prev, next))
}

/// Whether the audio between timeline seconds `from` and `to` holds a whole
/// chapter: two consecutive chapter starts (file starts count) inside it.
async fn audio_gap_holds_chapter(
    pool: &SqlitePool,
    timeline: &AudioTimeline,
    from: f64,
    to: f64,
) -> Result<bool, sqlx::Error> {
    let mut bounds = vec![timeline.total_seconds];
    for f in &timeline.files {
        bounds.push(f.start_seconds);
        let starts: Vec<f64> = sqlx::query_scalar(
            "SELECT start_seconds FROM file_chapters WHERE book_file_id = ? ORDER BY start_seconds",
        )
        .bind(f.book_file_id)
        .fetch_all(pool)
        .await?;
        bounds.extend(starts.into_iter().map(|s| f.start_seconds + s));
    }
    bounds.sort_by(f64::total_cmp);
    bounds.dedup();
    Ok(bounds.windows(2).any(|w| w[0] >= from && w[1] <= to))
}

/// The point CFI of a word-matched candidate's `fraction`, derived on the
/// map's own EPUB so it lands on the matched word even when that EPUB isn't
/// the one the book serves. `None` degrades to the fraction path.
pub async fn derive_word_matched_cfi(
    pool: &SqlitePool,
    book_uuid: &str,
    frac: f64,
) -> Option<String> {
    let book_uuid = crate::resolve_canonical_book_uuid(pool, book_uuid)
        .await
        .ok()??;
    let book_id = crate::resolve_book_id_by_uuid(pool, &book_uuid)
        .await
        .ok()??;
    let map = crate::omnisync::ready_map(pool, book_id).await.ok()??;
    let stats = crate::epub_structure::get_spine_stats(pool, map.ebook_file_id)
        .await
        .ok()?;
    let (spine_index, offset) = crate::epub_structure::position_at_fraction(&stats, frac)?;
    let path = crate::book_file_path_by_id(pool, book_id, map.ebook_file_id, Some("EPUB"))
        .await
        .ok()??;
    tokio::task::spawn_blocking(move || {
        crate::kobo_position::cfi_at_spine_offset(&path, spine_index as usize, offset)
    })
    .await
    .ok()?
    .ok()
    .flatten()
}
