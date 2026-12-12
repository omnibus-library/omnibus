import { auth } from "../contracts/auth";
import { expect, test } from "../fixtures/pageFixtures";
import { waitForSignInRoom } from "../utils/signInLimit";

// The reader signs in as themselves, so the shared admin cookie stays out.
test.use({ storageState: { cookies: [], origins: [] } });

// The journey spends 4 of the suite's 10-a-minute sign-in budget (two logins and
// two deletes, the first refused), so a retry waits for the limiter to reopen.
test.beforeEach(
  "wait for sign-in room on a retry",
  async ({ request }, testInfo) => {
    if (testInfo.retry > 0) await waitForSignInRoom(request);
  },
);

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

    await test.step("try a wrong password first", async () => {
      await account.fillDeletePassword("not-the-password");
      await expectMutation(auth.deleteAccount(403), () =>
        account.confirmDelete(),
      );
      await expect(account.deleteError).toHaveText("Password is incorrect.");
      await settingsPage.assertDisplayedFor("profile");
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
