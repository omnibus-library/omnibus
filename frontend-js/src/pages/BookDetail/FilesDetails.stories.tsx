import type { Meta, StoryObj } from "@storybook/react-vite";
import { HttpResponse, http } from "msw";
import { useLocation } from "react-router";
import { expect, fn, waitFor, within } from "storybook/test";
import { toBookDetail } from "../../api";
import {
  getGetAlignmentMockHandler200,
  getGetProgressMockHandler200,
} from "../../api/generated/omnibus.msw";
import { ToastProvider } from "../../components/Toast/Toast";
import { nowSecs } from "../../format";
import {
  failing,
  followHandlers,
  physicalHandlers,
} from "../../testing/handlers";
import {
  aWireAbridgedStatus,
  aWireOmnisyncPair,
  aWireOmnisyncRequest,
  aWireOmnisyncStatus,
  aWireReadyStatus,
  type OmnisyncWrite,
  omnisyncHandlers,
} from "../../testing/omnisyncHandlers";
import { requestFake } from "../../testing/requestHandlers";
import {
  aWireAlignment,
  aWireAudiobook,
  aWireBook,
  aWireCopy,
  aWireFile,
  aWirePosition,
  aWireProgress,
  aWireWishlist,
  WIRE_ADA,
} from "../../testing/wire";
import { FilesDetails } from "./FilesDetails";
import "./BookDetail.css";
import "./BookPage.css";

const UUID = "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0";

function aBook(overrides: Parameters<typeof aWireBook>[0] = {}) {
  return toBookDetail(
    aWireBook({
      formats: ["EPUB"],
      book_files: [aWireFile()],
      publisher: "Inkwell Press",
      language: "en",
      identifiers: [{ scheme: "15", value: "9780316769488" }],
      // Local noon, so the day reads the same in every zone.
      added_at: new Date(2024, 4, 1, 12).toISOString(),
      ...overrides,
    }),
  );
}

/** The request routes in use by the story that is running. */
let requests = requestFake();

const meta = {
  title: "Pages/BookDetail/FilesDetails",
  component: FilesDetails,
  args: { book: aBook(), onOpenDialog: fn() },
  decorators: [
    (Story) => (
      <ToastProvider>
        <div className="bp-root">
          <Story />
        </div>
      </ToastProvider>
    ),
  ],
  beforeEach({ msw }) {
    requests = requestFake();
    msw.use(
      ...requests.handlers,
      ...physicalHandlers({}),
      // Off unless a story says otherwise, so the sync row's other stories read as before.
      ...omnisyncHandlers(aWireOmnisyncStatus({ can_generate: false })),
    );
  },
} satisfies Meta<typeof FilesDetails>;

export default meta;
type Story = StoryObj<typeof meta>;

/** The Details list as label and value pairs. */
const detailsOf = (canvas: ReturnType<typeof within>) =>
  [...canvas.getByTestId("details-list").querySelectorAll(":scope > div")].map(
    (row) => [
      row.querySelector("dt")?.textContent,
      row.querySelector("dd")?.textContent,
    ],
  );

export const Complete: Story = {
  play: async ({ canvas }) => {
    await expect(
      canvas.getByRole("heading", { name: "Files" }),
    ).toBeInTheDocument();
    await expect(
      canvas.getByRole("heading", { name: "Details" }),
    ).toBeInTheDocument();
    await expect(
      canvas.getByRole("group", { name: "Available formats" }),
    ).toBeInTheDocument();
    await expect(detailsOf(canvas)).toEqual([
      ["Title", "Aurora Station, Vol. 1"],
      ["Author", "Sora Inkwell"],
      ["Publisher", "Inkwell Press"],
      ["Published", "Mar 1st, 2021"],
      ["Language", "en"],
      ["ISBN-13", "9780316769488"],
      ["UUID", UUID],
      ["Added", "May 1st, 2024"],
    ]);
    await expect(
      canvas.getByRole("link", { name: "Edit metadata" }),
    ).toHaveAttribute("href", `/books/${UUID}/edit`);
    await expect(canvas.queryByText("Not set")).not.toBeInTheDocument();
  },
};

export const UnsetDetailsReadNotSetWithAdd: Story = {
  args: {
    book: aBook({
      publisher: null,
      published: "0101-01-01T00:00:00+00:00",
      language: null,
      identifiers: [],
      added_at: null,
      creators: [],
    }),
  },
  play: async ({ canvas }) => {
    await expect(detailsOf(canvas)).toEqual([
      ["Title", "Aurora Station, Vol. 1"],
      ["Publisher", "Not setAdd"],
      ["Published", "Not setAdd"],
      ["Language", "Not setAdd"],
      ["ISBN", "Not setAdd"],
      ["UUID", UUID],
    ]);
    await expect(
      canvas.getByRole("link", { name: "Add publisher" }),
    ).toHaveAttribute("href", `/books/${UUID}/edit?field=publisher`);
    await expect(
      canvas.getByRole("link", { name: "Add publication date" }),
    ).toHaveAttribute("href", `/books/${UUID}/edit?field=published`);
    await expect(
      canvas.getByRole("link", { name: "Add language" }),
    ).toHaveAttribute("href", `/books/${UUID}/edit?field=language`);
    await expect(
      canvas.getByRole("link", { name: "Add ISBN" }),
    ).toHaveAttribute("href", `/books/${UUID}/edit?field=isbn13`);
  },
};

export const SavedIsbnReplacesTheFilesOwn: Story = {
  args: {
    book: aBook({
      identifiers: [{ scheme: "02", value: "9780316259088" }],
      isbn13: "9780316259088",
      isbn10: "031625908X",
    }),
  },
  play: async ({ canvas }) => {
    const rows = detailsOf(canvas);
    await expect(rows).toContainEqual(["ISBN-13", "9780316259088"]);
    await expect(rows).toContainEqual(["ISBN-10", "031625908X"]);
    await expect(
      rows.filter(([label]) => label?.startsWith("ISBN")),
    ).toHaveLength(2);
  },
};

const READER_WITHOUT_REQUESTS = {
  ...WIRE_ADA,
  is_admin: false,
  can_start_requests: false,
  can_choose_request_versions: false,
};

export const Fileless: Story = {
  parameters: { user: READER_WITHOUT_REQUESTS },
  args: { book: aBook({ formats: [], book_files: [] }) },
  play: async ({ canvas }) => {
    await expect(
      canvas.queryByRole("group", { name: "Available formats" }),
    ).not.toBeInTheDocument();
    await expect(
      canvas.queryByRole("heading", { name: "Files" }),
    ).not.toBeInTheDocument();
    await expect(canvas.getByTestId("details-list")).toBeInTheDocument();
  },
};

export const FilelessOffersTheEbookToARequester: Story = {
  args: { book: aBook({ formats: [], book_files: [] }) },
  play: async ({ canvas }) => {
    await expect(
      canvas.getByRole("heading", { name: "Files" }),
    ).toBeInTheDocument();
    await expect(
      canvas.queryByRole("group", { name: "Available formats" }),
    ).not.toBeInTheDocument();
    await expect(canvas.getByTestId("files-ebook-slot")).toHaveTextContent(
      "EbookNot in the libraryRequest",
    );
  },
};

export const AnAudiobookOnlyBookOffersTheEbookBesideItsFiles: Story = {
  args: {
    book: toBookDetail(aWireAudiobook({ unique_identifier: UUID })),
  },
  play: async ({ canvas }) => {
    await canvas.findByTestId("format-row-m4b");

    await expect(canvas.getByTestId("files-ebook-slot")).toBeInTheDocument();
  },
};

export const NoEbookSlotWhenTheBookHoldsAPdfOrAComic: Story = {
  args: {
    book: aBook({
      formats: ["PDF"],
      book_files: [aWireFile({ id: 12, format: "PDF" })],
    }),
  },
  play: async ({ canvas }) => {
    await canvas.findByTestId("format-row-pdf");

    await expect(canvas.queryByTestId("files-ebook-slot")).toBeNull();
  },
};

export const NoEbookSlotWhenTheBookHasAnEbook: Story = {
  play: async ({ canvas }) => {
    await canvas.findByTestId("format-row-epub");

    await expect(canvas.queryByTestId("files-ebook-slot")).toBeNull();
  },
};

export const NoEbookSlotForAReaderWithoutThePermission: Story = {
  parameters: { user: READER_WITHOUT_REQUESTS },
  args: { book: toBookDetail(aWireAudiobook({ unique_identifier: UUID })) },
  play: async ({ canvas }) => {
    await canvas.findByTestId("format-row-m4b");

    await expect(canvas.queryByTestId("files-ebook-slot")).toBeNull();
  },
};

export const AnEbookOnlyBookOffersTheAudiobook: Story = {
  play: async ({ canvas }) => {
    await canvas.findByTestId("format-row-epub");

    await expect(canvas.getByTestId("files-audiobook-slot")).toHaveTextContent(
      "AudiobookNot in the libraryRequest",
    );
    await expect(canvas.queryByTestId("files-ebook-slot")).toBeNull();
  },
};

export const FilelessNamesEachRequestButtonByItsFormat: Story = {
  args: { book: aBook({ formats: [], book_files: [] }) },
  play: async ({ canvas }) => {
    await expect(
      canvas.getByRole("button", { name: "Request ebook" }),
    ).toBeInTheDocument();
    await expect(
      canvas.getByRole("button", { name: "Request audiobook" }),
    ).toBeInTheDocument();
  },
};

export const NoAudiobookSlotWhenTheBookHoldsOne: Story = {
  args: { book: toBookDetail(aWireAudiobook({ unique_identifier: UUID })) },
  play: async ({ canvas }) => {
    await canvas.findByTestId("format-row-m4b");

    await expect(canvas.queryByTestId("files-audiobook-slot")).toBeNull();
  },
};

export const NoAudiobookSlotForAReaderWithoutThePermission: Story = {
  parameters: { user: READER_WITHOUT_REQUESTS },
  play: async ({ canvas }) => {
    await canvas.findByTestId("format-row-epub");

    await expect(canvas.queryByTestId("files-audiobook-slot")).toBeNull();
  },
};

/** Where the router is, to see what a request opened. */
function Where() {
  const { pathname, search } = useLocation();
  return (
    <output data-testid="where">
      {pathname}
      {search}
    </output>
  );
}

export const RequestStartsAnEbookRequestForTheBook: Story = {
  args: { book: aBook({ formats: [], book_files: [] }) },
  decorators: [
    (Story) => (
      <>
        <Story />
        <Where />
      </>
    ),
  ],
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(canvas.getByTestId("files-request-ebook"));

    await waitFor(() =>
      expect(requests.writes).toEqual([{ kind: "start", uuid: UUID }]),
    );
    await waitFor(() =>
      expect(canvas.getByTestId("where")).toHaveTextContent(
        `/requests?book=${UUID}`,
      ),
    );
  },
};

export const RequestStartsAnAudiobookRequestForTheBook: Story = {
  decorators: [
    (Story) => (
      <>
        <Story />
        <Where />
      </>
    ),
  ],
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByTestId("files-request-audiobook"));

    await waitFor(() => expect(requests.started).toEqual(["audiobook"]));
    await waitFor(() =>
      expect(canvas.getByTestId("where")).toHaveTextContent(
        `/requests?book=${UUID}`,
      ),
    );
  },
};

export const ListsCopiesAndTheWishlistAmongTheFormats: Story = {
  args: { book: aBook({ formats: [], book_files: [] }) },
  beforeEach({ msw }) {
    msw.use(
      ...physicalHandlers({
        copies: [aWireCopy()],
        wishlist: aWireWishlist(),
      }),
    );
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByRole("heading", { name: "Physical copies" }),
    ).toBeInTheDocument();
    await expect(
      await canvas.findByTestId("physical-copy-card"),
    ).toBeInTheDocument();
    await expect(
      await canvas.findByTestId("wishlist-card"),
    ).toBeInTheDocument();
  },
};

const AUDIO = aWireFile({
  id: 21,
  format: "M4B",
  filename: "Aurora Station - Sora Inkwell.m4b",
  size_bytes: 7_864_320,
  duration_seconds: 39_840,
});

const DUAL = aBook({
  formats: ["EPUB", "M4B"],
  book_files: [aWireFile({ id: 11, format: "EPUB" }), AUDIO],
});

const ALIGNED = aWireAlignment({
  ebook: { total_chars: 1000, chapters: [] },
  audio_files: [
    {
      book_file_id: 21,
      duration_seconds: 10_800,
      chapter_starts: [],
      label: "a.m4b",
    },
  ],
  listening: { book_file_id: 21, seconds: 5400, client_updated_at: nowSecs() },
  link: {
    confirmed_at: nowSecs() - 3 * 86_400,
    stale: false,
    follow: true,
    mode: "sequence",
  },
});

export const EachFileShowsItsFilenameSizeAndDuration: Story = {
  args: { book: DUAL },
  beforeEach({ msw }) {
    msw.use(getGetAlignmentMockHandler200(ALIGNED));
  },
  play: async ({ canvas }) => {
    const ebook = within(await canvas.findByTestId("format-row-epub"));
    await expect(ebook.getByText("EPUB · 3.0 MB")).toBeInTheDocument();
    await expect(ebook.getByTestId("format-filename")).toHaveTextContent(
      "aurora-station-01.epub",
    );
    const audio = within(canvas.getByTestId("format-row-m4b"));
    await expect(
      audio.getByText("M4B · 7.5 MB · 11 h 4 m"),
    ).toBeInTheDocument();
    await expect(audio.getByTestId("format-filename")).toHaveTextContent(
      "Aurora Station - Sora Inkwell.m4b",
    );
    // The row's actions sit with it, and Export under the rows.
    await expect(ebook.getByRole("link", { name: "Read" })).toBeInTheDocument();
    await expect(
      audio.getByRole("link", { name: "Listen" }),
    ).toBeInTheDocument();
    await expect(
      canvas.getByRole("button", { name: /Export/ }),
    ).toBeInTheDocument();
  },
};

export const SyncRowOffersImmersiveForEbookPlusAudio: Story = {
  args: { book: DUAL },
  beforeEach({ msw }) {
    msw.use(getGetAlignmentMockHandler200({ ...ALIGNED, link: null }));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText("Each format keeps its own place."),
    ).toBeInTheDocument();
    await expect(
      canvas.getByRole("link", { name: "Immersive" }),
    ).toHaveAttribute("href", `/read/${UUID}`);
  },
};

export const LinkedFormatsDropTheOwnPlaceLine: Story = {
  args: { book: DUAL },
  beforeEach({ msw }) {
    msw.use(getGetAlignmentMockHandler200(ALIGNED));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText(/one spot, both formats/),
    ).toBeVisible();
    await expect(
      canvas.queryByText("Each format keeps its own place."),
    ).not.toBeInTheDocument();
  },
};

export const OneFormatHasNoSyncRow: Story = {
  play: async ({ canvas }) => {
    await canvas.findByTestId("format-row-epub");
    await expect(
      canvas.queryByText("Each format keeps its own place."),
    ).not.toBeInTheDocument();
    await expect(
      canvas.queryByRole("link", { name: "Immersive" }),
    ).not.toBeInTheDocument();
  },
};

export const CuratorActionsOpenTheirDialogs: Story = {
  play: async ({ args, canvas, userEvent }) => {
    await expect(
      canvas.getByRole("link", { name: "Edit metadata" }),
    ).toHaveAttribute("href", `/books/${UUID}/edit`);

    await userEvent.click(canvas.getByRole("button", { name: "Merge with…" }));
    await expect(args.onOpenDialog).toHaveBeenLastCalledWith("merge");

    await userEvent.click(
      canvas.getByRole("button", { name: "Delete files…" }),
    );
    await expect(args.onOpenDialog).toHaveBeenLastCalledWith("delete");
  },
};

export const DualFormatShowsTheSyncLine: Story = {
  args: { book: DUAL },
  beforeEach({ msw }) {
    msw.use(
      getGetProgressMockHandler200(
        aWireProgress(
          aWirePosition({ progress_percent: 45 }),
          aWirePosition({
            format: "audio",
            audio_position_seconds: 5400,
            progress_percent: 50,
          }),
        ),
      ),
      getGetAlignmentMockHandler200(ALIGNED),
    );
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText(
        /one spot, both formats — audio at 1h 30m · confirmed 3d ago/,
      ),
    ).toBeInTheDocument();
  },
};

export const SyncUnlinked: Story = {
  args: { book: DUAL },
  beforeEach({ msw }) {
    msw.use(getGetAlignmentMockHandler200({ ...ALIGNED, link: null }));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText(
        "⇄ positions aren't synced — each format keeps its own spot",
      ),
    ).toBeInTheDocument();
  },
};

const STALE_LINK = {
  confirmed_at: 1,
  stale: true,
  follow: true,
  mode: "sequence",
} as const;

export const SyncStale: Story = {
  args: { book: DUAL },
  beforeEach({ msw }) {
    msw.use(getGetAlignmentMockHandler200({ ...ALIGNED, link: STALE_LINK }));
  },
  play: async ({ canvas }) => {
    // One audio file: a sync point re-links it, so the line says where to press.
    await expect(
      await canvas.findByText(
        "⇄ the audiobook files changed since you linked — sync is paused · press Synced here in the reader or player to link again",
      ),
    ).toHaveAttribute("role", "status");
  },
};

export const SyncStaleMultiFile: Story = {
  args: { book: DUAL },
  beforeEach({ msw }) {
    msw.use(
      getGetAlignmentMockHandler200({
        ...ALIGNED,
        audio_files: [
          ...ALIGNED.audio_files,
          {
            book_file_id: 22,
            duration_seconds: 3_600,
            chapter_starts: [],
            label: "b.m4b",
          },
        ],
        link: STALE_LINK,
      }),
    );
  },
  play: async ({ canvas }) => {
    // Several files need the alignment confirmed, which Synced here can't do.
    await expect(
      await canvas.findByText(
        "⇄ the audiobook files changed since you linked — sync is paused",
      ),
    ).toHaveAttribute("role", "status");
  },
};

const followWrites: { enabled: boolean }[] = [];
const followReads = { count: 0 };

export const SyncFollowSwitch: Story = {
  args: { book: DUAL },
  beforeEach({ msw }) {
    followWrites.length = 0;
    followReads.count = 0;
    msw.use(...followHandlers(ALIGNED, followWrites, followReads));
  },
  play: async ({ canvas, userEvent }) => {
    const toggle = await canvas.findByRole("switch", {
      name: "Follow the other format",
    });
    await expect(toggle).toHaveAttribute("aria-checked", "true");
    await expect(toggle).toHaveTextContent("following");

    await userEvent.click(toggle);

    await waitFor(() => expect(followWrites).toEqual([{ enabled: false }]));
    await waitFor(() =>
      expect(toggle).toHaveAttribute("aria-checked", "false"),
    );
    await expect(toggle).toHaveTextContent("not following");

    // And it holds once the page has asked the server again.
    await waitFor(() => expect(followReads.count).toBe(2));
    await expect(toggle).toHaveTextContent("not following");
  },
};

export const SyncFollowFails: Story = {
  args: { book: DUAL },
  beforeEach({ msw }) {
    msw.use(
      http.post(
        "/api/books/:uuid/cross-format-follow",
        () => new HttpResponse("link not confirmed", { status: 409 }),
      ),
      getGetAlignmentMockHandler200(ALIGNED),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("switch", { name: "Follow the other format" }),
    );

    await expect(
      await canvas.findByText("link not confirmed"),
    ).toBeInTheDocument();
    await expect(canvas.getByRole("switch")).toHaveAttribute(
      "aria-checked",
      "true",
    );
  },
};

export const SyncLoadFails: Story = {
  args: { book: DUAL },
  beforeEach({ msw }) {
    msw.use(failing("get", "/api/books/:uuid/alignment", 500));
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText("couldn't load the sync status"),
    ).toBeInTheDocument();
    await expect(canvas.getByRole("button", { name: "Retry" })).toBeEnabled();
  },
};

export const ExportTriggerOnlyForABookWithAFileToSend: Story = {
  play: async ({ canvas }) => {
    await expect(
      canvas.getByRole("button", { name: /Export/ }),
    ).toBeInTheDocument();
  },
};

export const ComicOnlyBookHasNothingToExport: Story = {
  args: {
    book: aBook({
      formats: ["CBZ"],
      book_files: [aWireFile({ id: 31, format: "CBZ" })],
    }),
  },
  play: async ({ canvas }) => {
    await expect(canvas.getByTestId("edit-metadata")).toBeInTheDocument();
    await expect(
      canvas.queryByRole("button", { name: /Export/ }),
    ).not.toBeInTheDocument();
  },
};

// The word-by-word match: its status line, and an admin's Generate, Cancel, Regenerate and Remove.

const omnisyncWrites: OmnisyncWrite[] = [];
const READY = aWireReadyStatus();

/** The dual-format book, linked, with the Omnisync status a story names. */
const withOmnisync =
  (status: Parameters<typeof omnisyncHandlers>[0]): Story["beforeEach"] =>
  ({ msw }) => {
    omnisyncWrites.length = 0;
    msw.use(
      getGetAlignmentMockHandler200(ALIGNED),
      ...omnisyncHandlers(status, { writes: omnisyncWrites }),
    );
  };

const omnisyncRow = (canvas: ReturnType<typeof within>) =>
  canvas.findByTestId("omnisync-row");

export const OmnisyncReadyNamesThePairWithAllFiles: Story = {
  args: { book: DUAL },
  beforeEach: withOmnisync(aWireReadyStatus()),
  play: async ({ canvas }) => {
    const row = within(await omnisyncRow(canvas));
    await expect(
      row.getByText("Matched word by word · Book.epub with all files"),
    ).toBeVisible();
    await expect(row.getByTestId("omnisync-regenerate")).toHaveTextContent(
      "Regenerate",
    );
    await expect(row.getByTestId("omnisync-remove")).toBeVisible();
    await expect(row.queryByTestId("omnisync-generate")).toBeNull();
  },
};

export const OmnisyncReadyNamesTheOneFile: Story = {
  args: { book: DUAL },
  beforeEach: withOmnisync(
    aWireReadyStatus(
      aWireOmnisyncPair({
        audio: { file: 21 },
        audio_label: "Part 1.m4b",
        audio_file_count: 1,
      }),
    ),
  ),
  play: async ({ canvas }) => {
    await expect(await omnisyncRow(canvas)).toHaveTextContent(
      "Matched word by word · Book.epub with Part 1.m4b",
    );
  },
};

export const OmnisyncAbridgedSaysSoWithItsShare: Story = {
  args: { book: DUAL },
  beforeEach: withOmnisync(aWireAbridgedStatus()),
  play: async ({ canvas }) => {
    const row = within(await omnisyncRow(canvas));
    await expect(
      row.getByText(
        "Matched, abridged · 64% of the text · Book.epub with all files",
      ),
    ).toBeVisible();
    await expect(row.getByTestId("omnisync-regenerate")).toBeVisible();
    await expect(row.getByTestId("omnisync-remove")).toBeVisible();
  },
};

export const OmnisyncWaitingSaysHowManyAhead: Story = {
  args: { book: DUAL },
  beforeEach: withOmnisync(
    aWireOmnisyncStatus({
      state: "queued",
      request: aWireOmnisyncRequest("queued", { queue_position: 2 }),
    }),
  ),
  play: async ({ canvas }) => {
    const row = within(await omnisyncRow(canvas));
    await expect(row.getByText("Waiting to match · 2 ahead")).toBeVisible();
    // A second ask would answer with this one, so only Cancel is offered.
    await expect(row.queryByTestId("omnisync-generate")).toBeNull();
    await expect(row.queryByTestId("omnisync-remove")).toBeNull();
    await expect(row.getByTestId("omnisync-cancel")).toBeVisible();
  },
};

export const OmnisyncMatchingShowsItsPercent: Story = {
  args: { book: DUAL },
  beforeEach: withOmnisync(
    aWireOmnisyncStatus({
      state: "running",
      request: aWireOmnisyncRequest("running", { progress: 0.38 }),
    }),
  ),
  play: async ({ canvas }) => {
    const row = within(await omnisyncRow(canvas));
    await expect(row.getByText("Matching · 38%")).toBeVisible();
    await expect(row.getByTestId("omnisync-progress")).toHaveValue(0.38);
    await expect(row.getByTestId("omnisync-cancel")).toBeVisible();
  },
};

export const OmnisyncOutOfDate: Story = {
  args: { book: DUAL },
  beforeEach: withOmnisync({
    ...READY,
    state: "stale",
    map: READY.map && { ...READY.map, stale: true },
  }),
  play: async ({ canvas }) => {
    await expect(await omnisyncRow(canvas)).toHaveTextContent(
      "Out of date · a file changed after Book.epub with all files was matched",
    );
  },
};

export const OmnisyncFailedSaysWhy: Story = {
  args: { book: DUAL },
  beforeEach: withOmnisync(
    aWireOmnisyncStatus({
      state: "failed",
      request: aWireOmnisyncRequest("failed", {
        reason: "only 72% of the text lined up",
        coverage: 0.72,
      }),
    }),
  ),
  play: async ({ canvas }) => {
    const row = within(await omnisyncRow(canvas));
    await expect(
      row.getByText("Couldn’t match · only 72% of the text lined up"),
    ).toBeVisible();
    // Nothing is in use, so it is Generate again rather than Regenerate.
    await expect(row.getByTestId("omnisync-generate")).toBeVisible();
  },
};

export const OmnisyncFailedRegenerationKeepsTheMap: Story = {
  args: { book: DUAL },
  beforeEach: withOmnisync({
    ...aWireReadyStatus(),
    request: aWireOmnisyncRequest("failed", {
      reason: "matching took longer than its time limit",
    }),
  }),
  play: async ({ canvas }) => {
    const row = within(await omnisyncRow(canvas));
    await expect(
      row.getByText("Matched word by word · Book.epub with all files"),
    ).toBeVisible();
    await expect(
      row.getByText(
        "Couldn’t regenerate · matching took longer than its time limit",
      ),
    ).toBeVisible();
  },
};

export const OmnisyncLanguageNotSupported: Story = {
  args: { book: DUAL },
  beforeEach: withOmnisync(
    aWireOmnisyncStatus({
      state: "unsupported_language",
      can_generate: false,
    }),
  ),
  play: async ({ canvas }) => {
    const row = within(await omnisyncRow(canvas));
    await expect(
      row.getByText("Language not supported yet · English only for now"),
    ).toBeVisible();
    await expect(row.queryByRole("button")).toBeNull();
  },
};

export const OmnisyncNeverMatchedSaysNothingToAReader: Story = {
  args: { book: DUAL },
  parameters: { user: READER_WITHOUT_REQUESTS },
  beforeEach: withOmnisync(aWireOmnisyncStatus()),
  play: async ({ canvas }) => {
    await canvas.findByText(/one spot, both formats/);
    await expect(canvas.queryByTestId("omnisync-row")).toBeNull();
  },
};

export const OmnisyncNeverMatchedOffersAnAdminGenerate: Story = {
  args: { book: DUAL },
  beforeEach: withOmnisync(aWireOmnisyncStatus()),
  play: async ({ canvas }) => {
    const row = within(await omnisyncRow(canvas));
    await expect(row.getByText("Not matched word by word yet.")).toBeVisible();
    await expect(row.getByTestId("omnisync-generate")).toHaveTextContent(
      "Generate Omnisync Map",
    );
    await expect(row.queryByTestId("omnisync-remove")).toBeNull();
  },
};

export const OmnisyncGenerateQueuesThePickedPair: Story = {
  args: { book: DUAL },
  beforeEach: withOmnisync(aWireOmnisyncStatus()),
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByTestId("omnisync-generate"));
    const dialog = within(
      await canvas.findByRole("dialog", { name: "Generate Omnisync map" }),
    );
    await userEvent.click(await dialog.findByLabelText(/^Book\.epub/));
    await userEvent.click(dialog.getByLabelText(/^All files, played in order/));
    await userEvent.click(dialog.getByRole("button", { name: "Generate" }));

    await waitFor(() =>
      expect(omnisyncWrites).toEqual([
        {
          kind: "generate",
          body: { ebook_file_id: 11, audio: { all: true } },
        },
      ]),
    );
    await expect(
      await canvas.findByText("Waiting to match · next up"),
    ).toBeVisible();
    await expect(
      canvas.queryByRole("dialog", { name: "Generate Omnisync map" }),
    ).toBeNull();
  },
};

export const OmnisyncRegenerateOpensTheDialog: Story = {
  args: { book: DUAL },
  beforeEach: withOmnisync(aWireReadyStatus()),
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByTestId("omnisync-regenerate"));
    await expect(
      await canvas.findByRole("dialog", { name: "Regenerate Omnisync map" }),
    ).toBeVisible();
  },
};

export const OmnisyncCancelStopsTheMatchAndKeepsTheMap: Story = {
  args: { book: DUAL },
  beforeEach: withOmnisync({
    ...aWireReadyStatus(),
    state: "running",
    request: aWireOmnisyncRequest("running", { progress: 0.5 }),
  }),
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByTestId("omnisync-cancel"));
    const dialog = await canvas.findByTestId("omnisync-cancel-dialog");
    await expect(dialog).toHaveTextContent("Stop matching this book?");
    // Not "Cancel" beside "Stop matching", which would read as the same thing.
    await expect(
      within(dialog).getByTestId("omnisync-cancel-dialog-cancel"),
    ).toHaveTextContent(/^Keep matching$/);
    await expect(omnisyncWrites).toEqual([]);

    await userEvent.click(
      within(dialog).getByTestId("omnisync-cancel-dialog-confirm"),
    );

    await waitFor(() => expect(omnisyncWrites).toEqual([{ kind: "cancel" }]));
    const row = within(await omnisyncRow(canvas));
    await expect(
      await row.findByText("Matched word by word · Book.epub with all files"),
    ).toBeVisible();
    await waitFor(() => expect(row.queryByText(/^Matching/)).toBeNull());
    await expect(row.getByTestId("omnisync-regenerate")).toBeVisible();
  },
};

export const OmnisyncRemoveConfirmsThenSends: Story = {
  args: { book: DUAL },
  beforeEach: withOmnisync(aWireReadyStatus()),
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByTestId("omnisync-remove"));
    const dialog = await canvas.findByTestId("omnisync-remove-dialog");
    await expect(dialog).toHaveTextContent("Remove the Omnisync map?");
    await expect(
      within(dialog).getByTestId("omnisync-remove-dialog-cancel"),
    ).toHaveTextContent(/^Cancel$/);
    await expect(omnisyncWrites).toEqual([]);

    await userEvent.click(
      within(dialog).getByTestId("omnisync-remove-dialog-confirm"),
    );

    await waitFor(() => expect(omnisyncWrites).toEqual([{ kind: "remove" }]));
    await expect(
      await canvas.findByText("Not matched word by word yet."),
    ).toBeVisible();
    // It closes once both reads are back, which under load can trail the line.
    await waitFor(() =>
      expect(canvas.queryByTestId("omnisync-remove-dialog")).toBeNull(),
    );
  },
};

export const OmnisyncARefusedRemoveSaysWhy: Story = {
  args: { book: DUAL },
  beforeEach({ msw }) {
    msw.use(
      // First, so it answers before the fake's own delete.
      failing("delete", "/api/books/:uuid/omnisync", 500),
      getGetAlignmentMockHandler200(ALIGNED),
      ...omnisyncHandlers(aWireReadyStatus()),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByTestId("omnisync-remove"));
    await userEvent.click(
      await canvas.findByTestId("omnisync-remove-dialog-confirm"),
    );
    await expect(
      await canvas.findByTestId("omnisync-remove-error"),
    ).toHaveTextContent("Couldn’t remove it: failed with 500");
    await expect(
      canvas.getByText("Matched word by word · Book.epub with all files"),
    ).toBeVisible();
  },
};

export const OmnisyncNoControlsForAReader: Story = {
  args: { book: DUAL },
  parameters: { user: READER_WITHOUT_REQUESTS },
  beforeEach: withOmnisync(aWireReadyStatus()),
  play: async ({ canvas }) => {
    const row = within(await omnisyncRow(canvas));
    // The reader still sees which pair is matched, without the admin's buttons.
    await expect(
      row.getByText("Matched word by word · Book.epub with all files"),
    ).toBeVisible();
    await expect(row.queryByRole("button")).toBeNull();
  },
};

export const OmnisyncNoControlsWhileOff: Story = {
  args: { book: DUAL },
  // Off: the server answers `can_generate: false`, and finished maps stay in use.
  beforeEach: withOmnisync({ ...aWireReadyStatus(), can_generate: false }),
  play: async ({ canvas }) => {
    const row = within(await omnisyncRow(canvas));
    await expect(row.getByText(/Matched word by word/)).toBeVisible();
    await expect(row.queryByRole("button")).toBeNull();
  },
};

export const OmnisyncNoControlsWhileTheModelInstalls: Story = {
  args: { book: DUAL },
  // On but still downloading its model: `can_generate` stays false until it is installed.
  beforeEach: withOmnisync(aWireOmnisyncStatus({ can_generate: false })),
  play: async ({ canvas }) => {
    await canvas.findByText(/one spot, both formats/);
    await expect(canvas.queryByTestId("omnisync-generate")).toBeNull();
    await expect(canvas.queryByTestId("omnisync-row")).toBeNull();
  },
};

export const OmnisyncAnUnreadableStatusOffersAnAdminRetry: Story = {
  args: { book: DUAL },
  beforeEach({ msw }) {
    msw.use(
      getGetAlignmentMockHandler200(ALIGNED),
      failing("get", "/api/books/:uuid/omnisync", 500),
    );
  },
  play: async ({ canvas }) => {
    await expect(
      await canvas.findByText("Couldn’t read the word-by-word match"),
    ).toBeVisible();
    await expect(canvas.getByTestId("omnisync-retry")).toBeEnabled();
  },
};
