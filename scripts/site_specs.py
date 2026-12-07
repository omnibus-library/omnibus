#!/usr/bin/env python3
"""Publish the repo's OpenSpec documents into the marketing site as /specs.

The site renders `openspec/` in the browser (site/src/specs/), so publishing
copies the markdown beside the renderer, lists it in a manifest, and stamps a
titled page shell for every route on main.

    python3 scripts/site_specs.py build <out>   # copy openspec/, write the manifest and the page shells into <out>/specs/
    python3 scripts/site_specs.py check         # the same validation, writing nothing (CI)
    python3 scripts/site_specs.py preview       # build the site into a temp dir and serve it, as GitHub Pages would
    git diff --name-only | python3 scripts/site_specs.py comment <pr>   # the PR comment body for the changed paths
"""

from __future__ import annotations

import argparse
import functools
import json
import re
import shutil
import signal
import sys
import tempfile
from http import HTTPStatus
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import quote

import site_docs

REPO_ROOT = Path(__file__).resolve().parents[1]
SITE_SRC = REPO_ROOT / "site" / "src"
SITE_URL = "https://omnibus-library.github.io/omnibus"
PAGES_PREFIX = "/omnibus"
RESERVED = "changes"
RESERVED_PREFIX = "pr-"
CAPABILITY_FOLDERS = ("specs/*", "changes/*/specs/*", "changes/archive/*/specs/*")


def check(openspec: Path) -> None:
    """Fail when `openspec` is no folder, or a capability folder in it or in a change's deltas is named like a /specs route."""
    if not openspec.is_dir():
        raise SystemExit(f"{openspec}: no such openspec folder; check --openspec")
    for pattern in CAPABILITY_FOLDERS:
        for folder in sorted(openspec.glob(pattern)):
            name = folder.name
            if folder.is_dir() and (name == RESERVED or name.startswith(RESERVED_PREFIX)):
                raise SystemExit(
                    f"openspec/{folder.relative_to(openspec).as_posix()}: "
                    f"capability name collides with the /specs/{name}/ route; rename the folder"
                )


def manifest_paths(openspec: Path) -> list[str]:
    """Every file the site renders, repo-relative and sorted: all but config.yaml and .gitkeep."""
    files = (p for p in openspec.rglob("*") if p.is_file() and p.name != ".gitkeep")
    paths = (f"openspec/{p.relative_to(openspec).as_posix()}" for p in files)
    return sorted(p for p in paths if p != "openspec/config.yaml")


def title(folder: str) -> str:
    """A page title from a folder name: no date prefix, spaces for hyphens, first letter capitalised."""
    name = re.sub(r"^[0-9]{4}-[0-9]{2}-[0-9]{2}-", "", folder).replace("-", " ")
    return name[:1].upper() + name[1:]


def main_pages(paths: list[str]) -> list[tuple[str, str, str]]:
    """(folder under specs/, title, GitHub path of its source) for the home page and every route on main."""
    changes: set[str] = set()
    archived: set[str] = set()
    capabilities: set[str] = set()
    proposed: dict[str, str] = {}  # capability -> its first proposing change, as paths arrive sorted
    for path in paths:
        match path.split("/")[1:]:
            case ["specs", capability, "spec.md"]:
                capabilities.add(capability)
            case ["changes", "archive", folder, _, *_]:
                archived.add(folder)
            case ["changes", folder, "specs", capability, "spec.md"] if folder != "archive":
                changes.add(folder)
                proposed.setdefault(capability, folder)
            case ["changes", folder, _, *_] if folder != "archive":
                changes.add(folder)
    pages = [("", "Specs", "tree/main/openspec")]
    pages += [(c, title(c), f"blob/main/openspec/specs/{c}/spec.md") for c in sorted(capabilities)]
    # A capability with no spec yet still has a page, linking the first change that proposes it.
    for capability, folder in sorted(proposed.items()):
        if capability not in capabilities:
            pages.append((capability, title(capability), f"blob/main/openspec/changes/{folder}/specs/{capability}/spec.md"))
    pages += [(f"changes/{c}", title(c), f"tree/main/openspec/changes/{c}") for c in sorted(changes)]
    pages += [(f"changes/archive/{d}", title(d), f"tree/main/openspec/changes/archive/{d}") for d in sorted(archived)]
    return pages


SHELL = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
{head}
<link rel="stylesheet" href="{root}specs/specs.css">
</head>
<body>
<a class="skip" href="#content">Skip to content</a>
{header}
<div class="docs"><nav class="side" id="side" aria-label="Specs"></nav><main class="doc" id="content"><article class="prose"><h1>{title}</h1><noscript>{noscript}</noscript></article></main></div>
<script type="module">import {{ main }} from "{root}specs/specs.js"; main();</script>
</body>
</html>
"""


def shell(page_title: str, source: str, depth: int) -> str:
    """A page shell `depth` folders below the site root: the docs chrome, a heading, and the renderer's script."""
    root = "../" * depth
    link = f"{site_docs.REPO}/{source}"
    return SHELL.format(
        head=site_docs.render_head(f"{page_title} · Omnibus specs", root, f"{root}docs/"),
        header=site_docs.render_header(root, f"{root}docs/", ("Specs", f"{root}specs/")),
        root=root,
        title=site_docs.esc(page_title),
        noscript=f'Specs need JavaScript. <a href="{site_docs.esc(link)}">Read the source on GitHub</a>.',
    )


def build(openspec: Path, out: Path) -> None:
    """Copy the manifest's files to <out>/specs/, write <out>/specs/manifest.json, a shell per main route, and stamp <out>/404.html."""
    check(openspec)
    paths = manifest_paths(openspec)
    specs = out / "specs"
    for path in paths:
        dest = specs / path
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(openspec / path.removeprefix("openspec/"), dest)
    (specs / "manifest.json").write_text(json.dumps(paths, indent=2) + "\n")
    for folder, page_title, source in main_pages(paths):
        dest = specs / folder / "index.html"
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_text(shell(page_title, source, len(dest.parent.relative_to(out).parts)))
    stamp_not_found_page(out / "404.html")


def stamp_not_found_page(page: Path) -> None:
    """Fill the docs chrome of the site's 404.html, if it has one; its links resolve against the <base> it sets at the site root."""
    if not page.exists():
        return
    blocks = {
        "head": site_docs.render_head("Page not found · Omnibus", "", "docs/"),
        "header": site_docs.render_header("", "docs/", ("Specs", "specs/")),
    }
    page.write_text(site_docs.stamp_text(page.read_text(), blocks, str(page)))


def touched(paths: list[str]) -> tuple[set[str], set[str], set[str]]:
    """The changes, archived changes and capabilities a list of changed paths touches (the same rule as the renderer's)."""
    changes: set[str] = set()
    archived: set[str] = set()
    capabilities: set[str] = set()
    for path in paths:
        if path.endswith("/.gitkeep"):
            continue
        match path.split("/"):
            case ["openspec", "specs", capability, _, *_]:
                capabilities.add(capability)
            case ["openspec", "changes", "archive", folder, _, *_]:
                archived.add(folder)
            case ["openspec", "changes", folder, "specs", capability, _, *_] if folder != "archive":
                changes.add(folder)
                capabilities.add(capability)
            case ["openspec", "changes", folder, _, *_] if folder != "archive":
                changes.add(folder)
    return changes, archived, capabilities


def comment(pr: int, paths: list[str]) -> str:
    """The sticky PR comment linking the preview pages of everything the changed `paths` touch; empty when no spec."""
    changes, archived, capabilities = touched(paths)
    if not (changes or archived or capabilities):
        return ""
    base = f"{SITE_URL}/specs/pr-{pr}/"
    links = [f"- [Everything this PR changes]({base})"]
    links += [f"- Change: [{title(c)}]({base}changes/{quote(c, safe='')}/)" for c in sorted(changes)]
    links += [f"- Archived change: [{title(d)}]({base}changes/archive/{quote(d, safe='')}/)" for d in sorted(archived)]
    links += [f"- Capability: [{title(c)}]({base}{quote(c, safe='')}/)" for c in sorted(capabilities)]
    intro = "This PR's spec changes, rendered over `main`. Updated on every push."
    return "\n".join(["### Spec preview", "", intro, "", *links, ""])


class PagesHandler(SimpleHTTPRequestHandler):
    """Serves a folder the way GitHub Pages does: a miss answers 404 with the root 404.html, a folder needs an index."""

    def translate_path(self, path: str) -> str:
        if path == PAGES_PREFIX or path.startswith(f"{PAGES_PREFIX}/"):
            path = path.removeprefix(PAGES_PREFIX) or "/"
        return super().translate_path(path)

    def list_directory(self, path):
        self.send_error(HTTPStatus.NOT_FOUND, "File not found")

    def send_error(self, code, message=None, explain=None):
        page = Path(self.directory) / "404.html"
        if code != HTTPStatus.NOT_FOUND or not page.is_file():
            return super().send_error(code, message, explain)
        body = page.read_bytes()
        self.send_response(code)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def log_message(self, format, *args):
        pass


def make_server(directory: Path, port: int) -> ThreadingHTTPServer:
    """A loopback server for `directory`, also mounted under /omnibus/ like the project site; port 0 picks a free one."""
    return ThreadingHTTPServer(("127.0.0.1", port), functools.partial(PagesHandler, directory=str(directory)))


def preview(openspec: Path, port: int) -> None:
    """Build the site into a temp dir, print its URLs, and serve it until interrupted."""
    signal.signal(signal.SIGTERM, signal.default_int_handler)  # so a killed preview still removes its temp dir
    with tempfile.TemporaryDirectory() as tmp:
        site = Path(tmp)
        shutil.copytree(SITE_SRC, site, dirs_exist_ok=True)
        build(openspec, site)
        with make_server(site, port) as server:
            bound = server.server_address[1]
            print(f"site preview: http://127.0.0.1:{bound}/specs/", flush=True)
            print(f"also under:   http://127.0.0.1:{bound}{PAGES_PREFIX}/specs/", flush=True)
            try:
                server.serve_forever()
            except KeyboardInterrupt:
                pass


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    sub = parser.add_subparsers(dest="cmd", required=True)
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("--openspec", type=Path, default=REPO_ROOT / "openspec", help=argparse.SUPPRESS)
    bd = sub.add_parser("build", parents=[common], help="copy openspec/ and write the manifest into <out>/specs/")
    bd.add_argument("out", type=Path)
    sub.add_parser("check", parents=[common], help="validate capability names, writing nothing")
    cm = sub.add_parser("comment", help="print the PR comment for the changed paths read from stdin; nothing if no spec changed")
    cm.add_argument("pr", type=int)
    pv = sub.add_parser("preview", parents=[common], help="build into a temp dir and serve it locally")
    pv.add_argument("--port", type=int, default=0, help="port to listen on (default: any free one)")
    args = parser.parse_args(argv)

    if args.cmd == "comment":
        print(comment(args.pr, sys.stdin.read().splitlines()), end="")
        return 0

    try:
        if args.cmd == "build":
            build(args.openspec, args.out)
        elif args.cmd == "preview":
            preview(args.openspec, args.port)
        else:
            check(args.openspec)
    except SystemExit as e:
        print(e, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
