import type { Locator, Page } from "@playwright/test";
import { BaseComponent } from "./BaseComponent";

/** Administration › Sharing: the public reviews switch, the address links are built on, and every shared review. */
export class SharingSectionComponent extends BaseComponent {
  readonly card: Locator;
  /** Whether readers may share a review by link at all. */
  readonly linksSwitch: Locator;
  /** What the switch's current state means, under its label. */
  readonly linksNote: Locator;
  /** The public server URL as review links use it, or the warning that none is set. */
  readonly urlNote: Locator;
  readonly sharedList: Locator;
  readonly emptyNote: Locator;
  readonly status: Locator;
  readonly stopDialog: Locator;
  private readonly confirmStopButton: Locator;

  constructor(page: Page) {
    super(page);
    this.card = page.getByTestId("public-reviews-card");
    this.linksSwitch = this.card.getByRole("switch", {
      name: "Allow review links",
    });
    this.linksNote = page.getByTestId("review-links-note");
    this.urlNote = page.getByTestId("review-links-url");
    this.sharedList = this.card.getByRole("list", { name: "Shared reviews" });
    this.emptyNote = page.getByTestId("shared-reviews-empty");
    this.status = page.getByTestId("shared-reviews-status");
    this.stopDialog = page.getByTestId("shared-review-stop-dialog");
    this.confirmStopButton = page.getByTestId(
      "shared-review-stop-dialog-confirm",
    );
  }

  /** The row of `reader`'s shared review of the book titled `title`. */
  row(title: string, reader: string): Locator {
    return this.sharedList.getByRole("listitem", {
      name: `${title} reviewed by ${reader}`,
      exact: true,
    });
  }

  async flipLinks(): Promise<void> {
    await this.linksSwitch.click();
  }

  async startStopping(title: string, reader: string): Promise<void> {
    await this.row(title, reader)
      .getByRole("button", {
        name: `Stop sharing ${reader}’s review of ${title}`,
        exact: true,
      })
      .click();
  }

  async confirmStop(): Promise<void> {
    await this.confirmStopButton.click();
  }
}
