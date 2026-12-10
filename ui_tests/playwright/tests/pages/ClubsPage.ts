import type { Locator, Page } from "@playwright/test";
import { TopNavComponent } from "../components/TopNavComponent";
import { BasePage } from "./BasePage";

/** `/clubs`: your invitations, your clubs and open ones, and New club. */
export class ClubsPage extends BasePage {
  protected readonly urlPattern = /\/clubs$/;

  readonly topNav: TopNavComponent;

  readonly titleHeading: Locator;
  readonly newClubButton: Locator;
  readonly newClubDialog: Locator;
  readonly nameField: Locator;
  readonly createButton: Locator;
  readonly newClubError: Locator;
  readonly yourClubs: Locator;

  constructor(page: Page) {
    super(page);
    this.topNav = new TopNavComponent(page);
    this.titleHeading = page.getByRole("heading", { level: 1, name: "Clubs" });
    // The header's button; an empty page draws a second one under No clubs yet.
    this.newClubButton = page.getByRole("button", { name: "New club" }).first();
    this.newClubDialog = page.getByTestId("new-club");
    this.nameField = this.newClubDialog.getByLabel("Name");
    this.createButton = page.getByTestId("new-club-confirm");
    this.newClubError = this.newClubDialog.getByRole("alert");
    this.yourClubs = page.getByRole("region", { name: "Your clubs" });
  }

  protected get readyLocator(): Locator {
    return this.titleHeading;
  }

  async goto(): Promise<void> {
    await this.openAndSettle("/clubs");
  }

  /** The invitation to the club named `name`. */
  invitation(name: string): Locator {
    return this.page.getByTestId("club-invitation").filter({ hasText: name });
  }

  /** Your club's card, found by its name. */
  clubCard(name: string): Locator {
    return this.page.getByTestId("club-card").filter({ hasText: name });
  }

  /** Opens New club and fills in its name. */
  async fillNewClub(name: string): Promise<void> {
    await this.newClubButton.click();
    await this.nameField.fill(name);
  }

  async createClub(): Promise<void> {
    await this.createButton.click();
  }

  async acceptInvitation(name: string): Promise<void> {
    await this.invitation(name).getByRole("button", { name: "Accept" }).click();
  }
}
