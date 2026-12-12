//! Sliding windows over one chapter's emissions, the prototype's
//! `align_chapter`: 90 s windows holding 1.5× the text the audio should
//! speak; a sentence commits once it ends before the window's last 15 s,
//! the first sentence the path didn't reach starts the next window, and a
//! window that commits nothing slides 75 s. Then per word: its start is the
//! first frame of its first token, kept only when the mean posterior over
//! its token frames reaches 0.5. Coverage counts those words.

use omnibus_shared::omnisync::protocol::{AlignSegment, AlignWord, DocumentMatter};
use omnibus_shared::omnisync::OMNISYNC_COVERAGE_FLOOR;

use crate::search::{viterbi_free_end, Emissions, Path, Skips};
use crate::text::Sentence;
use crate::tokenizer::Tokenizer;

/// The search and commit settings.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct WindowParams {
    pub window_frames: usize,
    pub margin_frames: usize,
    /// Text budget over what the audio's average rate would speak.
    pub slack: f32,
    pub skips: Option<Skips>,
    /// The mean posterior a word needs to count as matched.
    pub confidence_floor: f32,
    /// The emission column of the star token.
    pub star: usize,
}

impl WindowParams {
    /// The validated settings at `fps` emission frames per second.
    pub fn validated(fps: f64, star: usize) -> Self {
        WindowParams {
            window_frames: (90.0 * fps).round() as usize,
            margin_frames: (15.0 * fps).round() as usize,
            slack: 1.5,
            skips: Some(Skips { cost: 50.0, max: 6 }),
            confidence_floor: 0.5,
            star,
        }
    }
}

/// One sentence's emission columns, per word (empty for a word no piece covers).
#[derive(Debug, Clone, PartialEq, Default)]
pub struct SentenceTokens {
    pub words: Vec<Vec<usize>>,
}

impl SentenceTokens {
    /// Cut `sentence` into model pieces; a piece's column is its id plus one
    /// (blank holds column 0).
    pub fn new(sentence: &Sentence, tokenizer: &Tokenizer) -> Self {
        let words = sentence
            .words
            .iter()
            .map(|w| {
                w.spoken
                    .iter()
                    .flat_map(|s| tokenizer.encode_word(s))
                    .map(|id| id as usize + 1)
                    .collect()
            })
            .collect();
        SentenceTokens { words }
    }

    fn len(&self) -> usize {
        self.words.iter().map(Vec::len).sum()
    }
}

/// A committed sentence, in frames from the chapter's start.
#[derive(Debug, Clone, PartialEq)]
pub struct Aligned {
    pub sentence: usize,
    pub start: usize,
    pub end: usize,
    pub confidence: f32,
    /// Per word: its first frame, or `None` when unmatched.
    pub words: Vec<Option<usize>>,
    /// The window it was committed in, for diagnostics.
    pub window_start: usize,
}

/// A stream of emission frames that is filled ahead and released behind.
pub trait FrameSource: Emissions {
    /// Make frames `..upto` available, unless the audio ends first; returns
    /// how many frames are available.
    fn fill(&mut self, upto: usize) -> anyhow::Result<usize>;
    /// Let frames before `frame` go.
    fn release_before(&mut self, frame: usize);
}

/// Align `sentences` against `src`, calling `commit` for each committed
/// sentence in order and `progress` with the frames consumed so far.
/// `expected_frames` (from the audio's known duration) sets the text budget.
pub fn align_stream<S: FrameSource>(
    src: &mut S,
    sentences: &[SentenceTokens],
    expected_frames: usize,
    params: &WindowParams,
    mut commit: impl FnMut(Aligned) -> anyhow::Result<()>,
    mut progress: impl FnMut(usize),
) -> anyhow::Result<()> {
    let total: usize = sentences.iter().map(SentenceTokens::len).sum();
    let rate = total as f32 / expected_frames.max(1) as f32;
    let win = params.window_frames;
    let (mut i, mut f0) = (0usize, 0usize);
    while i < sentences.len() {
        let available = src.fill(f0 + win + 1)?;
        if f0 >= available {
            break;
        }
        let last = f0 + win >= available;
        let f1 = if last { available } else { f0 + win };
        src.release_before(f0);
        let budget = (f1 - f0) as f32 * rate * params.slack;
        let (mut j, mut used) = (i, 0usize);
        while j < sentences.len() && (used as f32) < budget {
            used += sentences[j].len();
            j += 1;
        }
        let w = Window::build(sentences, i, j, params.star);
        let path = viterbi_free_end(src, f0, f1, &w.targets, &w.stars, params.skips);
        let committed = w.commit(&path, sentences, (f0, f1, last), params, &mut commit)?;
        progress(f1);
        // Unlike the prototype, a last window that committed something runs
        // again from there: its text budget may have cut the tail short.
        match (committed, last) {
            (Some((k, end)), _) => (i, f0) = (k + 1, end),
            (None, true) => break,
            (None, false) => f0 += win - params.margin_frames,
        }
    }
    Ok(())
}

/// One window's targets: a star, then each sentence's tokens and a star.
struct Window {
    targets: Vec<usize>,
    stars: Vec<usize>,
    /// Per sentence of the window: the target index of its first token.
    first: Vec<usize>,
    from: usize,
}

impl Window {
    fn build(sentences: &[SentenceTokens], from: usize, to: usize, star: usize) -> Self {
        let mut targets = vec![star];
        let mut stars = vec![0];
        let mut first = Vec::new();
        for s in &sentences[from..to] {
            first.push(targets.len());
            targets.extend(s.words.iter().flatten());
            stars.push(targets.len());
            targets.push(star);
        }
        Window {
            targets,
            stars,
            first,
            from,
        }
    }

    /// Commit the window's sentences; returns the last one committed and its end frame.
    fn commit(
        &self,
        path: &Path,
        sentences: &[SentenceTokens],
        (f0, f1, last): (usize, usize, bool),
        params: &WindowParams,
        commit: &mut impl FnMut(Aligned) -> anyhow::Result<()>,
    ) -> anyhow::Result<Option<(usize, usize)>> {
        let mut committed = None;
        for (n, &first) in self.first.iter().enumerate() {
            let k = self.from + n;
            let len = sentences[k].len();
            if len == 0 {
                continue;
            }
            if path.reached.is_none_or(|r| first + len - 1 > r) {
                break;
            }
            let spans = &path.spans[first..first + len];
            let Some(spans) = spans.iter().copied().collect::<Option<Vec<_>>>() else {
                continue;
            };
            let end = spans[len - 1].end;
            if !last && end + params.margin_frames >= f1 && committed.is_some() {
                break;
            }
            commit(aligned(
                k,
                &sentences[k],
                &spans,
                params.confidence_floor,
                f0,
            ))?;
            committed = Some((k, end));
        }
        Ok(committed)
    }
}

fn aligned(
    k: usize,
    tokens: &SentenceTokens,
    spans: &[crate::search::Span],
    floor: f32,
    window_start: usize,
) -> Aligned {
    let weighted = |s: &[crate::search::Span]| {
        let frames: usize = s.iter().map(|x| x.end - x.start).sum();
        s.iter()
            .map(|x| x.score * (x.end - x.start) as f32)
            .sum::<f32>()
            / frames.max(1) as f32
    };
    let mut at = 0;
    let words = tokens
        .words
        .iter()
        .map(|w| {
            let own = &spans[at..at + w.len()];
            at += w.len();
            let first = own.first()?;
            (weighted(own) >= floor).then_some(first.start)
        })
        .collect();
    Aligned {
        sentence: k,
        start: spans[0].start,
        end: spans[spans.len() - 1].end,
        confidence: weighted(spans),
        words,
        window_start,
    }
}

/// The protocol segment for a committed sentence of document `spine_index`,
/// with frames turned into timeline seconds by `seconds`. `None` when no
/// word of it matched.
pub fn to_segment(
    spine_index: i64,
    sentence: &Sentence,
    aligned: &Aligned,
    seconds: impl Fn(usize) -> f64,
) -> Option<AlignSegment> {
    let words: Vec<AlignWord> = sentence
        .words
        .iter()
        .zip(&aligned.words)
        .map(|(w, start)| AlignWord {
            offset: w.offset as u32,
            start: start.map(&seconds),
        })
        .collect();
    let audio_start = words.iter().find_map(|w| w.start)?;
    Some(AlignSegment {
        spine_index,
        char_start: sentence.start as u64,
        char_end: sentence.end as u64,
        audio_start,
        audio_end: seconds(aligned.end).max(audio_start),
        confidence: f64::from(aligned.confidence),
        words,
    })
}

/// Matched words over all words of the documents that count.
#[derive(Debug, Clone, Copy, Default, PartialEq)]
pub struct Coverage {
    pub matched: usize,
    pub total: usize,
}

impl Coverage {
    /// Count a sentence of a `matter` document with `matched` of its `words` matched.
    pub fn add(&mut self, matter: DocumentMatter, words: usize, matched: usize) {
        if matter == DocumentMatter::Body {
            self.total += words;
            self.matched += matched;
        }
    }

    /// Count every word of `sentences`, from a `matter` document, and the ones
    /// `results` (per sentence, `None` when never committed) matched.
    pub fn tally(
        &mut self,
        matter: DocumentMatter,
        sentences: &[SentenceTokens],
        results: &[Option<Aligned>],
    ) {
        for (s, r) in sentences.iter().zip(results) {
            let matched = r
                .as_ref()
                .map_or(0, |a| a.words.iter().filter(|w| w.is_some()).count());
            self.add(matter, s.words.len(), matched);
        }
    }

    /// The share matched, 0 to 1 (1 when nothing counts).
    pub fn share(&self) -> f64 {
        if self.total == 0 {
            return 1.0;
        }
        self.matched as f64 / self.total as f64
    }

    /// `Err` with the reason a reader sees when the share is under the floor.
    pub fn verdict(&self) -> Result<(), String> {
        let share = self.share();
        if share >= OMNISYNC_COVERAGE_FLOOR {
            return Ok(());
        }
        Err(format!(
            "only {}% of the text lined up",
            (share * 100.0).floor() as i64
        ))
    }
}

#[cfg(test)]
mod tests;
