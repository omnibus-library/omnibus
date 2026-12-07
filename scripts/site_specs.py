#!/usr/bin/env python3
"""Publish the repo's OpenSpec documents into the marketing site as /specs.

The site renders `openspec/` in the browser (site/src/specs/), so publishing
copies the markdown beside the renderer, lists it in a manifest, and stamps a
titled page shell for every route on main.

    python3 scripts/site_specs.py build <out>   # copy openspec/, write the manifest and the page shells into <out>/specs/
    python3 scripts/site_specs.py check         # the same validation, writing nothing (CI)
"""

from __future__ import annotations

import argparse
import json
import re
import shutil
import sys
from pathlib import Path

import site_docs

REPO_ROOT = Path(__file__).resolve().parents[1]
RESERVED = "changes"
RESERVED_PREFIX = "pr-"


def check(openspec: Path) -> None:
    """Fail when a capability folder is named like a /specs route."""
    for folder in sorted((openspec / "specs").iterdir()):
        name = folder.name
        if folder.is_dir() and (name == RESERVED or name.startswith(RESERVED_PREFIX)):
            raise SystemExit(
                f"openspec/specs/{name}: capability name collides with the /specs/{name}/ route; rename the folder"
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
    for path in paths:
        match path.split("/")[1:]:
            case ["specs", capability, "spec.md"]:
                capabilities.add(capability)
            case ["changes", "archive", folder, _, *_]:
                archived.add(folder)
            case ["changes", folder, _, *_] if folder != "archive":
                changes.add(folder)
    pages = [("", "Specs", "tree/main/openspec")]
    pages += [(c, title(c), f"blob/main/openspec/specs/{c}/spec.md") for c in sorted(capabilities)]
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
    """Copy the manifest's files to <out>/specs/, write <out>/specs/manifest.json and a shell per main route."""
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


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    sub = parser.add_subparsers(dest="cmd", required=True)
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("--openspec", type=Path, default=REPO_ROOT / "openspec", help=argparse.SUPPRESS)
    bd = sub.add_parser("build", parents=[common], help="copy openspec/ and write the manifest into <out>/specs/")
    bd.add_argument("out", type=Path)
    sub.add_parser("check", parents=[common], help="validate capability names, writing nothing")
    args = parser.parse_args(argv)

    try:
        if args.cmd == "build":
            build(args.openspec, args.out)
        else:
            check(args.openspec)
    except SystemExit as e:
        print(e, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
