---
description: How the Omnibus theme is defined and read — OmnibusTheme as the only theme API, a complete Material backfill for colours, shapes and type, the named type scale, which raw values features may use, and where new tokens come from.
paths:
  - "app/src/main/java/**/ui/theme/**"
  - "app/src/main/java/**/feature/**/*.kt"
  - "app/src/main/java/**/ui/components/**"
  - "clients/android/app/src/main/java/**/ui/theme/**"
  - "clients/android/app/src/main/java/**/feature/**/*.kt"
  - "clients/android/app/src/main/java/**/ui/components/**"
---

# Theming

The theme lives in `ui/theme/` and nowhere else. It defines Omnibus's own tokens and supplies every value Material 3
needs, so a plain Material component already looks like Omnibus. Where components live is in
[principles.md](principles.md); how they expose tunable values is in [component-api.md](component-api.md).

The rules apply to new and changed code. Existing drift is cleaned up in its own PRs.

## Where tokens come from

The tokens are shared by the web, iOS and Android clients. The repo-root
[`DESIGN.md`](../../../../../../../DESIGN.md) (with its machine-readable sidecar `.impeccable/design.json`) is
upstream: it names the colours, type roles, radii and spacing. iOS and Android mirror those names.

- Android never invents a token name. A new token is added to `DESIGN.md` first, then to `ui/theme/` and to iOS under
  the same name, in the same change or a linked one.
- Names follow upstream in Kotlin case: `bg-0` is `bg0`, `accent-ink` is `accentInk`.
- Light and dark are both required for every colour token. The theme follows the system setting.
- Omnibus doesn't use Material You dynamic colour. The palette is the brand, and it is shared with the other clients.

## The theme API

`OmnibusTheme { }` wraps the app and every preview. Features and components read tokens through it:

| Token | Read it with |
|---|---|
| Colours | `OmnibusTheme.palette.<token>` |
| Type | `OmnibusTheme.type.<role>` |
| Spacing | `Spacing.<step>` |
| Corner radius | `Radius.<step>` |
| Motion | the specs in `Motion.kt`, gated by `rememberReducedMotion()` |
| Light or dark | `OmnibusTheme.isDark` |

`Spacing` and `Radius` are plain objects because they don't vary by theme. Colours and type go through
CompositionLocals because they do (or may).

`MaterialTheme` is a compatibility layer, there so Material components render correctly. Reading
`MaterialTheme.colorScheme`, `.typography` or `.shapes` in feature or component code is a smell: read the Omnibus
token it maps from instead. Screenshot and preview wrappers are the exception.

## Material backfill

Every value a Material 3 component can read comes from Omnibus tokens. No Material baseline value reaches the
screen.

- **Colours:** build the `ColorScheme` with its full constructor, setting every slot from a palette token. Never start
  from `darkColorScheme()` or `lightColorScheme()` and `.copy()` a few slots: the rest keep Material's baseline
  purple, and a Material release that adds a slot adds it silently. With the full constructor, a new slot shows up as
  a build error or deprecation.
- **Shapes:** pass `Shapes` derived from `Radius` (`extraSmall` through `extraLarge`).
- **Type:** fill every Material `Typography` role from the Omnibus type scale.
- A slot or role with no natural Omnibus counterpart is still mapped to the nearest token, explicitly, with a
  one-line comment saying why that token.

## Type scale

Type is a named scale, `OmnibusTheme.type`, with the roles `DESIGN.md` defines: `display`, `headline`, `title`,
`subtitle`, `body`, `meta`, `label`, `nav`. Each role is a complete `TextStyle` (family, size, weight, line height,
letter spacing).

- Features pick a role: `style = OmnibusTheme.type.title`.
- Colour is applied at the call site (`color = OmnibusTheme.palette.ink2`) or with `.copy(color = …)`, never baked
  into a new style.
- No raw `fontSize =`, `.sp` or `FontFamily` in feature or component code. A size the scale doesn't have is a new
  role, added upstream first.

## Raw values

| Value | In features and components |
|---|---|
| Colour (`Color(0x…)`, `Color.Red`) | **Never.** Use a palette token. |
| Spacing and padding between elements | **Never raw.** Use `Spacing`. |
| Corner radius | **Never raw.** Use `Radius` (book covers keep their own silhouette in `BookCover`). |
| Font size, family, letter spacing | **Never raw.** Use a type role. |
| Component dimensions (a cover's width, an icon's size, a sheet's max height) | Raw `dp` is fine, named in the component's `Defaults` object or as a `private val`, never a repeated inline literal. |

### Component-local colours

A component that needs a colour the palette doesn't name may **derive** one from palette tokens inside its
`Defaults` object: an alpha (`palette.bad.copy(alpha = 0.16f)`), a blend, or an `Oklch` shift. It never introduces a
new hex value. A colour that can't be derived is a new palette token, added upstream first.

### No per-call overrides of shared tokens

Where the design system names a shared value, every caller uses it unchanged. A screen doesn't set its own scrim
alpha, its own sheet handle colour or its own divider colour. If a case needs a different value, that's a new token
or a change to the shared one, made upstream.
