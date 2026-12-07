# Design

## Context

See proposal.md for why. The current state that shapes the approach:

- **No groups exist.** Every user sees every book; reviews and published journal entries already go to the whole server, and `users.share_stats` is the only opt-out. Clubs are the first "only these people" audience.
- **Highlights are owner-only everywhere.** `annotations` (`db/src/annotations/`) has no audience; every query filters `user_id`. Kobo (`db/src/kobo/annotations.rs`, `db/src/annotations/downsync.rs`) and KOReader (`db/src/annotations/koreader.rs`) sync the owner's set both ways, and a Kobo treats anything missing from the set as deleted.
- **Placing a highlight is spine-granular today.** `AnchorIndex::locate` (`db/src/anchor.rs`) gives the chapter-start percent without opening the EPUB. Finer placement exists in `kobo_position`: its walk indexes a spine document's visible characters and maps a CFI to an offset (`book_percent`, used by `cfi_to_span`), but only to a whole percent.
- **The spoiler boundary** (`.claude/rules/11-spoiler-boundary.md`) is the reader's furthest stored position, floored (`content_fts::reader_position_percent`), and "can't tell" never counts as safe.
- **No push transport exists.** Every client polls or fetches on demand. The server is one process over SQLite.
- **iOS** hand-mirrors wire types in `Models/`; `APIClient` already fails fast with `APIError.offline` while its backoff or probe says the server is unreachable. Highlights save through the `SyncEngine` outbox (`OpKind.highlight`).
- **Admin feature switches** live in the settings table with a getter/setter pair, like `review_links_enabled` in `db/src/settings/mod.rs`.
- Durable user data **soft-references** `books.uuid` (no FK) and resolves through `resolve_book_id_by_uuid`, so merges and rescans never wipe it (see `0045_physical_copies_wishlist.sql`).

## Goals / Non-Goals

**Goals:**
- One authorization resolver for club access that every club route, the SSE stream, shared-note reads and MCP go through.
- Shared-note gating that can only err toward hiding.
- Live chat delivery that stays correct across reconnects, edits, deletions and removals.
- Device sync byte-for-byte unchanged for every existing highlight.

**Non-Goals:**
- Running more than one server process (the push fan-out is in-process).
- Any offline storage of club data on any client.
- Drawing other readers' notes inside the reader, or a position for paper/Kindle readers.

## Decisions

### Data model

Additive migrations from the next free number (rule 06), all forward-only:

- `clubs` — name, description, `visibility` (`open`/`private`), `owner_user_id`, timestamps. Integer ids, like shelves.
- `club_members` — (`club_id`, `user_id`) primary key, `joined_at`, `hide_progress`. A user deletion cascades.
- `club_invitations` — `club_id`, `invitee_user_id`, `inviter_user_id`, unique per (club, invitee).
- `club_books` — `club_id`, `book_uuid` (soft-ref), `started_by`, `started_at`, `finished_at`. A partial unique index on `club_id WHERE finished_at IS NULL` makes "one current book" a database fact, not a handler check.
- `club_suggestions` — `club_id`, `book_uuid` (soft-ref), `suggested_by`, `position`, unique per (club, book).
- `club_messages` — `club_id`, `parent_id` (null for top level), `author_user_id` (SET NULL on user deletion), `kind` (`message`/`poll`/`event`), `body_md`, `spoiler`, `event` JSON for event lines, `created_at`, `edited_at`, `deleted_at`, and `change_seq`.
- `club_polls` (keyed by message), `club_poll_options` (text label or `book_uuid`, ordered), `club_poll_votes` (option, user).
- `annotations` gains `audience` (`private`/`club`/`everyone`, default `private`), `audience_club_id`, and `book_position_bp` (basis points, 0–10000).
- Settings key `clubs_enabled`, default on.

Deleting a club deletes its rows by cascade and, in the same transaction, resets `annotations` with that `audience_club_id` to `private`.

*Alternative considered:* polls as their own table outside messages. Rejected because a poll must sit in the chat's order, take a thread, and travel the same live stream; making it a message kind gives all three for free.

### One access resolver, typed errors

A `db::clubs` access function resolves (user, club) to `Owner | Member | Invitee | Admin | None` once per request. A `thiserror` `ClubError` carries `NotFound`, `Forbidden`, `Invalid(String)`, `Disabled` and a transparent `Sqlx`. A private club with role `None` returns `NotFound`, so private clubs can't be probed. `Disabled` maps to a 403 with the error code `clubs_disabled`, which clients use to hide the feature.

*Alternative:* checks inline in each handler. Rejected because the private-club rule, the admin override and the switch must hold identically across roughly 25 routes, the stream, notes and MCP.

### Live delivery: SSE carrying a change sequence

`GET /api/clubs/{id}/stream` is an axum `Sse` response:
- Every write to a club's chat (post, reply, edit, delete, event line, vote, poll close) stamps the affected message with the next value of one global, monotonic `change_seq` and publishes `(club_id, change_seq)` on an in-process `tokio::sync::broadcast` channel.
- Each stream re-checks access on every event, then reads the changed rows from the database. Payloads are therefore always database truth, filtered for the viewer.
- The SSE `id:` is the `change_seq`. On reconnect, `Last-Event-ID` replays every row of that club with a higher `change_seq`, which is how edits and deletions survive a dropped connection without duplicates.
- A keep-alive comment every 15 s outlives Cloudflare's idle timeout, and an `X-Accel-Buffering: no` header covers nginx-style proxies. A per-user cap on open streams bounds idle connections.

Web uses `EventSource`, since same-origin cookies carry the session. iOS reads `URLSession.bytes(for:)` with the bearer header and parses lines itself, reconnecting with `Last-Event-ID`. A broadcast `Lagged` error makes the stream resend from its last id instead of dropping events.

*Alternatives:* polling every 10 s (rejected by the user), and WebSockets (two-way isn't needed, because sends are ordinary POSTs). The same `change_seq` cursor also serves the REST "messages since" read, so both paths share one ordering.

### Poll end times need no job

A poll is closed when `closed_at` is set or `closes_at <= now`. Reads compute it, votes after `closes_at` are rejected, and clients render the closed state from `closes_at`. There's no background task to schedule, nothing to miss across restarts, and no event to push when the time passes.

### Shared-note position: computed once, rounded up, stored

Giving a highlight a `club` or `everyone` audience computes `book_position_bp` on the server:
- It reuses the `kobo_position` walk. Visible characters before the spine item, plus the visible-character offset at the **end** of the range CFI, divided by the book's total, **rounded up** to basis points.
- When the in-chapter offset can't be resolved, it falls back to the end of the highlight's chapter: the next chapter's `start_chars` from `epub_spine_stats` / `ebook_chapters`.
- When even the spine item is unknown, it falls back to 10000, so the note unlocks only for readers who have finished.
- Highlights carrying only a Kobo location resolve through the existing `annotation_cfis`.

Unlocking compares `reader_percent × 100 ≥ book_position_bp`. The reader's percent comes from `content_fts::reader_position_percent` (furthest format, floored), and a book marked read in `book_read_status` counts as 10000. A null reader position unlocks nothing. Both roundings point toward hiding, which is the asymmetry rule 11 requires, and gating reads only stored columns, which is the cheapness rule 11 requires.

*Alternatives:* trusting a client-supplied position (rejected, because one buggy client would leak spoilers to everyone), and spine-granular placement (rejected by the user as leaky within a chapter).

### Audience changes never touch device sync

Device feeds keep their `user_id` filters untouched. Audience writes update `audience`, `audience_club_id` and `book_position_bp` only, never `updated_at` or any field Kobo/KOReader change detection reads. A device therefore never sees an audience change as an edit or a deletion. Regression tests pin both properties.

### Club progress reads existing state, bypassing `share_stats` on purpose

A member's entry reads `reader_position_percent` for the current book, `book_read_status`, and the latest `reading_progress` update time for that book only. It bypasses `may_view_stats` deliberately, because joining is the consent, and `hide_progress` is the per-club opt-out. Clients say so where a user joins or accepts.

### REST surface

All routes go under `/api/clubs` (club CRUD, members, invitations, books, suggestions, messages and replies, polls and votes, notes, stream), plus three more:
- `/api/club-invitations`: the caller's pending invitations.
- `/api/highlights/{id}/audience` and a bulk `/api/highlights/audience`.
- `/api/books/{uuid}/shared-notes`.

The highlight create body gains an optional audience. The admin switch lives at `/api/settings/clubs`. Wire types go in `shared/` with `#[utoipa::path]` on each route, the SSE route documented as `text/event-stream`, then `just openapi-gen` (rule 13). Limits: name 80 characters, description 1000, message 10,000, poll options 2–20.

### MCP

New tools in `mcp/src/tools/` call the REST routes as the signed-in user:
- `list_clubs`, `get_club` (members and progress, books, up next)
- `read_club_chat` (paged), `read_club_thread` (polls are inline in both)
- `book_shared_notes`, `club_shared_notes`
- `suggest_club_book`, the only write

Because they ride the REST surface, gating is inherited, not re-implemented.

### Clients

- **Web:** `/clubs` and `/clubs/:id` routes and a top-bar Clubs link, hidden on `clubs_disabled`.
  - The club page is tinted by the current book's `accent_color`, so the book carries the color (DESIGN.md).
  - The chat has a thread side panel.
  - `SelectionPopover` gets an audience control, `HighlightsDrawer` / `AnnotationsSheet` get multi-select, and `HighlightsJournal` gets a shared-notes section.
  - Loading states come from `components/Loading/` (rule 12).
- **iOS:** an `AppTab.clubs` fourth tab, club screens using `APIClient` directly with no `Cache.live`, since clubs are deliberately online-only.
  - The existing offline backoff gives the instant offline state.
  - `AnnotationMenu` gets an audience choice.
  - `OpKind.highlight` carries audience and club id. Who-sees is part of the highlight's own content, the way colour is, so rule 08 admits it.
  - On sync the server downgrades to `private` if the author is no longer a member.
  - The throwaway placement prototype in the `u/roberte777/book-clubs-prototype` worktree is reference only.

### Delivery as a PR stack

The task groups map to stacked branches:
- `-1` schema and club core
- `-2` books and progress
- `-3` chat and SSE
- `-4` polls
- `-5` shared notes on the server
- `-6` MCP
- `-7` web
- `-8` iOS
- `-9` docs

Each branch ships its own tests.

## Risks / Trade-offs

- [A rounding slip leaks a spoiler] → Unit tests at the exact boundary (reader at 45%, notes at 4500 and 4501 bp), the null-position case, and the chapter- and book-end fallbacks. Gating lives in one db function that every reader of notes calls.
- [Proxies buffer SSE so the chat looks dead] → Keep-alive comments, `X-Accel-Buffering: no`, and a documented proxy note in the admin docs. The REST "since" read lets a client recover on reconnect.
- [Many idle streams] → A per-user stream cap. Streams hold no database connection while idle.
- [Club progress overrides a user's household opt-out] → Explicit wording at join and accept, a per-club hide switch, and only the current book is exposed.
- [iOS models drift from the Rust wire types] → Codec tests in the style of `ScanCodecTests` for each club and note payload.
- [Computing a note's position opens the EPUB on the request path] → It runs once per share, not per read. A bulk share opens each book once. A failure falls back toward hiding instead of erroring.
- [Single-process broadcast] → Matches today's deployment. A multi-process server would need a shared bus, which is out of scope.

## Migration Plan

- The migrations are additive: existing highlights default to `private`, and `clubs_enabled` defaults on. With no clubs created, behaviour is unchanged.
- Rollback within a release means turning the switch off. Data survives, and nothing reads the new columns while clubs are off, except "everyone" notes, which only exist once someone shares one.
- Each new migration adds its line to `db/migrations.lock`.
