// Tests for site/src/specs/: the OpenSpec parser and the page renderer.
//
//   scripts/with-dev-env.sh web node --test scripts/tests/site-specs.test.mjs
import assert from "node:assert/strict";
import { readdirSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";

import { anchor, markdown, parseSpec, titleFromFolder } from "../../site/src/specs/parse.js";
import { groups, render, route } from "../../site/src/specs/specs.js";

const FIXTURES = join(import.meta.dirname, "fixtures", "openspec");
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
