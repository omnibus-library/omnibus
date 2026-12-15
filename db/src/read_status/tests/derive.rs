//! `derive`, table-tested over every step of the `reading-status` derivation
//! rule and both tie cases, with no database.

use omnibus_shared::{ReadOutcome, ReadingStatus};

use super::super::derive::{derive, ReadFact};

fn read(id: i64, outcome: ReadOutcome, ended_at: Option<i64>) -> ReadFact {
    ReadFact {
        id,
        outcome,
        ended_at,
    }
}

const OPEN: ReadOutcome = ReadOutcome::Open;
const FIN: ReadOutcome = ReadOutcome::Finished;
const DNF: ReadOutcome = ReadOutcome::Dnf;

#[test]
fn derive_returns_unread_when_there_are_no_reads_and_no_choice() {
    assert_eq!(derive(&[], None), ReadingStatus::Unread);
}

#[test]
fn derive_returns_reading_when_a_read_is_open() {
    assert_eq!(derive(&[read(1, OPEN, None)], None), ReadingStatus::Reading);
}

#[test]
fn derive_returns_rereading_when_open_read_follows_a_finish() {
    let reads = [read(1, FIN, Some(10)), read(2, OPEN, None)];
    assert_eq!(derive(&reads, None), ReadingStatus::Rereading);
}

#[test]
fn derive_returns_rereading_when_the_finish_is_older_than_a_dnf() {
    let reads = [
        read(1, FIN, Some(10)),
        read(2, DNF, Some(20)),
        read(3, OPEN, None),
    ];
    assert_eq!(derive(&reads, None), ReadingStatus::Rereading);
}

#[test]
fn derive_returns_dnf_when_latest_read_ended_dnf() {
    let reads = [read(1, FIN, Some(10)), read(2, DNF, Some(20))];
    assert_eq!(derive(&reads, None), ReadingStatus::Dnf);
}

#[test]
fn derive_returns_finished_when_latest_read_finished() {
    let reads = [read(1, DNF, Some(10)), read(2, FIN, Some(20))];
    assert_eq!(derive(&reads, None), ReadingStatus::Finished);
}

#[test]
fn derive_returns_chosen_unread_when_chosen_after_the_latest_close() {
    let reads = [read(1, FIN, Some(10))];
    assert_eq!(
        derive(&reads, Some((ReadingStatus::Unread, 20))),
        ReadingStatus::Unread
    );
}

#[test]
fn derive_returns_chosen_want_to_read_when_no_reads_remain() {
    assert_eq!(
        derive(&[], Some((ReadingStatus::WantToRead, 5))),
        ReadingStatus::WantToRead
    );
}

#[test]
fn derive_ignores_a_choice_older_than_the_latest_close() {
    let reads = [read(1, FIN, Some(20))];
    assert_eq!(
        derive(&reads, Some((ReadingStatus::WantToRead, 10))),
        ReadingStatus::Finished
    );
}

#[test]
fn derive_lets_a_choice_win_a_same_second_tie() {
    let reads = [read(1, DNF, Some(20))];
    assert_eq!(
        derive(&reads, Some((ReadingStatus::Unread, 20))),
        ReadingStatus::Unread
    );
}

#[test]
fn derive_lets_an_open_read_outrank_a_newer_choice() {
    let reads = [read(1, OPEN, None)];
    assert_eq!(
        derive(&reads, Some((ReadingStatus::Unread, 99))),
        ReadingStatus::Reading
    );
}

#[test]
fn derive_orders_an_undated_close_before_dated_ones() {
    // The undated finish has the higher id but sorts lowest, so the dated DNF is latest.
    let reads = [read(1, DNF, Some(10)), read(2, FIN, None)];
    assert_eq!(derive(&reads, None), ReadingStatus::Dnf);
    // And a choice made at any time beats an undated latest close.
    let undated = [read(1, FIN, None)];
    assert_eq!(
        derive(&undated, Some((ReadingStatus::Unread, 0))),
        ReadingStatus::Unread
    );
}
