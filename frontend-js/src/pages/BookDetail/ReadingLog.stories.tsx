import type { Meta, StoryObj } from "@storybook/react-vite";
import { expect, waitFor, within } from "storybook/test";
import type { BookUuid } from "../../api";
import { failing, hanging } from "../../testing/handlers";
import {
  aFakeRead,
  aFakeSitting,
  type FakeRead,
  readsFake,
} from "../../testing/readsHandlers";
import { ReadingLog } from "./ReadingLog";
import "./BookPage.css";
import "./Overview.css";

const UUID = "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0" as BookUuid;

/** The log at the width of the Your reading card. */
function InCard() {
  return (
    <div className="bp-root">
      <aside className="bp-panel bp-reading" style={{ width: 447 }}>
        <ReadingLog uuid={UUID} />
      </aside>
    </div>
  );
}

const meta = {
  title: "Pages/BookDetail/ReadingLog",
  component: InCard,
} satisfies Meta<typeof InCard>;

export default meta;
type Story = StoryObj<typeof meta>;

/** Noon on a day of 2025, in local time. */
const day = (month: number, date: number, year = 2025) =>
  Math.floor(new Date(year, month - 1, date, 12).getTime() / 1000);

// Finished in 2024 with no start, stopped at 34% in 2025, open now.
const THREE: FakeRead[] = [
  aFakeRead({
    id: 1,
    started_at: null,
    ended_at: day(4, 18, 2024),
    seconds: 42_120,
    sessions: [],
  }),
  aFakeRead({
    id: 2,
    started_at: day(6, 9),
    ended_at: day(7, 2),
    outcome: "dnf",
    furthest_percent: 34,
    seconds: 11_100,
    sessions: [
      aFakeSitting(day(7, 2), { seconds: 720 }),
      aFakeSitting(day(6, 24), { seconds: 2460, format: "listening" }),
      aFakeSitting(day(6, 12), { seconds: 3120, format: "mixed" }),
    ],
  }),
  aFakeRead({
    id: 3,
    started_at: day(12, 1, 2026),
    ended_at: null,
    outcome: "open",
    furthest_percent: 62,
    seconds: 15_120,
    sessions: [
      aFakeSitting(day(12, 10, 2026)),
      aFakeSitting(day(12, 9, 2026), { format: "listening" }),
    ],
  }),
];

let fake = readsFake(UUID);
const serve = (reads: FakeRead[], options = {}) => {
  fake = readsFake(UUID, reads, options);
  return fake.handlers;
};

const tabs = (canvas: ReturnType<typeof within>) => canvas.findAllByRole("tab");

export const ReadingLogOpensOnTheNewestRead: Story = {
  beforeEach({ msw }) {
    msw.use(...serve(THREE));
  },
  play: async ({ canvas }) => {
    const reads = await tabs(canvas);

    await expect(
      reads.map((tab: HTMLElement) => tab.getAttribute("aria-label")),
    ).toEqual([
      "Read 3, reading now, from December 1, 2026, 4 hours 12 minutes",
      "Read 2, stopped at 34%, June 9, 2025 to July 2, 2025, 3 hours 5 minutes",
      "Read 1, finished, start unknown to April 18, 2024, 11 hours 42 minutes",
    ]);
    await expect(reads[0]).toHaveAttribute("aria-selected", "true");
    await expect(
      await canvas.findByText("Read 03 · 2 sessions"),
    ).toBeInTheDocument();
    await expect(
      await canvas.findAllByTestId("reading-log-session"),
    ).toHaveLength(2);
  },
};

export const PickingAReadShowsOnlyItsSessions: Story = {
  beforeEach({ msw }) {
    msw.use(...serve(THREE));
  },
  play: async ({ canvas, userEvent }) => {
    const [, second] = await tabs(canvas);
    if (!second) throw new Error("no second read");

    await userEvent.click(second);

    await expect(second).toHaveAttribute("aria-selected", "true");
    await expect(
      await canvas.findByText("Read 02 · 3 sessions"),
    ).toBeInTheDocument();
    const rows = await canvas.findAllByTestId("reading-log-session");
    await expect(rows.map((row) => row.textContent)).toEqual([
      expect.stringContaining("Read"),
      expect.stringContaining("Listened"),
      expect.stringContaining("Read & listened"),
    ]);
  },
};

export const KeyboardMovesBetweenReads: Story = {
  beforeEach({ msw }) {
    msw.use(...serve(THREE));
  },
  play: async ({ canvas, userEvent }) => {
    const [first] = await tabs(canvas);
    first?.focus();

    await userEvent.keyboard("{End}");

    await waitFor(() =>
      expect(canvas.getByRole("tab", { name: /^Read 1,/ })).toHaveAttribute(
        "aria-selected",
        "true",
      ),
    );
    await waitFor(() =>
      expect(canvas.getByRole("tab", { name: /^Read 1,/ })).toHaveFocus(),
    );
    await userEvent.keyboard("{ArrowLeft}");
    await expect(canvas.getByRole("tab", { name: /^Read 2,/ })).toHaveAttribute(
      "aria-selected",
      "true",
    );
  },
};

export const ReadWithUnknownStartSaysUnknown: Story = {
  beforeEach({ msw }) {
    msw.use(...serve([THREE[0] as FakeRead]));
  },
  play: async ({ canvas }) => {
    const [read] = await tabs(canvas);

    await expect(read).toHaveTextContent(
      "Read 1FinishedUnknownto Apr 18, 202411 h 42 m",
    );
  },
};

export const ReadWithNoSessionsSaysSo: Story = {
  beforeEach({ msw }) {
    msw.use(...serve([THREE[0] as FakeRead]));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText("No sessions in this read"),
    ).toBeInTheDocument();
    await expect(canvas.getByText("Read 01 · Sessions")).toBeInTheDocument();
  },
};

export const OpenReadShowsWhereTheNextSessionLands: Story = {
  beforeEach({ msw }) {
    msw.use(...serve(THREE));
  },
  play: async ({ canvasElement, canvas }) => {
    await canvas.findAllByTestId("reading-log-session");
    const first = canvasElement.querySelector("tbody tr");

    await expect(first).toHaveClass("rl-next");
  },
};

export const SevenReadsScrollSideways: Story = {
  beforeEach({ msw }) {
    msw.use(
      ...serve(
        [...Array(7).keys()].map((i) =>
          aFakeRead({
            id: i + 1,
            started_at: day(1, 1, 2018 + i),
            ended_at: day(2, 1, 2018 + i),
            outcome: i % 2 ? "dnf" : "finished",
            furthest_percent: i % 2 ? 20 + i * 5 : 100,
          }),
        ),
      ),
    );
  },
  play: async ({ canvas, canvasElement, userEvent }) => {
    const reads = await tabs(canvas);
    await expect(reads).toHaveLength(7);
    const rail = canvasElement.querySelector<HTMLElement>(".rl-rail");
    if (!rail) throw new Error("no rail");
    // Wider than the card, inside a rail that keeps its height.
    await expect(rail.scrollWidth).toBeGreaterThan(rail.clientWidth);
    await expect(rail.getBoundingClientRect().height).toBeLessThan(260);

    await userEvent.click(reads[3] as HTMLElement);
    reads[3]?.focus();
    await userEvent.keyboard("{End}");

    await waitFor(() => expect(rail.scrollLeft).toBeGreaterThan(0));
  },
};

export const DeletingAFinishedReadWarnsAboutStats: Story = {
  beforeEach({ msw }) {
    msw.use(...serve(THREE));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("tab", { name: /^Read 1,/ }));
    await userEvent.click(canvas.getByRole("button", { name: "Delete read" }));

    const dialog = await canvas.findByRole("dialog", {
      name: "Delete this read?",
    });
    await expect(dialog).toHaveTextContent(
      "Its finish comes out of your stats. Your reading time stays.",
    );
  },
};

export const DeletingAnUnfinishedReadDoesNotMentionStats: Story = {
  beforeEach({ msw }) {
    msw.use(...serve(THREE));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("tab", { name: /^Read 2,/ }));
    await userEvent.click(canvas.getByRole("button", { name: "Delete read" }));

    const dialog = await canvas.findByRole("dialog", {
      name: "Delete this read?",
    });
    await expect(dialog).not.toHaveTextContent(/stats/);
  },
};

export const CancelKeepsTheRead: Story = {
  beforeEach({ msw }) {
    msw.use(...serve(THREE));
  },
  play: async ({ canvas, userEvent }) => {
    await canvas.findAllByRole("tab");
    await userEvent.click(canvas.getByRole("button", { name: "Delete read" }));
    await userEvent.click(
      await canvas.findByRole("button", { name: "Cancel" }),
    );

    await expect(canvas.queryByRole("dialog")).not.toBeInTheDocument();
    await expect(await tabs(canvas)).toHaveLength(3);
    await expect(fake.deletes).toEqual([]);
  },
};

export const DeletingClosesUpTheNumbers: Story = {
  beforeEach({ msw }) {
    msw.use(...serve(THREE));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByRole("tab", { name: /^Read 2,/ }));
    await userEvent.click(canvas.getByRole("button", { name: "Delete read" }));
    await userEvent.click(
      await canvas.findByRole("button", { name: "Delete" }),
    );

    await waitFor(() => expect(canvas.queryAllByRole("tab")).toHaveLength(2));
    await expect(fake.deletes).toEqual([2]);
    const names = canvas
      .getAllByRole("tab")
      .map((tab) => tab.getAttribute("aria-label")?.split(",")[0]);
    await expect(names).toEqual(["Read 2", "Read 1"]);
    // The picked read went, so the newest is picked again.
    await expect(canvas.getAllByRole("tab")[0]).toHaveAttribute(
      "aria-selected",
      "true",
    );
  },
};

export const DeleteFailureSaysSoAndKeepsTheRead: Story = {
  beforeEach({ msw }) {
    msw.use(...serve(THREE, { failDelete: true }));
  },
  play: async ({ canvas, userEvent }) => {
    await canvas.findAllByRole("tab");
    await userEvent.click(canvas.getByRole("button", { name: "Delete read" }));
    await userEvent.click(
      await canvas.findByRole("button", { name: "Delete" }),
    );

    await expect(
      await canvas.findByText("Couldn’t delete this read."),
    ).toBeInTheDocument();
    await expect(canvas.getByRole("dialog")).toBeInTheDocument();
  },
};

export const ReadsLoading: Story = {
  beforeEach({ msw }) {
    msw.use(hanging("/api/read-status/:uuid/reads"));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByTestId("reading-log-loading"),
    ).toBeInTheDocument();
    await expect(canvas.queryByRole("tab")).not.toBeInTheDocument();
  },
};

export const ReadsFailing: Story = {
  beforeEach({ msw }) {
    msw.use(failing("get", "/api/read-status/:uuid/reads", 500));
  },
  play: async ({ canvas }) => {
    const alert = await canvas.findByRole("alert");
    await expect(alert).toHaveTextContent("Couldn’t load your reads");
    await expect(
      within(alert).getByRole("button", { name: "Retry" }),
    ).toBeInTheDocument();
  },
};

export const SessionsFailing: Story = {
  beforeEach({ msw }) {
    msw.use(failing("get", "/api/reads/:id/sessions", 500), ...serve(THREE));
  },
  play: async ({ canvas }) => {
    const alert = await canvas.findByRole("alert");
    await expect(alert).toHaveTextContent("Couldn’t load this read’s sessions");
    // The rail stands on its own.
    await expect(await tabs(canvas)).toHaveLength(3);
  },
};
