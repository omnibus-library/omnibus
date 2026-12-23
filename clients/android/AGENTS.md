# AGENTS.md

Guidance for AI coding agents working in this project.

## Project Overview

Omnibus is a single-module Android app (`:app`) written in Kotlin with Jetpack Compose and Material 3.

- Package / namespace: `com.omnibus.omnibus`
- Min SDK 24, target/compile SDK 37, Java 11 bytecode
- Dependencies and plugin versions are managed in `gradle/libs.versions.toml`

### Related Projects

This app is one client of [Omnibus](https://github.com/omnibus-library/omnibus), a self-hosted library server. That repository also contains the server and the other clients, which are the reference for behavior, design, and API usage:

| Path | What it is | Use it for |
|---|---|---|
| [`omnibus-ios/`](https://github.com/omnibus-library/omnibus/tree/main/omnibus-ios) | Native iOS client (SwiftUI) | Screen flows, copy, and UX parity. The closest analogue to this app. |
| [`frontend/`](https://github.com/omnibus-library/omnibus/tree/main/frontend) | Web client (Rust/Dioxus) | Behavior the native clients mirror. Design tokens live in `frontend/assets/atrium.css`. |
| [`server/`](https://github.com/omnibus-library/omnibus/tree/main/server) | API server (Rust) | Endpoints and request/response shapes (`server/src/backend/routes.rs`). |
| [`docs/design/atrium-design-system.md`](https://github.com/omnibus-library/omnibus/blob/main/docs/design/atrium-design-system.md) | Atrium design system | Palette, spacing, type, and motion. `ui/theme/` mirrors these. |

When adding or changing a feature, check how iOS does it first and match it unless there's an Android-specific reason not to. The design-system docs below are such a reason: where one applies, follow it over iOS. Read the files on GitHub, or clone the repository if you need to search it.

## Layout

```
.
├── app/src/main/java/com/omnibus/omnibus/   # App source (UI theme lives in ui/theme/)
├── app/src/test/                            # JVM unit tests
├── app/src/androidTest/                     # Instrumented tests
├── app/src/screenshotTest/                  # Compose preview screenshot tests
├── openspec/specs/                          # Specs, the source of truth for each feature
├── openspec/changes/                        # Proposed spec changes, not yet built
├── docs/conventions/                        # Path-scoped conventions (see Conventions below)
├── docs/engineering/                        # Engineering guidelines (read these)
├── docs/design-system/                      # Design-system rules for UI components (read these)
└── gradle/libs.versions.toml                # Version catalog
```

## Commands

Run from the repository root:

```bash
./gradlew assembleDebug          # Build a debug APK
./gradlew test                   # Run JVM unit tests
./gradlew connectedAndroidTest   # Run instrumented tests (requires a device/emulator)
./gradlew testDebugScreenshotTestDefaultTestSuite    # Run screenshot tests (no device needed)
./gradlew updateDebugScreenshotTestDefaultTestSuite  # Re-record screenshot references
./gradlew lint                   # Run Android lint
```

Releases are automated with release-please; see [Releases](README.md#releases) in the repo README. Never edit `appVersionName`, `versionName` or `versionCode` in `app/build.gradle.kts` by hand.

## Specs

Specs live in `openspec/specs/` and follow the OpenSpec workflow. A feature with a spec is built to that spec: it wins over iOS and over any ticket. Contribution starts with a spec proposal: don't change behavior in code without a spec change agreed first, unless you are correcting an implementation that doesn't follow an existing spec. [Contributing](docs/engineering/contributing.md) sets out the rules.

## Engineering Guidelines

Follow the documents in `docs/engineering/`:

- [Architecture](docs/engineering/architecture.md): MVVM, uni-directional data flow (state flows up from data layers to the UI, events flow down from the UI to data layers), and standard concurrency best practices.
- [Feature Layers](docs/engineering/feature-layers.md): Screen (Compose) → ViewModel → Repository → Data sources, with conventions per layer. The login feature is the reference implementation.
- [Contributing](docs/engineering/contributing.md): Spec first. Behavior changes start as an OpenSpec proposal, and code follows an agreed spec change. The only code change without one corrects an implementation that doesn't follow an existing spec.
- [Commits](docs/engineering/commits.md): Never commit directly to `main`; work on a branch and merge via pull request. Use [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/#specification).
- [Pull Requests](docs/engineering/pull-requests.md): Each PR delivers one meaningful change to the user experience. Split features by user impact, never by architecture layer. Deliver a multi-PR feature as one linear `gh stack`.
- [Local Storage](docs/engineering/local-storage.md): Where data lives on the device. Data that belongs to a library goes in the Room database, scoped by library id; secrets, shared settings and binary caches stay outside it. Read it before storing anything new.
- [KDocs](docs/engineering/kdocs.md): Document public APIs with KDoc. Keep descriptions concise and avoid restating what is obvious from the signature.

## Conventions

Conventions are short, tightly scoped guidelines in `docs/conventions/<type>/`. Each opens with frontmatter: a
`description` and the `paths` globs it applies to. Read a convention before you touch a file its globs match. Claude
Code loads them automatically through symlinks in `.claude/rules/` (and `android-*.md` in the monorepo's root
`.claude/rules/`); add a symlink in both places for each new convention, and list it below.

| Convention | Applies to | What it covers |
|---|---|---|
| [Testing principles](docs/conventions/engineering/testing/principles.md) | `**/*.kt` | Which test type to use, what makes a test worth having and reliable, deriving cases from spec scenarios, fakes over mocks, and the design smells hard-to-test code shows |
| [Unit tests](docs/conventions/engineering/testing/unit.md) | `app/src/test/**` | Kotest DescribeSpec structure, scenario mapping, neutral `sut()` defaults, `checkAll`, Turbine, random fixtures |
| [Instrumented tests](docs/conventions/engineering/testing/instrumented.md) | `app/src/androidTest/**` | When the runtime is needed, JUnit4 + Compose rule, scenario tags, independence from screen size |
| [Screenshot tests](docs/conventions/engineering/testing/screenshot.md) | `app/src/screenshotTest/**` | Regression guarding only, recording and reviewing references |
| [Shared UI principles](docs/conventions/engineering/architecture/shared-ui/principles.md) | `**/feature/**/*.kt`, `**/ui/components/**` | One-off, feature-shared and app-shared composables, when to promote, spotting near-duplicates, wrapping Material 3 components |
| [Shared component APIs](docs/conventions/engineering/architecture/shared-ui/component-api.md) | `**/ui/components/**`, `**/feature/**/ui/**` | Parameter order, slots, state hoisting, no domain types, `XxxDefaults`, stability annotations, what ships with a shared component |
| [Theming](docs/conventions/engineering/architecture/shared-ui/theming.md) | `**/ui/theme/**`, `**/feature/**/*.kt`, `**/ui/components/**` | `OmnibusTheme` as the only theme API, complete Material backfill, the type scale, raw values, where tokens come from |

## Design System

Follow the documents in `docs/design-system/` when building or changing UI:

- [Bottom Sheets](docs/design-system/bottom-sheet.md): When to use a bottom sheet instead of a full screen, dialog, menu or snackbar, what content belongs on one, and how sheets behave, look and adapt to wide windows. Read it before adding a sheet or putting content in one.

## General

- Add new dependencies through the version catalog (`libs.versions.toml`) rather than hard-coding coordinates in `build.gradle.kts`.
- Build UI with Compose, following the shared UI conventions above; theme code lives in `ui/theme/` ([Theming](docs/conventions/engineering/architecture/shared-ui/theming.md)).
- Add or update tests alongside behavior changes, following the testing conventions above, and make sure `./gradlew test` passes before finishing.
