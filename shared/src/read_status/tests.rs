//! Serde, token round-trip, legacy mapping and validation tests for the read-status
//! wire types.

use super::*;

#[test]
fn read_status_round_trips_through_str_tokens() {
    for s in [
        ReadStatus::Unread,
        ReadStatus::Reading,
        ReadStatus::Finished,
    ] {
        assert_eq!(ReadStatus::from_str(s.as_str()), Some(s));
    }
}

#[test]
fn from_str_rejects_unknown_token() {
    assert_eq!(ReadStatus::from_str("done"), None);
}

#[test]
fn from_db_defaults_unknown_to_unread() {
    assert_eq!(ReadStatus::from_db("garbage"), ReadStatus::Unread);
    assert_eq!(ReadStatus::from_db("finished"), ReadStatus::Finished);
}

#[test]
fn default_read_status_is_unread() {
    assert_eq!(ReadStatus::default(), ReadStatus::Unread);
}

#[test]
fn set_read_status_serializes_status_as_lowercase() {
    let json = serde_json::to_string(&SetReadStatus::legacy("abc", ReadStatus::Finished)).unwrap();
    assert!(json.contains("\"finished\""), "json was {json}");
}

#[test]
fn set_read_status_validate_rejects_blank_uuid() {
    let req = SetReadStatus::legacy("   ", ReadStatus::Reading);
    assert!(req.validate().is_err());
}

#[test]
fn set_read_status_validate_accepts_nonblank_uuid() {
    let req = SetReadStatus::legacy("book-1", ReadStatus::Reading);
    assert!(req.validate().is_ok());
}

#[test]
fn set_read_status_validate_rejects_an_oversized_uuid() {
    let req = SetReadStatus::legacy(
        "u".repeat(crate::BOOK_UUID_MAX_LEN + 1),
        ReadStatus::Reading,
    );
    let err = req
        .validate()
        .expect_err("oversized book_uuid must be rejected");
    assert!(err.contains("bytes"), "got: {err}");
}

#[test]
fn record_omits_null_finished_at_from_wire() {
    let json = serde_json::to_string(&ReadStatusRecord {
        book_uuid: "abc".into(),
        status: ReadStatus::Reading,
        reading_status: ReadingStatus::Reading,
        updated_at: 10,
        updated_at_iso: None,
        finished_at: None,
        started_at: None,
        stopped_at: None,
        read_count: 1,
        has_finished_read: false,
        chosen: None,
        chosen_at: None,
    })
    .unwrap();
    assert!(!json.contains("finished_at"), "json was {json}");
}

#[test]
fn reading_status_maps_every_variant_to_legacy_status() {
    let mapped: Vec<(ReadingStatus, ReadStatus)> = ReadingStatus::ALL
        .into_iter()
        .map(|s| (s, ReadStatus::from(s)))
        .collect();
    assert_eq!(
        mapped,
        vec![
            (ReadingStatus::Unread, ReadStatus::Unread),
            (ReadingStatus::WantToRead, ReadStatus::Unread),
            (ReadingStatus::Reading, ReadStatus::Reading),
            (ReadingStatus::Rereading, ReadStatus::Reading),
            (ReadingStatus::Finished, ReadStatus::Finished),
            (ReadingStatus::Dnf, ReadStatus::Reading),
        ]
    );
}

#[test]
fn reading_status_round_trips_through_snake_case_tokens() {
    for s in ReadingStatus::ALL {
        assert_eq!(ReadingStatus::from_str(s.as_str()), Some(s));
        let json = serde_json::to_string(&s).unwrap();
        assert_eq!(json, format!("\"{}\"", s.as_str()));
    }
}

#[test]
fn read_status_from_db_maps_new_tokens_to_legacy() {
    assert_eq!(ReadStatus::from_db("want_to_read"), ReadStatus::Unread);
    assert_eq!(ReadStatus::from_db("rereading"), ReadStatus::Reading);
    assert_eq!(ReadStatus::from_db("dnf"), ReadStatus::Reading);
}

#[test]
fn set_read_status_decodes_a_body_with_only_status() {
    let body: SetReadStatus =
        serde_json::from_str(r#"{"book_uuid":"b","status":"finished"}"#).unwrap();
    assert!(body.validate().is_ok());
    assert_eq!(body.resolved(), ReadingStatus::Finished);
}

#[test]
fn set_read_status_prefers_reading_status_when_both_are_sent() {
    let body: SetReadStatus = serde_json::from_str(
        r#"{"book_uuid":"b","status":"unread","reading_status":"want_to_read"}"#,
    )
    .unwrap();
    assert_eq!(body.resolved(), ReadingStatus::WantToRead);
}

#[test]
fn set_read_status_validate_rejects_a_body_with_neither_status() {
    let body: SetReadStatus = serde_json::from_str(r#"{"book_uuid":"b"}"#).unwrap();
    let err = body.validate().expect_err("neither field must be rejected");
    assert!(err.contains("status"), "got: {err}");
}

#[test]
fn set_read_status_validate_rejects_a_blank_read_client_id() {
    let mut body = SetReadStatus::new("b", ReadingStatus::Reading);
    body.read_client_id = Some("  ".into());
    assert!(body.validate().is_err());
    body.read_client_id = Some("h".repeat(READ_CLIENT_ID_MAX_LEN + 1));
    assert!(body.validate().is_err());
    body.read_client_id = Some("handle-1".into());
    assert!(body.validate().is_ok());
}

#[test]
fn set_read_status_validate_rejects_a_negative_at() {
    let mut body = SetReadStatus::new("b", ReadingStatus::Finished);
    body.at = Some(-1);
    assert!(body.validate().is_err());
}

#[test]
fn read_outcome_from_db_reads_null_as_open() {
    assert_eq!(ReadOutcome::from_db(None), ReadOutcome::Open);
    assert_eq!(
        ReadOutcome::from_db(Some("finished")),
        ReadOutcome::Finished
    );
    assert_eq!(ReadOutcome::from_db(Some("dnf")), ReadOutcome::Dnf);
}

#[test]
fn reading_attempt_with_iso_fills_known_times_only() {
    let read = ReadingAttempt {
        id: 1,
        client_id: None,
        number: 1,
        started_at: Some(0),
        ended_at: None,
        outcome: ReadOutcome::Open,
        furthest_percent: None,
        seconds: 0,
        origin: ReadOrigin::from_db("web"),
        started_at_iso: None,
        ended_at_iso: None,
    }
    .with_iso();
    assert_eq!(read.started_at_iso.as_deref(), Some("1970-01-01T00:00:00Z"));
    assert_eq!(read.ended_at_iso, None);
    assert_eq!(read.origin, ReadOrigin::Web);
}
