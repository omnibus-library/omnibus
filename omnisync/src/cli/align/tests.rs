use std::path::Path;

use crate::bundle::{BundleManifest, FeatureSettings};
use crate::cli::eval::{
    check, coverage, match_files, our_words, read_reference, stats, EvalReport,
};
use crate::cli::main_with;
use crate::test_support::{data, model_dir, short_fixture};

use super::*;

/// Run `omnisync align` in process; returns the exit code and its events.
fn align(manifest: &Path, model: &Path) -> (i32, Vec<AlignEvent>) {
    let args: Vec<String> = [
        "align",
        "--manifest",
        &manifest.to_string_lossy(),
        "--model",
        &model.to_string_lossy(),
        "--threads",
        "4",
    ]
    .map(String::from)
    .to_vec();
    let mut out = Vec::new();
    let code = main_with(&args, &mut out);
    let events = String::from_utf8(out)
        .expect("utf-8")
        .lines()
        .map(|l| serde_json::from_str(l).expect("every line is an event"))
        .collect();
    (code, events)
}

fn small_manifest(version: u32) -> serde_json::Value {
    serde_json::json!({
        "version": version,
        "documents": [{"spine_index": 1, "matter": "body", "text": "Hello there."}],
        "audio": [{"book_file_id": 9, "start_seconds": 0.0, "duration_seconds": 1.0,
                   "parts": [{"path": "/nowhere/a.mp3", "duration_seconds": 1.0}]}],
    })
}

#[test]
fn align_manifest_rejects_unknown_version() {
    let dir = tempfile::tempdir().expect("tempdir");
    let manifest = dir.path().join("m.json");
    std::fs::write(&manifest, small_manifest(2).to_string()).expect("write");
    let (code, events) = align(&manifest, dir.path());
    assert_ne!(code, 0);
    assert_eq!(
        events,
        [AlignEvent::Error {
            message: "the matcher couldn't read the request".into()
        }]
    );
}

#[test]
fn align_reports_model_hash_mismatch() {
    let dir = tempfile::tempdir().expect("tempdir");
    let manifest = dir.path().join("m.json");
    std::fs::write(&manifest, small_manifest(1).to_string()).expect("write");
    let model = dir.path().join("bundle");
    std::fs::create_dir(&model).expect("mkdir");
    std::fs::write(model.join("model.onnx"), b"not a model").expect("write");
    std::fs::write(model.join("tokens.tsv"), b"a\t-1\tnormal\n").expect("write");
    let sha = crate::bundle::sha256_file(&model.join("model.onnx")).expect("sha");
    let bundle = BundleManifest {
        id: "omnisync-model-v1".into(),
        model: "test".into(),
        license: "CC-BY-4.0".into(),
        frame_rate: 25.0,
        blank: "last".into(),
        features: FeatureSettings::default(),
        files: [
            ("model.onnx".to_string(), sha),
            ("tokens.tsv".to_string(), "00".repeat(32)),
        ]
        .into_iter()
        .collect(),
    };
    std::fs::write(
        model.join("manifest.json"),
        serde_json::to_string(&bundle).expect("json"),
    )
    .expect("write");
    let (code, events) = align(&manifest, &model);
    assert_ne!(code, 0);
    assert_eq!(
        events,
        [AlignEvent::Error {
            message: "the speech model's files are damaged".into()
        }]
    );
}

/// Chapters 3 and 7 of the LibriVox Jekyll & Hyde against Whisper's word
/// times. The manifest (`tests/data/short_fixture_manifest.json`) is the
/// `omnisync_manifest` example's output for the fixture, cut to the two
/// chapters' documents and paired at the second file, with paths relative
/// to the fixture directory.
#[test]
#[ignore = "needs the model bundle and fixtures; run `just omnisync-eval`"]
fn align_fixture_meets_accuracy_floor() {
    let (model, fixture) = (model_dir(), short_fixture());
    let mut manifest: AlignManifest = serde_json::from_str(
        &std::fs::read_to_string(data("short_fixture_manifest.json")).expect("read"),
    )
    .expect("manifest");
    for part in manifest.audio.iter_mut().flat_map(|a| a.parts.iter_mut()) {
        part.path = fixture.join(&part.path).to_string_lossy().into_owned();
    }
    let dir = tempfile::tempdir().expect("tempdir");
    let path = dir.path().join("m.json");
    std::fs::write(&path, serde_json::to_string(&manifest).expect("json")).expect("write");
    let (code, events) = align(&path, &model);
    assert_eq!(code, 0, "{events:?}");
    let segments: Vec<_> = events
        .iter()
        .filter_map(|e| match e {
            AlignEvent::Segment(s) => Some(s.clone()),
            _ => None,
        })
        .collect();
    assert!(
        matches!(events.last(), Some(AlignEvent::Summary { coverage, .. }) if *coverage >= 0.9)
    );
    let reference = read_reference(&fixture.join("reference.jsonl"), 2).expect("reference");
    let matched = match_files(&our_words(&manifest, &segments), &reference);
    let report = EvalReport {
        words: stats(&matched.words),
        sentence_starts: stats(&matched.sentence_starts),
        coverage: coverage(&manifest, &segments).expect("coverage"),
    };
    eprintln!("{}", serde_json::to_string_pretty(&report).expect("json"));
    assert_eq!(check(&report), Ok(()));
}

use omnibus_shared::omnisync::protocol::AlignManifest;
