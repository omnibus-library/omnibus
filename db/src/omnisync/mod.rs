//! Omnisync: word-level maps between one of a book's EPUB files and one of
//! its audio sources. For now only `manifest`: what the `omnisync` aligner
//! reads for a chosen EPUB and audio files.

mod manifest;

#[cfg(test)]
mod tests;

pub use manifest::{build_manifest, read_documents};
