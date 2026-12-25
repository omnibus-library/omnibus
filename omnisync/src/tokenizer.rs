//! The model's own word pieces: a unigram Viterbi over the piece scores in
//! the bundle's `tokens.tsv`, the segmentation SentencePiece gives and the
//! model was trained on. Each word is cut on its own, prefixed with `▁`
//! (the word-boundary marker), since no piece spans two words. A character
//! no piece covers is dropped rather than mapped to `<unk>`: the search can
//! only line up tokens the model can emit.

use std::collections::HashMap;
use std::path::Path;

use crate::OmnisyncError;

/// A piece's type, as `tokens.tsv` names it in its third column.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PieceKind {
    Normal,
    Unknown,
    Control,
    UserDefined,
    Unused,
    Byte,
}

impl PieceKind {
    /// The kind a `tokens.tsv` column names.
    pub fn parse(s: &str) -> Option<Self> {
        Some(match s {
            "normal" => PieceKind::Normal,
            "unknown" => PieceKind::Unknown,
            "control" => PieceKind::Control,
            "user" => PieceKind::UserDefined,
            "unused" => PieceKind::Unused,
            "byte" => PieceKind::Byte,
            _ => return None,
        })
    }
}

/// One vocabulary entry; its index in the list is its token id.
#[derive(Debug, Clone, PartialEq)]
pub struct Piece {
    pub piece: String,
    pub score: f32,
    pub kind: PieceKind,
}

/// SentencePiece's word-boundary marker.
pub const WORD_BOUNDARY: char = '\u{2581}';

/// What a dropped character costs, far below any real piece's score.
const DROP_COST: f32 = -1.0e4;

/// The vocabulary and its scores.
#[derive(Debug, Clone)]
pub struct Tokenizer {
    pieces: Vec<Piece>,
    lookup: HashMap<String, u32>,
    max_chars: usize,
}

impl Tokenizer {
    /// Read `tokens.tsv`.
    pub fn load(path: &Path) -> Result<Self, OmnisyncError> {
        let text = std::fs::read_to_string(path)
            .map_err(|e| OmnisyncError::ModelMissing(format!("tokens.tsv: {e}")))?;
        Self::parse_tsv(&text)
    }

    /// Parse `tokens.tsv` rows: `piece<TAB>score<TAB>kind`, one per token id.
    pub fn parse_tsv(text: &str) -> Result<Self, OmnisyncError> {
        let bad = |n: usize| OmnisyncError::ModelMissing(format!("tokens.tsv line {}", n + 1));
        let pieces = text
            .lines()
            .enumerate()
            .map(|(n, line)| {
                let mut cols = line.split('\t');
                let piece = cols
                    .next()
                    .filter(|p| !p.is_empty())
                    .ok_or_else(|| bad(n))?;
                let score = cols
                    .next()
                    .and_then(|s| s.parse().ok())
                    .ok_or_else(|| bad(n))?;
                let kind = match cols.next() {
                    Some(k) => PieceKind::parse(k).ok_or_else(|| bad(n))?,
                    None => PieceKind::Normal,
                };
                Ok(Piece {
                    piece: piece.to_string(),
                    score,
                    kind,
                })
            })
            .collect::<Result<Vec<_>, _>>()?;
        Ok(Self::new(pieces))
    }

    /// A tokenizer over `pieces`, whose order gives the token ids.
    pub fn new(pieces: Vec<Piece>) -> Self {
        let mut lookup = HashMap::new();
        let mut max_chars = 1;
        for (id, p) in pieces.iter().enumerate() {
            if matches!(p.kind, PieceKind::Normal | PieceKind::UserDefined) {
                lookup.entry(p.piece.clone()).or_insert(id as u32);
                max_chars = max_chars.max(p.piece.chars().count());
            }
        }
        Tokenizer {
            pieces,
            lookup,
            max_chars,
        }
    }

    /// How many pieces the vocabulary holds.
    pub fn len(&self) -> usize {
        self.pieces.len()
    }

    /// Whether the vocabulary is empty.
    pub fn is_empty(&self) -> bool {
        self.pieces.is_empty()
    }

    /// The text of token `id`.
    pub fn piece(&self, id: u32) -> &str {
        self.pieces
            .get(id as usize)
            .map_or("", |p| p.piece.as_str())
    }

    /// The token ids of one spoken word, best-scoring segmentation first to last.
    pub fn encode_word(&self, word: &str) -> Vec<u32> {
        let chars: Vec<char> = std::iter::once(WORD_BOUNDARY).chain(word.chars()).collect();
        let n = chars.len();
        let mut best = vec![f32::NEG_INFINITY; n + 1];
        let mut back: Vec<(usize, Option<u32>)> = vec![(0, None); n + 1];
        best[0] = 0.0;
        let mut key = String::new();
        for end in 1..=n {
            for len in 1..=self.max_chars.min(end) {
                let start = end - len;
                if best[start] == f32::NEG_INFINITY {
                    continue;
                }
                key.clear();
                key.extend(&chars[start..end]);
                if let Some(&id) = self.lookup.get(&key) {
                    let score = best[start] + self.pieces[id as usize].score;
                    if score > best[end] {
                        best[end] = score;
                        back[end] = (start, Some(id));
                    }
                }
            }
            let dropped = best[end - 1] + DROP_COST;
            if dropped > best[end] {
                best[end] = dropped;
                back[end] = (end - 1, None);
            }
        }
        let mut out = Vec::new();
        let mut at = n;
        while at > 0 {
            let (prev, id) = back[at];
            out.extend(id);
            at = prev;
        }
        out.reverse();
        out
    }
}

#[cfg(test)]
mod tests;
