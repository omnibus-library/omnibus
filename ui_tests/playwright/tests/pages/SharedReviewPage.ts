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
  /** The note under a review that Omnibus can be hosted, until the visitor dismisses it. */
  readonly hostNote: Locator;
  readonly hostLink: Locator;
  readonly hostDismissButton: Locator;

  constructor(readonly page: Page) {
    // The stage's own title: a review's text may bring headings of its own.
    this.bookTitle = page
      .getByRole("banner")
      .getByRole("heading", { level: 1 });
    this.review = page.getByRole("article");
    this.goneHeading = page.getByRole("heading", {
      name: "Nothing to read here",
    });
    this.hostNote = page.getByRole("complementary", { name: "About Omnibus" });
    this.hostLink = this.hostNote.getByRole("link", {
      name: "Host your own Omnibus",
    });
    this.hostDismissButton = this.hostNote.getByRole("button", {
      name: "Dismiss",
    });
  }

  /** Opens `link`, the absolute address a reader copied, and returns the page's response. */
  async goto(link: string): Promise<Response | null> {
    return this.page.goto(link);
  }

  async reload(): Promise<void> {
    await this.page.reload();
  }

  /** Dismisses the note about hosting Omnibus, which the browser then remembers. */
  async dismissHostNote(): Promise<void> {
    await this.hostDismissButton.click();
  }

  /** Everything the page prints, to show what it leaves out. */
  async bodyText(): Promise<string> {
    return this.page.locator("body").innerText();
  }
}
