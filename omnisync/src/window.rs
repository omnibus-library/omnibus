//! Sliding windows over one chapter's emissions, the prototype's
//! `align_chapter`: 90 s windows holding 1.5× the text the audio should
//! speak; a sentence commits once it ends before the window's last 15 s,
//! the first sentence the path didn't reach starts the next window, and a
//! window that commits nothing slides 75 s. After two windows in a row move
//! the text on by nothing (no sentence with half its words matched), the
//! text may jump ahead to where the audio picks up (`pickup`). Then per
//! word: its start is the first frame of its first token, kept only when the
//! mean posterior over its token frames reaches 0.5. Coverage counts those
//! words per body document, leaving out a short unnarrated tail of whole
//! documents, and the 30 s stretches of audio holding one; a run is judged
//! on both shares and on how much of the text the tail holds.

use std::collections::{BTreeMap, BTreeSet};

use omnibus_shared::omnisync::protocol::{AlignSegment, AlignWord, DocumentMatter};
use omnibus_shared::omnisync::{
    OMNISYNC_AUDIO_MATCHED_MIN, OMNISYNC_AUDIO_STRETCH_SECONDS, OMNISYNC_COVERAGE_FLOOR,
    OMNISYNC_TEXT_MATCHED_MIN, OMNISYNC_UNNARRATED_TAIL_MAX,
};

use crate::pickup::{PickUp, PICK_UP_AFTER, PICK_UP_SECONDS};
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
    /// Frames a pick-up transcribes.
    pub pick_up_frames: usize,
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
            pick_up_frames: (PICK_UP_SECONDS * fps).round() as usize,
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

/// A committed sentence moves the text on when at least this share of its
/// words matched; one under it, committed while stuck, is held back.
pub const MOVED_ON_SHARE: f64 = 0.5;

/// Align `sentences` against `src`, calling `commit` for each committed
/// sentence in order and `progress` with the frames consumed so far.
/// `expected_frames` (from the audio's known duration) sets the text budget;
/// `pick_up` indexes the same sentences, to find where audio resumes after a cut.
pub fn align_stream<S: FrameSource>(
    src: &mut S,
    sentences: &[SentenceTokens],
    expected_frames: usize,
    params: &WindowParams,
    pick_up: Option<&PickUp>,
    mut commit: impl FnMut(Aligned) -> anyhow::Result<()>,
    mut progress: impl FnMut(usize),
) -> anyhow::Result<()> {
    let total: usize = sentences.iter().map(SentenceTokens::len).sum();
    let rate = total as f32 / expected_frames.max(1) as f32;
    let win = params.window_frames;
    let (mut i, mut f0, mut done) = (0usize, 0usize, 0usize);
    let mut stuck = Stuck::default();
    while i < sentences.len() {
        let available = src.fill(f0 + win + 1)?;
        if f0 >= available {
            break;
        }
        let last = f0 + win >= available;
        let f1 = if last { available } else { f0 + win };
        src.release_before(stuck.held.unwrap_or(f0).min(f0));
        let budget = (f1 - f0) as f32 * rate * params.slack;
        let (mut j, mut used) = (i, 0usize);
        while j < sentences.len() && (used as f32) < budget {
            used += sentences[j].len();
            j += 1;
        }
        let w = Window::build(sentences, i, j, params.star);
        let path = viterbi_free_end(
            src,
            f0,
            f1,
            &w.targets,
            (&w.stars, &w.mid_word),
            params.skips,
        );
        let mut got = Vec::new();
        let committed = w.commit(&path, sentences, (f0, f1, last), params, &mut got);
        // A pick-up rereads held audio; progress never runs backwards.
        done = done.max(f1);
        progress(done);
        if let Some(n) = got.iter().rposition(moved_on) {
            // Weak sentences after the last strong one may be where a cut begins.
            let trailing = got.split_off(n + 1);
            let end = got[n].end;
            stuck.pending.extend(got);
            stuck.pending.drain(..).try_for_each(&mut commit)?;
            stuck = Stuck::default();
            if !trailing.is_empty() {
                (stuck.pending, stuck.held) = (trailing, Some(end));
            }
        } else {
            stuck.pending.extend(got);
            stuck.empty += 1;
            if let Some((k, from)) = stuck.pick_up(src, pick_up, params, i, f0) {
                // The held-back sentences lie in the text skipped over.
                (i, f0, stuck) = (k, from, Stuck::default());
                continue;
            }
            // Audio a failed pick-up tried isn't tried again.
            if stuck.empty >= PICK_UP_AFTER {
                stuck.held = Some(f0);
            }
            stuck.held.get_or_insert(f0);
        }
        // Unlike the prototype, a last window that committed something runs
        // again from there: its text budget may have cut the tail short.
        match committed {
            Some((k, end)) => (i, f0) = (k + 1, end),
            None if last => break,
            None => f0 += win - params.margin_frames,
        }
    }
    stuck.pending.into_iter().try_for_each(commit)
}

fn moved_on(a: &Aligned) -> bool {
    let matched = a.words.iter().filter(|w| w.is_some()).count();
    matched as f64 >= MOVED_ON_SHARE * a.words.len() as f64
}

/// Windows in a row that moved the text on by nothing: how many, the first
/// frame no strong sentence explains and no pick-up has tried (a pick-up
/// transcribes from there, so it stays held), and the weak sentences
/// committed since.
#[derive(Default)]
struct Stuck {
    empty: usize,
    held: Option<usize>,
    pending: Vec<Aligned>,
}

impl Stuck {
    /// Where to restart after a cut, `(sentence, frame)`: each 30 s from the
    /// held frame up to the window at `upto` is tried in turn, so the place
    /// the audio picks up isn't passed over.
    fn pick_up(
        &self,
        src: &impl Emissions,
        pick_up: Option<&PickUp>,
        params: &WindowParams,
        stuck: usize,
        upto: usize,
    ) -> Option<(usize, usize)> {
        let (pick_up, held) = (pick_up?, self.held?);
        if self.empty < PICK_UP_AFTER {
            return None;
        }
        let step = params.pick_up_frames.max(1);
        (held..upto).step_by(step).find_map(|from| {
            let to = (from + step).min(src.frames());
            Some((pick_up.find(src, (from, to), params.star, stuck)?, from))
        })
    }
}

/// One window's targets: a star, then each sentence's tokens and a star.
struct Window {
    targets: Vec<usize>,
    stars: Vec<usize>,
    /// Targets that continue the previous target's word.
    mid_word: Vec<usize>,
    /// Per sentence of the window: the target index of its first token.
    first: Vec<usize>,
    from: usize,
}

impl Window {
    fn build(sentences: &[SentenceTokens], from: usize, to: usize, star: usize) -> Self {
        let mut targets = vec![star];
        let mut stars = vec![0];
        let mut mid_word = Vec::new();
        let mut first = Vec::new();
        for s in &sentences[from..to] {
            first.push(targets.len());
            for word in &s.words {
                mid_word.extend(targets.len() + 1..targets.len() + word.len());
                targets.extend(word);
            }
            stars.push(targets.len());
            targets.push(star);
        }
        Window {
            targets,
            stars,
            mid_word,
            first,
            from,
        }
    }

    /// Commit the window's sentences into `out`; returns the last one
    /// committed and its end frame.
    fn commit(
        &self,
        path: &Path,
        sentences: &[SentenceTokens],
        (f0, f1, last): (usize, usize, bool),
        params: &WindowParams,
        out: &mut Vec<Aligned>,
    ) -> Option<(usize, usize)> {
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
            out.push(aligned(
                k,
                &sentences[k],
                &spans,
                params.confidence_floor,
                f0,
            ));
            committed = Some((k, end));
        }
        committed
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

/// A body document with under this share of its words matched was never narrated.
pub const UNNARRATED_DOC_MAX: f64 = 0.1;

/// Matched words over all words.
#[derive(Debug, Clone, Copy, Default, PartialEq)]
pub struct Tally {
    pub matched: usize,
    pub total: usize,
}

impl Tally {
    fn plus(self, other: Tally) -> Tally {
        Tally {
            matched: self.matched + other.matched,
            total: self.total + other.total,
        }
    }
}

/// How a run that passes may be used.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Fit {
    WordByWord,
    /// Under the coverage floor: used as an abridged map.
    Abridged,
}

/// Matched words per body document, keyed by its place in reading order,
/// and the stretches of the audio holding a matched word's start.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct Coverage {
    docs: BTreeMap<usize, Tally>,
    heard: BTreeSet<usize>,
    audio_seconds: f64,
}

impl Coverage {
    /// Coverage of a run over `audio_seconds` of timeline.
    pub fn over_audio(audio_seconds: f64) -> Self {
        Coverage {
            audio_seconds,
            ..Coverage::default()
        }
    }

    /// Count a sentence of document `doc` (its place in reading order), of
    /// `matter`, with `matched` of its `words` matched.
    pub fn add(&mut self, doc: usize, matter: DocumentMatter, words: usize, matched: usize) {
        if matter == DocumentMatter::Body {
            let t = self.docs.entry(doc).or_default();
            *t = t.plus(Tally {
                matched,
                total: words,
            });
        }
    }

    /// Count every word of `sentences`, from document `doc` of `matter`, and
    /// the ones `results` (per sentence, `None` when never committed) matched.
    pub fn tally(
        &mut self,
        doc: usize,
        matter: DocumentMatter,
        sentences: &[SentenceTokens],
        results: &[Option<Aligned>],
    ) {
        for (s, r) in sentences.iter().zip(results) {
            let matched = r
                .as_ref()
                .map_or(0, |a| a.words.iter().filter(|w| w.is_some()).count());
            self.add(doc, matter, s.words.len(), matched);
        }
    }

    /// Note a matched word starting `seconds` into the timeline.
    pub fn hear(&mut self, seconds: f64) {
        if (0.0..self.audio_seconds).contains(&seconds) {
            self.heard
                .insert((seconds / OMNISYNC_AUDIO_STRETCH_SECONDS) as usize);
        }
    }

    /// The words that count: every body word but an unnarrated tail.
    pub fn counted(&self) -> Tally {
        let all = self.body();
        if self.stops_early() {
            return all;
        }
        let tail = self.unnarrated_tail();
        Tally {
            matched: all.matched - tail.matched,
            total: all.total - tail.total,
        }
    }

    fn body(&self) -> Tally {
        self.docs.values().fold(Tally::default(), |a, &t| a.plus(t))
    }

    /// The trailing run of body documents the audio never narrated, such as
    /// a bonus chapter or acknowledgments an EPUB doesn't mark as back matter.
    fn unnarrated_tail(&self) -> Tally {
        let mut tail = Tally::default();
        for &t in self.docs.values().rev() {
            if t.total == 0 {
                continue;
            }
            if t.matched as f64 >= UNNARRATED_DOC_MAX * t.total as f64 {
                break;
            }
            tail = tail.plus(t);
        }
        tail
    }

    /// The unnarrated tail's share of the body words, 0 to 1.
    pub fn unnarrated_tail_share(&self) -> f64 {
        let all = self.body().total;
        if all == 0 {
            return 0.0;
        }
        self.unnarrated_tail().total as f64 / all as f64
    }

    /// A tail too long to be ebook-only extras: the recording stops early.
    fn stops_early(&self) -> bool {
        self.unnarrated_tail_share() > OMNISYNC_UNNARRATED_TAIL_MAX
    }

    /// Text matched: the share of counted words matched, 0 to 1 (1 when nothing counts).
    pub fn share(&self) -> f64 {
        let c = self.counted();
        if c.total == 0 {
            return 1.0;
        }
        c.matched as f64 / c.total as f64
    }

    /// Audio matched: the share of the timeline, in 30 s stretches, holding
    /// a matched word's start, 0 to 1 (1 with no timeline).
    pub fn audio_matched(&self) -> f64 {
        if self.audio_seconds <= 0.0 {
            return 1.0;
        }
        let stretch = OMNISYNC_AUDIO_STRETCH_SECONDS;
        let heard = self.heard.iter().fold(0.0, |sum, &k| {
            sum + stretch.min(self.audio_seconds - k as f64 * stretch)
        });
        heard / self.audio_seconds
    }

    /// How a run may be used, or `Err` with the reason a reader sees.
    pub fn verdict(&self) -> Result<Fit, String> {
        let text = self.share();
        if text < OMNISYNC_TEXT_MATCHED_MIN {
            return Err(format!("only {}% of the text lined up", percent(text)));
        }
        let audio = self.audio_matched();
        if audio < OMNISYNC_AUDIO_MATCHED_MIN {
            return Err(format!("only {}% of the audio lined up", percent(audio)));
        }
        if self.stops_early() {
            // Where the audio ends: the share of the body words before the tail.
            let ends = 1.0 - self.unnarrated_tail_share();
            return Err(format!("the audio ends at {}% of the text", percent(ends)));
        }
        Ok(if text >= OMNISYNC_COVERAGE_FLOOR {
            Fit::WordByWord
        } else {
            Fit::Abridged
        })
    }
}

/// Whole percent, rounded down; the nudge keeps 0.29 from reading 28.
fn percent(share: f64) -> i64 {
    (share * 100.0 + 1e-9).floor() as i64
}

#[cfg(test)]
mod tests;
