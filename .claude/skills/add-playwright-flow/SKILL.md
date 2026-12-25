---
name: add-playwright-flow
description: Recipe for adding a new Playwright E2E spec under ui_tests/playwright/tests/flows/. Triggers when the user asks to add an E2E test, add a Playwright spec, or cover a new UI flow end-to-end.
---

# Add a Playwright flow

Full conventions live in [04-playwright.md](../../rules/04-playwright.md). This is the shortened recipe.

## 1. Create the spec file

One file per user flow: `ui_tests/playwright/tests/flows/<flow-name>.spec.ts`.
(Testing the iOS reader's glue rather than a web flow? That is
`tests/ios_glue/` and its own recipe — see
[04b-playwright-ios-glue.md](../../rules/04b-playwright-ios-glue.md).)

Specs use page objects; see
[04d-playwright-page-objects.md](../../rules/04d-playwright-page-objects.md) for
the layout and rules, and the `tests/flows/check_in_*.spec.ts` specs for worked
examples. Import `test` and `expect` from a fixtures file, never from
`@playwright/test`:

```ts
import { scan } from "../contracts/scan";
import { expect, test } from "../fixtures/pageFixtures";
```

## 2. Add the page objects the flow needs

Extend an existing page or component before adding one. A section of a page is
a component the page holds: `LibrarySectionComponent` is `adminPage.library`,
built in `AdminPage`'s constructor. A new page extends `BasePage`, sets
`urlPattern` and `readyLocator`, opens through `openAndSettle(path)` and gets a
fixture in `fixtures/pageFixtures.ts`.

```ts
// components/LibrarySectionComponent.ts
export class LibrarySectionComponent extends BaseComponent {
  readonly saveButton: Locator;
  readonly status: Locator;

  constructor(page: Page) {
    super(page);
    this.saveButton = page.getByRole("button", {
      name: "Save library settings",
    });
    this.status = page.getByTestId("settings-status");
  }

  async save(): Promise<void> {
    await this.saveButton.click();
  }

  async assertSaved(): Promise<void> {
    await expect(this.status).toHaveText("Library settings saved.");
  }
}

// pages/AdminPage.ts, in the constructor
this.library = new LibrarySectionComponent(page);
```

## 3. Write the layout test

One per spec, first in the file, with no user actions: open the page, then
check its URL, the shared nav and the page's key elements.

```ts
test("show the library sources layout", async ({ adminPage }) => {
  await test.step("open the library sources", async () => {
    await adminPage.goto("sources");
  });

  await test.step("check the page and its nav", async () => {
    await adminPage.assertDisplayedFor("sources");
    await adminPage.topNav.assertDisplayed();
    await expect(adminPage.library.saveButton).toBeVisible();
  });
});
```

## 4. Write one test per user action

Happy path and error path each get their own test, and each phase is a
`test.step`:

```ts
test.describe("library sources", () => {
  test("save the library paths", async ({
    adminPage,
    expectMutation,
    scratchLibrary,
  }) => {
    await test.step("open the library sources", async () => {
      await adminPage.goto("sources");
    });

    await test.step("save the form", async () => {
      await adminPage.library.fillForm(scratchLibrary);
      await expectMutation(settings.saveLibrary(scratchLibrary), () =>
        adminPage.library.save(),
      );
      await adminPage.library.assertSaved();
    });
  });
});
```

**Error path:** before the action, pass the contract to
`forceServerError(contract)`, which every page object inherits from
`BasePage`. Keep the `expectMutation`, and wrap its contract in `failing(…)`
from `utils/api.ts` so the test still proves the request fires and gets a 500.
Then assert the UI shows the error.

```ts
await checkInPage.forceServerError(scan.search(query));
await expectMutation(failing(scan.search(query)), () =>
  flow.searchByTitle(query),
);
await expect(flow.errorMessage).toBeVisible();
```

## 5. Selector preference order

1. `getByRole` — buttons, headings, links, form landmarks, live regions.
2. `getByText` — visible text not tied to a role.
3. `getByLabel` — form inputs. Add the label in the markup if missing.
4. `getByTestId` — only when nothing else fits. Add `data-testid` in the React markup (a component's `testId` prop where it has one).
5. `locator` — last resort. Never XPath.

## 6. Where everything else goes

A spec holds tests and nothing else — no helper functions. Biome enforces the
locator half: see [04d](../../rules/04d-playwright-page-objects.md#lint).

| You need | Put it in |
|---|---|
| a locator or a UI action | the page or component object |
| a read of rendered content (an iframe, geometry) or a `page.on` listener | a page or component query or `record*` method (a locator's edges: `topEdge`/`bottomEdge` in `utils/dom.ts`) |
| an API call to seed, clean up or read back | an `apiRequests/` class, injected from `fixtures/requestFixtures.ts`; one made as the worker's reader or second reader (`readerClubsRequests`, `secondReaderProgressRequests`) from `fixtures/accountFixtures.ts` |
| a text selection in the EPUB reader | `epubReaderPage.section.selectText(text)`; the glue reports it and `epubReaderPage.selection` holds the popover (swatches, Who can see it) |
| a mutation's method, URL, body and status | a `contracts/` builder |
| a payload type or a unique test value | `data/` |
| a book at a read status | `presetReadStatus` (put back after the test) or `setReadStatus` / `parkBook` in `fixtures/dataFixtures.ts`; each deletes the book's reads before moving it, so use a book reserved for the spec ([04](../../rules/04-playwright.md)) |
| data that must be deleted after the test | a `cleanupSet` fixture (`fixtures/lifecycle.ts`) in `dataFixtures.ts`, or `accountFixtures.ts` for account state |
| a service the suite can't run (Prowlarr, qBittorrent) | a loopback `node:http` stand-in in `utils/` (`mockProwlarr.ts`, `mockQbittorrent.ts`), started and pointed at by a `dataFixtures.ts` fixture that restores the setting after (`prowlarrFor`, `qbittorrentFor`); the scratch server runs with `OMNIBUS_BOOK_REQUESTS=1`, so the admin may request. A configured download client makes the poller act on every picked request, so keep the specs that set one in a serial file, and wait for `waitForWorkerIdle` before an import: it awaits a library scan |
| an Omnisync map (generate, the queue, word timings) | the stub aligner `tools/omnisync-stub.mjs` and the `omnisyncFixtures.ts` layer — see [04f](../../rules/04f-playwright-omnisync.md) |

## 7. Run

Run the spec the way CI does — its own server build and scratch DB:

```bash
just e2e-ci tests/flows/<flow>.spec.ts   # args pass through to `playwright test`
```

A red there is worth chasing; a red against the dev server may be its DB
instead. To iterate against the dev server anyway:

```bash
just dev-up                            # idempotent, identity-checked, fast on reuse
source .claude/runtime/env.sh          # picks up PLAYWRIGHT_BASE_URL for the chosen port
cd ui_tests/playwright
pnpm exec playwright test              # pnpm, not npm/npx
```

Before pushing, lint + typecheck the TS: `just lint-ts` (Biome check + `tsc --noEmit`), or `pnpm run lint` / `pnpm run typecheck` from `ui_tests/playwright`.

If you need to drive the same page manually (for snapshots / debugging while iterating on the spec), use the [`ui-validate`](../ui-validate/SKILL.md) skill — same server, same login, Claude Preview (`mcp__Claude_Preview__preview_*`) by default.

## 8. End-of-session

Run [99-end-of-session.md](../../rules/99-end-of-session.md).
