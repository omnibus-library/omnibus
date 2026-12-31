import { expect, waitFor, within } from "storybook/test";
import type { SharedNote } from "../../api/generated/schemas";
import { aSharedNote, day, PEOPLE } from "../../testing/clubHandlers";
import { panelSlidIn } from "../BookDetail/BookTabs";
import { opened, story } from "./clubStoryMeta";

// What the Notes stories share: viewports, the notes they seed, and the ways into the tab.

type Canvas = ReturnType<typeof within>;
type User = { click: (e: Element) => Promise<void> };

/** A window `width` pixels wide, as a story's `globals` and `parameters` take it. */
export const windowOf = (width: number) => ({
  globals: { viewport: { value: "window", isRotated: false } },
  parameters: {
    path: "/clubs/1",
    viewport: {
      options: {
        window: {
          name: "Window",
          styles: { width: `${width}px`, height: "900px" },
        },
      },
    },
  },
});

const { ines, theo } = PEOPLE;

/** Maya's and Ines's notes in Chapter 1, Theo's in Chapter 2, four more ahead. */
export const THREE_NOTES = () => ({
  notes: [
    aSharedNote(),
    aSharedNote({
      id: 502,
      author: { user_id: ines, name: "Ines", has_avatar: false },
      by_assistant: true,
      color: "blue",
      text: "Entry for the First Day of the Fifth Month in the Year the Albatross came to the South-Western Halls",
      note: "He names the years after what happened in them.",
      note_html: "<p>He names the years after what happened in them.</p>",
      book_position_bp: 900,
      created_at: day(11, 15),
    }),
    aSharedNote({
      id: 503,
      author: { user_id: theo, name: "Theo", has_avatar: false },
      color: "green",
      text: "I am the Beloved Child of the House.",
      note: null,
      note_html: null,
      spine_index: 2,
      chapter_title: "Chapter 2",
      book_position_bp: 2100,
      created_at: day(11, 21),
    }),
  ],
  locked: 4,
});

/** Gives Sunday Readers `notes` and `locked` notes ahead. */
export const seedNotes = (notes: SharedNote[], locked = 0) => {
  const [club] = story.world.clubs;
  if (club) club.notes = { notes, locked };
};

export const withNotes = () => {
  const { notes, locked } = THREE_NOTES();
  seedNotes(notes, locked);
};

const COLOURS = ["amber", "green", "blue", "rose", "violet"] as const;
const PASSAGES = [
  "The Beauty of the House is immeasurable; its Kindness infinite.",
  "The tides rise through the Drowned Halls twice a day.",
  "A statue of a Faun smiles as if he knows the answer.",
  "I keep a list of the Dead and visit them on Tuesdays.",
  "The albatross came to the South-Western Halls.",
];
const WRITERS = [PEOPLE.maya, PEOPLE.ines, PEOPLE.sam, PEOPLE.theo];

/** `count` clubmates' notes in the chapter opening at spine `spine`, numbered from `first`. */
export const notesIn = (
  count: number,
  spine: number,
  first: number,
): SharedNote[] =>
  Array.from({ length: count }, (_, i) => {
    const writer = WRITERS[i % WRITERS.length] ?? PEOPLE.maya;
    return aSharedNote({
      id: first + i,
      author: {
        user_id: writer,
        name: story.world.people[writer] ?? "Maya",
        has_avatar: false,
      },
      color: COLOURS[i % COLOURS.length],
      text: PASSAGES[i % PASSAGES.length] ?? null,
      note: null,
      note_html: null,
      spine_index: spine,
      chapter_title: `Chapter ${spine / 2 + 1}`,
      book_position_bp: spine * 1000 + i,
      created_at: day(11, 1) + first + i,
    });
  });

export async function openNotes(canvas: Canvas, userEvent: User) {
  await opened(canvas);
  await userEvent.click(canvas.getByRole("tab", { name: "Highlights" }));
  await panelSlidIn();
  return within(await canvas.findByRole("tabpanel", { name: "Highlights" }));
}

/** Each note card's author line, in the order shown. */
export const authors = (panel: Canvas) =>
  panel
    .queryAllByTestId("highlight-card")
    .map(
      (card: HTMLElement) =>
        card.querySelector("[data-testid=highlight-author] .bp-quote-name")
          ?.textContent,
    );

/** Waits for the map, once the chapters have loaded. */
export async function mapOf(panel: Canvas) {
  const map = await panel.findByTestId("book-map");
  await waitFor(() => expect(map).toBeVisible());
  return map;
}

/** The chapter row titled `title`, if it is listed. */
export const row = (panel: Canvas, title: string) =>
  panel
    .queryAllByTestId("chapter-row")
    .find(
      (r: HTMLElement) => r.querySelector(".cr-title")?.textContent === title,
    );

/** Whether the chapter row titled `title` is open. */
export const rowOpen = (panel: Canvas, title: string) =>
  row(panel, title)?.querySelector(".cr-toggle")?.getAttribute("aria-expanded");

/** Each listed chapter row's title, in order. */
export const rowTitles = (panel: Canvas) =>
  panel
    .queryAllByTestId("chapter-row")
    .map((r: HTMLElement) => r.querySelector(".cr-title")?.textContent);

/** The "N other chapters" row, if the open rule folded any. */
export const fold = (panel: Canvas) =>
  panel.queryByRole("button", { name: /other chapters?/ });
