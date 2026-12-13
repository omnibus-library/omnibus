//! One alignment run over a manifest: the text cut at the chapter pairs
//! (each pair aligned on its own, so one bad chapter can't spill into the
//! next; no pairs means one stream), each stretch of audio streamed through
//! the model and the windowed search (which may pick up past a cut, looking
//! only inside the region), and every committed sentence handed on as a
//! protocol segment on the map's timeline. Coverage of the text and of the
//! audio is tallied as it goes.

use std::cell::RefCell;
use std::ops::Range;
use std::time::Instant;

use omnibus_shared::omnisync::protocol::{
    AlignEvent, AlignManifest, DocumentMatter, MANIFEST_VERSION,
};

use crate::emissions::{SampleSource, Scorer, Stream, Timings};
use crate::pickup::PickUp;
use crate::text::{sentences, Sentence};
use crate::tokenizer::Tokenizer;
use crate::window::{align_stream, to_segment, Aligned, Coverage, SentenceTokens, WindowParams};
use crate::OmnisyncError;

/// A manifest checked and cut into chapter stretches.
#[derive(Debug, Clone, PartialEq)]
pub struct Prepared {
    pub docs: Vec<Doc>,
    pub regions: Vec<Region>,
    /// The timeline's length in seconds.
    pub total_seconds: f64,
}

/// One document's text as chars.
#[derive(Debug, Clone, PartialEq)]
pub struct Doc {
    pub spine_index: i64,
    pub matter: DocumentMatter,
    pub text: Vec<char>,
}

/// A chapter pair: a stretch of the timeline and the text spoken in it.
#[derive(Debug, Clone, PartialEq)]
pub struct Region {
    pub from: f64,
    pub to: f64,
    /// `(index into docs, char range)`, in reading order.
    pub pieces: Vec<(usize, Range<usize>)>,
}

/// What a run measured.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct Report {
    pub coverage: Coverage,
    pub audio_seconds: f64,
    pub timings: Timings,
    /// Sentences in the text, and those committed.
    pub sentences: usize,
    pub aligned: usize,
}

/// Check `manifest` and cut its text at the chapter pairs that hold up.
pub fn prepare(manifest: &AlignManifest) -> Result<Prepared, OmnisyncError> {
    let bad = |what: &str| OmnisyncError::Manifest(what.to_string());
    if manifest.version != MANIFEST_VERSION {
        return Err(OmnisyncError::Manifest(format!(
            "version {} (this build reads {MANIFEST_VERSION})",
            manifest.version
        )));
    }
    if manifest.audio.is_empty() || manifest.audio.iter().any(|a| a.parts.is_empty()) {
        return Err(bad("no audio"));
    }
    if manifest.documents.is_empty() {
        return Err(bad("no text"));
    }
    let total_seconds = manifest
        .audio
        .iter()
        .map(|a| a.start_seconds + a.duration_seconds)
        .fold(0.0, f64::max);
    if !(total_seconds > 0.0 && total_seconds.is_finite()) {
        return Err(bad("the audio has no length"));
    }
    let docs: Vec<Doc> = manifest
        .documents
        .iter()
        .map(|d| Doc {
            spine_index: d.spine_index,
            matter: d.matter,
            text: d.text.chars().collect(),
        })
        .collect();
    let regions = regions(manifest, &docs, total_seconds);
    Ok(Prepared {
        docs,
        regions,
        total_seconds,
    })
}

/// Cut points `(doc, offset, seconds)`: the start, then every chapter pair
/// that moves forward in the text, not back in the audio, and lies inside
/// it. Text before a pair at 0 s gets no audio, so it stays unmatched.
fn regions(manifest: &AlignManifest, docs: &[Doc], total: f64) -> Vec<Region> {
    let mut cuts = vec![(0usize, 0usize, 0.0f64)];
    for c in &manifest.chapters {
        let Some(pos) = docs.iter().position(|d| d.spine_index == c.spine_index) else {
            continue;
        };
        let offset = (c.char_offset as usize).min(docs[pos].text.len());
        let &(lp, lo, la) = cuts.last().unwrap_or(&(0, 0, 0.0));
        if (pos, offset) > (lp, lo) && c.audio_seconds >= la && c.audio_seconds < total {
            cuts.push((pos, offset, c.audio_seconds));
        }
    }
    let end = (docs.len() - 1, docs[docs.len() - 1].text.len(), total);
    cuts.push(end);
    cuts.windows(2)
        .map(|w| {
            let ((p0, o0, a0), (p1, o1, a1)) = (w[0], w[1]);
            let pieces = (p0..=p1)
                .map(|d| {
                    let s = if d == p0 { o0 } else { 0 };
                    let e = if d == p1 { o1 } else { docs[d].text.len() };
                    (d, s..e)
                })
                .filter(|(_, r)| !r.is_empty())
                .collect();
            Region {
                from: a0,
                to: a1,
                pieces,
            }
        })
        .collect()
}

/// Align every region, emitting progress and segments through `emit`.
/// `open` streams the timeline stretch `[from, to)`.
pub fn run<M: Scorer, A: SampleSource>(
    prepared: &Prepared,
    tokenizer: &Tokenizer,
    model: M,
    mut open: impl FnMut(f64, f64) -> A,
    emit: impl FnMut(&AlignEvent) -> anyhow::Result<()>,
) -> anyhow::Result<Report> {
    let emit = RefCell::new(emit);
    let mut model = Some(model);
    let mut report = Report {
        coverage: Coverage::over_audio(prepared.total_seconds),
        audio_seconds: prepared.total_seconds,
        ..Report::default()
    };
    progress(&emit, prepared, 0.0)?;
    for region in &prepared.regions {
        let text: Vec<(usize, Sentence)> = region
            .pieces
            .iter()
            .flat_map(|(d, r)| {
                sentences(&prepared.docs[*d].text, r.clone())
                    .into_iter()
                    .map(move |s| (*d, s))
            })
            .collect();
        let tokens: Vec<SentenceTokens> = text
            .iter()
            .map(|(_, s)| SentenceTokens::new(s, tokenizer))
            .collect();
        let mut results: Vec<Option<Aligned>> = vec![None; text.len()];
        if region.to > region.from && !text.is_empty() {
            let m = model
                .take()
                .ok_or_else(|| anyhow::anyhow!("the model was lost between chapters"))?;
            let job = Job {
                prepared,
                region,
                text: &text,
                tokens: &tokens,
                tokenizer,
                emit: &emit,
            };
            let audio = open(region.from, region.to);
            let (m, timings) = job.align(m, audio, &mut results, &mut report.coverage)?;
            model = Some(m);
            report.timings = add(report.timings, timings);
        }
        for (((d, _), t), r) in text.iter().zip(&tokens).zip(&results) {
            let matter = prepared.docs[*d].matter;
            report
                .coverage
                .tally(*d, matter, std::slice::from_ref(t), std::slice::from_ref(r));
        }
        report.sentences += text.len();
        report.aligned += results.iter().filter(|r| r.is_some()).count();
        progress(&emit, prepared, region.to)?;
    }
    Ok(report)
}

type Emit<'a, E> = &'a RefCell<E>;

fn progress<E: FnMut(&AlignEvent) -> anyhow::Result<()>>(
    emit: Emit<'_, E>,
    prepared: &Prepared,
    done: f64,
) -> anyhow::Result<()> {
    (emit.borrow_mut())(&AlignEvent::Progress {
        done_seconds: done.clamp(0.0, prepared.total_seconds),
        total_seconds: prepared.total_seconds,
    })
}

/// One region's alignment.
struct Job<'a, E> {
    prepared: &'a Prepared,
    region: &'a Region,
    text: &'a [(usize, Sentence)],
    tokens: &'a [SentenceTokens],
    tokenizer: &'a Tokenizer,
    emit: Emit<'a, E>,
}

impl<E: FnMut(&AlignEvent) -> anyhow::Result<()>> Job<'_, E> {
    /// Stream `audio` through `model` and the search, noting each matched
    /// word in `coverage`'s audio; hands the model back.
    fn align<M: Scorer, A: SampleSource>(
        &self,
        model: M,
        audio: A,
        results: &mut [Option<Aligned>],
        coverage: &mut Coverage,
    ) -> anyhow::Result<(M, Timings)> {
        let fps = model.fps();
        let params = WindowParams::validated(fps, model.vocab());
        let from = self.region.from;
        let expected = ((self.region.to - from) * fps).round() as usize;
        let mut stream = Stream::new(audio, model);
        let started = Instant::now();
        let spoken: Vec<Vec<String>> = self
            .text
            .iter()
            .map(|(_, s)| s.words.iter().flat_map(|w| w.spoken.clone()).collect())
            .collect();
        let pick_up = PickUp::new(self.tokenizer, &spoken);
        align_stream(
            &mut stream,
            self.tokens,
            expected,
            &params,
            Some(&pick_up),
            |a| {
                let (d, sentence) = &self.text[a.sentence];
                let spine = self.prepared.docs[*d].spine_index;
                let seconds = |f: usize| from + f as f64 / fps;
                for &f in a.words.iter().flatten() {
                    coverage.hear(seconds(f));
                }
                if let Some(seg) = to_segment(spine, sentence, &a, seconds) {
                    (self.emit.borrow_mut())(&AlignEvent::Segment(seg))?;
                }
                let k = a.sentence;
                results[k] = Some(a);
                Ok(())
            },
            |f| {
                // Progress is advisory; a failed write shows up on the next segment.
                let _ = progress(self.emit, self.prepared, from + f as f64 / fps);
            },
        )?;
        let mut timings = stream.timings;
        let other = timings.decode + timings.features + timings.inference;
        timings.search = started.elapsed().saturating_sub(other);
        Ok((stream.into_model(), timings))
    }
}

fn add(a: Timings, b: Timings) -> Timings {
    Timings {
        decode: a.decode + b.decode,
        features: a.features + b.features,
        inference: a.inference + b.inference,
        search: a.search + b.search,
    }
}

#[cfg(test)]
mod tests;
