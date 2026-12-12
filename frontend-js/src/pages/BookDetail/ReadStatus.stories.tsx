import type { Meta, StoryObj } from "@storybook/react-vite";
import { type ComponentProps, useEffect } from "react";
import { expect, fn, waitFor } from "storybook/test";
import { type BookUuid, toBookDetail } from "../../api";
import {
  getGetAlignmentMockHandler200,
  getGetProgressMockHandler200,
} from "../../api/generated/omnibus.msw";
import { ToastProvider } from "../../components/Toast/Toast";
import { usePlayback } from "../../playback/PlaybackProvider";
import { listenHandlers } from "../../testing/audioHandlers";
import { bookDetailHandlers, failing } from "../../testing/handlers";
import { aFakeRead, readsFake } from "../../testing/readsHandlers";
import {
  aWireAlignment,
  aWireBook,
  aWireFile,
  aWirePosition,
  aWireProgress,
} from "../../testing/wire";
import { Hero } from "./Hero";
import { useMyRating } from "./useMyRating";
import "./BookDetail.css";
import "./BookPage.css";
import "../../components/TopNav/TopNav.css";

const UUID = "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0";
const EPUB = aWireFile({ id: 11, format: "EPUB" });
const AUDIO = aWireFile({ id: 21, format: "M4B", filename: "a.m4b" });

/** The hero inside the stage's dark scope, with its toasts. */
function HeroInPage(props: Omit<ComponentProps<typeof Hero>, "rating">) {
  const rating = useMyRating(props.book.uuid);
  return (
    <ToastProvider>
      <div className="bp-root">
        <div className="bp-stage">
          <div className="bp-stage-body">
            <Hero {...props} rating={rating} />
          </div>
        </div>
      </div>
    </ToastProvider>
  );
}

const meta = {
  title: "Pages/BookDetail/ReadStatus",
  component: HeroInPage,
  args: {
    book: toBookDetail(
      aWireBook({ formats: ["EPUB", "M4B"], book_files: [EPUB, AUDIO] }),
    ),
    onShowSeries: fn(),
    onOpenReviews: fn(),
    onOpenDialog: fn(),
    onLeaveReview: fn(),
  },
  beforeEach({ msw }) {
    // First, so they win over the book's defaults.
    msw.use(
      getGetProgressMockHandler200(
        aWireProgress(
          aWirePosition({
            epub_cfi: "epubcfi(/6/40!/4/2/1:0)",
            progress_percent: 100,
          }),
          aWirePosition({
            format: "audio",
            progress_percent: null,
            audio_position_seconds: 21_000,
            book_file_id: 22,
          }),
        ),
      ),
      getGetAlignmentMockHandler200(
        aWireAlignment({
          audio_files: [
            {
              book_file_id: 21,
              duration_seconds: 10_000,
              chapter_starts: [],
              label: "Part 1",
            },
            {
              book_file_id: 22,
              duration_seconds: 11_420,
              chapter_starts: [],
              label: "Part 2",
            },
          ],
        }),
      ),
      ...bookDetailHandlers(aWireBook()),
    );
  },
} satisfies Meta<typeof HeroInPage>;

export default meta;
type Story = StoryObj<typeof meta>;

const pill = { name: /^Read status: (?!loading)/ };
const FINISHED = [aFakeRead({ id: 1 })];

let fake = readsFake(UUID);

export const StatusMenuListsSixStatusesInOrder: Story = {
  beforeEach({ msw }) {
    fake = readsFake(UUID, [
      ...FINISHED,
      aFakeRead({
        id: 2,
        started_at: 1_760_000_000,
        ended_at: null,
        outcome: "open",
      }),
    ]);
    msw.use(...fake.handlers);
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Read status: Rereading" }),
    );
    const items = await canvas.findAllByRole("menuitemradio");

    await expect(items.map((item) => item.textContent)).toEqual([
      "Unread",
      "Want to read",
      "Reading",
      "Rereading",
      "Finished",
      "DNF",
    ]);
    await expect(
      canvas.getByRole("menuitemradio", { name: "Rereading" }),
    ).toHaveAttribute("aria-checked", "true");
    // The checked row carries the trailing check as well as its tint; no other row does.
    await expect(
      items.map(
        (item) => item.querySelector(".shd-menu-check-end svg") !== null,
      ),
    ).toEqual([false, false, false, true, false, false]);
  },
};

export const StatusMenuHidesRereadingWithoutAFinishedRead: Story = {
  beforeEach({ msw }) {
    fake = readsFake(UUID, [
      aFakeRead({ started_at: 1_760_000_000, ended_at: null, outcome: "open" }),
    ]);
    msw.use(...fake.handlers);
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Read status: Reading" }),
    );

    await expect(await canvas.findAllByRole("menuitemradio")).toHaveLength(5);
    await expect(
      canvas.queryByRole("menuitemradio", { name: "Rereading" }),
    ).not.toBeInTheDocument();
  },
};

export const DnfIsAnnouncedAsDidNotFinish: Story = {
  beforeEach({ msw }) {
    fake = readsFake(UUID, [
      aFakeRead({ outcome: "dnf", furthest_percent: 34 }),
    ]);
    msw.use(...fake.handlers);
  },
  play: async ({ canvas, userEvent }) => {
    const button = await canvas.findByRole("button", {
      name: "Read status: Did not finish",
    });
    await expect(button).toHaveTextContent("DNF");

    await userEvent.click(button);

    await expect(
      await canvas.findByRole("menuitemradio", { name: "Did not finish" }),
    ).toHaveTextContent("DNF");
  },
};

export const StatusMenuShowsTheDerivedStatusAfterAWrite: Story = {
  beforeEach({ msw }) {
    // A finished read, then a DNF: Reading opens a read after a finish, so the server says Rereading.
    fake = readsFake(UUID, [
      ...FINISHED,
      aFakeRead({
        id: 2,
        started_at: 1_740_000_000,
        ended_at: 1_750_000_000,
        outcome: "dnf",
      }),
    ]);
    msw.use(...fake.handlers);
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", {
        name: "Read status: Did not finish",
      }),
    );
    await userEvent.click(
      await canvas.findByRole("menuitemradio", { name: "Reading" }),
    );

    await expect(
      await canvas.findByRole("button", { name: "Read status: Rereading" }),
    ).toBeInTheDocument();
    await expect(fake.writes).toEqual(["reading"]);
  },
};

export const StatusMenuOffersNoDateBesideFinished: Story = {
  beforeEach({ msw }) {
    fake = readsFake(UUID, FINISHED);
    msw.use(...fake.handlers);
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Read status: Finished" }),
    );

    await expect(
      await canvas.findByRole("menuitemradio", { name: "Finished" }),
    ).toHaveTextContent(/^Finished$/);
  },
};

/** Opens the Reread prompt from the hero's Read again. */
async function openPrompt({
  canvas,
  userEvent,
}: Parameters<NonNullable<Story["play"]>>[0]) {
  await userEvent.click(
    await canvas.findByRole("button", { name: "Read again" }),
  );
  return canvas.findByRole("dialog", { name: "Start a reread?" });
}

export const RereadPromptSendsStatusThenStartPositionsWhenTicked: Story = {
  beforeEach({ msw }) {
    fake = readsFake(UUID, FINISHED);
    msw.use(...fake.handlers);
  },
  play: async (context) => {
    const { canvas, userEvent } = context;
    await openPrompt(context);
    await expect(
      canvas.getByRole("checkbox", { name: "Start from the beginning" }),
    ).toBeChecked();

    await userEvent.click(canvas.getByRole("button", { name: "Reread" }));

    await waitFor(() => expect(fake.positions).toHaveLength(2));
    await expect(fake.writes).toEqual(["rereading"]);
    await expect(fake.positions).toEqual(
      expect.arrayContaining([
        expect.objectContaining({ format: "epub", progress_percent: 0 }),
        expect.objectContaining({
          format: "audio",
          audio_position_seconds: 1,
          book_file_id: 21,
        }),
      ]),
    );
    await expect(
      await canvas.findByRole("button", { name: "Read status: Rereading" }),
    ).toBeInTheDocument();
  },
};

/** The book loaded into the player, as the dock holds it, and the book the player now holds. */
function Docked() {
  const { open, uuid, ready } = usePlayback();
  useEffect(() => open(UUID as BookUuid, null), [open]);
  return (
    <output data-testid="player-holds" data-ready={ready}>
      {uuid ?? "nothing"}
    </output>
  );
}

// The player's own routes; the book's progress stays the meta's, with a place in both formats.
const PLAYER_ROUTES = listenHandlers(aWireBook({ formats: ["M4B"] })).filter(
  (handler) => /audiobooks|cross-format/.test(String(handler.info.path)),
);

export const RereadWhileTheBookIsDockedStopsThePlayerBeforeTheStart: Story = {
  render: (args) => (
    <>
      <Docked />
      <HeroInPage {...args} />
    </>
  ),
  beforeEach({ msw }) {
    fake = readsFake(UUID, FINISHED);
    msw.use(...fake.handlers, ...PLAYER_ROUTES);
  },
  play: async (context) => {
    const { canvas, userEvent } = context;
    const holds = canvas.getByTestId("player-holds");
    await waitFor(() => expect(holds).toHaveAttribute("data-ready", "true"));
    await openPrompt(context);

    await userEvent.click(canvas.getByRole("button", { name: "Reread" }));

    // Stopped, so neither a heartbeat nor a later play saves the old place over the start.
    await waitFor(() => expect(holds).toHaveTextContent("nothing"));
    await waitFor(() =>
      expect(fake.positions).toContainEqual(
        expect.objectContaining({ format: "audio", audio_position_seconds: 1 }),
      ),
    );
    await expect(
      fake.positions.filter((p) => p.format === "audio"),
    ).toHaveLength(1);
  },
};

export const RereadPromptSendsOnlyTheStatusWhenUnticked: Story = {
  beforeEach({ msw }) {
    fake = readsFake(UUID, FINISHED);
    msw.use(...fake.handlers);
  },
  play: async (context) => {
    const { canvas, userEvent } = context;
    await openPrompt(context);
    await userEvent.click(
      canvas.getByRole("checkbox", { name: "Start from the beginning" }),
    );

    await userEvent.click(canvas.getByRole("button", { name: "Reread" }));

    await expect(
      await canvas.findByRole("button", { name: "Read status: Rereading" }),
    ).toBeInTheDocument();
    await expect(fake.writes).toEqual(["rereading"]);
    await expect(fake.positions).toEqual([]);
  },
};

export const RereadPromptCancelChangesNothing: Story = {
  beforeEach({ msw }) {
    fake = readsFake(UUID, FINISHED);
    msw.use(...fake.handlers);
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Read status: Finished" }),
    );
    await userEvent.click(
      await canvas.findByRole("menuitemradio", { name: "Rereading" }),
    );
    await canvas.findByRole("dialog", { name: "Start a reread?" });

    await userEvent.click(canvas.getByRole("button", { name: "Cancel" }));

    await expect(
      canvas.queryByRole("dialog", { name: "Start a reread?" }),
    ).not.toBeInTheDocument();
    await expect(
      canvas.getByRole("button", { name: "Read status: Finished" }),
    ).toBeInTheDocument();
    await expect(fake.writes).toEqual([]);
  },
};

export const PickingReadingOnAFinishedBookShowsRereadingAfterThePrompt: Story =
  {
    beforeEach({ msw }) {
      fake = readsFake(UUID, FINISHED);
      msw.use(...fake.handlers);
    },
    play: async ({ canvas, userEvent }) => {
      await userEvent.click(
        await canvas.findByRole("button", { name: "Read status: Finished" }),
      );
      await userEvent.click(
        await canvas.findByRole("menuitemradio", { name: "Reading" }),
      );
      await userEvent.click(
        await canvas.findByRole("button", { name: "Reread" }),
      );

      await expect(
        await canvas.findByRole("button", { name: "Read status: Rereading" }),
      ).toBeInTheDocument();
      await expect(fake.writes).toEqual(["rereading"]);
    },
  };

export const RereadPromptKeepsItsPlaceWhenTheStatusIsRefused: Story = {
  beforeEach({ msw }) {
    fake = readsFake(UUID, FINISHED);
    msw.use(
      failing("put", "/api/read-status", 500),
      ...fake.handlers.slice(0, 1),
    );
  },
  play: async (context) => {
    const { canvas, userEvent } = context;
    const dialog = await openPrompt(context);

    await userEvent.click(canvas.getByRole("button", { name: "Reread" }));

    await expect(
      await canvas.findByText("Couldn’t start the reread."),
    ).toBeInTheDocument();
    await expect(dialog).toBeInTheDocument();
    await expect(canvas.getByRole("button", pill)).toHaveAccessibleName(
      "Read status: Finished",
    );
  },
};

/** The point at the middle of `el`, and what a click there would land on. */
function hitAt(el: Element) {
  const box = el.getBoundingClientRect();
  return document.elementFromPoint(
    box.left + box.width / 2,
    box.top + box.height / 2,
  );
}

export const RereadPromptSitsAboveThePageAndTheTopBar: Story = {
  render: (args) => (
    <>
      <header className="atrium-topbar" data-testid="top-bar">
        <button type="button">Library</button>
      </header>
      <HeroInPage {...args} />
    </>
  ),
  beforeEach({ msw }) {
    fake = readsFake(UUID, FINISHED);
    msw.use(...fake.handlers);
  },
  play: async (context) => {
    const { canvas, canvasElement } = context;
    const dialog = await openPrompt(context);
    const stage = canvasElement.querySelector(".bp-stage") as HTMLElement;

    // The menu has closed, so only the open dialog lifts the stage, over the top bar's 5.
    await expect(getComputedStyle(stage).zIndex).toBe("6");
    await expect(dialog).toBeVisible();
    const cancel = canvas.getByRole("button", { name: "Cancel" });
    const reread = canvas.getByRole("button", { name: "Reread" });
    await expect(cancel.contains(hitAt(cancel))).toBe(true);
    await expect(reread.contains(hitAt(reread))).toBe(true);
    // The backdrop, not the bar's button, takes a click on the bar.
    await expect(
      dialog.contains(hitAt(canvas.getByRole("button", { name: "Library" }))),
    ).toBe(true);
  },
};
