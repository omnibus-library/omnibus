use super::*;

/// `n` samples of silence, read in uneven blocks.
struct Silence(usize);

impl SampleSource for Silence {
    fn read(&mut self, buf: &mut Vec<f32>, max: usize) -> anyhow::Result<usize> {
        let n = self.0.min(max).min(7_919);
        buf.extend(std::iter::repeat_n(0.0, n));
        self.0 -= n;
        Ok(n)
    }
}

/// A 25 fps model over a 4-column vocabulary whose blank (last column) wins.
struct Flat;

impl Scorer for Flat {
    fn fps(&self) -> f64 {
        25.0
    }
    fn vocab(&self) -> usize {
        4
    }
    fn log_probs(&mut self, _features: &[f32], frames: usize) -> anyhow::Result<Vec<f32>> {
        let rows = (frames - 1) / 4 + 1;
        Ok((0..rows).flat_map(|_| [-5.0, -6.0, -7.0, -0.01]).collect())
    }
}

#[test]
fn emissions_ring_evicts_chunks_behind_the_window() {
    let mut ring = Ring::new(2, 10);
    for c in 0..5 {
        ring.push((0..10).flat_map(|r| [c as f32, r as f32]).collect());
    }
    assert_eq!(ring.frames(), 50);
    ring.release_before(25);
    assert_eq!(ring.resident_chunks(), 3, "chunks ending at 10 and 20 go");
    assert_eq!(ring.first_frame(), 20);
    assert_eq!(ring.row(25), [2.0, 5.0]);
    assert_eq!(ring.row(49), [4.0, 9.0]);
}

#[test]
fn emissions_stream_holds_only_the_chunks_a_window_spans() {
    let seconds = 400;
    let mut stream = Stream::new(Silence(seconds * SAMPLE_RATE), Flat);
    let (win, step) = (90 * 25, 60 * 25);
    let mut f0 = 0;
    let mut peak = 0;
    loop {
        let available = stream.fill(f0 + win + 1).expect("fills");
        stream.release_before(f0);
        peak = peak.max(stream.ring().resident_chunks());
        if f0 + win >= available {
            break;
        }
        f0 += step;
    }
    assert_eq!(stream.frames(), seconds * 25);
    assert!(peak <= 5, "held {peak} chunks for a 90 s window");
    let row = stream.row(stream.frames() - 1);
    assert_eq!(
        row,
        [-0.01, -5.0, -6.0, -7.0, STAR_LOG_PROB],
        "blank first, star last"
    );
}

/// A minute of chapter 3 after the LibriVox preamble (which Whisper's
/// reference leaves out), transcribed greedily, against Whisper's words.
#[test]
#[ignore = "needs the model bundle and fixtures; run `just omnisync-eval`"]
fn decode_transcribes_fixture_clip() {
    use crate::cli::load_engine;
    use crate::test_support::{model_dir, short_fixture, transcribe, wer};
    use crate::text::spoken_words;

    const FROM: f64 = 22.5;
    const TO: f64 = 82.5;
    let (model, fixture) = (model_dir(), short_fixture());
    let (_, tokenizer, scorer) = load_engine(&model, 4).expect("bundle loads");
    let audio = fixture.join("audio/jekyll_03_stevenson_64kb.mp3");
    let text = transcribe(&audio, FROM, Some(TO), scorer, &tokenizer).expect("decodes");
    let reference =
        crate::cli::eval::read_reference(&fixture.join("reference.jsonl"), 2).expect("reference");
    let line = std::fs::read_to_string(fixture.join("reference.jsonl")).expect("read");
    let first: serde_json::Value =
        serde_json::from_str(line.lines().next().expect("a line")).expect("json");
    let words: Vec<String> = first["words"]
        .as_array()
        .expect("words")
        .iter()
        .filter(|w| {
            w["s"].as_f64().is_some_and(|s| s >= FROM) && w["e"].as_f64().is_some_and(|e| e <= TO)
        })
        .flat_map(|w| spoken_words(w["w"].as_str().unwrap_or_default()))
        .collect();
    assert!(words.len() > 100 && reference[0].len() > words.len());
    let rate = wer(&spoken_words(&text), &words);
    eprintln!("word error rate {rate:.3}: {text}");
    assert!(rate < 0.10, "word error rate {rate:.3}");
}
