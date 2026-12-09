//! A club's books: starting and finishing, the library-record rule, history,
//! up next with each permission branch, a purged book letting go of both, and
//! a wishlist removal keeping a book a club holds and can still start.

use omnibus_shared::physical::WishlistSource;
use omnibus_shared::ClubVisibility;

use crate::clubs::books::{books_read, current_book, past_books, up_next};
use crate::physical::{
    add_wishlist_entry, create_fileless_book, delete_fileless_book, remove_wishlist_entry,
    FilelessBook,
};
use crate::test_support::CoversTempDir;

use super::*;

#[tokio::test]
async fn start_book_makes_it_current_and_takes_it_off_up_next() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    seed_library(&pool, owner).await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    let id = club.summary.id;
    suggest_book(&pool, owner, id, "uuid-1").await.unwrap();
    start_book(&pool, owner, id, "uuid-1").await.unwrap();
    let club = get_club(&pool, owner, id).await.unwrap();
    let current = club.summary.current_book.unwrap();
    assert_eq!(current.book.unique_identifier.as_deref(), Some("uuid-1"));
    assert!(current.finished_at.is_none());
    assert!(club.up_next.is_empty());
}

#[tokio::test]
async fn start_book_refuses_a_second_current_book() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    seed_library(&pool, owner).await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    start_book(&pool, owner, club.summary.id, "uuid-1")
        .await
        .unwrap();
    assert!(matches!(
        start_book(&pool, owner, club.summary.id, "uuid-2").await,
        Err(ClubError::Invalid(_))
    ));
}

#[tokio::test]
async fn club_books_index_refuses_a_second_current_row() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    let insert = "INSERT INTO club_books (club_id, book_uuid) VALUES (?, ?)";
    sqlx::query(insert)
        .bind(club.summary.id)
        .bind("a")
        .execute(&pool)
        .await
        .unwrap();
    let second = sqlx::query(insert)
        .bind(club.summary.id)
        .bind("b")
        .execute(&pool)
        .await;
    assert!(second.is_err());
}

#[tokio::test]
async fn start_book_takes_a_wishlist_only_book_with_no_files() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    seed_library(&pool, owner).await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    start_book(&pool, owner, club.summary.id, "uuid-2")
        .await
        .unwrap();
    let club = get_club(&pool, owner, club.summary.id).await.unwrap();
    // Clients read "no file in the library" from empty formats.
    assert!(club.summary.current_book.unwrap().book.formats.is_empty());
    finish_book(&pool, owner, club.summary.id).await.unwrap();
    start_book(&pool, owner, club.summary.id, "uuid-1")
        .await
        .unwrap();
    let club = get_club(&pool, owner, club.summary.id).await.unwrap();
    assert!(!club.summary.current_book.unwrap().book.formats.is_empty());
}

#[tokio::test]
async fn start_book_takes_a_physical_only_book() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    seed_library(&pool, owner).await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    start_book(&pool, owner, club.summary.id, "uuid-3")
        .await
        .unwrap();
}

#[tokio::test]
async fn start_book_answers_not_found_for_a_book_without_a_record() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    seed_library(&pool, owner).await;
    let club = make_club(&pool, owner, ClubVisibility::Private).await;
    for uuid in ["uuid-4", "no-such-book"] {
        assert!(matches!(
            start_book(&pool, owner, club.summary.id, uuid).await,
            Err(ClubError::NotFound("book"))
        ));
    }
}

#[tokio::test]
async fn start_book_is_forbidden_to_a_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    seed_library(&pool, owner).await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    assert!(matches!(
        start_book(&pool, member, id, "uuid-1").await,
        Err(ClubError::Forbidden)
    ));
}

#[tokio::test]
async fn finish_book_moves_it_to_the_top_of_the_history() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    seed_library(&pool, owner).await;
    let id = make_club(&pool, owner, ClubVisibility::Private)
        .await
        .summary
        .id;
    start_book(&pool, owner, id, "uuid-1").await.unwrap();
    finish_book(&pool, owner, id).await.unwrap();
    start_book(&pool, owner, id, "uuid-2").await.unwrap();
    finish_book(&pool, owner, id).await.unwrap();
    // The same book may be read again.
    start_book(&pool, owner, id, "uuid-1").await.unwrap();
    let club = get_club(&pool, owner, id).await.unwrap();
    assert_eq!(club.summary.books_read, 2);
    assert_eq!(club.past_books.len(), 2);
    assert!(club.past_books.iter().all(|b| b.finished_at.is_some()));
    assert!(club.summary.current_book.is_some());
}

#[tokio::test]
async fn finish_book_answers_not_found_between_books() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let id = make_club(&pool, owner, ClubVisibility::Private)
        .await
        .summary
        .id;
    assert!(matches!(
        finish_book(&pool, owner, id).await,
        Err(ClubError::NotFound("current book"))
    ));
}

#[tokio::test]
async fn finish_book_is_forbidden_to_a_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    seed_library(&pool, owner).await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    start_book(&pool, owner, id, "uuid-1").await.unwrap();
    assert!(matches!(
        finish_book(&pool, member, id).await,
        Err(ClubError::Forbidden)
    ));
}

#[tokio::test]
async fn suggest_book_appends_in_order_under_the_suggesters_name() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "maya").await;
    seed_library(&pool, owner).await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    suggest_book(&pool, member, id, "uuid-2").await.unwrap();
    suggest_book(&pool, owner, id, "uuid-3").await.unwrap();
    let club = get_club(&pool, owner, id).await.unwrap();
    let order: Vec<_> = club
        .up_next
        .iter()
        .map(|s| s.book.unique_identifier.clone().unwrap())
        .collect();
    assert_eq!(order, ["uuid-2", "uuid-3"]);
    assert_eq!(club.up_next[0].suggested_by.as_ref().unwrap().name, "maya");
}

#[tokio::test]
async fn suggest_book_refuses_a_book_already_on_the_list() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    seed_library(&pool, owner).await;
    let id = make_club(&pool, owner, ClubVisibility::Private)
        .await
        .summary
        .id;
    suggest_book(&pool, owner, id, "uuid-1").await.unwrap();
    assert!(matches!(
        suggest_book(&pool, owner, id, "uuid-1").await,
        Err(ClubError::Invalid(_))
    ));
    assert_eq!(get_club(&pool, owner, id).await.unwrap().up_next.len(), 1);
}

#[tokio::test]
async fn suggest_book_is_forbidden_to_an_outsider_of_an_open_club() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let outsider = reader(&pool, "outsider").await;
    seed_library(&pool, owner).await;
    let id = make_club(&pool, owner, ClubVisibility::Open)
        .await
        .summary
        .id;
    assert!(matches!(
        suggest_book(&pool, outsider, id, "uuid-1").await,
        Err(ClubError::Forbidden)
    ));
}

#[tokio::test]
async fn remove_suggestion_lets_a_member_remove_their_own() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    seed_library(&pool, owner).await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    suggest_book(&pool, member, id, "uuid-1").await.unwrap();
    remove_suggestion(&pool, member, id, "uuid-1")
        .await
        .unwrap();
    assert!(get_club(&pool, owner, id).await.unwrap().up_next.is_empty());
}

#[tokio::test]
async fn remove_suggestion_is_forbidden_on_someone_elses_for_a_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    seed_library(&pool, owner).await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    suggest_book(&pool, owner, id, "uuid-1").await.unwrap();
    suggest_book(&pool, member, id, "uuid-2").await.unwrap();
    assert!(matches!(
        remove_suggestion(&pool, member, id, "uuid-1").await,
        Err(ClubError::Forbidden)
    ));
    // The owner may remove anyone's.
    remove_suggestion(&pool, owner, id, "uuid-2").await.unwrap();
}

#[tokio::test]
async fn remove_suggestion_answers_not_found_for_a_book_not_on_the_list() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    seed_library(&pool, owner).await;
    let id = make_club(&pool, owner, ClubVisibility::Private)
        .await
        .summary
        .id;
    assert!(matches!(
        remove_suggestion(&pool, owner, id, "uuid-1").await,
        Err(ClubError::NotFound("suggestion"))
    ));
}

#[tokio::test]
async fn reorder_suggestions_puts_the_list_in_the_given_order() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    seed_library(&pool, owner).await;
    let id = make_club(&pool, owner, ClubVisibility::Private)
        .await
        .summary
        .id;
    for uuid in ["uuid-1", "uuid-2", "uuid-3"] {
        suggest_book(&pool, owner, id, uuid).await.unwrap();
    }
    let order = ["uuid-3".to_string(), "uuid-1".into(), "uuid-2".into()];
    reorder_suggestions(&pool, owner, id, &order).await.unwrap();
    let club = get_club(&pool, owner, id).await.unwrap();
    let listed: Vec<_> = club
        .up_next
        .iter()
        .map(|s| s.book.unique_identifier.clone().unwrap())
        .collect();
    assert_eq!(listed, order);
}

#[tokio::test]
async fn reorder_suggestions_refuses_an_order_missing_a_book() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    seed_library(&pool, owner).await;
    let id = make_club(&pool, owner, ClubVisibility::Private)
        .await
        .summary
        .id;
    suggest_book(&pool, owner, id, "uuid-1").await.unwrap();
    suggest_book(&pool, owner, id, "uuid-2").await.unwrap();
    let order = ["uuid-2".to_string(), "uuid-2".into()];
    assert!(matches!(
        reorder_suggestions(&pool, owner, id, &order).await,
        Err(ClubError::Invalid(_))
    ));
}

#[tokio::test]
async fn reorder_suggestions_is_forbidden_to_a_member() {
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let member = reader(&pool, "member").await;
    let id = club_with_member(&pool, owner, member, ClubVisibility::Private).await;
    assert!(matches!(
        reorder_suggestions(&pool, member, id, &[]).await,
        Err(ClubError::Forbidden)
    ));
}

/// A wishlist-only book `user` wants, minted the way a wishlist add mints one,
/// so removing the entry purges the book unless a club holds it.
async fn wished_book(pool: &SqlitePool, user: Viewer, title: &str) -> String {
    let uuid = create_fileless_book(
        pool,
        FilelessBook {
            title: title.into(),
            authors: vec!["Ada Lovelace".into()],
            isbn: None,
            pubdate: None,
            description: None,
            cover: None,
        },
    )
    .await
    .unwrap();
    add_wishlist_entry(pool, user.user_id, &uuid, WishlistSource::Search)
        .await
        .unwrap();
    uuid
}

#[tokio::test]
async fn start_book_takes_another_book_after_the_current_one_is_purged() {
    let _covers = CoversTempDir::new("club_current_purged");
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    seed_library(&pool, owner).await;
    let id = make_club(&pool, owner, ClubVisibility::Private)
        .await
        .summary
        .id;
    let wanted = wished_book(&pool, owner, "Wanted").await;
    start_book(&pool, owner, id, &wanted).await.unwrap();
    delete_fileless_book(&pool, &wanted).await.unwrap();

    start_book(&pool, owner, id, "uuid-1").await.unwrap();
    let club = get_club(&pool, owner, id).await.unwrap();
    let current = club.summary.current_book.unwrap();
    assert_eq!(current.book.unique_identifier.as_deref(), Some("uuid-1"));
}

#[tokio::test]
async fn reorder_suggestions_takes_the_remaining_list_after_a_suggested_book_is_purged() {
    let _covers = CoversTempDir::new("club_suggestion_purged");
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    seed_library(&pool, owner).await;
    let id = make_club(&pool, owner, ClubVisibility::Private)
        .await
        .summary
        .id;
    let wanted = wished_book(&pool, owner, "Wanted").await;
    for uuid in ["uuid-1", wanted.as_str(), "uuid-3"] {
        suggest_book(&pool, owner, id, uuid).await.unwrap();
    }
    delete_fileless_book(&pool, &wanted).await.unwrap();

    let order = ["uuid-3".to_string(), "uuid-1".into()];
    reorder_suggestions(&pool, owner, id, &order).await.unwrap();
    let club = get_club(&pool, owner, id).await.unwrap();
    let listed: Vec<_> = club
        .up_next
        .iter()
        .map(|s| s.book.unique_identifier.clone().unwrap())
        .collect();
    assert_eq!(listed, order);
}

#[tokio::test]
async fn remove_wishlist_entry_keeps_a_wishlist_only_book_a_club_holds() {
    let _covers = CoversTempDir::new("club_wishlist_kept");
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let id = make_club(&pool, owner, ClubVisibility::Private)
        .await
        .summary
        .id;
    let past = wished_book(&pool, owner, "Past").await;
    let current = wished_book(&pool, owner, "Current").await;
    let next = wished_book(&pool, owner, "Next").await;
    start_book(&pool, owner, id, &past).await.unwrap();
    finish_book(&pool, owner, id).await.unwrap();
    start_book(&pool, owner, id, &current).await.unwrap();
    suggest_book(&pool, owner, id, &next).await.unwrap();

    for uuid in [&past, &current, &next] {
        let removal = remove_wishlist_entry(&pool, owner.user_id, uuid)
            .await
            .unwrap();
        assert!(!removal.book_deleted, "a club still holds {uuid}");
    }

    let uuid_of = |b: &omnibus_shared::EbookMetadata| b.unique_identifier.clone();
    let held = current_book(&pool, id).await.unwrap().unwrap();
    assert_eq!(uuid_of(&held.book), Some(current));
    let finished = past_books(&pool, id).await.unwrap();
    assert_eq!(finished.len(), 1);
    assert_eq!(uuid_of(&finished[0].book), Some(past));
    assert_eq!(books_read(&pool, id).await.unwrap(), 1);
    let queued = up_next(&pool, id).await.unwrap();
    assert_eq!(queued.len(), 1);
    assert_eq!(uuid_of(&queued[0].book), Some(next));
}

#[tokio::test]
async fn start_book_takes_a_suggested_wishlist_only_book_after_its_wishlist_entry_is_removed() {
    let _covers = CoversTempDir::new("club_suggested_unwished");
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let id = make_club(&pool, owner, ClubVisibility::Private)
        .await
        .summary
        .id;
    let next = wished_book(&pool, owner, "Next").await;
    suggest_book(&pool, owner, id, &next).await.unwrap();
    remove_wishlist_entry(&pool, owner.user_id, &next)
        .await
        .unwrap();

    start_book(&pool, owner, id, &next).await.unwrap();
    let held = current_book(&pool, id).await.unwrap().unwrap();
    assert_eq!(held.book.unique_identifier, Some(next));
    assert!(up_next(&pool, id).await.unwrap().is_empty());
}

#[tokio::test]
async fn start_book_rereads_a_finished_wishlist_only_book_after_its_wishlist_entry_is_removed() {
    let _covers = CoversTempDir::new("club_finished_unwished");
    let pool = pool().await;
    let owner = reader(&pool, "owner").await;
    let id = make_club(&pool, owner, ClubVisibility::Private)
        .await
        .summary
        .id;
    let past = wished_book(&pool, owner, "Past").await;
    start_book(&pool, owner, id, &past).await.unwrap();
    finish_book(&pool, owner, id).await.unwrap();
    remove_wishlist_entry(&pool, owner.user_id, &past)
        .await
        .unwrap();

    start_book(&pool, owner, id, &past).await.unwrap();
    let held = current_book(&pool, id).await.unwrap().unwrap();
    assert_eq!(held.book.unique_identifier, Some(past));
    assert_eq!(books_read(&pool, id).await.unwrap(), 1);
}
