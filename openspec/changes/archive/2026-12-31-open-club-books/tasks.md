# Tasks

## 1. Web

- [x] 1.1 Assert an Up next book on the club's Books tab links to its page. Verify with the `AnUpNextBookLinksToItsPage` story in `frontend-js/src/pages/Club/ClubBooks.stories.tsx`; the `PastBooksGoByYearWithAll` story already counts the past books' links.

## 2. iOS

- [x] 2.1 Already shipped: `SuggestionRow` in `Features/Clubs/ClubBooksTab.swift` opens the book, and `ClubUpNextList` in `Features/Clubs/ClubLists.swift` stops it while editing. There is no club fixture for the hermetic UI tests, so this one is checked by hand on a simulator through the `ios-validate` skill.

## 3. Wrap-up

- [x] 3.1 `openspec validate open-club-books --strict`, then archive the change into `openspec/specs/`.
