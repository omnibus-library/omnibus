//! The worker ↔ aligner protocol: the manifest the worker writes for one
//! map (narrated text on the server's visible-character ruler, the map's
//! audio files on its timeline, and chapter pairs), and the JSON lines
//! `omnisync align` prints back. Not part of the REST contract.

use serde::{Deserialize, Serialize};

/// The manifest version this build writes and reads. The aligner refuses any other.
pub const MANIFEST_VERSION: u32 = 1;

/// Everything `omnisync align` needs for one map.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct AlignManifest {
    pub version: u32,
    /// Narrated spine documents in reading order.
    pub documents: Vec<ManifestDocument>,
    /// The map's audio files, in timeline order.
    pub audio: Vec<ManifestAudio>,
    /// Chapter boundaries paired across the formats, in order. Pair `i` covers the text and
    /// audio from boundary `i` to boundary `i + 1` (or the end). Empty means the whole book
    /// aligns as one stream.
    #[serde(default)]
    pub chapters: Vec<ManifestChapter>,
}

/// Whether a document counts toward coverage.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum DocumentMatter {
    Body,
    /// Front or back matter the EPUB marks as such: aligned, but left out of coverage.
    Extra,
}

/// One spine document's visible text, whose character offsets are the ruler every
/// segment is reported on.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ManifestDocument {
    pub spine_index: i64,
    pub matter: DocumentMatter,
    pub text: String,
}

/// One audio file of the map.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ManifestAudio {
    pub book_file_id: i64,
    /// Where the file starts on the map's timeline, in seconds.
    pub start_seconds: f64,
    pub duration_seconds: f64,
    /// The file's parts on disk, played in order.
    pub parts: Vec<ManifestAudioPart>,
}

/// One on-disk part of an audio file.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ManifestAudioPart {
    pub path: String,
    pub duration_seconds: f64,
}

/// A chapter boundary present in both formats.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct ManifestChapter {
    pub spine_index: i64,
    pub char_offset: u64,
    /// Seconds on the map's timeline.
    pub audio_seconds: f64,
}

/// One line `omnisync align` prints on stdout.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum AlignEvent {
    Progress {
        /// Seconds of the timeline processed so far.
        done_seconds: f64,
        total_seconds: f64,
    },
    Segment(AlignSegment),
    /// The last line of a finished run.
    Summary {
        /// Text matched: matched narrated words over all narrated words, leaving out a
        /// short unnarrated tail, from 0 to 1.
        coverage: f64,
        audio_seconds: f64,
        elapsed_seconds: f64,
        /// Audio matched: the share of the timeline, in 30-second stretches, holding a
        /// matched word's start, from 0 to 1.
        #[serde(default)]
        audio_matched: f64,
        /// The share of the narrated words in the trailing run of documents with almost
        /// none of their words matched, from 0 to 1. Over 15%, the recording stops early.
        #[serde(default)]
        unnarrated_tail: f64,
    },
    /// A failure. The process then exits non-zero. `message` is shown to readers as the
    /// reason, so it is plain words and never names a path.
    Error {
        message: String,
    },
}

/// One matched sentence. Offsets are visible characters into its document; times are
/// seconds on the map's timeline.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct AlignSegment {
    pub spine_index: i64,
    pub char_start: u64,
    pub char_end: u64,
    pub audio_start: f64,
    pub audio_end: f64,
    pub confidence: f64,
    pub words: Vec<AlignWord>,
}

/// One word of a segment.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct AlignWord {
    /// Visible characters from the segment's `char_start`.
    pub offset: u32,
    /// Seconds on the map's timeline, or absent when the word wasn't matched.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub start: Option<f64>,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn summary_without_the_shares_decodes_with_zeros() {
        let line =
            r#"{"type":"summary","coverage":0.95,"audio_seconds":100.0,"elapsed_seconds":1.0}"#;
        let event: AlignEvent = serde_json::from_str(line).expect("decodes");
        assert_eq!(
            event,
            AlignEvent::Summary {
                coverage: 0.95,
                audio_seconds: 100.0,
                elapsed_seconds: 1.0,
                audio_matched: 0.0,
                unnarrated_tail: 0.0,
            }
        );
    }
}
