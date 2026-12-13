import { reviewSharing } from "../contracts/reviewSharing";
import { FIXTURE_BOOKS } from "../fixtures/epubs";
import { expect, test } from "../fixtures/pageFixtures";
import { failing } from "../utils/api";
import { fetchBookUuidByTitle } from "../utils/ebooks";
import { fixturesDir, seedLibrary } from "../utils/seed";

// Only this spec reviews `middlemarch`, and only as the worker's reader with no
// stars: a shared review is listed server-wide, and stars would move the book's
// household figures.
const SHARED_BOOK = FIXTURE_BOOKS.find((b) => b.slug === "middlemarch")!;

const OMNIBUS_SITE = "https://omnibus-library.github.io/omnibus/";

const REVIEW_TEXT = "Every thread pays off. Read it slowly.";
const NOTES_TEXT = "Lend my copy to Sam, never to Alex.";

test.describe("review sharing", () => {
  // Each test sets the server-wide switch and public URL, so they run in file order.
  test.describe.configure({ mode: "default" });

  test.beforeAll("seed the library", async ({ request }) => {
    await seedLibrary(request, fixturesDir(), FIXTURE_BOOKS.length);
  });

  test("show the sharing layout", async ({ adminPage }) => {
    const { sharing: section } = adminPage;

    await test.step("open the sharing section", async () => {
      await adminPage.goto("sharing");
    });

    await test.step("check the page, its nav and the public reviews card", async () => {
      await adminPage.assertDisplayedFor("sharing");
      await adminPage.topNav.assertDisplayed();
      await expect(adminPage.sectionLink("sharing")).toHaveAttribute(
        "aria-current",
        "page",
      );
      await expect(section.linksSwitch).toBeEnabled();
      // The address links are built on is set in General; here it reads as set, or warns.
      await expect(section.urlNote).toContainText(
        /Review links are built on |No public server URL is set\./,
      );
    });
  });

  test("turn review links off and on", async ({
    adminPage,
    publicReviewLinks: _links,
    expectMutation,
  }) => {
    const { sharing: section } = adminPage;

    await test.step("open the sharing section with links on", async () => {
      await adminPage.goto("sharing");
      await expect(section.linksSwitch).toBeChecked();
      await expect(section.urlNote).toContainText("Review links are built on ");
    });

    await test.step("turn review links off", async () => {
      await expectMutation(reviewSharing.setLinks(false), () =>
        section.flipLinks(),
      );
      await expect(section.linksSwitch).not.toBeChecked();
      await expect(section.linksNote).toContainText(
        "Readers can’t share reviews",
      );
    });

    await test.step("reload and find them still off", async () => {
      await adminPage.reload();
      await expect(section.linksSwitch).not.toBeChecked();
    });

    await test.step("turn review links back on", async () => {
      await expectMutation(reviewSharing.setLinks(true), () =>
        section.flipLinks(),
      );
      await expect(section.linksSwitch).toBeChecked();
    });
  });

  test("share a review by link, then have an admin stop it", async ({
    adminPage,
    readerBookDetailPage,
    sharedReviewPage,
    readerAccount,
    request,
    presetReview,
    publicReviewLinks: _links,
    expectMutation,
    readerExpectMutation,
    baseURL,
  }) => {
    const { reviews } = readerBookDetailPage;
    const { sharing } = adminPage;
    const uuid = await fetchBookUuidByTitle(request, SHARED_BOOK.title);
    let link = "";

    await test.step("give the reader a review with private notes", async () => {
      await presetReview(
        uuid,
        { body_md: REVIEW_TEXT, notes_md: NOTES_TEXT },
        "reader",
      );
    });

    await test.step("create the link from the reader's review", async () => {
      await readerBookDetailPage.goto(uuid);
      await readerBookDetailPage.openTab("Reviews & Journal");
      await reviews.openShareDialog();
      await readerExpectMutation(reviewSharing.create(uuid), () =>
        reviews.createLink(),
      );
      await expect(reviews.shareLinkField).toHaveValue(
        new RegExp(`^${baseURL}/share/reviews/[\\w-]+$`),
      );
      link = await reviews.shareLinkField.inputValue();
    });

    await test.step("open the link with no account", async () => {
      const response = await sharedReviewPage.goto(link);
      expect(response?.status()).toBe(200);
      await expect(sharedReviewPage.bookTitle).toHaveText(SHARED_BOOK.title);
      await expect(sharedReviewPage.review).toContainText(REVIEW_TEXT);
      await expect(sharedReviewPage.review).toContainText(
        readerAccount.username,
      );
      expect(await sharedReviewPage.bodyText()).not.toContain(NOTES_TEXT);
    });

    await test.step("dismiss the note about hosting Omnibus, for good", async () => {
      await expect(sharedReviewPage.hostLink).toHaveAttribute(
        "href",
        OMNIBUS_SITE,
      );
      await sharedReviewPage.dismissHostNote();
      await expect(sharedReviewPage.hostNote).toBeHidden();
      await sharedReviewPage.reload();
      await expect(sharedReviewPage.review).toContainText(REVIEW_TEXT);
      await expect(sharedReviewPage.hostNote).toBeHidden();
    });

    await test.step("find the review in the admin's list and stop it", async () => {
      await adminPage.goto("sharing");
      await expect(
        sharing.row(SHARED_BOOK.title, readerAccount.username),
      ).toContainText(link);
      await sharing.startStopping(SHARED_BOOK.title, readerAccount.username);
      await expect(sharing.stopDialog).toContainText(
        `${readerAccount.username} can share the review again`,
      );
      await expectMutation(reviewSharing.stopAsAdmin(), () =>
        sharing.confirmStop(),
      );
      await expect(
        sharing.row(SHARED_BOOK.title, readerAccount.username),
      ).toHaveCount(0);
      await expect(sharing.status).toHaveText(
        `Stopped sharing ${readerAccount.username}’s review of ${SHARED_BOOK.title}.`,
      );
    });

    await test.step("check the link no longer opens the review", async () => {
      const response = await sharedReviewPage.goto(link);
      expect(response?.status()).toBe(404);
      await expect(sharedReviewPage.goneHeading).toBeVisible();
      expect(await sharedReviewPage.bodyText()).not.toContain(REVIEW_TEXT);
    });
  });

  test("a refused share says why and makes no link", async ({
    readerBookDetailPage,
    request,
    presetReview,
    publicReviewLinks: _links,
    readerExpectMutation,
  }) => {
    const { reviews } = readerBookDetailPage;
    const uuid = await fetchBookUuidByTitle(request, SHARED_BOOK.title);
    const create = reviewSharing.create(uuid);

    await test.step("give the reader a review and open its share dialog", async () => {
      await presetReview(uuid, { body_md: REVIEW_TEXT }, "reader");
      await readerBookDetailPage.goto(uuid);
      await readerBookDetailPage.openTab("Reviews & Journal");
      await readerBookDetailPage.forceServerError(create);
      await reviews.openShareDialog();
    });

    await test.step("create the link, which the server refuses", async () => {
      await readerExpectMutation(failing(create), () => reviews.createLink());
    });

    await test.step("check the dialog shows the refusal and no link", async () => {
      await expect(reviews.shareError).toHaveText("forced failure");
      await expect(reviews.shareLinkField).toHaveCount(0);
    });
  });
});
