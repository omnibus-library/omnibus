import type { Locator, Page } from "@playwright/test";
import { BaseComponent } from "./BaseComponent";

/** The Your reading card's reads line and reading log: the rail of reads, the picked read's sessions and Delete read. */
export class ReadingLogComponent extends BaseComponent {
  /** "3 reads · Started Dec 1, 2026"; absent with no reads. */
  readonly readsLine: Locator;
  readonly root: Locator;
  /** One tab per read, newest first; each is named by its whole caption, "Read 2, stopped at 34%, …". */
  readonly reads: Locator;
  readonly slip: Locator;
  readonly sessions: Locator;
  readonly deleteButton: Locator;
  readonly deleteDialog: Locator;
  readonly deleteConfirm: Locator;
  readonly deleteCancel: Locator;

  constructor(page: Page) {
    super(page);
    this.readsLine = page.getByTestId("reads-line");
    this.root = page.getByTestId("reading-log");
    this.reads = this.root.getByRole("tab");
    this.slip = this.root.getByRole("tabpanel");
    this.sessions = this.slip.getByTestId("reading-log-session");
    this.deleteButton = this.slip.getByRole("button", { name: "Delete read" });
    this.deleteDialog = page.getByTestId("read-delete-modal");
    this.deleteConfirm = page.getByTestId("read-delete-modal-confirm");
    this.deleteCancel = page.getByTestId("read-delete-modal-cancel");
  }

  /** The tab for read `n`, numbered from the oldest. */
  read(n: number): Locator {
    return this.root.getByRole("tab", { name: new RegExp(`^Read ${n},`) });
  }

  async pick(n: number): Promise<void> {
    await this.read(n).click();
  }

  /** Opens the picked read's delete confirmation. */
  async askToDelete(): Promise<void> {
    await this.deleteButton.click();
  }
}
