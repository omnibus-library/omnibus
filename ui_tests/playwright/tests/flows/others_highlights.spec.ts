// Another reader's shared highlight in the web reader: the second reader shares one
// with everyone, and the worker's reader comes across it on the page. What a line
// covers and what its list groups is `web_glue/shared_highlights.spec.ts`.

import { account } from "../contracts/account";
import { highlights } from "../contracts/highlights";
import { progress } from "../contracts/progress";
import { buildHighlight, type PagePassage } from "../data/highlights";
import { savedCfi } from "../data/progress";
import { FIXTURE_BOOKS } from "../fixtures/epubs";
import type { ExpectMutation } from "../fixtures/pageFixtures";
import { expect, test } from "../fixtures/readerFixtures";
import { type EpubReaderPage, PAGE_LABEL } from "../pages/EpubReaderPage";
import { fetchBookUuidByTitle } from "../utils/ebooks";
import { fixturesDir, seedLibrary } from "../utils/seed";

// Reserved: what is shared on it with everyone shows for every reader, so no other
// spec may open it in the reader.
const BOOK = FIXTURE_BOOKS.find((b) => b.slug === "charles-frohman")!;
// How far in the words are: far enough for a page before them, and at most this far,
// since the front matter's plates and titles hold no paragraph.
const TURNS = 3;
const MOST_TURNS = 15;

/** Opens the book and turns a few pages, on to one that holds a paragraph: some of its words, and a page `before` them. */
async function readTo(
  uuid: string,
  reader: EpubReaderPage,
  expectMutation: ExpectMutation,
): Promise<PagePassage & { before: string }> {
  await reader.goto(uuid);
  await expect
    .poll(() => reader.pageLabel(), { timeout: 45_000 })
    .toMatch(PAGE_LABEL);
  let before = "";
  for (let turn = 0; turn < MOST_TURNS; turn++) {
    const { request: save } = await expectMutation(progress.save(), () =>
      reader.turnPage(),
    );
    before ||= savedCfi(save);
    const words = await reader.section.passageOnPage(savedCfi(save));
    if (words && turn >= TURNS) return { ...words, before };
  }
  throw new Error(`no paragraph within ${MOST_TURNS} page turns`);
}

test.describe("others' highlights in the reader", () => {
  // Shared with everyone, so one test's highlight would show in the other's page.
  test.describe.configure({ mode: "serial" });

  test.beforeAll("seed the library", async ({ request }) => {
    await seedLibrary(request, fixturesDir(), FIXTURE_BOOKS.length);
  });

  // A cold open of a long book, two more opens and seven awaited page turns.
  test("come across another reader's highlight, highlight the same words and hide it", async ({
    epubReaderPage,
    bookDetailPage,
    secondReaderAccount,
    secondReaderHighlightsRequests,
    readerHighlightsRequests,
    expectMutation,
    request,
    keepOthersHighlights: _keep,
  }) => {
    test.setTimeout(180_000);
    const { sharedHighlights } = epubReaderPage;
    const uuid = await fetchBookUuidByTitle(request, BOOK.title);
    const note = "He says it twice.";
    let made: number | null = null;
    let sharedId = 0;

    const passage = await test.step("find words a few pages in", () =>
      readTo(uuid, epubReaderPage, expectMutation));

    await test.step("share them as the second reader, with a note", async () => {
      const created = await secondReaderHighlightsRequests.postHighlight(
        buildHighlight(uuid, {
          epub_cfi_range: passage.cfi,
          text: passage.text,
          color: "rose",
          audience: { audience: "everyone", club_ids: [] },
        }),
      );
      await expect(created).toBeOK();
      sharedId = (await created.json()).id;
      await expect(
        await secondReaderHighlightsRequests.patchHighlightNote(sharedId, note),
      ).toBeOK();
    });

    try {
      await test.step("open a page before them: the highlight is only counted", async () => {
        const heard = await epubReaderPage.gotoPassageHearing(
          uuid,
          passage.before,
        );
        expect(heard).toMatchObject({ notes: [], locked_count: 1 });
        await expect(sharedHighlights.lines).toHaveCount(0);
      });

      await test.step("reopen the page: the words are marked", async () => {
        await bookDetailPage.goto(uuid);
        await epubReaderPage.goto(uuid);
        await expect(sharedHighlights.lines).toHaveCount(1);
        await expect(sharedHighlights.list).toHaveCount(0);
      });

      await test.step("click them: the list names the reader and their note", async () => {
        await epubReaderPage.section.clickPassage(passage);
        await expect(sharedHighlights.notes).toHaveCount(1);
        await expect(sharedHighlights.notes).toContainText(
          secondReaderAccount.username,
        );
        await expect(sharedHighlights.notes).toContainText(note);
        await expect(sharedHighlights.notes).toContainText("Everyone");
        await epubReaderPage.closeWithEscape();
        await expect(sharedHighlights.list).toHaveCount(0);
      });

      await test.step("highlight the same words by dragging over them", async () => {
        await epubReaderPage.section.dragAcross(passage);
        await expect(epubReaderPage.selection.root).toBeVisible();
        await expect(sharedHighlights.list).toHaveCount(0);
        const { response } = await expectMutation(highlights.create(), () =>
          epubReaderPage.selection.highlight("green"),
        );
        made = (await response.json()).id;
        await expect
          .poll(() => sharedHighlights.ownHighlightCount())
          .toBeGreaterThan(0);
        await expect(sharedHighlights.lines).toHaveCount(1);
      });

      await test.step("choose None: only the reader's own stays, after a reload too", async () => {
        await epubReaderPage.openDisplayPanel();
        await expectMutation(account.othersHighlights("none"), () =>
          epubReaderPage.displayPanel.choose("Others’ highlights", "None"),
        );
        await expect(sharedHighlights.lines).toHaveCount(0);
        await bookDetailPage.goto(uuid);
        await epubReaderPage.goto(uuid);
        await expect
          .poll(() => sharedHighlights.ownHighlightCount())
          .toBeGreaterThan(0);
        await expect(sharedHighlights.lines).toHaveCount(0);
      });
    } finally {
      if (made !== null) {
        await readerHighlightsRequests.deleteHighlight(made);
      }
      await secondReaderHighlightsRequests.deleteHighlight(sharedId);
    }
  });

  test("open another reader's highlight from the book page without losing your place", async ({
    epubReaderPage,
    bookDetailPage,
    secondReaderHighlightsRequests,
    expectMutation,
    request,
  }) => {
    test.setTimeout(180_000);
    const uuid = await fetchBookUuidByTitle(request, BOOK.title);
    let sharedId = 0;

    const passage = await test.step("read past some words", async () => {
      const words = await readTo(uuid, epubReaderPage, expectMutation);
      for (let turn = 0; turn < 3; turn++) {
        await expectMutation(progress.save(), () => epubReaderPage.turnPage());
      }
      return words;
    });

    await test.step("share them as the second reader", async () => {
      const created = await secondReaderHighlightsRequests.postHighlight(
        buildHighlight(uuid, {
          epub_cfi_range: passage.cfi,
          text: passage.text,
          audience: { audience: "everyone", club_ids: [] },
        }),
      );
      await expect(created).toBeOK();
      sharedId = (await created.json()).id;
    });

    try {
      const saves =
        await test.step("open them from the Highlights tab", async () => {
          await bookDetailPage.goto(uuid);
          await bookDetailPage.openTab("Highlights");
          const card = bookDetailPage.savedPassageCard(passage.text);
          const recorded = epubReaderPage.recordProgressSaves();
          await card.openInBook();
          await epubReaderPage.assertDisplayed();
          return recorded;
        });

      await test.step("check they are marked, and the place is where it was", async () => {
        await expect(epubReaderPage.sharedHighlights.lines).toHaveCount(1);
        expect(saves, "opening a passage saves no position").toEqual([]);
      });

      await test.step("check reading on from there saves", async () => {
        await expectMutation(progress.save(), () => epubReaderPage.turnPage());
      });
    } finally {
      await secondReaderHighlightsRequests.deleteHighlight(sharedId);
    }
  });
});
