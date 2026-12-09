import type { Meta, StoryObj } from "@storybook/react-vite";
import type { RequestHandler } from "msw";
import { expect, within } from "storybook/test";
import { type HighlightColor, toBookDetail } from "../../api";
import { found, nth } from "../../testing/dom";
import { bookDetailHandlers, failing, hanging } from "../../testing/handlers";
import {
  aWireHighlightIn,
  aWirePdfHighlight,
  type HighlightBook,
  highlightBookHandlers,
  PIRANESI_15,
  RED_RISING_512,
} from "../../testing/highlightBooks";
import { atWidth } from "../../testing/viewport";
import {
  aWireAlignment,
  aWireBook,
  aWireChapterList,
  aWireFile,
  aWireProgress,
} from "../../testing/wire";
import { Highlights } from "./Highlights";
import "./BookDetail.css";
import "./BookPage.css";

const meta = {
  title: "Pages/BookDetail/Highlights/Map",
  component: Highlights,
  decorators: [
    (Story) => (
      <div className="bp-root">
        <Story />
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

const HIGHLIGHT_RGB: Record<HighlightColor, string> = {
  amber: "rgb(245, 158, 11)",
  green: "rgb(34, 197, 94)",
  blue: "rgb(59, 130, 246)",
  rose: "rgb(244, 63, 94)",
  violet: "rgb(139, 92, 246)",
};

/** The colour of each Piranesi highlight, in book order. */
const PIRANESI_COLORS = [
  "amber",
  "blue",
  "green",
  "violet",
  "amber",
  "rose",
  "rose",
  "amber",
  "blue",
  "green",
  "violet",
  "rose",
  "amber",
  "blue",
  "green",
] as const;

/** The passage a card shows on its front. */
const passageOf = (card: HTMLElement) =>
  found(
    card.querySelector('[data-testid="highlight-front"] blockquote'),
    "the card's passage",
  ).textContent;

const aMap = (canvas: ReturnType<typeof within>) =>
  canvas.findByTestId("book-map");

const columnsOf = (map: HTMLElement) =>
  within(map).queryAllByTestId("map-column");

const textsOf = (els: HTMLElement[]) => els.map((el) => el.textContent);

async function expectFifteenDots(canvas: ReturnType<typeof within>) {
  const map = await aMap(canvas);
  const dots = within(map).getAllByTestId("map-dot");

  await expect(map).toHaveAttribute("data-marks", "dots");
  await expect(columnsOf(map)).toHaveLength(7);
  await expect(dots.map((dot) => dot.dataset.color)).toEqual(PIRANESI_COLORS);
  // Each dot is painted its highlight's colour.
  await expect(dots.map((d) => getComputedStyle(d).backgroundColor)).toEqual(
    PIRANESI_COLORS.map((color) => HIGHLIGHT_RGB[color]),
  );
  await expect(textsOf(within(map).getAllByTestId("map-number"))).toEqual([
    "1",
    "2",
    "3",
    "4",
    "5",
    "6",
    "7",
  ]);
  await expect(within(map).queryByTestId("map-bar")).toBeNull();
  // The map fits the window at any width.
  await expect(map.scrollWidth).toBeLessThanOrEqual(map.clientWidth);
}

export const FifteenHighlightsDrawDots: Story = {
  ...atWidth(1440),
  play: ({ canvas }) => expectFifteenDots(canvas),
};

export const FifteenHighlightsDrawDotsOnAPhone: Story = {
  ...atWidth(390),
  play: async ({ canvas }) => {
    await expect(window.matchMedia("(max-width: 720px)").matches).toBe(true);
    await expectFifteenDots(canvas);
  },
};

export const FiveHundredTwelveDrawBars: Story = {
  ...atWidth(1440),
  ...withBook(RED_RISING_512),
  play: async ({ canvas }) => {
    const map = await aMap(canvas);
    const columns = columnsOf(map);
    const heights = columns.map(
      (c) =>
        within(c).queryByTestId("map-bar")?.getBoundingClientRect().height ?? 0,
    );

    await expect(map).toHaveAttribute("data-marks", "bars");
    await expect(columns).toHaveLength(45);
    await expect(within(map).queryByTestId("map-dot")).toBeNull();
    // Chapter 17 holds 41, the most; chapter 27's 37 stands 37/41 as high; the empty chapters have no bar.
    await expect(nth(heights, 16)).toBe(Math.max(...heights));
    await expect(nth(heights, 26) / nth(heights, 16)).toBeCloseTo(37 / 41, 1);
    await expect(heights.slice(28)).toEqual(Array(17).fill(0));
    // The reader's marker is in chapter 28's column, at 62%.
    await expect(
      within(nth(columns, 27)).getByTestId("map-marker"),
    ).toHaveTextContent("You · 62%");
    await expect(textsOf(within(map).getAllByTestId("map-number"))).toEqual([
      "1",
      "45",
    ]);
  },
};

export const NoPositionShowsNoMarker: Story = {
  ...atWidth(1440),
  ...withBook({ ...PIRANESI_15, progress: aWireProgress() }),
  play: async ({ canvas }) => {
    const map = await aMap(canvas);

    await expect(columnsOf(map)).toHaveLength(7);
    await expect(within(map).queryByTestId("map-marker")).toBeNull();
    await expect(map).not.toHaveTextContent("You ·");
  },
};

export const ProgressFailedStillDrawsTheMap: Story = {
  ...atWidth(1440),
  ...withBook(PIRANESI_15, failing("get", "/api/progress/:uuid", 500)),
  play: async ({ canvas }) => {
    const map = await aMap(canvas);

    await expect(columnsOf(map)).toHaveLength(7);
    await expect(within(map).queryByTestId("map-marker")).toBeNull();
  },
};

const TOC_LESS: HighlightBook = {
  book: aWireBook({
    title: "Dispatches",
    formats: ["EPUB"],
    book_files: [aWireFile()],
  }),
  alignment: aWireAlignment(),
  chapters: aWireChapterList({ spine_count: 12, chapters: [] }),
  highlights: [
    aWireHighlightIn(0, 2, { id: 1 }),
    aWireHighlightIn(5, 2, { id: 2, color: "blue" }),
    aWireHighlightIn(11, 2, { id: 3, color: "rose" }),
  ],
  progress: aWireProgress(),
};

export const ATocLessEpubDrawsSections: Story = {
  ...atWidth(1440),
  ...withBook(TOC_LESS),
  play: async ({ canvas }) => {
    const map = await aMap(canvas);
    const widths = columnsOf(map).map((c) => c.getBoundingClientRect().width);

    await expect(widths).toHaveLength(12);
    // Twelve equal sections: no width differs from the first by a pixel.
    for (const width of widths) {
      await expect(Math.abs(width - (widths[0] ?? 0))).toBeLessThan(1);
    }
    await expect(textsOf(within(map).getAllByTestId("map-number"))).toEqual([
      "1",
      "2",
      "3",
      "4",
      "5",
      "6",
      "7",
      "8",
      "9",
      "10",
      "11",
      "12",
    ]);
  },
};

const UNOUTLINED_PDF: HighlightBook = {
  book: aWireBook({
    title: "Field Notes",
    formats: ["PDF"],
    book_files: [aWireFile({ format: "PDF", filename: "notes.pdf" })],
  }),
  alignment: aWireAlignment(),
  chapters: aWireChapterList({ spine_count: 200, chapters: [] }),
  highlights: [
    aWirePdfHighlight(3, { id: 1 }),
    aWirePdfHighlight(60, { id: 2, color: "green" }),
    aWirePdfHighlight(190, { id: 3, color: "violet" }),
  ],
  progress: aWireProgress(),
};

export const APdfWithoutAnOutlineDrawsPageRanges: Story = {
  ...atWidth(1440),
  ...withBook(UNOUTLINED_PDF),
  play: async ({ canvas }) => {
    const map = await aMap(canvas);
    const columns = columnsOf(map);

    // 200 pages in ranges of 25; the highlights are on pages 4, 61 and 191.
    await expect(columns).toHaveLength(8);
    const withDots = columns.map(
      (c) => within(c).queryAllByTestId("map-dot").length,
    );
    await expect(withDots).toEqual([1, 0, 1, 0, 0, 0, 0, 1]);
  },
};

const EPUB_AND_PDF: HighlightBook = {
  book: aWireBook({
    title: "Both Formats",
    formats: ["EPUB", "PDF"],
    book_files: [
      aWireFile(),
      aWireFile({ id: 12, format: "PDF", filename: "both.pdf" }),
    ],
  }),
  alignment: aWireAlignment({
    ebook: {
      total_chars: 90_000,
      chapters: [
        { title: "One", percent: 0, spine_index: 0 },
        { title: "Two", percent: 40, spine_index: 4 },
        { title: "Three", percent: 70, spine_index: 7 },
      ],
    },
  }),
  chapters: aWireChapterList({ spine_count: 10, chapters: [] }),
  highlights: [
    aWireHighlightIn(1, 2, { id: 1 }),
    aWireHighlightIn(5, 2, { id: 2, color: "blue" }),
    aWirePdfHighlight(12, { id: 3, color: "rose" }),
  ],
  progress: aWireProgress(),
};

export const AnEpubAndPdfBookFollowsTheEpub: Story = {
  ...atWidth(1440),
  ...withBook(EPUB_AND_PDF),
  play: async ({ canvas }) => {
    const map = await aMap(canvas);

    // The EPUB's three chapters; the PDF highlight is in the list, with no dot on the map.
    await expect(columnsOf(map)).toHaveLength(3);
    await expect(within(map).getAllByTestId("map-dot")).toHaveLength(2);
    await expect(canvas.getAllByTestId("highlight-card")).toHaveLength(3);
  },
};

const SINGLE_DOCUMENT: HighlightBook = {
  book: aWireBook({
    title: "One Long Page",
    formats: ["EPUB"],
    book_files: [aWireFile()],
  }),
  alignment: aWireAlignment(),
  chapters: aWireChapterList({ spine_count: 1, chapters: [] }),
  // Made first, but further down the document than the second.
  highlights: [
    aWireHighlightIn(0, 10, {
      id: 1,
      text: "Made first, sits lower down.",
      created_at: 1_760_000_000,
    }),
    aWireHighlightIn(0, 2, {
      id: 2,
      text: "Made second, sits higher up.",
      created_at: 1_760_000_100,
    }),
  ],
  progress: aWireProgress(),
};

export const ASingleDocumentBookHasNoMap: Story = {
  ...atWidth(1440),
  ...withBook(SINGLE_DOCUMENT),
  play: async ({ canvas }) => {
    const cards = await canvas.findAllByTestId("highlight-card");

    await expect(canvas.queryByTestId("book-map")).toBeNull();
    await expect(cards.map(passageOf)).toEqual([
      "Made second, sits higher up.",
      "Made first, sits lower down.",
    ]);
  },
};

export const StructureLoading: Story = {
  ...atWidth(1440),
  ...withBook(PIRANESI_15, hanging("/api/books/:uuid/alignment")),
  play: async ({ canvas }) => {
    // The highlights have loaded, so this is the wait for the structure alone.
    await expect(
      await canvas.findByText("Placing your highlights"),
    ).toBeInTheDocument();
    await expect(canvas.queryByTestId("book-map")).toBeNull();
    await expect(canvas.queryByTestId("highlight-card")).toBeNull();
  },
};

export const StructureFailed: Story = {
  ...atWidth(1440),
  ...withBook(PIRANESI_15, failing("get", "/api/ebooks/:uuid/chapters", 500)),
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByTestId("highlights-structure-error"),
    ).toHaveTextContent("The chapters couldn’t load.");
    const cards = canvas.getAllByTestId("highlight-card");

    await expect(canvas.queryByTestId("book-map")).toBeNull();
    // Every passage is listed, in book order.
    await expect(cards).toHaveLength(15);
    await expect(cards.map(passageOf)).toEqual(
      PIRANESI_15.highlights.map((h) => h.text),
    );
  },
};

export const TheMapHasNoLegendOrCaption: Story = {
  ...atWidth(1440),
  play: async ({ canvas }) => {
    const map = await aMap(canvas);
    const texts = [...map.querySelectorAll("*")]
      .filter((el) => el.childElementCount === 0 && el.textContent)
      .map((el) => el.textContent);

    // Only column numbers and the reader's place, and no colour is named anywhere in it.
    for (const text of texts) await expect(text).toMatch(/^(\d+|You · \d+%)$/);
    await expect(texts.filter((t) => t?.startsWith("You"))).toEqual([
      "You · 58%",
    ]);
    await expect(map.innerHTML).not.toMatch(
      /(label|title)="[^"]*(amber|green|blue|rose|violet)/i,
    );
  },
};
