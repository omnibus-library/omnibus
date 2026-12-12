import type { Meta, StoryObj } from "@storybook/react-vite";
import { delay, HttpResponse, http } from "msw";
import { expect, waitFor } from "storybook/test";
import { failing } from "../../testing/handlers";
import { SettingsRoutes, said } from "../../testing/SettingsRoutes";
import {
  aSettingsServer,
  settingsHandlers,
} from "../../testing/settingsHandlers";
import { WIRE_ADA } from "../../testing/wire";

const WITH_PHOTO = { ...WIRE_ADA, has_avatar: true };

const meta = {
  title: "Pages/Settings/Profile",
  component: SettingsRoutes,
  args: { path: "/settings?section=profile" },
  parameters: { ownRouter: true },
  beforeEach({ msw }) {
    msw.use(...settingsHandlers(aSettingsServer()));
  },
} satisfies Meta<typeof SettingsRoutes>;

export default meta;
type Story = StoryObj<typeof meta>;

const png = () => new File(["x"], "me.png", { type: "image/png" });

export const ShowsTheSavedName: Story = {
  play: async ({ canvas }) => {
    const card = await canvas.findByTestId("account-profile-card");
    await expect(canvas.getByLabelText("Display name")).toHaveValue(
      "Ada Lovelace",
    );
    await expect(canvas.getByTestId("display-name-save")).toBeDisabled();
    await expect(canvas.queryByTestId("avatar-remove")).not.toBeInTheDocument();
    await expect(card).toHaveTextContent(
      "JPEG, PNG, WebP or GIF, up to 10 MB.",
    );
  },
};

export const SavesANewName: Story = {
  play: async ({ canvas, userEvent }) => {
    const input = await canvas.findByLabelText("Display name");
    await userEvent.clear(input);
    await userEvent.type(input, "Ada King");
    await userEvent.click(canvas.getByTestId("display-name-save"));

    await waitFor(() =>
      expect(canvas.getByTestId("profile-status")).toHaveTextContent(
        "Profile saved.",
      ),
    );
    await expect(input).toHaveValue("Ada King");
    await waitFor(() =>
      expect(canvas.getByTestId("display-name-save")).toBeDisabled(),
    );
  },
};

export const ClearsTheNameToTheUsername: Story = {
  play: async ({ canvas, userEvent }) => {
    const input = await canvas.findByLabelText("Display name");
    await userEvent.clear(input);
    await userEvent.click(canvas.getByTestId("display-name-save"));

    await waitFor(() =>
      expect(canvas.getByTestId("profile-status")).toHaveTextContent(
        "Profile saved.",
      ),
    );
    await waitFor(() => expect(input).toHaveAttribute("placeholder", "ada"));
  },
};

export const RefusesAName: Story = {
  beforeEach({ msw }) {
    msw.use(
      http.post(
        "/api/account/profile",
        () => new HttpResponse("display name is too long", { status: 422 }),
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    const input = await canvas.findByLabelText("Display name");
    await userEvent.type(input, "!");
    await userEvent.click(canvas.getByTestId("display-name-save"));

    const status = await canvas.findByTestId("profile-status");
    await waitFor(() =>
      expect(status).toHaveTextContent("display name is too long"),
    );
    await expect(status).toHaveClass("error");
    await expect(input).toHaveValue("Ada Lovelace!");
  },
};

export const AsksBeforeLeavingAnEditedName: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.type(await canvas.findByLabelText("Display name"), "!");
    await userEvent.click(canvas.getByTestId("settings-nav-goals"));

    await expect(await canvas.findByTestId("unsaved-confirm")).toBeVisible();
  },
};

export const UploadsAPicture: Story = {
  play: async ({ canvas, userEvent }) => {
    await userEvent.upload(
      await canvas.findByTestId("avatar-file-input"),
      png(),
    );

    await waitFor(() =>
      expect(canvas.getByTestId("profile-status")).toHaveTextContent(
        "Profile picture saved.",
      ),
    );
    await expect(
      await canvas.findByRole("img", { name: "Ada Lovelace" }),
    ).toHaveAttribute("src", "/api/users/1/avatar?v=1");
    await expect(canvas.getByTestId("avatar-remove")).toBeInTheDocument();
  },
};

export const RedrawsAReplacedPicture: Story = {
  parameters: { user: WITH_PHOTO },
  beforeEach({ msw }) {
    msw.use(...settingsHandlers(aSettingsServer({ user: WITH_PHOTO })));
  },
  play: async ({ canvas, userEvent }) => {
    const photo = await canvas.findByRole("img", { name: "Ada Lovelace" });
    await expect(photo).toHaveAttribute("src", "/api/users/1/avatar");
    await userEvent.upload(
      await canvas.findByTestId("avatar-file-input"),
      png(),
    );

    await waitFor(() =>
      expect(canvas.getByRole("img", { name: "Ada Lovelace" })).toHaveAttribute(
        "src",
        "/api/users/1/avatar?v=1",
      ),
    );
  },
};

export const RefusesAPicture: Story = {
  beforeEach({ msw }) {
    msw.use(
      http.post(
        "/api/account/avatar",
        () => new HttpResponse("that is not an image", { status: 415 }),
      ),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.upload(
      await canvas.findByTestId("avatar-file-input"),
      png(),
    );

    await waitFor(() =>
      expect(canvas.getByTestId("avatar-status")).toHaveTextContent(
        "Upload failed: that is not an image",
      ),
    );
    await expect(canvas.queryByTestId("avatar-remove")).not.toBeInTheDocument();
  },
};

export const RemovesThePictureOnceConfirmed: Story = {
  parameters: { user: WITH_PHOTO },
  beforeEach({ msw }) {
    msw.use(...settingsHandlers(aSettingsServer({ user: WITH_PHOTO })));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByTestId("avatar-remove"));
    await expect(
      await canvas.findByTestId("avatar-remove-dialog"),
    ).toHaveTextContent("Other readers will see your initials instead.");
    await userEvent.click(canvas.getByTestId("avatar-remove-dialog-confirm"));

    await waitFor(() =>
      expect(canvas.getByTestId("profile-status")).toHaveTextContent(
        "Profile picture removed.",
      ),
    );
    await waitFor(() =>
      expect(canvas.queryByTestId("avatar-remove")).not.toBeInTheDocument(),
    );
    await expect(
      canvas.queryByRole("img", { name: "Ada Lovelace" }),
    ).toBeNull();
  },
};

export const ShowsAPictureUploadedAfterRemovingOne: Story = {
  parameters: { user: WITH_PHOTO },
  beforeEach({ msw }) {
    msw.use(...settingsHandlers(aSettingsServer({ user: WITH_PHOTO })));
  },
  play: async ({ canvas, userEvent }) => {
    await userEvent.click(await canvas.findByTestId("avatar-remove"));
    await userEvent.click(
      await canvas.findByTestId("avatar-remove-dialog-confirm"),
    );
    await waitFor(() =>
      expect(canvas.queryByRole("img", { name: "Ada Lovelace" })).toBeNull(),
    );
    await userEvent.upload(
      await canvas.findByTestId("avatar-file-input"),
      png(),
    );

    await expect(
      await canvas.findByRole("img", { name: "Ada Lovelace" }),
    ).toBeVisible();
  },
};

export const KeepsTheSavedNameWhenTheSessionRereadFails: Story = {
  beforeEach({ msw }) {
    msw.use(failing("get", "/api/auth/me", 500));
  },
  play: async ({ canvas, userEvent }) => {
    const input = await canvas.findByLabelText("Display name");
    await userEvent.clear(input);
    await userEvent.type(input, "Ada King");
    await userEvent.click(canvas.getByTestId("display-name-save"));

    await said(canvas, "profile-status", "Profile saved.");
    // The write was accepted, so the card is settled and leaving asks nothing.
    await expect(canvas.getByTestId("display-name-save")).toBeDisabled();
    await userEvent.click(canvas.getByTestId("settings-nav-goals"));
    await expect(
      await canvas.findByRole("heading", { level: 2, name: "Goals" }),
    ).toBeInTheDocument();
    await expect(canvas.queryByTestId("unsaved-confirm")).toBeNull();
  },
};

const PASSWORD = aSettingsServer().password;
const cancelled = aSettingsServer();

/** `DELETE /api/auth/account` answering `status` with `text`, whatever the password. */
const refusing = (
  status: number,
  text: string,
  headers: Record<string, string> = {},
) =>
  http.delete(
    "/api/auth/account",
    () => new HttpResponse(text, { status, headers }),
  );

type Play = Parameters<NonNullable<Story["play"]>>[0];

const openDeleteDialog = async ({
  canvas,
  userEvent,
}: Pick<Play, "canvas" | "userEvent">) => {
  await userEvent.click(await canvas.findByTestId("delete-account-open"));
  return canvas.findByTestId("delete-account-dialog");
};

export const OffersToDeleteTheAccount: Story = {
  play: async ({ canvas }) => {
    const card = await canvas.findByTestId("account-delete-card");

    await expect(card).toHaveTextContent("Delete account");
    await expect(card).toHaveTextContent(
      "Permanently delete your account on this library, with your reading history, notes, reviews and shelves. This cannot be undone.",
    );
    await expect(canvas.getByTestId("delete-account-open")).toHaveTextContent(
      "Delete account…",
    );
    await expect(canvas.queryByTestId("delete-account-dialog")).toBeNull();
  },
};

export const ListsWhatDeletingRemovesAndKeeps: Story = {
  play: async ({ canvas, userEvent }) => {
    const dialog = await openDeleteDialog({ canvas, userEvent });

    await expect(dialog).toHaveAccessibleName(
      "Delete your account on this library?",
    );
    await expect(dialog).toHaveTextContent(
      "Your account and everything personal to it are deleted right away, and you’re signed out everywhere. This cannot be undone.",
    );
    for (const line of [
      "Reading progress, stats and goals",
      "Highlights and notes, including ones shared with clubs",
      "Journal and reviews, and their share links",
      "Shelves and wishlist",
      "Book requests",
      "Club memberships; clubs you own pass to the next member",
      "Books in the library",
      "Metadata edits and merges you made",
      "Books you suggested to clubs",
    ]) {
      await expect(canvas.getByText(line)).toBeVisible();
    }
  },
};

export const KeepsDeleteDisabledUntilAPasswordIsTyped: Story = {
  play: async ({ canvas, userEvent }) => {
    await openDeleteDialog({ canvas, userEvent });
    const confirm = canvas.getByTestId("delete-account-confirm");
    await expect(confirm).toBeDisabled();

    await userEvent.type(canvas.getByLabelText("Password"), "x");
    await expect(confirm).toBeEnabled();

    await userEvent.clear(canvas.getByLabelText("Password"));
    await expect(confirm).toBeDisabled();
  },
};

export const SendsNothingWhenCancelled: Story = {
  beforeEach({ msw }) {
    msw.use(...settingsHandlers(cancelled));
  },
  play: async ({ canvas, userEvent }) => {
    await openDeleteDialog({ canvas, userEvent });
    await userEvent.type(canvas.getByLabelText("Password"), PASSWORD);

    await userEvent.click(canvas.getByTestId("delete-account-cancel"));

    await waitFor(() =>
      expect(canvas.queryByTestId("delete-account-dialog")).toBeNull(),
    );
    await expect(cancelled.accountDeleted).toBe(false);
  },
};

export const RefusesAWrongPasswordInTheDialog: Story = {
  play: async ({ canvas, userEvent }) => {
    await openDeleteDialog({ canvas, userEvent });
    await userEvent.type(canvas.getByLabelText("Password"), "not-it");
    await userEvent.click(canvas.getByTestId("delete-account-confirm"));

    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "Password is incorrect.",
    );
    await expect(canvas.getByLabelText("Password")).toBeInvalid();
    await expect(canvas.getByTestId("delete-account-dialog")).toBeVisible();
  },
};

export const ClearsTheRefusalWhenTheReaderTypesAgain: Story = {
  play: async ({ canvas, userEvent }) => {
    await openDeleteDialog({ canvas, userEvent });
    await userEvent.type(canvas.getByLabelText("Password"), "not-it");
    await userEvent.click(canvas.getByTestId("delete-account-confirm"));
    await canvas.findByRole("alert");

    await userEvent.type(canvas.getByLabelText("Password"), "!");

    await expect(canvas.queryByRole("alert")).toBeNull();
  },
};

export const FocusesThePasswordAfterAWrongPassword: Story = {
  play: async ({ canvas, userEvent }) => {
    await openDeleteDialog({ canvas, userEvent });
    await userEvent.type(canvas.getByLabelText("Password"), "not-it");
    await userEvent.click(canvas.getByTestId("delete-account-confirm"));
    await canvas.findByRole("alert");

    await waitFor(() =>
      expect(canvas.getByLabelText("Password")).toHaveFocus(),
    );
  },
};

export const SaysHowLongALockedAccountWaits: Story = {
  beforeEach({ msw }) {
    msw.use(
      refusing(429, "Account locked after too many failed password attempts", {
        "Retry-After": "600",
      }),
    );
  },
  play: async ({ canvas, userEvent }) => {
    await openDeleteDialog({ canvas, userEvent });
    await userEvent.type(canvas.getByLabelText("Password"), PASSWORD);
    await userEvent.click(canvas.getByTestId("delete-account-confirm"));

    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "Your account is locked after too many failed password attempts. Try again in 10 minutes.",
    );
    await expect(canvas.getByLabelText("Password")).not.toBeInvalid();
    await expect(canvas.getByLabelText("Password")).toHaveValue("");
    await expect(canvas.getByTestId("delete-account-confirm")).toBeDisabled();
  },
};

export const AsksToWaitWhenTheServerLimitsAttempts: Story = {
  beforeEach({ msw }) {
    msw.use(refusing(429, "Too Many Requests"));
  },
  play: async ({ canvas, userEvent }) => {
    await openDeleteDialog({ canvas, userEvent });
    await userEvent.type(canvas.getByLabelText("Password"), PASSWORD);
    await userEvent.click(canvas.getByTestId("delete-account-confirm"));

    await expect(await canvas.findByRole("alert")).toHaveTextContent(
      "Too many attempts. Wait a minute and try again.",
    );
  },
};

export const SendsTheOnlyAdministratorToAdministration: Story = {
  beforeEach({ msw }) {
    msw.use(refusing(409, "Cannot remove the last administrator"));
  },
  play: async ({ canvas, userEvent }) => {
    await openDeleteDialog({ canvas, userEvent });
    await userEvent.type(canvas.getByLabelText("Password"), PASSWORD);
    await userEvent.click(canvas.getByTestId("delete-account-confirm"));

    const refusal = await canvas.findByRole("alert");
    await expect(refusal).toHaveTextContent(
      "Cannot remove the last administrator",
    );
    await expect(refusal).toHaveTextContent(
      "Make another reader an admin in Administration first.",
    );
  },
};

export const KeepsTheLastAdministratorRefusalWhileTheReaderTypes: Story = {
  beforeEach({ msw }) {
    msw.use(refusing(409, "Cannot remove the last administrator"));
  },
  play: async ({ canvas, userEvent }) => {
    await openDeleteDialog({ canvas, userEvent });
    await userEvent.type(canvas.getByLabelText("Password"), PASSWORD);
    await userEvent.click(canvas.getByTestId("delete-account-confirm"));
    await canvas.findByRole("alert");

    await userEvent.type(canvas.getByLabelText("Password"), "!");

    await expect(canvas.getByRole("alert")).toHaveTextContent(
      "Cannot remove the last administrator",
    );
  },
};

export const SignsOutWhenTheSessionIsAlreadyGone: Story = {
  beforeEach({ msw }) {
    msw.use(refusing(401, "unauthorized"));
  },
  play: async ({ canvas, userEvent }) => {
    await openDeleteDialog({ canvas, userEvent });
    await userEvent.type(canvas.getByLabelText("Password"), PASSWORD);
    await userEvent.click(canvas.getByTestId("delete-account-confirm"));

    await expect(await canvas.findByText("Landed on /login")).toBeVisible();
  },
};

export const HoldsTheDialogWhileDeleting: Story = {
  beforeEach({ msw }) {
    msw.use(http.delete("/api/auth/account", () => delay("infinite")));
  },
  play: async ({ canvas, userEvent }) => {
    await openDeleteDialog({ canvas, userEvent });
    await userEvent.type(canvas.getByLabelText("Password"), PASSWORD);
    await userEvent.click(canvas.getByTestId("delete-account-confirm"));

    const confirm = canvas.getByTestId("delete-account-confirm");
    await waitFor(() => expect(confirm).toBeDisabled());
    await expect(confirm).toHaveTextContent("Deleting…");
    await expect(canvas.getByTestId("delete-account-cancel")).toBeDisabled();
  },
};

export const SignsOutToTheDeletedAccountNotice: Story = {
  play: async ({ canvas, userEvent }) => {
    // Ada is reader 1: her keys go, the device's view preference stays.
    localStorage.setItem("omn.listening.rate::1::book-a", "1.5");
    localStorage.setItem("omn.reading::book-a", "epubcfi(/6/2)");
    localStorage.setItem("omnibus.view_prefs.last_library", "/library");
    await openDeleteDialog({ canvas, userEvent });
    await userEvent.type(canvas.getByLabelText("Password"), PASSWORD);
    await userEvent.click(canvas.getByTestId("delete-account-confirm"));

    await expect(
      await canvas.findByText("Landed on /login?deleted=1"),
    ).toBeVisible();
    await expect(
      localStorage.getItem("omn.listening.rate::1::book-a"),
    ).toBeNull();
    await expect(localStorage.getItem("omn.reading::book-a")).toBeNull();
    await expect(localStorage.getItem("omnibus.view_prefs.last_library")).toBe(
      "/library",
    );
    localStorage.removeItem("omnibus.view_prefs.last_library");
  },
};
