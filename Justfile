# Launch the dev multiplexer with Zellij. Server tab auto-starts; the
# react/ios/playwright tabs are preloaded with their
# commands suspended — press Enter in the pane to start them.
# The server pane runs scripts/dev-serve-fg.sh, which picks a free port in
# this worktree's window, so `just serve` in two worktrees never collides.
serve:
    zellij --layout .zellij/layout.kdl

# Launch the dev multiplexer with process-compose. Server process auto-starts;
# react/ios/playwright are disabled by default — select
# one in the TUI and press F7 to start. Same per-worktree port resolution
# as `just serve`.
serve-pc:
    process-compose up

# The React client's hot-reloading dev server (frontend-js/) on its own port,
# proxying /api to this worktree's server — run it beside `just serve` or
# `just dev-up`; the `react` pane runs the same script.
react:
    nix develop .#web --command scripts/react-dev-fg.sh

# Idempotent dev-server ensure-running. Probes /api/_health for THIS
# workspace's server (identity-checked via repo_root); reuses if healthy,
# starts a fresh daemonized `cargo run -p omnibus` if missing, serving the
# React build (rebuilt when stale) at `/`. Port-walks $PORT..$PORT+9
# ($PORT is the worktree's own window base — 3000 for the main checkout,
# hash-derived in 3010..3900 for any other worktree; see flake.nix).
# Emits one parseable line on stdout:
#     OMNIBUS_DEV_READY port=<n> repo_root=<path> build_id=<n> action=<reuse|started> pid=<n>
# Use `source .claude/runtime/env.sh` afterwards to pick up OMNIBUS_PORT
# and PLAYWRIGHT_BASE_URL for follow-on commands (Playwright, preview).
dev-up:
    scripts/with-dev-env.sh web scripts/dev-server-up.sh

# Peek at THIS workspace's dev server without mutating anything.
# Exit 0 + emit OMNIBUS_DEV_READY when healthy; exit 1 if no server is
# running for this workspace; exit 2 if a server is bound but unhealthy
# (still compiling, or hung — try `just dev-bounce`).
dev-status:
    scripts/dev-server-status.sh

# Stop THIS workspace's dev server. Identity-checked: refuses to kill a
# PID whose /api/_health reports a different repo_root. Use after a long
# session or when you want to free the port entirely.
dev-down:
    scripts/dev-server-down.sh

# Drop the cached Nix dev-env captured by scripts/with-dev-env.sh. Use if a
# `nix store gc` or a weird env issue makes `just dev-up`/`lint`/`test`
# misbehave; the next run repopulates from a fresh `nix print-dev-env`.
env-clear:
    rm -rf .claude/runtime/nix-env-cache

# Restart THIS workspace's dev server cleanly. Use after a Rust change (the
# server doesn't rebuild itself), after adding a sqlx migration (it runs its
# migrations at startup), or when `dev-status` exits 2.
dev-bounce:
    scripts/with-dev-env.sh web scripts/dev-server-bounce.sh

# Run a mock Kobo e-reader in a terminal UI against any Omnibus instance: it asks
# for the device's sync URL (Settings > Devices), or take `--sync-url URL`.
# `--local` follows this worktree's dev server instead (run `just dev-up` first) and
# auto-wires the "Mock Kobo" device with $OMNIBUS_DEV_SEED_USER. s syncs, r resets,
# u/t edit the URL/token, w wires a token, q quits. The control API runs on a free
# loopback port the header shows. Every launch starts as a new device on a scratch
# state removed on exit; `--state PATH` keeps one (docs/kobo.md).
[positional-arguments]
kobo *args:
    scripts/with-dev-env.sh default cargo run -q -p omnibus-mock-kobo -- tui "$@"

# Run the fake Prowlarr and download clients (qBittorrent, Transmission, SABnzbd, NZBGet)
# and a fake ntfy on one loopback port, so book requests and their notifications can be
# made without real services. `--local` points this worktree's dev server at it, an ntfy
# notification connection included (run `just dev-up` with
# OMNIBUS_BOOK_REQUESTS=1 first) and refuses to replace a connection that is not a
# previous mock wiring, and refuses to run while a library sits in a checkout's
# test_data/; `--client` picks which download client (docs/mock-requests.md). Needs `just fixtures` for the
# audiobook payload.
[positional-arguments]
mock-requests *args: fixtures
    scripts/with-dev-env.sh default cargo run -q -p omnibus-mock-requests -- "$@"

# Interactive KOReader in a browser tab (Docker), syncing with any Omnibus instance:
# it asks for the plugin zip from the instance's Settings (or `--plugin PATH`), which
# alone carries the server and device. `--local` follows this worktree's dev server
# (run `just dev-up` first) and seeds its OPDS catalog and Progress sync. It runs
# where you ran it, so a relative --plugin path is yours. Ctrl-C stops it; every
# launch starts from a fresh home removed on exit (docs/koreader.md).
[no-cd]
[positional-arguments]
koreader *args:
    "{{justfile_directory()}}/scripts/with-dev-env.sh" default "{{justfile_directory()}}/scripts/koreader-dev.sh" "$@"

# Ensure the public-domain test fixtures are present (one-time ~171 MB
# download from the fixtures-vN release asset, then an instant no-op).
# Runs outside the nix shell on purpose — curl + tar only. Auto-run by
# `just test`; Playwright's globalSetup fails loudly if they're missing.
fixtures:
    scripts/fetch-fixtures.sh

# The optional full Omnisync fixture (all 10 Jekyll & Hyde files plus Whisper
# references, ~77 MB) into test_data/omnisync/full/. Not part of `fixtures`;
# prints the set's directory.
fixtures-omnisync-full:
    scripts/fetch-omnisync-full.sh

# The Omnisync speech model bundle (omnisync-model-v1) into
# .omnisync-model/omnisync-model-v1, or the directory given, each file checked
# against the bundle's manifest. A no-op once it is there; prints the directory.
omnisync-model *dest:
    scripts/fetch-omnisync-model.sh {{dest}}

# Prove the Omnisync aligner against the real speech model: the real-model
# tests on the short fixture, the whole Jekyll & Hyde book scored against
# Whisper's word times (the accuracy floors and the prototype's numbers), and
# a wrong pair that must fail on coverage. Fetches the model and fixtures.
# The #[ignore]d real-model tests run only here. THREADS overrides 4.
omnisync-eval:
    "{{justfile_directory()}}/scripts/with-dev-env.sh" default "{{justfile_directory()}}/scripts/omnisync-eval.sh"

# Prove Omnisync end to end over REST with the real aligner: a scratch server
# whose library is the full Jekyll & Hyde fixture generates a map, then resumed
# positions are checked both ways against Whisper's word times, and again
# after the map is removed. About two minutes once built.
omnisync-smoke:
    "{{justfile_directory()}}/scripts/with-dev-env.sh" default "{{justfile_directory()}}/scripts/omnisync-smoke.sh"

# Unit tests for the agentic-exploration tooling (scripts/explore): the audit,
# the report, the sampler and the journal readers. Stdlib unittest on the
# system python3 — no nix shell, no pytest, a few seconds — so it hangs off
# `test` rather than living as a lane nobody remembers to run.
explore-test:
    cd scripts/explore && python3 -m unittest audit_lib.tests && python3 -m unittest discover -s tests -p 'test_*.py'

# Print one directory's module map, built on demand from each file's own `//!`
# doc (a Swift file's header comment), e.g. `just modules db/src`. Nothing is
# committed, so the map cannot drift from the code.
modules dir:
    @python3 scripts/module_map.py {{dir}}

# Unit tests for scripts/module_map.py. Stdlib unittest, like explore-test.
module-map-test:
    python3 scripts/tests/module-map.test.py

# Rewrite the docs pages' shared chrome (head, header, contents bar, pager,
# footer) from site/docs-nav.json, after adding, renaming or reordering a page.
# `--create-missing` stubs a page the nav names but disk lacks.
[positional-arguments]
site-docs *args:
    python3 scripts/site_docs.py stamp "$@"

# Check the docs pages: chrome current, every page in the nav, every relative
# link and #anchor resolving. CI runs this before publishing the site.
site-docs-check:
    python3 scripts/site_docs.py check

# Unit tests for scripts/site_docs.py. Stdlib unittest, like explore-test.
site-docs-test:
    python3 scripts/tests/site-docs.test.py

# Tests for the /specs site: scripts/site_specs.py (stdlib unittest) and the
# renderer in site/src/specs/ (node --test, through the web shell for Node).
site-specs-test:
    python3 scripts/tests/site-specs.test.py
    scripts/with-dev-env.sh web node --test scripts/tests/site-specs.test.mjs

# Build the site with /specs into a temp dir and serve it on a free loopback
# port, 404.html and the /omnibus/ project prefix included, as GitHub Pages
# does. `--port N` pins the port; `--openspec DIR` previews another tree, e.g.
# scripts/tests/fixtures/openspec.
[positional-arguments]
site-preview *args:
    python3 scripts/site_specs.py preview "$@"

# Unit tests for scripts/koreader_report.py (the KOReader lane's PASS/FAIL
# report). Stdlib unittest, like explore-test.
koreader-report-test:
    python3 scripts/tests/koreader-report.test.py

# Unit tests for the KOReader plugin's sync logic (koreader/omnibus.koplugin/omnibussync.lua),
# under plain luajit; main.lua is proven by the KOReader lane.
koreader-plugin-test:
    luajit koreader/tests/omnibussync.test.lua

# Regression tests for scripts/lib/scratch-server.sh's scratch-dir ownership.
# Plain bash with stubbed I/O, like dev-port-choose-port.test.sh.
scratch-server-test:
    bash scripts/tests/scratch-server-make-scratch-dir.test.sh

# Tests for the readable failures `just koreader` prints before it builds
# anything. Plain bash with stubbed I/O, like scratch-server-test.
koreader-dev-test:
    bash scripts/tests/koreader-dev-preflight.test.sh

# Unit tests for scripts/koreader_home.py (linking a new KOReader home to the
# dev server). Stdlib unittest against a fake server, like explore-test.
koreader-home-test:
    python3 scripts/tests/koreader-home.test.py

# Tests that dev-down and dev-up's failure path stop the dev server's whole
# process tree. Plain bash against stand-in trees, like scratch-server-test.
dev-server-down-test:
    bash scripts/tests/dev-server-down.test.sh

# Tests that dev-up's React build never leaves the running server without a
# client. Plain bash with a stubbed `pnpm`, like dev-server-down-test.
dev-react-build-test:
    bash scripts/tests/dev-react-build.test.sh

# Tests that scripts/lib/ios-sim.sh picks a plain iOS runtime beside a
# device-specific one, and that scripts/ios-pose.sh folds and rotates each kind
# of iPhone the way it listens. Plain bash with a stubbed `xcrun`, like
# dev-react-build-test.
ios-sim-test:
    bash scripts/tests/ios-sim-ensure.test.sh
    bash scripts/tests/ios-pose.test.sh

# Tests that scripts/xccov-to-lcov.sh emits one sorted lcov record per app
# source. Plain bash with a stubbed `xcrun`, like ios-sim-test.
xccov-lcov-test:
    bash scripts/tests/xccov-to-lcov.test.sh

# Tests for scripts/check-migration-numbers.sh against throwaway git repos.
# Plain bash, like dev-react-build-test.
migration-numbers-test:
    bash scripts/tests/check-migration-numbers.test.sh

# Fail when a migration this branch adds is numbered at or below the highest on
# origin/main, before CI's UNIQUE-version failure would.
migration-numbers:
    scripts/check-migration-numbers.sh

# Run every unit/integration suite: the Rust matrix first, then the script
# suites. Rust leads so a failing script suite can't stop the recipe
# before the cargo results are in.
test: test-rust explore-test module-map-test site-docs-test site-specs-test koreader-report-test koreader-plugin-test scratch-server-test koreader-dev-test koreader-home-test dev-server-down-test dev-react-build-test ios-sim-test xccov-lcov-test migration-numbers-test

# The Rust half of `just test`: every crate via cargo-nextest (the same runner
# CI uses, so local and CI results match; no doctests in the tree, which is all
# nextest can't run). Each crate is named, so a failure says which one, and
# because a bare run covers only default-members (server, shared).
# Self-wraps in the slim nix shell so it works from a bare checkout too.
test-rust: fixtures
    scripts/with-dev-env.sh default bash -ec '\
        cargo nextest run -p omnibus-db && \
        cargo nextest run -p omnibus && \
        cargo nextest run -p omnibus-shared && \
        cargo nextest run -p omnibus-mcp && \
        cargo nextest run -p omnibus-mock-kobo && \
        cargo nextest run -p omnibus-mock-requests && \
        cargo nextest run -p omnisync'

# Line/region coverage over the same crates as `just test`, via
# cargo-llvm-cov driving cargo-nextest (matches the CI `test` job). Each crate
# runs under `--no-report` to accumulate profraw, then a single `report` merges
# every run into one number. `clean` first drops stale profiles from a previous
# run. Writes lcov.info (Codecov / CI) and prints the per-file summary.
# Self-wraps in the slim nix shell.
coverage: fixtures
    scripts/with-dev-env.sh default bash -ec '\
        cargo llvm-cov clean --workspace && \
        cargo llvm-cov nextest --no-report -p omnibus-db && \
        cargo llvm-cov nextest --no-report -p omnibus && \
        cargo llvm-cov nextest --no-report -p omnibus-shared && \
        cargo llvm-cov nextest --no-report -p omnibus-mcp && \
        cargo llvm-cov nextest --no-report -p omnibus-mock-kobo && \
        cargo llvm-cov nextest --no-report -p omnibus-mock-requests && \
        cargo llvm-cov nextest --no-report -p omnisync && \
        cargo llvm-cov report --lcov --output-path lcov.info && \
        cargo llvm-cov report'

# Same coverage run as `just coverage`, but emit a browsable HTML report
# (under $CARGO_TARGET_DIR/llvm-cov/html) instead of lcov — for local
# per-line drill-down. `--open` launches it in a browser.
coverage-html: fixtures
    scripts/with-dev-env.sh default bash -ec '\
        cargo llvm-cov clean --workspace && \
        cargo llvm-cov nextest --no-report -p omnibus-db && \
        cargo llvm-cov nextest --no-report -p omnibus && \
        cargo llvm-cov nextest --no-report -p omnibus-shared && \
        cargo llvm-cov nextest --no-report -p omnibus-mcp && \
        cargo llvm-cov nextest --no-report -p omnibus-mock-kobo && \
        cargo llvm-cov nextest --no-report -p omnibus-mock-requests && \
        cargo llvm-cov nextest --no-report -p omnisync && \
        cargo llvm-cov report --html --open'

# Structural CSS lint — stylelint over the React client's stylesheets, scoped to
# parse / structural errors (unclosed rules, misplaced @import, a selector
# declared twice in one stylesheet), not style.
# An unclosed `}` silently reparents later rules under CSS nesting, so a
# missing brace must fail the build. stylelint is Nix-pinned in slimPackages.
lint-css:
    scripts/with-dev-env.sh default stylelint 'frontend-js/{src,public}/**/*.css'

# TypeScript lint + format-check + typecheck for the Playwright project.
# Biome (formatter + linter, config in ui_tests/playwright/biome.json) is the
# single source of truth, pinned as a pnpm devDependency; `tsc --noEmit` runs
# the TypeScript 7 compiler. Runs in `.#e2e` (which carries pnpm) and installs
# the frozen lockfile first so the toolchain matches CI. Separate from the
# slim `just lint` so daily cargo work doesn't pull the node toolchain.
lint-ts:
    scripts/with-dev-env.sh e2e bash -ec '\
        cd ui_tests/playwright && \
        pnpm install --frozen-lockfile && \
        pnpm exec biome check . && \
        pnpm exec tsc --noEmit'

# Run Playwright the way CI does (scripts/e2e-ci.sh): build the server and the
# React client, start the server on a scratch DB and a free port in this
# worktree's window serving React at `/`, run the specs against it, and tear the
# server down. Never touches the dev server or its DB. Args pass through to
# `playwright test`, so specs are relative to ui_tests/playwright:
# `just e2e-ci tests/flows/landing.spec.ts`.
# OMNIBUS_E2E_RELEASE=1 builds `--release` like CI (slower to build).
[positional-arguments]
e2e-ci *specs: fixtures
    scripts/with-dev-env.sh e2e scripts/e2e-ci.sh "$@"

# Run the KOReader E2E lane (scripts/koreader-e2e.sh): a scratch server with
# the two generated fixture EPUBs, and a real KOReader in Docker browsing,
# searching, downloading and opening over OPDS. Prints PASS/FAIL per scenario;
# keeps the scratch dir on failure (docs/koreader.md). Linux + docker only.
koreader-e2e:
    scripts/with-dev-env.sh web scripts/koreader-e2e.sh

# Regenerate openapi/openapi.json, the REST API contract, from the handlers'
# `#[utoipa::path]` annotations. A test fails while the committed file is stale,
# so run this after changing a route or a wire type in shared/, and commit the result.
openapi-gen:
    scripts/with-dev-env.sh default bash -ec '\
        tmp=$(mktemp) && \
        cargo run -q -p omnibus --example openapi > "$tmp" && \
        mv "$tmp" openapi/openapi.json'

# Regenerate the spec, then browse it as an API reference on a local port
# (python3's http.server; Ctrl-C stops it). Nothing is served by Omnibus itself.
openapi: openapi-gen
    python3 scripts/openapi-view.py

# Format check + clippy, including the crates a bare `cargo clippy`
# (default-members) misses. `-D warnings` on every invocation mirrors CI's
# clippy job (.github/workflows/rust.yml) so a clean local run can't go on to
# fail in CI. Depends on `lint-css` so the CSS structural guard rides the same
# gate as fmt/clippy.
lint: lint-css migration-numbers
    scripts/with-dev-env.sh default bash -ec '\
        cargo fmt --check && \
        cargo clippy --all-targets -- -D warnings && \
        cargo clippy -p omnibus-mcp --all-targets -- -D warnings && \
        cargo clippy -p omnibus-mock-kobo --all-targets -- -D warnings && \
        cargo clippy -p omnibus-mock-requests --all-targets -- -D warnings && \
        cargo clippy -p omnisync --all-targets -- -D warnings'

# Lint then test — the pre-push gate referenced by rule 99.
check: lint test

# --- Native SwiftUI app (omnibus-ios/, scheme `omnibus`). xcodebuild + simctl
# are system Xcode, so none of these wrap in a nix shell — the opposite: the
# `env -u LD -u CC -u CXX` prefixes strip the nix dev shell's toolchain exports
# (direnv loads them into every interactive shell), because xcodebuild adopts
# $LD as the linker driver and raw ld can't parse the clang-style args it then
# receives. Derived data lives under ~/.cache/omnibus-ios-derived/<worktree> —
# outside the repo, same philosophy as CARGO_TARGET_DIR.

# Compile check against a generic simulator destination — no booted device
# needed. Shares derived data with `ios-sim`, so a later sim run reuses it.
ios-build:
    env -u LD -u CC -u CXX xcodebuild build \
        -project omnibus-ios/omnibus.xcodeproj -scheme omnibus \
        -configuration Debug \
        -destination 'generic/platform=iOS Simulator' \
        -derivedDataPath "${OMNIBUS_IOS_DERIVED_DIR:-$HOME/.cache/omnibus-ios-derived/$(basename "$PWD")}"

# Unit tests (omnibusTests) via scripts/ios-test.sh — the exact invocation CI
# runs (.github/workflows/ios-tests.yml), so local and CI agree. Results land
# as .claude/runtime/ios-tests/<suite>.xcresult.
ios-test:
    env -u LD -u CC -u CXX scripts/ios-test.sh unit

# UI tests (omnibusUITests), same script/invocation as CI.
ios-test-ui:
    env -u LD -u CC -u CXX scripts/ios-test.sh ui

# Assert the app's DEBUG-only hooks — the simulated-offline switch and the
# UI-test launch arguments — are absent from a Release build.
ios-release-guard:
    env -u LD -u CC -u CXX scripts/ios-release-guard.sh

# Boot the newest iPhone simulator, build, install, and launch the native app.
# Prints this workspace's dev-server URL (from `just dev-up`'s env.sh) as a
# hint for the Connect screen. See scripts/ios-sim.sh.
ios-sim:
    scripts/ios-sim.sh

# Fold, open or rotate a booted simulator, or shoot its active screen — the
# iPhone Duo's pose without Device Hub. `just ios-pose -d <udid> open`,
# `rotate landscape-left`, `show`, `screenshot <file>`; see scripts/ios-pose.sh.
ios-pose *args:
    scripts/ios-pose.sh {{args}}
