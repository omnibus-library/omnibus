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
  hanging,
  physicalHandlers,
} from "../../testing/handlers";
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
    msw.use(...requests.handlers, ...physicalHandlers({}));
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
    await expect(canvas.getByTestId("sync-link-open")).toHaveTextContent(
      "Link formats",
    );
  },
};

export const SyncLinkFormatsOpensPositionSync: Story = {
  args: { book: DUAL },
  beforeEach({ msw }) {
    msw.use(getGetAlignmentMockHandler200({ ...ALIGNED, link: null }));
  },
  play: async ({ args, canvas, userEvent }) => {
    await userEvent.click(
      await canvas.findByRole("button", { name: "Link formats" }),
    );

    await expect(args.onOpenDialog).toHaveBeenLastCalledWith("link");
  },
};

export const SyncLoadingOffersNoButton: Story = {
  args: { book: DUAL },
  beforeEach({ msw }) {
    msw.use(hanging("/api/books/:uuid/alignment"));
  },
  play: async ({ canvas }) => {
    const row = within(await canvas.findByTestId("sync-link-row"));
    await expect(row.queryByRole("button")).toBeNull();
    await expect(row.queryByText(/aren't synced/)).toBeNull();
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
    await expect(
      await canvas.findByText(
        "⇄ the audiobook files changed since you linked — sync is paused",
      ),
    ).toHaveAttribute("role", "status");
    await expect(
      canvas.getByRole("button", { name: "Review link" }),
    ).toBeInTheDocument();
    await expect(canvas.queryByRole("switch")).toBeNull();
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
    await expect(
      canvas.getByRole("button", { name: "Manage link" }),
    ).toBeInTheDocument();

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
    await expect(canvas.queryByRole("button", { name: /link/i })).toBeNull();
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
