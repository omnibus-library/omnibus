import type { Meta, StoryObj } from "@storybook/react-vite";
import { Route, Routes, useParams } from "react-router";
import { expect, waitFor, within } from "storybook/test";
import {
  type ClubWorld,
  type ClubWrite,
  clubHandlers,
  clubWorld,
  hangingClubs,
  siloWatch,
} from "../../testing/clubHandlers";
import { Clubs } from "./Clubs";

const writes: ClubWrite[] = [];
let world: ClubWorld = clubWorld();

function Opened() {
  return <p>Club {useParams().id} opened</p>;
}

const meta = {
  title: "Pages/Clubs",
  component: Clubs,
  parameters: { path: "/clubs" },
  beforeEach({ msw }) {
    writes.length = 0;
    world = clubWorld();
    msw.use(...clubHandlers(world, writes));
  },
  render: () => (
    <Routes>
      <Route path="/clubs" element={<Clubs />} />
      <Route path="/clubs/:id" element={<Opened />} />
    </Routes>
  ),
} satisfies Meta<typeof Clubs>;

export default meta;
type Story = StoryObj<typeof meta>;

const section = (canvas: ReturnType<typeof within>, name: string) =>
  within(canvas.getByRole("region", { name }));

export const InvitationsThenYourClubsThenOpenClubs: Story = {
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByRole("heading", { level: 1, name: "Clubs" }),
    ).toBeVisible();
    await expect(canvas.getByText("1 club · 1 invitation")).toBeVisible();
    const regions = canvas
      .getAllByRole("region")
      .map((r) => r.getAttribute("aria-label"));
    await expect(regions).toEqual(["Invitations", "Your clubs", "Open clubs"]);

    const invitation = section(canvas, "Invitations");
    await expect(
      invitation.getByRole("link", { name: "Hard Science" }),
    ).toBeVisible();
    await expect(
      invitation.getByText("Theo invited you · reading The Martian"),
    ).toBeVisible();
    await expect(
      invitation.getByText("Joining shares your progress on the club’s book."),
    ).toBeVisible();

    const card = section(canvas, "Your clubs").getByRole("link", {
      name: /Sunday Readers/,
    });
    await expect(card).toHaveAttribute("href", "/clubs/1");
    await expect(card).toHaveTextContent("You run it");
    await expect(card).toHaveTextContent("Reading Piranesi");
    await expect(card).toHaveTextContent("You’re at 62% · 1 of 5 finished");

    const open = section(canvas, "Open clubs");
    await expect(
      await open.findByRole("button", { name: "Join Silo Watch" }),
    ).toBeVisible();
    await expect(open.getByText("2 members · reading Wool")).toBeVisible();
  },
};

export const AcceptingAnInvitationMovesTheClubIntoYours: Story = {
  play: async ({ canvas, userEvent }) => {
    const invitation = within(await canvas.findByTestId("club-invitation"));

    await userEvent.click(invitation.getByRole("button", { name: "Accept" }));

    await waitFor(() =>
      expect(writes).toEqual([
        {
          method: "POST",
          path: "/api/club-invitations/2",
          body: { accept: true },
        },
      ]),
    );
    await waitFor(() =>
      expect(
        canvas.queryByRole("region", { name: "Invitations" }),
      ).not.toBeInTheDocument(),
    );
    await expect(
      section(canvas, "Your clubs").getByRole("link", { name: /Hard Science/ }),
    ).toBeVisible();
  },
};

export const DecliningAnInvitationRemovesIt: Story = {
  play: async ({ canvas, userEvent }) => {
    const invitation = within(await canvas.findByTestId("club-invitation"));

    await userEvent.click(invitation.getByRole("button", { name: "Decline" }));

    await waitFor(() =>
      expect(writes).toEqual([
        {
          method: "POST",
          path: "/api/club-invitations/2",
          body: { accept: false },
        },
      ]),
    );
    await waitFor(() =>
      expect(canvas.queryByTestId("club-invitation")).not.toBeInTheDocument(),
    );
    await expect(
      section(canvas, "Your clubs").queryByText("Hard Science"),
    ).not.toBeInTheDocument();
  },
};

export const JoiningAnOpenClubTakesOneClick: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Join Silo Watch" }),
    );

    await waitFor(() =>
      expect(writes).toEqual([{ method: "POST", path: "/api/clubs/3/join" }]),
    );
    await expect(
      await section(canvas, "Your clubs").findByRole("link", {
        name: /Silo Watch/,
      }),
    ).toBeVisible();
    await expect(
      await section(canvas, "Open clubs").findByText("None yet."),
    ).toBeVisible();
  },
};

export const NoClubsYetStillListsOpenOnes: Story = {
  beforeEach() {
    world.clubs = [siloWatch()];
  },
  play: async ({ canvas }) => {
    await expect(await canvas.findByTestId("clubs-empty")).toHaveTextContent(
      "No clubs yetStart one and invite readers.New club",
    );
    await expect(canvas.getByText("0 clubs")).toBeVisible();
    await expect(
      canvas.queryByRole("region", { name: "Invitations" }),
    ).not.toBeInTheDocument();
    await expect(
      await canvas.findByRole("button", { name: "Join Silo Watch" }),
    ).toBeVisible();
  },
};

export const NewClubCreatesItAndOpensIt: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "New club" }),
    );
    const dialog = within(canvas.getByRole("dialog", { name: "New club" }));
    await expect(dialog.getByRole("textbox", { name: "Name" })).toHaveFocus();
    await expect(
      dialog.getByRole("button", { name: "Invited readers" }),
    ).toHaveAttribute("aria-pressed", "true");

    await userEvent.type(
      dialog.getByRole("textbox", { name: "Name" }),
      "Long Books",
    );
    await userEvent.type(
      dialog.getByRole("textbox", { name: "Description" }),
      "One long book a season.",
    );
    await userEvent.click(
      dialog.getByRole("button", { name: "Everyone here" }),
    );
    await userEvent.click(dialog.getByRole("button", { name: "Create club" }));

    await expect(await canvas.findByText("Club 4 opened")).toBeVisible();
    await expect(writes).toEqual([
      {
        method: "POST",
        path: "/api/clubs",
        body: {
          name: "Long Books",
          description: "One long book a season.",
          visibility: "open",
        },
      },
    ]);
  },
};

export const NewClubRefusesABlankName: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "New club" }),
    );
    const dialog = within(canvas.getByRole("dialog", { name: "New club" }));

    await userEvent.click(dialog.getByRole("button", { name: "Create club" }));

    await expect(dialog.getByRole("alert")).toHaveTextContent(
      "A club needs a name.",
    );
    await expect(writes).toEqual([]);
  },
};

export const WaitsWhileTheClubsLoad: Story = {
  beforeEach({ msw }) {
    msw.use(...hangingClubs());
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText("Gathering your clubs"),
    ).toBeInTheDocument();
    await expect(canvas.queryByText("No clubs yet")).not.toBeInTheDocument();
  },
};

export const ClubsOffIsNotFound: Story = {
  beforeEach() {
    world.disabled = true;
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByRole("heading", { name: "Page not found" }),
    ).toBeVisible();
  },
};

export const OfflineSaysSoAndTriesAgain: Story = {
  beforeEach() {
    world.offline = true;
  },
  play: async ({ canvas, userEvent }) => {
    await expect(
      await canvas.findByRole("heading", { name: "You’re offline" }),
    ).toBeVisible();
    await expect(canvas.getByText("Clubs need a connection.")).toBeVisible();

    world.offline = false;
    await userEvent.click(canvas.getByRole("button", { name: "Try again" }));

    await expect(
      await canvas.findByRole("heading", { level: 1, name: "Clubs" }),
    ).toBeVisible();
  },
};
