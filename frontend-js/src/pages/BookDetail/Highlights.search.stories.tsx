import type { Meta, StoryObj } from "@storybook/react-vite";
import { expect, type UserEventObject, waitFor, within } from "storybook/test";
import { toBookDetail } from "../../api";
import { ToastProvider } from "../../components/Toast/Toast";
import { aSharedNote, PEOPLE } from "../../testing/clubHandlers";
import {
  expectCountOverTheLine,
  expectReadingColumnClear,
  found,
  nth,
} from "../../testing/dom";
import { bookDetailHandlers, sharedNotesHandler } from "../../testing/handlers";
import {
  aWireHighlightIn,
  aWireReadingIn,
  type HighlightBook,
  highlightBookHandlers,
  PIRANESI_15,
  RED_RISING_512,
  withBook,
} from "../../testing/highlightBooks";
import { realPointer } from "../../testing/pointer";
import { atWidth } from "../../testing/viewport";
import { PHONE_QUERY } from "../../useMediaQuery";
import { Highlights } from "./Highlights";
import "./BookDetail.css";
import "./BookPage.css";

const meta = {
  title: "Pages/BookDetail/Highlights/Search",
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
type Play = NonNullable<Story["play"]>;
type Canvas = Parameters<Play>[0]["canvas"];

const SPOILER =
  '<span class="spoiler" role="button" tabindex="0" aria-expanded="false" aria-label="Reveal spoiler"><span class="spoiler-text" aria-hidden="true">fire</span></span>';

/** Five highlights in three of Piranesi's parts; "fire" is in a passage, a note, a link address and two spoilers. */
const SEARCHABLE: HighlightBook = {
  ...PIRANESI_15,
  highlights: [
    aWireHighlightIn(0, 2, {
      id: 1,
      text: "The fire spreads through the lower halls.",
      note: "She ||fire|| later.",
      note_html: `<p>She ${SPOILER} later.</p>`,
    }),
    aWireHighlightIn(1, 2, {
      id: 2,
      color: "rose",
      text: "Rain falls on the statues.",
      note: "fire imagery again",
      note_html: "<p>fire imagery again</p>",
    }),
    aWireHighlightIn(3, 2, {
      id: 3,
      text: "A tide rises in the east hall.",
      note: "[a link](https://fire.example)",
      note_html: '<p><a href="https://fire.example">a link</a></p>',
    }),
    aWireHighlightIn(5, 2, {
      id: 4,
      color: "blue",
      text: "A door opens onto the sea.",
      note: "||fire||",
      note_html: `<p>${SPOILER}</p>`,
    }),
    aWireHighlightIn(5, 4, { id: 5, text: "Nothing here to find." }),
  ],
};

/** The highlights whose only "fire" is in a link address or a spoiler. */
const HIDDEN_FIRE: HighlightBook = {
  ...SEARCHABLE,
  highlights: SEARCHABLE.highlights.filter((h) => h.id === 3 || h.id === 4),
};

/** Red Rising with "fire imagery again" as the note of 14 highlights, in chapters 5, 12, 17, 21, 25, 27 and 28. */
const FIRE_IN_SEVEN_CHAPTERS: HighlightBook = (() => {
  const wanted = new Map([
    [5, 1],
    [12, 1],
    [17, 3],
    [21, 2],
    [25, 1],
    [27, 2],
    [28, 4],
  ]);
  return {
    ...RED_RISING_512,
    highlights: RED_RISING_512.highlights.map((h) => {
      const left = wanted.get(h.spine_index ?? -1) ?? 0;
      if (left === 0) return h;
      wanted.set(h.spine_index ?? -1, left - 1);
      return {
        ...h,
        note: "fire imagery again",
        note_html: "<p>fire imagery again</p>",
      };
    }),
  };
})();

/** Types `query` into the search field, which on a phone waits behind a button. */
async function typeSearch(
  canvas: Canvas,
  userEvent: UserEventObject,
  query: string,
) {
  if (window.matchMedia(PHONE_QUERY).matches) {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Search highlights" }),
    );
  }
  await userEvent.type(
    await canvas.findByRole("searchbox", { name: "Search highlights" }),
    query,
  );
}

/** The ranges the page has marked as search matches. */
const marks = () =>
  [...(CSS.highlights.get("hl-search") ?? [])].filter(
    (range): range is Range => range instanceof Range,
  );

const idsOf = (cards: HTMLElement[]) => cards.map((c) => c.dataset.highlightId);

const listedIds = (canvas: Canvas) =>
  idsOf(canvas.queryAllByTestId("highlight-card"));

/** `expect`s exactly the highlights with `ids` to be listed, once the search has narrowed to them. */
const expectListed = (canvas: Canvas, ids: string[]) =>
  waitFor(() => expect(listedIds(canvas)).toEqual(ids));

const toggleOf = (row: HTMLElement) =>
  found(row.querySelector<HTMLElement>("h3 button"), "the row's header button");

const rowNames = (canvas: Canvas) =>
  canvas
    .getAllByTestId("chapter-row")
    .map((row) => toggleOf(row).getAttribute("aria-label"));

/** `expect`s every matching column of `map` to draw its matches as one bar, in place of its marks. */
async function expectMatchBars(map: HTMLElement) {
  const lit = within(map)
    .getAllByTestId("map-column")
    .filter((c) => !c.classList.contains("is-dim"));
  await expect(lit.length).toBeGreaterThan(0);
  for (const column of lit) {
    await expect(within(column).getAllByTestId("map-hit")).toHaveLength(1);
    await expect(within(column).queryByTestId("map-dot")).toBeNull();
    await expect(within(column).queryByTestId("map-bar")).toBeNull();
  }
  await expect(within(map).getAllByTestId("map-hit")).toHaveLength(lit.length);
}

/** `expect`s the match counts written over the bars on a wide map, and none on a phone's. */
async function expectCountsShownUnlessAPhone(map: HTMLElement) {
  const display = window.matchMedia(PHONE_QUERY).matches ? "none" : "block";
  for (const count of within(map).getAllByTestId("map-match")) {
    await expect(getComputedStyle(count).display).toBe(display);
  }
}

const playANoteMatch: Play = async ({ canvas, userEvent }) => {
  await typeSearch(canvas, userEvent, "fire");

  await expectListed(canvas, ["1", "2"]);
  // Every highlight was searched, and two match.
  await expect(canvas.getByTestId("highlights-count")).toHaveTextContent(
    "2 matches for “fire” in 5",
  );
  const map = canvas.getByTestId("book-map");
  await expect(map).toHaveAttribute("data-marks", "dots");
  await expectMatchBars(map);
  await expectCountsShownUnlessAPhone(map);
  const note = within(
    nth(canvas.getAllByTestId("highlight-card"), 1),
  ).getByTestId("highlight-note");
  await expect(note).toHaveTextContent("fire imagery again");
  await waitFor(() =>
    expect(marks().map((range) => range.toString())).toEqual(["fire", "fire"]),
  );
  // One mark is in the passage that holds "fire", the other in the note.
  const inNote = marks().filter((range) => note.contains(range.startContainer));
  await expect(inNote.map((range) => range.toString())).toEqual(["fire"]);
};

export const ASearchFindsANoteAndMarksTheMatch: Story = {
  ...atWidth(1440),
  ...withBook(SEARCHABLE),
  play: playANoteMatch,
};

export const ASearchFindsANoteAndMarksTheMatchOnAPhone: Story = {
  ...atWidth(390),
  ...withBook(SEARCHABLE),
  play: playANoteMatch,
};

const playNotesOnly: Play = async ({ canvas, userEvent }) => {
  await typeSearch(canvas, userEvent, "fire");
  await expectListed(canvas, ["1", "2"]);

  await userEvent.click(canvas.getByRole("button", { name: "Notes" }));

  // The first highlight matches only in its passage.
  await expectListed(canvas, ["2"]);
  await expect(canvas.getByRole("button", { name: "Notes" })).toHaveAttribute(
    "aria-pressed",
    "true",
  );
  await waitFor(() => expect(marks()).toHaveLength(1));
};

export const NotesScopeDropsAPassageOnlyMatch: Story = {
  ...atWidth(1440),
  ...withBook(SEARCHABLE),
  play: playNotesOnly,
};

export const NotesScopeDropsAPassageOnlyMatchOnAPhone: Story = {
  ...atWidth(390),
  ...withBook(SEARCHABLE),
  play: playNotesOnly,
};

const playHiddenFire: Play = async ({ canvas, userEvent }) => {
  await typeSearch(canvas, userEvent, "fire");

  await expect(
    await canvas.findByTestId("highlights-no-match"),
  ).toHaveTextContent("No highlights match");
  await expect(canvas.queryByTestId("highlight-card")).toBeNull();
  await expect(CSS.highlights.get("hl-search")?.size ?? 0).toBe(0);
};

export const FireOnlyInALinkOrASpoilerListsNothing: Story = {
  ...atWidth(1440),
  ...withBook(HIDDEN_FIRE),
  play: playHiddenFire,
};

export const FireOnlyInALinkOrASpoilerListsNothingOnAPhone: Story = {
  ...atWidth(390),
  ...withBook(HIDDEN_FIRE),
  play: playHiddenFire,
};

export const AMatchBesideASpoilerLeavesItHiddenAndUnmarked: Story = {
  ...atWidth(1440),
  ...withBook(SEARCHABLE),
  play: async ({ canvas, userEvent }) => {
    await typeSearch(canvas, userEvent, "fire");
    await expectListed(canvas, ["1", "2"]);

    const spoiler = within(
      nth(canvas.getAllByTestId("highlight-card"), 0),
    ).getByRole("button", { name: "Reveal spoiler" });
    await waitFor(() => expect(marks()).toHaveLength(2));

    await expect(spoiler).not.toHaveClass("revealed");
    await expect(spoiler).toHaveAttribute("aria-expanded", "false");
    for (const range of marks()) {
      await expect(spoiler.contains(range.startContainer)).toBe(false);
    }
  },
};

const mapMatchTexts = (map: HTMLElement) =>
  within(map)
    .queryAllByTestId("map-match")
    .map((count) => count.textContent);

async function expectFourteenInSeven({
  canvas,
  userEvent,
}: Parameters<Play>[0]) {
  await typeSearch(canvas, userEvent, "fire");

  const summary = await canvas.findByTestId("highlights-summary");
  await waitFor(() =>
    expect(summary).toHaveTextContent("14 matches in 7 chapters"),
  );
  await expect(summary).toHaveAttribute("role", "status");
  const map = canvas.getByTestId("book-map");
  const columns = within(map).getAllByTestId("map-column");
  // Chapters 5, 12, 17, 21, 25, 27 and 28 carry their match counts; the other 38 columns are dimmed.
  await expect(mapMatchTexts(map)).toEqual(["1", "1", "3", "2", "1", "2", "4"]);
  await expect(map).toHaveAttribute("data-marks", "bars");
  await expectMatchBars(map);
  await expectCountsShownUnlessAPhone(map);
  await expect(canvas.getByTestId("highlights-count")).toHaveTextContent(
    "14 matches for “fire” in 512",
  );
  await expect(
    columns.filter((c) => c.classList.contains("is-dim")),
  ).toHaveLength(38);
  await expect(
    columns
      .filter((c) => !c.classList.contains("is-dim"))
      .map((c) => within(c).queryByTestId("map-match") !== null),
  ).toEqual(Array(7).fill(true));
  // Only those seven chapters are listed, every one open and named for its matches, with no fold row or count of empty ones.
  await expect(rowNames(canvas)).toEqual([
    "Chapter 5, 1 match",
    "Chapter 12, 1 match",
    "Chapter 17, 3 matches",
    "Chapter 21, 2 matches",
    "Chapter 25, 1 match",
    "Chapter 27, 2 matches",
    "Chapter 28, 4 matches",
  ]);
  for (const row of canvas.getAllByTestId("chapter-row")) {
    await expect(toggleOf(row)).toHaveAttribute("aria-expanded", "true");
  }
  await expect(canvas.getAllByTestId("highlight-card")).toHaveLength(14);
  await expect(
    canvas.queryByRole("button", { name: /other chapters/ }),
  ).toBeNull();
  await expect(canvas.queryByTestId("chapters-without-highlights")).toBeNull();
  // The summary is the only line of words the search adds to the map.
  for (const leaf of [...map.querySelectorAll("*")].filter(
    (el) => el.childElementCount === 0 && el.textContent,
  )) {
    await expect(leaf.textContent).toMatch(/^(\d+|You · \d+%)$/);
  }
  await expect(canvas.getAllByText("14 matches in 7 chapters")).toHaveLength(1);
  return map;
}

export const FourteenMatchesInSevenChaptersNarrowTheMap: Story = {
  ...atWidth(1440),
  ...withBook(FIRE_IN_SEVEN_CHAPTERS),
  play: async (context) => {
    const map = await expectFourteenInSeven(context);
    const buttons = within(map).getAllByRole("button");

    // Dimmed columns are not buttons; the matching ones are named for their matches.
    await expect(buttons.map((b) => b.getAttribute("aria-label"))).toEqual([
      "Chapter 5, 1 highlight",
      "Chapter 12, 1 highlight",
      "Chapter 17, 3 highlights",
      "Chapter 21, 2 highlights",
      "Chapter 25, 1 highlight",
      "Chapter 27, 2 highlights",
      "Chapter 28, 4 highlights",
    ]);
  },
};

export const FourteenMatchesInSevenChaptersNarrowTheMapOnAPhone: Story = {
  ...atWidth(390),
  ...withBook(FIRE_IN_SEVEN_CHAPTERS),
  play: async (context) => {
    await expectFourteenInSeven(context);
  },
};

/** Red Rising with "fire" in the note of all nine highlights in Chapter 28, where the reader is. */
const FIRE_WHERE_YOU_READ: HighlightBook = {
  ...RED_RISING_512,
  highlights: RED_RISING_512.highlights.map((h) =>
    h.spine_index === 28
      ? { ...h, note: "fire again", note_html: "<p>fire again</p>" }
      : h,
  ),
};

/** A clubmate's note about fire in Chapter 28, beside the reader's own. */
const JORDANS_FIRE = aSharedNote({
  id: 900,
  book_uuid: RED_RISING_512.book.unique_identifier ?? "",
  author: { user_id: PEOPLE.theo, name: "Jordan", has_avatar: false },
  text: "The fire takes the mine.",
  note: "The fire is the point.",
  note_html: "<p>The fire is the point.</p>",
  spine_index: 28,
  chapter_title: "Chapter 28",
  book_position_bp: 6250,
});

const playLabelsClear: Play = async ({ canvas, userEvent }) => {
  const map = await canvas.findByTestId("book-map");
  await waitFor(() =>
    expect(within(map).getByTestId("map-faces")).toBeVisible(),
  );
  await expect(map).toHaveAttribute("data-marks", "bars");
  // The row names the highlight for whoever shared it, not a club.
  const row = found(
    canvas
      .getAllByTestId("chapter-row")
      .find((r) => r.querySelector(".cr-title")?.textContent === "Chapter 28"),
    "Chapter 28's row",
  );
  await expect(row.querySelector(".cr-club-count")?.textContent).toBe(
    "1 shared highlight",
  );
  await expectReadingColumnClear(map);

  await typeSearch(canvas, userEvent, "fire");

  // Ten matches stand the bar near the top of the plate, so the count, the faces and the label stack above it.
  await waitFor(() =>
    expect(
      within(map)
        .getAllByTestId("map-match")
        .map((m) => m.textContent),
    ).toEqual(["10"]),
  );
  await expect(canvas.getByTestId("highlights-count")).toHaveTextContent(
    "10 matches for “fire” in 513",
  );
  await expectReadingColumnClear(map);
  await expectCountOverTheLine(map);
};

export const TheReadersLabelClearsTheFacesAndTheCount: Story = {
  ...atWidth(1440),
  ...withBook(FIRE_WHERE_YOU_READ, sharedNotesHandler([JORDANS_FIRE])),
  play: playLabelsClear,
};

export const TheReadersLabelClearsTheFacesOnAPhone: Story = {
  ...atWidth(390),
  ...withBook(FIRE_WHERE_YOU_READ, sharedNotesHandler([JORDANS_FIRE])),
  play: playLabelsClear,
};

export const TheCountReadsOverTheReadersLine: Story = {
  ...atWidth(1440),
  // Halfway through Chapter 28, so the line stands at the column's centre, where its count is.
  ...withBook(
    { ...FIRE_WHERE_YOU_READ, progress: aWireReadingIn(28, 61) },
    sharedNotesHandler([JORDANS_FIRE]),
  ),
  play: async ({ canvas, userEvent }) => {
    const map = await canvas.findByTestId("book-map");
    await typeSearch(canvas, userEvent, "fire");
    const count = await waitFor(() => within(map).getByTestId("map-match"));
    await expect(count).toHaveTextContent("10");
    // The line rises through the count's height, at its middle.
    const line = within(map).getByTestId("map-marker").getBoundingClientRect();
    const numeral = count.getBoundingClientRect();
    await expect(line.left).toBeGreaterThan(numeral.left);
    await expect(line.right).toBeLessThan(numeral.right);
    await expect(line.top).toBeLessThan(numeral.top);
    await expectCountOverTheLine(map);
  },
};

/** The sRGB colour painted at each of `points` (viewport coordinates), read from a screenshot of `el`. */
async function paintedAt(el: HTMLElement, points: [number, number][]) {
  const { page } = await import("vitest/browser");
  const box = el.getBoundingClientRect();
  const png = await page.screenshot({ element: el, save: false });
  const bitmap = await createImageBitmap(
    new Blob([Uint8Array.from(atob(png), (c) => c.charCodeAt(0))], {
      type: "image/png",
    }),
  );
  const scale = bitmap.width / box.width;
  const ctx = new OffscreenCanvas(bitmap.width, bitmap.height).getContext("2d");
  if (!ctx) throw new Error("a 2D context is missing");
  ctx.drawImage(bitmap, 0, 0);
  return points.map(([x, y]) => [
    ...ctx
      .getImageData(
        Math.floor((x - box.left) * scale),
        Math.floor((y - box.top) * scale),
        1,
        1,
      )
      .data.slice(0, 3),
  ]);
}

/** `expect`s the count's backing to paint the same colour as the plate beside it, so it leaves no patch. */
async function expectCountBackingMatchesThePlate(column: HTMLElement) {
  const count = within(column).getByTestId("map-match");
  const plate = found(
    column.querySelector<HTMLElement>(".bm-plate"),
    "the column's plate",
  );
  const box = count.getBoundingClientRect();
  const y = box.top + box.height / 2;
  const onCount = Math.ceil(box.left) + 0.5;
  const onPlate = box.left - 3;
  const p = plate.getBoundingClientRect();
  await expect(onPlate > p.left && y > p.top && y < p.bottom).toBe(true);
  // The numeral's own strokes aren't the backing.
  count.style.color = "transparent";
  const [inside = [], beside = []] = await paintedAt(column, [
    [onCount, y],
    [onPlate, y],
  ]);
  count.style.color = "";
  // A gradient and a flat fill of one colour can round a channel apart; a hole in the tint is a dozen levels.
  const apart = beside.map((c, i) => Math.abs(c - (inside[i] ?? -255)));
  await expect(Math.max(...apart)).toBeLessThanOrEqual(1);
}

export const TheCountsBackingCarriesTheDotMapsPlateTint: Story = {
  ...atWidth(1440),
  // Halfway through Part One, whose two matches put the count inside the plate under the reader's line.
  ...withBook({ ...SEARCHABLE, progress: aWireReadingIn(0, 17) }),
  play: async ({ canvas, userEvent }) => {
    const map = await canvas.findByTestId("book-map");
    await expect(map).toHaveAttribute("data-marks", "dots");
    await typeSearch(canvas, userEvent, "fire");
    const count = await waitFor(() => within(map).getByTestId("map-match"));
    await expect(count).toHaveTextContent("2");
    await expectCountOverTheLine(map);
    const column = found(
      count.closest<HTMLElement>('[data-testid="map-column"]'),
      "the count's column",
    );
    await expectCountBackingMatchesThePlate(column);

    // A pointer over the plate deepens its tint, and the count's backing with it.
    const plate = within(column).getByRole("button");
    const atRest = getComputedStyle(plate).backgroundColor;
    await (await realPointer()).hover(plate);
    await waitFor(() =>
      expect(getComputedStyle(plate).backgroundColor).not.toBe(atRest),
    );
    await expectCountBackingMatchesThePlate(column);
  },
};

/** Jordan's note in Chapter 29, the column after the one the reader is in. */
const JORDAN_NEXT_DOOR = aSharedNote({
  ...JORDANS_FIRE,
  spine_index: 29,
  chapter_title: "Chapter 29",
  book_position_bp: 6300,
});

const playNeighboursFacesClear: Play = async ({ canvas }) => {
  const map = await canvas.findByTestId("book-map");
  await waitFor(() =>
    expect(within(map).getByTestId("map-faces")).toBeVisible(),
  );
  await expect(
    within(map).getByTestId("map-marker").closest('[data-testid="map-column"]'),
  ).not.toContainElement(within(map).getByTestId("map-faces"));
  await expectReadingColumnClear(map);
};

export const TheReadersLabelClearsTheNextChaptersFaces: Story = {
  ...atWidth(1440),
  ...withBook(RED_RISING_512, sharedNotesHandler([JORDAN_NEXT_DOOR])),
  play: playNeighboursFacesClear,
};

export const TheReadersLabelClearsTheNextChaptersFacesOnAPhone: Story = {
  ...atWidth(390),
  ...withBook(RED_RISING_512, sharedNotesHandler([JORDAN_NEXT_DOOR])),
  play: playNeighboursFacesClear,
};

/** Red Rising with "fire" in the note of all 37 highlights in Chapter 27, the chapter before the reader's. */
const FIRE_THE_CHAPTER_BEFORE: HighlightBook = {
  ...RED_RISING_512,
  highlights: RED_RISING_512.highlights.map((h) =>
    h.spine_index === 27
      ? { ...h, note: "fire again", note_html: "<p>fire again</p>" }
      : h,
  ),
};

export const TheReadersLabelClearsTheChapterBeforesCount: Story = {
  ...atWidth(1440),
  ...withBook(FIRE_THE_CHAPTER_BEFORE),
  play: async ({ canvas, userEvent }) => {
    const map = await canvas.findByTestId("book-map");
    await typeSearch(canvas, userEvent, "fire");
    await waitFor(() =>
      expect(
        within(map)
          .getAllByTestId("map-match")
          .map((m) => m.textContent),
      ).toEqual(["37"]),
    );
    await expectReadingColumnClear(map);
  },
};

const aColourGroup = (canvas: Canvas) =>
  within(canvas.getByRole("group", { name: "Colour" }));

const playOneColour: Play = async ({ canvas, userEvent }) => {
  const map = await canvas.findByTestId("book-map");
  await expect(within(map).getAllByTestId("map-dot")).toHaveLength(15);

  await userEvent.click(
    aColourGroup(canvas).getByRole("button", { name: "Filter rose" }),
  );

  // Piranesi has three rose highlights; the map and the cards show those and no others.
  await waitFor(() =>
    expect(within(map).getAllByTestId("map-dot")).toHaveLength(3),
  );
  for (const dot of within(map).getAllByTestId("map-dot")) {
    await expect(dot).toHaveAttribute("data-color", "rose");
  }
  const cards = canvas.getAllByTestId("highlight-card");
  await expect(cards).toHaveLength(3);
  for (const card of cards)
    await expect(card).toHaveAttribute("data-color", "rose");
  await expect(
    aColourGroup(canvas).getByRole("button", { name: "Filter rose" }),
  ).toHaveAttribute("aria-pressed", "true");

  await userEvent.click(
    aColourGroup(canvas).getByRole("button", { name: "All" }),
  );

  await waitFor(() =>
    expect(within(map).getAllByTestId("map-dot")).toHaveLength(15),
  );
  await expect(canvas.getAllByTestId("highlight-card")).toHaveLength(15);
};

export const ChoosingRoseLeavesOnlyRoseUntilAllIsChosen: Story = {
  ...atWidth(1440),
  play: playOneColour,
};

export const ChoosingRoseLeavesOnlyRoseUntilAllIsChosenOnAPhone: Story = {
  ...atWidth(390),
  play: playOneColour,
};

const playNoMatch: Play = async ({ canvas, userEvent }) => {
  await canvas.findByTestId("book-map");
  await userEvent.click(
    aColourGroup(canvas).getByRole("button", { name: "Filter rose" }),
  );
  await typeSearch(canvas, userEvent, "zzz");

  await expect(
    await canvas.findByTestId("highlights-no-match"),
  ).toHaveTextContent("No highlights match");
  await expect(canvas.queryByTestId("highlight-card")).toBeNull();

  await userEvent.click(canvas.getByRole("button", { name: "Clear filters" }));

  // Both the query and the colour are gone, and every highlight is listed again.
  await expect(canvas.queryByTestId("highlights-no-match")).toBeNull();
  // The button left with the message, so focus went to the search field rather than the page.
  await expect(
    canvas.getByRole("searchbox", { name: "Search highlights" }),
  ).toHaveFocus();
  await expect(
    canvas.getByRole("searchbox", { name: "Search highlights" }),
  ).toHaveValue("");
  await expect(
    aColourGroup(canvas).getByRole("button", { name: "All" }),
  ).toHaveAttribute("aria-pressed", "true");
  await expect(canvas.getAllByTestId("highlight-card")).toHaveLength(15);
};

export const NoMatchSaysSoAndClearsTheFilters: Story = {
  ...atWidth(1440),
  play: playNoMatch,
};

export const NoMatchSaysSoAndClearsTheFiltersOnAPhone: Story = {
  ...atWidth(390),
  play: playNoMatch,
};

const playOpenRule: Play = async ({ canvas, userEvent }) => {
  await typeSearch(canvas, userEvent, "fire");
  await waitFor(() =>
    expect(canvas.getAllByTestId("chapter-row")).toHaveLength(7),
  );
  const rows = canvas.getAllByTestId("chapter-row");
  const chapterSeventeen = toggleOf(nth(rows, 2));
  await expect(chapterSeventeen).toHaveAttribute(
    "aria-label",
    "Chapter 17, 3 matches",
  );

  await userEvent.click(chapterSeventeen);
  await userEvent.type(
    canvas.getByRole("searchbox", { name: "Search highlights" }),
    " i",
  );

  // One more word narrows nothing here, and the chapter the reader closed stays closed.
  await waitFor(() =>
    expect(canvas.getByTestId("highlights-summary")).toHaveTextContent(
      "14 matches in 7 chapters",
    ),
  );
  await expect(
    toggleOf(nth(canvas.getAllByTestId("chapter-row"), 2)),
  ).toHaveAttribute("aria-expanded", "false");

  await userEvent.click(canvas.getByRole("button", { name: "Clear search" }));

  // The open rule is back: the reading chapter alone, open, and the rest folded and closed.
  await waitFor(() =>
    expect(canvas.getAllByTestId("chapter-row")).toHaveLength(1),
  );
  await expect(
    toggleOf(nth(canvas.getAllByTestId("chapter-row"), 0)),
  ).toHaveAttribute("aria-label", "Chapter 28, 9 highlights");
  await expect(
    toggleOf(nth(canvas.getAllByTestId("chapter-row"), 0)),
  ).toHaveAttribute("aria-expanded", "true");
  await expect(
    canvas.getByRole("button", { name: /^27 other chapters · 503 highlights/ }),
  ).toHaveAttribute("aria-expanded", "false");
  await waitFor(() => expect(CSS.highlights.has("hl-search")).toBe(false));
};

export const ClearingASearchRestoresTheOpenRule: Story = {
  ...atWidth(1440),
  ...withBook(FIRE_IN_SEVEN_CHAPTERS),
  play: playOpenRule,
};

export const ClearingASearchRestoresTheOpenRuleOnAPhone: Story = {
  ...atWidth(390),
  ...withBook(FIRE_IN_SEVEN_CHAPTERS),
  play: playOpenRule,
};

export const TheSummaryIsInTheTreeBeforeTheFirstSearch: Story = {
  ...atWidth(1440),
  play: async ({ canvas }) => {
    const summary = await canvas.findByTestId("highlights-summary");

    // A live region has to be there before its words are, or the first result is never announced.
    await expect(summary).toHaveAttribute("role", "status");
    await expect(summary).toBeEmptyDOMElement();
    await expect(getComputedStyle(summary).display).not.toBe("none");
  },
};

export const AColourChipAnswersAPointerOverIt: Story = {
  ...atWidth(1440),
  play: async ({ canvas }) => {
    const chip = within(
      await canvas.findByRole("group", { name: "Colour" }),
    ).getByRole("button", { name: "Filter rose" });
    const atRest = getComputedStyle(chip).backgroundColor;

    const pointer = await realPointer();
    await pointer.hover(chip);

    await waitFor(() =>
      expect(getComputedStyle(chip).backgroundColor).not.toBe(atRest),
    );
  },
};
