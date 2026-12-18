//! Omnisync's forced aligner: finds when each word of a book's narrated text
//! is spoken in its audio. The `omnisync` binary (`main.rs`, `cli/`) wraps
//! it for the worker, which spawns `omnisync align` per map and reads JSON
//! lines back (`omnibus_shared::omnisync::protocol`).
//!
//! The pipeline runs text → sentences and spoken words (`text`) → model
//! pieces (`tokenizer`); audio → ffmpeg samples (`audio`) → Kaldi fbank
//! (`features`) → CTC log-probabilities (`model`, `emissions`); then a
//! free-end CTC Viterbi (`search`) inside sliding windows (`window`), which
//! pick up past cuts in the audio (`pickup`), driven over the whole book by
//! `pipeline`. Every parameter is one the Python prototype validated on a
//! real narration.

pub mod audio;
pub mod bundle;
pub mod cli;
pub mod emissions;
pub mod features;
pub mod model;
pub mod pickup;
pub mod pipeline;
pub mod search;
pub mod text;
pub mod tokenizer;
pub mod window;

#[cfg(test)]
mod test_support;

/// Predictable failures of an alignment run. Each has a plain-words
/// [`OmnisyncError::reader_message`] the worker shows readers.
#[derive(Debug, thiserror::Error)]
pub enum OmnisyncError {
    #[error("bad manifest: {0}")]
    Manifest(String),
    #[error("model bundle missing or incomplete: {0}")]
    ModelMissing(String),
    #[error("model bundle file {file} doesn't match its checksum")]
    HashMismatch { file: String },
    #[error("ffmpeg failed: {0}")]
    Ffmpeg(String),
    /// ONNX Runtime didn't load, or the model didn't load into it.
    #[error("speech runtime failed: {0}")]
    Runtime(String),
}

impl OmnisyncError {
    /// The reason readers see: plain words, never a path.
    pub fn reader_message(&self) -> &'static str {
        match self {
            OmnisyncError::Manifest(_) => "the matcher couldn’t read the request",
            OmnisyncError::ModelMissing(_) => "the speech model isn’t installed",
            OmnisyncError::HashMismatch { .. } => "the speech model’s files are damaged",
            OmnisyncError::Ffmpeg(_) => "an audio file couldn’t be decoded",
            OmnisyncError::Runtime(_) => "the speech engine couldn’t start",
        }
    }
}
