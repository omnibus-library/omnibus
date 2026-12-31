import type { Meta, StoryObj } from "@storybook/react-vite";
import { HttpResponse, http } from "msw";
import { Route, Routes } from "react-router";
import { expect, waitFor, within } from "storybook/test";
import {
  clubWire,
  clubWorld,
  hardScience,
  sundayReaders,
} from "../../testing/clubHandlers";
import { readerFixture, UUID } from "../../testing/readerFixtures";
import { aWireHighlight } from "../../testing/wire";
import { Reader } from "./Reader";

const r = readerFixture();

const RANGE = "epubcfi(/6/8!/4/2,/1:10,/1:60)";
const PASSAGE = "It struck me then that the rooms keep their own calendar.";
const SELECTED = JSON.stringify({
  cfiRange: RANGE,
  text: PASSAGE,
  rect: { x: 300, y: 200, width: 120 },
});

/** `/api/clubs` answering with clubs whose current book is the reader's: Sunday Readers alone, or with Hard Science too. */
function clubsReading(several: boolean) {
  const world = clubWorld();
  const uuid = String(UUID);
  world.books[uuid] = {
    uuid,
    title: "Piranesi",
    author: "Susanna Clarke",
    file: true,
  };
  const reading = { uuid, startedAt: 0 };
  const clubs = [
    sundayReaders({ current: reading }),
    ...(several ? [hardScience({ current: reading, members: [1, 2, 5] })] : []),
  ];
  return http.get("/api/clubs", () =>
    HttpResponse.json(clubs.map((c) => clubWire(world, c))),
  );
}

const meta = {
  title: "Pages/Reader/Sharing",
  component: Reader,
  parameters: { path: `/read/${UUID}` },
  beforeEach: ({ msw }) => {
    const restore = r.setup(msw);
    msw.use(clubsReading(false));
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
type User = Parameters<NonNullable<Story["play"]>>[0]["userEvent"];

const HINT = "Shown once they’ve read this far.";

/** Waits for the book, then selects `PASSAGE` the way the glue reports it and returns the popover's Seen by row. */
async function select(canvas: Canvas) {
  await canvas.findByTestId("reader-header-chapter");
  window.__omnibusOnSelection?.(SELECTED);
  return within(await canvas.findByTestId("audience-seen-by"));
}

/** Opens Seen by's choices once `club` is among them, and returns the menu. */
async function choices(canvas: Canvas, user: User, club = "Sunday Readers") {
  const row = await select(canvas);
  await user.click(row.getByRole("button", { name: /^Seen by/ }));
  const menu = within(
    await canvas.findByRole("menu", { name: "Who can see it" }),
  );
  if (club) await menu.findByRole("menuitemcheckbox", { name: club });
  return menu;
}

/** Checks the menu offers exactly `want`, in order, as `[name, checked]` pairs. */
async function expectChoices(
  menu: ReturnType<typeof within>,
  want: [string, boolean][],
) {
  const items = menu.getAllByRole("menuitemcheckbox");
  await expect(items).toHaveLength(want.length);
  for (const [i, [name, checked]] of want.entries()) {
    await expect(items[i]).toHaveAccessibleName(name);
    await expect(items[i]).toHaveAttribute("aria-checked", String(checked));
  }
}

const created = () =>
  r.annotationWrites.find((w) => w.method === "POST")?.body as
    | Record<string, unknown>
    | undefined;

export const TheOneClubReadingItIsTheDefault: Story = {
  play: async ({ canvas, userEvent }) => {
    const row = await select(canvas);
    await expect(
      await row.findByRole("button", { name: "Seen by Sunday Readers" }),
    ).toHaveAttribute("aria-haspopup", "menu");
    // One row, not a list: the choices stay folded until asked for.
    await expect(canvas.queryByRole("menu")).toBeNull();

    const menu = await choices(canvas, userEvent);
    await expectChoices(menu, [
      ["Only me", false],
      ["Sunday Readers", true],
      ["Everyone", false],
    ]);
    await expect(
      menu.getByRole("menuitemcheckbox", { name: "Sunday Readers" }),
    ).toHaveAccessibleDescription(HINT);
    await expect(
      menu.getByRole("menuitemcheckbox", { name: "Only me" }),
    ).not.toHaveAccessibleDescription(HINT);
    await userEvent.keyboard("{Escape}");
    await waitFor(() => expect(canvas.queryByRole("menu")).toBeNull());
    // Escape folds the choices and leaves the selection's popover up.
    await expect(canvas.getByTestId("audience-seen-by")).toBeVisible();

    await userEvent.click(
      canvas.getByRole("button", { name: "Highlight green" }),
    );
    await waitFor(() =>
      expect(created()).toMatchObject({
        color: "green",
        audience: { audience: "club", club_ids: [1] },
      }),
    );
  },
};

export const SeveralClubsDefaultToOnlyMe: Story = {
  beforeEach({ msw }) {
    msw.use(clubsReading(true));
  },
  play: async ({ canvas, userEvent }) => {
    const menu = await choices(canvas, userEvent, "Hard Science");
    await expect(
      menu.getByRole("menuitemcheckbox", { name: "Only me" }),
    ).toHaveAttribute("aria-checked", "true");

    await userEvent.click(
      menu.getByRole("menuitemcheckbox", { name: "Everyone" }),
    );
    await waitFor(() => expect(canvas.queryByRole("menu")).toBeNull());
    await expect(
      canvas.getByRole("button", { name: "Seen by Everyone" }),
    ).toBeVisible();
    await userEvent.click(canvas.getByTestId("selection-note"));
    await waitFor(() =>
      expect(created()).toMatchObject({ audience: { audience: "everyone" } }),
    );
  },
};

export const WithoutAClubItIsOnlyMeOrEveryone: Story = {
  beforeEach({ msw }) {
    msw.use(http.get("/api/clubs", () => HttpResponse.json([])));
  },
  play: async ({ canvas, userEvent }) => {
    const menu = await choices(canvas, userEvent, "");
    await expectChoices(menu, [
      ["Only me", true],
      ["Everyone", false],
    ]);
    await userEvent.keyboard("{Escape}");
    await userEvent.click(
      canvas.getByRole("button", { name: "Highlight amber" }),
    );
    // Only me is the server's default, so the body leaves it out.
    await waitFor(() => expect(created()).toBeDefined());
    await expect(created()).not.toHaveProperty("audience");
  },
};

export const ANewSelectionStartsAtTheDefault: Story = {
  play: async ({ canvas, userEvent }) => {
    const menu = await choices(canvas, userEvent);
    await userEvent.click(
      menu.getByRole("menuitemcheckbox", { name: "Only me" }),
    );
    await expect(
      await canvas.findByRole("button", { name: "Seen by Only me" }),
    ).toBeVisible();
    await userEvent.keyboard("{Escape}");
    await waitFor(() =>
      expect(canvas.queryByTestId("audience-seen-by")).toBeNull(),
    );
    const row = await select(canvas);
    await expect(
      await row.findByRole("button", { name: "Seen by Sunday Readers" }),
    ).toBeVisible();
  },
};

export const AdjustingTheSelectionKeepsThePick: Story = {
  play: async ({ canvas, userEvent }) => {
    const menu = await choices(canvas, userEvent);
    await userEvent.click(
      menu.getByRole("menuitemcheckbox", { name: "Only me" }),
    );
    await expect(
      await canvas.findByRole("button", { name: "Seen by Only me" }),
    ).toBeVisible();
    // A handle drag: the glue reports a new, longer selection while the popover stays up.
    window.__omnibusOnSelection?.(
      JSON.stringify({
        cfiRange: "epubcfi(/6/8!/4/2,/1:10,/1:90)",
        text: `${PASSAGE} And the tides keep theirs.`,
        rect: { x: 300, y: 200, width: 180 },
      }),
    );
    await waitFor(() =>
      expect(
        canvas.getByRole("button", { name: "Seen by Only me" }),
      ).toBeVisible(),
    );
    await userEvent.click(
      canvas.getByRole("button", { name: "Highlight green" }),
    );
    await waitFor(() =>
      expect(created()).toMatchObject({
        color: "green",
        epub_cfi_range: "epubcfi(/6/8!/4/2,/1:10,/1:90)",
      }),
    );
    // Only me is the server's default, so the body leaves it out.
    await expect(created()).not.toHaveProperty("audience");
  },
};

export const TwoClubsTickTogetherWithTheMenuOpen: Story = {
  beforeEach({ msw }) {
    msw.use(clubsReading(true));
  },
  play: async ({ canvas, userEvent }) => {
    const menu = await choices(canvas, userEvent, "Hard Science");
    await userEvent.click(
      menu.getByRole("menuitemcheckbox", { name: "Sunday Readers" }),
    );
    await userEvent.click(
      menu.getByRole("menuitemcheckbox", { name: "Hard Science" }),
    );
    // Still open: clubs combine, and ticking one cleared Only me.
    await expectChoices(menu, [
      ["Only me", false],
      ["Sunday Readers", true],
      ["Hard Science", true],
      ["Everyone", false],
    ]);
    await userEvent.keyboard("{Escape}");
    const row = within(canvas.getByTestId("audience-seen-by"));
    await expect(
      row.getByRole("button", {
        name: "Seen by Hard Science and Sunday Readers",
      }),
    ).toHaveTextContent("Hard Science + 1");

    await userEvent.click(
      canvas.getByRole("button", { name: "Highlight green" }),
    );
    await waitFor(() =>
      expect(created()).toMatchObject({
        audience: { audience: "club", club_ids: [1, 2] },
      }),
    );
  },
};

export const EveryoneClearsTheClubs: Story = {
  beforeEach({ msw }) {
    msw.use(clubsReading(true));
  },
  play: async ({ canvas, userEvent }) => {
    let menu = await choices(canvas, userEvent, "Hard Science");
    await userEvent.click(
      menu.getByRole("menuitemcheckbox", { name: "Sunday Readers" }),
    );
    await userEvent.click(
      menu.getByRole("menuitemcheckbox", { name: "Hard Science" }),
    );
    await userEvent.click(
      menu.getByRole("menuitemcheckbox", { name: "Everyone" }),
    );
    // Everyone closes the menu, like Only me.
    await waitFor(() => expect(canvas.queryByRole("menu")).toBeNull());
    await userEvent.click(
      canvas.getByRole("button", { name: "Seen by Everyone" }),
    );
    menu = within(await canvas.findByRole("menu", { name: "Who can see it" }));
    await expectChoices(menu, [
      ["Only me", false],
      ["Sunday Readers", false],
      ["Hard Science", false],
      ["Everyone", true],
    ]);
  },
};

export const UntickingTheLastClubIsOnlyMe: Story = {
  play: async ({ canvas, userEvent }) => {
    const menu = await choices(canvas, userEvent);
    await userEvent.click(
      menu.getByRole("menuitemcheckbox", { name: "Sunday Readers" }),
    );
    await expectChoices(menu, [
      ["Only me", true],
      ["Sunday Readers", false],
      ["Everyone", false],
    ]);
    await userEvent.keyboard("{Escape}");
    await expect(
      canvas.getByRole("button", { name: "Seen by Only me" }),
    ).toBeVisible();
  },
};

export const NearTheTopTheMenuDropsBelowTheSelection: Story = {
  play: async ({ canvas, canvasElement }) => {
    await canvas.findByTestId("reader-header-chapter");
    window.__omnibusOnSelection?.(
      JSON.stringify({
        cfiRange: RANGE,
        text: PASSAGE,
        rect: { x: 300, y: 60, width: 120 },
      }),
    );
    await canvas.findByTestId("audience-seen-by");
    // Too tall to fit above a selection 60px down, so it sits below its first line.
    await waitFor(() =>
      expect(canvasElement.querySelector(".rd-selection-popover")).toHaveStyle({
        top: "96px",
      }),
    );
  },
};

const SAVED = () => [
  aWireHighlight({ id: 1, text: "The Beauty of the House is immeasurable." }),
  aWireHighlight({
    id: 2,
    text: "I am the Beloved Child of the House.",
    color: "green",
  }),
  aWireHighlight({
    id: 3,
    text: "The birds came back to the north stair.",
    color: "rose",
    audience: "everyone",
  }),
];

async function openDrawer(canvas: Canvas, userEvent: User) {
  await canvas.findByTestId("reader-header-chapter");
  await userEvent.click(
    canvas.getByRole("button", { name: "Highlights and notes" }),
  );
  const drawer = await canvas.findByTestId("reader-highlights-drawer");
  await waitFor(() => expect(within(drawer).queryByRole("status")).toBeNull());
  return within(drawer);
}

/** Each row's who-sees-it tag, in order. */
const tags = (drawer: Canvas) =>
  drawer.getAllByTestId("highlight-audience").map((t) => t.textContent);

export const EachRowSaysWhoSeesIt: Story = {
  beforeEach() {
    r.annotations.highlights = SAVED();
  },
  play: async ({ canvas, userEvent }) => {
    const drawer = await openDrawer(canvas, userEvent);
    await expect(tags(drawer)).toEqual(["Only me", "Only me", "Everyone"]);
  },
};

export const SelectedHighlightsShareInOneGo: Story = {
  beforeEach() {
    r.annotations.highlights = SAVED();
  },
  play: async ({ canvas, userEvent }) => {
    const drawer = await openDrawer(canvas, userEvent);
    await userEvent.click(drawer.getByRole("button", { name: "Select" }));
    await expect(drawer.getByText("0 of 3 selected")).toBeVisible();
    const bar = within(drawer.getByTestId("highlights-share-bar"));
    await expect(bar.getByRole("button", { name: "Share" })).toBeDisabled();
    // There is no way to pick every passage at once.
    await expect(
      drawer.queryByRole("button", { name: /(select|share) all/i }),
    ).toBeNull();

    const boxes = drawer.getAllByRole("checkbox");
    await userEvent.click(boxes[0] as HTMLElement);
    await userEvent.click(boxes[1] as HTMLElement);
    await expect(drawer.getByText("2 of 3 selected")).toBeVisible();
    await expect(
      bar.getByRole("checkbox", { name: "Sunday Readers" }),
    ).toBeChecked();
    await expect(
      bar.getByText("Shown once they’ve read that far."),
    ).toBeVisible();

    await userEvent.click(bar.getByRole("button", { name: "Share" }));
    await waitFor(() =>
      expect(r.annotationWrites).toContainEqual({
        method: "PUT",
        path: "/api/highlights/audience",
        body: { highlight_ids: [1, 2], audience: "club", club_ids: [1] },
      }),
    );
    // Done: select mode closes and the rows say who sees them now.
    await waitFor(() => expect(drawer.queryByRole("checkbox")).toBeNull());
    await expect(tags(drawer)).toEqual([
      "Sunday Readers",
      "Sunday Readers",
      "Everyone",
    ]);
  },
};

export const SeveralClubsShareInOneGoToo: Story = {
  beforeEach({ msw }) {
    r.annotations.highlights = SAVED();
    msw.use(clubsReading(true));
  },
  play: async ({ canvas, userEvent }) => {
    const drawer = await openDrawer(canvas, userEvent);
    await userEvent.click(drawer.getByRole("button", { name: "Select" }));
    await userEvent.click(drawer.getAllByRole("checkbox")[0] as HTMLElement);
    const bar = within(drawer.getByTestId("highlights-share-bar"));
    await bar.findByRole("checkbox", { name: "Hard Science" });
    await userEvent.click(
      bar.getByRole("checkbox", { name: "Sunday Readers" }),
    );
    await userEvent.click(bar.getByRole("checkbox", { name: "Hard Science" }));
    await expect(
      bar.getByRole("checkbox", { name: "Only me" }),
    ).not.toBeChecked();
    await userEvent.click(bar.getByRole("button", { name: "Share" }));
    await waitFor(() =>
      expect(r.annotationWrites).toContainEqual({
        method: "PUT",
        path: "/api/highlights/audience",
        body: { highlight_ids: [1], audience: "club", club_ids: [1, 2] },
      }),
    );
    await waitFor(() => expect(drawer.queryByRole("checkbox")).toBeNull());
    await expect(tags(drawer)).toEqual([
      "Hard Science, Sunday Readers",
      "Only me",
      "Everyone",
    ]);
  },
};

export const ARefusedShareSaysWhy: Story = {
  beforeEach({ msw }) {
    r.annotations.highlights = SAVED();
    msw.use(
      http.put(
        "/api/highlights/audience",
        () =>
          new HttpResponse("only highlights in EPUB books can be shared", {
            status: 400,
          }),
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const drawer = await openDrawer(canvas, userEvent);
    await userEvent.click(drawer.getByRole("button", { name: "Select" }));
    await userEvent.click(drawer.getAllByRole("checkbox")[0] as HTMLElement);
    await userEvent.click(drawer.getByRole("button", { name: "Share" }));
    await expect(await drawer.findByRole("alert")).toHaveTextContent(
      "only highlights in EPUB books can be shared",
    );
    // Still picking, with the pick kept, so it can be tried again.
    await expect(drawer.getByText("1 of 3 selected")).toBeVisible();
  },
};

export const ThePhoneSheetSharesToo: Story = {
  beforeEach() {
    r.annotations.highlights = SAVED();
  },
  play: async ({ canvas, userEvent }) => {
    await canvas.findByTestId("reader-header-chapter");
    await userEvent.click(canvas.getByTestId("reader-annotations"));
    const sheet = within(
      await canvas.findByTestId("reader-annotations-drawer"),
    );
    await waitFor(() => expect(tags(sheet)).toHaveLength(3));
    await userEvent.click(sheet.getByRole("button", { name: "Select" }));
    // Bookmarks step aside: only passages are shared.
    await expect(
      sheet.queryByRole("button", { name: "+ Bookmark" }),
    ).toBeNull();
    await userEvent.click(sheet.getAllByRole("checkbox")[2] as HTMLElement);
    await userEvent.click(sheet.getByRole("checkbox", { name: "Only me" }));
    await userEvent.click(sheet.getByRole("button", { name: "Share" }));
    await waitFor(() =>
      expect(r.annotationWrites).toContainEqual({
        method: "PUT",
        path: "/api/highlights/audience",
        body: { highlight_ids: [3], audience: "private" },
      }),
    );
  },
};
