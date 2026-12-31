---
description: How to write instrumented tests in app/src/androidTest/ — when the Android runtime is needed, JUnit4 with a Compose rule, spec-scenario tags, and staying independent of screen size.
paths:
  - "app/src/androidTest/**"
  - "clients/android/app/src/androidTest/**"
---

# Instrumented tests

Instrumented tests run on a device or emulator. Use them only for what needs the Android runtime:

- code that needs a `Context`: real DataStore, Room, file and media-session implementations;
- Compose behaviour: callbacks, semantics, focus, gestures, scrolling;
- layout rules: one element sits below, beside or inside another, or fills it.

Logic that could run on the JVM is unit tested instead ([unit.md](unit.md)); how something looks is a screenshot test
([screenshot.md](screenshot.md)). [principles.md](principles.md) applies too.

Run them with `./gradlew connectedAndroidTest`, with `ANDROID_SERIAL` set to an emulator.

## Stack

Kotest doesn't run on a device, so instrumented tests use **JUnit4** with a Compose rule:

- `createComposeRule()` for a composable on its own;
- `createAndroidComposeRule<ComponentActivity>()` when the test needs the activity.

The general principles still hold: effective, stable, single aspect, black box. Fakes stay the default collaborator.

## Structure and names

- One test class per subject, named `<Subject>Test`.
- Test names are camelCase sentences stating one outcome: `releasesOnDestroy`,
  `customButtonsSkipThroughTheFilter`. Names with spaces aren't allowed: DEX rejects them below API 30, and minSdk is 24.
- One outcome per test. "And" in a name is two tests.
- Find nodes by semantics, the way a user or accessibility service would: text, content description, role. Use a
  `testTag` only for a node with no semantics of its own, such as a layout region in a layout test.

## Spec scenarios

A scenario whose THEN needs the runtime (a layout rule, a gesture, an interaction) is proven here. Tag the test
directly above `@Test`, as [principles.md](principles.md#1-spec-scenarios) describes:

```kotlin
// Scenario: stats-streak › Phone
@Test
fun yearCountSitsBelowTheSpark() {
    setHeader(width = 372.dp)
    assertTrue(rule.boundsOf(YEAR_COUNT).top >= rule.boundsOf(SPARK).bottom)
}
```

A scenario about copy, counts or a rule doesn't belong here. If it can only be observed here, the logic is in the
composable; move it into the presentation model and unit test it.

## Don't depend on screen size

Instrumented tests run on whatever is attached: a 320dp emulator in CI, a 411dp Pixel locally, a foldable. A test that
passes at only one width fails somewhere else, usually as a timeout that hides the cause.

- Never pin a screen size. Fill the window (`fillMaxSize()`) or size content as a fraction of it
  (`fillMaxWidth(0.6f)`), not in fixed dp. A fixed `Modifier.size(600.dp)` is capped by the window's constraints, so on
  a narrow screen it silently does nothing, and `requiredWidth(390.dp)` overflows a 320dp screen instead.
- A fixed width is fine only when it is narrower than any window the test runs in (see `GRID_WIDTH` in
  `StatsGridTest`). Say so in a comment.
- Assert relative layout (alignment, order, no overlap, ratios, one element filling another), not absolute positions or
  sizes. Density rounding moves absolute values too. `boundsOf` in `feature/stats/ui/Bounds.kt` gives a node's bounds
  in dp.
- Choose content that behaves the same at every width. A title meant to wrap and ellipsize must be long enough to do so
  even in the widest cell.
- When a test changes a size, assert that it changed before waiting for a reaction to it, so a no-op fails with a
  clear message.
- Run new tests on a small default AVD as well as a phone-sized one. CI creates its AVD with no hardware profile:
  320x640 at 160dpi.

## The keyboard

- Don't start a gesture at a node's edge right after focusing a text field. The keyboard's inset lands after Compose is
  idle and shrinks any `imePadding()` content under the gesture, so the default `swipeUp()` can start outside the list
  and never scroll. Start mid-node: `swipeUp(startY = centerY, endY = top)`.
- Don't assert that a row is displayed after scrolling to it on a screen the keyboard may still be shrinking: the
  keyboard can land after the scroll and push the row out of view. `performScrollToNode` already fails when the list
  has no such row.

## Stability

- Wait on Compose, not the clock: `rule.waitForIdle()`, `rule.waitUntil { … }` with a condition. Never `Thread.sleep`.
- Use `rule.mainClock` to step animations instead of waiting them out.
- Press Back with `rule.pressBack()` from the `testing` package, never `Espresso.pressBack()`. A dialog, sheet or menu
  window takes input focus a moment after it draws, and Espresso doesn't wait for it: it presses into the page's
  window and times out. `rule.pressBack()` waits for the window on top to take focus, then presses Back in it.
- Each test builds its own state. Don't rely on what an earlier test left in DataStore, Room or the file system; give
  each test its own file or in-memory database.
