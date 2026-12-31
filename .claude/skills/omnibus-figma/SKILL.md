---
name: omnibus-figma
description: House rules for working in the Omnibus Figma files through the figma-console MCP — auditing or cleaning up a file or page, laying out and labelling a page's designs, folding shipped work into a page, renaming frames, checking a design's status against what shipped, building a comp or proposal section, and archiving or unpublishing a file or library. Use it whenever a task touches any Omnibus Figma file (the DS libraries, the screen files such as Core, Feature Proposals, the marketing site comps), even when the user only says "the Figma", "clean up the screens", "is this comp shipped", or "archive that file".
---

# Omnibus Figma

The Omnibus design lives in Figma, and its conventions live only inside those files. Agents that skip this page re-derive them, and they get them wrong: one audit flagged five "bad habits" and had to retract three, because summary-depth reads hid the very components that disproved them.

## The files

- **Omnibus DS · Foundations**: tokens, styles, icons and the Docs kit (`Docs/Header`, `Docs/Status`, `Docs/Note`, `Docs/Cover`). A published library.
- **Omnibus DS · Components**: every UI component. A published library.
- **Two screen files**, one page per screen and platform, each page holding a `Header` and its width or flow sections (see **Page layout**). Files are named for what they hold, with no `Omnibus` prefix (`Core`); some still carry an old `Omnibus ·`, `Omnibus Web ·` or `Omnibus -` prefix until the user renames them, so match on the rest:
  - **Core**: everything a reader does, in this page order: the top-bar tabs (Library, Shelves, Authors, Series, Stats, Clubs, Search), then the book page and everything it opens (Book Details, Reader, Player, Book Edit with the Add Book modal, Quote Card, Shared Review), then the books you don't have yet (Wishlists, Requests, Check In). It was Library & Tabs; Books & Browse, Reading and Wishlists & Requests folded into it on 2026-12-11, so most moves stay inside one file. A new surface goes here unless it's configuration.
  - **Account & Admin**: sign in, register, settings, admin, and app-wide screens such as `Not Found`. Configuration stays apart from Core, and it's the seam to split along if Core outgrows Figma's per-file memory.
- **Feature Proposals**: every new feature before it ships, one page per feature (see **House conventions**).
- **Github Pages Site** (`eQi5qV6AvHAuhccDT7HXrS`, once Omnibus Marketing): the marketing site in `site/`. The shipped page (`One Book’s Life`) comes first, then a divider, then the directions it beat, marked `Deprecated`.
- **Omnibus UI**: the pre-split original, deleted on 2026-10-27. Everything it held lives in the files above.

Map a file name to its key with `grep -aoE '"path":"/(file|design)/[A-Za-z0-9]{22}"[^}]{0,200}"title":"[^"]*"' ~/.config/Figma/settings.json | sort -u`. Renaming a file is a file-browser action, so hand it to the user (see **What needs the user**).

## Reading vs writing

- **Reads never need the bridge.** `figma_get_file_data` reads any file over REST. `depth: 2` stops at sections; use `depth: 3`, or pass section `nodeIds`, to see frame names. Use `verbosity: "full"` on a node to see its instance and style references.
- **Writes need the Desktop Bridge plugin running in that exact file** (`figma_list_open_files`). Pass `fileKey` to `figma_execute` to target a connected file without moving the user's active file.
- **Keep the target file's tab in front.** A background tab stalls the plugin's network calls: `importComponentByKeyAsync` and font or image loads hang until `figma_execute` times out. Switch tabs (`Ctrl+Tab` until the window title names the file) before any library import.
- Connecting the bridge is keyboard-only; the steps and the stop rule are in the `figma-bridge-restart` memory. If Actions won't open after one retry, stop and read over REST.

## House conventions

- **Names never repeat their container.** A frame is `State / Width` (`No Favorites / 1440`): the page already names the screen, and the platform section names the platform, so no `Library / ` and no `iOS · `. A frame from another screen keeps that screen's name in front (`Reader / Selection Popover · Audience / 1440`). States are Title Case (`Default`, `Empty`, `Nothing In Progress`). The same goes for sub-sections and proposal sections: `Proposal 5 · Landing · Three Directions · iOS` on `Clubs (Mobile)`, not `Club Landing`.
- **Page Header** (`Docs/Header` instance) carries the route as the eyebrow, a `Docs/Status` badge, a description, and a meta line: `<code path> · captured from main on <date>`, or `redesigned in #<PR>, updated <date>`. The meta line is a component property: edit it with `setProperties({[key]: value})`, where `key` is the `Meta#…` property. Don't edit the text node.
- **Status badges:** `Shipped` matches main, `In Review` waits on a decision, `Proposal` is an unbuilt exploration, `Draft` is in progress, and `Deprecated` is kept for reference. A deprecated proposal stays in the file on purpose.
- **New proposals go in Feature Proposals** (`LmlMVf6VyJbTaRbSjdkIyf`), one page per feature named in reader words, copied from its `Template` page (`Example Feature` beside it is the same layout filled in and decided, for reference; never copy it): `Header` (issue and route, status, what changes, OpenSpec change and date), a `Brief` section (problem, who, what good looks like, out of scope, open questions), one grey `Direction <letter> · <idea>` section per direction (a `What Changes` note, then Web 1440 and phone rows of sub-sections), and a `Decision` section. Build directions from DS instances; a part the DS lacks goes in a grey `Local Parts` section on the feature page. The chosen direction turns near-black and gains `· Chosen`. When it ships, the chosen frames are copied into the surface's page in Core or Account & Admin (see **Folding shipped work in**); the feature page stays, set to `Shipped`. Older `Proposal <n> · <name>` sections already on a surface's page stay where they are, below its designs under a `Proposals Header`.
- **Feature Proposals' page list is split by status.** After `Template` and `Example Feature` comes a `---` divider, then the `!!! NEW PROPOSALS BELOW THIS PAGE !!!` marker page with every open proposal under it, then another `---` and the `!!! SHIPPED PROPOSALS BELOW THIS PAGE !!!` marker with the shipped ones, newest first. A new feature page goes under the NEW marker. When it ships, move it to just under the SHIPPED marker in the same step that flips its `Header` to `Shipped` (`figma.root.insertChild(index, page)`).
- **The web client is React (`frontend-js/`).** A Header whose code path names `frontend/` captured the retired Dioxus client, so it can't claim `Shipped` against main until it's recaptured from `frontend-js/`.
- **Every surface is a pair of pages**: `<Surface> (Web)` and `<Surface> (Mobile)`, always both, even when one side has nothing drawn yet (it keeps its `Header`). Web holds the large widths (`Desktop · 1440`, `Tablet · 768`). Mobile holds everything phone-sized: the site's own phone layout as `Web · 390` first, then the apps (`iOS · 402`, `iOS · 390`, `Android · 412`). Each page has its own `Header`, naming the code path and the PRs for what it shows. An older proposal already on a surface's pages stays whole on the page that holds most of its frames.
- **A `---` divider page sits above every pair**, and above an `Archive` page if the file has one, so the page list reads pair, divider, pair.
- **Everything sits in a section.** Only sections, `Header` / `Proposals Header`, and `Cover` / `About` belong at a page's root.

## Page layout

Anyone should be able to name every design on a page, and say how it differs from its neighbour, at whole-page zoom. Core is the model: `Library (Web)` for width sections, `Clubs (Web)` and `Clubs (Mobile)` for flow sections.

- **Shipped sections are near-black; proposals are grey.** A platform section takes the app background (`#0A0806`, copied from an existing `Desktop · 1440`), and its sub-sections a step lighter. `Proposal <n>` sections keep Figma's grey (`#444`), so the two read differently at a glance. A new section never copies its fill from a proposal. The page canvas itself stays Figma's dark `#1E1E1E`; a pasted or old page can arrive light (`#F5F5F5`), so check `page.backgrounds` too.
- **Width sections stack top to bottom** under the `Header`, 200px apart, in the order above. A page that tells flows (the `Clubs` pages) uses one section per flow at the root instead (`Create a Club`, `Invite a Reader`), in the same order on Web and Mobile, and names inside a flow section don't repeat the flow (`Sheet`, not `Create · Sheet`). That works only while the page holds one platform; once Mobile holds two, each platform gets its width section back and the screens go in it as rows.
- **One sub-section per design**, named `State · what's different` (`No Favorites · All Books alone on the row`). Figma draws section names at the same screen size at every zoom, while frame names and note titles shrink with the canvas. Put the state first, because a long name gets cut off from the end.
- **A design's notes sit in its sub-section**, in a row above the frame. A note that covers two widths goes with the design it describes best. No note floats loose in a platform section.
- **Sub-sections form rows**, 120px apart, in reading order: one row per screen on a shared page, and one row per flow where a page tells flows (the `Clubs` pages' invite, finish and leave flows). Otherwise wrap a long row at 4 on desktop and 3 elsewhere. `scripts/subsection-grid.js` takes the rows and resizes the platform section.
- **A phone capture shows one viewport**, 390×844 with clipping on. Crop a full-scroll capture with `resizeWithoutConstraints`: a plain `resize` drags the bottom-pinned tab bar along with it. A comp drawn tall to show a whole page on purpose stays tall.
- **Local components stay in the file.** A section of parts a page's comps are built from (`Shared Review Row`, `iOS Toggle`) moves to the bottom of the page that uses them, named `Local Parts · <screen>`, grey like a proposal, so it never reads as a design. Local parts are temporary: once their design is approved they move into the DS (see **Components on approval**).
- **No near-duplicates.** If you can't say in a few words how a frame differs from its neighbour, it's the same design with other sample data: keep the current one and delete the other, but only once a copy exists somewhere you've checked. Version history is no safety net: Figma saves a version only every so often, so a node deleted minutes after it was pasted may be in no version at all. This covers captures of shipped screens only: comps drawn for a proposal, shipped or not, stay, so ask before deleting one.
- **Check labels in the real window.** `figma_capture_screenshot` exports nodes and draws no section names. Zoom to the page (`figma.viewport.scrollAndZoomIntoView`) and `grim` the Figma window, as the bridge memory describes; that only works while the Figma window shows that file's tab. `figma_capture_screenshot` times out on a big section, or one on a page that isn't showing. `figma_take_screenshot` renders over REST and handles any size at a low `scale` (0.1 to 0.2), but it shows the last saved state, so give Figma a moment after a write.

## Where a design lives

- **A screen-file page is a whole screen**: a route, or a flow big enough to own one. A page that doesn't fit its file's name is in the wrong file.
- **A screen and the screen it opens share one page**: an index and its detail, or a palette and its results. The `Shelves` pages hold both `/shelves` and `/shelves/:id`. Give the page one Header that names both routes. Put a `Screen Header` (a `Docs/Header` named for the screen, such as `All Shelves` or `Shelf`, with its route and capture line) above that screen's rows: inside each width section on Web, or first in the screen's own section on Mobile and flow pages. The Screen Header tells the screens apart, so sub-section names don't repeat them.
- **A component lives once, in DS · Components**, with its states as variants and its notes beside it. A screen page that only shows a component over a dimmed screen duplicates it: delete the page. The old `User Menu` page in Core did this, and was deleted.
- **One route is one pair, however many tabs it has.** `/settings` and `/admin` each switch sections in place (`?section=profile`), so all of Settings is one `Settings (Web)` / `(Mobile)` pair and all of Admin one `Admin` pair, with a `Screen Header` per section and that section's designs in the row under it; never a page per section. Sign In and Register share a pair the same way, and so do the readers: `/read`, `/comic` and `/pdf` are one surface in three formats, so they're one `Reader` pair with a `Screen Header` per format, never a page per format. `/listen/:uuid` is the `Player` pair.
- **An in-context shot goes on the page of the flow it starts**, and only for what the component can't show, such as a width it lacks. The search palette sits on the `Search` page, beside the results it leads to.
- **An app-wide screen that belongs to no surface** goes in Account & Admin, beside `Sign In` and `Register`.
- **Moving between files is Figma's own copy and paste**, driven by `scripts/figma-clipboard.sh` (Hyprland only), so layers, instances and library links survive. The plugin API can't copy across files, and a key sent to a tab whose canvas has no focus does nothing, so the script clicks the canvas first. Both files need the bridge. In order:
  1. Source, through the bridge: make the page current, move `figma.viewport.center` to empty canvas far from any node, and clear the selection.
  2. `figma-clipboard.sh tab "<source file>"`, then `figma-clipboard.sh click`. A click on empty canvas focuses it and clears the selection, so it comes before selecting.
  3. Source: set `page.selection` to the nodes, then `figma-clipboard.sh key c`.
  4. Target: make the page current, move the viewport to empty canvas, clear the selection. Then `tab "<target file>"`, `click`, `key v`.
  5. Target: `page.selection` is now exactly what landed. Move it into place, and check the names, the count and that instances still link to the library.
  6. A move deletes the source nodes only after step 5 passes.
  The click borrows the cursor for a second and puts it and the focused window back. Off Hyprland, or if a step fails twice, stage the selections and hand the user the paste list (open this page, `Ctrl+C`, open that tab and page, `Ctrl+V`), then read what landed before tidying it: the user may paste more than you staged.

## Folding shipped work in

A shipped design simply becomes part of the page's main design. Never park it in a side section like `Favorite Shelves · Web · Shipped in #3175` or under a `Shipped Header`: those read as prototypes still waiting on a decision. Fold it in as soon as it ships, on every page it touched. A design drawn in Feature Proposals reaches the screen file by copy and paste (see **Where a design lives**): copy the chosen direction's frames from its feature page, then slot in what lands:

1. Move each frame into its platform section's grid, in a sub-section of its own. Copy the feature page's whole sub-sections, so their notes come along, then `appendChild` each into the platform section and lay out the rows. A width the page doesn't have yet (`iOS · 402`, `Android · 412`) gets its own platform section with a `Screen Header`, in the order **House conventions** gives. A frame that supersedes an older comp takes that comp's place and name (`Favorites Only Row` became `Grid`), and the stale comp is deleted. Check each existing frame in the screen's row: a capture of the same state that predates the change (Settings › Profile `Default` without the new Delete account card) is superseded too.
2. Move its notes with it. Drop any `Shipped:` title prefix, and end the body with `Shipped in #<PR> on <date>.`. A side section's own `Docs/Header` folds into its `What changes` note (the header's description first, then the note), and loose caption text (a `Label` plus `Note` text pair, or a storyboard's `B1 / Empty` heading over its description) becomes a `Docs/Note` cloned from one already in the file, its first line the title. A storyboard keeps its step numbers in the frame names (`B1 / Empty / 1440`), in step order. Size each note to its frame, 360 to 720 wide. A note copied from a proposal still talks like one (`this placement is the comp's call`): rewrite it to describe what shipped.
3. Make the copies match what shipped. Review often changes copy or a state after sign-off (a list gains an item, a field gains a label), so diff each copied frame's text against the merged code and correct it. Edit only the copies: the proposal page keeps the frames as they were signed off.
4. Delete the side section and its `Shipped Header`.
5. Add the PRs to the page `Header` meta, and widen its description if the page gained a feature.
6. Look for frames on the page that still show the old behaviour, and list any you leave stale.

Folding in never deletes a proposal, and the directions that weren't picked never move into a screen file. They stay where they were drawn: on their Feature Proposals page, whose `Header` flips to `Shipped` and whose `Decision` names the PR and where the design lives now; or, for an older proposal drawn on the surface's own page, below the shipped design as `Proposal <n>` sections under their own `Proposals Header`. The owner may come back to one. Only a capture that a shipped frame supersedes gets deleted, and only once you've confirmed it shows the same state. Captures of a retired client (the Dioxus `frontend/` pages) whose states don't match the new design one for one go to the file's `Archive` page instead, in a section named `<Screen> · <Client> Capture · <date>`. Archive sections are grey, like proposals.

On a shared page, a screen's old `Proposals Header` can stay as that screen's `Screen Header`: put it at the top of the screen's rows inside the platform section, flip its badge to `Shipped`, and swap `not built` in its meta for the PR. A frame that belongs to another file (a reader popover drawn for a club flow) keeps its own screen in its sub-section name (`Reader · Selection Popover · who can see it`) until it moves.

## Components on approval

Screens are built from DS instances, never detached copies or redrawn look-alikes. While a proposal is undecided it may draw a new part locally, in a `Local Parts` section on its feature page. The DS catches up at the end of the change that builds the design, as one of its last tasks, next to folding the design in: `openspec/config.yaml` makes every change with new or changed screens end with that task.

1. List what the chosen frames are built from (`scripts/library-usage.js` with an empty key set, run on those sections). Local components, detached instances, and frames that redraw a DS part are the candidates.
2. Settle each candidate one way. **Reuse**: a DS component or variant already covers it, so swap to it. **Extend**: it's a new state of a DS component, so add a variant or property in DS · Components. **Add**: it's genuinely new, so make it a DS · Components component with its states as variants and its notes beside it. A new colour, type size or spacing becomes a DS · Foundations token or style first, never a raw value on the component.
3. Name it after the code's shared component (`frontend-js/src/components/`, or the iOS and Android equivalents). If the code built it as a one-off, say so rather than adding a DS component the code doesn't have.
4. Publish only the components you changed. The plugin API can't publish, but Actions can, by keyboard: select them through the bridge, close the plugin (its panel holds keyboard focus), `Ctrl+/`, type `publish selected`, then `Ctrl+Return`. Check the dialog first and never tick anyone else's unpublished changes; if it won't open, hand the publish to the user. `publish selected` takes one page's selection, and the dialog's checkboxes can't be ticked by keyboard, so components on different pages each get their own pass (relaunch the bridge between them).
5. In every screen file and in Feature Proposals, move instances to the published version (`importComponentByKeyAsync`, then `swapComponent` on each instance; re-set any override that remapped by position), then delete the `Local Parts` the design no longer needs. Find the instances by their main component's `key` (`getMainComponentAsync`), never by layer name: screens rename them (Core's Confirm Modals are `Share Review Dialog`). Bring each file's tab to the front and keep a time budget, as a big file has thousands of instances.

## Audit checklist

An absence claim ("no capture record", "screens aren't componentized") needs a positive search, because summary reads drop exactly the fields that would disprove it. Before reporting a gap:

1. Read every page's `Header`: the code path, the capture date and the status badge.
2. Count instances and where their main components come from (`scripts/library-usage.js` with an empty key set lists them all). Layer names like `atrium`, `app-shell` or `span` are wrapper frames captured from the DOM; the design-system instances sit inside them.
3. Run `scripts/page-root-sweep.js` in every connected file.
4. Check frame names against the pattern in **every** screen file, not just one.
5. Only then name a gap, and say which of these steps found it.

## Status reconciliation

Before reporting or changing a design's status, check what has merged for that surface: `git log --oneline origin/main --grep=<surface>`, along with its code path. If a proposal shipped, fold it in (see **Folding shipped work in**). Flip the badge only when the page captures `frontend-js/`. Otherwise say it shipped in React, and leave the flip to the user.

## Renaming

Before dropping a name segment, read what it told the reader. A sample-data note such as `· Le Guin shown` can go. A real state (`menu open`, `all finished`) becomes the `State` segment. A storyboard's step numbers (`B1`, `B2`) stay when labels beside the frames cite them. Renaming has no downstream links to break, but it does change what reviewers search for, so list the renames in your reply.

## After a build or a failed `figma_execute`

A build that fails partway leaves its nodes at the page root, stacked at `0,0` on top of the `Header`. A timeout is not a failure: the code keeps running in Figma and may finish later, so read the file's state before retrying, or the retry builds everything twice. Write builds to check for their own output first (`if (page.children.some(…)) return`). After any multi-node build, and after every failed one:

1. Run `scripts/page-root-sweep.js`. It returns IDs only and deletes nothing.
2. Look at what it found: confirm each node is debris (the finished frame holds its own copy).
3. Delete exactly the IDs you checked: `for (const id of IDS) (await figma.getNodeByIdAsync(id))?.remove()`. Don't re-select by a filter, or the check and the delete can cover different nodes. Before removing a section you emptied, check `children.length === 0` in the same call: `remove()` takes every child with it, and a frame you meant to move later goes too. A paste is usually a cut on the user's side, so that frame may exist nowhere else.
4. Screenshot the page (`figma_capture_screenshot`, or one section on a very tall page) to confirm the Header is clear.

## What needs the user

The plugin API and REST can't rename a file, move it to a project, unpublish a library, or change sharing (publishing changed components can be driven by keyboard, see **Components on approval**). These are file-browser actions, so hand them to the user straight away, with the exact clicks, rather than connecting the bridge to try.

## Archiving a file or library

1. List what it publishes: `figma_get_library_components` with its `libraryFileKey`.
2. In every connected consumer file, run `scripts/library-usage.js` with those keys (`figma_execute_across_files` runs it in all of them at once). Name any consumer you couldn't reach.
3. Hand the user the steps, in this order:
   - Unpublish the library (Assets → Libraries → Unpublish). Figma warns if a file still links to it, which also covers any consumer you couldn't check and any styles from it.
   - Rename the file `[Archived] <name>`.
   - Optionally move it to an Archive project.
4. If the user says "page" rather than "file", ask which one they mean before acting.
