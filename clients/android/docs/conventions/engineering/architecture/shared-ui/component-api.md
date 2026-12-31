---
description: How to design the API of a shared Compose component — parameter order, slots, state hoisting, what types it may accept, Defaults objects, stability annotations, and the previews and tests it ships with.
paths:
  - "app/src/main/java/**/ui/components/**"
  - "app/src/main/java/**/feature/**/ui/**"
  - "clients/android/app/src/main/java/**/ui/components/**"
  - "clients/android/app/src/main/java/**/feature/**/ui/**"
---

# Shared component APIs

The baseline is the AndroidX
[Compose component API guidelines](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/compose/docs/compose-component-api-guidelines.md).
Follow them. This file lists only what Omnibus adds or decides on top. Where a component lives and when it gets
shared is in [principles.md](principles.md); its colours and type come from [theming.md](theming.md).

## Shape

- **Parameter order:** required parameters, then `modifier: Modifier = Modifier`, then optional parameters, then a
  trailing `content` slot if there is one.
- `modifier` is applied to the root element only, and first in its chain. Never apply it to a child.
- **Stateless.** State is hoisted: the component takes a value and an `onXChange` / `onX` callback and never owns
  state a caller could need. Internal state is allowed only for pure UI detail no caller cares about (a ripple, a
  scroll position nobody reads).
- **Events are lambdas named `onX`** for what happened (`onClick`, `onDismiss`, `onRatingChange`), not what the
  caller will do with it (`onOpenBook`).
- **Slots over parameter lists.** Prefer `title: @Composable () -> Unit` or a scoped
  `trailing: @Composable RowScope.() -> Unit = {}` (as `Masthead` does) to a growing list of `String`, icon and
  colour parameters. A plain `String` parameter is fine when the component's whole job is to show that text in one
  style.
- **No mode flags.** A `Boolean` or `enum` parameter that switches between two layouts is two components. A boolean
  that toggles state the user sees (`enabled`, `isLoading`, `selected`) is fine.

## What a shared component may accept

A component in `ui/components/` never imports from `feature/` or `data/`. It takes:

- primitives, `String`, `Dp`, `Color` and other Compose types;
- slots;
- small UI models it owns, defined beside it. `BookCover(identity: CoverIdentity)` is the model: the feature maps
  its own `Book` to a `CoverIdentity`, and the component never sees `Book`.

It never takes a domain model, a ViewModel, a repository, a feature's `UiState`, or a `Flow`. Collect state in the
screen and pass values down.

## Defaults objects

Once a component has more than one tunable visual value (colours, sizes, padding, shape), expose them through an
`XxxDefaults` object, as Material does:

```kotlin
object OmnibusChipDefaults {
    val ContentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.md)
    val Shape = RoundedCornerShape(Radius.md)

    @Composable
    fun colors(container: Color = OmnibusTheme.palette.accent, content: Color = OmnibusTheme.palette.accentInk) =
        OmnibusChipColors(container, content)
}

@Composable
fun OmnibusChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colors: OmnibusChipColors = OmnibusChipDefaults.colors(),
    contentPadding: PaddingValues = OmnibusChipDefaults.ContentPadding,
)
```

- Defaults read tokens ([theming.md](theming.md)), never literals. `cornerRadius: Dp = 5.dp` is not allowed;
  `= Radius.sm` or a `Defaults` value is.
- A component with a single tunable value may take it as a parameter whose default is a token, without a
  `Defaults` object.
- Fixed component dimensions (a cover's width at a given `CoverSize`, an icon's size) live in the `Defaults` object
  or as named `private val`s in the file, never as a bare literal repeated inline.

## Stability

Strong skipping is on (Kotlin 2.0.20 and later), so every composable can skip recomposition: unstable parameters are
compared by instance and stable ones by `equals`, and lambdas are remembered for you.

- **Don't annotate by default.** `@Immutable` and `@Stable` are promises the compiler can't check. A wrong one (an
  `@Immutable` class holding a `MutableList`) shows stale UI with no error.
- Pass immutable UI models with read-only collections. Don't build a new instance of a model in the caller on every
  recomposition; that defeats instance comparison.
- Annotate a type only when a recomposition count (Layout Inspector) shows a real problem, and say why in its KDoc.
- The exceptions are the theme's token classes (`OmnibusPalette` and the type scale), which are read by every themed
  composable and immutable by construction. They are `@Immutable`.

## What ships with an app-shared component

Every public composable in `ui/components/` has:

- **KDoc** on the composable and its non-obvious parameters (see [KDocs](../../../../engineering/kdocs.md)).
- **A `@PreviewLightDark` preview** for each visual state that looks different (default, disabled, loading, error,
  long text), private and in the same file.
- **A screenshot test** in `app/src/screenshotTest/` covering those states, following
  [screenshot.md](../../testing/screenshot.md).
- **An instrumented test** for any behaviour it owns (semantics, callbacks, gestures), following
  [instrumented.md](../../testing/instrumented.md).

Feature-shared components need previews; screenshot and instrumented tests follow the feature's own needs.
