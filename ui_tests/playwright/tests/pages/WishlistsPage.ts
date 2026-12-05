import type { Locator, Page } from "@playwright/test";
import { TopNavComponent } from "../components/TopNavComponent";
import { BasePage } from "./BasePage";

/** The household wishlists at `/wishlists`. */
export class WishlistsPage extends BasePage {
  protected readonly urlPattern = /\/wishlists(\?.*)?$/;

  readonly topNav: TopNavComponent;

  readonly root: Locator;
  /** The page's title, which shows once the list has loaded. */
  readonly heading: Locator;
  readonly rows: Locator;
  /** The Request menu's ebook item, once a row's menu is open. */
  readonly requestEbookItem: Locator;
  /** The Request menu's audiobook item, once a row's menu is open. */
  readonly requestAudiobookItem: Locator;
  /** The add search's field, once its panel is open. */
  readonly addSearchField: Locator;

  constructor(page: Page) {
    super(page);
    this.topNav = new TopNavComponent(page);
    this.root = page.getByTestId("wishlists-page");
    this.heading = page.getByTestId("wishlists-heading");
    this.rows = page.getByTestId("wishlists-row");
    this.requestEbookItem = page.getByRole("menuitem", {
      name: "Request ebook",
    });
    this.requestAudiobookItem = page.getByRole("menuitem", {
      name: "Request audiobook",
    });
    this.addSearchField = page
      .getByTestId("wishlists-add-panel")
      .getByRole("searchbox", { name: "Title, author or ISBN" });
  }

  protected get readyLocator(): Locator {
    return this.root;
  }

  async goto(): Promise<void> {
    await this.openAndSettle("/wishlists");
  }

  /** The row for the book called `title`. */
  row(title: string): Locator {
    return this.rows.filter({
      has: this.page.getByRole("link", { name: title, exact: true }),
    });
  }

  /** The Request button on `title`'s row. */
  requestButton(title: string): Locator {
    return this.row(title).getByTestId("wishlists-request");
  }

  async openRequestMenu(title: string): Promise<void> {
    await this.requestButton(title).click();
  }

  /** Starts an ebook request for `title`. It opens the book on the Requests page. */
  async requestEbook(title: string): Promise<void> {
    await this.openRequestMenu(title);
    await this.requestEbookItem.click();
  }

  /** Starts an audiobook request for `title`. It opens the book on the Requests page. */
  async requestAudiobook(title: string): Promise<void> {
    await this.openRequestMenu(title);
    await this.requestAudiobookItem.click();
  }
}
