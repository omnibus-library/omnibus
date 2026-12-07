// Tests for site/src/specs/: the OpenSpec parser and the page renderer.
//
//   scripts/with-dev-env.sh web node --test scripts/tests/site-specs.test.mjs
import assert from "node:assert/strict";
import { readdirSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";
import vm from "node:vm";

import { anchor, markdown, parseSpec, titleFromFolder } from "../../site/src/specs/parse.js";
import { groups, overlay, render, route, touched } from "../../site/src/specs/specs.js";

const FIXTURES = join(import.meta.dirname, "fixtures", "openspec");
const NOT_FOUND_PAGE = readFileSync(join(import.meta.dirname, "..", "..", "site", "src", "404.html"), "utf8");
const ROOT = "/omnibus/";
const OPENSPEC_TREE = "https://github.com/omnibus-library/omnibus/tree/main/openspec";

/** A fixture file's text, by its path under openspec/. */
const fixture = (path) => readFileSync(join(FIXTURES, path), "utf8");

/** What `site_specs.py build` lists in manifest.json for the fixture tree. */
const MANIFEST = readdirSync(FIXTURES, { recursive: true })
  .filter((path) => statSync(join(FIXTURES, path)).isFile())
  .filter((path) => path !== "config.yaml" && !path.endsWith(".gitkeep"))
  .map((path) => `openspec/${path}`)
  .sort();

function response(status, body, headers = {}) {
  return {
    ok: status >= 200 && status < 300,
    status,
    headers: { get: (name) => headers[name.toLowerCase()] ?? null },
    json: async () => JSON.parse(body),
    text: async () => body,
  };
}

/** A fetch that serves the published fixture site under ROOT; `extra` maps other URLs to a response or a function returning one. */
function siteFetch(extra = {}) {
  return async (url) => {
    if (url in extra) return typeof extra[url] === "function" ? extra[url]() : extra[url];
    if (url === `${ROOT}specs/manifest.json`) return response(200, JSON.stringify(MANIFEST));
    const copy = `${ROOT}specs/`;
    if (url.startsWith(copy) && MANIFEST.includes(url.slice(copy.length))) {
      return response(200, fixture(url.slice(`${copy}openspec/`.length)));
    }
    return response(404, "");
  };
}

const neverFetch = async (url) => assert.fail(`unexpected fetch of ${url}`);

test("parses_added_requirements_with_scenarios", () => {
  const spec = parseSpec(fixture("changes/favorite-shelves/specs/shelf-favorites/spec.md"));

  assert.deepEqual(
    spec.sections.map((section) => section.kind),
    ["ADDED"],
  );
  const { requirements } = spec.sections[0];
  assert.equal(requirements.length, 13);
  assert.equal(requirements[0].name, "A reader can favorite any shelf they can see");
  assert.equal(requirements[0].scenarios.length, 4);
  assert.deepEqual(
    requirements[0].scenarios[0].steps.map((step) => step.keyword),
    ["WHEN", "THEN"],
  );
  assert.match(spec.purpose, /^Lets each reader choose, privately/);
});

test("parses_removed_reason_and_migration", () => {
  const spec = parseSpec(fixture("changes/define-stats-page-layout/specs/reading-activity/spec.md"));

  const removed = spec.sections.find((section) => section.kind === "REMOVED");
  assert.equal(removed.requirements.length, 5);
  const loading = removed.requirements.find((requirement) => requirement.name === "Loading");
  assert.ok(loading.reason.startsWith("Loading now covers"));
  assert.ok(loading.migration.startsWith("See the"));
  assert.equal(loading.body, "");
});

test("parses_reason_and_migration_with_the_colon_inside_the_bold", () => {
  const spec = parseSpec(
    "## REMOVED Requirements\n\n### Requirement: Old\n**Reason:** It went.\n**Migration:** Use New.\n",
  );

  const [old] = spec.sections[0].requirements;
  assert.equal(old.reason, "It went.");
  assert.equal(old.migration, "Use New.");
});

test("parses_renamed_from_to", () => {
  const spec = parseSpec(
    [
      "## ADDED Requirements",
      "",
      "### Requirement: Fresh",
      "It is new.",
      "",
      "## RENAMED Requirements",
      "",
      "- FROM: `### Requirement: Old`",
      "- TO: `### Requirement: New`",
      "",
    ].join("\n"),
  );

  const renamed = spec.sections.find((section) => section.kind === "RENAMED");
  assert.deepEqual(renamed.renames, [{ from: "Old", to: "New" }]);
});

test("renders_requirement_table", () => {
  const spec = parseSpec(fixture("changes/define-stats-page-layout/specs/stats-page/spec.md"));
  const cardOrder = spec.sections
    .flatMap((section) => section.requirements)
    .find((requirement) => requirement.name === "Card order");

  const html = markdown(cardOrder.body);

  assert.match(html, /<div class="table-wrap"><table>[\s\S]*<\/table>\s*<\/div>/);
});

test("falls_back_to_markdown_without_requirements", () => {
  assert.equal(parseSpec(fixture("changes/favorite-shelves/proposal.md")), null);
});

test("ignores_requirement_headings_inside_code_fences", () => {
  const fenced = "Example:\n\n```md\n### Requirement: Not real\n```\n";
  assert.equal(parseSpec(fenced), null);

  const spec = parseSpec(`## ADDED Requirements\n\n### Requirement: Real\n${fenced}`);
  assert.deepEqual(
    spec.sections[0].requirements.map((requirement) => requirement.name),
    ["Real"],
  );
});

test("escapes_script_tag_as_text", () => {
  const block = markdown("<script>alert(1)</script>");
  assert.ok(block.includes("&lt;script&gt;"));
  assert.ok(!block.includes("<script"));

  const inline = markdown("a <b onclick=x>bold</b> c");
  assert.ok(inline.includes("&lt;b onclick=x&gt;"));
  assert.ok(!inline.includes("<b"));
});

test("strips_html_comments", () => {
  const html = markdown("<!-- None: openspec/specs/ holds no capability yet. -->\n\nKept <!-- inline --> text\n");

  assert.ok(!html.includes("None:"));
  assert.ok(!html.includes("inline"));
  assert.ok(!html.includes("&lt;!--"));
  assert.match(html, /Kept\s+text/);
});

test("overlapping_comments_never_leave_raw_markup", () => {
  for (const input of [
    "<!<!-- x -->-- y -->",
    "<!--<!-- x -->-->",
    "<scr<!-- x -->ipt>alert(1)</scr<!-- y -->ipt>",
    "a <!<!-- x -->-- y --> b",
    "<<!-- x -->script>alert(1)<<!-- y -->/script>",
    '<div <!-- x -->onclick="alert(1)">hi</div>',
    "<script <!-- x -->>alert(1)</script>",
    "<div><!--<!-- x -->--><img src=x onerror=alert(1)></div>",
  ]) {
    const html = markdown(input).replace(/<\/?p>/g, "");

    assert.ok(!html.includes("<"), `${input} -> ${html}`);
  }
});

test("comment_inside_a_code_fence_is_kept", () => {
  const html = markdown("```\n<!-- kept -->\n```\n\nand `<!-- inline code -->`\n");

  assert.ok(html.includes("&lt;!-- kept --&gt;"));
  assert.ok(html.includes("&lt;!-- inline code --&gt;"));
});

test("drops_unsafe_link_scheme", () => {
  for (const href of ["javascript:alert(1)", "JaVaScRiPt:alert(1)", "data:text/html,x", "vbscript:x"]) {
    const html = markdown(`[label](${href})`);
    assert.ok(!html.includes("<a"), href);
    assert.ok(html.includes("label"), href);
  }

  assert.ok(markdown("[x](https://example.com/a)").includes('<a href="https://example.com/a">x</a>'));
  assert.ok(markdown("[x](mailto:a@b.co)").includes('<a href="mailto:a@b.co">x</a>'));
  assert.ok(markdown("[x](#spec-tab)").includes('<a href="#spec-tab">x</a>'));
  assert.ok(!markdown("<javascript:alert(1)>").includes("<a"));
});

test("link_href_cannot_smuggle_a_scheme_through_entities", () => {
  const html = markdown("[x](java&#115;cript:alert(1))");

  assert.ok(!html.includes("&#115;"), html);
});

test("title_from_folder_name", () => {
  assert.equal(titleFromFolder("favorite-shelves"), "Favorite shelves");
  assert.equal(titleFromFolder("2026-12-02-add-stats-page-spec"), "Add stats page spec");
  assert.equal(titleFromFolder("reading-ACTIVITY"), "Reading ACTIVITY");
});

test("requirement_anchor_slug", () => {
  assert.equal(anchor("Favorites are private to the reader"), "favorites-are-private-to-the-reader");
  assert.equal(anchor("  `GET /api/shelves`: card, héros!  "), "get-api-shelves-card-héros");
});

const HOME = { kind: "home" };
const CAPABILITY = { kind: "capability", name: "reading-activity" };
const CHANGE = { kind: "change", name: "favorite-shelves" };
const ARCHIVED = { kind: "archived", name: "2026-12-02-add-stats-page-spec" };

test("routes_capability_change_and_archive_paths", () => {
  const cases = [
    ["specs/", HOME],
    ["specs", HOME],
    ["specs/index.html", HOME],
    ["specs/reading-activity/", CAPABILITY],
    ["specs/reading-activity", CAPABILITY],
    ["specs/reading-activity/index.html", CAPABILITY],
    ["specs/changes/favorite-shelves/", CHANGE],
    ["specs/changes/archive/2026-12-02-add-stats-page-spec/", ARCHIVED],
    ["specs/pr-3163/", { kind: "pr", pr: 3163, page: HOME }],
    ["specs/pr-3163/changes/favorite-shelves/", { kind: "pr", pr: 3163, page: CHANGE }],
  ];
  for (const [path, expected] of cases) {
    assert.deepEqual(route(`/omnibus/${path}`, "/omnibus/"), expected, path);
    assert.deepEqual(route(`/${path}`, "/"), expected, path);
  }
});

test("unknown_path_is_not_found", async () => {
  for (const path of ["specs/changes/", "specs/changes/archive/", "specs/pr-abc/", "specs/pr-1/pr-2/", "docs/install.html"]) {
    assert.deepEqual(route(`/omnibus/${path}`, "/omnibus/"), { kind: "not-found" }, path);
    const view = await render(`/omnibus/${path}`, { root: ROOT, fetch: neverFetch });
    assert.equal(view.kind, "page", path);
    assert.ok(view.body.includes("Nothing is at this path."), path);
  }

  const view = await render("/omnibus/specs/no-such-capability/", { root: ROOT, fetch: siteFetch() });

  assert.ok(view.body.includes("Nothing is at this path."));
  assert.ok(view.body.includes('href="/omnibus/specs/"'));
});

test("groups_manifest_into_changes_capabilities_archive", () => {
  assert.deepEqual(groups(MANIFEST), {
    changes: ["define-stats-page-layout", "favorite-shelves"],
    capabilities: ["reading-activity"],
    archive: ["2026-12-02-add-stats-page-spec"],
  });
});

test("groups_lists_the_archive_newest_first", () => {
  const archive = ["2026-01-05-b", "2026-12-02-a", "2026-03-09-c"].map((d) => `openspec/changes/archive/${d}/proposal.md`);

  assert.deepEqual(groups(archive).archive, ["2026-12-02-a", "2026-03-09-c", "2026-01-05-b"]);
});

test("render_answers_a_page_for_an_existing_route", async () => {
  for (const [path, title] of [
    ["specs/", "Specs"],
    ["specs/reading-activity/", "Reading activity"],
    ["specs/changes/favorite-shelves/", "Favorite shelves"],
    ["specs/changes/archive/2026-12-02-add-stats-page-spec/", "Add stats page spec"],
  ]) {
    const view = await render(`/omnibus/${path}`, { root: ROOT, fetch: siteFetch() });

    assert.equal(view.kind, "page", path);
    assert.equal(view.title, title, path);
    assert.ok(!view.body.includes("Nothing is at this path."), path);
  }
});

test("render_never_rejects_when_the_manifest_is_unavailable", async () => {
  const failing = [
    async () => response(500, ""),
    async () => response(200, "not json"),
    async () => {
      throw new TypeError("Failed to fetch");
    },
  ];
  for (const fetch of failing) {
    const view = await render("/omnibus/specs/", { root: ROOT, fetch });

    assert.equal(view.kind, "page");
    assert.ok(view.body.includes(`href="${OPENSPEC_TREE}"`));
  }
});

const pageOf = async (path, extra) => render(`/omnibus/${path}`, { root: ROOT, fetch: siteFetch(extra) });

/** A site whose manifest lists `files` (path under openspec/ → text), served in place of the fixtures. */
function siteOf(files) {
  const extra = { [`${ROOT}specs/manifest.json`]: response(200, JSON.stringify(Object.keys(files).map((path) => `openspec/${path}`).sort())) };
  for (const [path, text] of Object.entries(files)) extra[`${ROOT}specs/openspec/${path}`] = response(200, text);
  return extra;
}

const idsOf = (html) => [...html.matchAll(/ id="([^"]+)"/g)].map((match) => match[1]);

/** The HTML of the tab panel with this id, up to the next panel. */
const panelOf = (html, id) => html.split(`<section class="panel" id="${id}"`)[1].split('<section class="panel"')[0];

test("home_lists_changes_capabilities_and_a_collapsed_archive", async () => {
  const view = await pageOf("specs/");

  assert.equal(view.kind, "page");
  const order = ["active-changes", "capabilities", "archived-changes"].map((id) => view.body.indexOf(`<h2 id="${id}"`));
  assert.ok(order.every((at) => at > -1) && order[0] < order[1] && order[1] < order[2], order.join());
  assert.ok(view.body.includes('<a class="card" href="/omnibus/specs/changes/favorite-shelves/"><strong>Favorite shelves</strong><span>favorite-shelves</span></a>'));
  assert.ok(view.body.includes('href="/omnibus/specs/reading-activity/"'));
  const archive = view.body.split("<details>")[1];
  assert.ok(archive.includes('href="/omnibus/specs/changes/archive/2026-12-02-add-stats-page-spec/"'));
  assert.ok(!view.body.includes("<details open"));
});

test("home_says_when_a_group_is_empty", async () => {
  const view = await pageOf("specs/", siteOf({ "changes/only-one/proposal.md": "# x\n" }));

  assert.ok(view.body.includes("No archived changes yet."));
  assert.ok(view.body.includes("No capabilities yet."));
  assert.ok(!view.body.includes("No active changes."));
});

test("contents_bar_groups_pages_and_marks_the_current_one", async () => {
  const view = await pageOf("specs/changes/favorite-shelves/");

  const heads = [...view.nav.matchAll(/<p class="side-h">([^<]+)<\/p>/g)].map((match) => match[1]);
  assert.deepEqual(heads, ["Overview", "Changes", "Capabilities", "Archived"]);
  assert.ok(view.nav.includes('class="side-filter"'));
  assert.deepEqual(
    [...view.nav.matchAll(/<a href="([^"]+)" aria-current="page">/g)].map((match) => match[1]),
    ["/omnibus/specs/changes/favorite-shelves/"],
  );
});

test("capability_page_shows_purpose_and_every_requirement_with_scenarios", async () => {
  const view = await pageOf("specs/reading-activity/");

  assert.ok(view.body.includes("Shows the signed-in reader, on the Stats tab, a calendar grid"));
  assert.ok(view.body.includes('<h3 id="days-shown">Days shown</h3>'));
  assert.ok(view.body.includes("Month starts in the middle of a column"));
  assert.ok(view.body.includes('<span class="kw kw-and">AND</span>'));
});

test("change_page_offers_tab_per_existing_file", async () => {
  const view = await pageOf("specs/changes/favorite-shelves/");

  const tabs = [...view.body.matchAll(/<a class="tab"[^>]*>([^<]+)<\/a>/g)].map((match) => match[1]);
  assert.deepEqual(tabs, ["proposal.md", "design.md", "tasks.md", "specs/shelf-favorites"]);
  assert.ok(view.body.includes('href="/omnibus/specs/changes/favorite-shelves/#spec-shelf-favorites"'));
  assert.ok(view.body.includes('<section class="panel" id="proposal">'));
  assert.ok(view.body.includes('<section class="panel" id="spec-shelf-favorites" hidden>'));
  assert.equal(view.body.match(/aria-current="true"/g).length, 1);
  assert.ok(view.body.includes('href="https://github.com/omnibus-library/omnibus/tree/main/openspec/changes/favorite-shelves">View on GitHub</a>'));
});

test("change_page_has_no_tab_for_a_missing_file", async () => {
  const view = await pageOf("specs/changes/x/", siteOf({ "changes/x/proposal.md": "# Proposal\n", "changes/x/design.md": "# Design\n" }));

  const tabs = [...view.body.matchAll(/<a class="tab"[^>]*>([^<]+)<\/a>/g)].map((match) => match[1]);
  assert.deepEqual(tabs, ["proposal.md", "design.md"]);
});

test("archived_change_shows_date_and_capabilities", async () => {
  const view = await pageOf("specs/changes/archive/2026-12-02-add-stats-page-spec/");

  assert.ok(view.body.includes("Archived on 2026-12-02"));
  assert.ok(view.body.includes('<a href="/omnibus/specs/reading-activity/">reading-activity</a>'));
  assert.ok(view.body.includes('<a href="/omnibus/specs/stats-page/">stats-page</a>'));
  assert.ok(view.body.includes("/tree/main/openspec/changes/archive/2026-12-02-add-stats-page-spec"));
});

test("delta_labels_each_requirement_kind", async () => {
  const view = await pageOf("specs/changes/define-stats-page-layout/");

  const reading = panelOf(view.body, "spec-reading-activity");
  assert.ok(reading.includes('<span class="tag tag-modified">MODIFIED</span>'));
  assert.ok(reading.includes('<span class="tag tag-removed">REMOVED</span>'));
  assert.ok(reading.includes("<dt>Reason</dt>"));
  assert.ok(reading.includes("Loading now covers every section of the page"));
  assert.ok(reading.includes("<dt>Migration</dt>"));
  assert.ok(panelOf(view.body, "spec-stats-page").includes("<table>"));
});

test("delta_shows_renamed_requirement_names", async () => {
  const delta = "## RENAMED Requirements\n\n- FROM: `### Requirement: Old`\n- TO: `### Requirement: New`\n\n## ADDED Requirements\n\n### Requirement: Fresh\nText.\n";
  const view = await pageOf("specs/changes/x/", siteOf({ "changes/x/specs/cap/spec.md": delta }));

  assert.ok(view.body.includes('<span class="tag tag-renamed">RENAMED</span>'));
  assert.match(view.body, /Old<\/s>\s*→\s*<strong>New/);
});

test("spec_file_without_requirements_renders_as_markdown", async () => {
  const view = await pageOf("specs/changes/x/", siteOf({ "changes/x/specs/cap/spec.md": "# Notes\n\nPlain **text** only.\n" }));

  assert.ok(panelOf(view.body, "spec-cap").includes("<strong>text</strong>"));
  assert.ok(!view.body.includes('class="req"'));
});

test("capability_only_in_delta_links_proposing_change", async () => {
  const view = await pageOf("specs/stats-page/");

  assert.equal(view.title, "Stats page");
  assert.ok(view.body.includes("No spec on main yet"));
  assert.ok(view.body.includes('<a href="/omnibus/specs/changes/define-stats-page-layout/#spec-stats-page">Define stats page layout</a>'));
  assert.ok(!view.body.includes("add-stats-page-spec"));
});

test("every_heading_the_page_draws_has_a_unique_id", async () => {
  const view = await pageOf("specs/changes/define-stats-page-layout/");

  const ids = idsOf(view.body);
  assert.equal(new Set(ids).size, ids.length);
  const drawn = panelOf(view.body, "spec-reading-activity") + panelOf(view.body, "spec-stats-page");
  const headings = [...drawn.matchAll(/<h[23]( id="[^"]+")?>/g)];
  assert.ok(headings.length > 10);
  assert.ok(headings.every((match) => match[1]));
});

test("repeated_requirement_names_keep_the_first_anchor", async () => {
  const twice = "## ADDED Requirements\n\n### Requirement: Same name\nA.\n\n### Requirement: Same name\nB.\n";
  const view = await pageOf("specs/cap/", siteOf({ "specs/cap/spec.md": twice }));

  assert.ok(view.body.includes('<h3 id="same-name">Same name</h3>'));
  assert.ok(view.body.includes('<h3 id="same-name-2">Same name</h3>'));
});

test("requirement_names_from_files_are_escaped", async () => {
  const hostile = "## ADDED Requirements\n\n### Requirement: <img src=x onerror=alert(1)>\nText.\n";
  const view = await pageOf("specs/cap/", siteOf({ "specs/cap/spec.md": hostile }));

  assert.ok(!view.body.includes("<img"));
  assert.ok(view.body.includes("&lt;img src=x onerror=alert(1)&gt;"));
});

// ── PR previews ─────────────────────────────────────────────────

const PULLS = "https://api.github.com/repos/omnibus-library/omnibus/pulls";
const SHA = "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678";
const RAW = `https://raw.githubusercontent.com/omnibus-library/omnibus/${SHA}/`;
const PR_URL = "https://github.com/omnibus-library/omnibus/pull/3163";

const openPull = () =>
  response(
    200,
    JSON.stringify({
      state: "open",
      merged: false,
      title: "chore: propose favorite shelves (OpenSpec)",
      head: { sha: SHA, repo: { full_name: "omnibus-library/omnibus" } },
    }),
  );

const closedPull = (merged) => () => response(200, JSON.stringify({ state: "closed", merged }));

const added = (...paths) => paths.map((filename) => ({ filename, status: "added" }));

const FAVORITE_SHELVES = [
  "openspec/changes/favorite-shelves/.openspec.yaml",
  "openspec/changes/favorite-shelves/design.md",
  "openspec/changes/favorite-shelves/proposal.md",
  "openspec/changes/favorite-shelves/specs/shelf-favorites/spec.md",
  "openspec/changes/favorite-shelves/tasks.md",
];

/** What main publishes before PR #3163 adds its change: the fixture manifest without favorite-shelves. */
const MAIN_WITHOUT_FAVORITES = MANIFEST.filter((path) => !path.includes("favorite-shelves"));

/** The files a PR adds, as raw.githubusercontent.com serves them at the head commit; `edits` replaces a file's text. */
const rawFiles = (paths, edits = {}) =>
  Object.fromEntries(paths.map((path) => [path, edits[path] ?? fixture(path.replace("openspec/", ""))]));

/** A fetch for the fixture site plus a fake GitHub: PR `pr`'s pull answer, its changed `files` and the head commit's `raw` files. */
function previewFetch({ pr = 3163, pull = openPull, files = [], manifest = MANIFEST, raw = {}, calls = [] }) {
  const site = siteFetch({ [`${ROOT}specs/manifest.json`]: response(200, JSON.stringify(manifest)) });
  return async (url) => {
    calls.push(url);
    if (url === `${PULLS}/${pr}`) return pull();
    const filesUrl = `${PULLS}/${pr}/files?per_page=100&page=`;
    if (url.startsWith(filesUrl)) {
      const page = Number(url.slice(filesUrl.length));
      return response(200, JSON.stringify(files.slice((page - 1) * 100, page * 100)));
    }
    if (url.startsWith(RAW)) {
      const path = url.slice(RAW.length);
      return path in raw ? response(200, raw[path]) : response(404, "");
    }
    return site(url);
  };
}

const previewOf = (path, options) => render(`/omnibus/${path}`, { root: ROOT, fetch: previewFetch(options) });

const favoritesPr = () => ({
  files: added(...FAVORITE_SHELVES),
  manifest: MAIN_WITHOUT_FAVORITES,
  raw: rawFiles(FAVORITE_SHELVES),
});

test("overlay_adds_modifies_removes_and_renames", () => {
  const sources = new Map([
    ["openspec/changes/kept/proposal.md", "site/kept"],
    ["openspec/changes/edited/proposal.md", "site/edited"],
    ["openspec/changes/gone/proposal.md", "site/gone"],
    ["openspec/changes/old-name/proposal.md", "site/old-name"],
  ]);
  const files = [
    { filename: "openspec/changes/fresh/proposal.md", status: "added" },
    { filename: "openspec/changes/edited/proposal.md", status: "modified" },
    { filename: "openspec/changes/touched/proposal.md", status: "changed" },
    { filename: "openspec/changes/copied/proposal.md", status: "copied" },
    { filename: "openspec/changes/gone/proposal.md", status: "removed" },
    { filename: "openspec/changes/new-name/proposal.md", status: "renamed", previous_filename: "openspec/changes/old-name/proposal.md" },
    { filename: "docs/outside.md", status: "added" },
    { filename: "docs/old.md", status: "renamed", previous_filename: "openspec/changes/kept/outside.md" },
  ];

  const result = overlay(sources, files, "https://raw.example/o/r/abc/");

  assert.deepEqual(Object.fromEntries(result), {
    "openspec/changes/kept/proposal.md": "site/kept",
    "openspec/changes/edited/proposal.md": "https://raw.example/o/r/abc/openspec/changes/edited/proposal.md",
    "openspec/changes/fresh/proposal.md": "https://raw.example/o/r/abc/openspec/changes/fresh/proposal.md",
    "openspec/changes/touched/proposal.md": "https://raw.example/o/r/abc/openspec/changes/touched/proposal.md",
    "openspec/changes/copied/proposal.md": "https://raw.example/o/r/abc/openspec/changes/copied/proposal.md",
    "openspec/changes/new-name/proposal.md": "https://raw.example/o/r/abc/openspec/changes/new-name/proposal.md",
  });
  assert.equal(sources.size, 4);
});

test("overlay_leaves_out_the_config_and_gitkeep_files_the_manifest_leaves_out", () => {
  const files = added("openspec/config.yaml", "openspec/changes/archive/.gitkeep", "openspec/changes/x/proposal.md");

  assert.deepEqual([...overlay(new Map(), files, RAW).keys()], ["openspec/changes/x/proposal.md"]);
});

test("untouched_files_read_from_site_copy", async () => {
  const edited = "openspec/changes/favorite-shelves/proposal.md";
  const calls = [];
  const options = { ...favoritesPr(), manifest: MANIFEST, files: [{ filename: edited, status: "modified" }], raw: rawFiles([edited], { [edited]: "# Proposal\n\n## Edited in the PR\n" }), calls };

  const view = await previewOf("specs/pr-3163/changes/favorite-shelves/", options);

  assert.ok(view.body.includes("Edited in the PR"));
  assert.ok(calls.includes(`${RAW}${edited}`));
  assert.ok(calls.includes(`${ROOT}specs/openspec/changes/favorite-shelves/design.md`));
  assert.ok(!calls.includes(`${ROOT}specs/${edited}`));
});

test("untouched_capability_shows_main_under_the_banner", async () => {
  const view = await previewOf("specs/pr-3163/reading-activity/", favoritesPr());

  assert.ok(view.body.includes('<h3 id="days-shown">Days shown</h3>'));
  assert.ok(view.body.includes("Preview of unmerged PR #3163"));
});

test("touched_rule_maps_paths_to_changes_archive_and_capabilities", () => {
  const paths = [
    "openspec/changes/new-change/proposal.md",
    "openspec/changes/new-change/specs/cap-a/spec.md",
    "openspec/changes/other/specs/cap-b/spec.md",
    "openspec/changes/archive/2026-01-01-done/specs/ignored/spec.md",
    "openspec/specs/cap-c/spec.md",
    "openspec/changes/archive/.gitkeep",
    "openspec/specs/.gitkeep",
    "openspec/config.yaml",
    "openspec/changes/README.md",
    "docs/outside.md",
  ];

  assert.deepEqual(touched(paths), {
    changes: ["new-change", "other"],
    archive: ["2026-01-01-done"],
    capabilities: ["cap-a", "cap-b", "cap-c"],
  });
});

test("pr_index_lists_touched_changes_and_capabilities", async () => {
  const view = await previewOf("specs/pr-3163/", favoritesPr());

  assert.equal(view.title, "PR #3163");
  assert.ok(view.body.includes('href="/omnibus/specs/pr-3163/changes/favorite-shelves/"'));
  assert.ok(view.body.includes('href="/omnibus/specs/pr-3163/shelf-favorites/"'));
  assert.ok(view.body.includes(`href="${PR_URL}"`));
  assert.ok(!view.body.includes("define-stats-page-layout"));
});

test("pr_index_says_when_the_pr_changes_no_specs", async () => {
  const view = await previewOf("specs/pr-3163/", { files: added("docs/outside.md") });

  assert.ok(view.body.includes("This PR changes no specs."));
});

test("pr_index_skips_files_the_pr_removed", async () => {
  const removed = [{ filename: "openspec/changes/favorite-shelves/proposal.md", status: "removed" }];

  const view = await previewOf("specs/pr-3163/", { files: removed });

  assert.ok(view.body.includes("This PR changes no specs."));
});

test("preview_of_a_capability_the_pr_only_proposes_links_its_change", async () => {
  const view = await previewOf("specs/pr-3163/shelf-favorites/", favoritesPr());

  assert.ok(view.body.includes('href="/omnibus/specs/pr-3163/changes/favorite-shelves/#spec-shelf-favorites"'));
  assert.ok(!view.body.includes("Nothing is at this path."));
});

test("preview_pages_carry_the_banner_and_keep_links_under_the_pr", async () => {
  for (const path of ["specs/pr-3163/", "specs/pr-3163/changes/favorite-shelves/", "specs/pr-3163/reading-activity/", "specs/pr-3163/changes/define-stats-page-layout/"]) {
    const view = await previewOf(path, favoritesPr());

    assert.ok(view.body.startsWith(`<p class="preview-banner"><a href="${PR_URL}">Preview of unmerged PR #3163</a>`), path);
    const links = [...(view.nav + view.body).matchAll(/href="(\/omnibus\/[^"]*)"/g)].map((match) => match[1]);
    assert.ok(links.length > 5, path);
    assert.deepEqual(links.filter((href) => !href.startsWith("/omnibus/specs/pr-3163/")), [], path);
  }
});

test("preview_titles_come_from_folder_names_not_the_pr_title", async () => {
  const view = await previewOf("specs/pr-3163/changes/favorite-shelves/", favoritesPr());

  assert.equal(view.title, "Favorite shelves");
  assert.ok(!view.body.includes("propose favorite shelves"));
});

test("preview_follows_the_files_pagination", async () => {
  const filler = Array.from({ length: 100 }, (_, i) => ({ filename: `docs/page-${i}.md`, status: "added" }));
  const calls = [];
  const options = { ...favoritesPr(), files: [...filler, ...added(...FAVORITE_SHELVES)], calls };

  const view = await previewOf("specs/pr-3163/", options);

  assert.ok(view.body.includes('href="/omnibus/specs/pr-3163/changes/favorite-shelves/"'));
  assert.ok(calls.includes(`${PULLS}/3163/files?per_page=100&page=2`));
  assert.ok(!calls.includes(`${PULLS}/3163/files?per_page=100&page=3`));
});

test("preview_asks_the_pull_before_its_files", async () => {
  const calls = [];

  await previewOf("specs/pr-3163/", { ...favoritesPr(), calls });

  const api = calls.filter((url) => url.startsWith("https://api.github.com/"));
  assert.deepEqual(api, [`${PULLS}/3163`, `${PULLS}/3163/files?per_page=100&page=1`]);
});

test("preview_without_a_head_commit_is_a_load_failure", async () => {
  const pull = () => response(200, JSON.stringify({ state: "open", merged: false, head: {} }));

  const view = await previewOf("specs/pr-3163/", { ...favoritesPr(), pull });

  assert.ok(view.body.includes("Could not load PR #3163."));
  assert.ok(view.body.includes(`href="${PR_URL}"`));
});

// ── closed PRs and failures ─────────────────────────────────────

const LIMIT_PHRASE = "GitHub's API limit for your network is used up.";

test("merged_pr_redirects_to_main_path", async () => {
  const calls = [];

  const view = await previewOf("specs/pr-3163/changes/favorite-shelves/", { pull: closedPull(true), calls });

  assert.deepEqual(view, { kind: "redirect", to: "/omnibus/specs/changes/favorite-shelves/" });
  assert.ok(!calls.some((url) => url.includes("/files")));
});

test("merged_pr_redirects_home_when_path_gone", async () => {
  const view = await previewOf("specs/pr-3163/changes/favorite-shelves/", { pull: closedPull(true), manifest: MAIN_WITHOUT_FAVORITES });

  assert.deepEqual(view, { kind: "redirect", to: "/omnibus/specs/" });
});

test("merged_pr_redirects_each_kind_of_page_to_the_same_path_on_main", async () => {
  for (const [path, to] of [
    ["specs/pr-3163/", "/omnibus/specs/"],
    ["specs/pr-3163/reading-activity/", "/omnibus/specs/reading-activity/"],
    ["specs/pr-3163/changes/archive/2026-12-02-add-stats-page-spec/", "/omnibus/specs/changes/archive/2026-12-02-add-stats-page-spec/"],
    ["specs/pr-3163/stats-page/", "/omnibus/specs/stats-page/"],
    ["specs/pr-3163/shelf-favorites/", "/omnibus/specs/"],
  ]) {
    assert.deepEqual(await previewOf(path, { pull: closedPull(true), manifest: MAIN_WITHOUT_FAVORITES }), { kind: "redirect", to }, path);
  }
});

test("closed_pr_shows_notice_without_content", async () => {
  const calls = [];

  const view = await previewOf("specs/pr-3163/changes/favorite-shelves/", { pull: closedPull(false), calls });

  assert.equal(view.kind, "page");
  assert.ok(view.body.includes("PR #3163 was closed without merging."));
  assert.ok(view.body.includes(`href="${PR_URL}"`));
  assert.ok(!/class="(req|tab|panel)"/.test(view.body));
  assert.equal(view.nav, "");
  assert.ok(!calls.some((url) => url.includes("/files")));
});

test("rate_limit_shows_reset_time", async () => {
  for (const status of [403, 429]) {
    const pull = () => response(status, "{}", { "x-ratelimit-remaining": "0", "x-ratelimit-reset": "1796659200" });

    const view = await previewOf("specs/pr-3163/", { pull });

    assert.ok(view.body.includes(LIMIT_PHRASE), status);
    assert.ok(view.body.includes('<time datetime="2026-12-07T16:00:00.000Z">'), status);
    assert.ok(view.body.includes(`href="${PR_URL}"`), status);
  }
});

test("rate_limit_on_the_files_call_shows_the_reset_time", async () => {
  const headers = { "x-ratelimit-remaining": "0", "x-ratelimit-reset": "1796659200" };
  const fetch = previewFetch({ ...favoritesPr() });

  const view = await render("/omnibus/specs/pr-3163/", {
    root: ROOT,
    fetch: async (url) => (url.includes("/files") ? response(403, "{}", headers) : fetch(url)),
  });

  assert.ok(view.body.includes(LIMIT_PHRASE));
});

test("rate_limit_without_a_reset_header_still_says_so", async () => {
  const pull = () => response(403, "{}", { "x-ratelimit-remaining": "0" });

  const view = await previewOf("specs/pr-3163/", { pull });

  assert.ok(view.body.includes(LIMIT_PHRASE));
  assert.ok(!view.body.includes("<time"));
});

test("forbidden_with_requests_left_is_a_load_failure", async () => {
  const pull = () => response(403, "{}", { "x-ratelimit-remaining": "12" });

  const view = await previewOf("specs/pr-3163/", { pull });

  assert.ok(view.body.includes("Could not load PR #3163."));
  assert.ok(!view.body.includes(LIMIT_PHRASE));
});

test("unknown_pr_shows_load_failure", async () => {
  const missing = previewFetch({ pr: 999999, pull: () => response(404, "") });
  const offline = async (url) => (url.startsWith(PULLS) ? Promise.reject(new TypeError("Failed to fetch")) : missing(url));

  for (const fetch of [missing, offline]) {
    const view = await render("/omnibus/specs/pr-999999/", { root: ROOT, fetch });

    assert.equal(view.kind, "page");
    assert.ok(view.body.includes("Could not load PR #999999."));
    assert.ok(view.body.includes('href="https://github.com/omnibus-library/omnibus/pull/999999"'));
  }
});

// ── open spec PRs on the home page ──────────────────────────────

const SEARCH = "https://api.github.com/search/issues?q=repo%3Aomnibus-library%2Fomnibus+is%3Apr+is%3Aopen+label%3Aopenspec";
const LIMIT_HEADERS = { "x-ratelimit-remaining": "0", "x-ratelimit-reset": "1796659200" };
const filesCall = (pr, page = 1) => `${PULLS}/${pr}/files?per_page=100&page=${page}`;

/** The fixture site plus a fake search answering `search()` and each PR's changed files from `files[pr]`. */
function homeFetch({ search, files = {}, calls = [] }) {
  const site = siteFetch();
  return async (url) => {
    calls.push(url);
    if (url === SEARCH) return search();
    for (const [pr, list] of Object.entries(files)) {
      const prefix = filesCall(pr, "");
      if (!url.startsWith(prefix)) continue;
      if (typeof list === "function") return list();
      const page = Number(url.slice(prefix.length));
      return response(200, JSON.stringify(list.slice((page - 1) * 100, page * 100)));
    }
    return site(url);
  };
}

const searchOf = (...numbers) => () =>
  response(200, JSON.stringify({ items: numbers.map((number) => ({ number, title: "chore: propose favorite shelves (OpenSpec)" })) }));

const homeOf = (options) => render("/omnibus/specs/", { root: ROOT, fetch: homeFetch(options) });

test("home_lists_open_spec_prs_with_change_folders", async () => {
  const calls = [];

  const view = await homeOf({ search: searchOf(3163), files: { 3163: added(...FAVORITE_SHELVES) }, calls });

  const group = view.body.split('<h2 id="open-spec-prs">')[1];
  assert.ok(group.includes('<a class="card" href="/omnibus/specs/pr-3163/"><strong>#3163</strong><span>favorite-shelves</span></a>'));
  assert.ok(!view.body.includes("propose favorite shelves"));
  assert.deepEqual(
    calls.filter((url) => url.startsWith("https://api.github.com/")),
    [SEARCH, filesCall(3163)],
  );
});

test("home_lists_open_spec_prs_after_the_archive", async () => {
  const view = await homeOf({ search: searchOf(3163), files: { 3163: added(...FAVORITE_SHELVES) } });

  assert.ok(view.body.indexOf('<h2 id="archived-changes"') < view.body.indexOf('<h2 id="open-spec-prs"'));
});

test("home_names_the_capabilities_of_an_open_pr_that_changes_no_change_folder", async () => {
  const files = { 7: added("openspec/specs/shelf-favorites/spec.md", "openspec/config.yaml") };

  const view = await homeOf({ search: searchOf(7), files });

  assert.ok(view.body.includes("<strong>#7</strong><span>shelf-favorites</span>"));
});

test("home_says_when_no_open_pr_changes_specs", async () => {
  const calls = [];

  const view = await homeOf({ search: searchOf(), calls });

  assert.ok(view.body.includes("No open PRs change specs."));
  assert.ok(!calls.some((url) => url.includes("/pulls/")));
});

test("open_pr_failure_leaves_other_groups", async () => {
  for (const options of [
    { search: () => response(500, "") },
    { search: searchOf(3163), files: { 3163: () => response(500, "") } },
    { search: () => response(200, "{}") },
  ]) {
    const view = await homeOf(options);

    const group = view.body.split('<h2 id="open-spec-prs">')[1];
    assert.ok(group.includes("Could not load open PRs."));
    assert.ok(view.body.includes('<a class="card" href="/omnibus/specs/changes/favorite-shelves/">'));
    assert.ok(view.body.includes('<a class="card" href="/omnibus/specs/reading-activity/">'));
    assert.ok(view.body.includes("1 archived change"));
  }
});

test("open_pr_rate_limit_shows_the_reset_time_in_that_group_only", async () => {
  const view = await homeOf({ search: () => response(403, "{}", LIMIT_HEADERS) });

  const group = view.body.split('<h2 id="open-spec-prs">')[1];
  assert.ok(group.includes(LIMIT_PHRASE));
  assert.ok(group.includes('<time datetime="2026-12-07T16:00:00.000Z">'));
  assert.ok(view.body.includes('<a class="card" href="/omnibus/specs/changes/favorite-shelves/">'));
});

test("a_pr_preview_page_does_not_search_for_open_prs", async () => {
  const calls = [];

  await previewOf("specs/pr-3163/", { ...favoritesPr(), calls });

  assert.ok(!calls.includes(SEARCH));
});

// ── 404.html ────────────────────────────────────────────────────

/** Runs 404.html's inline head script for a path: the `<base>` href it adds, and whether it marks the path as a specs path. */
function runHeadScript(pathname) {
  const code = /<script>([\s\S]*?)<\/script>/.exec(NOT_FOUND_PAGE)[1];
  const appended = [];
  const attributes = {};
  vm.runInNewContext(code, {
    location: { pathname },
    document: {
      createElement: () => ({}),
      head: { appendChild: (element) => appended.push(element) },
      documentElement: { setAttribute: (name, value) => (attributes[name] = value) },
    },
  });
  return { base: appended[0].href, specs: "data-specs" in attributes };
}

test("not_found_page_roots_the_site_at_most_one_segment_deep", () => {
  const cases = [
    ["/omnibus/specs/pr-1/", "/omnibus/", true],
    ["/omnibus/specs", "/omnibus/", true],
    ["/specs/", "/", true],
    ["/specs", "/", true],
    ["/omnibus/docs/specs/", "/omnibus/", false],
    ["//evil.example/specs/", "/", false],
    ["/omnibus/specs-old/x", "/omnibus/", false],
    ["/omnibus/nope/", "/omnibus/", false],
    ["/nope/", "/", false],
  ];
  for (const [pathname, base, specs] of cases) {
    assert.deepEqual(runHeadScript(pathname), { base, specs }, pathname);
  }
});

// ── what counts as a structured spec file ───────────────────────

test("parses_renamed_only_delta", () => {
  const spec = parseSpec("## RENAMED Requirements\n\n- FROM: `### Requirement: Old`\n- TO: `### Requirement: New`\n");

  assert.notEqual(spec, null);
  assert.deepEqual(
    spec.sections.map((section) => [section.kind, section.renames]),
    [["RENAMED", [{ from: "Old", to: "New" }]]],
  );
});

test("requirement_outside_section_falls_back_to_markdown", () => {
  assert.equal(parseSpec("# D\n\n### Requirement: X\nText.\n"), null);
  assert.equal(parseSpec("### Requirement: X\nText.\n\n## ADDED Requirements\n\n### Requirement: Y\nMore.\n"), null);
});

test("delta_heading_without_requirements_falls_back_to_markdown", () => {
  assert.equal(parseSpec("## ADDED Requirements\n\nNothing yet.\n"), null);
  assert.equal(parseSpec("## Purpose\n\nSomething.\n\n## RENAMED Requirements\n\nNone this time.\n"), null);
});

test("renamed_pair_without_any_requirement_heading_stays_structured", () => {
  const spec = parseSpec("## RENAMED Requirements\n\n- FROM: `### Requirement: Old`\n- TO: `### Requirement: New`\n");

  assert.deepEqual(spec.sections[0].renames, [{ from: "Old", to: "New" }]);
});

test("raw_fetch_failure_shows_pr_load_failure", async () => {
  for (const status of [404, 429]) {
    const options = { files: added(...FAVORITE_SHELVES), manifest: MAIN_WITHOUT_FAVORITES, raw: {} };
    const fetch = previewFetch(options);

    const view = await render("/omnibus/specs/pr-3163/changes/favorite-shelves/", {
      root: ROOT,
      fetch: async (url) => (url.startsWith(RAW) ? response(status, "") : fetch(url)),
    });

    assert.ok(view.body.includes("Could not load PR #3163."), status);
    assert.ok(view.body.includes(`href="${PR_URL}"`), status);
    assert.ok(!view.body.includes("Could not load the specs."), status);
  }
});

/** A request that never answers, and only gives up when the caller passed a signal that aborts. */
const stall = (init) => new Promise((_, reject) => init?.signal?.addEventListener("abort", () => reject(init.signal.reason)));

test("stalled_open_pr_lookup_still_draws_home", { timeout: 5000 }, async () => {
  const site = homeFetch({ search: searchOf(3163), files: { 3163: added(...FAVORITE_SHELVES) } });

  const keepLoopAlive = setTimeout(() => {}, 4000); // AbortSignal.timeout's own timer does not hold a Node process open
  try {
    for (const stalled of [SEARCH, filesCall(3163)]) {
      const fetch = (url, init) => (url === stalled ? stall(init) : site(url, init));

      const view = await render("/omnibus/specs/", { root: ROOT, fetch, lookupTimeoutMs: 20 });

      assert.ok(view.body.split('<h2 id="open-spec-prs">')[1].includes("Could not load open PRs."), stalled);
      assert.ok(view.body.includes('<a class="card" href="/omnibus/specs/changes/favorite-shelves/">'), stalled);
    }
  } finally {
    clearTimeout(keepLoopAlive);
  }
});

test("relative_link_renders_as_text", () => {
  for (const href of ["design.md", "./design.md", "../design.md", "/specs/x/", "//evil.example/x"]) {
    const html = markdown(`[label](${href})`);

    assert.ok(!html.includes("<a"), href);
    assert.ok(html.includes("label"), href);
  }
});

test("image_renders_as_link_not_img", () => {
  const withAlt = markdown('![Flow of <the> app](https://x.example/a.png "Title")');
  assert.ok(!withAlt.includes("<img"));
  assert.ok(withAlt.includes('<a href="https://x.example/a.png" title="Title">Flow of &lt;the&gt; app</a>'));

  const bare = markdown("![](https://x.example/a.png)");
  assert.ok(bare.includes('<a href="https://x.example/a.png">https://x.example/a.png</a>'));

  for (const src of ["javascript:alert(1)", "data:image/png;base64,AAAA", "img.png", "//evil.example/a.png"]) {
    const html = markdown(`![alt text](${src})`);

    assert.ok(!html.includes("<img") && !html.includes("<a"), src);
    assert.ok(html.includes("alt text"), src);
  }
});

test("open_pr_without_spec_files_is_skipped", async () => {
  const stale = added("docs/outside.md", "openspec/config.yaml", "openspec/changes/archive/.gitkeep");

  const mixed = await homeOf({ search: searchOf(7, 3163), files: { 7: stale, 3163: added(...FAVORITE_SHELVES) } });
  const group = mixed.body.split('<h2 id="open-spec-prs">')[1];
  assert.ok(group.includes("<strong>#3163</strong>"));
  assert.ok(!group.includes("#7"));
  assert.ok(!group.includes("<span></span>"));

  const only = await homeOf({ search: searchOf(7), files: { 7: stale } });
  assert.ok(only.body.split('<h2 id="open-spec-prs">')[1].includes("No open PRs change specs."));
});

test("document_tab_drops_leading_h1", async () => {
  const view = await pageOf("specs/changes/favorite-shelves/");

  for (const id of ["proposal", "design", "tasks"]) {
    const panel = panelOf(view.body, id);
    assert.ok(!panel.includes("<h1"), id);
    assert.ok(panel.includes("<h2>"), id);
  }
});

test("document_tab_keeps_a_level_one_heading_that_is_not_leading", async () => {
  const view = await pageOf("specs/changes/x/", siteOf({ "changes/x/proposal.md": "\n# Proposal\n\nIntro.\n\n# Later\n\nMore.\n" }));

  const panel = panelOf(view.body, "proposal");
  assert.ok(!panel.includes("<h1>Proposal</h1>"));
  assert.ok(panel.includes("<h1>Later</h1>"));
  assert.ok(panel.includes("Intro."));
});

test("home_draws_when_the_browser_has_no_abort_timeout", async () => {
  const original = AbortSignal.timeout;
  AbortSignal.timeout = undefined;
  try {
    const view = await homeOf({ search: searchOf(3163), files: { 3163: added(...FAVORITE_SHELVES) } });

    assert.ok(view.body.includes('<a class="card" href="/omnibus/specs/pr-3163/">'));
    assert.ok(!view.body.includes("Could not load the specs."));
  } finally {
    AbortSignal.timeout = original;
  }
});

test("stalled_preview_shows_pr_load_failure", { timeout: 5000 }, async () => {
  const site = previewFetch(favoritesPr());
  const keepLoopAlive = setTimeout(() => {}, 4000); // AbortSignal.timeout's own timer does not hold a Node process open
  try {
    for (const stalled of [(url) => url === `${PULLS}/3163`, (url) => url.includes("/files"), (url) => url.startsWith(RAW)]) {
      const fetch = (url, init) => (stalled(url) ? stall(init) : site(url, init));

      const view = await render("/omnibus/specs/pr-3163/changes/favorite-shelves/", { root: ROOT, fetch, lookupTimeoutMs: 20 });

      assert.ok(view.body.includes("Could not load PR #3163."), String(stalled));
      assert.ok(view.body.includes(`href="${PR_URL}"`), String(stalled));
    }
  } finally {
    clearTimeout(keepLoopAlive);
  }
});

test("open_pr_with_spec_files_past_first_page_is_listed", async () => {
  const filler = Array.from({ length: 100 }, (_, i) => ({ filename: `docs/page-${i}.md`, status: "added" }));
  const calls = [];

  const view = await homeOf({ search: searchOf(3163), files: { 3163: [...filler, ...added(...FAVORITE_SHELVES)] }, calls });

  const group = view.body.split('<h2 id="open-spec-prs">')[1];
  assert.ok(group.includes("<strong>#3163</strong><span>favorite-shelves</span>"));
  assert.ok(calls.includes(filesCall(3163, 2)));
});

test("image_inside_link_renders_one_anchor", () => {
  const linked = markdown("[![Diagram <x>](https://x.example/a.png)](https://x.example/b.png)");
  assert.equal(linked.match(/<a /g).length, 1);
  assert.ok(linked.includes('<a href="https://x.example/b.png">Diagram &lt;x&gt;</a>'));

  const rich = markdown("[**bold** ![pic](https://x.example/a.png)](https://x.example/b.png)");
  assert.equal(rich.match(/<a /g).length, 1);
  assert.ok(rich.includes("<strong>bold</strong> pic"));

  const bare = markdown("[![](https://x.example/a.png)](https://x.example/b.png)");
  assert.ok(bare.includes('<a href="https://x.example/b.png">https://x.example/a.png</a>'));

  const unsafe = markdown("[![pic](https://x.example/a.png)](javascript:alert(1))");
  assert.ok(!unsafe.includes("<a") && unsafe.includes("pic"));

  assert.ok(markdown("![pic](https://x.example/a.png) and [t](https://x.example/b.png)").includes('<a href="https://x.example/a.png">pic</a>'));
});

test("fallback_spec_tab_drops_leading_h1", async () => {
  const text = "# Spec Delta\n\nPlain **text** only.\n\n# Later\n";

  const change = await pageOf("specs/changes/x/", siteOf({ "changes/x/specs/cap/spec.md": text }));
  const panel = panelOf(change.body, "spec-cap");
  assert.ok(!panel.includes("<h1>Spec Delta</h1>"));
  assert.ok(panel.includes("<strong>text</strong>"));
  assert.ok(panel.includes("<h1>Later</h1>"));

  const capability = await pageOf("specs/cap/", siteOf({ "specs/cap/spec.md": text }));
  assert.ok(!capability.body.includes("Spec Delta"));
});
