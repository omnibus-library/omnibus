# Tasks

Prerequisite: the Figma comps for the star (on shelf cards, the shelf page header and the iOS menu) and for the create checkbox are signed off on #3162.

## 1. Data layer (db)

- [x] 1.1 Add migration `NNNN_shelf_favorites.sql` per rule 06: the `shelf_favorites` table (PK `(user_id, shelf_id)`, both FKs `ON DELETE CASCADE`, index on `shelf_id`) plus the backfill of each user's own non-wishlist shelves. Run `UPDATE_MIGRATION_LOCK=1 cargo test -p omnibus-db migration_lock`. Verify with a test in `db/src/shelves/tests/listing.rs` that seeds own, empty, wishlist and another user's public shelf before migrating, then asserts only the first two are favorited (`migration_backfills_own_non_wishlist_shelves_as_favorites`).
- [x] 1.2 Add `set_favorite`, `clear_favorite` and `is_favorite` to `db/src/shelves/write.rs` / `read/`, errors on the module's `ShelfError`. Tests in a new `db/src/shelves/tests/favorites.rs`: set and clear are idempotent, deleting the shelf removes the row, deleting the user removes the row.
- [x] 1.3 Make `list_visible_shelves` return `favorite` for the viewer. Tests in `listing.rs`: one reader's favorite doesn't show for another; a favorite on a shelf that went private is absent from the list and returns once the shelf is public again.
- [x] 1.4 Make `create_shelf` insert the favorite row in its transaction when asked. Test in `crud.rs` for both `true` and `false`. Wishlist shelves are retired (the boot sweep `retire_wishlist_shelves` removes them), so there is no wishlist case to check.

## 2. Wire types and REST API (shared, server)

- [x] 2.1 Add `favorite: bool` (`#[serde(default)]`) to `ShelfSummary` and `Shelf`, and `favorite: bool` defaulting to `true` to `CreateShelfRequest`, in `shared/src/shelves.rs`. A serde test in `shared` checks that a create body without `favorite` decodes as `true`.
- [x] 2.2 Have `GET /api/shelves/{id}` set `favorite` through `is_favorite` after `load_for_view`, and have `POST /api/shelves` pass `favorite` through. Integration tests in `server/src/backend/shelves/tests.rs`: create without the field reads back favorited, and create with `false` doesn't.
- [x] 2.3 Add `PUT` and `DELETE /api/shelves/{id}/favorite` (204), with `#[utoipa::path]`, registered with `routes!`. Tests: 204 on own, public, and admin on a private shelf; 404 for a non-admin on a private shelf and for an unknown id; 401 unauthenticated; 5xx on a closed pool; repeated calls succeed; the owner's list never reflects another reader's favorite.
- [x] 2.4 Run `just openapi-gen` and commit `openapi/openapi.json`. Verify that the stale-contract test passes.
- [x] 2.5 Re-check the `add-backend-route` skill per rule 98, since `db/migrations/` changed.

## 3. MCP

- [x] 3.1 Add an optional `favorite` argument to `create_shelf` in `mcp/src/tools/shelves.rs`, sent as `true` unless the agent sets it (the server's own default), and make sure the listing shows `favorite`. Tests in `mcp/src/server/tests/shelves.rs`: the default favorites the shelf, `false` doesn't, and the listing carries the field.

## 4. Web client (frontend-js)

- [x] 4.1 Regenerate the API client. Make `railShelves` in `pages/Library/shelfLens.ts` keep only `favorite` shelves. Update `shelfLens.test.ts`: unfavorited shelves are dropped, an empty favorite is kept, no favorites leaves an empty row, and `selectionOffRail` is true once the selected shelf is unfavorited.
- [x] 4.2 Add `StarGlyph` and a favorite toggle (the mutation, with an optimistic update to `shelvesQuery`) to the `pages/Shelves/` cards and to `pages/ShelfDetail/ShelfHero.tsx`, matching the comps. Storybook `play` tests in `Shelves.stories.tsx` and `ShelfDetail.stories.tsx` assert that the "Favorite" / "Favorited" label flips and the request is sent.
- [x] 4.3 Add the Favorite checkbox, ticked by default, to `components/ShelfForm/CreateShelfModal.tsx`, which covers both Create Shelf and the `FilterBar` "Save as shelf" path. A `CreateShelfModal.stories.tsx` play test asserts that the default sends `favorite: true` and that unticking sends `false`.
- [x] 4.4 Playwright: update `shelf_gallery.spec.ts` (the row shows only favorites, and unfavoriting the selected shelf returns to All Books), `shelves_index.spec.ts` and `shelf_detail.spec.ts` (the toggle), and `shelves.spec.ts` (the create checkbox on both paths). Run `just e2e-ci` on those specs.
- [x] 4.5 Re-check the `ui-validate` skill per rule 98 (`pages/Library/` changed). Update `docs/qa/agentic_exploration/flows/creating_a_shelf.md` for the checkbox, and `site/src/docs/shelves.html` for favorites.

## 5. iOS client (omnibus-ios)

- [x] 5.1 Add an optional `favorite` to `ShelfSummary` / `Shelf` in `Models/Models.swift`. Make `railShelves` in `LibraryView.swift` filter on `favorite`, falling back to the old rule when no shelf carries the field. Update `LibraryShelfRailTests.swift`: favorites only, an empty favorite shown, no favorites leaves the row empty, and the old-server fallback.
- [x] 5.2 Make `UserDataService.shelfPreviews()` fetch cover pages for favorites only, and add `setFavorite(id:_:)`, which calls the route and refreshes the `shelves` and `shelfPreviews` caches. Test in `ShelfMemberReadTests.swift` or a new `ShelfFavoriteTests.swift`.
  - Done differently: `shelfPreviews()` still fetches covers for every shelf. The All shelves grid and the add-to-shelf sheet read the same previews, so narrowing it blanked their tiles.
- [x] 5.3 Add a Favorite / Favorited item to `ShelfContextMenu`, shared by the grid and the row and disabled offline, and a star to `ShelfCard` on the shelves index and to the shelf page header, matching the comps. Extend `ShelfActionsTests.swift` with the offline-disabled rule and `ShelvesIndexTests.swift` with the toggle state. Name the glyphs in `ShelfMenuGlyph` so the existing resolve test covers them.
  - The index draws `ShelfTile`, not `ShelfCard`, so the star sits on the tile. The shelf page's star is in its bar beside the pencil. Against a server with no `favorite` field, no surface offers the star.
- [x] 5.4 Add the Favorite toggle, on by default, to `CreateShelfSheet.swift`, sending `favorite`. Add a unit test on the request it builds.
- [x] 5.5 Run `just ios-test`, then do an `ios-validate` tour covering the row, the grid star, the long-press menu online and offline, and the create sheet.

## 6. Integration

- [x] 6.1 Run `just check` (lint plus every Rust suite) and the `frontend-js` checks (biome, tsc, vitest). All must be green.
  - `scratch-server-test` fails the same way on `main` (the `/private/tmp` path on this host), so it isn't this change's.
- [x] 6.2 Upgrade check: start a dev server on a copy of a pre-change database with own, empty, wishlist and shared shelves. Confirm each reader's row shows exactly their own non-wishlist shelves on web and iOS.

## Workflow follow-up

- Archive the change once the stack merges, and confirm that `openspec/specs/shelf-favorites/spec.md` is created with its Purpose.
