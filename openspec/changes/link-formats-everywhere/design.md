# Design

## Context

See proposal.md for why. What shapes the approach:

- **The server already does the work.** `GET /api/books/{uuid}/alignment` returns everything the surface draws, and `POST`/`DELETE …/cross-format-link` and `POST …/cross-format-follow` do the writes. Any signed-in reader may call them. Only `audio_order`, which no client will send, needs the edit permission.
- **iOS is the reference** for copy and layout: `AlignmentSheet.swift`, `BookFilesTab.swift` (`linkRow`) and `BookDetailDerivations.swift` (`syncRow`). The bugs listed in the proposal were found by reading that code, not by running it, so each fix starts with a failing test.
- **The web once had this dialog.** The retired client's version is in git at `17f2c0791^:frontend/src/components/alignment_modal/`. Its wording for the sync-points note and the empty preview is reused here.
- **Single-file books can already be linked without the surface**: setting a sync point creates the link (`db/src/cross_format/declare.rs`). The spec records that as intended, so Unlink has to be reachable for a link the reader never confirmed.
- **These writes are configuration** under [rule 08](../../../.claude/rules/08-offline-writes.md), so they never enter an outbox.

### The approved design

Figma: [Feature Proposals › Link Ebook & Audiobook](https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=126-529), approved 2026-12-15.

**Android, the Files tab row**

- [The link row on the Files tab](https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=128-49)
- [The link row in each state](https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=128-103)

**Android, the sheet**

- [Not linked, one audio file](https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=128-125)
- [Several files, in sequence](https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=128-281)
- [Several files, different narrations](https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=128-450)
- [Already linked](https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=128-626)
- [Unlink asks first](https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=128-792)
- [Files changed, offline, light theme](https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=128-861)
- [From 600dp wide](https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=129-498)

**Web**

- [The sync row in each state](https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=129-645)
- [The dialog, linked, several files](https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=129-667)

## Goals / Non-Goals

**Goals:**
- One set of rules for the preview, the match note and the choice, tested the same way in all three clients.
- No new route, wire field or migration.

**Non-Goals:**
- Sharing the lane maths between clients as code. Kotlin, TypeScript and Swift each get their own copy, held together by one table of cases (below).
- A live preview of chapter matching for an unsaved choice.
- Caching the alignment for offline use.

## Decisions

### The preview never uses the saved mapping for an unsaved choice

`anchor_pairs`, `anchor_match` and `audio_chapter_marks` describe the saved link's mode and primary file, or `sequence` when there is no link. iOS applies them whatever is selected, so a changed choice shows the old mapping on the new audio. Each client instead compares the selection with what the response was computed for, and on a mismatch maps percent for percent and shows the estimate note.

*Alternative:* query parameters on `/alignment` so the server previews any choice. More accurate, but it widens the contract for a state that lasts a few seconds, and confirming gives the real answer. It can be added later without changing the spec's other rules.

### One pure function per client builds what the surface shows

It takes the alignment response and the selection, and returns the lanes (length, ticks, segment boundaries, markers), the labels, the legend and the note. The view only draws it. These cases are tested in each client against the same inputs:

| Case | Expected |
|---|---|
| Reading 38%, anchors `[[0.2,0.3],[0.6,0.7]]`, saved choice | mapped 48% |
| The same, unsaved choice | mapped 38%, estimate note |
| No anchors | mapped equals reading |
| Anchors, reading past the last one | interpolated to (1, 1) |
| Stale link | percent for percent, stale note |
| `confidence: user_anchored`, `matched: 0` | sync-points note |
| `matched: 22`, 24 ebook chapters | "22 of 24 chapters matched" |
| Marks present, no match / no marks | the two estimate notes |
| Last listened to file 2 of 3 in sequence | offset by file 1's length |
| Last listened to another narration | no last-listened marker |
| Saved primary not in the files | first file selected |
| No places at all | no markers, "Nothing to compare yet" |
| Label `Frank Herbert/Dune/Dune (Full Cast).m4b` | `Dune (Full Cast).m4b` |

The note's priority is stale, then unsaved choice, then sync points, matched, unaligned marks, no marks.

Ticks closer together than the lane can separate are thinned to at most 48. The old web dialog did the same.

### A single audio file always confirms as `sequence`

The choice is hidden for one file, so a link saved as `narrations` before the other files were removed would otherwise be confirmed with a mode the reader can't see. For one file the two modes map the same.

### Confirming again keeps the follow setting

`confirm_link` sets `follow = 1` on insert and on conflict. Only the insert keeps it. Unlinking deletes the row, so linking again turns following on, which is what a fresh start should do. The comment in `confirm_link` explaining why confirming always turns follow on is replaced.

*Alternative:* each client sends the follow value back after confirming. Two writes, a window where follow is wrong, and every client has to remember it.

### Unlink asks inside the surface on web and Android, with an alert on iOS

It discards sync points the reader set by hand, which can't be recovered. Web and Android swap the body for the question, because the Android design system forbids a sheet over a sheet and allows a second step that confirms. iOS uses the system alert. The count is `link.user_anchors`.

### The web dialog uses the shared `ConfirmModal`

`frontend-js/src/components/ConfirmModal/` already traps Tab, returns focus and holds still while busy. The follow switch stays in the sync row, where #3147 and the existing tests have it, so it isn't offered twice on one page. The row's one-file hint, "press Synced here in the reader or player to link again", goes: Review link now does that directly.

A 409 on a sync point elsewhere on the web still reads "Link formats first". That label becomes true again once this ships.

### Android: one repository and one sheet

- **Data:** `data/audiobook/formatlink/`, a `FormatLinkRepository` that reads the alignment and does the three writes. It follows `DefaultSyncPointRepository`: the request runs on the application scope so closing the sheet can't abandon it, errors are typed, nothing is retried or stored. It gets its own DTO; the narrow `AlignmentDto` that reading progress uses stays as it is.
- **Row:** a `BookDetailSection` in `feature/bookdetail/files/link/`. `slots/FilesSections.kt` holds a reserved place for it above the Request slots; it moves below them, matching iOS and the approved frame.
- **Sheet:** built like `DeleteBookSheet`, which already has the two steps, the blocked dismissal and the wide layout, under the rules in `clients/android/docs/design-system/bottom-sheet.md`.
- **Closing with a changed choice** asks first, reusing the pattern of `ReviewDiscardDialog`. The design system requires it for input that hasn't been applied.
- **Offline:** `ConnectivityMonitor.isOnline` drives the disabled actions.

### Which books offer linking differs by client, on purpose

iOS offers it for any ebook. Web and Android ask for an EPUB, which is what the server can measure: a PDF has no chapters or reading fraction to map. The spec records both as tagged requirements, and this change doesn't alter iOS.

### `book-files-tab` and the in-flight change

`list-every-file-in-details` MODIFIES `[Android] The tab holds only the Request slots and Details`, which this change renames. That change archives first: in the other order its delta would name a requirement that no longer exists. This change's text already carries its wording ("no section of per-format rows", and the three-file scenario).

## Risks / Trade-offs

- [Three copies of the lane maths drift apart] → The table above is the shared test list, and each client's task names it.
- [Confirming a different choice discards sync points with no warning] → This is today's behaviour on iOS and the approved frames don't address it. The spec states it. A line beside the confirm button could be added later.
- [An older server turns following back on when a link is confirmed again] → The clients read the link after confirming, so the switch shows what the server holds.
- [The EPUB isn't measured yet, so the ebook lane has no ticks] → The lane falls back to "Ebook · percent of text" and confirming still works. Chapters are matched on later reads.
- [iOS can't be built here] → Its group is a hand-off to a Mac session and blocks nothing else.

## Migration Plan

The server change ships first or with any client; nothing depends on the order. Each client ships in its own PR. There is no data migration: existing links keep the follow value they have. Rolling back a client leaves its readers with the links they made, which the other clients can still undo.
