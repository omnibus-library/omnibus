import type { Locator, Page } from "@playwright/test";

import type {
  DrawnLine,
  Quote,
  SharedGlueWindow,
  SharedMark,
} from "../data/webGlue";
import { BasePage } from "./BasePage";

/**
 * A reader glue on a page of its own: others' highlights and the reader's own, which
 * the web and iOS glues take through the same calls and draw with the same script.
 */
export abstract class GluePage extends BasePage {
  readonly stageFrame: Locator;

  constructor(page: Page) {
    super(page);
    this.stageFrame = page.locator("#stage iframe");
  }

  protected get readyLocator(): Locator {
    return this.stageFrame;
  }

  /** The range CFI and words of a passage, as a highlight taken on it stores them. */
  async passage(quote: Quote): Promise<{ cfi: string; text: string }> {
    return this.page.evaluate((quote) => {
      const w = window as unknown as SharedGlueWindow;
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
        (
          window as unknown as SharedGlueWindow
        ).OmnibusReader.setSharedHighlights(marks),
      marks,
    );
  }

  /**
   * Marks a shared highlight on each passage, with a note unless told otherwise: the first
   * is highlight 1, the oldest.
   */
  async markPassages(
    quotes: readonly (Quote | [Quote, Partial<SharedMark>])[],
  ): Promise<void> {
    const marks: SharedMark[] = [];
    for (const [i, entry] of quotes.entries()) {
      const [quote, over] = Array.isArray(entry) ? entry : [entry, {}];
      const id = i + 1;
      const passage = await this.passage(quote);
      marks.push({ id, createdAt: id, hasNote: true, ...passage, ...over });
    }
    await this.setSharedHighlights(marks);
  }

  /** Tints the line of highlight `id`, as the reader does while its list is open. */
  async openSharedHighlight(id: number | null): Promise<void> {
    await this.page.evaluate(
      (id) =>
        (
          window as unknown as SharedGlueWindow
        ).OmnibusReader.openSharedHighlight(id),
      id,
    );
  }

  /** Paints one of the reader's own highlights; only iOS underlines one with a note. */
  async addOwnHighlight(
    cfi: string,
    color: string,
    hasNote = false,
  ): Promise<void> {
    await this.page.evaluate(
      ([cfi, color, hasNote]) =>
        (window as unknown as SharedGlueWindow).OmnibusReader.addAnnotation(
          cfi,
          color,
          hasNote,
        ),
      [cfi, color, hasNote] as const,
    );
  }

  async removeOwnHighlight(cfi: string): Promise<void> {
    await this.page.evaluate(
      (cfi) =>
        (window as unknown as SharedGlueWindow).OmnibusReader.removeAnnotation(
          cfi,
        ),
      cfi,
    );
  }

  async setTheme(name: string): Promise<void> {
    await this.page.evaluate(
      (name) =>
        (window as unknown as SharedGlueWindow).OmnibusReader.setTheme(name),
      name,
    );
  }

  async setFontSize(px: number): Promise<void> {
    await this.page.evaluate(
      (px) =>
        (window as unknown as SharedGlueWindow).OmnibusReader.setFontSize(px),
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
}
