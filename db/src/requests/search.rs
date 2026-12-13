//! Runs the search behind a `looking` request: asks Prowlarr a ladder of queries for the book,
//! one at a time, merges and ranks what comes back and records the outcome. The ladder stops
//! at the first best match; see [`queries`]. A request ends `choose` when some version
//! survived, else `stuck`; the word the reader sees is the same for both reasons, but the
//! reason and the detail, which says what was searched and found, differ. A Prowlarr that is
//! briefly unreachable or rate limiting is retried for a while before the request gives up.

pub mod queries;

use std::collections::HashSet;
use std::time::{Duration, Instant};

use omnibus_shared::{ReleaseProtocol, RequestKind, RequestState, StuckReason};
use sqlx::SqlitePool;

use queries::search_queries;

use super::prowlarr::{IndexerStatus, Prowlarr, ProwlarrRelease};
use super::rank::{matches_title, names_convertible, rank, Ranked, Rejection};
use super::store::{self, RequestError, SearchOutcome};
use super::ConnectionError;

/// How long a search keeps trying while Prowlarr is unreachable or rate limiting, and how long
/// it waits after the first failure; each later wait doubles, up to [`MAX_WAIT`].
#[derive(Debug, Clone, Copy)]
pub struct Patience {
    /// Counts only the next wait, so the last attempt, a whole ladder of searches, can run past it.
    pub budget: Duration,
    pub first_wait: Duration,
}

impl Patience {
    /// What a reader's search gets: ten minutes, starting with five seconds.
    pub const DEFAULT: Patience = Patience {
        budget: Duration::from_secs(10 * 60),
        first_wait: Duration::from_secs(5),
    };
}

const MAX_WAIT: Duration = Duration::from_secs(60);

/// A query longer than this is cut short in a stuck request's detail.
const MAX_DETAIL_QUERY_CHARS: usize = 80;

/// What one try at the search came to.
enum Attempt {
    Done(SearchOutcome),
    /// Prowlarr could not be asked just now; holds the outcome if no retry is left.
    Transient(SearchOutcome),
    /// The request is no longer `looking`, so there is nothing to record.
    Left,
}

/// Search for request `id` and record the outcome. Nothing happens for a request that is
/// gone or no longer `looking`. Meant to run as a spawned task.
pub async fn run_search(pool: &SqlitePool, id: i64) -> Result<(), RequestError> {
    run_search_with(pool, id, Patience::DEFAULT).await
}

/// [`run_search`] with the given `patience` for a Prowlarr that cannot be reached. A request
/// cancelled or answered while the search waits to retry is left alone.
pub async fn run_search_with(
    pool: &SqlitePool,
    id: i64,
    patience: Patience,
) -> Result<(), RequestError> {
    let Some(request) = store::get(pool, id).await?.filter(is_looking) else {
        return Ok(());
    };
    let began = Instant::now();
    let mut wait = patience.first_wait;
    let outcome = loop {
        match attempt(pool, id, &request.book_uuid, request.kind).await {
            Attempt::Done(outcome) => break outcome,
            Attempt::Left => return Ok(()),
            Attempt::Transient(outcome) if began.elapsed() + wait > patience.budget => {
                break outcome;
            }
            Attempt::Transient(_) => {
                tokio::time::sleep(wait).await;
                wait = (wait * 2).min(MAX_WAIT);
                if !store::get(pool, id).await?.as_ref().is_some_and(is_looking) {
                    return Ok(());
                }
            }
        }
    };
    store::finish_search(pool, id, outcome).await
}

fn is_looking(r: &store::RequestRow) -> bool {
    r.state == RequestState::Looking
}

fn stuck_failed(detail: impl Into<String>) -> SearchOutcome {
    SearchOutcome::Stuck {
        reason: StuckReason::SearchFailed,
        detail: Some(detail.into()),
    }
}

fn failed(detail: impl Into<String>) -> Attempt {
    Attempt::Done(stuck_failed(detail))
}

/// A failed call to Prowlarr, said so that the reader can tell which service it was.
fn prowlarr_says(e: &ConnectionError) -> String {
    match e {
        ConnectionError::NotConfigured => "Prowlarr is not set up yet".to_string(),
        ConnectionError::Unreachable(why) => format!("Prowlarr could not be reached ({why})"),
        ConnectionError::BadApiKey => "Prowlarr rejected the API key".to_string(),
        other => other.to_string(),
    }
}

/// A failed call to Prowlarr: retried when it was only unreachable or rate limiting.
fn search_error(e: ConnectionError) -> Attempt {
    let outcome = stuck_failed(prowlarr_says(&e));
    match e {
        ConnectionError::Unreachable(_) | ConnectionError::RateLimited => {
            Attempt::Transient(outcome)
        }
        _ => Attempt::Done(outcome),
    }
}

async fn attempt(pool: &SqlitePool, id: i64, book_uuid: &str, kind: RequestKind) -> Attempt {
    let book = match crate::get_book_by_uuid(pool, book_uuid).await {
        Ok(Some(book)) => book,
        Ok(None) => return failed("the book no longer exists"),
        Err(e) => {
            tracing::warn!(error = %e, "read the requested book");
            return failed("could not read the book");
        }
    };
    let title = book.title.unwrap_or_default();
    let author = book
        .creators
        .first()
        .map(|c| c.name.clone())
        .unwrap_or_default();
    if title.trim().is_empty() {
        return failed("the book has no title");
    }
    let config = match crate::effective_requests_config(pool).await {
        Ok(config) => config,
        Err(e) => {
            tracing::warn!(error = %e, "read the request connections");
            return failed("could not read the settings");
        }
    };
    let prowlarr = match Prowlarr::from_config(&config) {
        Ok(p) => p,
        Err(e) => return failed(prowlarr_says(&e)),
    };
    let wanted = config.download_client_kind.protocol();
    let queries = search_queries(&title, &author);
    // `finish_search` drops these; the climb only must not stop on one.
    let given_up = store::given_up_guids(pool, id).await.unwrap_or_else(|e| {
        tracing::warn!(error = %e, request = id, "read the versions given up");
        Vec::new()
    });
    let search = Search {
        pool,
        prowlarr: &prowlarr,
        request: id,
        kind,
        title: &title,
        author: &author,
        wanted,
        given_up: &given_up,
    };
    let ranked = match search.climb(&queries).await {
        Ok(Some(ranked)) => ranked,
        Ok(None) => return Attempt::Left,
        Err(e) => return search_error(e),
    };
    if ranked.iter().all(|r| r.rejected) {
        let detail = not_found_detail(&queries, &ranked, wanted, failing_indexers(&prowlarr).await);
        return Attempt::Done(SearchOutcome::Stuck {
            reason: StuckReason::NotFound,
            detail: Some(detail),
        });
    }
    Attempt::Done(SearchOutcome::Found(ranked))
}

/// One request's search: who asks Prowlarr for which book, and how it can be fetched.
struct Search<'a> {
    pool: &'a SqlitePool,
    prowlarr: &'a Prowlarr,
    request: i64,
    kind: RequestKind,
    title: &'a str,
    author: &'a str,
    wanted: ReleaseProtocol,
    /// Versions this request gave up earlier, which `finish_search` never offers again.
    given_up: &'a [String],
}

impl Search<'_> {
    /// Ask each of `queries` in turn, merging every answer into one set of releases and ranking
    /// it against the full title and author, until the top result is a best match. A failing
    /// query ends the climb with what was kept only when a kept result matches the full title,
    /// else it is the error. `None` when the request stopped looking meanwhile.
    async fn climb(&self, queries: &[String]) -> Result<Option<Vec<Ranked>>, ConnectionError> {
        let mut releases: Vec<ProwlarrRelease> = Vec::new();
        let mut seen = HashSet::new();
        // Asked once, as the check spawns the converter, and only when a result could use it.
        let mut convertible: Option<bool> = None;
        let mut ranked: Vec<Ranked> = Vec::new();
        for (place, query) in queries.iter().enumerate() {
            if place > 0 && self.left_looking().await {
                return Ok(None);
            }
            let found = match self.prowlarr.search(query, self.kind).await {
                Ok(found) => found,
                Err(e) => {
                    tracing::info!(request = self.request, query, error = %e, "search failed");
                    if self.names_the_book(&ranked) {
                        break;
                    }
                    return Err(e);
                }
            };
            let results = found.len();
            let guids: HashSet<String> = found.iter().map(|r| r.guid.clone()).collect();
            releases.extend(found.into_iter().filter(|r| seen.insert(r.guid.clone())));
            if convertible.is_none()
                && self.kind == RequestKind::Ebook
                && names_convertible(&releases)
            {
                convertible = Some(conversion_available(self.pool).await);
            }
            ranked = rank(
                releases.clone(),
                self.title,
                self.author,
                self.kind,
                self.wanted,
                convertible.unwrap_or(false),
            );
            let kept = ranked
                .iter()
                .filter(|r| !r.rejected && guids.contains(&r.release.guid))
                .count();
            tracing::info!(
                request = self.request,
                query,
                results,
                kept,
                "searched Prowlarr"
            );
            // `finish_search` drops a given-up version, so its badge is no reason to stop.
            let offered = ranked
                .iter()
                .find(|r| !self.given_up.contains(&r.release.guid));
            if offered.is_some_and(|r| r.best_match) {
                break;
            }
        }
        Ok(Some(ranked))
    }

    /// Whether the request was cancelled, answered or removed since the search began.
    async fn left_looking(&self) -> bool {
        match store::get(self.pool, self.request).await {
            Ok(row) => !row.as_ref().is_some_and(is_looking),
            // `finish_search` reports a database that stays down; the climb need not.
            Err(_) => false,
        }
    }

    /// Whether a kept result is named for the full title. One kept only by the short title may
    /// be a sibling book, which is no reason to stop looking for the right one.
    fn names_the_book(&self, ranked: &[Ranked]) -> bool {
        ranked
            .iter()
            .any(|r| !r.rejected && matches_title(self.title, &r.release.title))
    }
}

/// Whether `ebook-convert` runs, so AZW3 and MOBI versions can be added. An unreadable
/// setting counts as not: those versions would fail to import, so they are not offered.
async fn conversion_available(pool: &SqlitePool) -> bool {
    match crate::ebook_convert_status(pool).await {
        Ok(status) => status.available,
        Err(e) => {
            tracing::warn!(error = %e, "check whether ebook-convert runs");
            false
        }
    }
}

/// What a search that ended `not_found` says for itself: what was asked, how many results
/// came back, why each was dropped, and which indexers were down.
fn not_found_detail(
    queries: &[String],
    ranked: &[Ranked],
    wanted: ReleaseProtocol,
    indexers: Option<String>,
) -> String {
    let came_back = match ranked.len() {
        0 => "no results came back".to_string(),
        1 => "1 result came back".to_string(),
        n => format!("{n} results came back"),
    };
    let count = |cause| ranked.iter().filter(|r| r.cause == Some(cause)).count();
    let other = match wanted {
        ReleaseProtocol::Torrent => "usenet",
        ReleaseProtocol::Usenet => "torrent",
    };
    let causes = [
        (
            Rejection::Category,
            "was in another category",
            "were in another category",
        ),
        (
            Rejection::Book,
            "didn't match the book's title and author",
            "didn't match the book's title and author",
        ),
        (
            Rejection::Protocol,
            &format!("was a {other} release the download client can't fetch"),
            &format!("were {other} releases the download client can't fetch"),
        ),
        (
            Rejection::Unusable,
            "had a format, size or seeder count that can't be used",
            "had a format, size or seeder count that can't be used",
        ),
    ];
    let why: Vec<String> = causes
        .iter()
        .filter_map(|&(cause, one, many)| match count(cause) {
            0 => None,
            1 => Some(format!("1 {one}")),
            n => Some(format!("{n} {many}")),
        })
        .collect();
    let searched: Vec<String> = queries
        .iter()
        .map(|q| format!("“{}”", cut_short(q)))
        .collect();
    let mut detail = format!("searched for {}: {came_back}", searched.join(", "));
    if !why.is_empty() {
        detail.push_str(": ");
        detail.push_str(&why.join(", "));
    }
    if let Some(indexers) = indexers {
        detail.push_str("; ");
        detail.push_str(&indexers);
    }
    detail
}

/// `query` as it is written in a detail: cut after [`MAX_DETAIL_QUERY_CHARS`] characters.
fn cut_short(query: &str) -> String {
    match query.char_indices().nth(MAX_DETAIL_QUERY_CHARS) {
        Some((at, _)) => format!("{}…", &query[..at]),
        None => query.to_string(),
    }
}

/// Which indexers Prowlarr has switched off, when it will say; the likeliest reason an
/// empty search came back empty. Counts and names the enabled ones with a status when the
/// list reads, else names every one by id.
async fn failing_indexers(prowlarr: &Prowlarr) -> Option<String> {
    let statuses = prowlarr.indexer_status().await.ok()?;
    if statuses.is_empty() {
        return None;
    }
    let Ok(listed) = prowlarr.indexers().await else {
        let lines: Vec<String> = statuses.iter().map(off_by_id).collect();
        return Some(lines.join("; "));
    };
    let enabled: Vec<_> = listed.iter().filter(|i| i.enable).collect();
    let lines: Vec<String> = statuses
        .iter()
        .filter_map(|status| {
            let indexer = enabled.iter().find(|i| i.id == status.indexer_id)?;
            Some(match &status.disabled_till {
                Some(till) => format!("{} until {till}", indexer.name),
                None => format!("{} failing", indexer.name),
            })
        })
        .collect();
    (!lines.is_empty()).then(|| {
        let off = lines.len();
        format!(
            "{off} of {} indexers off ({})",
            enabled.len(),
            lines.join("; ")
        )
    })
}

fn off_by_id(status: &IndexerStatus) -> String {
    match &status.disabled_till {
        Some(till) => format!("indexer {} disabled until {till}", status.indexer_id),
        None => format!("indexer {} failing", status.indexer_id),
    }
}

#[cfg(test)]
mod tests;
