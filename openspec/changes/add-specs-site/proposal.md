# Proposal

## Why

OpenSpec changes and capabilities can only be read as raw markdown on GitHub, so reviewing a new spec means clicking through a PR's files one diff at a time. A reviewer needs one link that opens the spec as a readable page, and anyone needs one place that shows what `main` currently specifies.

## What Changes

- The GitHub Pages site gains a `/specs` section that renders `openspec/` in the user docs' look (header, contents bar, "On this page" rail, `docs.css` palette and type), following the Proposal 1 "Docs Twin" comps.
- `/specs/` lists the active changes, the capabilities, the archived changes, and the open PRs that touch specs.
- Every capability has a page at `/specs/<capability>/`, and every change at `/specs/changes/<change>/` (archived ones at `/specs/changes/archive/<dated-change>/`), with one tab per file: proposal, design, tasks and each spec delta. Requirements and spec tabs carry their own anchors.
- Folder names are the only names: URLs and page titles both come from them, on `main` and in PR previews alike.
- `/specs/pr-<n>/…` mirrors the same tree with PR #n's spec changes applied, under a preview banner. `/specs/pr-<n>/` itself lists what the PR touches. Once the PR merges, its links redirect to `main`; once it closes unmerged, they show a notice.
- Any same-repo PR that changes `openspec/changes/**` or `openspec/specs/**` gets one sticky comment linking its preview pages, updated on every push, and the `openspec` label.
- The site republishes whenever `main`'s `openspec/` changes, so `/specs` always reflects `main`.
- Each failure (GitHub's API limit, a PR that won't load, a malformed spec file, an unknown path) shows a readable state, never a blank page.
- `/specs` is not linked from the marketing site or the docs contents bar yet.

## Capabilities

### New Capabilities
- `specs-site`: the `/specs` section of the GitHub Pages site — which OpenSpec documents it shows and at which URLs, how a spec is rendered, how a PR's spec changes are previewed and announced, and what a reader sees when something fails.

### Modified Capabilities
<!-- None: openspec/specs/ holds no capability yet. -->

## Impact

- **site**: new `site/src/specs/` (renderer, styles, a vendored `marked`), a `site/src/404.html` router, all reusing `site/src/docs/docs.css` and the docs chrome.
- **scripts**: a new `scripts/site_specs.py` (manifest, page shells, reserved-name check, PR comment body) with `scripts/tests/site-specs.test.py`; Justfile recipes beside `site-docs`.
- **CI**: `pages.yml` also triggers on `openspec/**` and adds the specs to what it publishes; a new `specs-preview.yml` posts the sticky comment and label; `script-tests.yml` runs the new suites.
- **Runtime dependency on GitHub**: PR previews and the home page's open-PR list call `api.github.com` and `raw.githubusercontent.com` from the reader's browser, without authentication.
- **Docs**: the `site/` section of `docs/architecture.md`, and the `site/` paragraph of `CLAUDE.md`.
- No crate, API route, wire type or client app changes.
