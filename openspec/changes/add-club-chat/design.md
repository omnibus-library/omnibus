# Design

## Context

- Builds on `add-book-clubs`: its access resolver, `ClubError`, the `clubs_enabled` switch, and online-only club screens.
- **No push transport exists.** Every client polls or fetches on demand. The server is one process over SQLite.
- Reviews already render Markdown without images; chat reuses that renderer on both clients.

## Goals / Non-Goals

**Goals:**
- Live chat delivery that stays correct across reconnects, edits, deletions and removals.
- The assistant can take part, visibly as the assistant.

**Non-Goals:**
- Running more than one server process (the push fan-out is in-process).
- Reactions, @mentions, unread counts, notifications, images.

## Decisions

### Data model

`club_messages` — `club_id`, `parent_id` (null for top level), `author_user_id` (SET NULL on user deletion), `kind` (`message`/`event`, and later `poll`), `body_md`, `spoiler`, `event` JSON for event lines, `by_assistant`, `created_at`, `edited_at`, `deleted_at`, and `change_seq`. It cascades on club deletion.

### Live delivery: SSE carrying a change sequence

`GET /api/clubs/{id}/stream` is an axum `Sse` response:
- Every write to a club's chat (post, reply, edit, delete, event line) stamps the affected message with the next value of one global, monotonic `change_seq` and publishes `(club_id, change_seq)` on an in-process `tokio::sync::broadcast` channel.
- Each stream re-checks access on every event, then reads the changed rows from the database. Payloads are therefore always database truth, filtered for the viewer.
- The SSE `id:` is the `change_seq`. On reconnect, `Last-Event-ID` replays every row of that club with a higher `change_seq`, which is how edits and deletions survive a dropped connection without duplicates.
- A keep-alive comment every 15 s outlives Cloudflare's idle timeout, and an `X-Accel-Buffering: no` header covers nginx-style proxies. A per-user cap on open streams bounds idle connections.

Web uses `EventSource`, since same-origin cookies carry the session. iOS reads `URLSession.bytes(for:)` with the bearer header and parses lines itself, reconnecting with `Last-Event-ID`. A broadcast `Lagged` error makes the stream resend from its last id instead of dropping events.

*Alternatives:* polling every 10 s (rejected by the user), and WebSockets (two-way isn't needed, because sends are ordinary POSTs). The same `change_seq` cursor also serves the REST "messages since" read, so both paths share one ordering.

### Event lines are written in the operation's transaction

Starting or finishing a book, joining, leaving, removal, handing over and renaming each insert their event row in the same transaction as the change, so the chat can never show an event that didn't happen.

### The assistant posts as the user, labelled

`post_club_message` calls the ordinary post route with `by_assistant = true` and refuses without `confirm: true`. The message belongs to the user, who can edit or delete it like their own. Clients draw a "via assistant" mark beside the author.

*Alternative:* a bot member per user. Rejected for the same reason as in `add-book-clubs`: a second identity model across membership and gating.

### REST surface

Messages, replies, edit and delete go under `/api/clubs/{id}/messages`, with backward paging from a message id and a "since `change_seq`" read. The stream is documented as `text/event-stream`. Limit: message 10,000 characters.

## Risks / Trade-offs

- [Proxies buffer SSE so the chat looks dead] → Keep-alive comments, `X-Accel-Buffering: no`, and a documented proxy note in the admin docs. The REST "since" read lets a client recover on reconnect.
- [Many idle streams] → A per-user stream cap. Streams hold no database connection while idle.
- [Single-process broadcast] → Matches today's deployment. A multi-process server would need a shared bus, which is out of scope.
- [An assistant floods the chat] → Every post needs the user's confirmation and is labelled, and the user can delete it.

## Migration Plan

Additive migration; nothing reads it until a message is posted. Rollback is the clubs switch.
