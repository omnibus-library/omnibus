# Checking in a physical book

| | |
|---|---|
| **Runs** | on its own |
| **Owner-only** | filing a copy: no; removing one: **yes** — see below |
| **Surfaces** | web, iOS |
| **Actions** | `checkin.start`, `checkin.lookup`, `checkin.confirm`, `book.add`, `checkin.remove` |

Record a print copy of a book. The same check-in screen (**Add a copy you own** on the web) that
[wishlist](wishlist.md) uses has two other outcomes, and this flow is about
those: filing a copy against a book you already have digitally, and adding a
book you own only on paper.

**Physical copies are library-wide.** A PHYS badge in the library, a physical
pill on the detail page, and the ISBN binding the copy files under are seen by
every reader and outlive the run. The ownership guard treats copy removal as
destructive, so **you can only note or remove a copy you filed yourself** —
and only delete a paper-only book you created here. Never file copies against
the baseline corpus.

## Steps

1. On the web, open the nav's **Add** menu and choose **Add a copy you own**.
   It opens a dialog over the page you are on, not a page of its own; on iOS it is behind the Library
   masthead's `+` → Add books → Scan a barcode, which on a simulator offers
   ISBN and title fields instead of the camera.
2. Enter an ISBN, or search by title. **There is no author field** — a title
   alone, as [wishlist.md](wishlist.md) says.
3. Read the candidates. The lookup checks your library first, then external
   services, and the outcome it offers depends on what it found:
   The web's no-match screen offers three buttons — **"I own it — add to my
   collection"**, **"I already have this book"** and **"Add to my wishlist"**.
   "I own this copy" is the *heading of the confirm screen*, not an option.
   - **Recognition** — the book already carries your copy. The web says
     nothing and navigates straight to it; there is no "In your physical
     collection" screen on this surface. Journal it and pick another book.
   - **"I own this copy"** — the confirm screen for a book already in
     the library (digitally, or as someone's print copy — the subtitle says
     which), reached from a title match or an exact-edition ISBN. An
     **"Is this the book?"** interstitial comes first only when the ISBN you
     entered is on no book in the library; a matching edition goes straight
     through. This path offers an **Edition note** at file time, on iOS as on
   the web. A reader
     whose upload permission is off cannot reach it without breaking the
     corpus rule, so the paper-only path below is their only route to a copy
     they can note and remove.
   - **"I own it — add to my collection"** with no digital match — creates a
     paper-only book and its first copy. Take this path for a real book that
     is not in the library. This path offers **no note field**; the note is
     reachable only from the copy card afterwards.
     **Journal `book.add` for the result with its uuid**: a book you created
     here is one you own, exactly as an upload would be, and without that
     entry nobody can ever remove it.
   - **"I already have this book"** — not iOS-only; it is one of the web's
     three buttons, and it opens a **"Which book is this?"** library picker
     that files the copy against a book already in the library with no new
     row. Say what you find there; the path past its search is uncovered.
   - **On your wishlist** — the book is on your own wishlist. The same
     "I own this copy" confirm opens, saying so, and adding the copy
     takes it off your wishlist; the success screen names the book and says
     the entry went.
4. Confirm. Watch for the confirmation naming the right book.
5. Open the book's detail page and confirm the physical copy is shown — on
   the web a **Physical copy** card on the **Files & Details** tab reading "Physical copy /
   Added N minutes ago by you / ISBN …" — another reader's copy names
   them instead of "you". The phrase "In your physical
   collection" is the *confirmation dialog's* heading and is not visible text
   on this page — it exists only as a `title` on the format badge and an
   `aria-label` on the physical pill, so do not hunt for it. On iOS, a
   Physical copy row and an "On your shelf · physical copy" bar. Then confirm the library shows it: the web **table**
   view's Formats cell carries PHYS; grid tiles carry no badge on either
   surface.
6. If the copy card offers a note — where it lives, its condition — write
   one a person would write, journal it as `checkin.note`, and confirm it
   sticks after a reload. iOS takes a note only at check-in (step 3's
   Edition note); its copy row offers none afterwards.
7. Re-run the same lookup. The web navigates straight to the book with no
   message; iOS shows an "Already on your shelf" card. Both are recognition.
8. Occasionally, on a book **you own**, remove the copy and confirm the card
   and badge go. There are two dialogs, and which you get depends on the
   copy: a **non-last** copy asks "Remove this copy?" with Cancel / **I sold
   it**; the **last** copy of a paper-only book asks "Remove your last copy"
   with Cancel / Move to wishlist / **Remove from library**, and removing it
   removes the book. Both are correct. On iOS the copy row has no remove
   control; only an admin's **Delete files…** / **Delete record…** sheet, in
   the book's ⋯ menu, lists the copy as an item to un-record. The same rule
   holds there: a copy you filed, on a book you own, or leave it and say so.
   **Remove only a copy you filed yourself.** The server refuses a note or
   removal on anyone else's copy with a 403 (an admin excepted), and the card
   offers neither control there. If you are offered the control on a copy you
   did not file, that is the finding: report it and do not click.

## Journal

`checkin.lookup` with the query and the candidates, as in
[wishlist.md](wishlist.md). `checkin.confirm` with the path taken, the book's
uuid, and the ISBN filed. `checkin.note` with the note text. `book.add` for
a paper-only book, with the uuid and the title and author the app recorded
(on iOS, the title in `params.title`). `checkin.remove` with the uuid.

**The audit does not verify copies.** Physical copies are library-wide state,
and the vocabulary lists `checkin` as out of scope; the `book.add` for a
paper-only book is the one entry here it checks — and a `checkin.remove` on
that book supersedes it, so a paper-only book you created and then removed
is expected to be gone. Your journal is still the
record — a copy that appears with nothing journalling it is what the runner
will ask about.

## Pass

- The lookup offers the outcome that matches the book's real state in the
  library.
- Filing confirms, and the pill and badge appear.
- A paper-only book appears in the library with the title and author the
  lookup returned, and its detail page opens.
- The same lookup afterwards recognises the copy.
- Removal on an owned book removes the copy and nothing else.

## Fail

- A copy files against a different book than the one confirmed.
- A paper-only book appears with empty or wrong metadata.
- The pill or badge is missing after a reload.
- Removing a copy from a book that **has files** deletes the book, or
  removes a different copy. High severity. (Removing the last copy of a
  paper-only book removes the book by design.)
- The lookup offers "I own it" for a book that is plainly in the library.

## Sharp edges

- The external lookup is a third-party service: it can be slow, empty, or
  rate-limited. The app must say so clearly; a clear message is `uncertain`,
  a hang is a fail.
- A paper-only book has no file, so it cannot be read or played. Its detail
  page saying so is correct.
- Another agent may file a copy against the same book while you look at it.
  Two copies of one book is a legitimate state.
