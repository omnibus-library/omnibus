# Spec Delta

## Purpose

Sets how a book's reviews and its household journal lay out together in the reviews tab: the order they come in, the wide and phone layouts, and how each says who it reaches, so both stay easy to reach.

## ADDED Requirements

### Requirement: Reviews always come before the journal
In the reviews tab, the reviews SHALL come before the journal on every client and at every width, whatever the reader's read status for the book. Binds: web, iOS, Android.

#### Scenario: Reading, not yet rated
- **WHEN** a reader partway through a book, who has not rated it, opens the tab on a phone
- **THEN** their review card comes first, then the household's reviews, then the journal

#### Scenario: Finished and reviewed
- **WHEN** a reader who has marked the book read and reviewed it opens the tab on a phone
- **THEN** the order is the same: their review, the household's reviews, then the journal

### Requirement: A wide web layout puts the journal beside the reviews
On a web layout wider than 720px the tab SHALL show two columns: the reader's review followed by the household's reviews on the left, the journal on the right. The layout SHALL be the same whether the reader is reading the book or has finished it, and whether or not anyone else has reviewed it. Binds: web.

#### Scenario: Desktop while reading
- **WHEN** a reader partway through a book opens the tab in a 1440-pixel-wide browser
- **THEN** their review and the household's reviews stack on the left and the journal fills the right column

#### Scenario: Desktop with no household reviews
- **WHEN** nobody else has rated or reviewed the book
- **THEN** the reader's review is on the left and the journal on the right

### Requirement: The journal does not wait on the reviews
The journal and its "New entry" action SHALL show while the reviews are loading and when they fail to load, each section showing its own loading or error state. Binds: web, iOS, Android.

#### Scenario: Reviews fail, journal loads
- **WHEN** the reviews request fails and the journal request succeeds
- **THEN** the tab shows the reviews' error, and below it the journal entries and "New entry"

### Requirement: Each section says who it reaches
The journal section SHALL state that its entries go to the household only and are never shared by link. The share-by-link action SHALL appear only on the reader's own review, never on the journal or its entries. Binds: web, iOS, Android.

#### Scenario: Reading the journal heading
- **WHEN** a reader opens the reviews tab
- **THEN** the journal section says its entries reach the household only and are never shared by link

#### Scenario: No share action on the journal
- **WHEN** a reader looks over the journal and its entries
- **THEN** none of them offers a share-by-link action

### Requirement: On a phone, an unrated review is a rating prompt
On a phone (the web at 720px and under, iOS, Android), a reader who has not rated the book or written anything SHALL see one compact card: empty stars that save a rating when tapped, a "Write a review" action that opens the full composer, and the prompt "You're N% in. Rate it now, or we'll ask when you finish." When the reader's progress is unknown or zero, the prompt SHALL drop the first sentence. Binds: web, iOS, Android.

#### Scenario: Rating from the prompt
- **WHEN** an unrated reader taps the fourth star on the compact card
- **THEN** their rating is saved as four stars without the composer opening

#### Scenario: Prompt names the progress
- **WHEN** an unrated reader is 62% through the book
- **THEN** the card reads "You're 62% in. Rate it now, or we'll ask when you finish."

#### Scenario: No progress yet
- **WHEN** an unrated reader has no reading progress
- **THEN** the card reads "Rate it now, or we'll ask when you finish."

### Requirement: On a phone, a written review is a two-line preview
On a phone, once the reader has review text or private notes, their compact card SHALL show their stars and the first two lines of their review text, or a note that only private notes exist, with a "Read your review" action that expands the card in place to the full review with its private notes and its share, edit and delete actions. A reader with stars but no text or notes SHALL see their stars and "Write a review". Binds: web, iOS, Android.

#### Scenario: A written review
- **WHEN** a reader with a written review opens the tab on a phone
- **THEN** the card shows their stars and two lines, and "Read your review" expands it in place with share, edit and delete

#### Scenario: Private notes only
- **WHEN** a reader has saved private notes but no review text
- **THEN** the card says only private notes exist, and "Read your review" shows them

#### Scenario: Rated with nothing written
- **WHEN** a reader has given stars but written nothing
- **THEN** the card shows their stars and offers "Write a review"

### Requirement: "Leave a review" lands on the compact card
On a phone, the book page's "leave a review" actions (from the hero and the finish card) SHALL open the reviews tab and move focus to the compact card's stars, or to its "Read your review" action when the reader has already written one. Binds: web.

#### Scenario: Finish card on a phone
- **WHEN** a reader with a written review uses the finish card's review action on a 390-pixel-wide page
- **THEN** the reviews tab opens with focus on "Read your review"

### Requirement: On a phone, household reviews sit in one sideways row
On a phone the household's reviews SHALL sit in one horizontally scrolling row of equal-height cards, each showing the reader, the date, the stars and at most three lines of text, with "Read more" on any card whose text is cut, expanding that card in place. The row's heading SHALL give the number of household reviews and, when any of them rated the book, their average rating. Binds: web, iOS, Android.

#### Scenario: Two household reviews
- **WHEN** two household readers have reviewed the book and the reader opens the tab on a phone
- **THEN** both appear as cards in one sideways row, the heading gives the count and the average, and the journal begins directly below the row

#### Scenario: A short review that still overflows
- **WHEN** a household review is short in characters but wraps past three lines on a narrow card
- **THEN** its card offers "Read more", which shows the rest

#### Scenario: Keyboard access
- **WHEN** a keyboard user tabs into a row that is wider than the screen and has no links or buttons in it
- **THEN** the row itself takes focus and scrolls with the arrow keys

### Requirement: Household spoilers stay veiled in every layout
A household review marked as containing spoilers SHALL stay veiled, behind the same reveal as today, in every layout of the tab, until the reader has marked the book read or chooses to reveal it. Binds: web, iOS, Android.

#### Scenario: Spoiler review in the phone row
- **WHEN** a reader partway through a book sees a household review marked as a spoiler in the phone row
- **THEN** its card shows the veil and a reveal action instead of the review text

### Requirement: The journal behaves as it does today
In its new place the journal SHALL keep each client's current behaviour, including the new-entry composer and the reading position it stamps on an entry, and SHALL show its own empty state when there are no entries. Binds: web, iOS, Android.

#### Scenario: Writing an entry from the reviews tab
- **WHEN** a reader 62% through a book saves a new entry from the reviews tab
- **THEN** the entry appears at the top of the journal, stamped "at 62%"

#### Scenario: No entries yet
- **WHEN** a book has reviews but no journal entries
- **THEN** the reviews show as usual and the journal shows its own "No entries yet" state below them
