use super::*;

/// Exactly 80 characters, 81 bytes: the accent makes a cut counted in bytes land elsewhere.
/// Nothing in it makes the ladder ask more than the title.
const EIGHTY_CHARS: &str =
    "abcdéfgh abcdefgh abcdefgh abcdefgh abcdefgh abcdefgh abcdefgh abcdefgh abcdefgh";

const DOWN_UNTIL: &str = "2030-01-01T00:00:00Z";

/// The stuck detail of a request for `title`, with no author, that finds nothing.
async fn detail_of_empty_search_for(title: &str) -> String {
    let server = MockServer::start().await;
    mount_search(&server, json!([])).await;
    mount_indexer_status(&server, json!([])).await;
    let pool = pool_with_prowlarr(&server.uri()).await;
    let id = looking_request_for(&pool, RequestKind::Ebook, title, "").await;

    run_search(&pool, id).await.unwrap();

    row(&pool, id).await.stuck_detail.unwrap()
}

/// The stuck detail of a Dracula request that finds nothing while Prowlarr reports `status`
/// for an indexer. `list` is Prowlarr's indexer list, which cannot be read when `None`.
async fn detail_with_status_for_indexer_3(list: Option<Value>, status: Value) -> String {
    let server = MockServer::start().await;
    mount_search(&server, json!([])).await;
    mount_indexer_status(&server, json!([status])).await;
    if let Some(list) = list {
        mount_indexers(&server, list).await;
    }
    let pool = pool_with_prowlarr(&server.uri()).await;
    let id = looking_request(&pool).await;

    run_search(&pool, id).await.unwrap();

    row(&pool, id).await.stuck_detail.unwrap()
}

#[tokio::test]
async fn run_search_lists_every_query_it_asked_when_nothing_is_found() {
    let server = MockServer::start().await;
    mount_search(&server, json!([])).await;
    mount_indexer_status(&server, json!([])).await;
    let pool = pool_with_prowlarr(&server.uri()).await;
    let id = looking_request_for(&pool, RequestKind::Ebook, MOMS_TITLE, MOMS_AUTHOR).await;

    run_search(&pool, id).await.unwrap();

    assert_eq!(
        row(&pool, id).await.stuck_detail.as_deref(),
        Some(
            "searched for “Moms on Call – Toddlers: 15 Months-4 Years”, “Moms on Call”, \
             “Toddlers: 15 Months-4 Years”, “Moms on Call Toddlers 15 Months 4 Years”, \
             “Moms on Call – Toddlers: 15 Months-IV Years”, “Moms on Call Hunter”: \
             no results came back"
        )
    );
}

#[tokio::test]
async fn run_search_cuts_a_long_query_short_in_the_detail() {
    let title = format!("{EIGHTY_CHARS}x");

    let detail = detail_of_empty_search_for(&title).await;

    assert_eq!(
        detail,
        format!("searched for “{EIGHTY_CHARS}…”: no results came back")
    );
}

#[tokio::test]
async fn run_search_keeps_a_query_of_exactly_eighty_characters_whole_in_the_detail() {
    let detail = detail_of_empty_search_for(EIGHTY_CHARS).await;

    assert_eq!(
        detail,
        format!("searched for “{EIGHTY_CHARS}”: no results came back")
    );
}

#[tokio::test]
async fn run_search_names_the_indexers_that_are_off_out_of_the_enabled_ones() {
    let mut list: Vec<Value> = (1..=14)
        .map(|id| indexer(id, &format!("Indexer {id}"), true))
        .collect();
    list[2] = indexer(3, "TorrentDownload", true);
    list.push(indexer(15, "Switched off", false));
    let status = json!({"id": 1, "indexerId": 3, "disabledTill": DOWN_UNTIL});

    let detail = detail_with_status_for_indexer_3(Some(json!(list)), status).await;

    assert!(
        detail.ends_with("; 1 of 14 indexers off (TorrentDownload until 2030-01-01T00:00:00Z)"),
        "{detail}"
    );
}

#[tokio::test]
async fn run_search_says_an_indexer_is_failing_when_prowlarr_gives_no_return_time() {
    let list = json!([
        indexer(3, "TorrentDownload", true),
        indexer(4, "Books", true)
    ]);
    let status = json!({"id": 1, "indexerId": 3});

    let detail = detail_with_status_for_indexer_3(Some(list), status).await;

    assert!(
        detail.ends_with("; 1 of 2 indexers off (TorrentDownload failing)"),
        "{detail}"
    );
}

#[tokio::test]
async fn run_search_names_an_indexer_missing_from_the_list_by_its_id() {
    let list = json!([indexer(4, "Books", true)]);
    let status = json!({"id": 1, "indexerId": 3, "disabledTill": DOWN_UNTIL});

    let detail = detail_with_status_for_indexer_3(Some(list), status).await;

    assert!(
        detail.ends_with("; 1 of 1 indexers off (indexer 3 disabled until 2030-01-01T00:00:00Z)"),
        "{detail}"
    );
}

#[tokio::test]
async fn run_search_names_indexers_by_id_when_the_indexer_list_cannot_be_read() {
    let status = json!({"id": 1, "indexerId": 3, "disabledTill": DOWN_UNTIL});

    let detail = detail_with_status_for_indexer_3(None, status).await;

    assert!(
        detail.ends_with("; indexer 3 disabled until 2030-01-01T00:00:00Z"),
        "{detail}"
    );
}
