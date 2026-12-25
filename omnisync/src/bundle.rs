//! The model bundle: `model.onnx`, `tokens.tsv`, the CC-BY-4.0 `NOTICE`
//! and a `manifest.json` naming each file's sha256, the frame rate and the
//! feature settings. `omnisync bundle` writes one; `align` checks one
//! against its own manifest before loading it, so a damaged or partial
//! install fails with a reason instead of a garbled map. The server pins
//! the same hashes in code when it downloads the bundle.

use std::collections::BTreeMap;
use std::io::Read;
use std::path::Path;

use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

use crate::OmnisyncError;

/// The bundle id this build writes.
pub const BUNDLE_ID: &str = "omnisync-model-v1";
/// The bundle's own description of itself.
pub const MANIFEST: &str = "manifest.json";
/// The acoustic model.
pub const MODEL: &str = "model.onnx";
/// Pieces and scores, one per token id.
pub const TOKENS: &str = "tokens.tsv";
/// The licence notice.
pub const NOTICE: &str = "NOTICE";

/// The attribution CC BY 4.0 asks for, shipped as `NOTICE`.
pub const NOTICE_TEXT: &str = "\
Omnisync speech model bundle (omnisync-model-v1)

model.onnx is NVIDIA NeMo's stt_en_conformer_ctc_small
(https://catalog.ngc.nvidia.com/orgs/nvidia/teams/nemo/models/stt_en_conformer_ctc_small),
as exported to ONNX by the sherpa-onnx project
(https://github.com/k2-fsa/sherpa-onnx, sherpa-onnx-nemo-ctc-en-conformer-small).
tokens.tsv lists the pieces and scores of the same model's SentencePiece
tokenizer, converted from its tokenizer.model.

Copyright (c) NVIDIA Corporation. Licensed under the Creative Commons
Attribution 4.0 International licence (CC BY 4.0):
https://creativecommons.org/licenses/by/4.0/

Changes: the model was exported to ONNX with metadata added (sherpa-onnx);
the tokenizer's pieces and scores were written out as tab-separated text.
No weights were changed.
";

/// The feature settings the model was validated with.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct FeatureSettings {
    pub kind: String,
    pub sample_rate: u32,
    pub input_scale: f32,
    pub num_mel_bins: u32,
    pub frame_length_ms: f32,
    pub frame_shift_ms: f32,
    pub window: String,
    pub preemphasis: f32,
    pub dither: f32,
    pub snip_edges: bool,
    pub normalize: String,
}

impl Default for FeatureSettings {
    fn default() -> Self {
        FeatureSettings {
            kind: "kaldi_fbank".into(),
            sample_rate: 16_000,
            input_scale: 32768.0,
            num_mel_bins: 80,
            frame_length_ms: 25.0,
            frame_shift_ms: 10.0,
            window: "povey".into(),
            preemphasis: 0.97,
            dither: 0.0,
            snip_edges: false,
            normalize: "per_feature".into(),
        }
    }
}

/// `manifest.json`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct BundleManifest {
    pub id: String,
    /// The model's name upstream.
    pub model: String,
    pub license: String,
    /// Output frames per second.
    pub frame_rate: f64,
    /// Where blank sits in the model's output (`last`; the aligner moves it to 0).
    pub blank: String,
    pub features: FeatureSettings,
    /// File name → lowercase hex sha256.
    pub files: BTreeMap<String, String>,
}

/// The lowercase hex sha256 of the file at `path`.
pub fn sha256_file(path: &Path) -> std::io::Result<String> {
    let mut f = std::fs::File::open(path)?;
    let mut hasher = Sha256::new();
    let mut buf = vec![0u8; 1 << 20];
    loop {
        let n = f.read(&mut buf)?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    Ok(hasher
        .finalize()
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect())
}

/// Read the bundle in `dir` and check every file it lists against its sha256.
pub fn verify(dir: &Path) -> Result<BundleManifest, OmnisyncError> {
    let missing = |what: String| OmnisyncError::ModelMissing(what);
    let text = std::fs::read_to_string(dir.join(MANIFEST))
        .map_err(|e| missing(format!("{MANIFEST}: {e}")))?;
    let manifest: BundleManifest =
        serde_json::from_str(&text).map_err(|e| missing(format!("{MANIFEST}: {e}")))?;
    for required in [MODEL, TOKENS] {
        if !manifest.files.contains_key(required) {
            return Err(missing(format!("{MANIFEST} doesn't list {required}")));
        }
    }
    for (name, sha) in &manifest.files {
        if name.contains(['/', '\\']) || name.starts_with('.') {
            return Err(missing(format!("{MANIFEST} names {name}")));
        }
        let actual = sha256_file(&dir.join(name)).map_err(|e| missing(format!("{name}: {e}")))?;
        if !actual.eq_ignore_ascii_case(sha) {
            return Err(OmnisyncError::HashMismatch { file: name.clone() });
        }
    }
    Ok(manifest)
}
