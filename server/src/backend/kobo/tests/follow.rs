//! Follow mode through a book's word-level map: what a Kobo receives on its
//! next sync after the reader listened on another surface.

use axum::http::StatusCode;
use omnibus_db as db;
use serde_json::Value;
use sqlx::SqlitePool;
use tower::ServiceExt;

use crate::backend::kobo::dto::rfc3339;

use super::sync::{first_reading_state, resync};
use super::{body_json, fixture, get, opt_in, seed_book_with_kepub_cache};

/// Give the seeded book (one chapter, `STATE_SOURCE_C1`) a 100 s audiobook, a
/// follow link and a ready word-level map; returns the audio file's id.
async fn seed_mapped_follow_book(
    pool: &SqlitePool,
    uid: i64,
    uuid: &str,
    lib: &std::path::Path,
) -> i64 {
    let book_id = db::resolve_book_id_by_uuid(pool, uuid)
        .await
        .unwrap()
        .unwrap();
    let (epub_id, _) = db::book_file_with_id(pool, book_id, "EPUB")
        .await
        .unwrap()
        .unwrap();
    let structure = db::ebook::toc::extract_structure_from_path(&lib.join("sub").join("book.epub"))
        .unwrap()
        .unwrap();
    db::epub_structure::replace_structure(pool, epub_id, &structure)
        .await
        .unwrap();
    let audio: i64 = sqlx::query_scalar(
        "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch, scan_key, ordinal)
         VALUES (?, 'M4B', 'a', 5, 5, 'a.m4b', 0) RETURNING id",
    )
    .bind(book_id)
    .fetch_one(pool)
    .await
    .unwrap();
    sqlx::query(
        "INSERT INTO book_file_parts (book_file_id, ordinal, filename, size_bytes, mtime_epoch, duration_seconds)
         VALUES (?, 0, 'a.m4b', 5, 5, 100.0)",
    )
    .bind(audio)
    .execute(pool)
    .await
    .unwrap();
    db::cross_format::upsert_link(
        pool,
        uid,
        uuid,
        omnibus_shared::cross_format::CrossFormatLinkMode::Sequence,
        None,
    )
    .await
    .unwrap();
    let word = |o: u16, s: f64| db::omnisync::WordTiming::new(o, Some(s));
    let pair = db::omnisync::resolve_pair(
        pool,
        book_id,
        epub_id,
        db::omnisync::AudioChoice::File(audio),
    )
    .await
    .unwrap();
    let (map, _) = db::omnisync::enqueue(pool, book_id, &pair, None)
        .await
        .unwrap();
    db::omnisync::mark_running(pool, map.id, "m1")
        .await
        .unwrap();
    db::omnisync::insert_segments(
        pool,
        map.id,
        &[
            // "Opening paragraph text."
            db::omnisync::SegmentRow {
                spine_index: 0,
                char_start: 0,
                char_end: 23,
                audio_file_id: audio,
                audio_start: 5.0,
                audio_end: 7.0,
                confidence: 0.9,
                words: vec![word(0, 0.0), word(8, 0.4), word(18, 0.8)],
            },
            // "Second paragraph target text."
            db::omnisync::SegmentRow {
                spine_index: 0,
                char_start: 24,
                char_end: 53,
                audio_file_id: audio,
                audio_start: 10.0,
                audio_end: 12.0,
                confidence: 0.9,
                words: vec![word(0, 0.0), word(7, 0.5), word(17, 1.0), word(24, 1.5)],
            },
        ],
    )
    .await
    .unwrap();
    db::omnisync::finish(
        pool,
        map.id,
        db::omnisync::RunShares {
            text: 0.97,
            audio: 0.97,
        },
    )
    .await
    .unwrap();
    audio
}

/// A web reading position at `cfi`, dated `clock`.
async fn read_at(pool: &SqlitePool, uid: i64, uuid: &str, cfi: &str, clock: i64) {
    let update = omnibus_shared::ProgressUpdate {
        book_uuid: uuid.to_owned(),
        format: omnibus_shared::ProgressFormat::Epub,
        epub_cfi: Some(cfi.into()),
        audio_position_seconds: None,
        progress_percent: None,
        kobo_location: None,
        book_file_id: None,
        client_updated_at: Some(clock),
        read_client_id: None,
    };
    db::progress::upsert_progress(pool, uid, &update)
        .await
        .unwrap();
}

/// A listening position `seconds` into `audio`, dated `clock`. 10.6 s is
/// "paragraph" in the second paragraph; 10.6 % of the book by proportion
/// would still be the first.
async fn listen_at(pool: &SqlitePool, uid: i64, uuid: &str, audio: i64, seconds: f64, clock: i64) {
    let update = omnibus_shared::ProgressUpdate {
        book_uuid: uuid.to_owned(),
        format: omnibus_shared::ProgressFormat::Audio,
        epub_cfi: None,
        audio_position_seconds: Some(seconds),
        progress_percent: None,
        kobo_location: None,
        book_file_id: Some(audio),
        client_updated_at: Some(clock),
        read_client_id: None,
    };
    db::progress::upsert_progress(pool, uid, &update)
        .await
        .unwrap();
}

/// The response body of one `library/sync`, asserted 200.
async fn sync_body(app: &axum::Router, req: axum::http::Request<axum::body::Body>) -> Value {
    let res = app.clone().oneshot(req).await.unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    body_json(res).await
}

/// Follow mode on a book with a word-level map: a newer listening position
/// reaches the Kobo as the span holding the word being spoken, where the
/// proportional tiers would have put it in the first paragraph.
#[tokio::test]
async fn follow_link_span_uses_word_matched_position() {
    let (app, pool, token, uid) = fixture().await;
    let (uuid, _guard, lib) = seed_book_with_kepub_cache(&pool, "omnisync_follow", true).await;
    opt_in(&pool, uid, std::slice::from_ref(&uuid)).await;
    let audio = seed_mapped_follow_book(&pool, uid, &uuid, &lib).await;
    read_at(&pool, uid, &uuid, "epubcfi(/6/2!/4/2/1:0)", 100).await;
    listen_at(&pool, uid, &uuid, audio, 10.6, 200).await;

    let json = sync_body(&app, get(format!("/kobo/{token}/v1/library/sync"))).await;
    let reading_state = first_reading_state(&json).expect("a reading state in the sync body");
    assert_eq!(
        reading_state["CurrentBookmark"]["Location"]["Value"], "kobo.2.1",
        "the follow lane lands on the matched word's span: {reading_state}"
    );
}

/// A Kobo that already holds the book: a listening move alone re-announces it,
/// and the bookmark carries the listening position's time so the device takes
/// it over its own older one.
#[tokio::test]
async fn library_sync_delivers_a_newer_listening_position_to_a_device_already_holding_the_book() {
    let (app, pool, token, uid) = fixture().await;
    let (uuid, _guard, lib) = seed_book_with_kepub_cache(&pool, "omnisync_follow_held", true).await;
    opt_in(&pool, uid, std::slice::from_ref(&uuid)).await;
    let audio = seed_mapped_follow_book(&pool, uid, &uuid, &lib).await;
    read_at(&pool, uid, &uuid, "epubcfi(/6/2!/4/2/1:0)", 100).await;
    let first = sync_body(&app, get(format!("/kobo/{token}/v1/library/sync"))).await;
    let held = first_reading_state(&first).expect("the first sync carries the book's state");
    assert_eq!(held["CurrentBookmark"]["Location"]["Value"], "kobo.1.1");
    assert!(
        first_reading_state(&sync_body(&app, resync(&token)).await).is_none(),
        "nothing moved, so nothing is re-announced"
    );

    listen_at(&pool, uid, &uuid, audio, 10.6, 200).await;
    let json = sync_body(&app, resync(&token)).await;

    let reading_state = first_reading_state(&json).expect("the listening move is announced");
    assert_eq!(
        reading_state["CurrentBookmark"]["Location"]["Value"], "kobo.2.1",
        "{reading_state}"
    );
    assert_eq!(
        reading_state["CurrentBookmark"]["LastModified"],
        rfc3339(200)
    );
    assert!(
        first_reading_state(&sync_body(&app, resync(&token)).await).is_none(),
        "delivered once, then settled"
    );
}

/// With follow off, a listening move is no reading-state change: the device
/// keeps the stored reading position and hears nothing new.
#[tokio::test]
async fn library_sync_ignores_a_listening_move_when_follow_is_off() {
    let (app, pool, token, uid) = fixture().await;
    let (uuid, _guard, lib) = seed_book_with_kepub_cache(&pool, "omnisync_follow_off", true).await;
    opt_in(&pool, uid, std::slice::from_ref(&uuid)).await;
    let audio = seed_mapped_follow_book(&pool, uid, &uuid, &lib).await;
    db::cross_format::set_follow(&pool, uid, &uuid, false)
        .await
        .unwrap();
    read_at(&pool, uid, &uuid, "epubcfi(/6/2!/4/2/1:0)", 100).await;
    sync_body(&app, get(format!("/kobo/{token}/v1/library/sync"))).await;

    listen_at(&pool, uid, &uuid, audio, 10.6, 200).await;
    let json = sync_body(&app, resync(&token)).await;

    assert!(first_reading_state(&json).is_none(), "{json}");
}
