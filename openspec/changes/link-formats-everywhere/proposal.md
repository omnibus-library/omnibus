# Proposal

## Why

Linking a book's ebook to its audiobook is what lets a reader's place carry across, but only the iPhone app can do it deliberately. Android can't link at all except by setting a sync point. The web lost its linking dialog when it moved to React, so it can show a link but not make, check or undo one (#3147). A book with several audio files can't be linked from either. No spec says how linking should behave, and the iPhone sheet itself shows wrong previews in some states.

## What Changes

- Add a spec for linking a book's formats that binds web, iOS and Android.
- **Android:** a link row on the Files tab, opening a "Position sync" sheet that links, checks, follows and unlinks.
- **Web:** a "Link formats", "Manage link" or "Review link" button in the sync row, opening a "Position sync" dialog. The follow switch stays in the row. Closes #3147.
- **iOS:** fix the sheet:
  - The preview follows the choice on screen, not the saved one.
  - A link driven by the reader's own sync points says so, instead of "0 of N chapters matched".
  - A saved narration whose file is gone falls back to the first file.
  - The mapped marker is dashed, files are shown by name rather than path, a failed load offers a retry, and a linked book's intro no longer says sync is off.
- **All three:** Unlink asks first, and says how many sync points go with it.
- **Server:** confirming a link again keeps the reader's follow setting. Today it always turns following back on. Linking for the first time still turns it on.
- Update the help page on linking, which sends web readers to the iPhone app.

Out of scope:

- Reordering audio files from a client. The server already accepts an order; no client offers it.
- Opening the sheet by itself after a merge.
- What the reader's "Synced here" and the player's "Sync here" say when refused (#1993).
- How chapters are paired (#3348).

## Capabilities

### New Capabilities

- `format-linking`: linking a book's ebook to its audiobook: what linking turns on, the preview a reader checks first, the choice for several audio files, following, unlinking, and what happens offline or when the files change.

### Modified Capabilities

- `book-files-tab`: the web sync row gains a button that opens the dialog, the link row covers Android as well as iOS, and the Android tab's layout makes room for it.

## Impact

- **Server:** `confirm_link` in `db/src/cross_format/link.rs`, and the confirm route's description in `openapi/openapi.json`. No wire change, no migration.
- **Android:** new `feature/bookdetail/files/link/` and `data/audiobook/formatlink/`, plus the Files tab.
- **Web:** `frontend-js/src/pages/BookDetail/`, `frontend-js/src/api/reading.ts`, and the parked linking tests in `cross_format_link.spec.ts`.
- **iOS:** `AlignmentSheet.swift` and its tests. Needs a Mac.
- **Docs:** `site/src/docs/ebook-and-audiobook.html`.
- **In-flight changes:** `list-every-file-in-details` also modifies the Android layout requirement in `book-files-tab` and should archive first (see design.md). `add-omnisync` touches the same web row but does not conflict.
