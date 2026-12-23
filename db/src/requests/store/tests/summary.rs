//! The request counts the Requests widget draws: one reader's or everyone's, by state.

use omnibus_shared::RequestSummary;

use super::*;

const DAY: i64 = 24 * 60 * 60;

/// A request by `user` for a new book titled `title`, moved into `state`: its id.
async fn seed_in(pool: &SqlitePool, user: i64, title: &str, state: &str) -> i64 {
    let book = seed_book(pool, title).await;
    let id = seed_request(pool, user, &book).await;
    update(pool, id, &format!("state = '{state}', updated_at = {NOW}")).await;
    id
}

#[tokio::test]
async fn counts_each_state_for_one_reader() {
    let pool = pool().await;
    let ada = seed_user(&pool, "ada").await;
    let grace = seed_user(&pool, "grace").await;
    for state in [
        "looking",
        "choose",
        "chosen",
        "on_its_way",
        "ready",
        "stuck",
        "cancelled",
    ] {
        seed_in(&pool, ada, state, state).await;
    }
    seed_in(&pool, grace, "Carmilla", "ready").await;

    let counts = summary(&pool, Some(ada), NOW).await.unwrap();

    assert_eq!(
        counts,
        RequestSummary {
            looking: 1,
            choose: 1,
            chosen: 1,
            on_its_way: 1,
            ready: 1,
            stuck: 1,
            cancelled: 1,
        }
    );
}

#[tokio::test]
async fn counts_every_reader_for_everyone() {
    let pool = pool().await;
    let ada = seed_user(&pool, "ada").await;
    let grace = seed_user(&pool, "grace").await;
    seed_in(&pool, ada, "Dracula", "ready").await;
    seed_in(&pool, grace, "Carmilla", "ready").await;
    seed_in(&pool, grace, "Varney", "looking").await;

    let counts = summary(&pool, None, NOW).await.unwrap();

    assert_eq!(
        counts,
        RequestSummary {
            ready: 2,
            looking: 1,
            ..RequestSummary::default()
        }
    );
}

#[tokio::test]
async fn drops_cancellations_older_than_30_days() {
    let pool = pool().await;
    let ada = seed_user(&pool, "ada").await;
    seed_in(&pool, ada, "Dracula", "cancelled").await;
    let old = seed_in(&pool, ada, "Carmilla", "cancelled").await;
    update(&pool, old, &format!("updated_at = {}", NOW - 45 * DAY)).await;

    let counts = summary(&pool, Some(ada), NOW).await.unwrap();

    assert_eq!(counts.cancelled, 1);
}

#[tokio::test]
async fn reports_zero_for_every_state_without_requests() {
    let pool = pool().await;
    let ada = seed_user(&pool, "ada").await;

    let counts = summary(&pool, Some(ada), NOW).await.unwrap();

    assert_eq!(counts, RequestSummary::default());
}

#[tokio::test]
async fn leaves_out_a_request_whose_book_is_gone() {
    let pool = pool().await;
    let ada = seed_user(&pool, "ada").await;
    seed_in(&pool, ada, "Dracula", "looking").await;
    sqlx::query("DELETE FROM books")
        .execute(&pool)
        .await
        .unwrap();

    let counts = summary(&pool, Some(ada), NOW).await.unwrap();

    assert_eq!(counts, RequestSummary::default());
}
