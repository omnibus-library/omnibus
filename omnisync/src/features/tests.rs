use super::*;

fn f32s(bytes: &[u8]) -> Vec<f32> {
    bytes
        .as_chunks::<4>()
        .0
        .iter()
        .map(|b| f32::from_le_bytes(*b))
        .collect()
}

fn max_diff(a: &[f32], b: &[f32]) -> f32 {
    assert_eq!(a.len(), b.len());
    a.iter()
        .zip(b)
        .map(|(x, y)| (x - y).abs())
        .fold(0.0, f32::max)
}

/// 8123 samples of synthetic voiced audio and torchaudio's frames for them,
/// written once by the prototype's `torchaudio.compliance.kaldi.fbank` path.
#[test]
fn fbank_matches_golden_frames_within_1e3() {
    let input = f32s(include_bytes!("../../tests/data/fbank_input.f32"));
    let raw = f32s(include_bytes!("../../tests/data/fbank_golden_raw.f32"));
    let norm = f32s(include_bytes!("../../tests/data/fbank_golden_norm.f32"));
    let mut got = Fbank::new().compute(&input);
    assert_eq!(got.len() / MEL_BINS, Fbank::frame_count(input.len()));
    assert_eq!(got.len(), raw.len());
    let d = max_diff(&got, &raw);
    assert!(d < 1e-3, "raw log-mel off by {d}");
    normalize(&mut got);
    let d = max_diff(&got, &norm);
    assert!(d < 1e-3, "normalized features off by {d}");
}
