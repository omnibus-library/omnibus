//! Speech normalization: what a narrator says for each word of the text,
//! mapped back to where the word starts. Lower-cased, accents folded,
//! numbers spelled out (years the way they are read), `mr` → `mister`,
//! punctuation dropped; the same rules as the prototype's `norm_words`.
//! A word is a run of letters, digits and inner apostrophes, so `well-known`
//! is two words and `1,886` is one.

use unicode_normalization::UnicodeNormalization;

use super::numbers::{cardinal, digits, ordinal, year};
use super::Word;

const ABBREVIATIONS: &[(&str, &str)] = &[
    ("mr", "mister"),
    ("mrs", "missus"),
    ("dr", "doctor"),
    ("st", "saint"),
];

/// The words of `text`, each with its char offset and spoken form.
pub fn words(text: &[char]) -> Vec<Word> {
    word_runs(text)
        .into_iter()
        .filter_map(|(s, e)| {
            let folded = fold_run(&text[s..e]);
            let lead = folded.chars().take_while(|&c| c == '\'').count();
            let spoken = expand(folded.trim_matches('\''));
            (!spoken.is_empty()).then(|| Word {
                offset: s + leading_source_chars(&text[s..e], lead),
                spoken,
            })
        })
        .collect()
}

/// The spoken words of free text, for reference transcripts.
pub fn spoken_words(text: &str) -> Vec<String> {
    let chars: Vec<char> = text.chars().collect();
    words(&chars).into_iter().flat_map(|w| w.spoken).collect()
}

/// Char ranges of the word runs in `text`.
pub(super) fn word_runs(text: &[char]) -> Vec<(usize, usize)> {
    let mut out = Vec::new();
    let mut start: Option<usize> = None;
    for i in 0..text.len() {
        let inside = is_run_char(text[i]) || is_number_mark(text, i);
        match (inside, start) {
            (true, None) => start = Some(i),
            (false, Some(s)) => {
                out.push((s, i));
                start = None;
            }
            _ => {}
        }
    }
    if let Some(s) = start {
        out.push((s, text.len()));
    }
    out
}

fn is_apostrophe(c: char) -> bool {
    matches!(c, '\'' | '’' | '‘' | 'ʼ' | '′')
}

fn is_run_char(c: char) -> bool {
    is_apostrophe(c) || !fold(c).is_empty()
}

/// A `,` or `.` inside a number: `1,886` or `3.5`.
fn is_number_mark(text: &[char], i: usize) -> bool {
    let digit_at = |j: usize| text.get(j).is_some_and(char::is_ascii_digit);
    match text[i] {
        '.' => i > 0 && digit_at(i - 1) && digit_at(i + 1),
        ',' => i > 0 && digit_at(i - 1) && (1..=3).all(|k| digit_at(i + k)) && !digit_at(i + 4),
        _ => false,
    }
}

/// The ASCII letters and digits `c` is spelled with: `é` → `e`, `æ` → `ae`.
fn fold(c: char) -> String {
    if c.is_ascii_alphanumeric() {
        return c.to_ascii_lowercase().to_string();
    }
    if c.is_ascii() || !c.is_alphanumeric() {
        return String::new();
    }
    let special = match c.to_lowercase().next().unwrap_or(c) {
        'æ' => "ae",
        'œ' => "oe",
        'ß' => "ss",
        'ø' => "o",
        'ł' => "l",
        'đ' | 'ð' => "d",
        'þ' => "th",
        _ => "",
    };
    if !special.is_empty() {
        return special.to_string();
    }
    c.to_lowercase()
        .nfd()
        .filter(char::is_ascii_alphanumeric)
        .collect()
}

fn fold_run(run: &[char]) -> String {
    run.iter()
        .map(|&c| match c {
            c if is_apostrophe(c) => "'".to_string(),
            ',' | '.' => c.to_string(),
            c => fold(c),
        })
        .collect()
}

/// How many source chars the first `folded` apostrophes of a run span.
fn leading_source_chars(run: &[char], folded: usize) -> usize {
    run.iter()
        .take_while(|&&c| is_apostrophe(c))
        .count()
        .min(folded)
}

/// The spoken words of one folded, lower-case run.
fn expand(run: &str) -> Vec<String> {
    let chars: Vec<char> = run.chars().collect();
    let mut out = Vec::new();
    let mut i = 0;
    while i < chars.len() {
        if chars[i].is_ascii_digit() {
            let s = i;
            while i < chars.len() && (chars[i].is_ascii_digit() || matches!(chars[i], ',' | '.')) {
                i += 1;
            }
            let number: String = chars[s..i].iter().collect();
            let suffix: String = chars[i..].iter().take(2).collect();
            let is_ordinal = matches!(suffix.as_str(), "st" | "nd" | "rd" | "th")
                && !chars.get(i + 2).is_some_and(char::is_ascii_alphanumeric);
            if is_ordinal {
                i += 2;
            }
            out.extend(speak_number(&number, is_ordinal));
        } else {
            let s = i;
            while i < chars.len() && !chars[i].is_ascii_digit() {
                i += 1;
            }
            let word: String = chars[s..i].iter().collect();
            let word = word.trim_matches('\'');
            if !word.is_empty() {
                let mapped = ABBREVIATIONS
                    .iter()
                    .find(|(a, _)| *a == word)
                    .map_or(word, |(_, m)| m);
                out.push(mapped.to_string());
            }
        }
    }
    out
}

fn speak_number(number: &str, is_ordinal: bool) -> Vec<String> {
    if let Some((whole, frac)) = number.split_once('.') {
        let mut out = speak_number(whole, false);
        out.push("point".into());
        out.extend(digits(&frac.replace(['.', ','], "")));
        return out;
    }
    let plain = number.replace(',', "");
    let parsed = if plain.len() <= 15 {
        plain.parse::<u64>().ok()
    } else {
        None
    };
    match parsed {
        Some(n) if is_ordinal => ordinal(n),
        Some(n) if plain.len() == 4 && !number.contains(',') && (1100..2000).contains(&n) => {
            year(n)
        }
        Some(n) => cardinal(n),
        None => digits(&plain),
    }
}
