//! Unit tests for `reviews::shares`: minting and reusing a link, the
//! `BookNotFound` / `NothingToShare` / pool-closed failures, what a link shows,
//! every way a link ends (stopping, deleting the review, leaving it with only
//! notes, the merge that drops it as the redundant copy), and the admin's list
//! and stop.

use omnibus_shared::ReviewPatch;

use super::*;
use crate::init_db;
use crate::merge::merge_books;
use crate::reviews::{delete_review, update_review};
use crate::test_support::{count_rows, seed_synced_audiobook, seed_synced_ebook, seed_user};

async fn setup() -> (SqlitePool, i64, String) {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "alice").await;
    let uuid = seed_synced_ebook(&pool, "a.epub", "Book A", "Author").await;
    (pool, user, uuid)
}

/// An ebook (the merge's target) and an audiobook of it (the source), as the merge suite seeds them.
async fn setup_merge() -> (SqlitePool, i64, String, String) {
    let pool = init_db("sqlite::memory:").await.unwrap();
    let user = seed_user(&pool, "alice").await;
    let target = seed_synced_ebook(&pool, "Stoker/Dracula.epub", "Dracula", "Bram Stoker").await;
    let source = seed_synced_audiobook(&pool, "Stoker/Drakula.m4b", "Drakula", "Bram Stoker").await;
    (pool, user, source, target)
}

async fn review(pool: &SqlitePool, user: i64, uuid: &str, patch: ReviewPatch) {
    update_review(pool, user, uuid, &patch).await.unwrap();
}

fn stars_and_text(stars: f32, body: &str) -> ReviewPatch {
    ReviewPatch {
        stars: Some(Some(stars)),
        body_md: Some(Some(body.to_string())),
        ..Default::default()
    }
}

fn notes(body: &str) -> ReviewPatch {
    ReviewPatch {
        notes_md: Some(Some(body.to_string())),
        ..Default::default()
    }
}

#[test]
fn new_token_is_22_url_safe_characters_and_never_repeats() {
    let a = new_token().unwrap();
    let b = new_token().unwrap();
    assert_eq!(a.len(), 22);
    assert!(
        a.chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_'),
        "got: {a}"
    );
    assert_ne!(a, b);
}

#[tokio::test]
async fn share_review_mints_the_fresh_token_then_hands_the_same_one_back() {
    let (pool, user, uuid) = setup().await;
    review(&pool, user, &uuid, stars_and_text(4.5, "Loved it.")).await;

    let first = share_review(&pool, user, &uuid, "token-one").await.unwrap();
    let again = share_review(&pool, user, &uuid, "token-two").await.unwrap();

    assert_eq!(first, "token-one");
    assert_eq!(again, "token-one");
    assert_eq!(
        get_share_token(&pool, user, &uuid)
            .await
            .unwrap()
            .as_deref(),
        Some("token-one")
    );
}

#[tokio::test]
async fn share_review_shares_a_rating_with_no_text() {
    let (pool, user, uuid) = setup().await;
    let rating = ReviewPatch {
        stars: Some(Some(3.0)),
        ..Default::default()
    };
    review(&pool, user, &uuid, rating).await;

    assert_eq!(
        share_review(&pool, user, &uuid, "t").await.unwrap(),
        "t".to_string()
    );
}

#[tokio::test]
async fn share_review_errors_book_not_found_for_an_unknown_uuid() {
    let (pool, user, _) = setup().await;
    let err = share_review(&pool, user, "no-such-book", "t")
        .await
        .unwrap_err();
    assert!(matches!(err, ShareError::BookNotFound), "got: {err:?}");
}

#[tokio::test]
async fn share_review_errors_nothing_to_share_without_a_review() {
    let (pool, user, uuid) = setup().await;
    let err = share_review(&pool, user, &uuid, "t").await.unwrap_err();
    assert!(matches!(err, ShareError::NothingToShare), "got: {err:?}");
}

#[tokio::test]
async fn share_review_errors_nothing_to_share_for_a_review_of_only_notes() {
    let (pool, user, uuid) = setup().await;
    review(&pool, user, &uuid, notes("Just for me.")).await;

    let err = share_review(&pool, user, &uuid, "t").await.unwrap_err();

    assert!(matches!(err, ShareError::NothingToShare), "got: {err:?}");
    assert_eq!(
        count_rows(&pool, "SELECT COUNT(*) FROM review_shares").await,
        0
    );
}

#[tokio::test]
async fn share_review_propagates_a_db_error_when_the_pool_is_closed() {
    let (pool, user, uuid) = setup().await;
    pool.close().await;
    let err = share_review(&pool, user, &uuid, "t").await.unwrap_err();
    assert!(matches!(err, ShareError::Sqlx(_)), "got: {err:?}");
}

#[tokio::test]
async fn get_share_token_is_none_until_shared_and_for_an_unknown_book() {
    let (pool, user, uuid) = setup().await;
    review(&pool, user, &uuid, stars_and_text(4.0, "Good.")).await;

    assert_eq!(get_share_token(&pool, user, &uuid).await.unwrap(), None);
    assert_eq!(get_share_token(&pool, user, "nope").await.unwrap(), None);
}

#[tokio::test]
async fn get_share_token_is_only_the_readers_own() {
    let (pool, alice, uuid) = setup().await;
    let bob = seed_user(&pool, "bob").await;
    review(&pool, alice, &uuid, stars_and_text(4.0, "Good.")).await;
    review(&pool, bob, &uuid, stars_and_text(2.0, "Meh.")).await;
    share_review(&pool, alice, &uuid, "alices").await.unwrap();

    assert_eq!(get_share_token(&pool, bob, &uuid).await.unwrap(), None);
}

#[tokio::test]
async fn load_shared_review_shows_the_stars_text_and_reviewer_but_no_notes() {
    let (pool, user, uuid) = setup().await;
    sqlx::query("UPDATE users SET display_name = 'Alice Liddell' WHERE id = ?")
        .bind(user)
        .execute(&pool)
        .await
        .unwrap();
    let mut patch = stars_and_text(4.5, "Loved **every** page.");
    patch.notes_md = Some(Some("Lend to Sam.".into()));
    patch.spoiler = Some(true);
    review(&pool, user, &uuid, patch).await;
    share_review(&pool, user, &uuid, "t").await.unwrap();

    let shared = load_shared_review(&pool, "t").await.unwrap().unwrap();

    assert_eq!(shared.reviewer, "Alice Liddell");
    assert_eq!(shared.book_uuid, uuid);
    assert_eq!(shared.half_stars, Some(9));
    assert_eq!(shared.body_md.as_deref(), Some("Loved **every** page."));
    assert!(shared
        .body_html
        .as_deref()
        .unwrap()
        .contains("<strong>every</strong>"));
    assert!(shared.spoiler);
    assert!(!format!("{shared:?}").contains("Lend to Sam"));
}

#[tokio::test]
async fn load_shared_review_follows_an_edit() {
    let (pool, user, uuid) = setup().await;
    review(&pool, user, &uuid, stars_and_text(3.0, "First go.")).await;
    share_review(&pool, user, &uuid, "t").await.unwrap();

    review(&pool, user, &uuid, stars_and_text(5.0, "Second read.")).await;

    let shared = load_shared_review(&pool, "t").await.unwrap().unwrap();
    assert_eq!(shared.half_stars, Some(10));
    assert_eq!(shared.body_md.as_deref(), Some("Second read."));
}

#[tokio::test]
async fn load_shared_review_is_none_for_a_token_never_minted() {
    let (pool, _, _) = setup().await;
    assert_eq!(load_shared_review(&pool, "nope").await.unwrap(), None);
}

#[tokio::test]
async fn unshare_review_ends_the_link_and_sharing_again_mints_a_new_one() {
    let (pool, user, uuid) = setup().await;
    review(&pool, user, &uuid, stars_and_text(4.0, "Good.")).await;
    share_review(&pool, user, &uuid, "old").await.unwrap();

    unshare_review(&pool, user, &uuid).await.unwrap();

    assert_eq!(load_shared_review(&pool, "old").await.unwrap(), None);
    assert_eq!(get_share_token(&pool, user, &uuid).await.unwrap(), None);
    assert_eq!(
        share_review(&pool, user, &uuid, "new").await.unwrap(),
        "new"
    );
}

#[tokio::test]
async fn unshare_review_is_a_no_op_when_nothing_is_shared() {
    let (pool, user, uuid) = setup().await;
    unshare_review(&pool, user, &uuid).await.unwrap();
    unshare_review(&pool, user, "no-such-book").await.unwrap();
}

#[tokio::test]
async fn deleting_the_review_ends_its_link_for_good() {
    let (pool, user, uuid) = setup().await;
    review(&pool, user, &uuid, stars_and_text(4.0, "Good.")).await;
    share_review(&pool, user, &uuid, "t").await.unwrap();

    delete_review(&pool, user, &uuid).await.unwrap();
    // Reviewing again must not bring the old link back.
    review(&pool, user, &uuid, stars_and_text(2.0, "Second thoughts.")).await;

    assert_eq!(load_shared_review(&pool, "t").await.unwrap(), None);
    assert_eq!(
        count_rows(&pool, "SELECT COUNT(*) FROM review_shares").await,
        0
    );
}

#[tokio::test]
async fn leaving_only_notes_ends_the_link_and_new_text_does_not_revive_it() {
    let (pool, user, uuid) = setup().await;
    let mut patch = stars_and_text(4.0, "Good.");
    patch.notes_md = Some(Some("Mine.".into()));
    review(&pool, user, &uuid, patch).await;
    share_review(&pool, user, &uuid, "t").await.unwrap();

    let clear = ReviewPatch {
        stars: Some(None),
        body_md: Some(None),
        ..Default::default()
    };
    review(&pool, user, &uuid, clear).await;
    review(&pool, user, &uuid, stars_and_text(3.0, "Back again.")).await;

    assert_eq!(load_shared_review(&pool, "t").await.unwrap(), None);
    assert_eq!(get_share_token(&pool, user, &uuid).await.unwrap(), None);
}

#[tokio::test]
async fn clearing_only_the_stars_keeps_the_link_of_a_review_with_text() {
    let (pool, user, uuid) = setup().await;
    review(&pool, user, &uuid, stars_and_text(4.0, "Good.")).await;
    share_review(&pool, user, &uuid, "t").await.unwrap();

    let clear = ReviewPatch {
        stars: Some(None),
        ..Default::default()
    };
    review(&pool, user, &uuid, clear).await;

    let shared = load_shared_review(&pool, "t").await.unwrap().unwrap();
    assert_eq!(shared.half_stars, None);
}

#[tokio::test]
async fn a_merge_carries_the_link_to_the_surviving_book() {
    let (pool, user, source, target) = setup_merge().await;
    review(&pool, user, &source, stars_and_text(4.0, "Good.")).await;
    share_review(&pool, user, &source, "t").await.unwrap();

    merge_books(&pool, &source, &target, Some(user))
        .await
        .unwrap();

    let shared = load_shared_review(&pool, "t").await.unwrap().unwrap();
    assert_eq!(shared.book_uuid, target);
    // And the reader still finds it from either uuid.
    assert_eq!(
        get_share_token(&pool, user, &source)
            .await
            .unwrap()
            .as_deref(),
        Some("t")
    );
}

#[tokio::test]
async fn a_merge_that_drops_the_shared_copy_ends_its_link() {
    let (pool, user, source, target) = setup_merge().await;
    review(&pool, user, &target, stars_and_text(3.0, "The ebook.")).await;
    review(&pool, user, &source, stars_and_text(5.0, "The audiobook.")).await;
    share_review(&pool, user, &source, "t").await.unwrap();

    merge_books(&pool, &source, &target, Some(user))
        .await
        .unwrap();

    // The source row was the redundant copy; its link went with it.
    assert_eq!(load_shared_review(&pool, "t").await.unwrap(), None);
}

#[tokio::test]
async fn list_shares_names_each_link_newest_first() {
    let (pool, alice, uuid) = setup().await;
    let bob = seed_user(&pool, "bob").await;
    sqlx::query("UPDATE users SET display_name = 'Bob B.' WHERE id = ?")
        .bind(bob)
        .execute(&pool)
        .await
        .unwrap();
    review(&pool, alice, &uuid, stars_and_text(4.0, "Good.")).await;
    review(&pool, bob, &uuid, stars_and_text(2.0, "Meh.")).await;
    share_review(&pool, alice, &uuid, "alices").await.unwrap();
    share_review(&pool, bob, &uuid, "bobs").await.unwrap();
    sqlx::query("UPDATE review_shares SET created_at = 1000 WHERE token = 'alices'")
        .execute(&pool)
        .await
        .unwrap();
    sqlx::query("UPDATE review_shares SET created_at = 2000 WHERE token = 'bobs'")
        .execute(&pool)
        .await
        .unwrap();

    let shares = list_shares(&pool).await.unwrap();

    let seen: Vec<_> = shares
        .iter()
        .map(|s| (s.reviewer.as_str(), s.token.as_str(), s.shared_at))
        .collect();
    assert_eq!(seen, [("Bob B.", "bobs", 2000), ("alice", "alices", 1000)]);
    assert_eq!(shares[0].user_id, bob);
    assert_eq!(shares[0].book_uuid, uuid);
}

#[tokio::test]
async fn list_shares_leaves_out_a_link_whose_book_is_gone() {
    let (pool, user, uuid) = setup().await;
    review(&pool, user, &uuid, stars_and_text(4.0, "Good.")).await;
    share_review(&pool, user, &uuid, "t").await.unwrap();

    sqlx::query("DELETE FROM books WHERE uuid = ?")
        .bind(&uuid)
        .execute(&pool)
        .await
        .unwrap();

    // The page answers 404 for it, so the list doesn't call it public.
    assert_eq!(list_shares(&pool).await.unwrap(), []);
    assert_eq!(load_shared_review(&pool, "t").await.unwrap(), None);
}

#[tokio::test]
async fn list_shares_propagates_a_db_error_when_the_pool_is_closed() {
    let (pool, _, _) = setup().await;
    pool.close().await;
    let err = list_shares(&pool).await.unwrap_err();
    assert!(matches!(err, ShareError::Sqlx(_)), "got: {err:?}");
}

#[tokio::test]
async fn stop_share_ends_one_readers_link_and_leaves_the_others() {
    let (pool, alice, uuid) = setup().await;
    let bob = seed_user(&pool, "bob").await;
    review(&pool, alice, &uuid, stars_and_text(4.0, "Good.")).await;
    review(&pool, bob, &uuid, stars_and_text(2.0, "Meh.")).await;
    share_review(&pool, alice, &uuid, "alices").await.unwrap();
    share_review(&pool, bob, &uuid, "bobs").await.unwrap();
    let alices = list_shares(&pool)
        .await
        .unwrap()
        .into_iter()
        .find(|s| s.user_id == alice)
        .unwrap();

    assert!(stop_share(&pool, alices.review_id).await.unwrap());

    assert_eq!(load_shared_review(&pool, "alices").await.unwrap(), None);
    assert!(load_shared_review(&pool, "bobs").await.unwrap().is_some());
    // The review itself is untouched, and she can share it again on a new link.
    assert_eq!(
        share_review(&pool, alice, &uuid, "fresh").await.unwrap(),
        "fresh"
    );
}

#[tokio::test]
async fn stop_share_reports_false_when_there_is_no_such_link() {
    let (pool, _, _) = setup().await;
    assert!(!stop_share(&pool, 4242).await.unwrap());
}
