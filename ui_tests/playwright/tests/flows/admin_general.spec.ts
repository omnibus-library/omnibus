import { notifications } from "../contracts/notifications";
import { expect, test } from "../fixtures/pageFixtures";

test.describe("general section", () => {
  test("show the general layout", async ({ adminPage }) => {
    const { general: section } = adminPage;

    await test.step("open the general section", async () => {
      await adminPage.goto("general");
    });

    await test.step("check the page, its nav and the public URL card", async () => {
      await adminPage.assertDisplayedFor("general");
      await adminPage.topNav.assertDisplayed();
      await expect(adminPage.sectionLink("general")).toHaveAttribute(
        "aria-current",
        "page",
      );
      await expect(section.publicUrlField).toBeEditable();
      await expect(section.savePublicUrlButton).toBeEnabled();
    });
  });

  test("save a public URL, then clear it", async ({
    adminPage,
    scratchPublicUrl,
    expectMutation,
  }) => {
    const { general: section } = adminPage;

    await test.step("open the general section", async () => {
      await adminPage.goto("general");
    });

    await test.step("save the public URL", async () => {
      await section.fillPublicUrl(`${scratchPublicUrl}/`);
      await expectMutation(
        notifications.savePublicUrl(`${scratchPublicUrl}/`),
        () => section.savePublicUrl(),
      );
      await expect(section.publicUrlSaveStatus).toHaveText("Public URL saved.");
      await expect(section.publicUrlSource).toHaveText("Saved here");
      await expect(section.publicUrlField).toHaveValue(scratchPublicUrl);
    });

    await test.step("reload and find it still saved", async () => {
      await adminPage.reload();
      await expect(section.publicUrlField).toHaveValue(scratchPublicUrl);
      await expect(section.publicUrlSource).toHaveText("Saved here");
    });

    await test.step("clear the saved URL", async () => {
      await expectMutation(notifications.savePublicUrl(null), () =>
        section.clearPublicUrl(),
      );
      await expect(section.publicUrlField).toHaveValue("");
    });

    await test.step("reload and find nothing saved here", async () => {
      await adminPage.reload();
      await expect(section.publicUrlField).toHaveValue("");
      // A server started with OMNIBUS_PUBLIC_URL falls back to it; one without has none.
      await expect(section.publicUrlSource).toHaveText(
        /^(Not set|Set by the server’s environment \(OMNIBUS_PUBLIC_URL\))$/,
      );
      await expect(section.clearPublicUrlButton).toHaveCount(0);
    });
  });

  test("refuse a public URL that is not http", async ({
    adminPage,
    expectMutation,
  }) => {
    const { general: section } = adminPage;
    const refused = "ftp://books.example.test";

    await test.step("open the general section", async () => {
      await adminPage.goto("general");
    });

    await test.step("save an ftp address", async () => {
      await section.fillPublicUrl(refused);
      await expectMutation(notifications.savePublicUrl(refused, 422), () =>
        section.savePublicUrl(),
      );
    });

    await test.step("check the reason shows by the field, which keeps it", async () => {
      await expect(section.publicUrlError).toHaveText(
        "The public URL must start with http:// or https://",
      );
      await expect(section.publicUrlField).toHaveAttribute(
        "aria-invalid",
        "true",
      );
      await expect(section.publicUrlField).toHaveValue(refused);
    });
  });
});
