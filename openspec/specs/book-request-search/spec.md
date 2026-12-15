# book-request-search Specification

## Purpose

How a book request looks for versions of a book through the admin's Prowlarr: the queries it asks, when it stops, how it ranks what comes back, and what it reports when nothing does. Binds the REST API's request lifecycle; the web, iOS and Android clients show its outcome as-is.

## Requirements

### Requirement: Search asks a ladder of queries
A request's search SHALL ask Prowlarr up to six free-text queries, one at a time, in this order: the full title; the short title (before the first `:`, `;`, `—`, ` - ` or `–` with a space beside it); the tail title (after that cut); the title without punctuation or bracketed parts; the title with roman and arabic numerals swapped; the short title, or the full title when it has no cut, with the author's last name. Ebook and audiobook requests SHALL use the same ladder.

#### Scenario: A subtitle the releases leave out
- **WHEN** a request is made for a book titled `Moms on Call – Toddlers: 15 Months-4 Years` and the indexers hold a release named `Moms on Call: Toddler Book by Jennifer Walker, Laura A Hunter`
- **THEN** the search asks `Moms on Call – Toddlers: 15 Months-4 Years` first and `Moms on Call` second, and the request reaches choosing with that release among its versions

#### Scenario: An audiobook request
- **WHEN** an audiobook request is made for the same book
- **THEN** the search asks the same queries in the same order, in the audiobook category

### Requirement: Repeated and too-short queries are skipped
The search SHALL NOT ask a query that matches an earlier one in the ladder, ignoring case and surrounding spaces. It SHALL NOT ask a short or tail title shorter than four characters, and SHALL skip any step that produces no query.

#### Scenario: A plain title
- **WHEN** a request is made for `Dracula` by `Bram Stoker` and no query finds a best match
- **THEN** the search asks `Dracula` and then `Dracula Stoker`, and nothing else

#### Scenario: A tail too short to search
- **WHEN** a request is made for a book titled `Dune: II`
- **THEN** the search does not ask `II`

#### Scenario: A numeral joined to a word by a dash
- **WHEN** a request is made for a book titled `Toddlers: 15 Months-4 Years` or `Industry 4.0`
- **THEN** no query rewrites the `4` as `IV`

#### Scenario: A range is not a subtitle
- **WHEN** a request is made for a book titled `Ages 3–5 Activity Book`
- **THEN** the search does not ask `Ages 3`

### Requirement: The author is asked only as a last name
The author SHALL appear only in the last query, as the last word of the first author's name after dropping trailing credentials, such as `RN`, `BSN`, `PhD` or `MD`, with or without dots. A surname that is not a credential, or only spells one in another case, such as `KING` or `Do`, stays. A book with no author SHALL skip that query.

#### Scenario: An author with credentials
- **WHEN** a request is made for a book whose first author is `Jennifer Walker RN BSN`
- **THEN** the last query ends in `Walker`, and no query contains `RN`, `BSN` or `Jennifer`

#### Scenario: A surname in capitals
- **WHEN** a request is made for a book whose first author is `Stephen KING`
- **THEN** the last query ends in `KING`

#### Scenario: A surname that spells a credential in another case
- **WHEN** a request is made for a book whose first author is `Anh Do`
- **THEN** the last query ends in `Do`

### Requirement: The search stops at a best match
The search SHALL stop asking queries once the results gathered so far include a best match. Otherwise it SHALL ask every query in the ladder.

#### Scenario: The full title finds the book
- **WHEN** the first query returns a release that ranks as the best match
- **THEN** the search asks no further query

#### Scenario: Only weaker matches are found
- **WHEN** the second query returns releases that are kept but none ranks as the best match
- **THEN** the search keeps asking the remaining queries

#### Scenario: The best match was given up
- **WHEN** a request is searched again after its best-matching version was given up, and the first query returns that version
- **THEN** the search ignores it, keeps asking the remaining queries, and the request reaches choosing with the other versions found

#### Scenario: Only a given-up version comes back
- **WHEN** a request is searched again after its versions were all given up, and every query returns only those versions
- **THEN** the search asks every query and the request ends stuck as not found, saying every version worth offering had already been tried and given up

### Requirement: The search stops when the request is no longer looking
Before asking each query after the first, the search SHALL check that the request is still looking, and SHALL stop asking and record nothing when it is not.

#### Scenario: A request cancelled during its search
- **WHEN** a request is cancelled while its first query is waiting on Prowlarr
- **THEN** the search asks no further query and the request stays cancelled

### Requirement: Results are merged, kept by full or short title, and ranked against the full title
The results of every query asked SHALL be merged, with a release that more than one query returned counted once. A release SHALL be kept when its title matches the book's full title or its short title, and SHALL be scored, and badged the best match, against the full title and first author alone, whatever query found it.

#### Scenario: Two queries return the same release
- **WHEN** the first and second queries both return the same release
- **THEN** the request offers it once

#### Scenario: A release that matches only the short title
- **WHEN** a request for `Moms on Call – Toddlers: 15 Months-4 Years` by `Laura Hunter, RN` finds `Moms on Call: Toddler Book by Jennifer Walker, Laura A Hunter`
- **THEN** the request offers it, not badged the best match

#### Scenario: A short query finds sibling books
- **WHEN** the short title `Moms on Call` returns releases for three different Moms on Call books, each naming the author
- **THEN** the request offers all three and none of them is badged the best match, since each is scored against the full title

### Requirement: A late Prowlarr failure keeps what was found
When Prowlarr fails on one query after earlier queries found a kept result, the search SHALL stop and end at choosing with what it found. When it fails before any kept result, the search SHALL retry and give up as it does today, ending stuck with the search-failed reason.

#### Scenario: Prowlarr goes away partway down the ladder
- **WHEN** the second query finds a kept release and Prowlarr is unreachable for the third
- **THEN** the request reaches choosing with that release

#### Scenario: The release found was kept only by the short title
- **WHEN** the second query finds only a release kept by the short title, which may be another book of the same series, and Prowlarr rate limits the third
- **THEN** the request reaches choosing with that release, not badged the best match

#### Scenario: Prowlarr is down from the start
- **WHEN** Prowlarr is unreachable for the first query and stays so for the whole retry window
- **THEN** the request ends stuck with the search-failed reason, as it does today

### Requirement: A not-found search says what it tried
A search that ends with no kept result SHALL record a detail that lists every query it asked, in order, says how many results came back and why they were dropped, and names the indexers Prowlarr has switched off with when each comes back, out of how many indexers there are. A query longer than 80 characters SHALL be cut short in the detail with an ellipsis.

#### Scenario: Nothing found while one indexer is off
- **WHEN** every query comes back empty and Prowlarr has switched off one of its 14 indexers, `TorrentDownload`, until a set time
- **THEN** the request ends stuck as not found, and its detail lists each query asked and says `1 of 14 indexers off (TorrentDownload until …)`

#### Scenario: An indexer that is switched off in Prowlarr
- **WHEN** every query comes back empty and Prowlarr reports a failure for an indexer that is switched off in its own settings
- **THEN** the detail does not count or name that indexer

#### Scenario: The indexer list can't be read
- **WHEN** every query comes back empty and Prowlarr's indexer list can't be read
- **THEN** the detail lists the queries and names the indexers that are off by their ids

### Requirement: Each query is logged
The server SHALL log each query it asks at info level, with the request and the query, and either how many results came back and how many of them were kept, or the error when Prowlarr failed.

#### Scenario: An operator reads the server log
- **WHEN** a search asks two queries
- **THEN** the server log has one line for each, giving its query, its result count and its kept count
