import type { Meta, StoryObj } from "@storybook/react-vite";
import { HttpResponse, http } from "msw";
import { useState } from "react";
import { expect, waitFor, within } from "storybook/test";
import type { FilterClause, FilterField } from "../../api";
import type { CreateShelfRequest } from "../../api/generated/schemas";
import { storyClient } from "../../testing/AppHarness";
import {
  createShelfHandler,
  failing,
  filterOptionHandlers,
  hanging,
  previewHandler,
  shelvesHandler,
} from "../../testing/handlers";
import { aWireRulePreview, aWireShelf } from "../../testing/wire";
import { FilterBar } from "./FilterBar";
import { FILTER_FIELDS } from "./filters";

const TAGS = [
  { name: "space opera", count: 12 },
  { name: "cozy", count: 4 },
  { name: "Cozy", count: 2 },
];

const SHELVES = [
  aWireShelf(),
  aWireShelf({
    id: 4,
    name: "Book club",
    owner_user_id: 2,
    owner_username: "bo",
  }),
  aWireShelf({ id: 5, name: "Rules", kind: "smart" }),
];

// FilterBar keeps no clauses of its own; this holds them and prints the latest.
function Bar({
  initial = [],
  saveAsShelf,
  fields,
}: {
  initial?: FilterClause[];
  saveAsShelf?: boolean;
  fields?: FilterField[];
}) {
  const [clauses, setClauses] = useState(initial);
  return (
    <>
      <FilterBar
        clauses={clauses}
        onChange={setClauses}
        saveAsShelf={saveAsShelf}
        fields={fields}
      />
      <code data-testid="clauses">{JSON.stringify(clauses)}</code>
    </>
  );
}

const meta = {
  title: "Components/FilterBar",
  component: Bar,
  beforeEach({ msw }) {
    msw.use(
      shelvesHandler(SHELVES),
      ...filterOptionHandlers({
        tags: TAGS,
        genres: [{ name: "Science Fiction", count: 40 }],
      }),
    );
  },
} satisfies Meta<typeof Bar>;

export default meta;
type Story = StoryObj<typeof meta>;

const include = (field: FilterClause["field"], ...values: string[]) =>
  ({ field, mode: "include", values }) satisfies FilterClause;

export const Inactive: Story = {
  args: { saveAsShelf: true },
  play: async ({ canvas }) => {
    const group = canvas.getByRole("group", { name: "Library filters" });
    const facets = within(group)
      .getAllByRole("button")
      .map((b) => b.textContent);

    await expect(facets).toEqual([
      "Shelf",
      "Tag",
      "Genre",
      "Author",
      "Series",
      "Format",
      "Status",
    ]);
    await expect(
      canvas.queryByRole("button", { name: "Clear all" }),
    ).not.toBeInTheDocument();
    await expect(
      canvas.queryByRole("button", { name: "Save as shelf" }),
    ).not.toBeInTheDocument();
  },
};

export const ActiveFacet: Story = {
  args: {
    initial: [
      {
        field: "tag",
        mode: "exclude",
        values: ["space opera", "cozy", "dark"],
      },
      include("format", "epub"),
    ],
  },
  play: async ({ canvas, userEvent }) => {
    const tag = canvas.getByRole("button", { name: /^Tag/ });
    await expect(tag).toHaveTextContent("Tagnot space opera +2");
    await expect(
      canvas.getByRole("button", { name: /^Format/ }),
    ).toHaveTextContent("FormatEPUB");

    await userEvent.click(
      canvas.getByRole("button", { name: "Clear the Tag filter" }),
    );

    await expect(canvas.getByTestId("clauses")).toHaveTextContent(
      '[{"field":"format","mode":"include","values":["epub"]}]',
    );
    await expect(tag).toHaveFocus();

    await userEvent.click(canvas.getByRole("button", { name: "Clear all" }));
    await expect(canvas.getByTestId("clauses")).toHaveTextContent("[]");
  },
};

export const SaveAsShelfOffByDefault: Story = {
  args: { initial: [include("tag", "cozy")] },
  play: async ({ canvas }) => {
    await expect(
      canvas.getByRole("button", { name: "Clear all" }),
    ).toBeInTheDocument();
    await expect(
      canvas.queryByRole("button", { name: "Save as shelf" }),
    ).not.toBeInTheDocument();
  },
};

const sent: CreateShelfRequest[] = [];
const FROM_FILTERS = [
  include("author", "Brandon Sanderson"),
  include("format", "epub"),
  include("shelf", "3"),
];

const saveBeforeEach: Story["beforeEach"] = ({ msw }) => {
  sent.length = 0;
  msw.use(createShelfHandler(sent), previewHandler([], aWireRulePreview()));
};

export const SaveAsShelf: Story = {
  args: { initial: FROM_FILTERS, saveAsShelf: true },
  beforeEach: saveBeforeEach,
  play: async ({ canvas, userEvent }) => {
    const pill = canvas.getByRole("button", { name: "Save as shelf" });
    await expect(pill).toHaveClass("fb-save");
    await expect(pill).toBeEnabled();
    await expect(pill.previousElementSibling).toBe(
      canvas.getByRole("button", { name: "Clear all" }),
    );

    // The form shows the note as it stood at the click, so let the shelf name resolve first.
    await waitFor(() =>
      expect(storyClient().getQueryState(["shelves"])?.status).toBe("success"),
    );

    await userEvent.click(pill);

    const dialog = canvas.getByRole("dialog", { name: "New shelf" });
    await expect(
      canvas.getByRole("group", { name: "Library filters" }),
    ).not.toContainElement(dialog);
    await expect(
      within(dialog).getByRole("textbox", { name: "Shelf name" }),
    ).toHaveValue("Brandon Sanderson · EPUB");
    await expect(
      within(dialog).getByRole("combobox", { name: "Match" }),
    ).toHaveValue("all");
    const [author, format] = within(dialog).getAllByRole("textbox", {
      name: "Condition value",
    });
    await expect(author).toHaveValue("Brandon Sanderson");
    await expect(format).toHaveValue("epub");
    await expect(
      within(dialog).getByText(
        "From your filters: Author, Format carried. Shelf · Winter reads left out, a shelf can't be a condition.",
      ),
    ).toBeVisible();

    const loadedAt = storyClient().getQueryState(["shelves"])?.dataUpdatedAt;
    // Saved as a shelf but kept off the Library row.
    await userEvent.click(
      within(dialog).getByRole("checkbox", {
        name: "Favorite: show it on my Library row",
      }),
    );
    await userEvent.click(
      within(dialog).getByRole("button", { name: "Create" }),
    );

    await waitFor(() => expect(canvas.queryByRole("dialog")).toBeNull());
    await expect(sent).toEqual([
      {
        kind: "smart",
        name: "Brandon Sanderson · EPUB",
        visibility: "private",
        favorite: false,
        match_mode: "all",
        rules: [
          { field: "author", op: "is", value: "Brandon Sanderson" },
          { field: "format", op: "includes", value: "epub" },
        ],
        book_uuids: [],
      },
    ]);
    // The new shelf is not opened, but the shelf list is stale now.
    await waitFor(() =>
      expect(storyClient().getQueryState(["shelves"])?.dataUpdatedAt).not.toBe(
        loadedAt,
      ),
    );
    await expect(pill).toHaveFocus();
  },
};

export const SaveAsShelfCancels: Story = {
  args: { initial: FROM_FILTERS, saveAsShelf: true },
  beforeEach: saveBeforeEach,
  play: async ({ canvas, userEvent }) => {
    const pill = canvas.getByRole("button", { name: "Save as shelf" });
    await userEvent.click(pill);
    // Escape only reaches the dialog once it has taken focus.
    await waitFor(() => expect(canvas.getByRole("dialog")).toHaveFocus());

    await userEvent.keyboard("{Escape}");

    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();
    await expect(sent).toEqual([]);
    await expect(pill).toHaveFocus();
  },
};

export const SaveAsShelfDisabled: Story = {
  args: { initial: [include("shelf", "3")], saveAsShelf: true },
  play: async ({ canvas, userEvent }) => {
    const pill = canvas.getByRole("button", { name: "Save as shelf" });

    await expect(pill).toHaveAttribute("aria-disabled", "true");
    await waitFor(() =>
      expect(pill).toHaveAttribute(
        "title",
        "From your filters: Shelf · Winter reads left out, a shelf can't be a condition.",
      ),
    );
    // The title would satisfy a description check on its own; the link to the hidden note is what keyboard users get.
    const note = canvas.getByText(
      "From your filters: Shelf · Winter reads left out, a shelf can't be a condition.",
    );
    await expect(note.id).not.toBe("");
    await expect(pill).toHaveAttribute("aria-describedby", note.id);
    // It stays reachable by keyboard, so the reason can be read.
    pill.focus();
    await expect(pill).toHaveFocus();
    await userEvent.click(pill);
    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();
  },
};

export const PickAndApply: Story = {
  play: async ({ canvas, userEvent }) => {
    const tag = canvas.getByRole("button", { name: "Tag" });
    await userEvent.click(tag);

    const dialog = canvas.getByRole("dialog", { name: "Filter by tag" });
    await expect(dialog).toHaveAttribute("aria-modal", "true");
    await expect(tag).toHaveAttribute("aria-expanded", "true");
    await expect(canvas.getByRole("button", { name: "Apply" })).toBeDisabled();
    // Names that differ only in case are one option, their counts added.
    await expect(
      await canvas.findByRole("checkbox", { name: "space opera" }),
    ).toBeInTheDocument();
    await expect(canvas.getAllByRole("checkbox")).toHaveLength(2);
    await expect(within(dialog).getByText("6")).toBeInTheDocument();

    await userEvent.click(
      canvas.getByRole("checkbox", { name: "space opera" }),
    );
    await userEvent.click(canvas.getByRole("checkbox", { name: "cozy" }));
    await userEvent.click(canvas.getByRole("button", { name: "Apply (2)" }));

    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();
    await expect(canvas.getByTestId("clauses")).toHaveTextContent(
      '[{"field":"tag","mode":"include","values":["space opera","cozy"]}]',
    );
    await expect(tag).toHaveFocus();
  },
};

export const ExcludeMode: Story = {
  args: { initial: [include("genre", "Science Fiction")] },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(canvas.getByRole("button", { name: /^Genre/ }));
    const includeMode = canvas.getByRole("button", { name: "Includes any" });
    const exclude = canvas.getByRole("button", { name: "Excludes any" });
    await expect(includeMode).toHaveAttribute("aria-pressed", "true");
    await expect(
      await canvas.findByRole("checkbox", { name: "Science Fiction" }),
    ).toBeChecked();

    await userEvent.click(exclude);
    await expect(exclude).toHaveAttribute("aria-pressed", "true");
    await userEvent.click(canvas.getByRole("button", { name: "Apply (1)" }));

    await expect(
      canvas.getByRole("button", { name: /^Genre/ }),
    ).toHaveTextContent("Genrenot Science Fiction");
  },
};

export const UntickToClear: Story = {
  args: { initial: [include("genre", "Science Fiction")] },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(canvas.getByRole("button", { name: /^Genre/ }));
    await userEvent.click(
      await canvas.findByRole("checkbox", { name: "Science Fiction" }),
    );

    // Nothing picked, but the field had values: Apply clears it.
    await userEvent.click(canvas.getByRole("button", { name: "Apply" }));

    await expect(canvas.getByTestId("clauses")).toHaveTextContent("[]");
  },
};

export const EscapeCloses: Story = {
  play: async ({ canvas, userEvent }) => {
    const author = canvas.getByRole("button", { name: "Author" });
    await userEvent.click(author);
    await expect(canvas.getByRole("dialog")).toHaveFocus();

    await userEvent.keyboard("{Escape}");

    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();
    await expect(author).toHaveFocus();
  },
};

export const ScrimCloses: Story = {
  play: async ({ canvas, canvasElement, userEvent }) => {
    const author = canvas.getByRole("button", { name: "Author" });
    await userEvent.click(author);
    const scrim = canvasElement.querySelector(".fb-scrim");
    if (!(scrim instanceof HTMLElement))
      throw new Error("the scrim is missing");

    await userEvent.click(scrim);

    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();
    await expect(author).toHaveFocus();
  },
};

export const AtClauseCap: Story = {
  args: {
    initial: Array.from({ length: 16 }, (_, i) => include("author", `A${i}`)),
  },
  play: async ({ canvas }) => {
    const tag = canvas.getByRole("button", { name: "Tag" });

    await expect(tag).toBeDisabled();
    await expect(tag).toHaveAttribute("title", "At most 16 filters");
    await expect(canvas.getByRole("button", { name: /^Author/ })).toBeEnabled();
  },
};

const GENRES = Array.from({ length: 10 }, (_, i) => ({
  name: `Genre ${i}`,
  count: 10 - i,
}));

export const AtTotalValueCap: Story = {
  // 192 values in the other clauses leave a genre clause room for 8 of the 200.
  args: {
    initial: ["author", "series", "tag"].map((field) =>
      include(
        field as FilterClause["field"],
        ...Array.from({ length: 64 }, (_, i) => `${field}-${i}`),
      ),
    ),
  },
  beforeEach({ msw }) {
    msw.use(...filterOptionHandlers({ tags: TAGS, genres: GENRES }));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(canvas.getByRole("button", { name: /^Genre/ }));
    const dialog = await canvas.findByRole("dialog");
    const box = (i: number) =>
      within(dialog).findByRole("checkbox", { name: `Genre ${i}` });

    for (let i = 0; i < 8; i++) {
      await userEvent.click(await box(i));
    }

    await expect(await box(8)).toBeDisabled();
    await expect(await box(0)).toBeEnabled();
    await expect(
      within(dialog).getByText("At most 200 values across all filters"),
    ).toBeVisible();
  },
};

export const OptionsLoading: Story = {
  beforeEach({ msw }) {
    msw.use(hanging("/api/tags"));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(canvas.getByRole("button", { name: "Tag" }));

    await expect(canvas.getByRole("status")).toHaveTextContent("Loading tags…");
    await expect(canvas.queryByText(/No tags yet/)).not.toBeInTheDocument();
  },
};

export const OptionsFailing: Story = {
  beforeEach({ msw }) {
    let calls = 0;
    msw.use(
      http.get("/api/tags", () =>
        ++calls === 1
          ? new HttpResponse("tags unavailable", { status: 500 })
          : HttpResponse.json(TAGS),
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(canvas.getByRole("button", { name: "Tag" }));

    const alert = await canvas.findByRole("alert");
    await expect(alert).toHaveTextContent("Couldn’t load tags.");
    await expect(alert).toHaveTextContent("tags unavailable");

    await userEvent.click(canvas.getByRole("button", { name: "Try again" }));

    await expect(
      await canvas.findByRole("checkbox", { name: "space opera" }),
    ).toBeInTheDocument();
    await expect(canvas.queryByRole("alert")).not.toBeInTheDocument();
  },
};

export const OptionsRefetchFailsKeepsCached: Story = {
  beforeEach({ msw }) {
    let calls = 0;
    msw.use(
      http.get("/api/tags", () =>
        ++calls === 1
          ? HttpResponse.json(TAGS)
          : new HttpResponse("tags unavailable", { status: 500 }),
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const tag = canvas.getByRole("button", { name: "Tag" });
    await userEvent.click(tag);
    await expect(
      await canvas.findByRole("checkbox", { name: "space opera" }),
    ).toBeInTheDocument();
    await userEvent.keyboard("{Escape}");
    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();

    // The next fetch of the list fails; the list the reader already saw stays.
    await storyClient().invalidateQueries({ queryKey: ["name-counts"] });
    await userEvent.click(tag);

    await expect(
      await canvas.findByRole("checkbox", { name: "space opera" }),
    ).toBeInTheDocument();
    await expect(canvas.queryByRole("alert")).not.toBeInTheDocument();
  },
};

export const AuthorAndSeriesCounts: Story = {
  beforeEach({ msw }) {
    msw.use(
      ...filterOptionHandlers({
        authors: [{ id: 2, name: "Sora Inkwell", book_count: 7 }],
        series: [{ id: 4, name: "Aurora Station", book_count: 3 }],
      }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(canvas.getByRole("button", { name: "Series" }));
    const series = await canvas.findByRole("checkbox", {
      name: "Aurora Station",
    });
    await expect(series.closest("label")).toHaveTextContent("3");
    await userEvent.keyboard("{Escape}");

    await userEvent.click(canvas.getByRole("button", { name: "Author" }));
    const author = await canvas.findByRole("checkbox", {
      name: "Sora Inkwell",
    });
    await expect(author.closest("label")).toHaveTextContent("7");
  },
};

export const NoValuesYet: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(canvas.getByRole("button", { name: "Author" }));

    await expect(
      await canvas.findByText("No authors yet."),
    ).toBeInTheDocument();
  },
};

export const SearchNoMatch: Story = {
  beforeEach({ msw }) {
    msw.use(
      http.get("/api/tags", () =>
        HttpResponse.json(
          Array.from({ length: 500 }, (_, i) => ({
            name: `tag ${i}`,
            count: 1,
          })),
        ),
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(canvas.getByRole("button", { name: "Tag" }));
    // 500 tags is a full cloud, drawn 200 at a time.
    await expect(await canvas.findAllByRole("checkbox")).toHaveLength(200);
    await expect(
      canvas.getByText(
        "Showing 200 of the 500 most-used tags · search narrows within them",
      ),
    ).toBeInTheDocument();

    await userEvent.type(
      canvas.getByRole("searchbox", { name: "Search tags" }),
      "zzz",
    );

    await expect(
      canvas.getByText("No tags match “zzz” among the 500 most-used."),
    ).toBeInTheDocument();
  },
};

export const ShelfFacetPending: Story = {
  args: { initial: [include("shelf", "3")] },
  beforeEach({ msw }) {
    msw.use(hanging("/api/shelves"));
  },
  play: async ({ canvas, userEvent }) => {
    const shelf = canvas.getByRole("button", { name: /^Shelf/ });
    await expect(shelf.querySelector(".ld-sheen")).toHaveTextContent("…");

    await userEvent.click(shelf);

    await expect(canvas.getByRole("status")).toHaveTextContent(
      "Loading shelves…",
    );
  },
};

export const ShelfFacetLoaded: Story = {
  args: { initial: [include("shelf", "4", "9")] },
  play: async ({ canvas, userEvent }) => {
    const shelf = canvas.getByRole("button", { name: /^Shelf/ });
    await waitFor(() =>
      expect(shelf).toHaveTextContent("ShelfBook club · bo +1"),
    );

    await userEvent.click(shelf);

    // Smart shelves are not offered; a pick the list lacks stays so it can be unticked.
    await expect(
      canvas.getByRole("checkbox", { name: "Winter reads" }),
    ).toBeInTheDocument();
    await expect(
      canvas.queryByRole("checkbox", { name: "Rules" }),
    ).not.toBeInTheDocument();
    await expect(
      canvas.getByRole("checkbox", { name: "unavailable shelf" }),
    ).toBeChecked();
  },
};

export const ShelfFacetFailed: Story = {
  args: { initial: [include("shelf", "3")] },
  beforeEach({ msw }) {
    msw.use(failing("get", "/api/shelves", 500));
  },
  play: async ({ canvas, userEvent }) => {
    const shelf = canvas.getByRole("button", { name: /^Shelf/ });
    await waitFor(() => expect(shelf).toHaveTextContent("unavailable shelf"));

    await userEvent.click(shelf);

    await expect(
      await canvas.findByRole("button", { name: "Try again" }),
    ).toBeInTheDocument();
  },
};

export const StatusFilterListsSixStatuses: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(canvas.getByRole("button", { name: "Status" }));

    const dialog = await canvas.findByRole("dialog", {
      name: "Filter by status",
    });
    const boxes = within(dialog).getAllByRole("checkbox");
    await expect(boxes.map((box) => box.getAttribute("aria-label"))).toEqual([
      "Unread",
      "Want to read",
      "Reading",
      "Rereading",
      "Finished",
      "Did not finish",
    ]);
    // Six values need no search.
    await expect(within(dialog).queryByRole("searchbox")).toBeNull();

    await userEvent.click(canvas.getByRole("checkbox", { name: "Reading" }));
    await userEvent.click(canvas.getByRole("checkbox", { name: "Rereading" }));
    await userEvent.click(canvas.getByRole("button", { name: "Apply (2)" }));

    await expect(canvas.getByTestId("clauses")).toHaveTextContent(
      '[{"field":"status","mode":"include","values":["reading","rereading"]}]',
    );
    await expect(
      canvas.getByRole("button", { name: /^Status/ }),
    ).toHaveTextContent("StatusReading +1");
  },
};

export const StatusExcludeReadsAsNot: Story = {
  args: {
    initial: [{ field: "status", mode: "exclude", values: ["dnf"] }],
  },
  play: async ({ canvas }) => {
    const facet = canvas.getByRole("button", {
      name: "Status not Did not finish",
    });

    await expect(facet).toHaveTextContent("Statusnot DNF");
  },
};

export const StatsExclusionsOfferNoStatusField: Story = {
  args: { fields: FILTER_FIELDS.filter((f) => f !== "status") },
  play: async ({ canvas }) => {
    await expect(
      canvas.getByRole("button", { name: "Format" }),
    ).toBeInTheDocument();
    await expect(
      canvas.queryByRole("button", { name: /^Status/ }),
    ).not.toBeInTheDocument();
  },
};
