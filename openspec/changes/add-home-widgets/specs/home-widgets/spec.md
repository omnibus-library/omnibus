# Spec Delta

## Purpose

The widgets a reader can put on Home: what each shows at each size, the options it offers, when it is available, and the layout a reader starts with.

## ADDED Requirements

### Requirement: Eleven widgets in five sizes
Home SHALL offer Current Read, Clubs, Requests, Wishlist, Stats, Library, Shelves, Series, Authors, Search and Scanner. Each SHALL come in 1×1, 2×1, 3×1, 2×2 and 3×2 (columns × rows), except Search and Scanner, which SHALL stop at 3×1. A layout SHALL hold each widget at most once.

#### Scenario: Size picker for Scanner
- **WHEN** a reader opens the size picker on Scanner
- **THEN** it offers 1×1, 2×1 and 3×1 only

#### Scenario: No duplicates
- **WHEN** Clubs is already on Home
- **THEN** the tray does not offer a second Clubs

### Requirement: A widget is offered only when its feature is available
A widget whose feature is unavailable SHALL be offered nowhere: not on Home, in the tray or in the Starting Set. That covers Clubs while an admin has turned clubs off, Requests while the server has book requests off, and Scanner on a device without a camera. A saved layout SHALL keep the entry, so the widget returns to its saved place once the feature is back.

#### Scenario: Clubs turned off
- **WHEN** an admin turns clubs off and a reader with Clubs on Home opens the app
- **THEN** Clubs is gone from Home and the tray, and the other widgets close the gap

#### Scenario: Clubs turned back on
- **WHEN** the admin turns clubs back on
- **THEN** Clubs returns at its saved size and place

#### Scenario: Unknown is not off
- **WHEN** the clubs request fails for a reason other than clubs being off
- **THEN** Clubs stays on Home and shows its error state

### Requirement: The Starting Set is the default layout
A reader with no saved layout on the device SHALL get the Starting Set: Current Read 3×2, Clubs 2×1, Requests 1×1, Wishlist 1×1, Stats 2×1, Shelves 3×1. Any of those that is unavailable SHALL be left out. Every other available widget SHALL start in the tray.

#### Scenario: First launch
- **WHEN** a reader opens Home for the first time on a device, with clubs and book requests on
- **THEN** Home shows the Starting Set, and Library, Series, Authors, Search and Scanner wait in the tray

#### Scenario: Requests off
- **WHEN** the same happens on a server with book requests off
- **THEN** the Starting Set has no Requests widget, and the tray doesn't offer it

### Requirement: Current Read shows the books in progress
Current Read SHALL show the reader's books in progress, the same books and order as the Continue Hero, one at a time. At every size, the reader SHALL be able to swipe between them, with page dots. Each book's surfaces SHALL take its CoverIdentity tone, and its resume control SHALL read Read or Play by format. At 3×2 it SHALL be the Continue Hero.

#### Scenario: Two books in progress
- **WHEN** a reader is partway through two books
- **THEN** Current Read shows the latest and two page dots, and a swipe shows the other

#### Scenario: Nothing in progress
- **WHEN** a reader has no book in progress
- **THEN** Current Read shows its empty nudge, which opens Library

### Requirement: Clubs shows a club, its book and its progress
Clubs SHALL show one of the reader's clubs at a time, swiping between them in the order of the clubs list. It SHALL show the club's name and current book. From 2×1 it also SHALL show the member count, and from 2×2 each member's progress bar in the book's tone. The 1×1 SHALL show the club's name and the reader's own progress through its book. It SHALL NOT show a new or unread notes count.

#### Scenario: 1×1
- **WHEN** Clubs is 1×1
- **THEN** it shows the club's name and the reader's progress through the club's book, as a percentage and a bar

#### Scenario: 2×2
- **WHEN** Clubs is 2×2
- **THEN** it lists each member with a progress bar in the book's tone, the reader's own brightest

### Requirement: Requests counts requests by state
Requests SHALL show a pie of request counts from the request summary, with the total in the middle, grouped and coloured as the Requests page groups them: Needs you (Choose) in the accent, On its way (with Chosen) and Looking in ink, Ready in ok, Stuck in bad. Cancelled SHALL be in neither the pie nor the total. From 2×2 it SHALL also list the newest requests. A Request a book button SHALL show only to readers who can start requests.

#### Scenario: Reader who can't request
- **WHEN** a reader without permission to start requests views Requests at 2×2
- **THEN** they see the counts and the list, and no Request a book button

#### Scenario: Chosen folds in
- **WHEN** the reader has one Chosen and one On its way request
- **THEN** the pie's On its way slice counts 2

#### Scenario: Cancelled stays out
- **WHEN** the reader has one cancelled request and nothing else
- **THEN** the widget shows its empty state, not a pie

### Requirement: Requests offers Mine or Everyone
Requests SHALL have a scope option, Mine or Everyone, defaulting to Mine, chosen from the Options row of its size picker. From 2×1 the widget SHALL show the current scope at its top right.

#### Scenario: Switch to Everyone
- **WHEN** a reader picks Everyone in the Requests options
- **THEN** the widget counts every reader's requests and reads "Everyone" at its top right

### Requirement: Wishlist shows the wanted books
Wishlist SHALL show how many books the reader wants. The 1×1 SHALL show a fan of three wanted covers beside the count. Wider sizes SHALL show a row of wanted covers, marking each one now in the library as arrived.

#### Scenario: Book arrived
- **WHEN** a wished-for book is checked in to the library
- **THEN** its cover in the Wishlist widget carries the arrived mark

### Requirement: Stats shows the figure the reader picks
Stats SHALL show one headline figure, picked from the Options row: day streak, books this year, minutes today against the daily goal, hours this month, or sessions this week. Any size SHALL be able to show any figure. Sizes from 2×1 SHALL add the last week's reading as bars.

#### Scenario: Pick a figure
- **WHEN** a reader picks Books this year for Stats
- **THEN** the widget's headline is the number of books finished this year

### Requirement: Library shows the library in the reader's sort
Library SHALL show the library's book and audiobook counts. From 2×1 it SHALL show covers in the widget's sort, which is one of the Library's own sorts (Title, Author, Series, Recently Interacted, Last Updated, Newest Added), picked from the Options row. The default SHALL be Newest Added. The current sort SHALL show at its top right.

#### Scenario: Sorted by Recently Interacted
- **WHEN** a reader picks Recently Interacted for Library
- **THEN** the covers follow that sort, and tapping the header opens Library sorted the same way

### Requirement: Shelves shows favorites first
Shelves SHALL show the reader's favorite shelves first, then the most recently updated shelves, as many as fit: one at 2×1, three at 3×1, two at 2×2 and four at 3×2. Each shelf SHALL show its name, its count and a fan of its covers. The 1×1 SHALL show the shelf count.

#### Scenario: One favorite
- **WHEN** a reader has one favorite shelf and Shelves is 3×1
- **THEN** it shows the favorite first, then the two most recently updated shelves

### Requirement: Series shows series in progress
Series SHALL show the reader's series in progress, next book first: the series name, "Up next · Book N · title", a segment per book showing what is read, and a Resume or Start control for the next book. Larger sizes SHALL show more series.

#### Scenario: Next book not started
- **WHEN** the next book in a series in progress hasn't been opened
- **THEN** its control reads Start

### Requirement: Authors shows authors in the reader's sort
Authors SHALL show authors with their book counts and covers, in one of the Authors page's sorts (Surname, Most books, Recent), or pinned to one author, picked from the Options row. The current sort SHALL show at its top right.

#### Scenario: Most books
- **WHEN** a reader picks Most books
- **THEN** the author with the most books is first and the widget reads "Most books" at its top right

### Requirement: Search and Scanner are shortcuts
Search SHALL be a search field that opens the Search tab focused, with only the icon at 1×1. Scanner SHALL be a shortcut into the scanner, with one line saying what it does and a round scan button, and only the button at 1×1.

#### Scenario: Scanner tapped
- **WHEN** a reader taps the Scanner widget
- **THEN** the scanner opens with the camera ready
