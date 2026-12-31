---
paths: "ui_tests/playwright/tests/ios_glue/**, ui_tests/playwright/tests/web_glue/**, ui_tests/playwright/tests/pages/GluePage.ts, ui_tests/playwright/tests/pages/IosGluePage.ts, ui_tests/playwright/tests/pages/WebGluePage.ts, ui_tests/playwright/tests/data/iosGlue.ts, ui_tests/playwright/tests/data/webGlue.ts, omnibus-ios/omnibus/Reader/Web/**, frontend-js/src/vendor/reader/**"
---
# 04b — The iOS reader glue harness

Companion to [04-playwright.md](04-playwright.md). `omnibus-ios/omnibus/Reader/Web/`
— `reader.html`, epub.js and the iOS copy of `epub-reader-glue.js` — is the
native app's reader, and nothing the web app serves. Its only test lane is
`ui_tests/playwright/tests/ios_glue/`, which runs it in the suite's Chromium:
XCUITest cannot see inside the web view, and the iOS unit suite has no DOM.

## How a spec reaches it

- **Serve the files off disk on a routed origin.** `page.route` on
  `http://ios-glue.test/**` fulfils `reader.html` and its four scripts from
  `omnibus-ios/omnibus/Reader/Web/`, unchanged, plus a book. Never copy them
  next to the spec — a copy only tests itself. Anything else the page asks
  for is recorded (`unservedRequests`): on iOS each is a scheme-handler
  failure, and one before `ready` is the "couldn't open" screen.
- **Build the book in memory** with JSZip, shaped to the case. The
  public-domain fixtures are clean Gutenberg markup, which is exactly why they
  never caught #2650: hidden page-break markers, in-body stylesheets,
  `[hidden]` blocks and sheets in a folder apart from the chapters are what
  commercial and Calibre-converted books carry.
- **Replace the host callbacks before `init`.** `reader.html` bridges every
  `__omnibusOn*` callback to a WKWebView message handler that is not there (its
  `send` swallows the error); overwrite the ones a spec reads with ones that
  record the payload on `window`.
- **Drive the entry points the Swift host calls**, in host-window
  coordinates — `OmnibusReader.init`, `beginSelectionAt`, `extendSelectionTo`,
  `endSelectionDrag`, the same calls `ReaderWebView.swift` evaluates. Never
  reach into the glue's closure: a test-only export on `OmnibusReader` is API
  the app ships.
- **Wait on what the glue reports.** `waitForFunction` on the recorded status
  until `"ready"`, never on a timeout. The one exception is asserting an
  absence (no relocate reported movement), which needs a window, and lives in a
  method named for what it waits out (`waitOutRelocateDebounce`).

`pages/IosGluePage.ts` is that harness: its `openBook` does the routing, the
recorders and `init`, and the `iosGluePage` fixture injects it. Its `early`
argument makes host calls in the same tick as `init` — the one way to land one
before the locations pass — or a task after `ready`, where the host sends a held
follow jump (with a reflow of the stage, as a rotation, timed around it). The
book comes from `buildChapterEpub` in `data/iosGlue.ts` (further spine items via
`chapters`, for anything that crosses a chapter; `bookWithSheetFont` for one
whose sheet embeds a font, or whose manifest lists a file the zip lacks), so a
spec supplies only its chapters and its drive.

The one-layout-test rule in 04 is for `tests/flows/`; a glue spec has no page
of its own to lay out. It needs no server, but it runs under the suite's
`globalSetup` like every other spec.

## The web glue's lane

`tests/web_glue/` does the same for the web reader's fork
(`frontend-js/src/vendor/reader/`), through `pages/WebGluePage.ts` on
`http://web-glue.test/`. It is for what that glue draws and hit-tests, which a
story's stand-in glue can't show; the React reader around it is
`EpubReaderPage`. `shared-highlights.js` has a copy beside each glue, byte for
byte, which `ios_glue/shared_highlights.spec.ts` checks. Its cases live here once,
and the iOS lane covers only its own wiring. The calls both glues take are on
their shared base, `pages/GluePage.ts`. Playwright's
`mouse.move` never returns from a drag inside the web reader's frame, which may
not run scripts: drag with `WebGluePage.dragAcross`.

## What it does not prove

It is Chromium, not WebKit. It pins the glue's DOM logic — which text nodes a
walk keeps, what range a token covers, what a payload carries — and nothing
WebKit does differently: touch dispatch, WKWebView's own text interaction
(#2655), `-webkit-` rendering.

## CI

`e2e.yml`'s `changes` filter includes `omnibus-ios/omnibus/Reader/Web/**`, so a
glue-only PR still runs this lane. That path is deliberately **not** in the
bundle cache key: the web bundle never reads it, so such a PR reuses the cached
bundle.
