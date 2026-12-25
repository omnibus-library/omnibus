//! Integration tests for the shared-note REST handlers: the HTTP contract and
//! the status each error maps to. Placement and the gate are covered by the db
//! suite; these drive one real EPUB end to end.

use axum::http::StatusCode;
use omnibus_shared::{Highlight, NoteAudience, ReadStatus, SharedNotes};
use serde_json::json;
use tower::ServiceExt;

use crate::backend::test_support::*;

/// A two-chapter EPUB, each chapter 1,000 visible characters with `MARKi` 600 in.
async fn seed_book(pool: &sqlx::SqlitePool) -> (String, std::path::PathBuf) {
    let chapters: Vec<(String, String)> = (0..2)
        .map(|i| {
            let text = format!("{}MARK{i}{}", "a".repeat(600), "b".repeat(395));
            (
                format!("c{i}.xhtml"),
                format!(
                    r#"<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>c</title></head><body><p>{text}</p></body></html>"#
                ),
            )
        })
        .collect();
    let spine: Vec<(&str, &str)> = chapters
        .iter()
        .map(|(h, x)| (h.as_str(), x.as_str()))
        .collect();
    let bytes = omnibus_db::test_support::build_test_epub(&spine);
    let (uuid, _, file_id, tmp) = seed_epub_with_bytes(pool, &bytes).await;
    for i in 0..2i64 {
        sqlx::query(
            "INSERT INTO epub_spine_stats (book_file_id, spine_index, href, visible_chars, chars_before)
             VALUES (?, ?, ?, 1000, ?)",
        )
        .bind(file_id)
        .bind(i)
        .bind(format!("c{i}.xhtml"))
        .bind(i * 1000)
        .execute(pool)
        .await
        .unwrap();
    }
    (uuid, tmp)
}

async fn send(
    app: &axum::Router,
    method: &str,
    uri: &str,
    token: &str,
    body: Option<serde_json::Value>,
) -> axum::response::Response {
    app.clone()
        .oneshot(request(method, uri, Some(token), body))
        .await
        .unwrap()
}

fn quoted(quote: &str, audience: &str) -> serde_json::Value {
    json!({"spine_index": 1, "quote": quote, "note": "So it begins", "audience": audience})
}

#[tokio::test]
async fn quoted_note_is_shared_and_unlocks_for_a_reader_who_finished() {
    let (app, _, pool) = fixture().await;
    let (_, author) = reader(&pool, "author").await;
    let (reader_id, other) = reader(&pool, "other").await;
    let (uuid, tmp) = seed_book(&pool).await;

    let uri = format!("/api/books/{uuid}/notes/quoted");
    let res = send(
        &app,
        "POST",
        &uri,
        &author,
        Some(quoted("MARK1", "everyone")),
    )
    .await;
    assert_eq!(res.status(), StatusCode::CREATED);
    let made: Highlight = body_json(res).await;
    assert!(made.by_assistant);
    assert_eq!(made.audience, NoteAudience::Everyone);

    let notes_uri = format!("/api/books/{uuid}/shared-notes");
    let res = send(&app, "GET", &notes_uri, &other, None).await;
    let locked: SharedNotes = body_json(res).await;
    assert!(locked.notes.is_empty());
    assert_eq!(locked.locked_count, 1);

    omnibus_db::test_support::mark_status(&pool, reader_id, &uuid, ReadStatus::Finished).await;
    let res = send(&app, "GET", &notes_uri, &other, None).await;
    let open: SharedNotes = body_json(res).await;
    assert_eq!(open.notes.len(), 1);
    assert!(open.notes[0].by_assistant);
    assert_eq!(open.notes[0].author.name, "author");
    let _ = std::fs::remove_dir_all(tmp);
}

#[tokio::test]
async fn a_position_save_just_past_a_shared_highlight_unlocks_it() {
    let (app, _, pool) = fixture().await;
    let (_, author) = reader(&pool, "author").await;
    let (_, other) = reader(&pool, "other").await;
    let (uuid, tmp) = seed_book(&pool).await;
    // MARK1 ends 1,605 characters into 2,000: 80.25% of the book.
    let uri = format!("/api/books/{uuid}/notes/quoted");
    let body = Some(quoted("MARK1", "everyone"));
    let res = send(&app, "POST", &uri, &author, body).await;
    assert_eq!(res.status(), StatusCode::CREATED);

    for (offset, unlocked) in [(604, 0), (605, 1)] {
        let position = json!({
            "book_uuid": uuid,
            "format": "epub",
            "epub_cfi": format!("epubcfi(/6/4!/4/2/1:{offset})"),
            "progress_percent": 80,
        });
        let res = send(&app, "POST", "/api/progress", &other, Some(position)).await;
        assert_eq!(res.status(), StatusCode::OK);
        let uri = format!("/api/books/{uuid}/shared-notes");
        let seen: SharedNotes = body_json(send(&app, "GET", &uri, &other, None).await).await;
        assert_eq!(seen.notes.len(), unlocked, "saved at character {offset}");
    }
    let _ = std::fs::remove_dir_all(tmp);
}

#[tokio::test]
async fn book_shared_notes_with_through_unlocks_to_the_screen_and_saves_nothing() {
    let (app, _, pool) = fixture().await;
    let (_, author) = reader(&pool, "author").await;
    let (_, other) = reader(&pool, "other").await;
    let (uuid, tmp) = seed_book(&pool).await;
    let uri = format!("/api/books/{uuid}/notes/quoted");
    let body = Some(quoted("MARK1", "everyone"));
    let res = send(&app, "POST", &uri, &author, body).await;
    assert_eq!(res.status(), StatusCode::CREATED);

    let notes = format!("/api/books/{uuid}/shared-notes");
    let through = |offset: i64| format!("{notes}?through=epubcfi(/6/4!/4/2/1:{offset})");
    for (uri, unlocked, locked) in [
        (through(604), 0, 1),
        (through(605), 1, 0),
        (format!("{}&file_id=999", through(605)), 0, 1),
        (notes.clone(), 0, 1),
    ] {
        let res = send(&app, "GET", &uri, &other, None).await;
        assert_eq!(res.status(), StatusCode::OK);
        let seen: SharedNotes = body_json(res).await;
        assert_eq!(
            (seen.notes.len(), seen.locked_count),
            (unlocked, locked),
            "{uri}"
        );
    }
    let rows: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM reading_progress")
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(rows, 0, "asking with a screen saves no position");
    let _ = std::fs::remove_dir_all(tmp);
}

#[tokio::test]
async fn quoted_note_answers_400_for_a_quote_not_in_the_chapter() {
    let (app, _, pool) = fixture().await;
    let (_, author) = reader(&pool, "author").await;
    let (uuid, tmp) = seed_book(&pool).await;
    let uri = format!("/api/books/{uuid}/notes/quoted");
    let res = send(
        &app,
        "POST",
        &uri,
        &author,
        Some(quoted("MARK0", "private")),
    )
    .await;
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
    let res = send(
        &app,
        "POST",
        "/api/books/nope/notes/quoted",
        &author,
        Some(quoted("MARK1", "private")),
    )
    .await;
    assert_eq!(res.status(), StatusCode::NOT_FOUND);
    let _ = std::fs::remove_dir_all(tmp);
}

#[tokio::test]
async fn highlight_audience_routes_share_one_and_many() {
    let (app, _, pool) = fixture().await;
    let (_, author) = reader(&pool, "author").await;
    let (uuid, tmp) = seed_book(&pool).await;
    let mut ids = Vec::new();
    for quote in ["MARK0", "MARK1"] {
        let spine = if quote == "MARK0" { 0 } else { 1 };
        let body =
            json!({"spine_index": spine, "quote": quote, "note": "n", "audience": "private"});
        let res = send(
            &app,
            "POST",
            &format!("/api/books/{uuid}/notes/quoted"),
            &author,
            Some(body),
        )
        .await;
        let h: Highlight = body_json(res).await;
        ids.push(h.id);
    }
    let uri = format!("/api/highlights/{}/audience", ids[0]);
    let res = send(
        &app,
        "PUT",
        &uri,
        &author,
        Some(json!({"audience": "everyone"})),
    )
    .await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    let body = json!({"highlight_ids": ids, "audience": "everyone"});
    let res = send(&app, "PUT", "/api/highlights/audience", &author, Some(body)).await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);

    let res = send(
        &app,
        "GET",
        &format!("/api/highlights/book/{uuid}"),
        &author,
        None,
    )
    .await;
    let listed: Vec<Highlight> = body_json(res).await;
    assert!(listed.iter().all(|h| h.audience == NoteAudience::Everyone));
    let _ = std::fs::remove_dir_all(tmp);
}

#[tokio::test]
async fn highlight_audience_answers_404_and_400() {
    let (app, _, pool) = fixture().await;
    let (_, author) = reader(&pool, "author").await;
    let res = send(
        &app,
        "PUT",
        "/api/highlights/999/audience",
        &author,
        Some(json!({"audience": "everyone"})),
    )
    .await;
    assert_eq!(res.status(), StatusCode::NOT_FOUND);
    let res = send(
        &app,
        "PUT",
        "/api/highlights/999/audience",
        &author,
        Some(json!({"audience": "club"})),
    )
    .await;
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
    let body = json!({"highlight_ids": [], "audience": "everyone"});
    let res = send(&app, "PUT", "/api/highlights/audience", &author, Some(body)).await;
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}

#[tokio::test]
async fn post_highlight_with_an_audience_returns_what_was_stored() {
    let (app, _, pool) = fixture().await;
    let (_, author) = reader(&pool, "author").await;
    let (uuid, tmp) = seed_book(&pool).await;
    let body = json!({
        "book_uuid": uuid,
        "epub_cfi_range": "epubcfi(/6/2!/4/2,/1:0,/1:5)",
        "color": "amber",
        "audience": {"audience": "everyone"},
    });
    let res = send(&app, "POST", "/api/highlights", &author, Some(body)).await;
    assert_eq!(res.status(), StatusCode::OK);
    let h: Highlight = body_json(res).await;
    assert_eq!(h.audience, NoteAudience::Everyone);

    // A club the author isn't in is refused quietly: the highlight stays theirs.
    let body = json!({
        "book_uuid": uuid,
        "epub_cfi_range": "epubcfi(/6/2!/4/2,/1:0,/1:5)",
        "color": "amber",
        "audience": {"audience": "club", "club_ids": [77]},
    });
    let res = send(&app, "POST", "/api/highlights", &author, Some(body)).await;
    let h: Highlight = body_json(res).await;
    assert_eq!(h.audience, NoteAudience::Private);
    let _ = std::fs::remove_dir_all(tmp);
}

#[tokio::test]
async fn club_notes_answer_403_to_an_outsider_and_200_to_a_member() {
    let (app, _, pool) = fixture().await;
    let (_, owner) = reader(&pool, "owner").await;
    let (_, outsider) = reader(&pool, "outsider").await;
    let res = send(
        &app,
        "POST",
        "/api/clubs",
        &owner,
        Some(json!({"name": "C", "visibility": "open"})),
    )
    .await;
    let club: omnibus_shared::Club = body_json(res).await;
    let uri = format!("/api/clubs/{}/notes", club.summary.id);
    let res = send(&app, "GET", &uri, &outsider, None).await;
    assert_eq!(res.status(), StatusCode::FORBIDDEN);
    let res = send(&app, "GET", &uri, &owner, None).await;
    assert_eq!(res.status(), StatusCode::OK);
    let notes: SharedNotes = body_json(res).await;
    assert_eq!(notes, SharedNotes::default());
}

#[tokio::test]
async fn book_shared_notes_answers_404_for_an_unknown_book() {
    let (app, _, pool) = fixture().await;
    let (_, user) = reader(&pool, "user").await;
    let res = send(&app, "GET", "/api/books/nope/shared-notes", &user, None).await;
    assert_eq!(res.status(), StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn post_highlight_replay_keeps_the_audience_set_after_the_first_create() {
    let (app, _, pool) = fixture().await;
    let (_, author) = reader(&pool, "author").await;
    let (uuid, tmp) = seed_book(&pool).await;
    let body = json!({
        "book_uuid": uuid,
        "epub_cfi_range": "epubcfi(/6/2!/4/2,/1:0,/1:5)",
        "color": "amber",
        "client_id": "outbox-1",
        "audience": {"audience": "everyone"},
    });
    let res = send(&app, "POST", "/api/highlights", &author, Some(body.clone())).await;
    let made: Highlight = body_json(res).await;
    let uri = format!("/api/highlights/{}/audience", made.id);
    let res = send(
        &app,
        "PUT",
        &uri,
        &author,
        Some(json!({"audience": "private"})),
    )
    .await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);

    let res = send(&app, "POST", "/api/highlights", &author, Some(body)).await;
    assert_eq!(res.status(), StatusCode::OK);
    let replayed: Highlight = body_json(res).await;
    assert_eq!(replayed.id, made.id);
    assert_eq!(replayed.audience, NoteAudience::Private);
    let _ = std::fs::remove_dir_all(tmp);
}

#[tokio::test]
async fn quoted_note_over_the_highlight_note_limit_answers_400_so_every_note_stays_editable() {
    let (app, _, pool) = fixture().await;
    let (_, author) = reader(&pool, "author").await;
    let (uuid, tmp) = seed_book(&pool).await;
    let long = "n".repeat(omnibus_shared::UpdateHighlightNote::NOTE_MAX_LEN + 1);
    let body = json!({"spine_index": 1, "quote": "MARK1", "note": long, "audience": "private"});
    let res = send(
        &app,
        "POST",
        &format!("/api/books/{uuid}/notes/quoted"),
        &author,
        Some(body),
    )
    .await;
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
    let _ = std::fs::remove_dir_all(tmp);
}

/// An open club of `owner`'s named `name`, reading `uuid` (when given).
async fn club(app: &axum::Router, owner: &str, name: &str, uuid: Option<&str>) -> i64 {
    let res = send(
        app,
        "POST",
        "/api/clubs",
        owner,
        Some(json!({"name": name, "visibility": "open"})),
    )
    .await;
    let club: omnibus_shared::Club = body_json(res).await;
    let id = club.summary.id;
    if let Some(uuid) = uuid {
        let uri = format!("/api/clubs/{id}/books");
        let res = send(app, "POST", &uri, owner, Some(json!({"book_uuid": uuid}))).await;
        assert_eq!(res.status(), StatusCode::NO_CONTENT);
    }
    id
}

/// A private note of the author's on `MARKi`; returns its id.
async fn private_note(app: &axum::Router, author: &str, uuid: &str, spine: i64) -> i64 {
    let body = json!({"spine_index": spine, "quote": format!("MARK{spine}"), "note": "n", "audience": "private"});
    let res = send(
        app,
        "POST",
        &format!("/api/books/{uuid}/notes/quoted"),
        author,
        Some(body),
    )
    .await;
    let h: Highlight = body_json(res).await;
    h.id
}

#[tokio::test]
async fn highlight_audience_shares_with_two_clubs_and_a_clubmate_sees_only_their_club() {
    let (app, _, pool) = fixture().await;
    let (_, author) = reader(&pool, "author").await;
    let (mate_id, mate) = reader(&pool, "mate").await;
    let (uuid, tmp) = seed_book(&pool).await;
    let beta = club(&app, &author, "Beta", Some(&uuid)).await;
    let alpha = club(&app, &author, "Alpha", Some(&uuid)).await;
    let res = send(
        &app,
        "POST",
        &format!("/api/clubs/{alpha}/join"),
        &mate,
        None,
    )
    .await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    let id = private_note(&app, &author, &uuid, 0).await;

    let uri = format!("/api/highlights/{id}/audience");
    let body = json!({"audience": "club", "club_ids": [beta, alpha, beta]});
    let res = send(&app, "PUT", &uri, &author, Some(body)).await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);

    let res = send(
        &app,
        "GET",
        &format!("/api/highlights/book/{uuid}"),
        &author,
        None,
    )
    .await;
    let listed: Vec<Highlight> = body_json(res).await;
    let names: Vec<&str> = listed[0].clubs.iter().map(|c| c.name.as_str()).collect();
    assert_eq!(names, ["Alpha", "Beta"]);

    omnibus_db::test_support::mark_status(&pool, mate_id, &uuid, ReadStatus::Finished).await;
    let res = send(
        &app,
        "GET",
        &format!("/api/books/{uuid}/shared-notes"),
        &mate,
        None,
    )
    .await;
    let seen: SharedNotes = body_json(res).await;
    assert_eq!(seen.notes.len(), 1);
    let ids: Vec<i64> = seen.notes[0].clubs.iter().map(|c| c.id).collect();
    assert_eq!(ids, [alpha]);
    let res = send(
        &app,
        "GET",
        &format!("/api/clubs/{alpha}/notes"),
        &mate,
        None,
    )
    .await;
    let in_club: SharedNotes = body_json(res).await;
    assert_eq!(in_club.notes.len(), 1);
    let _ = std::fs::remove_dir_all(tmp);
}

#[tokio::test]
async fn highlight_audience_refuses_every_highlight_when_one_club_never_had_the_book() {
    let (app, _, pool) = fixture().await;
    let (_, author) = reader(&pool, "author").await;
    let (uuid, tmp) = seed_book(&pool).await;
    let reading = club(&app, &author, "Reading", Some(&uuid)).await;
    let stray = club(&app, &author, "Stray", None).await;
    let first = private_note(&app, &author, &uuid, 0).await;
    let second = private_note(&app, &author, &uuid, 1).await;

    let body = json!({"audience": "club", "club_ids": [reading, stray]});
    let res = send(
        &app,
        "PUT",
        &format!("/api/highlights/{first}/audience"),
        &author,
        Some(body),
    )
    .await;
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
    let body =
        json!({"highlight_ids": [first, second], "audience": "club", "club_ids": [reading, stray]});
    let res = send(&app, "PUT", "/api/highlights/audience", &author, Some(body)).await;
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);

    let body = json!({"highlight_ids": [first, second], "audience": "club", "club_ids": [reading]});
    let res = send(&app, "PUT", "/api/highlights/audience", &author, Some(body)).await;
    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    let res = send(
        &app,
        "GET",
        &format!("/api/highlights/book/{uuid}"),
        &author,
        None,
    )
    .await;
    let listed: Vec<Highlight> = body_json(res).await;
    assert!(listed
        .iter()
        .all(|h| h.audience == NoteAudience::Club && h.clubs.len() == 1));
    let _ = std::fs::remove_dir_all(tmp);
}
