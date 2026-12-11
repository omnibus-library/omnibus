---
description: How to write screenshot tests in app/src/screenshotTest/ — what they guard (unintended visual change), what they may never claim, and how references are recorded and reviewed.
paths:
  - "app/src/screenshotTest/**"
  - "app/src/screenshotTestDefaultDebug/**"
  - "clients/android/app/src/screenshotTest/**"
  - "clients/android/app/src/screenshotTestDefaultDebug/**"
---

# Screenshot tests

A screenshot test renders a `@Preview` composable on the JVM with Layoutlib (no emulator) and compares it with a
committed reference image. It answers one question: did this component's look change when nothing meant to change
it? [principles.md](principles.md) applies too.

## What a screenshot may and may not claim

A screenshot is a regression guard, not an assertion. It passes when the image matches the reference, and the
reference is whatever was recorded. A wrong reference passes forever.

- **May:** guard a component's appearance (colour, type, spacing, states, light and dark) against unintended change.
- **May not:** prove behaviour. Callbacks, semantics and whether something renders at all are
  [instrumented tests](instrumented.md). Text formatting is a [unit test](unit.md) of the formatter.
- **May not:** prove a spec scenario, or carry a `// Scenario:` tag. A scenario that seems provable only by a
  screenshot is a spec smell (see [principles.md](principles.md#when-the-test-points-at-the-code)).

## Writing one

- Put it in `app/src/screenshotTest/kotlin/`, mirroring the package of the composable.
- Mark each `@Preview` function with `@PreviewTest`.
- Use `@PreviewLightDark` for light and dark.
- Wrap the content in `Surface(color = MaterialTheme.colorScheme.background)`, because a preview has no ground of its
  own.
- Cover the states that look different (empty, loading, error, long text, the widths the component adapts to), one
  preview each. A state that looks the same as another adds nothing.
- Build previews from fixed, readable data, not random fixtures: the image must be the same on every run.

## Recording and checking

```bash
./gradlew updateDebugScreenshotTestDefaultTestSuite   # record or update references
./gradlew testDebugScreenshotTestDefaultTestSuite     # check against them
```

- Run them as two separate invocations.
- References live in `app/src/screenshotTestDefaultDebug/reference/` and are committed. The HTML report is in
  `app/build/reports/tests/`.
- Renaming a `@PreviewTest` function orphans its reference image. Re-record after a rename and delete the orphan.

## Reviewing a changed reference

An updated image is a code change. Review its diff like one:

- Re-record only the references your change is meant to move. If an image you didn't expect to change has changed,
  that is the regression the suite exists to catch. Find the cause; don't re-record over it.
- List the re-recorded images in the PR description and say why each one changed.
