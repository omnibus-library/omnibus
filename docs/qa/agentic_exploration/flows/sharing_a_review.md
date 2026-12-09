# Sharing a review by link

| | |
|---|---|
| **Runs** | on its own |
| **Owner-only** | no — your own review |
| **Surfaces** | web |
| **Actions** | `rating.set`, `review.write`, `review.share`, `review.open`, `review.unshare` |

A reader can send their own review to someone who has no account: a link
opens a public page with the stars, the review text, the reader's name and the
book. Three promises are worth testing, because each is a leak or a lie when
it breaks: **private notes never appear** on that page, the page shows the
review **as it is now**, and a link that was stopped **never works again**.

**It is off unless the instance allows it.** Review links need an admin to
have turned them on and the server to have a public URL. Both are
Administration settings, on the rails in [start.md](../start.md#rails), and
the runner only draws this flow where they are set. If your review card has no
Share tool, or its dialog says review links are turned off or the server has
no public address, journal `review.share` as `refused` with the dialog's
words, end the flow `uncertain`, and **do not** go to Administration.

## Steps

1. Open a book you have an opinion about and go to its **Reviews & Journal**
   tab. Pick one you have not reviewed in this run.
2. Write your review. Give it stars, a few sentences of real opinion with a
   **phrase you will recognise again**, and **private notes** carrying a
   *different* phrase you will recognise — the notes phrase is the one that
   must never turn up in public. Save it, and confirm the card shows the text
   and marks the notes as only yours. If the book already carries a review of
   yours from an earlier run, edit that one; a reader has one review per book.
3. Share it. Your card has a link icon, **Share review**; it opens a dialog
   that says what the link will show. Create the link and read it from the
   dialog. Press **Copy link** as well and journal what the button then said.
4. Open the link. It is the one address besides the base URL you may put in
   the address bar, because the app handed it to you to paste. Read the page
   the way the person you sent it to would: the book's cover, title and
   authors, your name, your stars, your review with its formatting. Then look
   for what must not be there: your notes phrase, the app's nav, any way into
   the rest of the library. The page is not part of the app, so return through
   the base URL when you are done.
5. Confirm it needs no account. Request the link once with **no session at
   all** — from your shell, with no cookies, saving the answer into your
   scratch directory — and read what came back: a `200`, your review phrase in
   it, your notes phrase nowhere in it.
6. Under the review is a note that it comes from someone's own Omnibus, with a
   link to the Omnibus website. Read where the link points without following
   it off the instance, dismiss the note, reload, and confirm it stays gone.
7. Change the review in the app — reword a sentence, or change the stars — and
   open the link again. It must show the new version. Open **Share review**
   again and confirm the link itself has not changed.
8. Half the time, also exercise spoilers before moving on: tick **Contains
   spoilers** on the review, or hide a few words between double pipes, and
   confirm the public page keeps them hidden until you choose to see them —
   from the keyboard as well as the mouse.
9. Stop sharing, from the same dialog. Open the old link: it must say there is
   nothing to read, and answer `404` to the no-session request, with none of
   your review in it.
10. Share the review again. The new link must differ from the old one, and the
    old one must still open nothing.
11. **Stop sharing again before you finish.** The instance outlives the run,
    and a link left behind is a public page nobody is watching. Confirm the
    last link is dead too.

## Journal

`rating.set` with the stars you gave, old and new — the stars on a review are
the book's rating, and the audit checks them. `review.write` with the uuid,
the **verbatim review text** in `params.body_verbatim`, the notes in
`params.notes_verbatim`, and whether you ticked the spoiler flag; write it
again for the edit in step 7, with the text after the edit. `review.share`
with the uuid and the full link in `params.link`. `review.open` once per
visit, with the link, `params.session` (`browser` or `none`), the status you
got, and what you saw or did not see. `review.unshare` with the link you
stopped. The audit reads back the stars only; the review text and the link are
checked by you, on the page, which is why the phrases matter.

## Pass

- The dialog creates a link, and the link opens your review without an
  account.
- The page shows the right book, your name, your stars and your text, with
  formatting rendered rather than shown as markup.
- Your private notes appear nowhere on the page, in the browser or in the
  no-session answer.
- An edit shows on the page at the same link.
- A spoiler stays hidden on the page until revealed, and reveals from the
  keyboard.
- The note about hosting Omnibus can be dismissed and stays dismissed after a
  reload.
- A stopped link opens the "nothing to read" page and answers `404`; sharing
  again gives a different link and does not revive the old one.
- You finish with the review not shared.

## Fail

- **Any of your private notes appears on the public page.** This is the worst
  outcome the flow can find; report it `high`.
- The page shows another reader's review, another book, or the wrong name or
  stars.
- The page shows an older version of the review after you saved an edit and
  reloaded.
- A stopped link still shows the review, to the browser or to the no-session
  request — or comes back to life when you share again.
- Sharing again returns the link you stopped.
- The page offers a way into the library, or shows anything of the app to a
  visitor with no account.
- A review marked as containing spoilers shows its text before you ask for
  it, or its text turns up in the page's preview description (`og:description`
  in the no-session answer).
- The dialog creates nothing and says nothing, or the link it shows opens
  nothing while the dialog still says it is shared.

## Sharp edges

- **The Share tool needs something to share.** It appears once the review has
  stars or text. A review left with only private notes loses its link for
  good; that is the design, not a defect.
- **An admin sees the tool even where links are off**, and the dialog then
  says which setting is missing. A reader does not see the tool at all. Both
  are the "not available" case above.
- **The page is tinted by the book.** Each review takes its book's colour, and
  a review of four stars or more opens with a burst of ribbons; a cooler one
  does not. A book with no cover shows a plain plate with its title. None of
  that is a finding. With reduced motion on, nothing moves.
- **The date on the page is your own time zone's**, once the page's script has
  run; the no-session answer carries the UTC date. One day's difference
  between the two near midnight is expected.
- **Dismissing the note is remembered by your browser**, for every review this
  server shares, so it will not come back on your second link. A fresh
  browser would show it again.
- **A hidden review is still in the page's source.** The no-session answer
  carries a spoiler review's text behind its **Show review** control; only the
  preview description leaves it out. Finding it in the source is not a leak.
- **Copy link may say "Couldn’t copy".** A browser with no clipboard refuses
  the copy, and the button says so; read the link from the field instead.
- **A dead link says nothing about why.** Never made, stopped, deleted: the
  page is the same for all three, on purpose.
- Chat apps build a preview from the page. You cannot see one from here, so do
  not report its absence.
