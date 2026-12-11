//! Club reads: the caller's clubs, the open clubs to browse, one club as an
//! invitee previews it, and the readers a member could invite.

use omnibus_shared::ClubVisibility;

use super::*;

#[tokio::test]
async fn list_open_clubs_hides_private_clubs_and_the_callers_own() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let browser = reader(&pool, "browser").await;
    let open = make_club(&pool, owner, ClubVisibility::Open).await;
    make_club(&pool, owner, ClubVisibility::Private).await;
    let listed = list_open_clubs(&pool, browser).await.unwrap();
    assert_eq!(listed.len(), 1);
    assert_eq!(listed[0].id, open.summary.id);
    assert!(list_open_clubs(&pool, owner).await.unwrap().is_empty());
}

#[tokio::test]
async fn list_open_clubs_answers_disabled_while_clubs_are_off() {
    let pool = pool().await;
    let browser = reader(&pool, "browser").await;
    turn_clubs_off(&pool).await;
    assert!(matches!(
        list_open_clubs(&pool, browser).await,
        Err(ClubError::Disabled)
    ));
    assert!(matches!(
        list_my_clubs(&pool, browser).await,
        Err(ClubError::Disabled)
    ));
}

#[tokio::test]
async fn list_my_clubs_propagates_a_db_error_when_the_pool_is_closed() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    pool.close().await;
    assert!(matches!(
        list_my_clubs(&pool, owner).await,
        Err(ClubError::Sqlx(_))
    ));
}

#[tokio::test]
async fn get_club_shows_an_invitee_the_members_but_not_the_pending_invitations() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let guest = reader(&pool, "guest").await;
    let other = reader(&pool, "other").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    invite(&pool, owner, club.summary.id, guest.user_id)
        .await
        .unwrap();
    invite(&pool, owner, club.summary.id, other.user_id)
        .await
        .unwrap();
    let preview = get_club(&pool, guest, club.summary.id).await.unwrap();
    assert_eq!(preview.summary.name, "Sunday Readers");
    assert_eq!(preview.members.len(), 1);
    assert!(preview.invitations.is_empty());
}

#[tokio::test]
async fn get_club_answers_not_found_for_an_outsider_on_a_private_club() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let outsider = reader(&pool, "outsider").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    assert!(matches!(
        get_club(&pool, outsider, club.summary.id).await,
        Err(ClubError::NotFound("club"))
    ));
}

#[tokio::test]
async fn invitable_users_lists_readers_outside_the_club_matching_the_query() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "maya").await;
    let invited = reader(&pool, "mara").await;
    reader(&pool, "mallory").await;
    reader(&pool, "theo").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    invite(&pool, owner, id, invited.user_id).await.unwrap();
    let found = invitable_users(&pool, owner, id, Some("MA")).await.unwrap();
    let names: Vec<_> = found.iter().map(|p| p.name.as_str()).collect();
    assert_eq!(names, ["mallory"]);
    let everyone = invitable_users(&pool, owner, id, None).await.unwrap();
    assert_eq!(everyone.len(), 2);
}

#[tokio::test]
async fn invitable_users_finds_reader_by_accented_name_when_typed_with_or_without_accents() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let elise = reader(&pool, "reader2").await;
    sqlx::query("UPDATE users SET display_name = 'Élise' WHERE id = ?")
        .bind(elise.user_id)
        .execute(&pool)
        .await
        .unwrap();
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    for q in ["Élise", "élise", "elise"] {
        let found = invitable_users(&pool, owner, club.summary.id, Some(q))
            .await
            .unwrap();
        let names: Vec<_> = found.iter().map(|p| p.name.as_str()).collect();
        assert_eq!(names, ["Élise"], "query {q:?}");
    }
}

#[tokio::test]
async fn invitable_users_sorts_accented_names_among_plain_names_when_query_is_empty() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    for i in 1..=21 {
        reader(&pool, &format!("zed{i:02}")).await;
    }
    let elise = reader(&pool, "reader-e").await;
    sqlx::query("UPDATE users SET display_name = 'Élise' WHERE id = ?")
        .bind(elise.user_id)
        .execute(&pool)
        .await
        .unwrap();
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    let found = invitable_users(&pool, owner, club.summary.id, None)
        .await
        .unwrap();
    assert_eq!(found.len(), 20);
    assert_eq!(found[0].name, "Élise");
    assert_eq!(found[1].name, "zed01");
}

#[tokio::test]
async fn invitable_users_treats_like_wildcards_as_text() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    reader(&pool, "theo").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    let found = invitable_users(&pool, owner, club.summary.id, Some("%"))
        .await
        .unwrap();
    assert!(found.is_empty());
}

#[tokio::test]
async fn invitable_users_is_forbidden_to_an_invitee() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let guest = reader(&pool, "guest").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    invite(&pool, owner, club.summary.id, guest.user_id)
        .await
        .unwrap();
    assert!(matches!(
        invitable_users(&pool, guest, club.summary.id, None).await,
        Err(ClubError::Forbidden)
    ));
}
