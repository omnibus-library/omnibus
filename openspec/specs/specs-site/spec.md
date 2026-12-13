# specs-site Specification

## Purpose

Publishes the repository's OpenSpec documents as readable pages on the GitHub Pages site, mirroring `main` and previewing each open PR's spec changes, so a spec can be read and reviewed from a link.

## Requirements

### Requirement: The specs home page lists everything on main and every open spec PR
The site SHALL serve `/specs/` as a page listing, in this order: the active changes in `openspec/changes/`, the capabilities in `openspec/specs/`, the archived changes in `openspec/changes/archive/` (collapsed, newest first), and the open pull requests labelled `openspec`. Each entry SHALL link to its page.

#### Scenario: Main holds changes, capabilities and an archive
- **WHEN** a reader opens `/specs/` while `main` holds one active change, two capabilities and one archived change
- **THEN** the page shows each of them in its group, the archive group collapsed, and each entry links to its page

#### Scenario: An open PR touches specs
- **WHEN** PR #3163 is open, carries the `openspec` label and adds `openspec/changes/favorite-shelves/`
- **THEN** the open-PRs group shows `#3163` with `favorite-shelves`, linking to `/specs/pr-3163/`

#### Scenario: A group is empty
- **WHEN** `main` has no archived changes
- **THEN** the archive group says it is empty rather than disappearing

### Requirement: Each capability has its own page
The site SHALL serve each capability in `openspec/specs/<capability>/spec.md` at `/specs/<capability>/`, showing its purpose and every requirement with its scenarios.

#### Scenario: Opening a capability
- **WHEN** a reader opens `/specs/shelf-favorites/`
- **THEN** the page shows the purpose and every requirement and scenario of `openspec/specs/shelf-favorites/spec.md`

### Requirement: Each change has its own page with a tab per file
The site SHALL serve each active change at `/specs/changes/<change>/` and each archived change at `/specs/changes/archive/<dated-change>/`. A change page SHALL offer one tab for each of `proposal.md`, `design.md` and `tasks.md` that exists, and one tab per spec delta, named for its capability.

#### Scenario: A change with every file
- **WHEN** a reader opens `/specs/changes/favorite-shelves/` for a change holding a proposal, a design, tasks and one delta for `shelf-favorites`
- **THEN** the page offers the tabs `proposal.md`, `design.md`, `tasks.md` and `specs/shelf-favorites`, with the proposal open

#### Scenario: A change without tasks
- **WHEN** a change folder has no `tasks.md`
- **THEN** its page has no tasks tab

#### Scenario: An archived change
- **WHEN** a reader opens `/specs/changes/archive/2026-12-02-favorite-shelves/`
- **THEN** the page marks the change archived on 2026-12-02 and links each capability it touched

### Requirement: Names come from folder names
Every URL segment and every page title SHALL come from the document's folder name. A title SHALL be the folder name, less an archived change's `YYYY-MM-DD-` prefix, with hyphens turned into spaces and its first letter capitalised. No title SHALL come from a PR title or from metadata inside a file.

#### Scenario: Title for a change
- **WHEN** a reader opens `/specs/changes/favorite-shelves/`
- **THEN** the page title is "Favorite shelves"

#### Scenario: Title for an archived change
- **WHEN** a reader opens `/specs/changes/archive/2026-12-02-favorite-shelves/`
- **THEN** the page title is "Favorite shelves"

#### Scenario: Title in a PR preview
- **WHEN** a reader opens `/specs/pr-3163/changes/favorite-shelves/` for a PR titled "chore: propose favorite shelves (OpenSpec)"
- **THEN** the page title is "Favorite shelves"

### Requirement: Requirements and spec tabs can be linked directly
Each requirement SHALL carry an anchor made from its name in lowercase, with every run of characters other than letters and digits turned into one hyphen. Each spec tab SHALL be addressable as `#spec-<capability>`. Opening a URL with either anchor SHALL show that tab and scroll to that requirement.

#### Scenario: Linking a requirement
- **WHEN** a reader opens `/specs/shelf-favorites/#favorites-are-private-to-the-reader`
- **THEN** the page scrolls to the requirement "Favorites are private to the reader"

#### Scenario: Linking a spec tab
- **WHEN** a reader opens `/specs/changes/favorite-shelves/#spec-shelf-favorites`
- **THEN** the `specs/shelf-favorites` tab is open

### Requirement: Spec deltas show what kind of change each requirement is
A spec tab SHALL label each requirement under ADDED, MODIFIED, REMOVED or RENAMED with its kind. A MODIFIED requirement SHALL show its new text only. A REMOVED requirement SHALL show its Reason and Migration. A RENAMED requirement SHALL show its old and new names.

#### Scenario: A delta with every kind
- **WHEN** a delta holds one ADDED, one MODIFIED, one REMOVED and one RENAMED requirement
- **THEN** each is labelled with its kind, the MODIFIED one shows only its new text, the REMOVED one shows its Reason and Migration, and the RENAMED one shows both names

### Requirement: Markdown in specs renders, and raw HTML does not run
The site SHALL render the markdown in OpenSpec files, including tables, lists, bold, links and code. Raw HTML in a file SHALL be shown as text, never inserted as markup.

#### Scenario: A requirement holding a table
- **WHEN** a requirement's text contains a markdown table
- **THEN** the page shows it as a table

#### Scenario: A file holding a script tag
- **WHEN** a PR's `proposal.md` contains `<script>alert(1)</script>`
- **THEN** the page shows that text literally and no script runs

### Requirement: The published specs always reflect main
Every push to `main` that changes `openspec/` SHALL republish the site, so `/specs` shows `main`'s `openspec/` as of that push.

#### Scenario: A spec change merges
- **WHEN** a PR adding `openspec/changes/add-specs-site/` merges to `main`
- **THEN** after the publish run finishes, `/specs/` lists `add-specs-site` and `/specs/changes/add-specs-site/` serves it

### Requirement: Capability names that would collide with routes are rejected
Publishing SHALL fail, naming the folder, when a capability is named `changes` or starts with `pr-`, so no capability page can collide with the change or PR routes.

#### Scenario: A colliding capability
- **WHEN** `openspec/specs/pr-reviews/` exists on a branch being published
- **THEN** the publish fails with a message naming `pr-reviews`

### Requirement: A PR's spec changes can be previewed
The site SHALL serve `/specs/pr-<n>/` followed by any path that works on `main`, showing that page with PR #n's version of every `openspec/` file the PR changes and `main`'s version of every other file. Every preview page SHALL carry a banner saying it previews unmerged PR #n and linking to the PR. `/specs/pr-<n>/` itself SHALL list the changes and capabilities the PR touches.

#### Scenario: Previewing a new change
- **WHEN** a reader opens `/specs/pr-3163/changes/favorite-shelves/` while PR #3163 is open and adds that change
- **THEN** the page renders the PR's files for `favorite-shelves` under a banner linking to PR #3163

#### Scenario: Previewing a capability the PR does not touch
- **WHEN** a reader opens `/specs/pr-3163/reading-activity/` and PR #3163 does not change `openspec/specs/reading-activity/`
- **THEN** the page shows `main`'s `reading-activity` under the preview banner

#### Scenario: The PR index
- **WHEN** a reader opens `/specs/pr-3163/`
- **THEN** the page lists `favorite-shelves` and `shelf-favorites` with links to their preview pages

### Requirement: Preview links follow the PR after it closes
Once PR #n has merged, every `/specs/pr-<n>/…` page SHALL redirect to the same path without the `pr-<n>/` segment, or to `/specs/` when that path no longer exists on `main`. Once PR #n has closed without merging, those pages SHALL show that it closed unmerged, link to the PR, and render no spec content.

#### Scenario: The PR merged
- **WHEN** a reader opens `/specs/pr-3163/changes/favorite-shelves/` after PR #3163 merged
- **THEN** the browser lands on `/specs/changes/favorite-shelves/`

#### Scenario: The PR merged and the change was archived since
- **WHEN** a reader opens `/specs/pr-3163/changes/favorite-shelves/` after the change was archived on `main`
- **THEN** the browser lands on `/specs/`

#### Scenario: The PR closed unmerged
- **WHEN** a reader opens `/specs/pr-3163/changes/favorite-shelves/` after PR #3163 closed without merging
- **THEN** the page says PR #3163 was closed without merging, links to it, and shows no spec content

### Requirement: PRs that change specs announce their preview
When a pull request from a branch of this repository changes any file under `openspec/changes/` or `openspec/specs/`, the PR SHALL carry exactly one comment linking `/specs/pr-<n>/` and the preview page of each change and capability it touches, and the `openspec` label. The comment SHALL be updated, not repeated, on every push. A PR from a fork, or one that changes only other `openspec/` files, SHALL get neither.

#### Scenario: A proposal PR is opened
- **WHEN** a same-repo PR adds `openspec/changes/favorite-shelves/` with a delta for `shelf-favorites`
- **THEN** it gets one comment linking `/specs/pr-<n>/`, `/specs/pr-<n>/changes/favorite-shelves/` and `/specs/pr-<n>/shelf-favorites/`, and the `openspec` label

#### Scenario: The PR is pushed again
- **WHEN** the same PR gains a commit adding a second change folder
- **THEN** the existing comment is edited to list both changes and no second comment appears

#### Scenario: Only the config changes
- **WHEN** a PR changes only `openspec/config.yaml`
- **THEN** it gets no comment and no label

#### Scenario: A fork PR
- **WHEN** a PR from a fork adds a change folder
- **THEN** it gets no comment and no label

### Requirement: Failures show a readable state
A specs page SHALL never be left blank. When GitHub's API refuses a request for its rate limit, the page SHALL say so with the time the limit resets and link to the PR on GitHub. When a PR cannot be loaded for any other reason, the page SHALL say it could not load PR #n and link to it. A file that does not follow the OpenSpec layout SHALL be shown as plain rendered markdown. A path matching no document SHALL show a not-found page linking to `/specs/`.

#### Scenario: Rate limit reached
- **WHEN** a reader's network has used up GitHub's anonymous API limit and opens a PR preview
- **THEN** the page says the limit is used up, shows when it resets, and links to the PR on GitHub

#### Scenario: Unknown PR
- **WHEN** a reader opens `/specs/pr-999999/`
- **THEN** the page says it could not load PR #999999 and links to it on GitHub

#### Scenario: Malformed spec file
- **WHEN** a delta file has no `### Requirement:` heading
- **THEN** its tab shows the file as plain rendered markdown

#### Scenario: Unknown document
- **WHEN** a reader opens `/specs/no-such-capability/`
- **THEN** the page says nothing is at that path and links to `/specs/`

### Requirement: Readers without JavaScript get a way to the source
Every specs page SHALL, when JavaScript is off, show a link to the matching file or folder on GitHub.

#### Scenario: JavaScript disabled
- **WHEN** a reader with JavaScript disabled opens `/specs/shelf-favorites/`
- **THEN** the page shows a link to `openspec/specs/shelf-favorites/spec.md` on GitHub
