//! Follow mode through the Omnibus plugin: on a follow link, a newer listening position is
//! the position the plugin reads, at the matched word and dated by the listening.

use crate::backend::koreader::test_support::{
    follow_link, map_two_chapter_book, position_at, Position, SECOND_PARAGRAPH_WORD_SECONDS,
    SECOND_PARAGRAPH_WORD_XPOINTER,
};

use super::*;

const FIRST_PARAGRAPH_CFI: &str = "epubcfi(/6/4!/4/2/1:3)";

/// The reader's book after reading the first paragraph of chapter two at `read`, then
/// listening on to the matched word of the second at `listened`; returns what `fixture`
/// does plus the uuid.
async fn read_then_listened(
    read: i64,
    listened: i64,
) -> (axum::Router, SqlitePool, String, i64, String) {
    let (app, pool, token, uid) = fixture().await;
    let (uuid, file) = seeded_two_chapter_epub(&pool).await;
    let audio = map_two_chapter_book(&pool, &uuid, &file).await;
    position_at(
        &pool,
        uid,
        &uuid,
        Position::Reading(FIRST_PARAGRAPH_CFI, 50),
        read,
    )
    .await;
    let listening = Position::Listening(audio, SECOND_PARAGRAPH_WORD_SECONDS);
    position_at(&pool, uid, &uuid, listening, listened).await;
    (app, pool, token, uid, uuid)
}

#[tokio::test]
async fn get_state_follows_a_newer_listening_position_to_the_matched_word() {
    let (app, pool, token, uid, uuid) = read_then_listened(1_000, 2_000).await;
    follow_link(&pool, uid, &uuid).await;

    let res = get(&app, &token, &uuid).await;

    assert_eq!(res.status(), StatusCode::OK);
    let body = body_json::<Value>(res).await;
    assert_eq!(
        body["position"]["xpointer"], SECOND_PARAGRAPH_WORD_XPOINTER,
        "{body}"
    );
    assert_eq!(body["position"]["event_at"], 2_000);
    let (epub, _) = web_view(&pool, uid, &uuid).await;
    let epub = epub.unwrap();
    assert_eq!(
        (epub.epub_cfi.as_deref(), epub.client_updated_at),
        (Some(FIRST_PARAGRAPH_CFI), 1_000),
        "the read serves the followed spot without writing it"
    );
}

#[tokio::test]
async fn get_state_keeps_the_reading_position_on_an_unlinked_book() {
    let (app, _pool, token, _uid, uuid) = read_then_listened(1_000, 2_000).await;

    let res = get(&app, &token, &uuid).await;

    let body = body_json::<Value>(res).await;
    assert_eq!(
        body["position"],
        json!({
            "percent": 50,
            "event_at": 1_000,
            "xpointer": "/body/DocFragment[2]/body/p[1]/text().3",
        })
    );
}
