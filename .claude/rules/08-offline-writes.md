---
paths: "omnibus-ios/omnibus/Offline/**, omnibus-ios/omnibus/Services/**, omnibus-ios/omnibusTests/OfflineSyncTests.swift"
---
# 08 — What may be queued offline

The iOS client holds a durable mutation outbox — `OpKind` in
[omnibus-ios/omnibus/Offline/SyncEngine.swift](../../omnibus-ios/omnibus/Offline/SyncEngine.swift) —
that records a write locally, applies it optimistically to the replica, and
replays it when the server is reachable again. Any other client that grows one
answers to the same tests.

**The outbox carries per-user content state. It never carries configuration,
and it never carries commands.**

A write may be queued only if it passes **all four** tests below. Any one of
them failing is a veto.

## 1. Content state, not configuration

Three tiers, and only the last one is queueable:

- **Instance configuration** — library paths, API keys (Hardcover, Google
  Books), SMTP, metadata overrides, anything under `/api/settings`. Never
  queued. Other actors — a second admin, the indexer, the filesystem — move
  underneath a deferred write, and last-write-wins on a config row means a
  phone that was offline for a week silently repoints the library.
- **Account configuration** — the per-user settings that aren't content:
  `kindle_email`, and the profile (display name + avatar). Never queued. It is
  per-user, but it is still configuration: set rarely and deliberately,
  essentially always with a connection. A stale `kindle_email` replay redirects
  a delivery; a stale profile replay restores a name the reader has since
  changed.
- **Content state** — where you are in a book, what you marked in it, what you
  wrote about it, how you rated it, which shelves hold it. Queueable, subject
  to the remaining tests.

The instinct to check: *would a second person, or the server itself, plausibly
have changed this while the device was away?* If yes, it is configuration.

## 2. An assertion, not a command

A queued write must mean the same thing whenever it lands. "This is the value"
survives deferral; "do this now" does not. A reindex queued at 09:00 and
replayed at 18:00 is a job nobody asked for, and `POST /api/kindle/send` queued
on a plane delivers a book the reader has since finished.

Excluded by this test: reindex, library scan, FTS rebuild, send-to-Kindle,
send-to-Kobo — every route whose value *is* the act happening now.

## 3. Nameable and complete offline

The device must be able to name what it is changing and fill in the whole
payload without asking the server.

- **Nameable.** Client-minted `client_id`s are what make this true for
  annotations (migration `0051`): a highlight created offline and edited
  moments later has both ops naming the same handle. A shelf create has no such
  handle, so the iOS client refuses it rather than queueing every later op
  against an id that does not exist — see `createShelf` in
  [omnibus-ios/omnibus/Services/UserDataService.swift](../../omnibus-ios/omnibus/Services/UserDataService.swift).
- **Complete.** The check-in routes fail here. `bookUUID` and `ExternalBookMeta`
  come out of the server's ISBN lookup ladder, so queueing a check-in queues a
  question rather than an answer.

## 4. Truthfully representable in the replica

Every queued write is applied optimistically, so the client must be able to
render the post-write state locally. If it can't, the UI shows a promise
dressed as a state. `createJournal` is the honest version of the edge case: it
shows the markdown source until the server has rendered it, rather than
guessing with a second renderer that would disagree.

A new queueable kind must also declare its blast radius in `OutboxScope`
([omnibus-ios/omnibus/Offline/Cache.swift](../../omnibus-ios/omnibus/Offline/Cache.swift)) —
which cache keys the server's answer would now predate. An undeclared kind
blocks every read, deliberately: over-cautious beats a stale answer silently
overwriting a queued write.

## The corollary

A write that fails any test must fail **visibly and immediately**. Never
`try?`-swallowed, never optimistically applied, never reported as success.
Where it is cheap, disable the control while `Connectivity.isOnline` is false
rather than letting the request fail after the fact.

## Current inventory

Queued (iOS `OpKind`):

| Kind | Writes | Coalesced |
|---|---|---|
| `progress:<uuid>:<format>` | reading / listening position | yes |
| `playback_rate:<uuid>` | audiobook speed | yes |
| `rating:<uuid>` | set / clear rating — replay only, queued before reviews | yes |
| `review:<uuid>` | review stars, text, notes, spoiler flag; delete | patches merge per field; a delete replaces them |
| `read_status:<uuid>` | a status choice (six statuses), its time, the read handle | yes, but a choice that closes a read (finished, DNF) stays queued, in order, and Reading / Rereading never replaces a queued Unread / Want to read |
| `read:<uuid>` | delete one read, by server id or read handle | no |
| `session` | session reports | no |
| `highlight` | create (with its audience), colour, note, delete | no |
| `bookmark` | create, delete | no |
| `journal` | create, update, delete | no |
| `shelf_membership` | shelf delete, add books, remove book | no |

Not queued, by test:

| Write | Fails |
|---|---|
| `POST /api/settings`, API keys, SMTP | 1 — instance configuration |
| `POST /api/account/kindle-email` | 1 — account configuration |
| `POST /api/account/profile`, avatar upload/delete | 1 — account configuration |
| `POST /api/account/book-detail-scroll-stops` | 1 — account configuration |
| `POST /api/account/stack-series` (Stack series) | 1 — account configuration |
| `POST /api/account/share-stats` (Share stats with household) | 1 — account configuration |
| `POST /api/account/stats-exclusions` (Leave out of my stats) | 1 — account configuration |
| `PUT /api/stats/goal` (annual reading goal) | 1 — account configuration |
| `PUT /api/stats/goal/daily` (daily pages / minutes goals) | 1 — account configuration |
| Metadata overrides | 1 — library-wide, every user sees it |
| Book uploads | 1 — library-wide (and a GB-scale body has no business in `ops`) |
| `POST /api/books/merge`, `/merge/undo` (merge, edit permission) | 1 — library-wide, every user sees it |
| `POST /api/books/{uuid}/delete-files` (admin delete) | 1 — library-wide, and irreversible once the last item goes |
| `POST /api/books/{uuid}/cross-format-link` | 1 — sync configuration and optional library-wide audio order; 3 — requires the current audio set |
| `DELETE /api/books/{uuid}/cross-format-link` | 1 — sync configuration |
| `POST /api/books/{uuid}/sync-point` | 3 — pairs with the counterpart position currently stored on the server |
| `POST /api/books/{uuid}/cross-format-follow` | 1 — sync configuration |
| Reindex, scan, FTS rebuild | 2 — commands |
| Send to Kindle / Kobo | 2 — commands |
| Shelf create (iOS) | 3 — no client-minted handle |
| Check-in, physical-only, wishlist **add** | 3 — payload comes from the server's lookup |
| Wishlist **remove** | none, on its own — held back to match its add (below) |
| `POST /api/physical/{uuid}/wishlist` (Undo of a Wishlists-screen remove) | none, on its own — the other half of the remove pair (below) |
| `POST /api/scan/wishlist` (Wishlists-screen Add sheet) | 3 — payload comes from the server's lookup |
| `PUT /api/highlights/{id}/audience`, `PUT /api/highlights/audience` (share or unshare after the fact) | 4 — the server may refuse the club (not reading the book, you've left), so a queued "shared" would be a promise; the reader needs the answer now |
| `POST /api/books/{uuid}/notes/quoted` (assistant-written note) | MCP only; no client queues it |
| `POST /api/shelves/preview` | not a mutation; a read wearing POST |
| `POST /api/books/{uuid}/requests`, `POST /api/requests` (start a book request, both routes) | 2 — commands |
| `POST /api/requests/{id}/choose`, `/swap`, `/retry` (choose, choose another, try again) | 2 — commands |
| `POST` / `DELETE /api/requests/{id}/cancel` (cancel and its Undo) | 2 — commands |
| `POST` / `DELETE /api/requests/{id}/cover` (take or keep the downloaded cover) | 2 — commands |

These writes go directly to the server and surface failures.

The reading-state rows carry a **read handle** (`ReadHandleStore`): one UUID per
book, sent as `read_client_id` on every status, position and session write and
replaced whenever the read it named closes or is deleted — or a listed read
already carries it before a write that may record one — so a read opened
offline has a name before the server gives it an id, and the delete button is
never offered for a read without one. That is what lets
`read:<uuid>` pass test 3: a delete names its read by id, or by handle when the
server hasn't seen it. It passes the others as content state (the reader's own
history), an assertion (deleting a deleted read changes nothing, so a replay
lands the same), and representable (the replica predicts the status the reads
left derive to, `ReadRules`, and takes the server's answer once it syncs).
**Reread** is not a command: it is a `read_status:` choice plus, ticked, one
ordinary `progress:` write per format at the start, which commute in either
order.

The wishlist remove is the one entry here that passes all four tests: it names
its target with a uuid the device already holds and carries no payload. It
stays direct anyway, because its *add* fails test 3 — and a queue that takes
one direction of a toggle but not the other is a worse contract than an
online-only pair, since a reader could empty a wishlist on a plane with no way
to put anything back. `removeWishlistEntry` in
[omnibus-ios/omnibus/Services/UserDataService.swift](../../omnibus-ios/omnibus/Services/UserDataService.swift)
is the shape: direct call, `throws`, control disabled offline.

## Adding a write path

1. Run the four tests. If any fails, call `APIClient` directly and surface the
   error — do not reach for `SyncEngine`.
2. If it passes, add the kind to `OpKind`, declare its keys in `OutboxScope`,
   and write the optimistic replica patch.
3. Choose how it queues by its shape. A repeated statement of one value (a
   position, a rate) coalesces, the newest replacing the rest. A discrete event
   (a highlight, a session report) must not coalesce. A write that names only
   the fields it changes (a review patch) merges into the patch still queued for
   the same target, later fields winning — never `coalesce`, which would drop
   the fields only the earlier patch named. iOS queues it with
   `writeFieldPatch` / `enqueueFieldPatch`.
4. Cover it per [03-unit-testing.md](03-unit-testing.md) — the iOS suite's
   equivalent is `omnibus-ios/omnibusTests/OfflineSyncTests.swift`.

