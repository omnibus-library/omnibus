use super::*;

#[test]
fn judge_run_passes_word_by_word_at_ninety_percent_text() {
    assert_eq!(judge_run(0.9, 0.95, 0.0), Ok(OmnisyncFit::WordByWord));
}

#[test]
fn judge_run_passes_an_abridged_run_under_ninety_percent_text() {
    assert_eq!(judge_run(0.64, 0.99, 0.0), Ok(OmnisyncFit::Abridged));
}

#[test]
fn judge_run_fails_when_text_matched_is_under_half() {
    assert_eq!(
        judge_run(0.41, 0.2, 0.3),
        Err("only 41% of the text lined up".into())
    );
}

#[test]
fn judge_run_fails_when_audio_matched_is_under_eighty_percent() {
    assert_eq!(
        judge_run(0.7, 0.6, 0.3),
        Err("only 60% of the audio lined up".into())
    );
}

#[test]
fn judge_run_fails_when_the_audio_stops_early() {
    assert_eq!(
        judge_run(0.95, 0.9, 0.2),
        Err("the audio ends at 80% of the text".into())
    );
}

#[test]
fn judge_run_rounds_shares_down_without_losing_a_whole_percent() {
    assert_eq!(
        judge_run(0.29, 1.0, 0.0),
        Err("only 29% of the text lined up".into())
    );
}
