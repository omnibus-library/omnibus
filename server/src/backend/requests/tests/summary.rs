//! `GET /api/requests/summary`: request counts by state, the reader's own or everyone's.

use omnibus_shared::RequestSummary;

use super::*;

async fn counted(app: &Router, uri: &str, token: &str) -> RequestSummary {
    let res = send(app, "GET", uri, Some(token), None).await;
    assert_eq!(res.status(), StatusCode::OK, "{uri}");
    body_json(res).await
}

/// Ada and Grace each with one request for Dracula, still looking: the app and Ada's token.
async fn two_readers_looking() -> (Router, String, SqlitePool) {
    let (app, _, pool) = fixture_book_requests(true).await;
    let (ada, ada_token) = requester(&pool, "ada").await;
    let (grace, _) = requester(&pool, "grace").await;
    let dracula = seed_book(&pool, "Dracula").await;
    seed_request(&pool, ada, &dracula).await;
    seed_request(&pool, grace, &dracula).await;
    (app, ada_token, pool)
}

#[tokio::test]
async fn counts_only_the_readers_own_requests_by_default() {
    let (app, ada, _pool) = two_readers_looking().await;

    let counts = counted(&app, "/api/requests/summary", &ada).await;

    assert_eq!(
        counts,
        RequestSummary {
            looking: 1,
            ..RequestSummary::default()
        }
    );
}

#[tokio::test]
async fn counts_every_readers_requests_for_everyone() {
    let (app, ada, _pool) = two_readers_looking().await;

    let counts = counted(&app, "/api/requests/summary?scope=everyone", &ada).await;

    assert_eq!(counts.looking, 2);
}

#[tokio::test]
async fn lets_a_reader_without_the_request_permissions_count_everyones() {
    let (app, _, pool) = two_readers_looking().await;
    let (_, plain) = reader(&pool, "plain").await;

    let counts = counted(&app, "/api/requests/summary?scope=everyone", &plain).await;

    assert_eq!(counts.looking, 2);
}

#[tokio::test]
async fn answers_400_to_a_scope_that_isnt_mine_or_everyone() {
    let (app, ada, _pool) = two_readers_looking().await;

    let res = send(
        &app,
        "GET",
        "/api/requests/summary?scope=household",
        Some(&ada),
        None,
    )
    .await;

    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}

#[tokio::test]
async fn answers_500_when_the_database_fails() {
    let (app, ada, pool) = two_readers_looking().await;
    // Not a closed pool: sign-in would fail first, before the count runs.
    sqlx::query("DROP TABLE book_requests")
        .execute(&pool)
        .await
        .unwrap();

    let res = send(&app, "GET", "/api/requests/summary", Some(&ada), None).await;

    assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
}
