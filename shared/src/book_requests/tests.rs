use crate::metadata_lookup::MetadataProvider;

use super::*;

#[test]
fn request_state_and_stuck_reason_round_trip_their_tokens() {
    assert_eq!(RequestState::from_db("ready"), Some(RequestState::Ready));
    assert_eq!(RequestState::Ready.as_str(), "ready");
    assert_eq!(
        StuckReason::from_db("couldnt_add"),
        Some(StuckReason::CouldntAdd)
    );
    assert_eq!(StuckReason::CouldntAdd.as_str(), "couldnt_add");
}

fn start_from(kind: RequestKind, title: &str) -> StartRequestFromMeta {
    StartRequestFromMeta {
        kind,
        meta: ExternalBookMeta {
            isbn13: Some("9781635575637".into()),
            title: title.into(),
            authors: vec!["Susanna Clarke".into()],
            year: None,
            pages: None,
            publisher: None,
            description: None,
            cover_url: None,
            series: None,
            first_publish_year: None,
            format: None,
            source: MetadataProvider::OpenLibrary,
        },
    }
}

#[test]
fn start_request_from_meta_accepts_an_ebook_of_a_small_record() {
    assert_eq!(
        start_from(RequestKind::Ebook, "Piranesi").validate(),
        Ok(())
    );
}

#[test]
fn start_request_from_meta_rejects_a_field_of_meta_over_its_cap() {
    let long = "x".repeat(ExternalBookMeta::TITLE_MAX_LEN + 1);
    assert_eq!(
        start_from(RequestKind::Ebook, &long).validate(),
        Err("title exceeds 500 characters".into())
    );
}

#[test]
fn release_protocol_round_trips_its_tokens_and_knows_no_other() {
    assert_eq!(
        ReleaseProtocol::parse("usenet"),
        Some(ReleaseProtocol::Usenet)
    );
    assert_eq!(ReleaseProtocol::Torrent.as_str(), "torrent");
    assert_eq!(ReleaseProtocol::parse("unknown"), None);
}

mod request_summary_query {
    use super::*;

    #[test]
    fn decodes_to_mine_when_scope_is_left_out() {
        let query: RequestSummaryQuery = serde_json::from_str("{}").unwrap();

        assert_eq!(query.scope, RequestScope::Mine);
    }

    #[test]
    fn rejects_a_scope_that_isnt_mine_or_everyone() {
        let decoded = serde_json::from_str::<RequestSummaryQuery>(r#"{"scope":"household"}"#);

        assert!(decoded.is_err());
    }
}

#[test]
fn request_summary_names_one_field_per_request_state() {
    let summary = RequestSummary {
        looking: 1,
        choose: 2,
        chosen: 3,
        on_its_way: 4,
        ready: 5,
        stuck: 6,
        cancelled: 7,
    };

    assert_eq!(
        serde_json::to_value(summary).unwrap(),
        serde_json::json!({
            "looking": 1, "choose": 2, "chosen": 3, "on_its_way": 4,
            "ready": 5, "stuck": 6, "cancelled": 7,
        })
    );
}
