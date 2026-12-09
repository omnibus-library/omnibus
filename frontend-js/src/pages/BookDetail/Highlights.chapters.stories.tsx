import type { Meta, StoryObj } from "@storybook/react-vite";
import type { RequestHandler } from "msw";
import {
  expect,
  spyOn,
  type UserEventObject,
  waitFor,
  within,
} from "storybook/test";
import { toBookDetail } from "../../api";
import { found, nth } from "../../testing/dom";
import { bookDetailHandlers } from "../../testing/handlers";
import {
  EPUB_AND_PDF,
  type HighlightBook,
  highlightBookHandlers,
  PIRANESI_15,
  RED_RISING_512,
} from "../../testing/highlightBooks";
import { atWidth } from "../../testing/viewport";
import { aWireHighlight } from "../../testing/wire";
import { Highlights } from "./Highlights";
import "./BookDetail.css";
import "./BookPage.css";

const meta = {
  title: "Pages/BookDetail/Highlights/Chapters",
  component: Highlights,
  decorators: [
    (Story) => (
      <div className="bp-root">
        <div className="bp-page">
          <Story />
        </div>
      </div>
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

/** Draws `fixture` in the tab; `first` handlers answer ahead of its own reads. */
function withBook(
  fixture: HighlightBook,
  ...first: RequestHandler[]
): Pick<Story, "args" | "beforeEach"> {
  return {
    args: { book: toBookDetail(fixture.book) },
    beforeEach({ msw }) {
      msw.use(...first, ...highlightBookHandlers(fixture));
    },
  };
}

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

/** The page asks for less motion for as long as a story runs; a media stub would never reach the stylesheet. */
async function reduceMotion() {
  const { cdp } = await import("vitest/browser");
  const session = cdp();
  await session.send("Emulation.setEmulatedMedia", {
    features: [{ name: "prefers-reduced-motion", value: "reduce" }],
  });
  return () =>
    session.send("Emulation.setEmulatedMedia", {
      features: [{ name: "prefers-reduced-motion", value: "" }],
    });
}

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
  ...withBook(RED_RISING_512),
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
