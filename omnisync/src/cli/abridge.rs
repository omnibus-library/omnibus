//! `omnisync abridge`: the abridged fixture's plan, from the full fixture's
//! reference and a checked-in cut plan (`test_data/omnisync/abridged_cuts.json`).
//! A cut drops a run of reference words, or a whole file. Audio is cut at
//! the middle of the silence either side, so no word is split, and later
//! words move earlier by the cut's length. Writes the abridged reference,
//! and prints what each kept file keeps (with the ffmpeg filter that keeps
//! it, for the shell), the share of the narrated words kept, and where the
//! first sentence after each cut lies, which `eval --after-cuts` scores.

use std::io::Write;

use anyhow::{bail, Context};
use serde::{Deserialize, Serialize};

use crate::text::{split, spoken_words};

use super::Flags;

/// The least silence, in seconds, either side of a cut.
pub const MIN_SILENCE: f64 = 0.3;
/// The first sentence after a cut runs at least this many words, so a
/// chapter number (`CHAPTER VI.`) runs on into its title: `eval` only
/// scores runs of three matching words.
const MARK_MIN_WORDS: usize = 3;

/// The checked-in cut plan.
#[derive(Debug, Clone, Deserialize)]
pub struct Plan {
    pub cuts: Vec<Cut>,
}

/// One cut: reference words `words[0]..words[1]` of file `file` (its
/// `audio_idx`), or with no `words` the whole file.
#[derive(Debug, Clone, Deserialize)]
pub struct Cut {
    pub file: usize,
    #[serde(default)]
    pub words: Option<[usize; 2]>,
}

/// One line of `reference.jsonl`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct RefFile {
    pub audio_idx: usize,
    pub file: String,
    pub words: Vec<RefEntry>,
}

/// One reference word, as Whisper wrote it, with its start and end in seconds.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct RefEntry {
    pub w: String,
    pub s: f64,
    pub e: f64,
}

/// What `abridge` prints.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Abridged {
    /// Narrated (reference) words kept, over all of them.
    pub kept_share: f64,
    pub files: Vec<KeptFile>,
    pub after_cuts: Vec<Mark>,
}

/// One file of the abridged recording.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct KeptFile {
    pub source: String,
    pub output: String,
    /// Stretches of the source kept, in seconds; an open end runs to the file's end.
    pub keep: Vec<(f64, Option<f64>)>,
    /// The ffmpeg `-filter_complex` that keeps them, out on `[out]`.
    pub filter: String,
}

/// Where the first sentence after a cut lies in the abridged reference:
/// its first and last words' starts.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct Mark {
    pub audio_idx: usize,
    pub start: f64,
    pub end: f64,
}

/// Cut `reference` (in `audio_idx` order) by `plan`: the plan's output and
/// the abridged reference.
pub fn abridge(plan: &Plan, reference: &[RefFile]) -> anyhow::Result<(Abridged, Vec<RefFile>)> {
    let (mut files, mut lines, mut after_cuts) = (Vec::new(), Vec::new(), Vec::new());
    let (mut kept, mut total) = (0usize, 0usize);
    let mut cut_before = false;
    for f in reference {
        let spoken = |w: &RefEntry| spoken_words(&w.w).len();
        total += f.words.iter().map(spoken).sum::<usize>();
        let cuts: Vec<&Cut> = plan.cuts.iter().filter(|c| c.file == f.audio_idx).collect();
        if cuts.iter().any(|c| c.words.is_none()) {
            cut_before = true;
            continue;
        }
        let mut ranges: Vec<[usize; 2]> = cuts.iter().filter_map(|c| c.words).collect();
        ranges.sort_unstable();
        let keep = keep(f, &ranges)?;
        let mut words = Vec::new();
        let mut marks = Vec::new();
        for (k, w) in f.words.iter().enumerate() {
            if ranges.iter().any(|r| (r[0]..r[1]).contains(&k)) {
                continue;
            }
            let Some(shift) = shift(&keep, w.s) else {
                bail!("file {}: word {k} lies in a cut", f.audio_idx);
            };
            if cut_before || ranges.iter().any(|r| r[1] == k) {
                marks.push(words.len());
            }
            cut_before = false;
            kept += spoken(w);
            words.push(RefEntry {
                w: w.w.clone(),
                s: w.s - shift,
                e: w.e - shift,
            });
        }
        cut_before = ranges.last().is_some_and(|r| r[1] == f.words.len());
        let audio_idx = lines.len();
        after_cuts.extend(marks.into_iter().map(|m| mark(audio_idx, &words, m)));
        let output = format!("abridged_{}", f.file);
        files.push(KeptFile {
            source: f.file.clone(),
            output: output.clone(),
            filter: filter(&keep),
            keep,
        });
        lines.push(RefFile {
            audio_idx,
            file: output,
            words,
        });
    }
    let kept_share = kept as f64 / total.max(1) as f64;
    let abridged = Abridged {
        kept_share,
        files,
        after_cuts,
    };
    Ok((abridged, lines))
}

/// The stretches of `f` left once `ranges` (sorted) are cut, each cut at
/// the middle of the silence around it.
fn keep(f: &RefFile, ranges: &[[usize; 2]]) -> anyhow::Result<Vec<(f64, Option<f64>)>> {
    let n = f.words.len();
    let at = |k: usize| -> anyhow::Result<f64> {
        let (before, after) = (&f.words[k - 1], &f.words[k]);
        if after.s - before.e < MIN_SILENCE {
            bail!(
                "file {}: no silence before word {k} ({:.2} s)",
                f.audio_idx,
                after.s - before.e
            );
        }
        Ok(((before.e + after.s) / 2.0 * 1000.0).round() / 1000.0)
    };
    let mut out = Vec::new();
    let mut from = Some(0.0);
    let mut last = 0;
    for &[a, b] in ranges {
        if a < 1 || a < last || a >= b || b > n {
            bail!("file {}: bad cut {a}..{b}", f.audio_idx);
        }
        let start = from.context("a cut after one that runs to the end")?;
        out.push((start, Some(at(a)?)));
        from = if b == n { None } else { Some(at(b)?) };
        last = b;
    }
    out.extend(from.map(|s| (s, None)));
    Ok(out)
}

/// How much earlier a word starting at `t` lands, or `None` when it was cut.
fn shift(keep: &[(f64, Option<f64>)], t: f64) -> Option<f64> {
    let mut gone = 0.0;
    let mut prev_end = 0.0;
    for &(a, b) in keep {
        gone += a - prev_end;
        if t >= a && b.is_none_or(|b| t < b) {
            return Some(gone);
        }
        prev_end = b?;
    }
    None
}

/// The first sentence of `words` from `from` on, by the aligner's own
/// sentence rules, at least [`MARK_MIN_WORDS`] long.
fn mark(audio_idx: usize, words: &[RefEntry], from: usize) -> Mark {
    // Whisper's quoting (`"'Indeed,'`) hides sentence ends from the splitter.
    let quote = |c: &char| {
        matches!(
            c,
            '"' | '\'' | '\u{2018}' | '\u{2019}' | '\u{201c}' | '\u{201d}'
        )
    };
    let (mut text, mut ends) = (Vec::new(), Vec::new());
    for w in words[from..].iter().take(200) {
        text.extend(w.w.chars().filter(|c| !quote(c)));
        ends.push(text.len());
    }
    let last = split(&text, 0, text.len())
        .into_iter()
        .map(|(_, end)| ends.partition_point(|&e| e < end))
        .find(|&k| k + 1 >= MARK_MIN_WORDS)
        .unwrap_or(ends.len() - 1)
        .min(ends.len() - 1);
    Mark {
        audio_idx,
        start: words[from].s,
        end: words[from + last].s,
    }
}

/// An ffmpeg filter graph that keeps `keep` of input 0's audio, in order, on `[out]`.
fn filter(keep: &[(f64, Option<f64>)]) -> String {
    let n = keep.len();
    let split: String = (0..n).map(|k| format!("[s{k}]")).collect();
    let mut graph = format!("[0:a]asplit={n}{split}");
    for (k, (a, b)) in keep.iter().enumerate() {
        let end = b.map(|b| format!(":end={b:.3}")).unwrap_or_default();
        graph.push_str(&format!(
            ";[s{k}]atrim=start={a:.3}{end},asetpts=PTS-STARTPTS[k{k}]"
        ));
    }
    let parts: String = (0..n).map(|k| format!("[k{k}]")).collect();
    graph.push_str(&format!(";{parts}concat=n={n}:v=0:a=1[out]"));
    graph
}

/// Every line of a `reference.jsonl`, in `audio_idx` order.
pub fn read_reference_files(path: &std::path::Path) -> anyhow::Result<Vec<RefFile>> {
    let text = std::fs::read_to_string(path).with_context(|| format!("read {}", path.display()))?;
    let mut files: Vec<RefFile> = text
        .lines()
        .filter(|l| !l.trim().is_empty())
        .map(serde_json::from_str)
        .collect::<Result<_, _>>()
        .context("a reference line")?;
    files.sort_by_key(|f| f.audio_idx);
    Ok(files)
}

/// Run `abridge`; returns the exit code.
pub fn main(flags: &Flags, out: &mut dyn Write) -> anyhow::Result<i32> {
    let plan_path = flags.path("plan")?;
    let plan: Plan = serde_json::from_str(
        &std::fs::read_to_string(&plan_path)
            .with_context(|| format!("read {}", plan_path.display()))?,
    )
    .context("the cut plan")?;
    let reference = read_reference_files(&flags.path("reference")?)?;
    let (abridged, lines) = abridge(&plan, &reference)?;
    let mut jsonl = String::new();
    for line in &lines {
        jsonl.push_str(&serde_json::to_string(line)?);
        jsonl.push('\n');
    }
    std::fs::write(flags.path("out-reference")?, jsonl)?;
    writeln!(out, "{}", serde_json::to_string_pretty(&abridged)?)?;
    Ok(0)
}

#[cfg(test)]
mod tests;
