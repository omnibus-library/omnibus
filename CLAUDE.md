# CLAUDE.md

Guidance for Claude Code when working in this repo. This file is an index — detailed rules and recipes live in [.claude/](.claude/).

Omnibus is a self-hosted ebook/audiobook library. Foundations and browse/discovery have shipped; reading/listening is in progress — the UI is a real library app (landing grid + table, EPUB reader, audiobook player, command-palette search, auth, author/series/tag discovery).

## Rules

Numbered rules in [.claude/rules/](.claude/rules/), applied in order. Follow them mechanically.

- [01-dev-environment.md](.claude/rules/01-dev-environment.md) — always work inside `nix develop`; env vars the shellHook sets.
- [02-error-handling.md](.claude/rules/02-error-handling.md) — `thiserror` for predictable failures, `anyhow` for unpredictable ones and handlers.
- [03-unit-testing.md](.claude/rules/03-unit-testing.md) — sibling `<mod>/tests.rs`, `test_support` per crate, happy + per-variant coverage.
- [04-playwright.md](.claude/rules/04-playwright.md) — full E2E conventions (selectors, fixtures, `expectMutation`, error paths).
- [04a-playwright-surfaces.md](.claude/rules/04a-playwright-surfaces.md) — per-surface selector gotchas: the screens whose obvious selector matches nothing.
- [04b-playwright-ios-glue.md](.claude/rules/04b-playwright-ios-glue.md) — the iOS reader glue's test lane: serving `omnibus-ios/omnibus/Reader/Web/` on a routed origin, driving the host's entry points, and what Chromium can't prove.
- [04c-playwright-filters.md](.claude/rules/04c-playwright-filters.md) — the library filter's test lane: the bar's popover, the landing lens and shelf page states, and the held-request technique.
- [04d-playwright-page-objects.md](.claude/rules/04d-playwright-page-objects.md) — page, component and request objects injected by fixtures: the layout, the rules, and one sign-in per worker.
- [04e-playwright-stats.md](.claude/rules/04e-playwright-stats.md) — the stats page's test lane: windowed vs standing figures, the goals link into Settings, household sharing and the reader picker.
- [05-rust-style.md](.claude/rules/05-rust-style.md) — Rust style guide: comments, function/file shape, errors, tests, mechanics. Long-form rationale in [docs/style-guide.md](docs/style-guide.md).
- [06-migrations.md](.claude/rules/06-migrations.md) — authoring SQL migrations: `NNNN_` naming, never-edit-applied, the `_norm` backfill pattern, testing against `sqlite::memory:`, and the dev-bounce step.
- [08-offline-writes.md](.claude/rules/08-offline-writes.md) — what the mutation outbox may queue: content state only, never configuration or commands; the four tests, and what each excludes.
- [09-content-validators.md](.claude/rules/09-content-validators.md) — the two content validators (response `ETag` vs wire etag), why they're derived rather than stored, and the three-valued comparison both offline clients sweep for.
- [09a-serving-validated-bytes.md](.claude/rules/09a-serving-validated-bytes.md) — the server half: strong entity-tags, the `serve_file`/`conditional` path every byte-serving endpoint takes, and why `ETag` and `Vary` travel together.
- [10-reader-calendar.md](.claude/rules/10-reader-calendar.md) — which calendar a figure is cut on: day boundaries take the asking client's offset (one per request), time-of-day takes the offset each session recorded; why the ledger stores a quarter-hour and never a day.
- [11-spoiler-boundary.md](.claude/rules/11-spoiler-boundary.md) — what a reader may be shown: the three-valued spoiler filter, why every figure rounds conservatively, and why the boundary reads stored columns rather than resolving a position.
- [12-loading-states.md](.claude/rules/12-loading-states.md) — every wait in the React client draws from `components/Loading/`: pick the `Loading` kind by the shape it fills, unknown is never shown as empty or forbidden, what runs before the app mounts, reduced motion for every animation.
- [13-openapi.md](.claude/rules/13-openapi.md) — the REST contract: wire types in `shared/`, `#[utoipa::path]` on every `/api/*` handler registered with `routes!`, docs written for API callers, and `just openapi-gen` after any route or wire-type change.
- `android-*.md` — symlinks to the Android client's path-scoped conventions in [clients/android/docs/conventions/](clients/android/docs/conventions/), so they load when an Android file is touched from the monorepo root; the index is in [clients/android/AGENTS.md](clients/android/AGENTS.md#conventions).
- [98-keep-skills-fresh.md](.claude/rules/98-keep-skills-fresh.md) — update skills when the code they reference changes.
- [99-end-of-session.md](.claude/rules/99-end-of-session.md) — end-of-session checklist (docs sync, fmt/clippy, coverage, line-count cap).

**Reviews:** every code review also applies [CODING_STANDARDS.md](CODING_STANDARDS.md), the judgement rules no linter or test can check.

**Design:** [DESIGN.md](DESIGN.md) is the web client's visual system — tokens, type, depth, components, do's and don'ts. Read it before any UI change; `.impeccable/design.json` is its machine-readable sidecar. [PRODUCT.md](PRODUCT.md) holds the product truth behind it (users, positioning, principles), and [omnibus-ios/PRODUCT.md](omnibus-ios/PRODUCT.md) adds what is specific to iOS.

**Line-count cap:** every file in `CLAUDE.md`, `AGENTS.md`, and `.claude/` stays under ~200 lines (the generated `openspec*` skills are exempt). Split by topic when it grows past that — enforced by rule 99.

**Path-scoped rules:** a topic rule opens with `paths:` frontmatter, so Claude Code loads it only once a matching file is touched; only 01, 02, 03, 05, 98 and 99 load every session. Give a new topic rule the same — Claude Code warns once the always-loaded instruction files pass 120k chars in total.

## Skills

Auto-discoverable skills in [.claude/skills/](.claude/skills/) — Claude Code loads each `SKILL.md` automatically, and each is invokable via `/<name>` (e.g. `/ui-validate`).

- [add-backend-route](.claude/skills/add-backend-route/SKILL.md) — adding an Axum page or API endpoint end-to-end.
- [agentic-exploration](.claude/skills/agentic-exploration/SKILL.md) — run the exploratory testing swarm against the persistent instance: snapshot, provision accounts, sample flows from [docs/qa/agentic_exploration/](docs/qa/agentic_exploration/start.md), fan out one agent per reader.
- [add-playwright-flow](.claude/skills/add-playwright-flow/SKILL.md) — adding a new E2E spec.
- [create-github-issue](.claude/skills/create-github-issue/SKILL.md) — filing GitHub issues in the omnibus house style: bracketed `[Scope]` title prefixes, a standard body template, consistent labels, and native sub-issue linking.
- [omnibus-figma](.claude/skills/omnibus-figma/SKILL.md) — house rules for the Omnibus Figma files through figma-console: frame names, status badges, proposal sections, audits, status reconciliation against main, and archiving a file or library.
- [ui-validate](.claude/skills/ui-validate/SKILL.md) — bring up a port-walking dev server, log in as the seeded admin, drive the browser, poll `/api/_health` for rebuild signal, and check the change against its flow doc.
- [kobo-validate](.claude/skills/kobo-validate/SKILL.md) — hands-on Kobo sync checks with `mock-kobo serve`'s control API, against a dev server or omnibus-test, cross-client interleavings included.
- [koreader-validate](.claude/skills/koreader-validate/SKILL.md) — hands-on KOReader sync checks with a real KOReader in Docker (`just koreader --local`, or `--plugin` against a remote server).
- [ios-validate](.claude/skills/ios-validate/SKILL.md) — screenshot tours of the native iOS app: a scratch server, a simulator per worktree, screens opened by DEBUG deep link.
- [openspec](.agents/skills/openspec/SKILL.md) and its `openspec-*` siblings — spec-driven planning: `/openspec-propose` writes a change's proposal, spec deltas, design and tasks under [openspec/](openspec/), `/openspec-apply-change` builds it, `/openspec-archive-change` folds it into `openspec/specs/`. Generated into `.agents/skills/` (where Codex reads them; `.claude/skills/` symlinks them) by the `openspec` CLI in the default shell — regenerate with `openspec update`, never hand-edit. Repo context and task rules live in [openspec/config.yaml](openspec/config.yaml).

### Browser tools

When you need to drive the running web app to verify a UI change, use **[`ui-validate`](.claude/skills/ui-validate/SKILL.md)**. It uses **Claude Preview** (`mcp__Claude_Preview__preview_*`) — each agent gets its own isolated headless Chromium, so parallel agents across workspaces never share a browser.

Do not use Chrome DevTools MCP or Claude in Chrome for routine agent verification — both share a single browser instance (one at a time), so they break down with parallel agents. Use `qa-browser` only when you explicitly want to watch the agent work in your real browser for a one-off session.

## Architecture

Seven-crate Cargo workspace: `shared/` (serde wire types), `db/` (data layer + indexer), `server/` (the `omnibus` axum binary: the REST router, the device-sync routes, and the React build served at `/` from `OMNIBUS_REACT_DIR`), `mcp/` (MCP tool layer speaking the `/api/*` REST surface — a stdio binary plus the library `server/` mounts at the hosted `/mcp` endpoint behind an admin toggle; out of default-members), `omnisync/` (the Omnisync aligner: word-level forced alignment of a book's text to its audio with ONNX Runtime, a library plus the `omnisync` binary the worker runs as a child process; out of default-members — see the Omnisync flow in [docs/architecture.md](docs/architecture.md)), `mock-kobo/` (a fake Kobo e-reader that syncs against the Kobo routes to reproduce firmware-side bugs; dev tooling, also out of default-members), `mock-requests/` (a fake Prowlarr plus fake qBittorrent, Transmission, SABnzbd, NZBGet and ntfy on one loopback port, so a book request and its notification run end to end without real services; dev tooling, also out of default-members — [docs/mock-requests.md](docs/mock-requests.md)).

The web client is `frontend-js/`, a React SPA (Vite + pnpm) whose API client is generated from the OpenAPI document; its own checks are biome, tsc and vitest (unit + Storybook), run by `frontend-js.yml`.

Alongside it, `omnibus-ios/` is a native SwiftUI client — an Xcode project, not a Cargo crate; `just ios-build` / `ios-test` / `ios-test-ui` / `ios-sim` wrap xcodebuild + simctl for it (no cargo target touches it). It speaks the same `/api/*` REST surface. `clients/android/` is the native Android client (Kotlin + Jetpack Compose, a Gradle project built with `./gradlew`), imported with its history; it keeps its own [AGENTS.md](clients/android/AGENTS.md) and its Android-only specs in `clients/android/openspec/`, while specs shared across clients live in the root `openspec/`. It has its own test workflow (`android-tests.yml`) and its own releases, tagged `android-vX.Y.Z` by release-please (`android-release.yml`); see [clients/android/README.md](clients/android/README.md).

`site/` is the marketing site served at <https://omnibus-library.github.io/omnibus/> — static HTML with no build step, published to the `gh-pages` branch by `.github/workflows/pages.yml`. Its app screens are stills exported from the Omnibus Marketing Figma comps, not live markup. The user documentation lives beside it in `site/src/docs/`, its shared chrome stamped from `site/docs-nav.json` by `just site-docs` and checked by `just site-docs-check`; `/specs` renders `openspec/` (`scripts/site_specs.py` builds it at publish), and `just site-preview` serves the built site locally; see the `site/` section of [docs/architecture.md](docs/architecture.md).

The `/api/*` REST surface is described by [openapi/openapi.json](openapi/openapi.json), the contract every client builds against, generated from the handlers (see [the REST contract](docs/architecture.md#the-rest-contract)).

Crate descriptions, request flows, and bearer-auth details live in [docs/architecture.md](docs/architecture.md); the iOS app's design lives in [docs/ios.md](docs/ios.md). Per-module detail lives only in each file's own `//!` doc (a Swift file's header comment) — `just modules <dir>` prints a directory's map from them.

## Version control

This repo is developed with plain Git — one branch and one worktree per change, managed with [worktrunk (`wt`)](https://worktrunk.dev) — and changes land as GitHub pull requests: one PR per change, conventional-commit titles (`feat:` / `fix:` / `chore:` / `none:`, optionally `!` before the colon for a breaking change).

- Release notes are automated — `release.yml` cuts a tag on every merge to `main` (patch by default, minor with the `minor version` label; skipped by the `no release` label or by an unlabeled diff touching only `*.md` / `docs/` / `.github/` / `clients/android/`). There is no hand-curated changelog to update alongside a PR.
- **Those four prefixes are the whole allowed set.** A `commit-msg` hook installed machine-wide from personal config (`core.hooksPath`) rejects any other subject — `docs:`, `test:`, `refactor:`, `ci:` and friends all bounce, so fold them into `chore:`. Merge, revert, and `fixup!` / `squash!` / `amend!` subjects are exempt, and `git commit --no-verify` skips it for that one commit. It runs client-side only, so a GitHub squash-merge never passes through it — which is why `main`'s history still carries older `docs:` subjects taken from PR titles.
- `none:` is accepted by the hook but carries **no defined meaning here** — it drives nothing (the release job reads PR labels and paths, never a commit prefix) and no commit in this repo has ever used it. Prefer `chore:`; treat `none:` as the hook's spare token rather than a type with semantics.
- **Never amend or rewrite an already-pushed commit.** No `git commit --amend`, `git rebase`, or `git push --force` on anything that has reached `origin` — add a new commit on top instead, including follow-ups on a PR branch.
- Routine flow: `git fetch origin` to sync; `wt switch -c <branch> -b origin/main` to create the branch and its worktree together (always off `origin/main`, never the local ref); `git add . && git commit -m "…"`; `git push` (upstream is set automatically). Worktrees live under `~/worktrees/omnibus/<branch>`; `wt list` shows them and `wt remove` cleans one up.
- The dev tooling is worktree-aware — every worktree gets its own port window, and `scripts/dev-server-up.sh` identity-checks the repo root reported by `/api/_health` so sibling worktrees never adopt each other's server (see [01-dev-environment.md](.claude/rules/01-dev-environment.md)).

Operator-specific conventions (ticket prefixes, branch naming) live in personal config, not here.

## Quick commands

```bash
# Multiplexed dev stack (server + react + native ios + playwright panes)
# The server pane port-walks this worktree's window, so two worktrees can
# run the stack at once without colliding.
just serve                                                  # Zellij
just serve-pc                                               # process-compose
just react                                                  # hot-reloading React client (frontend-js/) dev server, proxying to this worktree's server

# Idempotent dev-server bring-up — port-walks from $PORT (this worktree's
# window base: 3000 for the main checkout, hash-derived in 3010..3900
# otherwise) up to PORT+9, reuses an existing omnibus server if found, else
# builds the React client when stale and starts `cargo run -p omnibus` serving
# it at `/`; seeds the admin user from $OMNIBUS_DEV_SEED_USER, writes
# .claude/runtime/{port,env.sh}. Used by the `ui-validate` skill; safe to re-run.
just dev-up
just dev-bounce                                             # restart it — after any Rust change or a new migration
source .claude/runtime/env.sh                               # picks up OMNIBUS_PORT + PLAYWRIGHT_BASE_URL
just kobo                                                   # mock Kobo e-reader in a terminal UI against any instance (sync URL; `--local` for this worktree's dev server) (docs/kobo.md)
just mock-requests --local                                 # fake Prowlarr + download clients + ntfy wired to this worktree's dev server for book requests (needs OMNIBUS_BOOK_REQUESTS=1; docs/mock-requests.md)
just koreader                                              # interactive KOReader in a browser tab (Docker) against any instance (plugin zip; `--local` for this worktree's dev server) (docs/koreader.md)

# Server by hand: binds $IP:$PORT (127.0.0.1:8080 unset); serves the React
# build at `/` only when OMNIBUS_REACT_DIR names one (`/` answers 503 otherwise)
pnpm --dir frontend-js install && pnpm --dir frontend-js run build
OMNIBUS_REACT_DIR=frontend-js/dist cargo run -p omnibus

# Tests & lint — aggregate targets cover the full crate matrix in one go
just test                                                   # Rust suites (db + server + shared + mcp + mock-kobo + mock-requests + omnisync), then the script suites
just test-rust                                              # the Rust suites alone
just lint                                                   # cargo fmt --check + clippy -D warnings (default members + mcp + mock-kobo + mock-requests + omnisync) + stylelint + migration numbers vs origin/main
just lint-css                                               # structural CSS lint only (stylelint; catches unclosed rules and duplicate selectors in frontend-js/src and public)
just lint-ts                                                # Playwright TS: biome check + tsc --noEmit (TypeScript 7), in .#e2e
just check                                                  # lint then test
just modules db/src                                         # module map for any directory, from each file's //! doc
just openapi-gen                                            # regenerate openapi/openapi.json, the REST contract (a test fails while it is stale)
just openapi                                                # regenerate, then browse the API reference on a local port
# …or per-crate (a bare `cargo test` covers only default-members, server and
#  shared, so name the others):
cargo test -p omnibus                                       # /api/* REST integration tests
cargo test -p omnibus-db                                    # db + scanner + sync tests
cargo test -p omnibus-shared                                # shared serde / ebook / progress tests
cargo test -p omnibus-mcp                                   # MCP tool-layer tests (crate is out of default-members)
cargo test -p omnibus-mock-kobo                             # fake Kobo firmware tests (crate is out of default-members)
cargo nextest run -p omnibus-mock-requests                  # fake Prowlarr / download client / ntfy tests (crate is out of default-members; nextest, not cargo test)
cargo nextest run -p omnisync                               # forced-aligner tests (crate is out of default-members; its real-model tests are #[ignore]d — `just omnisync-eval` runs them)
cargo clippy                                                # lint default-members (server, shared)
cargo fmt                                                   # format all crates

# Playwright E2E. `just e2e-ci` runs specs the way CI does: its own server
# build serving React at `/`, on a scratch DB, torn down afterwards.
just e2e-ci                                                 # whole suite; or `just e2e-ci tests/flows/<flow>.spec.ts`
# Against a running dev server instead (baseURL = $PLAYWRIGHT_BASE_URL or :3000).
# The Playwright project uses pnpm (not npm) and TypeScript 7; Biome is its
# linter/formatter. `just lint-ts` runs biome check + tsc --noEmit.
cd ui_tests/playwright && pnpm install                      # first time
cd ui_tests/playwright && pnpm exec playwright test         # run all
just lint-ts                                                # biome + typecheck (TS project)

# KOReader E2E lane: a real KOReader in Docker over OPDS against a scratch
# server. Linux + docker only.
just koreader-e2e                                           # PASS/FAIL per scenario (docs/koreader.md)
just koreader-plugin-test                                   # the Omnibus plugin's sync logic, under plain luajit

# Native iOS app (omnibus-ios/; system xcodebuild + simctl, no nix shell)
just ios-build                                              # compile check (generic simulator destination)
just ios-test                                               # omnibusTests unit suite — same script CI runs
just ios-test-ui                                            # omnibusUITests
just ios-release-guard                                      # DEBUG-only hooks absent from a Release build
just ios-sim                                                # boot newest iPhone sim, build, install, launch
just ios-pose open                                          # fold/rotate a sim without Device Hub: open|close|half|hinge <deg>|rotate <o>|show|screenshot <f>

# Omnisync forced aligner (omnisync/ crate — out of default-members; needs
# ffmpeg, and ONNX Runtime via ORT_DYLIB_PATH, both in the default shell)
just omnisync-model                                         # fetch the model bundle into .omnisync-model/omnisync-model-v1/
just omnisync-eval                                          # prove the aligner on the real model: short-fixture tests, the full book against Whisper's word times, a wrong pair that must fail, and the book cut by a third that must pass as abridged
just omnisync-smoke                                         # prove it end to end over REST, on the full and the abridged recording: a scratch server generates a real map, then resumed positions are checked against the reference timings
cargo run -q -p omnibus-db --example omnisync_manifest -- book.epub 01.mp3 02.mp3 > m.json   # the aligner's manifest for any book
cargo run -q --release -p omnisync -- align --manifest m.json --model .omnisync-model/omnisync-model-v1 > s.jsonl
cargo run -q --release -p omnisync -- eval --manifest m.json --segments s.jsonl --reference ref.jsonl   # score a run against reference word times

# MCP stdio server (mcp/ crate — out of default-members, build explicitly).
# `just test` / `just lint` / CI name it explicitly, so its suite gates a merge.
cargo build -p omnibus-mcp
cargo test -p omnibus-mcp
```

## Project direction

See the [roadmap project board](https://github.com/users/seamus-sloan/projects/2/views/9) for the phased plan (foundations, browse/discovery, reading/listening, personalization, device sync, admin, mobile).
