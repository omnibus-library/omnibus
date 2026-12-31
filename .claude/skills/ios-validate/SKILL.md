---
name: ios-validate
description: Screenshot tours of the native iOS app (omnibus-ios/) on a simulator of this worktree's own, against a scratch server. Triggers when you need to see an iOS change on screen, show the user pictures of one, or check a screen a unit test can't reach — including while another worktree is using a simulator. Also fires when planning iOS work on a non-macOS host: xcodebuild and the simulator need macOS, so the iOS half goes in the first plan as a hand-off to a mac session.
---

# Validate an iOS change on the simulator

A **tour** is a scratch XCUITest that signs in to a scratch server, opens each screen by deep link and saves a screenshot of it. Everything it touches is this worktree's own — the simulator (`omnibus-tests-<worktree>`), a port in this worktree's window, and `.claude/runtime/ios-validate/` — so two worktrees can tour at once. Each booted simulator costs 1–2 GB of RAM.

## 1. Start the scratch server

```bash
scripts/ios-validate.sh server up
```

It builds this worktree's server (minutes on a first build; sccache shares the dependencies), starts it on an empty database, indexes the fixture library and seeds the account `tour` / `omnibus-tour-2026`. Done when it prints `scratch server: http://127.0.0.1:<port>`.

- **iOS-only change:** skip the build with `OMNIBUS_IOS_SERVER_BIN=<a built server>`, e.g. `~/.cache/cargo-target/omnibus/debug/omnibus`.
- **Fixtures missing:** `just fixtures`.
- **Book requests:** `server up --requests` boots the server with `OMNIBUS_BOOK_REQUESTS=1` on APFS clones of the libraries (an import files into a copy, never `test_data/`), then starts `mock-requests` wired to it as the Prowlarr and qBittorrent connections and the `Mock ntfy` notification connection. `env.sh` gains `OMNIBUS_TOUR_REQUESTS`, the mock's address. Starting `--requests` anywhere but on its running server and live mock, or starting without it over a requests server, uses an empty database, as `--fresh` does: the mock keeps nothing across restarts, so a kept database's requests could never finish. Done when `server status` prints `mock-requests: http://…` (`not running` means the mock died) and `curl -sf $OMNIBUS_TOUR_REQUESTS/_mock` answers JSON. A request then walks Looking, Choose a version, On its way (the bar moves over 30 s) and Ready; to reach the stuck states, `curl -X PUT -H 'content-type: application/json' "$OMNIBUS_TOUR_REQUESTS/_mock/<route>" -d '<body>'` with:
  - `search` `{"mode":"empty"}` for not found, `{"mode":"fail"}` for search failed, `{"mode":"results"}` to restore it.
  - `downloads` `{"outcome":"fail"}` for stopped moving, `{"outcome":"junk"}` for couldn't add, `{"outcome":"stall"}` to freeze the bar, `{"outcome":"complete","secs":5}` to restore it and speed it up. It applies to every unfinished download and every later one.
  - `ntfy` `{"fail":"server_error"}`, `{"fail":"rate_limited","retry_after":60}` or `{"fail":"unauthorized"}` to refuse publishes (add `"times":1` for just the next), `{"fail":null}` to restore it. `curl -sf $OMNIBUS_TOUR_REQUESTS/_mock/ntfy` lists what the server published: first the wiring's own test send, then one per request reaching Choose a version for a reader who can't pick versions (never for the admin `tour`'s own), so look for the request's message by its `title`, not at `messages[0]`. If the ntfy wiring failed, the mock log has a `warning:` line and requests still work.

## 2. Seed what the screens need

The fixture library has series (Code Quartet ×4, Pioneers ×5, Compiler Compendium ×3, Aurora Station ×2) and standalone books, but no shelves, reading state or non-default settings. Create those over REST:

```bash
source .claude/runtime/ios-validate/env.sh
api() { local route="$1"; shift; curl -sf -H "authorization: Bearer $OMNIBUS_TOUR_TOKEN" -H 'content-type: application/json' "http://$OMNIBUS_TOUR_SERVER$route" "$@"; }
api /api/shelves -X POST -d '{"kind":"manual","name":"Weekend reads"}'   # answers {"id": …}
api /api/shelves/<id>/books -X POST -d '{"book_uuids":["…"]}'
sqlite3 .claude/runtime/ios-validate/server/omnibus.db "select id, uuid, title from books"   # uuids aren't in GET /api/ebooks
```

The scratch server runs with `OMNIBUS_BOOK_REQUESTS=1`, so the Requests screens exist. The `tour` account is the admin, so it can already start and choose; grant a plain reader either with `update users set can_start_requests = 1, can_choose_request_versions = 1 where username = '…'`. Book requests have no REST seed that skips the search, so insert rows into the database (`book_requests`, one `book_request_results` per version for a `choose` request; columns in `db/migrations/0113`–`0119`; `book_uuid` is a `books.uuid`):

```bash
sqlite3 .claude/runtime/ios-validate/server/omnibus.db "insert into book_requests (book_uuid, user_id, kind, state) values ('<uuid>', 1, 'ebook', 'choose')"
```

- **Seed `looking` and `choose` rows; shoot `chosen` and `on_its_way` first.** The search runs only for a request started through the API, so a seeded `looking` or `choose` row stays put. With no download client configured, the poller turns a `chosen` or `on_its_way` row `stuck` within a minute, so seed those just before the shot, with `progress` and `expected_done_at` set, and seed again between shots.
- **A cancelled row's Undo** needs `cancel_at` in the future (`strftime('%s','now') + 30`); once it passes, the poller closes it for good.
- Rows read newest first by id; the list files each book under its most urgent request.

**Clubs and shared notes** seed over REST as the `tour` admin plus a second reader (`api /api/admin/users -X POST -d '{"username":"maya","password":"omnibus-tour-2026","permissions":{…every flag false…}}'`, then maya's token from `POST /api/auth/login` `{"username":"maya","password":…,"client_kind":"bearer"}`, as `.token`): `POST /api/clubs` `{"name":…,"visibility":"private"}`, `POST /api/clubs/<id>/invitations` `{"user_id":…}`, maya answers with `POST /api/club-invitations/<id>` `{"accept":true}`, `POST /api/clubs/<id>/books` `{"book_uuid":…}` starts an EPUB. A note maya shares: `POST /api/books/<uuid>/notes/quoted` `{"spine_index":…,"quote":"<exact text once in that document>","note":"…","audience":"club","club_id":<id>}` (it is marked via assistant), or a highlight from `POST /api/highlights` with `"audience":{"audience":"club","club_id":<id>}`. A note unlocks once the viewer's furthest position passes it, so give `tour` a position (`POST /api/progress` `{"book_uuid":…,"format":"epub","progress_percent":40}`) past some notes and short of others to show both the notes and the locked count; no position at all is the not-tracked state. Share once the book has spine stats (`select count(*) from epub_spine_stats` in the scratch database; a backfill fills them a minute or so after `server up --fresh`): a note shared before then stays locked until the next read of the book's notes after the stats land places it.

Done when every screen the tour will show has the data it needs.

## 3. Write the tour

```bash
cp .claude/skills/ios-validate/screen-tour.swift omnibus-ios/omnibusUITests/ScreenTour.swift
```

`ScreenTour*.swift` is gitignored, so the tour can't be committed. Replace the blocks in `testTour` with one per screen: `open(<route>)`, wait for an element that proves the screen drew, `shot(<name>)`. `shot` is taken by the host, of whichever display shows the app.

A route is `<tab>/<screen>/<screen>…`, opened as `omnibus://debug/screen/<route>` (DEBUG builds only). The tab is `home`, `library`, `search`, `stats` or `you` (Stats isn't a tab, so a `stats` route opens Stats pushed on Home); `home/edit` and `home/add` open Home already editing or with Add a Widget up. Each screen after it is pushed in order: `shelves`, `shelf/<id>`, `authors`, `author/<id>`, `series`, `series/<id>`, `tags`, `tag/<name>`, `genres`, `genre/<name>`, `book/<uuid>`, `results/<query>`, `settings`, `notifications` (push it after `settings`: `you/settings/notifications`), `public-url` and `review-links` (likewise: `you/settings/review-links`), `goals`, `stats-exclusions`, `downloads`, `requests`, `request/<uuid>`, `clubs`, `club/<id>`. Clubs sits under You while it is in beta, so a club page is `you/clubs/club/<id>`, and it may name the tab it opens on: `you/clubs/club/<id>/notes` (or `overview`, `books`). `App/DebugScreenLink.swift` is the parser. Home's widgets read live data from the scratch server; for fixed data without one, launch with `--uitest-reset --uitest-shell --uitest-home-fixtures`, add `--uitest-book-requests` for Requests, `--uitest-home-camera` to offer Scanner on a simulator (it has no camera), or `--uitest-home-corrupt` to see the reset toast. The metadata editor is a sheet, not a route: open `book/<uuid>`, then tap `book-more` and `metadata-edit-open`. So is the Request a book sheet: open `you/requests`, then tap `requests-add`. So is a review's Share sheet: open `book/<uuid>`, tap `book-tab-reviews`, then `review-share` (shown once the review has stars or text, and to anyone but an admin only while links work); its controls are `review-share-create`, `review-share-copy`, `review-share-sheet`, `review-share-stop` and, for an admin while links are off, `review-share-settings`. So are the read-status pieces of a book page: the status menu is `book-read-status` (its rows are named by label, `DNF` included), Reading or Rereading on a finished book opens the Reread prompt (`reread-from-beginning`, `reread-confirm`, `reread-cancel`), and the Your reading card's `reading-log-open` row opens the reading log (`read-column-<n>`, `read-delete`, a native alert, `book-sheet-close`). The library's Status facet, `library-filter-facet-status`, sits past the row's right edge on a phone: swipe the facet row left before tapping it. Seed reads over REST with `PUT /api/read-status` `{"book_uuid":…,"reading_status":…,"at":<unix seconds>}` and `POST /api/progress`; a seeded session's `progress_units` is its seconds, so give it the sitting's length or the log hides it. So is Share highlights on a club's Highlights tab: open `you/clubs/club/<id>/notes`, then tap `club-notes-share`; rows are `club-share-row-<highlight id>`, the button `club-share-confirm`, and the Undo toast `club-notes-toast`. The tab is the book page's Book Map (`HighlightsBrowser`), so the book page's Highlights tab (`book-tab-highlights`) and a club's Highlights tab share their identifiers under a prefix, `highlights` or `club-notes`: chapter rows `<prefix>-chapter-<n>` for the book's nth chapter (the fold is `<prefix>-fold`), `<prefix>-search` (then `<prefix>-search-field`, `<prefix>-scope-<both|passages|notes>`, `<prefix>-search-cancel`), `<prefix>-colour-<all|amber|rose|blue|green|violet>`, `<prefix>-view-<chapters|all>`, `<prefix>-jump` and, in All, `<prefix>-sort`. A card's menu is `highlight-actions-<id>`, an id being a highlight's whoever wrote it, and the count still ahead is `notes-locked`. The book page adds select mode: `highlights-select`, then `highlights-pick-<id>`, `highlights-unshared`, the `highlights-share-selected` and `highlights-recolour-selected` menus, `highlights-delete-selected` and `highlights-select-done`. Reopening a club tab by link keeps its filters and scroll, so reset what a step changed, and swipe back to the top before tapping a search button, which otherwise sits under the pinned tab strip. Opening a search scrolls the page to put its field under the strip, where it stays pinned, and the keyboard leaves the action bar where it is; a book with no map has the same search, so `<prefix>-search` and `<prefix>-colour-*` exist there too. The reader's passage menu has its Seen by row as `reader-audience`: open the book's reader with `omnibus://book/<uuid>?format=epub`, then press and hold on the text to select a word. So is the ntfy connection sheet: open `you/settings/notifications`, then tap `notifications.add`, or a row to edit it; its fields are `ntfy.name`, `ntfy.serverURL`, `ntfy.topic`, `ntfy.auth.<none|token|basic>`, `ntfy.token`, `ntfy.test`, `ntfy.save`. A Test needs an endpoint the server can reach: a stub answering `POST` with 200 on a loopback port works, since the server sends it.

- **Others' highlights in the reader** are dotted lines the accessibility tree can't see: seed them as shared notes (above), with `audience` `everyone` or a club, then tap the words by coordinate in the web view. The list is `reader-others-list` (each note `reader-others-note-<id>`, the line of names `reader-others-names`), your own note under it `reader-own-note`, and whose are marked is the pull-down `others-highlights`, in the reader's Themes & Settings sheet and in You › User settings.
- **State the tour writes stays written.** A setting it flips is still flipped on the next run; start over with `server up --fresh` (about 30 s), then seed again.
- **Lazy grids** build only the cells near the viewport: `scrollTo(element)` before asserting on or shooting anything below the fold.
- **Poses: rotate and fold from the tour.** `pose("rotate landscape-left")` (or `portrait`, `landscape-right`, `portrait-upside-down`) turns the device; on the iPhone Duo `pose("open")`, `pose("close")`, `pose("half")` and `pose("hinge 120")` fold it. Each call waits until the device reports the new pose, and a failed one fails the test. Shoot every pose a screen supports: on the Duo that is closed, open, open on its side, and half-open. Never ask the user to unfold the Duo in Device Hub, and don't use `omnibus://debug/orientation/…`: it turns the app without the device, so swipes go the wrong way.
- **On an open Duo** `XCUIApplication.tap()` and `app.swipeUp()` land on the dark cover: tap elements, and swipe a scroll view (the template's `scrollTo` does). See the iPhone Duo section of `docs/ios.md`.
- **Outside a tour**, `scripts/ios-pose.sh` (`just ios-pose`) does the same from the shell: `open`, `close`, `half`, `hinge <deg>`, `rotate <orientation>`, `show`, `screenshot <file>`, on this worktree's Duo or `-d <udid>`.

## 4. Run it

```bash
scripts/ios-validate.sh tour ScreenTour          # this worktree's iPhone
scripts/ios-validate.sh tour ScreenTour --duo    # this worktree's iPhone Duo
```

It uninstalls the app so the run starts from a clean container, runs only `ScreenTour` on this worktree's simulator (created and booted on first use), and lists the PNGs in `.claude/runtime/ios-validate/shots/`. Each run empties `shots/` first, so copy the keepers elsewhere before rerunning. Read every shot: the tour is done when each one shows the screen it names, since a passing test can still photograph the wrong screen. A failed assertion's message is only in the result bundle: `xcrun xcresulttool get test-results tests --path .claude/runtime/ios-validate/results/ui-ScreenTour.xcresult`. Each edit-and-rerun cycle takes 2–3 minutes.

## 5. Hand over and clean up

- Give the user the shots: attach them where the session can, otherwise their paths.
- Delete `omnibus-ios/omnibusUITests/ScreenTour.swift`, then `scripts/ios-validate.sh server down`.
- The simulators stay for the next tour. Before removing the worktree, `scripts/ios-validate.sh cleanup` stops the server and deletes both simulators. A user-level worktrunk hook can run it for every `wt remove`:

  ```toml
  # ~/.config/worktrunk/config.toml
  [projects."github.com/omnibus-library/omnibus"]
  pre-remove = "scripts/ios-validate.sh cleanup || true"
  ```

  It belongs in user config, not the repo's `.config/wt.toml`: a project hook needs approval, and an unapproved one aborts a non-interactive `wt remove` while still exiting 0.
