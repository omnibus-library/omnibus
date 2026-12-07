//! Shared test fixtures and helpers for `/api/*` REST integration tests.
//!
//! The `*DirGuard` types hold a `std::sync::MutexGuard` across `.await` in
//! their callers — sound only on tokio's current-thread runtime, which
//! `assert_current_thread_test_runtime` below enforces.
use axum::{
    body::{to_bytes, Body},
    http::{header::AUTHORIZATION, Request},
};

use crate::auth::test_support as auth_test_support;

use super::*;

/// The household share gate's one contract message — a missing and a
/// non-sharing reader answer alike, so neither is revealed.
pub(crate) const NOT_SHARING_BODY: &str = "this reader isn't sharing their stats";

/// Decode a response body to a `String`, for asserting an exact plain-text
/// body like [`NOT_SHARING_BODY`].
pub(crate) async fn body_text(res: Response) -> String {
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    String::from_utf8(bytes.to_vec()).unwrap()
}

/// Decode a JSON response body into `T`.
pub(crate) async fn body_json<T: serde::de::DeserializeOwned>(res: Response) -> T {
    let bytes = to_bytes(res.into_body(), usize::MAX).await.unwrap();
    serde_json::from_slice(&bytes).unwrap()
}

/// Create an admin named `admin` and return a bearer token for it.
pub(crate) async fn admin_token(pool: &sqlx::SqlitePool) -> String {
    let admin = auth_test_support::create_admin(pool, "admin").await;
    auth_test_support::bearer_token(pool, admin.id).await
}

/// Create a non-admin user named `reader` and return a bearer token for it.
pub(crate) async fn reader_token(pool: &sqlx::SqlitePool) -> String {
    let reader = auth_test_support::create_user(pool, "reader").await;
    auth_test_support::bearer_token(pool, reader.id).await
}

/// Create a non-admin user named `name` and return its id and a bearer token for it.
pub(crate) async fn reader(pool: &sqlx::SqlitePool, name: &str) -> (i64, String) {
    let user = auth_test_support::create_user(pool, name).await;
    let token = auth_test_support::bearer_token(pool, user.id).await;
    (user.id, token)
}

/// Whether the worker holds a task `wanted` accepts, queued, running or just finished.
pub(crate) fn worker_holds_task(
    state: &AppState,
    wanted: impl Fn(&omnibus_shared::TaskProgress) -> bool,
) -> bool {
    let status = state.worker().progress_snapshot();
    status
        .active
        .iter()
        .chain(&status.recent_complete)
        .any(wanted)
}

/// Save the ebook and audiobook library folders, leaving the scan interval unset.
pub(crate) async fn set_library_paths(
    pool: &sqlx::SqlitePool,
    ebook: Option<&str>,
    audiobook: Option<&str>,
) {
    let settings = omnibus_shared::Settings {
        ebook_library_path: ebook.map(str::to_string),
        audiobook_library_path: audiobook.map(str::to_string),
        scan_interval_hours: None,
    };
    db::set_settings(pool, &settings)
        .await
        .expect("set_settings should persist the paths");
}

/// `GET uri` as an admin or a reader with `folder` set as the ebook library: the raw body and
/// the `EbookLibrary` it parses to.
pub(crate) async fn library_listing_for(
    uri: &str,
    admin: bool,
    folder: &str,
) -> (String, omnibus_shared::EbookLibrary) {
    let (app, _, pool) = fixture().await;
    set_library_paths(&pool, Some(folder), None).await;
    let token = if admin {
        admin_token(&pool).await
    } else {
        reader_token(&pool).await
    };
    let res = tower::ServiceExt::oneshot(app, get_with_bearer(uri, &token))
        .await
        .expect("request should succeed");
    assert_eq!(res.status(), StatusCode::OK);
    let body = body_text(res).await;
    let library = serde_json::from_str(&body).expect("the listing should parse");
    (body, library)
}

/// Asserts the calling test runs on tokio's current-thread flavor, the invariant every
/// `*DirGuard` in this module (and `EnvGuard` in `auth::boot::tests`) relies on to hold
/// its lock across `.await`. Call it first in a guard's constructor so a switch to a
/// multi-threaded test runtime fails loudly instead of risking a deadlock.
pub(crate) fn assert_current_thread_test_runtime() {
    // `assert_eq!`, not `debug_assert_eq!`: that also compiles out under
    // `cargo test --release`, which would silently defeat the check.
    assert_eq!(
        tokio::runtime::Handle::current().runtime_flavor(),
        tokio::runtime::RuntimeFlavor::CurrentThread,
        "holding a std::sync::MutexGuard across .await is only sound on tokio's \
         current-thread runtime — see backend::test_support module doc"
    );
}

/// Build a router + AppState wired against a fresh in-memory DB.
pub(crate) async fn fixture() -> (Router, AppState, sqlx::SqlitePool) {
    let pool = db::init_db("sqlite::memory:")
        .await
        .expect("db should initialize");
    let state = AppState::new(pool.clone());
    let app = rest_router(state.clone());
    (app, state, pool)
}

/// Variant of [`fixture`] whose per-IP limiters admit every request, as a debug
/// build with `OMNIBUS_DEV_DISABLE_RATE_LIMITS` set builds them.
pub(crate) async fn fixture_rate_limits_disabled() -> (Router, AppState, sqlx::SqlitePool) {
    let pool = db::init_db("sqlite::memory:")
        .await
        .expect("db should initialize");
    let state = AppState::new(pool.clone()).with_rate_limits(RateLimits::Disabled);
    let app = rest_router(state.clone());
    (app, state, pool)
}

/// Variant of [`fixture`] built as a boot with `OMNIBUS_BOOK_REQUESTS` set (`true`) or unset.
pub(crate) async fn fixture_book_requests(enabled: bool) -> (Router, AppState, sqlx::SqlitePool) {
    let pool = db::init_db("sqlite::memory:")
        .await
        .expect("db should initialize");
    let state = AppState::new(pool.clone()).with_book_requests(enabled);
    let app = rest_router(state.clone());
    (app, state, pool)
}

/// Wait until request `id` reaches `state`, polling the table for up to ten seconds; the
/// search runs in a spawned task, so a response alone does not say when it ends.
pub(crate) async fn wait_for_request_state(
    pool: &sqlx::SqlitePool,
    id: i64,
    state: omnibus_shared::RequestState,
) {
    let deadline = std::time::Instant::now() + std::time::Duration::from_secs(10);
    loop {
        let row = db::requests::store::get(pool, id)
            .await
            .expect("read request");
        if row.as_ref().is_some_and(|r| r.state == state) {
            return;
        }
        assert!(
            std::time::Instant::now() < deadline,
            "request {id} never reached {state:?}; it is {:?}",
            row.map(|r| r.state)
        );
        tokio::time::sleep(std::time::Duration::from_millis(10)).await;
    }
}

/// Variant of [`fixture`] that flips the SSRF guard off so the
/// wiremock-backed `put_author_photo_url` tests can drive the handler
/// against a server bound to `127.0.0.1`. Production paths
/// always construct `AppState::new` and therefore always block private
/// IPs.
pub(crate) async fn fixture_loopback_remote_image() -> (Router, AppState, sqlx::SqlitePool) {
    let pool = db::init_db("sqlite::memory:")
        .await
        .expect("db should initialize");
    let state = AppState::new_with_remote_image_config(
        pool.clone(),
        db::author_photos::RemoteImageConfig {
            allow_private_addresses: true,
            ..db::author_photos::RemoteImageConfig::default()
        },
    );
    let app = rest_router(state.clone());
    (app, state, pool)
}

/// Convenience: GET request with a bearer auth header.
pub(crate) fn get_with_bearer(uri: &str, token: &str) -> Request<Body> {
    Request::builder()
        .uri(uri)
        .header(AUTHORIZATION, format!("Bearer {token}"))
        .body(Body::empty())
        .unwrap()
}

/// Convenience: anonymous GET (no auth header).
pub(crate) fn get_anon(uri: &str) -> Request<Body> {
    Request::builder().uri(uri).body(Body::empty()).unwrap()
}

/// A request with an optional bearer token and an optional JSON body.
pub(crate) fn request(
    method: &str,
    uri: &str,
    token: Option<&str>,
    body: Option<serde_json::Value>,
) -> Request<Body> {
    let mut builder = Request::builder().uri(uri).method(method);
    if let Some(token) = token {
        builder = builder.header(AUTHORIZATION, format!("Bearer {token}"));
    }
    match body {
        Some(body) => builder
            .header("content-type", "application/json")
            .body(Body::from(body.to_string())),
        None => builder.body(Body::empty()),
    }
    .unwrap()
}

/// Convenience: GET request with a bearer auth header plus an
/// `If-None-Match` conditional header, for exercising the cover/thumb
/// 304-revalidation path.
pub(crate) fn get_with_bearer_and_if_none_match(
    uri: &str,
    token: &str,
    etag: &str,
) -> Request<Body> {
    Request::builder()
        .uri(uri)
        .header(AUTHORIZATION, format!("Bearer {token}"))
        .header(axum::http::header::IF_NONE_MATCH, etag)
        .body(Body::empty())
        .unwrap()
}

/// Seed a book row with `has_cover = 0`. Returns the inserted book id.
pub(crate) async fn seed_book_no_cover(pool: &sqlx::SqlitePool) -> i64 {
    // Insert a minimal scan_roots row first (FK requirement).
    sqlx::query(
        "INSERT OR IGNORE INTO scan_roots(path, display_name) VALUES ('/test/library', 'Test')",
    )
    .execute(pool)
    .await
    .expect("insert library");
    let library_id: i64 =
        sqlx::query_scalar("SELECT id FROM scan_roots WHERE path = '/test/library'")
            .fetch_one(pool)
            .await
            .expect("library id");
    // Use a fixed UUID; each test gets its own in-memory pool so there is
    // no collision risk.
    sqlx::query(
        "INSERT INTO books(uuid, library_id, path, title, has_cover) VALUES (?, ?, ?, ?, 0)",
    )
    .bind("00000000-0000-0000-0000-000000000001")
    .bind(library_id)
    .bind("/test/library/no-cover.epub")
    .bind("No Cover Book")
    .execute(pool)
    .await
    .expect("insert book")
    .last_insert_rowid()
}

/// Seeds `metadata` as the only book under `/lib`, points the ebook library at
/// `/lib`, and has `user` finish it.
pub(crate) async fn seed_finished_book(
    pool: &sqlx::SqlitePool,
    user: i64,
    metadata: omnibus_shared::EbookMetadata,
) {
    set_library_paths(pool, Some("/lib"), None).await;
    let book = db::ebook::IndexedBook {
        metadata,
        cover: None,
        mtime_epoch: 0,
        size_bytes: 0,
        word_count: None,
    };
    db::replace_books(pool, "/lib", vec![book])
        .await
        .expect("seed the book");
    let uuid: String = sqlx::query_scalar("SELECT uuid FROM books")
        .fetch_one(pool)
        .await
        .expect("the seeded book's uuid");
    let finished = omnibus_shared::SetReadStatus {
        book_uuid: uuid,
        status: omnibus_shared::ReadStatus::Finished,
    };
    db::read_status::set_read_status(pool, user, &finished)
        .await
        .expect("mark the book finished");
}

/// Seed a single book with a known title via `replace_books` and return
/// its `id`. The book's stable UUID can be looked up afterwards via
/// `list_books` if a test needs to assert against the overrides row
/// directly.
pub(crate) async fn seed_book(pool: &sqlx::SqlitePool, library: &str, title: &str) -> i64 {
    seed_book_with_uuid(pool, library, title).await.0
}

/// Same as `seed_book` but returns `(id, uuid)`. New tests that build
/// uuid-keyed URLs (covers, thumbs, ebooks, overrides) use this.
pub(crate) async fn seed_book_with_uuid(
    pool: &sqlx::SqlitePool,
    library: &str,
    title: &str,
) -> (i64, String) {
    db::replace_books(
        pool,
        library,
        vec![db::ebook::IndexedBook {
            metadata: omnibus_shared::EbookMetadata {
                filename: format!("{title}.epub").to_lowercase(),
                title: Some(title.to_string()),
                ..Default::default()
            },
            cover: None,
            mtime_epoch: 0,
            size_bytes: 0,
            word_count: None,
        }],
    )
    .await
    .expect("seed_book should succeed");
    let books = db::list_books(pool, library).await.expect("list_books");
    let book = books
        .into_iter()
        .find(|b| b.title.as_deref() == Some(title))
        .expect("seeded book should be present");
    (book.id, book.unique_identifier.clone().unwrap())
}

/// Build a `multipart/form-data` body with a single `cover` field
/// carrying `bytes` under the supplied content type. Returns both the
/// `Content-Type` header value (with the boundary parameter) and the
/// body bytes so the caller can attach them to a `Request::builder()`.
pub(crate) fn build_cover_multipart(content_type: &str, bytes: &[u8]) -> (String, Vec<u8>) {
    let boundary = "----omnibus-test-boundary-XYZ123";
    let mut body: Vec<u8> = Vec::with_capacity(bytes.len() + 256);
    body.extend_from_slice(format!("--{boundary}\r\n").as_bytes());
    body.extend_from_slice(
        b"Content-Disposition: form-data; name=\"cover\"; filename=\"cover.png\"\r\n",
    );
    body.extend_from_slice(format!("Content-Type: {content_type}\r\n\r\n").as_bytes());
    body.extend_from_slice(bytes);
    body.extend_from_slice(format!("\r\n--{boundary}--\r\n").as_bytes());
    (format!("multipart/form-data; boundary={boundary}"), body)
}

/// Minimal 1x1 transparent PNG used as a stand-in real image payload —
/// `detect_image_format` only inspects the leading magic bytes, so this
/// is sufficient to flow through the upload path without bundling a
/// fixture file.
pub(crate) const TINY_PNG: &[u8] = &[
    0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4,
    0x89, 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41, 0x54, 0x78, 0x9C, 0x63, 0x00, 0x01, 0x00, 0x00,
    0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4, 0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE,
    0x42, 0x60, 0x82,
];

/// Process-global `OMNIBUS_COVERS_DIR` lock — the cover-upload tests
/// each install their own scratch dir via `set_var`, so they must
/// serialize with each other (and with anything else in this crate
/// that swaps the same env var). Mirrors the `COVERS_ENV_LOCK` in
/// `db::queries::tests`.
pub(crate) static COVER_DIR_ENV_LOCK: std::sync::Mutex<()> = std::sync::Mutex::new(());

/// RAII guard that points `OMNIBUS_COVERS_DIR` at a fresh scratch dir
/// for the duration of a single test and restores the previous value
/// (or removes the var) on drop. Holds the `COVER_DIR_ENV_LOCK` so
/// parallel cover tests serialize their env-var writes.
pub(crate) struct CoversDirGuard {
    path: std::path::PathBuf,
    prev: Option<String>,
    _guard: std::sync::MutexGuard<'static, ()>,
}

impl CoversDirGuard {
    /// Point `$OMNIBUS_COVERS_DIR` at a fresh `tag`-named temp dir for the
    /// duration of the test.
    pub(crate) fn new(tag: &str) -> Self {
        assert_current_thread_test_runtime();
        let guard = COVER_DIR_ENV_LOCK
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        let pid = std::process::id();
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        let path = std::env::temp_dir().join(format!("omnibus_rest_covers_{tag}_{pid}_{nanos}"));
        let _ = std::fs::remove_dir_all(&path);
        std::fs::create_dir_all(&path).expect("create covers scratch dir");
        let prev = std::env::var("OMNIBUS_COVERS_DIR").ok();
        std::env::set_var("OMNIBUS_COVERS_DIR", &path);
        Self {
            path,
            prev,
            _guard: guard,
        }
    }
}

impl Drop for CoversDirGuard {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.path);
        match self.prev.take() {
            Some(v) => std::env::set_var("OMNIBUS_COVERS_DIR", v),
            None => std::env::remove_var("OMNIBUS_COVERS_DIR"),
        }
    }
}

/// Process-global `OMNIBUS_THUMBS_DIR` lock — the thumb-serving tests each
/// install their own scratch dir via `set_var`, so they must serialize with
/// each other. Mirrors [`COVER_DIR_ENV_LOCK`].
pub(crate) static THUMBS_DIR_ENV_LOCK: std::sync::Mutex<()> = std::sync::Mutex::new(());

/// RAII guard that points `OMNIBUS_THUMBS_DIR` at a fresh scratch dir for
/// the duration of a single test and restores the previous value (or
/// removes the var) on drop. Mirrors [`CoversDirGuard`].
pub(crate) struct ThumbsDirGuard {
    path: std::path::PathBuf,
    prev: Option<String>,
    _guard: std::sync::MutexGuard<'static, ()>,
}

impl ThumbsDirGuard {
    /// Point `$OMNIBUS_THUMBS_DIR` at a fresh `tag`-named temp dir for the
    /// duration of the test.
    pub(crate) fn new(tag: &str) -> Self {
        assert_current_thread_test_runtime();
        let guard = THUMBS_DIR_ENV_LOCK
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        let pid = std::process::id();
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        let path = std::env::temp_dir().join(format!("omnibus_rest_thumbs_{tag}_{pid}_{nanos}"));
        let _ = std::fs::remove_dir_all(&path);
        std::fs::create_dir_all(&path).expect("create thumbs scratch dir");
        let prev = std::env::var("OMNIBUS_THUMBS_DIR").ok();
        std::env::set_var("OMNIBUS_THUMBS_DIR", &path);
        Self {
            path,
            prev,
            _guard: guard,
        }
    }
}

impl Drop for ThumbsDirGuard {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.path);
        match self.prev.take() {
            Some(v) => std::env::set_var("OMNIBUS_THUMBS_DIR", v),
            None => std::env::remove_var("OMNIBUS_THUMBS_DIR"),
        }
    }
}

/// Process-global `OMNIBUS_DATA_DIR` lock — the KEPUB-download tests point
/// the cache root at a scratch dir via `set_var`, so they must serialize with
/// each other. Mirrors [`COVER_DIR_ENV_LOCK`].
pub(crate) static DATA_DIR_ENV_LOCK: std::sync::Mutex<()> = std::sync::Mutex::new(());

/// RAII guard that points `OMNIBUS_DATA_DIR` (the KEPUB cache root lives at
/// `<data_dir>/kepub/`) at a fresh scratch dir for one test and restores the
/// previous value on drop. `path` is public so a test can pre-populate the
/// cache. Holds [`DATA_DIR_ENV_LOCK`] so parallel tests serialize their
/// writes (module doc explains why holding it across `.await` is safe).
pub(crate) struct DataDirGuard {
    pub(crate) path: std::path::PathBuf,
    prev: Option<String>,
    _guard: std::sync::MutexGuard<'static, ()>,
}

impl DataDirGuard {
    /// Point `$OMNIBUS_DATA_DIR` at a fresh `tag`-named temp dir for the
    /// duration of the test.
    pub(crate) fn new(tag: &str) -> Self {
        assert_current_thread_test_runtime();
        let guard = DATA_DIR_ENV_LOCK
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        let pid = std::process::id();
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        let path = std::env::temp_dir().join(format!("omnibus_rest_data_{tag}_{pid}_{nanos}"));
        let _ = std::fs::remove_dir_all(&path);
        std::fs::create_dir_all(&path).expect("create data scratch dir");
        let prev = std::env::var("OMNIBUS_DATA_DIR").ok();
        std::env::set_var("OMNIBUS_DATA_DIR", &path);
        Self {
            path,
            prev,
            _guard: guard,
        }
    }
}

impl Drop for DataDirGuard {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.path);
        match self.prev.take() {
            Some(v) => std::env::set_var("OMNIBUS_DATA_DIR", v),
            None => std::env::remove_var("OMNIBUS_DATA_DIR"),
        }
    }
}

/// Seed one EPUB book whose on-disk file holds `epub_bytes`. Returns
/// `(uuid, book_id, book_file_id, tmp)`; caller removes `tmp`.
pub(crate) async fn seed_epub_with_bytes(
    pool: &sqlx::SqlitePool,
    epub_bytes: &[u8],
) -> (String, i64, i64, std::path::PathBuf) {
    let tmp = db::test_support::make_test_dir("epub_routes");
    std::fs::write(tmp.join("alpha.epub"), epub_bytes).unwrap();

    let lib_id = sqlx::query("INSERT INTO scan_roots (path, display_name) VALUES (?, 'lib')")
        .bind(tmp.to_str().unwrap())
        .execute(pool)
        .await
        .unwrap()
        .last_insert_rowid();
    let uuid = "77777777-7777-7777-7777-777777777777".to_string();
    let book_id =
        sqlx::query("INSERT INTO books (uuid, library_id, path, title) VALUES (?, ?, ?, 'Alpha')")
            .bind(&uuid)
            .bind(lib_id)
            .bind(tmp.to_str().unwrap())
            .execute(pool)
            .await
            .unwrap()
            .last_insert_rowid();
    let file_id = sqlx::query(
        "INSERT INTO book_files (book_id, format, filename, size_bytes) \
         VALUES (?, 'EPUB', 'alpha', 0)",
    )
    .bind(book_id)
    .execute(pool)
    .await
    .unwrap()
    .last_insert_rowid();
    (uuid, book_id, file_id, tmp)
}

/// Flip `can_download` off for an already-created user. `auth::test_support`
/// user factories always insert `can_download = 1`, so download-permission
/// tests start from a real user and revoke the flag here rather than adding
/// a third factory variant just for this one column.
pub(crate) async fn revoke_can_download(pool: &sqlx::SqlitePool, user_id: i64) {
    sqlx::query("UPDATE users SET can_download = 0 WHERE id = ?")
        .bind(user_id)
        .execute(pool)
        .await
        .expect("revoke can_download");
}

/// Insert an author named `name` (sorting under the same string) and return
/// its row id.
pub(crate) async fn seed_author(pool: &sqlx::SqlitePool, name: &str) -> i64 {
    sqlx::query_scalar::<_, i64>("INSERT INTO authors (name, sort) VALUES (?, ?) RETURNING id")
        .bind(name)
        .bind(name)
        .fetch_one(pool)
        .await
        .expect("seed author")
}

/// Multipart body with one `photo` field, matching `build_cover_multipart`
/// but using the field name the author-photo handler expects.
pub(crate) fn build_photo_multipart(content_type: &str, bytes: &[u8]) -> (String, Vec<u8>) {
    let boundary = "----omnibus-test-photo-boundary";
    let mut body: Vec<u8> = Vec::with_capacity(bytes.len() + 256);
    body.extend_from_slice(format!("--{boundary}\r\n").as_bytes());
    body.extend_from_slice(
        b"Content-Disposition: form-data; name=\"photo\"; filename=\"photo.png\"\r\n",
    );
    body.extend_from_slice(format!("Content-Type: {content_type}\r\n\r\n").as_bytes());
    body.extend_from_slice(bytes);
    body.extend_from_slice(format!("\r\n--{boundary}--\r\n").as_bytes());
    (format!("multipart/form-data; boundary={boundary}"), body)
}

/// JSON PUT helper for the `/api/authors/:id/photo/url` route.
pub(crate) fn put_photo_url(uri: &str, token: &str, url: &str) -> Request<Body> {
    Request::builder()
        .uri(uri)
        .method("PUT")
        .header("content-type", "application/json")
        .header(AUTHORIZATION, format!("Bearer {token}"))
        .body(Body::from(serde_json::json!({ "url": url }).to_string()))
        .unwrap()
}

/// Seed an audiobook with N custom parts. Shared by the audiobook manifest
/// tests (direct, hls, per-ordinal lookup) and the request-log capture
/// test. `library_path` becomes the prefix that `get_audiobook_part` joins
/// to each part's filename.
pub(crate) async fn seed_audiobook_with_parts(
    pool: &sqlx::SqlitePool,
    library_path: &str,
    format: &str,
    parts: &[(i64, &str, f64)],
) -> String {
    let lib_id = sqlx::query("INSERT INTO scan_roots (path, display_name) VALUES (?, 'lib')")
        .bind(library_path)
        .execute(pool)
        .await
        .unwrap()
        .last_insert_rowid();
    let uuid = format!("uuid-{}-{}", format.to_lowercase(), parts.len());
    let book_id =
        sqlx::query("INSERT INTO books (uuid, library_id, path, title) VALUES (?, ?, ?, 'T')")
            .bind(&uuid)
            .bind(lib_id)
            .bind(library_path)
            .execute(pool)
            .await
            .unwrap()
            .last_insert_rowid();
    let file_id = sqlx::query(
        "INSERT INTO book_files (book_id, format, filename, size_bytes) \
         VALUES (?, ?, 'book', 0)",
    )
    .bind(book_id)
    .bind(format)
    .execute(pool)
    .await
    .unwrap()
    .last_insert_rowid();
    for (ordinal, filename, duration) in parts {
        sqlx::query(
            "INSERT INTO book_file_parts (book_file_id, ordinal, filename, size_bytes, mtime_epoch, duration_seconds) \
             VALUES (?, ?, ?, 0, 0, ?)",
        )
        .bind(file_id)
        .bind(*ordinal)
        .bind(*filename)
        .bind(*duration)
        .execute(pool)
        .await
        .unwrap();
    }
    uuid
}

/// Put `uuids` on a hand-picked shelf owned by `user_id` and flag it for Kobo
/// sync, returning the shelf id. Since #924 the sync set is shelf-gated, so any
/// test that expects a book back from `library/sync` must opt it in first.
pub(crate) async fn opt_in(pool: &sqlx::SqlitePool, user_id: i64, uuids: &[String]) -> i64 {
    let shelf = db::shelves::create_shelf(
        pool,
        user_id,
        &omnibus_shared::CreateShelfRequest {
            kind: omnibus_shared::ShelfKind::Manual,
            name: "Kobo".into(),
            description: None,
            visibility: Default::default(),
            match_mode: None,
            rules: Vec::new(),
            book_uuids: uuids.to_vec(),
            favorite: true,
        },
    )
    .await
    .unwrap();
    db::shelves::update_shelf(
        pool,
        shelf.id,
        &omnibus_shared::UpdateShelfRequest {
            sync_to_kobo: Some(true),
            ..Default::default()
        },
    )
    .await
    .unwrap();
    shelf.id
}

/// Seed one real book on disk — a copy of the committed EPUB fixture under a
/// fresh scan root — so [`download`](super::resources::download) has real
/// bytes to serve. Mirrors the on-disk setup
/// `download_bakes_a_metadata_override_into_the_plain_epub_fallback` uses,
/// minus the override (that sibling test cleans up its tempdir via
/// `remove_dir_all`; this one deliberately doesn't, since each run gets a
/// fresh pid-scoped path and CI wipes `/tmp` between runs).
pub(crate) async fn seed_downloadable_book(
    pool: &sqlx::SqlitePool,
    uuid: &str,
    title: &str,
    author: &str,
) {
    let fixture_epub = std::path::Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("../test_data/epubs/generated/alpha.epub");
    let bytes = std::fs::read(fixture_epub).unwrap();
    seed_downloadable_book_with(pool, uuid, title, author, "EPUB", "alpha", &bytes).await;
}

/// [`seed_downloadable_book`] for any `format` (`EPUB`, `CBZ`, `PDF`): the file is
/// `<filename>.<format lowercased>` holding `bytes`.
pub(crate) async fn seed_downloadable_book_with(
    pool: &sqlx::SqlitePool,
    uuid: &str,
    title: &str,
    author: &str,
    format: &str,
    filename: &str,
    bytes: &[u8],
) {
    let pid = std::process::id();
    let nanos = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let lib_dir = std::env::temp_dir().join(format!("omnibus_kobo_contract_{pid}_{nanos}_{uuid}"));
    std::fs::create_dir_all(&lib_dir).unwrap();
    let extension = format.to_lowercase();
    std::fs::write(lib_dir.join(format!("{filename}.{extension}")), bytes).unwrap();

    let lib_id = sqlx::query("INSERT INTO scan_roots (path, display_name) VALUES (?, 'lib')")
        .bind(lib_dir.to_str().unwrap())
        .execute(pool)
        .await
        .unwrap()
        .last_insert_rowid();
    sqlx::query(
        "INSERT INTO books (uuid, library_id, path, title, last_modified) \
         VALUES (?, ?, ?, ?, 1700000000)",
    )
    .bind(uuid)
    .bind(lib_id)
    .bind(lib_dir.to_str().unwrap())
    .bind(title)
    .execute(pool)
    .await
    .unwrap();
    let book_id: i64 = sqlx::query_scalar("SELECT id FROM books WHERE uuid = ?")
        .bind(uuid)
        .fetch_one(pool)
        .await
        .unwrap();
    sqlx::query(
        "INSERT INTO book_files (book_id, format, filename, size_bytes) \
         VALUES (?, ?, ?, 0)",
    )
    .bind(book_id)
    .bind(format)
    .bind(filename)
    .execute(pool)
    .await
    .unwrap();
    let author_id: i64 = sqlx::query_scalar("INSERT INTO authors (name) VALUES (?) RETURNING id")
        .bind(author)
        .fetch_one(pool)
        .await
        .unwrap();
    sqlx::query("INSERT INTO books_authors_link (book, author, position) VALUES (?, ?, 0)")
        .bind(book_id)
        .bind(author_id)
        .execute(pool)
        .await
        .unwrap();
}

/// Give `uuid` an override cover of [`TINY_PNG`]; the caller holds a [`CoversDirGuard`].
pub(crate) async fn seed_override_cover(pool: &sqlx::SqlitePool, uuid: &str, user_id: i64) {
    db::write_override_cover(uuid, "image/png", TINY_PNG).unwrap();
    db::upsert_metadata_overrides(
        pool,
        uuid,
        &omnibus_shared::MetadataOverrides::default(),
        true,
        user_id,
    )
    .await
    .unwrap();
}
