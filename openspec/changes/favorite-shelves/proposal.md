# Proposal

## Why

The Library page's shelf row lists every shelf a reader owns plus every public shelf another reader shares, so on a household instance it fills with shelves nobody chose to see there. Readers need to pick which shelves sit on that row, on web and iOS alike, without hiding anything from the "All shelves" page.

## What Changes

- Each reader can **favorite** any shelf they can see — their own, their wishlist, another reader's public shelf or wishlist, and (for admins) another account's private shelf. The UI shows a star icon labelled "Favorite" / "Favorited"; the code and API call it `favorite`.
- Favorites are private to the reader: a shelf's owner never learns who favorited it or how many did.
- The Library row (web `ShelfGallery`, iOS `ShelvesRail`) becomes a strict filter: "All Books" first, then only the reader's favorites, in today's order. A reader with no favorites sees "All Books" alone, with no hint. **BREAKING** (behavioural): the row no longer shows unfavorited shelves, and the "hide empty shelves" rule is dropped — a favorited empty shelf shows.
- Favorites are toggled from the "All shelves" page cards (web and iOS), the shelf page header, and the iOS long-press menu (shared by the shelves grid and the Library row) — no row entry carries a visible star. On iOS the toggle is disabled offline.
- Every shelf-creation path (web Create Shelf form, web "Save as shelf", iOS Create Shelf sheet) carries a Favorite checkbox, ticked by default.
- A migration favorites each existing user's own non-wishlist shelves, empty ones included. Other readers' shared shelves drop off every row on ship day; new users start with no favorites.
- REST API: shelf list/detail responses gain `favorite: bool` for the asking reader; `PUT` / `DELETE /api/shelves/{id}/favorite` set and clear it; `POST /api/shelves` gains an optional `favorite` defaulting to `true`.
- MCP: the shelf listing carries `favorite`; `create_shelf` takes the optional `favorite`. No MCP tool favorites or unfavorites.
- Unchanged: Kobo/KOReader sync (still driven by `sync_to_kobo`), the "All shelves" page's contents, search, and the library filter's shelf clauses.

## Capabilities

### New Capabilities
- `shelf-favorites`: a reader's private set of favorited shelves — who may favorite what, how favorites survive visibility and deletion changes, how they are set at creation and backfilled, and how they choose the shelves the Library row lists on web and iOS.

### Modified Capabilities
<!-- None: openspec/specs/ holds no shelf capability yet. -->

## Impact

- **db**: new migration (table + backfill); `db/src/shelves/` read paths join the viewer's favorites, write path for set/clear and for create.
- **shared**: `ShelfSummary` and `Shelf` gain `favorite`; `CreateShelfRequest` gains `favorite`.
- **server**: two new routes in `server/src/backend/shelves.rs`; `create_shelf` honours the field; `just openapi-gen`.
- **mcp**: `mcp/src/tools/shelves.rs` (`create_shelf` param) and the listing it returns.
- **frontend-js**: `pages/Library/shelfLens.ts` (`railShelves`), `ShelfGallery.tsx`, `pages/Shelves/`, `pages/ShelfDetail/ShelfHero.tsx`, `components/ShelfForm/CreateShelfModal.tsx` (also reached from `FilterBar` "Save as shelf"), a new star glyph.
- **omnibus-ios**: `Models/Models.swift`, `Features/Library/LibraryView.swift` (`railShelves`), `Features/Shelves/{ShelfCard,ShelfContextMenu,ShelvesIndexView,CreateShelfSheet}.swift`, `Services/UserDataService.swift`.
- **Playwright**: Library row and shelves flows. Android (separate repo) picks up the new field and routes from the OpenAPI contract.
- Figma comps for the star placements and the create checkbox are a prerequisite to implementation.
