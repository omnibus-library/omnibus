//! Narrated text → sentences of words, each word carrying its offset in the
//! original text and the lower-case words a narrator speaks for it. The
//! search commits and skips whole sentences; what it times is the word.
//! Offsets are Unicode scalar values (chars), the unit the manifest's
//! visible-character ruler counts in.

mod normalize;
mod numbers;
mod split;

#[cfg(test)]
mod tests;

pub use normalize::{spoken_words, words};
pub use numbers::{cardinal, ordinal, year};
pub use split::{split, MAX_WORDS};

/// One word of the original text.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Word {
    /// Chars from the start of its sentence.
    pub offset: usize,
    /// What a narrator says for it, lower-case `a-z` and `'`: `1886` gives
    /// `eighteen eighty six`, `Mr` gives `mister`. Never empty.
    pub spoken: Vec<String>,
}

/// One sentence: a char range of its document and its words.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Sentence {
    pub start: usize,
    pub end: usize,
    pub words: Vec<Word>,
}

/// The sentences of `text[range]`, trimmed, in order, each with at least one word.
pub fn sentences(text: &[char], range: std::ops::Range<usize>) -> Vec<Sentence> {
    split(text, range.start, range.end)
        .into_iter()
        .filter_map(|(start, end)| {
            let words = words(&text[start..end]);
            (!words.is_empty()).then_some(Sentence { start, end, words })
        })
        .collect()
}
