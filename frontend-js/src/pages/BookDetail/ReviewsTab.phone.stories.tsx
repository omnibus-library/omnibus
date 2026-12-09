import type { Meta, StoryObj } from "@storybook/react-vite";
import { expect, waitFor, within } from "storybook/test";
import { type BookDetail, toBookDetail } from "../../api";
import type { Review, ReviewPatch } from "../../api/generated/schemas";
import {
  bookDetailHandlers,
  journalHandlers,
  readStatusHandlers,
  reviewHandlers,
  reviewShareHandlers,
} from "../../testing/handlers";
import { atWidth } from "../../testing/viewport";
import {
  aWireBook,
  aWireFile,
  aWireReadStatus,
  aWireReview,
  WIRE_ADA,
} from "../../testing/wire";
import { ReviewsTab } from "./ReviewsTab";
import { useMyRating } from "./useMyRating";
// The page brings the tab's styles.
import "./BookDetail.css";
import "./BookPage.css";

const PARAGRAPHS = Array.from(
  { length: 6 },
  (_, i) =>
    `Paragraph ${i + 1}: the station creaks, the crew argues, and the answer from the dark keeps arriving a little earlier each night.`,
);
const LONG_MD = PARAGRAPHS.join("\n\n");
const LONG_HTML = PARAGRAPHS.map((p) => `<p>${p}</p>`).join("");

const NOTES = {
  notes_md: "Lend to Sam once he finishes the first one.",
  notes_html: "<p>Lend to Sam once he finishes the first one.</p>",
};

/** Your review as written: a long body and private notes. */
const WRITTEN: Review = aWireReview({
  stars: 4,
  body_md: LONG_MD,
  body_html: LONG_HTML,
  ...NOTES,
});

const writes: (ReviewPatch | "delete")[] = [];

/** The tab under the page's one queue of writes, as BookDetail hands it down. */
function Tab(props: { book: BookDetail }) {
  return <ReviewsTab {...props} rating={useMyRating(props.book.uuid)} />;
}

const meta = {
  title: "Pages/BookDetail/ReviewsTab/Phone",
  component: Tab,
  args: {
    book: toBookDetail(
      aWireBook({ formats: ["EPUB"], book_files: [aWireFile()] }),
    ),
  },
  ...atWidth(390),
  decorators: [
    (Story) => (
      <div className="bp-root">
        <Story />
      </div>
    ),
  ],
  beforeEach({ msw }) {
    writes.length = 0;
    msw.use(...bookDetailHandlers(aWireBook()));
    msw.use(...readStatusHandlers(aWireReadStatus({ status: "reading" })));
    msw.use(...reviewHandlers({}, writes));
    msw.use(...reviewShareHandlers());
    msw.use(...journalHandlers([], WIRE_ADA.id));
  },
} satisfies Meta<typeof Tab>;

export default meta;
type Story = StoryObj<typeof meta>;

const withMine = (mine: Review): Story["beforeEach"] =>
  function use({ msw }) {
    msw.use(...reviewHandlers({ mine }, writes));
  };

/** The width each of your five stars is filled to, as drawn. */
const fills = (card: HTMLElement) =>
  [
    ...card.querySelectorAll<HTMLElement>(
      '[data-testid="review-stars"] .bd-star-fg',
    ),
  ].map((fg) => fg.style.width);

export const UnratedShowsStarsNotRatedYetAndWriteAReview: Story = {
  play: async ({ canvas, userEvent }) => {
    const mine = await canvas.findByTestId("my-review");
    await expect(within(mine).getByTestId("review-stars")).toBeVisible();
    await expect(
      within(mine).getByTestId("review-stars-meta"),
    ).toHaveTextContent("Not rated yet");
    await expect(mine).not.toHaveTextContent("%");

    await userEvent.click(
      within(mine).getByRole("button", { name: "Write a review" }),
    );

    const composer = await canvas.findByTestId("review-composer");
    await waitFor(() =>
      expect(
        within(composer).getByRole("textbox", { name: "Review text" }),
      ).toHaveFocus(),
    );
  },
};

export const AFourthStarTapSavesWithoutOpeningTheComposer: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Rate 4 stars" }),
    );

    await waitFor(() => expect(writes).toEqual([{ stars: 4 }]));
    const mine = canvas.getByTestId("my-review");
    await expect(
      within(mine).queryByTestId("review-composer"),
    ).not.toBeInTheDocument();
    await expect(within(mine).queryByRole("textbox")).not.toBeInTheDocument();
  },
};

export const RatedWithNothingWrittenOffersWriteAReview: Story = {
  beforeEach: withMine(aWireReview({ stars: 3 })),
  play: async ({ canvas }) => {
    const mine = await canvas.findByTestId("my-review");
    await expect(fills(mine)).toEqual(["100%", "100%", "100%", "0%", "0%"]);
    await expect(
      within(mine).getByRole("button", { name: "Write a review" }),
    ).toBeVisible();
    await expect(
      within(mine).queryByRole("button", { name: "Read your review" }),
    ).not.toBeInTheDocument();
  },
};

export const AWrittenReviewPreviewsFiveLinesAndReadYourReviewOpensIt: Story = {
  beforeEach: withMine(WRITTEN),
  play: async ({ canvas, userEvent }) => {
    const text = await canvas.findByTestId("my-review-text");
    const notes = canvas.getByTestId("my-review-notes");
    await expect(text.scrollHeight).toBeGreaterThan(text.clientHeight);
    await expect(notes).not.toBeVisible();

    const open = await canvas.findByRole("button", {
      name: "Read your review",
    });
    await expect(open).toHaveAttribute("aria-expanded", "false");
    await userEvent.click(open);

    await expect(open).toHaveAttribute("aria-expanded", "true");
    await expect(open).toHaveTextContent("Show less");
    await expect(text.scrollHeight).toBeLessThanOrEqual(text.clientHeight + 1);
    await expect(notes).toBeVisible();
    await expect(canvas.getByTestId("review-share")).toBeVisible();
    await expect(canvas.getByTestId("review-write")).toHaveAccessibleName(
      "Edit review",
    );
    await expect(canvas.getByTestId("review-delete")).toBeVisible();
  },
};

export const PrivateNotesAloneSayOnlyNotesUntilOpened: Story = {
  beforeEach: withMine(aWireReview({ stars: 4, ...NOTES })),
  play: async ({ canvas, userEvent }) => {
    const notes = await canvas.findByTestId("my-review-notes");
    await expect(canvas.getByText("Only private notes so far")).toBeVisible();
    await expect(notes).not.toBeVisible();

    await userEvent.click(
      canvas.getByRole("button", { name: "Read your review" }),
    );

    await expect(notes).toBeVisible();
    await expect(
      canvas.queryByText("Only private notes so far"),
    ).not.toBeInTheDocument();
  },
};

export const AShortReviewWithoutNotesOffersNoReadYourReview: Story = {
  beforeEach: withMine(
    aWireReview({
      stars: 4,
      body_md: "Better on the second read.",
      body_html: "<p>Better on the second read.</p>",
    }),
  ),
  play: async ({ canvas }) => {
    await expect(await canvas.findByTestId("my-review-text")).toBeVisible();
    await expect(
      canvas.queryByRole("button", { name: "Read your review" }),
    ).not.toBeInTheDocument();
  },
};

export const AtDesktopTheWholeReviewShowsWithNoReadYourReview: Story = {
  ...atWidth(1440),
  beforeEach: withMine(WRITTEN),
  play: async ({ canvas }) => {
    const text = await canvas.findByTestId("my-review-text");
    await expect(canvas.getByTestId("my-review-notes")).toBeVisible();
    await expect(text.scrollHeight).toBeLessThanOrEqual(text.clientHeight + 1);
    await expect(
      canvas.queryByRole("button", { name: "Read your review" }),
    ).not.toBeInTheDocument();
    await expect(
      canvas.queryByText("Only private notes so far"),
    ).not.toBeInTheDocument();
  },
};

export const AtDesktopAnUnwrittenCardStillOffersWriteAReview: Story = {
  ...atWidth(1440),
  play: async ({ canvas }) => {
    const mine = await canvas.findByTestId("my-review");
    await expect(
      within(mine).getByRole("button", { name: "Write a review" }),
    ).toBeVisible();
    await expect(within(mine).getByTestId("review-write")).toHaveAccessibleName(
      "Write review",
    );
  },
};
