//! Shared test helpers: where the model bundle and the Omnisync fixtures
//! are, for the tests that run real speech, and a greedy transcript to check
//! features and inference without the search. Those tests are `#[ignore]`d,
//! so `just test` leaves them out by name; `just omnisync-eval` runs them,
//! and here a missing bundle or fixture is a failure, never a skip.

use std::path::{Path, PathBuf};

use crate::audio::{Decoder, Part};
use crate::emissions::{Scorer, Stream};
use crate::search::{Emissions, BLANK};
use crate::tokenizer::{Tokenizer, WORD_BOUNDARY};
use crate::window::FrameSource;

/// The model bundle named by `OMNISYNC_MODEL_DIR`.
pub fn model_dir() -> PathBuf {
    let dir = std::env::var_os("OMNISYNC_MODEL_DIR").map(PathBuf::from);
    match dir {
        Some(d) if d.join(crate::bundle::MANIFEST).is_file() => d,
        _ => {
            panic!("set OMNISYNC_MODEL_DIR to an omnisync-model-v1 bundle (`just omnisync-model`)")
        }
    }
}

/// `test_data/omnisync/public_domain/`, fetched by `just fixtures`.
pub fn short_fixture() -> PathBuf {
    fixture("public_domain", "`just fixtures`")
}

fn fixture(set: &str, recipe: &str) -> PathBuf {
    let dir = PathBuf::from(env!("CARGO_MANIFEST_DIR"))
        .join("../test_data/omnisync")
        .join(set);
    assert!(
        dir.join("reference.jsonl").is_file(),
        "the Omnisync {set} fixture is missing ({recipe})"
    );
    dir
}

/// A test data file under `omnisync/tests/data/`.
pub fn data(name: &str) -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR"))
        .join("tests/data")
        .join(name)
}

/// Transcribe seconds `from..to` (to the end when `None`) of `audio`.
pub fn transcribe<M: Scorer>(
    audio: &Path,
    from: f64,
    to: Option<f64>,
    model: M,
    tokenizer: &Tokenizer,
) -> anyhow::Result<String> {
    let end = to.unwrap_or(1e12);
    let part = Part {
        path: audio.to_path_buf(),
        start: 0.0,
        duration: 1e12,
    };
    let mut stream = Stream::new(Decoder::range(&[part], from, end), model);
    let star = stream.star();
    let mut text = String::new();
    let (mut t, mut prev) = (0usize, BLANK);
    loop {
        let available = stream.fill(t + 1)?;
        if t >= available {
            break;
        }
        stream.release_before(t);
        let row = stream.row(t);
        let best = (0..star)
            .max_by(|&a, &b| row[a].total_cmp(&row[b]))
            .unwrap_or(BLANK);
        if best != BLANK && best != prev {
            text.push_str(tokenizer.piece(best as u32 - 1));
        }
        prev = best;
        t += 1;
    }
    Ok(text.replace(WORD_BOUNDARY, " ").trim().to_string())
}

/// Word error rate of `hyp` against `reference`: edit distance over reference length.
pub fn wer(hyp: &[String], reference: &[String]) -> f64 {
    let mut prev: Vec<usize> = (0..=hyp.len()).collect();
    for (i, r) in reference.iter().enumerate() {
        let mut cur = vec![i + 1; hyp.len() + 1];
        for (j, h) in hyp.iter().enumerate() {
            let sub = prev[j] + usize::from(r != h);
            cur[j + 1] = sub.min(prev[j + 1] + 1).min(cur[j] + 1);
        }
        prev = cur;
    }
    prev[hyp.len()] as f64 / reference.len().max(1) as f64
}
