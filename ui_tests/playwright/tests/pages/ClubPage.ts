import type { Locator, Page } from "@playwright/test";
import { BasePage } from "./BasePage";

/** `/clubs/:id`: the club's book on the stage, then Overview, Notes and Books. */
export class ClubPage extends BasePage {
  protected readonly urlPattern = /\/clubs\/\d+$/;

  readonly root: Locator;
  readonly title: Locator;
  readonly byline: Locator;
  readonly tabs: Locator;
  readonly notesTab: Locator;
  readonly membersHeading: Locator;
  readonly inviteButton: Locator;
  readonly inviteDialog: Locator;
  readonly readerSearch: Locator;
  readonly pickBookButton: Locator;
  readonly pickDialog: Locator;
  readonly librarySearch: Locator;
  readonly notesPanel: Locator;
  readonly notes: Locator;
  readonly notesAhead: Locator;
  readonly noNotes: Locator;
  readonly shareHighlightsLink: Locator;

  constructor(page: Page) {
    super(page);
    this.root = page.getByTestId("club-page");
    this.title = page.getByRole("heading", { level: 1 });
    this.byline = this.root.getByText(/^(Reading|No book yet|Between books)/);
    this.tabs = page.getByRole("tablist", { name: "Club sections" });
    this.notesTab = page.getByRole("tab", { name: "Highlights" });
    this.membersHeading = page.getByRole("heading", { name: /^Members/ });
    // Overview's own button; the ⋯ menu carries the same action.
    this.inviteButton = page
      .getByRole("button", { name: "Invite a reader" })
      .first();
    this.inviteDialog = page.getByTestId("invite-reader");
    this.readerSearch = this.inviteDialog.getByLabel("Search readers");
    this.pickBookButton = page.getByRole("button", { name: "Pick a book" });
    this.pickDialog = page.getByTestId("pick-book");
    this.librarySearch = this.pickDialog.getByLabel("Search the library");
    this.notesPanel = page.getByRole("tabpanel", { name: "Highlights" });
    // The tab lists the club's notes on the book page's highlight cards.
    this.notes = this.notesPanel.getByTestId("highlight-card");
    this.notesAhead = this.notesPanel.getByTestId("club-notes-ahead");
    this.noNotes = this.notesPanel.getByText(
      "Highlights shared with the club show here.",
    );
    this.shareHighlightsLink = this.notesPanel.getByRole("link", {
      name: "Share highlights",
    });
  }

  protected get readyLocator(): Locator {
    return this.root;
  }

  async goto(clubId: number): Promise<void> {
    await this.openAndSettle(`/clubs/${clubId}`);
  }

  /** The note whose passage or text holds `text`. */
  note(text: string): Locator {
    return this.notes.filter({ hasText: text });
  }

  /** The Invite button beside `name` in Invite a reader. */
  inviteReaderButton(name: string): Locator {
    return this.inviteDialog.getByRole("button", { name: `Invite ${name}` });
  }

  /** The Start button beside `title` in Pick a book. */
  startButton(title: string): Locator {
    return this.pickDialog.getByRole("button", { name: `Start ${title}` });
  }

  /** Opens Invite a reader and searches it for `name`. */
  async searchReaders(name: string): Promise<void> {
    await this.inviteButton.click();
    await this.readerSearch.fill(name);
  }

  async invite(name: string): Promise<void> {
    await this.inviteReaderButton(name).click();
  }

  /** Opens Pick a book and searches the library for `title`. */
  async searchBooks(title: string): Promise<void> {
    await this.pickBookButton.click();
    await this.librarySearch.fill(title);
  }

  async start(title: string): Promise<void> {
    await this.startButton(title).click();
  }

  async openNotes(): Promise<void> {
    await this.notesTab.click();
  }
}
