import type { Locator, Page } from "@playwright/test";
import { clauseCount, shelvesUrls } from "../contracts/shelves";
import type { FilterClause, FilterField } from "../data/libraryFilters";
import { holdRequests } from "../utils/api";
import { BaseComponent } from "./BaseComponent";
import {
  FILTER_FIELD_NAMES,
  FilterPickerDialogComponent,
} from "./FilterPickerDialogComponent";

/** The filter bar over the library list and the shelf page's members. */
export class FilterBarComponent extends BaseComponent {
  readonly picker: FilterPickerDialogComponent;

  readonly root: Locator;
  /** Every facet, one per field, in the bar's order. */
  readonly facets: Locator;
  /** The clear buttons, one on each active facet. */
  readonly facetClearButtons: Locator;
  readonly clearAllButton: Locator;
  /** Offered on All Books once a filter is on; opens the New shelf modal. */
  readonly saveAsShelfButton: Locator;

  private heldReads = 0;

  constructor(page: Page) {
    super(page);
    this.picker = new FilterPickerDialogComponent(page);
    this.root = page.getByRole("group", { name: "Library filters" });
    this.facets = this.root.locator(".fb-facet");
    this.facetClearButtons = this.root.getByRole("button", {
      name: /^Clear the .+ filter$/,
    });
    this.clearAllButton = page.getByRole("button", { name: "Clear all" });
    this.saveAsShelfButton = this.root.getByRole("button", {
      name: "Save as shelf",
    });
  }

  /** The facet for `field`, named for the field and, while active, what it keeps. */
  facet(field: FilterField): Locator {
    return this.root.getByRole("button", {
      name: new RegExp(`^${FILTER_FIELD_NAMES[field]}(?: |$)`),
    });
  }

  facetClearButton(field: FilterField): Locator {
    return this.root.getByRole("button", {
      name: `Clear the ${FILTER_FIELD_NAMES[field]} filter`,
    });
  }

  async openFacet(field: FilterField): Promise<void> {
    await this.facet(field).click();
  }

  /** Opens `clause`'s facet, builds it there and applies it, which refetches the list. */
  async addClause(clause: FilterClause): Promise<void> {
    await this.openFacet(clause.field);
    await this.picker.build(clause);
    await this.picker.apply();
  }

  async removeClause(field: FilterField): Promise<void> {
    await this.facetClearButton(field).click();
  }

  async clearAll(): Promise<void> {
    await this.clearAllButton.click();
  }

  /** Opens the New shelf modal filled in from the filter. */
  async saveAsShelf(): Promise<void> {
    await this.saveAsShelfButton.click();
  }

  /**
   * Parks the shelf member reads that carry exactly `clauses` filter clauses,
   * or every read when omitted. The release lets them through and drops every
   * route on the page.
   */
  async holdShelfReads(clauses?: number): Promise<() => Promise<void>> {
    this.heldReads = 0;
    const release = await holdRequests(
      this.page,
      shelvesUrls.page,
      (request) => {
        const parks = clauses === undefined || clauseCount(request) === clauses;
        if (parks) this.heldReads += 1;
        return parks;
      },
    );
    return async () => {
      release();
      await this.page.unrouteAll({ behavior: "wait" });
    };
  }

  /** How many parked shelf reads have reached the route. */
  heldShelfReads(): number {
    return this.heldReads;
  }
}
