//! The CTC search: a Viterbi over `[blank, t0, blank, t1, …, blank]` that
//! may stop in any state on the last frame (a free end), so a window can
//! hold more text than its audio speaks. Star tokens, a wildcard column of
//! constant score, sit between sentences so audio with no text parks there,
//! and skip arcs jump from one star to a later one at a cost per skipped
//! sentence, so text with no audio is passed over rather than smeared
//! across real speech. The blank between two pieces of one word holds at
//! most `MID_WORD_BLANK_MAX` frames, so a word can't wait there across other
//! speech for a better frame for its last piece. Backpointers are `i16`
//! state offsets: ~9 MB for a 90 s window, where a whole chapter at once
//! would need gigabytes.

/// Log-probability rows, one per frame, with blank in column 0.
pub trait Emissions {
    /// Frames available, from frame 0 (some may already be evicted).
    fn frames(&self) -> usize;
    /// The log-probabilities of frame `t`.
    fn row(&self, t: usize) -> &[f32];
}

/// Emissions held whole in memory, row-major.
#[derive(Debug, Clone, Default)]
pub struct Matrix {
    pub data: Vec<f32>,
    pub cols: usize,
}

impl Emissions for Matrix {
    fn frames(&self) -> usize {
        self.data.len().checked_div(self.cols).unwrap_or(0)
    }

    fn row(&self, t: usize) -> &[f32] {
        &self.data[t * self.cols..(t + 1) * self.cols]
    }
}

/// The CTC blank's column.
pub const BLANK: usize = 0;

/// The most frames the path may wait in blank between two pieces of one word:
/// 0.8 s at 25 fps. On the full fixture 99.9% of these gaps are 13 frames or
/// fewer and none falls between 17 and 31; the longer ones were parked paths.
pub const MID_WORD_BLANK_MAX: u16 = 20;

/// Skip-arc settings.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Skips {
    /// Score lost per sentence jumped.
    pub cost: f32,
    /// The most sentences one arc may jump.
    pub max: usize,
}

/// Where the best path held one target token.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Span {
    /// First frame (absolute).
    pub start: usize,
    /// One past the last frame.
    pub end: usize,
    /// Mean posterior probability over its frames.
    pub score: f32,
}

/// The best path's spans per target, and how far into the targets it got.
#[derive(Debug, Clone, PartialEq)]
pub struct Path {
    /// One per target; `None` for a target the path never held.
    pub spans: Vec<Option<Span>>,
    /// The last target index the path reached, or `None` if it ended in
    /// the leading blank.
    pub reached: Option<usize>,
}

const NEG: f32 = -1.0e30;

/// Align `targets` (emission columns) to frames `f0..f1` of `em`.
/// `stars` are the target indices of star tokens, ascending; skip arcs
/// run between them. `mid_word` are the target indices, ascending, that
/// continue the previous target's word.
pub fn viterbi_free_end(
    em: &impl Emissions,
    f0: usize,
    f1: usize,
    targets: &[usize],
    (stars, mid_word): (&[usize], &[usize]),
    skips: Option<Skips>,
) -> Path {
    let frames = f1.saturating_sub(f0);
    if frames == 0 || targets.is_empty() {
        return Path {
            spans: vec![None; targets.len()],
            reached: None,
        };
    }
    let ext: Vec<usize> = (0..2 * targets.len() + 1)
        .map(|s| if s % 2 == 1 { targets[s / 2] } else { BLANK })
        .collect();
    let bp = forward(em, f0, frames, &ext, (stars, mid_word), skips);
    let path = traceback(&bp.0, bp.1, ext.len(), frames);
    Path {
        spans: spans(em, f0, &path, &ext, targets.len()),
        reached: path.last().and_then(|&s| (s >= 1).then(|| (s - 1) / 2)),
    }
}

/// The forward pass: backpointers for every frame, and the best final state.
fn forward(
    em: &impl Emissions,
    f0: usize,
    frames: usize,
    ext: &[usize],
    (stars, mid_word): (&[usize], &[usize]),
    skips: Option<Skips>,
) -> (Vec<i16>, usize) {
    let s_len = ext.len();
    let allow2: Vec<bool> = (0..s_len)
        .map(|s| s >= 3 && s % 2 == 1 && ext[s] != ext[s - 2])
        .collect();
    let star_states: Vec<usize> = stars.iter().map(|&k| 2 * k + 1).collect();
    let mut capped = vec![false; s_len];
    for &k in mid_word {
        capped[2 * k] = true;
    }
    // Frames the best path into each state has held it; the path traced
    // back is the one counted, so the cap holds on it.
    let mut held = vec![1u16; s_len];
    let skips = skips.filter(|_| star_states.len() > 1);
    let mut dp = vec![NEG; s_len];
    let first = em.row(f0);
    dp[0] = first[ext[0]];
    dp[1] = first[ext[1]];
    let mut bp = vec![0i16; frames * s_len];
    let mut best = vec![NEG; s_len];
    for t in 1..frames {
        let b = &mut bp[t * s_len..(t + 1) * s_len];
        for s in 0..s_len {
            let stay = !capped[s] || held[s] < MID_WORD_BLANK_MAX;
            let mut v = if stay { dp[s] } else { NEG };
            let mut back = 0i16;
            if s >= 1 && dp[s - 1] > v {
                v = dp[s - 1];
                back = 1;
            }
            if allow2[s] && dp[s - 2] > v {
                v = dp[s - 2];
                back = 2;
            }
            best[s] = v;
            b[s] = back;
        }
        if let Some(sk) = skips {
            skip_arcs(&dp, &star_states, sk, &mut best, b);
        }
        for (h, &back) in held.iter_mut().zip(b.iter()) {
            *h = if back == 0 { h.saturating_add(1) } else { 1 };
        }
        let row = em.row(f0 + t);
        for s in 0..s_len {
            dp[s] = best[s] + row[ext[s]];
        }
    }
    let mut end = 0;
    for s in 1..s_len {
        if dp[s] > dp[end] {
            end = s;
        }
    }
    (bp, end)
}

/// Star-to-star jumps over up to `sk.max` sentences, scored from the
/// previous frame like every other arc.
fn skip_arcs(dp: &[f32], star_states: &[usize], sk: Skips, best: &mut [f32], b: &mut [i16]) {
    let n = star_states.len();
    for k in 1..=sk.max.min(n - 1) {
        for i in 0..n - k {
            let (from, to) = (star_states[i], star_states[i + k]);
            let Ok(dist) = i16::try_from(to - from) else {
                continue;
            };
            let cand = dp[from] - sk.cost * k as f32;
            if cand > best[to] {
                best[to] = cand;
                b[to] = dist;
            }
        }
    }
}

fn traceback(bp: &[i16], end: usize, s_len: usize, frames: usize) -> Vec<usize> {
    let mut path = vec![0usize; frames];
    let mut s = end;
    for t in (0..frames).rev() {
        path[t] = s;
        s = s.saturating_sub(bp[t * s_len + s] as usize);
    }
    path
}

fn spans(
    em: &impl Emissions,
    f0: usize,
    path: &[usize],
    ext: &[usize],
    targets: usize,
) -> Vec<Option<Span>> {
    let mut out = vec![None; targets];
    let mut t = 0;
    while t < path.len() {
        let state = path[t];
        let mut u = t;
        let mut prob = 0f32;
        while u < path.len() && path[u] == state {
            prob += em.row(f0 + u)[ext[state]].exp();
            u += 1;
        }
        if state % 2 == 1 {
            out[state / 2] = Some(Span {
                start: f0 + t,
                end: f0 + u,
                score: prob / (u - t) as f32,
            });
        }
        t = u;
    }
    out
}

#[cfg(test)]
mod tests;
