// Renders /specs in the browser from the markdown published beside it.
// `render` is pure of the DOM so `node --test` can drive it with a fake fetch; `main` is the only DOM code.
import { anchor, escapeHtml as esc, markdown, parseSpec, titleFromFolder } from "./parse.js";

const GITHUB = "https://github.com/omnibus-library/omnibus";
const OPENSPEC_TREE = `${GITHUB}/tree/main/openspec`;
const DOCUMENTS = ["proposal.md", "design.md", "tasks.md"];

/** @typedef {{ kind: 'home' } | { kind: 'capability', name: string } | { kind: 'change', name: string }
 *   | { kind: 'archived', name: string } | { kind: 'pr', pr: number, page: Route } | { kind: 'not-found' }} Route */
/** @typedef {{ kind: 'page', title: string, nav: string, body: string } | { kind: 'redirect', to: string }} View */
/** @typedef {{ fetch: typeof fetch, tree: Map<string, string>, base: string }} Page   `tree` maps each openspec/ path to the URL of its text, `base` is the path every link stays under */

const NOT_FOUND = { kind: "not-found" };

function routePage(parts) {
  const [first, second, third] = parts;
  if (parts.length === 0) return { kind: "home" };
  if (first === "changes") {
    if (parts.length === 2 && second !== "archive") return { kind: "change", name: second };
    if (parts.length === 3 && second === "archive") return { kind: "archived", name: third };
    return NOT_FOUND;
  }
  if (parts.length === 1 && !first.startsWith("pr-")) return { kind: "capability", name: first };
  return NOT_FOUND;
}

/**
 * The page a URL path names, under the site root `root`; a trailing `index.html` and a missing slash are tolerated.
 * @returns {Route}
 */
export function route(pathname, root) {
  if (!pathname.startsWith(root)) return NOT_FOUND;
  const segments = pathname.slice(root.length).split("/").filter(Boolean);
  if (segments.at(-1) === "index.html") segments.pop();
  if (segments.shift() !== "specs") return NOT_FOUND;
  try {
    const parts = segments.map(decodeURIComponent);
    const pr = /^pr-(\d+)$/.exec(parts[0] ?? "");
    if (!pr) return routePage(parts);
    const page = routePage(parts.slice(1));
    return page.kind === "not-found" ? NOT_FOUND : { kind: "pr", pr: Number(pr[1]), page };
  } catch {
    return NOT_FOUND;
  }
}

/** The folders under openspec/ the manifest holds: active changes, capabilities with a spec, archived changes (newest first). */
export function groups(paths) {
  const changes = new Set();
  const capabilities = new Set();
  const archive = new Set();
  for (const path of paths) {
    const [area, a, b, c] = path.split("/").slice(1);
    if (area === "specs" && c === undefined && b === "spec.md") capabilities.add(a);
    else if (area === "changes" && a === "archive" && c !== undefined) archive.add(b);
    else if (area === "changes" && a !== "archive" && b !== undefined) changes.add(a);
  }
  return { changes: [...changes].sort(), capabilities: [...capabilities].sort(), archive: [...archive].sort().reverse() };
}

const seg = encodeURIComponent;

function folderDir(target) {
  return target.kind === "archived" ? `openspec/changes/archive/${target.name}` : `openspec/changes/${target.name}`;
}

/** The capabilities a change folder holds a spec delta for, sorted. */
function deltaCapabilities(tree, dir) {
  const prefix = `${dir}/specs/`;
  return [...tree.keys()].filter((p) => p.startsWith(prefix) && p.endsWith("/spec.md")).map((p) => p.split("/").at(-2)).sort();
}

/** A function handing out ids that are unique on the page: the first `id` asked for keeps it, later ones get `-2`, `-3`. */
function idAllocator() {
  const taken = new Set();
  return (wanted) => {
    const id = wanted || "section";
    let unique = id;
    for (let n = 2; taken.has(unique); n++) unique = `${id}-${n}`;
    taken.add(unique);
    return unique;
  };
}

function pageView(title, body, nav = "") {
  return { kind: "page", title, nav, body };
}

function notFound(root) {
  const note = `<div class="callout note"><p>Nothing is at this path. <a href="${root}specs/">Back to Specs</a>.</p></div>`;
  return pageView("Not found", `<h1>Nothing here</h1>${note}`);
}

function unavailable() {
  const warn = `<div class="callout warn"><p>Could not load the specs. <a href="${OPENSPEC_TREE}">Read them on GitHub</a>.</p></div>`;
  return pageView("Specs", `<h1>Specs</h1>${warn}`);
}

async function getJson(fetch, url) {
  const res = await fetch(url);
  if (!res.ok) throw new Error(`${url}: ${res.status}`);
  return res.json();
}

async function readText({ fetch, tree }, path) {
  const res = await fetch(tree.get(path));
  if (!res.ok) throw new Error(`${path}: ${res.status}`);
  return res.text();
}

// ── contents bar ────────────────────────────────────────────────

function contentsBar(found, base, target) {
  const link = (text, href, here) => `<li><a href="${esc(href)}"${here ? ' aria-current="page"' : ""}>${esc(text)}</a></li>`;
  const named = (names, dir, kind) =>
    names.map((name) => link(titleFromFolder(name), `${base}${dir}${seg(name)}/`, target.kind === kind && target.name === name));
  const sections = [
    ["Overview", [link("Specs", base, target.kind === "home")]],
    ["Changes", named(found.changes, "changes/", "change")],
    ["Capabilities", named(found.capabilities, "", "capability")],
    ["Archived", named(found.archive, "changes/archive/", "archived")],
  ];
  const groupsHtml = sections
    .filter(([, items]) => items.length)
    .map(([title, items]) => `<div class="side-group"><p class="side-h">${title}</p><ul>${items.join("")}</ul></div>`);
  return `<input class="side-filter" type="search" placeholder="Filter pages" aria-label="Filter pages">${groupsHtml.join("")}`;
}

// ── spec files ──────────────────────────────────────────────────

function scenarioHtml({ name, steps, prose }) {
  const rows = steps.map(
    ({ keyword, text }) =>
      `<div class="scenario-step"><span class="kw kw-${keyword.toLowerCase()}">${esc(keyword)}</span><div class="step-text">${markdown(text)}</div></div>`,
  );
  const extra = prose ? `<div class="scenario-prose">${markdown(prose)}</div>` : "";
  return `<div class="scenario"><p class="scenario-name">${esc(name)}</p>${rows.join("")}${extra}</div>`;
}

function requirementHtml(kind, requirement, id) {
  const tag = kind ? `<span class="tag tag-${kind.toLowerCase()}">${kind}</span>` : "";
  const removal = [["Reason", requirement.reason], ["Migration", requirement.migration]]
    .filter(([, text]) => text)
    .map(([label, text]) => `<div><dt>${label}</dt><dd>${markdown(text)}</dd></div>`);
  const body = requirement.body ? `<div class="req-body">${markdown(requirement.body)}</div>` : "";
  const scenarios = requirement.scenarios.map(scenarioHtml).join("");
  return (
    `<section class="req"><div class="req-head">${tag}<h3 id="${esc(id)}">${esc(requirement.name)}</h3></div>` +
    `${body}${removal.length ? `<dl>${removal.join("")}</dl>` : ""}${scenarios}</section>`
  );
}

function renameHtml({ from, to }) {
  return `<p class="rename"><span class="tag tag-renamed">RENAMED</span> <s>${esc(from)}</s> → <strong>${esc(to)}</strong></p>`;
}

/** HTML for a spec file's text; one that is not in the OpenSpec layout is drawn as plain markdown. */
function specHtml(text, ids) {
  const spec = parseSpec(text);
  if (!spec) return markdown(text);
  // A requirement's anchor is part of its contract, so it claims its id before any heading the page adds.
  const claimed = new Map(spec.sections.flatMap((section) => section.requirements).map((r) => [r, ids(r.anchor)]));
  const purpose = spec.purpose ? `<h2 id="${esc(ids("purpose"))}">Purpose</h2>${markdown(spec.purpose)}` : "";
  const sections = spec.sections.map((section) => {
    const heading = `<h2 id="${esc(ids(anchor(section.heading)))}">${esc(section.heading)}</h2>`;
    const intro = section.intro ? markdown(section.intro) : "";
    const requirements = section.requirements.map((r) => requirementHtml(section.kind, r, claimed.get(r)));
    return `${heading}${intro}${section.renames.map(renameHtml).join("")}${requirements.join("")}`;
  });
  return purpose + sections.join("");
}

// ── pages ───────────────────────────────────────────────────────

function card(href, name) {
  return `<a class="card" href="${esc(href)}"><strong>${esc(titleFromFolder(name))}</strong><span>${esc(name)}</span></a>`;
}

function cardGroup(names, hrefOf, empty) {
  return names.length ? `<div class="cards">${names.map((name) => card(hrefOf(name), name)).join("")}</div>` : `<p>${empty}</p>`;
}

function homeBody(found, base) {
  const archived = found.archive.length;
  const archive = archived
    ? `<details><summary>${archived} archived ${archived === 1 ? "change" : "changes"}</summary>${cardGroup(found.archive, (n) => `${base}changes/archive/${seg(n)}/`)}</details>`
    : "<p>No archived changes yet.</p>";
  return (
    `<h1>Specs</h1>` +
    `<h2 id="active-changes">Active changes</h2>${cardGroup(found.changes, (n) => `${base}changes/${seg(n)}/`, "No active changes.")}` +
    `<h2 id="capabilities">Capabilities</h2>${cardGroup(found.capabilities, (n) => `${base}${seg(n)}/`, "No capabilities yet.")}` +
    `<h2 id="archived-changes">Archived changes</h2>${archive}`
  );
}

function crumbs(base, where) {
  return `<p class="crumbs"><a href="${esc(base)}">Specs</a> › ${where}</p>`;
}

/** The active changes carrying a spec delta for a capability. */
function proposers(found, tree, name) {
  return found.changes.filter((c) => tree.has(`openspec/changes/${c}/specs/${name}/spec.md`));
}

async function capabilityBody(page, found, name) {
  const title = titleFromFolder(name);
  const path = `openspec/specs/${name}/spec.md`;
  if (!page.tree.has(path)) {
    const links = proposers(found, page.tree, name).map((c) => `<a href="${esc(`${page.base}changes/${seg(c)}/#spec-${seg(name)}`)}">${esc(titleFromFolder(c))}</a>`);
    const status = `<p class="status"><span>No spec on main yet</span><span>Proposed by ${links.join(", ")}</span></p>`;
    return `${crumbs(page.base, "Capabilities")}<h1>${esc(title)}</h1>${status}`;
  }
  const html = specHtml(await readText(page, path), idAllocator());
  return `${crumbs(page.base, "Capabilities")}<h1>${esc(title)}</h1>${html}`;
}

async function changeBody(page, target) {
  const { base, tree } = page;
  const dir = folderDir(target);
  const here = `${base}changes/${target.kind === "archived" ? "archive/" : ""}${seg(target.name)}/`;
  const capabilities = deltaCapabilities(tree, dir);
  const tabs = [
    ...DOCUMENTS.filter((file) => tree.has(`${dir}/${file}`)).map((file) => ({ id: file.replace(".md", ""), label: file, path: `${dir}/${file}` })),
    ...capabilities.map((c) => ({ id: `spec-${c}`, label: `specs/${c}`, path: `${dir}/specs/${c}/spec.md`, spec: true })),
  ];
  const texts = await Promise.all(tabs.map((tab) => readText(page, tab.path)));
  const ids = idAllocator();
  const panels = tabs.map((tab, i) => ({ ...tab, id: ids(tab.id), html: tab.spec ? specHtml(texts[i], ids) : markdown(texts[i]) }));

  const date = target.kind === "archived" ? /^(\d{4}-\d{2}-\d{2})-/.exec(target.name)?.[1] : null;
  const facts = [
    target.kind === "archived" ? (date ? `Archived on ${date}` : "Archived") : "",
    capabilities.length ? `Touches ${capabilities.map((c) => `<a href="${esc(`${base}${seg(c)}/`)}">${esc(c)}</a>`).join(", ")}` : "",
  ].filter(Boolean);
  const status = facts.length ? `<p class="status">${facts.map((fact) => `<span>${fact}</span>`).join("")}</p>` : "";
  const source = `${OPENSPEC_TREE}/changes/${target.kind === "archived" ? "archive/" : ""}${seg(target.name)}`;
  const tabLinks = panels.map(
    (tab, i) => `<a class="tab" href="${esc(`${here}#${tab.id}`)}" data-panel="${esc(tab.id)}"${i === 0 ? ' aria-current="true"' : ""}>${esc(tab.label)}</a>`,
  );
  const sections = panels.map((tab, i) => `<section class="panel" id="${esc(tab.id)}"${i === 0 ? "" : " hidden"}>${tab.html}</section>`);
  return (
    `${crumbs(base, "Changes")}<h1>${esc(titleFromFolder(target.name))}</h1>${status}` +
    `<div class="review-links"><a class="review-link" href="${esc(source)}">View on GitHub</a></div>` +
    `<nav class="tabs" aria-label="Files in this change">${tabLinks.join("")}</nav>${sections.join("")}`
  );
}

async function draw(pathname, { root, fetch }) {
  const target = route(pathname, root);
  if (target.kind === "not-found" || target.kind === "pr") return notFound(root);
  const paths = await getJson(fetch, `${root}specs/manifest.json`);
  if (!Array.isArray(paths)) throw new Error("manifest.json is not a list");
  const base = `${root}specs/`;
  const page = { fetch, base, tree: new Map(paths.map((path) => [path, `${base}${path}`])) };
  const found = groups(paths);
  const nav = contentsBar(found, base, target);
  if (target.kind === "home") return pageView("Specs", homeBody(found, base), nav);

  const title = titleFromFolder(target.name);
  switch (target.kind) {
    case "capability": {
      if (!found.capabilities.includes(target.name) && proposers(found, page.tree, target.name).length === 0) return notFound(root);
      return pageView(title, await capabilityBody(page, found, target.name), nav);
    }
    case "change":
    case "archived": {
      if (!(target.kind === "change" ? found.changes : found.archive).includes(target.name)) return notFound(root);
      return pageView(title, await changeBody(page, target), nav);
    }
  }
}

/**
 * The view for a URL path: a page to draw, or a redirect. Never rejects: a failure is a page that says so.
 * @param {string} pathname
 * @param {{ root: string, fetch: typeof fetch }} context  `root` is the site root path, e.g. `/omnibus/`
 * @returns {Promise<View>}
 */
export async function render(pathname, context) {
  try {
    return await draw(pathname, context);
  } catch {
    return unavailable();
  }
}

// ── in the browser ──────────────────────────────────────────────

function openPanel(id) {
  for (const panel of document.querySelectorAll(".panel")) panel.hidden = panel.id !== id;
  for (const tab of document.querySelectorAll(".tab")) {
    if (tab.dataset.panel === id) tab.setAttribute("aria-current", "true");
    else tab.removeAttribute("aria-current");
  }
}

/** Opens the tab holding the element a `#hash` names and scrolls to it; a panel itself is opened without scrolling. */
function reveal(hash) {
  let target = null;
  try {
    target = document.getElementById(decodeURIComponent(hash.slice(1)));
  } catch {
    return;
  }
  const panel = target?.closest(".panel");
  if (panel) openPanel(panel.id);
  if (target && target !== panel) target.scrollIntoView();
}

function onClick(event) {
  const tab = event.target.closest("a.tab");
  if (tab) {
    event.preventDefault();
    openPanel(tab.dataset.panel);
    history.replaceState(null, "", `${location.pathname}#${tab.dataset.panel}`);
    return;
  }
  // 404.html runs under a <base>, so a bare #hash link would leave the page; move the hash ourselves.
  const jump = event.target.closest('a[href^="#"]');
  if (!jump) return;
  event.preventDefault();
  const hash = jump.getAttribute("href");
  if (location.hash === hash) reveal(hash);
  else location.hash = hash;
}

/** Draws the page for the current URL into the shell or 404.html that loaded this module. */
export async function main() {
  const root = new URL("..", import.meta.url).pathname;
  const result = await render(location.pathname, { root, fetch: fetch.bind(globalThis) });
  if (result.kind === "redirect") {
    location.replace(result.to + location.hash);
    return;
  }
  document.title = `${result.title} · Omnibus specs`;
  document.getElementById("side").innerHTML = result.nav;
  document.querySelector("article.prose").innerHTML = result.body;
  document.addEventListener("click", onClick);
  window.addEventListener("hashchange", () => reveal(location.hash));
  reveal(location.hash);
  // docs.js reads the contents bar and headings once, so it loads after they are drawn.
  const docs = document.createElement("script");
  docs.src = `${root}docs/docs.js`;
  document.body.append(docs);
}
