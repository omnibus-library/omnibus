import { resolve } from "node:path";
import type { Locator, Page } from "@playwright/test";

import type {
  DrawnLine,
  Point,
  Quote,
  SharedLine,
  SharedMark,
  WebGlueWindow,
} from "../data/webGlue";
import { BasePage } from "./BasePage";

const GLUE_ORIGIN = "http://web-glue.test";
const GLUE_DIR = resolve(
  __dirname,
  "..",
  "..",
  "..",
  "..",
  "frontend-js",
  "src",
  "vendor",
  "reader",
);
const GLUE_FILES = [
  "jszip.min.js",
  "epub.min.js",
  "shared-highlights.js",
  "epub-reader-glue.js",
];
const HOST_PAGE = `<!doctype html><html><head><style>
html, body { margin: 0; height: 100%; }
#stage { position: fixed; inset: 0; }
</style></head><body><div id="stage" class="rd-stage"></div>
${GLUE_FILES.map((file) => `<script src="/${file}"></script>`).join("\n")}
</body></html>`;

// Longer than the glue waits on a click for a second one (250 ms).
const DOUBLE_CLICK_WINDOW_MS = 600;

/**
 * The web reader's glue and epub.js (`frontend-js/src/vendor/reader/`) on a bare page
 * of their own, off disk, with a book built in memory. For what the glue draws and
 * hit-tests; the React reader around it is `EpubReaderPage`.
 */
export class WebGluePage extends BasePage {
  protected readonly urlPattern = /web-glue\.test\/$/;

  readonly stageFrame: Locator;

  constructor(page: Page) {
    super(page);
    this.stageFrame = page.locator("#stage iframe");
  }

  protected get readyLocator(): Locator {
    return this.stageFrame;
  }

  /** Opens `epub` as the React reader does and resolves once the glue reports `ready`. */
  async openBook(epub: Buffer, options: object = {}): Promise<void> {
    await this.page.route(`${GLUE_ORIGIN}/**`, (route) => {
      const file = new URL(route.request().url()).pathname.slice(1);
      if (file === "") {
        return route.fulfill({ body: HOST_PAGE, contentType: "text/html" });
      }
      if (file === "book.epub") {
        return route.fulfill({
          body: epub,
          contentType: "application/epub+zip",
        });
      }
      return GLUE_FILES.includes(file)
        ? route.fulfill({ path: resolve(GLUE_DIR, file) })
        : route.fulfill({ status: 404 });
    });
    await this.page.goto(`${GLUE_ORIGIN}/`);
    await this.page.evaluate((options) => {
      const w = window as unknown as WebGlueWindow;
      w.glueStatus = null;
      w.glueTaps = [];
      w.glueSelections = [];
      w.glueEndCfis = [];
      w.glueChromeToggles = 0;
      w.__omnibusOnStatus = (state) => {
        w.glueStatus = state;
      };
      w.__omnibusOnRelocate = (json) => {
        w.glueEndCfis.push(JSON.parse(json).endCfi);
      };
      w.__omnibusOnSelection = (json) => {
        w.glueSelections.push(JSON.parse(json).text);
      };
      w.__omnibusOnToggleChrome = () => {
        w.glueChromeToggles += 1;
      };
      w.__omnibusOnSharedHighlightTap = (json) => {
        w.glueTaps.push(JSON.parse(json).line);
      };
      w.OmnibusReader.init("stage", "/book.epub", {
        theme: "light",
        fontSize: 18,
        lineHeight: "1.7",
        spread: "none",
        ...options,
      });
    }, options);
    await this.page.waitForFunction(
      () => (window as unknown as WebGlueWindow).glueStatus === "ready",
      undefined,
      { timeout: 15_000 },
    );
  }

  /** The range CFI and words of a passage, as a highlight taken on it stores them. */
  async passage(quote: Quote): Promise<{ cfi: string; text: string }> {
    return this.page.evaluate((quote) => {
      const w = window as unknown as WebGlueWindow;
      const doc =
        document.querySelector<HTMLIFrameElement>(
          "#stage iframe",
        )?.contentDocument;
      if (!doc) throw new Error("no section document");
      const place = (id: string, words: string, end: boolean) => {
        const within = doc.getElementById(id);
        if (!within) throw new Error(`no #${id}`);
        const walker = doc.createTreeWalker(within, NodeFilter.SHOW_TEXT);
        for (let n = walker.nextNode(); n; n = walker.nextNode()) {
          const at = (n as Text).data.indexOf(words);
          if (at >= 0) {
            return { node: n, offset: end ? at + words.length : at };
          }
        }
        throw new Error(`no "${words}" in #${id}`);
      };
      const from = place(quote.id, quote.from, false);
      const to = place(quote.toId ?? quote.id, quote.to, true);
      const range = doc.createRange();
      range.setStart(from.node, from.offset);
      range.setEnd(to.node, to.offset);
      return {
        cfi: new w.ePub.CFI(range, "/6/2").toString(),
        text: range.toString(),
      };
    }, quote);
  }

  async setSharedHighlights(marks: SharedMark[]): Promise<void> {
    await this.page.evaluate(
      (marks) =>
        (window as unknown as WebGlueWindow).OmnibusReader.setSharedHighlights(
          marks,
        ),
      marks,
    );
  }

  /** Tints the line of highlight `id`, as the reader does while its list is open. */
  async openSharedHighlight(id: number | null): Promise<void> {
    await this.page.evaluate(
      (id) =>
        (window as unknown as WebGlueWindow).OmnibusReader.openSharedHighlight(
          id,
        ),
      id,
    );
  }

  /** Paints one of the reader's own highlights. */
  async addOwnHighlight(cfi: string, color: string): Promise<void> {
    await this.page.evaluate(
      ([cfi, color]) =>
        (window as unknown as WebGlueWindow).OmnibusReader.addAnnotation(
          cfi,
          color,
        ),
      [cfi, color] as const,
    );
  }

  async removeOwnHighlight(cfi: string): Promise<void> {
    await this.page.evaluate(
      (cfi) =>
        (window as unknown as WebGlueWindow).OmnibusReader.removeAnnotation(
          cfi,
        ),
      cfi,
    );
  }

  async setTheme(name: string): Promise<void> {
    await this.page.evaluate(
      (name) =>
        (window as unknown as WebGlueWindow).OmnibusReader.setTheme(name),
      name,
    );
  }

  async setFontSize(px: number): Promise<void> {
    await this.page.evaluate(
      (px) =>
        (window as unknown as WebGlueWindow).OmnibusReader.setFontSize(px),
      px,
    );
  }

  /** The colours of the reader's own highlights drawn on the page. */
  async ownHighlightColors(): Promise<string[]> {
    return this.page
      .locator("#stage svg g[class^='hl-']")
      .evaluateAll((groups) =>
        groups.map((g) => g.getAttribute("class")?.slice(3) ?? ""),
      );
  }

  /** The dotted lines as drawn, in reading order. */
  async drawnLines(): Promise<DrawnLine[]> {
    return this.page.locator("svg.omn-shared > g").evaluateAll((groups) =>
      groups.map((group) => {
        const svg = group.closest("svg")?.getBoundingClientRect();
        const at = (el: Element, name: string) => Number(el.getAttribute(name));
        return {
          open: group.classList.contains("is-open"),
          rows: Array.from(group.querySelectorAll("line")).map((line) => ({
            left: (svg?.left ?? 0) + at(line, "x1"),
            right: (svg?.left ?? 0) + at(line, "x2"),
            y: (svg?.top ?? 0) + at(line, "y1"),
          })),
        };
      }),
    );
  }

  /** The colour the dots are drawn in. */
  async dotColor(): Promise<string> {
    return this.page
      .locator("svg.omn-shared")
      .evaluate((svg) => getComputedStyle(svg).color);
  }

  /** The text boxes of a passage, one per piece of text, in window coordinates. */
  async textBoxes(
    quote: Quote,
  ): Promise<{ left: number; right: number; bottom: number }[]> {
    const { cfi } = await this.passage(quote);
    return this.page.evaluate((cfi) => {
      const w = window as unknown as {
        ePub: { CFI: new (cfi: string) => { toRange(doc: Document): Range } };
      };
      const frame = document.querySelector<HTMLIFrameElement>("#stage iframe");
      if (!frame?.contentDocument) throw new Error("no section document");
      const off = frame.getBoundingClientRect();
      const range = new w.ePub.CFI(cfi).toRange(frame.contentDocument);
      return Array.from(range.getClientRects()).map((r) => ({
        left: off.left + r.left,
        right: off.left + r.right,
        bottom: off.top + r.bottom,
      }));
    }, cfi);
  }

  /** The centre of `word` in the book element `id`, in window coordinates. */
  async wordPoint(id: string, word: string): Promise<Point> {
    const [box] = await this.textBoxes({ id, from: word, to: word });
    if (!box) throw new Error(`"${word}" lays out nowhere`);
    return { x: (box.left + box.right) / 2, y: box.bottom - 8 };
  }

  async clickWord(id: string, word: string): Promise<void> {
    const at = await this.wordPoint(id, word);
    await this.page.mouse.click(at.x, at.y);
  }

  async doubleClickWord(id: string, word: string): Promise<void> {
    const at = await this.wordPoint(id, word);
    await this.page.mouse.dblclick(at.x, at.y);
  }

  async tapWord(id: string, word: string): Promise<void> {
    const at = await this.wordPoint(id, word);
    await this.page.touchscreen.tap(at.x, at.y);
  }

  /**
   * Presses on `from`, drags to `to` and lets go. Over CDP: Playwright's own
   * `mouse.move` never returns from a drag inside a frame that may not run scripts.
   */
  async dragAcross(id: string, from: string, to: string): Promise<void> {
    const start = await this.wordPoint(id, from);
    const end = await this.wordPoint(id, to);
    const cdp = await this.page.context().newCDPSession(this.page);
    const send = (type: string, at: Point, buttons: number) =>
      cdp.send("Input.dispatchMouseEvent", {
        type: type as "mousePressed",
        x: at.x,
        y: at.y,
        button: "left",
        buttons,
        clickCount: type === "mouseMoved" ? 0 : 1,
      });
    await send("mousePressed", start, 1);
    for (const part of [0.25, 0.5, 0.75, 1]) {
      await send(
        "mouseMoved",
        {
          x: start.x + (end.x - start.x) * part,
          y: start.y + (end.y - start.y) * part,
        },
        1,
      );
    }
    await send("mouseReleased", end, 0);
    await cdp.detach();
  }

  /** Every tap on a line the glue has reported; null for one elsewhere with a list open. */
  async taps(): Promise<(SharedLine | null)[]> {
    return this.page.evaluate(
      () => (window as unknown as WebGlueWindow).glueTaps,
    );
  }

  /** An absence needs a window: long enough for a click to have been reported. */
  async waitOutDoubleClick(): Promise<void> {
    await this.page.waitForTimeout(DOUBLE_CLICK_WINDOW_MS);
  }

  /** The words selected in the book. */
  async selectedText(): Promise<string> {
    return this.stageFrame.evaluate((frame: HTMLIFrameElement) =>
      String(frame.contentWindow?.getSelection() ?? ""),
    );
  }

  /** How often a tap has asked to show or hide the reader's bars. */
  async chromeToggles(): Promise<number> {
    return this.page.evaluate(
      () => (window as unknown as WebGlueWindow).glueChromeToggles,
    );
  }

  /** The end-of-page anchors relocates have carried. */
  async endCfis(): Promise<(string | null)[]> {
    return this.page.evaluate(
      () => (window as unknown as WebGlueWindow).glueEndCfis,
    );
  }
}
