import type { Meta, StoryObj } from "@storybook/react-vite";
import { delay, HttpResponse, http } from "msw";
import { expect, userEvent as user, waitFor, within } from "storybook/test";
import { DOT_LIMIT } from "../../components/BookMap/bookMap";
import { MATCH_HIGHLIGHT } from "../../components/BookMap/marks";
import { storyClient } from "../../testing/AppHarness";
import { anOwnNote, aSharedNote, PEOPLE } from "../../testing/clubHandlers";
import { failing } from "../../testing/handlers";
import type { Club } from "./Club";
import { COARSE_POINTER } from "./ClubNoteCard";
import { clubMeta, story, writes } from "./clubStoryMeta";
import {
  authors,
  mapOf,
  notesIn,
  openNotes,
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

const column = (panel: Canvas, name: string | RegExp) =>
  panel.getByRole("button", { name });

const row = (panel: Canvas, title: string) =>
  panel
    .getAllByTestId("club-note-part")
    .find(
      (r: HTMLElement) =>
        r.querySelector(".bm-row-title")?.textContent === title,
    );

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
    await expect(map).toHaveAttribute("data-mode", "dots");
    await expect(within(map).getAllByTestId("book-map-column")).toHaveLength(5);
    await expect(column(panel, "Chapter 1, 2 notes")).toBeVisible();
    await expect(column(panel, "Chapter 4, 0 notes")).toBeVisible();
    // Ada is at 62%, in Chapter 3.
    const marker = within(map).getByTestId("book-map-marker");
    await expect(marker).toHaveTextContent("You · 62%");
    await expect(
      marker.closest("[data-testid=book-map-column]"),
    ).toContainElement(column(panel, "Chapter 3, 0 notes"));
    // Under thirty notes every chapter starts open, in book order.
    await expect(
      panel
        .getAllByTestId("club-note-part")
        .map((r) => r.querySelector("button")?.getAttribute("aria-expanded")),
    ).toEqual(["true", "true"]);
    await expect(panel.getByTestId("club-notes-rest")).toHaveTextContent(
      "3 more chapters, no notes yet",
    );
    await expect(panel.getByTestId("club-notes-summary")).toHaveTextContent(
      "2 chapters with notes",
    );
  },
};

export const ANewChapterOfNotesComesInOpen: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await waitFor(() => expect(authors(panel)).toHaveLength(3));
    await userEvent.click(
      row(panel, "Chapter 1")?.querySelector("button") as HTMLElement,
    );
    // A clubmate's note unlocks in Chapter 4, which had none.
    const { notes, locked } = THREE_NOTES();
    seedNotes([...notes, ...notesIn(1, 6, 900)], locked - 1);
    await storyClient().invalidateQueries({
      queryKey: ["clubs", "club", 1, "notes"],
    });
    await waitFor(() => expect(row(panel, "Chapter 4")).toBeDefined());
    await expect(
      row(panel, "Chapter 4")?.querySelector("button"),
    ).toHaveAttribute("aria-expanded", "true");
    await expect(panel.queryByTestId("club-notes-fold")).toBeNull();
    // What the reader had closed stays closed.
    await expect(
      row(panel, "Chapter 1")?.querySelector("button"),
    ).toHaveAttribute("aria-expanded", "false");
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
    await expect(panel.queryByTestId("club-notes-fold")).toBeNull();
    // A clubmate's note unlocks in Chapter 5, making thirty.
    seedNotes([...TWENTY_NINE(), ...notesIn(1, 8, 1500)]);
    await storyClient().invalidateQueries({
      queryKey: ["clubs", "club", 1, "notes"],
    });
    await waitFor(() =>
      expect(column(panel, "Chapter 5, 1 note")).toBeVisible(),
    );
    await expect(panel.queryByTestId("club-notes-fold")).toBeNull();
    await expect(authors(panel)).toHaveLength(30);
    await expect(
      row(panel, "Chapter 5")?.querySelector("button"),
    ).toHaveAttribute("aria-expanded", "true");
  },
};

export const ManyNotesDrawBarsAndLeadWithYourChapter: Story = {
  beforeEach: FORTY,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const map = await mapOf(panel);
    // Chapter 3 holds 22, past the dot limit.
    await expect(22).toBeGreaterThan(DOT_LIMIT);
    await expect(map).toHaveAttribute("data-mode", "bars");
    const parts = panel.getAllByTestId("club-note-part");
    await expect(parts).toHaveLength(1);
    await expect(parts[0]).toHaveTextContent("Reading now");
    await expect(parts[0]).toHaveTextContent("Chapter 3");
    const fold = panel.getByTestId("club-notes-fold");
    await expect(fold).toHaveTextContent("2 other chapters · 18 notes");
    await userEvent.click(fold);
    await expect(
      panel
        .getAllByTestId("club-note-part")
        .map((r) => r.querySelector(".bm-row-title")?.textContent),
    ).toEqual(["Chapter 3", "Chapter 1", "Chapter 5"]);
    // The others come in closed.
    await expect(
      row(panel, "Chapter 1")?.querySelector("button"),
    ).toHaveAttribute("aria-expanded", "false");
  },
};

export const ManyNotesLeadWithYourChapterOnAPhone: Story = {
  ...phone,
  beforeEach: FORTY,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const map = await mapOf(panel);
    // On a phone the map only shows.
    await expect(map).toHaveAttribute("aria-hidden", "true");
    await expect(within(map).queryAllByRole("button")).toHaveLength(0);
    const parts = panel.getAllByTestId("club-note-part");
    await expect(parts).toHaveLength(1);
    await expect(parts[0]).toHaveTextContent("Chapter 3");
    await expect(panel.getByTestId("club-notes-fold")).toBeVisible();
  },
};

export const AColumnOpensItsChapter: Story = {
  beforeEach: FORTY,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await expect(row(panel, "Chapter 1")).toBeUndefined();
    await userEvent.click(column(panel, "Chapter 1, 10 notes"));
    await waitFor(() =>
      expect(row(panel, "Chapter 1")?.querySelector("button")).toHaveAttribute(
        "aria-expanded",
        "true",
      ),
    );
    await expect(
      row(panel, "Chapter 1")?.querySelectorAll("[data-testid=club-note]"),
    ).toHaveLength(10);
  },
};

export const JumpToChapterOnAPhone: Story = {
  ...phone,
  beforeEach: FORTY,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await userEvent.selectOptions(
      panel.getByRole("combobox", { name: "Jump to chapter" }),
      "Ch. 5 · Chapter 5 (8)",
    );
    await waitFor(() =>
      expect(row(panel, "Chapter 5")?.querySelector("button")).toHaveAttribute(
        "aria-expanded",
        "true",
      ),
    );
  },
};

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
      name: "Notes from 5 club members",
    });
    await expect(faces).toHaveTextContent("+2");
    await expect(faces.querySelectorAll(".bm-av")).toHaveLength(3);
  },
};

export const SearchingCountsMarksAndDims: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await userEvent.type(
      panel.getByRole("searchbox", { name: "Search passages and notes" }),
      "house",
    );
    await expect(panel.getByTestId("club-notes-summary")).toHaveTextContent(
      "2 matches in 2 chapters",
    );
    await expect(panel.getByTestId("club-notes-count")).toHaveTextContent(
      "2 matches for “house” in 3",
    );
    await expect(column(panel, "Chapter 1, 1 match")).toBeEnabled();
    await expect(column(panel, "Chapter 3, 0 matches")).toBeDisabled();
    await expect(authors(panel)).toEqual(["Maya", "Theo"]);
    // Matches are marked in place, the text untouched.
    await waitFor(() =>
      expect(CSS.highlights.get(MATCH_HIGHLIGHT)?.size).toBe(2),
    );
    await expect(panel.queryByTestId("club-notes-rest")).toBeNull();

    // Notes only: the passages no longer count.
    await userEvent.click(
      within(panel.getByRole("group", { name: "Search in" })).getByRole(
        "button",
        { name: "Notes" },
      ),
    );
    const none = panel.getByText("No notes match.");
    await expect(none).toBeVisible();
    await userEvent.click(
      within(none.parentElement as HTMLElement).getByRole("button", {
        name: "Clear search",
      }),
    );
    await expect(authors(panel)).toEqual(["Maya", "Ines", "Theo"]);
    await waitFor(() =>
      expect(CSS.highlights.get(MATCH_HIGHLIGHT)).toBeUndefined(),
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
    await userEvent.type(
      panel.getByRole("searchbox", { name: "Search passages and notes" }),
      "fire",
    );
    await expect(panel.getByText("No notes match.")).toBeVisible();
  },
};

export const SearchingOnAPhone: Story = {
  ...phone,
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await expect(
      panel.queryByRole("searchbox", { name: "Search passages and notes" }),
    ).toBeNull();
    await userEvent.click(
      panel.getByRole("button", { name: "Search passages and notes" }),
    );
    await userEvent.type(
      await panel.findByRole("searchbox", {
        name: "Search passages and notes",
      }),
      "albatross",
    );
    await expect(panel.getByTestId("club-notes-summary")).toHaveTextContent(
      "1 match in 1 chapter",
    );
    await expect(authors(panel)).toEqual(["Ines"]);
  },
};

export const AColourNarrowsTheMap: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await userEvent.click(panel.getByRole("button", { name: "Filter blue" }));
    await expect(column(panel, "Chapter 1, 1 note")).toBeVisible();
    await expect(column(panel, "Chapter 2, 0 notes")).toBeVisible();
    await expect(authors(panel)).toEqual(["Ines"]);
    await userEvent.click(
      within(panel.getByRole("group", { name: "Colour" })).getByRole("button", {
        name: "All",
      }),
    );
    await expect(column(panel, "Chapter 2, 1 note")).toBeVisible();
  },
};

export const AllSortedByNewestThenAColumnReturnsToBookOrder: Story = {
  beforeEach() {
    withNotes();
    story.world.highlights = [anOwnNote()];
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    await waitFor(() => expect(authors(panel)).toHaveLength(4));
    const view = within(panel.getByRole("group", { name: "View" }));
    await userEvent.click(view.getByRole("button", { name: "All" }));
    await userEvent.click(
      panel.getByRole("button", { name: "Sort: Book order" }),
    );
    await userEvent.click(
      canvas.getByRole("menuitemradio", { name: "Newest first" }),
    );
    // Every note on the tab, yours and the club's, newest first, each naming its chapter.
    await expect(authors(panel)).toEqual(["You", "Theo", "Ines", "Maya"]);
    await expect(panel.getAllByTestId("club-note")[1]).toHaveTextContent(
      "Ch. 2 ·",
    );
    await userEvent.click(column(panel, "Chapter 1, 2 notes"));
    await expect(
      panel.getByRole("button", { name: "Sort: Book order" }),
    ).toBeVisible();
    await expect(authors(panel)).toEqual(["Maya", "Ines", "Theo", "You"]);
  },
};

export const AnEmptyColumnKeepsTheSort: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await mapOf(panel);
    const view = within(panel.getByRole("group", { name: "View" }));
    await userEvent.click(view.getByRole("button", { name: "All" }));
    await userEvent.click(
      panel.getByRole("button", { name: "Sort: Book order" }),
    );
    await userEvent.click(
      canvas.getByRole("menuitemradio", { name: "Newest first" }),
    );
    await expect(authors(panel)).toEqual(["Theo", "Ines", "Maya"]);
    await userEvent.click(column(panel, "Chapter 4, 0 notes"));
    await expect(
      panel.getByRole("button", { name: "Sort: Newest first" }),
    ).toBeVisible();
    await expect(authors(panel)).toEqual(["Theo", "Ines", "Maya"]);
  },
};

export const AClubmatesNoteHasOnlyQuoteAndCopy: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const [maya] = panel.getAllByTestId("club-note");
    if (!maya) throw new Error("no card");
    const card = within(maya);
    await expect(
      card.getByRole("button", { name: "Quote card" }),
    ).toBeEnabled();
    await expect(card.getByRole("button", { name: "Copy" })).toBeEnabled();
    await expect(card.queryByRole("link", { name: "Open in book" })).toBeNull();
    await expect(
      card.queryByRole("button", { name: "More for your note" }),
    ).toBeNull();
    await userEvent.click(card.getByRole("button", { name: "Quote card" }));
    await expect(
      await canvas.findByRole("dialog", { name: "Make a quote card" }),
    ).toBeVisible();
  },
};

export const QuoteCardAndCopyNeedAPassage: Story = {
  beforeEach: () => seedNotes([aSharedNote({ text: null })]),
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const card = within(await panel.findByTestId("club-note"));
    await expect(
      card.getByRole("button", { name: "Quote card" }),
    ).toBeDisabled();
    await expect(card.getByRole("button", { name: "Copy" })).toBeDisabled();
  },
};

export const RecolourYourOwnNote: Story = {
  beforeEach() {
    story.world.highlights = [anOwnNote()];
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await userEvent.click(
      await panel.findByRole("button", { name: "More for your note" }),
    );
    await userEvent.click(canvas.getByRole("menuitem", { name: "Recolour" }));
    await userEvent.click(
      within(canvas.getByRole("group", { name: "Recolour" })).getByRole(
        "button",
        { name: "Recolour violet" },
      ),
    );
    await waitFor(() =>
      expect(writes).toContainEqual({
        method: "PATCH",
        path: "/api/highlights/801/color",
        body: { color: "violet" },
      }),
    );
    await waitFor(() =>
      expect(
        panel.getByTestId("club-note").style.getPropertyValue("--stripe"),
      ).toBe("var(--hl-violet)"),
    );
  },
};

const deleteYourNote = async (canvas: Canvas, panel: Canvas) => {
  await user.click(
    await panel.findByRole("button", { name: "More for your note" }),
  );
  await user.click(canvas.getByRole("menuitem", { name: "Delete" }));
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
    await expect(panel.getByTestId("club-note")).toBeInTheDocument();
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

/** Answers `(pointer: coarse)` as a touch screen does, until the story ends. */
const touchScreen = () => {
  const real = window.matchMedia;
  window.matchMedia = (query: string) =>
    real.call(window, query === COARSE_POINTER ? "(min-width: 0px)" : query);
  return () => {
    window.matchMedia = real;
  };
};

export const ATouchScreenOpensTheActionsInASheet: Story = {
  ...phone,
  beforeEach() {
    withNotes();
    story.world.highlights = [anOwnNote()];
    return touchScreen();
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await waitFor(() => expect(authors(panel)).toHaveLength(4));
    // No hover tools on a touch screen: only the ⋯.
    await expect(
      panel.queryByRole("button", { name: "Quote card" }),
    ).toBeNull();
    await userEvent.click(
      panel.getByRole("button", { name: "More for your note" }),
    );
    const sheet = within(
      await canvas.findByRole("dialog", { name: "Your note" }),
    );
    await expect(
      sheet.getByRole("button", { name: "Quote card" }),
    ).toBeEnabled();
    // The sheet fades in.
    await waitFor(() =>
      expect(sheet.getByRole("link", { name: "Open in book" })).toBeVisible(),
    );
    await expect(sheet.getByRole("group", { name: "Recolour" })).toBeVisible();
    await expect(
      sheet.getByRole("group", { name: "Who can see it" }),
    ).toBeVisible();
    await expect(sheet.getByRole("button", { name: "Delete" })).toBeVisible();
    await userEvent.click(sheet.getByRole("button", { name: "Close" }));

    // A clubmate's sheet has Quote card and Copy only.
    await userEvent.click(
      panel.getAllByRole("button", {
        name: "More for this note",
      })[0] as HTMLElement,
    );
    const theirs = within(
      await canvas.findByRole("dialog", { name: "Maya’s note" }),
    );
    await waitFor(() =>
      expect(theirs.getByRole("button", { name: "Copy" })).toBeVisible(),
    );
    await expect(theirs.queryByRole("group", { name: "Recolour" })).toBeNull();
    await expect(theirs.queryByRole("button", { name: "Delete" })).toBeNull();
    await expect(
      theirs.queryByRole("link", { name: "Open in book" }),
    ).toBeNull();
  },
};

/** Opens your note's sheet on a touch screen and returns it. */
const yourSheet = async (canvas: Canvas, panel: Canvas) => {
  await user.click(
    await panel.findByRole("button", { name: "More for your note" }),
  );
  return within(await canvas.findByRole("dialog", { name: "Your note" }));
};

export const TheSheetFollowsARecolour: Story = {
  ...phone,
  beforeEach() {
    story.world.highlights = [anOwnNote()];
    return touchScreen();
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const sheet = await yourSheet(canvas, panel);
    await userEvent.click(
      sheet.getByRole("button", { name: "Recolour violet" }),
    );
    await waitFor(() =>
      expect(
        sheet.getByRole("button", { name: "Recolour violet" }),
      ).toHaveAttribute("aria-pressed", "true"),
    );
    await expect(
      sheet.getByRole("button", { name: "Recolour rose" }),
    ).toHaveAttribute("aria-pressed", "false");
  },
};

export const TheSheetClosesWhenYourNoteLeavesTheClub: Story = {
  ...phone,
  beforeEach() {
    withNotes();
    story.world.highlights = [anOwnNote()];
    return touchScreen();
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const sheet = await yourSheet(canvas, panel);
    await userEvent.click(sheet.getByRole("radio", { name: "Only me" }));
    await waitFor(() => expect(authors(panel)).toHaveLength(3));
    await waitFor(() =>
      expect(canvas.queryByRole("dialog", { name: "Your note" })).toBeNull(),
    );
  },
};

const lockedOnce = async (panel: Canvas) => {
  await expect(panel.getAllByText(/ahead of you/)).toHaveLength(1);
  const map = await mapOf(panel);
  await expect(map).not.toHaveTextContent(/ahead/);
  await expect(map).not.toHaveTextContent("4");
};

export const NotesAheadShowOnceAndNeverOnTheMap: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await lockedOnce(panel);
    await expect(panel.getByTestId("club-notes-ahead")).toHaveTextContent(
      `${THREE_NOTES().locked} notes ahead of you`,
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
      await panel.findByText("Laying out the chapters"),
    ).toBeInTheDocument();
    await expect(panel.queryByTestId("book-map")).toBeNull();
    await expect(panel.queryByTestId("club-note")).toBeNull();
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
      await panel.findByText(/The chapters couldn’t load/),
    ).toBeVisible();
    await expect(panel.queryByTestId("book-map")).toBeNull();
    await expect(panel.queryByRole("group", { name: "View" })).toBeNull();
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
    await expect(within(map).getAllByTestId("book-map-column")).toHaveLength(4);
    await expect(column(panel, "Section 1, 2 notes")).toBeVisible();
    await expect(column(panel, "Section 3, 1 note")).toBeVisible();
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
    await expect(panel.queryByRole("group", { name: "View" })).toBeNull();
  },
};

export const OneDocumentOffersEveryColourBack: Story = {
  beforeEach: OneDocumentHasNoMap.beforeEach,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await waitFor(() => expect(authors(panel)).toHaveLength(3));
    await userEvent.click(panel.getByRole("button", { name: "Filter violet" }));
    await expect(panel.getByText("No notes match.")).toBeVisible();
    await userEvent.click(
      panel.getByRole("button", { name: "Show every colour" }),
    );
    await expect(authors(panel)).toHaveLength(3);
  },
};
