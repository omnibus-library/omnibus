import type { Meta, StoryObj } from "@storybook/react-vite";
import { HttpResponse, http } from "msw";
import { Route, Routes } from "react-router";
import { expect, waitFor, within } from "storybook/test";
import type { CreateShelfRequest } from "../../api/generated/schemas";
import {
  createShelfHandler,
  deferred,
  failing,
  hanging,
  shelfFavoriteHandlers,
  shelvesHandler,
} from "../../testing/handlers";
import { aWireShelf, aWireShelfDetail, WIRE_ADA } from "../../testing/wire";
import { Shelves } from "./Shelves";

const created: CreateShelfRequest[] = [];
const favoriteWrites: string[] = [];

const BOB = { owner_user_id: 2, owner_username: "bob" };

const SHELVES = [
  aWireShelf({ id: 3, name: "Winter reads", book_count: 3 }),
  aWireShelf({
    id: 4,
    kind: "smart",
    name: "Yearlies",
    visibility: "public",
    book_count: 9,
  }),
  aWireShelf({
    id: 6,
    name: "Bob’s picks",
    visibility: "public",
    book_count: 4,
    ...BOB,
  }),
  aWireShelf({ id: 7, name: "Bob’s secret", book_count: 2, ...BOB }),
];

const meta = {
  title: "Pages/Shelves",
  component: Shelves,
  parameters: { path: "/shelves" },
  beforeEach({ msw }) {
    localStorage.removeItem("omnibus.discovery_prefs");
    created.length = 0;
    msw.use(shelvesHandler(SHELVES));
  },
  render: () => (
    <Routes>
      <Route path="/shelves" element={<Shelves />} />
      <Route path="/shelves/:id" element={<p>The shelf</p>} />
    </Routes>
  ),
} satisfies Meta<typeof Shelves>;

export default meta;
type Story = StoryObj<typeof meta>;

const cardIds = (group: HTMLElement) =>
  within(group)
    .getAllByRole("link")
    .map((card) => card.getAttribute("data-testid"));

export const Loaded: Story = {
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByRole("heading", { level: 1, name: "Shelves" }),
    ).toBeInTheDocument();
    await expect(await canvas.findByTestId("shelves-census")).toHaveTextContent(
      "4 shelves · 2 yours · 2 from 1 other reader",
    );
    await expect(
      canvas.getAllByRole("heading", { level: 2 }).map((h) => h.textContent),
    ).toEqual(["Your shelves", "bob’s shelves"]);
    const mine = canvas.getByRole("region", { name: "Your shelves" });
    await expect(cardIds(mine)).toEqual(["shelf-card-3", "shelf-card-4"]);
    await expect(within(mine).getByTestId("shelf-card-3")).toHaveAttribute(
      "href",
      "/shelves/3",
    );
    await expect(within(mine).getByTestId("shelf-card-3")).toHaveTextContent(
      "You",
    );
    const theirs = canvas.getByRole("region", { name: "bob’s shelves" });
    await expect(within(theirs).getByTestId("shelf-card-6")).toHaveTextContent(
      "bob",
    );
  },
};

export const AdminNote: Story = {
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByTestId("shelves-admin-note"),
    ).toHaveTextContent(
      "Includes other readers’ private shelves — you can see them as an admin.",
    );
  },
};

export const NoAdminNoteForReaders: Story = {
  parameters: { user: { ...WIRE_ADA, is_admin: false } },
  play: async ({ canvas }) => {
    await canvas.findByTestId("shelves-census");
    await expect(canvas.queryByTestId("shelves-admin-note")).toBeNull();
  },
};

export const OwnerChipNarrows: Story = {
  play: async ({ canvas, userEvent }) => {
    const bob = await canvas.findByTestId("shelves-owner-2");
    await expect(canvas.getByTestId("shelves-owner-1")).toHaveTextContent(
      "You",
    );

    await userEvent.click(bob);

    await expect(bob).toHaveAttribute("aria-pressed", "true");
    await waitFor(() =>
      expect(
        canvas.getAllByRole("heading", { level: 2 }).map((h) => h.textContent),
      ).toEqual(["bob’s shelves"]),
    );

    await userEvent.click(bob);

    await waitFor(() =>
      expect(canvas.getAllByRole("heading", { level: 2 })).toHaveLength(2),
    );
  },
};

export const KindFilter: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Hand-picked" }),
    );

    await waitFor(() =>
      expect(
        canvas.getAllByTestId(/^shelf-card-/).map((c) => c.dataset.testid),
      ).toEqual(["shelf-card-3", "shelf-card-6", "shelf-card-7"]),
    );
  },
};

export const TextFilterToNone: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.type(
      await canvas.findByRole("searchbox", {
        name: "Filter shelves by name or owner",
      }),
      "zzz",
    );

    await expect(
      await canvas.findByText("No shelves match “zzz”."),
    ).toBeInTheDocument();

    await userEvent.click(
      canvas.getByRole("button", { name: "Clear filters" }),
    );

    await expect(
      await canvas.findByRole("region", { name: "Your shelves" }),
    ).toBeInTheDocument();
    await expect(
      canvas.getByRole("searchbox", {
        name: "Filter shelves by name or owner",
      }),
    ).toHaveValue("");
  },
};

export const FilterMatchesOwner: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.type(
      await canvas.findByRole("searchbox", {
        name: "Filter shelves by name or owner",
      }),
      "bob secret",
    );

    await waitFor(() =>
      expect(canvas.getAllByTestId(/^shelf-card-/)).toHaveLength(1),
    );
    await expect(canvas.getByTestId("shelf-card-7")).toBeInTheDocument();
  },
};

export const Empty: Story = {
  beforeEach({ msw }) {
    msw.use(shelvesHandler([]));
  },
  play: async ({ canvas }) => {
    await expect(await canvas.findByTestId("shelves-census")).toHaveTextContent(
      "No shelves yet",
    );
    await expect(
      canvas.getByText(
        "No shelves yet — gather books by hand, or let a rule fill one for you.",
      ),
    ).toBeInTheDocument();
    await expect(canvas.getByTestId("shelves-empty-new")).toHaveTextContent(
      "＋ New shelf",
    );
    await expect(
      canvas.queryByRole("button", { name: "Clear filters" }),
    ).toBeNull();
  },
};

export const Loading: Story = {
  beforeEach({ msw }) {
    msw.use(hanging("/api/shelves"));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText("Gathering your shelves"),
    ).toBeInTheDocument();
  },
};

export const Failing: Story = {
  beforeEach({ msw }) {
    msw.use(failing("get", "/api/shelves", 500));
  },
  play: async ({ canvas }) => {
    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "failed with 500",
    );
  },
};

export const SortByCount: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Most books" }),
    );

    await waitFor(() =>
      expect(
        cardIds(canvas.getByRole("region", { name: "Your shelves" })),
      ).toEqual(["shelf-card-4", "shelf-card-3"]),
    );
    await expect(
      JSON.parse(localStorage.getItem("omnibus.discovery_prefs") ?? "{}"),
    ).toMatchObject({ shelves_sort: "book_count" });
  },
};

export const NewShelf: Story = {
  beforeEach({ msw }) {
    msw.use(
      createShelfHandler(created, {
        created: aWireShelfDetail({ id: 9, name: "Cosy reads" }),
      }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByTestId("new-shelf"));
    await userEvent.type(
      await canvas.findByRole("textbox", { name: "Shelf name" }),
      "Cosy reads",
    );

    await userEvent.click(canvas.getByRole("button", { name: "Create" }));

    await expect(await canvas.findByText("The shelf")).toBeInTheDocument();
    await expect(created).toHaveLength(1);
  },
};

export const NewShelfFromEmpty: Story = {
  beforeEach({ msw }) {
    msw.use(shelvesHandler([]));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByTestId("shelves-empty-new"));

    await expect(
      await canvas.findByRole("dialog", { name: "New shelf" }),
    ).toBeInTheDocument();

    await userEvent.click(canvas.getByRole("button", { name: "Cancel" }));

    await waitFor(() =>
      expect(canvas.queryByRole("dialog", { name: "New shelf" })).toBeNull(),
    );
  },
};

/** Bob's public shelf starts unfavorited: its star flips the label both ways and sends each change. */
export const FavoriteToggle: Story = {
  beforeEach({ msw }) {
    favoriteWrites.length = 0;
    msw.use(
      ...shelfFavoriteHandlers(
        SHELVES.map((s) => (s.id === 6 ? { ...s, favorite: false } : s)),
        favoriteWrites,
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const star = await canvas.findByTestId("shelf-favorite-6");
    await expect(star).toHaveAccessibleName("Favorite");
    await expect(star).toHaveAccessibleDescription("Bob’s picks");

    await userEvent.click(star);
    await waitFor(() => expect(star).toHaveAccessibleName("Favorited"));
    // A click while the first save is in flight is ignored, so wait for it to settle.
    await waitFor(() => expect(star).toHaveAttribute("aria-busy", "false"));
    await expect(favoriteWrites).toEqual(["favorite:6"]);

    await userEvent.click(star);
    await waitFor(() => expect(star).toHaveAccessibleName("Favorite"));
    // The star flips before the request goes out, so wait for it to arrive.
    await waitFor(() =>
      expect(favoriteWrites).toEqual(["favorite:6", "unfavorite:6"]),
    );
  },
};

/** A refused toggle puts the star back and says so in a toast. */
export const FavoriteRefused: Story = {
  beforeEach({ msw }) {
    favoriteWrites.length = 0;
    msw.use(
      ...shelfFavoriteHandlers(SHELVES, favoriteWrites, { refuse: true }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const star = await canvas.findByTestId("shelf-favorite-3");
    await expect(star).toHaveAccessibleName("Favorited");

    await userEvent.click(star);

    await expect(
      await canvas.findByText(
        "Couldn’t unfavorite Winter reads: failed with 500",
      ),
    ).toBeInTheDocument();
    await waitFor(() => expect(star).toHaveAccessibleName("Favorited"));
    await expect(favoriteWrites).toEqual(["unfavorite:3"]);
  },
};

// Holds FavoriteInFlight's PUT until the story releases it.
let favoriteGate = deferred();
// Every favorite write FavoriteInFlight sends, logged as it arrives rather than as it is answered.
const favoriteSent: string[] = [];

/** A second click while the first change is on its way is ignored, so the two can't land out of order. */
export const FavoriteInFlight: Story = {
  beforeEach({ msw }) {
    favoriteWrites.length = 0;
    favoriteSent.length = 0;
    favoriteGate = deferred();
    msw.use(
      // Both answer nothing once they have logged (the PUT once released), so the request falls through to the handlers below.
      http.put("/api/shelves/:id/favorite", ({ params }) => {
        favoriteSent.push(`favorite:${params.id}`);
        return favoriteGate.promise;
      }),
      http.delete("/api/shelves/:id/favorite", ({ params }) => {
        favoriteSent.push(`unfavorite:${params.id}`);
      }),
      ...shelfFavoriteHandlers(
        SHELVES.map((s) => (s.id === 6 ? { ...s, favorite: false } : s)),
        favoriteWrites,
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const star = await canvas.findByTestId("shelf-favorite-6");

    await userEvent.click(star);
    await waitFor(() => expect(star).toHaveAccessibleName("Favorited"));
    await expect(star).toHaveAttribute("aria-busy", "true");
    await userEvent.click(star);

    favoriteGate.release();
    // Not busy means no write for this shelf is pending, so any second write has already arrived.
    await waitFor(() => expect(star).toHaveAttribute("aria-busy", "false"));
    await expect(star).toHaveAccessibleName("Favorited");
    await expect(favoriteSent).toEqual(["favorite:6"]);
    await expect(favoriteWrites).toEqual(["favorite:6"]);
  },
};

// Hold FavoriteTwoAtOnce's PUTs for shelves 4 and 6 until the story releases each.
let gate4 = deferred();
let gate6 = deferred();
// How many times the shelf list has been read.
let listReads = 0;

/** Two shelves starred at once both stay starred, and only the last save to settle reads the list again. */
export const FavoriteTwoAtOnce: Story = {
  beforeEach({ msw }) {
    favoriteWrites.length = 0;
    favoriteSent.length = 0;
    gate4 = deferred();
    gate6 = deferred();
    listReads = 0;
    msw.use(
      // Each answers nothing once it has logged (the PUT once released), so the request falls through to the handlers below.
      http.get("/api/shelves", () => {
        listReads += 1;
      }),
      http.put("/api/shelves/:id/favorite", ({ params }) => {
        favoriteSent.push(`favorite:${params.id}`);
        return (params.id === "4" ? gate4 : gate6).promise;
      }),
      ...shelfFavoriteHandlers(
        SHELVES.map((s) =>
          s.id === 4 || s.id === 6 ? { ...s, favorite: false } : s,
        ),
        favoriteWrites,
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const first = await canvas.findByTestId("shelf-favorite-4");
    const second = await canvas.findByTestId("shelf-favorite-6");
    const reads = listReads;

    await userEvent.click(first);
    await userEvent.click(second);
    await waitFor(() =>
      expect(favoriteSent).toEqual(["favorite:4", "favorite:6"]),
    );
    await expect(first).toHaveAccessibleName("Favorited");
    await expect(second).toHaveAccessibleName("Favorited");

    gate4.release();
    // Not busy means the first save has settled, along with any read it started.
    await waitFor(() => expect(first).toHaveAttribute("aria-busy", "false"));
    await expect(listReads).toBe(reads);
    await expect(first).toHaveAccessibleName("Favorited");
    await expect(second).toHaveAccessibleName("Favorited");

    gate6.release();
    await waitFor(() => expect(second).toHaveAttribute("aria-busy", "false"));
    await expect(listReads).toBe(reads + 1);
    await expect(first).toHaveAccessibleName("Favorited");
    await expect(second).toHaveAccessibleName("Favorited");
    await expect(favoriteWrites).toEqual(["favorite:4", "favorite:6"]);
  },
};

// Holds FavoriteRefusedOffScreen's DELETE until the story releases it, then refuses it.
let refuseGate = deferred();

/** A refusal that lands after its card was filtered away still says so, and the star is back once the card returns. */
export const FavoriteRefusedOffScreen: Story = {
  beforeEach({ msw }) {
    refuseGate = deferred();
    msw.use(
      http.delete("/api/shelves/:id/favorite", async () => {
        await refuseGate.promise;
        return new HttpResponse("failed with 500", { status: 500 });
      }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const star = await canvas.findByTestId("shelf-favorite-3");
    await userEvent.click(star);
    await waitFor(() => expect(star).toHaveAccessibleName("Favorite"));

    const filter = canvas.getByTestId("shelves-filter");
    await userEvent.type(filter, "Bob");
    await waitFor(() =>
      expect(canvas.queryByTestId("shelf-favorite-3")).toBeNull(),
    );
    refuseGate.release();

    await expect(
      await canvas.findByText(
        "Couldn’t unfavorite Winter reads: failed with 500",
      ),
    ).toBeInTheDocument();
    await userEvent.clear(filter);
    await expect(
      await canvas.findByTestId("shelf-favorite-3"),
    ).toHaveAccessibleName("Favorited");
  },
};
