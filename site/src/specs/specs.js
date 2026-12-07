// Renders /specs in the browser from the markdown published beside it.
// `render` is pure of the DOM so `node --test` can drive it with a fake fetch; `main` is the only DOM code.
import { escapeHtml as esc, titleFromFolder } from "./parse.js";

const GITHUB = "https://github.com/omnibus-library/omnibus";
const OPENSPEC_TREE = `${GITHUB}/tree/main/openspec`;

/** @typedef {{ kind: 'home' } | { kind: 'capability', name: string } | { kind: 'change', name: string }
 *   | { kind: 'archived', name: string } | { kind: 'pr', pr: number, page: Route } | { kind: 'not-found' }} Route */
/** @typedef {{ kind: 'page', title: string, nav: string, body: string } | { kind: 'redirect', to: string }} View */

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

function page(title, body, nav = "") {
  return { kind: "page", title, nav, body };
}

function notFound(root) {
  const note = `<div class="callout note"><p>Nothing is at this path. <a href="${root}specs/">Back to Specs</a>.</p></div>`;
  return page("Not found", `<h1>Nothing here</h1>${note}`);
}

function unavailable() {
  const warn = `<div class="callout warn"><p>Could not load the specs. <a href="${OPENSPEC_TREE}">Read them on GitHub</a>.</p></div>`;
  return page("Specs", `<h1>Specs</h1>${warn}`);
}

async function getJson(fetch, url) {
  const res = await fetch(url);
  if (!res.ok) throw new Error(`${url}: ${res.status}`);
  return res.json();
}

async function draw(pathname, { root, fetch }) {
  const target = route(pathname, root);
  if (target.kind === "not-found" || target.kind === "pr") return notFound(root);
  const paths = await getJson(fetch, `${root}specs/manifest.json`);
  if (!Array.isArray(paths)) throw new Error("manifest.json is not a list");
  const found = groups(paths);
  const exists = {
    home: () => true,
    capability: () => found.capabilities.includes(target.name),
    change: () => found.changes.includes(target.name),
    archived: () => found.archive.includes(target.name),
  };
  if (!exists[target.kind]()) return notFound(root);
  const title = target.kind === "home" ? "Specs" : titleFromFolder(target.name);
  return page(title, `<h1>${esc(title)}</h1>`);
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

/** Draws the page for the current URL into the shell or 404.html that loaded this module. */
export async function main() {
  const root = new URL("..", import.meta.url).pathname;
  const view = await render(location.pathname, { root, fetch: fetch.bind(globalThis) });
  if (view.kind === "redirect") {
    location.replace(view.to + location.hash);
    return;
  }
  document.title = `${view.title} · Omnibus specs`;
  document.getElementById("side").innerHTML = view.nav;
  document.querySelector("article.prose").innerHTML = view.body;
  // docs.js reads the contents bar and headings once, so it loads after they are drawn.
  const docs = document.createElement("script");
  docs.src = `${root}docs/docs.js`;
  document.body.append(docs);
}
