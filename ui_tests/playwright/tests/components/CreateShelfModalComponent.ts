import type { Locator, Page } from "@playwright/test";
import { BaseComponent } from "./BaseComponent";

/** The New shelf modal, opened from the landing gallery or the shelves index. */
export class CreateShelfModalComponent extends BaseComponent {
  readonly root: Locator;
  readonly handPickedButton: Locator;
  readonly nameField: Locator;
  readonly searchField: Locator;
  /** Ticked as the modal opens: the new shelf goes on the Library row. */
  readonly favoriteCheck: Locator;
  readonly createButton: Locator;
  readonly errorMessage: Locator;

  constructor(page: Page) {
    super(page);
    this.root = page.getByTestId("create-shelf-modal");
    this.handPickedButton = this.root.getByRole("button", {
      name: /hand-picked/i,
    });
    this.nameField = this.root.getByTestId("shelf-name-input");
    this.searchField = this.root.getByLabel("Search your library");
    this.favoriteCheck = this.root.getByRole("checkbox", {
      name: "Favorite: show it on my Library row",
    });
    this.createButton = this.root.getByTestId("shelf-create-submit");
    this.errorMessage = page.getByTestId("shelf-create-error");
  }

  /** Picks the hand-picked kind and names it; no books yet is a valid shelf. */
  async fillHandPickedShelf(name: string): Promise<void> {
    await this.handPickedButton.click();
    await this.nameField.fill(name);
  }

  /** Names the shelf, over whatever name the modal opened with. */
  async nameShelf(name: string): Promise<void> {
    await this.nameField.fill(name);
  }

  /** Unticks Favorite, so the new shelf stays off the Library row. */
  async leaveOffLibraryRow(): Promise<void> {
    await this.favoriteCheck.uncheck();
  }

  /** Finds a book in the hand-picked body's picker and picks it. */
  async pickBook(query: string, bookUuid: string): Promise<void> {
    await this.searchField.fill(query);
    await this.root.getByTestId(`picker-tile-${bookUuid}`).click();
  }

  async create(): Promise<void> {
    await this.createButton.click();
  }

  /** The modal's computed CSS position. */
  cssPosition(): Promise<string> {
    return this.root.evaluate((el) => getComputedStyle(el).position);
  }

  /** Scrolls the page underneath the modal with the mouse wheel. */
  async scrollPageUnder(): Promise<void> {
    await this.page.mouse.wheel(0, 600);
  }
}
