import type { Meta, StoryObj } from "@storybook/react-vite";
import { delay, HttpResponse, http } from "msw";
import { expect, fireEvent, waitFor, within } from "storybook/test";
import { type BookDetail, toBookDetail } from "../../api";
import { nowSecs } from "../../format";
import {
  bookDetailHandlers,
  deferred,
  failing,
  journalHandlers,
  readStatusHandlers,
  reviewHandlers,
} from "../../testing/handlers";
import { atWidth } from "../../testing/viewport";
import {
  aWireBook,
  aWireBookReviews,
  aWireFile,
  aWireJournalEntry,
  aWireOtherReview,
  aWireReadStatus,
  aWireReview,
  aWireWishlist,
  WIRE_ADA,
} from "../../testing/wire";
import { ReviewsTab } from "./ReviewsTab";
import { useMyRating } from "./useMyRating";
// The page brings the tab's styles.
import "./BookDetail.css";
import "./BookPage.css";

const writes: { id: number; status?: string }[] = [];

const HOUSEHOLD = [
  aWireOtherReview(),
  aWireOtherReview({ user_id: 8, username: "linus" }),
];
const ENTRIES = [
  aWireJournalEntry({ id: 1, progress: 62 }),
  aWireJournalEntry({ id: 2, progress: 40 }),
];

/** The tab under the page's one queue of writes, as BookDetail hands it down. */
function Tab(props: { book: BookDetail }) {
  return <ReviewsTab {...props} rating={useMyRating(props.book.uuid)} />;
}

const meta = {
  title: "Pages/BookDetail/ReviewsTab/Journal",
  component: Tab,
  args: {
    book: toBookDetail(
      aWireBook({ formats: ["EPUB"], book_files: [aWireFile()] }),
    ),
  },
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
    msw.use(...reviewHandlers({ mine: aWireReview() }));
    msw.use(...journalHandlers([], WIRE_ADA.id, writes));
  },
} satisfies Meta<typeof Tab>;

export default meta;
type Story = StoryObj<typeof meta>;

export const AWishedBookOffersNoComposer: Story = {
  args: { book: toBookDetail(aWireBook({ formats: [] })) },
  beforeEach({ msw }) {
    msw.use(
      // The wish lands after the empty reads, which a book that cannot be read still makes at first.
      http.get("/api/physical/:uuid/wishlist", async () => {
        await delay(400);
        return HttpResponse.json(aWireWishlist());
      }),
    );
  },
  play: async ({ canvas, canvasElement }) => {
    await waitFor(() =>
      expect(canvas.getByTestId("journal-empty")).toHaveTextContent(
        "Find a copy first",
      ),
    );
    // Check-in is "adding a copy you own" now, everywhere a reader reads it.
    await expect(canvasElement.textContent).not.toMatch(/\bcheck[\s-]?in\b/i);
    await expect(canvas.queryByTestId("journal-open-composer")).toBeNull();
  },
};

export const ANewEntryPublishesIntoTheFeedStampedWithItsPosition: Story = {
  beforeEach({ msw }) {
    msw.use(
      ...journalHandlers([aWireJournalEntry({ id: 1 })], WIRE_ADA.id, writes),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "New entry" }),
    );
    const overlay = canvas.getByTestId("journal-composer-overlay");
    await userEvent.type(
      within(overlay).getByRole("textbox", { name: "Journal entry" }),
      "A fresh thought",
    );
    await userEvent.click(
      within(overlay).getByRole("checkbox", { name: "Progress" }),
    );
    fireEvent.change(
      within(overlay).getByRole("slider", { name: "Reading progress" }),
      { target: { value: "62" } },
    );
    await userEvent.click(within(overlay).getByTestId("journal-publish"));

    await waitFor(() =>
      expect(writes).toEqual([{ id: 100, status: "published" }]),
    );
    await waitFor(() =>
      expect(canvas.getAllByTestId("journal-entry")).toHaveLength(2),
    );
    await expect(canvas.getByTestId("journal-count")).toHaveTextContent("2");
    await expect(
      canvas.queryByTestId("journal-composer-overlay"),
    ).not.toBeInTheDocument();
    // The fake server appends, so the new entry is found by its text rather than its place in the feed.
    await expect(
      canvas
        .getByText("A fresh thought")
        .closest("[data-testid=journal-entry]"),
    ).toHaveTextContent("at 62%");
  },
};

export const TheComposerIgnoresAClickOutside: Story = {
  beforeEach({ msw }) {
    msw.use(...journalHandlers([aWireJournalEntry()], WIRE_ADA.id));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByTestId("journal-open-composer"));
    await userEvent.click(canvas.getByTestId("journal-composer-overlay"));
    await expect(canvas.getByTestId("journal-composer")).toBeInTheDocument();

    await userEvent.click(canvas.getByRole("button", { name: "Cancel" }));
    await waitFor(() =>
      expect(
        canvas.queryByTestId("journal-composer-overlay"),
      ).not.toBeInTheDocument(),
    );
  },
};

let reads = deferred();

export const ADraftOutlastsTheReadsLanding: Story = {
  beforeEach({ msw }) {
    reads = deferred();
    msw.use(
      http.get("/api/reviews/:uuid", async () => {
        await reads.promise;
        return HttpResponse.json(aWireBookReviews());
      }),
      http.get("/api/journals/book/:uuid", async () => {
        await reads.promise;
        return HttpResponse.json([]);
      }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    // The feed's header offers New entry while its entries are still loading.
    await userEvent.click(
      await canvas.findByRole("button", { name: "New entry" }),
    );
    await userEvent.type(
      await canvas.findByRole("textbox", { name: "Journal entry" }),
      "A fresh thought",
    );

    reads.release();
    await canvas.findByTestId("reviews-section");

    await expect(
      canvas.getByRole("textbox", { name: "Journal entry" }),
    ).toHaveTextContent("A fresh thought");
  },
};

export const TheJournalShowsWhenTheReviewsFail: Story = {
  beforeEach({ msw }) {
    msw.use(
      failing("get", "/api/reviews/:uuid", 500),
      ...journalHandlers(ENTRIES, WIRE_ADA.id),
    );
  },
  play: async ({ canvas }) => {
    await expect(await canvas.findByTestId("reviews-error")).toBeVisible();
    await expect(await canvas.findByTestId("journal-list")).toBeVisible();
    await expect(
      canvas.getByRole("button", { name: "New entry" }),
    ).toBeVisible();
  },
};

export const HouseholdReadersWithoutEntriesGetNoNoteInTheJournal: Story = {
  beforeEach({ msw }) {
    msw.use(
      ...reviewHandlers({ mine: aWireReview(), others: HOUSEHOLD }),
      ...journalHandlers([aWireJournalEntry({ id: 1 })], WIRE_ADA.id),
    );
  },
  play: async ({ canvas }) => {
    // Their cards sit beside the journal and already say they took part.
    await expect(await canvas.findAllByTestId("review-card")).toHaveLength(2);
    const journal = within(await canvas.findByTestId("journal-section"));
    await expect(await journal.findByTestId("journal-entry")).toBeVisible();

    await expect(canvas.queryByTestId("journal-quiet")).toBeNull();
    await expect(
      journal.queryByRole("heading", { name: "Household" }),
    ).toBeNull();
  },
};

/** The journal sits right of the reviews, and its heading shares a top with "Your review". */
async function expectJournalBesideTheReviews(
  canvas: ReturnType<typeof within>,
) {
  const reviews = await canvas.findByTestId("reviews-section");
  const journal = await canvas.findByTestId("journal-section");
  await expect(journal.getBoundingClientRect().left).toBeGreaterThanOrEqual(
    reviews.getBoundingClientRect().right,
  );
  const mine = canvas.getByRole("heading", { name: "Your review" });
  const theirs = within(journal).getByRole("heading", { level: 2 });
  await expect(
    Math.abs(
      mine.getBoundingClientRect().top - theirs.getBoundingClientRect().top,
    ),
  ).toBeLessThanOrEqual(1);
}

export const ReadingAtDesktopPutsTheJournalRightOfTheReviews: Story = {
  ...atWidth(1440),
  beforeEach({ msw }) {
    msw.use(
      ...reviewHandlers({ mine: aWireReview(), others: HOUSEHOLD }),
      ...journalHandlers(ENTRIES, WIRE_ADA.id),
    );
  },
  play: async ({ canvas }) => expectJournalBesideTheReviews(canvas),
};

export const FinishedAtDesktopPutsTheJournalRightOfTheReviews: Story = {
  ...atWidth(1440),
  beforeEach({ msw }) {
    msw.use(
      ...readStatusHandlers(
        aWireReadStatus({
          status: "finished",
          finished_at: nowSecs() - 86_400,
        }),
      ),
      ...reviewHandlers({ mine: aWireReview(), others: HOUSEHOLD }),
      ...journalHandlers(ENTRIES, WIRE_ADA.id),
    );
  },
  play: async ({ canvas }) => expectJournalBesideTheReviews(canvas),
};

export const NobodyElseReviewedStillPutsTheJournalRight: Story = {
  ...atWidth(1440),
  beforeEach({ msw }) {
    msw.use(...journalHandlers(ENTRIES, WIRE_ADA.id));
  },
  play: async ({ canvas }) => expectJournalBesideTheReviews(canvas),
};

export const APhoneStacksTheJournalAfterTheReviews: Story = {
  ...atWidth(390),
  beforeEach({ msw }) {
    msw.use(
      ...reviewHandlers({ mine: aWireReview(), others: HOUSEHOLD }),
      ...journalHandlers(ENTRIES, WIRE_ADA.id),
    );
  },
  play: async ({ canvas }) => {
    const reviews = await canvas.findByTestId("reviews-section");
    const journal = await canvas.findByTestId("journal-section");

    await expect(journal.getBoundingClientRect().top).toBeGreaterThanOrEqual(
      reviews.getBoundingClientRect().bottom,
    );
  },
};
