import type { Locator, Page } from "@playwright/test";
import { BaseComponent } from "./BaseComponent";

/** Others' highlights in the EPUB reader: the dotted lines on the page, and the list a click on one opens. */
export class SharedHighlightsComponent extends BaseComponent {
  /** One per unbroken line, however many highlights are on it. */
  readonly lines: Locator;
  readonly list: Locator;
  readonly notes: Locator;
  readonly others: Locator;

  constructor(page: Page) {
    super(page);
    this.lines = page.locator("#omnibus-viewer svg.omn-shared > g");
    this.list = page.getByRole("dialog", { name: "Others’ highlights" });
    this.notes = this.list.getByTestId("shared-note");
    this.others = this.list.getByTestId("shared-others");
  }

  /** The reader's own highlights drawn on the page. */
  async ownHighlightCount(): Promise<number> {
    return this.page.locator("#omnibus-viewer svg g[class^='hl-']").count();
  }
}
