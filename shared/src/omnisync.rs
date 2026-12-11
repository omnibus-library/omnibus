//! Omnisync types shared across crates. For now only `protocol`: the
//! manifest and output lines the worker and the `omnisync` aligner exchange.

pub mod protocol;

/// The coverage a generation must reach, as a share of the ebook's narrated words.
/// Below it the run fails and nothing from it is used.
pub const OMNISYNC_COVERAGE_FLOOR: f64 = 0.9;
