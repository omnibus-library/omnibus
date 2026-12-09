import type { Meta, StoryObj } from "@storybook/react-vite";
import { HttpResponse, http } from "msw";
import { expect, fn, waitFor, within } from "storybook/test";
import { type BookDetail, toBookDetail } from "../../api";
import type { Review } from "../../api/generated/schemas";
import { storyClient } from "../../testing/AppHarness";
import {
  bookDetailHandlers,
  hanging,
  readStatusHandlers,
  reviewHandlers,
  reviewShareHandlers,
} from "../../testing/handlers";
import { atWidth } from "../../testing/viewport";
import {
  aWireBook,
  aWireReadStatus,
  aWireReview,
  WIRE_ADA,
} from "../../testing/wire";
import { reviewShareQuery } from "./queries";
import { ReviewsTab } from "./ReviewsTab";
import { useMyRating } from "./useMyRating";
// The page brings the tab's styles.
import "./BookDetail.css";
import "./BookPage.css";

const LINK = "https://books.example.com/share/reviews/token-1";
const SHARE = "/api/reviews/:uuid/share";
const shareReads: string[] = [];

const MINE: Review = aWireReview({
  stars: 4,
  body_md: "Better on the second read.",
  body_html: "<p>Better on the <strong>second</strong> read.</p>",
  notes_md: "Lend to Sam once he finishes the first one.",
  notes_html: "<p>Lend to Sam once he finishes the first one.</p>",
});

/** The tab under the page's one queue of writes, as BookDetail hands it down. */
function Tab(props: { book: BookDetail }) {
  return <ReviewsTab {...props} rating={useMyRating(props.book.uuid)} />;
}

const meta = {
  title: "Pages/BookDetail/ReviewsTab/Share",
  component: Tab,
  args: { book: toBookDetail(aWireBook()) },
  beforeEach({ msw }) {
    msw.use(...bookDetailHandlers(aWireBook()));
    msw.use(...readStatusHandlers(aWireReadStatus({ status: "reading" })));
    msw.use(...reviewHandlers({ mine: MINE }));
    msw.use(...reviewShareHandlers());
  },
} satisfies Meta<typeof Tab>;

export default meta;
type Story = StoryObj<typeof meta>;

/** Opens the Share dialog from your review's link tool. */
async function openShare(
  canvas: ReturnType<typeof within>,
  userEvent: { click: (el: Element) => Promise<void> },
) {
  await userEvent.click(await canvas.findByTestId("review-share"));
  return canvas.findByRole("dialog", { name: "Share your review" });
}

// The real clipboard needs a focused document, which a test page isn't.
function stubClipboard() {
  const original = navigator.clipboard;
  Object.defineProperty(navigator, "clipboard", {
    value: { writeText: fn(async () => {}) },
    configurable: true,
  });
  return () =>
    Object.defineProperty(navigator, "clipboard", {
      value: original,
      configurable: true,
    });
}

export const TheLinkToolSitsBesideThePencilAndTheTrashCan: Story = {
  play: async ({ canvas }) => {
    const mine = await canvas.findByRole("region", { name: "Your review" });
    await expect(
      within(mine).getByRole("button", { name: "Share review" }),
    ).toHaveAttribute("title", "Share review");
  },
};

export const TheToolsSitOnTheHeadingRowAndTheCardStartsWithItsStars: Story = {
  ...atWidth(1440),
  play: async ({ canvas }) => {
    const mine = await canvas.findByRole("region", { name: "Your review" });
    const title = within(mine).getByRole("heading", { name: "Your review" });
    const centre = (element: Element) => {
      const box = element.getBoundingClientRect();
      return box.top + box.height / 2;
    };

    for (const testId of ["review-share", "review-write", "review-delete"]) {
      const tool = await within(mine).findByTestId(testId);
      await expect(Math.abs(centre(tool) - centre(title))).toBeLessThanOrEqual(
        4,
      );
      await expect(tool.getBoundingClientRect().left).toBeGreaterThanOrEqual(
        title.getBoundingClientRect().right,
      );
    }
    // The last tool closes the row, flush with the region's right edge.
    const last = within(mine).getByTestId("review-delete");
    await expect(
      Math.abs(
        last.getBoundingClientRect().right - mine.getBoundingClientRect().right,
      ),
    ).toBeLessThanOrEqual(1);
    const card = mine.querySelector(".bd-review-mine");
    await expect(
      card?.firstElementChild?.querySelector('[data-testid="review-stars"]'),
    ).toBeInTheDocument();
  },
};

export const ARatingAloneCanBeShared: Story = {
  beforeEach({ msw }) {
    msw.use(...reviewHandlers({ mine: aWireReview({ stars: 3 }) }));
  },
  play: async ({ canvas }) => {
    await expect(await canvas.findByTestId("review-share")).toBeVisible();
  },
};

export const NotesAloneHaveNothingToShare: Story = {
  beforeEach({ msw }) {
    msw.use(
      ...reviewHandlers({
        mine: aWireReview({
          stars: null,
          rated_at: null,
          notes_md: "For me only.",
          notes_html: "<p>For me only.</p>",
        }),
      }),
    );
  },
  play: async ({ canvas }) => {
    await canvas.findByTestId("my-review-notes");
    await expect(canvas.queryByTestId("review-share")).not.toBeInTheDocument();
  },
};

export const TheLinkToolHidesWhileTheEditorIsOpen: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByTestId("review-write"));
    await canvas.findByTestId("review-composer");
    await expect(canvas.queryByTestId("review-share")).not.toBeInTheDocument();
  },
};

export const CreatingALinkShowsItReadyToCopy: Story = {
  beforeEach() {
    return stubClipboard();
  },
  play: async ({ canvas, userEvent }) => {
    const dialog = await openShare(canvas, userEvent);
    const create = await within(dialog).findByTestId("review-share-create");
    await expect(dialog).toHaveTextContent("Your private notes stay private.");

    await userEvent.click(create);

    const field = await within(dialog).findByTestId("review-share-url");
    await expect(field).toHaveValue(LINK);
    await expect(field).toHaveAccessibleName("Link");
    await userEvent.click(within(dialog).getByTestId("review-share-copy"));
    await expect(navigator.clipboard.writeText).toHaveBeenCalledWith(LINK);
    await expect(
      within(dialog).getByTestId("review-share-copy"),
    ).toHaveTextContent("Copied");
  },
};

export const ASharedReviewOpensOnItsLink: Story = {
  beforeEach({ msw }) {
    msw.use(...reviewShareHandlers({ url: LINK }));
  },
  play: async ({ canvas, userEvent }) => {
    const dialog = await openShare(canvas, userEvent);
    await expect(
      await within(dialog).findByTestId("review-share-url"),
    ).toHaveValue(LINK);
    await expect(
      within(dialog).queryByTestId("review-share-create"),
    ).not.toBeInTheDocument();
  },
};

export const StoppingSharingEndsTheLink: Story = {
  beforeEach({ msw }) {
    msw.use(...reviewShareHandlers({ url: LINK }));
  },
  play: async ({ canvas, userEvent }) => {
    const dialog = await openShare(canvas, userEvent);
    await userEvent.click(
      await within(dialog).findByTestId("review-share-stop"),
    );

    await expect(
      await within(dialog).findByTestId("review-share-stopped"),
    ).toHaveTextContent("The old link no longer opens your review.");
    await expect(
      within(dialog).queryByTestId("review-share-url"),
    ).not.toBeInTheDocument();
    await expect(
      within(dialog).getByTestId("review-share-create"),
    ).toBeVisible();
  },
};

export const ASpoilerReviewIsToldThePageHidesIt: Story = {
  beforeEach({ msw }) {
    msw.use(...reviewHandlers({ mine: { ...MINE, spoiler: true } }));
  },
  play: async ({ canvas, userEvent }) => {
    const dialog = await openShare(canvas, userEvent);
    await expect(
      await within(dialog).findByText(/keeps it hidden until the reader/),
    ).toBeVisible();
  },
};

const READER = { ...WIRE_ADA, is_admin: false };
const ADMIN = { ...WIRE_ADA, is_admin: true };

export const AReaderGetsTheLinkToolWhereLinksAreOn: Story = {
  parameters: { user: READER },
  play: async ({ canvas }) => {
    await expect(await canvas.findByTestId("review-share")).toBeVisible();
  },
};

export const AReaderGetsNoLinkToolWhileLinksAreOff: Story = {
  parameters: { user: READER },
  beforeEach({ msw }) {
    shareReads.length = 0;
    msw.use(
      // First, so it sees the read and passes it on to the fake below.
      http.get(SHARE, ({ request }) => {
        shareReads.push(request.url);
      }),
      ...reviewShareHandlers({ blockedBy: "disabled" }),
    );
  },
  play: async ({ canvas }) => {
    await canvas.findByTestId("my-review-text");
    // The answer has come, and it offers nothing a reader can use or turn on.
    await waitFor(() => expect(shareReads).toHaveLength(1));
    await expect(canvas.queryByTestId("review-share")).not.toBeInTheDocument();
    await expect(canvas.getByTestId("review-write")).toBeVisible();
  },
};

export const WhileLinksAreOffAnAdminIsSentToTheSwitch: Story = {
  parameters: { user: ADMIN },
  beforeEach({ msw }) {
    msw.use(...reviewShareHandlers({ blockedBy: "disabled" }));
  },
  play: async ({ canvas, userEvent }) => {
    const dialog = await openShare(canvas, userEvent);
    await expect(
      await within(dialog).findByTestId("review-share-unavailable"),
    ).toHaveTextContent(
      "Review links are turned off on this server. Turn them on in Administration › Sharing.",
    );
    await expect(
      within(dialog).getByRole("link", { name: "Open Sharing settings" }),
    ).toHaveAttribute("href", "/admin?section=sharing");
    await expect(
      within(dialog).queryByTestId("review-share-create"),
    ).not.toBeInTheDocument();
  },
};

export const WithoutAPublicUrlAnAdminIsSentToTheAddress: Story = {
  parameters: { user: ADMIN },
  beforeEach({ msw }) {
    msw.use(...reviewShareHandlers({ blockedBy: "no_public_url" }));
  },
  play: async ({ canvas, userEvent }) => {
    const dialog = await openShare(canvas, userEvent);
    await expect(
      await within(dialog).findByTestId("review-share-unavailable"),
    ).toHaveTextContent(
      "it doesn’t have one yet. Set it in Administration › General.",
    );
    await expect(
      within(dialog).getByRole("link", { name: "Set the public URL" }),
    ).toHaveAttribute("href", "/admin?section=general");
  },
};

export const ADeletedReviewForgetsItsLink: Story = {
  beforeEach({ msw }) {
    msw.use(...reviewShareHandlers({ url: LINK }));
  },
  play: async ({ canvas, userEvent, args }) => {
    const key = reviewShareQuery(args.book.uuid).queryKey;
    await canvas.findByTestId("review-share");
    await waitFor(() =>
      expect(storyClient().getQueryData(key)).toMatchObject({ url: LINK }),
    );

    await userEvent.click(canvas.getByTestId("review-delete"));
    const confirm = await canvas.findByTestId("review-delete-modal");
    await userEvent.click(within(confirm).getByTestId("review-delete-confirm"));

    // The server dropped the link with the review; a new review must not open on the old one.
    await waitFor(() =>
      expect(storyClient().getQueryData(key)).toBeUndefined(),
    );
    await expect(canvas.queryByTestId("review-share")).not.toBeInTheDocument();
  },
};

export const ARefusedShareSaysWhy: Story = {
  beforeEach({ msw }) {
    msw.use(
      http.post(
        SHARE,
        () =>
          new HttpResponse("your review has no stars or text to share", {
            status: 409,
          }),
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const dialog = await openShare(canvas, userEvent);
    await userEvent.click(
      await within(dialog).findByTestId("review-share-create"),
    );
    await expect(
      await within(dialog).findByTestId("review-share-error"),
    ).toHaveTextContent("your review has no stars or text to share");
  },
};

export const TheDialogWaitsOnTheLinkBeforeOfferingAnything: Story = {
  beforeEach({ msw }) {
    msw.use(hanging(SHARE));
  },
  play: async ({ canvas, userEvent }) => {
    const dialog = await openShare(canvas, userEvent);
    await expect(
      within(dialog).getByTestId("review-share-loading"),
    ).toHaveTextContent("Checking your review’s link");
    await expect(
      within(dialog).queryByTestId("review-share-create"),
    ).not.toBeInTheDocument();
  },
};

export const ClosingTheDialogHandsFocusBackToTheLinkTool: Story = {
  play: async ({ canvas, userEvent }) => {
    await openShare(canvas, userEvent);
    await userEvent.keyboard("{Escape}");
    await waitFor(() =>
      expect(canvas.queryByRole("dialog")).not.toBeInTheDocument(),
    );
    await waitFor(() =>
      expect(canvas.getByTestId("review-share")).toHaveFocus(),
    );
  },
};
