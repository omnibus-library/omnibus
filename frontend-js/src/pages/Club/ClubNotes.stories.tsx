import type { Meta, StoryObj } from "@storybook/react-vite";
import { delay, HttpResponse, http } from "msw";
import { Route, Routes } from "react-router";
import { expect, waitFor, within } from "storybook/test";
import type { BookUuid } from "../../api";
import { storyClient } from "../../testing/AppHarness";
import {
  anOwnNote,
  aSharedNote,
  CLUB_BOOKS,
  PEOPLE,
} from "../../testing/clubHandlers";
import { failing } from "../../testing/handlers";
import { panelSlidIn } from "../BookDetail/BookTabs";
import { alignmentQuery } from "../BookDetail/queries";
import type { Club } from "./Club";
import { Club as ClubPage } from "./Club";
import { MEMBERS_ONLY, NO_NOTES, NOT_TRACKED } from "./ClubNotes";
import { clubMeta, opened, story, writes } from "./clubStoryMeta";
import {
  authors,
  fold,
  notesIn,
  openNotes,
  rowOpen,
  rowTitles,
  seedNotes,
  windowOf,
  withNotes,
} from "./notesStoryKit";

const meta = {
  ...clubMeta,
  ...windowOf(1440),
  title: "Pages/Club/Notes",
} satisfies Meta<typeof Club>;

export default meta;
type Story = StoryObj<typeof meta>;

export const NotesSitUnderTheirChapterInBookOrder: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await waitFor(() =>
      expect(rowTitles(panel)).toEqual(["Chapter 1", "Chapter 2"]),
    );
    await expect(
      panel.getByRole("button", {
        name: "Chapter 1, 2 highlights",
        expanded: true,
      }),
    ).toBeVisible();
    await expect(authors(panel)).toEqual(["Maya", "Ines", "Theo"]);
    await expect(
      panel.getByRole("heading", { name: /Highlights/ }),
    ).toHaveTextContent("Highlights 3");

    const [maya, ines] = panel.getAllByTestId("highlight-card");
    if (!maya || !ines) throw new Error("no cards");
    await expect(maya).toHaveTextContent(
      "The Beauty of the House is immeasurable; its Kindness infinite.",
    );
    // Another reader's note names the chapter it carries, having no range of its own.
    await expect(within(maya).getByTestId("highlight-meta")).toHaveTextContent(
      /^Chapter 1 · /,
    );
    await expect(maya).not.toHaveTextContent("via assistant");
    await expect(ines).toHaveTextContent("via assistant");
    // The stripe takes the highlight's colour.
    await expect(ines).toHaveAttribute("data-color", "blue");

    // Locked notes are only counted: none of their text reaches the page.
    await expect(panel.getByTestId("club-notes-ahead")).toHaveTextContent(
      "4 highlights ahead of you",
    );
    // Others' notes have no menu, and the club's tab has no select mode: Share highlights shares.
    await expect(
      within(maya).queryByRole("button", { name: "Highlight actions" }),
    ).toBeNull();
    await expect(panel.queryByTestId("highlights-select")).toBeNull();
  },
};

export const SearchNarrowsTheNotes: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const search = await panel.findByRole("searchbox", {
      name: "Search highlights",
    });
    await userEvent.type(search, "albatross");
    await expect(authors(panel)).toEqual(["Ines"]);
    await userEvent.clear(search);
    await userEvent.type(search, "nowhere in any highlight");
    await expect(panel.getByTestId("highlights-no-match")).toHaveTextContent(
      "No highlights match",
    );
    // The count ahead stays: it isn't about what matches.
    await expect(panel.getByTestId("club-notes-ahead")).toBeVisible();
  },
};

export const AChapterFoldsAway: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    const head = await panel.findByRole("button", {
      name: "Chapter 1, 2 highlights",
      expanded: true,
    });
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
    const yours = within(
      panel
        .getAllByTestId("highlight-card")
        .find((c) => c.dataset.highlightId === "801") as HTMLElement,
    );
    // Open in book is there at rest; every note here is the club's, so none wears a tag.
    await expect(
      yours.getByRole("link", { name: "Open in book" }),
    ).toBeVisible();
    await expect(panel.queryByTestId("highlight-audience")).toBeNull();
    await userEvent.click(
      yours.getByRole("button", { name: "Highlight actions" }),
    );
    const actions = within(
      canvas.getByRole("menu", { name: "Highlight actions" }),
    );
    await expect(
      actions.getAllByRole("menuitem").map((item) => item.textContent),
    ).toEqual(["Who can see itSunday Readers", "Delete"]);
    await userEvent.click(
      actions.getByRole("menuitem", { name: /Who can see it/ }),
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

export const YourNoteSharedWithSeveralClubsIsAmongThisOnesNotes: Story = {
  beforeEach() {
    withNotes();
    story.world.highlights = [
      anOwnNote({
        clubs: [
          { id: 2, name: "Hard Science" },
          { id: 1, name: "Sunday Readers" },
        ],
      }),
    ];
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await waitFor(() =>
      expect(authors(panel)).toEqual(["Maya", "Ines", "Theo", "You"]),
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
      await panel.findByRole("link", { name: "Open in book" }),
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
      panel.queryByRole("searchbox", { name: "Search highlights" }),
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
      await panel.findByText("Gathering the highlights"),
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
      "The highlights couldn’t be loaded.",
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
      await canvas.findByRole("region", { name: "Latest highlight" }),
    );
    // Theo's, made last, on the same card as the Notes tab's.
    await expect(await card.findByTestId("highlight-card")).toHaveTextContent(
      "I am the Beloved Child of the House.",
    );
    await expect(card.getByTestId("highlight-author")).toHaveTextContent(
      "Theo",
    );
    await userEvent.click(card.getByRole("button", { name: /All 3/ }));
    await expect(
      await canvas.findByRole("tab", { name: "Highlights", selected: true }),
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
      canvas.queryByRole("region", { name: "Latest highlight" }),
    ).toBeNull();
  },
};

/** Finishes Piranesi from the club's menu, so Babel, first up next, starts. */
async function finishPiranesi(
  canvas: ReturnType<typeof within>,
  userEvent: { click: (e: Element) => Promise<void> },
) {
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
}

export const StartingTheNextBookShowsItsNotes: Story = {
  beforeEach: withNotes,
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await waitFor(() =>
      expect(authors(panel)).toEqual(["Maya", "Ines", "Theo"]),
    );
    seedNotes([
      aSharedNote({
        id: 601,
        book_uuid: CLUB_BOOKS.babel.uuid,
        text: "That is just what translation is.",
        note: null,
        note_html: null,
      }),
    ]);
    await finishPiranesi(canvas, userEvent);
    await expect(await panel.findByRole("blockquote")).toHaveTextContent(
      "That is just what translation is.",
    );
    await expect(panel.queryByText(/The Beauty of the House/)).toBeNull();
  },
};

/** Holds `GET /api/clubs/:id/notes` until `release` runs, once `hold` has been called. */
const notesGate = { wait: Promise.resolve(), release: () => {} };
const hold = () => {
  notesGate.wait = new Promise((resolve) => {
    notesGate.release = resolve;
  });
};

export const TheNextBookStartsItsNotesFresh: Story = {
  beforeEach({ msw }) {
    notesGate.wait = Promise.resolve();
    // Forty in Piranesi: past the rule, so only Ada's chapter leads.
    seedNotes(
      [
        ...notesIn(10, 0, 1100),
        ...notesIn(22, 4, 1200),
        ...notesIn(8, 8, 1300),
      ],
      5,
    );
    msw.use(
      http.get("/api/clubs/:id/notes", async () => {
        await notesGate.wait;
      }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const panel = await openNotes(canvas, userEvent);
    await waitFor(() => expect(fold(panel)).toBeVisible());
    // Babel's one note sits in Chapter 2, where Piranesi had none.
    seedNotes([
      aSharedNote({
        id: 601,
        book_uuid: CLUB_BOOKS.babel.uuid,
        text: "That is just what translation is.",
        note: null,
        note_html: null,
        spine_index: 2,
        chapter_title: "Chapter 2",
        book_position_bp: 2000,
      }),
    ]);
    hold();
    await finishPiranesi(canvas, userEvent);
    await waitFor(() =>
      expect(
        storyClient().getQueryState(
          alignmentQuery(CLUB_BOOKS.babel.uuid as BookUuid).queryKey,
        )?.status,
      ).toBe("success"),
    );
    // Piranesi's notes never show under Babel.
    await expect(panel.queryByTestId("club-notes-count")).toBeNull();
    await expect(panel.queryByTestId("club-notes-ahead")).toBeNull();
    await expect(panel.queryByTestId("highlight-card")).toBeNull();

    notesGate.release();
    await expect(await panel.findByRole("blockquote")).toHaveTextContent(
      "That is just what translation is.",
    );
    // One note opens every chapter, as on a fresh look.
    await expect(fold(panel)).toBeNull();
    await expect(rowOpen(panel, "Chapter 2")).toBe("true");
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
    await userEvent.click(canvas.getByRole("tab", { name: "Highlights" }));
    await panelSlidIn();
    const panel = within(
      await canvas.findByRole("tabpanel", { name: "Highlights" }),
    );
    await expect(await panel.findByText(MEMBERS_ONLY)).toBeVisible();
    await expect(panel.queryByRole("alert")).toBeNull();
    await expect(
      panel.queryByRole("link", { name: "Share highlights" }),
    ).toBeNull();
    await userEvent.click(canvas.getByRole("tab", { name: "Overview" }));
    await expect(
      canvas.queryByRole("region", { name: "Latest highlight" }),
    ).toBeNull();
  },
};
