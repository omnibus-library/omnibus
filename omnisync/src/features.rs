//! Kaldi-style log-mel filterbank, matching `torchaudio.compliance.kaldi.fbank`
//! with the settings the sherpa-onnx export was validated with: input scaled
//! by 32768, 80 mel bins over 20 Hz–8 kHz, a 25 ms Povey window every 10 ms,
//! DC removal, pre-emphasis 0.97, no dither, and `snip_edges = false`
//! (frames centred on each hop, the signal mirrored past its ends). Then
//! each feature is normalized to zero mean and unit variance over the chunk.

use std::sync::Arc;

use realfft::{RealFftPlanner, RealToComplex};

/// Audio sample rate the model takes.
pub const SAMPLE_RATE: usize = 16_000;
/// Mel bins per frame.
pub const MEL_BINS: usize = 80;
/// Samples between frames (10 ms).
pub const HOP: usize = 160;
const WINDOW: usize = 400;
const FFT: usize = 512;
const PREEMPHASIS: f32 = 0.97;
const LOW_HZ: f64 = 20.0;
const INPUT_SCALE: f32 = 32768.0;
const NORM_EPS: f64 = 1e-5;

/// A reusable filterbank: the window, mel weights and FFT plan.
pub struct Fbank {
    window: Vec<f32>,
    /// Per mel bin: its first FFT bin and weights from there.
    mel: Vec<(usize, Vec<f32>)>,
    fft: Arc<dyn RealToComplex<f32>>,
}

impl Default for Fbank {
    fn default() -> Self {
        Self::new()
    }
}

impl Fbank {
    /// Build the window, mel banks and FFT plan.
    pub fn new() -> Self {
        let window = (0..WINDOW)
            .map(|n| {
                let hann =
                    0.5 - 0.5 * (2.0 * std::f64::consts::PI * n as f64 / (WINDOW - 1) as f64).cos();
                hann.powf(0.85) as f32
            })
            .collect();
        Fbank {
            window,
            mel: mel_banks(),
            fft: RealFftPlanner::<f32>::new().plan_fft_forward(FFT),
        }
    }

    /// How many frames `samples` samples give.
    pub fn frame_count(samples: usize) -> usize {
        (samples + HOP / 2) / HOP
    }

    /// Log-mel frames of `samples` (16 kHz mono in [-1, 1]), frame-major,
    /// [`MEL_BINS`] values each.
    pub fn compute(&self, samples: &[f32]) -> Vec<f32> {
        let frames = Self::frame_count(samples.len());
        let mut out = Vec::with_capacity(frames * MEL_BINS);
        let mut buf = self.fft.make_input_vec();
        let mut spectrum = self.fft.make_output_vec();
        let mut scratch = self.fft.make_scratch_vec();
        let mut power = vec![0f32; FFT / 2 + 1];
        for f in 0..frames {
            self.frame(samples, f, &mut buf);
            if self
                .fft
                .process_with_scratch(&mut buf, &mut spectrum, &mut scratch)
                .is_err()
            {
                out.extend(std::iter::repeat_n(f32::EPSILON.ln(), MEL_BINS));
                continue;
            }
            for (p, c) in power.iter_mut().zip(&spectrum) {
                *p = c.re * c.re + c.im * c.im;
            }
            for (first, weights) in &self.mel {
                let energy: f32 = weights
                    .iter()
                    .zip(&power[*first..])
                    .map(|(w, p)| w * p)
                    .sum();
                out.push(energy.max(f32::EPSILON).ln());
            }
        }
        out
    }

    /// Frame `f`, windowed and zero-padded into `buf`.
    fn frame(&self, samples: &[f32], f: usize, buf: &mut [f32]) {
        let n = samples.len() as isize;
        let first = (f * HOP) as isize + (HOP / 2) as isize - (WINDOW / 2) as isize;
        for (k, slot) in buf[..WINDOW].iter_mut().enumerate() {
            let mut i = first + k as isize;
            if i < 0 {
                i = -i - 1;
            }
            if i >= n {
                i = 2 * n - 1 - i;
            }
            *slot = samples
                .get(i.clamp(0, n.max(1) - 1) as usize)
                .copied()
                .unwrap_or(0.0)
                * INPUT_SCALE;
        }
        let frame = &mut buf[..WINDOW];
        let mean = frame.iter().sum::<f32>() / WINDOW as f32;
        frame.iter_mut().for_each(|x| *x -= mean);
        for k in (1..WINDOW).rev() {
            frame[k] -= PREEMPHASIS * frame[k - 1];
        }
        frame[0] -= PREEMPHASIS * frame[0];
        frame
            .iter_mut()
            .zip(&self.window)
            .for_each(|(x, w)| *x *= w);
        buf[WINDOW..].iter_mut().for_each(|x| *x = 0.0);
    }
}

/// Normalize each of the [`MEL_BINS`] features of `frames` (frame-major) to
/// zero mean and unit (population) variance, as the model's per-feature
/// normalization does over the chunk it sees.
pub fn normalize(frames: &mut [f32]) {
    let n = frames.len() / MEL_BINS;
    if n == 0 {
        return;
    }
    for b in 0..MEL_BINS {
        let column = frames.iter().skip(b).step_by(MEL_BINS);
        let mean = column.clone().map(|&x| f64::from(x)).sum::<f64>() / n as f64;
        let var = column.map(|&x| (f64::from(x) - mean).powi(2)).sum::<f64>() / n as f64;
        let scale = 1.0 / (var.sqrt() + NORM_EPS);
        for x in frames.iter_mut().skip(b).step_by(MEL_BINS) {
            *x = ((f64::from(*x) - mean) * scale) as f32;
        }
    }
}

fn mel(hz: f64) -> f64 {
    1127.0 * (1.0 + hz / 700.0).ln()
}

/// Triangular mel filters over the 257 FFT bins, torchaudio's `get_mel_banks`.
fn mel_banks() -> Vec<(usize, Vec<f32>)> {
    let low = mel(LOW_HZ);
    let high = mel(SAMPLE_RATE as f64 / 2.0);
    let delta = (high - low) / (MEL_BINS + 1) as f64;
    let bin_width = SAMPLE_RATE as f64 / FFT as f64;
    (0..MEL_BINS)
        .map(|m| {
            let left = low + m as f64 * delta;
            let center = left + delta;
            let right = center + delta;
            let weights: Vec<(usize, f32)> = (0..FFT / 2)
                .filter_map(|k| {
                    let x = mel(bin_width * k as f64);
                    let up = (x - left) / (center - left);
                    let down = (right - x) / (right - center);
                    let w = up.min(down).max(0.0);
                    (w > 0.0).then_some((k, w as f32))
                })
                .collect();
            let first = weights.first().map_or(0, |&(k, _)| k);
            let last = weights.last().map_or(0, |&(k, _)| k);
            let mut dense = vec![0f32; last + 1 - first];
            for (k, w) in weights {
                dense[k - first] = w;
            }
            (first, dense)
        })
        .collect()
}

#[cfg(test)]
mod tests;
