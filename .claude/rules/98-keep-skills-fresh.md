# 98 — Keep skills fresh

Skills under [.claude/skills/](../skills/) are recipes that reference the current shape of the code. When the code changes, the skill can go stale and start handing out wrong advice.

When touching any of the following areas, re-read the matching skill and update it in the **same** change:

| Code area | Skill to re-check |
|---|---|
| `server/src/backend.rs`, `server/src/backend/conditional.rs`, `server/src/backend/openapi.rs`, `server/src/main.rs`, `server/src/backend/routes.rs`, `frontend-js/src/api/`, `db/src/books/`, `db/src/settings/`, `db/src/scanner.rs`, `db/src/ebook.rs`, `db/src/indexer/`, `db/src/library_layout.rs`, `db/src/worker.rs`, `db/migrations/`, `shared/src/lib.rs` | [add-backend-route](../skills/add-backend-route/SKILL.md) |
| `ui_tests/playwright/tests/{fixtures,utils,pages,components,apiRequests,contracts,data}/`, `ui_tests/playwright/lint/`, selector conventions (incl. [04a-playwright-surfaces.md](04a-playwright-surfaces.md), [04c-playwright-filters.md](04c-playwright-filters.md), [04e-playwright-stats.md](04e-playwright-stats.md) and [04f-playwright-omnisync.md](04f-playwright-omnisync.md)), page-object conventions ([04d-playwright-page-objects.md](04d-playwright-page-objects.md)) | [add-playwright-flow](../skills/add-playwright-flow/SKILL.md) |
| `frontend-js/src/pages/Library/` (incl. `Library.css`'s `.lmq` block) | [ui-validate](../skills/ui-validate/SKILL.md) — it drives the landing page as its smoke surface |
| `server/src/backend.rs` (`_health`), `server/src/auth/{boot.rs,gate.rs,handlers.rs}`, `scripts/dev-server-up.sh`, `justfile` (`dev-up`), `.env.example`, `ui_tests/playwright/playwright.config.ts` (baseURL) | [ui-validate](../skills/ui-validate/SKILL.md) |
| `docs/qa/agentic_exploration/flows/` (each flow doc's `Steps`, `Pass`, `Journal`, and `Sharp edges` headings, and the README's "Not covered" section) | [ui-validate](../skills/ui-validate/SKILL.md) — step 6 sends you to the flow doc |
| `scripts/e2e-ci.sh`, `scripts/lib/scratch-server.sh`, `justfile` (`e2e-ci`) | [add-playwright-flow](../skills/add-playwright-flow/SKILL.md), [ui-validate](../skills/ui-validate/SKILL.md) |
| `docs/qa/agentic_exploration/` (esp. the `flows/README.md` flow table the sampler parses — its `Runs` and `Drawn after` columns — and each flow doc's `Surfaces` row), `scripts/explore/` (incl. `audit_lib/` — the skill quotes `audit.json`'s field names and the journal's location), `server/src/backend/users.rs` (account provisioning), `server/src/auth/handlers.rs` (login) | [agentic-exploration](../skills/agentic-exploration/SKILL.md) |
| `mock-kobo/src/api.rs` (the control API routes and bodies), `mock-kobo/src/cli.rs` (`serve` flags), `server/src/backend/kobo/`, `docs/kobo.md` | [kobo-validate](../skills/kobo-validate/SKILL.md) |
| `scripts/koreader-dev.sh`, `scripts/koreader_home.py` (what `--local` sets up), `ui_tests/koreader/` (the image and its `koreader-vnc` entry), `server/src/backend/koreader/` (plugin routes), `server/src/backend/kosync/`, `docs/koreader.md` | [koreader-validate](../skills/koreader-validate/SKILL.md) |
| `omnibus-ios/omnibus/App/DebugScreenLink.swift`, `omnibus-ios/omnibus/App/DebugOrientation.swift`, the `--uitest-*` hooks in `omnibus-ios/omnibus/App/AppState.swift`, `omnibus-ios/omnibus/Features/Auth/` (sign-in fields), `scripts/ios-validate.sh`, `scripts/ios-test.sh`, `scripts/lib/ios-sim.sh`, `scripts/ios-pose.sh`, `scripts/lib/ios-pose-helper.m`, `mock-requests/src/cli.rs`, `mock-requests/src/control.rs`, `mock-requests/src/ntfy.rs`, `mock-requests/src/wire/ntfy.rs`, `omnibus-ios/omnibus/Features/Settings/{NotificationsView,NtfyConnectionSheet}.swift` | [ios-validate](../skills/ios-validate/SKILL.md) — its tour template signs in and opens screens through these |
| `flake.nix` (the `nixpkgs-openspec` rev) | the `openspec*` skills in [.agents/skills/](../../.agents/skills/) — run `openspec update` so they match the newly pinned CLI; they are generated, never hand-edited |

If a skill no longer has a corresponding code area (the pattern was removed), delete the skill rather than leaving it outdated.

A skill is "stale" if: the file paths it references no longer exist, the function/module names it names have been renamed, or the steps it prescribes would no longer produce a working result, or if the underlying assumptions it relies on have changed.

The same applies to **file:line citations** in the rules, skills, and [docs/style-guide.md](../../docs/style-guide.md): a bare `path/to/file.rs:NN` anchor rots the moment the cited file is edited or split. Prefer function-name anchors (e.g. "`reindex` in `db/src/indexer/ebooks.rs`"); when you touch a file that other docs cite by line, refresh those citations in the same change.
