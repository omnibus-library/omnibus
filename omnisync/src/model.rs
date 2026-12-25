//! The acoustic model in ONNX Runtime: one session with a set number of
//! intra-op threads, fed normalized fbank features `(1, 80, frames)` and
//! returning per-frame log-probabilities over the pieces plus blank (blank
//! last, as the sherpa-onnx export lays them out). The runtime library is
//! opened at run time from `ORT_DYLIB_PATH`, else `libonnxruntime` beside
//! the binary or on the library path, so no other crate links it.

use std::path::Path;

use anyhow::Context;
use ort::environment::Environment;
use ort::session::Session;
use ort::value::Tensor;

use crate::emissions::Scorer;
use crate::features::MEL_BINS;

/// Feature frames per second before the model subsamples.
const FEATURE_FPS: f64 = 100.0;

/// A loaded model session.
pub struct Model {
    session: Session,
    fps: f64,
    vocab: usize,
}

/// Open ONNX Runtime and build the environment sessions run in.
pub fn init_runtime() -> anyhow::Result<Environment> {
    let candidates: Vec<String> = match std::env::var("ORT_DYLIB_PATH") {
        Ok(p) if !p.is_empty() => vec![p],
        _ => [
            "libonnxruntime.so",
            "libonnxruntime.so.1",
            "libonnxruntime.dylib",
        ]
        .map(String::from)
        .to_vec(),
    };
    let mut last = None;
    for path in &candidates {
        match ort::init_from(path) {
            Ok(builder) => {
                return builder
                    .with_name("omnisync")
                    .with_telemetry(false)
                    .build()
                    .map_err(|e| anyhow::anyhow!("{e}"));
            }
            Err(e) => last = Some(format!("{path}: {e}")),
        }
    }
    anyhow::bail!(
        "couldn't load ONNX Runtime ({}); set ORT_DYLIB_PATH",
        last.unwrap_or_default()
    )
}

impl Model {
    /// Load `onnx` with `threads` intra-op threads. `fallback_fps` is used
    /// when the model's metadata names no subsampling factor; `vocab` is the
    /// tokenizer's piece count plus blank.
    pub fn load(
        env: &Environment,
        onnx: &Path,
        threads: usize,
        fallback_fps: f64,
        vocab: usize,
    ) -> anyhow::Result<Self> {
        let session = Session::builder(env)
            .map_err(|e| anyhow::anyhow!("{e}"))?
            .with_intra_threads(threads.max(1))
            .map_err(|e| anyhow::anyhow!("{e}"))?
            .with_inter_threads(1)
            .map_err(|e| anyhow::anyhow!("{e}"))?
            .commit_from_file(onnx)
            .with_context(|| format!("load {}", onnx.display()))?;
        let factor = session
            .metadata()
            .ok()
            .and_then(|m| m.custom("subsampling_factor"))
            .and_then(|s| s.parse::<f64>().ok());
        let meta_vocab = session
            .metadata()
            .ok()
            .and_then(|m| m.custom("vocab_size"))
            .and_then(|s| s.parse::<usize>().ok());
        if let Some(v) = meta_vocab.filter(|&v| v != vocab) {
            anyhow::bail!("the model has {v} outputs but the tokenizer gives {vocab}");
        }
        Ok(Model {
            session,
            fps: factor.map_or(fallback_fps, |f| FEATURE_FPS / f),
            vocab,
        })
    }
}

impl Scorer for Model {
    fn fps(&self) -> f64 {
        self.fps
    }

    fn vocab(&self) -> usize {
        self.vocab
    }

    fn log_probs(&mut self, features: &[f32], frames: usize) -> anyhow::Result<Vec<f32>> {
        // The model takes features-major `(1, 80, frames)`.
        let mut x = vec![0f32; MEL_BINS * frames];
        for (t, frame) in features.as_chunks::<MEL_BINS>().0.iter().enumerate() {
            for (b, &v) in frame.iter().enumerate() {
                x[b * frames + t] = v;
            }
        }
        let signal = Tensor::from_array(([1usize, MEL_BINS, frames], x))?;
        let length = Tensor::from_array(([1usize], vec![frames as i64]))?;
        let outputs = self
            .session
            .run(ort::inputs!["audio_signal" => signal, "length" => length])?;
        let (shape, data) = outputs[0].try_extract_tensor::<f32>()?;
        let cols = shape.last().copied().unwrap_or(0) as usize;
        if cols != self.vocab {
            anyhow::bail!("the model gave {cols} columns, expected {}", self.vocab);
        }
        Ok(data.to_vec())
    }
}
