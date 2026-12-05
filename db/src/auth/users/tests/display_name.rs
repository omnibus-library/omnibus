//! `set_display_name`: stored, cleared (or blanked), trimmed, capped, control
//! characters rejected, and only the named user's row touched.

use super::super::*;
use crate::auth::test_support::pool;

use super::ADMIN;

/// The display name stored for a user, `None` once cleared.
async fn display_name_of(p: &sqlx::SqlitePool, user_id: i64) -> Option<String> {
    get_user_by_id(p, user_id)
        .await
        .unwrap()
        .unwrap()
        .display_name
}

#[tokio::test]
async fn set_display_name_stores_the_name_and_leaves_the_username() {
    let p = pool().await;
    let u = create_user(&p, "cool-guy-7", "hunter2-real-long")
        .await
        .unwrap();

    set_display_name(&p, u.id, Some("Seamus")).await.unwrap();

    let stored = get_user_by_id(&p, u.id).await.unwrap().unwrap();
    assert_eq!(stored.display_name.as_deref(), Some("Seamus"));
    assert_eq!(stored.username, "cool-guy-7", "username is not renamed");
}

#[tokio::test]
async fn set_display_name_clearing_removes_the_stored_name() {
    let p = pool().await;
    let u = create_user(&p, "cool-guy-7", "hunter2-real-long")
        .await
        .unwrap();
    set_display_name(&p, u.id, Some("Seamus")).await.unwrap();

    set_display_name(&p, u.id, None).await.unwrap();

    assert_eq!(display_name_of(&p, u.id).await, None);
}

#[tokio::test]
async fn set_display_name_treats_a_blank_name_as_a_clear() {
    let p = pool().await;
    let u = create_user(&p, "alice", "hunter2-real-long").await.unwrap();
    set_display_name(&p, u.id, Some("Alice")).await.unwrap();

    set_display_name(&p, u.id, Some("   ")).await.unwrap();

    assert_eq!(display_name_of(&p, u.id).await, None);
}

#[tokio::test]
async fn set_display_name_trims_surrounding_whitespace() {
    let p = pool().await;
    let u = create_user(&p, "alice", "hunter2-real-long").await.unwrap();

    set_display_name(&p, u.id, Some("  Seamus  "))
        .await
        .unwrap();

    assert_eq!(display_name_of(&p, u.id).await.as_deref(), Some("Seamus"));
}

#[tokio::test]
async fn set_display_name_rejects_a_name_over_the_length_cap() {
    let p = pool().await;
    let u = create_user(&p, "alice", "hunter2-real-long").await.unwrap();

    let too_long = "a".repeat(DISPLAY_NAME_MAX_LEN + 1);
    let err = set_display_name(&p, u.id, Some(&too_long))
        .await
        .unwrap_err();

    assert!(matches!(err, AuthError::Validation(_)));
    assert_eq!(
        display_name_of(&p, u.id).await,
        None,
        "a rejected write leaves the row untouched"
    );
}

#[tokio::test]
async fn set_display_name_accepts_a_name_exactly_at_the_length_cap() {
    let p = pool().await;
    let u = create_user(&p, "alice", "hunter2-real-long").await.unwrap();

    let exact = "a".repeat(DISPLAY_NAME_MAX_LEN);
    set_display_name(&p, u.id, Some(&exact)).await.unwrap();

    assert_eq!(display_name_of(&p, u.id).await, Some(exact));
}

#[tokio::test]
async fn set_display_name_rejects_control_characters() {
    let p = pool().await;
    let u = create_user(&p, "alice", "hunter2-real-long").await.unwrap();

    let err = set_display_name(&p, u.id, Some("Sea\nmus"))
        .await
        .unwrap_err();

    assert!(matches!(err, AuthError::Validation(_)));
}

#[tokio::test]
async fn set_display_name_only_touches_the_named_user() {
    let p = pool().await;
    let alice = create_user(&p, "alice", "hunter2-real-long").await.unwrap();
    let bob = admin_create_user(&p, "bob", "bunker9-longer-pass", ADMIN)
        .await
        .unwrap();

    set_display_name(&p, alice.id, Some("Alice A."))
        .await
        .unwrap();

    assert_eq!(
        display_name_of(&p, alice.id).await.as_deref(),
        Some("Alice A.")
    );
    assert_eq!(display_name_of(&p, bob.id).await, None);
}
