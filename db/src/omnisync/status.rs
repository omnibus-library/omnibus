//! The REST-facing reads and writes: a book's status as the web's sync row
//! shows it, the generate dialog's choices with their time estimate, and an
//! admin's request to generate or remove a map. Every check the routes
//! promise (feature on, model installed, English, a valid pair) is here.

use std::collections::HashMap;

use omnibus_shared::omnisync::{
    OmnisyncAudioChoice, OmnisyncAudioSource, OmnisyncBookRef, OmnisyncEbookChoice,
    OmnisyncMapInfo, OmnisyncModel, OmnisyncPair, OmnisyncPairChoices, OmnisyncRequestInfo,
    OmnisyncRequestState, OmnisyncSettings, OmnisyncState, OmnisyncStatus,
};
use sqlx::SqlitePool;

use crate::metadata_overrides::sql::{override_join_sql, overrides_win_sql, safe_overrides_sql};

use super::pair::{pair_choices, resolve_pair, FileChoice, PairChoices};
use super::settings::generation_available;
use super::{
    cancel_for_book, enqueue, is_english, map_is_stale, maps_for_book, queue_overview,
    remove_for_book, AudioChoice, MapRow, MapStatus, OmnisyncError,
};

/// Resolve a book uuid (merged uuids included) to its id.
async fn book_id(pool: &SqlitePool, book_uuid: &str) -> Result<i64, OmnisyncError> {
    crate::resolve_book_id_by_uuid(pool, book_uuid)
        .await?
        .ok_or(OmnisyncError::BookNotFound)
}

/// A book's Omnisync status.
pub async fn book_status(
    pool: &SqlitePool,
    book_uuid: &str,
) -> Result<OmnisyncStatus, OmnisyncError> {
    let book_id = book_id(pool, book_uuid).await?;
    let maps = maps_for_book(pool, book_id).await?;
    let files = file_labels(pool, book_id).await?;
    let choices = pair_choices(pool, book_id).await?;
    let english = is_english(pool, book_id).await?;
    let can_generate = english
        && !choices.ebooks.is_empty()
        && !choices.audio.is_empty()
        && generation_available(pool).await?;

    let mut map = None;
    if let Some(ready) = maps.iter().find(|m| m.status == MapStatus::Ready) {
        map = Some(OmnisyncMapInfo {
            pair: wire_pair(ready, &files),
            coverage: ready.coverage.unwrap_or(0.0),
            audio_coverage: ready.audio_coverage,
            abridged: ready.is_abridged(),
            model_id: ready.model_id.clone(),
            stale: map_is_stale(pool, ready).await?,
            finished_at: ready.finished_at.unwrap_or(ready.requested_at),
        });
    }
    let mut request = None;
    if let Some(row) = maps.iter().rev().find(|m| m.status != MapStatus::Ready) {
        request = Some(request_info(pool, row, &files).await?);
    }
    let state = headline(map.as_ref(), request.as_ref(), english);
    Ok(OmnisyncStatus {
        state,
        map,
        request,
        can_generate,
    })
}

/// The status line's headline: work in progress first, then a usable map,
/// then the newest bad news.
fn headline(
    map: Option<&OmnisyncMapInfo>,
    request: Option<&OmnisyncRequestInfo>,
    english: bool,
) -> OmnisyncState {
    match (request.map(|r| r.state), map.map(|m| m.stale)) {
        (Some(OmnisyncRequestState::Running), _) => OmnisyncState::Running,
        (Some(OmnisyncRequestState::Queued), _) => OmnisyncState::Queued,
        (_, Some(false)) => OmnisyncState::Ready,
        (Some(OmnisyncRequestState::Failed), _) => OmnisyncState::Failed,
        (None, Some(true)) => OmnisyncState::Stale,
        (None, None) if !english => OmnisyncState::UnsupportedLanguage,
        (None, None) => OmnisyncState::None,
    }
}

async fn request_info(
    pool: &SqlitePool,
    row: &MapRow,
    files: &HashMap<i64, String>,
) -> Result<OmnisyncRequestInfo, OmnisyncError> {
    let state = match row.status {
        MapStatus::Queued => OmnisyncRequestState::Queued,
        MapStatus::Running => OmnisyncRequestState::Running,
        _ => OmnisyncRequestState::Failed,
    };
    let queue_position = match row.status {
        MapStatus::Queued => Some(
            sqlx::query_scalar::<_, i64>(
                // `id <> ?`: the runner may have started this row since it was read.
                "SELECT COUNT(*) FROM omnisync_maps
                 WHERE id <> ?3
                   AND (status = 'running'
                    OR (status = 'queued' AND (requested_at, id) < (?1, ?2)))",
            )
            .bind(row.requested_at)
            .bind(row.id)
            .bind(row.id)
            .fetch_one(pool)
            .await?,
        ),
        _ => None,
    };
    Ok(OmnisyncRequestInfo {
        pair: wire_pair(row, files),
        state,
        progress: (row.status == MapStatus::Running).then_some(row.progress),
        queue_position,
        reason: (row.status == MapStatus::Failed)
            .then(|| row.error.clone())
            .flatten(),
        coverage: (row.status == MapStatus::Failed)
            .then_some(row.coverage)
            .flatten(),
        audio_coverage: (row.status == MapStatus::Failed)
            .then_some(row.audio_coverage)
            .flatten(),
        requested_at: row.requested_at,
    })
}

/// Every file name of the book by id, for naming a map's pair.
async fn file_labels(
    pool: &SqlitePool,
    book_id: i64,
) -> Result<HashMap<i64, String>, OmnisyncError> {
    let rows: Vec<(i64, String, String)> =
        sqlx::query_as("SELECT id, filename, format FROM book_files WHERE book_id = ?")
            .bind(book_id)
            .fetch_all(pool)
            .await?;
    Ok(rows
        .into_iter()
        .map(|(id, name, format)| (id, format!("{name}.{}", format.to_ascii_lowercase())))
        .collect())
}

/// A map row's pair as the wire names it. A file since removed from the
/// library keeps a generic name; the map is stale anyway.
fn wire_pair(row: &MapRow, files: &HashMap<i64, String>) -> OmnisyncPair {
    let label = |id: i64| {
        files
            .get(&id)
            .cloned()
            .unwrap_or_else(|| "a file no longer in the library".to_string())
    };
    let (audio, audio_label) = match row.audio {
        AudioChoice::All => (OmnisyncAudioSource::All(true), None),
        AudioChoice::File(id) => (OmnisyncAudioSource::File(id), Some(label(id))),
    };
    OmnisyncPair {
        ebook_file_id: row.ebook_file_id,
        ebook_label: label(row.ebook_file_id),
        audio,
        audio_label,
        audio_file_count: row.audio_file_ids.len() as i64,
    }
}

/// The generate dialog's choices for a book, with the current map's pair.
pub async fn choices(
    pool: &SqlitePool,
    book_uuid: &str,
) -> Result<OmnisyncPairChoices, OmnisyncError> {
    let book_id = book_id(pool, book_uuid).await?;
    let PairChoices { ebooks, audio } = pair_choices(pool, book_id).await?;
    let mut audio_choices = Vec::with_capacity(audio.len() + 1);
    if audio.len() > 1 {
        let total: f64 = audio.iter().map(|f| f.duration_seconds).sum();
        audio_choices.push(OmnisyncAudioChoice {
            source: OmnisyncAudioSource::All(true),
            label: None,
            file_count: audio.len() as i64,
            duration_seconds: total,
        });
    }
    audio_choices.extend(audio.iter().map(|f: &FileChoice| OmnisyncAudioChoice {
        source: OmnisyncAudioSource::File(f.book_file_id),
        label: Some(f.label.clone()),
        file_count: 1,
        duration_seconds: f.duration_seconds,
    }));
    let files = file_labels(pool, book_id).await?;
    let current = maps_for_book(pool, book_id)
        .await?
        .iter()
        .find(|m| m.status == MapStatus::Ready)
        .map(|m| wire_pair(m, &files));
    Ok(OmnisyncPairChoices {
        ebooks: ebooks
            .into_iter()
            .map(|f| OmnisyncEbookChoice {
                book_file_id: f.book_file_id,
                label: f.label,
                size_bytes: f.size_bytes,
            })
            .collect(),
        audio: audio_choices,
        current,
    })
}

/// Queue a map for the pair an admin chose. Returns the request and
/// whether it is new (an already queued or running request comes back as is).
pub async fn request_map(
    pool: &SqlitePool,
    book_uuid: &str,
    ebook_file_id: i64,
    audio: OmnisyncAudioSource,
    requested_by: i64,
) -> Result<(MapRow, bool), OmnisyncError> {
    let book_id = book_id(pool, book_uuid).await?;
    if !generation_available(pool).await? {
        return Err(OmnisyncError::Unavailable);
    }
    let audio = match audio {
        OmnisyncAudioSource::All(true) => AudioChoice::All,
        OmnisyncAudioSource::File(id) => AudioChoice::File(id),
        OmnisyncAudioSource::All(false) => {
            return Err(OmnisyncError::NotOnBook(
                "choose all audio files or one of them".into(),
            ))
        }
    };
    let pair = resolve_pair(pool, book_id, ebook_file_id, audio).await?;
    if !is_english(pool, book_id).await? {
        return Err(OmnisyncError::UnsupportedLanguage);
    }
    enqueue(pool, book_id, &pair, Some(requested_by)).await
}

/// Remove a book's maps and requests. Returns the ids of rows that were
/// running, whose aligners the caller stops.
pub async fn remove_map(pool: &SqlitePool, book_uuid: &str) -> Result<Vec<i64>, OmnisyncError> {
    let book_id = book_id(pool, book_uuid).await?;
    remove_for_book(pool, book_id).await
}

/// Cancel a book's waiting or running request, keeping its finished map.
/// Returns the ids of rows that were running, whose aligners the caller stops.
pub async fn cancel_request(pool: &SqlitePool, book_uuid: &str) -> Result<Vec<i64>, OmnisyncError> {
    let book_id = book_id(pool, book_uuid).await?;
    cancel_for_book(pool, book_id).await
}

/// The admin card's view: the switch, the model, the running book and the
/// queue's length.
pub async fn admin_view(pool: &SqlitePool) -> Result<OmnisyncSettings, OmnisyncError> {
    let model = super::model_state(pool).await?;
    let queue = queue_overview(pool).await?;
    let running = match &queue.running {
        Some(row) => Some(book_ref(pool, row).await?),
        None => None,
    };
    Ok(OmnisyncSettings {
        enabled: super::omnisync_enabled(pool).await?,
        model: OmnisyncModel {
            id: model
                .id
                .or_else(|| super::pinned_bundle().map(|b| b.id))
                .unwrap_or_default(),
            status: model.status,
            progress: model.progress,
            error: model.error,
            attribution: super::MODEL_ATTRIBUTION.to_string(),
        },
        running,
        queued: queue.queued.len() as i64,
    })
}

/// The book a map row is for, titled as its book page shows it. A cleared
/// title override falls back to the scanned one: the card always names the book.
async fn book_ref(pool: &SqlitePool, row: &MapRow) -> Result<OmnisyncBookRef, OmnisyncError> {
    let (book_uuid, title): (String, Option<String>) = sqlx::query_as(concat!(
        "SELECT b.uuid, COALESCE(NULLIF(CASE WHEN ",
        overrides_win_sql!(),
        " THEN json_extract(",
        safe_overrides_sql!("mo"),
        ", '$.title') END, ''), b.title) FROM books b",
        override_join_sql!(),
        "WHERE b.id = ?"
    ))
    .bind(row.book_id)
    .fetch_one(pool)
    .await?;
    Ok(OmnisyncBookRef {
        book_uuid,
        title: title.unwrap_or_default(),
        progress: (row.status == MapStatus::Running).then_some(row.progress),
    })
}
