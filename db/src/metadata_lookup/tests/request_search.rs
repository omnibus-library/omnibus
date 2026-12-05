//! `search_provider_by_title_for_request`: the request and wishlist pickers' title search.
//! One call per provider, and a row stays whether or not its provider ties it to an ISBN.

use omnibus_shared::metadata_lookup::MetadataProvider;
use serde_json::json;
use wiremock::matchers::{method, path};
use wiremock::{Mock, MockServer, ResponseTemplate};

use super::super::*;
use super::hardcover_provider::{
    hc_book, hc_search_document, mount_hc_books, mount_hc_search, ID_QUERY_MARKER,
};
use super::{
    all_keyed_config_for, config_for, gb_search_hit, mount_gb_search, mount_gb_title,
    mount_ol_editions, mount_ol_search, mount_ol_title, ol_work_hit, requests_to, GB_PATH, ISBN13,
    OL_SEARCH_PATH, QUERY,
};

const FLOWERS: &str = "Flowers of Esthelm";

/// A Google Books volume of `FLOWERS` whose only identifier is not an ISBN.
fn gb_flowers_without_isbn(id: &str, publisher: &str) -> serde_json::Value {
    json!({ "id": id, "volumeInfo": {
        "title": FLOWERS,
        "authors": ["pirateaba"],
        "publisher": publisher,
        "industryIdentifiers": [{ "type": "OTHER", "identifier": format!("PKEY:{id}") }],
    }})
}

#[tokio::test]
async fn search_for_request_makes_one_call_per_configured_provider() {
    let server = MockServer::start().await;
    mount_ol_search(&server, ol_work_hit()).await;
    mount_ol_editions(
        &server,
        ResponseTemplate::new(200).set_body_json(json!({ "entries": [
            { "isbn_13": [ISBN13], "languages": [{ "key": "/languages/eng" }] },
        ]})),
    )
    .await;
    mount_gb_search(&server, gb_search_hit()).await;
    mount_hc_search(&server, json!([{ "document": hc_search_document() }])).await;
    mount_hc_books(&server, ID_QUERY_MARKER, json!([hc_book()])).await;

    let results = search_provider_by_title_for_request(&all_keyed_config_for(&server), QUERY)
        .await
        .unwrap();

    assert!(!results.is_empty());
    assert_eq!(requests_to(&server, OL_SEARCH_PATH).await, 1);
    assert_eq!(requests_to(&server, GB_PATH).await, 1);
    assert_eq!(requests_to(&server, "query_type").await, 1);
    assert_eq!(requests_to(&server, "editions.json").await, 0);
    assert_eq!(requests_to(&server, ID_QUERY_MARKER).await, 0);
    assert_eq!(server.received_requests().await.unwrap().len(), 3);
}

#[tokio::test]
async fn search_for_request_lists_an_open_library_work_whose_only_identifier_is_an_asin() {
    let server = MockServer::start().await;
    mount_ol_title(
        &server,
        FLOWERS,
        vec![json!({
            "key": "/works/OL99W",
            "title": FLOWERS,
            "author_name": ["pirateaba"],
            "isbn": ["B0DN7M3P6X"],
        })],
    )
    .await;
    mount_gb_title(&server, FLOWERS, Vec::new()).await;

    let results = search_provider_by_title_for_request(&config_for(&server), FLOWERS)
        .await
        .unwrap();

    assert_eq!(results.len(), 1, "got {results:?}");
    assert_eq!(results[0].title, FLOWERS);
    assert_eq!(results[0].authors, vec!["pirateaba".to_string()]);
    assert_eq!(results[0].isbn13, None);
    assert_eq!(results[0].source, MetadataProvider::OpenLibrary);
    assert_eq!(requests_to(&server, "editions.json").await, 0);
}

#[tokio::test]
async fn search_for_request_drops_the_isbn_an_open_library_work_lists() {
    let server = MockServer::start().await;
    mount_ol_search(&server, ol_work_hit()).await;
    mount_gb_search(&server, json!({ "totalItems": 0 })).await;

    let results = search_provider_by_title_for_request(&config_for(&server), QUERY)
        .await
        .unwrap();

    assert_eq!(results.len(), 1, "got {results:?}");
    assert_eq!(results[0].title, "Effective Java");
    assert_eq!(results[0].source, MetadataProvider::OpenLibrary);
    assert_eq!(results[0].isbn13, None);
}

#[tokio::test]
async fn search_for_request_drops_the_isbn_of_an_open_library_doc_with_no_key() {
    let server = MockServer::start().await;
    mount_ol_search(
        &server,
        json!({ "docs": [{
            "key": "",
            "title": "Effective Java",
            "author_name": ["Joshua Bloch"],
            "isbn": [ISBN13],
        }]}),
    )
    .await;
    mount_gb_search(&server, json!({ "items": [] })).await;

    let results = search_provider_by_title_for_request(&config_for(&server), QUERY)
        .await
        .unwrap();

    assert_eq!(results.len(), 1, "got {results:?}");
    assert_eq!(results[0].source, MetadataProvider::OpenLibrary);
    assert_eq!(results[0].isbn13, None);
}

#[tokio::test]
async fn search_for_request_keeps_a_google_editions_isbn() {
    let server = MockServer::start().await;
    mount_ol_search(&server, json!({ "docs": [] })).await;
    mount_gb_search(&server, gb_search_hit()).await;

    let results = search_provider_by_title_for_request(&config_for(&server), QUERY)
        .await
        .unwrap();

    assert!(!results.is_empty());
    assert!(results
        .iter()
        .all(|m| m.source == MetadataProvider::GoogleBooks && m.isbn13.as_deref() == Some(ISBN13)));
}

#[tokio::test]
async fn search_for_request_keeps_two_rows_without_an_isbn_apart() {
    let server = MockServer::start().await;
    mount_ol_title(&server, FLOWERS, Vec::new()).await;
    mount_gb_title(
        &server,
        FLOWERS,
        vec![
            gb_flowers_without_isbn("gb-a", "First Press"),
            gb_flowers_without_isbn("gb-b", "Second Press"),
        ],
    )
    .await;

    let results = search_provider_by_title_for_request(&config_for(&server), FLOWERS)
        .await
        .unwrap();

    let mut publishers: Vec<_> = results
        .iter()
        .filter_map(|m| m.publisher.as_deref())
        .collect();
    publishers.sort_unstable();
    assert_eq!(publishers, ["First Press", "Second Press"]);
    assert!(results.iter().all(|m| m.isbn13.is_none()));
}

#[tokio::test]
async fn search_for_request_reports_a_provider_error_when_the_terminal_catalog_fails_and_the_rest_miss(
) {
    let server = MockServer::start().await;
    mount_ol_search(&server, json!({ "docs": [] })).await;
    Mock::given(method("GET"))
        .and(path(GB_PATH))
        .respond_with(ResponseTemplate::new(404))
        .mount(&server)
        .await;

    let result = search_provider_by_title_for_request(&config_for(&server), QUERY).await;

    assert!(matches!(result, Err(MetadataLookupError::Provider(_))));
}
