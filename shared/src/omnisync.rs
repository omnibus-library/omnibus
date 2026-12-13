//! Omnisync types shared across crates: `protocol`, the manifest and output
//! lines the worker and the `omnisync` aligner exchange, and the bars a run's
//! shares are judged against, with the judgement itself, so the aligner's eval
//! and the worker that stores a run give the same verdict and reason.

pub mod protocol;

/// Text matched at or above which a map is matched word by word. A run that
/// passes below it is used as an abridged map.
pub const OMNISYNC_COVERAGE_FLOOR: f64 = 0.9;

/// The least text matched a run may have and be used.
pub const OMNISYNC_TEXT_MATCHED_MIN: f64 = 0.5;

/// The least audio matched a run may have and be used.
pub const OMNISYNC_AUDIO_MATCHED_MIN: f64 = 0.8;

/// Audio matched counts the timeline in stretches this long, in seconds.
pub const OMNISYNC_AUDIO_STRETCH_SECONDS: f64 = 30.0;

/// The most of the body words an unnarrated tail may hold and be left out of
/// text matched. Past it the recording stops early, and the run fails.
pub const OMNISYNC_UNNARRATED_TAIL_MAX: f64 = 0.15;

/// How a run that passes may be used.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum OmnisyncFit {
    WordByWord,
    /// Under the coverage floor: used as an abridged map.
    Abridged,
}

/// Judge a run by its text matched, audio matched and unnarrated tail, each
/// from 0 to 1: how its map may be used, or `Err` with the reason a reader
/// sees. When more than one share falls short, text wins, then audio, then the tail.
pub fn judge_run(text: f64, audio: f64, tail: f64) -> Result<OmnisyncFit, String> {
    if text < OMNISYNC_TEXT_MATCHED_MIN {
        return Err(format!("only {}% of the text lined up", percent(text)));
    }
    if audio < OMNISYNC_AUDIO_MATCHED_MIN {
        return Err(format!("only {}% of the audio lined up", percent(audio)));
    }
    if tail > OMNISYNC_UNNARRATED_TAIL_MAX {
        // Where the audio ends: the share of the body words before the tail.
        return Err(format!(
            "the audio ends at {}% of the text",
            percent(1.0 - tail)
        ));
    }
    Ok(if text >= OMNISYNC_COVERAGE_FLOOR {
        OmnisyncFit::WordByWord
    } else {
        OmnisyncFit::Abridged
    })
}

/// Whole percent, rounded down; the nudge keeps 0.29 from reading 28.
fn percent(share: f64) -> i64 {
    (share * 100.0 + 1e-9).floor() as i64
}

#[cfg(test)]
mod tests;
