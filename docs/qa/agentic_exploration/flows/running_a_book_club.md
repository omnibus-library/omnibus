# Running a book club

| | |
|---|---|
| **Runs** | on its own |
| **Owner-only** | no; a club is yours once you create it |
| **Surfaces** | web (create, invite, pick a book, share a highlight from the reader and from the book page, change who sees it) |
| **Actions** | `club.create`, `club.invite`, `club.start`, `highlight.share`, `highlight.audience`, `nav.club` |

Start a club, invite another reader, give it a book, then share a passage of
that book with the club from the reader and find it on the club's Highlights tab.
You are the only one acting: whoever you invite does not answer during your
run, so you see the club as its only member.

## ⚠️ Read this before you start

**Clubs can be turned off.** If the top bar has no **Clubs** link, an admin
has switched them off. That is not a defect; journal `nav.club` with
`clubs off` and stop the flow.

**Other readers' highlights are hidden until you've read past them.** On a
club's Highlights tab, one another member shared shows only as "N highlights
ahead of you" until your own furthest place in the book reaches it. Never
report that count as a missing highlight. Your own always show.

**Only EPUB passages can be shared.** The **Who can see it** choice appears in
the EPUB reader's selection menu and nowhere in the PDF or comic readers.
Pick a book with an EPUB file.

**Share highlights opens the book's page, not a list of its own.** The club's
**Share highlights** link opens the book's **Highlights** tab already in
select mode; sharing happens there.

## Steps

1. Open **Clubs** in the top bar. Journal what the page lists: invitations,
   your clubs, open clubs.
2. Click **New club**. Name it the way a reader would, *Sunday Readers* or
   *The Long Books*, never your actor id or `test`, and do not reuse a name.
   Leave it **Private**. Click **Create club**; its page opens. Journal
   `club.create` with the name.
3. On **Overview**, click **Invite a reader**, search for one other reader by
   name, and click **Invite** beside them. The row says **Invited**, and
   after you close the dialog they are listed under **Invited** below the
   members. Journal `club.invite` with their name.
4. Click **Pick a book** on the stage, search the library for an EPUB, and
   click **Start** beside it. The stage now reads **Reading** and the book's
   title. Journal `club.start` with the book's uuid.
5. Open the book in the reader from its page. Select a sentence. Under the
   colours, **Who can see it** lists **Only me**, your club and **Everyone**,
   with your club chosen and "Shown once they've read this far." under it.
   Pick a colour. Journal `highlight.share` with the passage and the club.
6. Open the reader's highlights list. Each row names who sees it; the one you
   just made names your club. Click **Select**, tick one other highlight if you
   have one, pick your club under **Share with**, and click **Share**. Journal
   `highlight.share` for each.
7. Go back to the club's page, open **Highlights** and click **Share
   highlights**. The book's **Highlights** tab opens with a bar of **0 selected**. Each card
   says who can see it. Tick one highlight that reads **Only me** (press
   **Not shared yet** to see only those), choose **Share with** and your club;
   it now names your club. Journal `highlight.share` with the passage. Press
   **Done**.
8. Go back to the club's page and open **Highlights**. Your passages are there
   under their chapters, marked **You**, with the colours you chose on their stripes.
9. On one of your highlights, open **⋯**, then **Who can see it**, and choose
   **Only me**. It leaves the club's Highlights tab. Journal
   `highlight.audience` with the passage, `club` before and `private` after.
10. Reload the club's page and confirm steps 3, 4 and 9 held.

## Journal

`club.create` with the name. `club.invite` with the reader's name.
`club.start` with the book uuid. `highlight.share` with the passage and the
audience. `highlight.audience` with the passage, before and after.
`nav.club` for each look at a club's page.

## Pass

- The club exists under the name you chose, with you as **Owner**.
- The invited reader is listed under **Invited**.
- The stage reads **Reading** and the book you started.
- The reader's selection menu offers your club and chooses it by default
  while it is the only club of yours reading the book.
- A highlight made for the club shows on the club's Highlights tab as yours, and
  leaves it once you choose **Only me**.
- Each row in the reader's highlights list, and each card on the book's
  Highlights tab, names who sees it, and Share changes every ticked one and
  no other.

## Fail

- A highlight from another reader shows its passage before you have read that
  far. High severity: it is a spoiler.
- **Who can see it** appears in the PDF reader.
- The selection menu defaults to **Only me** while exactly one of your clubs
  is reading the book, or to a club while none is.
- A shared highlight shows on the Highlights tab of a club it was not shared
  with.
- Share changes a highlight you did not tick, or one a filter hid after you
  ticked it.
- The club, the invitation or the book is gone after a reload.

## Sharp edges

- **Clubmates' highlights show in the EPUB reader as a dotted line** under the
  words, on the page they are on and not before, even one the club page still
  counts as ahead of you: the page you are on already shows its words. A click
  or tap on the line lists who highlighted it. None show when **Others'
  highlights**, in the reader's display settings, is None.
- **A reader whose place isn't tracked sees no highlights but their own** on the
  club and book pages. The stage says "Your place isn't tracked" and Highlights
  says shared highlights stay closed. Correct: the server can't tell how far
  they've read.
- **Highlights have no replies.** There is no way to answer one; do not
  hunt for it.
