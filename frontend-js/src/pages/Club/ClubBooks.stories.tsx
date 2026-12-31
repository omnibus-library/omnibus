import type { Meta, StoryObj } from "@storybook/react-vite";
import { expect, fireEvent, waitFor, within } from "storybook/test";
import {
  CLUB_BOOKS,
  day,
  hardScience,
  PEOPLE,
  sundayReaders,
} from "../../testing/clubHandlers";
import { panelSlidIn } from "../BookDetail/BookTabs";
import type { Club } from "./Club";
import { clubMeta, opened, story, writes } from "./clubStoryMeta";

const meta = {
  ...clubMeta,
  title: "Pages/Club/Books",
} satisfies Meta<typeof Club>;

export default meta;
type Story = StoryObj<typeof meta>;

type Canvas = ReturnType<typeof within>;

async function openBooks(
  canvas: Canvas,
  userEvent: { click: (e: Element) => Promise<void> },
  name = "Sunday Readers",
) {
  await opened(canvas, name);
  await userEvent.click(canvas.getByRole("tab", { name: "Books" }));
  await panelSlidIn();
  return within(await canvas.findByRole("tabpanel", { name: "Books" }));
}

const titles = (panel: Canvas) =>
  panel
    .getAllByTestId("club-suggestion")
    .map(
      (row: HTMLElement) =>
        row.querySelector(".club-search-title")?.textContent,
    );

const { ada, theo, maya, jonah } = PEOPLE;

export const TheOwnerReordersUpNextFromTheKeyboard: Story = {
  play: async ({ canvas, userEvent }) => {
    const panel = await openBooks(canvas, userEvent);
    await expect(titles(panel)).toEqual([
      "Babel",
      "Hyperion",
      "The Three-Body Problem",
    ]);
    await expect(panel.getByText("Drag to order")).toBeVisible();

    panel.getByRole("button", { name: "Move Hyperion, number 2" }).focus();
    await userEvent.keyboard("{ArrowUp}");

    await waitFor(() =>
      expect(writes).toEqual([
        {
          method: "PUT",
          path: "/api/clubs/1/suggestions/order",
          body: {
            book_uuids: [
              CLUB_BOOKS.hyperion.uuid,
              CLUB_BOOKS.babel.uuid,
              CLUB_BOOKS.threeBody.uuid,
            ],
          },
        },
      ]),
    );
    await waitFor(() =>
      expect(titles(panel)).toEqual([
        "Hyperion",
        "Babel",
        "The Three-Body Problem",
      ]),
    );
  },
};

export const TheOwnerDragsABookToAnyPlace: Story = {
  play: async ({ canvas, userEvent }) => {
    const panel = await openBooks(canvas, userEvent);
    const rows = panel.getAllByTestId("club-suggestion");
    const [first, , last] = rows;
    if (!first || !last) throw new Error("expected three suggestions");

    fireEvent.dragStart(last, { dataTransfer: new DataTransfer() });
    fireEvent.dragEnter(first);
    fireEvent.drop(first, { dataTransfer: new DataTransfer() });
    fireEvent.dragEnd(last);

    await waitFor(() =>
      expect(titles(panel)).toEqual([
        "The Three-Body Problem",
        "Babel",
        "Hyperion",
      ]),
    );
    await waitFor(() =>
      expect(writes.at(-1)?.path).toBe("/api/clubs/1/suggestions/order"),
    );
  },
};

export const AMemberRemovesOnlyTheirOwnSuggestions: Story = {
  parameters: { path: "/clubs/2" },
  beforeEach() {
    story.world.clubs = [
      hardScience({
        members: [theo, maya, jonah, ada],
        invitations: [],
        upNext: [
          { uuid: CLUB_BOOKS.babel.uuid, by: theo },
          { uuid: CLUB_BOOKS.hyperion.uuid, by: ada },
        ],
      }),
    ];
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openBooks(canvas, userEvent, "Hard Science");
    // A member sees no handles, and Remove only beside what they suggested.
    await expect(
      panel.queryByRole("button", { name: /^Move/ }),
    ).not.toBeInTheDocument();
    await expect(panel.queryByText("Drag to order")).not.toBeInTheDocument();
    await expect(
      panel.queryByRole("button", { name: "Remove Babel" }),
    ).not.toBeInTheDocument();

    await userEvent.click(
      panel.getByRole("button", { name: "Remove Hyperion" }),
    );

    await waitFor(() =>
      expect(writes).toEqual([
        {
          method: "DELETE",
          path: `/api/clubs/2/suggestions/${CLUB_BOOKS.hyperion.uuid}`,
        },
      ]),
    );
    await waitFor(() => expect(titles(panel)).toEqual(["Babel"]));
  },
};

export const SuggestingABookSearchesTheLibrary: Story = {
  play: async ({ canvas, userEvent }) => {
    const panel = await openBooks(canvas, userEvent);
    await userEvent.click(
      panel.getByRole("button", { name: "Suggest a book" }),
    );
    const dialog = within(
      canvas.getByRole("dialog", { name: "Suggest a book" }),
    );

    await userEvent.type(
      dialog.getByRole("searchbox", { name: "Search the library" }),
      "a",
    );
    // What is on up next, or being read, can't be suggested again.
    await expect(await dialog.findByText("Reading now")).toBeVisible();
    await expect(
      dialog.queryByRole("button", { name: "Suggest Babel" }),
    ).not.toBeInTheDocument();
    await userEvent.click(
      dialog.getByRole("button", { name: "Suggest The Martian" }),
    );

    await waitFor(() =>
      expect(writes).toEqual([
        {
          method: "POST",
          path: "/api/clubs/1/suggestions",
          body: { book_uuid: CLUB_BOOKS.martian.uuid },
        },
      ]),
    );
    await userEvent.click(dialog.getByRole("button", { name: "Close" }));
    await waitFor(() => expect(titles(panel).at(-1)).toBe("The Martian"));
  },
};

export const BetweenBooksTheOwnerStartsFromAnyRow: Story = {
  beforeEach() {
    story.world.clubs = [sundayReaders({ current: null, progress: {} })];
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openBooks(canvas, userEvent);

    await userEvent.click(
      panel.getByRole("button", { name: "Start The Three-Body Problem" }),
    );

    await waitFor(() =>
      expect(writes).toEqual([
        {
          method: "POST",
          path: "/api/clubs/1/books",
          body: { book_uuid: CLUB_BOOKS.threeBody.uuid },
        },
      ]),
    );
    await waitFor(() => expect(titles(panel)).toEqual(["Babel", "Hyperion"]));
  },
};

export const AnUpNextBookLinksToItsPage: Story = {
  play: async ({ canvas, userEvent }) => {
    const panel = await openBooks(canvas, userEvent);

    await expect(panel.getByRole("link", { name: "Hyperion" })).toHaveAttribute(
      "href",
      `/books/${CLUB_BOOKS.hyperion.uuid}`,
    );
  },
};

export const PastBooksGoByYearWithAll: Story = {
  beforeEach() {
    const books = Object.values(CLUB_BOOKS).filter(
      (b) => b !== CLUB_BOOKS.piranesi,
    );
    // Ten past books, two a month back from November, the last two in 2025.
    story.world.clubs = [
      sundayReaders({
        past: [...books, CLUB_BOOKS.babel, CLUB_BOOKS.hyperion].map(
          (book, i) => ({
            uuid: book.uuid,
            startedAt: day(11 - i, 1, i < 8 ? 2026 : 2025),
            finishedAt: day(11 - i, 20, i < 8 ? 2026 : 2025),
          }),
        ),
      }),
    ];
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openBooks(canvas, userEvent);
    const past = within(panel.getByRole("region", { name: /Past books/ }));
    await expect(past.getByText("Nov")).toBeVisible();
    await expect(past.getAllByRole("link")).toHaveLength(8);
    await expect(
      past.queryByRole("heading", { name: /^2025/ }),
    ).not.toBeInTheDocument();

    await userEvent.click(past.getByRole("button", { name: "All" }));

    await expect(past.getAllByRole("link")).toHaveLength(10);
    await expect(past.getByRole("heading", { name: "2025 2" })).toBeVisible();
    await userEvent.click(past.getByRole("button", { name: "Books" }));
    await expect(past.getAllByRole("link")).toHaveLength(8);
  },
};
