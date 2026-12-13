//! Integration tests for the club REST handlers: the HTTP contract, the status
//! each typed error maps to, the private-club probe, the `clubs_disabled`
//! answer and the admin switch. Club rules themselves are covered by the db
//! suite.

use axum::{extract::State, http::StatusCode};
use omnibus_shared::{Club, ClubInvitation, ClubPerson, ClubRole, ClubSummary, ClubsStatus};
use serde_json::json;
use tower::ServiceExt;

use super::list_my_clubs;
use crate::auth::test_support::fake_auth_user;
use crate::backend::test_support::*;

async fn create(app: &axum::Router, token: &str, visibility: &str) -> Club {
    let res = app
        .clone()
        .oneshot(request(
            "POST",
            "/api/clubs",
            Some(token),
            Some(json!({"name": "Sunday Readers", "visibility": visibility})),
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::CREATED);
    body_json(res).await
}

async fn send(
    app: &axum::Router,
    method: &str,
    uri: &str,
    token: &str,
    body: Option<serde_json::Value>,
) -> axum::response::Response {
    app.clone()
        .oneshot(request(method, uri, Some(token), body))
        .await
        .unwrap()
}

#[tokio::test]
async fn create_club_answers_201_with_the_caller_as_owner() {
    let (app, _, pool) = fixture().await;
    let (owner_id, owner) = reader(&pool, "owner").await;
    let club = create(&app, &owner, "private").await;
    assert_eq!(club.summary.owner.user_id, owner_id);
    assert_eq!(club.summary.your_role, ClubRole::Owner);

    let res = send(&app, "GET", "/api/clubs", &owner, None).await;
    assert_eq!(res.status(), StatusCode::OK);
    let mine: Vec<ClubSummary> = body_json(res).await;
    assert_eq!(mine.len(), 1);
}

#[tokio::test]
async fn create_club_answers_400_for_a_blank_name() {
    let (app, _, pool) = fixture().await;
    let (_, owner) = reader(&pool, "owner").await;
    let res = send(
        &app,
        "POST",
        "/api/clubs",
        &owner,
        Some(json!({"name": " "})),
    )
    .await;
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}

#[tokio::test]
async fn get_club_answers_404_for_a_private_club_to_an_outsider() {
    let (app, _, pool) = fixture().await;
    let (_, owner) = reader(&pool, "owner").await;
    let (_, outsider) = reader(&pool, "outsider").await;
    let club = create(&app, &owner, "private").await;
    let probe = send(
        &app,
        "GET",
        &format!("/api/clubs/{}", club.summary.id),
        &outsider,
        None,
    )
    .await;
    let missing = send(&app, "GET", "/api/clubs/9999", &outsider, None).await;
    assert_eq!(probe.status(), StatusCode::NOT_FOUND);
    assert_eq!(missing.status(), StatusCode::NOT_FOUND);
    assert_eq!(body_text(probe).await, body_text(missing).await);
}

#[tokio::test]
async fn browse_clubs_lists_open_clubs_and_join_makes_a_member() {
    let (app, _, pool) = fixture().await;
    let (_, owner) = reader(&pool, "owner").await;
    let (_, joiner) = reader(&pool, "joiner").await;
    let club = create(&app, &owner, "open").await;
    create(&app, &owner, "private").await;

    let res = send(&app, "GET", "/api/clubs/browse", &joiner, None).await;
    let open: Vec<ClubSummary> = body_json(res).await;
    assert_eq!(open.len(), 1);

    let uri = format!("/api/clubs/{}/join", club.summary.id);
    let res = send(&app, "POST", &uri, &joiner, None).await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    let res = send(
        &app,
        "GET",
        &format!("/api/clubs/{}", club.summary.id),
        &joiner,
        None,
    )
    .await;
    let club: Club = body_json(res).await;
    assert_eq!(club.summary.your_role, ClubRole::Member);
}

#[tokio::test]
async fn invite_and_accept_over_http_makes_the_invitee_a_member() {
    let (app, _, pool) = fixture().await;
    let (_, owner) = reader(&pool, "owner").await;
    let (guest_id, guest) = reader(&pool, "guest").await;
    let club = create(&app, &owner, "private").await;
    let id = club.summary.id;

    let res = send(
        &app,
        "GET",
        &format!("/api/clubs/{id}/invitable?q=gue"),
        &owner,
        None,
    )
    .await;
    let found: Vec<ClubPerson> = body_json(res).await;
    assert_eq!(found[0].user_id, guest_id);

    let invite = json!({"user_id": guest_id});
    let res = send(
        &app,
        "POST",
        &format!("/api/clubs/{id}/invitations"),
        &owner,
        Some(invite.clone()),
    )
    .await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    let res = send(
        &app,
        "POST",
        &format!("/api/clubs/{id}/invitations"),
        &owner,
        Some(invite),
    )
    .await;
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);

    let res = send(&app, "GET", "/api/club-invitations", &guest, None).await;
    let pending: Vec<ClubInvitation> = body_json(res).await;
    assert_eq!(pending[0].club.id, id);

    let uri = format!("/api/club-invitations/{id}");
    let res = send(&app, "POST", &uri, &guest, Some(json!({"accept": true}))).await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    let res = send(&app, "POST", &uri, &guest, Some(json!({"accept": true}))).await;
    assert_eq!(res.status(), StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn delete_club_answers_403_to_a_member() {
    let (app, _, pool) = fixture().await;
    let (_, owner) = reader(&pool, "owner").await;
    let (_, member) = reader(&pool, "member").await;
    let club = create(&app, &owner, "open").await;
    let id = club.summary.id;
    send(
        &app,
        "POST",
        &format!("/api/clubs/{id}/join"),
        &member,
        None,
    )
    .await;

    let res = send(&app, "DELETE", &format!("/api/clubs/{id}"), &member, None).await;
    assert_eq!(res.status(), StatusCode::FORBIDDEN);
    assert_ne!(body_text(res).await, omnibus_shared::CLUBS_DISABLED);
    let res = send(&app, "DELETE", &format!("/api/clubs/{id}"), &owner, None).await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);
}

#[tokio::test]
async fn leave_club_answers_400_to_the_owner() {
    let (app, _, pool) = fixture().await;
    let (_, owner) = reader(&pool, "owner").await;
    let club = create(&app, &owner, "private").await;
    let uri = format!("/api/clubs/{}/leave", club.summary.id);
    let res = send(&app, "POST", &uri, &owner, None).await;
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}

#[tokio::test]
async fn transfer_ownership_and_remove_member_answer_204_to_the_owner() {
    let (app, _, pool) = fixture().await;
    let (_, owner) = reader(&pool, "owner").await;
    let (member_id, member) = reader(&pool, "member").await;
    let (other_id, other) = reader(&pool, "other").await;
    let club = create(&app, &owner, "open").await;
    let id = club.summary.id;
    send(
        &app,
        "POST",
        &format!("/api/clubs/{id}/join"),
        &member,
        None,
    )
    .await;
    send(&app, "POST", &format!("/api/clubs/{id}/join"), &other, None).await;

    let uri = format!("/api/clubs/{id}/members/{other_id}");
    let res = send(&app, "DELETE", &uri, &owner, None).await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);

    let body = json!({"user_id": member_id});
    let res = send(
        &app,
        "PUT",
        &format!("/api/clubs/{id}/owner"),
        &owner,
        Some(body),
    )
    .await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    let res = send(&app, "GET", &format!("/api/clubs/{id}"), &owner, None).await;
    let club: Club = body_json(res).await;
    assert_eq!(club.summary.owner.user_id, member_id);
}

#[tokio::test]
async fn club_routes_answer_clubs_disabled_while_the_switch_is_off() {
    let (app, _, pool) = fixture().await;
    let admin = admin_token(&pool).await;
    let (_, owner) = reader(&pool, "owner").await;
    let club = create(&app, &owner, "open").await;

    let body = json!({"enabled": false});
    let res = send(&app, "POST", "/api/settings/clubs", &admin, Some(body)).await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);

    for (method, uri) in [
        ("GET", "/api/clubs".to_string()),
        ("GET", "/api/clubs/browse".to_string()),
        ("GET", format!("/api/clubs/{}", club.summary.id)),
        ("GET", "/api/club-invitations".to_string()),
    ] {
        let res = send(&app, method, &uri, &owner, None).await;
        assert_eq!(res.status(), StatusCode::FORBIDDEN, "{uri}");
        assert_eq!(
            body_text(res).await,
            omnibus_shared::CLUBS_DISABLED,
            "{uri}"
        );
    }
    let res = send(
        &app,
        "POST",
        "/api/clubs",
        &owner,
        Some(json!({"name": "New"})),
    )
    .await;
    assert_eq!(body_text(res).await, omnibus_shared::CLUBS_DISABLED);

    // Turning them back on restores the club untouched.
    let body = json!({"enabled": true});
    send(&app, "POST", "/api/settings/clubs", &admin, Some(body)).await;
    let res = send(
        &app,
        "GET",
        &format!("/api/clubs/{}", club.summary.id),
        &owner,
        None,
    )
    .await;
    assert_eq!(res.status(), StatusCode::OK);
}

#[tokio::test]
async fn clubs_setting_round_trips_for_an_admin() {
    let (app, _, pool) = fixture().await;
    let admin = admin_token(&pool).await;
    let res = send(&app, "GET", "/api/settings/clubs", &admin, None).await;
    let status: ClubsStatus = body_json(res).await;
    assert!(status.enabled);
    send(
        &app,
        "POST",
        "/api/settings/clubs",
        &admin,
        Some(json!({"enabled": false})),
    )
    .await;
    let res = send(&app, "GET", "/api/settings/clubs", &admin, None).await;
    let status: ClubsStatus = body_json(res).await;
    assert!(!status.enabled);
}

#[tokio::test]
async fn clubs_setting_answers_403_to_a_non_admin() {
    let (app, _, pool) = fixture().await;
    let (_, user) = reader(&pool, "reader").await;
    let res = send(&app, "GET", "/api/settings/clubs", &user, None).await;
    assert_eq!(res.status(), StatusCode::FORBIDDEN);
    let res = send(
        &app,
        "POST",
        "/api/settings/clubs",
        &user,
        Some(json!({"enabled": false})),
    )
    .await;
    assert_eq!(res.status(), StatusCode::FORBIDDEN);
    assert!(omnibus_db::clubs_enabled(&pool).await.unwrap());
}

#[tokio::test]
async fn list_my_clubs_answers_500_when_the_pool_is_closed() {
    let (_, state, pool) = fixture().await;
    pool.close().await;
    let res = list_my_clubs(fake_auth_user(1, 1), State(state)).await;
    assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
}

#[tokio::test]
async fn list_my_clubs_answers_401_without_a_session() {
    let (app, _, _) = fixture().await;
    let res = app.oneshot(get_anon("/api/clubs")).await.unwrap();
    assert_eq!(res.status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn club_book_routes_start_suggest_reorder_and_finish() {
    let (app, _, pool) = fixture().await;
    let (_, owner) = reader(&pool, "owner").await;
    let (_, a) = seed_book_with_uuid(&pool, "/lib", "Piranesi").await;
    let (_, b) = seed_book_with_uuid(&pool, "/lib-b", "Babel").await;
    let (_, c) = seed_book_with_uuid(&pool, "/lib-c", "Wool").await;
    let id = create(&app, &owner, "private").await.summary.id;

    for uuid in [&b, &c] {
        let body = json!({"book_uuid": uuid});
        let res = send(
            &app,
            "POST",
            &format!("/api/clubs/{id}/suggestions"),
            &owner,
            Some(body),
        )
        .await;
        assert_eq!(res.status(), StatusCode::NO_CONTENT);
    }
    let body = json!({"book_uuids": [&c, &b]});
    let res = send(
        &app,
        "PUT",
        &format!("/api/clubs/{id}/suggestions/order"),
        &owner,
        Some(body),
    )
    .await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    let res = send(
        &app,
        "POST",
        &format!("/api/clubs/{id}/books"),
        &owner,
        Some(json!({"book_uuid": a})),
    )
    .await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);

    let res = send(&app, "GET", &format!("/api/clubs/{id}"), &owner, None).await;
    let club: Club = body_json(res).await;
    let current = club.summary.current_book.as_ref().unwrap();
    assert_eq!(current.book.unique_identifier.as_deref(), Some(a.as_str()));
    let order: Vec<_> = club
        .up_next
        .iter()
        .map(|s| s.book.unique_identifier.clone().unwrap())
        .collect();
    assert_eq!(order, [c.clone(), b.clone()]);
    assert_eq!(club.summary.progress.len(), 1);

    let uri = format!("/api/clubs/{id}/suggestions/{c}");
    let res = send(&app, "DELETE", &uri, &owner, None).await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    let res = send(
        &app,
        "POST",
        &format!("/api/clubs/{id}/books/finish"),
        &owner,
        None,
    )
    .await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    let res = send(
        &app,
        "POST",
        &format!("/api/clubs/{id}/books/finish"),
        &owner,
        None,
    )
    .await;
    assert_eq!(res.status(), StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn start_book_answers_403_to_a_member_and_404_for_an_unknown_book() {
    let (app, _, pool) = fixture().await;
    let (_, owner) = reader(&pool, "owner").await;
    let (_, member) = reader(&pool, "member").await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Piranesi").await;
    let id = create(&app, &owner, "open").await.summary.id;
    send(
        &app,
        "POST",
        &format!("/api/clubs/{id}/join"),
        &member,
        None,
    )
    .await;

    let uri = format!("/api/clubs/{id}/books");
    let res = send(
        &app,
        "POST",
        &uri,
        &member,
        Some(json!({"book_uuid": uuid})),
    )
    .await;
    assert_eq!(res.status(), StatusCode::FORBIDDEN);
    let res = send(
        &app,
        "POST",
        &uri,
        &owner,
        Some(json!({"book_uuid": "no-such-book"})),
    )
    .await;
    assert_eq!(res.status(), StatusCode::NOT_FOUND);
    let res = send(
        &app,
        "POST",
        &uri,
        &owner,
        Some(json!({"book_uuid": "x".repeat(65)})),
    )
    .await;
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}

#[tokio::test]
async fn reorder_suggestions_answers_400_for_an_incomplete_order() {
    let (app, _, pool) = fixture().await;
    let (_, owner) = reader(&pool, "owner").await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Piranesi").await;
    let id = create(&app, &owner, "private").await.summary.id;
    let body = json!({"book_uuid": uuid});
    send(
        &app,
        "POST",
        &format!("/api/clubs/{id}/suggestions"),
        &owner,
        Some(body),
    )
    .await;
    let body = json!({"book_uuids": []});
    let res = send(
        &app,
        "PUT",
        &format!("/api/clubs/{id}/suggestions/order"),
        &owner,
        Some(body),
    )
    .await;
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}
