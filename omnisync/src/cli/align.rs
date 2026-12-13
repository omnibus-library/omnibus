//! `omnisync align`: the worker protocol. Reads the manifest, checks the
//! model bundle, streams each chapter pair's audio through ffmpeg and the
//! search, and prints JSON lines: `progress`, `segment`s, then a `summary`.
//! On failure it prints one `error` line in plain words (the reason readers
//! see, never a path; the detail goes to stderr) and exits non-zero.
//! A run that falls short of the bars is still a summary, with its text and
//! audio shares and its unnarrated tail: the worker judges it.

use std::io::Write;
use std::time::Instant;

use omnibus_shared::omnisync::protocol::AlignEvent;

use crate::audio::{timeline_parts, Decoder};
use crate::pipeline::{self, Report};
use crate::OmnisyncError;

use super::{load_engine, read_manifest, Flags};

/// The reason shown for a failure that isn't one of [`OmnisyncError`]'s.
const UNEXPECTED: &str = "the matcher stopped unexpectedly";

/// Run `align`; returns the exit code.
pub fn main(flags: &Flags, out: &mut dyn Write) -> i32 {
    let started = Instant::now();
    match run(flags, out) {
        Ok(report) => {
            if let Err(reason) = report.coverage.verdict() {
                eprintln!("omnisync align: {reason}");
            }
            let summary = AlignEvent::Summary {
                coverage: report.coverage.share(),
                audio_seconds: report.audio_seconds,
                elapsed_seconds: started.elapsed().as_secs_f64(),
                audio_matched: report.coverage.audio_matched(),
                unnarrated_tail: report.coverage.unnarrated_tail_share(),
            };
            if write_event(out, &summary).is_err() {
                return 1;
            }
            0
        }
        Err(e) => {
            eprintln!("omnisync align: {e:#}");
            let message = reader_message(&e).to_string();
            let _ = write_event(out, &AlignEvent::Error { message });
            1
        }
    }
}

/// The plain-words reason for `e`.
pub fn reader_message(e: &anyhow::Error) -> &'static str {
    e.chain()
        .find_map(|c| c.downcast_ref::<OmnisyncError>())
        .map_or(UNEXPECTED, OmnisyncError::reader_message)
}

fn run(flags: &Flags, out: &mut dyn Write) -> anyhow::Result<Report> {
    let manifest_path = flags
        .path("manifest")
        .map_err(|e| OmnisyncError::Manifest(e.to_string()))?;
    let manifest = read_manifest(&manifest_path)?;
    let prepared = pipeline::prepare(&manifest)?;
    let model_dir = flags
        .path("model")
        .map_err(|e| OmnisyncError::ModelMissing(e.to_string()))?;
    let threads = flags.number("threads", 4usize)?;
    let (_, tokenizer, model) = load_engine(&model_dir, threads)?;
    let parts = timeline_parts(&manifest);
    pipeline::run(
        &prepared,
        &tokenizer,
        model,
        |from, to| Decoder::range(&parts, from, to),
        |event| write_event(out, event),
    )
}

/// Print one protocol line and flush it, so the worker sees it at once.
pub fn write_event(out: &mut dyn Write, event: &AlignEvent) -> anyhow::Result<()> {
    serde_json::to_writer(&mut *out, event)?;
    out.write_all(b"\n")?;
    out.flush()?;
    Ok(())
}

#[cfg(test)]
mod tests;
