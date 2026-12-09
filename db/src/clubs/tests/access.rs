//! The access resolver: each role, the private-club-as-not-found rule, the
//! admin override and the switch.

use omnibus_shared::{ClubRole, ClubVisibility};

use super::*;

#[tokio::test]
async fn resolve_gives_the_owner_the_owner_role() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    let access = resolve(&pool, owner, club.summary.id).await.unwrap();
    assert_eq!(access.role, ClubRole::Owner);
    assert!(access.can_manage());
    assert!(access.is_member());
}

#[tokio::test]
async fn resolve_gives_a_member_the_member_role_without_owner_powers() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    let access = resolve(&pool, member, id).await.unwrap();
    assert_eq!(access.role, ClubRole::Member);
    assert!(!access.can_manage());
    assert!(matches!(access.require_manage(), Err(ClubError::Forbidden)));
}

#[tokio::test]
async fn resolve_lets_an_invitee_see_a_private_club() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let guest = reader(&pool, "guest").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    invite(&pool, owner, club.summary.id, guest.user_id)
        .await
        .unwrap();
    let access = resolve(&pool, guest, club.summary.id).await.unwrap();
    assert_eq!(access.role, ClubRole::Invitee);
    assert!(!access.is_member());
}

#[tokio::test]
async fn resolve_gives_an_outside_admin_the_owner_powers() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let boss = admin(&pool, "boss").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    let access = resolve(&pool, boss, club.summary.id).await.unwrap();
    assert_eq!(access.role, ClubRole::Admin);
    assert!(access.can_manage());
}

#[tokio::test]
async fn resolve_answers_not_found_for_an_outsider_on_a_private_club() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let outsider = reader(&pool, "outsider").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    let probe = resolve(&pool, outsider, club.summary.id).await.unwrap_err();
    let missing = resolve(&pool, outsider, 9999).await.unwrap_err();
    // Indistinguishable from a club that doesn't exist.
    assert_eq!(probe.to_string(), missing.to_string());
    assert!(matches!(probe, ClubError::NotFound("club")));
}

#[tokio::test]
async fn resolve_lets_an_outsider_see_an_open_club_with_no_role() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let outsider = reader(&pool, "outsider").await;
    let club = make_club(&pool, owner, ClubVisibility::Open).await;
    let access = resolve(&pool, outsider, club.summary.id).await.unwrap();
    assert_eq!(access.role, ClubRole::None);
    assert!(matches!(
        access.require_member_or_admin(),
        Err(ClubError::Forbidden)
    ));
}

#[tokio::test]
async fn resolve_answers_disabled_while_clubs_are_off() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let club = make_club(&pool, owner, ClubVisibility::Open).await;
    turn_clubs_off(&pool).await;
    assert!(matches!(
        resolve(&pool, owner, club.summary.id).await,
        Err(ClubError::Disabled)
    ));
}

#[tokio::test]
async fn resolve_propagates_a_db_error_when_the_pool_is_closed() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    pool.close().await;
    assert!(matches!(
        resolve(&pool, owner, 1).await,
        Err(ClubError::Sqlx(_))
    ));
}
