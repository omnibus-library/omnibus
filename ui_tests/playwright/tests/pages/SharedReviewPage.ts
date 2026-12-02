import type { Locator, Page, Response } from "@playwright/test";

/**
 * The public page a review link opens, as a visitor with no account sees it. It is
 * server-rendered HTML, not the React app, so it shares none of `BasePage`'s waits.
 */
export class SharedReviewPage {
  /** The book's title, on a link that opens a review. */
  readonly bookTitle: Locator;
  readonly review: Locator;
  /** What every link that opens nothing shows instead. */
  readonly goneHeading: Locator;

  constructor(readonly page: Page) {
    // The stage's own title: a review's text may bring headings of its own.
    this.bookTitle = page
      .getByRole("banner")
      .getByRole("heading", { level: 1 });
    this.review = page.getByRole("article");
    this.goneHeading = page.getByRole("heading", {
      name: "Nothing to read here",
    });
  }

  /** Opens `link`, the absolute address a reader copied, and returns the page's response. */
  async goto(link: string): Promise<Response | null> {
    return this.page.goto(link);
  }

  /** Everything the page prints, to show what it leaves out. */
  async bodyText(): Promise<string> {
    return this.page.locator("body").innerText();
  }
}
