//! Rule-based sentence splitting, ported from the prototype's `segments`:
//! a sentence ends at `.`, `!` or `?` (plus closing quotes and brackets)
//! followed by space and a capital or digit, unless the `.` closes an
//! abbreviation (as written, or all caps in a heading) or an initial. Anything over 40 words is then cut at the
//! clause mark nearest its middle. Hand-rolled because an off-the-shelf
//! splitter read curly-quoted dialogue as one 898-word sentence.

use super::normalize::word_runs;

/// The most words a sentence may hold. Keeps word offsets small and the
/// search's skip arcs cheap.
pub const MAX_WORDS: usize = 40;

const CLOSERS: &[char] = &['"', '”', '’', ')', ']'];
const OPENERS: &[char] = &['"', '“', '‘', '(', '['];
const ABBREVIATIONS: &[&str] = &[
    "Mr", "Mrs", "Ms", "Dr", "St", "Jr", "Sr", "Mt", "No", "vs", "etc", "i.e", "e.g",
];

/// Sentence spans of `text[a..b]`, trimmed of surrounding whitespace, in order.
pub fn split(text: &[char], a: usize, b: usize) -> Vec<(usize, usize)> {
    let mut spans = Vec::new();
    let mut start = a;
    let mut i = a;
    while i < b {
        if !is_end(text[i]) {
            i += 1;
            continue;
        }
        let mut e = i;
        while e < b && is_end(text[e]) {
            e += 1;
        }
        while e < b && CLOSERS.contains(&text[e]) {
            e += 1;
        }
        if starts_sentence(text, e, b) && !closes_abbreviation(text, start, i) {
            spans.push((start, e));
            start = e;
        }
        i = e;
    }
    spans.push((start, b));
    let mut out = Vec::new();
    for (s, e) in spans {
        cap(text, s, e, &mut out);
    }
    out.into_iter()
        .filter_map(|(s, e)| trim(text, s, e))
        .collect()
}

fn is_end(c: char) -> bool {
    matches!(c, '.' | '!' | '?')
}

/// Whitespace, an optional opening quote, then an ASCII capital or digit.
fn starts_sentence(text: &[char], mut i: usize, b: usize) -> bool {
    let ws = i;
    while i < b && text[i].is_whitespace() {
        i += 1;
    }
    if i == ws || i >= b {
        return false;
    }
    if OPENERS.contains(&text[i]) {
        i += 1;
    }
    i < b && (text[i].is_ascii_uppercase() || text[i].is_ascii_digit())
}

fn is_word_char(c: char) -> bool {
    c.is_alphanumeric() || c == '_'
}

/// Whether the `.` at `dot` ends an abbreviation or a capital initial that
/// starts on a word boundary within `text[start..=dot]`.
fn closes_abbreviation(text: &[char], start: usize, dot: usize) -> bool {
    if text[dot] != '.' {
        return false;
    }
    let boundary = |at: usize| at == start || !is_word_char(text[at - 1]);
    let initial = dot > start && text[dot - 1].is_ascii_uppercase() && boundary(dot - 1);
    initial
        || ABBREVIATIONS.iter().any(|abbr| {
            let n = abbr.chars().count();
            dot >= start + n
                && (text[dot - n..dot].iter().copied().eq(abbr.chars())
                    || text[dot - n..dot]
                        .iter()
                        .copied()
                        .eq(abbr.to_uppercase().chars()))
                && boundary(dot - n)
        })
}

/// Cut `text[a..b]` at clause marks until no piece holds over [`MAX_WORDS`] words.
fn cap(text: &[char], a: usize, b: usize, out: &mut Vec<(usize, usize)>) {
    if word_runs(&text[a..b]).len() <= MAX_WORDS {
        out.push((a, b));
        return;
    }
    let mid = (a + b) / 2;
    let mut cuts: Vec<usize> = (a..b)
        .filter(|&i| match text[i] {
            ';' | ':' | '—' | '–' => true,
            ',' => i + 1 < b && text[i + 1].is_whitespace(),
            _ => false,
        })
        .map(|i| i + 1)
        .filter(|&c| a < c && c < b)
        .collect();
    if cuts.is_empty() {
        cuts.push(fallback_cut(text, a, b, mid));
    }
    let Some(&c) = cuts.iter().min_by_key(|&&c| c.abs_diff(mid)) else {
        out.push((a, b));
        return;
    };
    cap(text, a, c, out);
    cap(text, c, b, out);
}

/// No clause mark: the last space before the middle, else the word start
/// nearest it, so a cut never lands inside a word.
fn fallback_cut(text: &[char], a: usize, b: usize, mid: usize) -> usize {
    if let Some(p) = (a..mid).rev().find(|&i| text[i] == ' ') {
        if p + 1 > a {
            return p + 1;
        }
    }
    word_runs(&text[a..b])
        .into_iter()
        .map(|(s, _)| a + s)
        .filter(|&s| s > a)
        .min_by_key(|&s| s.abs_diff(mid))
        .unwrap_or(mid)
}

fn trim(text: &[char], mut a: usize, mut b: usize) -> Option<(usize, usize)> {
    while a < b && text[a].is_whitespace() {
        a += 1;
    }
    while b > a && text[b - 1].is_whitespace() {
        b -= 1;
    }
    (a < b).then_some((a, b))
}
