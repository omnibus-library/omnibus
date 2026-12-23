---
description: When a composable stays private to one screen, when it is shared inside a feature, and when it becomes an app-wide component in ui/components/ — including how to spot a near-duplicate and when to wrap a Material 3 component.
paths:
  - "app/src/main/java/**/feature/**/*.kt"
  - "app/src/main/java/**/ui/components/**"
  - "clients/android/app/src/main/java/**/feature/**/*.kt"
  - "clients/android/app/src/main/java/**/ui/components/**"
---

# Shared UI principles

This convention decides where a composable lives and when it moves. How to shape its API is in
[component-api.md](component-api.md); how it gets colours, type and shape is in [theming.md](theming.md). What a
component should look like and when to use it (a sheet or a dialog, say) is UX, and lives in
[`docs/design-system/`](../../../../design-system/).

The rules apply to new and changed code. Existing code that breaks them is cleaned up in its own PR, never folded
into a feature change.

## Three levels

| Level | Where it lives | Visibility | Who may use it |
|---|---|---|---|
| **One-off** | The screen's own file | `private` | That screen |
| **Feature-shared** | `feature/<x>/ui/components/` | `internal` to the feature by convention | Screens in feature `<x>` |
| **App-shared** | `ui/components/` | public | Any feature |

Start at the lowest level that works. A composable used by one screen is private to that screen's file, even when it
looks reusable. Moving it up is cheap once a second caller exists; guessing a reusable API without one isn't.

## When to promote

- **One-off → feature-shared:** a second screen in the same feature needs it.
- **Feature-shared → app-shared:** a **second feature** needs the **same concept**.

"Same concept" means the same meaning and the same behaviour, not a similar look. A chapter row in the player and a
chapter row in highlights are only one component if they show the same thing and respond the same way. Two elements
that look alike but mean different things stay separate: merging them couples two features that will drift apart, and
the shared component fills up with parameters only one caller uses.

There is no "rule of three". Waiting for a third copy means two copies have already drifted.

## Before writing a composable

1. Look in `ui/components/` for something that does the job.
2. Check how the iOS client builds the same element (see [AGENTS.md](../../../../../AGENTS.md#related-projects)). A
   shared component takes the iOS counterpart's name where one exists.
3. If an existing component fits with an **additive** change (a new slot, or a new parameter whose default keeps
   every current caller unchanged), extend it.
4. If it would need a mode flag (`isCompact`, `style = Style.Player`) or a parameter only your caller sets, the
   concepts differ. Write your own, and if the two look like a duplicate anyway, file an issue so the overlap is
   decided deliberately.

Never copy a shared component into a feature to change it. Extend it, or write a different one.

## Promoting is its own PR

Moving a component to `ui/components/` changes every caller and the component's API. Do it as a separate PR in the
stack, ahead of the feature PR that needs it, with no behaviour change. The feature PR then only adds the new caller.
This keeps each PR one meaningful change (see [Pull Requests](../../../../engineering/pull-requests.md)).

A promotion PR:

- moves the component and generalises its API to the rules in [component-api.md](component-api.md);
- replaces every existing near-duplicate it covers, or files an issue for each one it doesn't;
- adds the previews and screenshot tests an app-shared component needs.

## Material 3 components

Material 3 components are the building blocks, but features don't style them one by one.

- **Layout and structure** (`Scaffold`, `LazyColumn`, `Box`, `Row`, `Column`, `HorizontalPager`) are unrestricted.
- **Visual components** (`TopAppBar`, `ModalBottomSheet`, `Button`, `Card`, `FilterChip`, `AlertDialog` and the
  like) may be used directly only where no Omnibus equivalent exists. Their colours come from the theme
  ([theming.md](theming.md#material-backfill)), so a plain call already looks like Omnibus.
- Once a **second feature** needs the same Material component styled the same way, wrap it in `ui/components/`
  (`OmnibusTopBar`, `OmnibusSheet`), and every feature uses the wrapper from then on. The promotion rules above apply.

The worked example is the bottom sheet. Every sheet is built on one shared app sheet component that enforces the
anatomy, the height cap and the wide-window behaviour in [Bottom Sheets](../../../../design-system/bottom-sheet.md).
Features don't build a `ModalBottomSheet` directly.
