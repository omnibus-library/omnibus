//! The `omnibus` server binary: boots the database and background work, then
//! binds and serves the axum router — the `/api/*` REST surface, the device
//! protocols, and the React client's build at `/` ([`omnibus::backend`]).

fn main() {
    // Bind the appender guard for the whole process: dropping it flushes
    // the non-blocking file writer's buffer. `server::serve` blocks until
    // shutdown, so the guard lives exactly as long as the server does.
    let log_guard = omnibus::logging::init_tracing();
    if let Err(error) = server::serve() {
        tracing::error!(%error, "omnibus server exited");
        // Flush the buffered log writer before exiting — `process::exit`
        // skips destructors, so an un-dropped guard would lose this
        // error line.
        drop(log_guard);
        std::process::exit(1);
    }
}

mod server {
    use std::sync::Arc;

    use anyhow::Context;
    use axum::{Extension, Router};
    use omnibus::{auth, backend, metrics, rate_limit, request_log, security_headers, serve};
    use omnibus_db::{
        indexer,
        worker::{Task, Worker},
    };
    use sqlx::SqlitePool;

    /// Bind the address `IP`/`PORT` name (the Docker image sets both) and serve. See
    /// [`omnibus::serve::serve_with_peer_addresses`] for why the serve step is hand-rolled.
    pub(crate) fn serve() -> anyhow::Result<()> {
        let runtime = tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .build()
            .context("build the tokio runtime")?;
        runtime.block_on(async {
            let addr = serve::listen_address(
                std::env::var("IP").ok().as_deref(),
                std::env::var("PORT").ok().as_deref(),
            );
            let router = launch(addr.port()).await?;
            let listener = tokio::net::TcpListener::bind(addr)
                .await
                .with_context(|| format!("bind {addr}"))?;
            tracing::info!(%addr, "omnibus listening");
            omnibus::serve::serve_with_peer_addresses(listener, router)
                .await
                .context("axum serve")
        })
    }

    /// Entry point handed to [`serve`]: boots the stack and returns the wired Axum `Router`.
    /// `port` is the one being bound, for the MCP endpoint's loopback into the REST surface.
    pub(crate) async fn launch(port: u16) -> anyhow::Result<Router> {
        init_boot_metadata();
        log_startup_warnings();
        // Docker instances predating OMNIBUS_JOURNAL_IMAGES_DIR's image default
        // put these in the regenerable /cache volume operators are told they may
        // delete (#2382). Sync std::fs, so spawn_blocking like every other
        // journal_images caller; best-effort, and a no-op once caught up.
        if let Err(e) =
            tokio::task::spawn_blocking(omnibus_db::journal_images::relocate_legacy_journal_images)
                .await
        {
            tracing::warn!(error = %e, "journal image relocation did not complete");
        }

        let pool = init_database().await?;
        // Read once here and injected, so no limiter consults the environment per request.
        let rate_limits = rate_limit::RateLimits::at_boot(
            std::env::var_os(rate_limit::DEV_DISABLE_RATE_LIMITS_ENV).as_deref(),
        );
        let book_requests =
            std::env::var(backend::BOOK_REQUESTS_ENV).is_ok_and(|v| rate_limit::is_truthy(&v));
        if book_requests {
            tracing::info!(target: "omnibus::startup", "{} is set; book requests are on", backend::BOOK_REQUESTS_ENV);
        }
        let state = backend::AppState::new(pool.clone())
            .with_rate_limits(rate_limits)
            .with_book_requests(book_requests)
            .with_public_origins(auth::csrf::allowed_origins().unwrap_or_default());
        let worker: Arc<Worker> = state.worker().clone();

        kick_recovery_scans(&pool, &worker).await;
        // A map left running by the last process goes back to the queue; the
        // queue then finishes only what an admin already asked for.
        if let Err(e) = worker.omnisync_boot().await {
            tracing::warn!(error = %e, "omnisync queue resume failed");
        }
        spawn_session_pruner(pool.clone());
        spawn_periodic_scan(pool.clone(), worker.clone());
        if book_requests {
            spawn_request_poller(pool.clone(), worker.clone(), state.request_kick().clone());
        }
        spawn_annotation_cfi_backfill(pool.clone());
        spawn_annotation_downsync(pool.clone(), worker.clone());
        spawn_notification_drain(pool.clone());

        let router = build_router(state, pool, worker, port);
        Ok(apply_security_headers(router))
    }

    /// Capture process-start timestamp + repo root before any request can race
    /// the first `/api/_health` probe. Lazy init from the first request would
    /// label the build_id seconds-after-boot, which is misleading for the
    /// rebuild-detection use case.
    fn init_boot_metadata() {
        backend::init_build_id();
        // scripts/dev-server-up.sh uses repo_root to distinguish "my
        // workspace's server" from a sibling workspace's server bound to the
        // port I want.
        backend::init_repo_root();
        // Read OMNIBUS_VERSION once at boot so /api/_health's `version`
        // field reflects the process's own launch env, not a value that
        // could drift if something mutated the env var mid-run (#1055).
        backend::init_app_version();
    }

    /// Log a WARN if `OMNIBUS_TRUST_FORWARDED_FOR` is enabled (required only behind a trusted
    /// reverse proxy, dangerous otherwise), and a one-time WARN each if no Prometheus scrape
    /// token is configured (`/metrics` 404s), kepubify is missing (Kobo downloads fall back
    /// to plain EPUB), or Calibre's `ebook-convert` is missing (conversion stays disabled).
    /// All are optional, so none blocks the boot.
    fn log_startup_warnings() {
        if rate_limit::trust_forwarded_for() {
            tracing::warn!(
                target: "omnibus::startup",
                "OMNIBUS_TRUST_FORWARDED_FOR is enabled \u{2014} ensure a trusted reverse proxy is in front."
            );
        }
        metrics::warn_if_disabled();
        omnibus_db::kepub::warn_if_unavailable();
        omnibus_db::convert::warn_if_unavailable();
    }

    /// Open the SQLite pool, run migrations, seed env-driven settings, then
    /// apply the boot-time admin / dev-user hooks.
    async fn init_database() -> anyhow::Result<SqlitePool> {
        let database_url = std::env::var("DATABASE_URL")
            .unwrap_or_else(|_| "sqlite://omnibus.db?mode=rwc".to_string());

        let pool = omnibus_db::init_db(&database_url).await?;
        omnibus_db::seed_settings_from_env(&pool).await?;
        // Seed the F3.3 Hardcover key from HARDCOVER_API_KEY only when none is
        // saved (settings wins; env is the out-of-the-box fallback).
        omnibus_db::seed_hardcover_key_from_env(&pool).await?;
        // Seed the Google Books key from GOOGLE_BOOKS_API_KEY only when none is
        // saved (settings wins; env is the out-of-the-box fallback).
        omnibus_db::seed_google_books_key_from_env(&pool).await?;
        // Seed the F4.3 SMTP config from SMTP_* only when no host is saved
        // (settings wins; env is the out-of-the-box fallback).
        omnibus_db::seed_smtp_from_env(&pool).await?;
        // Seed the Calibre ebook-convert path from OMNIBUS_EBOOK_CONVERT_PATH
        // only when none is saved (settings wins; env is the fallback).
        omnibus_db::seed_ebook_convert_path_from_env(&pool).await?;
        // Seed the public server URL from OMNIBUS_PUBLIC_URL only when none is
        // saved; an invalid value is logged and skipped, never fatal.
        omnibus_db::seed_public_url_from_env(&pool).await?;

        // Recovery hook: promote the named user to admin if
        // OMNIBUS_INITIAL_ADMIN is set. No-op otherwise. Logs on
        // promotion so the action is auditable.
        auth::boot::apply_initial_admin(&pool).await?;

        // Dev convenience: create OMNIBUS_DEV_SEED_USER if set and the
        // user doesn't yet exist. Sourced from `.env` (gitignored) via
        // the flake.nix shellHook — production never sets it. Logs on
        // seed so any stray prod-env occurrence is loud.
        auth::boot::seed_dev_user(&pool).await?;

        Ok(pool)
    }

    /// Kick off a reindex through the shared worker if the index is empty or stale. The first
    /// user request reads whatever is in the DB; the refresh flows in next load. Read errors
    /// count as "stale" so a malformed timestamp can't suppress the recovery scan. A library
    /// not due a scan still gets the word-count and fingerprint backfills posted (no-ops once every
    /// EPUB is filled), as that is how a migration adding a derived column reaches a running install.
    async fn kick_recovery_scans(pool: &SqlitePool, worker: &Arc<Worker>) {
        if let Ok(settings) = omnibus_db::get_settings(pool).await {
            if let Some(path) = settings.ebook_library_path {
                let stale = indexer::is_stale(pool, &path).await.unwrap_or(true);
                if stale {
                    worker.post(Task::Scan { library_path: path });
                } else {
                    worker.post(Task::BackfillWordCounts {
                        library_path: path.clone(),
                    });
                    worker.post(Task::BackfillPartialMd5 { library_path: path });
                }
            }
            if let Some(path) = settings.audiobook_library_path {
                let stale = indexer::is_stale(pool, &path).await.unwrap_or(true);
                if stale {
                    worker.post(Task::ScanAudiobooks { library_path: path });
                }
            }
        }
    }

    /// Spawn a daily background task that prunes sessions which can never
    /// authenticate again (revoked, absolute-expired, or idle-expired). The
    /// first interval tick fires immediately, so this also runs at boot.
    fn spawn_session_pruner(pool: SqlitePool) {
        tokio::spawn(async move {
            let mut interval = tokio::time::interval(std::time::Duration::from_secs(24 * 60 * 60));
            loop {
                interval.tick().await;
                match omnibus_db::auth::prune_expired_sessions(&pool).await {
                    Ok(n) if n > 0 => {
                        tracing::info!(pruned = n, "pruned expired/revoked/idle sessions");
                    }
                    Ok(_) => {}
                    Err(e) => {
                        tracing::warn!(error = %e, "session prune failed");
                    }
                }
            }
        });
    }

    /// Spawn the one-shot boot repair for Kobo-synced annotations that have
    /// no derived CFI yet (kepub cache absent at ingest time, or rows from
    /// before derivation existed). Cheap once caught up: the candidate query
    /// returns nothing and the task exits.
    fn spawn_annotation_cfi_backfill(pool: SqlitePool) {
        tokio::spawn(async move {
            match omnibus_db::annotations::backfill_kobo_annotation_cfis(&pool).await {
                Ok(stats) if stats.derived > 0 || stats.unresolved > 0 => {
                    tracing::info!(
                        derived = stats.derived,
                        unresolved = stats.unresolved,
                        "kobo annotation CFI backfill finished"
                    );
                }
                Ok(_) => {}
                Err(e) => {
                    tracing::warn!(error = %e, "kobo annotation CFI backfill failed");
                }
            }
        });
    }

    /// Spawn the boot-time Web→Kobo annotation materialization: the retry for rows whose
    /// kepub cache was absent (or whose text had diverged) when written, and the backlog pass
    /// for highlights that predate down-sync. Mirrors `spawn_annotation_cfi_backfill`: cheap
    /// once caught up. Takes the worker so a backlog stranded by a cold KEPUB cache can request
    /// the conversions that unstick it; each re-runs this book's pass on completion.
    fn spawn_annotation_downsync(pool: SqlitePool, worker: Arc<Worker>) {
        tokio::spawn(async move {
            match omnibus_db::annotations::downsync_all_kobo_annotations(&pool, Some(&worker)).await
            {
                Ok(stats) if stats.derived > 0 || stats.unresolved > 0 => {
                    tracing::info!(
                        derived = stats.derived,
                        unresolved = stats.unresolved,
                        "kobo annotation downsync finished"
                    );
                }
                Ok(_) => {}
                Err(e) => {
                    tracing::warn!(error = %e, "kobo annotation downsync failed");
                }
            }
        });
    }

    /// Spawn the configurable periodic library rescan. Mirrors `spawn_session_pruner`'s
    /// loop-forever shape, but `periodic_scan_tick` re-reads `scan_interval_hours` every
    /// iteration and reports how long to sleep next, so a settings change (including
    /// disabling it) takes effect on the next tick and the first tick fires immediately.
    fn spawn_periodic_scan(pool: SqlitePool, worker: Arc<Worker>) {
        tokio::spawn(async move {
            loop {
                let wait = omnibus_db::worker::periodic_scan_tick(&pool, &worker).await;
                tokio::time::sleep(wait).await;
            }
        });
    }

    /// Spawn the book-request poller, which follows downloads in the client and adds finished ones to the library. It waits as long
    /// as `poll_tick` says, or less when `kick` wakes it; it starts only with book requests on.
    fn spawn_request_poller(pool: SqlitePool, worker: Arc<Worker>, kick: Arc<tokio::sync::Notify>) {
        tokio::spawn(async move {
            let mut failing_since = None;
            loop {
                let wait =
                    omnibus_db::requests::poller::poll_tick(&pool, &worker, &mut failing_since)
                        .await;
                tokio::select! {
                    () = tokio::time::sleep(wait) => {}
                    () = kick.notified() => {}
                }
            }
        });
    }

    /// Spawn the loop that sends queued notifications to their connections. Always on, as
    /// connections are general; it waits as long as `drain_tick` says, or less when a newly
    /// queued notification kicks it. Without an HTTP client nothing could be sent, so the
    /// loop is not started and the queue keeps until a restart that has one.
    fn spawn_notification_drain(pool: SqlitePool) {
        let client = match omnibus_db::notify::http_client() {
            Ok(client) => client,
            Err(error) => {
                tracing::error!(%error, "build the notification HTTP client; notifications stay queued");
                return;
            }
        };
        tokio::spawn(async move {
            let mut last_prune = None;
            loop {
                let wait = omnibus_db::notify::drain_tick(&pool, &client, &mut last_prune).await;
                tokio::select! {
                    () = tokio::time::sleep(wait) => {}
                    () = omnibus_db::notify::kicked() => {}
                }
            }
        });
    }

    /// The per-IP auth rate limiter `build_router` wires onto the auth route
    /// surface, bundled so the constructor and the merge step each take one
    /// named argument.
    struct RouterLimiters {
        auth: Arc<rate_limit::RateLimiter>,
        /// Prefix-scope the auth limiter to credential-handling endpoints only.
        /// `/api/auth/me` is an authenticated read of the caller's own row with no brute-force
        /// surface, so sharing `/login`'s 10-req/60s bucket would throttle legitimate UI
        /// rendering (and parallel Playwright workers on one loopback IP). Logout stays
        /// limited, as a stolen token could otherwise be used to DoS revoke endpoints.
        auth_prefixes: Arc<Vec<&'static str>>,
    }

    fn build_router_limiters(limits: rate_limit::RateLimits) -> RouterLimiters {
        RouterLimiters {
            auth: Arc::new(rate_limit::RateLimiter::new().with_limits(limits)),
            auth_prefixes: Arc::new(vec![
                "/api/auth/login",
                "/api/auth/register",
                "/api/auth/logout",
                "/api/auth/password",
                "/api/auth/account",
            ]),
        }
    }

    /// Merge every remaining route surface onto `router` (the metrics base): Kobo
    /// wireless sync + Reading Services, OPDS, MCP, and auth (with its own
    /// credential-handling rate limit layered on just that surface), all
    /// under the request timeout — then REST `/api/*`, which carries its own.
    fn merge_route_surfaces(
        router: Router,
        state: backend::AppState,
        limiters: &RouterLimiters,
        port: u16,
    ) -> Router {
        router
            // Native Kobo wireless sync. Sits outside the `/api/*` auth gate
            // (require_auth passes through non-`/api/` paths); each route
            // authenticates via its path token internally.
            .merge(backend::kobo_router(state.clone()))
            // KOReader plugin device routes; same gate-exempt shape, Bearer device token.
            .merge(backend::koreader_router(state.clone()))
            // Stock KOReader's progress sync (kosync protocol); same gate-exempt shape,
            // authenticated by a generated password's MD5 in x-auth-key.
            .merge(backend::kosync_router(state.clone()))
            // Kobo Reading Services (annotations, #1278). Lives under /api/v3
            // at the bare origin — require_auth exempts those paths; each
            // route authenticates via the x-kobo-deviceid header internally.
            .merge(backend::reading_services_router(state.clone()))
            // OPDS 1.2 Atom catalog (#930) for third-party e-reader clients
            // (KOReader and similar). Lives at `/opds/*`, not `/api/*`, so
            // `require_auth` below doesn't gate it structurally — each
            // handler instead takes `AuthUser` directly, which 401s an
            // unauthenticated request the same way an `/api/*` route does.
            .merge(backend::opds_router(state.clone()))
            // Public review pages (`/share/reviews/{token}`): outside `/api/*`, so
            // `require_auth` passes them through; the token is the only credential,
            // and the router carries its own per-IP limit.
            .merge(backend::share_router(state.clone()))
            // Hosted MCP endpoint (#2314). Also outside `/api/*` — the
            // handler gates itself on the admin `mcp_enabled` setting (404
            // when off) and authenticates the bearer per request; its tool
            // calls loop back into this same server's REST surface at the
            // bound port, so every permission gate stays enforced there.
            .merge(omnibus::mcp_http::mcp_router(
                state.clone(),
                format!("http://127.0.0.1:{port}"),
            ))
            .merge(
                auth::auth_router(state.clone()).layer(axum::middleware::from_fn_with_state(
                    (limiters.auth.clone(), limiters.auth_prefixes.clone()),
                    rate_limit::rate_limit_paths,
                )),
            )
            // Route-level, so it covers only the surfaces merged so far. The
            // REST router is merged after it because it applies the same
            // timeout itself, minus the book uploads — whose body alone can
            // take minutes to arrive.
            .layer(backend::request_timeout_layer())
            .merge(backend::rest_router(state))
    }

    /// Assemble the full Axum router: the route surfaces (each under the request timeout, see
    /// `merge_route_surfaces`), the React client as the fallback for every other path, then
    /// the auth / origin-check / extensions / body-limit middleware stack. Returns the router;
    /// security headers and the trace layer are added by `apply_security_headers`.
    fn build_router(
        state: backend::AppState,
        pool: SqlitePool,
        worker: Arc<Worker>,
        port: u16,
    ) -> Router {
        let limiters = build_router_limiters(state.rate_limits());
        // Prometheus HTTP metrics: middleware + `/metrics` scrape route. The
        // layer goes on outermost (see below); the route merges in here.
        let (prometheus_layer, metrics_route) = metrics::layer_and_route();

        let react_dir = backend::react_dir(std::env::var_os(backend::REACT_DIR_ENV));
        match &react_dir {
            Some(dir) => tracing::info!(dir = %dir.display(), "serving the React client at /"),
            None => tracing::warn!(
                target: "omnibus::startup",
                "{} is unset; only the API is served", backend::REACT_DIR_ENV
            ),
        }
        let surfaces = merge_route_surfaces(metrics_route, state.clone(), &limiters, port)
            .merge(backend::react_ui_router(react_dir));

        surfaces
            // Apply require_auth and origin_check at the top level so
            // every cookie-authed /api/* request — not just /api/auth/* —
            // is origin-checked. Bearer requests and safe methods are
            // exempt inside origin_check; non-cookie requests short-circuit
            // there too, so the client's files pass through unchanged.
            .layer(axum::middleware::from_fn_with_state(
                state,
                auth::require_auth,
            ))
            .layer(axum::middleware::from_fn(auth::origin_check))
            .layer(Extension(pool))
            .layer(Extension(worker))
            // Global 1 MiB body cap. Routes that legitimately need larger
            // payloads (e.g. `POST /api/ebooks/{id}/cover`) layer their own
            // `DefaultBodyLimit::max(...)` closer to the handler, which takes
            // precedence over this outer cap. The request timeout is not
            // here but route-level, in `merge_route_surfaces`, because the
            // book uploads must stay outside it.
            .layer(axum::extract::DefaultBodyLimit::max(1024 * 1024))
            // Outermost app layer so the histograms observe every request
            // (including the 408/413 short-circuits from the guards above).
            .layer(prometheus_layer)
    }

    /// Layer global HTTP security response headers onto `router`, plus the optional HSTS
    /// layer (only when secure cookies are enabled) and the outermost trace layer. Placed
    /// outside the timeout/body-limit guards but inside the trace layer so headers attach
    /// to every response, including the 408/413 short-circuits those guards emit.
    fn apply_security_headers(router: Router) -> Router {
        let secure_cookies = auth::handlers::parse_secure_cookies(
            std::env::var("OMNIBUS_SECURE_COOKIES").ok().as_deref(),
        );
        let mut router = router;
        for layer in security_headers::baseline_layers() {
            router = router.layer(layer);
        }
        if let Some(layer) = security_headers::hsts_layer(secure_cookies) {
            router = router.layer(layer);
        }
        // The request trace layer last so it is outermost and observes every
        // response — including 408/413 short-circuits from the timeout and
        // body-limit guards above. What it records, and what it deliberately
        // never does (the query string), is `request_log`'s contract.
        router.layer(request_log::layer())
    }

    #[cfg(test)]
    mod tests;
}
