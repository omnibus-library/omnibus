use std::path::Path;
use std::process::Command;

use super::*;

fn part(name: &str, start: f64, duration: f64) -> Part {
    Part {
        path: PathBuf::from(name),
        start,
        duration,
    }
}

#[test]
fn range_cuts_parts_on_their_timeline_offsets() {
    let parts = [
        part("a", 0.0, 10.0),
        part("b", 10.0, 10.0),
        part("c", 20.0, 5.0),
    ];
    let d = Decoder::range(&parts, 4.0, 22.0);
    let got: Vec<(String, f64, Option<f64>, Option<usize>)> = d
        .cuts
        .iter()
        .map(|c| (c.path.display().to_string(), c.seek, c.length, c.exact))
        .collect();
    assert_eq!(
        got,
        [
            ("a".into(), 4.0, Some(6.0), Some(96_000)),
            ("b".into(), 0.0, Some(10.0), Some(160_000)),
            ("c".into(), 0.0, Some(2.0), None),
        ]
    );
    let to_end = Decoder::range(&parts, 20.0, 25.0);
    assert_eq!(
        to_end.cuts[0].length, None,
        "a stretch ending with its part reads to EOF"
    );
}

fn tone(path: &Path, seconds: f64) -> bool {
    Command::new("ffmpeg")
        .args(["-v", "error", "-y", "-f", "lavfi", "-i"])
        .arg(format!("sine=frequency=440:duration={seconds}"))
        .args(["-ac", "1", "-ar", "22050"])
        .arg(path)
        .status()
        .is_ok_and(|s| s.success())
}

#[test]
fn decoder_pads_a_short_part_to_its_listed_duration() {
    let dir = tempfile::tempdir().expect("tempdir");
    let (a, b) = (dir.path().join("a.wav"), dir.path().join("b.wav"));
    if !tone(&a, 2.0) || !tone(&b, 1.0) {
        eprintln!("skipping: ffmpeg isn't available");
        return;
    }
    // `a` is listed as 3 s but holds 2 s: `b` must still start at 3 s.
    let parts = [
        Part {
            path: a,
            start: 0.0,
            duration: 3.0,
        },
        Part {
            path: b,
            start: 3.0,
            duration: 1.0,
        },
    ];
    let mut d = Decoder::range(&parts, 0.0, 4.0);
    let mut buf = Vec::new();
    while d.read(&mut buf, 5000).expect("decodes") > 0 {}
    assert_eq!(buf.len(), 4 * SAMPLE_RATE);
    let rms = |s: &[f32]| (s.iter().map(|x| x * x).sum::<f32>() / s.len() as f32).sqrt();
    assert!(
        rms(&buf[2 * SAMPLE_RATE + 100..3 * SAMPLE_RATE - 100]) < 1e-4,
        "padding is silence"
    );
    assert!(
        rms(&buf[3 * SAMPLE_RATE + 100..]) > 0.05,
        "the second part's tone"
    );
}

#[test]
fn decoder_reports_ffmpeg_failure_for_unreadable_file() {
    let dir = tempfile::tempdir().expect("tempdir");
    let bad = dir.path().join("not-audio.mp3");
    std::fs::write(&bad, b"not audio").expect("write");
    if Command::new("ffmpeg").arg("-version").output().is_err() {
        eprintln!("skipping: ffmpeg isn't available");
        return;
    }
    let mut d = Decoder::range(
        &[Part {
            path: bad,
            start: 0.0,
            duration: 1.0,
        }],
        0.0,
        1.0,
    );
    let err = d
        .read(&mut Vec::new(), 100)
        .expect_err("garbage doesn't decode");
    assert!(
        matches!(
            err.downcast_ref::<OmnisyncError>(),
            Some(OmnisyncError::Ffmpeg(_))
        ),
        "{err}"
    );
}
