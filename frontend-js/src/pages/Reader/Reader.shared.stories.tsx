import type { Meta, StoryObj } from "@storybook/react-vite";
import { HttpResponse, http } from "msw";
import { Route, Routes } from "react-router";
import { expect, waitFor, within } from "storybook/test";
import type { SharedNote } from "../../api/generated/schemas";
import { aSharedNote } from "../../testing/clubHandlers";
import { deferred } from "../../testing/handlers";
import { readerFixture, SAVED_CFI, UUID } from "../../testing/readerFixtures";
import { epubRelocate } from "../../testing/readerGlue";
import {
  aSettingsServer,
  settingsHandlers,
} from "../../testing/settingsHandlers";
import { atWidth } from "../../testing/viewport";
import { aWireHighlight, WIRE_ADA } from "../../testing/wire";
import type { SharedLine } from "./epubGlue";
import { Reader } from "./Reader";

const r = readerFixture();

const RANGE = "epubcfi(/6/14!/4/6,/1:10,/1:60)";
const by = (user_id: number, name: string) => ({
  user_id,
  name,
  has_avatar: false,
});
const note = (words: string | null) => ({
  note: words,
  note_html: words && `<p>${words}</p>`,
});
const SUNDAY = { id: 1, name: "Sunday Readers" };
const MAYA = aSharedNote({
  id: 1,
  author: by(2, "Maya"),
  color: "rose",
  epub_cfi_range: RANGE,
  created_at: 100,
  ...note("Earlier every year?"),
});
const INES = aSharedNote({
  id: 2,
  author: by(3, "Ines"),
  color: "blue",
  by_assistant: true,
  clubs: [SUNDAY, { id: 4, name: "Ash & Ink" }],
  epub_cfi_range: RANGE,
  created_at: 200,
  ...note("Second time the birds mark a date."),
});
const LENA = aSharedNote({
  id: 3,
  author: by(4, "Lena"),
  color: "green",
  audience: "everyone",
  clubs: [],
  epub_cfi_range: RANGE,
  created_at: 300,
  ...note("Every entry? Even the shells?"),
});
const bare = (id: number, user: number, name: string) =>
  aSharedNote({
    id,
    author: by(user, name),
    epub_cfi_range: RANGE,
    created_at: id,
    ...note(null),
  });
const JONAH = bare(11, 11, "Jonah");
const PRIYA = bare(12, 12, "Priya");
const OMAR = bare(13, 13, "Omar");
const THEO = bare(14, 14, "Theo");

// What the server holds, the queries it was asked with, and how it answers.
let held: SharedNote[] = [];
let asked: URLSearchParams[] = [];
let failing = false;
let gate: Promise<void> | null = null;

const meta = {
  title: "Pages/Reader/Others' highlights",
  component: Reader,
  parameters: { path: `/read/${UUID}` },
  beforeEach: ({ msw }) => {
    const restore = r.setup(msw);
    held = [MAYA, INES, LENA];
    asked = [];
    failing = false;
    gate = null;
    msw.use(
      http.get("/api/books/:uuid/shared-notes", async ({ request }) => {
        asked.push(new URL(request.url).searchParams);
        await gate;
        return failing
          ? new HttpResponse("failed", { status: 500 })
          : HttpResponse.json({ notes: held, locked_count: 0 });
      }),
    );
    return restore;
  },
  render: () => (
    <Routes>
      <Route path="/read/:uuid" element={<Reader />} />
    </Routes>
  ),
} satisfies Meta<typeof Reader>;

export default meta;
type Story = StoryObj<typeof meta>;
type Canvas = Parameters<NonNullable<Story["play"]>>[0]["canvas"];

/** The ids the page was last told to mark. */
const marked = () => {
  const [marks] = r.glue.argsOf("setSharedHighlights").at(-1) ?? [[]];
  return (marks as { id: number }[]).map((m) => m.id);
};
const tinted = () => r.glue.argsOf("openSharedHighlight").at(-1)?.[0];

/** Taps a dotted line the way the glue reports it. */
function tap(line: Partial<SharedLine>) {
  window.__omnibusOnSharedHighlightTap?.(
    JSON.stringify({
      line: {
        ids: [],
        passages: [],
        rects: [{ x: 120, y: 200, width: 400, height: 26 }],
        at: { x: 240, y: 212 },
        own: null,
        ...line,
      },
    }),
  );
}

/** Waits for the marks, taps a line and returns its list. */
async function open(canvas: Canvas, line: Partial<SharedLine>) {
  await waitFor(() => expect(marked()).toHaveLength(held.length));
  tap(line);
  return within(
    await canvas.findByRole("dialog", { name: "Others’ highlights" }),
  );
}

export const MarksArriveAfterThePage: Story = {
  beforeEach() {
    const waiting = deferred();
    gate = waiting.promise;
    release = waiting.release;
  },
  play: async ({ canvas, userEvent }) => {
    await canvas.findByTestId("reader-header-chapter");
    await waitFor(() => expect(asked).toHaveLength(1));
    // The page turns while the answer is out.
    await expect(marked()).toEqual([]);
    await userEvent.click(canvas.getByRole("button", { name: "Next page" }));
    await waitFor(() => expect(r.glue.argsOf("next")).toHaveLength(1));
    release();
    await waitFor(() => expect(marked()).toEqual([1, 2, 3]));
    await expect(canvas.queryByRole("alert")).toBeNull();
  },
};
let release = () => {};

export const AsksOnlyWhenThePageEndsFurtherOn: Story = {
  play: async ({ canvas }) => {
    await canvas.findByTestId("reader-header-chapter");
    await waitFor(() => expect(marked()).toEqual([1, 2, 3]));
    await expect(asked[0]?.get("through")).toBe("epubcfi(/6/2!/4/8/1:40)");
    await expect(asked[0]?.has("file_id")).toBe(false);

    const move = (cfi: string, endCfi: string) =>
      window.__omnibusOnRelocate?.(epubRelocate({ cfi, endCfi }));
    move("epubcfi(/6/20!/4/2/1:0)", "epubcfi(/6/20!/4/6/1:9)");
    await waitFor(() => expect(asked).toHaveLength(2));
    await expect(asked[1]?.get("through")).toBe("epubcfi(/6/20!/4/6/1:9)");
    await waitFor(() =>
      expect(r.glue.argsOf("setSharedHighlights").length).toBeGreaterThan(2),
    );
    // Flipping back costs nothing.
    move("epubcfi(/6/4!/4/2/1:0)", "epubcfi(/6/4!/4/6/1:9)");
    move("epubcfi(/6/20!/4/2/1:0)", "epubcfi(/6/20!/4/6/1:9)");
    move("epubcfi(/6/22!/4/2/1:0)", "epubcfi(/6/22!/4/6/1:9)");
    await waitFor(() => expect(asked).toHaveLength(3));
  },
};

export const AFailureSaysNothingAndTheNextPageAsksAgain: Story = {
  beforeEach() {
    failing = true;
  },
  play: async ({ canvas, userEvent }) => {
    await canvas.findByTestId("reader-header-chapter");
    await waitFor(() => expect(asked).toHaveLength(1));
    await expect(marked()).toEqual([]);
    await expect(canvas.queryByRole("alert")).toBeNull();

    failing = false;
    await userEvent.click(canvas.getByRole("button", { name: "Next page" }));
    await waitFor(() => expect(marked()).toEqual([1, 2, 3]));
  },
};

export const NoneAsksForNothing: Story = {
  parameters: { user: { ...WIRE_ADA, others_highlights: "none" } },
  play: async ({ canvas, userEvent }) => {
    await canvas.findByTestId("reader-header-chapter");
    await userEvent.click(canvas.getByRole("button", { name: "Next page" }));
    await waitFor(() => expect(r.glue.argsOf("next")).toHaveLength(1));
    await expect(asked).toEqual([]);
    await expect(marked()).toEqual([]);
  },
};

export const TheAaPanelChoosesWhose: Story = {
  beforeEach({ msw }) {
    msw.use(...settingsHandlers(aSettingsServer()));
  },
  play: async ({ canvas, userEvent }) => {
    await canvas.findByTestId("reader-header-chapter");
    await waitFor(() => expect(marked()).toEqual([1, 2, 3]));
    await userEvent.click(
      canvas.getByRole("button", { name: "Display settings" }),
    );
    const choice = within(
      canvas.getByRole("group", { name: "Others’ highlights" }),
    );
    await expect(
      choice.getByRole("button", { name: "Everyone" }),
    ).toHaveAttribute("aria-pressed", "true");

    await userEvent.click(choice.getByRole("button", { name: "Book clubs" }));
    await waitFor(() => expect(marked()).toEqual([1, 2]));
    await userEvent.click(choice.getByRole("button", { name: "None" }));
    await waitFor(() => expect(marked()).toEqual([]));
    await userEvent.click(choice.getByRole("button", { name: "Everyone" }));
    await waitFor(() => expect(marked()).toEqual([1, 2, 3]));
    // What the page already holds, it doesn't ask for again.
    await expect(asked).toHaveLength(1);
  },
};

export const ARefusedChoiceGoesBack: Story = {
  beforeEach({ msw }) {
    msw.use(
      http.post(
        "/api/account/others-highlights",
        () => new HttpResponse("no", { status: 500 }),
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await canvas.findByTestId("reader-header-chapter");
    await userEvent.click(
      canvas.getByRole("button", { name: "Display settings" }),
    );
    const choice = within(
      canvas.getByRole("group", { name: "Others’ highlights" }),
    );
    await userEvent.click(choice.getByRole("button", { name: "None" }));
    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "Couldn’t save that choice.",
    );
    await expect(
      choice.getByRole("button", { name: "Everyone" }),
    ).toHaveAttribute("aria-pressed", "true");
    await waitFor(() => expect(marked()).toEqual([1, 2, 3]));
  },
};

export const SeveralPeopleOnOnePassage: Story = {
  beforeEach() {
    held = [MAYA, INES, JONAH];
  },
  play: async ({ canvas }) => {
    const list = await open(canvas, {
      ids: [2, 1, 11],
      passages: [{ text: "In the afternoon the birds came back", ids: [2, 1] }],
    });
    const [ines, maya] = list.getAllByTestId("shared-note");
    if (!ines || !maya) throw new Error("two notes expected");
    await expect(ines).toHaveTextContent("Ines");
    await expect(ines).toHaveTextContent("via assistant");
    await expect(ines).toHaveTextContent("Ash & Ink");
    await expect(maya).toHaveTextContent("Earlier every year?");
    await expect(maya).not.toHaveTextContent("via assistant");
    // One passage goes unquoted: it is the line tapped.
    await expect(list.queryByText(/In the afternoon/)).toBeNull();
    await expect(list.getByTestId("shared-others")).toHaveTextContent(
      "Jonah highlighted this too",
    );
    await expect(list.queryByTestId("shared-own-note")).toBeNull();
    await expect(tinted()).toBe(2);
  },
};

export const TwoPassagesAreEachQuotedOnce: Story = {
  play: async ({ canvas }) => {
    const list = await open(canvas, {
      ids: [3, 2, 1],
      passages: [
        { text: "The first three use the names of the months.", ids: [2, 1] },
        { text: "I do not know who taught me those.", ids: [3] },
      ],
    });
    await expect(list.getAllByText(/The first three/)).toHaveLength(1);
    await expect(list.getByText(/I do not know/)).toBeVisible();
    await expect(
      list.getAllByTestId("shared-note").map((n) => n.textContent),
    ).toEqual([
      expect.stringContaining("Ines"),
      expect.stringContaining("Maya"),
      expect.stringContaining("Lena"),
    ]);
    await expect(list.getByText("Everyone")).toBeVisible();
  },
};

export const NobodyWroteANote: Story = {
  beforeEach() {
    held = [JONAH, THEO];
  },
  play: async ({ canvas }) => {
    const list = await open(canvas, { ids: [14, 11] });
    await expect(list.queryByTestId("shared-note")).toBeNull();
    await expect(list.getByTestId("shared-others")).toHaveTextContent(
      "Theo and Jonah highlighted this",
    );
  },
};

const EIGHT = [
  MAYA,
  INES,
  LENA,
  ...["Rae", "Sam", "Kit"].map((name, i) =>
    aSharedNote({
      id: 4 + i,
      author: by(20 + i, name),
      epub_cfi_range: RANGE,
      created_at: 400 + i,
      ...note(`${name} has thoughts on this, and they run to a second line.`),
    }),
  ),
  OMAR,
  PRIYA,
];

const OWN = aWireHighlight({
  id: 90,
  color: "amber",
  epub_cfi_range: RANGE,
  note: "This is the whole book in one line.",
  note_html: "<p>This is the whole book in one line.</p>",
});

export const YourOwnNoteStaysInViewUnderEight: Story = {
  beforeEach() {
    held = EIGHT;
    r.annotations.highlights = [OWN];
  },
  play: async ({ canvas }) => {
    const list = await open(canvas, {
      ids: EIGHT.map((n) => n.id),
      passages: [{ text: "If I am wrong", ids: [6, 5, 4, 3, 2, 1] }],
      own: RANGE,
    });
    const own = await list.findByTestId("shared-own-note");
    await expect(own).toHaveTextContent("You");
    await expect(own).toHaveTextContent("This is the whole book in one line.");
    // Nothing to do to it here: the highlights list has the colours and actions.
    await expect(within(own).queryByRole("button")).toBeNull();

    const dialog = canvas.getByRole("dialog");
    const scroller = dialog.querySelector(".rd-shared-scroll");
    if (!scroller) throw new Error("no scroller");
    await waitFor(() =>
      expect(scroller.scrollHeight).toBeGreaterThan(scroller.clientHeight),
    );
    const within_ = (inner: Element) => {
      const a = inner.getBoundingClientRect();
      const b = dialog.getBoundingClientRect();
      return a.top >= b.top && a.bottom <= b.bottom + 1;
    };
    await expect(within_(own)).toBe(true);
    scroller.scrollTop = scroller.scrollHeight;
    await expect(within_(own)).toBe(true);
    await expect(dialog.getBoundingClientRect().bottom).toBeLessThanOrEqual(
      window.innerHeight,
    );
  },
};

export const ItClosesOnEscapeATapElsewhereAndAPageTurn: Story = {
  play: async ({ canvas, userEvent }) => {
    const line = { ids: [1], passages: [{ text: "x", ids: [1] }] };
    const gone = () =>
      waitFor(() => expect(canvas.queryByRole("dialog")).toBeNull());

    await open(canvas, line);
    await userEvent.keyboard("{Escape}");
    await gone();
    await expect(tinted()).toBeNull();

    await open(canvas, line);
    window.__omnibusOnSharedHighlightTap?.(JSON.stringify({ line: null }));
    await gone();

    await open(canvas, line);
    // The glue re-stating the page isn't a turn.
    window.__omnibusOnRelocate?.(epubRelocate({ cfi: SAVED_CFI, echo: true }));
    await expect(canvas.getByRole("dialog")).toBeVisible();
    await userEvent.click(canvas.getByRole("button", { name: "Next page" }));
    await gone();
  },
};

export const ASelectionTakesItsPlace: Story = {
  play: async ({ canvas }) => {
    await open(canvas, { ids: [1], passages: [{ text: "x", ids: [1] }] });
    window.__omnibusOnSelection?.(
      JSON.stringify({
        cfiRange: RANGE,
        text: "the rooms",
        rect: { x: 300, y: 200, width: 120 },
      }),
    );
    await waitFor(() => expect(canvas.queryByRole("dialog")).toBeNull());
    await expect(canvas.getByTestId("audience-seen-by")).toBeVisible();
  },
};

export const OnAPhoneItDocksAtTheFoot: Story = {
  ...atWidth(390),
  parameters: {
    ...atWidth(390).parameters,
    path: `/read/${UUID}`,
  },
  play: async ({ canvas }) => {
    await open(canvas, {
      ids: [2, 1],
      passages: [{ text: "x", ids: [2, 1] }],
    });
    const dialog = canvas.getByRole("dialog");
    const box = dialog.getBoundingClientRect();
    const page = dialog.closest(".rd-surface")?.getBoundingClientRect();
    if (!page) throw new Error("no reader");
    await expect(box.left - page.left).toBe(8);
    await expect(page.right - box.right).toBe(8);
    // Clear of the footer, and nowhere near the line tapped.
    await expect(page.bottom - box.bottom).toBeGreaterThan(50);
    await expect(page.bottom - box.bottom).toBeLessThan(90);
  },
};
