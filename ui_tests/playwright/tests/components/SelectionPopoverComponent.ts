import type { Locator, Page } from "@playwright/test";
import { BaseComponent } from "./BaseComponent";

export type SwatchColor = "amber" | "green" | "blue" | "rose" | "violet";

/** The EPUB reader's popover over a text selection: the colour swatches, the actions, and Seen by. */
export class SelectionPopoverComponent extends BaseComponent {
  readonly root: Locator;
  /** Seen by's one row; its button names the choice in force, e.g. `Seen by Only me`. */
  readonly seenBy: Locator;
  readonly seenByButton: Locator;
  /** The choices Seen by opens. */
  readonly audienceMenu: Locator;

  constructor(page: Page) {
    super(page);
    this.root = page.locator(".rd-selection-popover");
    this.seenBy = page.getByTestId("audience-seen-by");
    this.seenByButton = this.seenBy.getByRole("button", { name: /^Seen by/ });
    this.audienceMenu = page.getByRole("menu", { name: "Who can see it" });
  }

  /** The Seen by choice named `name` in the open menu: Only me, a club's name, or Everyone; each is a checkbox. */
  audience(name: string): Locator {
    return this.audienceMenu.getByRole("menuitemcheckbox", { name });
  }

  swatch(color: SwatchColor): Locator {
    return this.root.getByRole("button", { name: `Highlight ${color}` });
  }

  /** Opens Seen by and picks `name`; Only me and Everyone close the menu, a club leaves it open for another. */
  async chooseAudience(name: string): Promise<void> {
    await this.seenByButton.click();
    await this.audience(name).click();
  }

  /** Saves the selection as a highlight in `color`, to the audience chosen. */
  async highlight(color: SwatchColor): Promise<void> {
    await this.swatch(color).click();
  }
}
