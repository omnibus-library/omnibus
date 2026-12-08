//! `/api/covers/*` and `/api/thumbs/*` handlers: session-gated reads that
//! resolve a book uuid through the db layer and stream the cached cover or WebP
//! thumbnail bytes back. Authenticated via [`MediaAuthUser`] (cookie / bearer /
//! `?token=` query, the last so the mobile WebView's `<img>` fetches can carry
//! the session). Mounted on the mobile REST router in [`super::rest_router`].

use axum::{
    extract::{Path, State},
    http::{header, HeaderMap},
    response::{IntoResponse, Response},
};
use omnibus_db::{self as db};
use omnibus_shared::FileBytes;

use super::conditional::{content_etag, namespaced_content_etag, MEDIA_CACHE_CONTROL, MEDIA_VARY};
use super::{internal, AppState};
use crate::auth::MediaAuthUser;

/// Get a book's cover
///
/// The full-size cover image, in the format it was stored in.
#[utoipa::path(
    get,
    path = "/api/covers/{uuid}",
    tag = "Covers",
    security(("bearer" = []), ("session_cookie" = []), ("media_token" = [])),
    params(("uuid" = String, Path, description = "The book's uuid.")),
    responses(
        (status = 200, description = "The cover image.", body = FileBytes, content_type = "image/*"),
        (status = 304, description = "The cover is unchanged since the `ETag` sent in `If-None-Match`."),
        (status = 404, description = "No book has that uuid, or the book has no cover."),
    ),
)]
pub(super) async fn get_cover(
    _user: MediaAuthUser,
    State(state): State<AppState>,
    Path(uuid): Path<String>,
    headers: HeaderMap,
) -> Response {
    cover_response(&state, &uuid, &headers).await
}

/// A book's full-size cover, `404` when it has none: the body of [`get_cover`], for the
/// routes that authorise the read some other way.
pub(super) async fn cover_response(state: &AppState, uuid: &str, headers: &HeaderMap) -> Response {
    tracing::debug!(uuid, "cover: request received");
    // Resolve uuid → id so the existing id-keyed `db::get_cover` (which
    // reads cover bytes from `<covers_dir>/<uuid>.<ext>` by way of the
    // books row) stays unchanged. The route surface is uuid-keyed so
    // bookmarked URLs survive reindexes; the storage layer keeps using
    // the autoincrement id internally for join performance.
    let id = match db::resolve_book_id_by_uuid(&state.pool, uuid).await {
        Ok(Some(id)) => id,
        Ok(None) => {
            tracing::warn!(uuid, "cover: book not found (404)");
            return axum::http::StatusCode::NOT_FOUND.into_response();
        }
        Err(e) => return internal("resolve_book_id_by_uuid", e),
    };
    match db::get_cover(&state.pool, id).await {
        Ok(Some((mime, bytes))) => image_response(headers, &mime, bytes),
        Ok(None) => {
            tracing::warn!(uuid, book_id = id, "cover: no cover image on record (404)");
            axum::http::StatusCode::NOT_FOUND.into_response()
        }
        Err(error) => internal("read cover", error),
    }
}

/// A cover image as the `200` that carries its content `ETag`, or the `304` when the request's
/// `If-None-Match` already has it.
pub(super) fn image_response(headers: &HeaderMap, mime: &str, bytes: Vec<u8>) -> Response {
    let etag = content_etag(&bytes);
    if if_none_match_hits(headers, &etag) {
        tracing::debug!("cover: not modified (304)");
        return not_modified(&etag);
    }
    tracing::debug!(mime, bytes = bytes.len(), "cover: serving");
    (
        [
            (header::CONTENT_TYPE, mime),
            (header::CACHE_CONTROL, MEDIA_CACHE_CONTROL),
            (header::ETAG, etag.as_str()),
            (header::VARY, MEDIA_VARY),
            // Prevent browsers from MIME-sniffing a cover into an
            // executable type (e.g. an SVG disguised as JPEG).
            (header::X_CONTENT_TYPE_OPTIONS, "nosniff"),
        ],
        bytes,
    )
        .into_response()
}

/// `Cache-Control` for the stand-in cover the thumb miss path serves while the
/// WebP is still generating. Short, because the real thumbnail is seconds
/// away — and shared by that path's 200 and 304 so the two cannot drift.
const THUMB_PENDING_CACHE_CONTROL: &str = "private, max-age=5";

/// Namespace for the stand-in cover's validator, keeping it out of the value
/// space `db::thumbs::thumb_etag` draws from.
const STAND_IN_ETAG_PREFIX: &str = "cover-";

/// Whether the request's `If-None-Match` already carries the current
/// `etag` — i.e. the client's cached copy is still current and a 304 can
/// stand in for the full body.
fn if_none_match_hits(headers: &HeaderMap, etag: &str) -> bool {
    headers
        .get(header::IF_NONE_MATCH)
        .and_then(|v| v.to_str().ok())
        .is_some_and(|v| super::conditional::if_none_match_hits(v, etag))
}

/// Build a `304 Not Modified` response carrying the same `Cache-Control` /
/// `Vary` a 200 from these handlers would.
fn not_modified(etag: &str) -> Response {
    super::conditional::not_modified(etag, MEDIA_CACHE_CONTROL, MEDIA_VARY)
}

/// Get a cover thumbnail
///
/// The cover as a WebP thumbnail, `sm` (160×240), `md` (320×480) or `lg` (640×960). A
/// thumbnail is made on first request: until it is ready, which takes seconds, the full
/// cover stands in for it, marked to be cached for only a few seconds.
#[utoipa::path(
    get,
    path = "/api/thumbs/{uuid}/{size}",
    tag = "Covers",
    security(("bearer" = []), ("session_cookie" = []), ("media_token" = [])),
    params(
        ("uuid" = String, Path, description = "The book's uuid."),
        ("size" = String, Path, description = "`sm`, `md` or `lg`."),
    ),
    responses(
        (status = 200, description = "The thumbnail, or the full cover while the thumbnail is being made.",
            body = FileBytes, content_type = "image/*"),
        (status = 202, description = "The book has no cover, so there is no thumbnail to make."),
        (status = 304, description = "The image is unchanged since the `ETag` sent in `If-None-Match`."),
        (status = 400, description = "`size` is not `sm`, `md` or `lg`."),
        (status = 404, description = "No book has that uuid."),
    ),
)]
pub(super) async fn get_thumb(
    _user: MediaAuthUser,
    State(state): State<AppState>,
    Path((uuid, size_str)): Path<(String, String)>,
    headers: HeaderMap,
) -> Response {
    tracing::debug!(uuid, size = %size_str, "thumb: request received");
    let Some(size) = parse_thumb_size(&size_str) else {
        tracing::warn!(uuid, size = %size_str, "thumb: invalid size parameter (400)");
        return (
            axum::http::StatusCode::BAD_REQUEST,
            "invalid size; use sm, md, or lg",
        )
            .into_response();
    };
    // uuid → id translation: see the comment in `get_cover` for why we
    // resolve at the edge rather than rewriting the thumbnail pipeline
    // to be uuid-keyed end-to-end.
    let id = match db::resolve_book_id_by_uuid(&state.pool, &uuid).await {
        Ok(Some(id)) => id,
        Ok(None) => {
            tracing::warn!(uuid, "thumb: book not found (404)");
            return axum::http::StatusCode::NOT_FOUND.into_response();
        }
        Err(e) => return internal("resolve_book_id_by_uuid", e),
    };

    let last_modified_epoch = match db::get_last_modified_epoch(&state.pool, id).await {
        Ok(Some(ts)) => ts,
        Ok(None) => {
            tracing::warn!(
                uuid,
                book_id = id,
                "thumb: book has no last_modified_epoch (404)"
            );
            return axum::http::StatusCode::NOT_FOUND.into_response();
        }
        Err(e) => return internal("read last_modified_epoch", e),
    };

    if let Some(resp) =
        thumb_cache_hit_response(&uuid, id, size, last_modified_epoch, &headers).await
    {
        return resp;
    }

    thumb_cache_miss_response(&state, &uuid, id, size, last_modified_epoch, &headers).await
}

/// Parse the `sm`/`md`/`lg` size path segment. `None` on an unrecognized
/// value; the caller owns logging + building the 400 response (kept out of
/// this helper so its `Err` isn't a full `Response` — clippy's
/// `result_large_err`).
fn parse_thumb_size(size_str: &str) -> Option<db::ThumbSize> {
    size_str.parse().ok()
}

/// Cache-hit stage: thumb exists and is fresh. Returns `None` to fall
/// through to the miss/regenerate path when the file isn't there (stale or
/// never generated) so the caller doesn't need to duplicate that decision.
/// Async I/O here so a hot `srcset` grid doesn't pin tokio worker threads on
/// the synchronous read.
async fn thumb_cache_hit_response(
    uuid: &str,
    id: i64,
    size: db::ThumbSize,
    last_modified_epoch: i64,
    headers: &HeaderMap,
) -> Option<Response> {
    if db::thumbs::is_stale_async(id, size, last_modified_epoch).await {
        return None;
    }

    // Derived from values already in hand (#1751), no file I/O — so a
    // matching `If-None-Match` can be answered without ever reading the
    // thumb off disk. The thumb's file is named by this exact `(book_id,
    // size, last_modified_epoch)` triple, so this validator cannot disagree
    // with the freshness check.
    let etag = db::thumbs::thumb_etag(id, size, last_modified_epoch);
    spawn_touch_thumb(id, size, last_modified_epoch);

    if if_none_match_hits(headers, &etag) {
        tracing::debug!(uuid, book_id = id, ?size, "thumb: not modified (304)");
        return Some(not_modified(&etag));
    }

    let thumb_path = db::thumb_path_for(id, size, last_modified_epoch);
    let bytes = tokio::fs::read(&thumb_path).await.ok()?;
    tracing::debug!(
        uuid,
        book_id = id,
        ?size,
        bytes = bytes.len(),
        "thumb: cache hit"
    );
    // Same rationale as `get_cover` (#1086): the server regenerates this
    // WebP as soon as the underlying cover changes (`invalidate_thumbs`),
    // but a `max-age`-only Cache-Control never lets the browser notice — it
    // keeps serving its own day-old copy from the identical URL. `no-cache`
    // + `ETag` make every reload check back, cheaply, via a 304 when
    // nothing changed.
    Some(
        (
            [
                (header::CONTENT_TYPE, "image/webp"),
                (header::CACHE_CONTROL, MEDIA_CACHE_CONTROL),
                (header::ETAG, etag.as_str()),
                (header::VARY, MEDIA_VARY),
                (header::X_CONTENT_TYPE_OPTIONS, "nosniff"),
            ],
            bytes,
        )
            .into_response(),
    )
}

/// Fire-and-forget mtime bump so `evict_if_over_cap` treats this thumb as
/// recently used (LRU); never adds latency. Called on both the 200 and 304
/// paths: a revalidated thumb is still a used one.
fn spawn_touch_thumb(id: i64, size: db::ThumbSize, last_modified_epoch: i64) {
    tokio::spawn(async move {
        if let Err(join_err) = tokio::task::spawn_blocking(move || {
            db::thumbs::touch_thumb(id, size, last_modified_epoch)
        })
        .await
        {
            let kind = if join_err.is_panic() {
                "panicked"
            } else {
                "was cancelled"
            };
            tracing::warn!(error = %join_err, book_id = id, "thumbs: touch_thumb {kind}");
        }
    });
}

/// Cache-miss (or stale) stage: serve the full cover, with its own validator,
/// as a stand-in for the missing thumbnail and queue thumbnail generation;
/// `202` when the book has no cover.
async fn thumb_cache_miss_response(
    state: &AppState,
    uuid: &str,
    id: i64,
    size: db::ThumbSize,
    last_modified_epoch: i64,
    headers: &HeaderMap,
) -> Response {
    // Cover first: queuing for a coverless book only logs a guaranteed
    // `no cover for book …` worker error on every request.
    match db::get_cover(&state.pool, id).await {
        Ok(Some((mime, bytes))) => {
            // Queued before the conditional answer, not after: a client that
            // keeps revalidating this stand-in is precisely the one waiting on
            // the WebP, so a 304 must still drive generation forward.
            state.worker.post(db::worker::Task::GenerateThumbs {
                book_id: id,
                last_modified_epoch,
            });
            // The cover's own content hash, not `thumb_etag` — these are the
            // cover bytes — and namespaced so it cannot *collide* with one
            // either. Both derivations render 16 hex digits, so without the
            // prefix a chance equality would answer 304 to a client asking for
            // the real WebP and leave it on the stand-in for good. The prefix
            // is what makes "once the WebP lands you get the WebP" a guarantee
            // rather than a very good bet.
            let etag = namespaced_content_etag(STAND_IN_ETAG_PREFIX, &bytes);
            if if_none_match_hits(headers, &etag) {
                tracing::debug!(
                    uuid,
                    book_id = id,
                    ?size,
                    "thumb: cache miss — stand-in cover not modified (304)"
                );
                return super::conditional::not_modified(
                    &etag,
                    THUMB_PENDING_CACHE_CONTROL,
                    MEDIA_VARY,
                );
            }
            tracing::debug!(
                uuid,
                book_id = id,
                ?size,
                "thumb: cache miss — queuing generation, serving original cover"
            );
            (
                [
                    (header::CONTENT_TYPE, mime.as_str()),
                    (header::CACHE_CONTROL, THUMB_PENDING_CACHE_CONTROL),
                    (header::ETAG, etag.as_str()),
                    (header::VARY, MEDIA_VARY),
                    (header::X_CONTENT_TYPE_OPTIONS, "nosniff"),
                ],
                bytes,
            )
                .into_response()
        }
        Ok(None) => {
            tracing::debug!(
                uuid,
                book_id = id,
                "thumb: cache miss and no cover image — returning 202"
            );
            axum::http::StatusCode::ACCEPTED.into_response()
        }
        Err(e) => internal("cover fetch for thumb", e),
    }
}

#[cfg(test)]
mod tests;
