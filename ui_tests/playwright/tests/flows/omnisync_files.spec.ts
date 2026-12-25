// The Omnisync line in a book's Files & Details tab, and an admin's
// Generate, Cancel, Regenerate and Remove, on the reserved Omnisync books (see
// fixtures/omnisync_books.ts). Maps come from the stub aligner the server runs
// (tools/omnisync-stub.mjs), and every test holds the `omnisync` lock, since
// the switch and the queue are server-wide.

import { omnisync } from "../contracts/omnisync";
import { AUDIOBOOK_BOOK_COUNT } from "../fixtures/audiobooks";
import { AUTO_ATTACHED_PAIRS } from "../fixtures/dual_format";
import { FIXTURE_BOOKS } from "../fixtures/epubs";
import { QUEUE_BOOK, WORD_BOOK } from "../fixtures/omnisync_books";
import { expect, test } from "../fixtures/omnisyncFixtures";
import { failing } from "../utils/api";
import {
  audiobookFixturesDir,
  fixturesDir,
  seedAudiobookLibrary,
  seedLibrary,
} from "../utils/seed";

test.describe("omnisync in files and details", () => {
  // One worker, in order: each test waits on the lock anyway.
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

  test("show the word-by-word line in the files tab", async ({
    bookDetailPage,
    omnisyncOn: _,
    wordBook,
  }) => {
    const { omnisync: row } = bookDetailPage;

    await test.step("open the book's files", async () => {
      await bookDetailPage.goto(wordBook.uuid);
      await bookDetailPage.openTab("Files & Details");
    });

    await test.step("check the page, its nav and the line", async () => {
      await bookDetailPage.assertDisplayedFor(wordBook.uuid);
      await bookDetailPage.topNav.assertDisplayed();
      await expect(row.lines).toHaveText(["Not matched word by word yet."]);
      await expect(row.generateButton).toHaveText("Generate Omnisync Map");
      await expect(row.removeButton).toHaveCount(0);
    });
  });

  test("generate a map through the dialog, waiting its turn", async ({
    bookDetailPage,
    expectMutation,
    omnisyncOn: _,
    omnisyncStub,
    omnisyncRequests,
    queueBook,
    wordBook,
  }) => {
    const { omnisync: row } = bookDetailPage;
    const { ebook, narrationA } = wordBook;

    await test.step("start matching another book, held halfway", async () => {
      omnisyncStub.hold(QUEUE_BOOK.narration.stem);
      omnisyncStub.hold(WORD_BOOK.narrationA.stem);
      const queued = await omnisyncRequests.postGenerate(
        queueBook.uuid,
        queueBook.ebook.id,
        { file: queueBook.narration.id },
      );
      await expect(queued, "queue the other book").toBeOK();
    });

    await test.step("open the generate dialog", async () => {
      await bookDetailPage.goto(wordBook.uuid);
      await bookDetailPage.openTab("Files & Details");
      await row.openGenerate();
      await expect(row.generateDialog).toBeVisible();
      await expect(row.confirmGenerateButton).toBeDisabled();
    });

    await test.step("pick the EPUB and the first narration", async () => {
      await row.pickEbook(ebook.label);
      await row.pickAudioFile(narrationA.label);
      await expect(row.cost).toContainText("One book is matched at a time.");
      await expectMutation(
        omnisync.generate(ebook.id, { file: narrationA.id }),
        () => row.confirmGenerate(),
      );
    });

    await test.step("check it waits behind the other book", async () => {
      await expect(row.generateDialog).toHaveCount(0);
      await expect(row.lines).toHaveText(["Waiting to match · 1 ahead"]);
      await expect(row.generateButton).toHaveCount(0);
      await expect(row.removeButton).toHaveCount(0);
      await expect(row.cancelButton).toBeVisible();
    });

    await test.step("check it shows how far along it is", async () => {
      omnisyncStub.release(QUEUE_BOOK.narration.stem);
      await expect(row.lines).toHaveText(["Matching · 50%"], {
        timeout: 15_000,
      });
      await expect(row.progress).toHaveJSProperty("value", 0.5);
    });

    await test.step("check it names the matched pair", async () => {
      omnisyncStub.release(WORD_BOOK.narrationA.stem);
      await expect(row.lines).toHaveText(
        [`Matched word by word · ${ebook.label} with ${narrationA.label}`],
        { timeout: 15_000 },
      );
      await expect(row.regenerateButton).toBeVisible();
      await expect(row.removeButton).toBeVisible();
    });
  });

  test("regenerate the map over all files", async ({
    bookDetailPage,
    expectMutation,
    mapBook,
    omnisyncOn: _,
    wordBook,
  }) => {
    const { omnisync: row } = bookDetailPage;
    const { ebook, narrationA } = wordBook;

    await test.step("match the first narration", async () => {
      await mapBook(wordBook, { file: narrationA.id });
    });

    await test.step("open regenerate on the current pair", async () => {
      await bookDetailPage.goto(wordBook.uuid);
      await bookDetailPage.openTab("Files & Details");
      await row.openRegenerate();
      await expect(row.regenerateDialog).toBeVisible();
      await expect(row.ebookChoice(ebook.label)).toBeChecked();
      await expect(row.audioFileChoice(narrationA.label)).toBeChecked();
    });

    await test.step("pick all files and generate", async () => {
      await row.pickAllFiles();
      await expectMutation(omnisync.generate(ebook.id, { all: true }), () =>
        row.confirmGenerate(),
      );
    });

    await test.step("check the line names all files", async () => {
      await expect(row.lines).toHaveText(
        [`Matched word by word · ${ebook.label} with all files`],
        { timeout: 15_000 },
      );
    });
  });

  test("cancel a regeneration and keep the map", async ({
    bookDetailPage,
    expectMutation,
    mapBook,
    omnisyncOn: _,
    omnisyncStub,
    omnisyncRequests,
    wordBook,
  }) => {
    const { omnisync: row } = bookDetailPage;
    const { ebook, narrationA } = wordBook;

    await test.step("match the first narration, then start again, held", async () => {
      await mapBook(wordBook, { file: narrationA.id });
      omnisyncStub.hold(WORD_BOOK.narrationA.stem);
      const again = await omnisyncRequests.postGenerate(
        wordBook.uuid,
        ebook.id,
        { file: narrationA.id },
      );
      await expect(again, "queue the regeneration").toBeOK();
    });

    await test.step("ask to cancel it", async () => {
      await bookDetailPage.goto(wordBook.uuid);
      await bookDetailPage.openTab("Files & Details");
      await expect(row.cancelButton).toBeVisible({ timeout: 15_000 });
      await expect(row.removeButton).toHaveCount(0);
      await row.cancel();
      await expect(row.cancelDialog).toContainText("Stop matching this book?");
      await expect(row.keepMatchingButton).toHaveText("Keep matching");
    });

    await test.step("confirm", async () => {
      await expectMutation(omnisync.cancel(), () => row.confirmCancel());
    });

    await test.step("check the match stopped and the map is still in use", async () => {
      await expect(row.cancelDialog).toHaveCount(0);
      await expect(row.lines).toHaveText([
        `Matched word by word · ${ebook.label} with ${narrationA.label}`,
      ]);
      await expect(row.regenerateButton).toBeVisible();
      await expect(row.removeButton).toBeVisible();
    });
  });

  test("remove the map", async ({
    bookDetailPage,
    expectMutation,
    mapBook,
    omnisyncOn: _,
    wordBook,
  }) => {
    const { omnisync: row } = bookDetailPage;

    await test.step("match the first narration", async () => {
      await mapBook(wordBook, { file: wordBook.narrationA.id });
    });

    await test.step("ask to remove the map", async () => {
      await bookDetailPage.goto(wordBook.uuid);
      await bookDetailPage.openTab("Files & Details");
      await row.remove();
      await expect(row.removeDialog).toContainText("Remove the Omnisync map?");
    });

    await test.step("confirm", async () => {
      await expectMutation(omnisync.remove(), () => row.confirmRemove());
    });

    await test.step("check the book is no longer matched", async () => {
      await expect(row.removeDialog).toHaveCount(0);
      await expect(row.lines).toHaveText(["Not matched word by word yet."]);
      await expect(row.generateButton).toBeVisible();
      await expect(row.removeButton).toHaveCount(0);
    });
  });

  test("say why a generate was refused", async ({
    bookDetailPage,
    expectMutation,
    omnisyncOn: _,
    wordBook,
  }) => {
    const { omnisync: row } = bookDetailPage;
    const { ebook, narrationB } = wordBook;

    await test.step("pick a pair", async () => {
      await bookDetailPage.goto(wordBook.uuid);
      await bookDetailPage.openTab("Files & Details");
      await row.openGenerate();
      await row.pickEbook(ebook.label);
      await row.pickAudioFile(narrationB.label);
    });

    await test.step("generate against a failing server", async () => {
      await bookDetailPage.forceServerError(omnisync.generateRequest());
      await expectMutation(
        failing(omnisync.generate(ebook.id, { file: narrationB.id })),
        () => row.confirmGenerate(),
      );
    });

    await test.step("check the dialog stays open and says why", async () => {
      await expect(row.generateError).toContainText("Couldn’t start it:");
      await expect(row.generateDialog).toBeVisible();
    });
  });

  test("say how much lined up when a match fails", async ({
    bookDetailPage,
    omnisyncOn: _,
    omnisyncStub,
    omnisyncRequests,
    wordBook,
  }) => {
    const { omnisync: row } = bookDetailPage;

    await test.step("match a narration that lines up too little", async () => {
      omnisyncStub.reportCoverage(WORD_BOOK.narrationB.stem, 0.41);
      const queued = await omnisyncRequests.postGenerate(
        wordBook.uuid,
        wordBook.ebook.id,
        { file: wordBook.narrationB.id },
      );
      await expect(queued, "queue the map").toBeOK();
    });

    await test.step("open the book's files", async () => {
      await bookDetailPage.goto(wordBook.uuid);
      await bookDetailPage.openTab("Files & Details");
    });

    await test.step("check the line says how much lined up", async () => {
      await expect(row.lines).toHaveText(
        ["Couldn’t match · only 41% of the text lined up"],
        { timeout: 15_000 },
      );
      await expect(row.generateButton).toBeVisible();
    });
  });

  test("say the audio lined up too little when a match fails on it", async ({
    bookDetailPage,
    omnisyncOn: _,
    omnisyncStub,
    omnisyncRequests,
    wordBook,
  }) => {
    const { omnisync: row } = bookDetailPage;

    await test.step("match a narration whose audio lines up too little", async () => {
      omnisyncStub.reportAudio(WORD_BOOK.narrationB.stem, 0.6);
      const queued = await omnisyncRequests.postGenerate(
        wordBook.uuid,
        wordBook.ebook.id,
        { file: wordBook.narrationB.id },
      );
      await expect(queued, "queue the map").toBeOK();
    });

    await test.step("open the book's files", async () => {
      await bookDetailPage.goto(wordBook.uuid);
      await bookDetailPage.openTab("Files & Details");
    });

    await test.step("check the line says how much of the audio lined up", async () => {
      await expect(row.lines).toHaveText(
        ["Couldn’t match · only 60% of the audio lined up"],
        { timeout: 15_000 },
      );
    });
  });

  test("say an abridged map is abridged, with its share of the text", async ({
    bookDetailPage,
    omnisyncOn: _,
    omnisyncStub,
    omnisyncRequests,
    wordBook,
  }) => {
    const { omnisync: row } = bookDetailPage;
    const { ebook, narrationA } = wordBook;

    await test.step("match a narration that leaves text out", async () => {
      omnisyncStub.reportCoverage(WORD_BOOK.narrationA.stem, 0.64);
      const queued = await omnisyncRequests.postGenerate(
        wordBook.uuid,
        ebook.id,
        { file: narrationA.id },
      );
      await expect(queued, "queue the map").toBeOK();
    });

    await test.step("open the book's files", async () => {
      await bookDetailPage.goto(wordBook.uuid);
      await bookDetailPage.openTab("Files & Details");
    });

    await test.step("check the line says abridged, with the share and the pair", async () => {
      await expect(row.lines).toHaveText(
        [
          `Matched, abridged · 64% of the text · ${ebook.label} with ${narrationA.label}`,
        ],
        { timeout: 15_000 },
      );
      await expect(row.regenerateButton).toBeVisible();
      await expect(row.removeButton).toBeVisible();
    });
  });

  test("show the line without controls to a reader who isn't an admin", async ({
    readerBookDetailPage,
    mapBook,
    omnisyncOn: _,
    wordBook,
  }) => {
    const { omnisync: row } = readerBookDetailPage;
    const { ebook, narrationA } = wordBook;

    await test.step("match the first narration", async () => {
      await mapBook(wordBook, { file: narrationA.id });
    });

    await test.step("open the book's files as the reader", async () => {
      await readerBookDetailPage.goto(wordBook.uuid);
      await readerBookDetailPage.openTab("Files & Details");
    });

    await test.step("check the line shows and the controls don't", async () => {
      await expect(row.lines).toHaveText([
        `Matched word by word · ${ebook.label} with ${narrationA.label}`,
      ]);
      await expect(row.generateButton).toHaveCount(0);
      await expect(row.regenerateButton).toHaveCount(0);
      await expect(row.removeButton).toHaveCount(0);
    });
  });
});
