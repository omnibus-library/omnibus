# iOS app

Native SwiftUI client, and the iOS surface — an Xcode project
(`omnibus-ios/omnibus.xcodeproj`), **not** a Cargo crate, so it is invisible to
`cargo build` / `just lint` / `just test`. It consumes the same `/api/*` REST
surface as the web client.

Each Swift file opens with a header comment saying what it is for; print the
file map from those headers with `just modules omnibus-ios/omnibus`. This page
covers what no single file can: the second target, Siri, CarPlay, the release
pipeline, the book page, and the reader's design.

## Widgets

Two more directories sit beside `omnibus/` rather than inside it, because they
are the other half of a second target:

```
OmnibusShared/      — source compiled into *both* the app and the widget
                      extension (a filesystem-synchronized group listed in two
                      targets' `fileSystemSynchronizedGroups`): WidgetSnapshot
                      (the wire form, plus the cursor arithmetic the medium
                      card flips its rail with), WidgetStore (the App Group
                      container's layout, the only encoder either side uses,
                      and where that cursor is kept), DeepLink
                      (the `omnibus://book/<uuid>` URLs the widget mints and
                      the app parses back) and OKLCH (the OKLCH↔sRGB
                      conversion for server-provided accents — shared so the
                      widget and the Continue hero cannot draw one book in two
                      different colours)
OmnibusWidgets/     — the WidgetKit extension (`com.omnibus.mobile.widgets`,
                      embedded into the app at `PlugIns/`): ContinueWidget (a
                      `TimelineProvider` that reads the App Group and nothing
                      else, so it renders in Airplane Mode with the app force
                      quit), its three family layouts and the three distinct
                      empty states, ContinueIntents (a widget cannot be swiped,
                      so the medium card shows one book and carries an
                      `AppIntent` that flips to the next — capped at three,
                      and absent from the small card, which answers with
                      whichever book you touched last and nothing else), and
                      WidgetTheme — colours derived entirely from the book's
                      own tone, because the reader's chosen
                      theme lives in the app's `UserDefaults`, which the
                      extension cannot read
```

Both processes address `group.com.omnibus.mobile`, declared in
`omnibus-ios/omnibus.entitlements` and `omnibus-ios/OmnibusWidgets.entitlements`
and named once in code as `WidgetStore.appGroupID`. All three must agree: a
mismatch is silent — the container URL comes back `nil` and every widget falls
back to its placeholder. The app writes the snapshot at each of the four moments
the Home Screen could have gone wrong (`LifecycleSync`'s foreground, background,
background-refresh and book-close hooks), plus on every `bootstrap` exit path —
including the ones that end at the connect or login screen, since a widget
outlives a sign-out and would otherwise keep showing the previous account's
books.

## Siri and Shortcuts

`omnibus/Siri/` holds the App Intents that let Siri, the Shortcuts app and
Spotlight reach the library. Siri can't call the MCP server, so these intents
are the voice route to the same reads: what's in progress, progress in one
book, resume or play an audiobook, open a book, and your review as text.

- **In the main app, not an extension.** The token and the replica live in the
  app's sandbox; an extension would need both moved to the App Group. An
  intent can launch the app in the background with no window, so `SiriLibrary`
  opens the store itself and never assumes `bootstrap` ran.
- **Replica first, gated on a session.** Reads go through `Cache.settled`, so
  they answer offline. The replica outlives a sign-out, so every answer checks
  for a token first; offline with nothing cached is "can't reach your server",
  never "nothing in progress".
- **Locked phone:** playback intents are `.alwaysAllowed` (the car);
  everything that reads reading state is `.requiresAuthentication`.
- **Spotlight** (`LibrarySpotlight`) indexes book details only, re-indexed
  on sign-in and after each completed mirror sync — upserting, then removing
  only books that left the mirror — and cleared on sign-out, unauthorized and
  server change. It also refreshes the App Shortcut parameters, which is how a
  phrase naming a book learns titles; a change to the Continue rail's books
  refreshes them too, without a Spotlight pass.
- **iOS 27's audio schema** (`AudiobookSchema.swift`) is what lets AI Siri
  play an audiobook by name: an audiobook entity, an `IntentValueQuery` over
  `AudioSearch`, and a `playAudio` intent. The books domain doesn't reach
  Siri, so ebooks stay on the plain intents.
- Free-form Siri AI questions and handing a review to Messages wait on Apple's
  developer preview reaching the App Store.

## CarPlay

An audiobook-only CarPlay scene, modelled on Audible's: a Continue tab and a
Library tab, the system Now Playing screen, and a Chapters list. It lives in
`omnibus/CarPlay/`.

**It is a second scene, not a second app.** `Info.plist` declares a
`CPTemplateApplicationSceneSessionRoleApplication` configuration naming
`CarPlaySceneDelegate`, so the manifest is written out by hand
(`UIApplicationSceneManifest_Generation` is off); the phone's `WindowGroup`
needs no entry. The car can launch the process with *only* this scene — no
phone window, so no `RootView`, no `AppState`. Everything it reads therefore
goes through singletons, and the once-per-process setup that used to run from
`AppState.bootstrap()` (opening the store, hydrating downloads) is `Startup`,
which both scenes and the player await. `OmnibusApp.init` touches
`AudioPlayer.shared` so the remote commands exist before any scene does — a
car's play button can be what launched the app, and with nothing loaded it
resumes the most recent audiobook. The scene learns of sign-in and sign-out
from `.omnibusSessionChanged`, posted on every `AppState.phase` change.

**One player, three surfaces.** The phone, the lock screen and the car all
drive `AudioPlayer.shared`; CarPlay's Now Playing is the system's shared
template filled from the same `MPNowPlayingInfoCenter` info (chapter as title,
chapter-scoped scrubber). Every remote seek command — track, skip or seek, since
Apple doesn't document which a car's hardware buttons send — seeks −15 / +30;
chapters change only from the on-screen ⏮ / ⏭ buttons and the Chapters list.
Now Playing carries the chapter number but never the chapter count: a count
turns a wheel's next / previous into a chapter command no handler receives.
To see what a car sends, filter Console.app to the attached phone's
`RemoteCommands` category: no line for a press means no seek handler saw it.

**Decisions live in `CarPlayContent`.** A CarPlay template can't be read back
from a test, so row text, whether a list redraws, whose rows the lists hold, the
chapter window (from the previous chapter to the end — CarPlay can't open a list
scrolled to a row), the speed cycle, the button row and the offer sheet's copy
are pure functions there, pinned by `CarPlayContentTests`. The other files only
translate them into templates.

**Rows are kept, not rebuilt.** `updateSections` sends a list back to its top,
and a tapped row's spinner lives on its item, so `CarPlayController` keeps one
`CPListItem` per book per list and sets what changed on it, handler included.
A list only updates when which rows it holds, or their order, changes. A Library
re-read shows what it has read so far ahead of the rows it hasn't reached, so an
unchanged library of any length never updates; the rows it didn't find go only
when the server has answered every page of the pass through to its end. The car's
reads turn on `Cache.live`'s `confirmsAnswer`, so an answer that isn't fresh means
the server's never landed. In Library it keeps the rows on screen in place, and a
pass with one in it is cut short, so the list reads again the next time a session
change or its tab asks; Continue takes a replica's new order as it lands. An empty
answer the server never confirmed waits for it. A read that fails leaves the rows
on screen, or the message on a list the server said is empty; with nothing answered
yet it says it couldn't load, never that the list is empty.

**The entitlement.** `com.apple.developer.carplay-audio` in `omnibus.entitlements`
is granted by Apple per team, and a device build signs only once the team's
provisioning profiles carry it: enable *CarPlay Audio App* on the
`com.omnibus.mobile` App ID, then regenerate the profiles. The simulator signs
ad hoc and needs no profile, and its CarPlay window lists only apps that carry
the entitlement. To see the scene, run the app in a simulator and choose
**I/O → External Displays → CarPlay**. Its
CarPlay never draws Now Playing artwork (it logs `allows artwork: NO`), and its
lock screen builds the transport buttons without drawing them; both need a
device. Its CarPlay also holds an alert to one button, which is why the sync
offer is an action sheet.

## Release

**TestFlight release requires a second provisioning profile.** A profile is
bound to one bundle ID and the app now embeds `com.omnibus.mobile.widgets`,
so `IOS_WIDGETS_PROVISIONING_PROFILE_BASE64` sits alongside
`IOS_PROVISIONING_PROFILE_BASE64` and `ExportOptions.plist` carries a
`provisioningProfiles` entry per embedded bundle. Both App IDs must also carry
the App Groups capability for `group.com.omnibus.mobile` — which means the
*existing* app profile has to be regenerated, not just the new one created: a
profile does not pick up a capability added after it was created.

Getting that wrong fails **silently**, so it is checked from both ends. A
provisioning profile only *permits* an entitlement — the binary has to claim it,
which happens when the target's `.entitlements` is applied at signing time. The
release archive is therefore signed (manual signing, set per-target on the
**Release** configuration and scoped to `iphoneos` so simulator builds need no
distribution credentials); an unsigned archive carries no entitlements at all and
`-exportArchive` re-signs it with only the baseline four, which is how a correct
profile still yields a widget that renders nothing.
`.github/actions/ios-signing/check-profile.sh` asserts each profile's app id, App
Group and distribution type *before* the archive, and the export step re-reads
the signed IPA to confirm the entitlement actually landed. Simulator lanes prove
none of it — they sign ad-hoc.

**TestFlight release:** the manually-triggered
`.github/workflows/testflight.yml` (workflow_dispatch, `xcode-27` runner
with Xcode 27.2 — the iPhone Duo layouts need the iOS 27.1 SDK or newer, and
the run fails if the archive doesn't link them) archives the
Xcode project with manual signing (`xcodebuild archive` +
`-exportArchive`, bundle `com.omnibus.mobile`) and uploads the `.ipa`
with `xcrun altool`, stamping the marketing version from the latest `v*`
release tag so TestFlight tracks the server release. Signing is seven
CI-only repo secrets (distribution cert + password, an App Store
provisioning profile for *each* of the two embedded bundles, App Store
Connect API key + key-id + issuer-id) — enumerated in the
workflow file's header comment.

A third job then **distributes** the build, because uploading it does not:
`altool` delivers the binary and stops, an internal group can be set to
distribute automatically but an external group cannot, and a build nobody adds
to one is invisible to every tester on the public link while the run still
reports success. `scripts/testflight_distribute.py` waits out processing,
submits for Beta App Review when the build still needs it (the first build of a
marketing version does), sets "What to Test" from the required `whats_new`
dispatch input, and adds the build to
each group named by the job's `BETA_GROUPS`. It runs on ubuntu — it is pure App
Store Connect API — reuses the same team-scoped API key, and is idempotent, so a
re-run attaches nothing twice. Because that script only ever executes during a
release dispatch against Apple's live API, its suite
(`scripts/tests/testflight-distribute.test.py`, HTTP stubbed, no credentials) is
gated in CI by `script-tests.yml`. Those stubs encode Apple's contract as it
was last observed, and cannot notice it changing: `GET /v1/builds/{id}/betaGroups`
answered for months before App Store Connect began enforcing that relationship
as write-only and returning `FORBIDDEN_ERROR`, and the suite went on passing
against the stub while every real dispatch failed short of attaching anything. Membership is therefore read from
the builds side (`filter[id]` + `filter[betaGroups]`), and a live dispatch stays
the only place the contract is genuinely exercised. A daily companion workflow
(`testflight-feedback.yml`) turns new TestFlight screenshot feedback into
GitHub issues via `scripts/testflight_feedback_to_issues.py`. Its dedupe is one
listing of the `testflight`-labelled issues (open and closed) whose bodies carry
the `asc-feedback-id` marker, not a Search API call per submission: search is
capped at ~30 requests a minute, and once the backlog passed that the tail of
every run 403'd and — because the check then *proceeded* — refiled the same
submissions daily. A listing that fails aborts the run instead. Its suite
(`scripts/tests/testflight-feedback.test.py`) is gated by the same
`script-tests.yml`.

## The book page

`Features/BookDetail/` draws the stage (the book standing on a blurred wash of its
own cover, with your place in it), then Overview, Reviews, Highlights and Files under
a tab strip that pins below the top bar, and a primary action that never scrolls
away. On a page wide enough (any phone on its side, the iPhone Duo opened flat, an
iPad) the stage and its action take the leading pane and the tabs the trailing one,
split at the hinge when the Duo is partly folded (`PaneSplit`, see
[iPhone Duo](#iphone-duo)). The web page's `book_detail_scroll_stops` marquee has no iOS
counterpart, so the setting has no row in iOS settings; the field stays on the wire
for the web.

Colors come from the book, at fixed lightness steps (`Palette.bookRibbon`,
`bookText`, `bookDeep`, `bookFill`) with hue and chroma from
`Palette.accented(byCoverOf:)`, and fall back to the theme's own ground, so the page
reads on all four themes. Every section is its own `Cache.live` read in
`BookDetailModel`, so nothing on the page waits on anything else.

What the page can't state is left out rather than filled in. The household's activity
says how long and how lately a reader has been in a book, never how far, because
`GET /api/books/{uuid}/household` carries no position or status. The stage's rating
takes the server's summary when it sends one, and below `SUMMARY_MIN_RATINGS` the
mean of the ratings the tab already lists.

A finished book's card points at one thing next, decided in `FinishCopy.target`: a
review until you have rated, then the next unfinished book in the series, then a look
back at a series read to the end. It says nothing while your review or the series'
read states are still unknown, rather than point somewhere and move. The burst goes
off only when the book becomes finished with the page up, and stays until you leave.

The status pill's menu lists the six reading statuses (`ReadingStatus`), Rereading only
once a read has finished, each with its glyph from `StatusGlyph`, drawn in code and
rendered once to a template image because a menu row takes an image, not a view. On a
finished book, Reading, Rereading and the stage's Read again / Listen again open the
Reread prompt (`RereadSheet`) instead of writing. The Your reading card shows the reads
line ("3 reads · Started Dec 1, 2026", `DetailStats.readsLine`) in place of its status
line, and a Reading log row that opens `ReadingLogSheet`: the reads as ribbons on a rail,
newest first and scrolling sideways past three, and the picked read's sittings
(`GET /api/reads/{id}/sessions`) with Delete read behind a native alert.

The metadata editor is one sheet, opened from the More menu or a book cell's long
press. Nothing writes until Save: the fields wait in `MetadataDraft` and a replacement
cover in `StagedCover` beside it, so "N unsaved changes" and Discard mean the same for
both, where the web editor writes a cover the moment it is picked. A save posts the
fields, then the cover, so a cover the server can't fetch leaves only itself unsaved.
Fetch metadata turns the same sheet rather than opening another on top of it. In an
edition's comparison the blanks it would fill start ticked and the values it would
replace don't. Applying moves the ticked rows into the draft and stays put, so the
next edition compares against what the last one filled in.

The Highlights tab opens with the book map the web's does. Its rules are pure Swift in
`BookMap.swift`, `HighlightList.swift` and `HighlightsBrowse.swift`, ported from the web's
`bookMap.ts` and `highlightList.ts` with their test cases, so the two clients put a passage in
the same chapter. The columns come from the alignment's table of contents, else from
`GET /api/ebooks/{uuid}/chapters` (a PDF's outline, or sections and page ranges when there is
none) — read when the tab first opens, not with the page — and nothing is drawn until both
reads and the reader's position have answered (`BookMapRules.tabStructure`). The marker takes
the stage's own percent, so the two never disagree. The open rule is taken once when the map
first draws, so opening a chapter never reorders the rows under the reader's hand. What each
sort and search reads off a highlight (its document, its place in it, its note's text) is
indexed once when the highlights arrive (`HighlightIndex`), not on every redraw.

The same map lists other readers' highlights, and a club's Highlights tab is the same map. The tab's
body is `HighlightsBrowser`, fed a `BookMapItems`: what it counts (marks, row counts, the open rule,
the All view) and what it lists beside them uncounted. The book page counts the reader's own
highlights and lists clubmates' unlocked ones beside them; a club's tab counts every highlight on
it. A `SharedNote` becomes a highlight-shaped item (`SharedNote.asHighlight`), placed by its range,
else by the spine document and chapter title the server filed it under with its passage order kept by
`HighlightIndex` positions, and it opens in the book at that range; `SharedNoteIndex` looks up its
writer by id for the card's byline and the faces over its column. The book page's select mode
(`HighlightSelection`) ticks only what the
filters show and drops what a filter hides; sharing goes through the bulk audience route in one
request, recolour and delete through the outbox one highlight at a time. The book page stays quiet
(`NoteAudienceChoice.isQuiet`) for a reader in no club, with nothing shared and no shared highlight
to see: no audience tag, "Who can see it", select-to-share or locked count.

Search works with or without a map: a book with no map (one document, no text, chapters that failed
to load) lists its highlights flat in book order with the same field, scopes and colour filter,
through the same `HighlightList.filtered`. The page keeps its action bar under the keyboard while
the field has focus (`ignoresSafeArea(.keyboard)`, driven by the browser's `onSearchFocus`), so the
results above it stay in view. Cancel swaps search's controls back for the tab's, which are a
different height, so it scrolls the results back to where they stood (`holdResults`).

## Reader

**Why the reader is a WebView.** iOS ships no EPUB renderer, and epub.js already
produces the CFI positions the server's `epub_cfi` / `epub_cfi_range` contract
expects — so replacing it would mean reimplementing pagination *and* CFI
generation compatibly. Assets and book bytes are served over a custom
`omnibus-reader://` scheme so epub.js sees one same-origin space and needs no
cookie. Everything around it — chrome, gestures, sheets, persistence — is
native.

**Comics skip the WebView entirely.** A CBZ is images, so `Comic/` pages them
natively (pinch zoom, paged `TabView`) against the server's per-page endpoint,
or against the downloaded archive via **ZIPFoundation** — the app's only Swift
package dependency, pinned in the project's `Package.resolved`. Positions ride
the same Epub-format progress row as every reader, as a `comic-page:N` anchor
plus the cross-surface percent (`omnibus_shared::comic_page_anchor`), and a
downloaded archive is CRC-verified before it replaces anything on disk.

**PDFs are native too, on PDFKit.** A PDF-only book (the last rung of the
shared EPUB > CBZ > PDF ladder, `Book.opensAsPDF`) opens in `Reader/PDF/`: a
`PDFView` in single-page mode behind a page view controller, so the platform
does paging, zoom and text selection. Positions ride the Epub-format progress
row as a `pdf-page:N` anchor plus the cross-surface percent, exactly as comics
do. Highlights are the web reader's `pdf:{page}:{quads}` anchors — quads in PDF
user space on the *unrotated* page, the frame `PDFSelection.bounds(for:)` and
PDF.js's rotation-0 viewport share — painted as `PDFAnnotation` highlights
whose `userName` carries the row's handle so a tap finds it again; bookmarks
are `pdf-page:N`. Offline, `/file` serves the PDF for a PDF-only book and the
download is checked structurally (header, `%%EOF`, a parse with pages) before
install — no CRC exists to check, per rule 09. Streaming opens fetch the whole
file into a validator-keyed cache and open it by URL, never from a `Data`.

**Selection is drawn by the app, not by WebKit.** WebKit's text interaction
is switched off for the whole reader web view (`isTextInteractionEnabled =
false` in `ReaderWebView.makeConfiguration`, #2655): a long press the glue
declines — above the first line, on an illustration — otherwise fell through
to WebKit, which selected the section iframe as one block and washed the whole
page. The host page and the glue's per-section baseline stylesheet also declare
`user-select: none`; both predate the switch and are kept as belt and braces,
but neither is what stops the recogniser. The glue runs its own engine instead:
`beginSelectionAt` / `extendSelectionTo` / `beginEdgeDrag` own the range and
report per-line rects in web-view coordinates, and
`Reader/ReaderSelectionLayer.swift` draws the tint, the handles, and the
`PassageAnchor` the menu hangs off. WebKit's selection is unusable here for two
reasons: its handles and loupe are laid out against a section iframe as wide as
the whole chapter, so in a paginated book they land in the wrong column, and its
long-press recogniser fights the glue's drag-to-turn handler for the same touch.
Three contracts follow the system text view's. The long press and the drag
that continues it move by the *word*; the handles that come up afterwards move
by the *character* (`sel.granularity`), so a comma can be left out and a word
split. A range may cross the page break: resting a finger or a handle in the
outer sliver of the stage past the text (`trackEdge` / `turnWithinSection`)
turns the page after a beat and runs the range on, and keeps turning while it
stays — within the section only, since a CFI range cannot span two documents,
and never for an RTL book, whose engines page with negative scroll offsets and
which the swipe handler likewise keeps on the classic at-release turn. The zone
arms only once the finger has travelled (`noteDragTravel`), because a selection
ending at the right margin puts its handle inside the zone already and a reader
who merely grabbed it would have the page turn out from under them.
The glue then reports only the rows on the page in front of the reader, with
each of `start` / `end` null while that end is on another page, and the held
handle stays in the SwiftUI tree offstage so its gesture survives the frame
its caret is gone. And every rect is measured off the *text* (`textRects`),
never `Range.getClientRects()`, which also returns the border box of any
element the range wholly contains — a middle paragraph, an image — and painted
a three-paragraph selection as a block over the second. The same walk is
patched into epub.js's marks (`patchMarkRects`), whose own filter kept that
block and dropped the text boxes inside it. Highlights stay epub.js marks (they
ride the page-turn transform, which a native overlay would not); their look is
one host-document rule, `markStyleCss`, which switches blend mode with the
reading theme.

**The glue is forked.** `omnibus-ios/omnibus/Reader/Web/epub-reader-glue.js` is a
copy of `frontend-js/src/vendor/reader/epub-reader-glue.js`, and the two have diverged:
the iOS copy carries `sectionRanges` / `pagesLeftInSection`, the host's
`minSpreadWidth` init option, plus the whole selection engine above, and the web
copy has since moved its pagination onto `location.start.displayed` and still
uses WebKit's own selection. Changing one does not change the other — check both
when touching reader behaviour. The
annotation repaint (`repaintAnnotations` / `scheduleAnnotationRepaint`, re-measuring
marks after a typography or webfont reflow that epub.js does not reframe for) was
one such gap: it existed on web only until #2193 ported it, and the iOS copy also
schedules it from the stage-resize watch, which the web copy does not. The
typeface layer — the `fontsHref` init option, `applyFontFamily`'s per-section
`__omnibus_font` override, and `inlineFontReplacements`' `data:` rewrite of
epub.js's resource table plus its `spine.hooks.serialize` gate — was added to
both copies by hand, which is the only way to add anything here.

**The page is booted more than once per book.** iOS reclaims the web-content
process of an app that has been in the background a while, and `reader.html` is
loaded again when the reader comes back — announcing `hostReady` a second time
and taking the stage's whole state with it. So nothing a boot reads may be a
snapshot of the open: `ReaderController.restoreCFI` tracks every relocate rather
than holding the CFI `configure` was given (booting the fresh page at the opening
position undid the session's reading, and the relocate that followed persisted
and pushed the revert), and the marks the outgoing page had painted go back on
the pending queue. `webViewWebContentProcessDidTerminate` makes the recovery
explicit, deferring the reload past a backgrounding rather than feeding a fresh
process to the same reclaim.

Typography is the third thing a boot carries, and it is shaped differently from
the other two: it *is* a snapshot, because `bootScript` has to hand the glue one
complete set of options in a single call. So the boot records what it handed over
in `ReaderController.appliedSettings`, and `ready` re-syncs the difference. Both
halves of the reboot window matter and each is carried by a different mechanism —
a change made before the replacement announces `hostReady` rides the boot options
(`bootScript` reads `settings` live), and one made after it announces but before
it paints rides the re-sync. Dropping the second left the settings sheet showing
one size while the page rendered another until the next reboot (#2191). A new
`ReaderSettings` field therefore has to be added in three places, not one:
`bootScript`'s options, `settingsScripts`' diff, and the tolerant decoder.

`appliedSettings` is `nil` whenever no page is holding our typography, and the
two page-death paths each clear only their own half of that — `prepareForReboot`
drops `isReady` and leaves the view, `teardown` drops the view and leaves
`isReady` — so the gate is `hasLivePage`, which asks both, never one alone.

## Home

The first tab is a page of widgets the reader arranges (`Features/Home/`). The
pieces, and why they are shaped this way:

- **The layout is local configuration.** `HomeLayout` is saved as JSON in
  UserDefaults and never queued: under rule 08 it is configuration, not content,
  so it does not touch the outbox and is not synced between devices. It reads
  back in three steps (parse, clean, reconcile), so one bad item drops itself
  and a layout from a newer app resets to the Starting Set with a toast. Each item
  stores its cell, a column and a row, so a reader can leave a cell or a row empty;
  an old ordered layout is placed once, in its order, and saved back with its cells.
- **Availability is a render filter, never an edit.** A kind whose feature is off
  (clubs, book requests, a camera) is left out of what is drawn and offered, but
  stays in the saved layout, so it returns at its place when the feature does.
  Unknown is not off: clubs count as off only after the server says so.
- **Widgets sit at their saved cells, in two arrangements.** `visiblePlacements` keeps
  each widget at its cell and puts one whose cells another took, or that was saved off
  the grid, at its first gap; nothing backfills. `pack` only places an old ordered layout
  and the Starting Set. `HomeArrangement.resolve` then chooses one scroll or two pages
  from the room a window has (pages at least a 375pt phone wide, and four rows), and
  `paginate` cuts the layout's rows into pages, empty rows included, a two-row widget
  that would take a page's last row starting the next page whole. On the
  Duo each page keeps to its own screen, both as wide as the narrower one, the hinge
  standing in for their inner margins; Home reads the hinge even opened flat
  (`GeometryProxy.hinge`, which counts the inactive region), so the pages don't move
  as the phone folds. Current Read at 3x2 is the Library's Continue hero, drawn as
  tall as its card and dots, and the rows under it move up by what that saves.
- **Each widget loads alone.** `WidgetLoader` shows the replica's value at once,
  replaces it as the server answers, and keeps it if the answer fails; the reads
  the replica doesn't hold keep their last answer in memory for the session,
  which sign-out clears, and a fetch still in flight at sign-out doesn't write its
  answer back. `HomeModel` holds the working copy edits change and
  writes it once, on Done.
- **A widget fits its card.** Covers, fans, pies and bars take their size from what the card
  leaves, and a line that is only a nicety goes when the card runs short (`ViewThatFits`): a card
  taller than its cell spills over the cells around it. `HomeWidgetsFitTests` lays every widget
  out at every size in the cells of the narrowest page Home draws (`homeMinPageWidth`, 375pt).
- **Edit mode's gestures share the touch.** A widget is lifted by UIKit's long press
  (`LiftGesture`), which claims a touch only once the finger is held still, so a swipe that starts
  on a widget scrolls and a quick tap opens its sizes; SwiftUI's long press sequenced before a drag
  held every touch. A lifted widget lands only on empty cells, the ones whose top left is nearest its own
  (`dropTarget`), and nothing reflows while it is held, so there is nothing to swap back and forth.
  Edit mode adds two empty rows under the last widget to drop into.
- **Where a tap goes** is a table on `HomeWidgetView`: a header opens the screen
  its widget summarises, and Library and Search hand the tab a sort or a focus
  request through `Presentation`. The sort lasts for that visit: leaving the
  Library brings back the reader's own, and a sort they change meanwhile saves
  only that field. A tab asked for this way opens on its root, not on whatever it
  had pushed. The Requests widget's + Request a book button, and its empty state
  for a reader who can start requests, push Requests the same way, with the
  Request a book sheet up once the list has loaded.

DEBUG builds add `omnibus://debug/screen/home`, `home/edit` and `home/add`, and
the `--uitest-home-fixtures`, `--uitest-home-corrupt`, `--uitest-book-requests` and
`--uitest-home-camera` (offers Scanner on a simulator, which has no camera) launch arguments `omnibusUITests/HomeUITests` runs against.

## iPhone Duo

The foldable has a compact outer display, a large inner one with a hinge down its
middle, and a system that runs bars down the side of the screen in most poses. What
the app needs to know of that is behind one seam, `Design/DuoLayout.swift`:
`EnvironmentValues.sideBarEdge` (the edge the system runs its bars down, or nil) and
`GeometryProxy.activeFold` (where a partly open hinge divides a view; `hinge` also
finds it opened flat). Both wrap iOS
27.1 SDK APIs behind `#if canImport(UIKit, _version: 9127.0.85)`, so an older SDK
builds the app unchanged and every answer is "none".

- **Tabs.** `OmnibusTabBar` replaces only a bottom tab bar, the one `.hidden` really
  hides. Where the system draws its own whatever it is told (down the side, or across
  the top on iPad, as `tabBarPlacement` reports from inside a tab) that bar is shown
  instead, from the titles and symbols `MainTabView`'s tabs carry, and the mini player
  moves into that bar's own slot for it (`tabViewBottomAccessory`), a glass capsule the
  system places for the bar's shape; a full-width dock took a fifth of a folded phone
  held sideways. `TopEdgeScrim` shrinks to a soft edge,
  since the status bar it grounds has moved into that column.
- **The side column.** It is safe area, so anything that stops at the safe area stands
  as a black strip beside it. Washes, scrims and bar slabs are built from `fullBleed`
  or `slabBackground` (`Design/Components/SideColumnSurfaces.swift`), which always run
  under both sides; sideways rails are a `SideRail`, which fades out where the column
  begins (a no-op without a side bar, so a notched iPhone's rails still run edge to
  edge, and on an edge that stops short of the column, like a chip row's after its
  label). A screen never writes the side-column code itself.
- **Splits.** `PaneSplit` and `PlayerArrangement` are pure geometry: two panes either
  side of a vertical fold, or a share of a wide view, else one column. The book page
  and the player use them; the player also puts its artwork above a horizontal fold.
  Both draw one backdrop across the panes, and the book page's two bars lay no slabs
  of their own, the page fading out under each (`barEdgeFade`): a slab or a
  pane-clipped halo ended at the pane's edge as a hard line through the wash.
  Stats and You, long pages of sections, spread across two pages
  (`SpreadPages`, on `PaneSplit.spread`) folded like a book or opened flat on their
  side, each page scrolling alone so Stats' band headers still pin inside the page
  they govern. The book page and both spreads pick one pane or two from the
  keyboard-down size (`PaneGeometryReader`): read live, a field's keyboard flipped an
  upright iPad to two panes, which rebuilt the field, dropped its focus and flipped it
  back. On a Duo opened on its side the keyboard shortens even that size, so a size that
  only got shorter keeps the last one (`PaneGeometry.settle`). The player's arrangement, `CoverGrid` and `onFoldSpanChange` still measure live.
- **Full-screen surfaces.** The reader and the player, which no tab bar shows on,
  take the side column back: the system reports what really occludes it as
  `ReservedRegion`s of kind `.occlusion` (the status bar's housing, and the camera
  inside it), and only those are cleared. The reader hands `#stage` its insets
  (`ReaderScreen.reclaimingSideColumn`, `--rd-inset-*`) and clears the camera alone,
  keeping its status bar hidden there rather than showing it with the controls, so the
  page width never changes with them or with the player sheet shown over the reader
  (`ReaderController.hidesStatusBar`); the player's top bar and controls keep off both
  (`clearsOcclusions`).
- **Rows across a fold.** `FoldSpan` centres a row on the hinge, the wider side giving
  up its excess, as the system's own split views do. `CoverGrid` lays an even column
  count either side of it (`FoldGridLayout`), the continue carousel puts one card on
  each page (a lone card keeps to the leading one), and Search's Browse tiles split
  two and two, so nothing bends down the middle.
- **Reader.** Opened flat or held like a book the inner display is wide enough for
  Two Pages, whose spine lands on the hinge; it already reads the hinge
  (`ReaderStageView.observeHinge`) to say a spread appears once the phone is unfolded.
  Opened, the window keeps an 82pt top inset with the status bar hidden while the
  reader's own view gets none, so showing the bar would move the page down; the
  reader judges the bar's room from its own view and keeps it hidden there.

Device Hub (Xcode 27's Simulator) folds and turns the simulator by hand; scripts do it
with `scripts/ios-pose.sh` (`open`, `close`, `half`, `hinge <deg>`, `rotate <orientation>`,
`show`, `screenshot <file>`), and a screenshot tour with `pose(…)`
(`scripts/ios-validate.sh tour <Tour> --duo`, the `ios-validate` skill). Device Hub's
hinge slider and orientation picker each post one vendor-defined HID event (usage page
0xFF61, usage 0x5B, a serialized `{source, type, value}` dictionary) that the
simulator's locationd turns into the CoreMotion hinge angle and the device orientation;
`scripts/lib/ios-pose-helper.m` posts the same event from inside the simulator
(`simctl spawn`). It is private API found by disassembly, so a new Xcode may move it:
`just ios-sim-test` checks only the script logic, a tour checks the real thing. The Duo
ignores `devicectl device orientation set`, which plain iPhones follow, and the
`omnibus://debug/orientation/<portrait|landscape>` link (`App/DebugOrientation.swift`)
turns only the app, so prefer a real rotation.

With the phone open, XCTest's `XCUIScreen.main` and `XCUIApplication.tap()` still
address the dark outer display: tap elements rather than the app, and shoot through
the host (`ios-pose.sh screenshot`, which picks the display `devicectl device info
displays` marks active), or with `simctl io <udid> screenshot --display=primary`
(outer) or `--display=primary-1` (inner). Don't toggle a display with `simctl io …
screenConfig power`: it left both screens dark until the device was rebooted.

## Models and offline

**The models are hand-mirrored, so they drift silently.** `Models/` restates the
`shared/` wire DTOs in Swift with no generator and no compiler tying the two
together, so a change on the Rust side surfaces only at runtime, never as a
build error: a request missing a field a handler now requires gets a 422, a
response field renamed or removed fails as `APIError.decoding`, and a new enum
variant can vanish into a `#[serde(other)]`-style fallback. `omnibusTests/ScanCodecTests.swift` is the pattern for pinning one of
these contracts — assert the encoded keys a handler requires, and that every
enum variant the server can answer with maps to its own case rather than the
catch-all. Worth adding wherever a mismatch would fail quietly.

**Simulated offline.** `Offline/DebugOffline.swift` is a DEBUG-only switch that
fails the whole `/api/*` client — and `AuthService.probe`, so nothing quietly
reconnects — with the same `APIError.offline` a real outage produces. It is
flipped by the `--uitest-offline` / `--uitest-online` launch arguments or an
`omnibus://debug/offline?on=…` URL, persisted so a relaunch keeps it, and read
back out of the app's own preferences plist by
[`scripts/explore/ios.sh`](../scripts/explore/ios.sh). It does **not** cover the
background download session. `scripts/ios-release-guard.sh` (`just
ios-release-guard`) asserts it and the other `--uitest-*` hooks are absent from
a Release build; the lane's contract is
[`docs/qa/agentic_exploration/ios_lane.md`](qa/agentic_exploration/ios_lane.md).

**Screen links.** `App/DebugScreenLink.swift` is a DEBUG-only
`omnibus://debug/screen/<tab>/<screen>…` link that selects a tab and pushes a
stack on it, so a scripted screenshot tour reaches any screen without tapping
its way there. `MainTabView` applies it once it is on screen, so a link that
arrives during launch waits. Tours run through
[`scripts/ios-validate.sh`](../scripts/ios-validate.sh) on a simulator of each
worktree's own; the recipe is the
[ios-validate skill](../.claude/skills/ios-validate/SKILL.md). The release guard
covers this hook too.

**Clubs are online-only.** Clubs (a row under You › Library while clubs are in
beta, not a tab) and club pages (`Features/Clubs/`)
read and write through `ClubsAPI`, straight to `APIClient` with no `Cache.live`
and nothing in the outbox, so offline they show the empty state the moment the
client's back-off throws `APIError.offline`. `ClubsAvailability` remembers the
server's last answer: a 403 with the body `clubs_disabled` (the admin switch)
hides the row and closes any club screen left open, any club read that answers
brings it back, and an offline launch
keeps the last answer so the offline state stays reachable.

**An audience rides the highlight, not the outbox.** Who sees a highlight is
part of it, like its colour: the reader's passage menu has a Seen by row
(`AnnotationMenu`, EPUB only), and the choice travels in the queued
`CreateHighlight` as `audience`, so one made offline shares when it lands (the
server drops any club you've left by then). A highlight can go to several clubs
at once: `SetAudience` carries a club id list and `toggling` is the one rule
every picker follows — clubs combine, Only me and Everyone clear them. The
default and the options come from `NoteAudienceChoice`, fed by `MyClubs`, the
last `GET /api/clubs` answer held in memory only. Changing an existing highlight's
audience — "Who can see it" on the book page, the club's Highlights tab or the
passage menu, and the book page's select-several — goes straight to
`PUT /api/highlights/{id}/audience` or the bulk route and is off while offline.
Other readers' highlights are read online-only (`ClubNotesModel` for the club,
`BookDetailModel.sharedNotes` for the book, and the EPUB reader below).
Both tabs lay them out on the Book Map (see The book page above); the
club's reads its columns from `ClubDetailModel`'s chapters and table of
contents, and waits on them as the book page does.

**The EPUB reader marks others' highlights.** `SharedHighlightsModel` asks
`GET /api/books/{uuid}/shared-notes` for them with `through`, the CFI where the page on
screen ends (`endCfi` on the relocate payload), when the book opens and again only once a page
ends past the furthest one asked about, so nothing past the reader's screen or saved place
reaches the phone. The server's answer always covers everything up to there and replaces the
last. It is best effort like the club reads: straight through `APIClient`, one request at a
time, kept in memory for the session, silent when it fails, and never asked for offline or
when the account's "Others' highlights" setting is None. Book clubs filters by `audience` on
the phone, so changing the setting asks nothing. The setting
(`UserSummary.othersHighlights`) is the account's, not one of `ReaderSettings`; the reading
sheet and User settings share its menu and its save (`savesOthersHighlights`).

The marks are drawn by `Reader/Web/shared-highlights.js`, the one script the web and iOS
readers share: a byte-for-byte copy of `frontend-js/src/vendor/reader/`'s, which a test in
`tests/ios_glue/` compares. It checks each highlight's words against the page's, joins those
that overlap, or touch within a paragraph, into dotted lines, draws them in an SVG layer of
their own over the section (never as epub.js annotations, which would replace the reader's own
highlight on the same range), and answers a tap with the line's notes grouped by passage.
Change both copies together. The glue says when to draw: after a section renders and wherever
`repaintAnnotations` re-measures. A quick tap on a line reaches `ReaderController` as
`AnnotationTapData.line`, beside the reader's own highlight at that point when there is one,
and `AnnotationMenu` lists it (`SharedLineList`, `SharedHighlightsList`) above the reader's
own note, colours and actions; only the list scrolls (`PanelPlacement.listHeight`). The menu
stands above or below the passage, or over the facing page of a spread when neither has room,
as on an open Duo; it covers part of a passage only when that fills its page or runs across both.
A hold never gets that far, so it selects text as it does anywhere.

**Read status is predicted, then corrected.** A status comes from the book's reads,
which the server keeps, so a choice or a delete made here is run through `ReadRules`
(the server's `derive` and choice table, ported to Swift and tested against the same
cases) to show its result at once, offline included, and the server's status and reads
replace the prediction once the write lands. A prediction can be wrong: whether
switching away from a read removes it or closes it as DNF depends on reading other
devices may have added. Every status, position and session write carries the book's
read handle (`ReadHandleStore`), so a read opened offline can be deleted offline by
handle. A new handle is minted whenever the current read closes or is deleted, and
before any write that may record a read while a listed read already carries the handle
(another device finished the read it named), so every read the replica shows can be
named by id or handle. Once a status or delete lands, the sweep refetches the book's
status and reads, background drains included, and an open book page re-reads them. A
status filter, like a shelf filter, needs the server: the mirror holds no statuses.

**Offline writes** follow [rule 08](../.claude/rules/08-offline-writes.md): the
`OpKind` outbox in `Offline/SyncEngine.swift` carries per-user content state
only, never configuration and never commands. `OutboxScope` in `Offline/Cache.swift`
declares each kind's blast radius, and `Offline/ReplicaInvalidations.swift` applies
the same declaration to mounted screens: each `SyncEngine.write` announces its kind,
and the Library home's rails re-read the keys it moves. `omnibusTests/OfflineSyncTests.swift` and
`omnibusTests/DebugOfflineTests.swift` cover them,
and `omnibusTests/ReaderSelectionTests.swift` pins the selection payload the glue
posts plus the passage-menu placement rules;
`omnibusTests/ReaderNativeSelectionTests.swift` pins the two guards that keep
WebKit's own selection off (#2655). CI runs the suite via
`ios-tests.yml` ([rule 01](../.claude/rules/01-dev-environment.md)); to run it
locally:

```bash
xcodebuild test -project omnibus-ios/omnibus.xcodeproj -scheme omnibus \
  -destination 'platform=iOS Simulator,name=iPhone 17' -only-testing:omnibusTests
```

**Diagnosing an iOS test failure that only happens in CI.** An assertion message
— XCUITest's or a Swift Testing `#expect`'s — reaches neither xcodebuild's
stdout nor the JUnit report (JUnit records a bare `Parallel test failed`), so a
red iOS job tells you *which* test failed and nothing else. The message lives
only inside the `.xcresult`, which CI uploads for the failed suite (`unit-xcresult`,
`ui-xcresult`); download it and read it back with `xcrun xcresulttool get
test-results tests --path <suite>.xcresult`. The test host's own `print` output
is in there too, under `xcrun xcresulttool get log --type action` — under
simulator clones it is relayed nowhere else. The same applies locally:
`scripts/ios-test.sh` leaves the bundle at
`.claude/runtime/ios-tests/<suite>.xcresult`, and that — not the terminal output
— is where the assertion is.
