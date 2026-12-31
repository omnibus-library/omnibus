import { resolve } from "node:path";

import type { Point, SharedLine, WebGlueWindow } from "../data/webGlue";
import { GluePage } from "./GluePage";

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
export class WebGluePage extends GluePage {
  protected readonly urlPattern = /web-glue\.test\/$/;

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
