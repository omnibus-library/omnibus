use super::*;

const TODDLER_BOOK: &str = "Moms on Call: Toddler Book by Jennifer Walker, Laura A Hunter EPUB";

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

/// Answer a search for exactly `query` with a server error.
async fn mount_failing_search_for(server: &MockServer, query: &str) {
    Mock::given(method("GET"))
        .and(path("/api/v1/search"))
        .and(query_param("query", query))
        .respond_with(ResponseTemplate::new(500))
        .mount(server)
        .await;
}

#[tokio::test]
async fn run_search_reaches_choose_when_prowlarr_fails_after_a_kept_result() {
    let server = MockServer::start().await;
    mount_search_for(
        &server,
        "Moms on Call",
        json!([release_named("g1", TODDLER_BOOK)]),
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
    assert_eq!(shown[0].title, TODDLER_BOOK);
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
