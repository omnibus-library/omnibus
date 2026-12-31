//! Tests for progress-sync REST handlers.
use axum::{
    body::{to_bytes, Body},
    http::{header::AUTHORIZATION, Request, StatusCode},
};
use omnibus_shared::{BookProgress, ProgressFormat};
use tower::ServiceExt;

use super::*;
use crate::auth::test_support as auth_test_support;
use crate::backend::test_support::*;

#[tokio::test]
async fn api_post_progress_requires_auth() {
    let (app, _state, _pool) = fixture().await;
    let body = serde_json::json!({
        "book_uuid": "x",
        "format": "epub",
        "epub_cfi": "epubcfi(/6/4!/4/2/1:0)",
    });
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress")
                .method("POST")
                .header("content-type", "application/json")
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn api_post_progress_rejects_an_epub_body_with_no_position() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let body = serde_json::json!({
        "book_uuid": "anything",
        "format": "epub",
    });
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress")
                .method("POST")
                .header("content-type", "application/json")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    // Since #925 an epub position may be a CFI *or* a percent — this body
    // carries neither, which is still a 400.
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}

#[tokio::test]
async fn api_post_progress_accepts_an_epub_percent_without_a_cfi() {
    // The Kobo shape reaching the shared REST route: a percent is a position.
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let uuid = omnibus_db::test_support::seed_synced_ebook(&pool, "dune.epub", "Dune", "H").await;
    let body = serde_json::json!({
        "book_uuid": uuid,
        "format": "epub",
        "progress_percent": 61,
    });
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress")
                .method("POST")
                .header("content-type", "application/json")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
}

/// An on-disk two-chapter EPUB with stored spine stats of 40 and 60 visible
/// characters, so the start of chapter 2 is 40% on the server's ruler.
async fn seed_measured_epub(pool: &sqlx::SqlitePool) -> String {
    let dir = omnibus_db::test_support::make_test_dir("post_progress_measured");
    let chapter =
        "<html><head><title>C</title></head><body><p>Some chapter text.</p></body></html>";
    std::fs::write(
        dir.join("book.epub"),
        omnibus_db::test_support::build_test_epub(&[("c1.xhtml", chapter), ("c2.xhtml", chapter)]),
    )
    .unwrap();
    let book = omnibus_db::ebook::IndexedBook {
        metadata: omnibus_shared::EbookMetadata {
            filename: "book.epub".into(),
            title: Some("Measured".into()),
            ..Default::default()
        },
        cover: None,
        mtime_epoch: 0,
        size_bytes: 0,
        word_count: None,
    };
    omnibus_db::replace_books(pool, dir.to_str().unwrap(), vec![book])
        .await
        .unwrap();
    let file_id: i64 = sqlx::query_scalar("SELECT id FROM book_files LIMIT 1")
        .fetch_one(pool)
        .await
        .unwrap();
    let spine = [("c1.xhtml", 40), ("c2.xhtml", 60)]
        .iter()
        .enumerate()
        .map(
            |(i, (href, visible_chars))| omnibus_db::ebook::toc::SpineStat {
                spine_index: i as i64,
                href: (*href).into(),
                visible_chars: *visible_chars,
            },
        )
        .collect();
    omnibus_db::epub_structure::replace_structure(
        pool,
        file_id,
        &omnibus_db::ebook::toc::EpubStructure {
            spine,
            chapters: Vec::new(),
        },
    )
    .await
    .unwrap();
    sqlx::query_scalar("SELECT uuid FROM books LIMIT 1")
        .fetch_one(pool)
        .await
        .unwrap()
}

#[tokio::test]
async fn api_post_progress_stores_the_stats_percent_for_an_epub_cfi() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let uuid = seed_measured_epub(&pool).await;
    // The reader's own estimate said 38; chapter 2 starts at 40 of 100 characters.
    let body = serde_json::json!({
        "book_uuid": uuid,
        "format": "epub",
        "epub_cfi": "epubcfi(/6/4!/4/2/1:0)",
        "progress_percent": 38,
    });

    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress")
                .method("POST")
                .header("content-type", "application/json")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::OK);
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    let rec: omnibus_shared::ProgressRecord = serde_json::from_slice(&bytes).unwrap();
    assert_eq!(rec.progress_percent, Some(40));
}

#[tokio::test]
async fn api_post_progress_rejects_cross_format_field() {
    // `{format:"epub", audio_position_seconds:…}` must 400 at the
    // boundary so the migration's CHECK doesn't surface as a 500
    // (issue: copilot review on #300).
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let body = serde_json::json!({
        "book_uuid": "anything",
        "format": "epub",
        "epub_cfi": "epubcfi(/6/4!/4/2/1:0)",
        "audio_position_seconds": 12.0,
    });
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress")
                .method("POST")
                .header("content-type", "application/json")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}

#[tokio::test]
async fn api_post_progress_404_on_unknown_book() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let body = serde_json::json!({
        "book_uuid": "no-such-uuid",
        "format": "epub",
        "epub_cfi": "epubcfi(/6/4!/4/2/1:0)",
    });
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress")
                .method("POST")
                .header("content-type", "application/json")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn api_progress_round_trip_last_write_wins() {
    let (app, _state, pool) = fixture().await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    // First write.
    let body = serde_json::json!({
        "book_uuid": uuid,
        "format": "epub",
        "epub_cfi": "epubcfi(/6/4!/4/2/1:0)",
    });
    let res = app
        .clone()
        .oneshot(
            Request::builder()
                .uri("/api/progress")
                .method("POST")
                .header("content-type", "application/json")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);

    // Second write — overwrites.
    let body = serde_json::json!({
        "book_uuid": uuid,
        "format": "epub",
        "epub_cfi": "epubcfi(/6/12!/4/8/3:7)",
    });
    let res = app
        .clone()
        .oneshot(
            Request::builder()
                .uri("/api/progress")
                .method("POST")
                .header("content-type", "application/json")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);

    // Read back — last write wins.
    let res = app
        .oneshot(
            Request::builder()
                .uri(format!("/api/progress/{uuid}?format=epub"))
                .method("GET")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    let progress: Option<BookProgress> = serde_json::from_slice(&bytes).unwrap();
    let progress = progress.unwrap();
    // `?format=` narrows the envelope rather than replacing it.
    assert_eq!(progress.records.len(), 1);
    let rec = &progress.records[0];
    assert_eq!(rec.epub_cfi.as_deref(), Some("epubcfi(/6/12!/4/8/3:7)"));
    assert_eq!(rec.format, ProgressFormat::Epub);
    assert_eq!(progress.furthest, Some(ProgressFormat::Epub));
}

#[tokio::test]
async fn api_get_progress_without_a_format_returns_every_format_and_names_the_furthest() {
    // The endpoint used to default to `epub` and answer with that row alone,
    // which reported a reader most of the way through the audiobook as barely
    // started. The default is now every position they hold.
    let (app, _state, pool) = fixture().await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Dual Format").await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    for body in [
        serde_json::json!({
            "book_uuid": uuid, "format": "epub",
            "epub_cfi": "epubcfi(/6/12!/4/8/3:7)", "progress_percent": 47,
        }),
        serde_json::json!({
            "book_uuid": uuid, "format": "audio", "audio_position_seconds": 900.0,
        }),
    ] {
        let res = app
            .clone()
            .oneshot(
                Request::builder()
                    .uri("/api/progress")
                    .method("POST")
                    .header("content-type", "application/json")
                    .header(AUTHORIZATION, format!("Bearer {token}"))
                    .body(Body::from(body.to_string()))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::OK);
    }

    let res = app
        .oneshot(
            Request::builder()
                .uri(format!("/api/progress/{uuid}"))
                .method("GET")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    let progress: Option<BookProgress> = serde_json::from_slice(&bytes).unwrap();
    let progress = progress.unwrap();
    assert_eq!(progress.records.len(), 2);
    // The audio row has no audio file to measure against, so it reports no
    // percent and the tie-break is the most recent event time.
    assert!(progress.furthest.is_some());
}

#[tokio::test]
async fn api_get_progress_returns_null_for_an_unknown_book() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress/no-such-uuid")
                .method("GET")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    let progress: Option<BookProgress> = serde_json::from_slice(&bytes).unwrap();
    assert!(progress.is_none());
}

#[tokio::test]
async fn api_post_sessions_records_count() {
    let (app, _state, pool) = fixture().await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let body = serde_json::json!([
        {
            "book_uuid": uuid,
            "format": "epub",
            "started_at": 100,
            "ended_at": 460,
            "progress_units": 360,
        }
    ]);
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress/sessions")
                .method("POST")
                .header("content-type", "application/json")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    let v: serde_json::Value = serde_json::from_slice(&bytes).unwrap();
    assert_eq!(v["recorded"], 1);
}

#[tokio::test]
async fn api_post_sessions_reports_only_inserted_when_some_skipped() {
    // One real uuid + one unknown uuid. Handler must report
    // `recorded: 1`, not 2 — silently-skipped reports are tracked
    // separately so the mobile client can detect data loss (issue:
    // copilot review on #300).
    let (app, _state, pool) = fixture().await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let body = serde_json::json!([
        { "book_uuid": uuid,             "format": "epub", "started_at": 100, "ended_at": 460, "progress_units": 360 },
        { "book_uuid": "no-such-uuid",   "format": "epub", "started_at": 100, "ended_at": 460, "progress_units": 360 },
    ]);
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress/sessions")
                .method("POST")
                .header("content-type", "application/json")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    let v: serde_json::Value = serde_json::from_slice(&bytes).unwrap();
    assert_eq!(v["recorded"], 1);
}

#[tokio::test]
async fn api_post_sessions_rejects_inverted_time_range() {
    let (app, _state, pool) = fixture().await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let body = serde_json::json!([
        { "book_uuid": uuid, "format": "epub", "started_at": 500, "ended_at": 200, "progress_units": 0 }
    ]);
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress/sessions")
                .method("POST")
                .header("content-type", "application/json")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}

#[tokio::test]
async fn api_post_sessions_batch_of_two_records_both() {
    // Two valid reports in one POST must both land atomically; `recorded`
    // must reflect the full count (not a partial commit).
    let (app, _state, pool) = fixture().await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let body = serde_json::json!([
        { "book_uuid": uuid, "format": "epub",  "started_at": 100, "ended_at": 460, "progress_units": 360 },
        { "book_uuid": uuid, "format": "audio", "started_at": 500, "ended_at": 900, "progress_units": 400 },
    ]);
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress/sessions")
                .method("POST")
                .header("content-type", "application/json")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    let v: serde_json::Value = serde_json::from_slice(&bytes).unwrap();
    assert_eq!(v["recorded"], 2);
}

#[tokio::test]
async fn post_sessions_rejects_oversized_batch() {
    // Batches larger than SESSION_BATCH_CAP must be rejected with 422
    // before any DB work — the global 1 MiB body limit permits thousands
    // of compact reports, so the per-batch cap is the real defense
    // against a client holding the WAL write lock open.
    let (app, _state, pool) = fixture().await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let reports: Vec<_> = (0..=SESSION_BATCH_CAP)
        .map(|_| {
            serde_json::json!({
                "book_uuid": uuid,
                "format": "epub",
                "started_at": 100,
                "ended_at": 460,
                "progress_units": 360,
            })
        })
        .collect();
    let body = serde_json::Value::Array(reports);
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress/sessions")
                .method("POST")
                .header("content-type", "application/json")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::UNPROCESSABLE_ENTITY);
    let written: i64 = sqlx::query_scalar(
        "SELECT COUNT(*) FROM reading_sessions WHERE user_id = ? AND book_uuid = ?",
    )
    .bind(user.id)
    .bind(&uuid)
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(
        written, 0,
        "oversized batch must reject before any DB write"
    );
}

#[tokio::test]
async fn api_post_sessions_batch_resolves_direct_and_merged_uuids_in_one_prefetch() {
    // Issue #633: the batch handler pre-resolves every uuid in one bulk query,
    // then loops through INSERT-only work. This test seeds a mixed batch —
    // a direct `books.uuid`, a `merged_uuids` alias, and an unknown uuid — and
    // asserts each report lands against the *canonical* survivor uuid (the
    // merged-uuid alias must collapse onto the surviving book) and that the
    // unknown row is silently dropped from `recorded`.
    let (app, _state, pool) = fixture().await;
    let (book_id, survivor_uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    sqlx::query(
        "INSERT OR REPLACE INTO merged_uuids (uuid, book_id, format, library_path)
         VALUES ('alias-uuid', ?, 'epub', '/lib')",
    )
    .bind(book_id)
    .execute(&pool)
    .await
    .unwrap();
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let body = serde_json::json!([
        { "book_uuid": survivor_uuid, "format": "epub", "started_at": 100, "ended_at": 460, "progress_units": 360 },
        { "book_uuid": "alias-uuid", "format": "epub", "started_at": 500, "ended_at": 800, "progress_units": 300 },
        { "book_uuid": "no-such-uuid", "format": "epub", "started_at": 900, "ended_at": 950, "progress_units": 50 },
    ]);
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress/sessions")
                .method("POST")
                .header("content-type", "application/json")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    let v: serde_json::Value = serde_json::from_slice(&bytes).unwrap();
    assert_eq!(v["recorded"], 2, "direct + merged land; unknown skipped");
    // Both rows must key on the *canonical* survivor uuid — the merged alias
    // resolves through the bulk map, not against its literal string.
    let against_survivor: i64 = sqlx::query_scalar(
        "SELECT COUNT(*) FROM reading_sessions WHERE user_id = ? AND book_uuid = ?",
    )
    .bind(user.id)
    .bind(&survivor_uuid)
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(
        against_survivor, 2,
        "both reports land against canonical uuid"
    );
    let against_alias: i64 = sqlx::query_scalar(
        "SELECT COUNT(*) FROM reading_sessions WHERE user_id = ? AND book_uuid = 'alias-uuid'",
    )
    .bind(user.id)
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(
        against_alias, 0,
        "no row must key on the merged alias string"
    );
}

#[tokio::test]
async fn api_post_sessions_rollback_on_second_insert_error() {
    // Drop the audio-session table so the 2nd insert fails deterministically.
    // This proves the batch-level transaction rolls back: the 1st (epub)
    // row must NOT be committed even though the insert was called.
    let (app, _state, pool) = fixture().await;
    let (_book_id, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    sqlx::query("DROP TABLE listening_sessions")
        .execute(&pool)
        .await
        .unwrap();

    let body = serde_json::json!([
        { "book_uuid": uuid, "format": "epub",  "started_at": 100, "ended_at": 460, "progress_units": 360 },
        { "book_uuid": uuid, "format": "audio", "started_at": 500, "ended_at": 900, "progress_units": 400 },
    ]);
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress/sessions")
                .method("POST")
                .header("content-type", "application/json")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
    let count: i64 = sqlx::query_scalar(
        "SELECT COUNT(*) FROM reading_sessions WHERE user_id = ? AND book_uuid = ?",
    )
    .bind(user.id)
    .bind(&uuid)
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!(
        count, 0,
        "rolled-back transaction must leave no reading_sessions rows"
    );
}

#[tokio::test]
async fn api_get_recent_progress_requires_auth() {
    let (app, _state, _pool) = fixture().await;
    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress/recent")
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn api_get_recent_progress_returns_resume_points_newest_first() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let (_, uuid_a) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let (_, uuid_b) = seed_book_with_uuid(&pool, "/lib", "Book B").await;
    for uuid in [&uuid_a, &uuid_b] {
        omnibus_db::progress::upsert_progress(
            &pool,
            user.id,
            &omnibus_shared::ProgressUpdate {
                book_uuid: uuid.clone(),
                format: omnibus_shared::ProgressFormat::Epub,
                epub_cfi: Some("epubcfi(/6/4!/4/2/1:0)".into()),
                audio_position_seconds: None,
                progress_percent: None,
                kobo_location: None,
                book_file_id: None,
                client_updated_at: None,
                read_client_id: None,
            },
        )
        .await
        .unwrap();
    }
    // Same-second upserts tie on client_updated_at (the recency column
    // `recent_progress` now orders on); force Book B newest on both columns.
    sqlx::query(
        "UPDATE reading_progress SET updated_at = 200, client_updated_at = 200 WHERE book_uuid = ?",
    )
    .bind(&uuid_b)
    .execute(&pool)
    .await
    .unwrap();
    sqlx::query(
        "UPDATE reading_progress SET updated_at = 100, client_updated_at = 100 WHERE book_uuid = ?",
    )
    .bind(&uuid_a)
    .execute(&pool)
    .await
    .unwrap();

    let res = app
        .oneshot(
            Request::builder()
                .uri("/api/progress/recent?limit=1")
                .header(AUTHORIZATION, format!("Bearer {token}"))
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    let points: Vec<omnibus_shared::ResumePoint> = serde_json::from_slice(&bytes).unwrap();
    assert_eq!(points.len(), 1);
    assert_eq!(points[0].record.book_uuid, uuid_b);
    assert_eq!(points[0].book.title.as_deref(), Some("Book B"));
}

#[tokio::test]
async fn api_get_recent_progress_with_user_id_reads_a_sharing_targets_points() {
    let (app, _state, pool) = fixture().await;
    let viewer = auth_test_support::create_user(&pool, "viewer").await;
    let token = auth_test_support::bearer_token(&pool, viewer.id).await;
    let target = auth_test_support::create_user(&pool, "target").await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Target Book").await;
    omnibus_db::test_support::seed_epub_position(&pool, target.id, &uuid).await;

    let res = app
        .oneshot(get_with_bearer(
            &format!("/api/progress/recent?user_id={}", target.id),
            &token,
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    let points: Vec<omnibus_shared::ResumePoint> = serde_json::from_slice(&bytes).unwrap();
    assert_eq!(points.len(), 1);
    assert_eq!(points[0].record.book_uuid, uuid);
}

#[tokio::test]
async fn api_get_recent_progress_with_user_id_404s_alike_for_a_non_sharer_and_a_missing_reader() {
    let (app, _state, pool) = fixture().await;
    let viewer = auth_test_support::create_user(&pool, "viewer").await;
    let token = auth_test_support::bearer_token(&pool, viewer.id).await;
    let non_sharer = auth_test_support::create_user(&pool, "non-sharer").await;
    omnibus_db::auth::set_share_stats(&pool, non_sharer.id, false)
        .await
        .unwrap();

    let non_sharer_res = app
        .clone()
        .oneshot(get_with_bearer(
            &format!("/api/progress/recent?user_id={}", non_sharer.id),
            &token,
        ))
        .await
        .unwrap();
    assert_eq!(non_sharer_res.status(), StatusCode::NOT_FOUND);
    assert_eq!(body_text(non_sharer_res).await, NOT_SHARING_BODY);

    let missing_res = app
        .oneshot(get_with_bearer(
            "/api/progress/recent?user_id=424242",
            &token,
        ))
        .await
        .unwrap();
    assert_eq!(missing_res.status(), StatusCode::NOT_FOUND);
    assert_eq!(body_text(missing_res).await, NOT_SHARING_BODY);
}

#[tokio::test]
async fn api_get_recent_progress_with_user_id_404s_a_non_sharer_for_an_admin_viewer_too() {
    let (app, _state, pool) = fixture().await;
    let admin = auth_test_support::create_admin(&pool, "admin").await;
    let token = auth_test_support::bearer_token(&pool, admin.id).await;
    let non_sharer = auth_test_support::create_user(&pool, "non-sharer").await;
    omnibus_db::auth::set_share_stats(&pool, non_sharer.id, false)
        .await
        .unwrap();

    let res = app
        .oneshot(get_with_bearer(
            &format!("/api/progress/recent?user_id={}", non_sharer.id),
            &token,
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::NOT_FOUND);
    assert_eq!(body_text(res).await, NOT_SHARING_BODY);
}

#[tokio::test]
async fn api_get_recent_progress_with_own_user_id_reads_own_points_even_with_sharing_off() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "solo").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    omnibus_db::auth::set_share_stats(&pool, user.id, false)
        .await
        .unwrap();
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Own Book").await;
    omnibus_db::test_support::seed_epub_position(&pool, user.id, &uuid).await;

    let res = app
        .oneshot(get_with_bearer(
            &format!("/api/progress/recent?user_id={}", user.id),
            &token,
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::OK);
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    let points: Vec<omnibus_shared::ResumePoint> = serde_json::from_slice(&bytes).unwrap();
    assert_eq!(points.len(), 1);
}

#[tokio::test]
async fn api_get_recent_progress_with_format_audio_returns_a_books_audio_position_after_reading_it()
{
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let uuid =
        omnibus_db::test_support::seed_synced_audiobook(&pool, "/audio/Dual", "Dual", "Author")
            .await;
    // Listened first, read since.
    for (format, client_updated_at) in [(ProgressFormat::Audio, 1000), (ProgressFormat::Epub, 2000)]
    {
        omnibus_db::progress::upsert_progress(
            &pool,
            user.id,
            &omnibus_shared::ProgressUpdate {
                book_uuid: uuid.clone(),
                format,
                epub_cfi: (format == ProgressFormat::Epub).then(|| "epubcfi(/6/4!/4/2/1:0)".into()),
                audio_position_seconds: (format == ProgressFormat::Audio).then_some(450.0),
                progress_percent: None,
                kobo_location: None,
                book_file_id: None,
                client_updated_at: Some(client_updated_at),
                read_client_id: None,
            },
        )
        .await
        .unwrap();
    }

    let filtered = app
        .clone()
        .oneshot(get_with_bearer(
            "/api/progress/recent?limit=5&format=audio",
            &token,
        ))
        .await
        .unwrap();
    assert_eq!(filtered.status(), StatusCode::OK);
    let bytes = to_bytes(filtered.into_body(), usize::MAX).await.unwrap();
    let points: Vec<omnibus_shared::ResumePoint> = serde_json::from_slice(&bytes).unwrap();
    assert_eq!(points.len(), 1);
    assert_eq!(points[0].record.format, ProgressFormat::Audio);
    assert_eq!(points[0].record.audio_position_seconds, Some(450.0));

    // Unfiltered, the book still answers in the format used last.
    let unfiltered = app
        .oneshot(get_with_bearer("/api/progress/recent?limit=5", &token))
        .await
        .unwrap();
    let bytes = to_bytes(unfiltered.into_body(), usize::MAX).await.unwrap();
    let points: Vec<omnibus_shared::ResumePoint> = serde_json::from_slice(&bytes).unwrap();
    assert_eq!(points[0].record.format, ProgressFormat::Epub);
}

#[tokio::test]
async fn api_get_recent_progress_rejects_an_unknown_format() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    let res = app
        .oneshot(get_with_bearer("/api/progress/recent?format=mp3", &token))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}

#[tokio::test]
async fn api_get_recent_progress_rejects_a_malformed_user_id() {
    let (app, _state, pool) = fixture().await;
    let user = auth_test_support::create_user(&pool, "viewer").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;

    let res = app
        .oneshot(get_with_bearer("/api/progress/recent?user_id=abc", &token))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::BAD_REQUEST);
}

/// Mirrors `backend::stats::tests::household`'s target-read 500 test: a DB
/// failure reading a sharing target's resume points must still surface as a
/// 500, never fold into the gate's 404.
#[tokio::test]
async fn api_get_recent_progress_with_user_id_returns_500_when_the_target_read_fails() {
    let (app, _state, pool) = fixture().await;
    let viewer = auth_test_support::create_user(&pool, "viewer").await;
    let token = auth_test_support::bearer_token(&pool, viewer.id).await;
    let target = auth_test_support::create_user(&pool, "target").await;

    let mut conn = pool.acquire().await.unwrap();
    sqlx::query("PRAGMA foreign_keys = OFF")
        .execute(&mut *conn)
        .await
        .unwrap();
    sqlx::query("DROP TABLE reading_progress")
        .execute(&mut *conn)
        .await
        .unwrap();
    drop(conn);

    let res = app
        .oneshot(get_with_bearer(
            &format!("/api/progress/recent?user_id={}", target.id),
            &token,
        ))
        .await
        .unwrap();
    assert_eq!(res.status(), StatusCode::INTERNAL_SERVER_ERROR);
}

#[tokio::test]
async fn post_progress_carries_the_read_handle() {
    let (app, _state, pool) = fixture().await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let body = serde_json::json!({
        "book_uuid": uuid,
        "format": "epub",
        "progress_percent": 12,
        "read_client_id": "h1",
    });

    let res = app
        .oneshot(request("POST", "/api/progress", Some(&token), Some(body)))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::OK);
    let handle: Option<String> =
        sqlx::query_scalar("SELECT client_id FROM reading_attempts WHERE user_id = ?")
            .bind(user.id)
            .fetch_one(&pool)
            .await
            .unwrap();
    assert_eq!(handle.as_deref(), Some("h1"));
}

#[tokio::test]
async fn post_sessions_opens_a_reread_after_five_minutes() {
    let (app, _state, pool) = fixture().await;
    let (_, uuid) = seed_book_with_uuid(&pool, "/lib", "Book A").await;
    let user = auth_test_support::create_user(&pool, "alice").await;
    let token = auth_test_support::bearer_token(&pool, user.id).await;
    let now = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .unwrap()
        .as_secs();
    let t = i64::try_from(now).unwrap() - 1_000;
    let mut finished =
        omnibus_shared::SetReadStatus::legacy(uuid.clone(), omnibus_shared::ReadStatus::Finished);
    finished.at = Some(t);
    omnibus_db::read_status::set_read_status(&pool, user.id, &finished)
        .await
        .unwrap();
    // On a finished book five minutes count only once the reader has moved.
    let moved = omnibus_shared::ProgressUpdate {
        book_uuid: uuid.clone(),
        format: ProgressFormat::Epub,
        epub_cfi: None,
        audio_position_seconds: None,
        progress_percent: Some(5),
        kobo_location: None,
        book_file_id: None,
        client_updated_at: Some(t + 50),
        read_client_id: None,
    };
    omnibus_db::progress::upsert_progress(&pool, user.id, &moved)
        .await
        .unwrap();
    let body = serde_json::json!([
        { "book_uuid": uuid, "format": "epub", "started_at": t + 1,
          "ended_at": t + 151, "progress_units": 150 },
        { "book_uuid": uuid, "format": "epub", "started_at": t + 161,
          "ended_at": t + 311, "progress_units": 150 },
    ]);

    let res = app
        .oneshot(request(
            "POST",
            "/api/progress/sessions",
            Some(&token),
            Some(body),
        ))
        .await
        .unwrap();

    assert_eq!(res.status(), StatusCode::OK);
    let status = omnibus_db::read_status::get_read_status(&pool, user.id, &uuid)
        .await
        .unwrap()
        .unwrap();
    assert_eq!(
        status.reading_status,
        omnibus_shared::ReadingStatus::Rereading
    );
}
