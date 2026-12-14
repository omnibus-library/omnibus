import type { Meta, StoryObj } from "@storybook/react-vite";
import { expect, waitFor, within } from "storybook/test";
import { failing, hanging } from "../../testing/handlers";
import {
  aWireOmnisyncSettings,
  omnisyncSettingsHandlers,
} from "../../testing/omnisyncHandlers";
import { OmnisyncCard } from "./OmnisyncCard";

const ROUTE = "/api/admin/omnisync";
const SWITCH = "Omnisync";

const saved: boolean[] = [];
const retries: number[] = [];

const MODEL = aWireOmnisyncSettings().model;
// What the server records when the download fails.
const DOWNLOAD_FAILED =
  "The model couldn’t be downloaded. Check the server can reach GitHub, or install it by hand.";
const PIRANESI = {
  book_uuid: "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0",
  title: "Piranesi",
  progress: 0.38,
};

const withSettings =
  (settings: ReturnType<typeof aWireOmnisyncSettings>): Story["beforeEach"] =>
  ({ msw }) => {
    msw.use(...omnisyncSettingsHandlers(settings, saved, retries));
  };

const meta = {
  title: "Pages/Admin/OmnisyncCard",
  component: OmnisyncCard,
  beforeEach({ msw }) {
    saved.length = 0;
    retries.length = 0;
    msw.use(
      ...omnisyncSettingsHandlers(aWireOmnisyncSettings(), saved, retries),
    );
  },
} satisfies Meta<typeof OmnisyncCard>;

export default meta;
type Story = StoryObj<typeof meta>;

export const OnWithTheModelReady: Story = {
  play: async ({ canvas }) => {
    const toggle = await canvas.findByRole("switch", { name: SWITCH });
    await waitFor(() => expect(toggle).toBeChecked());
    await expect(canvas.getByTestId("omnisync-state")).toHaveTextContent(
      "Omnisync is on",
    );
    await expect(canvas.getByTestId("omnisync-note")).toHaveTextContent(
      "Turning it off stops and clears anything waiting. Books already matched stay matched.",
    );
    await expect(canvas.getByTestId("omnisync-model")).toHaveTextContent(
      "Ready",
    );
    await expect(canvas.getByTestId("omnisync-credit")).toHaveTextContent(
      "licensed CC BY 4.0",
    );
    // Nothing is running or waiting, so neither row is drawn.
    await expect(canvas.queryByTestId("omnisync-running")).toBeNull();
    await expect(canvas.queryByTestId("omnisync-waiting")).toBeNull();
  },
};

export const OffShowsOnlyTheSwitch: Story = {
  beforeEach: withSettings(
    aWireOmnisyncSettings({
      enabled: false,
      model: { ...MODEL, status: "missing" },
    }),
  ),
  play: async ({ canvas }) => {
    const toggle = await canvas.findByRole("switch", { name: SWITCH });
    await waitFor(() => expect(toggle).toBeEnabled());
    await expect(toggle).not.toBeChecked();
    await expect(canvas.getByTestId("omnisync-state")).toHaveTextContent(
      "Omnisync is off",
    );
    await expect(canvas.getByTestId("omnisync-note")).toHaveTextContent(
      "Turning it on downloads an 85 MB speech model. Nothing is matched until you ask for it on a book’s Files tab.",
    );
    await expect(canvas.queryByTestId("omnisync-details")).toBeNull();
  },
};

export const TurningItOnSavesAndShowsTheModelRow: Story = {
  beforeEach: withSettings(
    aWireOmnisyncSettings({
      enabled: false,
      model: { ...MODEL, status: "missing" },
    }),
  ),
  play: async ({ canvas, userEvent }) => {
    const toggle = await canvas.findByRole("switch", { name: SWITCH });
    await waitFor(() => expect(toggle).toBeEnabled());

    await userEvent.click(toggle);

    await waitFor(() => expect(saved).toEqual([true]));
    await waitFor(() => expect(toggle).toBeChecked());
    await expect(await canvas.findByTestId("omnisync-model")).toHaveTextContent(
      "Starting the download",
    );
  },
};

export const OffWithTheModelInstalledPromisesNoDownload: Story = {
  beforeEach: withSettings(aWireOmnisyncSettings({ enabled: false })),
  play: async ({ canvas }) => {
    const toggle = await canvas.findByRole("switch", { name: SWITCH });
    await waitFor(() => expect(toggle).toBeEnabled());
    await expect(canvas.getByTestId("omnisync-note")).toHaveTextContent(
      /^Nothing is matched until you ask for it on a book’s Files tab\.$/,
    );
  },
};

export const TurningItOffMidMatchConfirmsFirst: Story = {
  beforeEach: withSettings(
    aWireOmnisyncSettings({ running: PIRANESI, queued: 2 }),
  ),
  play: async ({ canvas, userEvent }) => {
    const running = await canvas.findByTestId("omnisync-running");
    await expect(
      within(running).getByRole("link", { name: "Piranesi" }),
    ).toHaveAttribute("href", `/books/${PIRANESI.book_uuid}`);
    // The share sits on its own line, so it never wraps away from a separator.
    await expect(
      within(running).getByTestId("omnisync-running-progress"),
    ).toHaveTextContent(/^38%$/);
    await expect(canvas.getByTestId("omnisync-waiting")).toHaveTextContent(
      "2 books",
    );
    const toggle = canvas.getByRole("switch", { name: SWITCH });

    await userEvent.click(toggle);

    const dialog = await canvas.findByRole("dialog", {
      name: "Turn Omnisync off?",
    });
    await expect(dialog).toHaveTextContent(
      "Matching Piranesi stops, and 2 waiting books are dropped. Books already matched stay matched.",
    );
    await expect(saved).toEqual([]);
    await expect(toggle).toBeChecked();

    await userEvent.click(
      within(dialog).getByRole("button", { name: "Turn off" }),
    );

    await waitFor(() => expect(saved).toEqual([false]));
    await waitFor(() => expect(toggle).not.toBeChecked());
    await waitFor(() =>
      expect(canvas.queryByTestId("omnisync-details")).toBeNull(),
    );
    await waitFor(() =>
      expect(canvas.queryByTestId("omnisync-off-dialog")).toBeNull(),
    );
  },
};

export const DismissingTheTurnOffKeepsItOn: Story = {
  beforeEach: withSettings(aWireOmnisyncSettings({ running: PIRANESI })),
  play: async ({ canvas, userEvent }) => {
    await canvas.findByTestId("omnisync-running");
    const toggle = canvas.getByRole("switch", { name: SWITCH });

    await userEvent.click(toggle);
    const dialog = await canvas.findByRole("dialog", {
      name: "Turn Omnisync off?",
    });
    await expect(dialog).toHaveTextContent(
      "Matching Piranesi stops. Books already matched stay matched.",
    );
    await userEvent.click(
      within(dialog).getByRole("button", { name: "Cancel" }),
    );

    await expect(canvas.queryByTestId("omnisync-off-dialog")).toBeNull();
    await expect(saved).toEqual([]);
    await expect(toggle).toBeChecked();
    await expect(canvas.getByTestId("omnisync-running")).toBeVisible();
  },
};

export const TurningItOffWhenIdleNeedsNoConfirm: Story = {
  play: async ({ canvas, userEvent }) => {
    const toggle = await canvas.findByRole("switch", { name: SWITCH });
    await waitFor(() => expect(toggle).toBeChecked());

    await userEvent.click(toggle);

    await waitFor(() => expect(saved).toEqual([false]));
    await expect(canvas.queryByTestId("omnisync-off-dialog")).toBeNull();
    await waitFor(() => expect(toggle).not.toBeChecked());
  },
};

export const ShowsTheModelDownloading: Story = {
  beforeEach: withSettings(
    aWireOmnisyncSettings({
      model: { ...MODEL, status: "downloading", progress: 0.41 },
    }),
  ),
  play: async ({ canvas }) => {
    const line = await canvas.findByTestId("omnisync-model");
    await expect(line).toHaveTextContent("Downloading · 41%");
    await expect(line).toHaveAttribute("role", "status");
    await expect(canvas.queryByTestId("omnisync-credit")).toBeNull();
  },
};

export const AFailedDownloadSaysWhyAndTriesAgain: Story = {
  beforeEach: withSettings(
    aWireOmnisyncSettings({
      model: { ...MODEL, status: "failed", error: DOWNLOAD_FAILED },
    }),
  ),
  play: async ({ canvas, userEvent }) => {
    const line = await canvas.findByTestId("omnisync-model");
    await expect(line).toHaveAttribute("role", "alert");
    await expect(line).toHaveTextContent(DOWNLOAD_FAILED);

    await userEvent.click(canvas.getByTestId("omnisync-model-retry"));

    await waitFor(() => expect(retries).toEqual([1]));
    await waitFor(() =>
      expect(canvas.getByTestId("omnisync-model")).toHaveTextContent(
        "Downloading · 0%",
      ),
    );
    await expect(canvas.queryByTestId("omnisync-model-retry")).toBeNull();
  },
};

export const ARefusedRetrySaysWhy: Story = {
  beforeEach({ msw }) {
    msw.use(
      failing("post", `${ROUTE}/model/retry`, 409),
      ...omnisyncSettingsHandlers(
        aWireOmnisyncSettings({
          model: { ...MODEL, status: "failed", error: DOWNLOAD_FAILED },
        }),
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByTestId("omnisync-model-retry"));
    await expect(
      await canvas.findByTestId("omnisync-model-retry-error"),
    ).toHaveTextContent("Couldn’t start it: failed with 409");
  },
};

export const ARefusedSwitchPutsItBackAndSaysWhy: Story = {
  beforeEach({ msw }) {
    msw.use(failing("put", ROUTE, 500));
  },
  play: async ({ canvas, userEvent }) => {
    const toggle = await canvas.findByRole("switch", { name: SWITCH });
    await waitFor(() => expect(toggle).toBeChecked());

    await userEvent.click(toggle);

    await expect(
      await canvas.findByTestId("omnisync-switch-error"),
    ).toHaveTextContent("Couldn’t save it: failed with 500");
    await waitFor(() => expect(toggle).toBeChecked());
  },
};

export const TheSwitchWaitsAtCentreUntilItsStateLoads: Story = {
  beforeEach({ msw }) {
    msw.use(hanging(ROUTE));
  },
  play: async ({ canvas }) => {
    const toggle = await canvas.findByTestId("omnisync-toggle");
    await expect(toggle).toBeDisabled();
    await expect(toggle).toHaveClass("ld-unknown");
    await expect(canvas.getByTestId("omnisync-note")).toHaveTextContent(
      "Checking whether Omnisync is on…",
    );
    await expect(canvas.queryByTestId("omnisync-details")).toBeNull();
  },
};

export const AnUnreadableStateOffersARetry: Story = {
  beforeEach({ msw }) {
    msw.use(failing("get", ROUTE, 500));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByTestId("omnisync-load-error"),
    ).toHaveTextContent("Couldn’t read Omnisync’s state: failed with 500");
    await expect(canvas.getByTestId("omnisync-retry")).toBeEnabled();
  },
};
