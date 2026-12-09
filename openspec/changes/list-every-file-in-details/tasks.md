# Tasks

## 1. Android: build the Files value

- [ ] 1.1 In `feature/bookdetail/files/details/DetailRows.kt`:
  - Change the item's value to a list of lines.
  - Rename `DetailRow.File` to `DetailRow.Files`.
  - Build its lines from `book.bookFiles`: `<filename>.<format lowercased>`, sorted by format (case-insensitive) then ordinal. Leave the row out when there are no files.
  - Rename the label string `book_detail_details_file` to `book_detail_details_files` = "Files".
  - Verify with `./gradlew test`, `BookDetailRowsTest` cases:
    - EPUB + M4B gives both lines, EPUB first;
    - three M4B parts out of order come back in ordinal order;
    - a mixed-case format gets a lowercase extension;
    - a book with no `bookFiles` has no Files row;
    - the existing cases still pass, with File replaced by Files.

## 2. Android: draw, copy and read the lines

- [ ] 2.1 In `DetailRowView.kt`:
  - Draw one `Text` per file, each fitted to two lines with `fitMiddle`.
  - Make Copy store every whole line joined with `\n`, through `WholeValueClipboard`.
  - Make the TalkBack description read the label, then every line.
  - Verify with `BookDetailsTest` (`./gradlew connectedAndroidTest`): Copy on a Files row with a cut filename stores every filename, one per line; TalkBack's description holds "Files" and both filenames.
- [ ] 2.2 Collapse a Files row with more than four files:
  - Show the first four, then a "View all <count> files" / "Show fewer" text button. Add the strings to `strings.xml`, with a plural for the count.
  - Hold the state in `rememberSaveable`, scoped to the row.
  - Keep the button outside the merged row semantics.
  - Verify with `BookDetailsTest`:
    - 13 files show 4 and "View all 13 files";
    - pressing it shows 13 and "Show fewer", and pressing again shows 4;
    - 4 files show no button;
    - a collapsed row's Copy and TalkBack description carry all 13 filenames;
    - recreating the page's composition starts collapsed.
- [ ] 2.3 Add a two-file, a long-filename and a 13-file book (collapsed and expanded) to `BookDetailsScreenshotTest`, then re-record with `./gradlew updateDebugScreenshotTestDefaultTestSuite`. Verify that `./gradlew testDebugScreenshotTestDefaultTestSuite` passes and that the reviewed references show each file on its own line, with the long name wrapped to two lines and the 13-file row showing four lines and the button.
- [ ] 2.4 Verify that `./gradlew lint` passes.

## 3. iOS: build and draw the Files value

- [ ] 3.1 In `BookFilesTab.swift`, `BookFilesCopy.details`:
  - Replace `("File", book.filename)` with a "Files" row whose lines come from `book.bookFiles` by the same rule as 1.1.
  - Carry the lines on `DetailStatRow`; ordinary rows hold one line.
  - Verify with `just ios-test`, `BookDetailDerivationsTests`: the cases from 1.1, with `detailsLeaveOutWhatTheRecordDoesNotHold` updated to expect "Files".
- [ ] 3.2 Move the collapse decision (visible lines and button title for a file count and expanded flag) into `BookFilesCopy`. Verify with `just ios-test`, `BookDetailDerivationsTests`: 13 files collapsed give 4 lines and "View all 13 files"; expanded give 13 and "Show fewer"; 4 files give no button.
- [ ] 3.3 In the Details view in `BookFilesTab.swift`:
  - Draw the Files row as one `Text` per file, each `.lineLimit(2)` with `.truncationMode(.middle)`.
  - Over four files, show four plus a "View all <count> files" / "Show fewer" button, with `@State` in the row view, taking the lines and title from 3.2.
  - The combined accessibility element carries every filename; the button stays separately focusable.
  - Verify with `just ios-validate`, run on a Mac. A screenshot tour shows:
    - a book holding an EPUB and an M4B, with both filenames;
    - a 13-file book, collapsed with the button, then expanded after tapping it;
    - the 13-file book collapsed again after leaving and reopening its page.

## 4. Spec check

- [ ] 4.1 Verify that `openspec validate list-every-file-in-details --strict` passes, and that each scenario in `specs/book-files-tab/spec.md` maps to a test from groups 1–3.

## Workflow follow-up

- Archive with `/openspec-archive-change` once the PR 3 implementation merges, which folds the delta into `openspec/specs/book-files-tab/spec.md`.
