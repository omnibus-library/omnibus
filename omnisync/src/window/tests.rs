use omnibus_shared::omnisync::protocol::DocumentMatter;

use crate::pickup::{NGRAM, PICK_UP_FLOOR};
use crate::search::{Matrix, BLANK};
use crate::text::sentences;
use crate::tokenizer::{Piece, PieceKind};

use super::*;

/// Columns: blank 0, tokens 1..=200, star 201.
const COLS: usize = 202;
const STAR: usize = 201;
const MUSIC: usize = 200;

fn params() -> WindowParams {
    WindowParams {
        window_frames: 60,
        margin_frames: 10,
        slack: 1.5,
        skips: Some(Skips { cost: 50.0, max: 6 }),
        confidence_floor: 0.5,
        star: STAR,
        pick_up_frames: 60,
    }
}

/// The word column `c` spells: its digits as letters, `12` as `tbc`.
fn word(c: usize) -> String {
    let digits = c.to_string();
    let letters = digits.bytes().map(|d| char::from(d - b'0' + b'a'));
    std::iter::once('t').chain(letters).collect()
}

/// One piece per column, each a whole word.
fn tokenizer() -> Tokenizer {
    let piece = |id: usize| Piece {
        piece: format!("\u{2581}{}", word(id + 1)),
        score: -1.0,
        kind: PieceKind::Normal,
    };
    Tokenizer::new((0..STAR - 1).map(piece).collect())
}

/// Emissions held whole, tracking what the window released.
struct Whole {
    m: Matrix,
    released: usize,
}

impl Emissions for Whole {
    fn frames(&self) -> usize {
        self.m.frames()
    }
    fn row(&self, t: usize) -> &[f32] {
        assert!(
            t >= self.released,
            "read frame {t} after releasing {}",
            self.released
        );
        self.m.row(t)
    }
}

impl FrameSource for Whole {
    fn fill(&mut self, _upto: usize) -> anyhow::Result<usize> {
        Ok(self.m.frames())
    }
    fn release_before(&mut self, frame: usize) {
        self.released = self.released.max(frame);
    }
}

/// One row per frame: `(column, posterior)` dominant, blank holding the
/// rest when the column isn't blank, the star flat at -3.
fn whole(frames: &[(usize, f32)]) -> Whole {
    let floor = (1e-6f32).ln();
    let mut data = Vec::new();
    for &(top, p) in frames {
        let mut row = vec![floor; COLS];
        row[top] = p.ln();
        if top != BLANK && p < 0.9 {
            row[BLANK] = ((1.0 - p) * 0.6).ln();
        }
        row[STAR] = -3.0;
        data.extend(row);
    }
    Whole {
        m: Matrix { data, cols: COLS },
        released: 0,
    }
}

/// Each token held three frames then a blank; two blanks after each sentence.
fn speak(sentences: &[SentenceTokens], frames: &mut Vec<(usize, f32)>) -> Vec<usize> {
    let mut starts = Vec::new();
    for s in sentences {
        starts.push(frames.len());
        for &t in s.words.iter().flatten() {
            frames.extend([(t, 0.95); 3]);
            frames.push((BLANK, 0.95));
        }
        frames.extend([(BLANK, 0.95); 2]);
    }
    starts
}

fn sentence(tokens: &[usize]) -> SentenceTokens {
    SentenceTokens {
        words: tokens.iter().map(|&t| vec![t]).collect(),
    }
}

fn run(src: &mut Whole, s: &[SentenceTokens]) -> Vec<Option<Aligned>> {
    let mut out = vec![None; s.len()];
    let frames = src.frames();
    let tokenizer = tokenizer();
    let spoken: Vec<Vec<String>> = s
        .iter()
        .map(|t| t.words.iter().flatten().map(|&c| word(c)).collect())
        .collect();
    let pick_up = PickUp::new(&tokenizer, &spoken);
    align_stream(
        src,
        s,
        frames,
        &params(),
        Some(&pick_up),
        |a| {
            let k = a.sentence;
            out[k] = Some(a);
            Ok(())
        },
        |_| {},
    )
    .expect("aligns");
    out
}

fn numbered(n: usize) -> Vec<SentenceTokens> {
    (0..n)
        .map(|k| sentence(&[3 * k + 1, 3 * k + 2, 3 * k + 3]))
        .collect()
}

#[test]
fn window_commits_only_sentences_ending_before_margin() {
    let s = numbered(8);
    let mut frames = vec![(MUSIC, 0.95); 2];
    let starts = speak(&s, &mut frames);
    let got = run(&mut whole(&frames), &s);
    for (k, a) in got.iter().enumerate() {
        let a = a
            .as_ref()
            .unwrap_or_else(|| panic!("sentence {k} not committed"));
        assert_eq!(a.start, starts[k], "sentence {k} start");
    }
    // Sentence 3 ends at frame 57, inside the first window's margin (50..60),
    // so it waits for the window that starts where sentence 2 ended.
    let first: Vec<usize> = got
        .iter()
        .flatten()
        .filter(|a| a.window_start == 0)
        .map(|a| a.sentence)
        .collect();
    assert_eq!(first, [0, 1, 2]);
    let third = got[3].as_ref().map(|a| a.window_start);
    assert_eq!(third, got[2].as_ref().map(|a| a.end));
}

#[test]
fn window_slides_past_audio_with_no_text() {
    let s = numbered(4);
    let mut frames = vec![(MUSIC, 0.95); 150];
    let starts = speak(&s, &mut frames);
    let got = run(&mut whole(&frames), &s);
    for (k, a) in got.iter().enumerate() {
        assert_eq!(a.as_ref().map(|a| a.start), Some(starts[k]), "sentence {k}");
    }
    assert!(
        got[0].as_ref().is_some_and(|a| a.window_start >= 100),
        "slid by 50 frames at a time"
    );
}

#[test]
fn word_below_confidence_floor_is_unmatched_with_no_time() {
    let s = numbered(2);
    let mut frames = vec![(MUSIC, 0.95); 2];
    speak(&s, &mut frames);
    for f in frames.iter_mut().filter(|f| f.0 == 2) {
        f.1 = 0.3;
    }
    let got = run(&mut whole(&frames), &s);
    let words = &got[0].as_ref().expect("sentence 0 committed").words;
    assert_eq!(words.len(), 3);
    assert!(words[0].is_some() && words[2].is_some());
    assert_eq!(words[1], None, "a word at 0.3 posterior has no time");
}

#[test]
fn coverage_counts_words_of_skipped_sentences_as_unmatched() {
    let a = sentence(&[1, 2, 3]);
    let b = SentenceTokens {
        words: (0..12).map(|k| vec![20 + k % 9, 30 + k % 7]).collect(),
    };
    // C is long enough that leaving it unexplained costs more than a skip.
    let c = sentence(&[7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18]);
    let all = [a.clone(), b, c.clone()];
    let mut frames = vec![(MUSIC, 0.95); 2];
    speak(&[a], &mut frames);
    frames.extend([(MUSIC, 0.95); 10]);
    speak(&[c], &mut frames);
    let got = run(&mut whole(&frames), &all);
    assert!(got[1].is_none(), "the sentence with no audio is skipped");
    let mut cov = Coverage::default();
    cov.tally(0, DocumentMatter::Body, &all, &got);
    assert_eq!(
        cov.counted(),
        Tally {
            matched: 15,
            total: 27
        }
    );
}

#[test]
fn coverage_leaves_out_documents_marked_as_back_matter() {
    let mut cov = Coverage::default();
    cov.add(0, DocumentMatter::Body, 100, 95);
    cov.add(1, DocumentMatter::Extra, 400, 0);
    assert_eq!(cov.share(), 0.95);
    assert_eq!(cov.verdict(), Ok(Fit::WordByWord));
}

/// Body documents in reading order, each `(words, matched)`.
fn body(docs: &[(usize, usize)]) -> Coverage {
    let mut cov = Coverage::default();
    for (n, &(words, matched)) in docs.iter().enumerate() {
        cov.add(n, DocumentMatter::Body, words, matched);
    }
    cov
}

#[test]
fn coverage_leaves_out_an_unnarrated_tail_under_the_cap() {
    // A bonus chapter, acknowledgments and an empty page: 10% of the words.
    let cov = body(&[(450, 432), (450, 432), (84, 3), (16, 0), (0, 0)]);
    assert_eq!(
        cov.counted(),
        Tally {
            matched: 864,
            total: 900
        }
    );
    assert_eq!(cov.share(), 0.96);
    assert_eq!(cov.unnarrated_tail_share(), 0.1);
    assert_eq!(cov.verdict(), Ok(Fit::WordByWord));
}

#[test]
fn coverage_counts_an_unnarrated_tail_over_the_cap() {
    // A recording that stops 80% of the way in is cut short, not padded.
    let cov = body(&[(800, 780), (200, 0)]);
    assert_eq!(cov.share(), 0.78);
    assert_eq!(cov.unnarrated_tail_share(), 0.2);
}

#[test]
fn coverage_tail_stops_at_a_document_with_a_tenth_of_its_words_matched() {
    let cov = body(&[(800, 780), (100, 10), (100, 0)]);
    assert_eq!(
        cov.counted(),
        Tally {
            matched: 790,
            total: 900
        }
    );
}

#[test]
fn coverage_counts_unnarrated_documents_before_the_end() {
    let cov = body(&[(800, 780), (100, 0), (100, 95)]);
    assert_eq!(
        cov.counted(),
        Tally {
            matched: 875,
            total: 1000
        }
    );
}

#[test]
fn expanded_number_takes_start_of_its_first_spoken_word() {
    let pieces = ["<unk>", "▁in", "▁eighteen", "▁eighty", "▁six", "▁he"];
    let tokenizer = Tokenizer::new(
        pieces
            .iter()
            .map(|p| Piece {
                piece: p.to_string(),
                score: -1.0,
                kind: if p.starts_with('<') {
                    PieceKind::Unknown
                } else {
                    PieceKind::Normal
                },
            })
            .collect(),
    );
    let text: Vec<char> = "In 1886 he".chars().collect();
    let sentence = sentences(&text, 0..text.len()).remove(0);
    let tokens = SentenceTokens::new(&sentence, &tokenizer);
    assert_eq!(tokens.words, [vec![2], vec![3, 4, 5], vec![6]]);
    let mut frames = vec![(BLANK, 0.95); 4];
    speak(std::slice::from_ref(&tokens), &mut frames);
    let got = run(&mut whole(&frames), std::slice::from_ref(&tokens));
    let aligned = got[0].as_ref().expect("committed");
    let segment = to_segment(7, &sentence, aligned, |f| f as f64 / 25.0).expect("matched");
    assert_eq!(segment.words.len(), 3, "one entry per original word");
    assert_eq!(segment.words[1].offset, 3);
    // "eighteen" is the second token spoken: frames 8..11.
    assert_eq!(segment.words[1].start, Some(8.0 / 25.0));
    assert_eq!(segment.audio_start, 4.0 / 25.0);
}

/// The tokens of `sentences` spoken one after another, each `(column, 0.95)`.
fn said(sentences: &[SentenceTokens]) -> Vec<(usize, f32)> {
    let mut frames = Vec::new();
    speak(sentences, &mut frames);
    frames
}

#[test]
fn window_picks_up_after_text_the_audio_left_out() {
    let s = numbered(40);
    // Sentences 4 to 29 are cut: past any skip arc and any window's text budget.
    let mut frames = vec![(MUSIC, 0.95); 2];
    let starts = speak(&s[..4], &mut frames);
    let after = speak(&s[30..], &mut frames);
    let got = run(&mut whole(&frames), &s);
    for k in 0..4 {
        assert_eq!(
            got[k].as_ref().map(|a| a.start),
            Some(starts[k]),
            "sentence {k}"
        );
    }
    assert!(
        got[4..30].iter().all(Option::is_none),
        "the cut stays unmatched"
    );
    for (n, k) in (30..40).enumerate() {
        let start = got[k].as_ref().map(|a| a.start);
        assert_eq!(start, Some(after[n]), "sentence {k}");
    }
}

#[test]
fn window_drops_weak_sentences_it_picks_up_past() {
    let s = numbered(40);
    let mut frames = vec![(MUSIC, 0.95); 2];
    speak(&s[..4], &mut frames);
    frames.extend([(MUSIC, 0.95); 70]);
    // The stuck sentence barely heard, so it commits with no word matched,
    // then the audio resumes at sentence 30.
    let weak = said(&s[4..5]).into_iter().map(|(c, p)| match c {
        BLANK => (c, p),
        _ => (c, 0.3),
    });
    frames.extend(weak);
    let after = speak(&s[30..], &mut frames);
    let got = run(&mut whole(&frames), &s);
    assert_eq!(
        got[4], None,
        "held back, then dropped on picking up past it"
    );
    for (n, k) in (30..40).enumerate() {
        let start = got[k].as_ref().map(|a| a.start);
        assert_eq!(start, Some(after[n]), "sentence {k}");
    }
}

#[test]
fn window_slides_on_when_no_stretch_ahead_clears_the_floor() {
    let s = numbered(30);
    let mut frames = vec![(MUSIC, 0.95); 2];
    speak(&s[..3], &mut frames);
    // Speech the text doesn't hold, but for one run of words from sentence
    // 20 on that shares one n-gram short of the floor.
    let near: Vec<usize> = (61..61 + PICK_UP_FLOOR - 1 + NGRAM - 1).collect();
    let foreign: Vec<usize> = (0..40).map(|k| 100 + (k * 37) % 99).collect();
    let noise = [&foreign[..20], &near, &foreign[20..]].concat();
    frames.extend(said(&[sentence(&noise)]));
    let starts = speak(&s[3..], &mut frames);
    let got = run(&mut whole(&frames), &s);
    for (n, k) in (3..30).enumerate() {
        let start = got[k].as_ref().map(|a| a.start);
        assert_eq!(start, Some(starts[n]), "sentence {k} after sliding on");
    }
}

#[test]
fn audio_matched_counts_stretches_holding_a_matched_word() {
    let mut cov = Coverage::over_audio(100.0);
    for t in [5.0, 10.0, 65.0, 95.0, 100.0, -1.0] {
        cov.hear(t);
    }
    // 0–30 s and 60–90 s, then the last 10 s: 70 of 100 seconds.
    assert!((cov.audio_matched() - 0.7).abs() < 1e-9);
}

/// One body document of 1000 words, `text` of them matched, over 300 s of
/// audio whose first `audio` stretches of ten hold a matched word.
fn run_of(text: usize, audio: usize) -> Coverage {
    let mut cov = Coverage::over_audio(300.0);
    cov.add(0, DocumentMatter::Body, 1000, text);
    for k in 0..audio {
        cov.hear(30.0 * k as f64 + 1.0);
    }
    cov
}

#[test]
fn verdict_fails_when_audio_matched_is_under_eighty_percent() {
    assert_eq!(
        run_of(700, 6).verdict(),
        Err("only 60% of the audio lined up".to_string())
    );
    assert_eq!(run_of(700, 8).verdict(), Ok(Fit::Abridged));
}

#[test]
fn verdict_fails_when_text_matched_is_under_half() {
    assert_eq!(
        run_of(410, 10).verdict(),
        Err("only 41% of the text lined up".to_string())
    );
    // A wrong pair falls short on both; the text is the reason given.
    assert_eq!(
        run_of(40, 1).verdict(),
        Err("only 4% of the text lined up".to_string())
    );
}

#[test]
fn verdict_fails_when_the_audio_stops_early() {
    let mut cov = body(&[(800, 776), (200, 0)]);
    cov.audio_seconds = 300.0;
    for k in 0..10 {
        cov.hear(30.0 * k as f64);
    }
    assert_eq!(
        cov.verdict(),
        Err("the audio ends at 80% of the text".to_string())
    );
}

#[test]
fn verdict_passes_an_abridged_run_at_sixty_percent() {
    assert_eq!(run_of(600, 10).verdict(), Ok(Fit::Abridged));
    assert_eq!(run_of(900, 10).verdict(), Ok(Fit::WordByWord));
}
