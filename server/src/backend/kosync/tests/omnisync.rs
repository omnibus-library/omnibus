//! A KOReader push on a book with a word-level map: the XPointer it stores as
//! a CFI is what the web's audio resume maps by word. KOReader itself never
//! follows a listening position; it keeps the stored reading position.

use omnibus_shared::cross_format::{CrossFormatLinkMode, CrossFormatResume};

use super::*;

#[tokio::test]
async fn kosync_push_then_audio_resume_lands_on_the_matched_word() {
    let r = reader().await;
    let (uuid, document, file) = seeded_book(&r).await;
    let book_id = db::resolve_book_id_by_uuid(&r.pool, &uuid)
        .await
        .unwrap()
        .unwrap();
    let (epub, _) = db::book_file_with_id(&r.pool, book_id, "EPUB")
        .await
        .unwrap()
        .unwrap();
    let structure = db::ebook::toc::extract_structure_from_path(&file)
        .unwrap()
        .unwrap();
    db::epub_structure::replace_structure(&r.pool, epub, &structure)
        .await
        .unwrap();
    let audio: i64 = sqlx::query_scalar(
        "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch, scan_key, ordinal)
         VALUES (?, 'M4B', 'a', 5, 5, 'a.m4b', 0) RETURNING id",
    )
    .bind(book_id)
    .fetch_one(&r.pool)
    .await
    .unwrap();
    sqlx::query(
        "INSERT INTO book_file_parts (book_file_id, ordinal, filename, size_bytes, mtime_epoch, duration_seconds)
         VALUES (?, 0, 'a.m4b', 5, 5, 100.0)",
    )
    .bind(audio)
    .execute(&r.pool)
    .await
    .unwrap();
    db::cross_format::upsert_link(
        &r.pool,
        r.user_id,
        &uuid,
        CrossFormatLinkMode::Sequence,
        None,
    )
    .await
    .unwrap();
    // Chapter two reads "First paragraph." then "Second paragraph."; the
    // second starts 17 characters before the chapter's end.
    let second = structure.spine[1].visible_chars - 17;
    let word = |o: u16, s: f64| db::omnisync::WordTiming::new(o, Some(s));
    let segment = |start: i64, len: i64, at: f64, words| db::omnisync::SegmentRow {
        spine_index: 1,
        char_start: start,
        char_end: start + len,
        audio_file_id: audio,
        audio_start: at,
        audio_end: at + 1.5,
        confidence: 0.9,
        words,
    };
    let pair = db::omnisync::resolve_pair(
        &r.pool,
        book_id,
        epub,
        db::omnisync::AudioChoice::File(audio),
    )
    .await
    .unwrap();
    let (map, _) = db::omnisync::enqueue(&r.pool, book_id, &pair, None)
        .await
        .unwrap();
    db::omnisync::mark_running(&r.pool, map.id, "m1")
        .await
        .unwrap();
    db::omnisync::insert_segments(
        &r.pool,
        map.id,
        &[
            segment(0, 16, 40.0, vec![word(0, 0.0), word(6, 0.5)]),
            segment(second, 17, 60.0, vec![word(0, 0.0), word(7, 0.6)]),
        ],
    )
    .await
    .unwrap();
    db::omnisync::finish(
        &r.pool,
        map.id,
        db::omnisync::RunShares {
            text: 0.97,
            audio: 0.97,
        },
    )
    .await
    .unwrap();

    // The XPointer sits six characters into "Second paragraph.", on the space;
    // the walk lands a position on the next visible character, so "paragraph".
    let res = send(
        &r,
        "PUT",
        "/kosync/syncs/progress",
        Some(push_body(&document, SECOND_PARAGRAPH_XPOINTER, 0.9)),
    )
    .await;
    assert_eq!(res.status(), StatusCode::OK);

    let rest = rest_router(AppState::new(r.pool.clone()));
    let res = rest
        .oneshot(get_with_bearer(
            &format!("/api/books/{uuid}/cross-format-resume?target=audio"),
            &r.token,
        ))
        .await
        .unwrap();
    let resume: CrossFormatResume = body_json(res).await;
    let candidate = resume.candidate.expect("a mapped candidate");
    assert_eq!(candidate.word_matched, Some(true));
    assert_eq!(candidate.book_file_id, Some(audio));
    assert!(
        (candidate.audio_position_seconds.unwrap() - 60.6).abs() < 1e-6,
        "{candidate:?}"
    );
}
