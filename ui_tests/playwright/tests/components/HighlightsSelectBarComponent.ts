import type { Locator, Page } from "@playwright/test";
import { BaseComponent } from "./BaseComponent";

/** The Highlights tab's select mode: its Select button, and the bar that acts on the ticked highlights. */
export class HighlightsSelectBarComponent extends BaseComponent {
  readonly selectButton: Locator;
  readonly root: Locator;
  readonly selectedCount: Locator;
  readonly shareButton: Locator;
  readonly doneButton: Locator;
  private readonly shareMenu: Locator;

  constructor(page: Page) {
    super(page);
    // Only outside the quiet state: a reader with no club and nothing shared has no select mode.
    this.selectButton = page.getByTestId("highlights-select");
    this.root = page.getByTestId("select-bar");
    this.selectedCount = this.root.getByRole("status");
    this.shareButton = this.root.getByRole("button", { name: "Share with" });
    this.doneButton = this.root.getByRole("button", { name: "Done" });
    this.shareMenu = page.getByRole("menu", { name: "Share with" });
  }

  async start(): Promise<void> {
    await this.selectButton.click();
  }

  /**
   * Shares every ticked highlight in one request: with "Only me" or "Everyone", picked at once, or with
   * each club named, ticked together and then shared by the menu's last item.
   */
  async shareWith(...audiences: string[]): Promise<void> {
    await this.shareButton.click();
    const [only] = audiences;
    if (audiences.length === 1 && (only === "Only me" || only === "Everyone")) {
      await this.shareMenu
        .getByRole("menuitem", { name: only, exact: true })
        .click();
      return;
    }
    for (const club of audiences)
      await this.shareMenu
        .getByRole("menuitemcheckbox", { name: club, exact: true })
        .click();
    await this.shareMenu
      .getByRole("menuitem", { name: /^Share with / })
      .click();
  }

  async done(): Promise<void> {
    await this.doneButton.click();
  }
}
