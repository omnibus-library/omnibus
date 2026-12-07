#!/usr/bin/env python3
"""Tests for scripts/site_specs.py, which publishes the repo's OpenSpec
documents into the marketing site as /specs.

    python3 scripts/tests/site-specs.test.py
"""

from __future__ import annotations

import io
import json
import shutil
import sys
import tempfile
import unittest
from contextlib import redirect_stderr
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS))

import site_specs  # noqa: E402

FIXTURES = Path(__file__).resolve().parent / "fixtures" / "openspec"

MANIFEST = [
    "openspec/changes/archive/2026-12-02-add-stats-page-spec/.openspec.yaml",
    "openspec/changes/archive/2026-12-02-add-stats-page-spec/design.md",
    "openspec/changes/archive/2026-12-02-add-stats-page-spec/proposal.md",
    "openspec/changes/archive/2026-12-02-add-stats-page-spec/specs/reading-activity/spec.md",
    "openspec/changes/archive/2026-12-02-add-stats-page-spec/specs/stats-page/spec.md",
    "openspec/changes/archive/2026-12-02-add-stats-page-spec/tasks.md",
    "openspec/changes/define-stats-page-layout/.openspec.yaml",
    "openspec/changes/define-stats-page-layout/design.md",
    "openspec/changes/define-stats-page-layout/proposal.md",
    "openspec/changes/define-stats-page-layout/specs/reading-activity/spec.md",
    "openspec/changes/define-stats-page-layout/specs/stats-page/spec.md",
    "openspec/changes/define-stats-page-layout/tasks.md",
    "openspec/changes/favorite-shelves/.openspec.yaml",
    "openspec/changes/favorite-shelves/design.md",
    "openspec/changes/favorite-shelves/proposal.md",
    "openspec/changes/favorite-shelves/specs/shelf-favorites/spec.md",
    "openspec/changes/favorite-shelves/tasks.md",
    "openspec/specs/reading-activity/spec.md",
]


class Scratch(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.out = self.root / "out"

    def tearDown(self):
        self.tmp.cleanup()

    def openspec_with_capability(self, name: str) -> Path:
        """A copy of the fixtures with one more capability folder."""
        copy = self.root / "openspec"
        shutil.copytree(FIXTURES, copy)
        (copy / "specs" / name).mkdir()
        (copy / "specs" / name / "spec.md").write_text("## Purpose\n\nx\n")
        return copy


class BuildTests(Scratch):
    def test_build_writes_sorted_manifest_without_config_or_gitkeep(self):
        site_specs.build(FIXTURES, self.out)
        manifest = json.loads((self.out / "specs" / "manifest.json").read_text())
        self.assertEqual(manifest, MANIFEST)
        for path in manifest:
            self.assertTrue((self.out / "specs" / path).is_file(), path)


class ShellTests(Scratch):
    def shell(self, rel: str) -> str:
        return (self.out / "specs" / rel / "index.html").read_text()

    def test_title_drops_date_prefix_and_capitalises_only_the_first_letter(self):
        self.assertEqual(site_specs.title("2026-12-02-add-stats-page-spec"), "Add stats page spec")
        self.assertEqual(site_specs.title("reading-ACTIVITY"), "Reading ACTIVITY")

    def test_build_stamps_shell_per_route_with_folder_title(self):
        site_specs.build(FIXTURES, self.out)
        for rel, title in [
            ("", "Specs"),
            ("changes/favorite-shelves", "Favorite shelves"),
            ("changes/define-stats-page-layout", "Define stats page layout"),
            ("reading-activity", "Reading activity"),
        ]:
            text = self.shell(rel)
            self.assertIn(f"<title>{title} · Omnibus specs</title>", text, rel)
            self.assertIn(f"<h1>{title}</h1>", text, rel)

    def test_archived_title_drops_date_prefix(self):
        site_specs.build(FIXTURES, self.out)
        text = self.shell("changes/archive/2026-12-02-add-stats-page-spec")
        self.assertIn("<title>Add stats page spec · Omnibus specs</title>", text)
        self.assertIn("<h1>Add stats page spec</h1>", text)

    def test_shell_links_chrome_and_renderer_relative_to_its_depth(self):
        site_specs.build(FIXTURES, self.out)
        text = self.shell("changes/favorite-shelves")
        for want in (
            '<html lang="en">',
            'href="../../../assets/omnibus-stoat.png"',
            'href="../../../docs/docs.css"',
            '<link rel="stylesheet" href="../../../specs/specs.css">',
            '<a class="brand-docs" href="../../../specs/">Specs</a>',
            'href="../../../docs/install.html"',
            '<nav class="side" id="side" aria-label="Specs"></nav>',
            '<script type="module">import { main } from "../../../specs/specs.js"; main();</script>',
        ):
            self.assertIn(want, text)
        self.assertNotIn("docs.js", text)

    def test_shell_noscript_links_to_github_source(self):
        site_specs.build(FIXTURES, self.out)
        repo = "https://github.com/omnibus-library/omnibus"
        for rel, source in [
            ("reading-activity", f"{repo}/blob/main/openspec/specs/reading-activity/spec.md"),
            ("changes/favorite-shelves", f"{repo}/tree/main/openspec/changes/favorite-shelves"),
            (
                "changes/archive/2026-12-02-add-stats-page-spec",
                f"{repo}/tree/main/openspec/changes/archive/2026-12-02-add-stats-page-spec",
            ),
            ("", f"{repo}/tree/main/openspec"),
        ]:
            noscript = self.shell(rel).split("<noscript>")[1].split("</noscript>")[0]
            self.assertIn(f'href="{source}"', noscript, rel)

    def test_shell_escapes_the_folder_title(self):
        openspec = self.root / "openspec"
        (openspec / "changes" / "a&b").mkdir(parents=True)
        (openspec / "changes" / "a&b" / "proposal.md").write_text("# x\n")
        (openspec / "specs").mkdir()
        site_specs.build(openspec, self.out)
        text = self.shell("changes/a&b")
        self.assertIn("<title>A&amp;b · Omnibus specs</title>", text)
        self.assertIn("<h1>A&amp;b</h1>", text)


class ReservedNameTests(Scratch):
    def test_check_rejects_capability_named_changes(self):
        openspec = self.openspec_with_capability("changes")
        with self.assertRaisesRegex(SystemExit, "changes"):
            site_specs.check(openspec)
        with self.assertRaisesRegex(SystemExit, "changes"):
            site_specs.build(openspec, self.out)

    def test_check_rejects_capability_starting_with_pr(self):
        openspec = self.openspec_with_capability("pr-reviews")
        with self.assertRaisesRegex(SystemExit, "pr-reviews"):
            site_specs.check(openspec)
        with self.assertRaisesRegex(SystemExit, "pr-reviews"):
            site_specs.build(openspec, self.out)

    def test_main_returns_1_and_writes_nothing_for_a_colliding_capability(self):
        openspec = self.openspec_with_capability("pr-reviews")
        err = io.StringIO()
        with redirect_stderr(err):
            self.assertEqual(site_specs.main(["check", "--openspec", str(openspec)]), 1)
            self.assertEqual(site_specs.main(["build", str(self.out), "--openspec", str(openspec)]), 1)
        self.assertIn("pr-reviews", err.getvalue())
        self.assertFalse(self.out.exists())

    def test_main_check_passes_on_the_fixtures(self):
        self.assertEqual(site_specs.main(["check", "--openspec", str(FIXTURES)]), 0)


if __name__ == "__main__":
    unittest.main()
