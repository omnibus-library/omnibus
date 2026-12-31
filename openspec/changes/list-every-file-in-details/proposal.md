# Proposal

## Why

On iOS and Android, the Files tab's Details list has a "File" row that names one file: the book's primary file, its EPUB when it has one. A book holding an ebook and an audiobook, or an audiobook split into parts, shows only that one name. Neither client lists the book's other files anywhere, so a reader can't tell from the tab which files the library holds. Web already lists every file.

## What Changes

- On iOS and Android, the Details "File" row becomes a "Files" row whose value lists every file the book holds, one filename per line, extension included.
- Lines are grouped by format and follow the files' order within a format. Each filename wraps onto at most two lines and is cut in the middle beyond that, so the part numbers in names like "… Part 07 of 12 (Unabridged).mp3" stay readable.
- A book with more than four files shows the first four and a "View all <count> files" button that expands the row in place; expanded, it reads "Show fewer". The row starts collapsed each time the page opens.
- Copying the Files value (Android) and reading it with VoiceOver or TalkBack cover every filename, collapsed or not.
- A book with no file still has no Files row.
- Web is unchanged. So is iOS's "On this phone" section, and Android gets no such section, since it has no offline downloads yet.

## Capabilities

### New Capabilities

None.

### Modified Capabilities
- `book-files-tab`:
  - The iOS/Android File row requirement is renamed and rewritten to list every file.
  - The iOS/Android Details list requirement changes its row order and line cap for the Files row.
  - Android's copy and TalkBack requirement covers the multi-line value.
  - The Android tab-contents scenario now expects every file.
  - A new iOS/Android requirement caps a long Files list at four, with "View all <count> files".

## Impact

- **Android** (`clients/android/`):
  - the Details row model and its builder (`feature/bookdetail/files/details/`);
  - the row view (line cap, per-line middle cut, copy and TalkBack text);
  - the row label string;
  - their unit, instrumented and screenshot tests.
  - It reads `Book.bookFiles`, which the client already decodes.
- **iOS** (`omnibus-ios/`):
  - `BookFilesCopy.details` and the Details row view in `BookFilesTab.swift`;
  - `BookDetailDerivationsTests`.
  - It reads `Book.bookFiles`, already decoded.
- **Server, REST contract and web:** no change. `book_files` already carries each file's `filename`, `format` and `ordinal`.
