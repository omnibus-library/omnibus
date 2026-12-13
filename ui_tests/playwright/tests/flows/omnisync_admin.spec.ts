// The Omnisync card under Administration › Maintenance: the server-wide
// switch, the speech model it installs, the book being matched and the queue.
// Every test holds the `omnisync` lock and leaves Omnisync off. Turning it on
// installs the bundle `just e2e-ci` (and e2e.yml) pre-placed in the server's
// data dir; the maps come from the stub aligner (tools/omnisync-stub.mjs).

import { omnisync } from "../contracts/omnisync";
import { AUDIOBOOK_BOOK_COUNT } from "../fixtures/audiobooks";
import { AUTO_ATTACHED_PAIRS } from "../fixtures/dual_format";
import { FIXTURE_BOOKS } from "../fixtures/epubs";
import { QUEUE_BOOK } from "../fixtures/omnisync_books";
import { expect, test } from "../fixtures/omnisyncFixtures";
import { failing } from "../utils/api";
import {
  audiobookFixturesDir,
  fixturesDir,
  seedAudiobookLibrary,
  seedLibrary,
} from "../utils/seed";

test.describe("omnisync admin card", () => {
  test.describe.configure({ mode: "default" });

  test.beforeAll("seed both libraries", async ({ request }) => {
    test.setTimeout(120_000);
    await seedLibrary(request, fixturesDir(), FIXTURE_BOOKS.length);
    await seedAudiobookLibrary(
      request,
      audiobookFixturesDir(),
      FIXTURE_BOOKS.length + AUDIOBOOK_BOOK_COUNT - AUTO_ATTACHED_PAIRS,
    );
  });

  test("show the omnisync card in maintenance", async ({
    adminPage,
    omnisyncOff: _,
  }) => {
    const card = adminPage.maintenance.omnisync;

    await test.step("open maintenance", async () => {
      await adminPage.goto("maintenance");
    });

    await test.step("check the page, its nav and the card", async () => {
      await adminPage.assertDisplayedFor("maintenance");
      await adminPage.topNav.assertDisplayed();
      await expect(card.toggle).not.toBeChecked();
      await expect(card.state).toHaveText("Omnisync is off");
      // The download sentence leads only until some test installs the model, which stays.
      await expect(card.note).toContainText(
        "Nothing is matched until you ask for it on a book’s Files tab.",
      );
      await expect(card.details).toHaveCount(0);
    });
  });

  test("turn omnisync on", async ({
    adminPage,
    expectMutation,
    omnisyncOff: _,
  }) => {
    const card = adminPage.maintenance.omnisync;

    await test.step("open maintenance", async () => {
      await adminPage.goto("maintenance");
      await expect(card.toggle).toBeEnabled();
    });

    await test.step("flip the switch on", async () => {
      await expectMutation(omnisync.setEnabled(true), () => card.flip());
    });

    await test.step("check the model installs and matching is offered", async () => {
      await expect(card.toggle).toBeChecked();
      await expect(card.state).toHaveText("Omnisync is on");
      await expect(card.modelLine).toHaveText("Ready", { timeout: 30_000 });
      await expect(card.credit).toContainText("CC BY 4.0");
      await expect(card.note).toHaveText(
        "Turning it off stops and clears anything waiting. Books already matched stay matched.",
      );
    });
  });

  test("turn omnisync off with a book waiting", async ({
    adminPage,
    expectMutation,
    omnisyncOn: _,
    omnisyncStub,
    omnisyncRequests,
    queueBook,
    wordBook,
  }) => {
    const card = adminPage.maintenance.omnisync;

    await test.step("match one book, held, with another queued", async () => {
      omnisyncStub.hold(QUEUE_BOOK.narration.stem);
      const first = await omnisyncRequests.postGenerate(
        queueBook.uuid,
        queueBook.ebook.id,
        { file: queueBook.narration.id },
      );
      await expect(first, "queue the first book").toBeOK();
      const second = await omnisyncRequests.postGenerate(
        wordBook.uuid,
        wordBook.ebook.id,
        { file: wordBook.narrationA.id },
      );
      await expect(second, "queue the second book").toBeOK();
    });

    await test.step("check the card shows the running book and the queue", async () => {
      await adminPage.goto("maintenance");
      await expect(card.runningBook(QUEUE_BOOK.title)).toBeVisible();
      await expect(card.runningProgress).toHaveText("50%");
      await expect(card.waiting).toHaveText("1 book");
    });

    await test.step("flip the switch off and see what it drops", async () => {
      await card.flip();
      await expect(card.turnOffDialog).toContainText(
        `Matching ${QUEUE_BOOK.title} stops, and 1 waiting book is dropped. Books already matched stay matched.`,
      );
      await expect(card.toggle).toBeChecked();
    });

    await test.step("confirm", async () => {
      await expectMutation(omnisync.setEnabled(false), () =>
        card.confirmTurnOff(),
      );
    });

    await test.step("check the run stopped and the queue emptied", async () => {
      await expect(card.toggle).not.toBeChecked();
      await expect(card.state).toHaveText("Omnisync is off");
      await expect(card.details).toHaveCount(0);
    });
  });

  test("turn omnisync off with nothing waiting", async ({
    adminPage,
    expectMutation,
    omnisyncOn: _,
  }) => {
    const card = adminPage.maintenance.omnisync;

    await test.step("open maintenance", async () => {
      await adminPage.goto("maintenance");
      await expect(card.toggle).toBeChecked();
      await expect(card.running).toHaveCount(0);
    });

    await test.step("flip the switch off, unasked", async () => {
      await expectMutation(omnisync.setEnabled(false), () => card.flip());
    });

    await test.step("check it is off and promises no second download", async () => {
      await expect(card.turnOffDialog).toHaveCount(0);
      await expect(card.toggle).not.toBeChecked();
      await expect(card.note).toHaveText(
        "Nothing is matched until you ask for it on a book’s Files tab.",
      );
    });
  });

  test("keep the switch where it was when saving fails", async ({
    adminPage,
    expectMutation,
    omnisyncOff: _,
  }) => {
    const card = adminPage.maintenance.omnisync;

    await test.step("open maintenance", async () => {
      await adminPage.goto("maintenance");
      await expect(card.toggle).toBeEnabled();
    });

    await test.step("flip the switch against a failing server", async () => {
      await adminPage.forceServerError(omnisync.settingsRequest());
      await expectMutation(failing(omnisync.setEnabled(true)), () =>
        card.flip(),
      );
    });

    await test.step("check the card says why and stays off", async () => {
      await expect(card.switchError).toContainText("Couldn’t save it:");
      await expect(card.toggle).not.toBeChecked();
    });
  });
});
