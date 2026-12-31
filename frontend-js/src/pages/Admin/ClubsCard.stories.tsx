import type { Meta, StoryObj } from "@storybook/react-vite";
import { expect, waitFor } from "storybook/test";
import { clubsSettingHandlers } from "../../testing/adminHandlers";
import { failing, hanging } from "../../testing/handlers";
import { ClubsCard } from "./ClubsCard";

const SETTING = "/api/settings/clubs";
const SWITCH = "Allow book clubs";

const saved: boolean[] = [];

const meta = {
  title: "Pages/Admin/ClubsCard",
  component: ClubsCard,
  beforeEach({ msw }) {
    saved.length = 0;
    msw.use(...clubsSettingHandlers(true, { saved }));
  },
} satisfies Meta<typeof ClubsCard>;

export default meta;
type Story = StoryObj<typeof meta>;

export const OnByDefault: Story = {
  play: async ({ canvas }) => {
    const toggle = await canvas.findByRole("switch", { name: SWITCH });
    await waitFor(() => expect(toggle).toBeChecked());
    await expect(canvas.getByTestId("clubs-note")).toHaveTextContent(
      "Readers can form clubs to read a book together.",
    );
  },
};

export const TurningClubsOffSavesAndSaysNothingIsDeleted: Story = {
  play: async ({ canvas, userEvent }) => {
    const toggle = await canvas.findByRole("switch", { name: SWITCH });
    await waitFor(() => expect(toggle).toBeEnabled());

    await userEvent.click(toggle);

    await waitFor(() => expect(saved).toEqual([false]));
    await waitFor(() => expect(toggle).not.toBeChecked());
    await expect(canvas.getByTestId("clubs-note")).toHaveTextContent(
      "Clubs are hidden from every reader. Nothing is deleted.",
    );

    await userEvent.click(toggle);

    await waitFor(() => expect(saved).toEqual([false, true]));
    await waitFor(() => expect(toggle).toBeChecked());
  },
};

export const WaitsAtCentreWhileUnknown: Story = {
  beforeEach({ msw }) {
    msw.use(hanging(SETTING));
  },
  play: async ({ canvas }) => {
    const toggle = await canvas.findByRole("switch", { name: SWITCH });
    // Unknown is neither on nor off: the knob waits and the switch can't be pressed.
    await expect(toggle).toBeDisabled();
    await expect(toggle).toHaveClass("ld-unknown");
    await expect(canvas.getByTestId("clubs-note")).toHaveTextContent(
      "Checking whether clubs are on…",
    );
  },
};

export const AFailedReadOffersRetry: Story = {
  beforeEach({ msw }) {
    msw.use(failing("get", SETTING, 500));
  },
  play: async ({ canvas }) => {
    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "failed with 500",
    );
    await expect(canvas.getByRole("button", { name: "Retry" })).toBeVisible();
    await expect(canvas.getByRole("switch", { name: SWITCH })).toBeDisabled();
  },
};

export const AFailedSaveSaysSoAndKeepsTheSwitch: Story = {
  beforeEach({ msw }) {
    msw.use(failing("post", SETTING, 500));
  },
  play: async ({ canvas, userEvent }) => {
    const toggle = await canvas.findByRole("switch", { name: SWITCH });
    await waitFor(() => expect(toggle).toBeEnabled());

    await userEvent.click(toggle);

    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "failed with 500",
    );
    await waitFor(() => expect(toggle).toBeChecked());
  },
};
