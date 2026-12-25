---
paths: "ui_tests/**, scripts/e2e-ci.sh, scripts/fetch-omnisync-model.sh, .github/workflows/e2e.yml"
---
# 04f — Playwright: Omnisync

Companion to [04-playwright.md](04-playwright.md): how the specs drive
word-by-word maps without a speech model. The worked specs are
`ui_tests/playwright/tests/flows/omnisync_files.spec.ts` (the Files & Details
line and controls), `omnisync_admin.spec.ts` (the admin card) and
`omnisync_cross_format.spec.ts` (resuming on the matched word).

**Maps come from a stub aligner.** The server runs whatever
`OMNIBUS_OMNISYNC_BIN` names; `just e2e-ci` and `e2e.yml` point it at
`ui_tests/playwright/tools/omnisync-stub.mjs`, plain Node with no
dependencies. It reads the manifest the worker writes and times every
whitespace-separated word of its text, title included, at `3 + i × 0.4`
seconds, on the manifest's own character offsets, so the server reads every
offset back on its own ruler. `paragraphStartSeconds` and `paragraphCfi` in
`tests/fixtures/omnisync_books.ts` mirror the rule: change one, change both.

**The specs steer it through files.** `OMNISYNC_STUB_DIR` is set for the
server and for Playwright alike; the `omnisyncStub` fixture
(`utils/omnisyncStub.ts`) writes `hold-<stem>`, which stops a run of the
audio file `<stem>.<ext>` at 50% until released; `coverage-<stem>`, the share
of the text a run reports (below 0.5 fails it, below 0.9 makes it abridged);
and `audio-<stem>`, the share of the audio (below 0.8 fails it). That is how a spec sees "Waiting to
match · 1 ahead" and "Matching · 50%": hold the book ahead, queue the next.
Without `OMNISYNC_STUB_DIR` the specs skip locally and fail under `CI`.

**The model installs for real.** Turning Omnisync on installs
`omnisync-model-v1` through the same path a server without network takes:
`scripts/fetch-omnisync-model.sh` (also `just omnisync-model`) fetches the
bundle into `.omnisync-model/`, checks it against the pinned manifest, and
`just e2e-ci` (and `e2e.yml`, which caches it) copies it into the server's
`$OMNIBUS_DATA_DIR/omnisync/models/`. The server checks each file against
`pinned_bundle()` and never downloads. No test-only route or setting exists.

**Everything is server-wide, so one test runs at a time.** The switch, the
queue and a book's map are global, so every Omnisync fixture depends on
`omnisyncLock`, which holds the `omnisync` lock (`utils/lock.ts`) for the whole
test and adds three minutes to its timeout for the wait. Fixtures leave the
state as they found it: `omnisyncOn` / `omnisyncOff` end with Omnisync off,
and `wordBook` / `queueBook` remove their maps before and after.

**The books are reserved.** `WORD_BOOK` ("Word for Word") and `QUEUE_BOOK`
("The Patient Queue") in `fixtures/omnisync_books.ts` are EPUB + MP3 pairs no
other spec may read. `WORD_BOOK` has a second complete narration, "Word for
Word, Read Again", a book of its own until the `wordBook` fixture merges it in
(once per server); that is how the cross-format spec gets a reader on another
narration. An audio file is named by its folder, so the dialog and the sync
row say `kathleen_booth_solo.mp3`, while the stub's control files take the
file's stem, `word_for_word`.

**What the line reads.** Its lines run together in one `status`
(`OmnisyncRowComponent.lines`). The controls are found by test id, since a
test asserts each one absent: `omnisync-generate`, `omnisync-regenerate`,
`omnisync-cancel`, `omnisync-remove`. While a match waits or runs the line
offers only Cancel, which keeps a finished map; hold the run with the stub to
reach it. The admin card's switch is named `Omnisync`, with its state
("Omnisync is on") in `omnisync-state`; the rows under it
(`omnisync-details`) exist only while it is on. Turning it off while a book
runs or waits asks first (`omnisync-off-dialog`), so flip, then wrap
`confirmTurnOff()` in `expectMutation`; with nothing to drop it turns off at
once. The note under the switch drops its download sentence once the model is
installed, and the model stays installed when Omnisync is off, so only a test
that installs it first may assert the whole note.
