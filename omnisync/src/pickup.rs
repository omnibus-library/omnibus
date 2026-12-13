//! Picking up after a cut. Skip arcs jump a few sentences at most and the
//! text only moves when a window commits, so once a recording leaves out
//! more than that, every later window commits nothing. After two such
//! windows in a row, `align_stream` greedy-decodes 30 s of the audio from
//! the first of them into a rough transcript, and [`PickUp::find`] looks
//! ahead of the stuck sentence, within the region, for the stretch of text
//! sharing the most of its word trigrams; the next window restarts at that
//! stretch's sentence. The trigram index is built once per region, so an
//! attempt costs an argmax over 30 s of held emissions and a lookup per
//! transcript word: no second model pass.

use std::collections::HashMap;

use crate::search::{Emissions, BLANK};
use crate::tokenizer::{Tokenizer, WORD_BOUNDARY};

/// Windows in a row that commit nothing before a pick-up is tried.
pub const PICK_UP_AFTER: usize = 2;
/// Seconds of audio a pick-up transcribes.
pub const PICK_UP_SECONDS: f64 = 30.0;
/// Words per n-gram the transcript and the text are compared on.
pub const NGRAM: usize = 3;
/// The fewest transcript n-grams one stretch of text must share to pick up there.
pub const PICK_UP_FLOOR: usize = 5;
/// How far, in words, hits on one stretch may drift apart: a greedy
/// transcript drops and inserts words.
const BAND: i64 = 12;

/// The best-scoring column of each frame `f0..f1`, blanks dropped and
/// repeats collapsed: CTC's greedy decode. The star never wins.
pub fn greedy(em: &impl Emissions, f0: usize, f1: usize, star: usize) -> Vec<usize> {
    let mut out = Vec::new();
    let mut prev = BLANK;
    for t in f0..f1.min(em.frames()) {
        let row = em.row(t);
        let best = (0..star.min(row.len()))
            .max_by(|&a, &b| row[a].total_cmp(&row[b]))
            .unwrap_or(BLANK);
        if best != BLANK && best != prev {
            out.push(best);
        }
        prev = best;
    }
    out
}

/// The words `columns` spell, normalized like the text's spoken words.
pub fn detokenize(tokenizer: &Tokenizer, columns: &[usize]) -> Vec<String> {
    let text: String = columns
        .iter()
        .map(|&c| tokenizer.piece(c.saturating_sub(1) as u32))
        .collect();
    text.split(WORD_BOUNDARY)
        .map(|w| {
            w.chars()
                .flat_map(char::to_lowercase)
                .filter(|c| c.is_ascii_lowercase() || *c == '\'')
                .collect::<String>()
        })
        .filter(|w| !w.is_empty())
        .collect()
}

/// One region's text, indexed by word n-gram.
#[derive(Debug, Clone)]
pub struct PickUp<'a> {
    tokenizer: &'a Tokenizer,
    vocab: HashMap<String, u32>,
    /// Per sentence, its first word's place in the region; one more entry for the end.
    first_word: Vec<usize>,
    /// Each n-gram's starting places, ascending.
    grams: HashMap<[u32; NGRAM], Vec<u32>>,
}

impl<'a> PickUp<'a> {
    /// Index `sentences` (each its spoken words), the whole of one region.
    pub fn new(tokenizer: &'a Tokenizer, sentences: &[Vec<String>]) -> Self {
        let mut vocab = HashMap::new();
        let mut first_word = Vec::with_capacity(sentences.len() + 1);
        let mut words = Vec::new();
        for s in sentences {
            first_word.push(words.len());
            for w in s {
                let next = vocab.len() as u32;
                words.push(*vocab.entry(w.clone()).or_insert(next));
            }
        }
        first_word.push(words.len());
        let mut grams: HashMap<[u32; NGRAM], Vec<u32>> = HashMap::new();
        for (q, g) in words.windows(NGRAM).enumerate() {
            let key = std::array::from_fn(|k| g[k]);
            grams.entry(key).or_default().push(q as u32);
        }
        PickUp {
            tokenizer,
            vocab,
            first_word,
            grams,
        }
    }

    /// The sentence after `stuck` to restart at, from a greedy transcript of
    /// frames `f0..f1`; `None` when no stretch ahead clears the floor.
    pub fn find(
        &self,
        em: &impl Emissions,
        (f0, f1): (usize, usize),
        star: usize,
        stuck: usize,
    ) -> Option<usize> {
        let heard = detokenize(self.tokenizer, &greedy(em, f0, f1, star));
        self.best(&heard, stuck)
    }

    /// The sentence after `stuck` whose stretch of text shares the most of
    /// `heard`'s n-grams, if that's at least [`PICK_UP_FLOOR`].
    pub fn best(&self, heard: &[String], stuck: usize) -> Option<usize> {
        let from = *self.first_word.get(stuck + 1)?;
        let ids: Vec<Option<u32>> = heard.iter().map(|w| self.vocab.get(w).copied()).collect();
        // `(diagonal, transcript place, text place)` per shared n-gram ahead.
        let mut hits: Vec<(i64, usize, u32)> = Vec::new();
        for (p, g) in ids.windows(NGRAM).enumerate() {
            let Some(key) = g.iter().copied().collect::<Option<Vec<u32>>>() else {
                continue;
            };
            let Some(places) = self.grams.get(key.as_slice()) else {
                continue;
            };
            let ahead = places.partition_point(|&q| (q as usize) < from);
            hits.extend(places[ahead..].iter().map(|&q| (q as i64 - p as i64, p, q)));
        }
        hits.sort_unstable();
        let (score, lo, hi) = densest(&hits, heard.len())?;
        if score < PICK_UP_FLOOR {
            return None;
        }
        let q = hits[lo..=hi].iter().map(|h| h.2).min()? as usize;
        Some(self.first_word.partition_point(|&f| f <= q) - 1)
    }
}

/// The band of `hits` (sorted by diagonal) holding the most distinct
/// transcript places: `(count, first hit, last hit)`, the nearest on a tie.
fn densest(hits: &[(i64, usize, u32)], places: usize) -> Option<(usize, usize, usize)> {
    let mut seen = vec![0u32; places];
    let (mut distinct, mut lo) = (0usize, 0usize);
    let mut best: Option<(usize, usize, usize)> = None;
    for (hi, &(d, p, _)) in hits.iter().enumerate() {
        seen[p] += 1;
        distinct += usize::from(seen[p] == 1);
        while d - hits[lo].0 >= BAND {
            let gone = hits[lo].1;
            seen[gone] -= 1;
            distinct -= usize::from(seen[gone] == 0);
            lo += 1;
        }
        if best.is_none_or(|b| distinct > b.0) {
            best = Some((distinct, lo, hi));
        }
    }
    best
}

#[cfg(test)]
mod tests;
