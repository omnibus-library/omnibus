# Browsing a book's details

| | |
|---|---|
| **Runs** | on its own |
| **Owner-only** | no |
| **Surfaces** | web, iOS |
| **Actions** | `book.view`, `rating.set`, `status.set`, `nav.follow`, `ui.tab` |

Open a book and look at it without reading it — the way you do when deciding
whether to. This flow is the widest surface in the app and the most likely to
turn up something cosmetic that no assertion would catch.

## Steps

1. Reach a book's detail page from wherever you happen to be.

   **In the library's table view, click the book's cover.** The cover cell is
   the row's one navigation affordance — it is the link named "Open details
   for …", and it is what the keyboard reaches. Most of the other cells
   (title, author, series, tags, genres, published, language) are inline
   editors that open themselves on a click. Clicking a title and landing in an
   edit box is the table working as designed; it is **not** a broken row, and
   must not be journalled as one. In grid view, click the tile.
2. Actually read the page — the hero and every tab. Cover, title, author,
   series, description, formats, dates, identifiers, tags, genres, ratings,
   saved passages, suggestions.
   There is **no page count** on this page, and a chapter figure appears only
   once a position exists ("Ch. 7" on the hero's progress bar) — do not report
   its absence on a book you have not opened.
3. Ask of each thing: is this plausible? A publication year of 0101, a date in 1900,
   an author of "Unknown, Unknown", a description that is raw HTML, a cover
   that belongs to another book — all findings.
4. Then do **each** of the following, in whatever order you like. You do not
   choose between them — a flow never samples its own steps:
   - **Rate it.** Set a rating, confirm it takes, reload and confirm it stuck.
     Then clear it, confirm the clear sticks, and set it once more — leave a
     rating behind, because the audit reconciles against one.
   - **Set a read status.** The menu lists **Unread**, **Want to read**,
     **Reading**, **Rereading**, **Finished** and **DNF**, in that order;
     Rereading appears only once the book has a finished read, and a screen
     reader hears DNF as "Did not finish". Want to read is a status, not the
     wishlist (that is reached through the nav's Add menu). Move between them
     and watch the home page and the reads line under **Your reading**
     ("2 reads · Finished May 17, 2026"). On a finished book, Reading,
     Rereading and the hero's **Read again** ask "Start a reread?" first;
     confirm it both ticked and unticked on "Start from the beginning".
   - **Look through the reading log** under Your reading, once the book has a
     read: pick an older read and check only its sessions show, and delete a
     read you made in this run. The dialog mentions stats only for a finished
     read; afterwards the status and the reads line follow the reads left.
   - **Follow every link the page offers**, and confirm each destination is
     about the thing you clicked. The page can carry all of these; say which
     it had, and journal `nav.follow` for each one you took:
     - the **series** name — the one link reliably present on a series book;
     - the **author** — the lead name, and the "+N more" beside it on a book
       with several creators, which goes to the author page too. Some books
       show their author as plain text with no link; that *is* worth
       journalling, as an observation about that book rather than a failure;
     - the **file picker**, on a book with more than one file of a format —
       each entry opens the reader or player on that file;
     - **Open in book** on a saved passage on the Highlights tab —
       it must open the reader *at that passage*, not at the start;
     - a **suggestion's** outward link, which leaves the app for Hardcover;
       journal that it opened the right book there and come back;
     - the physical pill's **find** link on a book with a paper copy;
     - **Merge with…**, in the **More** menu and on the Files & Details tab
       (shown to admins and readers with the edit permission, on a book with
       files) — on a book whose other format exists as a separate book, it
       lists candidates to join, marking one in the same series. Read what it
       offers and journal it; take it only if **you own both** books, the same
       rule as [merging_books.md](merging_books.md).
     Tag and genre chips are not links and go nowhere — that is correct. The
     export menu's downloads are for you to *see*, not to take: a download
     fetches a real file and Send to Kindle is on the rails. A book with
     **none** of the optional links — one author, one file, no passages, no
     paper copy, no other format, suggestions off — is a common and legitimate
     draw; journal which were absent rather than hunting.
   - **Look at the suggestions.** These come from Hardcover and need a
     server-wide API key. If the panel offers an "Add a Hardcover API key" CTA
     instead of books, the feature is switched off — that is **not** a finding,
     and you must not go to Administration to enable it. Note it and follow the
     sibling "More by <author>" panel instead.
   - **If the book has both an ebook and an audiobook**, look for the
     immersive-read invitation and the two separate positions. Reading
     position and listening position are independent; both showing is
     correct, and one moving because the other did is not. On the Files &
     Details tab the sync row may carry one more line, labelled **Omnisync**,
     saying whether the two formats are matched word by word: "Matched word
     by word · Book.epub with all files", "Waiting to match · 2 ahead",
     "Matching · 38%" over a progress bar, "Out of date" naming the pair,
     "Couldn’t match" with a reason, or "Language not supported yet". Read it
     and journal what it said; a line that names a file the book doesn't
     list, or a percent that never moves while you watch, is a finding.
     Admins also see **Generate Omnisync Map**, **Cancel** while a match
     waits or runs, or **Regenerate** and **Remove** beside it — do not press any of them: a
     map costs the server an hour or more and is instance-wide, so it is on
     the same rails as Administration.
   - **Walk the tabs.** On the web the page is a hero over four tabs —
     **Overview**, **Reviews & Journal**, **Highlights** and **Files &
     Details** (a narrow window reads them "Reviews" and "Files") — and only
     the open one is on the page. Open each and confirm it holds what its name
     says, with nothing clipped or doubled; the journal sits on Reviews &
     Journal, beside the reviews in a wide window and after them in a narrow
     one, and Highlights holds only passages — a map of the book, search and
     a colour filter, and a card each with a ⋯ menu to recolour or delete it;
     the arrow keys move between tabs too. Journal `ui.tab` with what each held. Settings →
     Preferences still carries a **Scroll stops** switch, but nothing on this
     page reads it — there is one layout, whichever way it is set, and iOS has
     no such setting — so leave it alone.
5. Come back to the book and confirm the page is as you left it.

## Journal

`book.view` with the uuid and a short note of anything that looked off, even if
you are not sure. `rating.set` and `status.set` with old and new values —
these are per-user state the audit will check. `nav.follow` with what you
clicked and where you landed, one per link. `ui.tab` with the tab and what it
held; the audit does not check it.

## Pass

- The page renders completely, with no missing sections or placeholder text.
- Every field is plausible for the book it describes.
- Rating and read status take effect immediately and survive a reload.
- The status shown after a choice is the one the server worked out: Reading
  on a finished book shows Rereading.
- The reads line counts every read and dates the one the status calls for;
  a deleted read leaves the log, the count and the status at once.
- Links go where their label says — every one you found, not just the first.
- Every tab opens and shows what its name says.
- The Files & Details sync row's word-by-word line, when there is one, names
  files the book's Files list shows.

## Fail

- Fields belonging to a different book.
- A rating or status that reverts, or lands on the wrong book.
- A link to an author or series that 404s, or shows an unrelated one.
- A section that spins forever or shows an error.
- Someone else's rating shown as yours.
- "Open in book" on a passage opens the book at the start, or a different
  passage.
- A tab that is blank, clipped or duplicated, or shows another tab's
  content.

## Sharp edges

- Not every book has a series, a description, or suggestions. Absent is fine;
  broken is not. Say which you saw.
- Suggestions come from an external service and may legitimately be empty or
  slow. An empty suggestions panel is not a finding; an error in it is.
- **Another agent may have edited this book's metadata a moment ago.** Fields
  changing between two visits is expected in a shared library.
- Read status changes move a book **off** the continue surface (Finished and
  DNF remove it) but do not necessarily put one **on**: marking a never-opened
  book as Reading adds nothing, because the surface is driven by reading
  progress. Both directions are correct.
- Switching straight back from a status you picked by mistake (Reading, then
  Unread, with no reading between) leaves no read behind: the log stays empty
  and the reads line absent. Correct.
- Opening a finished book and reading a page does not start a reread; only
  five minutes of reading after moving on, or a point of progress, does.
- The open tab is not in the address: a reload, or coming back to the book,
  opens on Overview again. Correct.
- On iOS the series name is plain text, not a link, and there is no control
  that clears a rating (set and re-set work). Journal both as observations
  about the surface, not failures of the step.
- Setting a never-opened book to **Reading** has been observed to mint a 0%
  position and put the book on the continue fan. Whether that is intended is
  open; journal exactly what the home page and the detail page show before
  and after the status change rather than deciding.
- **A book that was never matched word by word shows no Omnisync line** to a
  reader, and "Not matched word by word yet." only to an admin while Omnisync
  is on. A reader on a different narration from the one the line names gets
  syncing by chapter, not by word; the line naming another file is how the
  page says so, not a mismatch. The line words matching in plain terms on
  purpose: "alignment" or "CTC" anywhere on the page is a finding.
