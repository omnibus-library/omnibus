//! `omnisync eval`: scores an alignment against reference word timings
//! (Whisper's, one JSON line per audio file), the prototype's `compare.py`
//! in Rust. Both sides are normalized to spoken words and matched per audio
//! file with `similar`'s diff; only runs of 3 or more matching words count,
//! so a coincidental match never contributes an error. Reports median, p90,
//! the shares within 0.5 s and 1 s and the drift slope, for word starts and
//! sentence starts, plus text and audio matched and the verdict by the same
//! rules `align` reports. `--after-cuts` also scores the word starts of the
//! first sentence after each cut of an abridged fixture (`abridge`).
//! `--check` fails on anything past the accuracy floors.

use std::collections::HashMap;
use std::io::Write;
use std::path::Path;

use anyhow::Context;
use omnibus_shared::omnisync::protocol::{AlignEvent, AlignManifest, AlignSegment};
use serde::{Deserialize, Serialize};
use similar::{capture_diff_slices, Algorithm, DiffOp};

use crate::audio::timeline_parts;
use crate::pipeline::prepare;
use crate::text::{sentences, spoken_words, words};
use crate::window::{Coverage, Fit};

use super::abridge::{Abridged, Mark};
use super::{read_manifest, Flags};

/// The accuracy floors `--check` holds a run to.
pub const SENTENCE_MEDIAN_MAX: f64 = 0.5;
pub const SENTENCE_WITHIN_1S_MIN: f64 = 0.97;
pub const WORD_MEDIAN_MAX: f64 = 0.2;
pub const WORD_WITHIN_HALF_S_MIN: f64 = 0.97;

/// Matching runs shorter than this are ignored.
const MIN_RUN: usize = 3;

/// One spoken word of the alignment, in seconds from its audio file's start.
#[derive(Debug, Clone, PartialEq)]
pub struct OurWord {
    pub word: String,
    pub start: Option<f64>,
    /// The first spoken word of a sentence.
    pub sentence_start: bool,
}

/// One spoken word of the reference.
#[derive(Debug, Clone, PartialEq)]
pub struct RefWord {
    pub word: String,
    pub start: f64,
}

/// Error statistics over one set of matched starts, in seconds.
#[derive(Debug, Clone, Copy, Default, PartialEq, Serialize)]
pub struct Stats {
    pub n: usize,
    pub median: f64,
    pub p90: f64,
    pub p99: f64,
    pub within_half_s: f64,
    pub within_1s: f64,
    pub max: f64,
    /// Signed error's slope against time into the file, in ms per minute.
    pub drift_ms_per_min: f64,
}

/// What `eval` prints.
#[derive(Debug, Clone, Default, PartialEq, Serialize)]
pub struct EvalReport {
    pub words: Stats,
    pub sentence_starts: Stats,
    /// Text matched.
    pub coverage: f64,
    pub audio_matched: f64,
    pub unnarrated_tail: f64,
    /// `matched`, `abridged`, or the reason the run fails.
    pub verdict: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub after_cuts: Option<AfterCuts>,
}

/// Starts in the first sentence after each cut.
#[derive(Debug, Clone, Copy, Default, PartialEq, Serialize)]
pub struct AfterCuts {
    pub words: Stats,
    pub sentence_starts: Stats,
    pub cuts: usize,
    /// Cuts whose first sentence has a scored word.
    pub scored: usize,
}

/// Score the starts in `matched` whose reference time lies in a mark.
pub fn after_cuts(matched: &Matched, marks: &[Mark]) -> AfterCuts {
    let inside = |m: &Mark, &(f, _, t): &(usize, f64, f64)| {
        f == m.audio_idx && (m.start..=m.end).contains(&t)
    };
    let pick = |all: &[(usize, f64, f64)]| -> Vec<(usize, f64, f64)> {
        all.iter()
            .filter(|w| marks.iter().any(|m| inside(m, w)))
            .copied()
            .collect()
    };
    AfterCuts {
        words: stats(&pick(&matched.words)),
        sentence_starts: stats(&pick(&matched.sentence_starts)),
        cuts: marks.len(),
        scored: marks
            .iter()
            .filter(|m| matched.words.iter().any(|w| inside(m, w)))
            .count(),
    }
}

impl EvalReport {
    /// A report of `matched`, with the shares and verdict of `coverage`.
    pub fn new(matched: &Matched, coverage: &Coverage) -> Self {
        EvalReport {
            words: stats(&matched.words),
            sentence_starts: stats(&matched.sentence_starts),
            coverage: coverage.share(),
            audio_matched: coverage.audio_matched(),
            unnarrated_tail: coverage.unnarrated_tail_share(),
            verdict: match coverage.verdict() {
                Ok(Fit::WordByWord) => "matched".into(),
                Ok(Fit::Abridged) => "abridged".into(),
                Err(reason) => reason,
            },
            after_cuts: None,
        }
    }
}

/// `(audio file, signed error, reference time)` per matched start.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct Matched {
    pub words: Vec<(usize, f64, f64)>,
    pub sentence_starts: Vec<(usize, f64, f64)>,
}

/// Match `ours` to `reference` per audio file and collect each timed
/// word's error inside runs of at least three matching words.
pub fn match_files(ours: &[Vec<OurWord>], reference: &[Vec<RefWord>]) -> Matched {
    let mut out = Matched::default();
    for (file, (o, r)) in ours.iter().zip(reference).enumerate() {
        let a: Vec<&str> = o.iter().map(|w| w.word.as_str()).collect();
        let b: Vec<&str> = r.iter().map(|w| w.word.as_str()).collect();
        for (oa, rb, len) in runs(&a, &b) {
            if len < MIN_RUN {
                continue;
            }
            for k in 0..len {
                let (ow, rw) = (&o[oa + k], &r[rb + k]);
                let Some(t) = ow.start else {
                    continue;
                };
                let e = (file, t - rw.start, rw.start);
                out.words.push(e);
                if ow.sentence_start {
                    out.sentence_starts.push(e);
                }
            }
        }
    }
    out
}

/// Maximal equal runs `(old index, new index, length)`, merging adjacent ops.
fn runs(a: &[&str], b: &[&str]) -> Vec<(usize, usize, usize)> {
    let mut out: Vec<(usize, usize, usize)> = Vec::new();
    for op in capture_diff_slices(Algorithm::Myers, a, b) {
        if let DiffOp::Equal {
            old_index,
            new_index,
            len,
        } = op
        {
            match out.last_mut() {
                Some(last) if last.0 + last.2 == old_index && last.1 + last.2 == new_index => {
                    last.2 += len
                }
                _ => out.push((old_index, new_index, len)),
            }
        }
    }
    out
}

/// Statistics of `errors` (`(file, signed error, reference time)`).
pub fn stats(errors: &[(usize, f64, f64)]) -> Stats {
    let mut abs: Vec<f64> = errors.iter().map(|e| e.1.abs()).collect();
    if abs.is_empty() {
        return Stats::default();
    }
    abs.sort_by(f64::total_cmp);
    let n = abs.len();
    let pct = |p: f64| abs[((p * n as f64) as usize).min(n - 1)];
    let median = if n % 2 == 1 {
        abs[n / 2]
    } else {
        (abs[n / 2 - 1] + abs[n / 2]) / 2.0
    };
    Stats {
        n,
        median,
        p90: pct(0.9),
        p99: pct(0.99),
        within_half_s: abs.iter().filter(|&&x| x <= 0.5).count() as f64 / n as f64,
        within_1s: abs.iter().filter(|&&x| x <= 1.0).count() as f64 / n as f64,
        max: abs[n - 1],
        drift_ms_per_min: drift(errors),
    }
}

/// Least-squares slope of signed error over time, each file centred on its
/// own means so a per-file offset isn't read as drift.
fn drift(errors: &[(usize, f64, f64)]) -> f64 {
    let mut by_file: HashMap<usize, Vec<(f64, f64)>> = HashMap::new();
    for &(f, e, t) in errors {
        by_file.entry(f).or_default().push((t / 60.0, e));
    }
    let (mut sxy, mut sxx) = (0.0, 0.0);
    for pts in by_file.values() {
        let n = pts.len() as f64;
        let mx = pts.iter().map(|p| p.0).sum::<f64>() / n;
        let my = pts.iter().map(|p| p.1).sum::<f64>() / n;
        for &(x, y) in pts {
            sxy += (x - mx) * (y - my);
            sxx += (x - mx) * (x - mx);
        }
    }
    if sxx == 0.0 {
        return 0.0;
    }
    sxy / sxx * 1000.0
}

/// Whether `report` meets every floor; the failures otherwise.
pub fn check(report: &EvalReport) -> Result<(), Vec<String>> {
    let mut fails = Vec::new();
    floors("", &report.words, &report.sentence_starts, &mut fails);
    if let Some(a) = &report.after_cuts {
        if a.scored < a.cuts {
            fails.push(format!(
                "{} of {} cuts' first sentences scored",
                a.scored, a.cuts
            ));
        }
        floors("after cuts: ", &a.words, &a.sentence_starts, &mut fails);
    }
    if fails.is_empty() {
        Ok(())
    } else {
        Err(fails)
    }
}

/// Hold word starts `w` and sentence starts `s` to the floors, naming each miss after `what`.
fn floors(what: &str, w: &Stats, s: &Stats, fails: &mut Vec<String>) {
    if s.n == 0 || s.median > SENTENCE_MEDIAN_MAX {
        fails.push(format!(
            "{what}sentence-start median {:.3} s > {SENTENCE_MEDIAN_MAX}",
            s.median
        ));
    }
    if s.within_1s < SENTENCE_WITHIN_1S_MIN {
        fails.push(format!(
            "{what}sentence starts within 1 s {:.4} < {SENTENCE_WITHIN_1S_MIN}",
            s.within_1s
        ));
    }
    if w.n == 0 || w.median > WORD_MEDIAN_MAX {
        fails.push(format!(
            "{what}word-start median {:.3} s > {WORD_MEDIAN_MAX}",
            w.median
        ));
    }
    if w.within_half_s < WORD_WITHIN_HALF_S_MIN {
        fails.push(format!(
            "{what}word starts within 0.5 s {:.4} < {WORD_WITHIN_HALF_S_MIN}",
            w.within_half_s
        ));
    }
}

/// Our words per audio file part (the reference's `audio_idx`), from the
/// segments and the manifest's text.
pub fn our_words(manifest: &AlignManifest, segments: &[AlignSegment]) -> Vec<Vec<OurWord>> {
    let texts: HashMap<i64, Vec<char>> = manifest
        .documents
        .iter()
        .map(|d| (d.spine_index, d.text.chars().collect()))
        .collect();
    let parts = timeline_parts(manifest);
    let mut out = vec![Vec::new(); parts.len()];
    for seg in segments {
        let Some(text) = texts.get(&seg.spine_index) else {
            continue;
        };
        let (a, b) = (
            seg.char_start as usize,
            (seg.char_end as usize).min(text.len()),
        );
        let Some(file) = parts.iter().rposition(|p| seg.audio_start >= p.start) else {
            continue;
        };
        let offset = parts[file].start;
        let spoken: HashMap<usize, Vec<String>> = words(&text[a.min(b)..b])
            .into_iter()
            .map(|w| (w.offset, w.spoken))
            .collect();
        for (i, w) in seg.words.iter().enumerate() {
            let Some(sp) = spoken.get(&(w.offset as usize)) else {
                continue;
            };
            for (j, s) in sp.iter().enumerate() {
                out[file].push(OurWord {
                    word: s.clone(),
                    start: if j == 0 {
                        w.start.map(|t| t - offset)
                    } else {
                        None
                    },
                    sentence_start: i == 0 && j == 0,
                });
            }
        }
    }
    out
}

/// Coverage by the aligner's own rules and word splitting.
pub fn coverage(manifest: &AlignManifest, segments: &[AlignSegment]) -> anyhow::Result<Coverage> {
    let prepared = prepare(manifest)?;
    let mut cov = Coverage::over_audio(prepared.total_seconds);
    for t in segments
        .iter()
        .flat_map(|s| s.words.iter().filter_map(|w| w.start))
    {
        cov.hear(t);
    }
    for (n, d) in prepared.docs.iter().enumerate() {
        let words: usize = sentences(&d.text, 0..d.text.len())
            .iter()
            .map(|s| s.words.len())
            .sum();
        let matched: usize = segments
            .iter()
            .filter(|s| s.spine_index == d.spine_index)
            .map(|s| s.words.iter().filter(|w| w.start.is_some()).count())
            .sum();
        cov.add(n, d.matter, words, matched);
    }
    Ok(cov)
}

#[derive(Deserialize)]
struct RefLine {
    audio_idx: usize,
    words: Vec<RefEntry>,
}

#[derive(Deserialize)]
struct RefEntry {
    w: String,
    s: f64,
}

/// Reference words per audio file from `reference.jsonl`.
pub fn read_reference(path: &Path, files: usize) -> anyhow::Result<Vec<Vec<RefWord>>> {
    let text = std::fs::read_to_string(path).with_context(|| format!("read {}", path.display()))?;
    let mut out = vec![Vec::new(); files];
    for line in text.lines().filter(|l| !l.trim().is_empty()) {
        let r: RefLine = serde_json::from_str(line).context("a reference line")?;
        let Some(slot) = out.get_mut(r.audio_idx) else {
            continue;
        };
        for e in r.words {
            slot.extend(
                spoken_words(&e.w)
                    .into_iter()
                    .map(|word| RefWord { word, start: e.s }),
            );
        }
    }
    Ok(out)
}

/// Segments from an `align` or `bench` output file.
pub fn read_segments(path: &Path) -> anyhow::Result<Vec<AlignSegment>> {
    let text = std::fs::read_to_string(path).with_context(|| format!("read {}", path.display()))?;
    Ok(text
        .lines()
        .filter_map(|l| match serde_json::from_str::<AlignEvent>(l) {
            Ok(AlignEvent::Segment(s)) => Some(s),
            _ => None,
        })
        .collect())
}

/// Run `eval`; returns the exit code.
pub fn main(flags: &Flags, out: &mut dyn Write) -> anyhow::Result<i32> {
    let manifest = read_manifest(&flags.path("manifest")?)?;
    let segments = read_segments(&flags.path("segments")?)?;
    let reference = read_reference(&flags.path("reference")?, timeline_parts(&manifest).len())?;
    let matched = match_files(&our_words(&manifest, &segments), &reference);
    let mut report = EvalReport::new(&matched, &coverage(&manifest, &segments)?);
    if let Some(path) = flags.get("after-cuts") {
        let text = std::fs::read_to_string(path).with_context(|| format!("read {path}"))?;
        let plan: Abridged = serde_json::from_str(&text).context("`abridge`'s output")?;
        report.after_cuts = Some(after_cuts(&matched, &plan.after_cuts));
    }
    writeln!(out, "{}", serde_json::to_string_pretty(&report)?)?;
    if flags.on("check") {
        if let Err(fails) = check(&report) {
            for f in fails {
                eprintln!("omnisync eval: below the floor: {f}");
            }
            return Ok(1);
        }
    }
    Ok(0)
}

#[cfg(test)]
mod tests;
