import type { Meta, StoryObj } from "@storybook/react-vite";
import { expect, waitFor, within } from "storybook/test";
import {
  aWirePublicUrl,
  aWireSharedReview,
  publicUrlHandlers,
  reviewLinksHandlers,
} from "../../testing/adminHandlers";
import { failing, hanging } from "../../testing/handlers";
import { PublicReviewsCard } from "./PublicReviewsCard";

const LINKS = "/api/settings/review-links";
const SHARES = "/api/admin/review-shares";
const SWITCH = "Allow review links";

const GRACE = aWireSharedReview();
const LINUS = aWireSharedReview({
  review_id: 9,
  user_id: 4,
  username: "Linus",
  book_title: "The Dispossessed",
  book_uuid: "0b6f1f0e-6a0f-4d3a-9c57-3a5f4a1f2b11",
  url: "https://books.example.com/share/reviews/token-9",
});

const saved: boolean[] = [];
const stopped: number[] = [];

const withLinks = (
  initial: Parameters<typeof reviewLinksHandlers>[0],
): Story["beforeEach"] =>
  function use({ msw }) {
    msw.use(...reviewLinksHandlers(initial, { saved, stopped }));
  };

const meta = {
  title: "Pages/Admin/PublicReviewsCard",
  component: PublicReviewsCard,
  beforeEach({ msw }) {
    saved.length = 0;
    stopped.length = 0;
    msw.use(...publicUrlHandlers(aWirePublicUrl()));
    msw.use(
      ...reviewLinksHandlers(
        { enabled: true, shared: [GRACE, LINUS] },
        { saved, stopped },
      ),
    );
  },
} satisfies Meta<typeof PublicReviewsCard>;

export default meta;
type Story = StoryObj<typeof meta>;

export const OnWithSharedReviews: Story = {
  play: async ({ canvas }) => {
    const toggle = await canvas.findByRole("switch", { name: SWITCH });
    await waitFor(() => expect(toggle).toBeChecked());
    await expect(canvas.getByTestId("review-links-note")).toHaveTextContent(
      "Readers can share their own reviews by link.",
    );
    // The public URL is its own query, so it can land after the switch's.
    await waitFor(() =>
      expect(canvas.getByTestId("review-links-url")).toHaveTextContent(
        "Review links are built on https://books.example.com.",
      ),
    );
    await expect(
      await canvas.findByTestId("shared-reviews-count"),
    ).toHaveTextContent("2");
    const row = canvas.getByRole("listitem", {
      name: "Piranesi reviewed by Grace",
    });
    await expect(
      within(row).getByRole("link", { name: "Piranesi" }),
    ).toHaveAttribute("href", `/books/${GRACE.book_uuid}`);
    await expect(
      within(row).getByRole("link", { name: GRACE.url ?? "" }),
    ).toHaveAttribute("target", "_blank");
    await expect(within(row).getByText(/^Shared/)).toBeVisible();
  },
};

export const OffByDefaultSaysLinksDoNotWork: Story = {
  beforeEach: withLinks({ enabled: false, shared: [GRACE] }),
  play: async ({ canvas }) => {
    const toggle = await canvas.findByRole("switch", { name: SWITCH });
    await waitFor(() => expect(toggle).toBeEnabled());
    await expect(toggle).not.toBeChecked();
    await expect(canvas.getByTestId("review-links-note")).toHaveTextContent(
      "Readers can’t share reviews, and existing links don’t work until this is turned back on.",
    );
    // A link made earlier is still listed, without an address that would open nothing.
    const row = await canvas.findByRole("listitem", { name: /Piranesi/ });
    await expect(row).toHaveTextContent(
      "This link will work once review links are on and a public server URL is set.",
    );
    await expect(
      within(row).queryByRole("link", { name: /share\/reviews/ }),
    ).not.toBeInTheDocument();
  },
};

export const TurningLinksOnSavesAndShowsTheAddresses: Story = {
  beforeEach: withLinks({ enabled: false, shared: [GRACE] }),
  play: async ({ canvas, userEvent }) => {
    const toggle = await canvas.findByRole("switch", { name: SWITCH });
    await waitFor(() => expect(toggle).toBeEnabled());

    await userEvent.click(toggle);

    await waitFor(() => expect(saved).toEqual([true]));
    await waitFor(() => expect(toggle).toBeChecked());
    await expect(
      await canvas.findByRole("link", { name: GRACE.url ?? "" }),
    ).toBeVisible();
  },
};

export const ARefusedSwitchPutsItBackAndSaysWhy: Story = {
  beforeEach({ msw }) {
    msw.use(failing("post", LINKS, 500));
  },
  play: async ({ canvas, userEvent }) => {
    const toggle = await canvas.findByRole("switch", { name: SWITCH });
    await waitFor(() => expect(toggle).toBeChecked());

    await userEvent.click(toggle);

    await expect(
      await canvas.findByTestId("review-links-error"),
    ).toHaveTextContent("failed with 500");
    await waitFor(() => expect(toggle).toBeChecked());
  },
};

export const TheSwitchWaitsAtCentreUntilItsStateLoads: Story = {
  beforeEach({ msw }) {
    msw.use(hanging(LINKS));
  },
  play: async ({ canvas }) => {
    // Unknown is no claim either way, so it has no checked state to read as "off".
    const toggle = await canvas.findByTestId("review-links-toggle");
    await expect(toggle).toBeDisabled();
    await expect(toggle).toHaveClass("ld-unknown");
    await expect(canvas.getByTestId("review-links-note")).toHaveTextContent(
      "Checking whether review links are on…",
    );
  },
};

export const WarnsWhenNoPublicUrlIsSet: Story = {
  beforeEach({ msw }) {
    msw.use(
      ...publicUrlHandlers(aWirePublicUrl({ url: null, source: "none" })),
    );
  },
  play: async ({ canvas }) => {
    const note = await canvas.findByTestId("review-links-url");
    await waitFor(() =>
      expect(note).toHaveTextContent(
        "No public server URL is set. Review links won’t work until one is.",
      ),
    );
    await expect(
      within(note).getByRole("link", { name: "Set it in General" }),
    ).toHaveAttribute("href", "/admin?section=general");
  },
};

export const NoSharedReviewsSaysSo: Story = {
  beforeEach: withLinks({ enabled: true, shared: [] }),
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByTestId("shared-reviews-empty"),
    ).toHaveTextContent("No reviews are shared.");
    await expect(
      canvas.queryByTestId("shared-reviews-count"),
    ).not.toBeInTheDocument();
  },
};

export const TheListWaitsBeforeClaimingItIsEmpty: Story = {
  beforeEach({ msw }) {
    msw.use(hanging(SHARES));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByTestId("shared-reviews-loading"),
    ).toHaveTextContent("Finding the shared reviews");
    await expect(
      canvas.queryByTestId("shared-reviews-empty"),
    ).not.toBeInTheDocument();
  },
};

export const AnUnreadableListOffersARetry: Story = {
  beforeEach({ msw }) {
    msw.use(failing("get", SHARES, 500));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByTestId("shared-reviews-load-error"),
    ).toHaveTextContent("Couldn’t read the shared reviews: failed with 500");
    await expect(canvas.getByTestId("shared-reviews-retry")).toBeEnabled();
  },
};

export const StoppingOneAsksThenRemovesItsRow: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", {
        name: "Stop sharing Grace’s review of Piranesi",
      }),
    );
    const dialog = await canvas.findByTestId("shared-review-stop-dialog");
    await expect(dialog).toHaveTextContent(
      "Stop sharing Grace’s review of Piranesi?",
    );
    await expect(dialog).toHaveTextContent(
      "Grace can share the review again, which makes a new link.",
    );

    await userEvent.click(
      within(dialog).getByTestId("shared-review-stop-dialog-confirm"),
    );

    await waitFor(() => expect(stopped).toEqual([GRACE.review_id]));
    await waitFor(() =>
      expect(
        canvas.queryByRole("listitem", { name: /Piranesi/ }),
      ).not.toBeInTheDocument(),
    );
    await expect(canvas.getByTestId("shared-reviews-status")).toHaveTextContent(
      "Stopped sharing Grace’s review of Piranesi.",
    );
    await expect(
      canvas.getByRole("listitem", { name: /The Dispossessed/ }),
    ).toBeVisible();
  },
};

export const CancellingAStopKeepsTheLink: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", {
        name: "Stop sharing Grace’s review of Piranesi",
      }),
    );
    const dialog = await canvas.findByTestId("shared-review-stop-dialog");
    await userEvent.click(
      within(dialog).getByTestId("shared-review-stop-dialog-cancel"),
    );

    await waitFor(() =>
      expect(
        canvas.queryByTestId("shared-review-stop-dialog"),
      ).not.toBeInTheDocument(),
    );
    await expect(stopped).toEqual([]);
    await expect(
      canvas.getByRole("listitem", { name: /Piranesi/ }),
    ).toBeVisible();
  },
};

export const ARefusedStopKeepsTheRowAndSaysWhy: Story = {
  beforeEach({ msw }) {
    msw.use(failing("delete", `${SHARES}/:id`, 500));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", {
        name: "Stop sharing Grace’s review of Piranesi",
      }),
    );
    const dialog = await canvas.findByTestId("shared-review-stop-dialog");
    await userEvent.click(
      within(dialog).getByTestId("shared-review-stop-dialog-confirm"),
    );

    await expect(
      await within(dialog).findByTestId("shared-review-stop-error"),
    ).toHaveTextContent("Couldn’t stop sharing it: failed with 500");
    await expect(
      canvas.getByRole("listitem", { name: /Piranesi/ }),
    ).toBeVisible();
  },
};
