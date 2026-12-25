import type { Meta, StoryContext, StoryObj } from "@storybook/react-vite";
import { delay, HttpResponse, http } from "msw";
import {
  expect,
  type UserEventObject,
  userEvent as user,
  waitFor,
  within,
} from "storybook/test";
import { toBookDetail } from "../../api";
import type { Highlight, SharedNote } from "../../api/generated/schemas";
import { ToastProvider } from "../../components/Toast/Toast";
import {
  aSharedNote,
  aWireClubReading,
  PEOPLE,
} from "../../testing/clubHandlers";
import { expectReadingColumnClear } from "../../testing/dom";
import {
  bookDetailHandlers,
  failing,
  sharedNotesHandler,
} from "../../testing/handlers";
import {
  highlightBookHandlers,
  PIRANESI_15,
} from "../../testing/highlightBooks";
import {
  annotationHandlers,
  type RecordedWrite,
} from "../../testing/readerHandlers";
import { withATouchScreen } from "../../testing/touch";
import { atWidth } from "../../testing/viewport";
import { PHONE_QUERY } from "../../useMediaQuery";
import { Highlights } from "./Highlights";
import "./BookDetail.css";
import "./BookPage.css";

// The Highlights tab with clubs: clubmates' notes in their chapters, the count still ahead, who can see
// each of your highlights, and select mode. Piranesi's parts: One holds highlights 1 to 6, Two 7 to 10,
// Three (where the reader is) 11 to 15.

const BOOK = PIRANESI_15.book;
const UUID = BOOK.unique_identifier ?? "";

const writes: RecordedWrite[] = [];

/** Your highlights in Piranesi, highlight 1 shared with Ash & Ink. */
const yours = (): Highlight[] =>
  PIRANESI_15.highlights.map((h) =>
    h.id === 1
      ? { ...h, audience: "club", clubs: [{ id: 4, name: "Ash & Ink" }] }
      : h,
  );

/** A clubmate's note in Piranesi's part three, unlocked. */
const JORDANS = "epubcfi(/6/14!/4/8,/1:0,/1:54)";
const theirs = (overrides: Partial<SharedNote> = {}): SharedNote =>
  aSharedNote({
    id: 700,
    book_uuid: UUID,
    author: { user_id: PEOPLE.theo, name: "Jordan", has_avatar: false },
    clubs: [{ id: 4, name: "Ash & Ink" }],
    color: "blue",
    text: "The lantern in the Ninth Vestibule is never lit twice.",
    note: "Lanterns again.",
    note_html: "<p>Lanterns again.</p>",
    spine_index: 6,
    chapter_title: "Part Three",
    book_position_bp: 5500,
    ...overrides,
  });

/** Night Owls, a second club reading Piranesi now. */
const NIGHT_OWLS = () => aWireClubReading(BOOK, { id: 5, name: "Night Owls" });

/** A reader in Ash & Ink, which reads Piranesi now, with `notes` unlocked and `locked` more ahead; `owls` adds Night Owls. */
const inAClub =
  (notes: SharedNote[] = [], locked = 0, highlights = yours(), owls = false) =>
  ({ msw }: StoryContext) => {
    msw.use(
      http.get("/api/clubs", () =>
        HttpResponse.json([
          aWireClubReading(BOOK),
          ...(owls ? [NIGHT_OWLS()] : []),
        ]),
      ),
      sharedNotesHandler(notes, locked),
      ...annotationHandlers({ highlights, bookmarks: [] }, writes),
    );
  };

const meta = {
  title: "Pages/BookDetail/Highlights/Clubs",
  component: Highlights,
  decorators: [
    (Story) => (
      <ToastProvider>
        <div className="bp-root">
          <div className="bp-page">
            <Story />
          </div>
        </div>
      </ToastProvider>
    ),
  ],
  args: { book: toBookDetail(BOOK) },
  beforeEach({ msw }) {
    writes.length = 0;
    msw.use(...highlightBookHandlers(PIRANESI_15), ...bookDetailHandlers(BOOK));
  },
} satisfies Meta<typeof Highlights>;

export default meta;
type Story = StoryObj<typeof meta>;
type Canvas = ReturnType<typeof within>;

const phone = atWidth(390);

const cards = (canvas: Canvas) => canvas.queryAllByTestId("highlight-card");
const card = (canvas: Canvas, id: number) =>
  within(
    cards(canvas).find(
      (c: HTMLElement) => c.dataset.highlightId === String(id),
    ) as HTMLElement,
  );
const rowNamed = (canvas: Canvas, title: string) =>
  canvas
    .getAllByTestId("chapter-row")
    .find(
      (r: HTMLElement) => r.querySelector(".cr-title")?.textContent === title,
    );

const NOTES_AHEAD = 13;

const playNotesAhead = async ({ canvas }: { canvas: Canvas }) => {
  const map = await canvas.findByTestId("book-map");
  const ahead = await canvas.findAllByTestId("club-notes-ahead");
  await expect(ahead).toHaveLength(1);
  await expect(ahead[0]).toHaveTextContent(
    `${NOTES_AHEAD} club highlights ahead`,
  );
  // Once, after the last chapter: never on the map.
  await expect(map).not.toHaveTextContent(String(NOTES_AHEAD));
  await expect(map).not.toHaveTextContent(/ahead/);
  const list = canvas.getByTestId("highlights-list");
  await expect(
    list.compareDocumentPosition(ahead[0] as HTMLElement) &
      Node.DOCUMENT_POSITION_FOLLOWING,
  ).toBeTruthy();
};

export const NotesAheadShowOnceAfterTheLastChapter: Story = {
  beforeEach: inAClub([], NOTES_AHEAD),
  play: playNotesAhead,
};

export const NotesAheadShowOnceOnAPhone: Story = {
  ...phone,
  beforeEach: inAClub([], NOTES_AHEAD),
  play: playNotesAhead,
};

export const SharedNotesWaitOnTheirOwn: Story = {
  beforeEach({ msw }) {
    msw.use(
      http.get("/api/books/:uuid/shared-notes", async () => {
        await delay("infinite");
        return new HttpResponse(null);
      }),
    );
  },
  play: async ({ canvas }) => {
    // Your own highlights never wait on the club's.
    await canvas.findByTestId("book-map");
    await expect(cards(canvas)).toHaveLength(15);
    await expect(
      canvas.getByText("Looking for club highlights"),
    ).toBeInTheDocument();
    await expect(canvas.queryByTestId("club-notes-ahead")).toBeNull();
  },
};

export const SharedNotesThatFailSaySo: Story = {
  beforeEach({ msw }) {
    msw.use(failing("get", "/api/books/:uuid/shared-notes", 500));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByTestId("shared-notes-error"),
    ).toHaveTextContent("Club highlights couldn’t load.");
    await expect(cards(canvas)).toHaveLength(15);
  },
};

export const ReadingAloneShowsNothingOfClubs: Story = {
  play: async ({ canvas, userEvent }) => {
    await canvas.findByTestId("book-map");
    await expect(cards(canvas)).toHaveLength(15);
    await expect(canvas.queryByTestId("highlight-audience")).toBeNull();
    await expect(canvas.queryByTestId("map-faces")).toBeNull();
    await expect(canvas.queryByTestId("club-notes-ahead")).toBeNull();
    await expect(canvas.queryByTestId("highlights-select")).toBeNull();
    await userEvent.click(
      card(canvas, 1).getByRole("button", { name: "Highlight actions" }),
    );
    await expect(
      within(
        canvas.getByRole("menu", { name: "Highlight actions" }),
      ).queryByRole("menuitem", { name: /Who can see it/ }),
    ).toBeNull();
  },
};

export const AClubMemberSeesWhoCanSeeEach: Story = {
  beforeEach: inAClub(),
  play: async ({ canvas }) => {
    await waitFor(() =>
      expect(
        card(canvas, 1).getByTestId("highlight-audience"),
      ).toHaveTextContent("Ash & Ink"),
    );
    await expect(
      card(canvas, 2).getByTestId("highlight-audience"),
    ).toHaveTextContent("Only me");
  },
};

export const ATagChangesOnceTheAudienceIsSaved: Story = {
  beforeEach: inAClub(),
  play: async ({ canvas, userEvent }) => {
    await waitFor(() =>
      expect(
        card(canvas, 2).getByTestId("highlight-audience"),
      ).toHaveTextContent("Only me"),
    );
    await userEvent.click(
      card(canvas, 2).getByRole("button", { name: "Highlight actions" }),
    );
    await userEvent.click(
      within(canvas.getByRole("menu", { name: "Highlight actions" })).getByRole(
        "menuitem",
        { name: /Who can see it/ },
      ),
    );
    await userEvent.click(
      within(
        await canvas.findByRole("menu", { name: "Who can see it" }),
      ).getByRole("menuitemcheckbox", { name: "Ash & Ink" }),
    );
    await waitFor(() =>
      expect(writes).toContainEqual({
        method: "PUT",
        path: "/api/highlights/2/audience",
        body: { audience: "club", club_ids: [4] },
      }),
    );
    await waitFor(() =>
      expect(
        card(canvas, 2).getByTestId("highlight-audience"),
      ).toHaveTextContent("Ash & Ink"),
    );
  },
};

export const TwoClubsTickTogetherOnACard: Story = {
  beforeEach: inAClub([], 0, yours(), true),
  play: async ({ canvas, userEvent }) => {
    await waitFor(() =>
      expect(
        card(canvas, 2).getByTestId("highlight-audience"),
      ).toHaveTextContent("Only me"),
    );
    await userEvent.click(
      card(canvas, 2).getByRole("button", { name: "Highlight actions" }),
    );
    await userEvent.click(
      within(canvas.getByRole("menu", { name: "Highlight actions" })).getByRole(
        "menuitem",
        { name: /Who can see it/ },
      ),
    );
    const menu = within(
      await canvas.findByRole("menu", { name: "Who can see it" }),
    );
    await userEvent.click(
      menu.getByRole("menuitemcheckbox", { name: "Ash & Ink" }),
    );
    await userEvent.click(
      menu.getByRole("menuitemcheckbox", { name: "Night Owls" }),
    );
    // Still open, with both ticked and Only me cleared.
    await expect(
      menu.getByRole("menuitemcheckbox", { name: "Only me" }),
    ).toHaveAttribute("aria-checked", "false");
    await expect(
      menu.getByRole("menuitemcheckbox", { name: "Ash & Ink" }),
    ).toHaveAttribute("aria-checked", "true");
    await waitFor(() =>
      expect(writes).toContainEqual({
        method: "PUT",
        path: "/api/highlights/2/audience",
        body: { audience: "club", club_ids: [4, 5] },
      }),
    );
    await waitFor(() =>
      expect(
        card(canvas, 2).getByTestId("highlight-audience"),
      ).toHaveTextContent("Ash & Ink, Night Owls"),
    );
    // Everyone clears both clubs and closes the menu.
    await userEvent.click(
      menu.getByRole("menuitemcheckbox", { name: "Everyone" }),
    );
    await waitFor(() =>
      expect(canvas.queryByRole("menu", { name: "Who can see it" })).toBeNull(),
    );
    await waitFor(() =>
      expect(writes).toContainEqual({
        method: "PUT",
        path: "/api/highlights/2/audience",
        body: { audience: "everyone" },
      }),
    );
  },
};

/** Holds each `PUT /api/highlights/:id/audience` until the test answers it, noting the bodies in arrival order. */
function heldAudienceWrites() {
  const arrived: unknown[] = [];
  const answers: ((status: number) => void)[] = [];
  let out = 0;
  let mostOut = 0;
  const handler = http.put(
    "/api/highlights/:id/audience",
    async ({ request }) => {
      arrived.push(await request.json());
      out += 1;
      mostOut = Math.max(mostOut, out);
      const status = await new Promise<number>((answer) =>
        answers.push(answer),
      );
      out -= 1;
      return status === 204
        ? new HttpResponse(null, { status })
        : new HttpResponse("the server is down", { status });
    },
  );
  return {
    handler,
    arrived,
    mostOut: () => mostOut,
    /** Answers the `i`th write once it has arrived. */
    answer: async (i: number, status = 204) => {
      await waitFor(() => expect(answers[i]).toBeDefined());
      answers[i]?.(status);
    },
  };
}

/** Opens card `id`'s Who can see it menu and returns it. */
async function audienceMenu(canvas: Canvas, id: number) {
  await user.click(
    card(canvas, id).getByRole("button", { name: "Highlight actions" }),
  );
  await user.click(
    within(canvas.getByRole("menu", { name: "Highlight actions" })).getByRole(
      "menuitem",
      { name: /Who can see it/ },
    ),
  );
  return within(await canvas.findByRole("menu", { name: "Who can see it" }));
}

let held = heldAudienceWrites();

export const QuickTicksSaveInOrder: Story = {
  beforeEach(context) {
    inAClub(
      [],
      0,
      yours().map((h) =>
        h.id === 1
          ? {
              ...h,
              clubs: [
                { id: 4, name: "Ash & Ink" },
                { id: 5, name: "Night Owls" },
              ],
            }
          : h,
      ),
      true,
    )(context);
    held = heldAudienceWrites();
    context.msw.use(held.handler);
  },
  play: async ({ canvas }) => {
    await waitFor(() =>
      expect(
        card(canvas, 1).getByTestId("highlight-audience"),
      ).toHaveTextContent("Ash & Ink, Night Owls"),
    );
    const menu = await audienceMenu(canvas, 1);
    await user.click(
      menu.getByRole("menuitemcheckbox", { name: "Night Owls" }),
    );
    await user.click(menu.getByRole("menuitemcheckbox", { name: "Ash & Ink" }));
    // The second tick waits for the first to land rather than racing it.
    await waitFor(() => expect(held.arrived).toHaveLength(1));
    await expect(held.arrived).toEqual([{ audience: "club", club_ids: [4] }]);
    await held.answer(0);
    await waitFor(() => expect(held.arrived).toHaveLength(2));
    await expect(held.arrived[1]).toEqual({ audience: "private" });
    await held.answer(1);
    await waitFor(() =>
      expect(
        card(canvas, 1).getByTestId("highlight-audience"),
      ).toHaveTextContent("Only me"),
    );
    await expect(held.mostOut()).toBe(1);
  },
};

export const ARefusedTickShowsWhatIsStored: Story = {
  beforeEach(context) {
    inAClub([], 0, yours(), true)(context);
    held = heldAudienceWrites();
    context.msw.use(held.handler);
  },
  play: async ({ canvas }) => {
    await waitFor(() =>
      expect(
        card(canvas, 2).getByTestId("highlight-audience"),
      ).toHaveTextContent("Only me"),
    );
    const menu = await audienceMenu(canvas, 2);
    await user.click(menu.getByRole("menuitemcheckbox", { name: "Ash & Ink" }));
    await user.click(
      menu.getByRole("menuitemcheckbox", { name: "Night Owls" }),
    );
    await held.answer(0, 500);
    await expect(
      await canvas.findByText(/Couldn’t change who can see it/),
    ).toBeInTheDocument();
    // The ticks go back to what the server holds, and the tick that built on the refused one is dropped.
    await waitFor(() =>
      expect(
        menu.getByRole("menuitemcheckbox", { name: "Only me" }),
      ).toHaveAttribute("aria-checked", "true"),
    );
    await expect(
      menu.getByRole("menuitemcheckbox", { name: "Night Owls" }),
    ).toHaveAttribute("aria-checked", "false");
    await expect(
      card(canvas, 2).getByTestId("highlight-audience"),
    ).toHaveTextContent("Only me");
    await expect(held.arrived).toHaveLength(1);
  },
};

export const APhoneSheetTicksSeveralClubs: Story = {
  ...phone,
  beforeEach(context) {
    inAClub([], 0, yours(), true)(context);
    return withATouchScreen();
  },
  play: async ({ canvas, userEvent }) => {
    await waitFor(() => expect(cards(canvas)).toHaveLength(15));
    await userEvent.click(
      card(canvas, 2).getByRole("button", { name: "Highlight actions" }),
    );
    const sheet = within(await canvas.findByTestId("highlight-actions-sheet"));
    await userEvent.click(sheet.getByRole("checkbox", { name: /Ash & Ink/ }));
    await userEvent.click(sheet.getByRole("checkbox", { name: /Night Owls/ }));
    await expect(
      sheet.getByRole("checkbox", { name: /Only me/ }),
    ).not.toBeChecked();
    await waitFor(() =>
      expect(writes).toContainEqual({
        method: "PUT",
        path: "/api/highlights/2/audience",
        body: { audience: "club", club_ids: [4, 5] },
      }),
    );
    // Unticking both falls back to Only me, which closes the sheet.
    await userEvent.click(sheet.getByRole("checkbox", { name: /Ash & Ink/ }));
    await expect(
      sheet.getByRole("checkbox", { name: /Night Owls/ }),
    ).toBeChecked();
    await userEvent.click(sheet.getByRole("checkbox", { name: /Only me/ }));
    await waitFor(() =>
      expect(canvas.queryByTestId("highlight-actions-sheet")).toBeNull(),
    );
    await waitFor(() =>
      expect(writes.at(-1)).toEqual({
        method: "PUT",
        path: "/api/highlights/2/audience",
        body: { audience: "private" },
      }),
    );
  },
};

export const AClubmatesNoteNamesEachOfYourClubsItIsSharedWith: Story = {
  beforeEach: inAClub(
    [
      theirs({
        clubs: [
          { id: 4, name: "Ash & Ink" },
          { id: 5, name: "Night Owls" },
        ],
      }),
    ],
    0,
    yours(),
    true,
  ),
  play: async ({ canvas }) => {
    await canvas.findByTestId("book-map");
    const jordan = await waitFor(() => card(canvas, 700));
    await waitFor(() =>
      expect(jordan.getByTestId("highlight-audience")).toHaveTextContent(
        "Ash & Ink, Night Owls",
      ),
    );
  },
};

export const AClubmatesNoteSitsInItsChapter: Story = {
  beforeEach: inAClub([theirs({ by_assistant: true })]),
  play: async ({ canvas }) => {
    const map = await canvas.findByTestId("book-map");
    const jordan = await waitFor(() => card(canvas, 700));
    await expect(jordan.getByTestId("highlight-author")).toHaveTextContent(
      "Jordan",
    );
    await expect(jordan.getByTestId("highlight-author")).toHaveTextContent(
      "via assistant",
    );
    // In part three, whose count is still the reader's own five.
    const three = rowNamed(canvas, "Part Three") as HTMLElement;
    await expect(three).toContainElement(
      canvas
        .getAllByTestId("highlight-card")
        .find(
          (c: HTMLElement) => c.dataset.highlightId === "700",
        ) as HTMLElement,
    );
    await expect(
      within(three).getByRole("button", { name: "Part Three, 5 highlights" }),
    ).toBeVisible();
    // Shared with you through the book, so the row doesn't call it a club's.
    await expect(three.querySelector(".cr-club-count")).toHaveTextContent(
      "1 shared highlight",
    );
    await expect(canvas.getByTestId("highlights-count")).toHaveTextContent(
      "15",
    );
    // Its author marks part three on the map.
    const faces = within(map).getByRole("img", {
      name: "Highlights from 1 club member",
    });
    await expect(within(map).getAllByTestId("map-column")[2]).toContainElement(
      faces,
    );
    // Theirs to read, not to change: no recolour, delete or audience, only who sees it.
    await expect(
      jordan.queryByRole("button", { name: "Highlight actions" }),
    ).toBeNull();
    await expect(jordan.getByTestId("highlight-audience")).toHaveTextContent(
      "Ash & Ink",
    );
    await expect(
      jordan.queryByRole("link", { name: "Open in book" }),
    ).toBeNull();
  },
};

export const AClubmatesPassageOpensInTheBook: Story = {
  beforeEach: inAClub([theirs({ epub_cfi_range: JORDANS })]),
  play: async ({ canvas }) => {
    await waitFor(() => expect(cards(canvas)).toHaveLength(16));
    const jordan = card(canvas, 700);
    await expect(
      jordan.getByRole("link", { name: "Open in book" }),
    ).toHaveAttribute(
      "href",
      `/read/${UUID}?${new URLSearchParams({ cfi: JORDANS })}`,
    );
    // Still theirs to change, and still named by the chapter the server gives.
    await expect(
      jordan.queryByRole("button", { name: "Highlight actions" }),
    ).toBeNull();
    await expect(jordan.getByTestId("highlight-meta")).toHaveTextContent(
      "Part Three",
    );
  },
};

/** Five clubmates' notes in part one. */
const FIVE = () =>
  [PEOPLE.maya, PEOPLE.ines, PEOPLE.sam, PEOPLE.theo, PEOPLE.rae].map((id, i) =>
    theirs({
      id: 710 + i,
      author: { user_id: id, name: `Reader ${id}`, has_avatar: false },
      spine_index: 1,
      chapter_title: "Part One",
      book_position_bp: 1000 + i,
    }),
  );

export const FiveClubmatesStackThreeAvatars: Story = {
  beforeEach: inAClub(FIVE()),
  play: async ({ canvas }) => {
    const map = await canvas.findByTestId("book-map");
    const faces = await within(map).findByRole("img", {
      name: "Highlights from 5 club members",
    });
    await expect(faces.querySelectorAll(".bm-av")).toHaveLength(3);
    await expect(faces).toHaveTextContent("+2");
  },
};

export const ClubNotesFollowTheSearchAndColour: Story = {
  beforeEach: inAClub([theirs()]),
  play: async ({ canvas, userEvent }) => {
    await waitFor(() => expect(cards(canvas)).toHaveLength(16));
    await userEvent.type(
      canvas.getByRole("searchbox", { name: "Search highlights" }),
      "lantern",
    );
    // Found in search results, and counted among the matches.
    await expect(
      cards(canvas).map((c: HTMLElement) => c.dataset.highlightId),
    ).toEqual(["700"]);
    await expect(canvas.getByTestId("highlights-summary")).toHaveTextContent(
      "1 match in 1 chapter",
    );
    // Out of your fifteen and their one; the row is named for what it shows.
    await expect(canvas.getByTestId("highlights-count")).toHaveTextContent(
      "1 match for “lantern” in 16",
    );
    const three = rowNamed(canvas, "Part Three") as HTMLElement;
    await expect(
      within(three).getByRole("button", { name: "Part Three, 1 match" }),
    ).toHaveTextContent("1 match");
    // The dot map draws the match as a bar too.
    const map = canvas.getByTestId("book-map");
    await expect(map).toHaveAttribute("data-marks", "dots");
    await expect(within(map).getAllByTestId("map-hit")).toHaveLength(1);
    await userEvent.clear(
      canvas.getByRole("searchbox", { name: "Search highlights" }),
    );
    await userEvent.click(canvas.getByRole("button", { name: "Filter rose" }));
    await expect(
      cards(canvas).some((c: HTMLElement) => c.dataset.highlightId === "700"),
    ).toBe(false);
    await userEvent.click(canvas.getByRole("button", { name: "Filter blue" }));
    await expect(
      cards(canvas).some((c: HTMLElement) => c.dataset.highlightId === "700"),
    ).toBe(true);
  },
};

const playLabelsClear = async ({
  canvas,
  userEvent,
}: {
  canvas: Canvas;
  userEvent: UserEventObject;
}) => {
  const map = await canvas.findByTestId("book-map");
  // Jordan's note is in part three, the chapter you're reading.
  await waitFor(() =>
    expect(within(map).getByTestId("map-faces")).toBeVisible(),
  );
  await expectReadingColumnClear(map);
  if (window.matchMedia(PHONE_QUERY).matches) {
    await userEvent.click(
      canvas.getByRole("button", { name: "Search highlights" }),
    );
  }
  await userEvent.type(
    await canvas.findByRole("searchbox", { name: "Search highlights" }),
    "lantern",
  );
  await waitFor(() =>
    expect(within(map).getAllByTestId("map-match")).toHaveLength(1),
  );
  await expectReadingColumnClear(map);
};

export const TheReadersLabelClearsAClubmatesFaces: Story = {
  beforeEach: inAClub([theirs()]),
  play: playLabelsClear,
};

export const TheReadersLabelClearsAClubmatesFacesOnAPhone: Story = {
  ...phone,
  beforeEach: inAClub([theirs()]),
  play: playLabelsClear,
};

export const TheAllViewListsOnlyYours: Story = {
  beforeEach: inAClub([theirs()]),
  play: async ({ canvas, userEvent }) => {
    await waitFor(() => expect(cards(canvas)).toHaveLength(16));
    await userEvent.click(
      within(canvas.getByRole("group", { name: "Highlights view" })).getByRole(
        "button",
        { name: "All" },
      ),
    );
    await expect(cards(canvas)).toHaveLength(15);
    await expect(canvas.queryByTestId("highlight-author")).toBeNull();
  },
};

export const ClubNotesStayOutOfTheThreshold: Story = {
  // Forty clubmates' notes beside fifteen of yours: still under thirty, so every chapter opens.
  beforeEach: inAClub(
    Array.from({ length: 40 }, (_, i) =>
      theirs({ id: 800 + i, spine_index: 3, chapter_title: "Part Two" }),
    ),
  ),
  play: async ({ canvas }) => {
    await waitFor(() => expect(cards(canvas)).toHaveLength(55));
    await expect(
      canvas.queryByRole("button", { name: /other chapter/ }),
    ).toBeNull();
    await expect(
      canvas.getByRole("button", {
        name: "Part Two, 4 highlights",
        expanded: true,
      }),
    ).toBeVisible();
  },
};

export const NotesBesideNoHighlightsOfYourOwn: Story = {
  beforeEach: inAClub(
    [
      theirs(),
      theirs({ id: 701, text: "A second lantern.", book_position_bp: 6000 }),
    ],
    3,
    [],
  ),
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByTestId("highlights-empty"),
    ).toHaveTextContent("No highlights yet");
    await waitFor(() => expect(cards(canvas)).toHaveLength(2));
    await expect(canvas.getByTestId("club-notes-ahead")).toHaveTextContent(
      "3 club highlights ahead",
    );
  },
};

/** Enters select mode, once the tab knows you are in a club. */
async function select(canvas: Canvas) {
  await user.click(await canvas.findByTestId("highlights-select"));
  return within(canvas.getByTestId("select-bar"));
}

const tick = (canvas: Canvas, id: number) =>
  user.click(card(canvas, id).getByRole("checkbox"));

export const SelectModeHidesNotesAndActions: Story = {
  beforeEach: inAClub([theirs()]),
  play: async ({ canvas }) => {
    await waitFor(() => expect(cards(canvas)).toHaveLength(16));
    await select(canvas);
    await expect(cards(canvas)).toHaveLength(15);
    await expect(canvas.queryByTestId("highlight-author")).toBeNull();
    await expect(
      canvas.queryByRole("link", { name: "Open in book" }),
    ).toBeNull();
    await expect(
      canvas.queryByRole("button", { name: "Highlight actions" }),
    ).toBeNull();
    await expect(canvas.getAllByTestId("chapter-tick")).toHaveLength(3);
  },
};

export const AFilterUnticksWhatItHides: Story = {
  beforeEach: inAClub(),
  play: async ({ canvas, userEvent }) => {
    const bar = await select(canvas);
    // Highlight 1 is amber; 6 and 7 are rose.
    await tick(canvas, 1);
    await tick(canvas, 6);
    await tick(canvas, 7);
    await expect(bar.getByRole("status")).toHaveTextContent("3 selected");
    await userEvent.click(canvas.getByRole("button", { name: "Filter rose" }));
    await expect(bar.getByRole("status")).toHaveTextContent("2 selected");
    // Showing every colour again doesn't bring the tick back.
    await userEvent.click(
      within(canvas.getByRole("group", { name: "Colour" })).getByRole(
        "button",
        {
          name: "All",
        },
      ),
    );
    await expect(card(canvas, 1).getByRole("checkbox")).not.toBeChecked();
    await expect(bar.getByRole("status")).toHaveTextContent("2 selected");
  },
};

export const AColumnTicksItsChapter: Story = {
  beforeEach: inAClub(),
  play: async ({ canvas, userEvent }) => {
    const bar = await select(canvas);
    await userEvent.click(bar.getByRole("button", { name: "Not shared yet" }));
    // Part one holds six; highlight 1 is shared, so five are shown and ticked.
    await userEvent.click(
      within(canvas.getByTestId("book-map")).getByRole("button", {
        name: "Select Part One, 5 highlights",
      }),
    );
    await expect(bar.getByRole("status")).toHaveTextContent("5 selected");
    const box = within(rowNamed(canvas, "Part One") as HTMLElement).getByRole(
      "checkbox",
      { name: "Select Part One" },
    );
    await expect((box as HTMLInputElement).indeterminate).toBe(true);
  },
};

export const SharingTwoIsOneRequest: Story = {
  beforeEach: inAClub(),
  play: async ({ canvas, userEvent }) => {
    const bar = await select(canvas);
    await tick(canvas, 2);
    await tick(canvas, 3);
    await userEvent.click(bar.getByRole("button", { name: "Share with" }));
    await userEvent.click(
      within(canvas.getByRole("menu", { name: "Share with" })).getByRole(
        "menuitemcheckbox",
        { name: "Ash & Ink" },
      ),
    );
    await userEvent.click(
      within(canvas.getByRole("menu", { name: "Share with" })).getByRole(
        "menuitem",
        { name: "Share with Ash & Ink" },
      ),
    );
    await waitFor(() =>
      expect(writes.filter((w) => w.method === "PUT")).toEqual([
        {
          method: "PUT",
          path: "/api/highlights/audience",
          body: { highlight_ids: [2, 3], audience: "club", club_ids: [4] },
        },
      ]),
    );
    await expect(bar.getByRole("status")).toHaveTextContent("0 selected");
    await userEvent.click(bar.getByRole("button", { name: "Done" }));
    await waitFor(() =>
      expect(
        card(canvas, 3).getByTestId("highlight-audience"),
      ).toHaveTextContent("Ash & Ink"),
    );
  },
};

export const SharingWithTwoClubsIsOneRequest: Story = {
  beforeEach: inAClub([], 0, yours(), true),
  play: async ({ canvas, userEvent }) => {
    const bar = await select(canvas);
    await tick(canvas, 2);
    await userEvent.click(bar.getByRole("button", { name: "Share with" }));
    const menu = within(canvas.getByRole("menu", { name: "Share with" }));
    await userEvent.click(
      menu.getByRole("menuitemcheckbox", { name: "Ash & Ink" }),
    );
    await userEvent.click(
      menu.getByRole("menuitemcheckbox", { name: "Night Owls" }),
    );
    await userEvent.click(
      menu.getByRole("menuitem", { name: "Share with Ash & Ink + 1" }),
    );
    await waitFor(() =>
      expect(writes.filter((w) => w.method === "PUT")).toEqual([
        {
          method: "PUT",
          path: "/api/highlights/audience",
          body: { highlight_ids: [2], audience: "club", club_ids: [4, 5] },
        },
      ]),
    );
  },
};

export const OneFailedDeleteStaysTicked: Story = {
  beforeEach(context) {
    inAClub()(context);
    context.msw.use(
      http.delete("/api/highlights/:id", ({ params }) =>
        params.id === "4"
          ? new HttpResponse("highlight is locked", { status: 500 })
          : new HttpResponse(null, { status: 204 }),
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const bar = await select(canvas);
    for (const id of [2, 3, 4, 5]) await tick(canvas, id);
    await userEvent.click(bar.getByRole("button", { name: "Delete" }));
    const dialog = within(
      await canvas.findByRole("dialog", { name: "Delete 4 passages?" }),
    );
    await userEvent.click(dialog.getByRole("button", { name: "Delete" }));
    await expect(await bar.findByTestId("select-failure")).toHaveTextContent(
      "1 couldn’t be deleted",
    );
    await expect(bar.getByRole("status")).toHaveTextContent("1 selected");
    await expect(card(canvas, 4).getByRole("checkbox")).toBeChecked();
    await expect(cards(canvas)).toHaveLength(12);
  },
};

export const TheClubsShareHighlightsOpensSelectMode: Story = {
  // The club page's Share highlights lands here with `selecting`.
  args: { selecting: true },
  beforeEach: inAClub([theirs()]),
  play: async ({ canvas }) => {
    const bar = within(await canvas.findByTestId("select-bar"));
    await expect(bar.getByRole("status")).toHaveTextContent("0 selected");
    await expect(cards(canvas)).toHaveLength(15);
  },
};

export const SelectModeWaitsForAClub: Story = {
  // Asked for select mode while reading alone: there is none, so the tab is as ever.
  args: { selecting: true },
  play: async ({ canvas }) => {
    await canvas.findByTestId("book-map");
    await expect(canvas.queryByTestId("select-bar")).toBeNull();
    await expect(canvas.queryAllByRole("checkbox")).toHaveLength(0);
  },
};
