use super::*;

#[test]
fn set_audience_validate_requires_a_club_for_a_club_audience() {
    let club = SetAudience {
        audience: NoteAudience::Club,
        club_ids: vec![],
    };
    assert!(club.validate().is_err());
    assert!(SetAudience::default().validate().is_ok());
}

#[test]
fn set_audience_validate_caps_the_distinct_clubs() {
    let mut club = SetAudience {
        audience: NoteAudience::Club,
        club_ids: (0..MAX_AUDIENCE_CLUBS as i64).chain([0, 1]).collect(),
    };
    assert!(club.validate().is_ok());
    club.club_ids.push(MAX_AUDIENCE_CLUBS as i64);
    assert!(club.validate().is_err());
}

#[test]
fn set_audience_clubs_dedupes_a_club_audience_and_drops_clubs_from_the_others() {
    let club = SetAudience {
        audience: NoteAudience::Club,
        club_ids: vec![7, 3, 7],
    };
    assert_eq!(club.clubs(), vec![3, 7]);
    let everyone = SetAudience {
        audience: NoteAudience::Everyone,
        club_ids: vec![7],
    };
    assert!(everyone.validate().is_ok());
    assert!(everyone.clubs().is_empty());
}

#[test]
fn set_audience_reads_club_ids_and_defaults_them_to_empty() {
    let two: SetAudience = serde_json::from_str(r#"{"audience":"club","club_ids":[1,2]}"#).unwrap();
    assert_eq!(two.club_ids, vec![1, 2]);
    let bare: SetAudience = serde_json::from_str(r#"{"audience":"everyone"}"#).unwrap();
    assert!(bare.club_ids.is_empty());
}

#[test]
fn bulk_set_audience_validate_rejects_an_empty_or_oversized_list() {
    let mut bulk = BulkSetAudience {
        highlight_ids: vec![],
        audience: NoteAudience::Everyone,
        club_ids: vec![],
    };
    assert!(bulk.validate().is_err());
    bulk.highlight_ids = vec![1; MAX_AUDIENCE_HIGHLIGHTS + 1];
    assert!(bulk.validate().is_err());
    bulk.highlight_ids = vec![1];
    assert!(bulk.validate().is_ok());
}

#[test]
fn note_audience_from_db_reads_unknown_tokens_as_private() {
    assert_eq!(NoteAudience::from_db("club"), NoteAudience::Club);
    assert_eq!(NoteAudience::from_db("nope"), NoteAudience::Private);
}

#[test]
fn quoted_note_request_validate_rejects_a_blank_quote_or_note() {
    let mut req = QuotedNoteRequest {
        spine_index: 0,
        quote: " ".into(),
        note: "n".into(),
        color: None,
        audience: NoteAudience::Private,
        club_ids: vec![],
    };
    assert!(req.validate().is_err());
    req.quote = "quote".into();
    assert!(req.validate().is_ok());
    req.note = "".into();
    assert!(req.validate().is_err());
}

#[test]
fn quoted_note_request_validate_rejects_a_note_longer_than_a_highlight_note_may_be() {
    let mut req = QuotedNoteRequest {
        spine_index: 0,
        quote: "quote".into(),
        note: "n".repeat(crate::UpdateHighlightNote::NOTE_MAX_LEN),
        color: None,
        audience: NoteAudience::Private,
        club_ids: vec![],
    };
    assert!(req.validate().is_ok());
    req.note.push('n');
    assert!(req.validate().is_err());
}
