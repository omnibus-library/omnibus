use omnibus_shared::omnisync::protocol::{
    AlignWord, DocumentMatter, ManifestAudio, ManifestAudioPart, ManifestDocument, MANIFEST_VERSION,
};

use super::*;

fn ours(words: &[(&str, Option<f64>)]) -> Vec<OurWord> {
    words
        .iter()
        .enumerate()
        .map(|(i, (w, t))| OurWord {
            word: w.to_string(),
            start: *t,
            sentence_start: i == 0,
        })
        .collect()
}

fn reference(words: &[(&str, f64)]) -> Vec<RefWord> {
    words
        .iter()
        .map(|(w, t)| RefWord {
            word: w.to_string(),
            start: *t,
        })
        .collect()
}

#[test]
fn eval_ignores_matches_shorter_than_three_words() {
    // "the cat" matches for only two words before the reference diverges;
    // "sat on the mat" is a run of four.
    let o = ours(&[
        ("the", Some(0.0)),
        ("cat", Some(0.5)),
        ("dog", Some(1.0)),
        ("sat", Some(2.0)),
        ("on", Some(2.5)),
        ("the", Some(3.0)),
        ("mat", Some(3.5)),
    ]);
    let r = reference(&[
        ("the", 9.0),
        ("cat", 9.5),
        ("bird", 1.0),
        ("fox", 1.5),
        ("sat", 2.1),
        ("on", 2.6),
        ("the", 3.1),
        ("mat", 3.6),
    ]);
    let m = match_files(&[o], &[r]);
    assert_eq!(m.words.len(), 4, "only the four-word run counts");
    assert!(m.words.iter().all(|e| (e.1 + 0.1).abs() < 1e-9));
    assert!(
        m.sentence_starts.is_empty(),
        "the sentence's first word sat in the short run"
    );
}

#[test]
fn eval_reports_zero_slope_for_constant_offset() {
    let words: Vec<String> = (0..600).map(|i| format!("w{}", i % 97)).collect();
    let o: Vec<OurWord> = words
        .iter()
        .enumerate()
        .map(|(i, w)| OurWord {
            word: w.clone(),
            start: Some(i as f64 * 0.4 + 0.25),
            sentence_start: i % 10 == 0,
        })
        .collect();
    let r: Vec<RefWord> = words
        .iter()
        .enumerate()
        .map(|(i, w)| RefWord {
            word: w.clone(),
            start: i as f64 * 0.4,
        })
        .collect();
    let s = stats(&match_files(&[o], &[r]).words);
    assert_eq!(s.n, 600);
    assert!((s.median - 0.25).abs() < 1e-9);
    assert!(
        s.drift_ms_per_min.abs() < 1e-6,
        "slope {}",
        s.drift_ms_per_min
    );
    assert_eq!(s.within_half_s, 1.0);
}

#[test]
fn eval_check_fails_past_the_floors() {
    let good = Stats {
        n: 100,
        median: 0.1,
        within_half_s: 0.99,
        within_1s: 0.99,
        ..Stats::default()
    };
    let report = EvalReport {
        words: good,
        sentence_starts: good,
        coverage: 1.0,
        ..EvalReport::default()
    };
    assert_eq!(check(&report), Ok(()));
    let slow = EvalReport {
        words: Stats {
            median: 0.3,
            ..good
        },
        ..report.clone()
    };
    assert_eq!(check(&slow).map_err(|f| f.len()), Err(1));
}

/// `n` one-word sentences.
fn text(n: usize) -> String {
    vec!["Word."; n].join(" ")
}

/// A segment of `spine_index` with `words` words, `matched` of them timed.
fn segment(spine_index: i64, words: usize, matched: usize) -> AlignSegment {
    AlignSegment {
        spine_index,
        char_start: 0,
        char_end: 0,
        audio_start: 0.0,
        audio_end: 1.0,
        confidence: 0.9,
        words: (0..words)
            .map(|k| AlignWord {
                offset: 0,
                start: (k < matched).then_some(k as f64),
            })
            .collect(),
    }
}

#[test]
fn eval_coverage_leaves_out_an_unnarrated_tail_like_align() {
    let doc = |spine_index, n| ManifestDocument {
        spine_index,
        matter: DocumentMatter::Body,
        text: text(n),
    };
    let manifest = AlignManifest {
        version: MANIFEST_VERSION,
        documents: vec![doc(1, 90), doc(2, 10)],
        audio: vec![ManifestAudio {
            book_file_id: 1,
            start_seconds: 0.0,
            duration_seconds: 60.0,
            parts: vec![ManifestAudioPart {
                path: "/audio/1.mp3".into(),
                duration_seconds: 60.0,
            }],
        }],
        chapters: Vec::new(),
    };
    // 87 of 100 words; the unnarrated last tenth leaves 87 of 90.
    let segments = [segment(1, 87, 87), segment(1, 3, 0)];
    let cov = coverage(&manifest, &segments).expect("coverage");
    assert_eq!(cov.share(), 87.0 / 90.0);
}

#[test]
fn eval_scores_the_first_sentence_after_each_cut() {
    let matched = Matched {
        words: vec![
            (0, 0.1, 10.0),
            (0, 0.9, 11.0),
            (0, 2.0, 40.0),
            (1, 0.1, 5.0),
        ],
        sentence_starts: vec![(0, 0.1, 10.0)],
    };
    let marks = [
        Mark {
            audio_idx: 0,
            start: 10.0,
            end: 12.0,
        },
        Mark {
            audio_idx: 1,
            start: 30.0,
            end: 35.0,
        },
    ];
    let a = after_cuts(&matched, &marks);
    assert_eq!((a.cuts, a.scored, a.words.n), (2, 1, 2));
    assert_eq!(a.sentence_starts.n, 1);
    assert_eq!(a.words.within_half_s, 0.5);
    let report = EvalReport {
        words: a.words,
        sentence_starts: a.sentence_starts,
        after_cuts: Some(a),
        ..EvalReport::default()
    };
    assert!(check(&report).is_err_and(|f| f.iter().any(|f| f.contains("1 of 2 cuts"))));
}
