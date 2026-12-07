# Design

## Context

See proposal.md for the motivation and specs/shelf-favorites/spec.md for the behaviour.

- `GET /api/shelves` (`list_visible_shelves` in `db/src/shelves/read/summary.rs`) already returns exactly the shelves the asker may view: own + public, or everything for an admin. Rows come back owner-first, then by `position, id`.
- Each client then narrows that list for its row in its own code: web `railShelves` in `frontend-js/src/pages/Library/shelfLens.ts`, and iOS `railShelves` in `Features/Library/LibraryView.swift`. Both drop other readers' private shelves and wishlists, and empty shelves.
- `GET /api/shelves/{id}` loads through the viewer-agnostic `db::get_shelf`, and `load_for_view` / `can_view` in `server/src/backend/shelves.rs` enforce visibility. An invisible shelf answers 404.
- `create_shelf` (`db/src/shelves/write.rs`) already runs in a transaction.
- SQLite runs with `foreign_keys = ON`, so `ON DELETE CASCADE` is reliable.
- On iOS, the shelf list and the row's previews are read through `Cache.live` (`UserDataService.shelves()` / `shelfPreviews()`), and the long-press menu (`ShelfContextMenu`) is one modifier shared by the shelves grid and the row. Rule 08 forbids queueing configuration offline.

## Goals / Non-Goals

**Goals:**
- One server-side source of truth for favorites, so web and iOS agree.
- Each row filter becomes simpler: it keeps a shelf when the shelf is favorited.

**Non-Goals:**
- Reordering shelves, or ordering favorites apart from the existing shelf order.
- Any change to the list endpoint's visibility set, or a new endpoint that returns only favorites.
- Offline queueing of favorite toggles.

## Decisions

**A join table, not a column.** `shelf_favorites(user_id, shelf_id, created_at)`, with primary key `(user_id, shelf_id)`, both foreign keys `ON DELETE CASCADE`, and an index on `shelf_id` for the cascade. A column on `shelves` can't express one favorite per reader. Deleting a shelf or a user cleans up for free.
*Alternative:* store favorites in the per-user view prefs JSON. Rejected because the server couldn't join on it, and it would fall out of step as shelves are deleted.

**Visibility is checked when reading, not when writing.** The list query adds `EXISTS(SELECT 1 FROM shelf_favorites f WHERE f.shelf_id = s.id AND f.user_id = ?) AS favorite`. A favorite on a shelf the reader can no longer see is still stored, but the list never returns that shelf, so the favorite has no effect until access returns, as the spec requires. Nothing has to run when a shelf's visibility changes.

**The detail read stays viewer-agnostic.** `db::get_shelf` keeps its signature. The `get_shelf` handler sets `favorite` after `load_for_view` passes, using a small `db::is_favorite(pool, user_id, shelf_id)`. That keeps the viewer out of every other caller of `get_shelf`, such as edit and sync.

**The new routes reuse the existing visibility check.** `PUT` and `DELETE /api/shelves/{id}/favorite` call `load_for_view` and answer 204. The `PUT` does `INSERT OR IGNORE` and the `DELETE` does a plain `DELETE`, so both are idempotent. An unknown or invisible shelf answers 404 through the existing path, so the routes don't reveal whether a shelf exists.
*Alternative:* add `favorite` to `PATCH /api/shelves/{id}`. Rejected because that route is the owner's edit (`load_for_edit`), and a favorite belongs to the viewer.

**Wire types.**
- `ShelfSummary.favorite` and `Shelf.favorite` are `bool` with `#[serde(default)]`.
- `CreateShelfRequest.favorite` is a `bool` that defaults to `true` through a serde default function. Older clients leave it out and get the agreed default; the MCP tool sends `true` unless the agent sets it.
- `create_shelf` inserts the favorite row in its existing transaction.

**Backfill in the migration itself.**

```sql
INSERT INTO shelf_favorites (user_id, shelf_id)
SELECT owner_user_id, id FROM shelves WHERE kind <> 'wishlist';
```

The data is pure SQL, so no boot backfill is needed. It runs exactly once, because the migrator records the version. Wishlist shelves are retired: `retire_wishlist_shelves` in `db/src/pool.rs` deletes any left at boot, so none is ever favorited.

**Clients filter on `favorite`.** Web `railShelves` becomes `all.filter(s => s.favorite)`. The list already holds only visible shelves, so the old own/public, wishlist and empty-shelf rules go away. `selectionOffRail` reuses `railShelves`, so a shelf that is no longer a favorite still falls back to "All Books" with no new code. The iOS `railShelves` does the same.

**An older server on iOS.** A new iOS build talking to a server from before this change gets no `favorite` field. Read as `false`, that would empty the row. Instead, iOS decodes the field as an optional, and when it is absent everywhere it applies the old row rule. Web is served by its own server, so it never sees a mismatch.

**Toggling.**
- Web: a mutation calls the route, updates the shelves query optimistically, and invalidates it.
- iOS: calls the route, then refreshes `CacheKey.shelves` and `CacheKey.shelfPreviews`. The item is disabled when the app is offline. `shelfPreviews` fetches a cover page only for favorites, which cuts the cold-open round trips.
- The star is a new `StarGlyph` on web and SF Symbols `star` / `star.fill` on iOS. Exact placement and styling come from the Figma comps.

**MCP.** The listing passes `favorite` through from the REST response. The `create_shelf` tool gains an optional `favorite` argument and sends `true` unless the agent sets it, matching the server's own default.

## Risks / Trade-offs

- [Every row loses other readers' shared shelves on upgrade] → This is intended (the spec's upgrade requirement). The release notes say how to bring them back by starring them on the "All shelves" page.
- [DESIGN.md already uses stars for ratings (outlined, filled in the accent)] → The comps must keep a favorite star apart from a rating, for example a single star always paired with its "Favorite" / "Favorited" label and never drawn in a row.
- [The iOS row keeps its existing cap of 8 cards (`prefix(8)`)] → This stays as is, with "See all" reaching the rest. Favorites past the eighth reach the row only through that link.
- [Unfavoriting from the iOS row's long-press menu removes the card the reader just touched] → The user accepted this. The menu closes first, so the card leaves without moving under the finger.
- [A favorite that lost access stays in the table forever] → One row per favorite, and it's removed when the shelf or the user is deleted, so it isn't worth a sweep.

## Migration Plan

1. Migration `NNNN_shelf_favorites.sql`, taking the next free number at PR time per rule 06: create the table and index, then the backfill `INSERT`. Then update `db/migrations.lock`.
2. Deploy is a normal release. Rollback means restoring a backup the operator took before upgrading (the app takes none), so back up the database before deploying. Migrations are forward-only: an older binary refuses to boot (sqlx `VersionMissing`) once this migration is applied.
3. Suggested PR stack:
   - `-1`: db, shared, server, MCP and OpenAPI.
   - `-2`: web.
   - `-3`: iOS.

   Each layer is releasable on its own: before `-2` lands, web shows its old row, and iOS falls back while the field is absent.

## Open Questions

- Exact placement and states of the star on each surface, and the wording of the create checkbox. Both come from the Figma comps and don't change the spec or tasks.
