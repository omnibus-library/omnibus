# Proposal

## Why

The household journal shares the Highlights tab today, which leaves Highlights only half the page and keeps the journal apart from the reviews it is most like: both are readers' own words about the book, shared with the household. Planned work on Highlights (search, colour filters, books with hundreds of highlights, club notes) needs the full width, and giving the journal a tab of its own would make five tabs, which no longer fit on a phone.

## What Changes

- The journal moves from the Highlights tab to the Reviews tab, always after the reviews, on every client: the web (desktop and phone), iOS and Android. On the web the tab becomes "Reviews & Journal" (shortened to "Reviews" on a phone); iOS and Android keep "Reviews". The tab count stays at four everywhere.
- The Highlights tab holds no journal and spans the full panel width, with its own empty state in place of the shared "No highlights or journal entries" note.
- On a wide web layout the reviews tab keeps two columns: your review and the household's reviews on the left, the journal on the right, whether you are reading the book or have finished it.
- On a phone (web at 720px and under, iOS, Android) reviews become compact so the journal is a short scroll away: your review is one card (stars, "Not rated yet" and "Write a review" while unrated; stars and a five-line preview once written), and the household's reviews sit in one sideways-scrolling row of equal-height cards that ends with "See all", which opens the full list.
- On the web, your review's share, edit and delete actions move up beside the "Your review" heading, so the card has no empty band above the stars.
- The journal no longer waits on the reviews: if the reviews are loading or fail, the journal and "New entry" still show.
- No REST API, data or sync change: the same reviews and journal data render in a new place.

Design reference: Figma, Omnibus Web · Books & Browse → Book Details → "Proposal 1 · Reviews & Journal" (node `199:19476`), the "compact reviews on top" phone option and its "Book Details / Household Reviews · See All / 390" frame.

## Capabilities

### New Capabilities
- `book-page-tabs`: the book page's four tabs, their labels on each client, and which tab holds the journal and the highlights.
- `book-reviews-journal`: how the reviews and the household journal lay out together in their tab, in what order, on wide screens and phones.

### Modified Capabilities

None.

## Impact

- Web: `frontend-js/src/pages/BookDetail/` (the tab list, the Highlights & Journal tab and its stylesheet, the Reviews tab and its cards, `BookDetail.tsx`'s leave-a-review focus, stories).
- iOS: `omnibus-ios/omnibus/Features/BookDetail/` (the Highlights tab gives up its journal section; the Reviews tab gains it and the compact layout), plus unit and UI tests.
- Android: `clients/android/` book detail slots (`HighlightsSections.kt`, `ReviewsSections.kt`), the review and journal sections, `BookDetailSlotsTest` and screenshot tests.
- Playwright: the book page object, the journal component, and every spec that opens "Highlights & Journal" or "Reviews".
- Docs: `site/src/docs/` (including `ios.html`), the agentic-exploration flow docs, `.claude/rules/04a-playwright-surfaces.md` and `frontend-js/README.md`.
- No server, database, OpenAPI or device-sync change.
