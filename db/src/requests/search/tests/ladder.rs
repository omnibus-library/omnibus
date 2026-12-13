//! How the ladder of queries is climbed: what each query adds, when it stops, and what it keeps.

use std::os::unix::fs::PermissionsExt;
use std::sync::Arc;

use tokio::sync::Notify;

use super::*;

const TODDLER_BOOK: &str = "Moms on Call: Toddler Book by Jennifer Walker, Laura A Hunter EPUB";
const BABY_BOOK: &str = "Moms on Call: Baby Book by Jennifer Walker, Laura A Hunter EPUB";
/// Matches the whole title, and is a weak enough format that nothing is badged the best match.
const FULL_TITLE_BOOK: &str = "Moms on Call – Toddlers: 15 Months-4 Years by Laura Hunter CBZ";

/// Answer a search for exactly `query` with a server error.
async fn mount_failing_search_for(server: &MockServer, query: &str) {
    Mock::given(method("GET"))
        .and(path("/api/v1/search"))
        .and(query_param("query", query))
        .respond_with(ResponseTemplate::new(500))
        .mount(server)
        .await;
}

/// Search once with the first book's release on offer, then give every version up and put the
/// request back to `looking`, as a request is after its picked version failed.
async fn search_then_give_every_version_up(pool: &SqlitePool) -> i64 {
    let id = looking_request(pool).await;
    run_search(pool, id).await.unwrap();
    sqlx::query("UPDATE book_request_results SET rejected = 1, tried = 1 WHERE request_id = ?")
        .bind(id)
        .execute(pool)
        .await
        .unwrap();
    sqlx::query("UPDATE book_requests SET state = 'looking' WHERE id = ?")
        .bind(id)
        .execute(pool)
        .await
        .unwrap();
    id
}

/// An `ebook-convert` that exits 0 and adds a line to the returned file each time it runs.
fn counting_converter(dir: &std::path::Path) -> (String, std::path::PathBuf) {
    let runs = dir.join("runs");
    let converter = dir.join("ebook-convert");
    let script = format!("#!/bin/sh\necho run >> '{}'\n", runs.display());
    std::fs::write(&converter, script).unwrap();
    std::fs::set_permissions(&converter, std::fs::Permissions::from_mode(0o755)).unwrap();
    (converter.display().to_string(), runs)
}

#[tokio::test]
async fn run_search_reaches_choose_when_only_the_short_title_finds_the_release() {
    let server = MockServer::start().await;
    mount_search_for(
        &server,
        "Moms on Call",
        json!([release_named("g1", TODDLER_BOOK)]),
    )
    .await;
    mount_search(&server, json!([])).await;
    let pool = pool_with_prowlarr(&server.uri()).await;
    let id = looking_request_for(&pool, RequestKind::Ebook, MOMS_TITLE, MOMS_AUTHOR).await;

    run_search(&pool, id).await.unwrap();

    assert_eq!(row(&pool, id).await.state, RequestState::Choose);
    let shown = store::versions(&pool, id).await.unwrap();
    assert_eq!(shown.len(), 1);
    assert_eq!(shown[0].title, TODDLER_BOOK);
    assert!(!shown[0].best_match);
    assert_eq!(asked_queries(&server).await, MOMS_QUERIES);
}

#[tokio::test]
async fn run_search_asks_one_query_when_the_full_title_finds_the_best_match() {
    let server = MockServer::start().await;
    Mock::given(method("GET"))
        .and(path("/api/v1/search"))
        .respond_with(ResponseTemplate::new(200).set_body_json(json!([good_release()])))
        .expect(1)
        .mount(&server)
        .await;
    let pool = pool_with_prowlarr(&server.uri()).await;
    let id = looking_request(&pool).await;

    run_search(&pool, id).await.unwrap();

    assert_eq!(row(&pool, id).await.state, RequestState::Choose);
    assert_eq!(asked_queries(&server).await, ["Dracula"]);
}

#[tokio::test]
async fn run_search_offers_a_release_two_queries_returned_once() {
    let server = MockServer::start().await;
    let annotated = release_named("g1", "Bram Stoker - Dracula (Annotated) CBZ");
    mount_search(&server, json!([annotated])).await;
    let pool = pool_with_prowlarr(&server.uri()).await;
    let id = looking_request(&pool).await;

    run_search(&pool, id).await.unwrap();

    assert_eq!(asked_queries(&server).await, ["Dracula", "Dracula Stoker"]);
    let shown = store::versions(&pool, id).await.unwrap();
    assert_eq!(shown.len(), 1);
    assert!(!shown[0].best_match);
}

#[tokio::test]
async fn run_search_never_badges_a_sibling_book_found_by_the_short_title() {
    let server = MockServer::start().await;
    let siblings = json!([
        release_named(
            "g1",
            "Moms on Call: Baby Book by Jennifer Walker, Laura A Hunter EPUB"
        ),
        release_named("g2", TODDLER_BOOK),
        release_named(
            "g3",
            "Moms on Call: Basic Baby Care by Jennifer Walker, Laura A Hunter EPUB"
        ),
    ]);
    mount_search_for(&server, "Moms on Call", siblings).await;
    mount_search(&server, json!([])).await;
    let pool = pool_with_prowlarr(&server.uri()).await;
    let id = looking_request_for(&pool, RequestKind::Ebook, MOMS_TITLE, MOMS_AUTHOR).await;

    run_search(&pool, id).await.unwrap();

    assert_eq!(row(&pool, id).await.state, RequestState::Choose);
    let shown = store::versions(&pool, id).await.unwrap();
    assert_eq!(shown.len(), 3);
    assert!(shown.iter().all(|version| !version.best_match));
}

#[tokio::test]
async fn run_search_searches_the_audiobook_category_with_the_same_queries() {
    let server = MockServer::start().await;
    mount_search(&server, json!([])).await;
    let pool = pool_with_prowlarr(&server.uri()).await;
    let id = looking_request_for(&pool, RequestKind::Audiobook, MOMS_TITLE, MOMS_AUTHOR).await;

    run_search(&pool, id).await.unwrap();

    assert_eq!(asked_queries(&server).await, MOMS_QUERIES);
    let calls = search_calls(&server).await;
    let categories: Vec<Option<String>> = calls.iter().map(|c| param(c, "categories")).collect();
    assert_eq!(
        categories,
        vec![Some("3030".to_string()); MOMS_QUERIES.len()]
    );
}

#[tokio::test]
async fn run_search_reaches_choose_when_prowlarr_fails_after_a_kept_result_that_matches_the_full_title(
) {
    let server = MockServer::start().await;
    mount_search_for(
        &server,
        "Moms on Call",
        json!([release_named("g1", FULL_TITLE_BOOK)]),
    )
    .await;
    mount_failing_search_for(&server, "Toddlers: 15 Months-4 Years").await;
    mount_search(&server, json!([])).await;
    let pool = pool_with_prowlarr(&server.uri()).await;
    let id = looking_request_for(&pool, RequestKind::Ebook, MOMS_TITLE, MOMS_AUTHOR).await;

    run_search(&pool, id).await.unwrap();

    assert_eq!(row(&pool, id).await.state, RequestState::Choose);
    let shown = store::versions(&pool, id).await.unwrap();
    assert_eq!(shown.len(), 1);
    assert_eq!(shown[0].title, FULL_TITLE_BOOK);
    assert_eq!(asked_queries(&server).await, MOMS_QUERIES[..3]);
}

#[tokio::test]
async fn run_search_gets_stuck_search_failed_when_prowlarr_fails_after_only_a_short_title_match() {
    let server = MockServer::start().await;
    mount_search_for(
        &server,
        "Moms on Call",
        json!([release_named("g1", BABY_BOOK)]),
    )
    .await;
    mount_failing_search_for(&server, "Toddlers: 15 Months-4 Years").await;
    mount_search(&server, json!([])).await;
    let pool = pool_with_prowlarr(&server.uri()).await;
    let id = looking_request_for(&pool, RequestKind::Ebook, MOMS_TITLE, MOMS_AUTHOR).await;

    run_search(&pool, id).await.unwrap();

    let stuck = row(&pool, id).await;
    assert_eq!(stuck.state, RequestState::Stuck);
    assert_eq!(stuck.stuck_reason, Some(StuckReason::SearchFailed));
    assert_eq!(asked_queries(&server).await, MOMS_QUERIES[..3]);
}

#[tokio::test]
async fn run_search_gets_stuck_search_failed_when_prowlarr_fails_after_only_dropped_results() {
    let server = MockServer::start().await;
    let other_book = release_named("g1", "Frankenstein - Mary Shelley EPUB");
    mount_search_for(&server, "Dracula", json!([other_book])).await;
    mount_failing_search_for(&server, "Dracula Stoker").await;
    let pool = pool_with_prowlarr(&server.uri()).await;
    let id = looking_request(&pool).await;

    run_search(&pool, id).await.unwrap();

    let stuck = row(&pool, id).await;
    assert_eq!(stuck.state, RequestState::Stuck);
    assert_eq!(stuck.stuck_reason, Some(StuckReason::SearchFailed));
}

#[tokio::test]
async fn run_search_asks_no_further_query_once_the_request_is_cancelled() {
    let server = MockServer::start().await;
    let first_asked = Arc::new(Notify::new());
    let signal = Arc::clone(&first_asked);
    Mock::given(method("GET"))
        .and(path("/api/v1/search"))
        .respond_with(move |_: &Request| {
            signal.notify_one();
            ResponseTemplate::new(200)
                .set_body_json(json!([]))
                .set_delay(Duration::from_millis(300))
        })
        .mount(&server)
        .await;
    let pool = pool_with_prowlarr(&server.uri()).await;
    let id = looking_request(&pool).await;
    let cancel = {
        let pool = pool.clone();
        tokio::spawn(async move {
            first_asked.notified().await;
            store::cancel(&pool, id, 1, 0).await.unwrap();
        })
    };

    run_search(&pool, id).await.unwrap();

    cancel.await.unwrap();
    assert_eq!(row(&pool, id).await.state, RequestState::Cancelled);
    assert_eq!(asked_queries(&server).await, ["Dracula"]);
}

#[tokio::test]
async fn run_search_keeps_asking_for_other_versions_when_the_best_match_was_given_up() {
    let server = MockServer::start().await;
    mount_search_for(&server, "Dracula", json!([good_release()])).await;
    let pool = pool_with_prowlarr(&server.uri()).await;
    let id = search_then_give_every_version_up(&pool).await;
    let pdf = release_named("g2", "Dracula - Bram Stoker PDF");
    mount_search_for(&server, "Dracula Stoker", json!([pdf])).await;

    run_search(&pool, id).await.unwrap();

    assert_eq!(row(&pool, id).await.state, RequestState::Choose);
    let shown = store::versions(&pool, id).await.unwrap();
    let offered: Vec<&str> = shown
        .iter()
        .filter(|v| !v.rejected)
        .map(|v| v.title.as_str())
        .collect();
    assert_eq!(offered, ["Dracula - Bram Stoker PDF"]);
    assert_eq!(
        asked_queries(&server).await,
        ["Dracula", "Dracula", "Dracula Stoker"]
    );
}

#[tokio::test]
async fn run_search_says_every_version_was_given_up_when_only_a_given_up_version_comes_back() {
    let server = MockServer::start().await;
    mount_search(&server, json!([good_release()])).await;
    let pool = pool_with_prowlarr(&server.uri()).await;
    let id = search_then_give_every_version_up(&pool).await;

    run_search(&pool, id).await.unwrap();

    let stuck = row(&pool, id).await;
    assert_eq!(stuck.state, RequestState::Stuck);
    assert_eq!(stuck.stuck_reason, Some(StuckReason::NotFound));
    assert_eq!(
        stuck.stuck_detail.as_deref(),
        Some("every version worth offering had already been tried and given up")
    );
}

#[tokio::test]
async fn run_search_probes_the_converter_once_however_many_queries_name_a_convertible_format() {
    let dir = tempfile::TempDir::new().unwrap();
    let (converter, runs) = counting_converter(dir.path());
    let server = MockServer::start().await;
    let annotated = release_named("g1", "Bram Stoker - Dracula (Annotated) AZW3");
    mount_search(&server, json!([annotated])).await;
    let pool = pool_with_prowlarr(&server.uri()).await;
    set_converter(&pool, &converter).await;
    let id = looking_request(&pool).await;

    run_search(&pool, id).await.unwrap();

    assert_eq!(row(&pool, id).await.state, RequestState::Choose);
    assert_eq!(asked_queries(&server).await.len(), 2);
    assert_eq!(std::fs::read_to_string(runs).unwrap().lines().count(), 1);
}
