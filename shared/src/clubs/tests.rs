use super::*;

fn req(name: &str, description: Option<&str>) -> CreateClubRequest {
    CreateClubRequest {
        name: name.into(),
        description: description.map(Into::into),
        visibility: ClubVisibility::Private,
    }
}

#[test]
fn create_club_request_validate_accepts_a_name_at_the_limit() {
    assert!(req(&"a".repeat(CLUB_NAME_MAX_LEN), None).validate().is_ok());
}

#[test]
fn create_club_request_validate_rejects_a_blank_name() {
    assert!(req("   ", None).validate().is_err());
}

#[test]
fn create_club_request_validate_counts_characters_not_bytes() {
    assert!(req(&"é".repeat(CLUB_NAME_MAX_LEN), None).validate().is_ok());
    assert!(req(&"é".repeat(CLUB_NAME_MAX_LEN + 1), None)
        .validate()
        .is_err());
}

#[test]
fn create_club_request_validate_rejects_a_long_description() {
    let long = "a".repeat(CLUB_DESCRIPTION_MAX_LEN + 1);
    assert!(req("Club", Some(&long)).validate().is_err());
}

#[test]
fn update_club_request_validate_checks_only_the_fields_sent() {
    assert!(UpdateClubRequest::default().validate().is_ok());
    let blank = UpdateClubRequest {
        name: Some(" ".into()),
        ..Default::default()
    };
    assert!(blank.validate().is_err());
}

#[test]
fn create_club_request_defaults_to_private_when_visibility_is_left_out() {
    let parsed: CreateClubRequest = serde_json::from_str(r#"{"name":"Club"}"#).unwrap();
    assert_eq!(parsed.visibility, ClubVisibility::Private);
}

#[test]
fn club_visibility_from_db_reads_unknown_tokens_as_private() {
    assert_eq!(ClubVisibility::from_db("open"), ClubVisibility::Open);
    assert_eq!(ClubVisibility::from_db("bogus"), ClubVisibility::Private);
}

#[test]
fn club_member_flattens_the_person_into_its_own_keys() {
    let member = ClubMember {
        person: ClubPerson {
            user_id: 7,
            name: "Maya".into(),
            has_avatar: false,
        },
        is_owner: true,
        joined_at: 10,
    };
    let json = serde_json::to_value(&member).unwrap();
    assert_eq!(json["user_id"], 7);
    assert_eq!(json["name"], "Maya");
    assert_eq!(json["is_owner"], true);
}
