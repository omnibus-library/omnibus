// Turns OpenSpec markdown into structure and safe HTML for the /specs renderer.
// Pure: no DOM and no network, so `node --test` runs it directly.
import { Marked, Renderer } from "./vendor/marked.esm.js";

/** @typedef {{ keyword: string, text: string }} Step   keyword as written: WHEN | THEN | AND | GIVEN … */
/** @typedef {{ name: string, steps: Step[], prose: string }} Scenario */
/** @typedef {{ name: string, anchor: string, body: string, scenarios: Scenario[], reason: string | null, migration: string | null }} Requirement */
/** @typedef {{ kind: 'ADDED' | 'MODIFIED' | 'REMOVED' | 'RENAMED' | null, heading: string, intro: string, requirements: Requirement[], renames: { from: string, to: string }[] }} Section */
/** @typedef {{ purpose: string, sections: Section[] }} Spec */

const SECTION = /^## (.*?)\s*$/;
const REQUIREMENT = /^### Requirement:[ \t]*(.*?)\s*$/;
const SCENARIO = /^#### Scenario:[ \t]*(.*?)\s*$/;
const FENCE = /^\s{0,3}(```|~~~)/;
const STEP = /^\s*[-*]\s+\*\*([A-Z]+)\*\*:?\s*(.*)$/;
const REMOVAL_LABEL = /^\*\*(Reason|Migration)(?:\*\*:|:\*\*)[ \t]*/gm;
const RENAME_FROM = /^\s*[-*]\s+FROM:\s*`?(?:### Requirement:)?\s*(.*?)`?\s*$/;
const RENAME_TO = /^\s*[-*]\s+TO:\s*`?(?:### Requirement:)?\s*(.*?)`?\s*$/;
const KINDS = ["ADDED", "MODIFIED", "REMOVED", "RENAMED"];
const ESCAPED_COMMENT = /&lt;!--[\s\S]*?--&gt;/g;
const SAFE_SCHEMES = new Set(["http:", "https:", "mailto:"]);

/** Escapes text for an HTML text node or a double-quoted attribute. */
export function escapeHtml(text) {
  return text.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;").replace(/'/g, "&#39;");
}

/** Whether `href` is an absolute web or mail link, or a #fragment: a relative one would resolve against the wrong page. */
function isSafeHref(href) {
  if (href.startsWith("#")) return true;
  try {
    return SAFE_SCHEMES.has(new URL(href).protocol);
  } catch {
    return false;
  }
}

/** A link around `inner` (already HTML) when `href` is safe, else just `inner`. The href is escaped for the attribute here, not by marked. */
function linkHtml(href, title, inner) {
  if (!isSafeHref(href)) return inner;
  return `<a href="${escapeHtml(href)}"${title ? ` title="${escapeHtml(title)}"` : ""}>${inner}</a>`;
}

let insideLink = false;

const marked = new Marked({
  renderer: {
    html({ text, block }) {
      // Escape first, then drop escaped comments, so no unescaped remainder of `text` can reach the page.
      const shown = escapeHtml(text).replace(ESCAPED_COMMENT, "");
      if (!block) return shown;
      return shown.trim() ? `<p>${shown.trim()}</p>\n` : "";
    },
    // The default link renderer leaves entities in href unescaped, so `java&#115;cript:` would reach the browser decoded.
    link({ href, title, tokens }) {
      insideLink = true;
      try {
        return linkHtml(href, title, this.parser.parseInline(tokens));
      } finally {
        insideLink = false;
      }
    },
    // Nothing loads from a third party on view: an image becomes a link to it, or plain text inside a link.
    image({ href, title, text }) {
      const label = escapeHtml(text || href);
      return insideLink ? label : linkHtml(href, title, label);
    },
    table(token) {
      return `<div class="table-wrap">${Renderer.prototype.table.call(this, token)}</div>`;
    },
  },
});

/** Renders markdown to HTML with raw HTML shown as text (comments dropped), images as links, and only absolute web and mail links kept. */
export function markdown(text) {
  return marked.parse(text, { async: false });
}

/** A page title from a folder name: no leading date, spaces for hyphens, first letter capitalised. */
export function titleFromFolder(name) {
  const words = name.replace(/^\d{4}-\d{2}-\d{2}-/, "").replaceAll("-", " ");
  return words.charAt(0).toUpperCase() + words.slice(1);
}

/** The anchor for a requirement name: lowercase, each run of non-letters and non-digits one hyphen. */
export function anchor(name) {
  return name
    .toLowerCase()
    .replace(/[^\p{L}\p{N}]+/gu, "-")
    .replace(/^-+|-+$/g, "");
}

/** Splits `lines` at each line matching `heading` (outside code fences): the lines before the first, then a group per heading. */
function groups(lines, heading) {
  const before = [];
  const items = [];
  let fenced = false;
  for (const line of lines) {
    if (FENCE.test(line)) fenced = !fenced;
    const match = fenced ? null : heading.exec(line);
    if (match) items.push({ name: match[1], lines: [] });
    else (items.at(-1)?.lines ?? before).push(line);
  }
  return { before, items };
}

/** Splits a REMOVED requirement's text into what precedes the Reason and Migration labels and each label's text. */
function splitRemoval(body) {
  const fields = { Reason: null, Migration: null };
  const labels = [...body.matchAll(REMOVAL_LABEL)];
  labels.forEach((label, i) => {
    const end = labels[i + 1]?.index ?? body.length;
    fields[label[1]] = body.slice(label.index + label[0].length, end).trim();
  });
  return { body: body.slice(0, labels[0]?.index ?? body.length).trim(), reason: fields.Reason, migration: fields.Migration };
}

function parseScenario({ name, lines }) {
  const steps = [];
  const prose = [];
  for (const line of lines) {
    const step = STEP.exec(line);
    if (step) steps.push({ keyword: step[1], text: step[2] });
    else if (!line.trim()) {
      if (prose.length) prose.push(line);
    } else if (steps.length && !prose.length && /^\s/.test(line)) steps.at(-1).text += `\n${line.trim()}`;
    else prose.push(line);
  }
  return { name, steps, prose: prose.join("\n").trim() };
}

function parseRequirement(kind, { name, lines }) {
  const { before, items } = groups(lines, SCENARIO);
  const text = before.join("\n").trim();
  const removal = kind === "REMOVED" ? splitRemoval(text) : { body: text, reason: null, migration: null };
  return { name, anchor: anchor(name), scenarios: items.map(parseScenario), ...removal };
}

/** The old and new names in a RENAMED section's FROM/TO bullets, and the lines that were not part of a pair. */
function parseRenames(lines) {
  const renames = [];
  const rest = [];
  let from = null;
  for (const line of lines) {
    const start = RENAME_FROM.exec(line);
    const end = RENAME_TO.exec(line);
    if (start) from = start[1];
    else if (end && from !== null) {
      renames.push({ from, to: end[1] });
      from = null;
    } else rest.push(line);
  }
  return { renames, rest };
}

/** The delta kind a `## ` heading names, or null for any other section. */
function kindOf(heading) {
  return KINDS.find((kind) => heading === `${kind} Requirements`) ?? null;
}

function hasRequirements(lines) {
  return groups(lines, REQUIREMENT).items.length > 0;
}

/** Whether a `## ` section is a spec delta: it holds a requirement, or a RENAMED section with a FROM/TO pair. */
function isDelta({ name, lines }) {
  return hasRequirements(lines) || (kindOf(name) === "RENAMED" && parseRenames(lines).renames.length > 0);
}

function parseSection({ name, lines }) {
  const kind = kindOf(name);
  const { before, items } = groups(lines, REQUIREMENT);
  const { renames, rest } = kind === "RENAMED" ? parseRenames(before) : { renames: [], rest: before };
  return {
    kind,
    heading: name,
    intro: rest.join("\n").trim(),
    requirements: items.map((item) => parseRequirement(kind, item)),
    renames,
  };
}

/**
 * Splits an OpenSpec file into its purpose and delta sections.
 * Returns null when no section holds a requirement or a rename, or a requirement sits outside any section,
 * so the caller renders it as plain markdown.
 * @returns {Spec | null}
 */
export function parseSpec(text) {
  const lines = text.replace(/\r\n?/g, "\n").split("\n");
  const { before, items } = groups(lines, SECTION);
  if (hasRequirements(before)) return null;
  if (!items.some(isDelta)) return null;
  const purpose = items.find((item) => item.name === "Purpose");
  return {
    purpose: purpose ? purpose.lines.join("\n").trim() : "",
    sections: items.filter((item) => item.name !== "Purpose").map(parseSection),
  };
}
