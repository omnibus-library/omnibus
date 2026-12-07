import type { Meta, StoryObj } from "@storybook/react-vite";
import { delay, HttpResponse, http } from "msw";
import { Navigate, Route, Routes, useLocation } from "react-router";
import { expect, fireEvent, waitFor, within } from "storybook/test";
import {
  getGetSeriesInProgressMockHandler200,
  getGetShelfMockHandler404,
} from "../../api/generated/omnibus.msw";
import type {
  BulkOverridesRequest,
  CreateShelfRequest,
  EbookMetadata,
  MetadataOverrides,
} from "../../api/generated/schemas";
import { storyClient } from "../../testing/AppHarness";
import { expectPlate, found } from "../../testing/dom";
import {
  addShelfBooksHandler,
  bulkOverridesHandler,
  createShelfHandler,
  deferred,
  failing,
  filterOptionHandlers,
  hanging,
  LIBRARY_PATH,
  libraryHandler,
  overridesHandler,
  recentProgressHandler,
  type ShelfWrite,
  shelfDetailHandlers,
  shelfPageHandler,
  shelvesHandler,
  stackSeriesHandler,
} from "../../testing/handlers";
import {
  aWireBook,
  aWireLibrary,
  aWireResumePoint,
  aWireShelf,
  aWireShelfDetail,
  aWireStack,
  uuidOf,
  WIRE_ADA,
} from "../../testing/wire";
import { Library } from "./Library";

const PREFS_KEY = `omnibus.view_prefs::${LIBRARY_PATH}`;
const ELSEWHERE_KEY = "omnibus.view_prefs::/elsewhere";

const meta = {
  title: "Pages/Library",
  component: Library,
  // The three keys the page reads, so no story inherits another's prefs.
  beforeEach({ msw }) {
    // A story that picks a shelf answers its detail; the rest see it gone.
    msw.use(
      shelvesHandler([]),
      recentProgressHandler([]),
      getGetSeriesInProgressMockHandler200([]),
      getGetShelfMockHandler404(),
    );
    for (const key of [
      PREFS_KEY,
      ELSEWHERE_KEY,
      "omnibus.view_prefs.last_library",
      "omnibus.landing_shelf",
    ]) {
      localStorage.removeItem(key);
    }
  },
} satisfies Meta<typeof Library>;

export default meta;
type Story = StoryObj<typeof meta>;

const requests: URLSearchParams[] = [];
const bodies: unknown[] = [];

const TABLE_PREFS = '{"view_mode":"table","sort_key":"title","sort_dir":"asc"}';

// Opens straight into the table, as a reader who left it there would.
function seedTable() {
  localStorage.setItem("omnibus.view_prefs.last_library", LIBRARY_PATH);
  localStorage.setItem(PREFS_KEY, TABLE_PREFS);
}

let release: () => void = () => {};
let holding = false;
let refusing = false;

// A promise a handler awaits, so a story holds a request until it calls `release`.
function holdRequests() {
  return new Promise<void>((resolve) => {
    release = resolve;
  });
}

export const Loaded: Story = {
  beforeEach({ msw }) {
    msw.use(libraryHandler(aWireLibrary(40), 30));
  },
  play: async ({ canvas, userEvent }) => {
    await expect(
      await canvas.findByRole("heading", { name: "Your Library" }),
    ).toBeInTheDocument();
    await expect(
      await canvas.findAllByRole("link", { name: /^Open details for/ }),
    ).toHaveLength(30);

    await userEvent.click(canvas.getByRole("button", { name: "Load more" }));

    await expect(
      await canvas.findByRole("link", {
        name: "Open details for Aurora Station, Vol. 40",
      }),
    ).toBeInTheDocument();
    await expect(
      canvas.queryByRole("button", { name: "Load more" }),
    ).not.toBeInTheDocument();
  },
};

// The grid skips a tile's contents below the fold yet keeps its 2:3 height, so the scrollbar holds still.
export const OffscreenTilesSkipRendering: Story = {
  beforeEach({ msw }) {
    msw.use(libraryHandler(aWireLibrary(120), 120));
  },
  play: async ({ canvas }) => {
    const tile = (
      await canvas.findAllByRole("link", { name: /^Open details for/ })
    ).at(-1);
    await expect(
      tile?.firstElementChild?.checkVisibility({ contentVisibilityAuto: true }),
    ).toBe(false);
    const { width = 0, height = 0 } = tile?.getBoundingClientRect() ?? {};
    await expect(width).toBeGreaterThan(0);
    await expect(Math.abs(height - width * 1.5)).toBeLessThan(1);
  },
};

export const LoadMoreFails: Story = {
  beforeEach({ msw }) {
    requests.length = 0;
    msw.use(
      // Page 2 and after fail; page 1 falls through to the fixture handler.
      http.get("/api/ebooks", ({ request }) => {
        const { searchParams } = new URL(request.url);
        if (!searchParams.has("cursor")) return;
        requests.push(searchParams);
        return new HttpResponse("failed with 500", { status: 500 });
      }),
      libraryHandler(aWireLibrary(6), 3),
    );
  },
  play: async ({ canvas }) => {
    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "Couldn't load more",
    );
    await expect(tiles(canvas)).toHaveLength(3);
    await expect(
      canvas.queryByText(/Couldn't load the library/),
    ).not.toBeInTheDocument();
    await expect(
      canvas.getByRole("button", { name: "Load more" }),
    ).toBeEnabled();

    // The row is still on screen, yet the failed page is not asked for again on its own.
    await expect(requests.length).toBeLessThanOrEqual(2);
  },
};

export const Empty: Story = {
  beforeEach({ msw }) {
    msw.use(libraryHandler([]));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText("No ebooks found."),
    ).toBeInTheDocument();
  },
};

export const RefetchFails: Story = {
  beforeEach({ msw }) {
    refusing = false;
    msw.use(
      http.get("/api/ebooks", () =>
        refusing
          ? new HttpResponse("failed with 500", { status: 500 })
          : undefined,
      ),
      libraryHandler([]),
    );
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText("No ebooks found."),
    ).toBeInTheDocument();

    refusing = true;
    await storyClient().invalidateQueries({ queryKey: ["books"] });

    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "Couldn't refresh the library",
    );
    await expect(canvas.getByText("No ebooks found.")).toBeInTheDocument();
  },
};

export const NoLibraryPath: Story = {
  beforeEach({ msw }) {
    msw.use(libraryHandler([], 3, { path: null }));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText(
        "Configure your ebook library path in Administration › Sources.",
      ),
    ).toBeInTheDocument();
  },
};

export const Failing: Story = {
  beforeEach({ msw }) {
    msw.use(failing("get", "/api/ebooks", 500));
  },
  play: async ({ canvas }) => {
    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "Couldn't load the library",
    );
  },
};

export const Loading: Story = {
  beforeEach({ msw }) {
    msw.use(hanging("/api/ebooks"));
  },
  play: async ({ canvas, canvasElement }) => {
    // The toast's live region is a status too, so the loader is found by its words.
    await expect(
      canvas
        .getByText("Taking the books off the shelf")
        .closest("[role=status]"),
    ).toBeInTheDocument();
    // Each placeholder cover fills its own cell, not the whole grid stacked on its siblings.
    const covers = [
      ...canvasElement.querySelectorAll(".ld-covers .ld-skel--cover"),
    ];
    await expect(covers.length).toBeGreaterThan(1);
    for (const cover of covers) {
      const box = cover.getBoundingClientRect();
      const cell = found(
        cover.closest(".ld-covers-cell"),
        "the cover's cell",
      ).getBoundingClientRect();
      await expect(Math.round(box.left)).toBe(Math.round(cell.left));
      await expect(Math.round(box.top)).toBe(Math.round(cell.top));
      await expect(Math.round(box.width)).toBe(Math.round(cell.width));
      // A 2:3 plate, not one collapsed to a sliver.
      await expectPlate(box.width, box.height);
    }
  },
};

export const SortSaves: Story = {
  beforeEach({ msw }) {
    requests.length = 0;
    msw.use(libraryHandler(aWireLibrary(5), 3, { requests }));
  },
  play: async ({ canvas, userEvent }) => {
    await canvas.findAllByRole("link", { name: /^Open details for/ });

    await userEvent.selectOptions(
      canvas.getByRole("combobox", { name: "Sort by" }),
      "Author",
    );

    await waitFor(() => {
      const last = requests.at(-1);
      expect(last?.get("sort")).toBe("author");
      expect(last?.get("dir")).toBe("asc");
    });
    await expect(localStorage.getItem(PREFS_KEY)).toContain(
      '"sort_key":"author"',
    );

    await userEvent.click(
      canvas.getByRole("button", { name: "Sort direction: ascending" }),
    );

    await waitFor(() => expect(requests.at(-1)?.get("dir")).toBe("desc"));
    await expect(
      canvas.getByRole("button", { name: "Sort direction: descending" }),
    ).toBeInTheDocument();
    await expect(localStorage.getItem(PREFS_KEY)).toContain(
      '"sort_dir":"desc"',
    );
  },
};

export const SortRestores: Story = {
  beforeEach({ msw }) {
    requests.length = 0;
    localStorage.setItem("omnibus.view_prefs.last_library", LIBRARY_PATH);
    localStorage.setItem(
      PREFS_KEY,
      '{"view_mode":"grid","sort_key":"author","sort_dir":"desc"}',
    );
    msw.use(libraryHandler(aWireLibrary(5), 3, { requests }));
  },
  play: async ({ canvas }) => {
    await canvas.findAllByRole("link", { name: /^Open details for/ });

    await expect(requests[0]?.get("sort")).toBe("author");
    await expect(requests[0]?.get("dir")).toBe("desc");
    await expect(
      canvas.getByRole("combobox", { name: "Sort by" }),
    ).toHaveDisplayValue("Author");
  },
};

const TABLE_BOOKS = aWireLibrary(150).map((book, i) =>
  i === 0
    ? {
        ...book,
        subjects: ["space opera"],
        genres: ["Science Fiction"],
        language: "en",
        has_physical: true,
      }
    : book,
);

export const TableView: Story = {
  beforeEach({ msw }) {
    requests.length = 0;
    msw.use(libraryHandler(TABLE_BOOKS, 30, { requests }));
  },
  play: async ({ canvas, userEvent }) => {
    await canvas.findAllByRole("link", { name: /^Open details for/ });

    await userEvent.click(canvas.getByRole("button", { name: "Table" }));

    const row = (await canvas.findAllByRole("row"))[1];
    await expect(row).toHaveTextContent("Aurora Station #1");
    await expect(row).toHaveTextContent("space opera");
    await expect(row).toHaveTextContent("Science Fiction");
    await expect(row).toHaveTextContent("Mar 1st, 2021");
    // The added instant is noon UTC, so the local day depends on the zone.
    await expect(row).toHaveTextContent(/Aug (1st|2nd), 2026|Jul 31st, 2026/);
    await expect(row).toHaveTextContent("CBZ");
    await expect(row).toHaveTextContent("PHYS");
    await expect(
      canvas.queryByRole("combobox", { name: "Sort by" }),
    ).not.toBeInTheDocument();
    await expect(localStorage.getItem(PREFS_KEY)).toContain(
      '"view_mode":"table"',
    );

    const title = canvas.getByRole("columnheader", { name: /^Title/ });
    await expect(title).toHaveAttribute("aria-sort", "ascending");
    await userEvent.click(within(title).getByRole("button"));
    await waitFor(() => expect(requests.at(-1)?.get("dir")).toBe("desc"));
    await expect(
      await canvas.findByRole("columnheader", { name: /^Title/ }),
    ).toHaveAttribute("aria-sort", "descending");

    await userEvent.click(
      await canvas.findByRole("button", { name: "Last Updated" }),
    );
    await waitFor(() => {
      expect(requests.at(-1)?.get("sort")).toBe("last_updated");
      expect(requests.at(-1)?.get("dir")).toBe("desc");
    });
    await expect(
      await canvas.findByRole("columnheader", { name: /^Last Updated/ }),
    ).toHaveAttribute("aria-sort", "descending");
    await expect(
      canvas.getByRole("columnheader", { name: /^Title/ }),
    ).toHaveAttribute("aria-sort", "none");
  },
};

export const TableRestores: Story = {
  beforeEach({ msw }) {
    seedTable();
    msw.use(libraryHandler(TABLE_BOOKS, 30));
  },
  play: async ({ canvas }) => {
    await expect(await canvas.findByRole("table")).toBeInTheDocument();
    await expect(canvas.getByRole("button", { name: "Table" })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
  },
};

export const TablePaging: Story = {
  beforeEach({ msw }) {
    seedTable();
    msw.use(libraryHandler(TABLE_BOOKS, 60));
  },
  play: async ({ canvas, userEvent }) => {
    const rows = () =>
      canvas.queryAllByRole("link", { name: /^Open details for/ });
    await waitFor(() => expect(rows()).toHaveLength(60));

    await userEvent.click(canvas.getByRole("button", { name: "Load more" }));
    await waitFor(() => expect(rows()).toHaveLength(120), { timeout: 5000 });

    // The observer takes the last page as the button nears the viewport.
    (await canvas.findByRole("button", { name: "Load more" })).scrollIntoView();
    await waitFor(() => expect(rows()).toHaveLength(150), { timeout: 5000 });
    await expect(
      canvas.queryByRole("button", { name: "Load more" }),
    ).not.toBeInTheDocument();
  },
};

export const TableLoading: Story = {
  beforeEach({ msw }) {
    seedTable();
    msw.use(hanging("/api/ebooks"));
  },
  play: async ({ canvas, canvasElement }) => {
    // The toast's live region is a status too, so the loader is found by its words.
    await expect(
      canvas
        .getByText("Taking the books off the shelf")
        .closest("[role=status]"),
    ).toBeInTheDocument();
    await expect(canvasElement.querySelector(".ld-rows")).not.toBeNull();
  },
};

const ADA_FILTER =
  '[{"field":"author","mode":"include","values":["Ada Lovelace"]}]';

// Half the books are Ada Lovelace's, the other half Sora Inkwell's.
const BY_TWO_AUTHORS = aWireLibrary(6).map((book, i) => ({
  ...book,
  creators: [
    {
      name: i % 2 ? "Ada Lovelace" : "Sora Inkwell",
      role: null,
      file_as: null,
      id: 2 + (i % 2),
    },
  ],
}));

const AUTHOR_OPTIONS = filterOptionHandlers({
  authors: [
    { id: 2, name: "Sora Inkwell", book_count: 3 },
    { id: 3, name: "Ada Lovelace", book_count: 3 },
    { id: 4, name: "Nobody", book_count: 0 },
  ],
});

// Opens the browse list under an author filter saved by an earlier visit.
function seedAdaFilter() {
  localStorage.setItem("omnibus.view_prefs.last_library", LIBRARY_PATH);
  localStorage.setItem(
    PREFS_KEY,
    `{"view_mode":"grid","sort_key":"title","sort_dir":"asc","filters":{"clauses":${ADA_FILTER}}}`,
  );
}

const tiles = (canvas: ReturnType<typeof within>) =>
  canvas.queryAllByRole("link", { name: /^Open details for/ });

export const Filtered: Story = {
  beforeEach({ msw }) {
    requests.length = 0;
    msw.use(
      libraryHandler(BY_TWO_AUTHORS, 10, { requests }),
      ...AUTHOR_OPTIONS,
    );
  },
  play: async ({ canvas, userEvent }) => {
    await waitFor(() => expect(tiles(canvas)).toHaveLength(6));
    await expect(canvas.queryByText(/^\d+ books?$/)).not.toBeInTheDocument();

    await userEvent.click(canvas.getByRole("button", { name: "Author" }));
    await userEvent.click(
      await canvas.findByRole("checkbox", { name: "Ada Lovelace" }),
    );
    await userEvent.click(canvas.getByRole("button", { name: "Apply (1)" }));

    await waitFor(() => expect(tiles(canvas)).toHaveLength(3));
    await expect(requests.at(-1)?.get("filter")).toBe(ADA_FILTER);
    await expect(await canvas.findByText("3 books")).toBeInTheDocument();
    await expect(localStorage.getItem(PREFS_KEY)).toContain('"Ada Lovelace"');
  },
};

function StateProbe() {
  return <p data-testid="state">{JSON.stringify(useLocation().state)}</p>;
}

export const OpensFilteredToTheAuthorAnotherPageSent: Story = {
  parameters: { path: "/start" },
  beforeEach({ msw }) {
    requests.length = 0;
    msw.use(
      libraryHandler(BY_TWO_AUTHORS, 10, { requests }),
      ...AUTHOR_OPTIONS,
    );
  },
  render: () => (
    <Routes>
      <Route
        path="/start"
        element={
          <Navigate
            to="/"
            replace
            state={{
              clauses: [
                { field: "author", mode: "include", values: ["Ada Lovelace"] },
              ],
            }}
          />
        }
      />
      <Route
        path="/"
        element={
          <>
            <Library />
            <StateProbe />
          </>
        }
      />
    </Routes>
  ),
  play: async ({ canvas }) => {
    await waitFor(() => expect(tiles(canvas)).toHaveLength(3));

    await expect(requests[0]?.get("filter")).toBe(ADA_FILTER);
    await waitFor(() =>
      expect(localStorage.getItem(PREFS_KEY)).toContain('"Ada Lovelace"'),
    );
    await waitFor(() =>
      expect(canvas.getByTestId("state")).toHaveTextContent(/^null$/),
    );
  },
};

export const HandoffIntoFreshLibraryOpensGrid: Story = {
  parameters: { path: "/start" },
  beforeEach({ msw }) {
    localStorage.setItem("omnibus.view_prefs.last_library", "/elsewhere");
    localStorage.setItem(ELSEWHERE_KEY, TABLE_PREFS);
    msw.use(libraryHandler(BY_TWO_AUTHORS, 10), ...AUTHOR_OPTIONS);
  },
  render: () => (
    <Routes>
      <Route
        path="/start"
        element={
          <Navigate
            to="/"
            replace
            state={{
              clauses: [
                { field: "author", mode: "include", values: ["Ada Lovelace"] },
              ],
            }}
          />
        }
      />
      <Route path="/" element={<Library />} />
    </Routes>
  ),
  play: async ({ canvas }) => {
    await waitFor(() => expect(tiles(canvas)).toHaveLength(3));
    await expect(canvas.queryByRole("table")).not.toBeInTheDocument();
    await waitFor(() => {
      const saved = localStorage.getItem(PREFS_KEY);
      expect(saved).toContain('"view_mode":"grid"');
      expect(saved).toContain('"Ada Lovelace"');
    });
  },
};

export const FilteredToNothing: Story = {
  beforeEach({ msw }) {
    msw.use(libraryHandler(BY_TWO_AUTHORS, 10), ...AUTHOR_OPTIONS);
  },
  play: async ({ canvas, userEvent }) => {
    await waitFor(() => expect(tiles(canvas)).toHaveLength(6));
    await userEvent.click(canvas.getByRole("button", { name: "Author" }));
    await userEvent.click(
      await canvas.findByRole("checkbox", { name: "Nobody" }),
    );
    await userEvent.click(canvas.getByRole("button", { name: "Apply (1)" }));

    await expect(
      await canvas.findByText("No books match these filters."),
    ).toBeInTheDocument();
    await expect(await canvas.findByText("0 books")).toBeInTheDocument();
    await expect(
      canvas.queryByText("No ebooks found."),
    ).not.toBeInTheDocument();

    await userEvent.click(
      canvas.getByRole("button", { name: "Clear filters" }),
    );

    await waitFor(() => expect(tiles(canvas)).toHaveLength(6));
    await expect(localStorage.getItem(PREFS_KEY)).toContain(
      '"filters":{"clauses":[]}',
    );
  },
};

export const FilteredCounting: Story = {
  beforeEach({ msw }) {
    seedAdaFilter();
    const gate = holdRequests();
    // Holds the request, then lets the fixture handler answer it.
    msw.use(
      http.get("/api/ebooks", async () => {
        await gate;
      }),
      libraryHandler(BY_TWO_AUTHORS, 10),
    );
  },
  play: async ({ canvas }) => {
    await expect(await canvas.findByText("counting")).toBeInTheDocument();
    await expect(canvas.queryByText("0 books")).not.toBeInTheDocument();

    release();

    await expect(await canvas.findByText("3 books")).toBeInTheDocument();
    await expect(canvas.queryByText("counting")).not.toBeInTheDocument();
  },
};

export const FilterRestores: Story = {
  beforeEach({ msw }) {
    seedAdaFilter();
    requests.length = 0;
    msw.use(libraryHandler(BY_TWO_AUTHORS, 10, { requests }));
  },
  play: async ({ canvas }) => {
    await waitFor(() => expect(tiles(canvas)).toHaveLength(3));

    await expect(requests[0]?.get("filter")).toBe(ADA_FILTER);
    await expect(
      canvas.getByRole("button", { name: /^Author/ }),
    ).toHaveTextContent("AuthorAda Lovelace");
    await expect(
      canvas.getByRole("button", { name: "Clear all" }),
    ).toBeInTheDocument();
    await expect(
      canvas.getByRole("button", { name: "Save as shelf" }),
    ).toBeEnabled();
  },
};

export const FilterFailing: Story = {
  beforeEach({ msw }) {
    seedAdaFilter();
    msw.use(failing("get", "/api/ebooks", 500));
  },
  play: async ({ canvas }) => {
    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "Couldn't load the library",
    );
    await expect(canvas.queryByText("counting")).not.toBeInTheDocument();
  },
};

export const HiddenFormats: Story = {
  parameters: {
    user: { ...WIRE_ADA, hidden_formats: ["mp3", "m4b"] },
  },
  beforeEach({ msw }) {
    requests.length = 0;
    const audio = aWireLibrary(6).map((book, i) =>
      i % 3 === 0 ? { ...book, formats: ["MP3"] } : book,
    );
    msw.use(libraryHandler(audio, 10, { requests }));
  },
  play: async ({ canvas }) => {
    await waitFor(() => expect(tiles(canvas)).toHaveLength(4));

    await expect(requests[0]?.get("exclude_formats")).toBe("m4b,mp3");
    await expect(canvas.getByText("2 hidden")).toBeInTheDocument();
    const link = canvas.getByRole("link", { name: /^Hidden: M4B, MP3/ });
    await expect(link).toHaveAttribute("href", "/settings?section=preferences");
    await expect(link).toHaveTextContent(
      "Hidden: M4B, MP3. Change in Settings",
    );
  },
};

const SHELF_KEY = "omnibus.landing_shelf";
const WINTER = '{"kind":"shelf","id":3}';

const FIRST_COVER = uuidOf(1);

// Winter reads is hand-picked and summarises five books though it holds two.
// The row carries only favorites: Bo's secrets and Unstarred are not, the
// empty shelf is.
const SHELF_LIST = [
  aWireShelf({ id: 3, book_count: 5, cover_uuids: [FIRST_COVER] }),
  aWireShelf({
    id: 5,
    kind: "smart",
    name: "Space Operas",
    visibility: "public",
    book_count: 12,
  }),
  aWireShelf({
    id: 7,
    name: "Book club",
    visibility: "public",
    owner_user_id: 2,
    owner_username: "bo",
    book_count: 3,
  }),
  aWireShelf({
    id: 8,
    name: "Bo's secrets",
    owner_user_id: 2,
    owner_username: "bo",
    favorite: false,
  }),
  aWireShelf({ id: 9, name: "Empty shelf", book_count: 0 }),
  aWireShelf({ id: 10, name: "Unstarred", favorite: false }),
];
const SHELVES = shelvesHandler(SHELF_LIST);

const SHELF_MEMBERS = BY_TWO_AUTHORS.slice(0, 4);

const shelfRequests: URLSearchParams[] = [];

export const Shelves: Story = {
  beforeEach({ msw }) {
    msw.use(libraryHandler(aWireLibrary(6), 10), SHELVES);
  },
  play: async ({ canvas }) => {
    const all = await canvas.findByRole("button", {
      name: "All Books, 6 books",
    });
    await expect(all).toHaveAttribute("aria-pressed", "true");
    await expect(
      await canvas.findByRole("button", { name: "Winter reads, 5 books" }),
    ).toHaveAttribute("aria-pressed", "false");
    await expect(
      canvas.getByRole("button", {
        name: "Smart shelf Space Operas, 12 books · Public",
      }),
    ).toBeInTheDocument();
    await expect(
      canvas.getByRole("button", {
        name: "Book club, 3 books · Public · by bo",
      }),
    ).toHaveTextContent("3 · bo");
    // A favorite shows even when empty; a shelf that isn't one stays off.
    await expect(
      canvas.getByRole("button", { name: /^Empty shelf, / }),
    ).toBeInTheDocument();
    await expect(canvas.queryByText("Bo's secrets")).not.toBeInTheDocument();
    await expect(canvas.queryByText("Unstarred")).not.toBeInTheDocument();

    const region = canvas.getByRole("region", { name: "Shelves" });
    await expect(
      within(region).getByRole("link", { name: "All shelves" }),
    ).toHaveAttribute("href", "/shelves");
    await expect(
      within(region).getByRole("button", { name: "Earlier shelves" }),
    ).toHaveAttribute("tabindex", "-1");
    await expect(
      within(region).getByRole("button", { name: "More shelves" }),
    ).toHaveAttribute("tabindex", "-1");
  },
};

export const ShelfLens: Story = {
  parameters: { user: { ...WIRE_ADA, hidden_formats: ["mp3"] } },
  beforeEach({ msw }) {
    shelfRequests.length = 0;
    msw.use(
      libraryHandler(aWireLibrary(6), 10),
      SHELVES,
      shelfPageHandler({ 3: SHELF_MEMBERS }, { requests: shelfRequests }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await waitFor(() => expect(tiles(canvas)).toHaveLength(6));
    await expect(
      canvas.getByRole("link", { name: /^Hidden: MP3/ }),
    ).toBeInTheDocument();

    await expect(
      canvas.getByRole("button", { name: "Stack series" }),
    ).toBeInTheDocument();

    await userEvent.click(
      await canvas.findByRole("button", { name: "Winter reads, 5 books" }),
    );

    await waitFor(() => expect(tiles(canvas)).toHaveLength(4));
    await expect(shelfRequests.at(-1)?.get("sort")).toBe("title");
    await expect(shelfRequests.at(-1)?.get("dir")).toBe("asc");
    await expect(shelfRequests.at(-1)?.has("exclude_formats")).toBe(false);
    // A shelf is never stacked, so the switch has nothing to do here.
    await expect(
      canvas.queryByRole("button", { name: "Stack series" }),
    ).not.toBeInTheDocument();
    // The loaded member list outranks the summary's count.
    await expect(
      canvas.getByRole("button", { name: "Winter reads, 4 books" }),
    ).toHaveAttribute("aria-pressed", "true");
    await expect(
      canvas.queryByRole("button", { name: "Load more" }),
    ).not.toBeInTheDocument();
    await expect(
      canvas.queryByRole("link", { name: /^Hidden:/ }),
    ).not.toBeInTheDocument();
  },
};

export const ShelfLensFiltered: Story = {
  beforeEach({ msw }) {
    seedAdaFilter();
    localStorage.setItem(SHELF_KEY, WINTER);
    shelfRequests.length = 0;
    msw.use(
      libraryHandler(BY_TWO_AUTHORS, 10),
      SHELVES,
      shelfPageHandler({ 3: SHELF_MEMBERS }, { requests: shelfRequests }),
    );
  },
  play: async ({ canvas }) => {
    await waitFor(() => expect(tiles(canvas)).toHaveLength(2));
    await expect(shelfRequests[0]?.get("filter")).toBe(ADA_FILTER);
    await expect(await canvas.findByText("2 books")).toBeInTheDocument();
    // The summary counts the whole shelf, so under a filter it stays put.
    await expect(
      canvas.getByRole("button", { name: "Winter reads, 5 books" }),
    ).toBeInTheDocument();
    // A saved shelf would hold the filtered library, not this shelf's members.
    await expect(
      canvas.queryByRole("button", { name: "Save as shelf" }),
    ).not.toBeInTheDocument();
  },
};

export const ShelfEmpty: Story = {
  beforeEach({ msw }) {
    msw.use(
      libraryHandler(aWireLibrary(6), 10),
      SHELVES,
      shelfPageHandler({ 3: [] }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Winter reads, 5 books" }),
    );

    await expect(
      await canvas.findByText("No books in this shelf."),
    ).toBeInTheDocument();
    await expect(
      canvas.queryByText("No ebooks found."),
    ).not.toBeInTheDocument();
  },
};

export const ShelfFailing: Story = {
  beforeEach({ msw }) {
    msw.use(
      libraryHandler(aWireLibrary(6), 10),
      SHELVES,
      failing("get", "/api/shelves/3/page", 500),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Winter reads, 5 books" }),
    );

    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "Couldn't load the library",
    );
  },
};

export const ShelvesLoading: Story = {
  beforeEach({ msw }) {
    msw.use(hanging("/api/ebooks"), hanging("/api/shelves"));
  },
  play: async ({ canvas, canvasElement }) => {
    await expect(
      canvas.getByRole("button", { name: "All Books, Your whole library" }),
    ).toBeInTheDocument();
    const pending = canvasElement.querySelectorAll(".lmq-shent-pending");
    await expect(pending).toHaveLength(3);
    await expect(pending[0]).toHaveAttribute("aria-hidden", "true");
  },
};

// Whether the shelves list answers; ShelvesFailing brings it back before its retry.
let shelvesUp = false;

/** A failed list says so in the row, unlike a reader with no favorites, and its retry fills the row. */
export const ShelvesFailing: Story = {
  beforeEach({ msw }) {
    shelvesUp = false;
    msw.use(
      libraryHandler(aWireLibrary(6), 10),
      http.get("/api/shelves", () =>
        shelvesUp
          ? HttpResponse.json(SHELF_LIST)
          : new HttpResponse("failed with 500", { status: 500 }),
      ),
    );
  },
  play: async ({ canvas, canvasElement, userEvent }) => {
    const retry = await canvas.findByRole("button", {
      name: "Your favorite shelves didn’t load. Try again",
    });
    await expect(
      canvasElement.querySelectorAll(".lmq-shent-pending"),
    ).toHaveLength(0);
    await expect(
      canvas.getByRole("button", { name: "All Books, 6 books" }),
    ).toBeInTheDocument();
    await expect(
      canvas.queryByRole("button", { name: /^Winter reads/ }),
    ).not.toBeInTheDocument();

    shelvesUp = true;
    await userEvent.click(retry);

    await expect(
      await canvas.findByRole("button", { name: "Winter reads, 5 books" }),
    ).toBeInTheDocument();
    await expect(
      canvas.queryByTestId("gallery-shelves-retry"),
    ).not.toBeInTheDocument();
  },
};

export const NoFavorites: Story = {
  beforeEach({ msw }) {
    msw.use(
      libraryHandler(aWireLibrary(6), 10),
      shelvesHandler([
        aWireShelf({ id: 1, name: "Someday", favorite: false }),
        aWireShelf({
          id: 2,
          kind: "smart",
          name: "Nothing yet",
          favorite: false,
        }),
      ]),
    );
  },
  play: async ({ canvas }) => {
    const region = await canvas.findByRole("region", { name: "Shelves" });
    const row = region.querySelector<HTMLElement>("#lmq-shelf-row");
    if (!row) throw new Error("the shelf row is missing");
    // Wait out the loading plates, so the row is judged against a list that loaded.
    await waitFor(() =>
      expect(row.querySelector(".lmq-shent-pending")).toBeNull(),
    );
    await expect(
      within(row)
        .getAllByRole("button")
        .map((b) => b.getAttribute("aria-label")),
    ).toEqual(["All Books, 6 books"]);
  },
};

export const ShelfPickPersists: Story = {
  beforeEach({ msw }) {
    msw.use(
      libraryHandler(aWireLibrary(6), 10),
      SHELVES,
      shelfPageHandler({ 3: SHELF_MEMBERS }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Winter reads, 5 books" }),
    );
    await expect(localStorage.getItem(SHELF_KEY)).toBe(WINTER);

    await userEvent.click(canvas.getByRole("button", { name: /^All Books/ }));
    await expect(localStorage.getItem(SHELF_KEY)).toBe('{"kind":"all"}');
  },
};

export const StaleShelfSnapsBack: Story = {
  beforeEach({ msw }) {
    localStorage.setItem(SHELF_KEY, '{"kind":"shelf","id":99}');
    msw.use(libraryHandler(aWireLibrary(6), 10), SHELVES, shelfPageHandler({}));
  },
  play: async ({ canvas }) => {
    await waitFor(() =>
      expect(localStorage.getItem(SHELF_KEY)).toBe('{"kind":"all"}'),
    );
    await expect(
      await canvas.findByRole("button", { name: /^All Books/ }),
    ).toHaveAttribute("aria-pressed", "true");
  },
};

export const ManualShelfSortLocked: Story = {
  beforeEach({ msw }) {
    msw.use(
      libraryHandler(aWireLibrary(6), 10),
      SHELVES,
      shelfPageHandler({ 3: SHELF_MEMBERS, 5: SHELF_MEMBERS }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Winter reads, 5 books" }),
    );

    await expect(await canvas.findByText("shelf order")).toBeInTheDocument();
    await expect(
      canvas.getByRole("combobox", { name: "Sort by" }),
    ).toBeDisabled();
    await expect(
      canvas.getByRole("button", { name: /^Sort direction/ }),
    ).toBeDisabled();

    await userEvent.click(canvas.getByRole("button", { name: "Table" }));

    await canvas.findByRole("columnheader", { name: /^Title/ });
    await expect(await canvas.findByText("shelf order")).toBeInTheDocument();
    for (const header of await canvas.findAllByRole("columnheader", {
      name: /^(Title|Author|Series|Last Updated|Added)/,
    })) {
      await expect(header).toHaveAttribute("aria-sort", "none");
      await expect(within(header).getByRole("button")).toBeDisabled();
    }

    // A smart shelf orders itself by the sort the reader picks.
    await userEvent.click(
      canvas.getByRole("button", { name: /^Smart shelf Space Operas/ }),
    );
    await waitFor(() =>
      expect(canvas.queryByText("shelf order")).not.toBeInTheDocument(),
    );
    await waitFor(
      () =>
        expect(
          canvas.getByRole("columnheader", { name: /^Title/ }),
        ).toHaveAttribute("aria-sort", "ascending"),
      { timeout: 5000 },
    );
  },
};

const volume = (series: string, n: number, index: number) =>
  aWireBook({
    id: n,
    title: `${series}, Vol. ${index}`,
    series,
    series_index: String(index),
    unique_identifier: uuidOf(n),
  });

// Two series and a standalone, in the order the server lists them before folding.
const STACK_BOOKS = [
  volume("Saga", 101, 1),
  volume("Saga", 102, 2),
  volume("Saga", 103, 3),
  volume("Duo", 201, 1),
  volume("Duo", 202, 2),
  aWireBook({
    id: 301,
    title: "Standalone",
    series: null,
    series_index: null,
    unique_identifier: uuidOf(301),
  }),
];

// Saga's first volume is finished and its second is 40% read.
const STACKS = [
  aWireStack({
    lead_uuid: uuidOf(101),
    members: STACK_BOOKS.slice(0, 3),
    states: [
      { uuid: uuidOf(101), started: true, finished: true },
      { uuid: uuidOf(102), started: true, percent: 40 },
    ],
  }),
  aWireStack({
    lead_uuid: uuidOf(201),
    name: "Duo",
    series_id: 8,
    members: STACK_BOOKS.slice(3, 5),
  }),
];

const STACKED_USER = { ...WIRE_ADA, stack_series: true };

export const StackedSeries: Story = {
  parameters: { user: STACKED_USER },
  beforeEach({ msw }) {
    requests.length = 0;
    msw.use(libraryHandler(STACK_BOOKS, 10, { requests, stacks: STACKS }));
  },
  play: async ({ canvas, userEvent }) => {
    const saga = await canvas.findByRole("button", { name: "Saga, 3 books" });
    await expect(saga).toHaveAttribute("aria-expanded", "false");
    await expect(saga).toHaveTextContent("3 books · Sora Inkwell");
    // The fan paints past the tile, so a stack is never contained.
    await expect(getComputedStyle(saga).contentVisibility).toBe("visible");
    await expect(
      canvas.getByRole("button", { name: "Duo, 2 books" }),
    ).toBeInTheDocument();
    // The stacks stand in for their leads; only the standalone keeps a tile.
    await expect(tiles(canvas)).toHaveLength(1);
    await expect(requests[0]?.get("stack_series")).toBe("true");

    const fills = [...saga.querySelectorAll<HTMLElement>(".ss-segs b")].map(
      (fill) => fill.style.width,
    );
    await expect(fills).toEqual(["100%", "40%", "0%"]);
    // The volume in progress fans in front.
    await expect(saga.querySelector(".ss-leaf img")).toHaveAttribute(
      "alt",
      "Cover of Saga, Vol. 2",
    );

    await userEvent.click(canvas.getByRole("button", { name: "Table" }));

    await waitFor(() => expect(tiles(canvas)).toHaveLength(6));
    await expect(requests.at(-1)?.has("stack_series")).toBe(false);
  },
};

export const DealOutAndFold: Story = {
  parameters: { user: STACKED_USER },
  beforeEach({ msw }) {
    msw.use(libraryHandler(STACK_BOOKS, 10, { stacks: STACKS }));
  },
  play: async ({ canvas, userEvent }) => {
    // The first deal-out is by keyboard, as a tile is a button.
    const saga = await canvas.findByRole("button", { name: "Saga, 3 books" });
    saga.focus();
    await userEvent.keyboard("{Enter}");

    const fold = await canvas.findByRole("button", { name: /^Fold up/ });
    await waitFor(() => expect(fold).toHaveFocus());
    await expect(
      canvas.getByRole("heading", { level: 3, name: "Saga" }),
    ).toBeInTheDocument();
    await expect(canvas.getByText(/^3 in your library/)).toBeInTheDocument();
    await expect(
      canvas.getByRole("link", { name: "Series page →" }),
    ).toHaveAttribute("href", "/series/7");
    await expect(canvas.getByText("Vol. 1 · read")).toBeInTheDocument();
    await expect(canvas.getByText("Vol. 2")).toBeInTheDocument();
    await expect(canvas.getByText("Vol. 3")).toBeInTheDocument();
    await expect(
      canvas.queryByRole("button", { name: "Saga, 3 books" }),
    ).not.toBeInTheDocument();

    // One run at a time: dealing out Duo folds Saga.
    await userEvent.click(canvas.getByRole("button", { name: "Duo, 2 books" }));
    await expect(
      await canvas.findByRole("heading", { level: 3, name: "Duo" }),
    ).toBeInTheDocument();
    await expect(
      canvas.getByRole("button", { name: "Saga, 3 books" }),
    ).toBeInTheDocument();

    await userEvent.keyboard("{Escape}");

    const duo = await canvas.findByRole("button", { name: "Duo, 2 books" });
    await waitFor(() => expect(duo).toHaveFocus());
    await expect(canvas.queryByRole("heading", { level: 3 })).toBeNull();

    // The Fold up button puts focus back on the tile it folded into.
    await userEvent.click(duo);
    await userEvent.click(
      await canvas.findByRole("button", { name: /^Fold up/ }),
    );
    const folded = await canvas.findByRole("button", { name: "Duo, 2 books" });
    await waitFor(() => expect(folded).toHaveFocus());
  },
};

export const StackToggle: Story = {
  beforeEach({ msw }) {
    requests.length = 0;
    msw.use(
      libraryHandler(STACK_BOOKS, 10, { requests, stacks: STACKS }),
      ...stackSeriesHandler({ bodies, gate: holdRequests() }),
    );
    bodies.length = 0;
  },
  play: async ({ canvas, userEvent }) => {
    await waitFor(() => expect(tiles(canvas)).toHaveLength(6));
    const toggle = canvas.getByRole("button", { name: "Stack series" });
    await expect(toggle).toHaveAttribute("aria-pressed", "false");

    toggle.focus();
    await userEvent.keyboard(" ");

    // The switch flips before the save answers, and stays put until it does.
    await waitFor(() => expect(toggle).toHaveAttribute("aria-pressed", "true"));
    await expect(toggle).toHaveAttribute("aria-disabled", "true");
    // Keyboard focus stays on the switch while it waits.
    await expect(document.activeElement).toBe(toggle);
    release();
    await waitFor(() =>
      expect(toggle).toHaveAttribute("aria-disabled", "false"),
    );
    await expect(toggle).toHaveAttribute("aria-pressed", "true");
    await expect(
      await canvas.findByRole("button", { name: "Saga, 3 books" }),
    ).toBeInTheDocument();
    await waitFor(() => expect(bodies).toEqual([{ enabled: true }]));
    await expect(requests.at(-1)?.get("stack_series")).toBe("true");

    await userEvent.click(toggle);

    await waitFor(() =>
      expect(toggle).toHaveAttribute("aria-pressed", "false"),
    );
    await waitFor(() => expect(tiles(canvas)).toHaveLength(6));
    await waitFor(() =>
      expect(bodies).toEqual([{ enabled: true }, { enabled: false }]),
    );

    await userEvent.click(canvas.getByRole("button", { name: "Table" }));

    await expect(
      canvas.queryByRole("button", { name: "Stack series" }),
    ).not.toBeInTheDocument();
  },
};

export const StackToggleFails: Story = {
  beforeEach({ msw }) {
    let saves = 0;
    msw.use(
      libraryHandler(STACK_BOOKS, 10, { stacks: STACKS }),
      // The first save is refused; the next is held, to show the message clearing.
      http.post("/api/account/stack-series", async () => {
        saves += 1;
        if (saves > 1) await delay("infinite");
        return new HttpResponse("failed with 500", { status: 500 });
      }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await waitFor(() => expect(tiles(canvas)).toHaveLength(6));
    const toggle = canvas.getByRole("button", { name: "Stack series" });

    await userEvent.click(toggle);

    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "Couldn't save Stack series. Try again.",
    );
    await expect(toggle).toHaveAttribute("aria-pressed", "false");
    await waitFor(() => expect(tiles(canvas)).toHaveLength(6));

    await userEvent.click(toggle);

    await waitFor(() =>
      expect(canvas.queryByRole("alert")).not.toBeInTheDocument(),
    );
  },
};

// Three open books: an ebook 42% read, an audiobook an hour into two at double speed, a synced one.
const AURORA = aWireResumePoint({ progress_percent: 42 });
const MARTIAN = {
  ...aWireResumePoint(
    {
      book_uuid: uuidOf(401),
      format: "audio",
      audio_position_seconds: 3600,
      total_duration_seconds: 7200,
      book_file_id: 7,
    },
    {
      id: 401,
      title: "The Martian",
      unique_identifier: uuidOf(401),
      formats: ["M4B"],
      accent: "oklch(0.6 0.1 200)",
    },
  ),
  audio_part: 3,
  playback_rate: 2,
};
const DUNE = {
  ...aWireResumePoint(
    { book_uuid: uuidOf(402), progress_percent: 10 },
    { id: 402, title: "Dune", unique_identifier: uuidOf(402) },
  ),
  linked: true,
};

const resumeRegion = (canvas: ReturnType<typeof within>) =>
  canvas.findByRole("region", { name: "Continue reading" });

function pageAccent(canvasElement: HTMLElement) {
  const root = canvasElement.querySelector("#lmq-root");
  if (!(root instanceof HTMLElement))
    throw new Error("the page root is missing");
  return root.style.getPropertyValue("--accent").trim();
}

export const ResumeStackShown: Story = {
  beforeEach({ msw }) {
    msw.use(
      libraryHandler(aWireLibrary(3), 10),
      recentProgressHandler([AURORA, MARTIAN, DUNE]),
    );
  },
  play: async ({ canvas, canvasElement }) => {
    const stack = within(await resumeRegion(canvas));

    const title = stack.getByRole("heading", {
      level: 2,
      name: "Aurora Station, Vol. 1",
    });
    await expect(title.closest("a")).toHaveAttribute(
      "href",
      "/books/ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0",
    );
    await expect(canvasElement.querySelector(".lmq-by")).toHaveTextContent(
      "Sora Inkwell · 42%",
    );
    const front = stack.getByRole("link", {
      name: "Continue reading: Aurora Station, Vol. 1",
    });
    await expect(front).toHaveAttribute(
      "href",
      "/read/ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0",
    );
    await expect(front).toHaveTextContent("resume · 42%");
    await expect(
      stack.getByRole("button", { name: "Bring The Martian forward" }),
    ).toBeInTheDocument();
    await expect(
      stack.getByRole("button", { name: "Bring Dune forward" }),
    ).toBeInTheDocument();
    await expect(pageAccent(canvasElement)).toBe("oklch(0.555 0.153 28.4)");
  },
};

const recent: Parameters<typeof recentProgressHandler>[0] = [];

export const BringForward: Story = {
  beforeEach({ msw }) {
    recent.splice(0, recent.length, AURORA, MARTIAN, DUNE);
    msw.use(libraryHandler(aWireLibrary(3), 10), recentProgressHandler(recent));
  },
  play: async ({ canvas, canvasElement, userEvent }) => {
    const stack = within(await resumeRegion(canvas));

    await userEvent.click(
      stack.getByRole("button", { name: "Bring The Martian forward" }),
    );

    await expect(
      stack.getByRole("heading", { level: 2, name: "The Martian" }),
    ).toBeInTheDocument();
    await expect(canvasElement.querySelector(".lmq-by")).toHaveTextContent(
      "Sora Inkwell · Pt. 3 · 50% · 30m left",
    );
    await expect(
      stack.getByRole("link", { name: "Continue listening: The Martian" }),
    ).toHaveAttribute("href", `/listen/${uuidOf(401)}?file_id=7`);
    await expect(
      stack.getByRole("button", {
        name: "Bring Aurora Station, Vol. 1 forward",
      }),
    ).toBeInTheDocument();
    await expect(pageAccent(canvasElement)).toBe("oklch(0.6 0.1 200)");

    await userEvent.click(
      stack.getByRole("button", { name: "Bring Dune forward" }),
    );

    await expect(
      stack.getByRole("link", { name: "Continue · synced: Dune" }),
    ).toBeInTheDocument();
    await expect(canvasElement.querySelector(".lmq-by")).toHaveTextContent(
      "synced",
    );

    // The feed reorders on a refetch, yet the book brought forward stays the lead.
    recent.reverse();
    await storyClient().invalidateQueries({ queryKey: ["progress", "recent"] });
    await expect(
      within(await resumeRegion(canvas)).getByRole("heading", {
        level: 2,
        name: "Dune",
      }),
    ).toBeInTheDocument();
  },
};

export const ResumeStackPending: Story = {
  beforeEach({ msw }) {
    msw.use(
      libraryHandler(aWireLibrary(3), 10),
      hanging("/api/progress/recent"),
    );
  },
  play: async ({ canvas, canvasElement }) => {
    const pending = canvasElement.querySelector(".lmq-stack-pending");
    await expect(pending).toHaveAttribute("aria-hidden", "true");
    await expect(
      canvas.queryByRole("region", { name: "Continue reading" }),
    ).not.toBeInTheDocument();
    // Each fan card holds a cover of real height, inside its own card.
    const cards = [
      ...canvasElement.querySelectorAll<HTMLElement>(".lmq-fcard-pending"),
    ];
    await expect(cards).toHaveLength(3);
    for (const card of cards) {
      const cover = found(
        card.querySelector<HTMLElement>(".ld-skel--cover"),
        "the fan card's placeholder cover",
      );
      const box = cover.getBoundingClientRect();
      const frame = card.getBoundingClientRect();
      await expect(box.height).toBeGreaterThan(0);
      await expect(Math.round(box.left)).toBeGreaterThanOrEqual(
        Math.floor(frame.left),
      );
      await expect(Math.round(box.top)).toBeGreaterThanOrEqual(
        Math.floor(frame.top),
      );
      await expect(Math.round(box.right)).toBeLessThanOrEqual(
        Math.ceil(frame.right),
      );
      await expect(Math.round(box.bottom)).toBeLessThanOrEqual(
        Math.ceil(frame.bottom),
      );
      // Layout sizes, since the rotated cards' client rects are hulls: a 2:3 plate the card's width.
      await expect(cover.offsetWidth).toBe(card.offsetWidth);
      await expectPlate(cover.offsetWidth, cover.offsetHeight);
    }
  },
};

export const NothingToResume: Story = {
  beforeEach({ msw }) {
    msw.use(libraryHandler(aWireLibrary(3), 10), recentProgressHandler([]));
  },
  play: async ({ canvas, canvasElement }) => {
    await waitFor(() =>
      expect(canvasElement.querySelector(".lmq-stack-pending")).toBeNull(),
    );
    await expect(
      canvas.queryByRole("region", { name: "Continue reading" }),
    ).not.toBeInTheDocument();
  },
};

export const ResumeFailing: Story = {
  beforeEach({ msw }) {
    msw.use(
      libraryHandler(aWireLibrary(3), 10),
      failing("get", "/api/progress/recent", 500),
    );
  },
  play: async ({ canvas, canvasElement }) => {
    await waitFor(() =>
      expect(canvasElement.querySelector(".lmq-stack-pending")).toBeNull(),
    );
    await expect(
      canvas.queryByRole("region", { name: "Continue reading" }),
    ).not.toBeInTheDocument();
    await expect(canvas.queryByRole("alert")).not.toBeInTheDocument();
  },
};

export const ScrolledPastStack: Story = {
  beforeEach({ msw }) {
    msw.use(
      libraryHandler(aWireLibrary(60), 60),
      recentProgressHandler([AURORA]),
    );
  },
  play: async ({ canvas, canvasElement }) => {
    await canvas.findAllByRole("link", { name: /^Open details for/ });
    const root = canvasElement.querySelector("#lmq-root");
    await expect(root).not.toHaveClass("lmq--past");
    // The ribbon is offscreen and transparent, so Tab must not reach its button.
    const resume = await canvas.findByRole("button", { name: /^Resume/ });
    await expect(resume.closest("[inert]")).not.toBeNull();

    window.scrollTo(0, 600);
    await waitFor(() => expect(root).toHaveClass("lmq--past"));
    await waitFor(() => expect(resume.closest("[inert]")).toBeNull());

    window.scrollTo(0, 0);
    await waitFor(() => expect(root).not.toHaveClass("lmq--past"));
  },
};

const AURORA_1 = uuidOf(1);
const AURORA_2 = uuidOf(2);

// Fresh per story: the bulk handler edits these in place.
const bulkBooks = () =>
  aWireLibrary(3).map((book, i) => ({
    ...book,
    subjects: [["space opera", "cozy"], ["cozy", "found family"], []][i] ?? [],
  }));

const BULK_OPTIONS = filterOptionHandlers({
  tags: [
    { name: "space opera", count: 2 },
    { name: "cozy", count: 2 },
  ],
});

const saved: BulkOverridesRequest[] = [];

type Play = Pick<
  Parameters<NonNullable<Story["play"]>>[0],
  "canvas" | "userEvent"
>;

// Table view with the first two rows checked.
async function selectTwo({ canvas, userEvent }: Play) {
  await userEvent.click(
    await canvas.findByRole("checkbox", {
      name: "Select Aurora Station, Vol. 1",
    }),
  );
  await userEvent.click(
    canvas.getByRole("checkbox", { name: "Select Aurora Station, Vol. 2" }),
  );
}

// Those two rows checked and the bar's button pressed: the dialog it opens.
async function openFromBar(play: Play, button: string, dialog: string) {
  await selectTwo(play);
  await play.userEvent.click(play.canvas.getByRole("button", { name: button }));
  return within(play.canvas.getByRole("dialog", { name: dialog }));
}

const openBulkEdit = (play: Play) =>
  openFromBar(play, "Edit", "Bulk edit 2 books");

const openShelfPicker = (play: Play) =>
  openFromBar(play, "Add to shelf", "Add 2 books to a shelf");

// What a chip input offers: the values of its datalist.
function suggestions(field: HTMLElement) {
  return field instanceof HTMLInputElement
    ? [...(field.list?.options ?? [])].map((option) => option.value)
    : [];
}

export const BulkSelect: Story = {
  beforeEach({ msw }) {
    seedTable();
    msw.use(libraryHandler(aWireLibrary(150), 60));
  },
  play: async ({ canvas, userEvent }) => {
    const all = await canvas.findByRole("checkbox", {
      name: "Select all books",
    });
    await expect(canvas.queryByText(/selected$/)).not.toBeInTheDocument();

    await userEvent.click(
      canvas.getByRole("checkbox", { name: "Select Aurora Station, Vol. 1" }),
    );
    await expect(canvas.getByText("1 book selected")).toBeInTheDocument();

    // Select all takes the 60 rows page 1 shows, not the 90 behind them.
    await userEvent.click(all);
    await expect(canvas.getByText("60 books selected")).toBeInTheDocument();
    await expect(all).toBeChecked();
    await userEvent.click(all);
    await expect(canvas.queryByText(/selected$/)).not.toBeInTheDocument();

    await userEvent.click(all);
    await userEvent.click(
      canvas.getByRole("button", { name: "Clear selection" }),
    );
    await expect(canvas.queryByText(/selected$/)).not.toBeInTheDocument();
    await expect(
      canvas.getByRole("checkbox", { name: "Select Aurora Station, Vol. 1" }),
    ).not.toBeChecked();
  },
};

export const BulkSelectAdminOnly: Story = {
  parameters: { user: { ...WIRE_ADA, is_admin: false } },
  beforeEach({ msw }) {
    seedTable();
    msw.use(libraryHandler(bulkBooks(), 2));
  },
  play: async ({ canvas }) => {
    await canvas.findByRole("table");
    await expect(canvas.queryByRole("checkbox")).not.toBeInTheDocument();
  },
};

export const BulkEditApplies: Story = {
  beforeEach({ msw }) {
    seedTable();
    saved.length = 0;
    const books = bulkBooks();
    msw.use(
      libraryHandler(books, 10),
      bulkOverridesHandler(books, { saved }),
      ...BULK_OPTIONS,
    );
  },
  play: async ({ canvas, userEvent }) => {
    const form = await openBulkEdit({ canvas, userEvent });
    const apply = form.getByRole("button", { name: "Apply to 2 books" });
    await expect(
      form.getByText("Blank fields are left unchanged on every book."),
    ).toBeInTheDocument();
    await expect(apply).toBeDisabled();

    // The books' own tags are all there is to remove, the most shared first.
    const remove = form.getByRole("combobox", { name: "Remove tags" });
    await expect(suggestions(remove)).toEqual([
      "cozy",
      "found family",
      "space opera",
    ]);
    await waitFor(() =>
      expect(
        suggestions(form.getByRole("combobox", { name: "Add tags" })),
      ).toEqual(["space opera", "cozy"]),
    );

    await userEvent.type(remove, "cozy{Enter}");
    await userEvent.type(
      form.getByRole("combobox", { name: "Add tags" }),
      "slow burn{Enter}",
    );
    await userEvent.type(form.getByLabelText("Publisher"), " Tor ");
    await userEvent.click(apply);

    await waitFor(() =>
      expect(canvas.queryByRole("dialog")).not.toBeInTheDocument(),
    );
    // One request, with the deltas rather than any book's resulting lists.
    await expect(saved).toEqual([
      {
        uuids: [AURORA_1, AURORA_2],
        edit: {
          publisher: "Tor",
          add_tags: ["slow burn"],
          remove_tags: ["cozy"],
          add_genres: [],
          remove_genres: [],
        },
      },
    ]);
    // The lists refetched in place, and the selection went with the dialog.
    await waitFor(() =>
      expect(canvas.getAllByRole("row")[1]).toHaveTextContent(
        "space opera, slow burn",
      ),
    );
    await expect(canvas.getAllByRole("row")[2]).toHaveTextContent(
      "found family, slow burn",
    );
    await expect(canvas.queryByText(/selected$/)).not.toBeInTheDocument();
    // The Edit button left with the selection, so focus lands in the table.
    await expect(canvas.getByRole("table")).toContainElement(
      document.activeElement instanceof HTMLElement
        ? document.activeElement
        : null,
    );
  },
};

export const BulkEditFails: Story = {
  beforeEach({ msw }) {
    seedTable();
    saved.length = 0;
    const gate = holdRequests();
    holding = false;
    msw.use(
      // Once `holding`, a refetch of the library waits on the gate.
      http.get("/api/ebooks", async () => {
        if (holding) await gate;
      }),
      libraryHandler(bulkBooks(), 10),
      bulkOverridesHandler([], { saved, refuse: "series too long" }),
      ...BULK_OPTIONS,
    );
  },
  play: async ({ canvas, userEvent }) => {
    const form = await openBulkEdit({ canvas, userEvent });
    holding = true;

    await userEvent.type(form.getByLabelText("Series"), "Saga");
    await userEvent.click(
      form.getByRole("button", { name: "Apply to 2 books" }),
    );

    // A refused save changes nothing, so the alert must not wait on a refetch.
    await expect(await form.findByRole("alert")).toHaveTextContent(
      /^Save failed: series too long$/,
    );
    release();
    // The dialog and the selection stay, and nothing changed in the table.
    await expect(
      form.getByRole("button", { name: "Apply to 2 books" }),
    ).toBeEnabled();
    await expect(canvas.getByText("2 books selected")).toBeInTheDocument();
    await expect(canvas.getAllByRole("row")[1]).toHaveTextContent(
      "Aurora Station #1",
    );
  },
};

export const BulkEditApplying: Story = {
  beforeEach({ msw }) {
    seedTable();
    msw.use(
      libraryHandler(bulkBooks(), 10),
      hanging("/api/ebooks/overrides/bulk", "post"),
      ...BULK_OPTIONS,
    );
  },
  play: async ({ canvas, userEvent }) => {
    const form = await openBulkEdit({ canvas, userEvent });

    await userEvent.type(form.getByLabelText("Publisher"), "Tor");
    await userEvent.click(
      form.getByRole("button", { name: "Apply to 2 books" }),
    );

    const busy = await form.findByRole("button", { name: "Applying…" });
    await expect(busy).toHaveAttribute("aria-busy", "true");
    await expect(busy).toBeDisabled();
    await expect(form.getByRole("button", { name: "Cancel" })).toBeDisabled();
    // Nothing closes it mid-save.
    await userEvent.keyboard("{Escape}");
    await expect(canvas.getByRole("dialog")).toBeInTheDocument();
  },
};

export const BulkEditNothingToApply: Story = {
  beforeEach({ msw }) {
    seedTable();
    msw.use(libraryHandler(bulkBooks(), 10), ...BULK_OPTIONS);
  },
  play: async ({ canvas, userEvent }) => {
    const form = await openBulkEdit({ canvas, userEvent });
    const apply = form.getByRole("button", { name: "Apply to 2 books" });
    const publisher = form.getByLabelText("Publisher");

    // Blank space changes nothing.
    await userEvent.type(publisher, "  ");
    await expect(apply).toBeDisabled();
    await userEvent.type(publisher, "Tor");
    await expect(apply).toBeEnabled();
    await userEvent.clear(publisher);
    await expect(apply).toBeDisabled();

    // Escape closes it and hands focus back to the button that opened it.
    await userEvent.keyboard("{Escape}");
    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();
    await expect(canvas.getByRole("button", { name: "Edit" })).toHaveFocus();
    await expect(canvas.getByText("2 books selected")).toBeInTheDocument();

    // A press that starts in the card and is released on the backdrop keeps it open.
    await userEvent.click(canvas.getByRole("button", { name: "Edit" }));
    const dialog = canvas.getByRole("dialog");
    await userEvent.pointer([
      { keys: "[MouseLeft>]", target: within(dialog).getByRole("heading") },
      { target: dialog },
      { keys: "[/MouseLeft]" },
    ]);
    await expect(dialog).toBeInTheDocument();

    // A click on the backdrop closes it.
    await userEvent.click(dialog);
    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();
  },
};

export const SelectionClearsOnSort: Story = {
  beforeEach({ msw }) {
    seedTable();
    msw.use(libraryHandler(bulkBooks(), 10));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("checkbox", {
        name: "Select Aurora Station, Vol. 1",
      }),
    );
    await expect(canvas.getByText("1 book selected")).toBeInTheDocument();

    await userEvent.click(
      within(canvas.getByRole("columnheader", { name: /^Author/ })).getByRole(
        "button",
      ),
    );

    await waitFor(() =>
      expect(canvas.queryByText(/selected$/)).not.toBeInTheDocument(),
    );
    await expect(
      await canvas.findByRole("checkbox", {
        name: "Select Aurora Station, Vol. 1",
      }),
    ).not.toBeChecked();
  },
};

let shelfReads = 0;
const added: { id: number; uuids: string[] }[] = [];

export const BulkAddToShelf: Story = {
  beforeEach({ msw }) {
    seedTable();
    added.length = 0;
    shelfReads = 0;
    requests.length = 0;
    msw.use(
      libraryHandler(bulkBooks(), 10, { requests }),
      http.get("/api/shelves", () => {
        shelfReads += 1;
        return HttpResponse.json(SHELF_LIST);
      }),
      addShelfBooksHandler({ added }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const form = await openShelfPicker({ canvas, userEvent });

    // The admin may file on another reader's hand-picked shelf, never on a smart one.
    await expect(
      form.getByRole("button", { name: /^Book club/ }),
    ).toHaveTextContent("3 books · bo");
    await expect(
      form.queryByRole("button", { name: /Space Operas/ }),
    ).toBeNull();
    const reads = shelfReads;
    const listings = requests.length;

    await userEvent.click(form.getByRole("button", { name: /^Winter reads/ }));

    await waitFor(() =>
      expect(canvas.queryByRole("dialog")).not.toBeInTheDocument(),
    );
    await expect(added).toEqual([{ id: 3, uuids: [AURORA_1, AURORA_2] }]);
    await expect(canvas.queryByText(/selected$/)).not.toBeInTheDocument();
    // The shelves refetch, so the new count shows.
    await waitFor(() => expect(shelfReads).toBeGreaterThan(reads));
    // So does the library list, which a shelf filter narrows.
    await waitFor(() => expect(requests.length).toBeGreaterThan(listings));
  },
};

export const BulkAddToShelfSaving: Story = {
  beforeEach({ msw }) {
    seedTable();
    added.length = 0;
    msw.use(
      libraryHandler(bulkBooks(), 10),
      SHELVES,
      addShelfBooksHandler({ added, gate: holdRequests() }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const form = await openShelfPicker({ canvas, userEvent });
    const dialog = canvas.getByRole("dialog");
    const winter = form.getByRole("button", { name: /^Winter reads/ });

    await userEvent.click(winter);
    await waitFor(() => expect(winter).toHaveAttribute("aria-busy", "true"));

    // Every control waits, yet the save leaves focus in the dialog, and so do Tab and a click on Close.
    await expect(dialog).toContainElement(
      document.activeElement as HTMLElement,
    );
    await userEvent.tab();
    await userEvent.tab({ shift: true });
    await userEvent.click(form.getByRole("button", { name: "Close" }));
    await expect(dialog).toContainElement(
      document.activeElement as HTMLElement,
    );
    await expect(canvas.getByRole("dialog")).toBeInTheDocument();

    release();
    await waitFor(() =>
      expect(canvas.queryByRole("dialog")).not.toBeInTheDocument(),
    );
    await expect(added).toEqual([{ id: 3, uuids: [AURORA_1, AURORA_2] }]);
  },
};

export const BulkAddToShelfFails: Story = {
  beforeEach({ msw }) {
    seedTable();
    msw.use(
      libraryHandler(bulkBooks(), 10),
      SHELVES,
      addShelfBooksHandler({ refuse: "not your shelf" }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const form = await openShelfPicker({ canvas, userEvent });
    const winter = form.getByRole("button", { name: /^Winter reads/ });

    await userEvent.click(winter);

    await expect(await form.findByRole("alert")).toHaveTextContent(
      "Couldn't add to Winter reads: not your shelf",
    );
    // Everything stays as it was, ready for another try.
    await expect(winter).toBeEnabled();
    await expect(canvas.getByText("2 books selected")).toBeInTheDocument();
  },
};

export const BulkAddNoShelves: Story = {
  beforeEach({ msw }) {
    seedTable();
    msw.use(
      libraryHandler(bulkBooks(), 10),
      shelvesHandler([aWireShelf({ id: 5, kind: "smart" })]),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const form = await openShelfPicker({ canvas, userEvent });

    await expect(
      form.getByText("You have no hand-picked shelves yet."),
    ).toBeInTheDocument();
    await expect(
      form.getByRole("link", { name: "shelves page →" }),
    ).toHaveAttribute("href", "/shelves");

    await userEvent.keyboard("{Escape}");
    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();
    await expect(
      canvas.getByRole("button", { name: "Add to shelf" }),
    ).toHaveFocus();
  },
};

export const BulkAddShelvesFailing: Story = {
  beforeEach({ msw }) {
    seedTable();
    msw.use(
      libraryHandler(bulkBooks(), 10),
      failing("get", "/api/shelves", 500),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const form = await openShelfPicker({ canvas, userEvent });

    await expect(
      await form.findByText(
        "Your shelves didn’t load. Close this and try again.",
      ),
    ).toBeInTheDocument();
  },
};

export const BulkAddShelvesLoading: Story = {
  beforeEach({ msw }) {
    seedTable();
    msw.use(libraryHandler(bulkBooks(), 10), hanging("/api/shelves"));
  },
  play: async ({ canvas, userEvent }) => {
    const form = await openShelfPicker({ canvas, userEvent });

    await expect(form.getByRole("status")).toHaveTextContent(
      "Gathering your shelves",
    );
  },
};

// Wider than any row the story can be drawn in.
const MANY_SHELVES = Array.from({ length: 24 }, (_, i) =>
  aWireShelf({ id: 10 + i, name: `Shelf number ${i + 1}`, book_count: i + 1 }),
);

export const ShelfRowArrows: Story = {
  beforeEach({ msw }) {
    msw.use(libraryHandler(aWireLibrary(3), 10), shelvesHandler(MANY_SHELVES));
  },
  play: async ({ canvas, canvasElement, userEvent }) => {
    const row = canvasElement.querySelector("#lmq-shelf-row");
    if (!row) throw new Error("the shelves row is missing");
    const more = await canvas.findByRole("button", { name: "More shelves" });
    const earlier = canvas.getByRole("button", { name: "Earlier shelves" });

    // At the start only forward is lit, and only the lit arrow takes Tab.
    await waitFor(() => expect(more).toHaveClass("on"));
    await expect(more).toHaveAttribute("tabindex", "0");
    await expect(earlier).not.toHaveClass("on");
    await expect(earlier).toHaveAttribute("tabindex", "-1");

    await userEvent.click(more);
    await waitFor(() => expect(earlier).toHaveClass("on"));
    await expect(earlier).toHaveAttribute("tabindex", "0");
    const paged = row.scrollLeft;
    await expect(paged).toBeGreaterThan(0);

    await userEvent.click(earlier);
    await waitFor(() => expect(row.scrollLeft).toBeLessThan(paged));
  },
};

const writes: ShelfWrite[] = [];
const created: CreateShelfRequest[] = [];
const NOT_ADMIN = { ...WIRE_ADA, is_admin: false };
const LIBRARY = aWireLibrary(6);

// Winter reads (3) is Ada's hand-picked shelf; the first two library books are on it.
const winter = (overrides: Parameters<typeof aWireShelfDetail>[0] = {}) =>
  shelfDetailHandlers(
    aWireShelfDetail({ id: 3, ...overrides }),
    LIBRARY.slice(0, 2),
    writes,
    { pool: LIBRARY },
  );

const lens = (id: number) => `{"kind":"shelf","id":${id}}`;

export const NewShelfFromGallery: Story = {
  beforeEach({ msw }) {
    created.length = 0;
    shelfReads = 0;
    msw.use(
      libraryHandler(LIBRARY, 100),
      http.get("/api/shelves", () => {
        shelfReads += 1;
        return HttpResponse.json(SHELF_LIST);
      }),
      createShelfHandler(created),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const region = await canvas.findByRole("region", { name: "Shelves" });
    const buttons = within(region).getAllByRole("button", {
      name: /New shelf|All shelves/,
    });
    // New shelf comes before the link to every shelf.
    await expect(buttons[0]).toHaveTextContent("New shelf");
    await waitFor(() => expect(shelfReads).toBe(1));

    await userEvent.click(canvas.getByTestId("new-shelf"));
    const dialog = await canvas.findByRole("dialog");
    // The overlay must sit directly under .lmq, outside the shelves section's stacking context.
    await expect(region.contains(dialog)).toBe(false);
    await userEvent.click(
      within(dialog).getByRole("button", { name: "Hand-picked" }),
    );
    await userEvent.type(
      within(dialog).getByRole("textbox", { name: "Shelf name" }),
      "Cosy reads",
    );
    await userEvent.click(within(dialog).getByTestId("shelf-create-submit"));

    await waitFor(() => expect(canvas.queryByRole("dialog")).toBeNull());
    await expect(created).toEqual([
      {
        kind: "manual",
        name: "Cosy reads",
        visibility: "private",
        favorite: true,
        match_mode: null,
        rules: [],
        book_uuids: [],
        favorite: true,
      },
    ]);
    await waitFor(() => expect(shelfReads).toBe(2));
  },
};

export const LensFacets: Story = {
  beforeEach({ msw }) {
    localStorage.setItem(SHELF_KEY, lens(5));
    msw.use(
      libraryHandler(LIBRARY, 100),
      SHELVES,
      ...shelfDetailHandlers(
        aWireShelfDetail({
          id: 5,
          kind: "smart",
          name: "Space Operas",
          visibility: "public",
          rules: [{ field: "tag", op: "is", value: "Fantasy" }],
        }),
        LIBRARY,
        writes,
      ),
    );
  },
  play: async ({ canvas }) => {
    const facets = await canvas.findByTestId("shelf-facets");
    await expect(facets).toHaveTextContent("Smart shelf");
    await expect(facets).toHaveTextContent("Public");
    await expect(facets).toHaveTextContent("Tag is Fantasy");
    // A smart shelf fills itself: no Add books.
    await expect(canvas.queryByTestId("shelf-add-books")).toBeNull();
  },
};

export const LensEditPencil: Story = {
  beforeEach({ msw }) {
    writes.length = 0;
    localStorage.setItem(SHELF_KEY, WINTER);
    msw.use(libraryHandler(LIBRARY, 100), SHELVES, ...winter());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Edit Winter reads" }),
    );
    const dialog = await canvas.findByRole("dialog", { name: "Edit shelf" });
    const name = within(dialog).getByRole("textbox", { name: "Shelf name" });
    await userEvent.clear(name);
    await userEvent.type(name, "Spring reads");

    await userEvent.click(within(dialog).getByRole("button", { name: "Save" }));

    await waitFor(() => expect(canvas.queryByRole("dialog")).toBeNull());
    await expect(writes).toEqual([
      {
        op: "patch",
        body: {
          name: "Spring reads",
          visibility: "private",
          sync_to_kobo: false,
        },
      },
    ]);
  },
};

export const LensEditPencilHiddenOnOthersShelf: Story = {
  parameters: { user: NOT_ADMIN },
  beforeEach({ msw }) {
    localStorage.setItem(SHELF_KEY, lens(7));
    msw.use(
      libraryHandler(LIBRARY, 100),
      SHELVES,
      ...shelfDetailHandlers(
        aWireShelfDetail({
          id: 7,
          name: "Book club",
          visibility: "public",
          owner_user_id: 2,
          owner_username: "bo",
        }),
        LIBRARY.slice(0, 2),
        writes,
      ),
    );
  },
  play: async ({ canvas }) => {
    // The facets arrive with the detail, so the pencil's absence is judged after it.
    await expect(await canvas.findByTestId("shelf-facets")).toHaveTextContent(
      "Hand-picked shelf",
    );
    await expect(canvas.queryByTestId("shelf-edit")).toBeNull();
    await expect(canvas.queryByTestId("shelf-add-books")).toBeNull();
    await expect(canvas.queryByTestId("shelf-add-tile")).toBeNull();
  },
};

export const LensAddBooks: Story = {
  beforeEach({ msw }) {
    writes.length = 0;
    localStorage.setItem(SHELF_KEY, WINTER);
    msw.use(libraryHandler(LIBRARY, 100), SHELVES, ...winter());
  },
  play: async ({ canvas, userEvent }) => {
    await waitFor(() => expect(tiles(canvas)).toHaveLength(2));
    const add = canvas.getByTestId("shelf-add-books");
    await waitFor(() => expect(add).toHaveAttribute("aria-disabled", "false"));

    await userEvent.click(add);
    const dialog = await canvas.findByRole("dialog", {
      name: "Winter reads",
    });
    // The shelf's own books read as already on it.
    await expect(
      await within(dialog).findByTestId(`picker-tile-${uuidOf(1)}`),
    ).toHaveAttribute("aria-disabled", "true");
    await userEvent.click(
      within(dialog).getByTestId(`picker-tile-${uuidOf(4)}`),
    );
    await userEvent.click(
      within(dialog).getByRole("button", { name: "Add 1 book" }),
    );

    await waitFor(() => expect(tiles(canvas)).toHaveLength(3));
    await expect(writes).toEqual([{ op: "add", uuids: [uuidOf(4)] }]);
    await expect(canvas.queryByRole("dialog")).toBeNull();
  },
};

export const LensAddTile: Story = {
  beforeEach({ msw }) {
    localStorage.setItem(SHELF_KEY, WINTER);
    msw.use(libraryHandler(LIBRARY, 100), SHELVES, ...winter());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByTestId("shelf-add-tile"));

    await expect(
      await canvas.findByRole("dialog", { name: "Winter reads" }),
    ).toBeInTheDocument();
  },
};

export const LensAddBooksWaiting: Story = {
  beforeEach({ msw }) {
    localStorage.setItem(SHELF_KEY, WINTER);
    msw.use(
      libraryHandler(LIBRARY, 100),
      SHELVES,
      hanging("/api/shelves/:id/page"),
      ...winter(),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const add = await canvas.findByTestId("shelf-add-books");
    await expect(add).toHaveAttribute("aria-disabled", "true");
    await expect(add).toHaveAttribute(
      "title",
      "Still loading this shelf’s books…",
    );
    await userEvent.click(add);
    await expect(canvas.queryByRole("dialog")).toBeNull();
    await expect(canvas.queryByTestId("shelf-add-tile")).toBeNull();
  },
};

export const LensAddBooksUnavailable: Story = {
  beforeEach({ msw }) {
    localStorage.setItem(SHELF_KEY, WINTER);
    msw.use(
      libraryHandler(LIBRARY, 100),
      SHELVES,
      failing("get", "/api/shelves/:id/page", 500),
      ...winter(),
    );
  },
  play: async ({ canvas }) => {
    const add = await canvas.findByTestId("shelf-add-books");
    await waitFor(() =>
      expect(add).toHaveAttribute(
        "title",
        "This shelf’s books couldn’t be loaded.",
      ),
    );
    await expect(add).toHaveAttribute("aria-disabled", "true");
  },
};

const edits: MetadataOverrides[] = [];
let gate = deferred();
let listGate = deferred();
let holdLists = false;
let posts = 0;
// The books the table is served, which a play may change on the server.
let served: EbookMetadata[] = [];

// The table over six books, with saves recorded in `edits`.
// `hold` keeps the first POST until `gate.release`, `refuseSecond` answers the second with a 400,
// and `holdLists` keeps each list GET until `listGate.release`.
function inlineEditHandlers({
  hold = false,
  refuse,
  refuseSecond = false,
}: {
  hold?: boolean;
  refuse?: string;
  refuseSecond?: boolean;
} = {}) {
  seedTable();
  requests.length = 0;
  edits.length = 0;
  gate = deferred();
  listGate = deferred();
  holdLists = false;
  posts = 0;
  served = aWireLibrary(6).map((book, i) =>
    i === 0
      ? {
          ...book,
          creators: [
            { name: "Sora Inkwell", role: null, file_as: null, id: 2 },
            { name: "Ada Lovelace", role: null, file_as: null, id: 3 },
          ],
          subjects: ["space opera"],
        }
      : book,
  );
  // A resolver that answers nothing hands the request on to the next handler.
  return [
    ...(refuseSecond
      ? [
          http.post("/api/ebooks/:uuid/overrides", () => {
            posts += 1;
            if (posts === 2) {
              return new HttpResponse("title too long", { status: 400 });
            }
          }),
        ]
      : []),
    ...(hold
      ? [
          http.post(
            "/api/ebooks/:uuid/overrides",
            async () => {
              await gate.promise;
            },
            { once: true },
          ),
        ]
      : []),
    overridesHandler(served, { saved: edits, refuse }),
    http.get("/api/ebooks", async () => {
      if (holdLists) await listGate.promise;
    }),
    libraryHandler(served, 10, { requests }),
    ...BULK_OPTIONS,
  ];
}

const TITLE = "Aurora Station, Vol. 1";

// The button that opens a cell; every row's has its own book in the name.
const editLabel = (field: string, value: string, title = TITLE) =>
  `Edit ${field} of ${title}: ${value}`;

const TITLE_1 = editLabel("title", TITLE);

export const InlineEditTitle: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers({ hold: true }));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: TITLE_1 }));
    const input = canvas.getByRole("textbox", { name: "Title" });
    await expect(input).toHaveValue(TITLE);
    const fetched = requests.length;

    await userEvent.clear(input);
    await userEvent.type(input, "Aurora Rising{Enter}");

    const renamed = editLabel("title", "Aurora Rising", "Aurora Rising");
    await expect(
      await canvas.findByRole("button", { name: renamed }),
    ).toBeInTheDocument();
    await expect(edits).toEqual([]);

    gate.release();
    await waitFor(() => expect(edits).toEqual([{ title: "Aurora Rising" }]));
    await waitFor(() => expect(requests.length).toBeGreaterThan(fetched));
    await expect(
      await canvas.findByRole("button", { name: renamed }),
    ).toBeInTheDocument();
  },
};

export const InlineEditUnchanged: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: TITLE_1 }));
    await userEvent.keyboard("{Enter}");
    await waitFor(() =>
      expect(canvas.getByRole("button", { name: TITLE_1 })).toHaveFocus(),
    );

    await userEvent.click(canvas.getByRole("button", { name: TITLE_1 }));
    await userEvent.type(
      canvas.getByRole("textbox", { name: "Title" }),
      " extra{Escape}",
    );
    await waitFor(() =>
      expect(canvas.getByRole("button", { name: TITLE_1 })).toHaveFocus(),
    );

    // The writes for one row arrive in order, so this one landing alone means the others sent nothing.
    await userEvent.click(
      canvas.getByRole("button", { name: editLabel("language", "none") }),
    );
    await userEvent.type(
      canvas.getByRole("textbox", { name: "Language" }),
      "fr{Enter}",
    );
    await waitFor(() => expect(edits).toEqual([{ language: "fr" }]));
  },
};

export const InlineEditEmptyTitleCancels: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: TITLE_1 }));
    await userEvent.clear(canvas.getByRole("textbox", { name: "Title" }));

    await userEvent.keyboard("{Enter}");

    await expect(
      await canvas.findByRole("button", { name: TITLE_1 }),
    ).toBeInTheDocument();
    await userEvent.click(
      canvas.getByRole("button", { name: editLabel("language", "none") }),
    );
    await userEvent.type(
      canvas.getByRole("textbox", { name: "Language" }),
      "fr{Enter}",
    );
    await waitFor(() => expect(edits).toEqual([{ language: "fr" }]));
  },
};

export const InlineEditIgnoresComposingEnter: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: TITLE_1 }));
    const input = canvas.getByRole("textbox", { name: "Title" });
    await userEvent.type(input, " II");

    // Enter that confirms an IME candidate is not a commit.
    fireEvent.keyDown(input, { key: "Enter", isComposing: true });

    await expect(input).toBeInTheDocument();
    await expect(edits).toEqual([]);
  },
};

export const InlineEditIgnoresRefetchedBaseline: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: TITLE_1 }));
    const first = served[0];
    if (!first) throw new Error("no served book");
    first.title = "Renamed on the server";
    await storyClient().invalidateQueries({ queryKey: ["books"] });

    // Nothing was typed, so the stale draft must not be written over the server's title.
    await userEvent.keyboard("{Enter}");

    const renamed = editLabel(
      "title",
      "Renamed on the server",
      "Renamed on the server",
    );
    await expect(
      await canvas.findByRole("button", { name: renamed }),
    ).toBeInTheDocument();
    await userEvent.click(
      canvas.getByRole("button", {
        name: editLabel("language", "none", "Renamed on the server"),
      }),
    );
    await userEvent.type(
      canvas.getByRole("textbox", { name: "Language" }),
      "fr{Enter}",
    );
    await waitFor(() => expect(edits).toEqual([{ language: "fr" }]));
  },
};

export const InlineEditBlurSaves: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: TITLE_1 }));
    await userEvent.type(canvas.getByRole("textbox", { name: "Title" }), " II");

    await userEvent.click(
      canvas.getByRole("button", {
        name: editLabel(
          "title",
          "Aurora Station, Vol. 2",
          "Aurora Station, Vol. 2",
        ),
      }),
    );

    await waitFor(() =>
      expect(edits).toEqual([{ title: "Aurora Station, Vol. 1 II" }]),
    );
    const renamed = "Aurora Station, Vol. 1 II";
    await expect(
      await canvas.findByRole("button", {
        name: editLabel("title", renamed, renamed),
      }),
    ).toBeInTheDocument();
    await expect(
      canvas.getAllByRole("textbox", { name: "Title" }),
    ).toHaveLength(1);
  },
};

export const InlineEditClearsSeries: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", {
        name: editLabel("series", "Aurora Station #1"),
      }),
    );
    const input = canvas.getByRole("textbox", { name: "Series" });
    await expect(input).toHaveValue("Aurora Station");

    await userEvent.clear(input);
    await userEvent.keyboard("{Enter}");

    await waitFor(() => expect(edits).toEqual([{ series: "" }]));
    await expect(
      await canvas.findByRole("button", { name: editLabel("series", "none") }),
    ).toBeInTheDocument();
  },
};

export const InlineEditPublishedSeedsRaw: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", {
        name: editLabel("published", "Mar 1st, 2021"),
      }),
    );

    const input = canvas.getByRole("textbox", { name: "Published" });
    await expect(input).toHaveValue("2021-03-01");
    await expect(input).toHaveAttribute("placeholder", "YYYY-MM-DD");
    await expect(input).toHaveAttribute("spellcheck", "false");
  },
};

export const InlineEditOneCellAtATime: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: TITLE_1 }));
    await expect(
      canvas.getByRole("textbox", { name: "Title" }),
    ).toBeInTheDocument();

    await userEvent.click(
      canvas.getByRole("button", {
        name: editLabel("series", "Aurora Station #1"),
      }),
    );

    await expect(
      canvas.getByRole("textbox", { name: "Series" }),
    ).toBeInTheDocument();
    await expect(
      canvas.queryByRole("textbox", { name: "Title" }),
    ).not.toBeInTheDocument();
  },
};

export const InlineEditRefused: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers({ refuse: "title too long" }));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: TITLE_1 }));
    const input = canvas.getByRole("textbox", { name: "Title" });
    await userEvent.clear(input);
    await userEvent.type(input, "Too long{Enter}");

    await expect(
      await canvas.findByText(
        `Couldn’t save the change to “${TITLE}”: title too long`,
      ),
    ).toBeInTheDocument();
    await expect(
      await canvas.findByRole("button", { name: TITLE_1 }),
    ).toBeInTheDocument();
  },
};

export const InlineEditAdminOnly: Story = {
  parameters: { user: NOT_ADMIN },
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, canvasElement }) => {
    const row = (await canvas.findAllByRole("row"))[1];
    await expect(row).toHaveTextContent("Aurora Station #1");

    await expect(
      canvas.queryByRole("button", { name: /^Edit / }),
    ).not.toBeInTheDocument();
    await expect(
      canvasElement.querySelector(".ebook-cell-editable"),
    ).toBeNull();
  },
};

const TAGS_1 = editLabel("tags", "space opera");

export const InlineEditAddsTag: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: TAGS_1 }));

    await userEvent.type(
      canvas.getByRole("combobox", { name: "Tags" }),
      "cozy{Enter}",
    );

    await waitFor(() =>
      expect(edits).toEqual([{ subjects: ["space opera", "cozy"] }]),
    );
    const row = (await canvas.findAllByRole("row"))[1];
    await expect(row).toHaveTextContent("cozy");
  },
};

export const InlineEditAddsGenre: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: editLabel("genres", "none") }),
    );

    await userEvent.type(
      canvas.getByRole("combobox", { name: "Genres" }),
      "Fantasy{Enter}",
    );

    await waitFor(() => expect(edits).toEqual([{ genres: ["Fantasy"] }]));
    const row = (await canvas.findAllByRole("row"))[1];
    await expect(row).toHaveTextContent("Fantasy");
  },
};

export const InlineEditQueuedChipsLandInOrder: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers({ hold: true }));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: TAGS_1 }));
    const input = canvas.getByRole("combobox", { name: "Tags" });

    await userEvent.type(input, "cozy{Enter}");
    await userEvent.type(input, "slow burn{Enter}");
    await expect(edits).toEqual([]);

    gate.release();
    await waitFor(() =>
      expect(edits).toEqual([
        { subjects: ["space opera", "cozy"] },
        { subjects: ["space opera", "cozy", "slow burn"] },
      ]),
    );
    await userEvent.keyboard("{Escape}");
    await expect(
      await canvas.findByRole("button", {
        name: editLabel("tags", "space opera, cozy, slow burn"),
      }),
    ).toBeInTheDocument();
  },
};

export const InlineEditRefusedChipKeepsTheEarlierSave: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers({ hold: true, refuseSecond: true }));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: TAGS_1 }));
    const input = canvas.getByRole("combobox", { name: "Tags" });
    await userEvent.type(input, "cozy{Enter}");
    await userEvent.type(input, "slow burn{Enter}");

    // The list is not refetched after the first save, so the row cannot lean on it.
    holdLists = true;
    gate.release();

    await expect(
      await canvas.findByText(
        `Couldn’t save the change to “${TITLE}”: title too long`,
      ),
    ).toBeInTheDocument();
    const group = within(canvas.getByRole("group", { name: "Edit tags" }));
    await expect(group.getByText("cozy")).toBeInTheDocument();
    await expect(group.queryByText("slow burn")).not.toBeInTheDocument();

    await userEvent.type(input, "found family{Enter}");
    await waitFor(() =>
      expect(edits).toEqual([
        { subjects: ["space opera", "cozy"] },
        { subjects: ["space opera", "cozy", "found family"] },
      ]),
    );
    listGate.release();
  },
};

export const InlineEditRemovesAuthor: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", {
        name: editLabel("authors", "Sora Inkwell, Ada Lovelace"),
      }),
    );
    canvas.getByRole("button", { name: "Remove Ada Lovelace" }).focus();

    await userEvent.keyboard("{Enter}");

    await waitFor(() =>
      expect(edits).toEqual([{ creators: [{ name: "Sora Inkwell" }] }]),
    );
    await expect(
      canvas.getByRole("combobox", { name: "Authors" }),
    ).toHaveFocus();
    await expect(
      canvas.getByRole("group", { name: "Edit authors" }),
    ).toBeInTheDocument();
  },
};

export const InlineEditChipClicksKeepTheEditorOpen: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: TAGS_1 }));
    const group = canvas.getByRole("group", { name: "Edit tags" });

    // A click on the chip's text is not a click away from the editor.
    await userEvent.click(within(group).getByText("space opera"));
    await expect(
      canvas.getByRole("group", { name: "Edit tags" }),
    ).toBeInTheDocument();

    await userEvent.click(
      canvas.getByRole("button", { name: "Remove tag space opera" }),
    );

    await waitFor(() => expect(edits).toEqual([{ subjects: [] }]));
    await expect(
      canvas.getByRole("group", { name: "Edit tags" }),
    ).toBeInTheDocument();
  },
};

export const InlineEditChipEscape: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: TAGS_1 }));
    await expect(
      canvas.getByRole("group", { name: "Edit tags" }),
    ).toBeInTheDocument();

    await userEvent.keyboard("{Escape}");

    await expect(
      canvas.queryByRole("group", { name: "Edit tags" }),
    ).not.toBeInTheDocument();
    await waitFor(() =>
      expect(canvas.getByRole("button", { name: TAGS_1 })).toHaveFocus(),
    );
  },
};

export const InlineEditChipSuggestions: Story = {
  beforeEach({ msw }) {
    msw.use(...inlineEditHandlers());
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: TAGS_1 }));

    // The book's own tag is a chip already, so only the library's other one is offered.
    await waitFor(() =>
      expect(
        suggestions(canvas.getByRole("combobox", { name: "Tags" })),
      ).toEqual(["cozy"]),
    );
  },
};
