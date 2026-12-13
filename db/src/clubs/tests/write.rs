//! Club writes: create, edit, join, leave, remove, hand over and delete, with
//! one test per refusal each can give.

use omnibus_shared::{ClubRole, ClubVisibility, CreateClubRequest, UpdateClubRequest};

use super::*;

#[tokio::test]
async fn create_club_makes_the_creator_owner_and_sole_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    assert_eq!(club.summary.owner.user_id, owner.user_id);
    assert_eq!(club.summary.your_role, ClubRole::Owner);
    assert_eq!(club.summary.member_count, 1);
    assert_eq!(club.members.len(), 1);
    assert!(club.members[0].is_owner);
    let mine = list_my_clubs(&pool, owner).await.unwrap();
    assert_eq!(mine.len(), 1);
}

#[tokio::test]
async fn create_club_refuses_a_blank_name() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let req = CreateClubRequest {
        name: "   ".into(),
        ..Default::default()
    };
    assert!(matches!(
        create_club(&pool, owner, &req).await,
        Err(ClubError::Invalid(_))
    ));
    assert!(list_my_clubs(&pool, owner).await.unwrap().is_empty());
}

#[tokio::test]
async fn create_club_answers_disabled_while_clubs_are_off() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    turn_clubs_off(&pool).await;
    let req = CreateClubRequest {
        name: "Club".into(),
        ..Default::default()
    };
    assert!(matches!(
        create_club(&pool, owner, &req).await,
        Err(ClubError::Disabled)
    ));
}

#[tokio::test]
async fn update_club_changes_only_the_fields_sent() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    let req = UpdateClubRequest {
        visibility: Some(ClubVisibility::Open),
        ..Default::default()
    };
    let updated = update_club(&pool, owner, club.summary.id, &req)
        .await
        .unwrap();
    assert_eq!(updated.summary.visibility, ClubVisibility::Open);
    assert_eq!(updated.summary.name, "Sunday Readers");
    assert_eq!(updated.summary.description, "One book a month");
}

#[tokio::test]
async fn update_club_is_forbidden_to_a_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    let req = UpdateClubRequest {
        name: Some("Mine now".into()),
        ..Default::default()
    };
    assert!(matches!(
        update_club(&pool, member, id, &req).await,
        Err(ClubError::Forbidden)
    ));
}

#[tokio::test]
async fn update_club_refuses_a_blank_name() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    let req = UpdateClubRequest {
        name: Some("".into()),
        ..Default::default()
    };
    assert!(matches!(
        update_club(&pool, owner, club.summary.id, &req).await,
        Err(ClubError::Invalid(_))
    ));
}

#[tokio::test]
async fn join_club_makes_a_reader_a_member_of_an_open_club() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let joiner = reader(&pool, "joiner").await;
    let club = make_club(&pool, owner, ClubVisibility::Open).await;
    join_club(&pool, joiner, club.summary.id).await.unwrap();
    let access = resolve(&pool, joiner, club.summary.id).await.unwrap();
    assert_eq!(access.role, ClubRole::Member);
    // Joining again changes nothing.
    join_club(&pool, joiner, club.summary.id).await.unwrap();
    let club = get_club(&pool, owner, club.summary.id).await.unwrap();
    assert_eq!(club.summary.member_count, 2);
}

#[tokio::test]
async fn join_club_drops_the_joiners_pending_invitation() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let joiner = reader(&pool, "joiner").await;
    let club = make_club(&pool, owner, ClubVisibility::Open).await;
    invite(&pool, owner, club.summary.id, joiner.user_id)
        .await
        .unwrap();
    join_club(&pool, joiner, club.summary.id).await.unwrap();
    assert!(my_invitations(&pool, joiner).await.unwrap().is_empty());
}

#[tokio::test]
async fn join_club_refuses_a_private_club_to_an_invitee() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let guest = reader(&pool, "guest").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    invite(&pool, owner, club.summary.id, guest.user_id)
        .await
        .unwrap();
    assert!(matches!(
        join_club(&pool, guest, club.summary.id).await,
        Err(ClubError::Invalid(_))
    ));
}

#[tokio::test]
async fn join_club_answers_not_found_for_a_private_club_to_an_outsider() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let outsider = reader(&pool, "outsider").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    assert!(matches!(
        join_club(&pool, outsider, club.summary.id).await,
        Err(ClubError::NotFound("club"))
    ));
}

#[tokio::test]
async fn leave_club_removes_a_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    leave_club(&pool, member, id).await.unwrap();
    // A private club they left is gone from their view.
    assert!(matches!(
        get_club(&pool, member, id).await,
        Err(ClubError::NotFound("club"))
    ));
}

#[tokio::test]
async fn leave_club_refuses_the_owner() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    let err = leave_club(&pool, owner, club.summary.id).await.unwrap_err();
    assert!(matches!(&err, ClubError::Invalid(msg) if msg.contains("hand ownership")));
}

#[tokio::test]
async fn leave_club_answers_not_found_for_a_reader_outside_an_open_club() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let outsider = reader(&pool, "outsider").await;
    let club = make_club(&pool, owner, ClubVisibility::Open).await;
    assert!(matches!(
        leave_club(&pool, outsider, club.summary.id).await,
        Err(ClubError::NotFound("membership"))
    ));
}

#[tokio::test]
async fn remove_member_lets_an_outside_admin_moderate() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let boss = admin(&pool, "boss").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    remove_member(&pool, boss, id, member.user_id)
        .await
        .unwrap();
    let club = get_club(&pool, owner, id).await.unwrap();
    assert_eq!(club.summary.member_count, 1);
}

#[tokio::test]
async fn remove_member_is_forbidden_to_a_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let other = reader(&pool, "other").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Open).await;
    join_club(&pool, other, id).await.unwrap();
    assert!(matches!(
        remove_member(&pool, member, id, other.user_id).await,
        Err(ClubError::Forbidden)
    ));
    assert_eq!(get_club(&pool, owner, id).await.unwrap().members.len(), 3);
}

#[tokio::test]
async fn remove_member_refuses_to_remove_the_owner() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let boss = admin(&pool, "boss").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    assert!(matches!(
        remove_member(&pool, boss, club.summary.id, owner.user_id).await,
        Err(ClubError::Invalid(_))
    ));
}

#[tokio::test]
async fn remove_member_answers_not_found_for_a_non_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let stranger = reader(&pool, "stranger").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    assert!(matches!(
        remove_member(&pool, owner, club.summary.id, stranger.user_id).await,
        Err(ClubError::NotFound("member"))
    ));
}

#[tokio::test]
async fn transfer_ownership_keeps_the_former_owner_as_a_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    transfer_ownership(&pool, owner, id, member.user_id)
        .await
        .unwrap();
    let club = get_club(&pool, owner, id).await.unwrap();
    assert_eq!(club.summary.owner.user_id, member.user_id);
    assert_eq!(club.summary.your_role, ClubRole::Member);
    // The new owner is listed first.
    assert_eq!(club.members[0].person.user_id, member.user_id);
    leave_club(&pool, owner, id).await.unwrap();
}

#[tokio::test]
async fn transfer_ownership_refuses_a_non_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let stranger = reader(&pool, "stranger").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    assert!(matches!(
        transfer_ownership(&pool, owner, club.summary.id, stranger.user_id).await,
        Err(ClubError::Invalid(_))
    ));
}

#[tokio::test]
async fn transfer_ownership_is_forbidden_to_a_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    assert!(matches!(
        transfer_ownership(&pool, member, id, member.user_id).await,
        Err(ClubError::Forbidden)
    ));
}

#[tokio::test]
async fn delete_club_removes_its_members_and_invitations() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let guest = reader(&pool, "guest").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    invite(&pool, owner, id, guest.user_id).await.unwrap();
    delete_club(&pool, owner, id).await.unwrap();
    assert!(list_my_clubs(&pool, member).await.unwrap().is_empty());
    assert!(my_invitations(&pool, guest).await.unwrap().is_empty());
    let left = crate::test_support::count_rows(
        &pool,
        "SELECT (SELECT COUNT(*) FROM club_members) + (SELECT COUNT(*) FROM club_invitations)",
    )
    .await;
    assert_eq!(left, 0);
}

#[tokio::test]
async fn delete_club_is_forbidden_to_a_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    assert!(matches!(
        delete_club(&pool, member, id).await,
        Err(ClubError::Forbidden)
    ));
}

#[tokio::test]
async fn deleting_the_owners_account_hands_the_club_to_the_longest_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    let solo = make_club(&pool, owner, ClubVisibility::Private).await;
    crate::auth::delete_user(&pool, owner.user_id)
        .await
        .unwrap();
    let club = get_club(&pool, member, id).await.unwrap();
    assert_eq!(club.summary.owner.user_id, member.user_id);
    assert_eq!(club.summary.member_count, 1);
    // A club with no one else in it goes with its owner.
    let gone = crate::test_support::count_rows(
        &pool,
        &format!("SELECT COUNT(*) FROM clubs WHERE id = {}", solo.summary.id),
    )
    .await;
    assert_eq!(gone, 0);
}
