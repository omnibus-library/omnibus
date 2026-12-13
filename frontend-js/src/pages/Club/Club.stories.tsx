import type { Meta, StoryObj } from "@storybook/react-vite";
import { HttpResponse, http } from "msw";
import { expect, waitFor, within } from "storybook/test";
import {
  CLUB_BOOKS,
  hangingClubs,
  hardScience,
  PEOPLE,
  sundayReaders,
} from "../../testing/clubHandlers";
import type { Club } from "./Club";
import { clubMeta, opened, openMenu, story, writes } from "./clubStoryMeta";

const meta = {
  ...clubMeta,
  title: "Pages/Club",
} satisfies Meta<typeof Club>;

export default meta;
type Story = StoryObj<typeof meta>;

/** A member's lane body (name, status, bar, detail), found by the start of its text; the avatar's initials are left out. */
const lane = (canvas: ReturnType<typeof within>, name: RegExp) =>
  canvas
    .queryAllByTestId("club-lane")
    .map((row: HTMLElement) => row.querySelector(".club-lane-body"))
    .find((body: Element | null) => name.test(body?.textContent ?? ""));

const { ada, maya, ines, theo, jonah } = PEOPLE;

/** Ada as a plain member of Theo's Hard Science, club 2. */
const asMember = () => {
  story.world.clubs = [
    hardScience({ members: [theo, maya, jonah, ada], invitations: [] }),
  ];
};

export const OwnerSeesTheBookTabsAndLanes: Story = {
  play: async ({ canvas }) => {
    await opened(canvas);
    await expect(canvas.getByText(/^Reading/)).toHaveTextContent(
      "Reading Piranesi · Susanna Clarke",
    );
    await expect(
      canvas.getByRole("link", { name: "Piranesi" }),
    ).toHaveAttribute("href", `/books/${CLUB_BOOKS.piranesi.uuid}`);
    await expect(canvas.getByText("5 readers")).toBeVisible();
    await expect(
      canvas.getAllByRole("tab").map((tab) => tab.textContent),
    ).toEqual(["Overview", "Notes", "Books"]);
    // There is no Continue: the book's name is the way to it.
    await expect(
      canvas.queryByRole("button", { name: /Continue/ }),
    ).not.toBeInTheDocument();

    const about = within(canvas.getByRole("region", { name: "About" }));
    await expect(
      about.getByText("One book a month, Sunday evenings."),
    ).toBeVisible();
    await expect(about.getByText("January 2025")).toBeVisible();
    await expect(about.getByText("Invited readers")).toBeVisible();

    await waitFor(() =>
      expect(lane(canvas, /^You/)).toHaveTextContent(
        /YouOwner62%Ch\. 3 · last read/,
      ),
    );
    await expect(lane(canvas, /^Maya/)).toHaveTextContent(
      /MayaFinishedLast read 1 Dec/,
    );
    await expect(lane(canvas, /^Sam/)).toHaveTextContent("SamNot tracked");
    await expect(
      canvas.getByRole("progressbar", { name: "Your progress" }),
    ).toHaveAttribute("aria-valuenow", "62");

    const upNext = within(canvas.getByRole("region", { name: "Up next" }));
    await expect(upNext.getByRole("link", { name: "Babel" })).toBeVisible();
    await expect(upNext.getByRole("button", { name: /All 3/ })).toBeVisible();
    await expect(
      canvas.getByRole("button", { name: "Cancel Rae’s invitation" }),
    ).toBeVisible();
  },
};

export const CancellingAnInvitationWithdrawsIt: Story = {
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);

    await userEvent.click(
      canvas.getByRole("button", { name: "Cancel Rae’s invitation" }),
    );

    await waitFor(() =>
      expect(writes).toEqual([
        { method: "DELETE", path: "/api/clubs/1/invitations/6" },
      ]),
    );
    await waitFor(() =>
      expect(
        canvas.queryByRole("region", { name: "Invited" }),
      ).not.toBeInTheDocument(),
    );
  },
};

export const InvitingAReaderSearchesTheServer: Story = {
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);
    await userEvent.click(
      canvas.getByRole("button", { name: "Invite a reader" }),
    );
    const dialog = within(
      canvas.getByRole("dialog", { name: "Invite a reader" }),
    );
    await expect(
      await dialog.findByRole("button", { name: "Invite Jonah" }),
    ).toBeVisible();
    // Members and readers already invited aren't offered.
    await expect(dialog.queryByText("Maya")).not.toBeInTheDocument();
    await expect(dialog.queryByText("Rae")).not.toBeInTheDocument();

    await userEvent.type(
      dialog.getByRole("searchbox", { name: "Search readers" }),
      "jo",
    );
    await userEvent.click(
      await dialog.findByRole("button", { name: "Invite Jonah" }),
    );

    await waitFor(() =>
      expect(writes).toEqual([
        {
          method: "POST",
          path: "/api/clubs/1/invitations",
          body: { user_id: jonah },
        },
      ]),
    );
    await expect(await dialog.findByText("Invited")).toBeVisible();
    await userEvent.click(dialog.getByRole("button", { name: "Close" }));
    await expect(
      await canvas.findByRole("button", { name: "Cancel Jonah’s invitation" }),
    ).toBeVisible();
  },
};

/** How many times the invite search has been asked, by the story below. */
let searches = 0;

export const AnInvitedReaderKeepsTheirRow: Story = {
  beforeEach({ msw }) {
    searches = 0;
    story.world.clubs = [
      sundayReaders({ members: [ada, maya], invitations: [] }),
    ];
    // Counts, then falls through to the fake.
    msw.use(
      http.get("/api/clubs/:id/invitable", () => {
        searches += 1;
      }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);
    await userEvent.click(
      canvas.getByRole("button", { name: "Invite a reader" }),
    );
    const dialog = within(
      canvas.getByRole("dialog", { name: "Invite a reader" }),
    );
    await dialog.findByRole("button", { name: "Invite Ines" });
    const names = () =>
      dialog
        .getAllByRole("listitem")
        .map(
          (row: HTMLElement) =>
            row.querySelector(".club-search-title")?.textContent,
        );
    const before = names();
    await expect(before[0]).toBe("Ines");

    await userEvent.click(dialog.getByRole("button", { name: "Invite Ines" }));

    await expect(await dialog.findByText("Invited")).toBeVisible();
    // The club's refresh has answered; the search wasn't asked again, so the list held still.
    await waitFor(() =>
      expect(
        canvas.getByRole("button", {
          name: "Cancel Ines’s invitation",
          hidden: true,
        }),
      ).toBeInTheDocument(),
    );
    await expect(searches).toBe(1);
    await expect(names()).toEqual(before);
  },
};

export const OwnerMenuHoldsTheOwnersPowers: Story = {
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);
    const menu = await openMenu(canvas, userEvent);
    await expect(
      menu.getAllByRole("menuitem").map((item) => item.textContent),
    ).toEqual([
      "Invite a reader",
      "Finish Piranesi…",
      "Edit club",
      "Hand over ownership",
      "Delete club",
    ]);
  },
};

export const FinishingSaysWhoIsReadingAndStartsTheNext: Story = {
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);
    const menu = await openMenu(canvas, userEvent);
    await userEvent.click(
      menu.getByRole("menuitem", { name: "Finish Piranesi…" }),
    );
    const dialog = within(
      canvas.getByRole("dialog", { name: "Finish Piranesi?" }),
    );
    await expect(
      dialog.getByText("Two members are still reading."),
    ).toBeVisible();
    await expect(
      dialog.getByRole("radio", { name: /Start Babel/ }),
    ).toBeChecked();

    await userEvent.click(dialog.getByRole("button", { name: "Finish" }));

    await waitFor(() =>
      expect(writes).toEqual([
        { method: "POST", path: "/api/clubs/1/books/finish" },
        {
          method: "POST",
          path: "/api/clubs/1/books",
          body: { book_uuid: CLUB_BOOKS.babel.uuid },
        },
      ]),
    );
    await waitFor(() =>
      expect(canvas.getByText(/^Reading/)).toHaveTextContent("Reading Babel"),
    );
  },
};

export const AFailedStartAfterFinishingRetriesOnlyTheStart: Story = {
  beforeEach({ msw }) {
    msw.use(
      http.post(
        "/api/clubs/:id/books",
        () => new HttpResponse("failed with 500", { status: 500 }),
        { once: true },
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);
    const menu = await openMenu(canvas, userEvent);
    await userEvent.click(
      menu.getByRole("menuitem", { name: "Finish Piranesi…" }),
    );
    const dialog = within(
      canvas.getByRole("dialog", { name: "Finish Piranesi?" }),
    );
    await userEvent.click(dialog.getByRole("button", { name: "Finish" }));
    await expect(await dialog.findByRole("alert")).toBeVisible();
    // The book did finish: the page says so behind the dialog.
    await expect(await canvas.findByText("Between books")).toBeInTheDocument();

    await userEvent.click(dialog.getByRole("button", { name: "Finish" }));

    await waitFor(() =>
      expect(canvas.getByText(/^Reading/)).toHaveTextContent("Reading Babel"),
    );
    await expect(writes).toEqual([
      { method: "POST", path: "/api/clubs/1/books/finish" },
      {
        method: "POST",
        path: "/api/clubs/1/books",
        body: { book_uuid: CLUB_BOOKS.babel.uuid },
      },
    ]);
  },
};

export const FinishingWithNoOneReadingSaysNothingOfIt: Story = {
  beforeEach() {
    story.world.clubs = [
      sundayReaders({
        progress: { [maya]: { state: "finished", percent: 100 } },
      }),
    ];
  },
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);
    const menu = await openMenu(canvas, userEvent);
    await userEvent.click(
      menu.getByRole("menuitem", { name: "Finish Piranesi…" }),
    );
    const dialog = within(
      canvas.getByRole("dialog", { name: "Finish Piranesi?" }),
    );
    await expect(dialog.queryByText(/still reading/)).not.toBeInTheDocument();

    await userEvent.click(dialog.getByRole("radio", { name: "Decide later" }));
    await userEvent.click(dialog.getByRole("button", { name: "Finish" }));

    await expect(await canvas.findByText("Between books")).toBeVisible();
    await expect(writes).toEqual([
      { method: "POST", path: "/api/clubs/1/books/finish" },
    ]);
    await expect(
      canvas.getByRole("button", { name: "Pick the next book" }),
    ).toBeVisible();
  },
};

export const EditingTheClubSendsOnlyWhatChanged: Story = {
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);
    const menu = await openMenu(canvas, userEvent);
    await userEvent.click(menu.getByRole("menuitem", { name: "Edit club" }));
    const dialog = within(canvas.getByRole("dialog", { name: "Edit club" }));
    const name = dialog.getByRole("textbox", { name: "Name" });

    await userEvent.clear(name);
    await userEvent.type(name, "Sunday Night Readers");
    await userEvent.click(dialog.getByRole("button", { name: "Save" }));

    await opened(canvas, "Sunday Night Readers");
    await expect(writes).toEqual([
      {
        method: "PATCH",
        path: "/api/clubs/1",
        body: { name: "Sunday Night Readers" },
      },
    ]);
  },
};

export const HandingOverLeavesYouAMember: Story = {
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);
    const menu = await openMenu(canvas, userEvent);
    await userEvent.click(
      menu.getByRole("menuitem", { name: "Hand over ownership" }),
    );
    const dialog = within(
      canvas.getByRole("dialog", { name: "Hand over ownership" }),
    );
    await expect(dialog.getByText("You stay a member.")).toBeVisible();

    await userEvent.click(dialog.getByRole("radio", { name: "Ines" }));
    await userEvent.click(dialog.getByRole("button", { name: "Hand over" }));

    await waitFor(() =>
      expect(writes).toEqual([
        { method: "PUT", path: "/api/clubs/1/owner", body: { user_id: ines } },
      ]),
    );
    const after = await openMenu(canvas, userEvent);
    await expect(
      after.getAllByRole("menuitem").map((item) => item.textContent),
    ).toEqual(["Invite a reader", "Leave club"]);
  },
};

export const DeletingConfirmsAndLeavesForClubs: Story = {
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);
    const menu = await openMenu(canvas, userEvent);
    await userEvent.click(menu.getByRole("menuitem", { name: "Delete club" }));
    const dialog = within(
      canvas.getByRole("dialog", { name: "Delete Sunday Readers?" }),
    );
    await expect(
      dialog.getByText("Shared notes become private again."),
    ).toBeVisible();

    await userEvent.click(dialog.getByRole("button", { name: "Delete" }));

    await expect(await canvas.findByText("The clubs index")).toBeVisible();
    await expect(writes).toEqual([{ method: "DELETE", path: "/api/clubs/1" }]);
  },
};

export const OwnerRemovesAMemberFromTheirRow: Story = {
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);
    await expect(
      canvas.queryByRole("button", { name: "More for Ada Lovelace" }),
    ).not.toBeInTheDocument();

    await userEvent.click(
      canvas.getByRole("button", { name: "More for Ines" }),
    );
    await userEvent.click(
      canvas.getByRole("menuitem", { name: "Remove from club" }),
    );
    const dialog = within(canvas.getByRole("dialog", { name: "Remove Ines?" }));
    await expect(
      dialog.getByText("Notes Ines shared stay with the club."),
    ).toBeVisible();
    await userEvent.click(dialog.getByRole("button", { name: "Remove" }));

    await waitFor(() =>
      expect(writes).toEqual([
        { method: "DELETE", path: "/api/clubs/1/members/3" },
      ]),
    );
    await waitFor(() => expect(lane(canvas, /^Ines/)).toBeUndefined());
  },
};

export const AMemberCanOnlyLeave: Story = {
  parameters: { path: "/clubs/2" },
  beforeEach: asMember,
  play: async ({ canvas, userEvent }) => {
    await opened(canvas, "Hard Science");
    await expect(
      canvas.queryByRole("button", { name: /^More for/ }),
    ).not.toBeInTheDocument();
    const menu = await openMenu(canvas, userEvent);
    await expect(
      menu.getAllByRole("menuitem").map((item) => item.textContent),
    ).toEqual(["Invite a reader", "Leave club"]);

    await userEvent.click(menu.getByRole("menuitem", { name: "Leave club" }));
    const dialog = within(
      canvas.getByRole("dialog", { name: "Leave Hard Science?" }),
    );
    await expect(
      dialog.getByText("Your notes stay with the club."),
    ).toBeVisible();
    await userEvent.click(dialog.getByRole("button", { name: "Leave" }));

    await expect(await canvas.findByText("The clubs index")).toBeVisible();
    await expect(writes).toEqual([
      { method: "POST", path: "/api/clubs/2/leave" },
    ]);
  },
};

export const AnInviteeSeesThePreviewAndAccepts: Story = {
  parameters: { path: "/clubs/2" },
  play: async ({ canvas, userEvent }) => {
    await opened(canvas, "Hard Science");
    await expect(await canvas.findByText("Theo invited you")).toBeVisible();
    await expect(
      canvas.getByText("Joining shares your progress on the club’s book."),
    ).toBeVisible();
    await expect(canvas.queryByText(/hide/i)).not.toBeInTheDocument();
    await expect(canvas.queryByRole("tablist")).not.toBeInTheDocument();
    await expect(
      canvas.queryByRole("button", { name: "Club actions" }),
    ).not.toBeInTheDocument();
    await expect(canvas.getByText("Theo")).toBeVisible();

    await userEvent.click(canvas.getByRole("button", { name: "Accept" }));

    await expect(await canvas.findByRole("tablist")).toBeVisible();
    await expect(writes).toEqual([
      {
        method: "POST",
        path: "/api/club-invitations/2",
        body: { accept: true },
      },
    ]);
  },
};

export const DecliningAPrivateClubLeavesForClubs: Story = {
  parameters: { path: "/clubs/2" },
  play: async ({ canvas, userEvent }) => {
    await opened(canvas, "Hard Science");
    await userEvent.click(canvas.getByRole("button", { name: "Decline" }));

    await expect(await canvas.findByText("The clubs index")).toBeVisible();
    await expect(canvas.queryByText("Club not found.")).toBeNull();
    await expect(writes).toEqual([
      {
        method: "POST",
        path: "/api/club-invitations/2",
        body: { accept: false },
      },
    ]);
  },
};

export const AnOpenClubPreviewJoinsInOneClick: Story = {
  parameters: { path: "/clubs/3" },
  play: async ({ canvas, userEvent }) => {
    await opened(canvas, "Silo Watch");
    await expect(
      canvas.getByText("Joining shares your progress on the club’s book."),
    ).toBeVisible();
    await expect(
      canvas.queryByRole("button", { name: "Accept" }),
    ).not.toBeInTheDocument();

    await userEvent.click(canvas.getByRole("button", { name: "Join" }));

    await expect(await canvas.findByRole("tablist")).toBeVisible();
    await expect(writes).toEqual([
      { method: "POST", path: "/api/clubs/3/join" },
    ]);
  },
};

export const BetweenBooksTheOwnerPicksTheNext: Story = {
  beforeEach() {
    story.world.clubs = [sundayReaders({ current: null, progress: {} })];
  },
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);
    await expect(canvas.getByText("Between books")).toBeVisible();
    // No book to show progress in, so each lane is just the member.
    await expect(lane(canvas, /^Maya/)).toHaveTextContent(/^Maya$/);

    await userEvent.click(
      canvas.getByRole("button", { name: "Pick the next book" }),
    );
    const dialog = within(canvas.getByRole("dialog", { name: "Pick a book" }));
    await userEvent.click(
      dialog.getByRole("button", { name: "Start Hyperion" }),
    );

    await waitFor(() =>
      expect(writes).toEqual([
        {
          method: "POST",
          path: "/api/clubs/1/books",
          body: { book_uuid: CLUB_BOOKS.hyperion.uuid },
        },
      ]),
    );
    await waitFor(() =>
      expect(canvas.getByText(/^Reading/)).toHaveTextContent(
        "Reading Hyperion · Dan Simmons",
      ),
    );
  },
};

export const BetweenBooksAMemberSuggests: Story = {
  parameters: { path: "/clubs/2" },
  beforeEach() {
    asMember();
    const [club] = story.world.clubs;
    if (club) {
      club.current = null;
      club.past = [{ uuid: CLUB_BOOKS.dune.uuid, startedAt: 1, finishedAt: 2 }];
    }
  },
  play: async ({ canvas }) => {
    await opened(canvas, "Hard Science");
    await expect(canvas.getByText("Between books")).toBeVisible();
    await expect(
      canvas.getByRole("button", { name: "Suggest a book" }),
    ).toBeVisible();
    await expect(
      canvas.queryByRole("button", { name: /Pick/ }),
    ).not.toBeInTheDocument();
  },
};

export const BetweenBooksTheStageFansUpNext: Story = {
  beforeEach() {
    story.world.clubs = [sundayReaders({ current: null, progress: {} })];
  },
  play: async ({ canvas }) => {
    await opened(canvas);
    const fan = canvas.getByText("Between books").closest(".bp-hero");
    const covers = [...(fan?.querySelectorAll(".club-fan-book") ?? [])];
    // Each cover fills its slot, not the 56px list thumb: the first in line in front, two behind it.
    await expect(
      covers.map((c) => c.querySelector(".cover-wrap")?.clientWidth),
    ).toEqual([132, 180, 132]);
    // Tilted and spread, the two behind still stay inside the hero's cover column.
    const column = covers[0]?.parentElement?.getBoundingClientRect();
    for (const cover of covers) {
      const box = cover.getBoundingClientRect();
      await expect(box.left).toBeGreaterThanOrEqual((column?.left ?? 0) - 4);
      await expect(box.right).toBeLessThanOrEqual((column?.right ?? 0) + 4);
    }
  },
};

export const ANewClubPicksItsFirstBookFromTheLibrary: Story = {
  beforeEach() {
    story.world.clubs = [
      sundayReaders({
        current: null,
        past: [],
        upNext: [],
        invitations: [],
        members: [ada],
        progress: {},
      }),
    ];
  },
  play: async ({ canvas, userEvent }) => {
    await opened(canvas);
    await expect(canvas.getByText("No book yet")).toBeVisible();
    await expect(canvas.getByText("1 reader")).toBeVisible();

    await userEvent.click(canvas.getByRole("button", { name: "Pick a book" }));
    const dialog = within(canvas.getByRole("dialog", { name: "Pick a book" }));
    await userEvent.type(
      dialog.getByRole("searchbox", { name: "Search the library" }),
      "kuang",
    );
    await expect(
      await dialog.findByText("R. F. Kuang · Wishlist only"),
    ).toBeVisible();
    await userEvent.click(
      dialog.getByRole("button", { name: "Start The Burning God" }),
    );

    await waitFor(() =>
      expect(writes).toEqual([
        {
          method: "POST",
          path: "/api/clubs/1/books",
          body: { book_uuid: CLUB_BOOKS.burningGod.uuid },
        },
      ]),
    );
    // The library has no file of it: the stage says so, and nobody's place can be tracked.
    await expect(await canvas.findByText("Not in the library")).toBeVisible();
    await expect(lane(canvas, /^You/)).toHaveTextContent("YouOwnerNot tracked");
  },
};

export const ClubsOffIsNotFound: Story = {
  beforeEach() {
    story.world.disabled = true;
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByRole("heading", { name: "Page not found" }),
    ).toBeVisible();
  },
};

export const OfflineSaysSo: Story = {
  beforeEach() {
    story.world.offline = true;
  },
  play: async ({ canvas, userEvent }) => {
    await expect(
      await canvas.findByRole("heading", { name: "You’re offline" }),
    ).toBeVisible();
    story.world.offline = false;
    await userEvent.click(canvas.getByRole("button", { name: "Try again" }));
    await opened(canvas);
  },
};

export const APrivateClubYouCantSeeIsNotFound: Story = {
  parameters: { path: "/clubs/99" },
  play: async ({ canvas }) => {
    await expect(await canvas.findByText("Club not found.")).toBeVisible();
    await expect(
      canvas.getByRole("link", { name: "Back to clubs" }),
    ).toHaveAttribute("href", "/clubs");
  },
};

export const WaitsWhileTheClubLoads: Story = {
  beforeEach({ msw }) {
    msw.use(...hangingClubs());
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText("Gathering the club"),
    ).toBeInTheDocument();
  },
};
