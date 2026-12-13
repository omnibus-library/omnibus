use std::time::{Duration, Instant};

use omnibus_shared::{
    DownloadClientKind, RequestKind, RequestState, RequestsSettingsUpdate, StuckReason,
};
use serde_json::{json, Value};
use sqlx::SqlitePool;
use wiremock::matchers::{header, method, path, query_param};
use wiremock::{Mock, MockServer, Request, ResponseTemplate};

use crate::physical::FilelessBook;
use crate::requests::store::{self, RequestRow};
use crate::test_support::{closed_port_url, EnvVarGuard};

use super::*;

mod ladder;
mod not_found;

const MOMS_TITLE: &str = "Moms on Call – Toddlers: 15 Months-4 Years";
const MOMS_AUTHOR: &str = "Laura Hunter, RN";
/// What the ladder asks for the Moms on Call book, in order.
const MOMS_QUERIES: [&str; 6] = [
    "Moms on Call – Toddlers: 15 Months-4 Years",
    "Moms on Call",
    "Toddlers: 15 Months-4 Years",
    "Moms on Call Toddlers 15 Months 4 Years",
    "Moms on Call – Toddlers: 15 Months-IV Years",
    "Moms on Call Hunter",
];

fn patience(budget_ms: u64, first_wait_ms: u64) -> Patience {
    Patience {
        budget: Duration::from_millis(budget_ms),
        first_wait: Duration::from_millis(first_wait_ms),
    }
}

async fn pool_with_prowlarr(url: &str) -> SqlitePool {
    pool_with_prowlarr_key(url, "indexer-key").await
}

async fn pool_with_prowlarr_key(url: &str, key: &str) -> SqlitePool {
    pool_with_client(url, key, DownloadClientKind::default()).await
}

async fn pool_with_client(url: &str, key: &str, kind: DownloadClientKind) -> SqlitePool {
    let pool = crate::pool::init_db("sqlite::memory:").await.unwrap();
    let update = RequestsSettingsUpdate {
        prowlarr_url: url.to_string(),
        prowlarr_api_key: Some(key.to_string()),
        download_client_kind: kind,
        download_client_url: String::new(),
        download_client_username: String::new(),
        download_client_password: None,
        download_client_category: String::new(),
        download_client_path_prefix: String::new(),
        download_path_prefix: String::new(),
    };
    crate::settings::set_requests_settings(&pool, &update)
        .await
        .unwrap();
    set_converter(&pool, "/nonexistent/omnibus-ebook-convert-probe").await;
    pool
}

/// Point the effective `ebook-convert` at `path`, overriding any env var or `$PATH` entry.
async fn set_converter(pool: &SqlitePool, path: &str) {
    crate::set_ebook_convert_path(pool, Some(path))
        .await
        .unwrap();
}

/// A `looking` ebook request for a fileless "Dracula" by Bram Stoker.
async fn looking_request(pool: &SqlitePool) -> i64 {
    looking_request_of(pool, RequestKind::Ebook).await
}

async fn looking_request_of(pool: &SqlitePool, kind: RequestKind) -> i64 {
    looking_request_for(pool, kind, "Dracula", "Bram Stoker").await
}

async fn looking_request_for(
    pool: &SqlitePool,
    kind: RequestKind,
    title: &str,
    author: &str,
) -> i64 {
    let uuid = crate::physical::create_fileless_book(
        pool,
        FilelessBook {
            title: title.to_string(),
            authors: (!author.is_empty())
                .then(|| author.to_string())
                .into_iter()
                .collect(),
            isbn: None,
            pubdate: None,
            description: None,
            cover: None,
        },
    )
    .await
    .unwrap();
    let user = crate::test_support::seed_user(pool, "ada").await;
    store::start(pool, user, &uuid, kind, 5)
        .await
        .unwrap()
        .request
        .id
}

/// Answer every search with `body`, whatever it asks for.
async fn mount_search(server: &MockServer, body: Value) {
    Mock::given(method("GET"))
        .and(path("/api/v1/search"))
        .and(header("x-api-key", "indexer-key"))
        .respond_with(ResponseTemplate::new(200).set_body_json(body))
        .mount(server)
        .await;
}

/// Answer a search for exactly `query` with `body`. Mount it before [`mount_search`]: the
/// first mock that matches answers.
async fn mount_search_for(server: &MockServer, query: &str, body: Value) {
    Mock::given(method("GET"))
        .and(path("/api/v1/search"))
        .and(query_param("query", query))
        .respond_with(ResponseTemplate::new(200).set_body_json(body))
        .mount(server)
        .await;
}

/// Every search Prowlarr was asked, in order.
async fn search_calls(server: &MockServer) -> Vec<Request> {
    let calls = server.received_requests().await.unwrap();
    calls
        .into_iter()
        .filter(|call| call.url.path() == "/api/v1/search")
        .collect()
}

fn param(call: &Request, name: &str) -> Option<String> {
    let mut pairs = call.url.query_pairs();
    pairs
        .find(|(key, _)| key == name)
        .map(|(_, v)| v.into_owned())
}

/// The `query` of every search Prowlarr was asked, in order.
async fn asked_queries(server: &MockServer) -> Vec<String> {
    let calls = search_calls(server).await;
    calls
        .iter()
        .filter_map(|call| param(call, "query"))
        .collect()
}

fn release_named(guid: &str, title: &str) -> Value {
    json!({
        "guid": guid, "title": title, "size": 900000, "seeders": 12, "indexer": "Books",
        "downloadUrl": format!("http://prowlarr/{guid}/download"), "categories": [{"id": 7020}],
    })
}

async fn mount_indexer_status(server: &MockServer, body: Value) {
    Mock::given(method("GET"))
        .and(path("/api/v1/indexerstatus"))
        .respond_with(ResponseTemplate::new(200).set_body_json(body))
        .mount(server)
        .await;
}

async fn mount_indexers(server: &MockServer, body: Value) {
    Mock::given(method("GET"))
        .and(path("/api/v1/indexer"))
        .respond_with(ResponseTemplate::new(200).set_body_json(body))
        .mount(server)
        .await;
}

fn indexer(id: i64, name: &str, enable: bool) -> Value {
    json!({"id": id, "name": name, "enable": enable, "protocol": "torrent"})
}

fn good_release() -> Value {
    json!({
        "guid": "g1", "title": "Dracula - Bram Stoker EPUB", "size": 900000, "seeders": 12,
        "indexer": "Books", "downloadUrl": "http://prowlarr/1/download?apikey=secret",
        "categories": [{"id": 7020}],
    })
}

async fn row(pool: &SqlitePool, id: i64) -> RequestRow {
    store::get(pool, id).await.unwrap().unwrap()
}

mod run_search {
    use super::*;

    #[tokio::test]
    async fn stores_the_ranked_versions_and_moves_the_request_to_choose() {
        let server = MockServer::start().await;
        let unreadable = json!({
            "guid": "g2", "title": "Dracula - Bram Stoker MOBI", "size": 900000, "seeders": 4,
            "downloadUrl": "http://prowlarr/2/download", "categories": [{"id": 7020}],
        });
        mount_search(&server, json!([unreadable, good_release()])).await;
        let pool = pool_with_prowlarr(&server.uri()).await;
        let id = looking_request(&pool).await;

        run_search(&pool, id).await.unwrap();

        assert_eq!(row(&pool, id).await.state, RequestState::Choose);
        let shown = store::versions(&pool, id).await.unwrap();
        assert_eq!(shown.len(), 1);
        assert_eq!(shown[0].title, "Dracula - Bram Stoker EPUB");
        assert_eq!(shown[0].format.as_deref(), Some("EPUB"));
        assert!(shown[0].best_match);
        let dropped: i64 =
            sqlx::query_scalar("SELECT COUNT(*) FROM book_request_results WHERE rejected = 1")
                .fetch_one(&pool)
                .await
                .unwrap();
        assert_eq!(dropped, 1);
    }

    fn azw3_release() -> Value {
        json!({
            "guid": "g3", "title": "Dracula - Bram Stoker AZW3", "size": 900000, "seeders": 9,
            "indexer": "Books", "downloadUrl": "http://prowlarr/3/download", "categories": [{"id": 7020}],
        })
    }

    #[tokio::test]
    async fn offers_an_azw3_version_when_ebook_convert_runs() {
        let server = MockServer::start().await;
        mount_search(&server, json!([azw3_release()])).await;
        let pool = pool_with_prowlarr(&server.uri()).await;
        // `env --version` exits 0, standing in for a working Calibre.
        set_converter(&pool, "env").await;
        let id = looking_request(&pool).await;

        run_search(&pool, id).await.unwrap();

        assert_eq!(row(&pool, id).await.state, RequestState::Choose);
        let shown = store::versions(&pool, id).await.unwrap();
        assert_eq!(shown.len(), 1);
        assert_eq!(shown[0].format.as_deref(), Some("AZW3"));
    }

    #[tokio::test]
    async fn drops_an_azw3_version_when_ebook_convert_does_not_run() {
        let server = MockServer::start().await;
        mount_search(&server, json!([azw3_release()])).await;
        let pool = pool_with_prowlarr(&server.uri()).await;
        let id = looking_request(&pool).await;

        run_search(&pool, id).await.unwrap();

        let current = row(&pool, id).await;
        assert_eq!(current.state, RequestState::Stuck);
        assert_eq!(current.stuck_reason, Some(StuckReason::NotFound));
    }

    #[tokio::test]
    async fn drops_an_azw3_version_when_the_converter_setting_cannot_be_read() {
        let server = MockServer::start().await;
        mount_search(&server, json!([azw3_release(), good_release()])).await;
        let pool = pool_with_prowlarr(&server.uri()).await;
        // A blob does not decode as the setting's text, so the status read fails.
        sqlx::query("UPDATE settings SET value = x'ff' WHERE key = 'ebook_convert_path'")
            .execute(&pool)
            .await
            .unwrap();
        assert!(crate::ebook_convert_status(&pool).await.is_err());
        let id = looking_request(&pool).await;

        run_search(&pool, id).await.unwrap();

        let shown = store::versions(&pool, id).await.unwrap();
        assert_eq!(shown.len(), 1);
        assert_eq!(shown[0].format.as_deref(), Some("EPUB"));
    }

    #[tokio::test]
    async fn offers_a_usenet_version_when_the_download_client_is_a_usenet_one() {
        let server = MockServer::start().await;
        let mut usenet = good_release();
        usenet["protocol"] = json!("usenet");
        mount_search(&server, json!([usenet])).await;
        let pool =
            pool_with_client(&server.uri(), "indexer-key", DownloadClientKind::Sabnzbd).await;
        let id = looking_request(&pool).await;

        run_search(&pool, id).await.unwrap();

        assert_eq!(row(&pool, id).await.state, RequestState::Choose);
        assert_eq!(store::versions(&pool, id).await.unwrap().len(), 1);
    }

    #[tokio::test]
    async fn searches_the_audiobook_category_and_ranks_audio_for_an_audiobook_request() {
        let server = MockServer::start().await;
        let m4b = json!({
            "guid": "g1", "title": "Dracula - Bram Stoker M4B", "size": 310_000_000, "seeders": 12,
            "indexer": "Audio", "downloadUrl": "http://prowlarr/1/download",
            "categories": [{"id": 3030}],
        });
        Mock::given(method("GET"))
            .and(path("/api/v1/search"))
            .and(query_param("categories", "3030"))
            .respond_with(ResponseTemplate::new(200).set_body_json(json!([m4b])))
            .expect(1)
            .mount(&server)
            .await;
        let pool = pool_with_prowlarr(&server.uri()).await;
        let id = looking_request_of(&pool, RequestKind::Audiobook).await;

        run_search(&pool, id).await.unwrap();

        assert_eq!(row(&pool, id).await.state, RequestState::Choose);
        let shown = store::versions(&pool, id).await.unwrap();
        assert_eq!(shown.len(), 1);
        assert_eq!(shown[0].format.as_deref(), Some("M4B"));
    }

    #[tokio::test]
    async fn gets_stuck_not_found_with_the_failing_indexers_when_no_result_survives() {
        let server = MockServer::start().await;
        mount_search(&server, json!([])).await;
        let down = json!([{"id": 1, "indexerId": 3, "disabledTill": "2030-01-01T00:00:00Z"}]);
        mount_indexer_status(&server, down).await;
        mount_indexers(
            &server,
            json!([
                indexer(3, "TorrentDownload", true),
                indexer(4, "Books", true)
            ]),
        )
        .await;
        let pool = pool_with_prowlarr(&server.uri()).await;
        let id = looking_request(&pool).await;

        run_search(&pool, id).await.unwrap();

        let stuck = row(&pool, id).await;
        assert_eq!(stuck.state, RequestState::Stuck);
        assert_eq!(stuck.stuck_reason, Some(StuckReason::NotFound));
        assert_eq!(
            stuck.stuck_detail.as_deref(),
            Some(
                "searched for “Dracula”, “Dracula Stoker”: no results came back; \
                 1 of 2 indexers off (TorrentDownload until 2030-01-01T00:00:00Z)"
            )
        );
    }

    #[tokio::test]
    async fn says_nothing_came_back_when_no_indexer_is_failing() {
        let server = MockServer::start().await;
        mount_search(&server, json!([])).await;
        mount_indexer_status(&server, json!([])).await;
        let pool = pool_with_prowlarr(&server.uri()).await;
        let id = looking_request(&pool).await;

        run_search(&pool, id).await.unwrap();

        assert_eq!(
            row(&pool, id).await.stuck_detail.as_deref(),
            Some("searched for “Dracula”, “Dracula Stoker”: no results came back")
        );
        let calls = server.received_requests().await.unwrap();
        assert!(calls
            .iter()
            .all(|call| call.url.path() != "/api/v1/indexer"));
    }

    #[tokio::test]
    async fn names_usenet_as_the_cause_when_every_result_is_a_usenet_release() {
        let server = MockServer::start().await;
        let usenet = |guid: &str| {
            json!({
                "guid": guid, "title": "Dracula - Bram Stoker EPUB", "size": 900000,
                "protocol": "usenet", "downloadUrl": "http://prowlarr/9/download?apikey=secret",
                "categories": [{"id": 7020}],
            })
        };
        mount_search(&server, json!([usenet("g1"), usenet("g2")])).await;
        mount_indexer_status(&server, json!([])).await;
        let pool = pool_with_prowlarr(&server.uri()).await;
        let id = looking_request(&pool).await;

        run_search(&pool, id).await.unwrap();

        assert_eq!(
            row(&pool, id).await.stuck_detail.as_deref(),
            Some(
                "searched for “Dracula”, “Dracula Stoker”: 2 results came back: \
                 2 were usenet releases the download client can't fetch"
            )
        );
    }

    #[tokio::test]
    async fn names_torrent_as_the_cause_when_a_usenet_client_gets_only_torrents() {
        let server = MockServer::start().await;
        let torrent = json!({
            "guid": "g1", "title": "Dracula - Bram Stoker EPUB", "size": 900000, "seeders": 4,
            "protocol": "torrent", "downloadUrl": "http://prowlarr/1/download",
            "categories": [{"id": 7020}],
        });
        mount_search(&server, json!([torrent])).await;
        mount_indexer_status(&server, json!([])).await;
        let pool =
            pool_with_client(&server.uri(), "indexer-key", DownloadClientKind::Sabnzbd).await;
        let id = looking_request(&pool).await;

        run_search(&pool, id).await.unwrap();

        assert_eq!(
            row(&pool, id).await.stuck_detail.as_deref(),
            Some(
                "searched for “Dracula”, “Dracula Stoker”: 1 result came back: \
                 1 was a torrent release the download client can't fetch"
            )
        );
    }

    #[tokio::test]
    async fn counts_each_cause_when_results_were_dropped_for_different_reasons() {
        let server = MockServer::start().await;
        let usenet = json!({
            "guid": "g1", "title": "Dracula - Bram Stoker EPUB", "size": 900000,
            "protocol": "usenet", "downloadUrl": "http://prowlarr/1/download",
            "categories": [{"id": 7020}],
        });
        let mobi = json!({
            "guid": "g2", "title": "Dracula - Bram Stoker MOBI", "size": 900000, "seeders": 4,
            "downloadUrl": "http://prowlarr/2/download", "categories": [{"id": 7020}],
        });
        let other_book = json!({
            "guid": "g3", "title": "Frankenstein - Mary Shelley EPUB", "size": 900000, "seeders": 4,
            "downloadUrl": "http://prowlarr/3/download", "categories": [{"id": 7020}],
        });
        mount_search(&server, json!([usenet, mobi, other_book])).await;
        mount_indexer_status(&server, json!([])).await;
        let pool = pool_with_prowlarr(&server.uri()).await;
        let id = looking_request(&pool).await;

        run_search(&pool, id).await.unwrap();

        assert_eq!(
            row(&pool, id).await.stuck_detail.as_deref(),
            Some(
                "searched for “Dracula”, “Dracula Stoker”: 3 results came back: \
                 1 didn't match the book's title and author, \
                 1 was a usenet release the download client can't fetch, \
                 1 had a format, size or seeder count that can't be used"
            )
        );
    }

    #[tokio::test]
    async fn gets_stuck_search_failed_naming_the_problem_when_prowlarr_is_unreachable() {
        let pool = pool_with_prowlarr(&closed_port_url()).await;
        let id = looking_request(&pool).await;

        run_search_with(&pool, id, patience(0, 0)).await.unwrap();

        let stuck = row(&pool, id).await;
        assert_eq!(stuck.stuck_reason, Some(StuckReason::SearchFailed));
        assert_eq!(
            stuck.stuck_detail.as_deref(),
            Some("Prowlarr could not be reached (connection refused or failed)")
        );
    }

    #[tokio::test]
    async fn gets_stuck_search_failed_when_prowlarr_is_not_set_up() {
        let _env = EnvVarGuard::set("OMNIBUS_PROWLARR_API_KEY", None);
        let pool = crate::pool::init_db("sqlite::memory:").await.unwrap();
        let id = looking_request(&pool).await;

        run_search(&pool, id).await.unwrap();

        let stuck = row(&pool, id).await;
        assert_eq!(stuck.stuck_reason, Some(StuckReason::SearchFailed));
        assert_eq!(
            stuck.stuck_detail.as_deref(),
            Some("Prowlarr is not set up yet")
        );
    }

    #[tokio::test]
    async fn makes_no_call_for_a_second_search_inside_a_rate_limit_cooldown() {
        let server = MockServer::start().await;
        Mock::given(method("GET"))
            .and(path("/api/v1/search"))
            .respond_with(ResponseTemplate::new(429).insert_header("retry-after", "600"))
            .mount(&server)
            .await;
        // Its own key: a cooldown is kept per address and key, and a later test can be
        // handed this server's port.
        let pool = pool_with_prowlarr_key(&server.uri(), "key-search-429-cooldown").await;
        let first = looking_request(&pool).await;
        run_search_with(&pool, first, patience(0, 0)).await.unwrap();
        store::restart(&pool, first, 0, 5).await.unwrap();

        run_search_with(&pool, first, patience(0, 0)).await.unwrap();

        let stuck = row(&pool, first).await;
        assert_eq!(stuck.stuck_reason, Some(StuckReason::SearchFailed));
        assert_eq!(server.received_requests().await.unwrap().len(), 1);
    }

    #[tokio::test]
    async fn makes_no_call_and_leaves_a_request_that_is_no_longer_looking_as_it_is() {
        let server = MockServer::start().await;
        mount_search(&server, json!([good_release()])).await;
        let pool = pool_with_prowlarr(&server.uri()).await;
        let id = looking_request(&pool).await;
        sqlx::query("UPDATE book_requests SET state = 'chosen' WHERE id = ?")
            .bind(id)
            .execute(&pool)
            .await
            .unwrap();

        run_search(&pool, id).await.unwrap();

        assert_eq!(row(&pool, id).await.state, RequestState::Chosen);
        assert!(server.received_requests().await.unwrap().is_empty());
    }
}

mod retrying {
    use super::*;

    #[tokio::test]
    async fn offers_the_versions_when_prowlarr_rate_limits_once_and_then_answers() {
        let server = MockServer::start().await;
        Mock::given(method("GET"))
            .and(path("/api/v1/search"))
            .respond_with(ResponseTemplate::new(429).insert_header("retry-after", "1"))
            .up_to_n_times(1)
            .mount(&server)
            .await;
        mount_search(&server, json!([good_release()])).await;
        // Its own key: a cooldown is kept per address and key.
        let pool = pool_with_prowlarr_key(&server.uri(), "indexer-key").await;
        let id = looking_request(&pool).await;

        run_search_with(&pool, id, patience(10_000, 1_100))
            .await
            .unwrap();

        assert_eq!(row(&pool, id).await.state, RequestState::Choose);
        assert_eq!(server.received_requests().await.unwrap().len(), 2);
    }

    #[tokio::test]
    async fn gets_stuck_search_failed_once_the_budget_is_spent_on_an_unreachable_prowlarr() {
        let pool = pool_with_prowlarr(&closed_port_url()).await;
        let id = looking_request(&pool).await;
        let began = Instant::now();

        run_search_with(&pool, id, patience(200, 50)).await.unwrap();

        let stuck = row(&pool, id).await;
        assert_eq!(stuck.state, RequestState::Stuck);
        assert_eq!(stuck.stuck_reason, Some(StuckReason::SearchFailed));
        assert!(began.elapsed() >= Duration::from_millis(50));
    }

    #[tokio::test]
    async fn gets_stuck_at_once_for_a_rejected_api_key() {
        let server = MockServer::start().await;
        Mock::given(method("GET"))
            .and(path("/api/v1/search"))
            .respond_with(ResponseTemplate::new(401))
            .mount(&server)
            .await;
        let pool = pool_with_prowlarr(&server.uri()).await;
        let id = looking_request(&pool).await;

        run_search_with(&pool, id, patience(10_000, 5_000))
            .await
            .unwrap();

        assert_eq!(row(&pool, id).await.state, RequestState::Stuck);
        assert_eq!(server.received_requests().await.unwrap().len(), 1);
    }

    #[tokio::test]
    async fn stops_trying_when_the_request_is_cancelled_while_waiting() {
        let pool = pool_with_prowlarr(&closed_port_url()).await;
        let id = looking_request(&pool).await;
        let cancel = {
            let pool = pool.clone();
            tokio::spawn(async move {
                tokio::time::sleep(Duration::from_millis(30)).await;
                store::cancel(&pool, id, 1, 0).await.unwrap();
            })
        };

        let began = Instant::now();

        run_search_with(&pool, id, patience(10_000, 80))
            .await
            .unwrap();

        cancel.await.unwrap();
        assert_eq!(row(&pool, id).await.state, RequestState::Cancelled);
        assert!(began.elapsed() < Duration::from_secs(5));
    }
}
