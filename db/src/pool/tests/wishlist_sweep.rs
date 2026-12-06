//! The boot sweep that retires every `kind = 'wishlist'` shelf: the rows go, a
//! reader's own shelves and every wishlist entry stay, and the schema still
//! admits the previous release's provisioning when an operator rolls back.

use omnibus_shared::{
    CreateShelfRequest, MatchMode, RuleField, RuleOp, ShelfKind, ShelfRule, Visibility,
};

use crate::physical::{create_fileless_book, wishlist_books, FilelessBook, WishlistScope};
use crate::shelves::create_shelf;
use crate::test_support::{count_rows as count, seed_minimal_books, seed_user, CoversTempDir};

use super::super::*;

/// The previous release's boot provisioning statement, verbatim; `?1` is its name suffix.
const PREVIOUS_RELEASE_PROVISIONING: &str =
    "INSERT OR IGNORE INTO shelves (owner_user_id, kind, name, visibility)
     SELECT id, 'wishlist', COALESCE(display_name, username) || ?1, 'public' FROM users
      WHERE NOT EXISTS (
          SELECT 1 FROM shelves s WHERE s.owner_user_id = users.id AND s.kind = 'wishlist'
      )";

/// Leave a `'wishlist'` shelf per user, as a binary from before the sweep would.
async fn provision_like_the_previous_release(pool: &SqlitePool) {
    sqlx::query(PREVIOUS_RELEASE_PROVISIONING)
        .bind("'s Wishlist")
        .execute(pool)
        .await
        .unwrap();
}

fn manual_shelf(name: &str, book_uuids: Vec<String>) -> CreateShelfRequest {
    CreateShelfRequest {
        kind: ShelfKind::Manual,
        name: name.into(),
        description: None,
        visibility: Visibility::Private,
        match_mode: None,
        rules: Vec::new(),
        book_uuids,
        favorite: true,
    }
}

fn smart_shelf(name: &str) -> CreateShelfRequest {
    CreateShelfRequest {
        kind: ShelfKind::Smart,
        name: name.into(),
        description: None,
        visibility: Visibility::Private,
        match_mode: Some(MatchMode::All),
        rules: vec![ShelfRule {
            field: RuleField::Tag,
            op: RuleOp::Is,
            value: "fantasy".into(),
        }],
        book_uuids: Vec::new(),
        favorite: true,
    }
}

/// Every shelf left, as `(owner, kind, name)` in creation order.
async fn shelves_left(pool: &SqlitePool) -> Vec<(String, String, String)> {
    sqlx::query_as(
        "SELECT u.username, s.kind, s.name
           FROM shelves s JOIN users u ON u.id = s.owner_user_id
          ORDER BY s.id",
    )
    .fetch_all(pool)
    .await
    .unwrap()
}

async fn want_at(pool: &SqlitePool, user: i64, uuid: &str, added_at: i64) {
    sqlx::query(
        "INSERT INTO wishlist_entries (user_id, book_uuid, added_at, source)
         VALUES (?1, ?2, ?3, 'manual')",
    )
    .bind(user)
    .bind(uuid)
    .bind(added_at)
    .execute(pool)
    .await
    .unwrap();
}

fn expected_survivors() -> Vec<(String, String, String)> {
    [
        ("alice", "manual", "Favourites"),
        ("alice", "smart", "Fantasy"),
        ("bob", "manual", "Bob's picks"),
    ]
    .map(|(owner, kind, name)| (owner.to_string(), kind.to_string(), name.to_string()))
    .to_vec()
}

#[tokio::test]
async fn run_boot_backfills_deletes_every_wishlist_shelf_and_keeps_readers_own_shelves() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let alice = seed_user(&pool, "alice").await;
    let bob = seed_user(&pool, "bob").await;
    create_shelf(
        &pool,
        alice,
        &manual_shelf("Favourites", vec!["uuid-1".into()]),
    )
    .await
    .unwrap();
    create_shelf(&pool, alice, &smart_shelf("Fantasy"))
        .await
        .unwrap();
    create_shelf(&pool, bob, &manual_shelf("Bob's picks", Vec::new()))
        .await
        .unwrap();
    provision_like_the_previous_release(&pool).await;
    assert_eq!(
        count(
            &pool,
            "SELECT COUNT(*) FROM shelves WHERE kind = 'wishlist'"
        )
        .await,
        2,
        "fixture: the older binary left one wishlist shelf per reader"
    );

    run_boot_backfills(&pool).await.unwrap();

    assert_eq!(shelves_left(&pool).await, expected_survivors());
    assert_eq!(count(&pool, "SELECT COUNT(*) FROM shelf_rules").await, 1);
    assert_eq!(count(&pool, "SELECT COUNT(*) FROM shelf_books").await, 1);

    run_boot_backfills(&pool).await.unwrap();

    assert_eq!(shelves_left(&pool).await, expected_survivors());
}

#[tokio::test]
async fn run_boot_backfills_leaves_every_wishlist_entry_on_the_wishlists_page() {
    let _covers = CoversTempDir::new("wishlist_sweep_entries");
    let pool = init_db("sqlite::memory:").await.unwrap();
    seed_minimal_books(&pool, 1).await;
    let reader = seed_user(&pool, "reader").await;
    let fileless = create_fileless_book(
        &pool,
        FilelessBook {
            title: "Someday".into(),
            authors: vec!["Ada Lovelace".into()],
            isbn: None,
            pubdate: None,
            description: None,
            cover: None,
        },
    )
    .await
    .unwrap();
    want_at(&pool, reader, "uuid-1", 100).await;
    want_at(&pool, reader, &fileless, 200).await;
    want_at(&pool, reader, "a-book-since-deleted", 300).await;
    provision_like_the_previous_release(&pool).await;

    run_boot_backfills(&pool).await.unwrap();

    assert_eq!(
        count(&pool, "SELECT COUNT(*) FROM wishlist_entries").await,
        3
    );
    let page = wishlist_books(&pool, WishlistScope::Reader(reader))
        .await
        .unwrap();
    let titles: Vec<&str> = page
        .iter()
        .map(|entry| entry.book.title.as_deref().unwrap())
        .collect();
    assert_eq!(titles, ["Someday", "Title 1"]);
}

#[tokio::test]
async fn run_boot_backfills_leaves_the_schema_open_to_an_older_binarys_wishlist_provisioning() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let alice = seed_user(&pool, "alice").await;
    seed_user(&pool, "bob").await;
    create_shelf(&pool, alice, &manual_shelf("alice's Wishlist", Vec::new()))
        .await
        .unwrap();

    run_boot_backfills(&pool).await.unwrap();
    provision_like_the_previous_release(&pool).await;

    let wishlists: Vec<(String, String)> = sqlx::query_as(
        "SELECT u.username, s.name
           FROM shelves s JOIN users u ON u.id = s.owner_user_id
          WHERE s.kind = 'wishlist'
          ORDER BY u.id",
    )
    .fetch_all(&pool)
    .await
    .unwrap();
    assert_eq!(
        wishlists,
        [
            ("alice".to_string(), "alice's Wishlist".to_string()),
            ("bob".to_string(), "bob's Wishlist".to_string()),
        ]
    );
}
