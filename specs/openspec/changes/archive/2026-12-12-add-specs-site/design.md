# Design

## Context

See proposal.md for the motivation and specs/specs-site/spec.md for the behaviour.

- `site/src/` is served as-is: `pages.yml` copies it into a fresh orphan commit on `gh-pages` on every push to `main` that touches `site/**`, after `scripts/site_docs.py check` passes. There is no build step and no Node in that job.
- The docs pages' chrome (head links, header, footer) is stamped from templates in `scripts/site_docs.py`. `docs.css` carries the type, the dark palette and a light "paper" palette under a light system preference. `docs.js` adds the phone drawer, the filter box, "On this page" and copy buttons.
- The site lives under a path prefix: `https://omnibus-library.github.io/omnibus/`.
- GitHub Pages answers any missing path with the site's root `404.html`, if there is one, and an HTTP 404 status.
- `api.github.com` and `raw.githubusercontent.com` both send `Access-Control-Allow-Origin: *`. Anonymous API calls are limited to 60 an hour per IP, and search calls to 10 a minute. Raw file fetches don't count against either.
- `rust.yml` already posts a sticky PR comment with `marocchino/sticky-pull-request-comment@v2`.
- In the last 300 PRs, none came from a fork.
- The visual reference is the "Proposal 1 · Docs Twin" section of the specs Figma file (`PA9utOfkqPvKbmpnZsacvv`, node `1-10`) and its real-spec examples (node `1-4382`).

## Goals / Non-Goals

**Goals:**
- One renderer for `main` and for PR previews, with only the data source differing.
- A review link that needs no deploy per PR and nothing to clean up afterwards.
- Reuse the docs' CSS and chrome; specs add only the components the docs don't have.

**Non-Goals:**
- A was/now diff for MODIFIED requirements. The comps draw one; v1 shows the new text only.
- The "changing in #n" pills the comps draw on capability pages.
- Links to `/specs` from the marketing site or the docs contents bar.
- Comments on fork PRs, and rendering any other repository's specs.
- Pre-rendering pages to HTML, or making PR previews indexable.

## Decisions

**Pages render in the browser from markdown.** The publish step copies `openspec/` into the site and writes a manifest; the browser fetches the markdown and renders it. PR previews must render in the browser anyway (nothing deploys per PR), so rendering `main` the same way keeps one renderer.
*Alternative:* pre-render `main` to HTML at publish. Rejected because it means a second renderer in Python, or Node in the publish job, for pages the browser can already draw.

**`main` routes get real page shells; PR routes go through `404.html`.** At publish, `scripts/site_specs.py build` writes a small `index.html` for every `main` route (`specs/`, each capability, each change), with the docs chrome, the page's folder-derived `<title>`, a `<noscript>` link to the source on GitHub, and the renderer's `<script>`. `main` pages therefore answer 200 and unfurl with a proper title. `/specs/pr-*` paths can't have shells, since no file exists per PR, so `site/src/404.html` checks the path: under `/specs/` it loads the renderer, and anywhere else it shows a plain not-found page linking home.
*Alternative:* route `main` pages through `404.html` too. Rejected because every spec page would answer 404 and unfurl badly.

**The manifest is the list of files.** `specs/manifest.json` is the sorted list of paths under `openspec/` that the site renders: everything except `config.yaml` and `.gitkeep`. Changes, archived changes, capabilities and tabs are all derived from the paths, so the publish step and a PR preview produce the same shape with no schema to keep in step.

**A PR preview is `main` with the PR's spec files laid over it.** For `/specs/pr-<n>/…` the renderer makes two API calls:
- `GET /repos/{repo}/pulls/{n}` returns the state, whether it merged, and the head repo and commit
- `GET /repos/{repo}/pulls/{n}/files?per_page=100` returns the changed paths with their status

It then takes `main`'s manifest and, for each changed path under `openspec/`, adds it, drops it, or renames it. A file the PR changed is read from `raw.githubusercontent.com` at the head commit's SHA, and every other file from the site's own copy. The SHA in the URL makes each fetch immutable, so a new push is never hidden behind a cached older file.
*Alternative:* list the PR head's whole tree with the git trees API. Rejected because a recursive tree of the whole repository is a large response, and the overlay shows what the PR would make of today's `main`, which is what a reviewer is approving.

**The open-PR list is one search plus one call per PR.** The home page runs `GET /search/issues?q=repo:omnibus-library/omnibus+is:pr+is:open+label:openspec`, which counts against the separate search limit. It then fetches each result's files to list its change and capability folders. If either call fails, only that group shows an error; the rest of the page still renders.

**`marked` parses markdown; our code shapes OpenSpec.** `marked` is vendored as one pinned ES module under `site/src/specs/vendor/`, with its version and licence in the file header. Its `html` renderer is overridden to escape, so raw HTML shows as text. A pure module, `site/src/specs/parse.js`, splits a file into the OpenSpec structure:
- delta sections
- `### Requirement:` blocks
- `#### Scenario:` blocks
- WHEN/THEN/AND steps
- `**Reason**` / `**Migration**`
- RENAMED `FROM:` / `TO:` pairs

`marked` renders the prose inside each piece. A file with no `### Requirement:` heading falls back to plain markdown. `parse.js` imports nothing from the browser, so `node --test` can test it directly.
*Alternative:* a hand-rolled markdown parser. Rejected because requirements carry tables, lists and code, and a partial parser renders them as pipe text.

**Styles extend the docs instead of copying them.** Specs pages link `docs.css` and the same chrome. A `specs.css` adds only what the comps need and the docs lack: tabs, requirement cards, scenario rows, delta tags, the status line, the preview banner and the review-link buttons. The specs contents bar is built in the browser from the manifest, because a PR preview changes it. `docs.js`'s drawer, filter box, "On this page" and copy buttons run unchanged. The light palette comes with `docs.css`.

**Routing knows its own base path.** The renderer works out the site root from its own script URL, so the same files work at `/omnibus/` on GitHub Pages and at `/` on a local preview.

**One script owns the publish-time work.** `scripts/site_specs.py` has three subcommands:
- `build <out>` copies `openspec/`, writes the manifest and the shells, and fails on a reserved capability name (`changes`, `pr-*`)
- `check` runs the same validation without writing anything
- `comment` turns a PR's changed paths into the sticky comment's body

It reuses the chrome templates from `site_docs.py` rather than copying them. `pages.yml` runs `build` into the directory it already publishes. A `just site-preview` recipe runs `build` into a temporary directory and serves it, so a local preview uses the same code as the real publish.

**The comment workflow is small and same-repo only.** `.github/workflows/specs-preview.yml` runs on `pull_request` (`opened`, `synchronize`, `reopened`). Its `paths` filter is `openspec/changes/**` and `openspec/specs/**`, which GitHub matches against the PR's whole diff, so a config-only PR never triggers it. The job is skipped unless `head.repo.full_name` equals `github.repository`, and it has `pull-requests: write` only. It:
- reads the PR's files with `gh pr view --json files`
- pipes them through `site_specs.py comment`
- posts with the sticky-comment action under header `specs-preview`
- runs `gh pr edit --add-label openspec`

*Alternative:* `pull_request_target`, so fork PRs get comments too. Rejected for now because it runs with a write token on an event that untrusted code triggers, and no fork PR has ever arrived.

**Tests stay on the tooling the repo already runs.**
- `scripts/tests/site-specs.test.py` (stdlib `unittest`, like `site-docs.test.py`) covers `site_specs.py`.
- `scripts/tests/site-specs.test.mjs` (`node --test`) covers `parse.js` and the routing and overlay logic, with `fetch` injected.
- Fixtures under `scripts/tests/fixtures/openspec/` copy real files: the favorite-shelves change, plus an omnibus-android delta with tables, MODIFIED and REMOVED requirements.
- The default dev shell has no Node, so `just site-specs-test` runs the Node half through `scripts/with-dev-env.sh web`. CI's `ubuntu-latest` has Node already.

## Risks / Trade-offs

- [A network behind one IP uses up the 60/hr anonymous limit] → each preview view costs 2 calls and the home page 1 search plus 1 per open PR. When the limit is hit, the page shows the reset time and a GitHub link (spec: Failures show a readable state).
- [PR previews answer HTTP 404, so chat unfurls look broken] → accepted for review links. `main` pages have real shells.
- [The root `404.html` changes what every missing path on the marketing site shows] → outside `/specs/` it is a plain not-found page in the site's style, which is better than GitHub's default.
- [A preview differs from the branch when `main` has moved since the PR branched] → files the PR didn't touch show today's `main`. That is the result the PR would merge into, which is what review needs.
- [The vendored `marked` goes stale or carries a flaw] → it is pinned, carries its version in the header, and its HTML output is escaped, so a parser bug can't inject markup. Upgrades are by hand.
- [A later push drops every spec file from a PR] → the workflow no longer triggers, so the old comment and label stay. They're harmless, and the preview still renders `main` plus whatever the PR still changes.
- [GitHub caps `pulls/{n}/files` at 3,000 files] → spec PRs are small. Past the first page of 100, the renderer follows pagination.

## Migration Plan

- Create the `openspec` label once with `gh label create openspec`.
- Merging the implementation PR triggers `pages.yml`, because the workflow file changes, so `/specs` appears on the first publish.
- Rollback: revert the PR. The next publish drops `/specs`. Comments and labels already posted stay on their PRs, with dead links.
