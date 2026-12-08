//! Favorites: setting and clearing are idempotent and private to the reader,
//! an unknown shelf is `NotFound`, and deleting the shelf or the reader takes
//! the favorite with it.

use super::super::*;
use super::{make_user, manual_req};
use crate::pool::init_db;

async fn favorite_rows(pool: &sqlx::SqlitePool) -> i64 {
    sqlx::query_scalar("SELECT COUNT(*) FROM shelf_favorites")
        .fetch_one(pool)
        .await
        .unwrap()
}

#[tokio::test]
async fn set_and_clear_favorite_are_idempotent() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let reader = make_user(&pool, "reader", false).await;
    let mut req = manual_req("Picks", vec![]);
    req.favorite = false;
    let shelf = create_shelf(&pool, reader, &req).await.unwrap();

    set_favorite(&pool, reader, shelf.id).await.unwrap();
    set_favorite(&pool, reader, shelf.id).await.unwrap();
    assert!(is_favorite(&pool, reader, shelf.id).await.unwrap());
    assert_eq!(favorite_rows(&pool).await, 1);

    clear_favorite(&pool, reader, shelf.id).await.unwrap();
    clear_favorite(&pool, reader, shelf.id).await.unwrap();
    assert!(!is_favorite(&pool, reader, shelf.id).await.unwrap());
}

#[tokio::test]
async fn set_favorite_is_not_found_for_an_unknown_shelf() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let reader = make_user(&pool, "reader", false).await;

    let err = set_favorite(&pool, reader, 999).await.unwrap_err();

    assert!(matches!(err, ShelfError::NotFound));
    assert_eq!(favorite_rows(&pool).await, 0);
}

#[tokio::test]
async fn set_favorite_is_not_found_when_the_shelf_is_deleted_mid_write() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let reader = make_user(&pool, "reader", false).await;
    let mut req = manual_req("Picks", vec![]);
    req.favorite = false;
    let shelf = create_shelf(&pool, reader, &req).await.unwrap();
    // Stands in for a concurrent delete landing after any existence check.
    sqlx::query(
        "CREATE TRIGGER vanish BEFORE INSERT ON shelf_favorites
         BEGIN DELETE FROM shelves WHERE id = NEW.shelf_id; END",
    )
    .execute(&pool)
    .await
    .unwrap();

    let err = set_favorite(&pool, reader, shelf.id).await.unwrap_err();

    assert!(matches!(err, ShelfError::NotFound), "got {err:?}");
    assert_eq!(favorite_rows(&pool).await, 0);
}

#[tokio::test]
async fn is_favorite_answers_for_the_asking_reader_only() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let alice = make_user(&pool, "alice", false).await;
    let bob = make_user(&pool, "bob", false).await;
    let shelf = create_shelf(&pool, alice, &manual_req("Mine", vec![]))
        .await
        .unwrap();

    assert!(is_favorite(&pool, alice, shelf.id).await.unwrap());
    assert!(!is_favorite(&pool, bob, shelf.id).await.unwrap());
}

#[tokio::test]
async fn delete_shelf_removes_its_favorites() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let alice = make_user(&pool, "alice", false).await;
    let bob = make_user(&pool, "bob", false).await;
    let shelf = create_shelf(&pool, alice, &manual_req("Gone", vec![]))
        .await
        .unwrap();
    set_favorite(&pool, bob, shelf.id).await.unwrap();

    delete_shelf(&pool, shelf.id).await.unwrap();
    let again = create_shelf(&pool, alice, &manual_req("Gone", vec![]))
        .await
        .unwrap();

    // The new shelf is the creator's favorite by default, never bob's.
    assert_eq!(favorite_rows(&pool).await, 1);
    assert!(!is_favorite(&pool, bob, again.id).await.unwrap());
}

#[tokio::test]
async fn deleting_a_user_removes_their_favorites() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let alice = make_user(&pool, "alice", false).await;
    let bob = make_user(&pool, "bob", false).await;
    let shelf = create_shelf(&pool, alice, &manual_req("Kept", vec![]))
        .await
        .unwrap();
    set_favorite(&pool, bob, shelf.id).await.unwrap();

    crate::auth::delete_user(&pool, bob).await.unwrap();

    assert_eq!(favorite_rows(&pool).await, 1);
    assert!(is_favorite(&pool, alice, shelf.id).await.unwrap());
}

#[tokio::test]
async fn set_favorite_propagates_db_error_when_pool_is_closed() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    pool.close().await;
    let err = set_favorite(&pool, 1, 1).await.unwrap_err();
    assert!(matches!(err, ShelfError::Sqlx(_)));
}

#[tokio::test]
async fn clear_favorite_propagates_db_error_when_pool_is_closed() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    pool.close().await;
    let err = clear_favorite(&pool, 1, 1).await.unwrap_err();
    assert!(matches!(err, ShelfError::Sqlx(_)));
}

#[tokio::test]
async fn is_favorite_propagates_db_error_when_pool_is_closed() {
    let pool = init_db("sqlite::memory:").await.unwrap();
    pool.close().await;
    let err = is_favorite(&pool, 1, 1).await.unwrap_err();
    assert!(matches!(err, ShelfError::Sqlx(_)));
}
