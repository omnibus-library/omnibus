import type { Locator, Page } from "@playwright/test";
import type { HighlightColor } from "../data/highlights";
import { BaseComponent } from "./BaseComponent";

export type SearchScope = "Passages & notes" | "Passages" | "Notes";

/** The Highlights tab's search field, its scope and colour toggles, and what a search says of its results. */
export class HighlightsToolbarComponent extends BaseComponent {
  readonly searchField: Locator;
  readonly clearSearchButton: Locator;
  readonly summary: Locator;
  readonly noMatchMessage: Locator;
  private readonly scopeGroup: Locator;
  private readonly colourGroup: Locator;

  constructor(page: Page) {
    super(page);
    this.searchField = page.getByRole("searchbox", {
      name: "Search highlights",
    });
    this.clearSearchButton = page.getByRole("button", { name: "Clear search" });
    // A live region that is always there, so a test asserts its words, not its presence.
    this.summary = page.getByTestId("highlights-summary");
    this.noMatchMessage = page.getByTestId("highlights-no-match");
    this.scopeGroup = page.getByRole("group", { name: "Search in" });
    this.colourGroup = page.getByRole("group", { name: "Colour" });
  }

  /** The scope toggle called `name`; the group exists only while a search is typed. */
  scopeButton(name: SearchScope): Locator {
    return this.scopeGroup.getByRole("button", { name, exact: true });
  }

  /** The colour toggle for `name`, or the one that keeps every colour. */
  colourChip(name: HighlightColor | "All"): Locator {
    return name === "All"
      ? this.colourGroup.getByRole("button", { name, exact: true })
      : this.colourGroup.getByRole("button", { name: `Filter ${name}` });
  }

  async search(query: string): Promise<void> {
    await this.searchField.fill(query);
  }

  async chooseScope(name: SearchScope): Promise<void> {
    await this.scopeButton(name).click();
  }

  async chooseColour(name: HighlightColor | "All"): Promise<void> {
    await this.colourChip(name).click();
  }
}
