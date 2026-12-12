import { auth } from "../contracts/auth";
import { expect, test } from "../fixtures/pageFixtures";
import { waitForSignInRoom } from "../utils/signInLimit";

// The reader signs in as themselves, so the shared admin cookie stays out.
test.use({ storageState: { cookies: [], origins: [] } });

// The journey spends 3 of the suite's 10-a-minute sign-in budget (two logins and
// the delete), so a retry waits for the limiter to reopen.
test.beforeEach(async ({ request }, testInfo) => {
  if (testInfo.retry > 0) await waitForSignInRoom(request);
});

test.describe("account deletion", () => {
  test("delete your account from settings", async ({
    loginPage,
    libraryPage,
    settingsPage,
    seedUser,
    createdUserIds,
    expectMutation,
  }) => {
    const { account } = settingsPage;
    const user = await seedUser();

    await test.step("sign in as the new reader", async () => {
      await loginPage.goto();
      await expectMutation(auth.login(), () => loginPage.logIn(user));
      await libraryPage.assertDisplayed();
    });

    await test.step("open the delete dialog from the profile", async () => {
      await settingsPage.goto("profile");
      await expect(account.deleteCard).toBeVisible();
      await account.openDeleteDialog();
      await expect(account.deleteDialog).toBeVisible();
    });

    await test.step("confirm with the password", async () => {
      await account.fillDeletePassword(user.password);
      await expectMutation(auth.deleteAccount(), () => account.confirmDelete());
      createdUserIds.delete(user.id);
    });

    await test.step("check the sign-in page says the account was deleted", async () => {
      await loginPage.assertDisplayed();
      await expect(loginPage.deletedNotice).toBeVisible();
    });

    await test.step("check the old credentials no longer sign in", async () => {
      await expectMutation(auth.login(401), () => loginPage.logIn(user));
      await expect(loginPage.errorBanner).toContainText(
        "Wrong username or password.",
      );
    });
  });
});
