import type { Locator, Page } from "@playwright/test";
import { BaseComponent } from "./BaseComponent";

/**
 * The Files & Details sync row's Omnisync line, an admin's Generate, Cancel,
 * Regenerate and Remove, the generate dialog and the two confirmations.
 * Open the Files & Details tab first.
 */
export class OmnisyncRowComponent extends BaseComponent {
  readonly root: Locator;
  /** The status: every line the row shows, run together. */
  readonly lines: Locator;
  // Test ids: a test asserts each control absent, which a renamed label would pass.
  readonly generateButton: Locator;
  readonly regenerateButton: Locator;
  readonly cancelButton: Locator;
  readonly removeButton: Locator;
  /** How far a running match is, as a progress bar. */
  readonly progress: Locator;

  readonly generateDialog: Locator;
  readonly regenerateDialog: Locator;
  readonly ebookGroup: Locator;
  readonly audioGroup: Locator;
  readonly cost: Locator;
  readonly confirmGenerateButton: Locator;
  readonly generateError: Locator;

  readonly cancelDialog: Locator;
  /** The cancel confirmation's dismiss button, "Keep matching". */
  readonly keepMatchingButton: Locator;
  readonly confirmCancelButton: Locator;
  readonly removeDialog: Locator;
  readonly confirmRemoveButton: Locator;

  constructor(page: Page) {
    super(page);
    this.root = page.getByTestId("omnisync-row");
    this.lines = this.root.getByRole("status");
    this.generateButton = page.getByTestId("omnisync-generate");
    this.regenerateButton = page.getByTestId("omnisync-regenerate");
    this.cancelButton = page.getByTestId("omnisync-cancel");
    this.removeButton = page.getByTestId("omnisync-remove");
    this.progress = page.getByTestId("omnisync-progress");
    this.generateDialog = page.getByRole("dialog", {
      name: "Generate Omnisync map",
    });
    this.regenerateDialog = page.getByRole("dialog", {
      name: "Regenerate Omnisync map",
    });
    const dialog = this.generateDialog.or(this.regenerateDialog);
    this.ebookGroup = dialog.getByRole("group", { name: "Ebook" });
    this.audioGroup = dialog.getByRole("group", { name: "Audiobook" });
    this.cost = page.getByTestId("omnisync-cost");
    this.confirmGenerateButton = page.getByTestId("omnisync-generate-confirm");
    this.generateError = page.getByTestId("omnisync-error");
    this.cancelDialog = page.getByTestId("omnisync-cancel-dialog");
    this.keepMatchingButton = page.getByTestId("omnisync-cancel-dialog-cancel");
    this.confirmCancelButton = page.getByTestId(
      "omnisync-cancel-dialog-confirm",
    );
    this.removeDialog = page.getByTestId("omnisync-remove-dialog");
    this.confirmRemoveButton = page.getByTestId(
      "omnisync-remove-dialog-confirm",
    );
  }

  /** The dialog's ebook radio for the file the row names `label`. */
  ebookChoice(label: string): Locator {
    return this.ebookGroup.getByRole("radio", {
      name: new RegExp(`^${escapeRegExp(label)}`),
    });
  }

  /** The dialog's audio radio for one file, by the name the row gives it. */
  audioFileChoice(label: string): Locator {
    return this.audioGroup.getByRole("radio", {
      name: new RegExp(`^${escapeRegExp(label)}`),
    });
  }

  /** The dialog's "All files, played in order" radio. */
  allFilesChoice(): Locator {
    return this.audioGroup.getByRole("radio", {
      name: /^All files, played in order/,
    });
  }

  async openGenerate(): Promise<void> {
    await this.generateButton.click();
  }

  async openRegenerate(): Promise<void> {
    await this.regenerateButton.click();
  }

  async pickEbook(label: string): Promise<void> {
    await this.ebookChoice(label).check();
  }

  async pickAudioFile(label: string): Promise<void> {
    await this.audioFileChoice(label).check();
  }

  async pickAllFiles(): Promise<void> {
    await this.allFilesChoice().check();
  }

  /** Generate in the dialog; a test wraps it in `expectMutation`. */
  async confirmGenerate(): Promise<void> {
    await this.confirmGenerateButton.click();
  }

  async cancel(): Promise<void> {
    await this.cancelButton.click();
  }

  /** Stop matching in the confirmation; a test wraps it in `expectMutation`. */
  async confirmCancel(): Promise<void> {
    await this.confirmCancelButton.click();
  }

  async remove(): Promise<void> {
    await this.removeButton.click();
  }

  /** Remove in the confirmation; a test wraps it in `expectMutation`. */
  async confirmRemove(): Promise<void> {
    await this.confirmRemoveButton.click();
  }
}

function escapeRegExp(text: string): string {
  return text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}
