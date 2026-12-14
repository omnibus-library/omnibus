# Design

## Context

`attempt` in `db/src/requests/search.rs` builds one query, `"{title} {author}"`, calls `Prowlarr::search` once, and hands the results to `rank` (`db/src/requests/rank.rs`). `rank` is pure: it scores each release against the title with `score_title_match`, drops any whose title scores under `MIN_RELEVANCE_SCORE` or that names none of the author's words, and badges the top result the best match when it scores at least `BEST_MATCH_MIN`. When everything is dropped, `not_found_detail` writes the stuck detail, and `failing_indexers` adds Prowlarr's `indexerstatus`, which carries ids only.

`run_search_with` wraps `attempt` in the retry loop: an `Attempt::Transient` (unreachable or rate limited) sleeps and calls `attempt` again until the ten-minute budget runs out.

What was measured against a live Prowlarr with 14 indexers:
- the 7020 category reaches four of them;
- a free-text search takes 0.4–2.2 s;
- no indexer lists `title` or `author` among its book-search parameters, so a `type=book` search with `{title:}` is skipped by every indexer.

## Goals / Non-Goals

**Goals:**
- Find a release that is on the indexers even when the stored title or author doesn't match its name word for word.
- Keep precision where it is today: the best match stays decided against the full title and author, while a result is also kept when it matches the short title.
- Make a not-found detail say enough to diagnose it without opening Prowlarr.

**Non-Goals:**
- Prowlarr's structured book search (see proposal).
- Changing scores or weights in `rank`.
- Re-running requests that are already stuck.

## Decisions

### The queries come from one pure function
A new `db/src/requests/search/queries.rs` exposes `search_queries(title, author) -> Vec<String>`. It builds the six steps, drops empty ones, ones under four characters (short and tail only), and repeats, comparing trimmed and lower-cased. Being pure, every rule is a unit test with no Prowlarr. Its helpers:
- **Short and tail titles:** split at the earliest of `:`, `;`, `—`, ` - ` (a hyphen with a space either side) or `–` with a space beside it. `Spider-Man` and a range such as `Ages 3–5` stay whole.
- **No punctuation or brackets:** drop `(…)` and `[…]` spans, turn other punctuation into spaces, collapse spaces. Letters, digits and combining marks are kept, so accents and Devanagari words stay whole. Case is kept. It does not reuse `normalize_title`, which lower-cases and folds text in ways a query doesn't need.
- **Numerals:** swap the whole words `II`–`X` and `2`–`10` in one direction: roman to arabic when the title has a roman numeral, else arabic to roman. `I` and `1` are left alone, since `I` is usually the pronoun (`I Am Legend`), and so is a numeral with a dash, dot or slash against it (`Months-4`, `4.0`, `24/7`), which is part of a range, compound or number, not a series number. Two through ten covers series numbering; a wider range would rewrite years and counts.
- **Author last name:** take the first author, drop a trailing `, …` suffix, then drop trailing words that are credentials. A credential is one of a fixed list of degree and suffix abbreviations (`RN`, `MD`, `PhD`, `Jr`, …), compared in their usual case after dropping dots, so `M.D.` and `Ph.D` count while a surname such as `Do`, `Ma` or `KING` does not. The last word left is the last name. Alternative considered: send the whole author name. Rejected, since a middle initial or credential in either name sinks the search.
- **Last step:** the short title when there is one, else the full title, then the last name.

### The ladder ranks as it goes
`attempt` loops over the queries. Each answer is merged into the results so far, keyed on Prowlarr's `guid`, the first copy winning. The merged set is ranked after each query against the full title and author, as today; a result that matches only the short title is kept but scores low and is never badged. Versions the request gave up earlier (`store::given_up_guids`, the list `finish_search` filters by) stay in the ranking but can't end the loop: it stops at the first result that isn't one of them and is the best match, since `finish_search` removes them afterwards and keeps its own detail for a search that finds only them. Before each query after the first, the loop re-reads the request and stops when it is no longer `looking`, so a cancelled request is not searched further and nothing is written. The loop stops once the ranking has a best match, and each query is logged at info with its result and kept counts, or with the error when it failed. Ranking is pure and cheap next to a Prowlarr call, so re-ranking up to six times costs nothing worth measuring.

The ebook conversion check (`conversion_available`) starts a process, so it runs at most once per attempt. Its answer is kept for the later rankings, and it is only asked once a result names a convertible format, as today.

Alternative considered: rank each query's results on their own and stop on the first query that keeps anything. Rejected, since a weak match from the short title would stop the ladder before a stronger query ran.

### Keeping by short title
`rank` drops a release as the wrong book only when its title matches neither the full title nor `short_title(title)`, where matching means `score_title_match` reaches `MIN_RELEVANCE_SCORE`. The author rule is unchanged. The score still uses the full title, so a release kept only by the short title is never badged. The cut and the four-character minimum live in `short_title`, shared with `search_queries`, so a short title under four characters keeps nothing extra.

Measured reason: `Moms on Call: Toddler Book by Jennifer Walker, Laura A Hunter EPUB` scores 0 against `Moms on Call – Toddlers: 15 Months-4 Years` and 8 against `Moms on Call`. Ranking against the full title alone would drop the one release the short query exists to find.

Alternative considered: score a release against the better of the two titles. Rejected, since a sibling book such as `Moms on Call: Baby Book` would then score as well as the right one and could be badged.

### Failures partway down
A query that fails gives one of two outcomes:
- **Something is already kept:** the loop stops and returns `Found` with the merged ranking, even when all that was kept matched only the short title. A sibling book offered unbadged costs the reader a glance; ending stuck would lose the right book too, and a 429 can keep Prowlarr cooling down for the whole retry window.
- **Nothing is kept yet:** the failure goes through `search_error` as today. A transient one makes `run_search_with` retry the whole ladder from the first query.

Restarting from the top re-asks the queries that came back empty. A search can take 15 to 40 s when an indexer is slow, so a restart can cost minutes of the ten-minute window; it still avoids carrying ladder state across retries.

### Naming the indexers that are off
`Prowlarr` gains `indexers()` for `GET /api/v1/indexer`, reading `id`, `name` and `enable`. `failing_indexers` joins it with `indexer_status` and says `N of M indexers off (Name until …; Name failing)`, where `M` counts the enabled indexers and `N` those of them with a status; a status for an indexer that is switched off or not listed is left out. The cooldown after a 429 is checked in the one `GET` every data endpoint goes through, so `indexerstatus` and `indexer` make no call during it either. The connection test skips the check, since it asks whether Prowlarr answers now. It is only read when a search ends not found, as `indexerstatus` is today. If the list can't be read, the detail falls back to ids, with no count. If the status can't be read, it says nothing about indexers.

### The not-found detail
`not_found_detail` takes the list of queries asked instead of one query: `searched for “A”, “B”, “C”: 7 results came back: 7 didn't match the book's title and author; 1 of 14 indexers off (TorrentDownload until …)`. Each query is cut at 80 characters with `…`. With at most six queries the detail stays bounded, so no further cut is needed.

## Risks / Trade-offs

- [More Prowlarr calls per request: up to six instead of one, so a book that isn't on the indexers costs six searches] → the queries run one at a time, duplicates collapse (a plain title asks two), and the ladder stops at a best match. Prowlarr's 429 cooldown already stops further calls.
- [A short title can pull in sibling books, such as the other Moms on Call titles] → they are now kept when they name the author, but they score against the full title and are never badged, and the reader picks. That is the intended trade: more chances to find the book, the reader decides between near matches.
- [The fake Prowlarr in `mock-requests` names its releases after the query, so a title-only query gives releases with no author word, and `rank` drops them] → the last query carries the author's last name, so a mock request for a subtitled book reaches choosing through the last query (`<short> <last name> EPUB`), unbadged. One E2E assertion counts the searches made, and is updated.
- [The numeral swap can rewrite a word that isn't a number, such as `X` in a title] → it is one query among six, ranked against the full title, so a wrong rewrite only costs one search.

## Migration Plan

No migration and no wire change. Deploying changes only how new searches run. Requests already stuck stay as they are until someone presses Try again. Rolling back is reverting the change.
