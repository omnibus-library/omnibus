import type { Meta, StoryObj } from "@storybook/react-vite";
import { expect, fn, waitFor, within } from "storybook/test";
import type { BookUuid } from "../../api";
import { failing, hanging } from "../../testing/handlers";
import {
  aWireOmnisyncChoices,
  aWireOmnisyncPair,
  aWireOmnisyncStatus,
  type OmnisyncWrite,
  omnisyncHandlers,
} from "../../testing/omnisyncHandlers";
import { OmnisyncGenerateDialog } from "./OmnisyncGenerateDialog";
import "./BookDetail.css";
import "./BookPage.css";
import "./FilesDetails.css";

const UUID = "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0" as BookUuid;
const CHOICES = "/api/books/:uuid/omnisync/choices";

const writes: OmnisyncWrite[] = [];

const withChoices =
  (choices: ReturnType<typeof aWireOmnisyncChoices>): Story["beforeEach"] =>
  ({ msw }) => {
    msw.use(...omnisyncHandlers(aWireOmnisyncStatus(), { choices, writes }));
  };

const meta = {
  title: "Pages/BookDetail/OmnisyncGenerateDialog",
  component: OmnisyncGenerateDialog,
  args: { uuid: UUID, mode: "generate", onClose: fn() },
  decorators: [
    (Story) => (
      <div className="bp-root">
        <Story />
      </div>
    ),
  ],
  beforeEach({ msw }) {
    writes.length = 0;
    msw.use(...omnisyncHandlers(aWireOmnisyncStatus(), { writes }));
  },
} satisfies Meta<typeof OmnisyncGenerateDialog>;

export default meta;
type Story = StoryObj<typeof meta>;

const dialogOf = async (canvas: ReturnType<typeof within>, name: string) =>
  within(await canvas.findByRole("dialog", { name }));

export const GenerateIsDisabledUntilOneOfEachIsPicked: Story = {
  play: async ({ canvas, userEvent }) => {
    const dialog = await dialogOf(canvas, "Generate Omnisync map");
    const ebook = await dialog.findByLabelText(/^Book\.epub/);
    const generate = dialog.getByRole("button", { name: "Generate" });
    await expect(ebook).not.toBeChecked();
    for (const radio of dialog.getAllByRole("radio"))
      await expect(radio).not.toBeChecked();
    await expect(generate).toBeDisabled();

    await userEvent.click(ebook);
    await expect(generate).toBeDisabled();

    await userEvent.click(dialog.getByLabelText(/^Part 2\.m4b/));
    await expect(generate).toBeEnabled();
  },
};

export const OnlyTheAudioPickedLeavesGenerateDisabled: Story = {
  play: async ({ canvas, userEvent }) => {
    const dialog = await dialogOf(canvas, "Generate Omnisync map");
    await userEvent.click(await dialog.findByLabelText(/^Part 1\.m4b/));
    await expect(
      dialog.getByRole("button", { name: "Generate" }),
    ).toBeDisabled();
  },
};

export const ListsTheFilesWithSizesDurationsAndTheCost: Story = {
  play: async ({ canvas }) => {
    const dialog = await dialogOf(canvas, "Generate Omnisync map");
    await expect(
      dialog.getByText("Pick the ebook and the audio to match word by word."),
    ).toBeVisible();
    const rows = (group: HTMLElement) =>
      within(group)
        .getAllByRole("radio")
        .map((r) =>
          Array.from(r.closest("label")?.querySelectorAll("span") ?? []).map(
            (span) => span.textContent,
          ),
        );
    const ebooks = await dialog.findByRole("group", { name: "Ebook" });
    await waitFor(() =>
      expect(rows(ebooks)).toEqual([
        ["Book.epub", "312.0 KB"],
        ["Book (2nd ed).epub", "340.0 KB"],
      ]),
    );
    await expect(
      rows(dialog.getByRole("group", { name: "Audiobook" })),
    ).toEqual([
      ["All files, played in order", "3 files · 11 h 2 m"],
      ["Part 1.m4b", "4 h"],
      ["Part 2.m4b", "3 h 31 m"],
      ["Part 3.m4b", "3 h 31 m"],
    ]);
    await expect(dialog.getByTestId("omnisync-cost")).toHaveTextContent(
      "Matching can take an hour or more on a small server. One book is matched at a time.",
    );
  },
};

export const PickingAnEpubAndAllFilesSendsThatPair: Story = {
  play: async ({ args, canvas, userEvent }) => {
    const dialog = await dialogOf(canvas, "Generate Omnisync map");
    await userEvent.click(await dialog.findByLabelText(/^Book \(2nd ed\)/));
    await userEvent.click(dialog.getByLabelText(/^All files, played in order/));
    await userEvent.click(dialog.getByRole("button", { name: "Generate" }));

    await waitFor(() =>
      expect(writes).toEqual([
        {
          kind: "generate",
          body: { ebook_file_id: 12, audio: { all: true } },
        },
      ]),
    );
    await waitFor(() => expect(args.onClose).toHaveBeenCalled());
  },
};

export const PickingOneAudioFileSendsItsId: Story = {
  play: async ({ canvas, userEvent }) => {
    const dialog = await dialogOf(canvas, "Generate Omnisync map");
    await userEvent.click(await dialog.findByLabelText(/^Book\.epub/));
    await userEvent.click(dialog.getByLabelText(/^Part 3\.m4b/));
    await userEvent.click(dialog.getByRole("button", { name: "Generate" }));

    await waitFor(() =>
      expect(writes).toEqual([
        {
          kind: "generate",
          body: { ebook_file_id: 11, audio: { file: 23 } },
        },
      ]),
    );
  },
};

export const AOneFileBookHasNoAllFilesChoice: Story = {
  beforeEach: withChoices(
    aWireOmnisyncChoices({
      audio: [
        {
          source: { file: 21 },
          label: "Book.m4b",
          file_count: 1,
          duration_seconds: 36_000,
        },
      ],
    }),
  ),
  play: async ({ canvas }) => {
    const dialog = await dialogOf(canvas, "Generate Omnisync map");
    await expect(await dialog.findByLabelText(/^Book\.m4b/)).toBeVisible();
    await expect(dialog.queryByLabelText(/^All files/)).toBeNull();
  },
};

export const RegenerateOpensWithTheCurrentPair: Story = {
  args: { mode: "regenerate" },
  beforeEach: withChoices(
    aWireOmnisyncChoices({
      current: aWireOmnisyncPair({
        ebook_file_id: 12,
        ebook_label: "Book (2nd ed).epub",
        audio: { file: 22 },
        audio_label: "Part 2.m4b",
        audio_file_count: 1,
      }),
    }),
  ),
  play: async ({ canvas }) => {
    const dialog = await dialogOf(canvas, "Regenerate Omnisync map");
    await expect(
      await dialog.findByLabelText(/^Book \(2nd ed\)/),
    ).toBeChecked();
    await expect(dialog.getByLabelText(/^Part 2\.m4b/)).toBeChecked();
    await expect(dialog.getByLabelText(/^Book\.epub/)).not.toBeChecked();
    await expect(
      dialog.getByRole("button", { name: "Generate" }),
    ).toBeEnabled();
  },
};

export const ARefusedGenerateStaysOpenAndSaysWhy: Story = {
  beforeEach({ msw }) {
    msw.use(failing("post", "/api/books/:uuid/omnisync", 409));
  },
  play: async ({ args, canvas, userEvent }) => {
    const dialog = await dialogOf(canvas, "Generate Omnisync map");
    await userEvent.click(await dialog.findByLabelText(/^Book\.epub/));
    await userEvent.click(dialog.getByLabelText(/^Part 1\.m4b/));
    await userEvent.click(dialog.getByRole("button", { name: "Generate" }));

    await expect(await dialog.findByTestId("omnisync-error")).toHaveTextContent(
      "Couldn’t start it: failed with 409",
    );
    await expect(args.onClose).not.toHaveBeenCalled();
  },
};

export const WaitsForTheChoicesBeforeListingAny: Story = {
  beforeEach({ msw }) {
    msw.use(hanging(CHOICES));
  },
  play: async ({ canvas }) => {
    const dialog = await dialogOf(canvas, "Generate Omnisync map");
    await expect(
      await dialog.findByTestId("omnisync-choices-loading"),
    ).toBeInTheDocument();
    await expect(dialog.queryByRole("radio")).toBeNull();
  },
};

export const UnreadableChoicesOfferARetry: Story = {
  beforeEach({ msw }) {
    msw.use(failing("get", CHOICES, 500));
  },
  play: async ({ canvas }) => {
    const dialog = await dialogOf(canvas, "Generate Omnisync map");
    await expect(
      await dialog.findByText(
        "Couldn’t read the book’s files: failed with 500",
      ),
    ).toBeVisible();
    await expect(
      dialog.getByRole("button", { name: "Try again" }),
    ).toBeEnabled();
  },
};

export const CancelCloses: Story = {
  play: async ({ args, canvas, userEvent }) => {
    const dialog = await dialogOf(canvas, "Generate Omnisync map");
    await userEvent.click(
      await dialog.findByRole("button", { name: "Cancel" }),
    );
    await expect(args.onClose).toHaveBeenCalled();
    await expect(writes).toEqual([]);
  },
};
