//! Tests for the Omnisync REST endpoints: the status in each state, admin
//! gating, the generate request's pair checks, the dialog's choices, the
//! admin switch, and the error statuses.

use std::time::{Duration, Instant};

use axum::http::StatusCode;
use omnibus_db::omnisync::{self as store, AudioChoice};
use omnibus_db::worker::OmnisyncConfig;
use omnibus_shared::omnisync::{
    OmnisyncAudioSource, OmnisyncModelStatus, OmnisyncPairChoices, OmnisyncRequestState,
    OmnisyncSettings, OmnisyncState, OmnisyncStatus,
};
use serde_json::json;
use tower::ServiceExt;

use crate::backend::test_support::*;
use crate::backend::AppState;

/// Give a book audio files of `durations`; returns their ids.
async fn add_audio(pool: &sqlx::SqlitePool, book_id: i64, durations: &[f64]) -> Vec<i64> {
    let first: i64 = sqlx::query_scalar(
        "SELECT COALESCE(MAX(ordinal) + 1, 0) FROM book_files WHERE book_id = ? AND format = 'M4B'",
    )
    .bind(book_id)
    .fetch_one(pool)
    .await
    .unwrap();
    let mut ids = Vec::new();
    for (i, d) in durations.iter().enumerate() {
        let i = first as usize + i;
        let id: i64 = sqlx::query_scalar(
            "INSERT INTO book_files (book_id, format, filename, size_bytes, mtime_epoch, scan_key, ordinal)
             VALUES (?, 'M4B', ?, 100, 1000, ?, ?) RETURNING id",
        )
        .bind(book_id)
        .bind(format!("part{i}"))
        .bind(format!("b{book_id}/part{i}.m4b"))
        .bind(i as i64)
        .fetch_one(pool)
        .await
        .unwrap();
        sqlx::query(
            "INSERT INTO book_file_parts (book_file_id, ordinal, filename, size_bytes, mtime_epoch, duration_seconds)
             VALUES (?, 0, 'p.m4b', 100, 1000, ?)",
        )
        .bind(id)
        .bind(d)
        .execute(pool)
        .await
        .unwrap();
        ids.push(id);
    }
    ids
}

async fn epub_of(pool: &sqlx::SqlitePool, book_id: i64) -> i64 {
    sqlx::query_scalar("SELECT id FROM book_files WHERE book_id = ? AND format = 'EPUB'")
        .bind(book_id)
        .fetch_one(pool)
        .await
        .unwrap()
}

/// A dual-format book: `(book_id, uuid, epub id, audio ids)`.
async fn dual(
    pool: &sqlx::SqlitePool,
    title: &str,
    durations: &[f64],
) -> (i64, String, i64, Vec<i64>) {
    // One library per book: seeding replaces a library's whole book set.
    let (id, uuid) = seed_book_with_uuid(pool, &format!("/lib/{title}"), title).await;
    let audio = add_audio(pool, id, durations).await;
    (id, uuid, epub_of(pool, id).await, audio)
}

/// Turn Omnisync on with a model installed, and point the worker's aligner
/// at a stub that never finishes, so a request stays queued or running.
async fn enable(state: &AppState, pool: &sqlx::SqlitePool, dir: &std::path::Path) {
    store::set_omnisync_enabled(pool, true).await.unwrap();
    store::set_model_state(
        pool,
        &store::ModelState {
            id: Some("m1".into()),
            status: OmnisyncModelStatus::Installed,
            progress: None,
            error: None,
        },
    )
    .await
    .unwrap();
    let bin = dir.join("stub");
    std::fs::write(&bin, "#!/bin/sh\nexec sleep 30\n").unwrap();
    {
        use std::os::unix::fs::PermissionsExt;
        std::fs::set_permissions(&bin, std::fs::Permissions::from_mode(0o755)).unwrap();
    }
    state.worker().set_omnisync_config(OmnisyncConfig {
        bin,
        models_dir: dir.join("models"),
        work_dir: dir.join("work"),
        threads: 1,
        min_timeout: Duration::from_secs(60),
    });
}

/// A ready map over `audio`, made directly through the store.
async fn ready_map(pool: &sqlx::SqlitePool, book_id: i64, epub: i64, audio: AudioChoice) -> i64 {
    let pair = store::resolve_pair(pool, book_id, epub, audio)
        .await
        .unwrap();
    let (row, _) = store::enqueue(pool, book_id, &pair, None).await.unwrap();
    store::mark_running(pool, row.id, "m1").await.unwrap();
    store::finish(
        pool,
        row.id,
        store::RunShares {
            text: 0.96,
            audio: 0.96,
        },
    )
    .await
    .unwrap();
    row.id
}

fn generate(
    uuid: &str,
    token: &str,
    body: serde_json::Value,
) -> axum::http::Request<axum::body::Body> {
    request(
        "POST",
        &format!("/api/books/{uuid}/omnisync"),
        Some(token),
        Some(body),
    )
}

#[tokio::test]
async fn get_status_reports_each_state_with_the_mapped_pair() {
    let (app, _state, pool) = fixture().await;
    let token = reader_token(&pool).await;
    let (book_id, uuid, epub, audio) = dual(&pool, "Dual", &[60.0, 30.0]).await;
    let status = |app: axum::Router| {
        let uri = format!("/api/books/{uuid}/omnisync");
        let token = token.clone();
        async move {
            let res = app.oneshot(get_with_bearer(&uri, &token)).await.unwrap();
            assert_eq!(res.status(), StatusCode::OK);
            body_json::<OmnisyncStatus>(res).await
        }
    };

    assert_eq!(status(app.clone()).await.state, OmnisyncState::None);

    let pair = store::resolve_pair(&pool, book_id, epub, AudioChoice::All)
        .await
        .unwrap();
    let (row, _) = store::enqueue(&pool, book_id, &pair, None).await.unwrap();
    let s = status(app.clone()).await;
    assert_eq!(s.state, OmnisyncState::Queued);
    assert_eq!(s.request.as_ref().unwrap().queue_position, Some(0));

    store::mark_running(&pool, row.id, "m1").await.unwrap();
    store::set_progress(&pool, row.id, 0.38).await.unwrap();
    let s = status(app.clone()).await;
    assert_eq!(s.state, OmnisyncState::Running);
    assert_eq!(s.request.unwrap().progress, Some(0.38));

    store::finish(
        &pool,
        row.id,
        store::RunShares {
            text: 0.96,
            audio: 0.96,
        },
    )
    .await
    .unwrap();
    let s = status(app.clone()).await;
    assert_eq!(s.state, OmnisyncState::Ready);
    let map = s.map.unwrap();
    assert!(!map.abridged);
    let pair = map.pair;
    assert_eq!(pair.audio, OmnisyncAudioSource::All(true));
    assert_eq!(pair.audio_file_count, 2);
    assert!(pair.ebook_label.ends_with(".epub"));

    let one = store::resolve_pair(&pool, book_id, epub, AudioChoice::File(audio[1]))
        .await
        .unwrap();
    let (again, _) = store::enqueue(&pool, book_id, &one, None).await.unwrap();
    store::mark_running(&pool, again.id, "m1").await.unwrap();
    store::fail(
        &pool,
        again.id,
        "only 41% of the text lined up",
        Some(store::RunShares {
            text: 0.41,
            audio: 0.9,
        }),
    )
    .await
    .unwrap();
    let s = status(app.clone()).await;
    // The old map stays in use; the failure rides along.
    assert_eq!(s.state, OmnisyncState::Ready);
    let failed = s.request.unwrap();
    assert_eq!(failed.state, OmnisyncRequestState::Failed);
    assert_eq!(failed.coverage, Some(0.41));
    assert_eq!(failed.audio_coverage, Some(0.9));
    assert_eq!(failed.pair.audio, OmnisyncAudioSource::File(audio[1]));

    add_audio(&pool, book_id, &[5.0, 5.0, 5.0]).await;
    let s = status(app.clone()).await;
    assert!(s.map.unwrap().stale);
    assert_eq!(s.state, OmnisyncState::Failed);
}

#[tokio::test]
async fn get_status_reports_an_abridged_map_with_both_shares() {
    let (app, _state, pool) = fixture().await;
    let token = reader_token(&pool).await;
    let (book_id, uuid, epub, _) = dual(&pool, "Abridged", &[60.0, 30.0]).await;
    let pair = store::resolve_pair(&pool, book_id, epub, AudioChoice::All)
        .await
        .unwrap();
    let (row, _) = store::enqueue(&pool, book_id, &pair, None).await.unwrap();
    store::mark_running(&pool, row.id, "m1").await.unwrap();
    let shares = store::RunShares {
        text: 0.64,
        audio: 0.98,
    };
    store::finish(&pool, row.id, shares).await.unwrap();

    let res = app
        .oneshot(get_with_bearer(
            &format!("/api/books/{uuid}/omnisync"),
            &token,
        ))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::OK);
    let s = body_json::<OmnisyncStatus>(res).await;
    assert_eq!(s.state, OmnisyncState::Ready);
    let map = s.map.unwrap();
    assert!(map.abridged);
    assert_eq!((map.coverage, map.audio_coverage), (0.64, Some(0.98)));
}

#[tokio::test]
async fn get_status_says_a_french_book_is_unsupported() {
    let (app, _state, pool) = fixture().await;
    let token = reader_token(&pool).await;
    let (book_id, uuid, _, _) = dual(&pool, "Livre", &[60.0]).await;
    set_language(&pool, book_id, "fr").await;

    let res = app
        .oneshot(get_with_bearer(
            &format!("/api/books/{uuid}/omnisync"),
            &token,
        ))
        .await
        .unwrap();
    let s: OmnisyncStatus = body_json(res).await;
    assert_eq!(s.state, OmnisyncState::UnsupportedLanguage);
    assert!(!s.can_generate);
}

async fn set_language(pool: &sqlx::SqlitePool, book_id: i64, code: &str) {
    sqlx::query("INSERT OR IGNORE INTO languages (code) VALUES (?)")
        .bind(code)
        .execute(pool)
        .await
        .unwrap();
    sqlx::query(
        "INSERT INTO books_languages_link (book, language) SELECT ?, id FROM languages WHERE code = ?",
    )
    .bind(book_id)
    .bind(code)
    .execute(pool)
    .await
    .unwrap();
}

/// Set the language Edit metadata stores for the book.
async fn override_language(pool: &sqlx::SqlitePool, uuid: &str, value: &str) {
    sqlx::query(
        "INSERT INTO metadata_overrides (book_uuid, overrides) VALUES (?, json_object('language', ?))",
    )
    .bind(uuid)
    .bind(value)
    .execute(pool)
    .await
    .unwrap();
}

#[tokio::test]
async fn generate_follows_the_language_set_in_edit_metadata() {
    let (app, state, pool) = fixture().await;
    let dir = tempfile::tempdir().unwrap();
    enable(&state, &pool, dir.path()).await;
    let token = admin_token(&pool).await;
    let (english, english_uuid, english_epub, english_audio) = dual(&pool, "Book", &[60.0]).await;
    set_language(&pool, english, "en").await;
    override_language(&pool, &english_uuid, "fr").await;
    let (french, french_uuid, french_epub, french_audio) = dual(&pool, "Livre", &[60.0]).await;
    set_language(&pool, french, "fr").await;
    override_language(&pool, &french_uuid, "en").await;

    let res = app
        .clone()
        .oneshot(get_with_bearer(
            &format!("/api/books/{english_uuid}/omnisync"),
            &token,
        ))
        .await
        .unwrap();
    let s: OmnisyncStatus = body_json(res).await;
    assert_eq!(s.state, OmnisyncState::UnsupportedLanguage);
    assert!(!s.can_generate);
    let res = app
        .clone()
        .oneshot(generate(
            &english_uuid,
            &token,
            json!({"ebook_file_id": english_epub, "audio": {"file": english_audio[0]}}),
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::UNPROCESSABLE_ENTITY);

    let res = app
        .oneshot(generate(
            &french_uuid,
            &token,
            json!({"ebook_file_id": french_epub, "audio": {"file": french_audio[0]}}),
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::ACCEPTED);
}

#[tokio::test]
async fn generate_and_remove_are_forbidden_to_a_reader_and_queue_nothing() {
    let (app, state, pool) = fixture().await;
    let dir = tempfile::tempdir().unwrap();
    enable(&state, &pool, dir.path()).await;
    let token = reader_token(&pool).await;
    let (_, uuid, epub, _) = dual(&pool, "Dual", &[60.0]).await;

    let res = app
        .clone()
        .oneshot(generate(
            &uuid,
            &token,
            json!({"ebook_file_id": epub, "audio": {"all": true}}),
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::FORBIDDEN);
    let res = app
        .oneshot(request(
            "DELETE",
            &format!("/api/books/{uuid}/omnisync"),
            Some(&token),
            None,
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::FORBIDDEN);
    let rows: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM omnisync_maps")
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(rows, 0);
}

#[tokio::test]
async fn generate_accepts_both_audio_sources() {
    let (app, state, pool) = fixture().await;
    let dir = tempfile::tempdir().unwrap();
    enable(&state, &pool, dir.path()).await;
    let token = admin_token(&pool).await;
    let (_, all_uuid, all_epub, _) = dual(&pool, "All", &[60.0, 30.0]).await;
    let (_, one_uuid, one_epub, one_audio) = dual(&pool, "One", &[60.0, 30.0]).await;

    for (uuid, body, source) in [
        (
            &all_uuid,
            json!({"ebook_file_id": all_epub, "audio": {"all": true}}),
            OmnisyncAudioSource::All(true),
        ),
        (
            &one_uuid,
            json!({"ebook_file_id": one_epub, "audio": {"file": one_audio[1]}}),
            OmnisyncAudioSource::File(one_audio[1]),
        ),
    ] {
        let res = app
            .clone()
            .oneshot(generate(uuid, &token, body))
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::ACCEPTED);
        let s: OmnisyncStatus = body_json(res).await;
        let req = s.request.unwrap();
        assert!(matches!(
            req.state,
            OmnisyncRequestState::Queued | OmnisyncRequestState::Running
        ));
        assert_eq!(req.pair.audio, source);
    }
}

#[tokio::test]
async fn generate_answers_409_while_disabled() {
    let (app, _state, pool) = fixture().await;
    let token = admin_token(&pool).await;
    let (_, uuid, epub, _) = dual(&pool, "Dual", &[60.0]).await;

    let res = app
        .oneshot(generate(
            &uuid,
            &token,
            json!({"ebook_file_id": epub, "audio": {"all": true}}),
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::CONFLICT);
}

#[tokio::test]
async fn generate_answers_422_for_pairs_the_book_cannot_have() {
    let (app, state, pool) = fixture().await;
    let dir = tempfile::tempdir().unwrap();
    enable(&state, &pool, dir.path()).await;
    let token = admin_token(&pool).await;
    let (french, french_uuid, french_epub, french_audio) = dual(&pool, "Livre", &[60.0]).await;
    set_language(&pool, french, "fre").await;
    let (ebook_only, ebook_only_uuid) =
        seed_book_with_uuid(&pool, "/lib/ebook-only", "Ebook Only").await;
    let ebook_only_epub = epub_of(&pool, ebook_only).await;
    let (_, uuid, epub, _) = dual(&pool, "Dual", &[60.0]).await;

    for (uuid, body) in [
        // One audio file: *all files* isn't a choice of its own.
        (
            &uuid,
            json!({"ebook_file_id": epub, "audio": {"all": true}}),
        ),
        (
            &french_uuid,
            json!({"ebook_file_id": french_epub, "audio": {"file": french_audio[0]}}),
        ),
        (
            &ebook_only_uuid,
            json!({"ebook_file_id": ebook_only_epub, "audio": {"all": true}}),
        ),
        (
            &uuid,
            json!({"ebook_file_id": epub, "audio": {"file": french_audio[0]}}),
        ),
    ] {
        let res = app
            .clone()
            .oneshot(generate(uuid, &token, body))
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::UNPROCESSABLE_ENTITY, "{uuid}");
    }
    let rows: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM omnisync_maps")
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(rows, 0);
}

#[tokio::test]
async fn omnisync_routes_404_for_an_unknown_book() {
    let (app, state, pool) = fixture().await;
    let dir = tempfile::tempdir().unwrap();
    enable(&state, &pool, dir.path()).await;
    let token = admin_token(&pool).await;

    for req in [
        get_with_bearer("/api/books/nope/omnisync", &token),
        get_with_bearer("/api/books/nope/omnisync/choices", &token),
        generate(
            "nope",
            &token,
            json!({"ebook_file_id": 1, "audio": {"all": true}}),
        ),
        request("DELETE", "/api/books/nope/omnisync", Some(&token), None),
    ] {
        let res = app.clone().oneshot(req).await.unwrap();
        assert_eq!(res.status(), StatusCode::NOT_FOUND);
    }
}

#[tokio::test]
async fn omnisync_status_requires_auth() {
    let (app, _state, _pool) = fixture().await;
    let res = app
        .oneshot(get_anon("/api/books/x/omnisync"))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn omnisync_status_answers_500_when_the_pool_is_closed() {
    let (app, _state, pool) = fixture().await;
    let token = reader_token(&pool).await;
    let (_, uuid, _, _) = dual(&pool, "Dual", &[60.0]).await;
    pool.close().await;

    let res = app
        .oneshot(get_with_bearer(
            &format!("/api/books/{uuid}/omnisync"),
            &token,
        ))
        .await
        .unwrap();
    assert!(res.status().is_server_error(), "{}", res.status());
}

#[tokio::test]
async fn delete_removes_the_map_and_cancels_the_request() {
    let (app, state, pool) = fixture().await;
    let dir = tempfile::tempdir().unwrap();
    enable(&state, &pool, dir.path()).await;
    let token = admin_token(&pool).await;
    let (book_id, uuid, epub, audio) = dual(&pool, "Dual", &[60.0]).await;
    ready_map(&pool, book_id, epub, AudioChoice::File(audio[0])).await;
    let res = app
        .clone()
        .oneshot(generate(
            &uuid,
            &token,
            json!({"ebook_file_id": epub, "audio": {"file": audio[0]}}),
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::ACCEPTED);

    let res = app
        .oneshot(request(
            "DELETE",
            &format!("/api/books/{uuid}/omnisync"),
            Some(&token),
            None,
        ))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    assert!(store::maps_for_book(&pool, book_id)
        .await
        .unwrap()
        .is_empty());
}

#[tokio::test]
async fn cancel_stops_the_request_and_keeps_the_map() {
    let (app, state, pool) = fixture().await;
    let dir = tempfile::tempdir().unwrap();
    enable(&state, &pool, dir.path()).await;
    let admin = admin_token(&pool).await;
    let reader = reader_token(&pool).await;
    let (book_id, uuid, epub, audio) = dual(&pool, "Dual", &[60.0]).await;
    let ready = ready_map(&pool, book_id, epub, AudioChoice::File(audio[0])).await;
    let pair = store::resolve_pair(&pool, book_id, epub, AudioChoice::File(audio[0]))
        .await
        .unwrap();
    store::enqueue(&pool, book_id, &pair, None).await.unwrap();
    let cancel = |token: &str| {
        request(
            "DELETE",
            &format!("/api/books/{uuid}/omnisync/request"),
            Some(token),
            None,
        )
    };

    let forbidden = app.clone().oneshot(cancel(&reader)).await.unwrap();
    let res = app.clone().oneshot(cancel(&admin)).await.unwrap();
    let unknown = app
        .oneshot(request(
            "DELETE",
            "/api/books/no-such-book/omnisync/request",
            Some(&admin),
            None,
        ))
        .await
        .unwrap();

    assert_eq!(forbidden.status(), StatusCode::FORBIDDEN);
    assert_eq!(res.status(), StatusCode::NO_CONTENT);
    assert_eq!(unknown.status(), StatusCode::NOT_FOUND);
    let left: Vec<i64> = store::maps_for_book(&pool, book_id)
        .await
        .unwrap()
        .iter()
        .map(|m| m.id)
        .collect();
    assert_eq!(left, vec![ready]);
}

#[tokio::test]
async fn choices_list_all_files_only_for_several_audio_files() {
    let (app, _state, pool) = fixture().await;
    let token = admin_token(&pool).await;
    let (_, three, _, _) = dual(&pool, "Three", &[3600.0, 1800.0, 1800.0]).await;
    let (_, one, _, _) = dual(&pool, "One", &[600.0]).await;

    let res = app
        .clone()
        .oneshot(get_with_bearer(
            &format!("/api/books/{three}/omnisync/choices"),
            &token,
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let c: OmnisyncPairChoices = body_json(res).await;
    assert_eq!(c.audio.len(), 4);
    assert_eq!(c.audio[0].source, OmnisyncAudioSource::All(true));
    assert_eq!(c.audio[0].duration_seconds, 7200.0);
    assert_eq!(c.ebooks.len(), 1);

    let res = app
        .oneshot(get_with_bearer(
            &format!("/api/books/{one}/omnisync/choices"),
            &token,
        ))
        .await
        .unwrap();
    let c: OmnisyncPairChoices = body_json(res).await;
    assert_eq!(c.audio.len(), 1);
}

#[tokio::test]
async fn choices_are_forbidden_to_a_reader() {
    let (app, _state, pool) = fixture().await;
    let token = reader_token(&pool).await;
    let (_, uuid, _, _) = dual(&pool, "Dual", &[60.0]).await;
    let res = app
        .oneshot(get_with_bearer(
            &format!("/api/books/{uuid}/omnisync/choices"),
            &token,
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::FORBIDDEN);
}

#[tokio::test]
async fn admin_settings_are_forbidden_to_a_reader() {
    let (app, _state, pool) = fixture().await;
    let token = reader_token(&pool).await;
    let res = app
        .clone()
        .oneshot(get_with_bearer("/api/admin/omnisync", &token))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::FORBIDDEN);
    let res = app
        .oneshot(request(
            "PUT",
            "/api/admin/omnisync",
            Some(&token),
            Some(json!({"enabled": true})),
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::FORBIDDEN);
    assert!(!store::omnisync_enabled(&pool).await.unwrap());
}

#[tokio::test]
async fn put_enabled_starts_model_install() {
    use sha2::{Digest, Sha256};
    use wiremock::matchers::{method, path};
    use wiremock::{Mock, MockServer, ResponseTemplate};

    let (app, state, pool) = fixture().await;
    let token = admin_token(&pool).await;
    let dir = tempfile::tempdir().unwrap();
    let server = MockServer::start().await;
    Mock::given(method("GET"))
        .and(path("/model.onnx"))
        .respond_with(ResponseTemplate::new(200).set_body_bytes(b"weights".to_vec()))
        .mount(&server)
        .await;
    let sha: String = Sha256::digest(b"weights")
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect();
    let mut config = OmnisyncConfig::from_env();
    config.models_dir = dir.path().join("models");
    state.worker().set_omnisync_config(config);
    state.worker().set_omnisync_bundle(Some(store::ModelBundle {
        id: "test-v1".into(),
        base_url: server.uri(),
        files: vec![("model.onnx".into(), sha)],
    }));

    let res = app
        .clone()
        .oneshot(request(
            "PUT",
            "/api/admin/omnisync",
            Some(&token),
            Some(json!({"enabled": true})),
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let s: OmnisyncSettings = body_json(res).await;
    assert!(s.enabled);
    assert!(!s.model.attribution.is_empty());

    let deadline = Instant::now() + Duration::from_secs(10);
    loop {
        let res = app
            .clone()
            .oneshot(get_with_bearer("/api/admin/omnisync", &token))
            .await
            .unwrap();
        let s: OmnisyncSettings = body_json(res).await;
        if s.model.status == OmnisyncModelStatus::Installed {
            assert_eq!(s.model.id, "test-v1");
            break;
        }
        assert!(
            Instant::now() < deadline,
            "the model never installed: {s:?}"
        );
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    assert!(dir.path().join("models/test-v1/model.onnx").exists());
}

/// Poll the admin settings until the model reaches `want`.
async fn wait_for_model(
    app: &axum::Router,
    token: &str,
    want: OmnisyncModelStatus,
) -> OmnisyncSettings {
    let deadline = Instant::now() + Duration::from_secs(10);
    loop {
        let res = app
            .clone()
            .oneshot(get_with_bearer("/api/admin/omnisync", token))
            .await
            .unwrap();
        let s: OmnisyncSettings = body_json(res).await;
        if s.model.status == want {
            return s;
        }
        assert!(
            Instant::now() < deadline,
            "the model never got there: {s:?}"
        );
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
}

#[tokio::test]
async fn retry_restarts_a_failed_install_and_answers_with_the_download_started() {
    use sha2::{Digest, Sha256};
    use wiremock::matchers::{method, path};
    use wiremock::{Mock, MockServer, ResponseTemplate};

    let (app, state, pool) = fixture().await;
    let token = admin_token(&pool).await;
    let dir = tempfile::tempdir().unwrap();
    let sha: String = Sha256::digest(b"weights")
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect();
    let serve = |body: &'static [u8], delay: Duration| async move {
        let server = MockServer::start().await;
        Mock::given(method("GET"))
            .and(path("/model.onnx"))
            .respond_with(
                ResponseTemplate::new(200)
                    .set_body_bytes(body.to_vec())
                    .set_delay(delay),
            )
            .mount(&server)
            .await;
        server
    };
    let bundle = |base_url: String| store::ModelBundle {
        id: "test-v1".into(),
        base_url,
        files: vec![("model.onnx".into(), sha.clone())],
    };
    let mut config = OmnisyncConfig::from_env();
    config.models_dir = dir.path().join("models");
    state.worker().set_omnisync_config(config);
    let broken = serve(b"tampered", Duration::ZERO).await;
    state
        .worker()
        .set_omnisync_bundle(Some(bundle(broken.uri())));
    let put = request(
        "PUT",
        "/api/admin/omnisync",
        Some(&token),
        Some(json!({"enabled": true})),
    );
    assert_eq!(
        app.clone().oneshot(put).await.unwrap().status(),
        StatusCode::OK
    );
    let failed = wait_for_model(&app, &token, OmnisyncModelStatus::Failed).await;
    assert!(failed.model.error.is_some());

    // Slow enough that the retry answers before the download can finish.
    let fixed = serve(b"weights", Duration::from_millis(500)).await;
    state
        .worker()
        .set_omnisync_bundle(Some(bundle(fixed.uri())));
    let retry = request(
        "POST",
        "/api/admin/omnisync/model/retry",
        Some(&token),
        None,
    );
    let res = app.clone().oneshot(retry).await.unwrap();

    assert_eq!(res.status(), StatusCode::OK);
    let retried: OmnisyncSettings = body_json(res).await;
    assert_eq!(retried.model.status, OmnisyncModelStatus::Downloading);
    assert_eq!(retried.model.progress, Some(0.0));
    assert_eq!(retried.model.error, None);
    let installed = wait_for_model(&app, &token, OmnisyncModelStatus::Installed).await;
    assert_eq!(installed.model.error, None);
}

#[tokio::test]
async fn retry_answers_409_while_omnisync_is_off_and_403_to_a_reader() {
    let (app, _state, pool) = fixture().await;
    let admin = admin_token(&pool).await;
    let reader = reader_token(&pool).await;
    let retry = |token: &str| request("POST", "/api/admin/omnisync/model/retry", Some(token), None);

    let off = app.clone().oneshot(retry(&admin)).await.unwrap();
    let forbidden = app.oneshot(retry(&reader)).await.unwrap();

    assert_eq!(off.status(), StatusCode::CONFLICT);
    assert_eq!(forbidden.status(), StatusCode::FORBIDDEN);
}

#[tokio::test]
async fn put_disabled_drops_queue_and_keeps_maps() {
    let (app, state, pool) = fixture().await;
    let dir = tempfile::tempdir().unwrap();
    enable(&state, &pool, dir.path()).await;
    let token = admin_token(&pool).await;
    let (ready_book, _, ready_epub, ready_audio) = dual(&pool, "Ready", &[60.0]).await;
    let ready = ready_map(
        &pool,
        ready_book,
        ready_epub,
        AudioChoice::File(ready_audio[0]),
    )
    .await;
    let (queued_book, queued_uuid, queued_epub, queued_audio) =
        dual(&pool, "Queued", &[60.0]).await;
    app.clone()
        .oneshot(generate(
            &queued_uuid,
            &token,
            json!({"ebook_file_id": queued_epub, "audio": {"file": queued_audio[0]}}),
        ))
        .await
        .unwrap();

    let res = app
        .oneshot(request(
            "PUT",
            "/api/admin/omnisync",
            Some(&token),
            Some(json!({"enabled": false})),
        ))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::OK);
    let s: OmnisyncSettings = body_json(res).await;
    assert!(!s.enabled);
    assert_eq!((s.queued, s.running), (0, None));
    // The request may have failed before the switch (its EPUB isn't on disk);
    // what must be gone is anything waiting or running.
    assert!(store::maps_for_book(&pool, queued_book)
        .await
        .unwrap()
        .iter()
        .all(|m| m.status == store::MapStatus::Failed));
    assert_eq!(
        store::ready_map(&pool, ready_book)
            .await
            .unwrap()
            .unwrap()
            .id,
        ready
    );
}

#[tokio::test]
async fn get_reports_running_book_and_queue_length() {
    let (app, _state, pool) = fixture().await;
    let token = admin_token(&pool).await;
    let mut rows = Vec::new();
    for title in ["Running", "Second", "Third"] {
        let (book_id, _, epub, audio) = dual(&pool, title, &[60.0]).await;
        let pair = store::resolve_pair(&pool, book_id, epub, AudioChoice::File(audio[0]))
            .await
            .unwrap();
        rows.push(store::enqueue(&pool, book_id, &pair, None).await.unwrap().0);
    }
    store::mark_running(&pool, rows[0].id, "m1").await.unwrap();
    store::set_progress(&pool, rows[0].id, 0.5).await.unwrap();

    let res = app
        .oneshot(get_with_bearer("/api/admin/omnisync", &token))
        .await
        .unwrap();
    let s: OmnisyncSettings = body_json(res).await;

    let running = s.running.unwrap();
    assert_eq!(running.title, "Running");
    assert_eq!(running.progress, Some(0.5));
    assert_eq!(s.queued, 2);
}
