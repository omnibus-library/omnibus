//! The admin user projection and management: `list_users` ordering, its
//! response ceiling and the display name it surfaces, admin-created users
//! bypassing the registration gate and starting with no shelves, permission
//! updates that refuse to demote the last admin, and deletion that cascades,
//! leaves library changes unattributed and protects the last admin.

use md5::{Digest, Md5};
use omnibus_shared::{
    ClubVisibility, CreateClubRequest, MetadataOverrides, ReviewPatch, UserPermissions,
};

use crate::auth::test_support::pool;
use crate::clubs::{create_club, join_club, suggest_book};
use crate::kosync::{generate_kosync_password, verify_kosync_key};
use crate::reviews::{shares::share_review, update_review};
use crate::test_support::seed_minimal_books;
use crate::{add_physical_copy, upsert_metadata_overrides, Viewer};

use super::super::*;
use super::{ADMIN, READER};

/// Bulk-insert `count` user rows without going through `create_user` /
/// `admin_create_user` — used only to exercise `list_users`'s
/// `LIST_USERS_LIMIT` in isolation, well above what a real registration
/// flow would ever populate in a test.
async fn seed_users_raw(pool: &SqlitePool, count: i64) {
    sqlx::query(
        r"
        WITH RECURSIVE n(i) AS (
            SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < ?
        )
        INSERT INTO users (username, password_hash, created_at)
        SELECT 'bulk-user-' || i, 'not-a-real-hash', i FROM n
        ",
    )
    .bind(count)
    .execute(pool)
    .await
    .unwrap();
}

#[tokio::test]
async fn list_users_returns_projection_ordered_oldest_first() {
    let p = pool().await;
    let admin = create_user(&p, "alice", "hunter2-real-long").await.unwrap();
    let reader = admin_create_user(&p, "bob", "bunker9-longer-pass", READER)
        .await
        .unwrap();

    let rows = list_users(&p).await.unwrap();
    assert_eq!(rows.len(), 2);
    // Oldest first: alice (first user, admin) then bob.
    assert_eq!(rows[0].id, admin.id);
    assert!(rows[0].is_admin && !rows[0].locked);
    assert_eq!(rows[1].id, reader.id);
    assert!(!rows[1].is_admin);
    assert!(rows[1].can_download && !rows[1].can_upload);
}

/// `list_users` must not return more than `LIST_USERS_LIMIT` rows even when
/// the underlying table holds more.
#[tokio::test]
async fn list_users_caps_response_at_list_users_limit() {
    let p = pool().await;
    let over_cap = LIST_USERS_LIMIT + 50;
    seed_users_raw(&p, over_cap).await;

    let rows = list_users(&p).await.unwrap();
    assert_eq!(
        rows.len() as i64,
        LIST_USERS_LIMIT,
        "list_users must not return more than LIST_USERS_LIMIT rows",
    );
}

#[tokio::test]
async fn admin_create_user_sets_permissions_and_bypasses_registration_gate() {
    let p = pool().await;
    create_user(&p, "alice", "hunter2-real-long").await.unwrap();
    // Registration auto-disabled after first user — admin_create ignores it.
    assert!(!registration_enabled(&p).await.unwrap());

    let row = admin_create_user(&p, "bob", "bunker9-longer-pass", ADMIN)
        .await
        .unwrap();
    assert!(!row.locked && row.kindle_email.is_none());

    let stored = list_users(&p)
        .await
        .unwrap()
        .into_iter()
        .find(|u| u.id == row.id)
        .unwrap();
    assert!(
        stored.is_admin
            && stored.can_upload
            && stored.can_edit
            && stored.can_download
            && stored.can_start_requests
            && stored.can_choose_request_versions
    );

    // The new user can actually authenticate.
    crate::auth::verify_login(&p, "bob", "bunker9-longer-pass")
        .await
        .unwrap();
}

#[tokio::test]
async fn admin_create_user_provisions_no_shelf_for_a_new_reader() {
    let p = pool().await;
    create_user(&p, "alice", "hunter2-real-long").await.unwrap();

    let bob = admin_create_user(&p, "bob", "bunker9-longer-pass", READER)
        .await
        .unwrap();

    let shelves: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM shelves WHERE owner_user_id = ?")
        .bind(bob.id)
        .fetch_one(&p)
        .await
        .unwrap();
    assert_eq!(shelves, 0);
}

#[tokio::test]
async fn admin_create_user_stores_picking_versions_without_asking_for_books() {
    let p = pool().await;
    create_user(&p, "alice", "hunter2-real-long").await.unwrap();
    let perms = UserPermissions {
        can_start_requests: false,
        can_choose_request_versions: true,
        ..READER
    };

    let row = admin_create_user(&p, "bob", "bunker9-longer-pass", perms)
        .await
        .unwrap();

    assert!(!row.can_start_requests && row.can_choose_request_versions);
    let stored = list_users(&p)
        .await
        .unwrap()
        .into_iter()
        .find(|u| u.id == row.id)
        .unwrap();
    assert!(!stored.can_start_requests && stored.can_choose_request_versions);
}

#[tokio::test]
async fn admin_create_user_rejects_duplicate_username_nocase() {
    let p = pool().await;
    create_user(&p, "Alice", "hunter2-real-long").await.unwrap();
    let err = admin_create_user(&p, "alice", "bunker9-longer-pass", READER)
        .await
        .unwrap_err();
    assert!(matches!(err, AuthError::UsernameTaken));
}

#[tokio::test]
async fn admin_create_user_rejects_invalid_username_and_password() {
    let p = pool().await;
    create_user(&p, "alice", "hunter2-real-long").await.unwrap();

    let err = admin_create_user(&p, " bob", "bunker9-longer-pass", READER)
        .await
        .unwrap_err();
    assert!(matches!(err, AuthError::Validation(_)));

    let err = admin_create_user(&p, "bob", "short", READER)
        .await
        .unwrap_err();
    assert!(matches!(err, AuthError::Validation(_)));
}

#[tokio::test]
async fn update_user_permissions_replaces_flags() {
    let p = pool().await;
    create_user(&p, "alice", "hunter2-real-long").await.unwrap();
    let bob = admin_create_user(&p, "bob", "bunker9-longer-pass", READER)
        .await
        .unwrap();

    update_user_permissions(
        &p,
        bob.id,
        UserPermissions {
            is_admin: false,
            can_upload: true,
            can_edit: true,
            can_download: false,
            can_start_requests: true,
            can_choose_request_versions: false,
        },
    )
    .await
    .unwrap();

    let bob_row = list_users(&p)
        .await
        .unwrap()
        .into_iter()
        .find(|u| u.id == bob.id)
        .unwrap();
    assert!(bob_row.can_upload && bob_row.can_edit && bob_row.can_start_requests);
    assert!(!bob_row.can_download && !bob_row.is_admin && !bob_row.can_choose_request_versions);
}

#[tokio::test]
async fn update_user_permissions_refuses_to_demote_last_admin() {
    let p = pool().await;
    let alice = create_user(&p, "alice", "hunter2-real-long").await.unwrap();

    // Alice is the only admin — demoting her is refused.
    let err = update_user_permissions(&p, alice.id, READER)
        .await
        .unwrap_err();
    assert!(matches!(err, AuthError::LastAdmin));

    // Promote a second admin, then demoting alice is allowed.
    let bob = admin_create_user(&p, "bob", "bunker9-longer-pass", ADMIN)
        .await
        .unwrap();
    assert!(bob.is_admin);
    update_user_permissions(&p, alice.id, READER).await.unwrap();
}

#[tokio::test]
async fn update_user_permissions_rejects_unknown_user() {
    let p = pool().await;
    create_user(&p, "alice", "hunter2-real-long").await.unwrap();
    let err = update_user_permissions(&p, 9999, READER).await.unwrap_err();
    assert!(matches!(err, AuthError::UserNotFound));
}

#[tokio::test]
async fn delete_user_removes_row_and_cascades() {
    let p = pool().await;
    create_user(&p, "alice", "hunter2-real-long").await.unwrap();
    let bob = admin_create_user(&p, "bob", "bunker9-longer-pass", READER)
        .await
        .unwrap();
    sqlx::query("INSERT INTO shelves (owner_user_id, kind, name) VALUES (?, 'manual', 'Picks')")
        .bind(bob.id)
        .execute(&p)
        .await
        .unwrap();
    let shelves_before: i64 =
        sqlx::query_scalar("SELECT COUNT(*) FROM shelves WHERE owner_user_id = ?")
            .bind(bob.id)
            .fetch_one(&p)
            .await
            .unwrap();
    assert_eq!(shelves_before, 1);

    delete_user(&p, bob.id).await.unwrap();

    assert!(get_user_by_id(&p, bob.id).await.unwrap().is_none());
    let shelves_after: i64 =
        sqlx::query_scalar("SELECT COUNT(*) FROM shelves WHERE owner_user_id = ?")
            .bind(bob.id)
            .fetch_one(&p)
            .await
            .unwrap();
    assert_eq!(shelves_after, 0, "owned shelves must cascade-delete");
}

/// The club-shared highlights, their club links, review share links and book
/// requests in the database, whoever owns them.
async fn personal_rows(p: &SqlitePool) -> (i64, i64, i64, i64) {
    sqlx::query_as(
        "SELECT (SELECT COUNT(*) FROM annotations WHERE audience = 'club'),
                (SELECT COUNT(*) FROM annotation_clubs),
                (SELECT COUNT(*) FROM review_shares),
                (SELECT COUNT(*) FROM book_requests)",
    )
    .fetch_one(p)
    .await
    .unwrap()
}

/// The user a library change is attributed to; fails unless the row exists.
async fn attributed_to(p: &SqlitePool, sql: &str) -> Option<i64> {
    sqlx::query_scalar(sql).fetch_one(p).await.unwrap()
}

#[tokio::test]
async fn delete_user_removes_personal_rows_and_keeps_library_changes_unattributed() {
    let p = pool().await;
    let alice = create_user(&p, "alice", "hunter2-real-long").await.unwrap();
    let bob = admin_create_user(&p, "bob", "bunker9-longer-pass", READER)
        .await
        .unwrap();
    seed_minimal_books(&p, 1).await;
    let owner = Viewer {
        user_id: alice.id,
        is_admin: true,
    };
    let member = Viewer {
        user_id: bob.id,
        is_admin: false,
    };
    let club = create_club(
        &p,
        owner,
        &CreateClubRequest {
            name: "Sunday Readers".into(),
            description: None,
            visibility: ClubVisibility::Open,
        },
    )
    .await
    .unwrap()
    .summary
    .id;
    join_club(&p, member, club).await.unwrap();

    // Bob's personal rows. Sharing a highlight needs an EPUB fixture, so its
    // rows are written directly.
    let note: i64 = sqlx::query_scalar(
        "INSERT INTO annotations (user_id, book_uuid, epub_cfi_range, audience, book_position_bp)
         VALUES (?, 'uuid-1', 'epubcfi(/6/2!/4/2,/1:0,/1:4)', 'club', 500) RETURNING id",
    )
    .bind(bob.id)
    .fetch_one(&p)
    .await
    .unwrap();
    sqlx::query("INSERT INTO annotation_clubs (annotation_id, club_id) VALUES (?, ?)")
        .bind(note)
        .bind(club)
        .execute(&p)
        .await
        .unwrap();
    let rating = ReviewPatch {
        stars: Some(Some(4.0)),
        ..Default::default()
    };
    update_review(&p, bob.id, "uuid-1", &rating).await.unwrap();
    share_review(&p, bob.id, "uuid-1", "bobs-link")
        .await
        .unwrap();
    sqlx::query(
        "INSERT INTO book_requests (book_uuid, user_id, kind, state)
         VALUES ('uuid-1', ?, 'ebook', 'looking')",
    )
    .bind(bob.id)
    .execute(&p)
    .await
    .unwrap();
    let kosync_key = generate_kosync_password(&p, bob.id).await.unwrap().password;
    let kosync_auth = format!("{:x}", Md5::digest(kosync_key.as_bytes()));

    // Changes bob made to the shared library.
    let retitled = MetadataOverrides {
        title: Some("Retitled".into()),
        ..Default::default()
    };
    upsert_metadata_overrides(&p, "uuid-1", &retitled, false, bob.id)
        .await
        .unwrap();
    sqlx::query(
        "INSERT INTO merge_log (target_book_id, source_uuid, source_metadata, merged_by)
         VALUES (1, 'uuid-absorbed', '{}', ?)",
    )
    .bind(bob.id)
    .execute(&p)
    .await
    .unwrap();
    suggest_book(&p, member, club, "uuid-1").await.unwrap();
    add_physical_copy(&p, "uuid-1", None, Some(bob.id), None)
        .await
        .unwrap();

    let override_by = "SELECT updated_by FROM metadata_overrides";
    let merge_by = "SELECT merged_by FROM merge_log";
    let suggested_by = "SELECT suggested_by FROM club_suggestions";
    let copy_by = "SELECT added_by_user_id FROM physical_copies";
    assert_eq!(personal_rows(&p).await, (1, 1, 1, 1));
    assert_eq!(
        verify_kosync_key(&p, "bob", &kosync_auth).await.unwrap(),
        Some(bob.id)
    );
    for sql in [override_by, merge_by, suggested_by, copy_by] {
        assert_eq!(attributed_to(&p, sql).await, Some(bob.id), "{sql}");
    }

    delete_user(&p, bob.id).await.unwrap();

    assert_eq!(personal_rows(&p).await, (0, 0, 0, 0));
    assert_eq!(
        verify_kosync_key(&p, "bob", &kosync_auth).await.unwrap(),
        None
    );
    for sql in [override_by, merge_by, suggested_by, copy_by] {
        assert_eq!(attributed_to(&p, sql).await, None, "{sql}");
    }
}

#[tokio::test]
async fn delete_user_refuses_to_delete_last_admin() {
    let p = pool().await;
    let alice = create_user(&p, "alice", "hunter2-real-long").await.unwrap();

    let err = delete_user(&p, alice.id).await.unwrap_err();
    assert!(matches!(err, AuthError::LastAdmin));

    // With a second admin present, deleting alice is allowed.
    admin_create_user(&p, "bob", "bunker9-longer-pass", ADMIN)
        .await
        .unwrap();
    delete_user(&p, alice.id).await.unwrap();
    assert!(get_user_by_id(&p, alice.id).await.unwrap().is_none());
}

#[tokio::test]
async fn delete_user_rejects_unknown_user() {
    let p = pool().await;
    let err = delete_user(&p, 9999).await.unwrap_err();
    assert!(matches!(err, AuthError::UserNotFound));
}

#[tokio::test]
async fn list_users_surfaces_the_display_name_for_the_admin_table() {
    let p = pool().await;
    let alice = create_user(&p, "alice", "hunter2-real-long").await.unwrap();
    set_display_name(&p, alice.id, Some("Alice A."))
        .await
        .unwrap();

    let rows = list_users(&p).await.unwrap();

    let row = rows.iter().find(|r| r.id == alice.id).unwrap();
    assert_eq!(row.display_name.as_deref(), Some("Alice A."));
    assert_eq!(row.username, "alice");
}
