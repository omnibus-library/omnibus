// Moving from the ebook to the audiobook on a book matched word by word: the
// player starts on the word the reading position is in, for a reader whose
// link plays the narration the map covers, and syncs by the existing tiers for
// one linked to the other narration. The book is the reserved "Word for Word"
// (fixtures/omnisync_books.ts), whose map the stub aligner times word by word;
// every test holds the `omnisync` lock.

import type { AudioResume } from "../data/omnisync";
import { AUDIOBOOK_BOOK_COUNT } from "../fixtures/audiobooks";
import { AUTO_ATTACHED_PAIRS } from "../fixtures/dual_format";
import { FIXTURE_BOOKS } from "../fixtures/epubs";
import {
  paragraphCfi,
  paragraphStartSeconds,
} from "../fixtures/omnisync_books";
import { expect, test } from "../fixtures/omnisyncFixtures";
import {
  audiobookFixturesDir,
  fixturesDir,
  seedAudiobookLibrary,
  seedLibrary,
} from "../utils/seed";

/** The paragraph the reader reads to: its first word starts at 16.2s. */
const PARAGRAPH = 5;

test.describe("omnisync across formats", () => {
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

  test("show the player on a book matched word by word", async ({
    listenPage,
    mapBook,
    omnisyncOn: _,
    wordBook,
  }) => {
    await test.step("match the first narration", async () => {
      await mapBook(wordBook, { file: wordBook.narrationA.id });
    });

    await test.step("open the player", async () => {
      await listenPage.goto(wordBook.uuid);
    });

    await test.step("check the player and its transport", async () => {
      await listenPage.assertDisplayed();
      await expect(listenPage.seekSlider).toBeVisible();
    });
  });

  test("start the player on the word the reader reached", async ({
    crossFormatRequests,
    eventClock,
    linkedBookUuids,
    listenPage,
    mapBook,
    omnisyncOn: _,
    progressRequests,
    wordBook,
  }) => {
    const { uuid, narrationA } = wordBook;
    const word = paragraphStartSeconds(PARAGRAPH);

    await test.step("match the first narration", async () => {
      await mapBook(wordBook, { file: narrationA.id });
    });

    await test.step("link the formats, reading along with that narration", async () => {
      const linked = await crossFormatRequests.postNarrationsLink(
        uuid,
        narrationA.id,
      );
      await expect(linked, "link the formats").toBeOK();
      linkedBookUuids.add(uuid);
    });

    await test.step("read to the start of a paragraph", async () => {
      eventClock.reanchor();
      const read = await progressRequests.postEpubCfiAt(
        uuid,
        paragraphCfi(PARAGRAPH),
        eventClock.next(),
      );
      await expect(read, "save the reading position").toBeOK();
    });

    await test.step("check the server maps it onto that word", async () => {
      const read = await crossFormatRequests.getAudioResume(uuid);
      await expect(read, "read the resume").toBeOK();
      const resume: AudioResume = await read.json();
      expect(resume.candidate?.word_matched).toBe(true);
      expect(resume.candidate?.book_file_id).toBe(narrationA.id);
      expect(resume.candidate?.audio_position_seconds).toBeCloseTo(word, 2);
    });

    await test.step("open the player", async () => {
      await listenPage.goto(uuid);
    });

    // The slider steps by whole seconds.
    await test.step("check it starts on that word", async () => {
      await expect
        .poll(() => listenPage.seekPosition(), { timeout: 15_000 })
        .toBe(Math.round(word));
    });
  });

  test("sync by chapter for a reader linked to the other narration", async ({
    eventClock,
    mapBook,
    omnisyncOn: _,
    readerCrossFormatRequests,
    readerLinkedBookUuids,
    readerListenPage,
    readerProgressRequests,
    wordBook,
  }) => {
    const { uuid, narrationA, narrationB } = wordBook;
    let mapped = 0;

    await test.step("match the first narration", async () => {
      await mapBook(wordBook, { file: narrationA.id });
    });

    await test.step("link the formats as the reader, with the second narration", async () => {
      const linked = await readerCrossFormatRequests.postNarrationsLink(
        uuid,
        narrationB.id,
      );
      await expect(linked, "link the formats").toBeOK();
      readerLinkedBookUuids.add(uuid);
    });

    await test.step("read to the same paragraph", async () => {
      eventClock.reanchor();
      const read = await readerProgressRequests.postEpubCfiAt(
        uuid,
        paragraphCfi(PARAGRAPH),
        eventClock.next(),
      );
      await expect(read, "save the reading position").toBeOK();
    });

    await test.step("check the server maps it without the word map", async () => {
      const read = await readerCrossFormatRequests.getAudioResume(uuid);
      await expect(read, "read the resume").toBeOK();
      const resume: AudioResume = await read.json();
      expect(resume.candidate?.word_matched ?? false).toBe(false);
      expect(resume.candidate?.confidence).not.toBe("user_anchored");
      expect(resume.candidate?.book_file_id).toBe(narrationB.id);
      mapped = resume.candidate?.audio_position_seconds ?? -1;
      expect(Math.round(mapped)).not.toBe(
        Math.round(paragraphStartSeconds(PARAGRAPH)),
      );
    });

    await test.step("open the player as the reader", async () => {
      await readerListenPage.goto(uuid);
    });

    await test.step("check it starts where the chapter mapping put it", async () => {
      await expect
        .poll(() => readerListenPage.seekPosition(), { timeout: 15_000 })
        .toBe(Math.round(mapped));
    });
  });
});
