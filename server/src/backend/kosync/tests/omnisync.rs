//! A book with a word-level map, both ways through kosync: a KOReader push is what the web's
//! audio resume maps by word, and on a follow link a newer listening position is what the
//! next pull answers, at the matched word.

use omnibus_shared::cross_format::CrossFormatResume;

use crate::backend::koreader::test_support::{
    follow_link, map_two_chapter_book, position_at, Position, SECOND_PARAGRAPH_WORD_SECONDS,
    SECOND_PARAGRAPH_WORD_XPOINTER,
};

use super::*;

#[tokio::test]
async fn kosync_push_then_audio_resume_lands_on_the_matched_word() {
    let r = reader().await;
    let (uuid, document, file) = seeded_book(&r).await;
    let audio = map_two_chapter_book(&r.pool, &uuid, &file).await;
    follow_link(&r.pool, r.user_id, &uuid).await;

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
        (candidate.audio_position_seconds.unwrap() - SECOND_PARAGRAPH_WORD_SECONDS).abs() < 1e-6,
        "{candidate:?}"
    );
}

/// A mapped book read to the first paragraph of chapter two at 1000, then listened on to
/// the matched word of the second at 2000; returns its document.
async fn read_then_listened(r: &Reader) -> (String, String) {
    let (uuid, document, file) = seeded_book(r).await;
    let audio = map_two_chapter_book(&r.pool, &uuid, &file).await;
    let reading = Position::Reading(FIRST_PARAGRAPH_CFI, 50);
    position_at(&r.pool, r.user_id, &uuid, reading, 1_000).await;
    let listening = Position::Listening(audio, SECOND_PARAGRAPH_WORD_SECONDS);
    position_at(&r.pool, r.user_id, &uuid, listening, 2_000).await;
    (uuid, document)
}

#[tokio::test]
async fn kosync_pull_returns_xpointer_of_matched_word() {
    let r = reader().await;
    let (uuid, document) = read_then_listened(&r).await;
    follow_link(&r.pool, r.user_id, &uuid).await;

    let res = send(
        &r,
        "GET",
        &format!("/kosync/syncs/progress/{document}"),
        None,
    )
    .await;

    assert_eq!(res.status(), StatusCode::OK);
    let body = body_json::<Value>(res).await;
    assert_eq!(body["progress"], SECOND_PARAGRAPH_WORD_XPOINTER, "{body}");
    assert_eq!(
        body["timestamp"], 2_000,
        "dated by the listening, so KOReader takes it"
    );
    let percentage = body["percentage"].as_f64().unwrap();
    assert!(percentage > 0.5 && percentage < 1.0, "{body}");
    let epub = web_epub(&r, &uuid).await.unwrap();
    assert_eq!(
        (epub.epub_cfi.as_deref(), epub.client_updated_at),
        (Some(FIRST_PARAGRAPH_CFI), 1_000),
        "the pull serves the followed spot without writing it"
    );
}

#[tokio::test]
async fn kosync_pull_keeps_the_reading_position_on_an_unlinked_book() {
    let r = reader().await;
    let (_uuid, document) = read_then_listened(&r).await;

    let res = send(
        &r,
        "GET",
        &format!("/kosync/syncs/progress/{document}"),
        None,
    )
    .await;

    let body = body_json::<Value>(res).await;
    assert_eq!(body["progress"], FIRST_PARAGRAPH_XPOINTER, "{body}");
    assert_eq!(body["timestamp"], 1_000);
}
