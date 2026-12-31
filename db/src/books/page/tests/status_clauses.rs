//! Status filter clauses on the keyset page: include and exclude over the
//! asking reader's own statuses, `unread` matching untouched books, and one
//! reader's statuses never showing through another's filter.

use omnibus_shared::FilterField::Status;
use omnibus_shared::FilterMode::{Exclude, Include};
use omnibus_shared::{FilterClause, ReadingStatus};

use super::shelf_clauses::{library_of, reader, titles_for};
use crate::test_support::{choose_status, seed_user};

#[tokio::test]
async fn status_include_lists_only_matching_books() {
    let (pool, uuids) = library_of(&["Alpha", "Bravo", "Charlie"]).await;
    let me = seed_user(&pool, "me").await;
    choose_status(&pool, me, &uuids[0], ReadingStatus::WantToRead).await;
    choose_status(&pool, me, &uuids[1], ReadingStatus::Reading).await;

    let clause = FilterClause::new(Status, Include, &["want_to_read"]);
    assert_eq!(titles_for(&pool, reader(me), vec![clause]).await, ["Alpha"]);
}

#[tokio::test]
async fn status_exclude_hides_dnf_and_finished() {
    let (pool, uuids) = library_of(&["Alpha", "Bravo", "Charlie", "Delta"]).await;
    let me = seed_user(&pool, "me").await;
    choose_status(&pool, me, &uuids[0], ReadingStatus::Dnf).await;
    choose_status(&pool, me, &uuids[1], ReadingStatus::Finished).await;
    choose_status(&pool, me, &uuids[2], ReadingStatus::Reading).await;

    let clause = FilterClause::new(Status, Exclude, &["dnf", "finished"]);
    let found = titles_for(&pool, reader(me), vec![clause]).await;
    assert_eq!(found, ["Charlie", "Delta"]);
}

#[tokio::test]
async fn status_filter_is_per_reader() {
    let (pool, uuids) = library_of(&["Alpha", "Bravo"]).await;
    let ann = seed_user(&pool, "ann").await;
    let bob = seed_user(&pool, "bob").await;
    choose_status(&pool, ann, &uuids[0], ReadingStatus::Reading).await;
    choose_status(&pool, bob, &uuids[1], ReadingStatus::Reading).await;

    let reading = || vec![FilterClause::new(Status, Include, &["reading"])];
    assert_eq!(titles_for(&pool, reader(ann), reading()).await, ["Alpha"]);
    assert_eq!(titles_for(&pool, reader(bob), reading()).await, ["Bravo"]);
}

#[tokio::test]
async fn status_include_unread_matches_untouched_books() {
    let (pool, uuids) = library_of(&["Alpha", "Bravo", "Charlie"]).await;
    let me = seed_user(&pool, "me").await;
    choose_status(&pool, me, &uuids[0], ReadingStatus::WantToRead).await;
    choose_status(&pool, me, &uuids[1], ReadingStatus::Finished).await;
    choose_status(&pool, me, &uuids[1], ReadingStatus::Unread).await;

    let clause = FilterClause::new(Status, Include, &["unread"]);
    let found = titles_for(&pool, reader(me), vec![clause]).await;
    assert_eq!(found, ["Bravo", "Charlie"]);
}
