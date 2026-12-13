//! The free-text queries a book request asks Prowlarr, widest first, so a book whose release
//! leaves out a subtitle or writes the author another way is still found. Pure: the search
//! loop in the parent module asks them in order and stops at a best match.

use std::sync::LazyLock;

use regex::Regex;

/// The roman numerals II to X, in order, so each one's place plus two is its arabic value.
/// `I` is left out: it is mostly the pronoun, as in `I Am Legend`.
const ROMAN_NUMERALS: [&str; 9] = ["II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"];

/// Words after an author's name that are not part of it, besides any all-capital 2 to 5
/// letter ones such as `RN`, `BSN` or `MD`.
const CREDENTIALS: [&str; 6] = ["PhD", "Ph.D.", "Jr", "Jr.", "Sr", "Sr."];

/// What starts a subtitle. A hyphen counts only with a space either side, so `Spider-Man`
/// stays whole.
const SUBTITLE_MARKS: [&str; 5] = [":", ";", "–", "—", " - "];

/// A short or tail title under this many characters is too common to search for alone.
const MIN_PART_CHARS: usize = 4;

/// The title before its first subtitle mark, trimmed, when that part is at least four characters.
pub fn short_title(title: &str) -> Option<&str> {
    let (short, _) = split_subtitle(title)?;
    long_enough(short).then_some(short)
}

/// The parts either side of the earliest subtitle mark, each trimmed.
fn split_subtitle(title: &str) -> Option<(&str, &str)> {
    let (at, mark) = SUBTITLE_MARKS
        .iter()
        .filter_map(|mark| title.find(mark).map(|at| (at, mark)))
        .min_by_key(|(at, _)| *at)?;
    Some((title[..at].trim(), title[at + mark.len()..].trim()))
}

fn long_enough(part: &str) -> bool {
    part.chars().count() >= MIN_PART_CHARS
}

/// The title with `(…)` and `[…]` spans dropped and other punctuation turned into spaces.
fn without_punctuation(title: &str) -> String {
    static BRACKETED: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"\([^)]*\)|\[[^\]]*\]").expect("compile-time literal"));
    static PUNCTUATION: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"[^\p{L}\p{N}]+").expect("compile-time literal"));
    let unbracketed = BRACKETED.replace_all(title, " ");
    PUNCTUATION
        .replace_all(&unbracketed, " ")
        .trim()
        .to_string()
}

/// The title with its numerals written the other way: roman to arabic when it has a roman
/// numeral from II to X, else arabic 2 to 10 to roman. Whole words only.
fn swap_numerals(title: &str) -> String {
    static ROMAN: LazyLock<Regex> = LazyLock::new(|| {
        Regex::new(&format!(r"\b(?:{})\b", ROMAN_NUMERALS.join("|"))).expect("built from literals")
    });
    static ARABIC: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"\b(?:10|[2-9])\b").expect("compile-time literal"));
    let swapped = if ROMAN.is_match(title) {
        ROMAN.replace_all(title, |word: &regex::Captures| {
            let place = ROMAN_NUMERALS.iter().position(|roman| *roman == &word[0]);
            place.map_or_else(|| word[0].to_string(), |place| (place + 2).to_string())
        })
    } else {
        ARABIC.replace_all(title, |word: &regex::Captures| {
            let roman = word[0]
                .parse::<usize>()
                .ok()
                .and_then(|value| ROMAN_NUMERALS.get(value.checked_sub(2)?));
            roman.map_or_else(|| word[0].to_string(), |roman| roman.to_string())
        })
    };
    swapped.into_owned()
}

/// The last word of the author's name once a trailing `, …` and any credentials are dropped.
fn last_name_of(author: &str) -> Option<&str> {
    let name = author.split(',').next().unwrap_or_default();
    name.split_whitespace()
        .rev()
        .find(|word| !is_credential(word))
}

fn is_credential(word: &str) -> bool {
    let initials = (2..=5).contains(&word.chars().count()) && word.chars().all(char::is_uppercase);
    initials || CREDENTIALS.contains(&word)
}

/// The free-text queries a request's search asks Prowlarr, in order, without repeats.
pub fn search_queries(title: &str, author: &str) -> Vec<String> {
    let title = title.trim();
    let short = short_title(title);
    let tail = split_subtitle(title)
        .map(|(_, tail)| tail)
        .filter(|tail| long_enough(tail));
    let last_name = last_name_of(author);
    let candidates = [
        Some(title.to_string()),
        short.map(str::to_string),
        tail.map(str::to_string),
        Some(without_punctuation(title)),
        Some(swap_numerals(title)),
        last_name.map(|name| format!("{} {name}", short.unwrap_or(title))),
    ];
    let mut queries: Vec<String> = Vec::new();
    for query in candidates.into_iter().flatten() {
        let query = query.trim();
        let seen = |q: &String| q.to_lowercase() == query.to_lowercase();
        if !query.is_empty() && !queries.iter().any(seen) {
            queries.push(query.to_string());
        }
    }
    queries
}

#[cfg(test)]
mod tests;
