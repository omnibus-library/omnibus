//! What a search that finds nothing says: every query asked, cut short, and the indexers off.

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

/// The stuck detail of a Dracula request that finds nothing while Prowlarr reports `statuses`
/// for its indexers. `list` is Prowlarr's indexer list, which cannot be read when `None`.
async fn detail_with_statuses(list: Option<Value>, statuses: Value) -> String {
    let server = MockServer::start().await;
    mount_search(&server, json!([])).await;
    mount_indexer_status(&server, statuses).await;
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
             “Moms on Call Hunter”: no results came back"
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

mod cut_short {
    use super::*;

    #[test]
    fn keeps_a_query_of_exactly_eighty_characters_whole() {
        assert_eq!(cut_short(EIGHTY_CHARS), EIGHTY_CHARS);
    }

    #[test]
    fn cuts_a_query_of_eighty_one_characters_after_the_eightieth() {
        let cut = cut_short(&format!("{EIGHTY_CHARS}x"));

        assert_eq!(cut, format!("{EIGHTY_CHARS}…"));
    }
}

#[tokio::test]
async fn run_search_names_the_indexers_that_are_off_out_of_the_enabled_ones() {
    let mut list: Vec<Value> = (1..=14)
        .map(|id| indexer(id, &format!("Indexer {id}"), true))
        .collect();
    list[2] = indexer(3, "TorrentDownload", true);
    list.push(indexer(15, "Switched off", false));
    let status = json!([{"id": 1, "indexerId": 3, "disabledTill": DOWN_UNTIL}]);

    let detail = detail_with_statuses(Some(json!(list)), status).await;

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
    let status = json!([{"id": 1, "indexerId": 3}]);

    let detail = detail_with_statuses(Some(list), status).await;

    assert!(
        detail.ends_with("; 1 of 2 indexers off (TorrentDownload failing)"),
        "{detail}"
    );
}

#[tokio::test]
async fn run_search_leaves_out_an_indexer_missing_from_the_list() {
    let list = json!([indexer(4, "Books", true)]);
    let status = json!([{"id": 1, "indexerId": 3, "disabledTill": DOWN_UNTIL}]);

    let detail = detail_with_statuses(Some(list), status).await;

    assert_eq!(
        detail,
        "searched for “Dracula”, “Dracula Stoker”: no results came back"
    );
}

#[tokio::test]
async fn run_search_leaves_out_an_indexer_that_is_switched_off_in_prowlarr() {
    let list = json!([indexer(3, "Retired", false), indexer(4, "Books", true)]);
    let statuses = json!([
        {"id": 1, "indexerId": 3, "disabledTill": DOWN_UNTIL},
        {"id": 2, "indexerId": 4, "disabledTill": DOWN_UNTIL},
    ]);

    let detail = detail_with_statuses(Some(list), statuses).await;

    assert!(
        detail.ends_with("; 1 of 1 indexers off (Books until 2030-01-01T00:00:00Z)"),
        "{detail}"
    );
}

#[tokio::test]
async fn run_search_names_indexers_by_id_when_the_indexer_list_cannot_be_read() {
    let status = json!([{"id": 1, "indexerId": 3, "disabledTill": DOWN_UNTIL}]);

    let detail = detail_with_statuses(None, status).await;

    assert!(
        detail.ends_with("; indexer 3 disabled until 2030-01-01T00:00:00Z"),
        "{detail}"
    );
}
