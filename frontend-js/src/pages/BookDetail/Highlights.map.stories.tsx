import type { Meta, StoryObj } from "@storybook/react-vite";
import { expect, spyOn, within } from "storybook/test";
import { type HighlightColor, toBookDetail } from "../../api";
import { found, nth, passageOf } from "../../testing/dom";
import { bookDetailHandlers, failing, hanging } from "../../testing/handlers";
import {
  aWireHighlightIn,
  aWirePdfHighlight,
  aWireReadingIn,
  EPUB_AND_PDF,
  type HighlightBook,
  highlightBookHandlers,
  PIRANESI_15,
  RED_RISING_512,
  withBook,
} from "../../testing/highlightBooks";
import { atWidth } from "../../testing/viewport";
import {
  aWireAlignment,
  aWireBook,
  aWireChapterList,
  aWireFile,
  aWireProgress,
} from "../../testing/wire";
import { COARSE_POINTER_QUERY } from "../../useMediaQuery";
import { Highlights } from "./Highlights";
import "./BookDetail.css";
import "./BookPage.css";

const meta = {
  title: "Pages/BookDetail/Highlights/Map",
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

/** The colour a highlight of `color` is painted, as the page's own custom property resolves it. */
function highlightPaint(color: HighlightColor) {
  const probe = document.createElement("span");
  probe.style.background = `var(--hl-${color})`;
  document.body.append(probe);
  const { backgroundColor } = getComputedStyle(probe);
  probe.remove();
  return backgroundColor;
}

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

const aMap = (canvas: ReturnType<typeof within>) =>
  canvas.findByTestId("book-map");

const columnsOf = (map: HTMLElement) =>
  within(map).queryAllByTestId("map-column");

const textsOf = (els: HTMLElement[]) => els.map((el) => el.textContent);

async function expectFifteenDots(canvas: ReturnType<typeof within>) {
  const map = await aMap(canvas);
  const dots = within(map).getAllByTestId("map-dot");

  await expect(map).toHaveAttribute("data-marks", "dots");
  // The map is one named group, so its columns' names are heard apart from the rows'.
  await expect(canvas.getByRole("group", { name: "Book map" })).toBe(map);
  await expect(columnsOf(map)).toHaveLength(7);
  await expect(dots.map((dot) => dot.dataset.color)).toEqual(PIRANESI_COLORS);
  // Each dot is painted its highlight's colour.
  await expect(dots.map((d) => getComputedStyle(d).backgroundColor)).toEqual(
    PIRANESI_COLORS.map(highlightPaint),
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
    await expect(
      canvas.queryByRole("group", { name: "Highlights view" }),
    ).toBeNull();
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
    await expect(
      canvas.queryByRole("group", { name: "Highlights view" }),
    ).toBeNull();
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

/** `expect`s the marker's label to sit inside the map, at the width the story is drawn. */
async function expectTheMarkerLabelInsideTheMap(
  canvas: ReturnType<typeof within>,
) {
  const map = await aMap(canvas);
  const label = found(
    map.querySelector(".bm-you-label"),
    "the marker's label",
  ).getBoundingClientRect();
  const frame = map.getBoundingClientRect();

  await expect(label.left).toBeGreaterThanOrEqual(frame.left);
  await expect(label.right).toBeLessThanOrEqual(frame.right);
}

export const TheMarkerLabelStaysInsideTheMapNearTheEnd: Story = {
  ...atWidth(390),
  ...withBook({ ...PIRANESI_15, progress: aWireReadingIn(14, 99) }),
  play: ({ canvas }) => expectTheMarkerLabelInsideTheMap(canvas),
};

export const TheMarkerLabelStaysInsideTheMapNearTheStart: Story = {
  ...atWidth(390),
  ...withBook({ ...PIRANESI_15, progress: aWireReadingIn(0, 1) }),
  play: ({ canvas }) => expectTheMarkerLabelInsideTheMap(canvas),
};

/** Four chapters, the last the final 2% of the book, holding two highlights. */
const NARROW_LAST_CHAPTER: HighlightBook = {
  book: aWireBook({
    title: "Almost Done",
    formats: ["EPUB"],
    book_files: [aWireFile()],
  }),
  alignment: aWireAlignment({
    ebook: {
      total_chars: 50_000,
      chapters: [
        { title: "One", percent: 0, spine_index: 0 },
        { title: "Two", percent: 40, spine_index: 3 },
        { title: "Three", percent: 80, spine_index: 6 },
        { title: "Epilogue", percent: 98, spine_index: 9 },
      ],
    },
  }),
  chapters: aWireChapterList({ spine_count: 10, chapters: [] }),
  highlights: [
    aWireHighlightIn(9, 2, { id: 1 }),
    aWireHighlightIn(9, 4, { id: 2, color: "blue" }),
  ],
  progress: aWireProgress(),
};

export const DotsStayInsideANarrowColumnOnAPhone: Story = {
  ...atWidth(390),
  ...withBook(NARROW_LAST_CHAPTER),
  play: async ({ canvas }) => {
    const column = nth(columnsOf(await aMap(canvas)), 3);
    const plate = found(
      column.querySelector(".bm-plate"),
      "the column's plate",
    ).getBoundingClientRect();
    const dots = within(column).getAllByTestId("map-dot");

    await expect(dots).toHaveLength(2);
    for (const dot of dots) {
      const { left, right } = dot.getBoundingClientRect();
      // Whole, not squeezed thin to fit, and not pushed out of the plate.
      await expect(right - left).toBeGreaterThanOrEqual(4.5);
      await expect(left).toBeGreaterThanOrEqual(plate.left - 0.5);
      await expect(right).toBeLessThanOrEqual(plate.right + 0.5);
    }
  },
};

const HUNDRED_AND_TWENTY_SECTIONS: HighlightBook = {
  ...TOC_LESS,
  chapters: aWireChapterList({ spine_count: 120, chapters: [] }),
  highlights: [
    aWireHighlightIn(0, 2, { id: 1 }),
    aWireHighlightIn(60, 2, { id: 2, color: "blue" }),
    aWireHighlightIn(119, 2, { id: 3, color: "rose" }),
  ],
};

export const AHundredAndTwentySectionsFitThePhoneMap: Story = {
  ...atWidth(390),
  ...withBook(HUNDRED_AND_TWENTY_SECTIONS),
  play: async ({ canvas }) => {
    const map = await aMap(canvas);
    const columns = columnsOf(map);

    await expect(columns).toHaveLength(120);
    await expect(map.scrollWidth).toBeLessThanOrEqual(map.clientWidth);
    await expect(
      nth(columns, 119).getBoundingClientRect().right,
    ).toBeLessThanOrEqual(map.getBoundingClientRect().right);
  },
};

/** The page's media queries, but with a touch screen's pointer, as a tablet reports. */
function withATouchScreen() {
  const real = window.matchMedia.bind(window);
  const touch = spyOn(window, "matchMedia").mockImplementation((query) => {
    if (query !== COARSE_POINTER_QUERY) return real(query);
    const list: MediaQueryList = {
      matches: true,
      media: query,
      onchange: null,
      addEventListener: () => {},
      removeEventListener: () => {},
      addListener: () => {},
      removeListener: () => {},
      dispatchEvent: () => false,
    };
    return list;
  });
  return () => touch.mockRestore();
}

export const ATouchScreenGetsTheJumpMenuAtAnyWidth: Story = {
  ...atWidth(1440),
  beforeEach: ({ msw }) => {
    msw.use(...highlightBookHandlers(PIRANESI_15));
    return withATouchScreen();
  },
  play: async ({ canvas }) => {
    const map = within(await aMap(canvas));

    // Columns this small are hard to hit with a finger, so the menu does the jumping.
    await expect(map.queryAllByRole("button")).toHaveLength(0);
    await expect(
      canvas.getByRole("button", { name: "Jump to chapter" }),
    ).toBeInTheDocument();
  },
};
