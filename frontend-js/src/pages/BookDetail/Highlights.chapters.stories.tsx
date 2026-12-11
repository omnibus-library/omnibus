import type { Meta, StoryObj } from "@storybook/react-vite";
import { HttpResponse, http } from "msw";
import {
  expect,
  spyOn,
  type UserEventObject,
  waitFor,
  within,
} from "storybook/test";
import { toBookDetail } from "../../api";
import { ToastProvider } from "../../components/Toast/Toast";
import { storyClient } from "../../testing/AppHarness";
import { found, nth, passageOf, scrollSettled } from "../../testing/dom";
import { bookDetailHandlers } from "../../testing/handlers";
import {
  aWireHighlightIn,
  EPUB_AND_PDF,
  type HighlightBook,
  highlightBookHandlers,
  PIRANESI_15,
  RED_RISING_512,
  SIX_CHAPTERS_72,
  withBook,
} from "../../testing/highlightBooks";
import { reduceMotion } from "../../testing/motion";
import { atWidth } from "../../testing/viewport";
import {
  aWireAlignment,
  aWireBook,
  aWireChapterList,
  aWireFile,
  aWireHighlight,
  aWireProgress,
} from "../../testing/wire";
import { Highlights } from "./Highlights";
import { chaptersQuery } from "./queries";
import "./BookDetail.css";
import "./BookPage.css";

const meta = {
  title: "Pages/BookDetail/Highlights/Chapters",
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
  args: { book: toBookDetail(PIRANESI_15.book) },
  beforeEach({ msw }) {
    msw.use(
      ...highlightBookHandlers(PIRANESI_15),
      ...bookDetailHandlers(PIRANESI_15.book),
    );
  },
} satisfies Meta<typeof Highlights>;

export default meta;
type Story = StoryObj<typeof meta>;
type Canvas = Parameters<NonNullable<Story["play"]>>[0]["canvas"];

const toggleOf = (row: HTMLElement) =>
  found(row.querySelector<HTMLElement>("h3 button"), "the row's header button");

const nameOf = (row: HTMLElement) => toggleOf(row).getAttribute("aria-label");

const cardsIn = (el: HTMLElement) =>
  within(el).queryAllByTestId("highlight-card");

/** How many columns of cards `cards` stand in, by their left edges. */
const columnsOfCards = (cards: HTMLElement[]) =>
  new Set(cards.map((card) => Math.round(card.getBoundingClientRect().left)))
    .size;

/** Chapter `n`'s name as its row gives it, counting the book's highlights in that spine document. */
const redRisingRow = (n: number) => {
  const count = RED_RISING_512.highlights.filter(
    (h) => h.spine_index === n,
  ).length;
  return `Chapter ${n}, ${count} highlights`;
};

/** The row whose header button is named `name`; the map's column buttons carry the same names, so rows are found by their own test id. */
const rowNamed = (canvas: Canvas, name: string) =>
  nth(
    canvas.getAllByTestId("chapter-row").filter((row) => nameOf(row) === name),
    0,
  );

const follows = (a: Node, b: Node) =>
  Boolean(a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING);

const chaptersOneToTwentySeven = Array.from({ length: 27 }, (_, i) =>
  redRisingRow(i + 1),
);

export const RowsSummariseTheirHighlights: Story = {
  ...atWidth(1440),
  play: async ({ canvas }) => {
    const rows = await canvas.findAllByTestId("chapter-row");
    const [one, two, three] = rows;

    await expect(rows.map(nameOf)).toEqual([
      "Part One, 6 highlights",
      "Part Two, 4 highlights",
      "Part Three, 5 highlights",
    ]);
    for (const row of rows) {
      await expect(toggleOf(row)).toHaveAttribute("aria-expanded", "true");
    }
    await expect(canvas.getAllByTestId("highlight-card")).toHaveLength(15);
    // Part One has amber twice and four more colours once; the bar's segments are as wide as those shares.
    const segments = [...within(nth(rows, 0)).getAllByTestId("color-segment")];
    await expect(segments.map((s) => s.dataset.color)).toEqual([
      "amber",
      "green",
      "blue",
      "rose",
      "violet",
    ]);
    const widths = segments.map((s) => s.getBoundingClientRect().width);
    await expect(nth(widths, 0) / nth(widths, 1)).toBeCloseTo(2, 1);
    await expect(nth(widths, 1)).toBeCloseTo(nth(widths, 4), 1);
    await expect(
      within(found(two, "part two")).getAllByTestId("color-segment"),
    ).toHaveLength(4);
    await expect(
      canvas.getByText("4 more chapters, no highlights yet"),
    ).toBeInTheDocument();
    // Only the reader's chapter says so.
    const now = canvas.getAllByText("Reading now");
    await expect(now).toHaveLength(1);
    await expect(found(three, "part three")).toContainElement(nth(now, 0));
    // Two cards across a chapter on a wide window.
    await expect(columnsOfCards(cardsIn(found(one, "part one")))).toBe(2);
    // The counts line up down the rows, and each card's colour runs down its left edge.
    await expect(
      getComputedStyle(found(one?.querySelector(".cr-count"), "the count"))
        .fontVariantNumeric,
    ).toContain("tabular-nums");
    const front = within(nth(cardsIn(found(one, "part one")), 0)).getByTestId(
      "highlight-front",
    );
    await expect(getComputedStyle(front).boxShadow).toBe(
      "rgb(245, 158, 11) 4px 0px 0px 0px inset",
    );
    await expect(getComputedStyle(front, "::after").content).toBe("none");
  },
};

async function expectTheReadingChapterLeads({
  canvas,
  userEvent,
  cardColumns,
}: {
  canvas: Canvas;
  userEvent: UserEventObject;
  cardColumns: number;
}) {
  const rows = await canvas.findAllByTestId("chapter-row");
  const lead = nth(rows, 0);
  const fold = canvas.getByRole("button", {
    name: /^27 other chapters · 503 highlights/,
  });
  const trailing = canvas.getByTestId("chapters-without-highlights");

  // Chapter 28 alone, open, with its nine cards; nothing above it.
  await expect(rows).toHaveLength(1);
  await expect(nameOf(lead)).toBe(redRisingRow(28));
  await expect(toggleOf(lead)).toHaveAttribute("aria-expanded", "true");
  await expect(canvas.getAllByTestId("highlight-card")).toHaveLength(9);
  await expect(columnsOfCards(cardsIn(lead))).toBe(cardColumns);
  await expect(canvas.getByTestId("highlights-list").firstElementChild).toBe(
    lead,
  );
  await expect(fold).toHaveAttribute("aria-expanded", "false");
  await expect(trailing).toHaveTextContent(
    "17 more chapters, no highlights yet",
  );

  await userEvent.click(fold);

  // The other 27, in book order and closed, between the fold row and the trailing row.
  const all = canvas.getAllByTestId("chapter-row");
  await expect(all.map(nameOf)).toEqual([
    redRisingRow(28),
    ...chaptersOneToTwentySeven,
  ]);
  for (const row of all.slice(1)) {
    await expect(toggleOf(row)).toHaveAttribute("aria-expanded", "false");
  }
  await expect(canvas.getAllByTestId("highlight-card")).toHaveLength(9);
  await expect(fold).toHaveAttribute("aria-expanded", "true");
  await expect(follows(lead, fold)).toBe(true);
  await expect(follows(fold, nth(all, 1))).toBe(true);
  await expect(follows(nth(all, 27), trailing)).toBe(true);
  return { lead, fold };
}

export const TheReadingChapterLeadsAtDesktopWidth: Story = {
  ...atWidth(1440),
  ...withBook(RED_RISING_512),
  play: async ({ canvas, userEvent }) => {
    await expectTheReadingChapterLeads({ canvas, userEvent, cardColumns: 2 });
  },
};

export const TheReadingChapterLeadsOnAPhone: Story = {
  ...atWidth(390),
  ...withBook(RED_RISING_512),
  play: async ({ canvas, userEvent }) => {
    const { lead, fold } = await expectTheReadingChapterLeads({
      canvas,
      userEvent,
      cardColumns: 1,
    });

    // Both are easy to hit with a thumb.
    await expect(
      toggleOf(lead).getBoundingClientRect().height,
    ).toBeGreaterThanOrEqual(44);
    await expect(fold.getBoundingClientRect().height).toBeGreaterThanOrEqual(
      44,
    );
  },
};

export const OpeningASecondChapterKeepsTheOrder: Story = {
  ...atWidth(1440),
  ...withBook(RED_RISING_512),
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", {
        name: /^27 other chapters · 503 highlights/,
      }),
    );

    await userEvent.click(toggleOf(rowNamed(canvas, redRisingRow(3))));

    // Chapter 3 opened where it stands; chapter 28 still leads and the fold row is still there.
    const rows = canvas.getAllByTestId("chapter-row");
    await expect(nameOf(nth(rows, 0))).toBe(redRisingRow(28));
    await expect(nameOf(nth(rows, 3))).toBe(redRisingRow(3));
    await expect(toggleOf(nth(rows, 3))).toHaveAttribute(
      "aria-expanded",
      "true",
    );
    await expect(rows).toHaveLength(28);
    await expect(canvas.getAllByTestId("highlight-card")).toHaveLength(18);
    await expect(
      canvas.getByRole("button", { name: /^27 other chapters/ }),
    ).toBeInTheDocument();
  },
};

export const AColumnOpensAClosedChapter: Story = {
  ...atWidth(1440),
  ...withBook(RED_RISING_512),
  play: async ({ canvas, userEvent }) => {
    const map = within(await canvas.findByTestId("book-map"));
    const column = map.getByRole("button", { name: redRisingRow(17) });
    await expect(canvas.getAllByTestId("chapter-row")).toHaveLength(1);

    // The columns are reachable one after another by keyboard.
    map.getByRole("button", { name: redRisingRow(1) }).focus();
    await userEvent.tab();
    await expect(
      map.getByRole("button", { name: redRisingRow(2) }),
    ).toHaveFocus();

    await userEvent.click(column);

    const row = rowNamed(canvas, redRisingRow(17));
    await expect(toggleOf(row)).toHaveAttribute("aria-expanded", "true");
    // Focus follows the jump, so the next Tab goes into the chapter it landed on.
    await expect(toggleOf(row)).toHaveFocus();
    await expect(canvas.getAllByTestId("highlight-card")).toHaveLength(9 + 41);
    await waitFor(() => {
      const { top } = row.getBoundingClientRect();
      expect(top).toBeGreaterThanOrEqual(0);
      expect(top).toBeLessThan(100);
    });
  },
};

export const ColumnsWithoutHighlightsAreNotButtons: Story = {
  ...atWidth(1440),
  ...withBook(RED_RISING_512),
  play: async ({ canvas }) => {
    const map = within(await canvas.findByTestId("book-map"));

    // Chapters 1 to 28 hold highlights; 29 to 45 are decoration.
    await expect(map.getAllByRole("button")).toHaveLength(28);
  },
};

export const JumpToChapterOnAPhone: Story = {
  ...atWidth(390),
  ...withBook(RED_RISING_512),
  play: async ({ canvas, userEvent }) => {
    const map = within(await canvas.findByTestId("book-map"));
    await expect(map.queryAllByRole("button")).toHaveLength(0);

    await userEvent.click(
      canvas.getByRole("button", { name: "Jump to chapter" }),
    );

    const menu = within(canvas.getByRole("menu", { name: "Jump to chapter" }));
    await expect(menu.getAllByRole("menuitem")).toHaveLength(28);
    await userEvent.click(menu.getByRole("menuitem", { name: /^Chapter 17/ }));

    const row = rowNamed(canvas, redRisingRow(17));
    await expect(toggleOf(row)).toHaveAttribute("aria-expanded", "true");
    await expect(toggleOf(row)).toHaveFocus();
    await waitFor(() => {
      const { top } = row.getBoundingClientRect();
      expect(top).toBeGreaterThanOrEqual(0);
      expect(top).toBeLessThan(100);
    });
  },
};

const WITH_GROUPS: HighlightBook = {
  ...EPUB_AND_PDF,
  highlights: [
    ...EPUB_AND_PDF.highlights,
    aWireHighlight({
      id: 4,
      epub_cfi_range: null,
      text: "A line the server could not place.",
    }),
  ],
};

export const PdfPagesAndUnplacedGroups: Story = {
  ...atWidth(1440),
  ...withBook(WITH_GROUPS),
  play: async ({ canvas }) => {
    const rows = await canvas.findAllByTestId("chapter-row");
    const trailing = canvas.getByTestId("chapters-without-highlights");
    const map = within(canvas.getByTestId("book-map"));

    await expect(rows.map(nameOf)).toEqual([
      "One, 1 highlight",
      "Two, 1 highlight",
      "PDF pages, 1 highlight",
      "Unplaced, 1 highlight",
    ]);
    await expect(trailing).toHaveTextContent(
      "1 more chapter, no highlights yet",
    );
    // Both groups come after the chapters, and are open like them.
    await expect(follows(trailing, nth(rows, 2))).toBe(true);
    await expect(cardsIn(nth(rows, 2))).toHaveLength(1);
    await expect(cardsIn(nth(rows, 3))).toHaveLength(1);
    // Neither is on the map.
    await expect(map.getAllByTestId("map-dot")).toHaveLength(2);
  },
};

export const JumpsDoNotAnimateUnderReducedMotion: Story = {
  ...atWidth(1440),
  args: { book: toBookDetail(RED_RISING_512.book) },
  beforeEach: async ({ msw }) => {
    msw.use(...highlightBookHandlers(RED_RISING_512));
    return reduceMotion();
  },
  play: async ({ canvas, userEvent }) => {
    const map = within(await canvas.findByTestId("book-map"));
    const chevron = found(
      (await canvas.findAllByTestId("chapter-row"))[0]?.querySelector(
        ".cr-chevron",
      ),
      "the row's chevron",
    );
    const scroll = spyOn(Element.prototype, "scrollIntoView");

    try {
      await userEvent.click(
        map.getByRole("button", { name: redRisingRow(17) }),
      );

      await expect(scroll).toHaveBeenCalledWith({
        block: "start",
        behavior: "auto",
      });
      // The page forces every transition to 1ms under reduced motion; the chevron adds none of its own.
      await expect(
        Number.parseFloat(getComputedStyle(chevron).transitionDuration),
      ).toBeLessThanOrEqual(0.001);
    } finally {
      scroll.mockRestore();
    }
  },
};

export const JumpsAnimateUnlessReducedMotionIsAsked: Story = {
  ...atWidth(1440),
  play: async ({ canvas, userEvent }) => {
    const map = within(await canvas.findByTestId("book-map"));
    const chevron = found(
      (await canvas.findAllByTestId("chapter-row"))[0]?.querySelector(
        ".cr-chevron",
      ),
      "the row's chevron",
    );
    const scroll = spyOn(Element.prototype, "scrollIntoView");

    try {
      await userEvent.click(
        map.getByRole("button", { name: "Part Two, 4 highlights" }),
      );

      await expect(scroll).toHaveBeenCalledWith({
        block: "start",
        behavior: "smooth",
      });
      await expect(
        Number.parseFloat(getComputedStyle(chevron).transitionDuration),
      ).toBeGreaterThan(0.001);
    } finally {
      scroll.mockRestore();
    }
  },
};

const PIRANESI_BOOK_ORDER = PIRANESI_15.highlights.map((h) => h.text);

/** The ids of Piranesi's highlights from the one made last to the one made first. */
const PIRANESI_NEWEST_FIRST = [
  8, 5, 12, 2, 10, 14, 4, 7, 15, 11, 1, 13, 6, 9, 3,
];

const piranesiText = (id: number) =>
  nth(
    PIRANESI_15.highlights.filter((h) => h.id === id),
    0,
  ).text;

/** The part each Piranesi highlight is in: ids 1 to 6 in the first, 7 to 10 in the second, 11 to 15 in the third. */
const partOf = (id: number) =>
  id <= 6 ? "Part One" : id <= 10 ? "Part Two" : "Part Three";

const viewSwitch = (canvas: Canvas) =>
  within(canvas.getByRole("group", { name: "Highlights view" }));

async function expectAllSortsByNewest({
  canvas,
  userEvent,
}: {
  canvas: Canvas;
  userEvent: UserEventObject;
}) {
  const map = await canvas.findByTestId("book-map");
  const view = viewSwitch(canvas);
  await expect(
    view.getByRole("button", { name: "By chapter" }),
  ).toHaveAttribute("aria-pressed", "true");
  // The sort belongs to the All view.
  await expect(canvas.queryByRole("button", { name: "Book order" })).toBeNull();

  await userEvent.click(view.getByRole("button", { name: "All" }));

  await expect(view.getByRole("button", { name: "All" })).toHaveAttribute(
    "aria-pressed",
    "true",
  );
  await expect(canvas.queryAllByTestId("chapter-row")).toHaveLength(0);
  const cards = canvas.getAllByTestId("highlight-card");
  await expect(cards.map(passageOf)).toEqual(PIRANESI_BOOK_ORDER);
  await expect(follows(map, nth(cards, 0))).toBe(true);

  const sort = canvas.getByRole("button", { name: "Book order" });
  await expect(sort).toHaveAttribute("aria-haspopup", "menu");
  await userEvent.click(sort);
  const menu = within(canvas.getByRole("menu", { name: "Sort highlights" }));
  await expect(menu.getAllByRole("menuitemradio")).toHaveLength(5);
  await expect(
    menu.getByRole("menuitemradio", { name: "Book order" }),
  ).toHaveAttribute("aria-checked", "true");
  for (const label of [
    "Newest first",
    "Oldest first",
    "Colour",
    "With notes first",
  ]) {
    await expect(
      menu.getByRole("menuitemradio", { name: label }),
    ).toHaveAttribute("aria-checked", "false");
  }
  await userEvent.click(
    menu.getByRole("menuitemradio", { name: "Newest first" }),
  );

  const newest = canvas.getAllByTestId("highlight-card");
  await expect(newest.map(passageOf)).toEqual(
    PIRANESI_NEWEST_FIRST.map(piranesiText),
  );
  await expect(
    canvas.getByRole("button", { name: "Newest first" }),
  ).toBeInTheDocument();
  // The button names the sort; no heading says it again.
  await expect(
    canvas.getAllByRole("heading").map((h) => h.textContent),
  ).toEqual(["Highlights 15"]);
  // Each card names the part it is in.
  for (const [i, card] of newest.entries()) {
    await expect(within(card).getByTestId("highlight-meta")).toHaveTextContent(
      new RegExp(`^${partOf(nth(PIRANESI_NEWEST_FIRST, i))} · `),
    );
  }
}

export const AllSortsByNewest: Story = {
  ...atWidth(1440),
  play: expectAllSortsByNewest,
};

export const AllSortsByNewestOnAPhone: Story = {
  ...atWidth(390),
  play: expectAllSortsByNewest,
};

export const AColumnInAllReturnsToBookOrder: Story = {
  ...atWidth(1440),
  play: async ({ canvas, userEvent }) => {
    const map = within(await canvas.findByTestId("book-map"));
    await userEvent.click(
      viewSwitch(canvas).getByRole("button", { name: "All" }),
    );
    await userEvent.click(canvas.getByRole("button", { name: "Book order" }));
    await userEvent.click(
      within(canvas.getByRole("menu")).getByRole("menuitemradio", {
        name: "Newest first",
      }),
    );
    const scroll = spyOn(Element.prototype, "scrollIntoView");

    try {
      await userEvent.click(
        map.getByRole("button", { name: "Part Two, 4 highlights" }),
      );

      // Part Two's first highlight in book order is the seventh passage.
      const first = nth(
        canvas
          .getAllByTestId("highlight-card")
          .filter((card) => card.dataset.highlightId === "7"),
        0,
      );
      await expect(
        canvas.getByRole("button", { name: "Book order" }),
      ).toBeInTheDocument();
      await expect(
        canvas.getAllByTestId("highlight-card").map(passageOf),
      ).toEqual(PIRANESI_BOOK_ORDER);
      await expect(passageOf(first)).toBe(piranesiText(7));
      await expect(first).toHaveFocus();
      await expect(scroll.mock.contexts.at(-1)).toBe(first);
      const { top } = first.getBoundingClientRect();
      await expect(top).toBeGreaterThanOrEqual(0);
      await expect(top).toBeLessThan(window.innerHeight);
    } finally {
      scroll.mockRestore();
    }
  },
};

export const SwitchingBackKeepsTheReadersChoices: Story = {
  ...atWidth(1440),
  play: async ({ canvas, userEvent }) => {
    await canvas.findAllByTestId("chapter-row");
    await userEvent.click(toggleOf(rowNamed(canvas, "Part Two, 4 highlights")));
    await expect(canvas.getAllByTestId("highlight-card")).toHaveLength(11);

    await userEvent.click(
      viewSwitch(canvas).getByRole("button", { name: "All" }),
    );
    await expect(
      canvas.getByRole("button", { name: "Book order" }),
    ).toBeInTheDocument();
    await userEvent.click(
      viewSwitch(canvas).getByRole("button", { name: "By chapter" }),
    );

    // The rows are back as the reader left them, and the sort is gone.
    await expect(
      canvas.queryByRole("button", { name: "Book order" }),
    ).toBeNull();
    const rows = canvas.getAllByTestId("chapter-row");
    await expect(
      rows.map((row) => toggleOf(row).getAttribute("aria-expanded")),
    ).toEqual(["true", "false", "true"]);
    await expect(canvas.getAllByTestId("highlight-card")).toHaveLength(11);
  },
};

let chaptersFail = false;

export const AFailedRefetchKeepsTheMapAndTheReadersChoices: Story = {
  ...atWidth(1440),
  beforeEach({ msw }) {
    chaptersFail = false;
    msw.use(
      http.get("/api/ebooks/:uuid/chapters", () =>
        chaptersFail
          ? new HttpResponse("failed with 500", { status: 500 })
          : HttpResponse.json(PIRANESI_15.chapters),
      ),
      ...highlightBookHandlers(PIRANESI_15),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await canvas.findByTestId("book-map");
    await userEvent.click(toggleOf(rowNamed(canvas, "Part Two, 4 highlights")));
    const { queryKey } = chaptersQuery(toBookDetail(PIRANESI_15.book).uuid);
    chaptersFail = true;

    await storyClient().invalidateQueries({ queryKey });

    // The read behind the map failed, but the book's structure is still the one the reader has open.
    await waitFor(() =>
      expect(storyClient().getQueryState(queryKey)?.status).toBe("error"),
    );
    await expect(canvas.getByTestId("book-map")).toBeInTheDocument();
    await expect(canvas.queryByTestId("highlights-structure-error")).toBeNull();
    await expect(
      toggleOf(rowNamed(canvas, "Part Two, 4 highlights")),
    ).toHaveAttribute("aria-expanded", "false");
  },
};

/** Two chapters from the chapters route, with no table of contents in the alignment. */
const CHAPTERS_FROM_THE_ROUTE: HighlightBook = {
  book: aWireBook({
    title: "Routed",
    formats: ["EPUB"],
    book_files: [aWireFile()],
  }),
  alignment: aWireAlignment(),
  chapters: aWireChapterList({
    spine_count: 6,
    chapters: [
      { title: "Chapter One", ordinal: 0, spine_index: 0 },
      { title: "Chapter Two", ordinal: 1, spine_index: 3 },
    ],
  }),
  highlights: [
    aWireHighlightIn(0, 2, { id: 1 }),
    aWireHighlightIn(4, 2, { id: 2 }),
  ],
  progress: aWireProgress(),
};

export const CardsNameTheChapterTheRowsDo: Story = {
  ...atWidth(1440),
  ...withBook(CHAPTERS_FROM_THE_ROUTE),
  play: async ({ canvas }) => {
    const rows = await canvas.findAllByTestId("chapter-row");

    await expect(rows.map(nameOf)).toEqual([
      "Chapter One, 1 highlight",
      "Chapter Two, 1 highlight",
    ]);
    const metas = canvas
      .getAllByTestId("highlight-meta")
      .map((meta) => meta.textContent);
    await expect(metas[0]).toMatch(/^Chapter One · /);
    await expect(metas[1]).toMatch(/^Chapter Two · /);
  },
};

export const AJumpFarDownTheAllListLandsOnItsChapter: Story = {
  ...atWidth(1440),
  // Compact cards leave the chapter within two tall windows, so the window is shorter.
  parameters: {
    viewport: {
      options: {
        window: {
          name: "Window",
          styles: { width: "1440px", height: "640px" },
        },
      },
    },
  },
  ...withBook(SIX_CHAPTERS_72),
  play: async ({ canvas, userEvent }) => {
    const map = within(await canvas.findByTestId("book-map"));
    await userEvent.click(
      viewSwitch(canvas).getByRole("button", { name: "All" }),
    );
    // Chapter 4's first passage, from the fixture's own spine numbering.
    const firstId = String(
      nth(
        SIX_CHAPTERS_72.highlights.filter((h) => h.spine_index === 4),
        0,
      ).id,
    );
    const first = nth(
      canvas
        .getAllByTestId("highlight-card")
        .filter((card) => card.dataset.highlightId === firstId),
      0,
    );
    // Further than two windows down, so the jump takes the instant path.
    await expect(first.getBoundingClientRect().top).toBeGreaterThan(
      2 * window.innerHeight,
    );

    await userEvent.click(
      map.getByRole("button", { name: "Chapter 4, 12 highlights" }),
    );

    const landed = () => {
      const { top } = first.getBoundingClientRect();
      expect(top).toBeGreaterThanOrEqual(0);
      expect(top).toBeLessThan(100);
    };
    await waitFor(landed, { timeout: 8000 });
    // Where it stops, not where it passes.
    await scrollSettled();
    landed();
  },
};
