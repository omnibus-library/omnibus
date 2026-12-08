#!/usr/bin/env python3
"""Stamp and check the docs pages of the marketing site (site/src/docs/).

Every docs page shares one chrome: the <head> links, the header, the contents
bar, the breadcrumb, the previous/next pager and the footer. The site has no
build step, so that chrome is written into each page between
`<!-- docs:NAME -->` markers, from the page order in site/docs-nav.json. Edit
the JSON (or this file's templates), then stamp; never hand-edit inside the
markers.

    python3 scripts/site_docs.py stamp                   # rewrite every page's chrome
    python3 scripts/site_docs.py stamp --create-missing  # and stub a page the nav names but disk lacks
    python3 scripts/site_docs.py check                   # stale chrome, orphans, broken links (CI)
"""

from __future__ import annotations

import argparse
import html
import json
import re
import sys
from dataclasses import dataclass
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import urlsplit

REPO = "https://github.com/omnibus-library/omnibus"
DISCORD = "https://discord.gg/hb6Q3hWuq"
BLOCKS = ("head", "header", "nav", "crumbs", "pager", "foot")


@dataclass(frozen=True)
class Page:
    file: str
    title: str
    group: str


def load_nav(site: Path) -> tuple[list[tuple[str, list[Page]]], list[Page]]:
    """The nav's groups in order, and every page flattened in reading order."""
    data = json.loads((site / "docs-nav.json").read_text())
    groups = []
    for g in data["groups"]:
        pages = [Page(p["file"], p["title"], g["title"]) for p in g["pages"]]
        groups.append((g["title"], pages))
    flat = [p for _, pages in groups for p in pages]
    seen: set[str] = set()
    for p in flat:
        if p.file in seen:
            raise SystemExit(f"docs-nav.json lists {p.file} twice")
        seen.add(p.file)
    return groups, flat


def esc(text: str) -> str:
    return html.escape(text, quote=True)


def href(file: str) -> str:
    """A link to a docs page, the docs home as its folder so the URL stays clean."""
    return "./" if file == "index.html" else file


def render_head(title: str, root: str = "../", docs: str = "") -> str:
    """The <head> for a page; `root` and `docs` are link prefixes to the site root and docs folder, `title` the whole <title>."""
    return "\n".join([
        f"<title>{esc(title)}</title>",
        '<meta name="viewport" content="width=device-width,initial-scale=1">',
        f'<meta property="og:title" content="{esc(title)}">',
        '<meta property="og:type" content="article">',
        '<meta name="theme-color" content="#0d0a08" media="(prefers-color-scheme: dark)">',
        '<meta name="theme-color" content="#faf6f0" media="(prefers-color-scheme: light)">',
        f'<link rel="icon" href="{root}assets/omnibus-stoat.png">',
        f'<link rel="preload" as="font" type="font/woff2" href="{root}assets/fonts/InstrumentSans-Regular.woff2" crossorigin>',
        f'<link rel="stylesheet" href="{docs}docs.css">',
        "<script>document.documentElement.classList.add('js')</script>",
    ])


MENU_ICON = (
    '<svg viewBox="0 0 16 16" aria-hidden="true" fill="none" stroke="currentColor" '
    'stroke-width="1.6" stroke-linecap="round"><path d="M2.5 4h11M2.5 8h11M2.5 12h11"/></svg>'
)


def render_header(root: str = "../", docs: str = "", section: tuple[str, str] = ("Docs", "./")) -> str:
    """The top bar for a page; `root` and `docs` are link prefixes, `section` the label and link beside the brand."""
    return "\n".join([
        '<header class="top">',
        f'  <button class="menu-btn" type="button" aria-controls="side" aria-expanded="false" aria-label="Contents">{MENU_ICON}<span class="menu-label">Contents</span></button>',
        f'  <a class="brand" href="{root}index.html" aria-label="Omnibus home"><img src="{root}assets/omnibus-stoat.png" alt="" width="26" height="26"><span>Omnibus</span></a>',
        f'  <a class="brand-docs" href="{section[1]}">{esc(section[0])}</a>',
        '  <nav class="top-nav" aria-label="Site">',
        f'    <a class="wide" href="{root}index.html#journey">Features</a>',
        f'    <a class="wide" href="{REPO}">GitHub</a>',
        f'    <a class="wide" href="{DISCORD}">Discord</a>',
        f'    <a class="btn" href="{docs}install.html">Deploy</a>',
        "  </nav>",
        "</header>",
    ])


def render_nav(groups: list[tuple[str, list[Page]]], current: Page) -> str:
    out = [
        '<nav class="side" id="side" aria-label="Documentation">',
        '  <input class="side-filter" type="search" placeholder="Filter pages" aria-label="Filter pages">',
    ]
    for title, pages in groups:
        out.append(f'  <div class="side-group"><p class="side-h">{esc(title)}</p><ul>')
        for p in pages:
            mark = ' aria-current="page"' if p == current else ""
            out.append(f'    <li><a href="{href(p.file)}"{mark}>{esc(p.title)}</a></li>')
        out.append("  </ul></div>")
    out += [
        '  <div class="side-foot">',
        f'    <a href="{REPO}/releases">Release notes</a>',
        f'    <a href="{REPO}/issues">Issues on GitHub</a>',
        f'    <a href="{DISCORD}">Ask on Discord</a>',
        "  </div>",
        "</nav>",
    ]
    return "\n".join(out)


def render_crumbs(page: Page) -> str:
    return f'<p class="crumbs"><a href="./">Docs</a> › {esc(page.group)}</p>'


def render_pager(flat: list[Page], page: Page) -> str:
    i = flat.index(page)
    out = ['<nav class="pager" aria-label="Previous and next page">']
    if i > 0:
        p = flat[i - 1]
        out.append(f'  <a class="prev" href="{href(p.file)}"><small>Previous</small><span>{esc(p.title)}</span></a>')
    if i < len(flat) - 1:
        n = flat[i + 1]
        out.append(f'  <a class="next" href="{href(n.file)}"><small>Next</small><span>{esc(n.title)}</span></a>')
    out.append("</nav>")
    return "\n".join(out)


def render_foot(page: Page) -> str:
    return "\n".join([
        '<footer class="doc-foot">',
        f'  <a href="{REPO}/edit/main/site/src/docs/{page.file}">Edit this page on GitHub</a>',
        f'  <a href="{DISCORD}">Ask on Discord</a>',
        '  <p class="fine">Omnibus is free and MIT licensed.</p>',
        "</footer>",
    ])


def render_blocks(groups, flat, page: Page) -> dict[str, str]:
    return {
        "head": render_head(f"{page.title} · Omnibus docs"),
        "header": render_header(),
        "nav": render_nav(groups, page),
        "crumbs": render_crumbs(page),
        "pager": render_pager(flat, page),
        "foot": render_foot(page),
    }


def block_re(name: str) -> re.Pattern[str]:
    return re.compile(rf"(<!-- docs:{name} -->\n?)(.*?)(\n?<!-- /docs:{name} -->)", re.S)


def stamp_text(text: str, blocks: dict[str, str], where: str) -> str:
    """The page with each marked block's inside replaced by its render."""
    for name, body in blocks.items():
        pattern = block_re(name)
        if not pattern.search(text):
            raise SystemExit(f"{where}: missing <!-- docs:{name} --> … <!-- /docs:{name} --> markers")
        text = pattern.sub(lambda m: f"<!-- docs:{name} -->\n{body}\n<!-- /docs:{name} -->", text, count=1)
    return text


STUB = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<!-- docs:head -->
<!-- /docs:head -->
<meta name="description" content="{title} in Omnibus.">
</head>
<body>
<a class="skip" href="#content">Skip to content</a>
<!-- docs:header -->
<!-- /docs:header -->
<div class="docs">
<!-- docs:nav -->
<!-- /docs:nav -->
<main class="doc" id="content">
<article class="prose">
<!-- docs:crumbs -->
<!-- /docs:crumbs -->
<h1>{title}</h1>
<p class="lede">This page is being written.</p>
</article>
<!-- docs:pager -->
<!-- /docs:pager -->
<!-- docs:foot -->
<!-- /docs:foot -->
</main>
</div>
<script src="docs.js" defer></script>
</body>
</html>
"""


def stamp(site: Path, create_missing: bool = False, only: list[str] | None = None) -> list[Path]:
    """Rewrite every nav page's chrome, or just `only`'s; returns the files that changed."""
    groups, flat = load_nav(site)
    docs = site / "src" / "docs"
    changed = []
    for page in flat:
        if only and page.file not in only:
            continue
        path = docs / page.file
        if not path.exists():
            if not create_missing:
                raise SystemExit(f"{path}: listed in docs-nav.json but missing (pass --create-missing)")
            path.write_text(STUB.format(title=esc(page.title)))
        before = path.read_text()
        after = stamp_text(before, render_blocks(groups, flat, page), str(path))
        if after != before:
            path.write_text(after)
            changed.append(path)
    return changed


class _Scan(HTMLParser):
    """Collects a page's ids, its outgoing links, and its article headings."""

    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.ids: list[str] = []
        self.links: list[str] = []
        self.h1 = 0
        self.description = None
        self.bare_h2: list[str] = []
        self._in_h2 = False
        self._h2_text = ""

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if a.get("id"):
            self.ids.append(a["id"])
        for key in ("href", "src"):
            if a.get(key):
                self.links.append(a[key])
        if tag == "h1":
            self.h1 += 1
        if tag == "h2" and "id" not in a and "class" not in a:
            self._in_h2, self._h2_text = True, ""
        if tag == "meta" and a.get("name") == "description":
            self.description = a.get("content") or ""

    def handle_data(self, data):
        if self._in_h2:
            self._h2_text += data

    def handle_endtag(self, tag):
        if tag == "h2" and self._in_h2:
            self.bare_h2.append(self._h2_text.strip())
            self._in_h2 = False


def scan(path: Path) -> _Scan:
    s = _Scan()
    s.feed(path.read_text())
    return s


def check(site: Path) -> list[str]:
    """Every problem with the docs pages, as one line each; empty when clean."""
    groups, flat = load_nav(site)
    src = site / "src"
    docs = src / "docs"
    problems: list[str] = []

    listed = {p.file for p in flat}
    for path in sorted(docs.glob("*.html")):
        if path.name not in listed:
            problems.append(f"{path.relative_to(site)}: not listed in docs-nav.json")

    pages = []
    for page in flat:
        path = docs / page.file
        if not path.exists():
            problems.append(f"{path.relative_to(site)}: listed in docs-nav.json but missing")
            continue
        pages.append(path)
        text = path.read_text()
        try:
            want = stamp_text(text, render_blocks(groups, flat, page), str(path))
        except SystemExit as e:
            problems.append(str(e))
            continue
        if want != text:
            problems.append(f"{path.relative_to(site)}: chrome is stale (run `python3 scripts/site_docs.py stamp`)")

    scans: dict[Path, _Scan] = {}

    def scanned(p: Path) -> _Scan:
        if p not in scans:
            scans[p] = scan(p)
        return scans[p]

    for path in pages + [src / "index.html"]:
        s = scanned(path)
        rel = path.relative_to(site)
        if path.parent == docs:
            if s.h1 != 1:
                problems.append(f"{rel}: has {s.h1} <h1> elements, wants 1")
            if not s.description:
                problems.append(f"{rel}: empty <meta name=\"description\">")
            for text in s.bare_h2:
                problems.append(f"{rel}: <h2> “{text}” has no id")
        dupes = {i for i in s.ids if s.ids.count(i) > 1}
        for d in sorted(dupes):
            problems.append(f"{rel}: id “{d}” is used more than once")
        for link in s.links:
            problems.extend(_check_link(site, src, path, link, scanned))
    return problems


def _check_link(site: Path, src: Path, page: Path, link: str, scanned) -> list[str]:
    parts = urlsplit(link)
    if parts.scheme or link.startswith("//"):
        return []
    rel = page.relative_to(site)
    target = (page.parent / parts.path).resolve() if parts.path else page.resolve()
    if not target.is_relative_to(src.resolve()):
        return [f"{rel}: link {link} leaves site/src"]
    if target.is_dir():
        target = target / "index.html"
    if not target.exists():
        return [f"{rel}: link {link} points at a missing file"]
    if parts.fragment and target.suffix == ".html":
        if parts.fragment not in scanned(target).ids:
            return [f"{rel}: link {link} names an id the page does not have"]
    return []


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    sub = parser.add_subparsers(dest="cmd", required=True)
    st = sub.add_parser("stamp", help="rewrite every docs page's chrome")
    st.add_argument("--create-missing", action="store_true", help="stub a page the nav names but disk lacks")
    st.add_argument("--only", action="append", metavar="FILE", help="just this page (repeatable)")
    ck = sub.add_parser("check", help="report stale chrome, orphan pages and broken links")
    ck.add_argument("--only", action="append", metavar="FILE", help="report just this page's problems (repeatable)")
    parser.add_argument("--site", type=Path, default=Path(__file__).resolve().parents[1] / "site",
                        help=argparse.SUPPRESS)
    args = parser.parse_args(argv)

    if args.cmd == "stamp":
        changed = stamp(args.site, args.create_missing, args.only)
        for path in changed:
            print(f"stamped {path.relative_to(args.site.parent)}")
        if not changed:
            print("docs chrome already current")
        return 0

    problems = check(args.site)
    if args.only:
        mine = tuple(f"src/docs/{f}:" for f in args.only)
        problems = [p for p in problems if p.startswith(mine)]
    for line in problems:
        print(line, file=sys.stderr)
    if problems:
        print(f"{len(problems)} problem(s) in site/src/docs", file=sys.stderr)
        return 1
    print("docs pages OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
