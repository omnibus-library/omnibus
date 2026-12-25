//! Shared-note placement and quote anchoring over the same visible-text walk
//! the Kobo derivations use, so a note's stored place shares one coordinate
//! system with `epub_spine_stats` and every reader position. Callers combine
//! the in-file offset with the stored spine stats; nothing here rounds.

use std::path::Path;

use super::cfi::{format_range_cfi, parse_cfi, parse_range_cfi};
use super::{book, cached_index, walk};

/// Where a quote search in one spine document landed.
#[derive(Debug, PartialEq, Eq)]
pub enum QuoteMatch {
    /// Found exactly once: its range CFI and the text as the book has it.
    Unique {
        cfi: String,
        text: String,
    },
    NotFound,
    /// Found more than once, so no single passage can be named.
    Ambiguous,
}

/// For each CFI, its spine index plus the in-file offset just past the last
/// visible character of its passage (or after a point CFI's character),
/// opening the book once for the batch. `None` in a slot for every
/// underivable case; `Err` only when the book can't be opened.
pub fn passage_end_offsets(
    source_epub: &Path,
    cfis: &[&str],
) -> anyhow::Result<Vec<Option<(usize, u64)>>> {
    let mut doc = book::open_doc(source_epub)?;
    let mut cache = std::collections::HashMap::new();
    Ok(cfis
        .iter()
        .map(|cfi| passage_end(&mut doc, &mut cache, cfi))
        .collect())
}

fn passage_end(
    doc: &mut book::Doc,
    cache: &mut std::collections::HashMap<usize, walk::FileIndex>,
    cfi: &str,
) -> Option<(usize, u64)> {
    let (spine_index, anchor) = if let Some(range) = parse_range_cfi(cfi) {
        let index = cached_index(doc, cache, range.spine_index)?;
        (range.spine_index, index.offset_end_at(&range.end)?)
    } else {
        let point = parse_cfi(cfi)?;
        let index = cached_index(doc, cache, point.spine_index)?;
        (point.spine_index, index.offset_at(&point.tail)?)
    };
    Some((spine_index, anchor.norm_offset + 1))
}

/// A point CFI's spine index plus how many visible characters of that file lie
/// before it: where a screen that ends there ends. The reading-direction
/// counterpart of `cfi_spine_offset`, which lands on the character *after* the
/// point and so counts one past the screen. A point with nothing measurable
/// before it counts none; `None` when the CFI doesn't parse or its file can't be read.
pub fn screen_end_offset(source_epub: &Path, cfi: &str) -> anyhow::Result<Option<(usize, u64)>> {
    let Some(point) = parse_cfi(cfi) else {
        return Ok(None);
    };
    let mut doc = book::open_doc(source_epub)?;
    let mut cache = std::collections::HashMap::new();
    let Some(index) = cached_index(&mut doc, &mut cache, point.spine_index) else {
        return Ok(None);
    };
    let through = index
        .offset_end_at(&point.tail)
        .map_or(0, |last| last.norm_offset + 1);
    Ok(Some((point.spine_index, through)))
}

/// The spine index a point or range CFI names, without opening the book.
pub fn cfi_spine_index(cfi: &str) -> Option<usize> {
    parse_range_cfi(cfi)
        .map(|r| r.spine_index)
        .or_else(|| parse_cfi(cfi).map(|p| p.spine_index))
}

/// Find `quote` in spine document `spine_index`'s visible text, comparing with
/// whitespace runs collapsed the way the walk collapses them, and build the
/// range CFI over it when it occurs exactly once.
pub fn quote_range_cfi(
    source_epub: &Path,
    spine_index: usize,
    quote: &str,
) -> anyhow::Result<QuoteMatch> {
    let needle = quote.split_whitespace().collect::<Vec<_>>().join(" ");
    if needle.is_empty() {
        return Ok(QuoteMatch::NotFound);
    }
    let mut doc = book::open_doc(source_epub)?;
    if spine_index >= doc.spine.len() {
        return Ok(QuoteMatch::NotFound);
    }
    let bytes = book::read_spine_entry(&mut doc, spine_index)?;
    let index = walk::index_file(&bytes)?;
    let starts = index.find_all(&needle);
    let start = match starts.as_slice() {
        [] => return Ok(QuoteMatch::NotFound),
        [only] => *only,
        _ => return Ok(QuoteMatch::Ambiguous),
    };
    let end = start + needle.chars().count() as u64;
    let (Some((start_tail, _)), Some((end_tail, _))) =
        (index.tail_at(start), index.tail_end_at(end))
    else {
        return Ok(QuoteMatch::NotFound);
    };
    Ok(QuoteMatch::Unique {
        cfi: format_range_cfi(spine_index, &start_tail, &end_tail),
        text: needle,
    })
}
