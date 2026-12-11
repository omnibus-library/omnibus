//! Invitations: invite, accept, decline, cancel and the invitee's list, with
//! each refusal.

use omnibus_shared::{ClubRole, ClubVisibility};

use super::*;

#[tokio::test]
async fn invite_lists_the_invitation_for_the_invitee_with_its_inviter() {
    let pool = pool().await;
    let owner = reader(&pool, "theo").await;
    let guest = reader(&pool, "guest").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    invite(&pool, owner, club.summary.id, guest.user_id)
        .await
        .unwrap();
    let mine = my_invitations(&pool, guest).await.unwrap();
    assert_eq!(mine.len(), 1);
    assert_eq!(mine[0].club.id, club.summary.id);
    assert_eq!(mine[0].club.your_role, ClubRole::Invitee);
    assert_eq!(mine[0].invited_by.as_ref().unwrap().name, "theo");
    // Members see it pending; it doesn't make the guest a member.
    let club = get_club(&pool, owner, club.summary.id).await.unwrap();
    assert_eq!(club.invitations.len(), 1);
    assert_eq!(club.summary.member_count, 1);
}

#[tokio::test]
async fn invite_lets_any_member_invite() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let guest = reader(&pool, "guest").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    invite(&pool, member, id, guest.user_id).await.unwrap();
    assert_eq!(my_invitations(&pool, guest).await.unwrap().len(), 1);
}

#[tokio::test]
async fn invite_refuses_a_duplicate_invitation() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let guest = reader(&pool, "guest").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    invite(&pool, owner, club.summary.id, guest.user_id)
        .await
        .unwrap();
    assert!(matches!(
        invite(&pool, owner, club.summary.id, guest.user_id).await,
        Err(ClubError::Invalid(_))
    ));
    assert_eq!(my_invitations(&pool, guest).await.unwrap().len(), 1);
}

#[tokio::test]
async fn invite_refuses_someone_already_in_the_club() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    assert!(matches!(
        invite(&pool, owner, id, member.user_id).await,
        Err(ClubError::Invalid(_))
    ));
}

#[tokio::test]
async fn invite_answers_not_found_for_an_unknown_reader() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    assert!(matches!(
        invite(&pool, owner, club.summary.id, 9999).await,
        Err(ClubError::NotFound("reader"))
    ));
}

#[tokio::test]
async fn invite_is_forbidden_to_an_outsider_of_an_open_club() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let outsider = reader(&pool, "outsider").await;
    let guest = reader(&pool, "guest").await;
    let club = make_club(&pool, owner, ClubVisibility::Open).await;
    assert!(matches!(
        invite(&pool, outsider, club.summary.id, guest.user_id).await,
        Err(ClubError::Forbidden)
    ));
}

#[tokio::test]
async fn answer_invitation_accepting_makes_the_invitee_a_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let guest = reader(&pool, "guest").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    invite(&pool, owner, club.summary.id, guest.user_id)
        .await
        .unwrap();
    answer_invitation(&pool, guest, club.summary.id, true)
        .await
        .unwrap();
    assert_eq!(
        resolve(&pool, guest, club.summary.id).await.unwrap().role,
        ClubRole::Member
    );
    assert!(my_invitations(&pool, guest).await.unwrap().is_empty());
}

#[tokio::test]
async fn answer_invitation_declining_removes_it_without_joining() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let guest = reader(&pool, "guest").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    invite(&pool, owner, club.summary.id, guest.user_id)
        .await
        .unwrap();
    answer_invitation(&pool, guest, club.summary.id, false)
        .await
        .unwrap();
    assert!(my_invitations(&pool, guest).await.unwrap().is_empty());
    assert!(matches!(
        resolve(&pool, guest, club.summary.id).await,
        Err(ClubError::NotFound("club"))
    ));
}

#[tokio::test]
async fn answer_invitation_answers_not_found_without_an_invitation() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let stranger = reader(&pool, "stranger").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    assert!(matches!(
        answer_invitation(&pool, stranger, club.summary.id, true).await,
        Err(ClubError::NotFound("invitation"))
    ));
}

#[tokio::test]
async fn answer_invitation_answers_disabled_while_clubs_are_off() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let guest = reader(&pool, "guest").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    invite(&pool, owner, club.summary.id, guest.user_id)
        .await
        .unwrap();
    turn_clubs_off(&pool).await;
    assert!(matches!(
        answer_invitation(&pool, guest, club.summary.id, true).await,
        Err(ClubError::Disabled)
    ));
    assert!(matches!(
        my_invitations(&pool, guest).await,
        Err(ClubError::Disabled)
    ));
}

#[tokio::test]
async fn cancel_invitation_lets_the_inviter_withdraw_it() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let guest = reader(&pool, "guest").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    invite(&pool, member, id, guest.user_id).await.unwrap();
    cancel_invitation(&pool, member, id, guest.user_id)
        .await
        .unwrap();
    assert!(my_invitations(&pool, guest).await.unwrap().is_empty());
}

#[tokio::test]
async fn cancel_invitation_is_forbidden_to_a_member_who_didnt_send_it() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let guest = reader(&pool, "guest").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    invite(&pool, owner, id, guest.user_id).await.unwrap();
    assert!(matches!(
        cancel_invitation(&pool, member, id, guest.user_id).await,
        Err(ClubError::Forbidden)
    ));
    // The owner may cancel anyone's.
    cancel_invitation(&pool, owner, id, guest.user_id)
        .await
        .unwrap();
}

#[tokio::test]
async fn cancel_invitation_answers_not_found_when_none_is_pending() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    assert!(matches!(
        cancel_invitation(&pool, owner, club.summary.id, 9999).await,
        Err(ClubError::NotFound("invitation"))
    ));
}
