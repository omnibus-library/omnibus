# Design

## Context

"Note" is in the names installed apps, assistants and bookmarks already use: `/api/books/{uuid}/shared-notes`, `/api/clubs/{id}/notes`, the `SharedNote` type, the MCP tool names and `?tab=notes`. Three other open changes touch the same specs: `exact-shared-note-unlock`, `shared-notes-in-reader` and `highlights-density-ribbon`.

## Goals / Non-Goals

**Goals:** readers see one word for each thing on web, on iOS and in the docs, and old links keep working.

**Non-Goals:** renaming anything in the API or the code, or changing what is shared, unlocked or counted.

## Decisions

- **The club tab keeps the id `notes`.** Only its label changes, so `?tab=notes` opens Highlights with no redirect, and the iOS debug link `club/<id>/notes` still works. The alternative, a `highlights` id with `notes` as an alias, gives one tab two addresses for no gain.
- **The lists lose their noun.** The Book Map's lists took "highlight" or "note" as a parameter so the club tab could differ. Both now list highlights, so the parameter goes.
- **The specs folder stays `shared-notes`.** It matches the route, and the other open changes refer to it.
- **Four `shared-notes` requirements that other changes own stay out of this delta:** "A note unlocks once the reader passes it" (`exact-shared-note-unlock`), and "Locked notes show only as a count", "Club note cards keep only the actions that apply" and "Shared notes have no replies and stay out of the reader" (`shared-notes-in-reader`). "A shared note stores its place in the book" stays too, since it sits beside the unlock rule and readers never see its words.
- **Scenario titles keep their old words.** A delta can't rename a scenario: archiving refuses one that drops a scenario title the spec still has. Requirement titles and the text under each scenario do change.
- **"In a shared-notes section" goes** from "The book page gathers every note the reader can see". `book-highlights` already puts those highlights in their chapters, and the section no longer exists.

## Risks / Trade-offs

- **`highlights-density-ribbon` rewrites requirements this change renames.** Whichever archives second has to start from the other's text. The renames make that fail with an error rather than bring the old words back unseen. The tasks say what to do in each order.
- **A few requirements say "note" for a highlight until the other changes archive.** The apps are right from the start; only the spec's text lags.
