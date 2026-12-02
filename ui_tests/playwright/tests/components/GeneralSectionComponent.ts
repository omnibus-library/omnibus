import type { Locator, Page } from "@playwright/test";
import { BaseComponent } from "./BaseComponent";

/** Administration › General: the public server URL every link that leaves the app is built on. */
export class GeneralSectionComponent extends BaseComponent {
  readonly publicUrlCard: Locator;
  readonly publicUrlField: Locator;
  readonly savePublicUrlButton: Locator;
  readonly clearPublicUrlButton: Locator;
  /** Where the URL in effect came from: saved here, the environment, or not set. */
  readonly publicUrlSource: Locator;
  /** The server's reason for refusing a URL, beside the field. */
  readonly publicUrlError: Locator;
  readonly publicUrlSaveStatus: Locator;

  constructor(page: Page) {
    super(page);
    this.publicUrlCard = page.getByTestId("public-url-card");
    this.publicUrlField = this.publicUrlCard.getByLabel("Public server URL");
    this.savePublicUrlButton = this.publicUrlCard.getByRole("button", {
      name: "Save public URL",
    });
    this.clearPublicUrlButton = this.publicUrlCard.getByRole("button", {
      name: "Clear saved URL",
    });
    this.publicUrlSource = page.getByTestId("public-url-status");
    this.publicUrlError = this.publicUrlCard.getByRole("alert");
    this.publicUrlSaveStatus = page.getByTestId("public-url-save-status");
  }

  async fillPublicUrl(url: string): Promise<void> {
    await this.publicUrlField.fill(url);
  }

  async savePublicUrl(): Promise<void> {
    await this.savePublicUrlButton.click();
  }

  async clearPublicUrl(): Promise<void> {
    await this.clearPublicUrlButton.click();
  }
}
