---
paths: "ui_tests/**, test_data/**, db/tests/fixture_epubs.rs, .github/workflows/e2e.yml, scripts/e2e-ci.sh, scripts/lib/scratch-server.sh, omnibus-ios/omnibusUITests/**, scripts/explore/driver/package.json, flake.nix"
---
# 04 — Playwright E2E conventions

These rules exist so every flow is tested the same way. Don't diverge without updating this file first.

## Running specs — `just e2e-ci`

`just e2e-ci [spec…]` ([`scripts/e2e-ci.sh`](../../scripts/e2e-ci.sh)) runs the suite the way [`e2e.yml`](../../.github/workflows/e2e.yml) does: it builds the `omnibus` server and the React client, starts the server on a scratch DB and data dirs at a free port in the worktree's window serving the client at `/`, runs `playwright test` against it with `CI=1` and artifacts outside the tree, then tears the server down. Args pass through, so spec paths are relative to `ui_tests/playwright`. Judge a red there, not against the dev server: its DB carries state between runs that CI's fresh one never has. The server is a debug build sharing the dev server's artifacts; `OMNIBUS_E2E_RELEASE=1` builds `--release`, as CI does. A failed run keeps its scratch dir (`server.log`, `react.log`, `test-results/` with each failure's `error-context.md` ARIA snapshot). It also runs Omnisync on the stub aligner with the speech model pre-placed; see [04f](04f-playwright-omnisync.md). For live preview validation (not specs), see the [ui-validate](../skills/ui-validate/SKILL.md) skill.

## Toolchain — pnpm, TypeScript 7, Biome

The Playwright project (`ui_tests/playwright`) uses **pnpm** as its package manager (never `npm`), **TypeScript 7** (the native `tsc`), and **Biome** as its linter + formatter. pnpm is Nix-provided (`.#web`/`.#e2e` shells) and its version is pinned via the `packageManager` field; `.npmrc` disables pnpm's version self-management and `pnpm-workspace.yaml` allowlists esbuild's build script. Commit `pnpm-lock.yaml`, `pnpm-workspace.yaml`, `.npmrc`, and `biome.json`.

- Lint + typecheck: `pnpm run lint` (Biome), `pnpm run typecheck` (`tsc --noEmit`), or `just lint-ts` for both. Enforced in CI by `.github/workflows/ts-lint.yml` (the `🔒 TS Lint Required` gate).
- Biome config is [biome.json](../../ui_tests/playwright/biome.json): double quotes, 2-space indent, 80-col, recommended lint rules + organize-imports, plus the GritQL plugins in `lint/` (see [04d](04d-playwright-page-objects.md#lint)). `noNonNullAssertion` is **off** — the specs use `!` on indexed access (`FIXTURE_BOOKS[0]!`) because `tsconfig.json` sets `noUncheckedIndexedAccess`; the two would otherwise fight. When Biome offers a `!`→`?.` "fix", reject it: it changes types and breaks the typecheck.

## Chromium comes from Nix, not npm

The `playwright-driver.browsers` package in [flake.nix](../../flake.nix) provides the browser bundle, and the shellHook exports `PLAYWRIGHT_BROWSERS_PATH` into the Nix store. Do **not** run `pnpm exec playwright install` — it would re-download Chromium into `~/Library/Caches/ms-playwright/` and diverge from the flake.

`@playwright/test` is pinned with a tilde range (`~1.61.0`) so pnpm stays on the same minor as the Chromium bundle. The bundle comes from a **dedicated** flake input, `nixpkgs-playwright`, pinned to a rev where `playwright-driver` is 1.61.1 — separate from `nixpkgs-unstable` so moving the browser does not also move the Rust toolchain and node. Each Playwright minor expects a specific Chromium build number, so **three things move together or not at all**: that flake input's rev, this tilde range, and the `overrides` in [`scripts/explore/driver/package.json`](../../scripts/explore/driver/package.json), which pins the agentic-exploration driver's transitive `playwright` to the same version so it shares the one bundle rather than downloading a second Chromium.

## Reporters — `list` + `junit`

[`playwright.config.ts`](../../ui_tests/playwright/playwright.config.ts) configures both a `list` reporter (console) and a `junit` reporter (`results.xml`). The JUnit output feeds Codecov Test Analytics — don't drop it. CI ([`e2e.yml`](../../.github/workflows/e2e.yml)) overrides the reporter on the CLI (`--reporter=list,blob,junit`), adds `blob` for the merged HTML report, and sets `PLAYWRIGHT_JUNIT_OUTPUT_NAME` per shard before uploading via `codecov/codecov-action@v7` (`report_type: test_results`).

## Style — page objects, injected by fixtures

Every spec is built from page, component and request objects that fixtures inject, and holds tests and nothing else: its locators and actions are page-object members, its API calls request objects, its payloads contracts. The layout, the rules and the worked example live in [04d-playwright-page-objects.md](04d-playwright-page-objects.md).

## Selectors — semantic first, `locator()` last, never XPath

Preference order:

1. `page.getByRole(...)` — buttons, headings, links, form landmarks, live regions (`status`, `alert`). Also form buttons: `getByRole("button", { name: "Save" })`.
2. `page.getByText(...)` — visible text not tied to a role.
3. `page.getByLabel(...)` — form inputs with a `<label for=...>`. Add a proper label in the markup rather than reaching for a test id.
4. `page.getByTestId(...)` — only when no role/text/label fits. Add `data-testid="..."` to the React markup (a component's `testId` prop where it has one). Keep names stable and meaningful — they're part of the UI contract.
5. `page.locator(...)` — last resort.

Never use XPath. If you want XPath, the markup probably needs a role, label, or testid added instead.

Per-surface gotchas live in [04a](04a-playwright-surfaces.md): the selector each
screen answers to, and the ones that look right and match nothing. The filter's
are in [04c](04c-playwright-filters.md), the stats page's in
[04e](04e-playwright-stats.md).

## Navigation — only routes the UI can actually reach

A spec must arrive at a page the way a user does. `page.goto` is for entry
points a user has (a bookmark, the nav, a deep link the app itself hands out) —
not for a route with no affordance pointing at it, which tests a surface no user
can reach and hides the fact that it is unreachable.

**`series-back` shows below 900px only.** The series pane's link back to the
list exists because the phone layout hides the list and the tab bar has no
Series tab; `author-back` went, since Authors has a tab. `tags-back` went with
the tag cloud page (#2157).

**A shelf opens two ways on web, and they are different surfaces.** Both start
in the landing library's shelf section; the top nav's Shelves link is a third
way to the index, active on `/shelves` and every `/shelves/:id`.

- The section's "All shelves" link (`ShelfGalleryComponent.allShelvesLink`) **navigates** to the `/shelves`
  index, whose cards (`shelf-card-<id>`) then open `/shelves/:id` — use
  `ShelfPage.goto(id)`, never a bare `page.goto` to an id.
- Selecting a shelf *card* in that same section **does not navigate**: it
  filters the book list in place. Open one with `LibraryPage.selectShelf()` and
  assert against the landing surface — the pressed tab
  (`ShelfGalleryComponent.selectedTab`) for the name and count,
  `shelf-facets` for kind/visibility/rules, `shelf-edit` for the pencil,
  `lib-grid` for members, `lib-page-error` for a failed member fetch (`lib-empty`, `lib-loading` and `lib-sort-locked` likewise name the empty, waiting and locked-sort states), and on
  a hand-picked shelf `shelf-add-books` / the grid's closing `shelf-add-tile`.

Shelf delete, the member sort control, and the Kobo badge exist **only** on
`/shelves/:id`, where a viewer who can't change the shelf still gets them —
greyed, not removed (see [04a](04a-playwright-surfaces.md)). Add books is on
both, but the landing *hides* it from a viewer who can't change the shelf.

## Structure — one file per flow

Under `tests/flows/`, each `*.spec.ts` contains:

1. **One layout test** (`show the <page> layout`) asserting the destination page's structure: key elements visible, shared nav present (`topNav.assertDisplayed()`). No user actions.
2. **One or more action tests**, one per user action, covering happy path and error path. Action tests drive the UI, assert network contracts, then assert UI state.

## Waits — `expect.poll` and auto-waiting only

No `waitForTimeout`. If the DOM is going to change, poll for it. If a request must complete before asserting, `await` the response via the `expectMutation` fixture.

## Multi-touch goes through CDP, in a touch context

`page.touchscreen` drives **one** point, so a two-finger gesture — the
reader's page turns are single-finger and have to survive the rest — goes
through `Input.dispatchTouchEvent` on
`page.context().newCDPSession(page)`. The suite is Chromium-only (one
project, `Desktop Chrome`), so that is available everywhere. Three things,
each learned by getting it wrong:

- **The context needs `hasTouch`.** Without it Chromium answers a dispatched
  touch with synthesized *mouse* events, the page's touch listeners never
  run, and the test passes having exercised nothing. `test.use({ hasTouch:
  true })`; the viewport can stay desktop, but a touch context suppresses
  the round page-turn buttons, so turn pages by tapping the forward gutter.
- **Release fingers one at a time.** A `touchEnd` carrying a point lifts
  *that* finger and leaves the rest down; the window between two lifts is
  where the gesture bugs live. The last release is the exception and takes
  the usual empty `touchPoints` — what `touchscreen.tap` itself sends.
- **A drag offset lands in a `requestAnimationFrame` callback**, so points
  dispatched back to back never paint one. Asserting on a transform (or on
  its cleanup) means letting a frame run between moves — `nextFrame` in
  `utils/dom.ts`. Skip it and the assertion is about a transform that was
  never written, which passes for the wrong reason.

## Network — every mutation must be asserted

Wrap every mutating request (POST/PUT/PATCH/DELETE) in the `expectMutation` fixture, with a named contract from `tests/contracts/` (see the Example). It arms `waitForRequest`/`waitForResponse`, runs the action, checks payload and status, and guarantees the test waited for the response before any subsequent UI assertion. Reads (GET) are not asserted unless the assertion depends on their data. A spec whose UI runs on a reader's page uses `readerExpectMutation` (`secondReaderExpectMutation` for the second reader).

## Error paths, forced with a stub

Call the page's `forceServerError(contract)` before triggering the action, then still wrap the action in `expectMutation(failing(contract), …)` to verify the request fired with the expected payload and observed the 500. Assert the UI surfaces the error (status text, error class, unchanged state). Stubs are methods on the page or component object, never a `page.route` in the spec.

## Example

```ts
test("save the library paths", async ({
  adminPage,
  scratchLibrary,
  expectMutation,
}) => {
  const { library } = adminPage;

  await test.step("fill in the library paths", async () => {
    await adminPage.goto("sources");
    await library.fillForm(scratchLibrary);
  });

  await test.step("save the settings", async () => {
    await expectMutation(settings.saveLibrary(scratchLibrary), () =>
      library.save(),
    );
  });

  await test.step("check the form reports the save", async () => {
    await library.assertSaved();
  });
});
```

See `ui_tests/playwright/tests/flows/settings.spec.ts` for the full version. The `scratchLibrary` fixture hands the test throwaway paths and puts the original ones back on teardown.

## Seeding — point the server at fixtures, then poll

`globalSetup` seeds the ebook library once per server with `seedLibraryUnlocked(request, fixturesDir(), FIXTURE_BOOKS.length)` from `tests/utils/seed.ts`. Specs that need real DB content (e.g. landing) still call `seedLibrary(...)` in a `test.beforeAll`: under the library lock it reads `/api/settings` and `/api/ebooks`, and when the paths and the count already match it only waits for an idle worker; otherwise it POSTs the absolute fixtures paths to `/api/settings` (plus `POST /api/scan-library` when an audiobook path is set, since the save rescans only the ebooks), then polls `GET /api/ebooks` until the indexer has surfaced the expected number of books — the worker scans after the save answers, so the POST response alone isn't enough. A fixture that moves the library (`scratchLibrary`, `libraryForImports`) restores it and waits for the worker to drain before releasing the lock, so the next seed's short-circuit never reads a half-rescanned library. A spec that needs a real rescan calls `rescanLibrary(request, count)`, which POSTs `/api/scan-library` and waits for the books and the worker, since `seedLibrary` returns at once on a seeded server. Nothing in the suite calls or stubs `/api/rpc/*`: every call goes through the REST surface the React client uses ([openapi.json](../../openapi/openapi.json)).

The committed fixtures live under `test_data/epubs/generated/` and are produced by `ui_tests/playwright/tools/make_epub.ts` (run via `pnpm exec tsx`); CBZ comic fixtures come from the sibling `tools/make_cbz.ts`. The single source of truth for expected per-row metadata is `tests/fixtures/epubs.ts` (`FIXTURE_BOOKS`); audiobooks have the parallel `tests/fixtures/audiobooks.ts` (`AUDIOBOOK_BOOKS`, generated by `tools/make_audiobook.ts`). When you add a fixture, regenerate the files and update the matching table — plus the Rust mirror in `db/tests/fixture_epubs.rs` — in the same change.

**Never mutate a fixture another spec reads.** The suite is `fullyParallel` against one shared server, so a merge, delete, or reindex is globally visible the moment it lands. A cross-worker lock (`withLock` in `utils/lock.ts`) only serializes the writers. Readers don't take it, so serializing writers alone does *not* protect readers. Give the mutating spec its own fixture instead: `MERGE_PRIMARY` / `MERGE_SECONDARY` in `tests/fixtures/audiobooks.ts` are reserved for `merge.spec.ts` and the merge fixtures (`mergeLock`, `mergedAudiobook`), and read by nothing else. Likewise `frankenstein` / `great-gatsby` in `tests/fixtures/epubs.ts` are reserved for the reader progress-restore specs. Saved position is per-(user, book) server state, so any other spec opening them in the reader would race those assertions. `picture-of-dorian-gray` is reserved on the same grounds for the percent-only restore test (#2446), which stores a position with no CFI and asserts that opening the reader leaves it untouched. `RESUME_BOOK` ("The Resumable Reverie") in `tests/fixtures/audiobooks.ts` is the audiobook counterpart, reserved for the #2458 resume-paint test: every *other* listen test asserts a book opens at zero, which the position that spec writes would falsify. `SLEEP_SEAM_BOOK` ("The Seamful Suite") is reserved on the same grounds and one more: the #2494 spec *plays* it across a chapter seam, so it writes both a position and a read status, and its two ~12s chapters exist so the end-of-chapter timer can be armed a fractional 2.1s before the seam, a race a 2s generated chapter cannot express.

**A test that needs a book at a known position must say so.** Two specs in `listen.spec.ts` shared `MULTIPART_MP3_BOOK` while one of them (#1897) seeked it to chapter 2 and persisted that immediately, so whether the other found an "upcoming" chapter row depended on run order. It went unnoticed because the transport painted `0:00` until the media metadata landed; once #2458 made it paint the *restored* position, the accidental precondition became a visible flake. Both now park the playhead with an explicit `OmnibusAudio.seek(0)` (`ListenPage.parkAtStart`) rather than trusting whatever the last spec left behind. The two CBZ fixtures (`aurora-station-01` / `aurora-station-02`) are reserved for `comic_reader.spec.ts` on the same grounds: `-01` receives that spec's progress and read-status writes and `-02` must stay progress-free (its layout test asserts a page-1 open). Every reading surface auto-writes read status (unread → `reading` on open, `finished` on reaching the end). That covers both web readers, both native iOS readers, and the audio players (on first play and once every file has played through). Only the web ones are in reach of this suite, but the *contract* is shared, so a spec that asserts read-status *values* must use a book no other spec ever opens in a reader or player. `standalone-canyon` is that book for `book_detail.spec.ts`. Read status also **filters the Continue-reading hero** (`db::progress::recent_progress` keeps only `reading` and `rereading`), so marking a book is doubly global: `standalone-desert` is reserved for the hero's finished-book test, and `standalone-mountain` for its happy-path test (whose status row stays absent, and an absent row is *not* treated as `unread` there; see the query's comment). Both hero specs also **re-seed and reload until the card lands** rather than asserting once: the rail is the five newest positions ordered on a *second*-granularity timestamp with `book_uuid` as the tiebreak, so a single seeded book can be ordered off the end by uuid alone.

A book another spec **merges** is not safe to assert against either, even under `withLock`, because the lock serializes writers and a reader takes nothing. The hero happy-path test used Alpha until `merge.spec.ts`'s merge-and-undo of an audiobook into it started intermittently emptying its card off the rail. `standalone-ocean` is reserved for `landing_inline_edit.spec.ts`, whose tests hold title, author and `subjects` overrides on it mid-test and run one at a time (its fixture entry leaves `tags` unasserted and sets `titleAndAuthorsEdited`, so the landing row check pins neither its title, authors nor cover label); alpha's overrides are `metadata_edit.spec.ts`'s. `standalone-tundra` is reserved for `genres.spec.ts` on stronger grounds still: **genres exist only as a `metadata_overrides` entry** (migration `0066`), so every genre assertion is a write against shared state that outlives the test *and* flips `has_override` on the book. Nothing else may read or write it. Pick an author that appears in no other fixture too, since `shelves.spec.ts` asserts exact author-scoped match counts. `standalone-glacier` is reserved for `book_detail_chips.spec.ts` on the same grounds: the book-detail hero's "+ genres"/"+ tags" editors write genre *and* subjects overrides on it. Both specs opt themselves out of intra-file parallelism (`test.describe.configure({ mode: "default" })`) because each of their tests clears the shared book's overrides in a `beforeEach`, so under `fullyParallel` one test's cleanup wipes another's just-saved chip mid-assertion. Any spec that resets a reserved fixture per-test needs the same opt-out. `polyglot-2` is reserved for `check_in_link_existing.spec.ts`, which files a real `physical_copies` row against it: copies are library-wide (a PHYS badge on the formats cell, the physical pill on the detail page, for every user), and the ISBN it files under then resolves to that book on the exact-identifier rung permanently. The spec deletes its own copy on the way out, but the binding it proves is the point, so nothing else may read the book. `standalone-lagoon` is reserved for `reader.spec.ts`'s typeface tests: it is the one fixture whose publisher CSS embeds a font and applies it at element level, which is what makes "Original keeps the publisher's face, a named face beats it" assertable. Those tests seed a highlight and drive typography on it, so no other spec may open it in the reader. `mariucha` is reserved for the same file's two-finger gesture tests, which park a position several turns in and assert where the page lands, so no other spec may write one on it. Two more are reserved in `reader.spec.ts` on read-only grounds: `room-with-a-view` for the page-turn gutter tests, and `moby-dick` for the shared-spine chapter-label test. Each opens at a deep link and asserts what that page shows, so no other spec may open either in the reader. `standalone-forest` is reserved for `book_detail_shelves.spec.ts`, whose tests file it on shelves of their own through the Overview's Add to shelf picker. A shelf's members are library state every reader of the book sees. Its author appears in no other fixture, so the spec's private smart shelf ("author is Henri Poincare") matches this book alone. `code-quartet-1` is reserved for `reviews.spec.ts`'s writes: a book's household review summary averages every reader's stars on it, so a second spec rating or reviewing it would move the figures that spec asserts. Others may open it, never review it. `middlemarch` is reserved for `review_sharing.spec.ts`, whose reader reviews it with text and no stars (stars would move the book's household figures) and shares that review, which the admin's Sharing list then shows server-wide; its `publicReviewLinks` fixture turns review links on and points the public URL at the test server under the same `public-url` lock `scratchPublicUrl` takes, then puts both back. `mathematica-minor-3` is reserved for `book_clubs.spec.ts`, whose reader shares a highlight on it with a club and whose second reader's place in it is written to unlock that note, so no other spec may open it in the reader or read either reader's state on it. Reads outlive a status (a finished read stays when the book is marked Unread), so three books are reserved for the reads specs: `sir-richard-calmady` for `reread.spec.ts`, which parks it finished and checks where Reread puts its place; `wuthering-heights` for `reading_log.spec.ts`, which seeds and deletes its reads; and `little-women` for `book_detail_shelves.spec.ts`'s "status is not finished" rule. `setReadStatus`, `presetReadStatus` and `parkBook` delete the book's reads before moving it to another status (Reading after an earlier Finished would otherwise land as Rereading), so never preset a status on a book another spec reads reads or statuses on.

**PDF fixtures are reserved too.** `time-machine` (`public_domain/time_machine.pdf`) takes every write the PDF reader specs make — progress, read status, highlights, bookmarks — and `flatland` (`public_domain/flatland.pdf`) must stay pristine so a layout test can assert it opens on page 1. Both were converted from Gutenberg EPUBs of titles that have no EPUB fixture, because a PDF twin of an existing EPUB would share its normalized (title, author): `DetectCleanup` would flag the pair and `shelves.spec.ts`'s exact author counts would move. Keep it that way when adding a PDF. A PDF carries no language or date, so those cells are empty in the table, like a CBZ's.
The JPEG 2000 decode test in `pdf_reader.spec.ts` opens `flatland`'s route but
**intercepts its `/file` response** with the two-page JPX-only PDF that
`tests/fixtures/jpx_pdf.ts` builds in memory — the seeded PDFs carry no JPX,
and a third library fixture would ripple through `FIXTURE_BOOKS` and every
exact-count assertion. It writes nothing (page 1 of 2 is never the end, and
`flatland` is already `reading`), so the pristine contract holds.

**Dual-format fixtures.** One book ("Immersive Voyage") exists as both an EPUB and an audiobook that share a normalized (title, author), so the indexer auto-attaches them into a single dual-format book — the precondition for the Immersive Read CTA (`immersive.spec.ts`). It, "Parallel Latitudes" (reserved for `cross_format_prompts.spec.ts`, which links formats and writes progress on it — nothing else may touch it) and the two Omnisync books, "Word for Word" and "The Patient Queue" (reserved for the `omnisync_*.spec.ts` files, which map, merge and remove on them; see [04f](04f-playwright-omnisync.md)), are the *only* intentional (title, author) collisions across the two libraries; keep every other pair distinct. A spec that seeds **both** libraries must subtract `AUTO_ATTACHED_PAIRS` (`tests/fixtures/dual_format.ts`) from `FIXTURE_BOOKS.length + AUDIOBOOK_BOOK_COUNT` — each attached pair is two files but one book, and "Word for Word, Read Again" folds into "Word for Word" once the Omnisync specs merge it, which the seeds' *at least* count allows for either way.

## Mobile E2E

The iOS surface is the native SwiftUI app (`omnibus-ios/`); its UI coverage is the `omnibusUITests` XCUITest suite (`just ios-test-ui`, CI's `ios-tests.yml`) — not Playwright.

That suite is **hermetic and offline** — it never talks to a server, so a test must reach its screen through DEBUG-only launch arguments handled in `AppState.init` / `bootstrap`. `--uitest-reset` clears the stored server and token so the app boots to the connect phase. `--uitest-shell` does the opposite: it seeds a server (a closed port), a token, and a cached identity, so `MainTabView` — otherwise unreachable without a live server, which would leave the shell's own chrome untestable — renders with nothing behind it. `--uitest-book` (`App/UITestBook.swift`) then writes one fixture book, its household reviews and its journal into the replica and opens its page, so a book page is assertable offline; `BookReviewsJournalTests` launches with all three. `--uitest-delete-account-succeeds` (in `AuthService.deleteAccount`) makes a delete answer success with no request, and `--uitest-delete-account-password` opens the Delete account sheet with a password in, so `DeleteAccountUITests` confirms without the keyboard. Pass `--uitest-reset` with the others to be independent of whatever the simulator already held. Library content beyond that one book needs a server and belongs in the Rust tests instead.

**A UI test on a simulator clone starts cold, and the launch timeout is
fixed.** `omnibusUITests` is `parallelizable = "NO"` in the shared scheme, and
`scripts/ios-test.sh` runs the suites on a dedicated `omnibus-tests` device it
creates once and pre-boots with `simctl bootstatus -b`. Keep all three. A
parallelizable testable runs on a *clone* of the destination, cold-booted for
that run, and `XCUIApplication.launch()` has a 60s timeout no test-side
setting extends: on GitHub's macOS runner the first launch on a fresh clone
took 77s on a green run and timed out on a red one (`Timed out while launching
application via Xcode`; `Failed to get background assertion for target app` is
the milder form). `-retry-tests-on-failure` does not help, because the retry
launches on the same cold clone. The dedicated device is what the clone used
to provide: `--uitest-reset` wipes the server and token of whatever device the
suite runs on, so it must never be a developer's signed-in simulator. It is
also not a full reset — a device-level default for the bundle (`xcrun simctl
spawn <udid> defaults write com.omnibus.mobile omnibus.serverURL …`) shows
through the app's own clear and lands the suite on the login screen instead.

**Never drive the on-screen keyboard through XCUITest.** The `ShellChromeTests` file that asserted the keyboard-versus-tab-bar contract was deleted as flaky, and the shell's chrome now has no UI coverage. With the keyboard up, the accessibility hierarchy gains a button per key, and evaluating any query against it blows XCUITest's *internal* snapshot budget — `Failed to get matching snapshots: Timed out while evaluating UI query`, raised inside the framework, which no test-side timeout can extend. `firstMatch` on every query plus a 120s render timeout did not fix it; the suite still failed the required `🔒 iOS Tests Required` gate ~60% of the time, through `-retry-tests-on-failure`. A replacement must assert that layout invariant without a live keyboard in the tree — a layout-level test in `omnibusTests`, not a simulator drive.
