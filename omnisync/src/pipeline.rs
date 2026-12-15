//! One alignment run over a manifest: the whole book's text against its
//! whole audio, streamed through the model and the windowed search (which
//! picks up past a cut), and every committed sentence handed on as a
//! protocol segment on the map's timeline. Coverage of the text and of the
//! audio is tallied as it goes.
//!
//! The book is one stream even when both formats carry chapters. Cutting it
//! at matched chapters gained nothing on books whose labels agree, and
//! confined the search to the wrong text on books whose labels don't.

use std::cell::RefCell;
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

/// A checked manifest.
#[derive(Debug, Clone, PartialEq)]
pub struct Prepared {
    pub docs: Vec<Doc>,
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

/// Check `manifest` and read its text.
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
    Ok(Prepared {
        docs,
        total_seconds,
    })
}

/// Align the book, emitting progress and segments through `emit`. `audio`
/// streams the whole timeline.
pub fn run<M: Scorer, A: SampleSource>(
    prepared: &Prepared,
    tokenizer: &Tokenizer,
    model: M,
    audio: A,
    emit: impl FnMut(&AlignEvent) -> anyhow::Result<()>,
) -> anyhow::Result<Report> {
    let emit = RefCell::new(emit);
    let mut coverage = Coverage::over_audio(prepared.total_seconds);
    progress(&emit, prepared, 0.0)?;
    let text: Vec<(usize, Sentence)> = prepared
        .docs
        .iter()
        .enumerate()
        .flat_map(|(d, doc)| {
            sentences(&doc.text, 0..doc.text.len())
                .into_iter()
                .map(move |s| (d, s))
        })
        .collect();
    let tokens: Vec<SentenceTokens> = text
        .iter()
        .map(|(_, s)| SentenceTokens::new(s, tokenizer))
        .collect();
    let mut results: Vec<Option<Aligned>> = vec![None; text.len()];
    let job = Job {
        prepared,
        text: &text,
        tokens: &tokens,
        tokenizer,
        emit: &emit,
    };
    let timings = job.align(model, audio, &mut results, &mut coverage)?;
    for (((d, _), t), r) in text.iter().zip(&tokens).zip(&results) {
        let matter = prepared.docs[*d].matter;
        coverage.tally(*d, matter, std::slice::from_ref(t), std::slice::from_ref(r));
    }
    progress(&emit, prepared, prepared.total_seconds)?;
    Ok(Report {
        coverage,
        audio_seconds: prepared.total_seconds,
        timings,
        sentences: text.len(),
        aligned: results.iter().filter(|r| r.is_some()).count(),
    })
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

/// The book's alignment.
struct Job<'a, E> {
    prepared: &'a Prepared,
    text: &'a [(usize, Sentence)],
    tokens: &'a [SentenceTokens],
    tokenizer: &'a Tokenizer,
    emit: Emit<'a, E>,
}

impl<E: FnMut(&AlignEvent) -> anyhow::Result<()>> Job<'_, E> {
    /// Stream `audio` through `model` and the search, noting each matched
    /// word in `coverage`'s audio.
    fn align<M: Scorer, A: SampleSource>(
        &self,
        model: M,
        audio: A,
        results: &mut [Option<Aligned>],
        coverage: &mut Coverage,
    ) -> anyhow::Result<Timings> {
        let fps = model.fps();
        let params = WindowParams::validated(fps, model.vocab());
        let expected = (self.prepared.total_seconds * fps).round() as usize;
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
                let seconds = |f: usize| f as f64 / fps;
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
                let _ = progress(self.emit, self.prepared, f as f64 / fps);
            },
        )?;
        let mut timings = stream.timings;
        let other = timings.decode + timings.features + timings.inference;
        timings.search = started.elapsed().saturating_sub(other);
        Ok(timings)
    }
}

#[cfg(test)]
mod tests;
