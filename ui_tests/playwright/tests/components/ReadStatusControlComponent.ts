import type { Locator, Page } from "@playwright/test";
import { readStatus } from "../contracts/readStatus";
import type { ReadStatus } from "../data/readStatus";
import { isResponseTo } from "../utils/api";
import { BaseComponent } from "./BaseComponent";

/** The hero's read status pill, the menu of six statuses it opens, and the Reread prompt. */
export class ReadStatusControlComponent extends BaseComponent {
  readonly root: Locator;
  /** Named "Read status: <status>", so its name is the saved status (DNF says "Did not finish"). */
  readonly pill: Locator;
  readonly menu: Locator;
  /** Every status the menu lists, in order. */
  readonly options: Locator;
  /** The toast a refused save raises once the pill has put the old status back. */
  readonly failureToast: Locator;
  /** The hero's Read again on a finished book, which asks before starting a reread. */
  readonly readAgainButton: Locator;
  readonly rereadPrompt: Locator;
  readonly fromBeginningBox: Locator;
  readonly rereadButton: Locator;
  readonly rereadCancelButton: Locator;

  constructor(page: Page) {
    super(page);
    this.root = page.getByTestId("read-status-control");
    this.pill = this.root.getByRole("button", { name: /^Read status:/ });
    this.menu = page.getByRole("menu", { name: "Read status" });
    this.options = this.menu.getByRole("menuitemradio");
    this.failureToast = page
      .getByRole("status")
      .filter({ hasText: "Couldn’t save your reading status" });
    this.readAgainButton = page.getByTestId("read-again");
    this.rereadPrompt = page.getByRole("dialog", { name: "Start a reread?" });
    this.fromBeginningBox = this.rereadPrompt.getByRole("checkbox", {
      name: "Start from the beginning",
    });
    this.rereadButton = this.rereadPrompt.getByRole("button", {
      name: "Reread",
    });
    this.rereadCancelButton = this.rereadPrompt.getByRole("button", {
      name: "Cancel",
    });
  }

  /** The menu's item for `status`. */
  option(status: ReadStatus): Locator {
    return this.menu.getByTestId(`read-status-${status}`);
  }

  async openMenu(): Promise<void> {
    await this.pill.click();
  }

  /** Picks `status` from the menu and waits for the save; the checked one sends nothing. */
  async mark(status: ReadStatus): Promise<void> {
    await this.openMenu();
    const saved = this.page.waitForResponse(isResponseTo(readStatus.set()));
    await this.option(status).click();
    await saved;
  }

  /** Picks `status` from the menu without waiting for a save: on a finished book Reading and Rereading ask first. */
  async pick(status: ReadStatus): Promise<void> {
    await this.openMenu();
    await this.option(status).click();
  }

  /** Answers the open Reread prompt: ticks or unticks Start from the beginning, then confirms. */
  async confirmReread({
    fromBeginning,
  }: {
    fromBeginning: boolean;
  }): Promise<void> {
    await this.fromBeginningBox.setChecked(fromBeginning);
    await this.rereadButton.click();
  }

  async cancelReread(): Promise<void> {
    await this.rereadCancelButton.click();
  }

  /**
   * Whether the open Reread prompt is painted over the centre of `target`: its backdrop
   * takes a click there. Hit-testing is the honest check, as a dim look proves nothing.
   */
  async promptCovers(target: Locator): Promise<boolean> {
    const box = await target.boundingBox();
    if (!box) throw new Error("the target has no box to hit-test");
    return this.rereadPrompt.evaluate(
      (prompt, point) => {
        const hit = document.elementFromPoint(point.x, point.y);
        return hit !== null && prompt.contains(hit);
      },
      { x: box.x + box.width / 2, y: box.y + box.height / 2 },
    );
  }
}
