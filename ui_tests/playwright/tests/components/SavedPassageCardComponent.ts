import type { Locator, Page } from "@playwright/test";
import { highlights } from "../contracts/highlights";
import type { HighlightColor } from "../data/highlights";
import { isResponseTo } from "../utils/api";
import { BaseComponent } from "./BaseComponent";

/** One saved passage on the Highlights tab: its note, link and actions, which a hover brings out. */
export class SavedPassageCardComponent extends BaseComponent {
  readonly metaText: Locator;
  readonly noteText: Locator;
  readonly openLink: Locator;
  readonly quoteCardButton: Locator;
  readonly saveImageButton: Locator;
  readonly moreButton: Locator;
  readonly selectBox: Locator;
  readonly audienceTag: Locator;
  readonly deleteError: Locator;
  readonly recolorError: Locator;
  private readonly confirmDeleteButton: Locator;

  constructor(
    page: Page,
    readonly root: Locator,
  ) {
    super(page);
    this.metaText = root.getByTestId("highlight-meta");
    this.noteText = root.getByTestId("highlight-note");
    this.openLink = root.getByRole("link", { name: "Open in book" });
    // Turns the card over to its shareable face, where Save image… waits.
    this.quoteCardButton = root.getByRole("button", { name: "Quote card" });
    this.saveImageButton = root.getByRole("button", { name: "Save image…" });
    // The ⋯ menu holds the colours and Delete.
    this.moreButton = root.getByRole("button", { name: "Highlight actions" });
    // Select mode's tick, which stands in for the card's actions.
    this.selectBox = root.getByRole("checkbox");
    // Who can see it, once the reader is in a club or has shared something.
    this.audienceTag = root.getByTestId("highlight-audience");
    this.deleteError = page.getByTestId("highlight-delete-error");
    // The toast a refused recolour raises; the card keeps its colour.
    this.recolorError = page
      .getByRole("status")
      .filter({ hasText: "Couldn’t recolour the passage" });
    this.confirmDeleteButton = page.getByTestId(
      "highlight-delete-modal-confirm",
    );
  }

  /** Ticks the card in select mode. */
  async select(): Promise<void> {
    await this.selectBox.check();
  }

  async openInBook(): Promise<void> {
    await this.openLink.click();
  }

  /** Turns the card over and opens the quote card editor from its back. */
  async openQuoteCard(): Promise<void> {
    await this.root.hover();
    await this.quoteCardButton.click();
    await this.saveImageButton.click();
  }

  /** Opens the delete confirm; nothing is deleted yet. */
  async startDelete(): Promise<void> {
    await this.openMenu();
    await this.root.getByRole("menuitem", { name: "Delete" }).click();
  }

  /** Picks `color` in the ⋯ menu, which asks the server to repaint the card. */
  async recolor(color: HighlightColor): Promise<void> {
    await this.openMenu();
    await this.root
      .getByRole("menuitemradio", { name: titled(color), exact: true })
      .click();
  }

  private async openMenu(): Promise<void> {
    await this.root.hover();
    await this.moreButton.click();
  }

  /** Confirms the delete and waits for the request to answer, whatever it says. */
  async confirmDelete(): Promise<void> {
    const deleted = this.page.waitForResponse(
      isResponseTo(highlights.delete()),
    );
    await this.confirmDeleteButton.click();
    await deleted;
  }

  /** Where "Open in book" leads, or null when the passage has no position. */
  async linkedPassage(): Promise<{ path: string; cfi: string | null } | null> {
    const href = await this.openLink.getAttribute("href");
    if (href === null) return null;
    const url = new URL(href, this.page.url());
    return { path: url.pathname, cfi: url.searchParams.get("cfi") };
  }
}

const titled = (color: string) =>
  color.charAt(0).toUpperCase() + color.slice(1);
