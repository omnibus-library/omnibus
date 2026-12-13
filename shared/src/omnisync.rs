//! Omnisync types shared across crates. For now only `protocol`: the
//! manifest and output lines the worker and the `omnisync` aligner exchange,
//! and the bars a run's shares are judged against.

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
