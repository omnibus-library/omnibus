import type { Meta, StoryContext, StoryObj } from "@storybook/react-vite";
import { HttpResponse, http } from "msw";
import {
  expect,
  fn,
  spyOn,
  type UserEventObject,
  waitFor,
  within,
} from "storybook/test";
import { toBookDetail } from "../../api";
import {
  getGetAlignmentMockHandler200,
  getGetEbookChaptersMockHandler200,
} from "../../api/generated/omnibus.msw";
import { ToastProvider } from "../../components/Toast/Toast";
import { fakeClipboard } from "../../testing/clipboard";
import { found, nth } from "../../testing/dom";
import {
  bookDetailHandlers,
  failing,
  hanging,
  highlightsHandlers,
  physicalHandlers,
} from "../../testing/handlers";
import { PIRANESI_15, withBook } from "../../testing/highlightBooks";
import { reduceMotion } from "../../testing/motion";
import { realPointer } from "../../testing/pointer";
import { withATouchScreen } from "../../testing/touch";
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
      <ToastProvider>
        <div className="bp-root">
          <Story />
        </div>
      </ToastProvider>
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
    // The tools stand without it.
    await expect(
      canvas.getByRole("button", { name: "Quote card" }),
    ).toBeInTheDocument();
    await expect(
      canvas.getByRole("button", { name: "Copy" }),
    ).toBeInTheDocument();
    await expect(
      canvas.getByRole("button", { name: "Highlight actions" }),
    ).toBeInTheDocument();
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
  ...atWidth(1440),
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
      await canvas.findByTestId("highlight-copy-feedback"),
    ).toHaveTextContent("Copied");
    await expect(navigator.clipboard.writeText).toHaveBeenCalledWith(
      "A station at the edge of the map hears something answer.",
    );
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

export const QuoteCardFlipsToTheShareFace: Story = {
  ...atWidth(1440),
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

    await userEvent.click(scope.getByRole("button", { name: "Quote card" }));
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
    const { card, scope, front, back } = await firstCard(canvas);
    await userEvent.click(scope.getByRole("button", { name: "Quote card" }));
    // Turned all the way, so the turn back takes its full 720 ms.
    const inner = found(card.querySelector(".bp-quote-inner"), "the card");
    await waitFor(
      () => expect(getComputedStyle(inner).transform).toMatch(/^matrix3d\(-1,/),
      { timeout: 3000 },
    );
    const turned = card.getBoundingClientRect().height;

    await userEvent.click(scope.getByRole("button", { name: "Flip back" }));

    await expect(front).not.toHaveAttribute("inert");
    await expect(back).toHaveAttribute("inert");
    await expect(
      scope.getByRole("button", { name: "Quote card" }),
    ).toHaveFocus();
    // The quote card keeps the card its height, unclipped, while it turns away.
    await expect(card).toHaveClass("is-turning-back");
    await expect(getComputedStyle(back).position).not.toBe("absolute");
    await expect(card.getBoundingClientRect().height).toBe(turned);
    // Only once the turn ends does the card size to its front again.
    await waitFor(() => expect(card).not.toHaveClass("is-turning-back"), {
      timeout: 3000,
    });
    await expect(getComputedStyle(back).position).toBe("absolute");
  },
};

export const FlipBackSizesToTheFrontAtOnceUnderReducedMotion: Story = {
  args: { book: PIRANESI },
  beforeEach: async ({ msw }) => {
    msw.use(...highlightsHandlers(PASSAGES));
    return await reduceMotion();
  },
  play: async ({ canvas, userEvent }) => {
    const { card, scope, back } = await firstCard(canvas);
    await userEvent.click(scope.getByRole("button", { name: "Quote card" }));

    await userEvent.click(scope.getByRole("button", { name: "Flip back" }));

    // No turn runs, so nothing would end one: the card is the front's height straight away.
    await expect(card).not.toHaveClass("is-turning-back");
    await expect(getComputedStyle(back).position).toBe("absolute");
  },
};

export const SaveImageOpensTheQuoteCardEditor: Story = {
  args: { book: PIRANESI },
  beforeEach({ msw }) {
    msw.use(...highlightsHandlers(PASSAGES));
  },
  play: async ({ canvas, userEvent }) => {
    const { scope } = await firstCard(canvas);
    await userEvent.click(scope.getByRole("button", { name: "Quote card" }));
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
      await canvas.findByRole("button", { name: "Quote card" }),
    ).toBeDisabled();
  },
};

/** Opens the first card's ⋯ menu and chooses Delete, which asks before it deletes. */
async function chooseDelete(
  canvas: ReturnType<typeof within>,
  userEvent: UserEventObject,
) {
  const card = within(nth(await canvas.findAllByTestId("highlight-card"), 0));
  await userEvent.click(
    card.getByRole("button", { name: "Highlight actions" }),
  );
  await userEvent.click(card.getByRole("menuitem", { name: "Delete" }));
}

const deleted: number[] = [];

export const DeleteWaitsForTheServer: Story = {
  ...atWidth(1440),
  beforeEach({ msw }) {
    deleted.length = 0;
    msw.use(...highlightsHandlers(PASSAGES, deleted));
  },
  play: async ({ canvas, userEvent }) => {
    await chooseDelete(canvas, userEvent);
    const dialog = canvas.getByRole("dialog", { name: "Delete this passage?" });
    await userEvent.click(
      within(dialog).getByRole("button", { name: "Cancel" }),
    );
    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();
    await expect(deleted).toEqual([]);

    await chooseDelete(canvas, userEvent);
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
  ...atWidth(1440),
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
    await chooseDelete(canvas, userEvent);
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
  ...atWidth(1440),
  beforeEach({ msw }) {
    msw.use(
      hanging("/api/highlights/:id", "delete"),
      ...highlightsHandlers(PASSAGES),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await chooseDelete(canvas, userEvent);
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

type Play = NonNullable<Story["play"]>;

const toolsOf = (card: HTMLElement) =>
  found(card.querySelector<HTMLElement>(".bp-quote-tools"), "the card's tools");

const opacityOf = (el: HTMLElement) => getComputedStyle(el).opacity;

export const AtRestACardShowsOnlyOpenInBook: Story = {
  ...atWidth(1440),
  beforeEach({ msw }) {
    msw.use(...highlightsHandlers(PASSAGES));
  },
  play: async ({ canvas }) => {
    const { card, scope } = await firstCard(canvas);
    const tools = toolsOf(card);

    await expect(
      scope.getByRole("link", { name: "Open in book" }),
    ).toBeVisible();
    await expect(opacityOf(tools)).toBe("0");

    // A pointer over the card brings the tools out, and off it they go again.
    const pointer = await realPointer();
    await pointer.hover(card);
    await waitFor(() => expect(opacityOf(tools)).toBe("1"));
    await pointer.unhover(card);
    await waitFor(() => expect(opacityOf(tools)).toBe("0"));
  },
};

export const TabbingOntoACardRevealsItsActionsInOrder: Story = {
  ...atWidth(1440),
  beforeEach({ msw }) {
    msw.use(...highlightsHandlers(PASSAGES));
  },
  play: async ({ canvas, userEvent }) => {
    const { card, scope } = await firstCard(canvas);
    const tools = toolsOf(card);
    await expect(opacityOf(tools)).toBe("0");

    card.focus();
    await userEvent.tab();

    // Hidden tools still take focus, and focus brings the group out.
    await expect(
      scope.getByRole("button", { name: "Quote card" }),
    ).toHaveFocus();
    await waitFor(() => expect(opacityOf(tools)).toBe("1"));
    await userEvent.tab();
    await expect(scope.getByRole("button", { name: "Copy" })).toHaveFocus();
    await userEvent.tab();
    await expect(
      scope.getByRole("button", { name: "Highlight actions" }),
    ).toHaveFocus();
    // Open in book closes the line, after the tools that float over it.
    await userEvent.tab();
    await expect(
      scope.getByRole("link", { name: "Open in book" }),
    ).toHaveFocus();
  },
};

const recolored: { id: number; color: string }[] = [];

const playRecolour: Play = async ({ canvas, userEvent }) => {
  const { card, scope } = await firstCard(canvas);
  const more = scope.getByRole("button", { name: "Highlight actions" });

  await userEvent.click(more);
  const amber = await scope.findByRole("menuitemradio", { name: "Amber" });
  await expect(amber).toHaveAttribute("aria-checked", "true");
  // The colour it already has asks the server for nothing.
  await userEvent.click(amber);
  await expect(card).toHaveAttribute("data-color", "amber");
  await expect(recolored).toEqual([]);

  await userEvent.click(more);
  await userEvent.click(
    await scope.findByRole("menuitemradio", { name: "Rose" }),
  );

  await waitFor(() => expect(card).toHaveAttribute("data-color", "rose"));
  await expect(recolored).toEqual([{ id: 1, color: "rose" }]);
};

export const RecolouringToRoseRepaintsTheCard: Story = {
  ...atWidth(1440),
  beforeEach({ msw }) {
    recolored.length = 0;
    msw.use(...highlightsHandlers(PASSAGES, [], recolored));
  },
  play: playRecolour,
};

export const RecolouringToRoseRepaintsTheCardOnAPhone: Story = {
  ...atWidth(390),
  beforeEach({ msw }) {
    recolored.length = 0;
    msw.use(...highlightsHandlers(PASSAGES, [], recolored));
  },
  play: playRecolour,
};

const playRecolourFailure: Play = async ({ canvas, userEvent }) => {
  const { card, scope } = await firstCard(canvas);

  await userEvent.click(
    scope.getByRole("button", { name: "Highlight actions" }),
  );
  await userEvent.click(
    await scope.findByRole("menuitemradio", { name: "Rose" }),
  );

  await expect(
    await canvas.findByText("Couldn’t recolour the passage: failed with 500"),
  ).toBeInTheDocument();
  await expect(card).toHaveAttribute("data-color", "amber");
};

const refusingRecolour = {
  beforeEach({ msw }: StoryContext) {
    msw.use(
      http.patch(
        "/api/highlights/:id/color",
        () => new HttpResponse("failed with 500", { status: 500 }),
      ),
      ...highlightsHandlers(PASSAGES),
    );
  },
};

export const ARefusedRecolourKeepsTheColourAndSaysSo: Story = {
  ...atWidth(1440),
  ...refusingRecolour,
  play: playRecolourFailure,
};

export const ARefusedRecolourKeepsTheColourAndSaysSoOnAPhone: Story = {
  ...atWidth(390),
  ...refusingRecolour,
  play: playRecolourFailure,
};

export const TheMenuOpensOverTheCardsBelow: Story = {
  ...atWidth(390),
  ...withBook(PIRANESI_15),
  play: async ({ canvas, userEvent }) => {
    const first = nth(await canvas.findAllByTestId("highlight-card"), 0);
    await userEvent.click(
      within(first).getByRole("button", { name: "Highlight actions" }),
    );
    const menu = await canvas.findByRole("menu", { name: "Highlight actions" });
    const item = within(menu).getByRole("menuitem", { name: "Delete" });
    item.scrollIntoView({ block: "center" });

    // Not clipped by its own card, nor hidden under the card below it.
    const box = item.getBoundingClientRect();
    await expect(
      document.elementFromPoint(
        box.left + box.width / 2,
        box.top + box.height / 2,
      ),
    ).toBe(item);
    // The click-away layer covers the window, not just the card the menu opened from.
    const scrim = found(menu.previousElementSibling, "the menu's scrim");
    const covered = scrim.getBoundingClientRect();
    await expect(covered.width).toBeGreaterThanOrEqual(window.innerWidth);
    await expect(covered.height).toBeGreaterThanOrEqual(window.innerHeight);
  },
};

const SPOILER_NOTE = {
  note: "She ||dies|| later.",
  note_html:
    '<p>She <span class="spoiler" role="button" tabindex="0" aria-expanded="false" aria-label="Reveal spoiler"><span class="spoiler-text" aria-hidden="true">dies</span></span> later.</p>',
};

const onATouchScreen = (
  highlights: Parameters<typeof highlightsHandlers>[0],
) => ({
  ...atWidth(390),
  beforeEach({ msw }: StoryContext) {
    deleted.length = 0;
    recolored.length = 0;
    msw.use(...highlightsHandlers(highlights, deleted, recolored));
    return withATouchScreen();
  },
});

/** Taps the first card's ⋯ button and returns the sheet it opens. */
async function openTheSheet(
  canvas: ReturnType<typeof within>,
  userEvent: UserEventObject,
) {
  const { scope } = await firstCard(canvas);
  await userEvent.click(
    scope.getByRole("button", { name: "Highlight actions" }),
  );
  return within(
    await canvas.findByRole("dialog", { name: "Highlight actions" }),
  );
}

export const ATouchScreenGetsAnActionsButtonNotTheTools: Story = {
  ...onATouchScreen([aWireHighlight({ id: 1, ...SPOILER_NOTE })]),
  play: async ({ canvas, userEvent }) => {
    const { card, scope } = await firstCard(canvas);

    // The button is always there to tap; the hover tools are not drawn at all, nor is Open in book.
    await expect(card.querySelector(".bp-quote-tools")).toBeNull();
    await expect(
      scope.queryByRole("link", { name: "Open in book" }),
    ).not.toBeInTheDocument();
    await expect(
      scope.getByRole("button", { name: "Highlight actions" }),
    ).toBeVisible();

    // A tap on a spoiler in the note reveals it and opens nothing.
    const spoiler = scope.getByRole("button", { name: "Reveal spoiler" });
    await userEvent.click(spoiler);
    await expect(spoiler).toHaveClass("revealed");
    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();

    // Only the button opens the actions, which are the tools and the rest of the menu's.
    const sheet = await openTheSheet(canvas, userEvent);
    // Open in book leads the sheet, since the card has no room for it.
    const open = sheet.getByRole("link", { name: "Open in book" });
    await expect(open).toHaveAttribute(
      "href",
      expect.stringContaining("/read/"),
    );
    await expect(
      found(open.parentElement?.firstElementChild, "the sheet's first action"),
    ).toBe(open);
    await expect(
      sheet.getByRole("button", { name: "Quote card" }),
    ).toBeEnabled();
    await expect(sheet.getByRole("button", { name: "Copy" })).toBeEnabled();
    await expect(
      sheet.getByRole("button", { name: "Recolour amber" }),
    ).toHaveAttribute("aria-pressed", "true");
    await expect(
      sheet.getByRole("button", { name: "Delete" }),
    ).toBeInTheDocument();
  },
};

export const RecolouringFromTheSheetRepaintsTheCard: Story = {
  ...onATouchScreen(PASSAGES),
  play: async ({ canvas, userEvent }) => {
    const { card } = await firstCard(canvas);
    const sheet = await openTheSheet(canvas, userEvent);

    await userEvent.click(sheet.getByRole("button", { name: "Recolour rose" }));

    await waitFor(() => expect(card).toHaveAttribute("data-color", "rose"));
    await expect(recolored).toEqual([{ id: 1, color: "rose" }]);
    await waitFor(() =>
      expect(canvas.queryByRole("dialog")).not.toBeInTheDocument(),
    );
  },
};

export const DeleteFromTheSheetAsksFirst: Story = {
  ...onATouchScreen(PASSAGES),
  play: async ({ canvas, userEvent }) => {
    const sheet = await openTheSheet(canvas, userEvent);

    await userEvent.click(sheet.getByRole("button", { name: "Delete" }));

    // The sheet is gone before the question comes up, so the two never share focus.
    await expect(
      await canvas.findByRole("dialog", { name: "Delete this passage?" }),
    ).toBeInTheDocument();
    await expect(
      canvas.queryByRole("dialog", { name: "Highlight actions" }),
    ).toBeNull();
    await expect(deleted).toEqual([]);
  },
};

export const QuoteCardFromTheSheetTurnsTheCard: Story = {
  ...onATouchScreen(PASSAGES),
  play: async ({ canvas, userEvent }) => {
    const { card, scope } = await firstCard(canvas);
    const sheet = await openTheSheet(canvas, userEvent);

    await userEvent.click(sheet.getByRole("button", { name: "Quote card" }));

    await waitFor(() => expect(card).toHaveClass("is-flipped"));
    await expect(
      scope.getByRole("button", { name: "Flip back" }),
    ).toHaveFocus();
  },
};

export const TheSheetsQuoteCardAndCopyNeedText: Story = {
  ...onATouchScreen([aWireHighlight({ text: null })]),
  play: async ({ canvas, userEvent }) => {
    const sheet = await openTheSheet(canvas, userEvent);

    await expect(
      sheet.getByRole("button", { name: "Quote card" }),
    ).toBeDisabled();
    await expect(sheet.getByRole("button", { name: "Copy" })).toBeDisabled();
  },
};

export const OnlyOneRecolourIsAskedAtATime: Story = {
  ...atWidth(1440),
  beforeEach({ msw }) {
    msw.use(
      hanging("/api/highlights/:id/color", "patch"),
      ...highlightsHandlers(PASSAGES),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const { scope } = await firstCard(canvas);
    const more = scope.getByRole("button", { name: "Highlight actions" });
    await userEvent.click(more);
    await userEvent.click(
      await scope.findByRole("menuitemradio", { name: "Rose" }),
    );

    // The first pick is still out, so a second would race it; the rest of the menu is as it was.
    await userEvent.click(more);
    await expect(
      await scope.findByRole("menuitemradio", { name: "Violet" }),
    ).toBeDisabled();
    await expect(scope.getByRole("menuitem", { name: "Delete" })).toBeEnabled();
  },
};

export const RecolouringOutOfTheColourFilterKeepsFocusOnTheList: Story = {
  ...atWidth(1440),
  ...withBook(PIRANESI_15),
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Filter rose" }),
    );
    await waitFor(() =>
      expect(canvas.getAllByTestId("highlight-card")).toHaveLength(3),
    );
    const first = within(nth(canvas.getAllByTestId("highlight-card"), 0));

    await userEvent.click(
      first.getByRole("button", { name: "Highlight actions" }),
    );
    await userEvent.click(
      await first.findByRole("menuitemradio", { name: "Amber" }),
    );

    // The card leaves the rose list with focus inside it; focus goes to another card, not to the page.
    await waitFor(() =>
      expect(canvas.getAllByTestId("highlight-card")).toHaveLength(2),
    );
    await expect(
      document.activeElement?.closest('[data-testid="highlight-card"]'),
    ).not.toBeNull();
  },
};

const copied: string[] = [];

export const CopyingFromTheSheetSaysCopied: Story = {
  ...atWidth(390),
  beforeEach({ msw }) {
    copied.length = 0;
    msw.use(...highlightsHandlers(PASSAGES));
    const restoreClipboard = fakeClipboard(copied);
    const restoreTouch = withATouchScreen();
    return () => {
      restoreTouch();
      restoreClipboard();
    };
  },
  play: async ({ canvas, userEvent }) => {
    const sheet = await openTheSheet(canvas, userEvent);

    await userEvent.click(sheet.getByRole("button", { name: "Copy" }));

    await expect(
      await sheet.findByTestId("highlight-sheet-copy-feedback"),
    ).toHaveTextContent("Copied");
    await expect(copied).toEqual([
      "A station at the edge of the map hears something answer.",
    ]);
  },
};

export const QuoteCardFromTheSheetTurnsTheCardUnderReducedMotion: Story = {
  ...atWidth(390),
  beforeEach: async ({ msw }) => {
    msw.use(...highlightsHandlers(PASSAGES));
    const restoreTouch = withATouchScreen();
    const restoreMotion = await reduceMotion();
    return async () => {
      restoreTouch();
      await restoreMotion();
    };
  },
  play: async ({ canvas, userEvent }) => {
    const errors = spyOn(console, "error");
    try {
      const { card, scope } = await firstCard(canvas);
      const sheet = await openTheSheet(canvas, userEvent);

      await userEvent.click(sheet.getByRole("button", { name: "Quote card" }));

      // The sheet has no exit to wait out, so the turn runs as soon as it is gone, with the focus it hands over.
      await waitFor(() => expect(card).toHaveClass("is-flipped"));
      await waitFor(() =>
        expect(scope.getByRole("button", { name: "Flip back" })).toHaveFocus(),
      );
      await expect(errors.mock.calls.flat().join(" ")).not.toMatch(/flushSync/);
    } finally {
      errors.mockRestore();
    }
  },
};

export const TheSheetKeepsItsFirstChoiceWhileItLeaves: Story = {
  ...onATouchScreen(PASSAGES),
  play: async ({ canvas, userEvent }) => {
    const { card } = await firstCard(canvas);
    const sheet = await openTheSheet(canvas, userEvent);
    const remove = sheet.getByRole("button", { name: "Delete" });

    await userEvent.click(sheet.getByRole("button", { name: "Quote card" }));

    // While it leaves nothing on it takes a tap, and a key on a button it still holds doesn't replace the first choice.
    await expect(
      getComputedStyle(
        canvas.getByRole("dialog", { name: "Highlight actions" }),
      ).pointerEvents,
    ).toBe("none");
    remove.focus();
    await userEvent.keyboard("{Enter}");

    await waitFor(() => expect(card).toHaveClass("is-flipped"));
    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();
    await expect(deleted).toEqual([]);
  },
};
