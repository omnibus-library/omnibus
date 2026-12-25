# Adding a highlight

| | |
|---|---|
| **Runs** | inside reading_a_book |
| **Owner-only** | no |
| **Surfaces** | web, iOS |
| **Actions** | `highlight.create`, `highlight.note`, `highlight.recolour`, `highlight.delete` |

Runs inside [reading_a_book](reading_a_book.md), not on its own. Highlights are
per-user content: yours are yours, and another agent highlighting the same book
must never affect what you see.

## Steps

1. While reading, select a passage — a sentence or two, not a single word and
   not a whole chapter.
2. Save it as a highlight. Pick a colour if offered one.
3. **Half the time, attach a note.** Write something a person would write — a
   reaction, a question, a cross-reference — and work in a word you will
   recognise again when you scan the list later. A memorable word, not a
   generated token: no ids, no timestamps. Journal the exact text.
4. Carry on reading for a page or two.
5. Open the list of saved passages and confirm yours is there, with its colour
   and note intact. On the web that list is the reader's top-bar **Highlights
   and notes** panel — clicking your own highlighted passage in the text opens
   nothing unless a dotted line runs under it (see Sharp edges), and notes are
   written in that panel alone. The detail page's Highlights
   tab shows each passage's colour, and its card's ⋯ menu (**Highlight
   actions**) recolours and deletes, so colour is checkable there too; search
   and the colour filter should list yours. If your account is in a club, the
   tab may also list clubmates' highlights in their chapters, under their names
   (see Fail), and each of your cards says who can see it — a new highlight
   reads "Only me" unless you shared it as you made it.
6. Change the colour and confirm it sticks.
7. **Delete a highlight only if you have made more than one in this run**, and
   never the last one standing. Every highlight you leave behind is evidence the
   post-run audit reconciles against; deleting your only one erases the thing
   being checked. When you skip the delete for this reason, journal that you
   skipped it and why — a skipped step recorded is data, a silent one is a gap.

## Journal

`highlight.create` carrying the book uuid, the **verbatim selected text**, the
location in human terms, and the colour. If you added a note, `highlight.note`
with the exact note text in `params.note_text` — not in the entry's top-level
`note`, which is reserved for describing the outcome. The verbatim text is what the audit matches on, so
copy it rather than paraphrasing.

Deletions get `highlight.delete` with the same identifying text — an
intentional delete and a silent data loss look identical to the audit
otherwise. A `highlight.note`, `highlight.recolour` or `highlight.delete` names
the highlight it acts on by its passage in `params.highlight_text` (the opening
words are enough), and a recolour carries `params.colour_before` and
`params.colour_after`; without the passage the audit cannot tell which of two
highlights changed.

## Pass

- The highlight appears immediately over the passage you selected — that
  passage, not a neighbouring one.
- It survives leaving the reader and coming back.
- The note is attached to the right highlight, with the text you typed.
- It appears in the book's saved-passages list on the detail page. That list's
  **Open in book** link opens the reader at the passage without saving a
  position there; your saved place moves only once you turn a page. So if you
  follow it, turn no page before you leave, or the position you settled on
  will no longer match the `reader.close` you are about to journal.
- Colour changes and deletions persist.

## Fail

- The highlight lands on different text than you selected, or spans the wrong
  range.
- It disappears after a reload.
- A note attaches to the wrong highlight, or comes back empty or truncated.
- You see a highlight you did not create, shown as yours. **Report this at high
  severity** — highlights are per-user and cross-user leakage is the most
  serious thing this flow can find. A card on the detail page's Highlights tab
  that names another reader, with their avatar (and "via assistant" when their
  assistant wrote it), is expected: it is a clubmate's highlight, or one shared with
  everyone, that you have read past. Its card offers only Quote card and Copy,
  and it counts toward nothing of yours. One that names another reader but sits
  ahead of your place in the book is a leak — highlights still ahead show only
  as the "N club highlights ahead" line.
- The saved-passages list disagrees with the reader about what exists.

## Sharp edges

- Selecting across a paragraph or page boundary is legitimately awkward. Try it
  deliberately once in a while, but journal it as `uncertain` rather than
  `fail` unless the result is plainly wrong.
- Another agent's private highlights on the same book are invisible to you by
  design. One they shared with your club or with everyone shows in the EPUB
  reader as a **dotted line** under its words, on the page it is on and not
  before; clicking or tapping the line lists who highlighted it and their notes.
  **Others' highlights** in the display settings hides them (None) or keeps only
  your clubs'. None at all is correct when nobody has shared one there.
- Selecting over a dotted line works as anywhere else: hold (iOS), or drag or
  double-click (web). Only a quick tap or a single click opens the list.
- A note is shown as rendered Markdown in the drawer and on the detail page, so
  typed `*`, `#` or `||` disappear and a spoiler is blurred; **Edit note** shows
  the raw text you typed. Check the typed text there, not in the rendered note.
