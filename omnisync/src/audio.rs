//! Audio in: ffmpeg decodes a stretch of the map's timeline to 16 kHz mono
//! f32 and streams it, one file part after another, so a 20-hour book never
//! sits in memory. The timeline is the manifest's: each part starts where
//! the parts before it end by their listed durations, so a part that
//! decodes short is padded with silence (and a long one cut) to keep every
//! later part on its offset. Within a part, ffmpeg holds the samples to the
//! file's own timestamps. ffmpeg is the server's (`OMNIBUS_FFMPEG_PATH`).

use std::io::Read;
use std::path::PathBuf;
use std::process::{Child, ChildStdout, Command, Stdio};

use omnibus_shared::omnisync::protocol::AlignManifest;

use crate::emissions::SampleSource;
use crate::features::SAMPLE_RATE;
use crate::OmnisyncError;

/// One on-disk part on the map's timeline.
#[derive(Debug, Clone, PartialEq)]
pub struct Part {
    pub path: PathBuf,
    /// Seconds on the timeline where it starts.
    pub start: f64,
    pub duration: f64,
}

/// Every part of the manifest's audio, in timeline order.
pub fn timeline_parts(manifest: &AlignManifest) -> Vec<Part> {
    let mut out = Vec::new();
    for file in &manifest.audio {
        let mut at = file.start_seconds;
        for p in &file.parts {
            out.push(Part {
                path: PathBuf::from(&p.path),
                start: at,
                duration: p.duration_seconds.max(0.0),
            });
            at += p.duration_seconds.max(0.0);
        }
    }
    out
}

/// One ffmpeg run: a part, where to start in it, and how much to keep.
#[derive(Debug, Clone, PartialEq)]
struct Cut {
    path: PathBuf,
    seek: f64,
    /// Seconds to decode; `None` reads to the end of the file.
    length: Option<f64>,
    /// Samples the cut must yield, padded or truncated; `None` takes what comes.
    exact: Option<usize>,
}

/// Samples of the timeline stretch `[from, to)`, decoded part by part.
pub struct Decoder {
    cuts: Vec<Cut>,
    next: usize,
    current: Option<Running>,
    pending_pad: usize,
}

struct Running {
    child: Child,
    stdout: ChildStdout,
    leftover: Vec<u8>,
    produced: usize,
    exact: Option<usize>,
}

/// Trim overlapping packets and fill gaps once they add up to 0.1 s, never
/// stretching. Raw output drops timestamps, and a file joined from chapters
/// can hold seconds more samples than its timeline, the one players seek on.
const FOLLOW_TIMESTAMPS: &str = "aresample=async=1:min_hard_comp=0.1";

/// Tolerance for a stretch ending at its last part's end (manifest
/// durations are rounded).
const END_SLACK: f64 = 0.05;

impl Decoder {
    /// A decoder for the timeline stretch `[from, to)` of `parts`.
    pub fn range(parts: &[Part], from: f64, to: f64) -> Self {
        let overlapping: Vec<&Part> = parts
            .iter()
            .filter(|p| p.start < to && p.start + p.duration > from)
            .collect();
        let cuts = overlapping
            .iter()
            .enumerate()
            .map(|(i, p)| {
                let seek = (from - p.start).max(0.0);
                let stop = (p.start + p.duration).min(to);
                let last = i + 1 == overlapping.len();
                let to_end = last && to >= p.start + p.duration - END_SLACK;
                let length = (!to_end).then_some((stop - p.start - seek).max(0.0));
                let exact =
                    (!last).then(|| (length.unwrap_or(0.0) * SAMPLE_RATE as f64).round() as usize);
                Cut {
                    path: p.path.clone(),
                    seek,
                    length,
                    exact,
                }
            })
            .collect();
        Decoder {
            cuts,
            next: 0,
            current: None,
            pending_pad: 0,
        }
    }

    fn start(&mut self, cut: &Cut) -> Result<Running, OmnisyncError> {
        let mut cmd = Command::new(ffmpeg());
        cmd.args(["-nostdin", "-hide_banner", "-v", "error"]);
        if cut.seek > 0.0 {
            cmd.arg("-ss").arg(format!("{:.3}", cut.seek));
        }
        cmd.arg("-i").arg(&cut.path);
        if let Some(len) = cut.length {
            cmd.arg("-t").arg(format!("{len:.3}"));
        }
        cmd.args(["-vn", "-af", FOLLOW_TIMESTAMPS])
            .args(["-ac", "1", "-ar", "16000", "-f", "f32le", "-"])
            .stdin(Stdio::null())
            .stdout(Stdio::piped())
            .stderr(Stdio::inherit());
        let mut child = cmd
            .spawn()
            .map_err(|e| OmnisyncError::Ffmpeg(format!("couldn't start ffmpeg: {e}")))?;
        let stdout = child
            .stdout
            .take()
            .ok_or_else(|| OmnisyncError::Ffmpeg("no stdout".into()))?;
        Ok(Running {
            child,
            stdout,
            leftover: Vec::new(),
            produced: 0,
            exact: cut.exact,
        })
    }

    /// Wait for a finished ffmpeg (or stop one whose cut is full); an exit
    /// failure is an error unless the cut already had what it needed.
    fn finish(&self, mut run: Running) -> Result<Running, OmnisyncError> {
        let full = run.exact.is_some_and(|n| run.produced >= n);
        if full {
            let _ = run.child.kill();
        }
        let status = run
            .child
            .wait()
            .map_err(|e| OmnisyncError::Ffmpeg(e.to_string()))?;
        if !status.success() && !full {
            let path = &self.cuts[self.next - 1].path;
            return Err(OmnisyncError::Ffmpeg(format!(
                "{} exited with {status}",
                path.display()
            )));
        }
        Ok(run)
    }
}

impl Running {
    /// Read up to `max` samples; `Ok(0)` at the end of ffmpeg's output or
    /// once the cut holds its exact length.
    fn read(&mut self, buf: &mut Vec<f32>, max: usize) -> Result<usize, OmnisyncError> {
        let room = match self.exact {
            Some(n) => n.saturating_sub(self.produced).min(max),
            None => max,
        };
        let mut bytes = vec![0u8; room.min(1 << 16) * 4];
        if room == 0 {
            return Ok(0);
        }
        loop {
            let have = self.leftover.len();
            bytes[..have].copy_from_slice(&self.leftover);
            let n = match self.stdout.read(&mut bytes[have..]) {
                Ok(n) => n,
                Err(e) if e.kind() == std::io::ErrorKind::Interrupted => continue,
                Err(e) => return Err(OmnisyncError::Ffmpeg(e.to_string())),
            };
            if n == 0 {
                return Ok(0);
            }
            let filled = have + n;
            let whole = filled / 4 * 4;
            self.leftover = bytes[whole..filled].to_vec();
            if whole == 0 {
                continue;
            }
            buf.extend(
                bytes[..whole]
                    .as_chunks::<4>()
                    .0
                    .iter()
                    .map(|b| f32::from_le_bytes(*b)),
            );
            self.produced += whole / 4;
            return Ok(whole / 4);
        }
    }
}

impl SampleSource for Decoder {
    fn read(&mut self, buf: &mut Vec<f32>, max: usize) -> anyhow::Result<usize> {
        loop {
            if let Some(mut run) = self.current.take() {
                let got = run.read(buf, max)?;
                if got > 0 {
                    self.current = Some(run);
                    return Ok(got);
                }
                let run = self.finish(run)?;
                // Silence for whatever the part decoded short of its listed length.
                self.pending_pad = run.exact.map_or(0, |n| n.saturating_sub(run.produced));
                continue;
            }
            if self.pending_pad > 0 {
                let n = self.pending_pad.min(max);
                buf.extend(std::iter::repeat_n(0.0, n));
                self.pending_pad -= n;
                return Ok(n);
            }
            let Some(cut) = self.cuts.get(self.next).cloned() else {
                return Ok(0);
            };
            self.next += 1;
            self.current = Some(self.start(&cut)?);
        }
    }
}

/// The server's ffmpeg (`OMNIBUS_FFMPEG_PATH`, inherited from the worker), else `ffmpeg` on `$PATH`.
fn ffmpeg() -> PathBuf {
    std::env::var_os("OMNIBUS_FFMPEG_PATH")
        .filter(|p| !p.is_empty())
        .map_or_else(|| PathBuf::from("ffmpeg"), PathBuf::from)
}

#[cfg(test)]
mod tests;
