import type { Locator, Page } from "@playwright/test";
import { CleanupSectionComponent } from "../components/CleanupSectionComponent";
import { GeneralSectionComponent } from "../components/GeneralSectionComponent";
import { HealthSectionComponent } from "../components/HealthSectionComponent";
import { IntegrationsSectionComponent } from "../components/IntegrationsSectionComponent";
import { LibrarySectionComponent } from "../components/LibrarySectionComponent";
import { LogsSectionComponent } from "../components/LogsSectionComponent";
import { MaintenanceSectionComponent } from "../components/MaintenanceSectionComponent";
import { MetadataSectionComponent } from "../components/MetadataSectionComponent";
import { NotificationsSectionComponent } from "../components/NotificationsSectionComponent";
import { SharingSectionComponent } from "../components/SharingSectionComponent";
import { UsersSectionComponent } from "../components/UsersSectionComponent";
import { SettingsShellPage } from "./SettingsShellPage";

/** A `?section=` slug of the administration sidebar. */
export type AdminSection =
  | "sources"
  | "maintenance"
  | "metadata"
  | "cleanup"
  | "general"
  | "people"
  | "sharing"
  | "integrations"
  | "notifications"
  | "health"
  | "logs";

/** Server administration at `/admin`: the sections an administrator owns. */
export class AdminPage extends SettingsShellPage<AdminSection> {
  readonly library: LibrarySectionComponent;
  readonly maintenance: MaintenanceSectionComponent;
  readonly metadata: MetadataSectionComponent;
  readonly cleanup: CleanupSectionComponent;
  readonly general: GeneralSectionComponent;
  readonly users: UsersSectionComponent;
  readonly sharing: SharingSectionComponent;
  readonly integrations: IntegrationsSectionComponent;
  readonly notifications: NotificationsSectionComponent;
  readonly health: HealthSectionComponent;
  readonly logs: LogsSectionComponent;

  readonly forbiddenNotice: Locator;
  readonly settingsLink: Locator;

  constructor(page: Page) {
    super(page, {
      path: "/admin",
      layoutTestId: "admin-layout",
      title: "Administration",
      navTestId: "admin-nav",
    });
    this.library = new LibrarySectionComponent(page);
    this.maintenance = new MaintenanceSectionComponent(page);
    this.metadata = new MetadataSectionComponent(page);
    this.cleanup = new CleanupSectionComponent(page);
    this.general = new GeneralSectionComponent(page);
    this.users = new UsersSectionComponent(page);
    this.sharing = new SharingSectionComponent(page);
    this.integrations = new IntegrationsSectionComponent(page);
    this.notifications = new NotificationsSectionComponent(page);
    this.health = new HealthSectionComponent(page);
    this.logs = new LogsSectionComponent(page);
    this.forbiddenNotice = page.getByTestId("admin-forbidden");
    this.settingsLink = page.getByTestId("admin-nav-settings");
  }

  // A reader who is not an admin gets the refusal in place of the shell.
  protected get readyLocator(): Locator {
    return this.layout.or(this.forbiddenNotice);
  }
}
