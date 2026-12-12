//! The smart-shelf `status` rule over all six reading statuses: `is` and
//! `is_not`, `unread` matching untouched books but not Want to read or DNF
//! ones, statuses set through the public write path.

use omnibus_shared::{MatchMode, ReadingStatus, RuleField, RuleOp, ShelfRule};

use super::super::*;
use super::make_user;
use crate::test_support::{choose_status, seed_discovery_fixture, uuid_by_title};

fn status_rule(op: RuleOp, value: &str) -> ShelfRule {
    ShelfRule {
        field: RuleField::Status,
        op,
        value: value.into(),
    }
}

/// Titles the rule matches for `owner`, sorted. The fixture has four books, all
/// within the preview's sample.
async fn matched_titles(pool: &sqlx::SqlitePool, owner: i64, rule: ShelfRule) -> Vec<String> {
    let preview = preview_rule(pool, owner, MatchMode::Any, &[rule])
        .await
        .unwrap();
    let mut titles: Vec<String> = preview.sample.into_iter().filter_map(|b| b.title).collect();
    titles.sort();
    titles
}

async fn choose(pool: &sqlx::SqlitePool, owner: i64, title: &str, status: ReadingStatus) {
    choose_status(pool, owner, &uuid_by_title(pool, title).await, status).await;
}

#[tokio::test]
async fn status_is_dnf_matches_only_dnf_books() {
    let (pool, _covers) = seed_discovery_fixture().await;
    let owner = make_user(&pool, "owner", false).await;
    choose(&pool, owner, "Saga: Book One", ReadingStatus::Dnf).await;
    choose(&pool, owner, "Saga: Book Two", ReadingStatus::Reading).await;
    choose(&pool, owner, "Standalone", ReadingStatus::Finished).await;

    let titles = matched_titles(&pool, owner, status_rule(RuleOp::Is, "dnf")).await;
    assert_eq!(titles, vec!["Saga: Book One"]);
}

#[tokio::test]
async fn status_is_unread_drops_a_book_marked_want_to_read() {
    let (pool, _covers) = seed_discovery_fixture().await;
    let owner = make_user(&pool, "owner", false).await;
    let rule = || status_rule(RuleOp::Is, "unread");
    assert_eq!(matched_titles(&pool, owner, rule()).await.len(), 4);

    choose(&pool, owner, "Standalone", ReadingStatus::WantToRead).await;
    let titles = matched_titles(&pool, owner, rule()).await;
    assert_eq!(
        titles,
        vec!["Other Story", "Saga: Book One", "Saga: Book Two"]
    );
}

#[tokio::test]
async fn status_is_not_finished_keeps_rereading_and_untouched_books() {
    let (pool, _covers) = seed_discovery_fixture().await;
    let owner = make_user(&pool, "owner", false).await;
    choose(&pool, owner, "Saga: Book One", ReadingStatus::Finished).await;
    choose(&pool, owner, "Saga: Book Two", ReadingStatus::Finished).await;
    choose(&pool, owner, "Saga: Book Two", ReadingStatus::Reading).await;

    let titles = matched_titles(&pool, owner, status_rule(RuleOp::IsNot, "finished")).await;
    assert_eq!(titles, vec!["Other Story", "Saga: Book Two", "Standalone"]);
}

#[tokio::test]
async fn status_is_not_unread_lists_every_book_with_another_status() {
    let (pool, _covers) = seed_discovery_fixture().await;
    let owner = make_user(&pool, "owner", false).await;
    choose(&pool, owner, "Saga: Book One", ReadingStatus::WantToRead).await;
    choose(&pool, owner, "Standalone", ReadingStatus::Dnf).await;

    let titles = matched_titles(&pool, owner, status_rule(RuleOp::IsNot, "unread")).await;
    assert_eq!(titles, vec!["Saga: Book One", "Standalone"]);
}
