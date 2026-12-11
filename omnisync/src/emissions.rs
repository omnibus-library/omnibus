//! Emissions, streamed: audio in 30 s chunks, each scored with 2 s of
//! context either side (features normalized over the chunk and its
//! context, as the prototype did), keeping only the chunk's own frames.
//! Each row is reordered so blank sits in column 0 and gains a star column
//! at a constant score. Rows live in a ring of the chunks the current
//! window still spans: about 12 MB, where a 60-minute chapter held whole
//! would take 369 MB.

use std::collections::VecDeque;
use std::time::{Duration, Instant};

use crate::features::{normalize, Fbank, SAMPLE_RATE};
use crate::search::Emissions;
use crate::window::FrameSource;

/// Seconds of audio per scored chunk.
pub const CHUNK_SECONDS: usize = 30;
/// Seconds of context scored on each side of a chunk and then dropped.
pub const CONTEXT_SECONDS: usize = 2;
/// The star column's log-probability on every frame.
pub const STAR_LOG_PROB: f32 = -3.0;
/// The fewest samples worth scoring (0.1 s).
const MIN_SAMPLES: usize = 1600;

/// Where samples come from: ffmpeg in production, a buffer in tests.
pub trait SampleSource {
    /// Append up to `max` samples to `buf`; `Ok(0)` once the audio ends.
    fn read(&mut self, buf: &mut Vec<f32>, max: usize) -> anyhow::Result<usize>;
}

/// The acoustic model: features in, log-probabilities out.
pub trait Scorer {
    /// Output frames per second.
    fn fps(&self) -> f64;
    /// Columns per output row, blank last (the export's layout).
    fn vocab(&self) -> usize;
    /// Rows of log-probabilities for `frames` normalized feature frames
    /// (frame-major, 80 values each), row-major.
    fn log_probs(&mut self, features: &[f32], frames: usize) -> anyhow::Result<Vec<f32>>;
}

/// Time spent per stage.
#[derive(Debug, Clone, Copy, Default, PartialEq)]
pub struct Timings {
    pub decode: Duration,
    pub features: Duration,
    pub inference: Duration,
    pub search: Duration,
}

/// Rows held as whole chunks, the oldest dropped once a window has passed them.
#[derive(Debug, Clone)]
pub struct Ring {
    cols: usize,
    chunk_frames: usize,
    /// The first frame of `chunks[0]`.
    base: usize,
    chunks: VecDeque<Vec<f32>>,
    frames: usize,
}

impl Ring {
    /// An empty ring of `cols`-wide rows in chunks of `chunk_frames`.
    pub fn new(cols: usize, chunk_frames: usize) -> Self {
        Ring {
            cols,
            chunk_frames: chunk_frames.max(1),
            base: 0,
            chunks: VecDeque::new(),
            frames: 0,
        }
    }

    /// Append the next chunk's rows; only the last chunk may be short.
    pub fn push(&mut self, rows: Vec<f32>) {
        self.frames += rows.len() / self.cols;
        self.chunks.push_back(rows);
    }

    /// Drop every chunk that ends at or before `frame`.
    pub fn release_before(&mut self, frame: usize) {
        while self.chunks.len() > 1 && self.base + self.chunk_frames <= frame {
            self.chunks.pop_front();
            self.base += self.chunk_frames;
        }
    }

    /// Chunks held now.
    pub fn resident_chunks(&self) -> usize {
        self.chunks.len()
    }

    /// The first frame still held.
    pub fn first_frame(&self) -> usize {
        self.base
    }
}

impl Emissions for Ring {
    fn frames(&self) -> usize {
        self.frames
    }

    /// Panics for a released frame: the window never reads behind itself.
    fn row(&self, t: usize) -> &[f32] {
        let offset = t - self.base;
        let chunk = &self.chunks[offset / self.chunk_frames];
        let r = offset % self.chunk_frames;
        &chunk[r * self.cols..(r + 1) * self.cols]
    }
}

/// Emission frames scored on demand from a sample stream.
pub struct Stream<A, M> {
    audio: A,
    model: M,
    fbank: Fbank,
    samples: Vec<f32>,
    /// The absolute index of `samples[0]`.
    sample_base: usize,
    audio_ended: bool,
    next_chunk: usize,
    done: bool,
    ring: Ring,
    pub timings: Timings,
}

impl<A: SampleSource, M: Scorer> Stream<A, M> {
    /// A stream over `audio` scored by `model`.
    pub fn new(audio: A, model: M) -> Self {
        let chunk_frames = (CHUNK_SECONDS as f64 * model.fps()) as usize;
        let cols = model.vocab() + 1;
        Stream {
            audio,
            model,
            fbank: Fbank::new(),
            samples: Vec::new(),
            sample_base: 0,
            audio_ended: false,
            next_chunk: 0,
            done: false,
            ring: Ring::new(cols, chunk_frames),
            timings: Timings::default(),
        }
    }

    /// Emission columns per row: blank, the model's pieces, star.
    pub fn cols(&self) -> usize {
        self.model.vocab() + 1
    }

    /// The emission column of the star token.
    pub fn star(&self) -> usize {
        self.model.vocab()
    }

    /// The ring, for inspection.
    pub fn ring(&self) -> &Ring {
        &self.ring
    }

    /// Give back the model for the next chapter.
    pub fn into_model(self) -> M {
        self.model
    }

    /// Read until the buffer holds samples up to `upto` (absolute) or the audio ends.
    fn buffer_to(&mut self, upto: usize) -> anyhow::Result<()> {
        let started = Instant::now();
        while !self.audio_ended && self.sample_base + self.samples.len() < upto {
            let want = upto - self.sample_base - self.samples.len();
            if self.audio.read(&mut self.samples, want.max(SAMPLE_RATE))? == 0 {
                self.audio_ended = true;
            }
        }
        self.timings.decode += started.elapsed();
        Ok(())
    }

    /// Score the next chunk into the ring; marks the stream done at its end.
    fn next(&mut self) -> anyhow::Result<()> {
        let (chunk, ctx) = (CHUNK_SECONDS * SAMPLE_RATE, CONTEXT_SECONDS * SAMPLE_RATE);
        let s = self.next_chunk * chunk;
        self.buffer_to(s + chunk + ctx)?;
        let end = self.sample_base + self.samples.len();
        if s >= end {
            self.done = true;
            return Ok(());
        }
        let (lo, hi) = (s.saturating_sub(ctx), end.min(s + chunk + ctx));
        let seg = &self.samples[lo - self.sample_base..hi - self.sample_base];
        if seg.len() < MIN_SAMPLES {
            self.done = true;
            return Ok(());
        }
        let started = Instant::now();
        let mut feats = self.fbank.compute(seg);
        normalize(&mut feats);
        self.timings.features += started.elapsed();
        let started = Instant::now();
        let frames = feats.len() / crate::features::MEL_BINS;
        let lp = self.model.log_probs(&feats, frames)?;
        self.timings.inference += started.elapsed();
        let mut rows = self.reorder(&lp, s - lo);
        self.next_chunk += 1;
        if self.audio_ended && s + chunk >= end {
            self.done = true;
        } else {
            self.pad(&mut rows);
        }
        self.ring.push(rows);
        let keep_from = (s + chunk).saturating_sub(ctx).clamp(self.sample_base, end);
        self.samples.drain(..keep_from - self.sample_base);
        self.sample_base = keep_from;
        Ok(())
    }

    /// Repeat the last row until a chunk that isn't the stream's last is
    /// full, so the ring's fixed chunk length holds.
    fn pad(&self, rows: &mut Vec<f32>) {
        let cols = self.cols();
        let want = (CHUNK_SECONDS as f64 * self.model.fps()) as usize * cols;
        let last = rows.len().checked_sub(cols).map(|at| rows[at..].to_vec());
        let filler = last.unwrap_or_else(|| {
            let mut row = vec![-1.0e4; cols];
            row[0] = 0.0;
            row[cols - 1] = STAR_LOG_PROB;
            row
        });
        while rows.len() < want {
            rows.extend_from_slice(&filler);
        }
    }

    /// The chunk's own rows of `lp`, blank first and the star appended.
    fn reorder(&self, lp: &[f32], context_samples: usize) -> Vec<f32> {
        let vocab = self.model.vocab();
        let fps = self.model.fps();
        let rows = lp.len() / vocab;
        let off = (context_samples as f64 * fps / SAMPLE_RATE as f64).round() as usize;
        let take = (CHUNK_SECONDS as f64 * fps) as usize;
        let mut out = Vec::with_capacity(take.min(rows) * (vocab + 1));
        for r in off.min(rows)..(off + take).min(rows) {
            let row = &lp[r * vocab..(r + 1) * vocab];
            out.push(row[vocab - 1]);
            out.extend_from_slice(&row[..vocab - 1]);
            out.push(STAR_LOG_PROB);
        }
        out
    }
}

impl<A, M> Emissions for Stream<A, M> {
    fn frames(&self) -> usize {
        self.ring.frames()
    }

    fn row(&self, t: usize) -> &[f32] {
        self.ring.row(t)
    }
}

impl<A: SampleSource, M: Scorer> FrameSource for Stream<A, M> {
    fn fill(&mut self, upto: usize) -> anyhow::Result<usize> {
        while !self.done && self.ring.frames() < upto {
            self.next()?;
        }
        Ok(self.ring.frames())
    }

    fn release_before(&mut self, frame: usize) {
        self.ring.release_before(frame);
    }
}

#[cfg(test)]
mod tests;
