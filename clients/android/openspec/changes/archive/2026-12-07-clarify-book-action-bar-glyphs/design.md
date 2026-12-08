# Design

## Context

Paths are relative to `app/src/main/java/com/omnibus/omnibus/feature/bookdetail/actionbar/` unless they start with `app/`.

- `ActionBarIcons.kt` draws the open book (`OpenBookIcon`) in code and the four-bar mark (`AudioBarsMark`). `ActionBarRoundButtons.kt` holds `RoundButton`, the shared 52 dp circle, with Read, Immersive read and Listen on it; Listen pulses its bars on a tap.
- `app/src/main/res/drawable/ic_category_audiobooks.xml` is the headphones that `AudioFileChooserSheet` and `LibraryFilterMenu` already draw.
- The iOS app showed the same bars and the same sound-wave book, and its tester could not tell them apart from a chart and a plain book (omnibus-library/omnibus#3027).
- The approved comp is Figma "Proposal 6 · Read & Listen Actions", option E2, saved here as the two mockups below.

**While reading:** Listen is headphones, and Read along is the book with a headphones badge.

![The bar while the main button reads](mockups/reading.png)

**While listening:** the main button shows headphones, Read is the open book, and Read along is unchanged.

![The bar while the main button listens](mockups/listening.png)

## Goals / Non-Goals

**Goals:**
- A glyph for each button that says what it does: headphones for sound, the book for text, both for reading with the audiobook playing.
- Nothing else on the bar moves: layout, sizes, colours and order stay.

**Non-Goals:**
- The comp was drawn in the iOS app, and Android keeps its own drawing where they differ: the open book (not the comp's closed book), stroked headphones (not filled), and the Read round button's ink wash (the listening comp gives it the Listen wash and rim).
- A replacement for the Listen pulse.

## Decisions

### Headphones for Listen, from the existing drawable

Listen and the listening main button draw `painterResource(R.drawable.ic_category_audiobooks)` at 21 dp, tinted as the bars were: `palette.ink0` on Listen and the bar's content colour on the main button. No new vector and no new dependency. 21 dp is the open book's size on the same button, so the main button keeps its height.

### Read along: one vector with a transparent cut-out

`ReadAlongIcon` in `ActionBarIcons.kt` is one 28 by 28 `ImageVector` with `autoMirror` on, as `FinishChevronIcon` has. The book is `OpenBookIcon`'s three paths (shared, not copied) scaled to a 22 unit box at the top-start corner. The headphones are the path from the drawable above, scaled to 12 units and centred in a circle of about 17 units at the bottom-trailing corner, with a heavier stroke so they weigh as much as the book.

The circle is cut out of the book with a clip path: the group's clip is the whole viewport plus the circle wound the other way, so the non-zero rule leaves the circle empty. The cut-out is transparent, so the button's wash shows between the book and the badge on every fill. One drawing, mirrored as a whole in right-to-left layouts, keeps the badge bottom-trailing and aligned with the cut-out, where separate layers would each need their own handling.

The glyph is 28 dp, so the book part is about 22 dp and matches the 21 dp Read glyph. The comp's badge proportions stay: a smaller badge was too hard to tell from the plain book on iOS.

### The pulse goes

The four bars were what pulsed, so the pulse goes with them, and nothing replaces it. The button's ripple is the tap acknowledgement. Nothing on the round buttons animates now, so `RoundButtons` loses its `reducedMotion` parameter. The main button's flip still honours reduced motion.

### The label

The spoken label becomes "Read along". The string keeps its key `book_detail_listen_immersive_read`, and the domain names (`RoundAction.ImmersiveRead` and the rest) keep theirs, so the diff stays on the glyphs.

## Risks / Trade-offs

- [The comp is dark only] → The new screenshot test renders the bar in light and dark, and the light render is the light evidence.
- [The small badge can read as noise] → Checked by eye against the reading mockup in both themes before the references are recorded.
- [The listening label moves 3 dp toward the end, because the headphones are 21 dp wide where the bars were 18] → The comp shows exactly this, and the button's height is unaffected.
