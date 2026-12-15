import type { Locator, Page } from "@playwright/test";
import { BaseComponent } from "./BaseComponent";

/** Position sync: the dialog where a reader links a book's ebook to its audio, checks the link, and unlinks them. */
export class AlignmentModalComponent extends BaseComponent {
  readonly root: Locator;
  readonly lanes: Locator;
  readonly narrationChoice: Locator;
  readonly matchNote: Locator;
  readonly confirmButton: Locator;
  readonly unlinkButton: Locator;
  readonly unlinkConfirmButton: Locator;
  readonly keepLinkedButton: Locator;
  readonly cancelButton: Locator;
  readonly errorAlert: Locator;

  constructor(page: Page) {
    super(page);
    this.root = page.getByTestId("alignment-modal");
    this.lanes = page.getByTestId("alignment-lanes");
    this.narrationChoice = page.getByTestId("alignment-choice");
    this.matchNote = page.getByTestId("alignment-note");
    this.confirmButton = page.getByTestId("alignment-confirm");
    this.unlinkButton = page.getByTestId("alignment-unlink");
    this.unlinkConfirmButton = page.getByTestId("alignment-unlink-confirm");
    this.keepLinkedButton = page.getByTestId("alignment-keep");
    this.cancelButton = page.getByTestId("alignment-cancel");
    this.errorAlert = this.root.getByRole("alert");
  }

  async confirm(): Promise<void> {
    await this.confirmButton.click();
  }

  /** Opens the question; nothing is unlinked until `confirmUnlink`. */
  async unlink(): Promise<void> {
    await this.unlinkButton.click();
  }

  async confirmUnlink(): Promise<void> {
    await this.unlinkConfirmButton.click();
  }

  async keepLinked(): Promise<void> {
    await this.keepLinkedButton.click();
  }

  async cancel(): Promise<void> {
    await this.cancelButton.click();
  }
}
