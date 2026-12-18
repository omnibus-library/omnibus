# Design

## Context

See proposal.md for why. The current state that shapes the approach:

- **No groups exist.** Every user sees every book; reviews and published journal entries already go to the whole server, and `users.share_stats` is the only opt-out. Clubs are the first "only these people" audience.
- **Highlights are owner-only everywhere.** `annotations` (`db/src/annotations/`) has no audience; every query filters `user_id`. Kobo (`db/src/kobo/annotations.rs`, `db/src/annotations/downsync.rs`) and KOReader (`db/src/annotations/koreader.rs`) sync the owner's set both ways, and a Kobo treats anything missing from the set as deleted.
- **Placing a highlight is spine-granular today.** `AnchorIndex::locate` (`db/src/anchor.rs`) gives the chapter-start percent without opening the EPUB. Finer placement exists in `kobo_position`: its walk indexes a spine document's visible characters and maps a CFI to an offset (`book_percent`, used by `cfi_to_span`), but only to a whole percent.
- **The spoiler boundary** (`.claude/rules/11-spoiler-boundary.md`) is the reader's furthest stored position, floored (`content_fts::reader_position_percent`), and "can't tell" never counts as safe.
- **iOS** hand-mirrors wire types in `Models/`; `APIClient` already fails fast with `APIError.offline` while its backoff or probe says the server is unreachable. Highlights save through the `SyncEngine` outbox (`OpKind.highlight`).
- **Admin feature switches** live in the settings table with a getter/setter pair, like `review_links_enabled` in `db/src/settings/mod.rs`.
- Durable user data **soft-references** `books.uuid` (no FK) and resolves through `resolve_book_id_by_uuid`, so merges and rescans never wipe it (see `0045_physical_copies_wishlist.sql`).

## Goals / Non-Goals

**Goals:**
- One authorization resolver for club access that every club route, shared-note read and MCP tool goes through.
- Shared-note gating that can only err toward hiding.
- Device sync byte-for-byte unchanged for every existing highlight.

**Non-Goals:**
- Club chat and polls, which the follow-up changes `add-club-chat` and `add-club-polls` plan on top of this one.
- Any offline storage of club data on any client.
- Drawing other readers' notes inside the reader, or a position for paper/Kindle readers.

## Decisions

### Data model

Additive migrations from the next free number (rule 06), all forward-only:

- `clubs` — name, description, `visibility` (`open`/`private`), `owner_user_id`, timestamps. Integer ids, like shelves.
- `club_members` — (`club_id`, `user_id`) primary key, `joined_at`. A user deletion cascades.
- `club_invitations` — `club_id`, `invitee_user_id`, `inviter_user_id`, unique per (club, invitee).
- `club_books` — `club_id`, `book_uuid` (soft-ref), `started_by`, `started_at`, `finished_at`. A partial unique index on `club_id WHERE finished_at IS NULL` makes "one current book" a database fact, not a handler check.
- `club_suggestions` — `club_id`, `book_uuid` (soft-ref), `suggested_by`, `position`, unique per (club, book).
- `annotations` gains `audience` (`private`/`club`/`everyone`, default `private`), `book_position_bp` (basis points, 0–10000), and `by_assistant` (default 0).
- `annotation_clubs` — (`annotation_id`, `club_id`) primary key, both cascading, indexed on `club_id`: the one or more clubs a `club` highlight is shared with. `private` and `everyone` highlights have no rows.
- Settings key `clubs_enabled`, default on.

Deleting a club deletes its rows by cascade and, in the same statement, resets to `private` every `club` highlight that club was the last link of. A highlight shared with other clubs too keeps them and stays a club note. Leaving or being removed from a club leaves the member's highlights and their links alone: a note stays with the club, and its remaining members still see it. Every club in an audience write is checked for membership, except one every highlight in the write is already shared with, so an author who left a club can re-send an audience that keeps it but can't add it to another highlight.

### One access resolver, typed errors

A `db::clubs` access function resolves (user, club) to `Owner | Member | Invitee | Admin | None` once per request. A `thiserror` `ClubError` carries `NotFound`, `Forbidden`, `Invalid(String)`, `Disabled` and a transparent `Sqlx`. A private club with role `None` returns `NotFound`, so private clubs can't be probed. `Disabled` maps to a 403 with the error code `clubs_disabled`, which clients use to hide the feature.

*Alternative:* checks inline in each handler. Rejected because the private-club rule, the admin override and the switch must hold identically across roughly 20 routes, notes and MCP.

### Shared-note position: computed once, rounded up, stored

Giving a highlight a `club` or `everyone` audience computes `book_position_bp` on the server:
- It reuses the `kobo_position` walk. Visible characters before the spine item, plus the visible-character offset at the **end** of the range CFI, divided by the book's total, **rounded up** to basis points.
- When the in-chapter offset can't be resolved, it falls back to the end of the highlight's chapter: the next chapter's `start_chars` from `epub_spine_stats` / `ebook_chapters`.
- When even the spine item is unknown, it falls back to 10000, so the note unlocks only for readers who have finished.
- Highlights carrying only a Kobo location resolve through the existing `annotation_cfis`. KOReader highlights already arrive CFI-anchored.

The same computation runs whichever surface sets the audience: the reader's selection menu, the book page's highlights list (where device highlights get shared after the fact), the bulk route, or MCP.

Unlocking compares `reader_percent × 100 ≥ book_position_bp`. The reader's percent comes from `content_fts::reader_position_percent` (furthest format, floored), and a book marked read in `book_read_status` counts as 10000. A null reader position unlocks nothing. Both roundings point toward hiding, which is the asymmetry rule 11 requires, and gating reads only stored columns, which is the cheapness rule 11 requires.

*Alternatives:* trusting a client-supplied position (rejected, because one buggy client would leak spoilers to everyone), and spine-granular placement (rejected by the user as leaky within a chapter).

### Audience changes never touch device sync

Device feeds keep their `user_id` filters untouched. Audience writes update `audience`, `book_position_bp` and the highlight's `annotation_clubs` rows only, never `updated_at` or any field Kobo/KOReader change detection reads. A device therefore never sees an audience change as an edit or a deletion. Regression tests pin both properties.

### Club progress reads existing state, bypassing `share_stats` on purpose

A member's entry reads `reader_position_percent` for the current book, `book_read_status`, and the latest `reading_progress` update time for that book only. It bypasses `may_view_stats` deliberately, because joining is the consent; leaving the club is the opt-out. Clients say so where a user joins or accepts.

### Assistant-written notes: a quote anchored on the server

`POST /api/books/{uuid}/notes/quoted` takes a spine index, an exact quote, a note body and an audience. The server finds the quote in that spine document's visible text, using the same `kobo_position` character walk, and builds the range CFI from the match. Zero matches or more than one is a 400, so the note can never land on the wrong passage. The row is an ordinary highlight of the user's with `by_assistant = 1`. It syncs to the user's own devices like any of their highlights, and every client draws a "via assistant" mark beside the author.

*Alternatives:* the assistant supplying a CFI (rejected, because it can't see the rendered book and a wrong CFI would misplace the note's unlock position), and a separate bot account per user (rejected for v1, because membership, invitations and spoiler gating would all need a second identity model).

### REST surface

All routes go under `/api/clubs` (club CRUD, members, invitations, books, suggestions, notes), plus these:
- `/api/club-invitations`: the caller's pending invitations.
- `/api/highlights/{id}/audience` and a bulk `/api/highlights/audience`.
- `/api/books/{uuid}/shared-notes`.
- `/api/books/{uuid}/notes/quoted`, the quote-anchored note.

The highlight create body gains an optional audience. The admin switch lives at `/api/settings/clubs`. Wire types go in `shared/` with `#[utoipa::path]` on each route, then `just openapi-gen` (rule 13). Limits: name 80 characters, description 1000, note body 4,096.

### MCP

New tools in `mcp/src/tools/` call the REST routes as the signed-in user:
- Reads: `list_clubs`, `get_club` (members and progress, books, up next), `book_shared_notes`, `club_shared_notes`.
- Member writes: `join_club`, `leave_club`, `answer_club_invitation`, `suggest_club_book`, `remove_club_suggestion` (own suggestions only).
- Note writes: `share_highlights` (audience on the user's own highlights) and `write_shared_note` (quote-anchored). Both refuse without `confirm: true` whenever the audience is not private, like the other MCP writes with lasting effects.
- Owner and admin powers (create, edit, delete, invite, remove, hand over, start or finish a book, the switch) have no tool.

Because they ride the REST surface, gating is inherited, not re-implemented. The server instructions text names the new writes and the confirm rule.

### Clients

- **Web:** `/clubs` and `/clubs/:id` routes and a top-bar Clubs link, hidden on `clubs_disabled`.
  - The club page follows the book page: the cover on a stage, then tabs Overview / Notes / Books. It is tinted by the current book's `accent_color` (DESIGN.md).
  - `SelectionPopover` gets an audience control, and `HighlightsDrawer` / `AnnotationsSheet` get multi-select.
  - The book page's multi-select sharing and shared-notes section ship with `highlights-book-map`, which supersedes this plan's web task 5.4; until then the club page's Share highlights opens the book's Highlights tab.
  - Loading states come from `components/Loading/` (rule 12).
- **The club Notes tab follows the Book Map** on both clients (`highlights-book-map`'s map, chapter rows, open rule, By chapter / All, colour filters and search), so a member reads the club's notes the way they read their own highlights. Both clients render the tab through the book page's own Book Map modules, which carry other readers' notes beside the counted ones; on the tab every note counts. Three Book Map pieces stay off the tab: the audience tag (every note here is shared with this club), select mode (sharing starts from Share highlights) and "Open in book" on others' notes (a shared note's range only orders it among the reader's own).
- **iOS:** Clubs is a row under You › Library while clubs are in beta, pushing the Clubs screen onto You's stack (it was an `AppTab.clubs` tab until the user moved it, 2026-12-09); club screens using `APIClient` directly with no `Cache.live`, since clubs are deliberately online-only.
  - The existing offline backoff gives the instant offline state.
  - `AnnotationMenu` gets an audience choice, and `BookHighlightsTab` gets multi-select with an audience choice plus shared notes.
  - `OpKind.highlight` carries audience and club id. Who-sees is part of the highlight's own content, the way colour is, so rule 08 admits it.
  - On sync the server downgrades to `private` if the author is no longer a member.
  - The throwaway placement prototype in the `u/roberte777/book-clubs-prototype` worktree is reference only.

### Delivery as a PR stack

The task groups map to stacked branches:
- `-1` schema and club core
- `-2` books and progress
- `-3` shared notes on the server
- `-4` MCP
- `-5` web
- `-6` iOS
- `-7` docs

Each branch ships its own tests.

## Risks / Trade-offs

- [A rounding slip leaks a spoiler] → Unit tests at the exact boundary (reader at 45%, notes at 4500 and 4501 bp), the null-position case, and the chapter- and book-end fallbacks. Gating lives in one db function that every reader of notes calls.
- [Club progress overrides a user's household opt-out] → Explicit wording at join and accept, and only the current book is exposed. Leaving the club stops it.
- [The assistant shares something the user didn't mean to] → Sharing tools need `confirm: true`, the note is labelled as the assistant's, and the user can unshare it at any time.
- [iOS models drift from the Rust wire types] → Codec tests in the style of `ScanCodecTests` for each club and note payload.
- [Computing a note's position opens the EPUB on the request path] → It runs once per share, not per read. A bulk share opens each book once. A failure falls back toward hiding instead of erroring.

## Migration Plan

- The migrations are additive: existing highlights default to `private`, and `clubs_enabled` defaults on. With no clubs created, behaviour is unchanged.
- Rollback within a release means turning the switch off. Data survives, and nothing reads the new columns while clubs are off, except "everyone" notes, which only exist once someone shares one.
- Each new migration adds its line to `db/migrations.lock`.
