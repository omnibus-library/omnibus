import type { Locator, Page } from "@playwright/test";
import { BaseComponent } from "./BaseComponent";

/** Administration › Maintenance's Omnisync card: the switch, then the model, the book being matched and the queue while it is on. */
export class OmnisyncCardComponent extends BaseComponent {
  readonly card: Locator;
  readonly toggle: Locator;
  /** "Omnisync is on" or "Omnisync is off", beside the switch. */
  readonly state: Locator;
  readonly note: Locator;
  /** The rows under the switch, drawn only while Omnisync is on. */
  readonly details: Locator;
  readonly modelLine: Locator;
  readonly credit: Locator;
  readonly modelRetryButton: Locator;
  readonly running: Locator;
  readonly waiting: Locator;
  readonly switchError: Locator;

  constructor(page: Page) {
    super(page);
    this.card = page.getByTestId("omnisync-card");
    this.toggle = this.card.getByRole("switch", { name: "Omnisync" });
    this.state = page.getByTestId("omnisync-state");
    this.note = page.getByTestId("omnisync-note");
    this.modelLine = page.getByTestId("omnisync-model");
    this.credit = page.getByTestId("omnisync-credit");
    this.details = page.getByTestId("omnisync-details");
    this.modelRetryButton = page.getByTestId("omnisync-model-retry");
    this.running = page.getByTestId("omnisync-running");
    this.waiting = page.getByTestId("omnisync-waiting");
    this.switchError = page.getByTestId("omnisync-switch-error");
  }

  /** The link to the book being matched, by its title. */
  runningBook(title: string): Locator {
    return this.running.getByRole("link", { name: title });
  }

  /** Flips the switch; a test wraps it in `expectMutation`. */
  async flip(): Promise<void> {
    await this.toggle.click();
  }
}
