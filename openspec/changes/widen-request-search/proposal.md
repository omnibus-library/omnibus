# Proposal

## Why

A book request asks Prowlarr one free-text query: the book's title followed by its first author. Indexers return only releases that contain every word, so a subtitle the release leaves out, a plural it doesn't use, or an author written another way (`Laura Hunter` against `Laura A Hunter`) returns nothing. The request then ends stuck as not found while the book sits on the indexers. A request for "Moms on Call" got 0 results for `Moms on Call – Toddlers Laura Hunter`, but `Moms on Call` alone returned 7, the right release among them (#3321).

## What Changes

- The search asks Prowlarr a ladder of up to six free-text queries, one at a time and in order. A query that repeats an earlier one, ignoring case, is skipped:
  1. the full title;
  2. the short title, cut at the first `:`, `;`, `—`, ` - ` or `–` with a space beside it;
  3. the tail title, the part after that cut;
  4. the title with punctuation and bracketed parts removed;
  5. the title with roman numerals swapped for arabic ones, or the reverse, leaving a numeral joined to a word by a dash alone (`Months-4`);
  6. the short title (or the full title when it has no cut) followed by the author's last name.
- A short or tail title under four characters is not asked.
- The author appears only in the last query, as a last name: the last word of the first author, with trailing credentials such as `RN`, `BSN`, `PhD` or `MD` dropped, however they are capitalised or dotted.
- The ladder stops at the first query that yields a best-match result. Otherwise every query runs, and their results are merged, without duplicates, before ranking.
- A result is kept when its title matches the full title or the short title. Its score, and so the best-match badge, use the full title alone, whatever query found it, so a short query can't make a sibling book the best match.
- A version the request already gave up can't end the ladder at a best match. It is still removed from what is offered afterwards.
- A request cancelled or answered while the ladder runs is not searched any further.
- A Prowlarr failure after a result that matches the book's full title was found keeps what was found and ends the search at choosing. A failure before that keeps today's behaviour: retry for up to ten minutes, then stuck.
- A search that ends not found says every query it tried, in order, and names the indexers Prowlarr has switched off ("1 of 14 indexers off (TorrentDownload until …)"), instead of one query and indexer ids.
- Each query is logged with how many results came back and how many were kept, or with the error when it failed.
- Ebooks and audiobooks use the same ladder; only the category differs, as today.
- Requests already stuck are not searched again on their own; Try again runs them through the ladder.
- Out of scope:
  - Prowlarr's structured book search (`type=book` with `{title:}` and `{author:}`), since no indexer in the deployment it was checked against supports those fields;
  - changing how results are scored;
  - cancelling a stuck request, which is its own change (#3319).

## Capabilities

### New Capabilities
- `book-request-search`: how a book request searches Prowlarr: the queries it asks and in what order, when it stops, how results are merged and ranked, what a failed or empty search reports, and what it logs.

### Modified Capabilities

None. No spec covers book requests yet.

## Impact

- `db/src/requests/search.rs`: builds and runs the ladder, merges results and writes the new not-found detail. Its tests in `db/src/requests/search/tests/` drive the ladder against a mock Prowlarr.
- `db/src/requests/prowlarr.rs`: reads the indexer list (`/api/v1/indexer`) to name the indexers that are off.
- `db/src/requests/rank.rs`: keeps a release that matches the short title, with scores and the best-match badge unchanged, since both stay on the full title.
- No REST, wire type, migration or client change: the stuck detail is free text the clients show as-is.
- The `mock-requests` fake Prowlarr answers from the query, so a dev search for a subtitled book reaches choosing through the last query, unbadged. The Playwright mock answers every query, so the E2E search stops after the title query, and `book_request.spec.ts` now expects that one search. Neither mock changes.
- User docs: `site/src/docs/book-requests.html` describes what a search asks for.
