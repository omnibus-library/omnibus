import type { Meta, StoryObj } from "@storybook/react-vite";
import { delay, HttpResponse, http } from "msw";
import { Route, Routes } from "react-router";
import { expect, waitFor, within } from "storybook/test";
import {
  anOwnNote,
  aSharedNote,
  CLUB_BOOKS,
  day,
  PEOPLE,
} from "../../testing/clubHandlers";
import { failing } from "../../testing/handlers";
import type { Club } from "./Club";
import { Club as ClubPage } from "./Club";
import { MEMBERS_ONLY, NO_NOTES, NOT_TRACKED } from "./ClubNotes";
import { clubMeta, opened, story, writes } from "./clubStoryMeta";

const meta = {
  ...clubMeta,
  title: "Pages/Club/Notes",
} satisfies Meta<typeof Club>;

export default meta;
type Story = StoryObj<typeof meta>;

type Canvas = ReturnType<typeof within>;
type User = { click: (e: Element) => Promise<void> };

const { ines, theo } = PEOPLE;

/** Maya's and Ines's notes in Chapter 1, Theo's in Chapter 2, four more ahead. */
const THREE_NOTES = () => ({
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

const withNotes = () => {
  const [club] = story.world.clubs;
  if (club) club.notes = THREE_NOTES();
};

async function openNotes(canvas: Canvas, userEvent: User) {
  await opened(canvas);
  await userEvent.click(canvas.getByRole("tab", { name: "Notes" }));
  return within(await canvas.findByRole("tabpanel", { name: "Notes" }));
}

/** Each note card's author line, in the order shown. */
const authors = (panel: Canvas) =>
  panel
    .getAllByTestId("club-note")
    .map(
      (card: HTMLElement) =>
        card.querySelector(".club-note-author")?.textContent,
    );

export const NotesSitUnderTheirChapterInBookOrder: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await waitFor(() =>
      expect(panel.getAllByTestId("club-note-part")).toHaveLength(2),
    );
    const [first, second] = panel.getAllByTestId("club-note-part");
    await expect(first).toHaveTextContent(/Ch\. 1Chapter 1.*2/);
    await expect(second).toHaveTextContent(/Ch\. 2Chapter 2.*1/);
    await expect(authors(panel)).toEqual(["Maya", "Ines", "Theo"]);
    await expect(
      panel.getByRole("heading", { name: /Notes/ }),
    ).toHaveTextContent("Notes 3");

    const [maya, ines] = panel.getAllByTestId("club-note");
    await expect(maya).toHaveTextContent(
      "The Beauty of the House is immeasurable; its Kindness infinite.",
    );
    await expect(maya).toHaveTextContent("Ch. 1 · 14 Nov");
    await expect(maya).not.toHaveTextContent("via assistant");
    await expect(ines).toHaveTextContent("via assistant");
    // The stripe takes the highlight's colour.
    await expect(ines?.style.getPropertyValue("--stripe")).toBe(
      "var(--hl-blue)",
    );

    // Locked notes are only counted: none of their text reaches the page.
    await expect(panel.getByTestId("club-notes-ahead")).toHaveTextContent(
      "4 notes ahead of you",
    );
    // Others' notes have no menu of their own.
    await expect(
      panel.queryByRole("button", { name: "More for your note" }),
    ).toBeNull();
  },
};

export const SearchNarrowsTheNotes: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const search = await panel.findByRole("searchbox", {
      name: "Search notes",
    });
    await userEvent.type(search, "albatross");
    await expect(authors(panel)).toEqual(["Ines"]);
    await userEvent.clear(search);
    await userEvent.type(search, "nowhere in any note");
    await expect(panel.getByText("No notes match.")).toBeVisible();
    // The count ahead stays: it isn't about what matches.
    await expect(panel.getByTestId("club-notes-ahead")).toBeVisible();
  },
};

export const AChapterFoldsAway: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const head = await panel.findByRole("button", { name: /Ch\. 1/ });
    await expect(head).toHaveAttribute("aria-expanded", "true");
    await userEvent.click(head);
    await expect(head).toHaveAttribute("aria-expanded", "false");
    await expect(authors(panel)).toEqual(["Theo"]);
  },
};

export const YourOwnNoteCanChangeWhoSeesIt: Story = {
  beforeEach() {
    withNotes();
    story.world.highlights = [anOwnNote()];
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await waitFor(() =>
      expect(authors(panel)).toEqual(["Maya", "Ines", "Theo", "You"]),
    );
    await userEvent.click(
      panel.getByRole("button", { name: "More for your note" }),
    );
    const actions = within(
      canvas.getByRole("menu", { name: "More for your note" }),
    );
    await expect(
      actions.getByRole("menuitem", { name: "Open in book" }),
    ).toBeEnabled();
    await userEvent.click(
      actions.getByRole("menuitem", { name: "Who can see it" }),
    );
    const audiences = within(
      await canvas.findByRole("menu", { name: "Who can see it" }),
    );
    await expect(
      audiences.getByRole("menuitemcheckbox", { name: "Sunday Readers" }),
    ).toHaveAttribute("aria-checked", "true");
    await userEvent.click(
      audiences.getByRole("menuitemcheckbox", { name: "Everyone" }),
    );
    await waitFor(() =>
      expect(writes).toContainEqual({
        method: "PUT",
        path: "/api/highlights/801/audience",
        body: { audience: "everyone" },
      }),
    );
    // Shared with everyone, it is no longer one of the club's notes.
    await waitFor(() =>
      expect(authors(panel)).toEqual(["Maya", "Ines", "Theo"]),
    );
  },
};

export const OpenInBookGoesToThePassage: Story = {
  beforeEach() {
    story.world.highlights = [anOwnNote()];
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await userEvent.click(
      await panel.findByRole("button", { name: "More for your note" }),
    );
    await userEvent.click(
      canvas.getByRole("menuitem", { name: "Open in book" }),
    );
    await expect(await canvas.findByText("The reader")).toBeVisible();
  },
  render: () => (
    <Routes>
      <Route path="/clubs/:id" element={<ClubPage />} />
      <Route path="/read/:uuid" element={<p>The reader</p>} />
    </Routes>
  ),
};

export const NoNotesYet: Story = {
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await expect(await panel.findByText(NO_NOTES)).toBeVisible();
    await expect(panel.queryByTestId("club-notes-ahead")).toBeNull();
    await expect(
      panel.queryByRole("searchbox", { name: "Search notes" }),
    ).toBeNull();
    // Share highlights opens the book page, which shows its Highlights tab.
    await expect(
      panel.getByRole("link", { name: "Share highlights" }),
    ).toHaveAttribute("href", `/books/${CLUB_BOOKS.piranesi.uuid}`);
  },
};

export const NotTrackedSeesNoNotes: Story = {
  beforeEach() {
    const [club] = story.world.clubs;
    if (!club) return;
    club.progress[PEOPLE.ada] = { state: "not_tracked" };
    club.notes = { notes: [], locked: 3 };
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await expect(await panel.findByText(NOT_TRACKED)).toBeVisible();
    await expect(panel.queryByText(/ahead of you/)).toBeNull();
    await expect(canvas.getByText("Your place isn’t tracked")).toBeVisible();
  },
};

export const WaitsWhileTheNotesLoad: Story = {
  beforeEach({ msw }) {
    msw.use(
      http.get("/api/clubs/:id/notes", async () => {
        await delay("infinite");
        return new HttpResponse(null);
      }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await expect(
      await panel.findByText("Gathering the notes"),
    ).toBeInTheDocument();
    // Unknown is never shown as empty.
    await expect(panel.queryByText(NO_NOTES)).toBeNull();
  },
};

export const AFailedReadOffersARetry: Story = {
  beforeEach({ msw }) {
    msw.use(failing("get", "/api/clubs/:id/notes", 500));
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await expect(await panel.findByRole("alert")).toHaveTextContent(
      "The notes couldn’t be loaded.",
    );
    await expect(panel.queryByText(NO_NOTES)).toBeNull();
    await expect(
      panel.getByRole("button", { name: "Try again" }),
    ).toBeVisible();
  },
};

export const OverviewShowsTheLatestNote: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);
    const card = within(
      await canvas.findByRole("region", { name: "Latest note" }),
    );
    // Theo's, made last.
    await expect(card.getByTestId("club-note")).toHaveTextContent(
      "I am the Beloved Child of the House.",
    );
    await userEvent.click(card.getByRole("button", { name: /All 3/ }));
    await expect(
      await canvas.findByRole("tab", { name: "Notes", selected: true }),
    ).toBeVisible();
  },
};

export const OverviewHasNoLatestNoteWithoutNotes: Story = {
  play: async ({ canvas, userEvent }) => {
    // Once Notes has answered, Overview knows there is none.
    const panel = await openNotes(canvas, userEvent);
    await panel.findByText(NO_NOTES);
    await userEvent.click(canvas.getByRole("tab", { name: "Overview" }));
    await canvas.findByRole("region", { name: "Up next" });
    await expect(
      canvas.queryByRole("region", { name: "Latest note" }),
    ).toBeNull();
  },
};

export const StartingTheNextBookShowsItsNotes: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await waitFor(() =>
      expect(authors(panel)).toEqual(["Maya", "Ines", "Theo"]),
    );
    const [club] = story.world.clubs;
    if (club)
      club.notes = {
        notes: [
          aSharedNote({
            id: 601,
            book_uuid: CLUB_BOOKS.babel.uuid,
            text: "That is just what translation is.",
            note: null,
            note_html: null,
          }),
        ],
        locked: 0,
      };

    await userEvent.click(canvas.getByRole("button", { name: "Club actions" }));
    await userEvent.click(
      canvas.getByRole("menuitem", { name: "Finish Piranesi…" }),
    );
    const dialog = within(
      canvas.getByRole("dialog", { name: "Finish Piranesi?" }),
    );
    await userEvent.click(dialog.getByRole("button", { name: "Finish" }));

    await waitFor(() =>
      expect(canvas.getByText(/^Reading/)).toHaveTextContent("Reading Babel"),
    );
    await expect(
      await panel.findByText("That is just what translation is."),
    ).toBeVisible();
    await expect(panel.queryByText(/The Beauty of the House/)).toBeNull();
  },
};

export const AnAdminWhoIsNotAMemberIsToldNotesAreForMembers: Story = {
  parameters: { path: "/clubs/2" },
  beforeEach() {
    story.world.admin = true;
    const club = story.world.clubs.find((c) => c.id === 2);
    if (club) club.invitations = [];
  },
  play: async ({ canvas, userEvent }) => {
    await opened(canvas, "Hard Science");
    await userEvent.click(canvas.getByRole("tab", { name: "Notes" }));
    const panel = within(
      await canvas.findByRole("tabpanel", { name: "Notes" }),
    );
    await expect(await panel.findByText(MEMBERS_ONLY)).toBeVisible();
    await expect(panel.queryByRole("alert")).toBeNull();
    await expect(
      panel.queryByRole("link", { name: "Share highlights" }),
    ).toBeNull();
    await userEvent.click(canvas.getByRole("tab", { name: "Overview" }));
    await expect(
      canvas.queryByRole("region", { name: "Latest note" }),
    ).toBeNull();
  },
};
