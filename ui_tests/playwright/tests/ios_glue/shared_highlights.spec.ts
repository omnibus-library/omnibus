import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import type { AnnotationTap } from "../data/iosGlue";
import { buildChapterEpub } from "../data/iosGlue";
import type { Quote } from "../data/webGlue";
import { expect, test } from "../fixtures/pageFixtures";
import type { IosGluePage } from "../pages/IosGluePage";

const PROSE = Array.from(
  { length: 14 },
  (_, i) =>
    `<p id="more${i}">Further along the quay, lamp ${i} burned over the weed and the ropes, and the boats rode high against the wall until the gulls went inland.</p>`,
).join("");
const CHAPTER = `
<p id="one">The lamps along the quay were lit. Nobody said a word about it. The tide came in the way bad news does, quietly, over the stones.</p>
<p id="two">Boats rode high against the wall. <a id="link" href="#one">See the lamps</a> once more. Gulls went inland for the night.</p>
${PROSE}
`;

const LIT: Quote = { id: "one", from: "The lamps", to: "were lit." };
const SAID: Quote = { id: "one", from: "Nobody", to: "about it." };
const TIDE: Quote = { id: "one", from: "The tide", to: "stones." };
const LINK: Quote = { id: "two", from: "See", to: "lamps" };

const REPO = resolve(__dirname, "..", "..", "..", "..");
const scriptIn = (directory: string): string =>
  readFileSync(resolve(REPO, directory, "shared-highlights.js"), "utf8");

/** What a tap on `word` reports. */
async function tapOn(
  glue: IosGluePage,
  id: string,
  word: string,
): Promise<AnnotationTap> {
  const before = (await glue.annotationTaps()).length;
  await glue.tapWord(id, word);
  await expect
    .poll(async () => (await glue.annotationTaps()).length)
    .toBe(before + 1);
  return (await glue.annotationTaps()).at(-1)!;
}

/** Checks the dots sit just under each row of `quote`, wherever the page has moved it. */
async function expectDotsUnder(glue: IosGluePage, quote: Quote) {
  await expect
    .poll(async () => {
      const [line] = await glue.drawnLines();
      const boxes = await glue.textBoxes(quote);
      return boxes.map((box, i) => {
        const row = line?.rows[i];
        return (
          row !== undefined &&
          Math.abs(row.left - box.left) < 2 &&
          Math.abs(row.right - box.right) < 2 &&
          row.y > box.bottom &&
          row.y - box.bottom < 5
        );
      });
    })
    .toEqual((await glue.textBoxes(quote)).map(() => true));
}

test("draw others' highlights with the script the web reader draws them with", () => {
  expect(scriptIn("omnibus-ios/omnibus/Reader/Web")).toBe(
    scriptIn("frontend-js/src/vendor/reader"),
  );
});

test.describe("others' highlights in the ios reader", () => {
  test.use({ viewport: { width: 402, height: 874 }, hasTouch: true });

  test.beforeEach("open a chapter", async ({ iosGluePage }) => {
    await iosGluePage.openBook(await buildChapterEpub(CHAPTER), {
      lineHeight: 1.6,
    });
  });

  test("say where the page on screen ends", async ({ iosGluePage }) => {
    await iosGluePage.waitForFirstRelocate();
    const relocate = (await iosGluePage.relocates()).at(-1)!;
    expect(relocate.endCfi).toMatch(/^epubcfi\(\/6\/2/);
    expect(relocate.endCfi).not.toBe(relocate.cfi);
  });

  test.describe("beside the reader's own highlight", () => {
    test("dot below the solid line of a highlight with a note, on every row", async ({
      iosGluePage,
    }) => {
      const { cfi } = await iosGluePage.passage(SAID);
      await iosGluePage.addOwnHighlight(cfi, "amber", true);
      await iosGluePage.markPassages([SAID]);

      const solid = await iosGluePage.noteLineFeet();
      const [dotted] = await iosGluePage.drawnLines();
      expect(solid.length).toBeGreaterThan(0);
      expect(dotted?.rows).toHaveLength(solid.length);
      for (const [i, foot] of solid.entries()) {
        // Half of the solid line's 2 px and half of a dot, with the page between them.
        expect(dotted!.rows[i]!.y - foot).toBeGreaterThan(2);
        expect(dotted!.rows[i]!.y - foot).toBeLessThan(5);
      }
    });

    test("leave each other alone on exactly the same words", async ({
      iosGluePage,
    }) => {
      const { cfi } = await iosGluePage.passage(SAID);
      await iosGluePage.addOwnHighlight(cfi, "amber", true);
      await iosGluePage.markPassages([SAID, SAID]);

      await test.step("draw two readers' highlights as one line that lists both", async () => {
        expect(await iosGluePage.drawnLines()).toHaveLength(1);
        const tap = await tapOn(iosGluePage, "one", "word");
        expect(tap.line?.ids).toEqual([2, 1]);
      });

      await test.step("open and close the list", async () => {
        await iosGluePage.openSharedHighlight(1);
        expect((await iosGluePage.drawnLines())[0]?.open).toBe(true);
        await iosGluePage.openSharedHighlight(null);
        expect((await iosGluePage.drawnLines())[0]?.open).toBe(false);
        expect(await iosGluePage.ownHighlightColors()).toEqual(["amber"]);
      });

      await test.step("recolour, then clear, the reader's own", async () => {
        await iosGluePage.removeOwnHighlight(cfi);
        await iosGluePage.addOwnHighlight(cfi, "blue");
        expect(await iosGluePage.ownHighlightColors()).toEqual(["blue"]);
        await iosGluePage.clearOwnHighlights();
        expect(await iosGluePage.ownHighlightColors()).toEqual([]);
        expect(await iosGluePage.drawnLines()).toHaveLength(1);
      });

      await test.step("clear others'", async () => {
        await iosGluePage.addOwnHighlight(cfi, "rose");
        await iosGluePage.setSharedHighlights([]);
        expect(await iosGluePage.drawnLines()).toEqual([]);
        expect(await iosGluePage.ownHighlightColors()).toEqual(["rose"]);
      });
    });
  });

  test.describe("what a tap reports", () => {
    test("report the line with the reader's own highlight at that word", async ({
      iosGluePage,
    }) => {
      const own = await iosGluePage.passage(SAID);
      await iosGluePage.addOwnHighlight(own.cfi, "amber");
      await iosGluePage.markPassages([
        { ...LIT, to: SAID.to },
        [LIT, { hasNote: false }],
      ]);

      const both = await tapOn(iosGluePage, "one", "word");
      expect(both.cfiRange).toBe(own.cfi);
      expect(both.rects.length).toBeGreaterThan(0);
      expect(both.line?.ids).toEqual([2, 1]);
      expect(both.line?.passages).toEqual([
        {
          ids: [1],
          text: "The lamps along the quay were lit. Nobody said a word about it.",
        },
      ]);
      expect(both.line?.rects.length).toBeGreaterThan(0);

      const others = await tapOn(iosGluePage, "one", "lamps");
      expect(others.cfiRange).toBeNull();
      expect(others.rects).toEqual([]);
      expect(others.line?.ids).toEqual([2, 1]);
    });

    test("report the reader's own highlight alone off every line", async ({
      iosGluePage,
    }) => {
      const own = await iosGluePage.passage(TIDE);
      await iosGluePage.addOwnHighlight(own.cfi, "amber");
      await iosGluePage.markPassages([LIT]);
      const tap = await tapOn(iosGluePage, "one", "quietly");
      expect(tap.cfiRange).toBe(own.cfi);
      expect(tap.line).toBeNull();
    });

    test("leave the bars to a tap off every highlight", async ({
      iosGluePage,
    }) => {
      await iosGluePage.markPassages([LIT]);
      await iosGluePage.tapWord("more3", "burned");
      await expect.poll(() => iosGluePage.chromeToggles()).toBe(1);
      expect(await iosGluePage.annotationTaps()).toEqual([]);
    });

    test("follow a link on a line rather than open its list", async ({
      iosGluePage,
    }) => {
      await iosGluePage.markPassages([LINK]);
      await iosGluePage.tapWord("two", "See");
      await iosGluePage.waitOutRelocateDebounce();
      expect(await iosGluePage.annotationTaps()).toEqual([]);
    });

    test("select from a hold on a line without opening its list", async ({
      iosGluePage,
    }) => {
      await iosGluePage.markPassages([SAID]);
      await iosGluePage.holdWord("one", "word");
      await expect
        .poll(async () => (await iosGluePage.settledSelection()).text)
        .toBe("word");
      expect(await iosGluePage.annotationTaps()).toEqual([]);
      expect(await iosGluePage.drawnLines()).toHaveLength(1);
    });
  });

  test.describe("as the page changes", () => {
    test("follow the words when the type grows", async ({ iosGluePage }) => {
      await iosGluePage.markPassages([SAID]);
      await iosGluePage.setFontSize(25);
      await expectDotsUnder(iosGluePage, SAID);
    });

    test("take the theme's text colour and follow it", async ({
      iosGluePage,
    }) => {
      await iosGluePage.markPassages([LIT]);
      expect(await iosGluePage.dotColor()).toBe("rgb(42, 39, 37)");
      await iosGluePage.setTheme("dark");
      expect(await iosGluePage.dotColor()).toBe("rgb(245, 243, 240)");
    });

    test("move with a page the host is looking past", async ({
      iosGluePage,
    }) => {
      await iosGluePage.markPassages([SAID]);
      await expectDotsUnder(iosGluePage, SAID);
      expect(await iosGluePage.peek(1)).toBe(true);
      await expectDotsUnder(iosGluePage, SAID);
      await iosGluePage.unpeek();
      await expectDotsUnder(iosGluePage, SAID);
    });
  });
});
