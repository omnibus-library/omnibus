# Tasks

## 1. Web: the journal moves into the reviews tab

- [ ] 1.1 In `BookTabs.tsx`, make `reviews` read "Reviews & Journal" (short "Reviews") and `highlights` read "Highlights". Update `TAB_NAMES` and the stories that name the old tabs: `BookDetail.stories.tsx` (`TabsListTheFourSections`, `ClickingATabShowsItsPanel`, `ArrowKeysMoveBetweenTabs`, `HighlightsTabPutsPassagesBesideTheJournal`, `HighlightsTabSelected`, the empty-book story) and `Accessibility.stories.tsx`. Prove it with a 390px `play` asserting the four short labels, `tablist.scrollWidth <= tablist.clientWidth`, and the accessible name "Reviews & Journal"
- [ ] 1.2 Move `Journal`, the `composing` state and `NewJournalEntryModal` from `HighlightsJournal.tsx` into `ReviewsTab.tsx`, after the reviews and outside the reviews' loading and error return. Mount `Highlights` directly on the `highlights` panel in `BookDetail.tsx`, and delete `HighlightsJournal.tsx` and its story file. Carry its stories over to `ReviewsTab.stories.tsx` (register the journal handlers there): a wished book offers no composer, a new entry publishes into the feed stamped with the reading position, the composer ignores a click outside, and a draft outlasts the reads landing. Add a story where reviews fail and the journal loads, whose `play` finds `reviews-error`, `journal-list` and "New entry"
- [ ] 1.3 In a `BookDetail.stories.tsx` `play`, open the Highlights tab of a book with journal entries and no highlights: assert "No highlights yet", no `journal-section`, and the highlights list spanning the panel at 1440px
- [ ] 1.4 Split `HighlightsJournal.css` into `Highlights.css` and `Journal.css`, imported by the components that use them, drop `.bp-hj`, and move the two-column grid into `ReviewsTab.css` (reviews left, journal right, above 720px, also when nobody else reviewed). Prove it with 1440px `ReviewsTab.stories.tsx` stories for reading, finished, and no household reviews, each asserting the journal sits right of the reviews, then run `just lint-css`
- [ ] 1.5 Add the journal's audience line, drop the "Household" heading from its quiet-readers note, and prove it with a `ReviewsTab.stories.tsx` `play` that finds the line and finds no share action inside `journal-section`. Check the journal's `journal-empty`, `journal-error` and `journal-quiet` stories still pass, then run the frontend-js checks in `frontend-js/README.md` (biome, tsc, vitest)
- [ ] 1.6 Update the docs that name the old layout: `site/src/docs/book-pages.html`, `highlights-and-bookmarks.html`, `journal-and-reviews.html` (including its "New journal entry, if the tab is empty"), `kobo.html` and `ios.html` (the tab list and the `#highlights-journal` section), plus `frontend-js/README.md`, `docs/qa/agentic_exploration/flows/browsing_book_details.md`, `sharing_a_review.md` and `pitfalls.md`. Verify with `just site-docs-check` and with `grep -rnE "Highlights (&|&amp;) Journal|book's journal|New journal entry" site docs frontend-js/README.md` returning nothing

## 2. Web: compact reviews on a phone

- [ ] 2.1 Add `ratingPrompt(percent)` beside the review helpers and prove it with vitest cases for 62%, 0%, unknown and 100%
- [ ] 2.2 Make your review compact at 720px and under: the prompt card (one-tap stars, "Write a review", the prompt from `progressQuery`), the preview card (stars plus a two-line clamp, or "Only private notes so far", with "Read your review" driven by `useClampOverflow` and expanding in place to the full card), and stars with "Write a review" when nothing is written. Prove each with a 390px `ReviewsTab.stories.tsx` `play` that taps the control and asserts the result, including that a fourth-star tap saves without opening the composer
- [ ] 2.3 Point `leaveReview` at the compact card: stars when unwritten, "Read your review" when written. Prove it with a 390px `BookDetail.stories.tsx` `play` driving the finish card's review action for a reader with a written review
- [ ] 2.4 Lay `OtherReviews` out as one sideways row at 720px and under, with equal-height cards, a three-line clamp, "Read more" driven by `useClampOverflow` and expanding in place, `tabIndex={0}` with an accessible name on the row, and the count plus household average in its heading. Prove it with 390px stories whose `play` asserts the row scrolls sideways, the journal follows it, a short but overflowing review offers "Read more", a row of rated-only cards is focusable, and a spoiler card shows `review-spoiler-veil` until `review-spoiler-reveal`
- [ ] 2.5 Extend `Accessibility.stories.tsx` with plays in the style of `StageMenuFocusShowsARing` and `TouchTargetsAtPhoneWidth` for the new controls ("Write a review", "Read your review", "Read more", the row): a visible focus ring and 44px targets at 390px. Scope `TouchTargetsAtPhoneWidth`'s "Read more" lookup so the household cards' buttons don't break it

## 3. Playwright

- [ ] 3.1 Change `BookDetailPage.openTab`'s `BookTab` type to the new names and update every call in `journal.spec.ts`, `book_detail.spec.ts`, `pdf_reader.spec.ts`, `reviews.spec.ts` and `review_sharing.spec.ts`. Repoint `JournalSectionComponent.tab` at the reviews tabpanel's `journal-section`, drop the `highlights-journal-empty` fallback from `BookDetailPage.savedPassagesEmptyMessage`, and fix the doc comments in `JournalSectionComponent.ts` and `SavedPassageCardComponent.ts`. Verify with `just lint-ts` and `just e2e-ci tests/flows/journal.spec.ts tests/flows/book_detail.spec.ts tests/flows/pdf_reader.spec.ts tests/flows/reviews.spec.ts tests/flows/review_sharing.spec.ts`
- [ ] 3.2 Update `.claude/rules/04a-playwright-surfaces.md` where it names the old tab, and re-check the `add-playwright-flow` and `ui-validate` skills per rule 98. Verify by grepping the rule and both skills for the old tab name

## 4. iOS

- [ ] 4.1 Lift the journal section out of `BookHighlightsTab.swift` into its own view, append it to `BookReviewsTab` after the reviews (outside their loading and failure states), and move `onWrite` and `onOpenEntry` in `BookDetailView.swift`. Prove it with an `omnibusUITests` case: on `book-tab-reviews`, `journal-new-entry` exists; on `book-tab-highlights`, it doesn't. Run `just ios-test-ui`
- [ ] 4.2 Add the iOS `ratingPrompt` helper and the compact-state choice (prompt, preview, notes only) to `DetailReviews`, and prove them with cases in `omnibusTests/ReviewTests.swift`. Then make `MyReviewCard` compact: the prompt, a two-line preview, and "Read your review" expanding in place with the measured-height pattern `OtherReviewRow` uses. Run `just ios-test`
- [ ] 4.3 Show the household's `OtherReviewRow`s in a horizontal `ScrollView` of fixed-width cards, keeping the average heading and the spoiler blur, and add the journal's audience line. Prove the row's veil choice with a `DetailReviews` case in `ReviewTests.swift`, then check the layout in both panes with `ios-validate` screenshots (phone, and the two-pane trailing pane via `just ios-pose open`)

## 5. Android

- [ ] 5.1 Move `JournalSection` from `highlightsSections` to the end of `reviewsSections`, and update `BookDetailSlotsTest`: the Reviews tab is `MyReviewSection, HouseholdReviewsSection, JournalSection`, and the Highlights tab holds `HighlightsSection` alone. Verify with `./gradlew test`
- [ ] 5.2 Add the Android `ratingPrompt` and compact-state choice beside `MyReviewModel`, proved in `MyReviewModelTest`. Make `MyReviewCard` compact, put the household cards in a `LazyRow` that keeps `householdAverage` and the spoiler reveal, and add the journal's audience line. Re-record `MyReviewCardScreenshotTest` and `HouseholdReviewsScreenshotTest` and add a journal-heading screenshot, verified with `./gradlew testDebugScreenshotTestDefaultTestSuite` and `./gradlew lint`

## 6. Integration

- [ ] 6.1 Run `ui-validate` against the book page at 1440px and 390px, and check both tabs against the updated `browsing_book_details.md` Pass criteria. Then run `just check` and `openspec validate move-journal-to-reviews --strict`

## Workflow follow-up

- Once shipped, add the PR and date to the Figma "Reviews & Journal Proposals Header" meta line and move the section's status from Proposal to Shipped.
- Archive the change after review.
