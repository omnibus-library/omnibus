import type { Meta, StoryObj } from "@storybook/react-vite";
import { HttpResponse, http } from "msw";
import { expect, fn, waitFor, within } from "storybook/test";
import { toBookDetail } from "../../api";
import {
  getGetAlignmentMockHandler200,
  getGetEbookChaptersMockHandler200,
} from "../../api/generated/omnibus.msw";
import {
  bookDetailHandlers,
  failing,
  hanging,
  highlightsHandlers,
  physicalHandlers,
} from "../../testing/handlers";
import { atWidth } from "../../testing/viewport";
import {
  aWireAlignment,
  aWireBook,
  aWireChapterList,
  aWireFile,
  aWireHighlight,
  aWireWishlist,
} from "../../testing/wire";
import { Highlights } from "./Highlights";
import "./BookDetail.css";
import "./BookPage.css";

const UUID = "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0";

const PASSAGES = [
  aWireHighlight({ id: 1, note: "Remember this one." }),
  aWireHighlight({
    id: 2,
    color: "blue",
    text: "The crew must decide whether to reply.",
    epub_cfi_range: "pdf:3:72.0,710.2,172.0,710.2,72.0,700.0,172.0,700.0",
  }),
];

const meta = {
  title: "Pages/BookDetail/Highlights",
  component: Highlights,
  decorators: [
    (Story) => (
      <div className="bp-root">
        <Story />
      </div>
    ),
  ],
  args: {
    book: toBookDetail(
      aWireBook({ formats: ["EPUB"], book_files: [aWireFile()] }),
    ),
  },
  beforeEach({ msw }) {
    msw.use(
      getGetAlignmentMockHandler200(
        aWireAlignment({
          ebook: {
            total_chars: 100,
            chapters: [
              { title: "Front matter", percent: 0, spine_index: 0 },
              { title: "Chapter One", percent: 10, spine_index: 2 },
            ],
          },
        }),
      ),
      ...bookDetailHandlers(aWireBook()),
    );
  },
} satisfies Meta<typeof Highlights>;

export default meta;
type Story = StoryObj<typeof meta>;

export const Loading: Story = {
  beforeEach({ msw }) {
    msw.use(hanging("/api/highlights/book/:uuid"));
  },
  play: async ({ canvas }) => {
    await expect(
      canvas.getByRole("heading", { name: "Highlights" }),
    ).toBeInTheDocument();
    await expect(canvas.getByText("Finding your passages")).toBeInTheDocument();
    await expect(
      canvas.queryByTestId("highlights-empty"),
    ).not.toBeInTheDocument();
  },
};

export const Failing: Story = {
  beforeEach({ msw }) {
    msw.use(failing("get", "/api/highlights/book/:uuid", 500));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByTestId("highlights-error"),
    ).toHaveTextContent("Your saved passages didn’t load");
    await expect(
      canvas.queryByTestId("highlights-empty"),
    ).not.toBeInTheDocument();
  },
};

export const Empty: Story = {
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByTestId("highlights-empty"),
    ).toHaveTextContent(
      "No highlights yetHighlight while you read to keep passages here.",
    );
    await expect(canvas.queryByTestId("highlights-count")).toBeNull();
  },
};

export const Passages: Story = {
  beforeEach({ msw }) {
    msw.use(...highlightsHandlers(PASSAGES));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByRole("heading", { name: "Highlights 2" }),
    ).toBeInTheDocument();
    // The count shows before the cards do, which wait for the book's structure.
    const [first, second] = await canvas.findAllByTestId("highlight-card");
    await expect(first).toHaveAttribute("data-color", "amber");
    // The share face repeats the passage, so the front is read on its own.
    await expect(
      within(
        within(first as HTMLElement).getByTestId("highlight-front"),
      ).getByText("A station at the edge of the map hears something answer."),
    ).toBeInTheDocument();
    await expect(
      within(first as HTMLElement).getByTestId("highlight-note"),
    ).toHaveTextContent("Remember this one.");
    await waitFor(() =>
      expect(
        within(first as HTMLElement).getByTestId("highlight-meta"),
      ).toHaveTextContent(/^Chapter One · \w+ \d+, 2025$/),
    );
    await expect(
      within(second as HTMLElement).getByTestId("highlight-meta"),
    ).toHaveTextContent(/^Page 4 · /);
  },
};

export const ANoteShowsItsMarkdown: Story = {
  beforeEach({ msw }) {
    msw.use(
      ...highlightsHandlers([
        aWireHighlight({
          id: 1,
          note: "Remember **this** one.",
          note_html: "<p>Remember <strong>this</strong> one.</p>",
        }),
      ]),
    );
  },
  play: async ({ canvas }) => {
    const note = await canvas.findByTestId("highlight-note");

    await expect(note).toHaveTextContent(/^Remember this one\.$/);
    await expect(within(note).getByText("this").tagName).toBe("STRONG");
  },
};

export const ANoteWithABigHeadingAndWideCodeStaysInsideItsCard: Story = {
  beforeEach({ msw }) {
    msw.use(
      ...highlightsHandlers([
        aWireHighlight({
          id: 1,
          note: "# Big",
          note_html: `<h1>Big</h1><p>${"w".repeat(120)}</p><pre><code>${"x".repeat(200)}</code></pre><img alt="wide" width="900" height="30" src="data:image/gif;base64,R0lGODlhAQABAAAAACw=">`,
        }),
      ]),
    );
  },
  play: async ({ canvas }) => {
    const note = await canvas.findByTestId("highlight-note");

    await expect(
      getComputedStyle(within(note).getByRole("heading")).fontSize,
    ).toBe(getComputedStyle(note).fontSize);
    // The card clips what overflows it, so it is the note that shows whether anything did.
    await expect(note.scrollWidth).toBeLessThanOrEqual(note.clientWidth);
    // The code wraps in place: no scroll region of its own to reach by keyboard.
    const code = note.querySelector("pre");
    if (!code) throw new Error("the note has no code block");
    await expect(code.scrollWidth).toBeLessThanOrEqual(code.clientWidth);
  },
};

export const OpensTheReaderAtThePassage: Story = {
  beforeEach({ msw }) {
    msw.use(...highlightsHandlers(PASSAGES));
  },
  play: async ({ canvas }) => {
    const links = await canvas.findAllByRole("link", {
      name: "Open in book",
    });

    await expect(links[0]).toHaveAttribute(
      "href",
      `/read/${UUID}?cfi=epubcfi%28%2F6%2F6%21%2F4%2F2%2C%2F1%3A0%2C%2F1%3A20%29`,
    );
    await expect(links[1]).toHaveAttribute("href", `/pdf/${UUID}?page=4`);
  },
};

export const WithoutAnAnchor: Story = {
  beforeEach({ msw }) {
    msw.use(...highlightsHandlers([aWireHighlight({ epub_cfi_range: null })]));
  },
  play: async ({ canvas }) => {
    await expect(await canvas.findByTestId("highlight-meta")).toHaveTextContent(
      /^\w+ \d+, 2025$/,
    );
    await expect(
      canvas.queryByRole("link", { name: "Open in book" }),
    ).not.toBeInTheDocument();
  },
};

export const WithoutText: Story = {
  beforeEach({ msw }) {
    msw.use(...highlightsHandlers([aWireHighlight({ text: null })]));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText("(highlighted passage)"),
    ).toBeInTheDocument();
    await expect(canvas.getByRole("button", { name: "Copy" })).toBeDisabled();
  },
};

export const CopiesThePassage: Story = {
  beforeEach({ msw }) {
    msw.use(...highlightsHandlers([PASSAGES[0] as (typeof PASSAGES)[number]]));
    // The real clipboard needs a focused document, which a test page isn't.
    const original = navigator.clipboard;
    const writeText = fn(async () => {});
    Object.defineProperty(navigator, "clipboard", {
      value: { writeText },
      configurable: true,
    });
    return () =>
      Object.defineProperty(navigator, "clipboard", {
        value: original,
        configurable: true,
      });
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: "Copy" }));

    await expect(
      await canvas.findByRole("button", { name: "Copied" }),
    ).toBeInTheDocument();
    await expect(navigator.clipboard.writeText).toHaveBeenCalledWith(
      "A station at the edge of the map hears something answer.",
    );
  },
};

export const CopyingAgainRestartsTheCopiedLabel: Story = {
  beforeEach({ msw }) {
    msw.use(...highlightsHandlers([PASSAGES[0] as (typeof PASSAGES)[number]]));
    const original = navigator.clipboard;
    Object.defineProperty(navigator, "clipboard", {
      value: { writeText: async () => {} },
      configurable: true,
    });
    return () =>
      Object.defineProperty(navigator, "clipboard", {
        value: original,
        configurable: true,
      });
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("button", { name: "Copy" }));
    await canvas.findByRole("button", { name: "Copied" });
    await new Promise((resolve) => setTimeout(resolve, 1000));
    await userEvent.click(canvas.getByRole("button", { name: "Copied" }));

    // Past the first press's 1.5 s, but not the second's.
    await new Promise((resolve) => setTimeout(resolve, 700));
    await expect(
      canvas.getByRole("button", { name: "Copied" }),
    ).toBeInTheDocument();

    await expect(
      await canvas.findByRole("button", { name: "Copy" }, { timeout: 2000 }),
    ).toBeInTheDocument();
  },
};

const PIRANESI = toBookDetail(
  aWireBook({
    formats: ["EPUB"],
    book_files: [aWireFile()],
    title: "Piranesi",
    creators: [{ name: "Susanna Clarke" }],
  }),
);

/** The first card, with its two faces and the box they turn in. */
const firstCard = async (canvas: ReturnType<typeof within>) => {
  const card = (await canvas.findAllByTestId("highlight-card"))[0];
  const scope = within(card as HTMLElement);
  return {
    card: card as HTMLElement,
    scope,
    front: scope.getByTestId("highlight-front"),
    back: scope.getByTestId("highlight-back"),
  };
};

export const MakeQuoteCardFlipsToTheShareFace: Story = {
  args: { book: PIRANESI },
  beforeEach({ msw }) {
    msw.use(...highlightsHandlers(PASSAGES));
  },
  play: async ({ canvas, userEvent }) => {
    const { card, scope, front, back } = await firstCard(canvas);
    await expect(front).not.toHaveAttribute("inert");
    await expect(back).toHaveAttribute("inert");
    // A card off the page is skipped until it is seen, but one that is turning is never clipped.
    await expect(getComputedStyle(card).contentVisibility).toBe("auto");

    await userEvent.click(
      scope.getByRole("button", { name: "Make quote card" }),
    );
    await expect(getComputedStyle(card).contentVisibility).toBe("visible");

    // The share face is the live one; the front can neither be tabbed to nor read.
    await expect(front).toHaveAttribute("inert");
    await expect(back).not.toHaveAttribute("inert");
    await expect(
      scope.getByRole("button", { name: "Flip back" }),
    ).toHaveFocus();
    await expect(back).toHaveTextContent(
      "A station at the edge of the map hears something answer.",
    );
    await expect(back).toHaveTextContent("Piranesi · Susanna Clarke");
    // The turn takes 720 ms and ends facing away from the front.
    const inner = card.querySelector(".bp-quote-inner") as HTMLElement;
    await waitFor(
      () => expect(getComputedStyle(inner).transform).toMatch(/^matrix3d\(-1,/),
      { timeout: 3000 },
    );
    // The other card stays as it was.
    await expect(
      within(
        canvas.getAllByTestId("highlight-card")[1] as HTMLElement,
      ).getByTestId("highlight-back"),
    ).toHaveAttribute("inert");
  },
};

export const FlipBackReturnsToTheFront: Story = {
  args: { book: PIRANESI },
  beforeEach({ msw }) {
    msw.use(...highlightsHandlers(PASSAGES));
  },
  play: async ({ canvas, userEvent }) => {
    const { scope, front, back } = await firstCard(canvas);
    await userEvent.click(
      scope.getByRole("button", { name: "Make quote card" }),
    );

    await userEvent.click(scope.getByRole("button", { name: "Flip back" }));

    await expect(front).not.toHaveAttribute("inert");
    await expect(back).toHaveAttribute("inert");
    await expect(
      scope.getByRole("button", { name: "Make quote card" }),
    ).toHaveFocus();
  },
};

export const SaveImageOpensTheQuoteCardEditor: Story = {
  args: { book: PIRANESI },
  beforeEach({ msw }) {
    msw.use(...highlightsHandlers(PASSAGES));
  },
  play: async ({ canvas, userEvent }) => {
    const { scope } = await firstCard(canvas);
    await userEvent.click(
      scope.getByRole("button", { name: "Make quote card" }),
    );
    const save = scope.getByRole("button", { name: "Save image…" });

    await userEvent.click(save);

    const dialog = canvas.getByRole("dialog", { name: "Make a quote card" });
    await expect(
      within(dialog).getByTestId("quote-preview-body"),
    ).toHaveTextContent(
      /^A station at the edge of the map hears something answer\.$/,
    );
    await expect(
      within(dialog).getByText("Susanna Clarke"),
    ).toBeInTheDocument();
    await expect(within(dialog).getByText("Piranesi")).toBeInTheDocument();
    await waitFor(() => expect(dialog).toHaveFocus());

    await userEvent.keyboard("{Escape}");

    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();
    // The card is still turned over, and focus is back where it left.
    await waitFor(() => expect(save).toHaveFocus());
  },
};

export const QuoteCardNeedsText: Story = {
  beforeEach({ msw }) {
    msw.use(...highlightsHandlers([aWireHighlight({ text: null })]));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByRole("button", { name: "Make quote card" }),
    ).toBeDisabled();
  },
};

const deleted: number[] = [];

export const DeleteWaitsForTheServer: Story = {
  beforeEach({ msw }) {
    deleted.length = 0;
    msw.use(...highlightsHandlers(PASSAGES, deleted));
  },
  play: async ({ canvas, userEvent }) => {
    const [firstDelete] = await canvas.findAllByRole("button", {
      name: "Delete highlight",
    });

    await userEvent.click(firstDelete as HTMLElement);
    const dialog = canvas.getByRole("dialog", { name: "Delete this passage?" });
    await userEvent.click(
      within(dialog).getByRole("button", { name: "Cancel" }),
    );
    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();
    await expect(deleted).toEqual([]);

    await userEvent.click(
      canvas.getAllByRole("button", {
        name: "Delete highlight",
      })[0] as HTMLElement,
    );
    await userEvent.click(canvas.getByRole("button", { name: "Delete" }));

    await waitFor(() => expect(deleted).toEqual([1]));
    await expect(
      await canvas.findByRole("heading", { name: "Highlights 1" }),
    ).toBeInTheDocument();
    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();
    await expect(canvas.getAllByTestId("highlight-card")).toHaveLength(1);
  },
};

export const DeleteFailureKeepsTheRow: Story = {
  beforeEach({ msw }) {
    msw.use(
      http.delete(
        "/api/highlights/:id",
        () => new HttpResponse("failed with 500", { status: 500 }),
      ),
      ...highlightsHandlers(PASSAGES),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      (
        await canvas.findAllByRole("button", { name: "Delete highlight" })
      )[0] as HTMLElement,
    );
    await userEvent.click(canvas.getByRole("button", { name: "Delete" }));

    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "Couldn’t delete the passage: failed with 500",
    );
    await expect(canvas.getByRole("dialog")).toBeInTheDocument();
    await expect(canvas.getAllByTestId("highlight-card")).toHaveLength(2);

    // The failure ended the wait, so the dialog can be dismissed again.
    const dialog = canvas.getByRole("dialog");
    await waitFor(() =>
      expect(dialog).toContainElement(document.activeElement as HTMLElement),
    );
    await userEvent.keyboard("{Escape}");
    await waitFor(() =>
      expect(canvas.queryByRole("dialog")).not.toBeInTheDocument(),
    );
  },
};

export const DeleteInFlightIgnoresEscape: Story = {
  beforeEach({ msw }) {
    msw.use(
      hanging("/api/highlights/:id", "delete"),
      ...highlightsHandlers(PASSAGES),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      (
        await canvas.findAllByRole("button", { name: "Delete highlight" })
      )[0] as HTMLElement,
    );
    await userEvent.click(canvas.getByRole("button", { name: "Delete" }));
    await expect(
      await canvas.findByRole("button", { name: "Deleting…" }),
    ).toBeDisabled();

    // Aim at the dialog itself: a disabled button takes the keys of nobody.
    canvas.getByRole("dialog").focus();
    await userEvent.keyboard("{Escape}");

    await expect(canvas.getByRole("dialog")).toBeInTheDocument();
  },
};

export const WishlistOnlyBookKeepsNoLines: Story = {
  args: { book: toBookDetail(aWireBook({ formats: [] })) },
  beforeEach({ msw }) {
    msw.use(...physicalHandlers({ wishlist: aWireWishlist() }));
  },
  play: async ({ canvas, canvasElement }) => {
    // The wishlist read lands after the first draw, which is the empty feed's.
    await waitFor(() =>
      expect(canvas.getByTestId("highlights-empty")).toHaveTextContent(
        "Highlight while you read to keep lines here.",
      ),
    );
    await expect(canvas.getByTestId("highlights-empty")).toHaveTextContent(
      "Find a copy first",
    );
    // Check-in is "adding a copy you own" now, everywhere a reader reads it.
    await expect(canvasElement.textContent).not.toMatch(/\bcheck[\s-]?in\b/i);
    await expect(
      canvas.queryByTestId("highlights-section"),
    ).not.toBeInTheDocument();
  },
};

const LONG_QUOTE =
  "There are maps that tell you where you are, she thought, and maps that tell you who you were when you got there, and the crew spent the whole night arguing over which of the two the station had been sending.";
const LONG_NOTE =
  "Remember this one when the second act turns: the signal answers a little earlier each night, and nobody on the crew agrees on why, so every theory in the margins is worth keeping.";

/** The width `el`'s own font gives 62ch, read from a probe inside it. */
function measureOf(el: HTMLElement) {
  const probe = document.createElement("div");
  probe.style.width = "62ch";
  el.append(probe);
  const { width } = probe.getBoundingClientRect();
  probe.remove();
  return width;
}

export const QuoteAndNoteHoldAReadingMeasureOnAWidePanel: Story = {
  ...atWidth(1440),
  beforeEach({ msw }) {
    msw.use(
      ...highlightsHandlers([
        aWireHighlight({ id: 1, text: LONG_QUOTE, note: LONG_NOTE }),
      ]),
      // One undivided document has no map or rows, so the card is the full-width one.
      getGetAlignmentMockHandler200(aWireAlignment()),
      getGetEbookChaptersMockHandler200(
        aWireChapterList({ spine_count: 1, chapters: [] }),
      ),
    );
  },
  play: async ({ canvas }) => {
    const card = await canvas.findByTestId("highlight-card");
    // The text is on the back face too, so the front's is the one measured.
    const quote = within(within(card).getByTestId("highlight-front")).getByText(
      LONG_QUOTE,
    );
    const note = within(card).getByTestId("highlight-note");

    for (const text of [quote, note]) {
      await expect(text.getBoundingClientRect().width).toBeLessThanOrEqual(
        measureOf(text) + 1,
      );
    }
    // Only the text is held to a measure; the card still spans the panel.
    await expect(card.getBoundingClientRect().width).toBeGreaterThan(
      quote.getBoundingClientRect().width * 1.2,
    );
  },
};
