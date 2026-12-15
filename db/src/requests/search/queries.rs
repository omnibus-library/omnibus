//! The free-text queries a book request asks Prowlarr, widest first, so a book whose release
//! leaves out a subtitle or writes the author another way is still found. Pure: the search
//! loop in the parent module asks them in order and stops at a best match.

use std::sync::LazyLock;

use regex::Regex;

/// The roman numerals II to X, in order, so each one's place plus two is its arabic value.
/// `I` is left out: it is mostly the pronoun, as in `I Am Legend`.
const ROMAN_NUMERALS: [&str; 9] = ["II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"];

/// Words after an author's name that are not part of it, in their usual case and without dots,
/// so `M.D.` and `Ph.D` count but a surname such as `Do` or `Ma` does not.
const CREDENTIALS: [&str; 32] = [
    "RN", "BSN", "MSN", "LPN", "NP", "CNM", "IBCLC", "MD", "DO", "PhD", "PsyD", "EdD", "MPH", "MS",
    "MA", "MBA", "JD", "DDS", "DVM", "FAAP", "LCSW", "DNP", "RD", "RDN", "CPNP", "MSW", "LMFT",
    "Jr", "Sr", "II", "III", "IV",
];

/// What joins the two sides of a range, compound or number, so a numeral beside one is no
/// series number: `Months-4`, `Ages 3–5`, `4.0`, `24/7`.
const JOINERS: [char; 5] = ['-', '–', '—', '.', '/'];

/// A short or tail title under this many characters is too common to search for alone.
const MIN_PART_CHARS: usize = 4;

/// The title before its first subtitle mark, trimmed, when that part is at least four characters.
pub fn short_title(title: &str) -> Option<&str> {
    let (short, _) = split_subtitle(title)?;
    long_enough(short).then_some(short)
}

/// The parts either side of the earliest subtitle mark, each trimmed. A mark is `:`, `;`, `—`,
/// an en dash with a space beside it, or a hyphen with a space either side, so `Spider-Man`
/// and `Ages 3–5` stay whole.
fn split_subtitle(title: &str) -> Option<(&str, &str)> {
    static MARK: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"[:;—]|\s–|–\s| - ").expect("compile-time literal"));
    let mark = MARK.find(title)?;
    Some((title[..mark.start()].trim(), title[mark.end()..].trim()))
}

fn long_enough(part: &str) -> bool {
    part.chars().count() >= MIN_PART_CHARS
}

/// The title with `(…)` and `[…]` spans dropped and other punctuation turned into spaces.
fn without_punctuation(title: &str) -> String {
    static BRACKETED: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"\([^)]*\)|\[[^\]]*\]").expect("compile-time literal"));
    static PUNCTUATION: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"[^\p{L}\p{M}\p{N}]+").expect("compile-time literal"));
    let unbracketed = BRACKETED.replace_all(title, " ");
    PUNCTUATION
        .replace_all(&unbracketed, " ")
        .trim()
        .to_string()
}

/// The title with its numerals written the other way: roman to arabic when it has a roman
/// numeral from II to X, else arabic 2 to 10 to roman. Whole words only, and never one
/// joined to its neighbour by a dash, as in `Months-4`.
fn swap_numerals(title: &str) -> String {
    static ROMAN: LazyLock<Regex> = LazyLock::new(|| {
        Regex::new(&format!(r"\b(?:{})\b", ROMAN_NUMERALS.join("|"))).expect("built from literals")
    });
    static ARABIC: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"\b(?:10|[2-9])\b").expect("compile-time literal"));
    let romans = standalone(&ROMAN, title);
    let to_arabic = !romans.is_empty();
    let numerals = if to_arabic {
        romans
    } else {
        standalone(&ARABIC, title)
    };
    let mut swapped = String::with_capacity(title.len());
    let mut from = 0;
    for numeral in numerals {
        swapped.push_str(&title[from..numeral.start()]);
        let other = other_numeral(numeral.as_str(), to_arabic);
        swapped.push_str(other.as_deref().unwrap_or(numeral.as_str()));
        from = numeral.end();
    }
    swapped.push_str(&title[from..]);
    swapped
}

/// What `pattern` finds in `title`, less any match with a dash against it.
fn standalone<'t>(pattern: &Regex, title: &'t str) -> Vec<regex::Match<'t>> {
    pattern
        .find_iter(title)
        .filter(|m| {
            !title[..m.start()].ends_with(JOINERS) && !title[m.end()..].starts_with(JOINERS)
        })
        .collect()
}

/// `numeral` in the other system: `II` to `2` when `to_arabic`, else `2` to `II`.
fn other_numeral(numeral: &str, to_arabic: bool) -> Option<String> {
    if to_arabic {
        let place = ROMAN_NUMERALS.iter().position(|roman| *roman == numeral)?;
        return Some((place + 2).to_string());
    }
    let value: usize = numeral.parse().ok()?;
    let roman = ROMAN_NUMERALS.get(value.checked_sub(2)?)?;
    Some(roman.to_string())
}

/// The last word of the author's name once a trailing `, …` and any credentials are dropped.
fn last_name_of(author: &str) -> Option<&str> {
    let name = author.split(',').next().unwrap_or_default();
    name.split_whitespace()
        .rev()
        .find(|word| !is_credential(word))
}

fn is_credential(word: &str) -> bool {
    CREDENTIALS.contains(&word.replace('.', "").as_str())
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
