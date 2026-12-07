#!/usr/bin/env python3
"""Publish the repo's OpenSpec documents into the marketing site as /specs.

The site renders `openspec/` in the browser (site/src/specs/), so publishing
copies the markdown beside the renderer and lists it in a manifest.

    python3 scripts/site_specs.py build <out>   # copy openspec/ and write the manifest into <out>/specs/
    python3 scripts/site_specs.py check         # the same validation, writing nothing (CI)
"""

from __future__ import annotations

import argparse
import json
import shutil
import sys
from pathlib import Path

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


def build(openspec: Path, out: Path) -> None:
    """Copy the manifest's files to <out>/specs/ and write <out>/specs/manifest.json."""
    check(openspec)
    paths = manifest_paths(openspec)
    specs = out / "specs"
    for path in paths:
        dest = specs / path
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(openspec / path.removeprefix("openspec/"), dest)
    (specs / "manifest.json").write_text(json.dumps(paths, indent=2) + "\n")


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
