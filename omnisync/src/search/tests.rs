use super::*;

/// Columns: blank 0, tokens 1..=100, star 101.
const COLS: usize = 102;
const STAR: usize = 101;
const SKIPS: Option<Skips> = Some(Skips { cost: 50.0, max: 6 });

/// One frame per entry, the entry's column dominant (blank for 0, a column
/// outside every target for noise), the star column at a flat -3.
fn emissions(frames: &[usize]) -> Matrix {
    let floor = (1e-6f32).ln();
    let mut data = Vec::with_capacity(frames.len() * COLS);
    for &top in frames {
        let mut row = vec![floor; COLS];
        row[top] = (0.95f32).ln();
        row[STAR] = -3.0;
        data.extend(row);
    }
    Matrix { data, cols: COLS }
}

/// Frames speaking `tokens`, each for `hold` frames then one blank.
fn speak(tokens: &[usize], hold: usize) -> Vec<usize> {
    tokens
        .iter()
        .flat_map(|&t| std::iter::repeat_n(t, hold).chain([BLANK]))
        .collect()
}

/// `[star, s0…, star, s1…, star]` and the star indices.
fn targets(sentences: &[&[usize]]) -> (Vec<usize>, Vec<usize>) {
    let mut t = vec![STAR];
    let mut stars = vec![0];
    for s in sentences {
        t.extend_from_slice(s);
        stars.push(t.len());
        t.push(STAR);
    }
    (t, stars)
}

fn run(frames: &[usize], sentences: &[&[usize]], skips: Option<Skips>) -> (Path, Vec<usize>) {
    let em = emissions(frames);
    let (t, stars) = targets(sentences);
    (
        viterbi_free_end(&em, 0, em.frames(), &t, (&stars, &[]), skips),
        t,
    )
}

#[test]
fn search_stops_early_when_text_outlasts_audio() {
    let frames = speak(&[1, 2, 3], 3);
    let (path, _) = run(&frames, &[&[1, 2, 3], &[4, 5, 6]], SKIPS);
    let reached = path.reached.expect("the path reached the text");
    assert!(
        reached <= 4,
        "the path ran into the unspoken sentence: {reached}"
    );
    assert!(path.spans[1..4].iter().all(Option::is_some));
    assert!(path.spans[5..8].iter().all(Option::is_none));
}

#[test]
fn search_parks_unexplained_audio_in_star() {
    let mut frames = vec![90; 30]; // music: a column no target uses
    frames.extend(speak(&[1, 2, 3], 3));
    let (path, _) = run(&frames, &[&[1, 2, 3]], SKIPS);
    let star = path.spans[0].expect("the leading star holds the music");
    assert_eq!((star.start, star.end), (0, 30));
    assert_eq!(path.spans[1].map(|s| s.start), Some(30));
}

#[test]
fn search_skips_sentences_with_no_audio() {
    let a: &[usize] = &[1, 2, 3];
    let b: Vec<usize> = (20..30).collect();
    // C is long enough that leaving it unexplained costs more than a skip.
    let c: &[usize] = &[7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18];
    let mut frames = speak(a, 3);
    frames.extend([90; 10]);
    let c_start = frames.len();
    frames.extend(speak(c, 3));
    let (path, _) = run(&frames, &[a, &b, c], SKIPS);
    let c_at = 1 + a.len() + 1 + b.len() + 1;
    assert!(
        path.spans[5..5 + b.len()].iter().all(Option::is_none),
        "B was smeared"
    );
    assert_eq!(path.spans[c_at].map(|s| s.start), Some(c_start));
    // Without skip arcs the same text is forced across the audio.
    let (forced, _) = run(&frames, &[a, &b, c], None);
    assert!(forced.spans[5..5 + b.len()].iter().all(Option::is_some));
}

#[test]
fn search_backpointers_handle_skips_beyond_i8() {
    let a: &[usize] = &[1, 2, 3];
    let b: Vec<usize> = (0..80).map(|k| 30 + k % 11).collect();
    let c: &[usize] = &[7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18];
    let mut frames = vec![90; 2];
    frames.extend(speak(a, 3));
    frames.extend([BLANK; 4]);
    let c_start = frames.len();
    frames.extend(speak(c, 3));
    let (path, t) = run(&frames, &[a, &b, c], SKIPS);
    let c_at = t.len() - 1 - c.len();
    assert!(
        2 * (b.len() + 1) > i8::MAX as usize,
        "the jump must not fit an i8"
    );
    assert!(path.spans[5..5 + b.len()].iter().all(Option::is_none));
    assert_eq!(path.spans[c_at].map(|s| s.start), Some(c_start));
    assert_eq!(path.spans[1].map(|s| s.start), Some(2));
}

#[test]
fn search_reports_first_frame_of_each_words_first_token() {
    let mut frames = vec![BLANK; 5];
    frames.extend([4, 4, 4, BLANK, BLANK, 5, 5, BLANK, 6, 6, 6, 6, BLANK, BLANK]);
    let (path, _) = run(&frames, &[&[4, 5, 6]], SKIPS);
    let starts: Vec<Option<usize>> = path.spans[1..4]
        .iter()
        .map(|s| s.map(|s| s.start))
        .collect();
    assert_eq!(starts, [Some(5), Some(10), Some(13)]);
    let first = path.spans[1].expect("first token held");
    assert_eq!(first.end, 8);
    assert!((first.score - 0.95).abs() < 1e-4);
}

/// One frame per entry: the given `(column, probability)` cells, every other
/// column at the floor and the star at a flat -3.
fn cells(rows: &[Vec<(usize, f32)>]) -> Matrix {
    let floor = (1e-6f32).ln();
    let mut data = Vec::with_capacity(rows.len() * COLS);
    for cells in rows {
        let mut row = vec![floor; COLS];
        row[STAR] = -3.0;
        for &(col, p) in cells {
            row[col] = p.ln();
        }
        data.extend(row);
    }
    Matrix { data, cols: COLS }
}

/// A word of two pieces, 1 then 2 (*question* + *s*): 2 is said faintly
/// right after 1, then other speech, where blank outscores the star, runs
/// `chatter` frames before a clear 2. Returns the emissions and the clear
/// 2's frame.
fn faint_last_piece(chatter: usize) -> (Matrix, usize) {
    let mut rows = vec![vec![(BLANK, 0.95)]];
    rows.extend([vec![(1, 0.95)], vec![(1, 0.95)], vec![(1, 0.95)]]);
    rows.push(vec![(2, 0.4), (BLANK, 0.5)]);
    rows.push(vec![(BLANK, 0.95)]);
    for k in 0..chatter {
        rows.push(if k % 4 == 0 {
            vec![(50, 0.9), (BLANK, 0.1)]
        } else {
            vec![(BLANK, 0.95)]
        });
    }
    let clear = rows.len();
    rows.push(vec![(2, 0.95), (BLANK, 0.05)]);
    rows.extend([vec![(BLANK, 0.95)], vec![(BLANK, 0.95)]]);
    (cells(&rows), clear)
}

/// `[star, 1, 2, star]`, with 2 in 1's word or a word of its own.
fn two_pieces(em: &Matrix, one_word: bool) -> Path {
    let mid_word: &[usize] = if one_word { &[2] } else { &[] };
    viterbi_free_end(
        em,
        0,
        em.frames(),
        &[STAR, 1, 2, STAR],
        (&[0, 3], mid_word),
        SKIPS,
    )
}

#[test]
fn search_cannot_wait_in_blank_between_pieces_of_a_word_across_speech() {
    let (em, clear) = faint_last_piece(100);
    let start = |path: Path| path.spans[2].map(|s| s.start);
    assert_eq!(start(two_pieces(&em, true)), Some(4));
    // Between two words the wait is free, so the clear 2 wins.
    assert_eq!(start(two_pieces(&em, false)), Some(clear));
}

#[test]
fn search_aligns_a_short_blank_between_pieces_of_a_word() {
    let gap = MID_WORD_BLANK_MAX as usize;
    let mut frames = vec![BLANK, 1, 1, 1];
    frames.extend(vec![BLANK; gap]);
    frames.extend([2, 2, BLANK]);
    let path = two_pieces(&emissions(&frames), true);
    let at = |k: usize| path.spans[k].map(|s| (s.start, s.end));
    assert_eq!(at(1), Some((1, 4)));
    assert_eq!(at(2), Some((4 + gap, 6 + gap)));
}
