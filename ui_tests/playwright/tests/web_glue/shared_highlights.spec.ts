import { buildChapterEpub } from "../data/iosGlue";
import type { Quote, SharedMark } from "../data/webGlue";
import { expect, test } from "../fixtures/pageFixtures";
import type { WebGluePage } from "../pages/WebGluePage";

const CHAPTER = `
<p id="one">The lamps along the quay were lit. Nobody said a word about it. The tide came in the way bad news does, quietly, over the stones.</p>
<p id="two">Boats rode high <em>against the</em> wall. <a id="link" href="#one">See the lamps</a> once more. Gulls went inland for the night, and the harbour was left to the rain.</p>
<p id="three">I measured it twice against the third step and both times it came out the same, so I wrote the date beside it.</p>
`;

const LIT: Quote = { id: "one", from: "The lamps", to: "were lit." };
const SAID: Quote = { id: "one", from: "Nobody", to: "about it." };
const TIDE: Quote = { id: "one", from: "The tide", to: "stones." };
const THREE_SENTENCES = [LIT, SAID, TIDE] as const;
/** Opens the paragraph after the one `TIDE` closes. */
const BOATS: Quote = { id: "two", from: "Boats", to: "high " };

/** A shared highlight on `quote`, with a note unless told otherwise. */
async function mark(
  glue: WebGluePage,
  id: number,
  quote: Quote,
  over: Partial<SharedMark> = {},
): Promise<SharedMark> {
  const passage = await glue.passage(quote);
  return { id, createdAt: id, hasNote: true, ...passage, ...over };
}

async function show(
  glue: WebGluePage,
  quotes: readonly (Quote | [Quote, Partial<SharedMark>])[],
): Promise<void> {
  const marks: SharedMark[] = [];
  for (const [i, entry] of quotes.entries()) {
    const [quote, over] = Array.isArray(entry) ? entry : [entry, {}];
    marks.push(await mark(glue, i + 1, quote, over));
  }
  await glue.setSharedHighlights(marks);
}

const spanning = (from: Quote, to: Quote): Quote => ({
  id: from.id,
  from: from.from,
  to: to.to,
  toId: to.toId ?? to.id,
});

/** The line a click on `word` reports. */
async function lineAt(glue: WebGluePage, id: string, word: string) {
  const before = (await glue.taps()).length;
  await glue.clickWord(id, word);
  await expect
    .poll(async () => (await glue.taps()).length)
    .toBeGreaterThan(before);
  return (await glue.taps()).at(-1);
}

test.describe("others' highlights on the web reader's page", () => {
  test.use({ viewport: { width: 640, height: 900 } });

  test.beforeEach("open a chapter", async ({ webGluePage }) => {
    await webGluePage.openBook(await buildChapterEpub(CHAPTER));
  });

  test.describe("lines", () => {
    test("draw a row of dots under each row of the words and nowhere else", async ({
      webGluePage,
    }) => {
      const quote: Quote = {
        id: "three",
        from: "I measured",
        to: "beside it.",
      };
      await show(webGluePage, [quote]);

      const [line, ...others] = await webGluePage.drawnLines();
      expect(others).toEqual([]);
      const boxes = await webGluePage.textBoxes(quote);
      expect(line?.rows).toHaveLength(boxes.length);
      expect(boxes.length).toBeGreaterThan(1);
      for (const [i, row] of (line?.rows ?? []).entries()) {
        const box = boxes[i]!;
        expect(Math.abs(row.left - box.left)).toBeLessThan(2);
        expect(Math.abs(row.right - box.right)).toBeLessThan(2);
        expect(row.y - box.bottom).toBeGreaterThan(0);
        expect(row.y - box.bottom).toBeLessThan(5);
      }
    });

    test("run one row unbroken across inline markup", async ({
      webGluePage,
    }) => {
      await show(webGluePage, [{ id: "two", from: "Boats", to: "wall." }]);
      const [line] = await webGluePage.drawnLines();
      expect(line?.rows).toHaveLength(1);
    });

    test("join highlights that overlap into one line", async ({
      webGluePage,
    }) => {
      await show(webGluePage, [spanning(LIT, SAID), spanning(SAID, TIDE)]);
      expect(await webGluePage.drawnLines()).toHaveLength(1);
      const joined = await webGluePage.drawnLines();
      await show(webGluePage, [spanning(LIT, TIDE)]);
      expect(await webGluePage.drawnLines()).toEqual(joined);
    });

    test("join a highlight inside another, and ones that only touch", async ({
      webGluePage,
    }) => {
      await show(webGluePage, [
        spanning(LIT, TIDE),
        { id: "one", from: "word", to: "word" },
      ]);
      expect(await webGluePage.drawnLines()).toHaveLength(1);

      await show(webGluePage, [LIT, SAID]);
      expect(await webGluePage.drawnLines()).toHaveLength(1);
    });

    test("keep highlights either side of a paragraph break apart", async ({
      webGluePage,
    }) => {
      await show(webGluePage, [TIDE, BOATS]);
      expect(await webGluePage.drawnLines()).toHaveLength(2);
    });

    test("keep them apart when one ends at the next paragraph's first letter", async ({
      webGluePage,
    }) => {
      // What a triple click on the paragraph selects.
      const { text } = await webGluePage.passage(spanning(LIT, TIDE));
      await show(webGluePage, [
        [LIT, { cfi: "epubcfi(/6/2!/4,/2/1:0,/4/1:0)", text }],
        BOATS,
      ]);
      expect(await webGluePage.drawnLines()).toHaveLength(2);
    });

    test("join both paragraphs' highlights with one that runs across the break", async ({
      webGluePage,
    }) => {
      await show(webGluePage, [
        TIDE,
        BOATS,
        { id: "one", from: "stones", to: "Boats", toId: "two" },
      ]);
      expect(await webGluePage.drawnLines()).toHaveLength(1);
    });

    test("keep highlights with a word between them apart", async ({
      webGluePage,
    }) => {
      await show(webGluePage, [LIT, TIDE]);
      expect(await webGluePage.drawnLines()).toHaveLength(2);
      await show(webGluePage, [
        { id: "one", from: "Nobody", to: "said" },
        { id: "one", from: "word", to: "about" },
      ]);
      expect(await webGluePage.drawnLines()).toHaveLength(2);
    });

    test("leave out a highlight whose words aren't the ones there", async ({
      webGluePage,
    }) => {
      await show(webGluePage, [
        [LIT, { text: "Another edition entirely" }],
        [SAID, { text: "" }],
        [TIDE, { cfi: "epubcfi(/6/2!/4/90/2,/1:0,/1:9)" }],
        [TIDE, { cfi: "epubcfi(/6/8!/4/2,/1:0,/1:9)" }],
      ]);
      expect(await webGluePage.drawnLines()).toEqual([]);
    });

    test("match words copied with other spacing and capitals", async ({
      webGluePage,
    }) => {
      await show(webGluePage, [
        [
          { ...TIDE, to: "high ", toId: "two" },
          {
            text: "THE TIDE came in the way bad news does, quietly,\n over the stones.\n\nBoats rode high",
          },
        ],
      ]);
      expect(await webGluePage.drawnLines()).toHaveLength(1);
    });

    test("take the theme's text colour and follow it", async ({
      webGluePage,
    }) => {
      await show(webGluePage, [LIT]);
      const light = await webGluePage.dotColor();
      await webGluePage.setTheme("dark");
      expect(await webGluePage.dotColor()).not.toBe(light);
    });

    test("stay under the words when the type grows", async ({
      webGluePage,
    }) => {
      await show(webGluePage, [SAID]);
      await webGluePage.setFontSize(27);
      await expect
        .poll(async () => {
          const [line] = await webGluePage.drawnLines();
          const boxes = await webGluePage.textBoxes(SAID);
          return line?.rows.map((row, i) => {
            const box = boxes[i];
            return (
              box !== undefined &&
              Math.abs(row.left - box.left) < 2 &&
              Math.abs(row.right - box.right) < 2 &&
              row.y - box.bottom < 5
            );
          });
        })
        .toEqual((await webGluePage.textBoxes(SAID)).map(() => true));
    });
  });

  test.describe("beside the reader's own highlight", () => {
    test("leave each other alone on exactly the same words", async ({
      webGluePage,
    }) => {
      const { cfi } = await webGluePage.passage(SAID);
      await webGluePage.addOwnHighlight(cfi, "amber");
      await show(webGluePage, [SAID]);

      await test.step("open and close the list", async () => {
        await webGluePage.openSharedHighlight(1);
        expect((await webGluePage.drawnLines())[0]?.open).toBe(true);
        await webGluePage.openSharedHighlight(null);
        expect((await webGluePage.drawnLines())[0]?.open).toBe(false);
        expect(await webGluePage.ownHighlightColors()).toEqual(["amber"]);
      });

      await test.step("recolour, then delete, the reader's own", async () => {
        await webGluePage.removeOwnHighlight(cfi);
        await webGluePage.addOwnHighlight(cfi, "blue");
        expect(await webGluePage.ownHighlightColors()).toEqual(["blue"]);
        expect(await webGluePage.drawnLines()).toHaveLength(1);
        await webGluePage.removeOwnHighlight(cfi);
        expect(await webGluePage.ownHighlightColors()).toEqual([]);
        expect(await webGluePage.drawnLines()).toHaveLength(1);
      });
    });

    test("name the reader's own highlight when the word is in both", async ({
      webGluePage,
    }) => {
      const own = await webGluePage.passage(SAID);
      await webGluePage.addOwnHighlight(own.cfi, "amber");
      await show(webGluePage, [spanning(LIT, SAID)]);
      expect((await lineAt(webGluePage, "one", "word"))?.own).toBe(own.cfi);
      expect((await lineAt(webGluePage, "one", "lamps"))?.own).toBeNull();
    });
  });

  test.describe("what a click lists", () => {
    test("list every highlight on the line, the passage clicked first", async ({
      webGluePage,
    }) => {
      await show(webGluePage, [spanning(LIT, SAID), spanning(SAID, TIDE)]);

      const first = await lineAt(webGluePage, "one", "lamps");
      expect(first?.ids).toEqual([2, 1]);
      expect(first?.passages.map((p) => p.ids)).toEqual([[1], [2]]);
      expect(first?.passages[0]?.text).toBe(
        "The lamps along the quay were lit. Nobody said a word about it.",
      );
      expect(first?.rects.length).toBeGreaterThan(0);

      const last = await lineAt(webGluePage, "one", "stones");
      expect(last?.passages.map((p) => p.ids)).toEqual([[2], [1]]);
      // In both: reading order.
      const middle = await lineAt(webGluePage, "one", "word");
      expect(middle?.passages.map((p) => p.ids)).toEqual([[1], [2]]);
    });

    test("list only the line clicked", async ({ webGluePage }) => {
      await show(webGluePage, [LIT, TIDE, BOATS]);
      expect((await lineAt(webGluePage, "one", "stones"))?.ids).toEqual([2]);
      expect((await lineAt(webGluePage, "two", "rode"))?.ids).toEqual([3]);
    });

    test("group notes within three words of each other, newest first", async ({
      webGluePage,
    }) => {
      const whole: Quote = { id: "three", from: "I measured", to: "the same" };
      await show(webGluePage, [
        whole,
        { ...whole, from: "measured" },
        { ...whole, from: "twice" },
      ]);
      const line = await lineAt(webGluePage, "three", "third");
      expect(line?.passages).toEqual([
        {
          ids: [3, 2, 1],
          text: "I measured it twice against the third step and both times it came out the same",
        },
      ]);
    });

    test("part notes four words apart, or sharing under half the words", async ({
      webGluePage,
    }) => {
      const whole: Quote = { id: "three", from: "I measured", to: "the same" };
      await show(webGluePage, [whole, { ...whole, from: "against" }]);
      const apart = await lineAt(webGluePage, "three", "third");
      expect(apart?.passages.map((p) => p.ids)).toEqual([[1], [2]]);

      // One word inside a seven-word phrase, three words from each end.
      await show(webGluePage, [
        { id: "three", from: "measured", to: "third step" },
        { id: "three", from: "against", to: "against" },
      ]);
      const inside = await lineAt(webGluePage, "three", "against");
      expect(inside?.passages.map((p) => p.ids)).toEqual([[1], [2]]);
    });

    test("compare with a passage's oldest highlight, so near misses can't chain", async ({
      webGluePage,
    }) => {
      const whole: Quote = { id: "three", from: "I measured", to: "the same" };
      await show(webGluePage, [
        whole,
        { ...whole, from: "twice" },
        { ...whole, from: "third" },
      ]);
      const line = await lineAt(webGluePage, "three", "step");
      expect(line?.passages.map((p) => p.ids)).toEqual([[2, 1], [3]]);
    });

    test("count words either side of a paragraph break apart", async ({
      webGluePage,
    }) => {
      const across: Quote = {
        id: "one",
        from: "quietly",
        to: "wall.",
        toId: "two",
      };
      await show(webGluePage, [across, { ...across, from: "stones." }]);
      const line = await lineAt(webGluePage, "two", "high");
      expect(line?.passages).toEqual([
        {
          ids: [2, 1],
          text: "quietly, over the stones. Boats rode high against the wall.",
        },
      ]);
    });

    test("keep highlights without a note out of the passages", async ({
      webGluePage,
    }) => {
      await show(webGluePage, [LIT, [LIT, { hasNote: false }]]);
      const line = await lineAt(webGluePage, "one", "lamps");
      expect(line?.ids).toEqual([2, 1]);
      expect(line?.passages.map((p) => p.ids)).toEqual([[1]]);
    });

    test("report a click elsewhere only while a list is open", async ({
      webGluePage,
    }) => {
      await show(webGluePage, [LIT]);
      await webGluePage.clickWord("three", "third");
      await webGluePage.waitOutDoubleClick();
      expect(await webGluePage.taps()).toEqual([]);

      await webGluePage.openSharedHighlight(1);
      await webGluePage.clickWord("three", "third");
      await expect.poll(() => webGluePage.taps()).toEqual([null]);
    });
  });

  test.describe("selecting over a line", () => {
    test.beforeEach("mark the first paragraph", async ({ webGluePage }) => {
      await show(webGluePage, THREE_SENTENCES);
      expect(await webGluePage.drawnLines()).toHaveLength(1);
    });

    test("select by dragging across a line without opening its list", async ({
      webGluePage,
    }) => {
      await webGluePage.dragAcross("one", "Nobody", "about");
      await webGluePage.waitOutDoubleClick();
      expect(await webGluePage.selectedText()).toContain("said a word");
      expect(await webGluePage.taps()).toEqual([]);
    });

    test("select a word by double-clicking it without opening its list", async ({
      webGluePage,
    }) => {
      await webGluePage.doubleClickWord("one", "quietly");
      await webGluePage.waitOutDoubleClick();
      expect((await webGluePage.selectedText()).trim()).toBe("quietly");
      expect(await webGluePage.taps()).toEqual([]);
    });

    test("spend the click that clears a selection on clearing it", async ({
      webGluePage,
    }) => {
      await webGluePage.dragAcross("three", "measured", "third");
      await webGluePage.clickWord("one", "quietly");
      await webGluePage.waitOutDoubleClick();
      expect(await webGluePage.selectedText()).toBe("");
      expect(await webGluePage.taps()).toEqual([]);
    });
  });

  test("say where the page on screen ends", async ({ webGluePage }) => {
    await expect
      .poll(async () => (await webGluePage.endCfis()).at(-1))
      .toMatch(/^epubcfi\(\/6\/2/);
  });
});

test.describe("others' highlights under a finger", () => {
  test.use({ viewport: { width: 402, height: 874 }, hasTouch: true });

  test.beforeEach("open a chapter with a line", async ({ webGluePage }) => {
    await webGluePage.openBook(await buildChapterEpub(CHAPTER));
    await show(webGluePage, [LIT, { id: "two", from: "See", to: "lamps" }]);
  });

  test("list a tapped line once, and leave the bars alone", async ({
    webGluePage,
  }) => {
    await webGluePage.tapWord("one", "along");
    await expect
      .poll(async () => (await webGluePage.taps()).map((line) => line?.ids))
      .toEqual([[1]]);
    // The browser follows a tap with a click of its own.
    await webGluePage.waitOutDoubleClick();
    expect(await webGluePage.taps()).toHaveLength(1);
    expect(await webGluePage.chromeToggles()).toBe(0);
  });

  test("toggle the bars from a tap off every line", async ({ webGluePage }) => {
    await webGluePage.tapWord("three", "against");
    await expect.poll(() => webGluePage.chromeToggles()).toBe(1);
    expect(await webGluePage.taps()).toEqual([]);
  });

  test("close an open list with a tap elsewhere, and only that", async ({
    webGluePage,
  }) => {
    await webGluePage.openSharedHighlight(1);
    await webGluePage.tapWord("three", "against");
    await expect.poll(() => webGluePage.taps()).toEqual([null]);
    expect(await webGluePage.chromeToggles()).toBe(0);
  });

  test("follow a link on a line rather than open its list", async ({
    webGluePage,
  }) => {
    await webGluePage.tapWord("two", "See");
    await webGluePage.waitOutDoubleClick();
    expect(await webGluePage.taps()).toEqual([]);
  });
});
