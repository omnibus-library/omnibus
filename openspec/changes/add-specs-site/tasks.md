# Tasks

Prerequisite: the Proposal 1 comps are signed off on #3172 (with the differences design.md lists under Non-Goals).

## 1. Publish step (scripts, pages.yml)

- [x] 1.1 Copy fixtures into `scripts/tests/fixtures/openspec/`: the favorite-shelves change from #3163, one omnibus-android delta with a table, MODIFIED and REMOVED requirements, one archived change, one capability, plus a `config.yaml` and a `.gitkeep`. Verify that the files match their sources byte for byte.
- [x] 1.2 Add `scripts/site_specs.py build <out>` and `check`: copy `openspec/` into `<out>/specs/openspec/`, write `<out>/specs/manifest.json` (sorted paths, without `config.yaml` and `.gitkeep`), and fail on a capability named `changes` or `pr-*`. Tests in `scripts/tests/site-specs.test.py`: `build_writes_sorted_manifest_without_config_or_gitkeep`, `check_rejects_capability_named_changes`, `check_rejects_capability_starting_with_pr`.
- [x] 1.3 Have `build` stamp a shell `index.html` for `specs/`, each capability, each active change and each archived change. Each shell carries the `site_docs.py` chrome, the folder-derived `<title>` and a `<noscript>` link to the source on GitHub. Tests: `build_stamps_shell_per_route_with_folder_title`, `archived_title_drops_date_prefix`, `shell_noscript_links_to_github_source`.
- [ ] 1.4 Add the `just site-specs-test` (both suites; Node through `scripts/with-dev-env.sh web`) and `just site-preview` (build into a temp dir and serve it) recipes, and add `site-specs-test` to `just test`. Verify that `just site-preview` serves `/specs/` locally.
- [ ] 1.5 Update `pages.yml`: add `openspec/**` and `scripts/site_specs.py` to its paths, and run `python3 scripts/site_specs.py build "$work"` after the copy. Add a `site-specs` job to `script-tests.yml` running both suites and `site_specs.py check`, path-gated on `openspec/**`, `site/**` and the script. Verify by running the publish steps against a temp dir locally.
- [ ] 1.6 Describe `/specs` and `site_specs.py` in the `site/` section of `docs/architecture.md` and the `site/` paragraph of `CLAUDE.md`. Verify that `just site-docs-check` still passes.

## 2. Parsing (site/src/specs)

- [ ] 2.1 Vendor `marked` as one pinned ES module in `site/src/specs/vendor/`, with its version and licence in the header. Verify that its licence file sits beside it.
- [ ] 2.2 Add `site/src/specs/parse.js`:
  - split a file into delta sections, requirements, scenarios, WHEN/THEN/AND steps, Reason/Migration and RENAMED pairs
  - fall back to plain markdown when the file has no `### Requirement:` heading
  - escape raw HTML
  - derive titles and requirement anchors from names

  Tests in `scripts/tests/site-specs.test.mjs`, run against the fixtures:
  - `parses_added_requirements_with_scenarios`
  - `parses_removed_reason_and_migration`
  - `parses_renamed_from_to`
  - `renders_requirement_table`
  - `falls_back_to_markdown_without_requirements`
  - `escapes_script_tag_as_text`
  - `title_from_folder_name`
  - `requirement_anchor_slug`

## 3. Main pages (site/src/specs)

- [ ] 3.1 Add the renderer `site/src/specs/specs.js`: work out the base path, load the manifest, and route `/specs/`, `/specs/<capability>/`, `/specs/changes/<change>/` and `/specs/changes/archive/<dated-change>/`. Unknown paths get the not-found state. Tests for the route table and the manifest-to-groups derivation in `site-specs.test.mjs`, with `fetch` injected: `routes_capability_change_and_archive_paths`, `unknown_path_is_not_found`, `groups_manifest_into_changes_capabilities_archive`.
- [ ] 3.2 Draw the home page, capability page and change tabs per the Proposal 1 comps:
  - delta kind labels
  - MODIFIED as new text only
  - Reason/Migration on REMOVED
  - `#spec-<capability>` and requirement anchors that open the tab and scroll to the requirement
  - a contents bar built from the manifest

  Add `site/src/specs/specs.css` for only the components `docs.css` lacks. Verify each spec scenario under "Each capability has its own page", "Each change has its own page with a tab per file" and "Requirements and spec tabs can be linked directly" in `just site-preview`, in the dark and light palettes and at phone width.

## 4. PR previews (site/src/404.html, site/src/specs)

- [ ] 4.1 Add `site/src/404.html`: under `/specs/` it loads the renderer, and elsewhere it shows a plain not-found page linking home. Verify both paths in `just site-preview`, whose server must serve `404.html` for misses the way GitHub Pages does.
- [ ] 4.2 Add the PR data source:
  - fetch `pulls/{n}` and `pulls/{n}/files`, following pagination
  - overlay the PR's `openspec/` changes on `main`'s manifest
  - read changed files from `raw.githubusercontent.com` at the head SHA
  - draw the preview banner and the `/specs/pr-<n>/` index

  Tests with `fetch` injected:
  - `overlay_adds_modifies_removes_and_renames`
  - `untouched_files_read_from_site_copy`
  - `pr_index_lists_touched_changes_and_capabilities`
- [ ] 4.3 Handle closed PRs and failures: merged redirects to the `main` path, or to `/specs/` when that path is gone; closed-unmerged shows a notice; an API 403 with `x-ratelimit-remaining: 0` shows the reset time; any other failure says the PR could not load. Tests:
  - `merged_pr_redirects_to_main_path`
  - `merged_pr_redirects_home_when_path_gone`
  - `closed_pr_shows_notice_without_content`
  - `rate_limit_shows_reset_time`
  - `unknown_pr_shows_load_failure`
- [ ] 4.4 Add the open-PRs group to the home page: one search for `label:openspec` plus one files call per result. A failure there shows an error in that group only. Tests: `home_lists_open_spec_prs_with_change_folders`, `open_pr_failure_leaves_other_groups`.

## 5. PR comment (scripts, workflow)

- [ ] 5.1 Add `site_specs.py comment`: from a PR number and its changed paths, write a markdown body linking `/specs/pr-<n>/` and the preview page of each touched change and capability. Write nothing when no path is under `openspec/changes/` or `openspec/specs/`. Tests: `comment_links_each_touched_change_and_capability`, `comment_empty_for_config_only_paths`.
- [ ] 5.2 Add `.github/workflows/specs-preview.yml`:
  - `pull_request` (`opened`, `synchronize`, `reopened`) with paths `openspec/changes/**` and `openspec/specs/**`
  - skipped unless `head.repo.full_name == github.repository`
  - `pull-requests: write`
  - `marocchino/sticky-pull-request-comment@v2` under header `specs-preview`
  - `gh pr edit --add-label openspec`

  Create the label with `gh label create openspec`. Verify on this change's implementation PR: one comment appears, a second push edits it instead of adding another, and the label is set.

## 6. End-to-end check

- [ ] 6.1 On the implementation PR, open each link in the sticky comment, then open a `/specs/pr-<n>/` link for a PR that has merged and one that closed unmerged. Verify the preview renders this change's files, and check the scenarios under "A PR's spec changes can be previewed" and "Preview links follow the PR after it closes" against the live site.
- [ ] 6.2 After merging, verify that `pages.yml` published, `/specs/` lists `add-specs-site`, `/specs/changes/add-specs-site/` renders, and the implementation PR's preview links now redirect to `main`.

## Workflow follow-up

- Archive the change once the implementation PR has merged and 6.2 passes. `/specs/specs-site/` then appears on the next publish.
