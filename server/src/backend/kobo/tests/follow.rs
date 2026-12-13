//! Follow mode through a book's word-level map: what a Kobo receives on its
//! next sync after the reader listened on another surface.

use axum::http::StatusCode;
use omnibus_db as db;
use tower::ServiceExt;

use super::sync::first_reading_state;
use super::{body_json, fixture, get, opt_in, seed_book_with_kepub_cache};

/// Follow mode on a book with a word-level map: a newer listening position
/// reaches the Kobo as the span holding the word being spoken, where the
/// proportional tiers would have put it in the first paragraph.
#[tokio::test]
async fn follow_link_span_uses_word_matched_position() {
    let (app, pool, token, uid) = fixture().await;
    let (uuid, _guard, lib) = seed_book_with_kepub_cache(&pool, "omnisync_follow", true).await;
    opt_in(&pool, uid, std::slice::from_ref(&uuid)).await;
    let book_id = db::resolve_book_id_by_uuid(&pool, &uuid)
        .await
        .unwrap()
        .unwrap();
    let (epub_id, _) = db::book_file_with_id(&pool, book_id, "EPUB")
        .await
        .unwrap()
        .unwrap();
    let structure = db::ebook::toc::extract_structure_from_path(&lib.join("sub").join("book.epub"))
        .unwrap()
        .unwrap();
    db::epub_structure::replace_structure(&pool, epub_id, &structure)
        .await
        .unwrap();
    let audio: i64 = sqlx::query_scalar(
        "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch, scan_key, ordinal)
         VALUES (?, 'M4B', 'a', 5, 5, 'a.m4b', 0) RETURNING id",
    )
    .bind(book_id)
    .fetch_one(&pool)
    .await
    .unwrap();
    sqlx::query(
        "INSERT INTO book_file_parts (book_file_id, ordinal, filename, size_bytes, mtime_epoch, duration_seconds)
         VALUES (?, 0, 'a.m4b', 5, 5, 100.0)",
    )
    .bind(audio)
    .execute(&pool)
    .await
    .unwrap();
    db::cross_format::upsert_link(
        &pool,
        uid,
        &uuid,
        omnibus_shared::cross_format::CrossFormatLinkMode::Sequence,
        None,
    )
    .await
    .unwrap();
    let word = |o: u16, s: f64| db::omnisync::WordTiming::new(o, Some(s));
    let pair = db::omnisync::resolve_pair(
        &pool,
        book_id,
        epub_id,
        db::omnisync::AudioChoice::File(audio),
    )
    .await
    .unwrap();
    let (map, _) = db::omnisync::enqueue(&pool, book_id, &pair, None)
        .await
        .unwrap();
    db::omnisync::mark_running(&pool, map.id, "m1")
        .await
        .unwrap();
    db::omnisync::insert_segments(
        &pool,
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
        &pool,
        map.id,
        db::omnisync::RunShares {
            text: 0.97,
            audio: 0.97,
        },
    )
    .await
    .unwrap();
    let epub_at = |cfi: &str, clock: i64| omnibus_shared::ProgressUpdate {
        book_uuid: uuid.clone(),
        format: omnibus_shared::ProgressFormat::Epub,
        epub_cfi: Some(cfi.into()),
        audio_position_seconds: None,
        progress_percent: None,
        kobo_location: None,
        book_file_id: None,
        client_updated_at: Some(clock),
    };
    db::progress::upsert_progress(&pool, uid, &epub_at("epubcfi(/6/2!/4/2/1:0)", 100))
        .await
        .unwrap();
    // 10.6 s is "paragraph" in the second paragraph; 10.6 % of the book by
    // proportion would still be the first.
    db::progress::upsert_progress(
        &pool,
        uid,
        &omnibus_shared::ProgressUpdate {
            book_uuid: uuid.clone(),
            format: omnibus_shared::ProgressFormat::Audio,
            epub_cfi: None,
            audio_position_seconds: Some(10.6),
            progress_percent: None,
            kobo_location: None,
            book_file_id: Some(audio),
            client_updated_at: Some(200),
        },
    )
    .await
    .unwrap();

    let res = app
        .clone()
        .oneshot(get(format!("/kobo/{token}/v1/library/sync")))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let json = body_json(res).await;
    let reading_state = first_reading_state(&json).expect("a reading state in the sync body");
    assert_eq!(
        reading_state["CurrentBookmark"]["Location"]["Value"], "kobo.2.1",
        "the follow lane lands on the matched word's span: {reading_state}"
    );
}
