# Design

## Context

Both clients build the Details list from a pure function over the book: iOS `BookFilesCopy.details` (in `BookFilesTab.swift`) and Android `bookDetailItems` (`feature/bookdetail/files/details/DetailRows.kt`). Each returns label/value pairs, and one row view draws them with a two-line cap and a middle cut.

- **The File row today** reads `book.filename`. The server builds that from the primary `book_files` row, EPUB first, as `<stem>.<format lowercased>`.
- **Both clients already decode `book_files`** into `Book.bookFiles`: `[BookFileInfo]` on iOS, `List<BookFile>` on Android. Each entry has `format`, `filename` and `ordinal`.
- **`filename` is the stem**, without its extension.
- **Order:** the server returns `book_files` ordered by format, then ordinal.

## Goals / Non-Goals

**Goals:**
- Build the Files value from `bookFiles` with the same rule on both clients, so they show identical lines.
- Keep the one-row-per-field shape, so the row stays one TalkBack/VoiceOver item.

**Non-Goals:**
- No sizes, durations or labels per line. Those belong to a future per-format section.
- The expanded state isn't remembered across visits to the page.
- No server or wire change. No fallback for servers that omit `book_files` on the detail read: every supported server sends it.

## Decisions

**A row carries a list of lines, not a joined string.**
- The value becomes a list of strings: one entry for ordinary rows, one per file for Files.
  - Android: `DetailItem.value: String` → `values: List<String>`, or a sealed value.
  - iOS: `DetailStatRow`.
- The view draws one `Text` per line, each with its own middle cut. Copy, TalkBack and VoiceOver use the lines joined with `\n`.
- Alternative: join with `\n` in the builder and let the view split. Rejected because the middle-cut helper (`fitMiddle` on Android) measures the whole value against a line cap, so a long first filename would eat the cut for every line after it.

**Each line is `<filename>.<format lowercased>`, the server's own rule for the primary file.**
- It's built in each client's details builder, beside the other formatting.
- Alternative: show `path`. Rejected because the proposal asks for filenames, and `path` is absent for some old files.

**Sort on the client by format (case-insensitive), then ordinal, even though the server already sends that order.** The spec makes the order a client promise, and the builders are unit-tested on plain values, where the input order is whatever the test supplies.

**Each filename wraps onto at most two lines, then is cut in the middle.**
- This is the same rule as every other Details value, applied to each file on its own.
- Alternative: cut each file to one line. Rejected after the mockup: multi-part audiobooks share a long prefix and suffix, so a one-line middle cut turned every part into the same "A Crown of Swor…Unabridged).mp3" and hid the part number.

**Collapse past four files, with in-place expansion.**
- The builder keeps every line. The view shows the first four plus a "View all <count> files" text button in the accent text colour, under the values and aligned with them. Expanded, the button reads "Show fewer".
- The collapse is view state. It lives in the Details row view, keyed to the book: Android `rememberSaveable`, iOS `@State`.
  - It survives a rotation.
  - It resets when the page is opened again, because the page's composition or view identity is new.
  - It isn't saved anywhere else.
- Copy, TalkBack and VoiceOver read from the full list, not the visible one, so collapsing hides nothing from them.
- The button is its own focusable control, outside the row's merged accessibility element, so it can be activated.
- Alternatives considered:
  - A separate "Files" sheet. Rejected: it takes the reader off the tab.
  - A higher cap. Rejected: four keeps Details about a screen tall on a phone.

**The label is always "Files", even for a single file.** This follows the proposal's wording and keeps a single label string.
- Android renames `DetailRow.File` and its string `book_detail_details_file`.
- iOS changes the literal.

## Risks / Trade-offs

- **[Risk] A book with five files shows a button that reveals one more line.** → Accepted for now. Showing up to five in full is a later spec change if it grates.
- **[Risk] A merged accessibility row that contains a button.** → Keep the button outside the merged element, and cover it in the TalkBack and VoiceOver tests.
- **[Risk] Android's screenshot references for the Details list change.** → Re-record them in the same task and review the diffs.
- **[Risk] The two clients drift in sort or extension rules.** → Each client gets the same unit cases: mixed formats, part order, mixed-case format.

## Migration Plan

Client-only and stateless: it ships with each app release. Rolling back means reverting the client change.
