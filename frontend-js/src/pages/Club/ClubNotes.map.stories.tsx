import type { Meta, StoryObj } from "@storybook/react-vite";
import { delay, HttpResponse, http } from "msw";
import { expect, userEvent as user, waitFor, within } from "storybook/test";
import { storyClient } from "../../testing/AppHarness";
import { anOwnNote, aSharedNote, PEOPLE } from "../../testing/clubHandlers";
import { failing } from "../../testing/handlers";
import { withATouchScreen } from "../../testing/touch";
import { DOT_LIMIT } from "../BookDetail/bookMap";
import type { Club } from "./Club";
import { clubMeta, story, writes } from "./clubStoryMeta";
import {
  authors,
  fold,
  mapOf,
  notesIn,
  openNotes,
  row,
  rowOpen,
  rowTitles,
  seedNotes,
  THREE_NOTES,
  windowOf,
  withNotes,
} from "./notesStoryKit";

const meta = {
  ...clubMeta,
  ...windowOf(1440),
  title: "Pages/Club/Notes/Book Map",
} satisfies Meta<typeof Club>;

export default meta;
type Story = StoryObj<typeof meta>;
type Canvas = ReturnType<typeof within>;

const phone = windowOf(390);

/** Forty notes: ten in Chapter 1, twenty-two in Chapter 3 (where Ada, at 62%, is reading), eight in Chapter 5, and five ahead. */
const FORTY = () =>
  seedNotes(
    [...notesIn(10, 0, 1100), ...notesIn(22, 4, 1200), ...notesIn(8, 8, 1300)],
    5,
  );

/** A map column's button, which shares its name with the chapter's row. */
const column = (panel: Canvas, name: string | RegExp) =>
  within(panel.getByTestId("book-map")).getByRole("button", { name });

/** The map's columns, in book order. */
const columns = (map: HTMLElement) => within(map).getAllByTestId("map-column");

const searchFor = async (panel: Canvas, query: string) =>
  user.type(panel.getByRole("searchbox", { name: "Search highlights" }), query);

/** A busy book, as a member opens it: no play, for looking at. */
export const ABusyBook: Story = {
  beforeEach() {
    FORTY();
    story.world.highlights = [anOwnNote()];
  },
};

export const ABusyBookOnAPhone: Story = { ...ABusyBook, ...phone };

export const FewNotesDrawDotsAndOpenEveryChapter: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const map = await mapOf(panel);
    await expect(map).toHaveAttribute("data-marks", "dots");
    await expect(columns(map)).toHaveLength(5);
    await expect(within(map).getAllByTestId("map-dot")).toHaveLength(3);
    await expect(column(panel, "Chapter 1, 2 highlights")).toBeVisible();
    // Ada is at 62%, in Chapter 3.
    const marker = within(map).getByTestId("map-marker");
    await expect(marker).toHaveTextContent("You · 62%");
    await expect(columns(map)[2]).toContainElement(marker);
    // Under thirty notes every chapter starts open, in book order.
    await expect(rowTitles(panel)).toEqual(["Chapter 1", "Chapter 2"]);
    await expect(rowOpen(panel, "Chapter 1")).toBe("true");
    await expect(rowOpen(panel, "Chapter 2")).toBe("true");
    await expect(
      panel.getByTestId("chapters-without-highlights"),
    ).toHaveTextContent("3 more chapters, no highlights yet");
    // Each row counts its clubmates' notes as the club's.
    await expect(
      row(panel, "Chapter 1")?.querySelector(".cr-club-count"),
    ).toHaveTextContent("2 club highlights");
  },
};

export const ANewChapterOfNotesComesInOpen: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await waitFor(() => expect(authors(panel)).toHaveLength(3));
    await userEvent.click(
      panel.getByRole("button", {
        name: "Chapter 1, 2 highlights",
        expanded: true,
      }),
    );
    // A clubmate's note unlocks in Chapter 4, which had none.
    const { notes, locked } = THREE_NOTES();
    seedNotes([...notes, ...notesIn(1, 6, 900)], locked - 1);
    await storyClient().invalidateQueries({
      queryKey: ["clubs", "club", 1, "notes"],
    });
    await waitFor(() => expect(row(panel, "Chapter 4")).toBeDefined());
    await expect(rowOpen(panel, "Chapter 4")).toBe("true");
    await expect(fold(panel)).toBeNull();
    // What the reader had closed stays closed.
    await expect(rowOpen(panel, "Chapter 1")).toBe("false");
  },
};

/** Twenty-nine notes across Chapters 1 to 4, one short of folding. */
const TWENTY_NINE = () => [
  ...notesIn(8, 0, 1100),
  ...notesIn(7, 2, 1200),
  ...notesIn(7, 4, 1300),
  ...notesIn(7, 6, 1400),
];

export const ANewChapterOpensWhenItTipsPastThirty: Story = {
  beforeEach: () => seedNotes(TWENTY_NINE()),
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await waitFor(() => expect(authors(panel)).toHaveLength(29));
    await expect(fold(panel)).toBeNull();
    // A clubmate's note unlocks in Chapter 5, making thirty.
    seedNotes([...TWENTY_NINE(), ...notesIn(1, 8, 1500)]);
    await storyClient().invalidateQueries({
      queryKey: ["clubs", "club", 1, "notes"],
    });
    await waitFor(() =>
      expect(column(panel, "Chapter 5, 1 highlight")).toBeVisible(),
    );
    await expect(fold(panel)).toBeNull();
    await expect(authors(panel)).toHaveLength(30);
    await expect(rowOpen(panel, "Chapter 5")).toBe("true");
  },
};

export const ManyNotesDrawBarsAndLeadWithYourChapter: Story = {
  beforeEach: FORTY,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const map = await mapOf(panel);
    // Chapter 3 holds 22, past the dot limit.
    await expect(22).toBeGreaterThan(DOT_LIMIT);
    await expect(map).toHaveAttribute("data-marks", "bars");
    await expect(rowTitles(panel)).toEqual(["Chapter 3"]);
    await expect(row(panel, "Chapter 3")).toHaveTextContent("Reading now");
    const folded = fold(panel);
    if (!folded) throw new Error("no fold");
    await expect(folded).toHaveTextContent("2 other chapters · 18 highlights");
    await userEvent.click(folded);
    await expect(rowTitles(panel)).toEqual([
      "Chapter 3",
      "Chapter 1",
      "Chapter 5",
    ]);
    // The others come in closed.
    await expect(rowOpen(panel, "Chapter 1")).toBe("false");
  },
};

export const ManyNotesLeadWithYourChapterOnAPhone: Story = {
  ...phone,
  beforeEach: FORTY,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const map = await mapOf(panel);
    // On a phone the map only shows; Jump to chapter does the jumping.
    await expect(within(map).queryAllByRole("button")).toHaveLength(0);
    await expect(rowTitles(panel)).toEqual(["Chapter 3"]);
    await expect(fold(panel)).toBeVisible();
  },
};

export const AColourKeepsTheFoldWhileYourChapterHasThatColour: Story = {
  beforeEach: FORTY,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await userEvent.click(panel.getByRole("button", { name: "Filter rose" }));
    // Chapter 3 still has rose notes, so it still leads with the rest folded.
    await expect(rowTitles(panel)).toEqual(["Chapter 3"]);
    await expect(fold(panel)).toHaveTextContent("2 other chapters");
  },
};

export const AColumnOpensItsChapter: Story = {
  beforeEach: FORTY,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await expect(row(panel, "Chapter 1")).toBeUndefined();
    await userEvent.click(column(panel, "Chapter 1, 10 highlights"));
    await waitFor(() => expect(rowOpen(panel, "Chapter 1")).toBe("true"));
    await expect(
      row(panel, "Chapter 1")?.querySelectorAll("[data-testid=highlight-card]"),
    ).toHaveLength(10);
  },
};

export const JumpToChapterOnAPhone: Story = {
  ...phone,
  beforeEach: FORTY,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await userEvent.click(
      panel.getByRole("button", { name: "Jump to chapter" }),
    );
    await userEvent.click(canvas.getByTestId("jump-chapter-4"));
    await waitFor(() => expect(rowOpen(panel, "Chapter 5")).toBe("true"));
  },
};

/** A busy club's heading in a window `width` pixels wide: the word, its count and both buttons side by side. */
const headingFits = (width: number): Story => ({
  ...windowOf(width),
  beforeEach: FORTY,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    const share = panel.getByRole("link", { name: "Share highlights" });
    const count = panel.getByTestId("club-notes-count").getBoundingClientRect();
    const word = document.createRange();
    word.selectNodeContents(
      panel.getByRole("heading", { name: /^Highlights/ }).childNodes[0] as Node,
    );
    const title = word.getBoundingClientRect();
    await expect(count.left).toBeGreaterThanOrEqual(title.right);
    await expect(count.bottom).toBeLessThanOrEqual(title.bottom);
    await expect(count.right).toBeLessThan(share.getBoundingClientRect().left);
  },
});

export const TheHeadingKeepsItsCountOnAPhone: Story = headingFits(390);
export const TheHeadingKeepsItsCountOnANarrowPhone: Story = headingFits(344);

export const ClubmatesStackOnTheirColumn: Story = {
  beforeEach: () =>
    seedNotes(
      [PEOPLE.maya, PEOPLE.ines, PEOPLE.sam, PEOPLE.theo, PEOPLE.rae].map(
        (id, i) =>
          aSharedNote({
            id: 900 + i,
            author: {
              user_id: id,
              name: story.world.people[id] ?? "Reader",
              has_avatar: false,
            },
          }),
      ),
    ),
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const map = await mapOf(panel);
    const faces = within(map).getByRole("img", {
      name: "Highlights from 5 club members",
    });
    await expect(faces).toHaveTextContent("+2");
    await expect(faces.querySelectorAll(".bm-av")).toHaveLength(3);
  },
};

export const SearchingCountsMarksAndDims: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const map = await mapOf(panel);
    await searchFor(panel, "house");
    await expect(panel.getByTestId("highlights-summary")).toHaveTextContent(
      "2 matches in 2 chapters",
    );
    await expect(panel.getByTestId("club-notes-count")).toHaveTextContent(
      "2 matches for “house” in 3",
    );
    await expect(column(panel, "Chapter 1, 1 highlight")).toBeEnabled();
    // The row is named for the matches it shows.
    await expect(
      panel.getByRole("button", { name: "Chapter 1, 1 match", expanded: true }),
    ).toHaveTextContent("1 match");
    // A dot map draws each matching chapter's matches as a bar, as a bar map does.
    await expect(map).toHaveAttribute("data-marks", "dots");
    await expect(within(map).getAllByTestId("map-hit")).toHaveLength(2);
    for (const c of columns(map).filter((c) => !c.classList.contains("is-dim")))
      await expect(within(c).queryByTestId("map-dot")).toBeNull();
    await expect(columns(map)[2]).toHaveClass("is-dim");
    await expect(authors(panel)).toEqual(["Maya", "Theo"]);
    // Matches are marked in place, the text untouched.
    await waitFor(() => expect(CSS.highlights.get("hl-search")?.size).toBe(2));
    await expect(panel.queryByTestId("chapters-without-highlights")).toBeNull();

    // Notes only: the passages no longer count.
    await userEvent.click(
      within(panel.getByRole("group", { name: "Search in" })).getByRole(
        "button",
        { name: "Notes" },
      ),
    );
    const none = await panel.findByTestId("highlights-no-match");
    await expect(none).toHaveTextContent("No highlights match");
    // The button says what it clears: only a search is on.
    await userEvent.click(
      within(none).getByRole("button", { name: "Clear search" }),
    );
    await expect(authors(panel)).toEqual(["Maya", "Ines", "Theo"]);
    await waitFor(() =>
      expect(CSS.highlights.get("hl-search")).toBeUndefined(),
    );
  },
};

export const HiddenTextNeverMatches: Story = {
  beforeEach: () =>
    seedNotes([
      aSharedNote({
        note: "||fire|| [link](https://fire.example)",
        note_html:
          '<p><span class="spoiler" role="button" aria-label="Reveal spoiler"><span class="spoiler-text" aria-hidden="true">fire</span></span> <a href="https://fire.example">link</a></p>',
      }),
    ]),
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await searchFor(panel, "fire");
    await expect(
      await panel.findByTestId("highlights-no-match"),
    ).toHaveTextContent("No highlights match");
  },
};

export const SearchingOnAPhone: Story = {
  ...phone,
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await expect(
      panel.queryByRole("searchbox", { name: "Search highlights" }),
    ).toBeNull();
    await userEvent.click(
      panel.getByRole("button", { name: "Search highlights" }),
    );
    await userEvent.type(
      await panel.findByRole("searchbox", { name: "Search highlights" }),
      "albatross",
    );
    await expect(panel.getByTestId("highlights-summary")).toHaveTextContent(
      "1 match in 1 chapter",
    );
    await expect(authors(panel)).toEqual(["Ines"]);
  },
};

export const AColourNarrowsTheMap: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const map = await mapOf(panel);
    await userEvent.click(panel.getByRole("button", { name: "Filter blue" }));
    await expect(column(panel, "Chapter 1, 1 highlight")).toBeVisible();
    await expect(within(map).getAllByTestId("map-dot")).toHaveLength(1);
    await expect(authors(panel)).toEqual(["Ines"]);
    await userEvent.click(
      within(panel.getByRole("group", { name: "Colour" })).getByRole("button", {
        name: "All",
      }),
    );
    await expect(column(panel, "Chapter 2, 1 highlight")).toBeVisible();
  },
};

/** Switches to All and sorts it newest first. */
async function allNewestFirst(canvas: Canvas, panel: Canvas) {
  const view = within(panel.getByRole("group", { name: "Highlights view" }));
  await user.click(view.getByRole("button", { name: "All" }));
  await user.click(panel.getByRole("button", { name: "Book order" }));
  await user.click(
    within(canvas.getByRole("menu", { name: "Sort highlights" })).getByRole(
      "menuitemradio",
      { name: "Newest first" },
    ),
  );
}

export const AllSortedByNewestThenAColumnReturnsToBookOrder: Story = {
  beforeEach() {
    withNotes();
    story.world.highlights = [anOwnNote()];
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await waitFor(() => expect(authors(panel)).toHaveLength(4));
    await allNewestFirst(canvas, panel);
    // Every note on the tab, yours and the club's, newest first, each naming its chapter.
    await expect(authors(panel)).toEqual(["You", "Theo", "Ines", "Maya"]);
    await expect(
      within(
        panel.getAllByTestId("highlight-card")[1] as HTMLElement,
      ).getByTestId("highlight-meta"),
    ).toHaveTextContent(/^Chapter 2 · /);
    await userEvent.click(column(panel, "Chapter 1, 2 highlights"));
    await expect(
      panel.getByRole("button", { name: "Book order" }),
    ).toBeVisible();
    await expect(authors(panel)).toEqual(["Maya", "Ines", "Theo", "You"]);
  },
};

export const AnEmptyColumnKeepsTheSort: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const map = await mapOf(panel);
    await allNewestFirst(canvas, panel);
    await expect(authors(panel)).toEqual(["Theo", "Ines", "Maya"]);
    // Chapter 4 has nothing in it, so its column is only drawn: clicking it changes nothing.
    const empty = columns(map)[3]?.querySelector(".bm-plate");
    if (!(empty instanceof HTMLElement)) throw new Error("no plate");
    await expect(empty.tagName).toBe("SPAN");
    await userEvent.click(empty);
    await expect(
      panel.getByRole("button", { name: "Newest first" }),
    ).toBeVisible();
    await expect(authors(panel)).toEqual(["Theo", "Ines", "Maya"]);
  },
};

export const AClubmatesPassageOpensInTheBook: Story = {
  beforeEach: () => {
    seedNotes([
      aSharedNote({ epub_cfi_range: "epubcfi(/6/2!/4/2,/1:0,/1:9)" }),
    ]);
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const card = within(await panel.findByTestId("highlight-card"));
    await expect(
      card.getByRole("link", { name: "Open in book" }),
    ).toHaveAttribute("href", expect.stringMatching(/^\/read\/.+\?cfi=/));
    await expect(
      card.queryByRole("button", { name: "Highlight actions" }),
    ).toBeNull();
  },
};

export const AClubmatesNoteWithNoPlaceHasOnlyQuoteAndCopy: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const [maya] = await panel.findAllByTestId("highlight-card");
    if (!maya) throw new Error("no card");
    const card = within(maya);
    await expect(
      card.getByRole("button", { name: "Quote card" }),
    ).toBeEnabled();
    await expect(card.getByRole("button", { name: "Copy" })).toBeEnabled();
    await expect(card.queryByRole("link", { name: "Open in book" })).toBeNull();
    await expect(
      card.queryByRole("button", { name: "Highlight actions" }),
    ).toBeNull();
    await userEvent.click(card.getByRole("button", { name: "Quote card" }));
    await userEvent.click(
      await card.findByRole("button", { name: "Save image…" }),
    );
    await expect(
      await canvas.findByRole("dialog", { name: "Make a quote card" }),
    ).toBeVisible();
  },
};

export const QuoteCardAndCopyNeedAPassage: Story = {
  beforeEach: () => seedNotes([aSharedNote({ text: null })]),
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const card = within(await panel.findByTestId("highlight-card"));
    await expect(
      card.getByRole("button", { name: "Quote card" }),
    ).toBeDisabled();
    await expect(card.getByRole("button", { name: "Copy" })).toBeDisabled();
  },
};

/** Opens your own note's menu on a pointer and returns it. */
async function yourMenu(canvas: Canvas, panel: Canvas) {
  await user.click(
    await panel.findByRole("button", { name: "Highlight actions" }),
  );
  return within(canvas.getByRole("menu", { name: "Highlight actions" }));
}

export const RecolourYourOwnNote: Story = {
  beforeEach() {
    story.world.highlights = [anOwnNote()];
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const menu = await yourMenu(canvas, panel);
    await userEvent.click(menu.getByRole("menuitemradio", { name: "Violet" }));
    await waitFor(() =>
      expect(writes).toContainEqual({
        method: "PATCH",
        path: "/api/highlights/801/color",
        body: { color: "violet" },
      }),
    );
    await waitFor(() =>
      expect(panel.getByTestId("highlight-card")).toHaveAttribute(
        "data-color",
        "violet",
      ),
    );
  },
};

const deleteYourNote = async (canvas: Canvas, panel: Canvas) => {
  const menu = await yourMenu(canvas, panel);
  await user.click(menu.getByRole("menuitem", { name: "Delete" }));
  const dialog = within(
    await canvas.findByRole("dialog", { name: "Delete this passage?" }),
  );
  await user.click(dialog.getByRole("button", { name: "Delete" }));
  return dialog;
};

export const DeleteWaitsForTheServer: Story = {
  beforeEach() {
    story.world.highlights = [anOwnNote()];
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await deleteYourNote(canvas, panel);
    await waitFor(() =>
      expect(writes).toContainEqual({
        method: "DELETE",
        path: "/api/highlights/801",
      }),
    );
    await expect(
      await panel.findByText(/Highlights shared with the club/),
    ).toBeVisible();
  },
};

export const DeleteFailureKeepsTheNote: Story = {
  beforeEach({ msw }) {
    story.world.highlights = [anOwnNote()];
    msw.use(failing("delete", "/api/highlights/:id", 500));
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await deleteYourNote(canvas, panel);
    await expect(
      await canvas.findByTestId("highlight-delete-error"),
    ).toHaveTextContent("Couldn’t delete the passage");
    await expect(panel.getByTestId("highlight-card")).toBeInTheDocument();
  },
};

export const DeleteInFlightIgnoresEscape: Story = {
  beforeEach({ msw }) {
    story.world.highlights = [anOwnNote()];
    msw.use(
      http.delete("/api/highlights/:id", async () => {
        await delay("infinite");
        return new HttpResponse(null);
      }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await deleteYourNote(canvas, panel);
    await userEvent.keyboard("{Escape}");
    await expect(
      canvas.getByRole("dialog", { name: "Delete this passage?" }),
    ).toBeVisible();
  },
};

/** The ⋯ on a card, which on a touch screen opens the sheet. */
const moreOn = (card: HTMLElement) =>
  within(card).getByRole("button", { name: "Highlight actions" });

const cardOf = (panel: Canvas, id: number) =>
  panel
    .getAllByTestId("highlight-card")
    .find(
      (c: HTMLElement) => c.dataset.highlightId === String(id),
    ) as HTMLElement;

export const ATouchScreenOpensTheActionsInASheet: Story = {
  ...phone,
  beforeEach() {
    withNotes();
    story.world.highlights = [anOwnNote()];
    return withATouchScreen();
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await waitFor(() => expect(authors(panel)).toHaveLength(4));
    // No hover tools on a touch screen: only the ⋯.
    await expect(
      panel.queryByRole("button", { name: "Quote card" }),
    ).toBeNull();
    await userEvent.click(moreOn(cardOf(panel, 801)));
    const sheet = within(
      await canvas.findByRole("dialog", { name: "Highlight actions" }),
    );
    await expect(
      sheet.getByRole("button", { name: "Quote card" }),
    ).toBeEnabled();
    // The sheet fades in.
    await waitFor(() =>
      expect(sheet.getByRole("group", { name: "Recolour" })).toBeVisible(),
    );
    await expect(
      sheet.getByRole("group", { name: "Who can see it" }),
    ).toBeVisible();
    await expect(sheet.getByRole("button", { name: "Delete" })).toBeVisible();
    await userEvent.keyboard("{Escape}");
    await waitFor(() =>
      expect(
        canvas.queryByRole("dialog", { name: "Highlight actions" }),
      ).toBeNull(),
    );

    // A clubmate's sheet has Quote card and Copy only.
    await userEvent.click(moreOn(cardOf(panel, 501)));
    const theirs = within(
      await canvas.findByRole("dialog", { name: "Highlight actions" }),
    );
    await waitFor(() =>
      expect(theirs.getByRole("button", { name: "Copy" })).toBeVisible(),
    );
    await expect(theirs.queryByRole("group", { name: "Recolour" })).toBeNull();
    await expect(theirs.queryByRole("button", { name: "Delete" })).toBeNull();
  },
};

/** Opens your note's sheet on a touch screen and returns it. */
const yourSheet = async (canvas: Canvas, panel: Canvas) => {
  await waitFor(() => expect(cardOf(panel, 801)).toBeDefined());
  await user.click(moreOn(cardOf(panel, 801)));
  return within(
    await canvas.findByRole("dialog", { name: "Highlight actions" }),
  );
};

export const TheSheetShowsTheColourAndClosesOnARecolour: Story = {
  ...phone,
  beforeEach() {
    story.world.highlights = [anOwnNote()];
    return withATouchScreen();
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const sheet = await yourSheet(canvas, panel);
    await expect(
      sheet.getByRole("button", { name: "Recolour rose" }),
    ).toHaveAttribute("aria-pressed", "true");
    await userEvent.click(
      sheet.getByRole("button", { name: "Recolour violet" }),
    );
    await waitFor(() =>
      expect(
        canvas.queryByRole("dialog", { name: "Highlight actions" }),
      ).toBeNull(),
    );
    await waitFor(() =>
      expect(cardOf(panel, 801)).toHaveAttribute("data-color", "violet"),
    );
  },
};

export const TheSheetClosesWhenYourNoteLeavesTheClub: Story = {
  ...phone,
  beforeEach() {
    withNotes();
    story.world.highlights = [anOwnNote()];
    return withATouchScreen();
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const sheet = await yourSheet(canvas, panel);
    await userEvent.click(sheet.getByRole("checkbox", { name: "Only me" }));
    await waitFor(() => expect(authors(panel)).toHaveLength(3));
    await waitFor(() =>
      expect(
        canvas.queryByRole("dialog", { name: "Highlight actions" }),
      ).toBeNull(),
    );
  },
};

const lockedOnce = async (panel: Canvas) => {
  const map = await mapOf(panel);
  await expect(panel.getAllByText(/ahead of you/)).toHaveLength(1);
  await expect(map).not.toHaveTextContent(/ahead|highlights/);
  await expect(within(map).queryByTestId("club-notes-ahead")).toBeNull();
};

export const NotesAheadShowOnceAndNeverOnTheMap: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await lockedOnce(panel);
    await expect(panel.getByTestId("club-notes-ahead")).toHaveTextContent(
      `${THREE_NOTES().locked} highlights ahead of you`,
    );
  },
};

export const NotesAheadShowOnceOnAPhone: Story = {
  ...phone,
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) =>
    lockedOnce(await openNotes(canvas, userEvent)),
};

export const WaitsForTheChapters: Story = {
  beforeEach({ msw }) {
    withNotes();
    msw.use(
      http.get("/api/books/:uuid/alignment", async () => {
        await delay("infinite");
        return new HttpResponse(null);
      }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await expect(
      await panel.findByText("Placing the highlights"),
    ).toBeInTheDocument();
    await expect(panel.queryByTestId("book-map")).toBeNull();
    await expect(panel.queryByTestId("highlight-card")).toBeNull();
  },
};

export const ChaptersThatFailListInBookOrder: Story = {
  beforeEach({ msw }) {
    withNotes();
    msw.use(failing("get", "/api/books/:uuid/alignment", 500));
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await expect(
      await panel.findByTestId("highlights-structure-error"),
    ).toHaveTextContent("The chapters couldn’t load.");
    await expect(panel.queryByTestId("book-map")).toBeNull();
    await expect(
      panel.queryByRole("group", { name: "Highlights view" }),
    ).toBeNull();
    await expect(authors(panel)).toEqual(["Maya", "Ines", "Theo"]);
  },
};

export const NoTableOfContentsDrawsSections: Story = {
  beforeEach() {
    withNotes();
    story.world.chapters = [];
    story.world.spineCount = 4;
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const map = await mapOf(panel);
    await expect(columns(map)).toHaveLength(4);
    await expect(column(panel, "Section 1, 2 highlights")).toBeVisible();
    await expect(column(panel, "Section 3, 1 highlight")).toBeVisible();
  },
};

export const OneDocumentHasNoMap: Story = {
  beforeEach() {
    withNotes();
    story.world.chapters = [];
    story.world.spineCount = 1;
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await waitFor(() => expect(authors(panel)).toHaveLength(3));
    await expect(panel.queryByTestId("book-map")).toBeNull();
    await expect(
      panel.queryByRole("group", { name: "Highlights view" }),
    ).toBeNull();
  },
};

export const OneDocumentOffersEveryColourBack: Story = {
  beforeEach: OneDocumentHasNoMap.beforeEach,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await waitFor(() => expect(authors(panel)).toHaveLength(3));
    await userEvent.click(panel.getByRole("button", { name: "Filter violet" }));
    await expect(panel.getByTestId("highlights-no-match")).toHaveTextContent(
      "No highlights match",
    );
    // Only a colour is on, so the button says it brings every colour back.
    await userEvent.click(
      panel.getByRole("button", { name: "Show every colour" }),
    );
    await expect(authors(panel)).toHaveLength(3);
  },
};
