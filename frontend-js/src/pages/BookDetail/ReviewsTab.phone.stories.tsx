import type { Meta, StoryObj } from "@storybook/react-vite";
import { expect, waitFor, within } from "storybook/test";
import { type BookDetail, toBookDetail } from "../../api";
import type {
  AttributedReview,
  Review,
  ReviewPatch,
} from "../../api/generated/schemas";
import {
  bookDetailHandlers,
  journalHandlers,
  readStatusHandlers,
  reviewHandlers,
  reviewShareHandlers,
} from "../../testing/handlers";
import { realPointer } from "../../testing/pointer";
import { atWidth } from "../../testing/viewport";
import {
  aWireBook,
  aWireFile,
  aWireOtherReview,
  aWireReadStatus,
  aWireReview,
  LONG_REVIEW_BODY,
  WIRE_ADA,
} from "../../testing/wire";
import { ReviewsTab } from "./ReviewsTab";
import { useMyRating } from "./useMyRating";
// The page brings the tab's styles.
import "./BookDetail.css";
import "./BookPage.css";

const SPOILER_HTML =
  '<p>The captain <span class="spoiler" role="button" tabindex="0" aria-expanded="false" aria-label="Reveal spoiler"><span class="spoiler-text" aria-hidden="true">was the signal</span></span> all along.</p>';

const GRACE = aWireOtherReview({
  user_id: 7,
  username: "grace",
  stars: 4.5,
  body_md: "Quietly devastating. The last chapter earns every page before it.",
  body_html:
    "<p>Quietly devastating. The last chapter earns every page before it.</p>",
});
const LINUS = aWireOtherReview({
  user_id: 8,
  username: "linus",
  stars: 3.5,
  body_md: "The captain ||was the signal|| all along.",
  body_html: SPOILER_HTML,
  spoiler: true,
});
const TOVE = aWireOtherReview({
  user_id: 9,
  username: "tove",
  stars: null,
  ...LONG_REVIEW_BODY,
});
const HOUSEHOLD = [GRACE, LINUS, TOVE];

// Well under 420 characters, so only a measured clamp can offer Read more.
const WRAPS_PAST_THREE_LINES =
  "The station hums, the crew argues, and the answer from the dark keeps arriving a little earlier each night. Quietly devastating, and the last chapter earns every page before it. I read it twice.";

const NOTES = {
  notes_md: "Lend to Sam once he finishes the first one.",
  notes_html: "<p>Lend to Sam once he finishes the first one.</p>",
};

/** Your review as written: a long body and private notes. */
const WRITTEN: Review = aWireReview({
  stars: 4,
  ...LONG_REVIEW_BODY,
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

const withReviews = (
  mine: Review | null,
  others: AttributedReview[] = [],
): Story["beforeEach"] =>
  function use({ msw }) {
    msw.use(...reviewHandlers({ mine, others }, writes));
  };

/** The width each of your five stars is filled to, as drawn. */
const fills = (card: HTMLElement) =>
  [
    ...card.querySelectorAll<HTMLElement>(
      '[data-testid="review-stars"] .bd-star-fg',
    ),
  ].map((fg) => fg.style.width);

/** One line of `element`'s text, in pixels. */
const lineHeight = (element: Element) =>
  Number.parseFloat(getComputedStyle(element).lineHeight);

/** Opens "See all" and returns the full list's section. */
async function openSeeAll(
  canvas: ReturnType<typeof within>,
  userEvent: { click: (element: Element) => Promise<void> },
) {
  await userEvent.click(await canvas.findByTestId("reviews-see-all"));
  return canvas.findByTestId("reviews-all");
}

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
  beforeEach: withReviews(aWireReview({ stars: 3 })),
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
  beforeEach: withReviews(WRITTEN),
  play: async ({ canvas, userEvent }) => {
    const text = await canvas.findByTestId("my-review-text");
    const notes = canvas.getByTestId("my-review-notes");
    await expect(text.scrollHeight).toBeGreaterThan(text.clientHeight);
    await expect(
      Math.abs(text.clientHeight - 5 * lineHeight(text)),
    ).toBeLessThanOrEqual(2);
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
  beforeEach: withReviews(aWireReview({ stars: 4, ...NOTES })),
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
  beforeEach: withReviews(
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
  beforeEach: withReviews(WRITTEN),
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

export const HouseholdReviewsSitInOneSidewaysRowAboveTheJournal: Story = {
  beforeEach: withReviews(aWireReview(), HOUSEHOLD),
  play: async ({ canvas }) => {
    const row = await canvas.findByTestId("other-reviews");
    await expect(row.scrollWidth).toBeGreaterThan(row.clientWidth);
    const heights = within(row)
      .getAllByTestId("review-card")
      .map((card) => card.getBoundingClientRect().height);
    await expect(
      Math.max(...heights) - Math.min(...heights),
    ).toBeLessThanOrEqual(1);
    await expect(
      canvas.getByTestId("journal-section").getBoundingClientRect().top,
    ).toBeGreaterThanOrEqual(row.getBoundingClientRect().bottom);
    await expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(
      window.innerWidth,
    );
    const long = within(
      within(row).getByRole("article", { name: "tove's review" }),
    ).getByTestId("review-text");
    await expect(
      Math.abs(long.clientHeight - 3 * lineHeight(long)),
    ).toBeLessThanOrEqual(2);
    await expect(canvas.getByTestId("household-meta")).toHaveTextContent(
      "★ Average 4 · 3 reviews",
    );
  },
};

export const AShortReviewThatWrapsPastThreeLinesOffersReadMore: Story = {
  beforeEach: withReviews(null, [
    aWireOtherReview({
      stars: 4,
      body_md: WRAPS_PAST_THREE_LINES,
      body_html: `<p>${WRAPS_PAST_THREE_LINES}</p>`,
    }),
  ]),
  play: async ({ canvas, userEvent }) => {
    const card = await canvas.findByTestId("review-card");
    const text = within(card).getByTestId("review-text");
    await expect(text.scrollHeight).toBeGreaterThan(text.clientHeight);

    const more = await within(card).findByRole("button", { name: "Read more" });
    await expect(more).toHaveAttribute("aria-expanded", "false");
    await userEvent.click(more);

    await expect(more).toHaveAttribute("aria-expanded", "true");
    await expect(more).toHaveTextContent("Show less");
    await expect(text.scrollHeight).toBeLessThanOrEqual(text.clientHeight + 1);
  },
};

export const ARowOfRatedOnlyCardsTakesFocus: Story = {
  beforeEach: withReviews(null, [
    aWireOtherReview({ user_id: 10, username: "margaret", stars: 5 }),
    aWireOtherReview({ user_id: 11, username: "alan", stars: 2.5 }),
    aWireOtherReview({ user_id: 12, username: "ruth", stars: 4 }),
  ]),
  play: async ({ canvas }) => {
    const row = await canvas.findByRole("list", { name: "Household reviews" });
    await expect(row).toHaveAttribute("tabindex", "0");
    await expect(row.scrollWidth).toBeGreaterThan(row.clientWidth);

    row.focus();
    await (await realPointer()).keyboard("{ArrowRight}");

    await expect(row).toHaveFocus();
    await waitFor(() => expect(row.scrollLeft).toBeGreaterThan(0));
  },
};

export const ASpoilerCardStaysVeiledInTheRow: Story = {
  beforeEach: withReviews(aWireReview(), HOUSEHOLD),
  play: async ({ canvas, userEvent }) => {
    const card = await canvas.findByRole("article", { name: "linus's review" });
    await expect(within(card).getByTestId("review-spoiler-veil")).toBeVisible();
    await expect(
      within(card).queryByTestId("review-text"),
    ).not.toBeInTheDocument();

    await userEvent.click(within(card).getByTestId("review-spoiler-reveal"));

    await expect(within(card).getByTestId("review-text")).toHaveTextContent(
      "all along",
    );
  },
};

export const AtDesktopTheHouseholdStacks: Story = {
  ...atWidth(1440),
  beforeEach: withReviews(aWireReview(), HOUSEHOLD),
  play: async ({ canvas }) => {
    const row = await canvas.findByTestId("other-reviews");
    await expect(row.scrollWidth).toBeLessThanOrEqual(row.clientWidth);
    const heading = canvas.getByRole("heading", { name: "Household 3" });
    await expect(within(heading).getByText("3")).toBeVisible();
    await expect(canvas.getByTestId("household-meta")).not.toBeVisible();
    await expect(canvas.getByTestId("reviews-see-all")).not.toBeVisible();
  },
};

export const SeeAllListsEveryHouseholdReviewStacked: Story = {
  beforeEach: withReviews(aWireReview(), HOUSEHOLD),
  play: async ({ canvas, userEvent }) => {
    const all = await openSeeAll(canvas, userEvent);

    const cards = within(all).getAllByTestId("review-card");
    await expect(cards).toHaveLength(3);
    const listWidth = within(all).getByTestId("other-reviews").clientWidth;
    for (const [i, card] of cards.entries()) {
      const box = card.getBoundingClientRect();
      await expect(box.left).toBe(cards[0]?.getBoundingClientRect().left);
      await expect(box.width).toBeGreaterThanOrEqual(listWidth - 1);
      if (i > 0)
        await expect(box.top).toBeGreaterThanOrEqual(
          cards[i - 1]?.getBoundingClientRect().bottom ?? 0,
        );
    }
    const meta = within(all).getByTestId("household-meta");
    await expect(meta).toHaveTextContent("★ Average 4 · 3 reviews");
    // The star is decoration; a screen reader hears "Average 4".
    await expect(within(meta).getByText("★")).toHaveAttribute(
      "aria-hidden",
      "true",
    );
    await expect(canvas.getByTestId("journal-section")).not.toBeVisible();
    await expect(canvas.getByTestId("my-review")).not.toBeVisible();
    await expect(
      within(all).getByRole("button", { name: "Back to Reviews & Journal" }),
    ).toHaveFocus();
  },
};

export const ASpoilerCardStaysVeiledInSeeAll: Story = {
  beforeEach: withReviews(aWireReview(), HOUSEHOLD),
  play: async ({ canvas, userEvent }) => {
    const all = await openSeeAll(canvas, userEvent);

    const card = within(all).getByRole("article", { name: "linus's review" });
    await expect(within(card).getByTestId("review-spoiler-veil")).toBeVisible();
    await expect(
      within(card).queryByTestId("review-text"),
    ).not.toBeInTheDocument();
  },
};

export const BackRestoresTheRowAndTheJournal: Story = {
  beforeEach: withReviews(aWireReview(), HOUSEHOLD),
  play: async ({ canvas, userEvent }) => {
    const all = await openSeeAll(canvas, userEvent);

    await userEvent.click(
      within(all).getByRole("button", { name: "Back to Reviews & Journal" }),
    );

    await expect(canvas.queryByTestId("reviews-all")).not.toBeInTheDocument();
    await expect(canvas.getByTestId("other-reviews")).toHaveAccessibleName(
      "Household reviews",
    );
    await expect(canvas.getByTestId("journal-section")).toBeVisible();
    await expect(canvas.getByTestId("my-review")).toBeVisible();
    await waitFor(() =>
      expect(canvas.getByTestId("reviews-see-all")).toHaveFocus(),
    );
  },
};

export const ADraftReviewOutlastsATripToSeeAll: Story = {
  beforeEach: withReviews(null, HOUSEHOLD),
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Write a review" }),
    );
    const field = within(
      await canvas.findByTestId("review-composer"),
    ).getByRole("textbox", { name: "Review text" });
    await userEvent.type(field, "Half a thought");

    const all = await openSeeAll(canvas, userEvent);
    await userEvent.click(
      within(all).getByRole("button", { name: "Back to Reviews & Journal" }),
    );

    await expect(
      within(await canvas.findByTestId("review-composer")).getByRole(
        "textbox",
        { name: "Review text" },
      ),
    ).toHaveTextContent("Half a thought");
  },
};

export const AReviewWrittenAfterADeleteOpensCollapsed: Story = {
  beforeEach: withReviews(WRITTEN),
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Read your review" }),
    );
    await userEvent.click(canvas.getByTestId("review-delete"));
    await userEvent.click(
      within(await canvas.findByTestId("review-delete-modal")).getByTestId(
        "review-delete-confirm",
      ),
    );
    await userEvent.click(
      await canvas.findByRole("button", { name: "Write a review" }),
    );
    const composer = await canvas.findByTestId("review-composer");
    await userEvent.type(
      within(composer).getByRole("textbox", { name: "Private notes" }),
      "Soon.",
    );
    await userEvent.click(within(composer).getByTestId("review-save"));

    await expect(
      await canvas.findByRole("button", { name: "Read your review" }),
    ).toHaveAttribute("aria-expanded", "false");
  },
};

export const CancellingFromWriteAReviewGivesItBackItsFocus: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Write a review" }),
    );
    const composer = await canvas.findByTestId("review-composer");

    await userEvent.click(within(composer).getByTestId("review-cancel"));

    await waitFor(() =>
      expect(canvas.getByTestId("review-write-prompt")).toHaveFocus(),
    );
  },
};

export const ASecondCardPeeksInOnASmallPhone: Story = {
  ...atWidth(320),
  // The page's gutters, which narrow the row to what a phone really gives it.
  decorators: [
    (Story) => (
      <div className="bp-page">
        <Story />
      </div>
    ),
  ],
  beforeEach: withReviews(aWireReview(), HOUSEHOLD),
  play: async ({ canvas }) => {
    const row = await canvas.findByTestId("other-reviews");
    const [, second] = within(row).getAllByRole("listitem");

    await expect(second?.getBoundingClientRect().left).toBeLessThan(
      row.getBoundingClientRect().right,
    );
  },
};
