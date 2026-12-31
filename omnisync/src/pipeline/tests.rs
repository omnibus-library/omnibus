use omnibus_shared::omnisync::protocol::{ManifestAudio, ManifestAudioPart, ManifestDocument};

use crate::emissions::{CHUNK_SECONDS, CONTEXT_SECONDS};
use crate::features::SAMPLE_RATE;
use crate::tokenizer::{Piece, PieceKind};

use super::*;

/// Frames per second, and seconds per spoken word, of [`Voice`].
const FPS: usize = 25;
const WORD_FRAMES: usize = 25;

/// Documents `(spine index, text)` against two audio files of `seconds` each.
fn manifest(documents: &[(i64, String)], seconds: f64) -> AlignManifest {
    let file = |id, start| ManifestAudio {
        book_file_id: id,
        start_seconds: start,
        duration_seconds: seconds,
        parts: vec![ManifestAudioPart {
            path: format!("/audio/{id}.mp3"),
            duration_seconds: seconds,
        }],
    };
    AlignManifest {
        version: MANIFEST_VERSION,
        documents: documents
            .iter()
            .map(|(spine_index, text)| ManifestDocument {
                spine_index: *spine_index,
                matter: DocumentMatter::Body,
                text: text.clone(),
            })
            .collect(),
        audio: vec![file(10, 0.0), file(11, seconds)],
    }
}

/// Word `n` of the test vocabulary: `taaa`, `taab`, ….
fn word(n: usize) -> String {
    let letter = |v: usize| char::from(b'a' + (v % 26) as u8);
    format!("t{}{}{}", letter(n / 676), letter(n / 26), letter(n))
}

/// Words `from..to` in sentences of five.
fn prose(from: usize, to: usize) -> String {
    let words: Vec<String> = (from..to).map(word).collect();
    words
        .chunks(5)
        .map(|s| {
            let s = s.join(" ");
            format!("T{}. ", &s[1..])
        })
        .collect()
}

/// A tokenizer whose piece `n` is the whole of word `n`.
fn tokenizer(words: usize) -> Tokenizer {
    let piece = |n| Piece {
        piece: format!("\u{2581}{}", word(n)),
        score: -1.0,
        kind: PieceKind::Normal,
    };
    Tokenizer::new((0..words).map(piece).collect())
}

struct Silence(usize);

impl SampleSource for Silence {
    fn read(&mut self, buf: &mut Vec<f32>, max: usize) -> anyhow::Result<usize> {
        let n = self.0.min(max);
        buf.extend(std::iter::repeat_n(0.0, n));
        self.0 -= n;
        Ok(n)
    }
}

/// A model that hears `said`, one word a second, whatever the samples hold.
struct Voice {
    said: Vec<usize>,
    words: usize,
    chunk: usize,
}

impl Scorer for Voice {
    fn fps(&self) -> f64 {
        FPS as f64
    }
    fn vocab(&self) -> usize {
        self.words + 1
    }
    fn log_probs(&mut self, _features: &[f32], frames: usize) -> anyhow::Result<Vec<f32>> {
        // A chunk is scored with two seconds of context before it.
        let from = (self.chunk * CHUNK_SECONDS).saturating_sub(CONTEXT_SECONDS) * FPS;
        self.chunk += 1;
        let blank = self.words;
        Ok((from..from + frames.div_ceil(4))
            .flat_map(|f| {
                let spoken = self.said.get(f / WORD_FRAMES).copied();
                let top = spoken.filter(|_| f % WORD_FRAMES < 3).unwrap_or(blank);
                (0..=blank).map(move |c| if c == top { -0.01 } else { -12.0 })
            })
            .collect())
    }
}

#[test]
fn run_picks_up_past_a_document_the_audio_leaves_out() {
    let (one, two, three) = (0..100, 100..400, 400..600);
    let said: Vec<usize> = one.clone().chain(three.clone()).collect();
    let text = [
        (3, prose(one.start, one.end)),
        (4, prose(two.start, two.end)),
        (5, prose(three.start, three.end)),
    ];
    let seconds = said.len();
    let prepared = prepare(&manifest(&text, seconds as f64 / 2.0)).expect("valid");
    let model = Voice {
        said,
        words: three.end,
        chunk: 0,
    };
    let mut segments = Vec::new();
    let report = run(
        &prepared,
        &tokenizer(three.end),
        model,
        Silence(seconds * SAMPLE_RATE),
        |e| {
            if let AlignEvent::Segment(s) = e {
                segments.push(s.clone());
            }
            Ok(())
        },
    )
    .expect("aligns");
    // The left-out document's 300 of 600 words; nothing else is missed.
    assert_eq!(report.coverage.share(), 0.5);
    let starts = |spine: i64| {
        let mut s = segments.iter().filter(move |s| s.spine_index == spine);
        s.next().map(|s| s.audio_start.round())
    };
    assert_eq!(starts(3), Some(0.0));
    assert_eq!(starts(4), None);
    assert_eq!(starts(5), Some(100.0), "on the whole timeline");
}

#[test]
fn prepare_measures_the_whole_timeline() {
    let p = prepare(&manifest(&[(2, "Title page.".into())], 100.0)).expect("valid");
    assert_eq!((p.docs.len(), p.total_seconds), (1, 200.0));
}

#[test]
fn prepare_rejects_manifest_without_audio() {
    let mut m = manifest(&[(2, "Title page.".into())], 100.0);
    m.audio.clear();
    assert!(matches!(prepare(&m), Err(OmnisyncError::Manifest(_))));
}
