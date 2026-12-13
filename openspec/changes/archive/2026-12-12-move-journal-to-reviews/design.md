# Design

## Context

- **Web.** `BookTabs.tsx` holds the tabs in `TABS`; the Highlights tab's entry is `{ id: "highlights", label: "Highlights & Journal", short: "Highlights" }`, and at 720px and under only `short` shows while `aria-label` keeps the whole name. `BookDetail.tsx` mounts `ReviewsTab` for `reviews` and `HighlightsJournal` for `highlights`, and its `leaveReview` focuses `[data-testid="review-stars"] [tabindex="0"]` (or the composer's `textarea`) in the reviews panel. `HighlightsJournal` lays `Highlights` beside `Journal`, owns the journal composer modal (`NewJournalEntryModal`), and shows one shared empty note when both are empty. `ReviewsTab` returns early with a loader or `reviews-error` until the reviews load, then renders `ReviewCard` (your review, its inline composer, the share tool; `hasWriting` counts text or private notes) and `OtherReviews`. `HouseholdCard` decides "Read more" with `needsReadMore` (more than 420 characters or 6 lines) and expands in place; `useClampOverflow.ts` already measures real clamp overflow for `JournalEntryCard` and `Overview`. `HighlightsJournal.css` is imported by `Highlights`, `Journal` and `JournalEntryCard`.
- **iOS.** `BookTab` is already four cases labelled Overview, Reviews, Highlights, Files. `BookHighlightsTab` renders the highlights then the journal; `BookDetailView` passes it `onWrite` and `onOpenEntry`, and on iPad or an unfolded device `PaneSplit` puts the tabs in a trailing pane. `BookReviewsTab` renders `MyReviewCard` (stars rate on tap; a compose prompt when there is no text) and the household list, whose heading already shows the average and whose `OtherReviewRow` expands "Read more" in place by measured height.
- **Android** (`clients/android/`). `BookDetailTab` is `Overview, Reviews, Highlights, Files`. Each tab is a list of sections: `HighlightsSections.kt` is `HighlightsSection, JournalSection`; `ReviewsSections.kt` is `MyReviewSection, HouseholdReviewsSection`. `BookDetailSlotsTest` pins both orders (TC-35/TC-47, TC-52). The household heading already shows the average (`householdAverage`), and household cards have "Read more".
- **Design source.** Figma "Proposal 1 · Reviews & Journal" (Book Details page, node `199:19476`), phone option "compact reviews on top".

## Goals / Non-Goals

**Goals:**
- Move the journal and its composer into the reviews tab on the web, iOS and Android, without changing what the journal does.
- Give phones the compact review layout, built from each client's existing review components.

**Non-Goals:**
- Any Highlights redesign (Book Map, search, colour filters, club notes): that is the separate `highlights-book-map` change. Highlights only loses the journal here.
- Hiding household journal entries written past the reader's position. Journal spoilers stay inline `||spoiler||` markers; the comp's "ahead of you" count needs its own change.
- The marketing still `site/src/shots/m-stop6.webp`, which pictures the old pairing; it is re-exported from Figma when the marketing comps next change.
- Any server, API, data or sync change.

## Decisions

### Keep the tab ids; change only the web labels
The web `reviews` entry becomes `{ id: "reviews", label: "Reviews & Journal", short: "Reviews" }`, and `highlights` becomes `{ id: "highlights", label: "Highlights" }`. iOS and Android labels stay as they are. *Why:* the ids are in-memory state (there is no tab in the URL), so `tabId`, `panelId` and the turn direction stay untouched. *Alternative:* a new `reviews-journal` id, rejected as a rename with no behaviour gain.

### The journal mounts outside the reviews' loading branch
`ReviewsTab` takes over `Journal`, the `composing` state and `NewJournalEntryModal` from `HighlightsJournal`, and renders them after the reviews block, not inside its `if (!data)` early return. The reviews' loader or error then fills only the reviews column. `HighlightsJournal.tsx` is deleted, and the `highlights` panel mounts `Highlights` directly. iOS lifts the journal section out of `BookHighlightsTab` into its own view and appends it to `BookReviewsTab`, moving `onWrite` and `onOpenEntry`. Android moves `JournalSection` from `highlightsSections` to the end of `reviewsSections`. *Alternative:* a wrapper named for the pair, rejected because once the pair is gone it does nothing.

### The stylesheet splits by owner
`HighlightsJournal.css` becomes `Highlights.css` (the passage cards) and `Journal.css` (the feed, entry cards and the clamp), each imported by the components that use it. The two-column grid moves to `ReviewsTab.css`, and the dead `.bp-hj` rules go. `frontend-js/README.md` follows.

### Phone layouts are CSS plus measured clamps, with no compact mode
The web renders one tree at every width. At 720px and under, CSS clamps your review's text to five lines and household reviews to three, and lays `OtherReviews` out as one row (`grid-auto-flow: column`, the default `stretch` for equal heights, `overflow-x: auto`, like `.bp-suggest-row`). "Read your review" and "Read more" appear when `useClampOverflow` measures real overflow, so on a wide screen with no clamp they don't show, and `needsReadMore`'s 420-character rule retires for household cards. Both expand in place at every width; a taller card only makes the row taller. The row takes `tabIndex={0}` and an accessible name so a keyboard can scroll it when it holds no buttons. *Why:* no width check in JS, no second component, and one spoiler path. *Alternatives:* a `compact` prop (it can't follow a media query without a JS width check) and a sheet for "Read more" (both clients already expand in place).

### An unrated card reuses the hero's stars and note
The compact unrated card is the stars the reviews tab already renders, with the note `heroRatingNote` gives the hero ("Not rated yet"), and "Write a review". It names no progress, so there is no new copy helper on any client. iOS and Android show the same "Not rated yet" note on their `MyReviewCard`.

### Compact states follow `hasWriting`
Each client's existing "has writing" test (text or private notes) chooses between the unrated card and the preview card, so a notes-only review gets a preview ("Only private notes so far") and keeps "Edit review" once expanded.

### "See all" is a view, not a route
On the web, "See all" swaps the reviews panel's content for the full household list inside `ReviewsTab` (a `showAll` state), with a back button that restores the row and returns focus to "See all"; there is no URL for it, like the tabs themselves. The list renders the same `HouseholdCard`s without the phone row's clamp, so "Read more" and the spoiler veil come along. iOS pushes a `Destination` case onto the book's `NavigationStack` with a `NavigationLink`, as `BookOverviewTab` does; Android adds a `NavKey` route, as the feature routes do. *Alternative:* a modal sheet, rejected because a list of long reviews reads better as a page with the system back gesture.

### Your review's actions join its heading
`ReviewCard` drops its `bd-review-mine-head` row, and `bd-review-tools` render on the "Your review" heading row, pushed right. The stars row has no room for them beside the 44px stars and the rating note, and the heading row leaves no empty band in the card.

### Native layouts
iOS uses the stacked, compact layout in the phone layout and in the two-pane trailing pane alike, since that pane is phone-width. The household row is a horizontal `ScrollView` of `OtherReviewRow`s with a fixed card width, and its heading keeps the existing average. Android does the same with a `LazyRow` of household cards and the existing `householdAverage`.

## Risks / Trade-offs

- [Readers look for the journal under Highlights] → The web tab's full name says "Journal", the user docs change in the same PR, and on a phone the journal sits right under short reviews.
- [Phone label "Reviews" hides the journal] → The same short-label trade Highlights makes today. The web keeps the full accessible name, and the compact reviews keep the journal on the first scroll.
- [Sideways row discoverability] → The next card peeks at the edge, and fine pointers get a scrollbar, as in `.bp-suggest-row`.
- [Playwright churn] → About 36 calls open "Highlights & Journal" and about 22 open "Reviews". `BookDetailPage.openTab`'s `BookTab` type catches stale names at type-check, but test ids don't type-check: `JournalSectionComponent.tab` and `savedPassagesEmptyMessage` locate `highlights-journal*` ids that disappear, so task 3.1 repoints them explicitly.

## Migration Plan

Client-only: the web client, iOS app and Android app each ship the move on their own release, and nothing on the server moves. Rolling back is reverting the client change; no data is involved.
