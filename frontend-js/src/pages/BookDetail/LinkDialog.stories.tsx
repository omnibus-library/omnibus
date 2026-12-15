import type { Meta, StoryObj } from "@storybook/react-vite";
import { useQuery } from "@tanstack/react-query";
import { HttpResponse, http } from "msw";
import { expect, fn, waitFor, within } from "storybook/test";
import { parseBookUuid } from "../../api";
import type { AlignmentView } from "../../api/generated/schemas";
import {
  deferred,
  failing,
  hanging,
  type LinkWrite,
  linkHandlers,
} from "../../testing/handlers";
import { atWidth } from "../../testing/viewport";
import { aWireAlignment } from "../../testing/wire";
import { LinkDialog } from "./LinkDialog";
import { alignmentQuery } from "./queries";
import "./BookDetail.css";
import "./BookPage.css";

const UUID = parseBookUuid("ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0");
if (!UUID) throw new Error("fixture uuid");
const uuid = UUID;

const HOUR = 3600;
const LINK_ROUTE = "/api/books/:uuid/cross-format-link";
const CONFIRM = "Looks right — sync positions";

const audioFile = (id: number, hours: number, label: string) => ({
  book_file_id: id,
  duration_seconds: hours * HOUR,
  chapter_starts: Array.from({ length: hours }, (_, i) => i * HOUR),
  label,
});

const ONE_FILE = aWireAlignment({
  ebook: {
    total_chars: 1000,
    chapters: Array.from({ length: 24 }, (_, i) => ({
      title: `Chapter ${i + 1}`,
      spine_index: i,
      percent: (i * 100) / 24,
    })),
  },
  audio_files: [audioFile(21, 10, "Sora Inkwell/Aurora Station.m4b")],
  reading: { percent: 38, client_updated_at: 1 },
  listening: { book_file_id: 21, seconds: 11_820, client_updated_at: 1 },
  anchor_pairs: [
    [0.2, 0.3],
    [0.6, 0.7],
  ],
  anchor_match: {
    matched: 22,
    ebook_chapters: 24,
    confidence: "chapter_anchored",
  },
  audio_chapter_marks: 10,
});

const THREE_FILES: AlignmentView = {
  ...ONE_FILE,
  audio_files: [
    audioFile(21, 10, "Sora Inkwell/Aurora Station (Full Cast).m4b"),
    audioFile(22, 8, "Sora Inkwell/Aurora Station (Abridged).m4b"),
    audioFile(23, 11, "Sora Inkwell/Aurora Station (Unabridged).m4b"),
  ],
};

const LINK = {
  mode: "sequence",
  stale: false,
  follow: true,
  confirmed_at: 1,
  user_anchors: 3,
} as const;

const writes: LinkWrite[] = [];

/** What the page behind the dialog has in its cache. */
function Behind() {
  const { data } = useQuery({ ...alignmentQuery(uuid), enabled: false });
  return (
    <output data-testid="behind">
      {data?.link ? `linked, follow ${data.link.follow}` : "not linked"}
    </output>
  );
}

const meta = {
  title: "Pages/BookDetail/LinkDialog",
  component: LinkDialog,
  args: { uuid, onClose: fn() },
  decorators: [
    (Story) => (
      <div className="bp-root">
        <Behind />
        <Story />
      </div>
    ),
  ],
  beforeEach({ msw }) {
    writes.length = 0;
    msw.use(...linkHandlers(ONE_FILE, writes));
  },
} satisfies Meta<typeof LinkDialog>;

export default meta;
type Story = StoryObj<typeof meta>;
type Canvas = ReturnType<typeof within>;

const confirmButton = (canvas: Canvas) =>
  canvas.findByRole("button", { name: CONFIRM });

export const NotLinked: Story = {
  play: async ({ canvas }) => {
    await confirmButton(canvas);

    await expect(
      canvas.getByRole("dialog", { name: "Position sync" }),
    ).toHaveTextContent(/Sync stays off until you do/);
    // One item to a screen reader, saying what the legend under it lists.
    await expect(
      canvas.getByRole("img", {
        name: "Ebook · 24 chapters. Audiobook · 10h 00m. You're reading 38%, Maps to the audio ≈ 4h 48m, Last listened 3h 17m",
      }),
    ).toBeInTheDocument();
    await expect(canvas.getByTestId("alignment-legend")).toHaveTextContent(
      "You're reading38%Maps to the audio≈ 4h 48mLast listened3h 17m",
    );
    await expect(canvas.getByTestId("alignment-note")).toHaveTextContent(
      "22 of 24 chapters matched — jumps land chapter-accurately.",
    );
    await expect(canvas.queryByTestId("alignment-choice")).toBeNull();
    await expect(canvas.queryByTestId("alignment-unlink")).toBeNull();
    await expect(canvas.queryByRole("switch")).toBeNull();
  },
};

export const ConfirmLinksAndCloses: Story = {
  play: async ({ args, canvas, userEvent }) => {
    await userEvent.click(await confirmButton(canvas));

    await waitFor(() => expect(args.onClose).toHaveBeenCalled());
    await expect(writes).toEqual([{ mode: "sequence" }]);
    await expect(canvas.getByTestId("behind")).toHaveTextContent(
      "linked, follow true",
    );
  },
};

const gate = { current: deferred() };

export const SavingHoldsTheDialogOpen: Story = {
  beforeEach({ msw }) {
    gate.current = deferred();
    msw.use(
      http.post(LINK_ROUTE, async () => {
        writes.push({ mode: "sequence" });
        await gate.current.promise;
        return new HttpResponse(null, { status: 204 });
      }),
    );
  },
  play: async ({ args, canvas, userEvent }) => {
    await userEvent.click(await confirmButton(canvas));

    const saving = await canvas.findByRole("button", { name: "Saving…" });
    await expect(saving).toBeDisabled();
    await expect(canvas.getByTestId("alignment-cancel")).toBeDisabled();
    await userEvent.keyboard("{Escape}");
    await expect(args.onClose).not.toHaveBeenCalled();

    gate.current.release();
    await waitFor(() => expect(args.onClose).toHaveBeenCalledTimes(1));
    await expect(writes).toHaveLength(1);
  },
};

export const Linked: Story = {
  beforeEach({ msw }) {
    msw.use(...linkHandlers({ ...ONE_FILE, link: LINK }, writes));
  },
  play: async ({ canvas }) => {
    await confirmButton(canvas);

    const dialog = canvas.getByRole("dialog");
    await expect(dialog).toHaveTextContent(
      "Confirm again after a change, or unlink any time.",
    );
    await expect(dialog).not.toHaveTextContent("Sync stays off");
    await expect(canvas.getByTestId("alignment-unlink")).toBeEnabled();
    await expect(canvas.queryByRole("switch")).toBeNull();
  },
};

export const ConfirmingAgainKeepsFollowOff: Story = {
  beforeEach({ msw }) {
    msw.use(
      // The read after the write fails, so only the dialog's own update can show.
      http.post(LINK_ROUTE, () => {
        msw.use(failing("get", "/api/books/:uuid/alignment", 500));
        return new HttpResponse(null, { status: 204 });
      }),
      ...linkHandlers({ ...ONE_FILE, link: { ...LINK, follow: false } }),
    );
  },
  play: async ({ args, canvas, userEvent }) => {
    await userEvent.click(await confirmButton(canvas));

    await waitFor(() => expect(args.onClose).toHaveBeenCalled());
    await expect(canvas.getByTestId("behind")).toHaveTextContent(
      "linked, follow false",
    );
  },
};

export const Stale: Story = {
  beforeEach({ msw }) {
    msw.use(
      ...linkHandlers({
        ...ONE_FILE,
        link: { ...LINK, stale: true },
        anchor_match: null,
      }),
    );
  },
  play: async ({ canvas }) => {
    await confirmButton(canvas);

    await expect(canvas.getByRole("dialog")).toHaveTextContent(
      /Sync stays off until you do/,
    );
    await expect(canvas.getByTestId("alignment-note")).toHaveTextContent(
      "The audio files changed since you linked — sync is paused",
    );
    await expect(canvas.getByTestId("alignment-unlink")).toBeEnabled();
  },
};

export const ThreeFilesInSequence: Story = {
  beforeEach({ msw }) {
    msw.use(...linkHandlers(THREE_FILES, writes));
  },
  play: async ({ canvas }) => {
    const choice = await canvas.findByRole("group", {
      name: "This book has 3 audio files",
    });

    await expect(
      within(choice).getByRole("radio", { name: /One book, in sequence/ }),
    ).toBeChecked();
    await expect(within(choice).getAllByRole("radio")).toHaveLength(2);
    await expect(canvas.getByTestId("alignment-lanes")).toHaveTextContent(
      "Audiobook · 3 files · 29h 00m",
    );
  },
};

export const ANarrationIsPreviewedAsAnEstimate: Story = {
  beforeEach({ msw }) {
    msw.use(
      ...linkHandlers(
        { ...THREE_FILES, link: { ...LINK, user_anchors: 0 } },
        writes,
      ),
    );
  },
  play: async ({ args, canvas, userEvent }) => {
    const note = await canvas.findByTestId("alignment-note");
    await expect(note).toHaveTextContent("22 of 24 chapters matched");

    await userEvent.click(
      canvas.getByRole("radio", { name: /Different narrations/ }),
    );
    const files = within(
      canvas.getByRole("group", { name: "Narration to sync" }),
    );
    await expect(
      files.getByRole("radio", { name: /Aurora Station \(Full Cast\)\.m4b/ }),
    ).toBeChecked();
    await expect(note).toHaveTextContent("This preview is an estimate.");
    await expect(canvas.getByTestId("alignment-lanes")).toHaveTextContent(
      "Audiobook · Aurora Station (Full Cast).m4b · 10h 00m",
    );

    // The other narration is not the one last heard.
    await userEvent.click(files.getByRole("radio", { name: /Abridged\)/ }));
    await expect(canvas.queryByTestId("alignment-marker-listened")).toBeNull();

    // Back to the saved choice brings its match back.
    await userEvent.click(
      canvas.getByRole("radio", { name: /One book, in sequence/ }),
    );
    await expect(note).toHaveTextContent("22 of 24 chapters matched");

    await userEvent.click(
      canvas.getByRole("radio", { name: /Different narrations/ }),
    );
    await userEvent.click(
      await canvas.findByRole("radio", { name: /Unabridged/ }),
    );
    await userEvent.click(await confirmButton(canvas));
    await waitFor(() => expect(args.onClose).toHaveBeenCalled());
    await expect(writes).toEqual([{ mode: "narrations", primary: 23 }]);
  },
};

export const NothingToCompareYet: Story = {
  beforeEach({ msw }) {
    msw.use(
      ...linkHandlers({ ...ONE_FILE, reading: null, listening: null }, writes),
    );
  },
  play: async ({ canvas }) => {
    await expect(await confirmButton(canvas)).toBeEnabled();

    await expect(
      canvas.getByText(
        "Nothing to compare yet — read or listen a little first, and the positions will land on these lanes.",
      ),
    ).toBeInTheDocument();
    await expect(canvas.queryByTestId("alignment-legend")).toBeNull();
  },
};

export const LoadingShowsNothingToConfirm: Story = {
  beforeEach({ msw }) {
    msw.use(hanging("/api/books/:uuid/alignment"));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText("Lining up the formats…"),
    ).toBeInTheDocument();
    await expect(canvas.queryByTestId("alignment-confirm")).toBeNull();
    await expect(canvas.getByTestId("alignment-cancel")).toBeEnabled();
  },
};

export const LoadFailureOffersARetry: Story = {
  beforeEach({ msw }) {
    msw.use(
      http.get(
        "/api/books/:uuid/alignment",
        () => new HttpResponse("the library is busy", { status: 503 }),
        { once: true },
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "Couldn't load how the formats line up. the library is busy",
    );
    await expect(canvas.queryByTestId("alignment-confirm")).toBeNull();

    await userEvent.click(canvas.getByRole("button", { name: "Try again" }));

    await expect(await confirmButton(canvas)).toBeEnabled();
  },
};

export const ConfirmFailureKeepsTheChoice: Story = {
  beforeEach({ msw }) {
    msw.use(
      // The first handler that matches answers.
      failing("post", LINK_ROUTE, 500),
      ...linkHandlers(THREE_FILES, writes),
    );
  },
  play: async ({ args, canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("radio", { name: /Different narrations/ }),
    );
    await userEvent.click(await confirmButton(canvas));

    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "failed with 500",
    );
    await expect(
      canvas.getByRole("radio", { name: /Different narrations/ }),
    ).toBeChecked();
    await expect(args.onClose).not.toHaveBeenCalled();
    await expect(canvas.getByTestId("behind")).toHaveTextContent("not linked");
  },
};

export const UnlinkAsksFirst: Story = {
  beforeEach({ msw }) {
    msw.use(...linkHandlers({ ...ONE_FILE, link: LINK }, writes));
  },
  play: async ({ args, canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Unlink" }),
    );
    await expect(
      canvas.getByText(
        "Your ebook and audiobook will keep separate places again. The 3 sync points you set are discarded.",
      ),
    ).toBeInTheDocument();

    await userEvent.click(canvas.getByRole("button", { name: "Keep linked" }));
    await expect(await confirmButton(canvas)).toBeEnabled();
    await expect(writes).toEqual([]);

    await userEvent.click(canvas.getByRole("button", { name: "Unlink" }));
    await userEvent.click(canvas.getByTestId("alignment-unlink-confirm"));
    await waitFor(() => expect(args.onClose).toHaveBeenCalled());
    await expect(writes).toEqual(["unlink"]);
    await expect(canvas.getByTestId("behind")).toHaveTextContent("not linked");
  },
};

export const UnlinkWithoutSyncPointsDoesNotMentionThem: Story = {
  beforeEach({ msw }) {
    msw.use(
      ...linkHandlers({ ...ONE_FILE, link: { ...LINK, user_anchors: 0 } }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Unlink" }),
    );

    await expect(
      canvas.getByText(
        "Your ebook and audiobook will keep separate places again.",
      ),
    ).toBeInTheDocument();
    await expect(canvas.queryByText(/sync point/)).toBeNull();
  },
};

export const UnlinkFailureKeepsTheLink: Story = {
  beforeEach({ msw }) {
    msw.use(
      failing("delete", LINK_ROUTE, 500),
      ...linkHandlers({ ...ONE_FILE, link: LINK }),
    );
  },
  play: async ({ args, canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Unlink" }),
    );
    await userEvent.click(canvas.getByTestId("alignment-unlink-confirm"));

    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "failed with 500",
    );
    await expect(args.onClose).not.toHaveBeenCalled();
    await expect(canvas.getByTestId("behind")).toHaveTextContent(
      "linked, follow true",
    );
  },
};

export const OnAPhoneNothingScrollsSideways: Story = {
  ...atWidth(390),
  beforeEach({ msw }) {
    msw.use(
      ...linkHandlers({
        ...THREE_FILES,
        link: { ...LINK, mode: "narrations", primary_book_file_id: 21 },
      }),
    );
  },
  play: async ({ canvas }) => {
    await confirmButton(canvas);

    const panel = canvas
      .getByTestId("alignment-modal")
      .querySelector<HTMLElement>(".link-modal");
    if (!panel) throw new Error("no dialog panel");
    await expect(panel.scrollWidth).toBeLessThanOrEqual(panel.clientWidth);
    for (const button of within(panel).getAllByRole("button")) {
      await expect(button.offsetHeight).toBeGreaterThanOrEqual(44);
    }
  },
};
