import { readStatus } from "../contracts/readStatus";
import { FIXTURE_BOOKS } from "../fixtures/epubs";
import { expect, test } from "../fixtures/pageFixtures";
import { fetchBookUuidByTitle } from "../utils/ebooks";
import { fixturesDir, seedLibrary } from "../utils/seed";

// Only this spec touches `wuthering-heights`'s reads. Each test seeds two:
// a finished read, then a reread still open.
const BOOK = FIXTURE_BOOKS.find((b) => b.slug === "wuthering-heights")!;
const STATS_NOTE =
  "Its finish comes out of your stats. Your reading time stays.";

test.describe("reading log", () => {
  // Every test seeds the one book's reads, so they run one at a time in file order.
  test.describe.configure({ mode: "default" });

  test.beforeAll("seed the library", async ({ request }) => {
    await seedLibrary(request, fixturesDir(), FIXTURE_BOOKS.length);
  });

  test("show the reads line and the reading log", async ({
    bookDetailPage,
    request,
    presetReadStatus,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, BOOK.title);
    const log = bookDetailPage.readingLog;

    await test.step("seed a finished read and a reread", async () => {
      await presetReadStatus(uuid, "rereading");
    });

    await test.step("open the book", async () => {
      await bookDetailPage.goto(uuid);
    });

    await test.step("check the page and its nav", async () => {
      await bookDetailPage.topNav.assertDisplayed();
      await expect(bookDetailPage.titleHeading).toHaveText(BOOK.title);
    });

    await test.step("check the reads line counts both reads", async () => {
      await expect(log.readsLine).toHaveText(
        /^2 reads · Started [A-Z][a-z]{2} \d{1,2}, \d{4}$/,
      );
    });

    await test.step("check the log lists both, newest picked", async () => {
      await expect(log.reads).toHaveCount(2);
      await expect(log.read(2)).toHaveAttribute("aria-selected", "true");
      await expect(log.read(2)).toHaveAccessibleName(/^Read 2, reading now,/);
      await expect(log.read(1)).toHaveAccessibleName(
        /^Read 1, finished, start unknown to /,
      );
      await expect(log.slip).toContainText("Read 02");
      await expect(log.deleteButton).toBeVisible();
    });
  });

  test("pick an older read", async ({
    bookDetailPage,
    request,
    presetReadStatus,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, BOOK.title);
    const log = bookDetailPage.readingLog;

    await test.step("seed a finished read and a reread", async () => {
      await presetReadStatus(uuid, "rereading");
    });

    await test.step("open the book", async () => {
      await bookDetailPage.goto(uuid);
      await expect(log.reads).toHaveCount(2);
    });

    await test.step("pick Read 1", async () => {
      await log.pick(1);
    });

    await test.step("check Read 1 and only its sessions show", async () => {
      await expect(log.read(1)).toHaveAttribute("aria-selected", "true");
      await expect(log.read(2)).toHaveAttribute("aria-selected", "false");
      await expect(log.slip).toContainText("Read 01");
      await expect(log.slip).toContainText("No sessions in this read");
      await expect(log.sessions).toHaveCount(0);
    });
  });

  test("delete the open read, then the last one", async ({
    bookDetailPage,
    request,
    presetReadStatus,
    storedReadStatus,
    expectMutation,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, BOOK.title);
    const log = bookDetailPage.readingLog;
    const control = bookDetailPage.readStatus;

    await test.step("seed a finished read and a reread", async () => {
      await presetReadStatus(uuid, "rereading");
    });

    await test.step("open the book", async () => {
      await bookDetailPage.goto(uuid);
      await expect(control.pill).toHaveAccessibleName("Read status: Rereading");
    });

    await test.step("ask to delete the open read", async () => {
      await log.askToDelete();
      await expect(log.deleteDialog).toBeVisible();
      await expect(log.deleteDialog).not.toContainText(STATS_NOTE);
    });

    await test.step("delete it", async () => {
      await expectMutation(readStatus.deleteRead(), () =>
        log.deleteConfirm.click(),
      );
    });

    await test.step("check the book is back to its finish", async () => {
      await expect(log.deleteDialog).toHaveCount(0);
      await expect(control.pill).toHaveAccessibleName("Read status: Finished");
      await expect(log.readsLine).toHaveText(
        /^1 read · Finished [A-Z][a-z]{2} \d{1,2}, \d{4}$/,
      );
      await expect(log.reads).toHaveCount(1);
      await expect
        .poll(() => storedReadStatus(uuid), { message: "stored status" })
        .toBe("finished");
    });

    await test.step("ask to delete the finished read", async () => {
      await log.askToDelete();
      await expect(log.deleteDialog).toContainText(STATS_NOTE);
    });

    await test.step("delete it", async () => {
      await expectMutation(readStatus.deleteRead(), () =>
        log.deleteConfirm.click(),
      );
    });

    await test.step("check the reads line and the log are gone", async () => {
      await expect(log.readsLine).toHaveCount(0);
      await expect(log.root).toHaveCount(0);
      await expect(control.pill).toHaveAccessibleName("Read status: Unread");
      await expect
        .poll(() => storedReadStatus(uuid), { message: "stored status" })
        .toBe("unread");
    });
  });
});
