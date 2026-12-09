import type { Locator, Page } from "@playwright/test";
import { BaseComponent } from "./BaseComponent";

export type SwatchColor = "amber" | "green" | "blue" | "rose" | "violet";

/** The EPUB reader's popover over a text selection: the colour swatches, the actions, and Who can see it. */
export class SelectionPopoverComponent extends BaseComponent {
  readonly root: Locator;
  readonly audienceList: Locator;
  readonly unlockHint: Locator;

  constructor(page: Page) {
    super(page);
    this.root = page.locator(".rd-selection-popover");
    this.audienceList = page.getByTestId("audience-list");
    this.unlockHint = this.audienceList.getByText(
      "Shown once they’ve read this far.",
    );
  }

  /** The Who can see it choice named `name`: Only me, a club's name, or Everyone. */
  audience(name: string): Locator {
    return this.audienceList.getByRole("radio", { name });
  }

  swatch(color: SwatchColor): Locator {
    return this.root.getByRole("button", { name: `Highlight ${color}` });
  }

  async chooseAudience(name: string): Promise<void> {
    await this.audience(name).check();
  }

  /** Saves the selection as a highlight in `color`, to the audience chosen. */
  async highlight(color: SwatchColor): Promise<void> {
    await this.swatch(color).click();
  }
}
