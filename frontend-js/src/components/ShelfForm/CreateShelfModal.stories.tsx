import type { Meta, StoryObj } from "@storybook/react-vite";
import { expect, fn, waitFor } from "storybook/test";
import type { CreateShelfRequest } from "../../api/generated/schemas";
import {
  createShelfHandler,
  hanging,
  libraryHandler,
  previewHandler,
} from "../../testing/handlers";
import { aWireLibrary, aWireRulePreview, uuidOf } from "../../testing/wire";
import { CreateShelfModal } from "./CreateShelfModal";
import { BLANK_DRAFT } from "./rules";

const sent: CreateShelfRequest[] = [];

const meta = {
  title: "Components/CreateShelfModal",
  component: CreateShelfModal,
  args: { onClose: fn(), onCreated: fn() },
  beforeEach({ msw }) {
    sent.length = 0;
    msw.use(
      createShelfHandler(sent),
      previewHandler([], aWireRulePreview()),
      libraryHandler(aWireLibrary(4), 100),
    );
  },
} satisfies Meta<typeof CreateShelfModal>;

export default meta;
type Story = StoryObj<typeof meta>;

export const CreateSmart: Story = {
  play: async ({ args, canvas, userEvent }) => {
    await expect(canvas.getByRole("button", { name: "Smart" })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
    await userEvent.type(
      canvas.getByRole("textbox", { name: "Shelf name" }),
      "Cosy reads",
    );
    await userEvent.type(
      canvas.getByRole("textbox", { name: "Condition value" }),
      "Fantasy",
    );
    await expect(
      await canvas.findByTestId("rule-preview-count"),
    ).toHaveTextContent("2 of 10 match");
    await expect(
      canvas.getByRole("checkbox", {
        name: "Favorite: show it on my Library row",
      }),
    ).toBeChecked();

    await userEvent.click(canvas.getByRole("button", { name: "Create" }));

    await waitFor(() => expect(args.onCreated).toHaveBeenCalledOnce());
    await expect(sent).toEqual([
      {
        kind: "smart",
        name: "Cosy reads",
        visibility: "private",
        favorite: true,
        match_mode: "all",
        rules: [{ field: "tag", op: "is", value: "Fantasy" }],
        book_uuids: [],
        favorite: true,
      },
    ]);
  },
};

export const Prefilled: Story = {
  args: {
    initial: {
      name: "Brandon Sanderson · EPUB",
      matchMode: "all",
      drafts: [
        {
          ...BLANK_DRAFT,
          field: "author",
          op: "is",
          value: "Brandon Sanderson",
        },
        { ...BLANK_DRAFT, field: "format", op: "includes", value: "epub" },
      ],
      note: "From your filters: Author, Format carried.",
    },
  },
  play: async ({ args, canvas, userEvent }) => {
    await expect(
      canvas.getByRole("textbox", { name: "Shelf name" }),
    ).toHaveValue("Brandon Sanderson · EPUB");
    await expect(canvas.getByRole("combobox", { name: "Match" })).toHaveValue(
      "all",
    );
    await expect(
      canvas.getAllByRole("combobox", { name: "Condition field" }),
    ).toHaveLength(2);
    const [author, format] = canvas.getAllByRole("textbox", {
      name: "Condition value",
    });
    await expect(author).toHaveValue("Brandon Sanderson");
    await expect(format).toHaveValue("epub");
    await expect(
      canvas.getByText("From your filters: Author, Format carried."),
    ).toBeVisible();

    await userEvent.click(canvas.getByRole("button", { name: "Create" }));

    await waitFor(() => expect(args.onCreated).toHaveBeenCalledOnce());
    await expect(sent).toEqual([
      {
        kind: "smart",
        name: "Brandon Sanderson · EPUB",
        visibility: "private",
        favorite: true,
        match_mode: "all",
        rules: [
          { field: "author", op: "is", value: "Brandon Sanderson" },
          { field: "format", op: "includes", value: "epub" },
        ],
        book_uuids: [],
        favorite: true,
      },
    ]);
  },
};

export const CreateHandPicked: Story = {
  play: async ({ args, canvas, userEvent }) => {
    await userEvent.click(canvas.getByRole("button", { name: "Hand-picked" }));
    await userEvent.type(
      canvas.getByRole("textbox", { name: "Shelf name" }),
      "Mine",
    );
    await userEvent.click(canvas.getByRole("button", { name: "Public" }));
    await userEvent.click(
      await canvas.findByTestId(`picker-tile-${uuidOf(1)}`),
    );
    await userEvent.click(canvas.getByTestId(`picker-tile-${uuidOf(3)}`));
    await userEvent.click(
      canvas.getByRole("checkbox", {
        name: "Favorite: show it on my Library row",
      }),
    );

    await userEvent.click(canvas.getByRole("button", { name: "Create · 2" }));

    await waitFor(() => expect(args.onCreated).toHaveBeenCalledOnce());
    await expect(sent).toEqual([
      {
        kind: "manual",
        name: "Mine",
        visibility: "public",
        favorite: false,
        match_mode: null,
        rules: [],
        book_uuids: [uuidOf(1), uuidOf(3)],
        favorite: true,
      },
    ]);
  },
};

export const CreateConflict: Story = {
  beforeEach({ msw }) {
    msw.use(
      createShelfHandler([], {
        refuse: "You already have a shelf called “Cosy reads”.",
      }),
    );
  },
  play: async ({ args, canvas, userEvent }) => {
    await userEvent.type(
      canvas.getByRole("textbox", { name: "Shelf name" }),
      "Cosy reads",
    );

    await userEvent.click(canvas.getByRole("button", { name: "Create" }));

    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "You already have a shelf called “Cosy reads”.",
    );
    await expect(args.onCreated).not.toHaveBeenCalled();
    await expect(canvas.getByRole("button", { name: "Create" })).toBeEnabled();
  },
};

export const FocusesTheDialogAndClosesOnEscape: Story = {
  play: async ({ args, canvas, userEvent }) => {
    await waitFor(() =>
      expect(canvas.getByRole("dialog", { name: "New shelf" })).toHaveFocus(),
    );

    await userEvent.keyboard("{Escape}");

    await expect(args.onClose).toHaveBeenCalledOnce();
  },
};

export const Cancel: Story = {
  play: async ({ args, canvas, userEvent }) => {
    await userEvent.click(canvas.getByRole("button", { name: "Cancel" }));

    await expect(args.onClose).toHaveBeenCalledOnce();
    await expect(sent).toEqual([]);
  },
};

export const CancelDisabledWhileCreating: Story = {
  beforeEach({ msw }) {
    msw.use(hanging("/api/shelves", "post"));
  },
  play: async ({ args, canvas, userEvent }) => {
    await userEvent.type(
      canvas.getByRole("textbox", { name: "Shelf name" }),
      "Cosy reads",
    );

    await userEvent.click(canvas.getByRole("button", { name: "Create" }));

    await expect(
      await canvas.findByRole("button", { name: "Creating…" }),
    ).toBeDisabled();
    const cancel = canvas.getByRole("button", { name: "Cancel" });
    await expect(cancel).toBeDisabled();
    await userEvent.click(cancel);
    await expect(args.onClose).not.toHaveBeenCalled();
  },
};
