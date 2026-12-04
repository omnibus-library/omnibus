//! Server-side book-metadata resolution against the external providers. Four
//! shapes for four questions: the **ladder** ([`search_provider_by_isbn`])
//! walks providers in order and returns the first good answer, right for a
//! scanned barcode; the **title search** ([`search_provider_by_title`]) asks
//! every provider at once, ranks the merged pile and resolves one edition per
//! row it returns, right for a reader typing a title; the **request search**
//! ([`search_provider_by_title_for_request`]) ranks the same pile but resolves
//! nothing, so a book with no ISBN stays in it, right for a request or wishlist
//! pick; the **fan-out** ([`search_all_providers`]) keeps answers attributed and
//! un-collapsed, right for the editor's edition picker.

mod config;
pub(crate) mod cover;
mod hydrate;
mod providers;
pub mod query;
mod relevance;
mod search;
pub mod throttle;

#[cfg(test)]
mod tests;

pub use config::{MetadataLookupConfig, ProviderKeys};
pub use cover::{
    cover_image_config_for, fetch_provider_cover, provider_cover_image_config, MAX_COVER_REDIRECTS,
};
pub use hydrate::hydrate_edition;
pub use providers::{all_cover_hosts, catalog, cover_hosts, openlibrary_enrich, OlEnrichment};
pub use query::SearchQuery;
pub use relevance::{filter_and_rank, score_candidate, score_title_match, MIN_RELEVANCE_SCORE};
pub use search::{search_all_providers, FANOUT_PROVIDER_LIMIT};
pub use throttle::ThrottleTracker;

use omnibus_shared::isbn::{normalize_isbn, IsbnError};
use omnibus_shared::metadata_lookup::{
    ExternalBookMeta, MetadataProvider, ProviderEdition, ProviderSearchSource, ProviderSearchStatus,
};

/// Max rows a title search returns, and the page size asked of each provider upstream.
pub const SEARCH_LIMIT: usize = 20;

/// Errors from a provider search.
#[derive(Debug, thiserror::Error)]
pub enum MetadataLookupError {
    /// The input ISBN failed validation (bad length, chars, or check digit).
    #[error(transparent)]
    Isbn(#[from] IsbnError),
    /// No provider could be asked. Distinct from a clean miss, which is an empty
    /// answer, not an error. The message is the caller-facing sentence, not the
    /// provider's wording (usually Google Books' anonymous 429 quota, not an Omnibus
    /// bug); the provider error stays on the source chain for the log. It names no
    /// way forward: the web dialog has no manual-entry route.
    #[error("metadata lookup is temporarily unavailable — try again later")]
    Provider(#[from] anyhow::Error),
}

/// Resolve an ISBN to book metadata, asking each configured provider in turn.
/// A bad ISBN fails first with [`MetadataLookupError::Isbn`]. `Ok(None)` means
/// the providers answered and none knew the book, which sends the UI to manual
/// entry or a title search. Series and first-publish year the provider left
/// empty are filled from Open Library ([`openlibrary_enrich`]).
pub async fn search_provider_by_isbn(
    config: &MetadataLookupConfig,
    raw_isbn: &str,
) -> Result<Option<ExternalBookMeta>, MetadataLookupError> {
    let isbn13 = normalize_isbn(raw_isbn)?;

    let query = SearchQuery {
        isbn13: Some(isbn13.clone()),
        ..SearchQuery::default()
    };
    let (found, enrichment) = tokio::join!(
        climb(config, &query),
        providers::openlibrary_enrich(config, &isbn13)
    );
    Ok(found?.into_iter().next().map(|mut meta| {
        meta.series = meta.series.or(enrichment.series);
        meta.first_publish_year = meta.first_publish_year.or(enrichment.first_publish_year);
        meta
    }))
}

/// Search the providers by title text, the scan flow's fallback when the ISBN
/// itself resolved nothing. Asks every configured provider once, ranks the
/// merged answers, and resolves an edition for the top [`SEARCH_LIMIT`] only.
/// `Ok(vec![])` when the providers answered and none matched. Callers validate
/// the query shape (`ScanSearchRequest::validate`) before this is reached.
pub async fn search_provider_by_title(
    config: &MetadataLookupConfig,
    query: &str,
) -> Result<Vec<ExternalBookMeta>, MetadataLookupError> {
    let searched = search_all_providers(config, &SearchQuery::from_text(query), None).await;
    let mut rows = relevance::rank_merged(searched.editions);
    let unresolved = rows.split_off(rows.len().min(SEARCH_LIMIT));
    let resolved = futures::future::join_all(rows.into_iter().map(|row| async move {
        let source = row.source;
        (source, resolve_for_check_in(config, row).await)
    }))
    .await;

    let terminal = terminal_provider(config);
    let mut metas = Vec::new();
    let mut terminal_error = None;
    for (source, outcome) in resolved {
        match outcome {
            Ok(meta) => metas.extend(meta),
            Err(e) if Some(source) == terminal => terminal_error = terminal_error.or(Some(e)),
            Err(_) => {}
        }
    }
    let mut metas = dedupe_by_isbn(metas);
    if metas.len() < SEARCH_LIMIT {
        // Rows past the cap that already name an edition need no request, so a
        // capped row that failed to resolve doesn't leave their slot empty.
        metas.extend(
            unresolved
                .into_iter()
                .filter(|row| !row.provider_ref.starts_with("/works/"))
                .filter_map(narrow_to_check_in),
        );
        metas = dedupe_by_isbn(metas);
        metas.truncate(SEARCH_LIMIT);
    }
    if !metas.is_empty() {
        return Ok(metas);
    }
    empty_answer(terminal, searched.sources, terminal_error)
}

/// Search the providers by title text for a book request or a wishlist pick. Asks
/// every configured provider once and returns the top [`SEARCH_LIMIT`] ranked rows as
/// they came. Nothing is resolved to a printing, so a row may have no ISBN. An Open
/// Library work's `isbn` list spans every printing, so its ISBN is dropped.
pub async fn search_provider_by_title_for_request(
    config: &MetadataLookupConfig,
    query: &str,
) -> Result<Vec<ExternalBookMeta>, MetadataLookupError> {
    let searched = search_all_providers(config, &SearchQuery::from_text(query), None).await;
    let metas: Vec<ExternalBookMeta> = relevance::rank_merged(searched.editions)
        .into_iter()
        .take(SEARCH_LIMIT)
        .map(|row| {
            let is_work = row.provider_ref.starts_with("/works/");
            let mut meta = ExternalBookMeta::from(row);
            if is_work {
                meta.isbn13 = None;
            }
            meta
        })
        .collect();
    if metas.is_empty() {
        return empty_answer(terminal_provider(config), searched.sources, None);
    }
    Ok(metas)
}

/// The ladder's last-resort catalog: the one provider whose failure makes a miss an error.
fn terminal_provider(config: &MetadataLookupConfig) -> Option<MetadataProvider> {
    providers::ladder(config)
        .into_iter()
        .find(|rung| rung.terminal)
        .map(|rung| rung.provider)
}

/// What an empty title search answers: an error only when the terminal catalog failed
/// (`resolve_error`, or its row in `sources`) or is cooling down, so no other provider's
/// outage, and Hardcover's never, turns a miss into one.
fn empty_answer(
    terminal: Option<MetadataProvider>,
    sources: Vec<ProviderSearchSource>,
    resolve_error: Option<anyhow::Error>,
) -> Result<Vec<ExternalBookMeta>, MetadataLookupError> {
    let search_error = sources
        .into_iter()
        .filter(|row| Some(row.provider) == terminal)
        .find_map(|row| match row.status {
            ProviderSearchStatus::Failed { message } => Some(anyhow::anyhow!(message)),
            ProviderSearchStatus::Throttled { retry_after_secs } => Some(anyhow::anyhow!(
                "{:?} is rate-limited; retry in {retry_after_secs}s",
                row.provider
            )),
            _ => None,
        });
    match resolve_error.or(search_error) {
        Some(e) => Err(MetadataLookupError::Provider(e)),
        None => Ok(Vec::new()),
    }
}

/// Walk the provider ladder (the ISBN lookup's) until one answers; the first
/// non-empty answer wins.
/// A failed rung is skipped, since a provider being down says nothing about
/// whether the book exists, but if the walk ends empty and the terminal rung
/// failed, that error surfaces instead of an unreliable "not found". A rung in
/// a rate-limit cooldown is skipped without a request and counts as failed.
async fn climb(
    config: &MetadataLookupConfig,
    query: &SearchQuery,
) -> Result<Vec<ExternalBookMeta>, MetadataLookupError> {
    let mut terminal_error: Option<anyhow::Error> = None;

    for rung in providers::ladder(config) {
        if let Some(remaining) = config.throttle.remaining(rung.provider) {
            let secs = throttle::retry_after_secs(remaining);
            tracing::warn!(
                "{:?} is rate-limited for another {secs}s, skipping rung",
                rung.provider
            );
            if rung.terminal {
                terminal_error = Some(anyhow::anyhow!(
                    "{:?} is rate-limited; retry in {secs}s",
                    rung.provider
                ));
            }
            continue;
        }
        match providers::run(rung.provider, config, query).await {
            // The ladder hands callers the lean record, not the picker's richer
            // candidate; an ISBN lookup's candidate always names its edition, so
            // nothing is dropped here.
            Ok(found) => {
                let narrowed: Vec<ExternalBookMeta> =
                    found.into_iter().filter_map(narrow_to_check_in).collect();
                if !narrowed.is_empty() {
                    return Ok(narrowed);
                }
            }
            Err(e) => {
                tracing::warn!("{:?} lookup failed, trying next: {e:#}", rung.provider);
                if rung.terminal {
                    terminal_error = Some(e);
                }
            }
        }
    }

    match terminal_error {
        Some(e) => Err(MetadataLookupError::Provider(e)),
        None => Ok(Vec::new()),
    }
}

/// Turn one candidate into the check-in payload, which stores an ISBN per copy.
/// A candidate that already names an edition passes through. An Open Library
/// *work*, whose `isbn` list spans every printing, is resolved to one real
/// edition; a Hardcover row, whose search documents carry no ISBN, is re-fetched
/// by its handle; any other row without an ISBN has nothing to file.
/// `Ok(None)` when there is nothing to file; `Err` when an Open Library lookup
/// failed or the provider is cooling down.
async fn resolve_for_check_in(
    config: &MetadataLookupConfig,
    mut candidate: ProviderEdition,
) -> anyhow::Result<Option<ExternalBookMeta>> {
    let is_work = candidate.provider_ref.starts_with("/works/");
    if !is_work && candidate.isbn13.is_some() {
        return Ok(narrow_to_check_in(candidate));
    }
    // A re-read of a Google Books row would find the same identifiers.
    if !is_work && candidate.source != MetadataProvider::Hardcover {
        return Ok(None);
    }
    if let Some(remaining) = config.throttle.remaining(candidate.source) {
        anyhow::bail!(
            "{:?} is rate-limited; retry in {}s",
            candidate.source,
            throttle::retry_after_secs(remaining)
        );
    }
    if !is_work {
        // Best-effort: a failed resolve is the same miss as an unresolvable row.
        return Ok(
            match providers::by_ref(candidate.source, config, &candidate.provider_ref).await {
                Ok(detail) => detail.and_then(narrow_to_check_in),
                Err(e) => {
                    tracing::warn!("{:?} edition resolve failed: {e:#}", candidate.source);
                    None
                }
            },
        );
    }
    let edition = match providers::openlibrary::work_edition(config, &candidate.provider_ref).await
    {
        Ok(Some(edition)) => edition,
        // The work has no printing with an ISBN to file.
        Ok(None) => return Ok(None),
        Err(e) => {
            providers::note_throttle(config, candidate.source, &e);
            tracing::warn!("open library editions lookup failed: {e:#}");
            return Err(e);
        }
    };
    candidate.isbn13 = Some(edition.isbn13);
    candidate.publisher = edition.publisher;
    candidate.pages = edition.pages;
    let Some(mut meta) = narrow_to_check_in(candidate) else {
        return Ok(None);
    };
    meta.format = edition.format;
    Ok(Some(meta))
}

/// A candidate as the check-in payload, or `None` without an ISBN-13: check-in
/// stores the ISBN per physical copy, and installed iOS decodes `isbn13` as a
/// non-optional `String`, so a record without one must never reach it.
fn narrow_to_check_in(candidate: ProviderEdition) -> Option<ExternalBookMeta> {
    candidate.isbn13.is_some().then(|| candidate.into())
}

/// Drop repeat editions (Google Books in particular answers the same ISBN
/// more than once), keeping first-seen order. A row without an ISBN has nothing to
/// repeat, so it is always kept.
fn dedupe_by_isbn(results: Vec<ExternalBookMeta>) -> Vec<ExternalBookMeta> {
    let mut seen = std::collections::HashSet::new();
    results
        .into_iter()
        .filter(|m| {
            m.isbn13
                .as_ref()
                .is_none_or(|isbn| seen.insert(isbn.clone()))
        })
        .collect()
}
