import { progress } from "../contracts/progress";
import { readStatus } from "../contracts/readStatus";
import { FIXTURE_BOOKS } from "../fixtures/epubs";
import { expect, test } from "../fixtures/pageFixtures";
import { fetchBookUuidByTitle } from "../utils/ebooks";
import { fixturesDir, seedLibrary } from "../utils/seed";

// Only this spec opens `sir-richard-calmady`, so it can park its status and
// place. Each test parks it finished on a page past the start.
const BOOK = FIXTURE_BOOKS.find((b) => b.slug === "sir-richard-calmady")!;
const PARKED_AT = "epubcfi(/6/8!/4/2/1:0)";

test.describe("reread", () => {
  // Every test parks the one book, so they run one at a time in file order.
  test.describe.configure({ mode: "default" });

  test.beforeAll("seed the library", async ({ request }) => {
    await seedLibrary(request, fixturesDir(), FIXTURE_BOOKS.length);
  });

  test("show Read again on a finished book", async ({
    bookDetailPage,
    request,
    parkBook,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, BOOK.title);
    const control = bookDetailPage.readStatus;

    await test.step("park the book finished", async () => {
      await parkBook(uuid, PARKED_AT, "finished");
    });

    await test.step("open the book", async () => {
      await bookDetailPage.goto(uuid);
    });

    await test.step("check the page and its nav", async () => {
      await bookDetailPage.topNav.assertDisplayed();
      await expect(bookDetailPage.titleHeading).toHaveText(BOOK.title);
    });

    await test.step("check the hero offers Read again on a finished book", async () => {
      await expect(control.pill).toHaveAccessibleName("Read status: Finished");
      await expect(control.readAgainButton).toBeVisible();
      await expect(control.rereadPrompt).toHaveCount(0);
    });
  });

  test("start a reread from the beginning", async ({
    bookDetailPage,
    request,
    parkBook,
    storedReadStatus,
    storedPosition,
    expectMutation,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, BOOK.title);
    const control = bookDetailPage.readStatus;

    await test.step("park the book finished past the start", async () => {
      await parkBook(uuid, PARKED_AT, "finished");
    });

    await test.step("open the book and ask to read it again", async () => {
      await bookDetailPage.goto(uuid);
      await expect(control.pill).toHaveAccessibleName("Read status: Finished");
      await control.readAgainButton.click();
      await expect(control.rereadPrompt).toBeVisible();
      await expect(control.fromBeginningBox).toBeChecked();
    });

    await test.step("confirm with the box ticked", async () => {
      await expectMutation(readStatus.set(uuid, "rereading"), () =>
        expectMutation(progress.saveStart(uuid), () =>
          control.confirmReread({ fromBeginning: true }),
        ),
      );
    });

    await test.step("check the control shows Rereading", async () => {
      await expect(control.rereadPrompt).toHaveCount(0);
      await expect(control.pill).toHaveAccessibleName("Read status: Rereading");
    });

    await test.step("check the server holds a reread at the start", async () => {
      await expect
        .poll(() => storedReadStatus(uuid), { message: "stored status" })
        .toBe("rereading");
      const position = await storedPosition(uuid);
      expect(position?.progress_percent).toBe(0);
      expect(position?.epub_cfi ?? null).toBeNull();
    });
  });

  test("start a reread and keep the place", async ({
    bookDetailPage,
    request,
    parkBook,
    storedReadStatus,
    storedPosition,
    expectMutation,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, BOOK.title);
    const control = bookDetailPage.readStatus;

    await test.step("park the book finished past the start", async () => {
      await parkBook(uuid, PARKED_AT, "finished");
    });

    await test.step("open the book and ask to read it again", async () => {
      await bookDetailPage.goto(uuid);
      await expect(control.pill).toHaveAccessibleName("Read status: Finished");
      await control.readAgainButton.click();
    });

    await test.step("confirm with the box unticked", async () => {
      await expectMutation(readStatus.set(uuid, "rereading"), () =>
        control.confirmReread({ fromBeginning: false }),
      );
      await expect(control.rereadPrompt).toHaveCount(0);
    });

    await test.step("check the status moved and the place did not", async () => {
      await expect(control.pill).toHaveAccessibleName("Read status: Rereading");
      await expect
        .poll(() => storedReadStatus(uuid), { message: "stored status" })
        .toBe("rereading");
      expect((await storedPosition(uuid))?.epub_cfi).toBe(PARKED_AT);
    });
  });

  test("cancel a reread picked from the status menu", async ({
    bookDetailPage,
    request,
    parkBook,
    storedReadStatus,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, BOOK.title);
    const control = bookDetailPage.readStatus;

    await test.step("park the book finished", async () => {
      await parkBook(uuid, PARKED_AT, "finished");
    });

    await test.step("open the book and pick Rereading", async () => {
      await bookDetailPage.goto(uuid);
      await expect(control.pill).toHaveAccessibleName("Read status: Finished");
      await control.pick("rereading");
      await expect(control.rereadPrompt).toBeVisible();
    });

    await test.step("check the prompt dims the top bar and takes its clicks", async () => {
      expect(
        await control.promptCovers(bookDetailPage.topNav.libraryLink),
      ).toBe(true);
      expect(await control.promptCovers(control.rereadCancelButton)).toBe(true);
      expect(await control.promptCovers(control.rereadButton)).toBe(true);
    });

    await test.step("cancel the prompt", async () => {
      await control.cancelReread();
      await expect(control.rereadPrompt).toHaveCount(0);
    });

    await test.step("check the book is still finished", async () => {
      await expect(control.pill).toHaveAccessibleName("Read status: Finished");
      expect(await storedReadStatus(uuid)).toBe("finished");
    });
  });
});
