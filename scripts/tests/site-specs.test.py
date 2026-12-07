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
