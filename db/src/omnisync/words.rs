//! The packed `words` BLOB of an `omnisync_segments` row: a version byte,
//! then per word a little-endian `u16` character offset from the segment's
//! `char_start` and a `u16` start in 10 ms steps from its `audio_start`,
//! `0xFFFF` marking a word the map didn't match. The 40-word sentence cap
//! and the 10 ms step keep both fields well inside `u16`.

use super::OmnisyncError;

/// The layout [`pack_words`] writes.
pub const WORDS_VERSION: u8 = 1;
/// A start of `0xFFFF` marks an unmatched word.
const UNMATCHED: u16 = 0xFFFF;
/// Seconds per start step.
const STEP_SECONDS: f64 = 0.01;

/// One word of a matched sentence.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct WordTiming {
    /// Visible characters from the segment's `char_start`.
    pub offset: u16,
    /// Start in 10 ms steps from the segment's `audio_start`; `None` when unmatched.
    pub start_steps: Option<u16>,
}

impl WordTiming {
    /// A word at `offset` starting `seconds` after the segment, rounded to the step.
    pub fn new(offset: u16, seconds: Option<f64>) -> Self {
        let start_steps = seconds.map(|s| {
            // Clamped below the marker so a long sentence can't read as unmatched.
            (s.max(0.0) / STEP_SECONDS)
                .round()
                .min(f64::from(UNMATCHED - 1)) as u16
        });
        Self {
            offset,
            start_steps,
        }
    }

    /// The start in seconds from the segment's `audio_start`.
    pub fn start_seconds(&self) -> Option<f64> {
        self.start_steps.map(|s| f64::from(s) * STEP_SECONDS)
    }
}

/// Pack a sentence's words into the stored BLOB.
pub fn pack_words(words: &[WordTiming]) -> Vec<u8> {
    let mut out = Vec::with_capacity(1 + 4 * words.len());
    out.push(WORDS_VERSION);
    for w in words {
        out.extend_from_slice(&w.offset.to_le_bytes());
        out.extend_from_slice(&w.start_steps.unwrap_or(UNMATCHED).to_le_bytes());
    }
    out
}

/// Unpack a stored BLOB, refusing a version this build didn't write.
pub fn unpack_words(blob: &[u8]) -> Result<Vec<WordTiming>, OmnisyncError> {
    let Some((&version, body)) = blob.split_first() else {
        return Err(OmnisyncError::Words("empty word timings".into()));
    };
    if version != WORDS_VERSION {
        return Err(OmnisyncError::Words(format!(
            "unknown word timing version {version}"
        )));
    }
    if body.len() % 4 != 0 {
        return Err(OmnisyncError::Words("truncated word timings".into()));
    }
    let (chunks, _) = body.as_chunks::<4>();
    Ok(chunks
        .iter()
        .map(|c| {
            let start = u16::from_le_bytes([c[2], c[3]]);
            WordTiming {
                offset: u16::from_le_bytes([c[0], c[1]]),
                start_steps: (start != UNMATCHED).then_some(start),
            }
        })
        .collect())
}
