#!/usr/bin/env python3
"""Tests for scripts/site_specs.py, which publishes the repo's OpenSpec
documents into the marketing site as /specs.

    python3 scripts/tests/site-specs.test.py
"""

from __future__ import annotations

import http.client
import io
import json
import os
import re
import select
import shutil
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from contextlib import redirect_stderr, redirect_stdout
from unittest import mock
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

    def test_build_stamps_shell_for_capability_only_in_delta(self):
        site_specs.build(FIXTURES, self.out)
        repo = "https://github.com/omnibus-library/omnibus"
        for capability, change in [("shelf-favorites", "favorite-shelves"), ("stats-page", "define-stats-page-layout")]:
            text = self.shell(capability)
            self.assertIn(f"<h1>{site_specs.title(capability)}</h1>", text)
            noscript = text.split("<noscript>")[1].split("</noscript>")[0]
            self.assertIn(f'href="{repo}/blob/main/openspec/changes/{change}/specs/{capability}/spec.md"', noscript)

    def test_capability_with_a_main_spec_links_it_not_a_delta(self):
        site_specs.build(FIXTURES, self.out)
        noscript = self.shell("reading-activity").split("<noscript>")[1]
        self.assertIn("/blob/main/openspec/specs/reading-activity/spec.md", noscript)

    def test_build_stamps_no_shell_for_capability_only_in_an_archived_change(self):
        openspec = self.root / "openspec"
        delta = openspec / "changes" / "archive" / "2026-01-01-gone" / "specs" / "old-cap"
        delta.mkdir(parents=True)
        (delta / "spec.md").write_text("## Purpose\n\nx\n")
        (openspec / "specs").mkdir()
        site_specs.build(openspec, self.out)
        self.assertFalse((self.out / "specs" / "old-cap").exists())

    def test_shell_escapes_the_folder_title(self):
        openspec = self.root / "openspec"
        (openspec / "changes" / "a&b").mkdir(parents=True)
        (openspec / "changes" / "a&b" / "proposal.md").write_text("# x\n")
        (openspec / "specs").mkdir()
        site_specs.build(openspec, self.out)
        text = self.shell("changes/a&b")
        self.assertIn("<title>A&amp;b · Omnibus specs</title>", text)
        self.assertIn("<h1>A&amp;b</h1>", text)


class NotFoundPageTests(Scratch):
    def build_with_404(self) -> str:
        self.out.mkdir()
        shutil.copy(site_specs.SITE_SRC / "404.html", self.out / "404.html")
        site_specs.build(FIXTURES, self.out)
        return (self.out / "404.html").read_text()

    def test_build_stamps_404_chrome_relative_to_site_root(self):
        text = self.build_with_404()
        for want in ('href="docs/docs.css"', 'href="specs/"', 'href="index.html"', 'href="assets/omnibus-stoat.png"'):
            self.assertIn(want, text)

    def test_build_writes_no_404_page_when_the_site_has_none(self):
        site_specs.build(FIXTURES, self.out)
        self.assertFalse((self.out / "404.html").exists())

    def test_404_page_sets_its_base_before_any_link(self):
        text = self.build_with_404()
        self.assertLess(text.index("createElement('base')"), text.index("<link"))
        self.assertLess(text.index("<meta charset"), text.index("createElement('base')"))

    def test_404_page_shows_loading_not_the_not_found_copy_on_a_specs_path(self):
        text = self.build_with_404()
        specs_branch = text.split('hasAttribute("data-specs")')[1].split("} else")[0]
        self.assertIn('setAttribute("aria-busy", "true")', specs_branch)
        self.assertIn("Loading…", specs_branch)
        self.assertIn("<h1>Nothing here</h1>", text.split("<script type=\"module\">")[0])

    def test_404_page_titles_and_headlines_a_specs_path_while_it_loads(self):
        specs_branch = self.build_with_404().split('hasAttribute("data-specs")')[1].split("} else")[0]
        self.assertIn('document.title = "Specs · Omnibus specs"', specs_branch)
        self.assertIn("<h1>Specs</h1><p>Loading…</p>", specs_branch)
        self.assertIn("<h1>Specs</h1><p>Could not load the specs.", specs_branch)

    def test_404_page_has_a_skip_link_that_survives_the_base(self):
        text = self.build_with_404()
        self.assertIn('<a class="skip" href="#content">Skip to content</a>', text)
        self.assertIn('document.querySelector(".skip").href = location.pathname + location.search + "#content"', text)

    def test_404_page_drops_the_specs_chrome_off_a_specs_path(self):
        text = self.build_with_404()
        other_branch = text.split("} else {")[1].split("</script>")[0]
        for selector in (".menu-btn", ".brand-docs", "#side"):
            self.assertIn(f'"{selector}"', other_branch)

    def test_404_page_imports_the_renderer_against_its_base_not_its_address(self):
        self.assertNotIn('import("./', self.build_with_404())

    def test_404_page_noscript_is_not_specs_specific_on_every_path(self):
        text = self.build_with_404()
        self.assertNotIn("Specs need JavaScript", text)

    def test_404_page_loads_the_renderer_only_under_specs(self):
        text = self.build_with_404()
        self.assertIn('import(new URL("specs/specs.js", document.baseURI).href).then((m) => m.main())', text)
        self.assertIn('document.documentElement.hasAttribute("data-specs")', text)
        self.assertIn("https://github.com/omnibus-library/omnibus/tree/main/openspec", text.split("<noscript>")[1])


PREVIEW = "https://omnibus-library.github.io/omnibus/specs/pr-3163/"
FAVORITE_SHELVES = [
    "openspec/changes/favorite-shelves/.openspec.yaml",
    "openspec/changes/favorite-shelves/design.md",
    "openspec/changes/favorite-shelves/proposal.md",
    "openspec/changes/favorite-shelves/specs/shelf-favorites/spec.md",
    "openspec/changes/favorite-shelves/tasks.md",
]


class CommentTests(unittest.TestCase):
    def test_comment_links_each_touched_change_and_capability(self):
        body = site_specs.comment(3163, FAVORITE_SHELVES)
        self.assertTrue(body.startswith("### Spec preview\n"))
        for url in (PREVIEW, f"{PREVIEW}changes/favorite-shelves/", f"{PREVIEW}shelf-favorites/"):
            self.assertEqual(body.count(f"({url})"), 1, url)
        self.assertIn("[Favorite shelves](", body)
        self.assertIn("[Shelf favorites](", body)

    def test_comment_empty_for_config_only_paths(self):
        self.assertEqual(site_specs.comment(1, ["openspec/config.yaml"]), "")
        self.assertEqual(site_specs.comment(1, ["openspec/changes/archive/.gitkeep", "openspec/specs/.gitkeep"]), "")
        self.assertEqual(site_specs.comment(1, ["docs/architecture.md"]), "")

    def test_comment_lists_changes_then_archived_then_capabilities_each_sorted(self):
        paths = [
            "openspec/specs/z-cap/spec.md",
            "openspec/specs/a-cap/spec.md",
            "openspec/changes/archive/2026-01-02-done/proposal.md",
            "openspec/changes/b-change/proposal.md",
            "openspec/changes/a-change/proposal.md",
        ]
        links = [line for line in site_specs.comment(5, paths).splitlines() if line.startswith("- ")][1:]
        self.assertEqual(
            [line.split("]")[0] for line in links],
            ["- Change: [A change", "- Change: [B change", "- Archived change: [Done", "- Capability: [A cap", "- Capability: [Z cap"],
        )

    def test_comment_counts_active_change_deltas_but_not_archived_ones(self):
        paths = [
            "openspec/changes/new/specs/cap-a/spec.md",
            "openspec/changes/archive/2026-01-02-done/specs/cap-b/spec.md",
        ]
        body = site_specs.comment(5, paths)
        self.assertIn("/pr-5/cap-a/)", body)
        self.assertNotIn("cap-b/)", body)

    def test_main_prints_the_comment_for_the_paths_on_stdin(self):
        out = io.StringIO()
        with mock.patch.object(sys, "stdin", io.StringIO("\n".join(FAVORITE_SHELVES) + "\n")), redirect_stdout(out):
            self.assertEqual(site_specs.main(["comment", "3163"]), 0)
        printed = out.getvalue()
        self.assertTrue(printed.startswith("### Spec preview\n"))
        self.assertIn(f"({PREVIEW}changes/favorite-shelves/)", printed)
        self.assertTrue(printed.endswith(")\n"))

    def test_main_prints_nothing_for_config_only_paths(self):
        out = io.StringIO()
        with mock.patch.object(sys, "stdin", io.StringIO("openspec/config.yaml\n")), redirect_stdout(out):
            self.assertEqual(site_specs.main(["comment", "3163"]), 0)
        self.assertEqual(out.getvalue(), "")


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

    def test_check_rejects_reserved_name_in_change_delta(self):
        for delta, name in [
            ("changes/favorite-shelves/specs", "pr-reviews"),
            ("changes/archive/2026-12-02-add-stats-page-spec/specs", "changes"),
        ]:
            openspec = self.root / "openspec"
            shutil.copytree(FIXTURES, openspec)
            (openspec / delta / name).mkdir()
            (openspec / delta / name / "spec.md").write_text("## Purpose\n\nx\n")
            with self.assertRaisesRegex(SystemExit, f"openspec/{delta}/{name}"):
                site_specs.check(openspec)
            with self.assertRaisesRegex(SystemExit, name):
                site_specs.build(openspec, self.out)
            self.assertFalse(self.out.exists())
            shutil.rmtree(openspec)

    def test_check_fails_when_openspec_dir_missing(self):
        missing = self.root / "opnspec"
        with self.assertRaisesRegex(SystemExit, "opnspec"):
            site_specs.check(missing)
        with self.assertRaisesRegex(SystemExit, "opnspec"):
            site_specs.build(missing, self.out)
        self.assertFalse(self.out.exists())
        err = io.StringIO()
        with redirect_stderr(err):
            self.assertEqual(site_specs.main(["check", "--openspec", str(missing)]), 1)
        self.assertIn("opnspec", err.getvalue())

    def test_check_passes_when_openspec_has_no_specs_folder(self):
        openspec = self.root / "openspec"
        (openspec / "changes").mkdir(parents=True)
        site_specs.check(openspec)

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


class PreviewServerTests(Scratch):
    ROOT_404 = "<p>root 404 page</p>"

    def serve(self, files: dict[str, str]):
        site = self.root / "site"
        for rel, text in files.items():
            (site / rel).parent.mkdir(parents=True, exist_ok=True)
            (site / rel).write_text(text)
        server = site_specs.make_server(site, 0)
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        self.addCleanup(thread.join)
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        return server.server_address[1]

    @staticmethod
    def get(port: int, path: str) -> tuple[int, dict[str, str], str]:
        conn = http.client.HTTPConnection("127.0.0.1", port, timeout=10)
        try:
            conn.request("GET", path)
            res = conn.getresponse()
            return res.status, dict(res.getheaders()), res.read().decode()
        finally:
            conn.close()

    def test_preview_server_answers_miss_with_root_404_page(self):
        port = self.serve({"404.html": self.ROOT_404, "specs/manifest.json": "[]"})
        for path in ("/specs/pr-1/x/", "/omnibus/nope"):
            status, _, body = self.get(port, path)
            self.assertEqual((status, body), (404, self.ROOT_404), path)

    def test_preview_server_answers_a_plain_404_without_a_root_404_page(self):
        port = self.serve({"specs/manifest.json": "[]"})
        status, _, body = self.get(port, "/nope")
        self.assertEqual(status, 404)
        self.assertNotIn(self.ROOT_404, body)

    def test_preview_server_serves_site_under_omnibus_prefix(self):
        port = self.serve({"specs/manifest.json": '["openspec/x"]'})
        plain = self.get(port, "/specs/manifest.json")
        prefixed = self.get(port, "/omnibus/specs/manifest.json")
        self.assertEqual((plain[0], prefixed[0]), (200, 200))
        self.assertEqual(plain[2], prefixed[2])
        status, headers, _ = self.get(port, "/omnibus/specs")
        self.assertEqual((status, headers["Location"]), (301, "/omnibus/specs/"))

    def test_preview_server_does_not_list_a_folder_without_an_index(self):
        port = self.serve({"404.html": self.ROOT_404, "specs/manifest.json": "[]"})
        status, _, body = self.get(port, "/specs/")
        self.assertEqual((status, body), (404, self.ROOT_404))


class PreviewCommandTests(unittest.TestCase):
    def read_lines(self, proc: subprocess.Popen, count: int) -> list[str]:
        """The first `count` lines the process prints, read from the raw pipe so nothing hides in a buffer."""
        fd = proc.stdout.fileno()
        deadline = time.monotonic() + 60
        seen = b""
        while seen.count(b"\n") < count:
            ready, _, _ = select.select([fd], [], [], max(deadline - time.monotonic(), 0))
            self.assertTrue(ready, "preview printed too few lines within 60s")
            chunk = os.read(fd, 4096)
            self.assertTrue(chunk, "preview exited before printing its URLs")
            seen += chunk
        return seen.decode().splitlines()[:count]

    def test_preview_prints_both_urls_and_serves_the_built_site(self):
        proc = subprocess.Popen(
            [sys.executable, str(SCRIPTS / "site_specs.py"), "preview", "--openspec", str(FIXTURES)],
            stdout=subprocess.PIPE,
        )
        self.addCleanup(proc.stdout.close)
        self.addCleanup(proc.wait)
        self.addCleanup(proc.terminate)
        first, second = self.read_lines(proc, 2)
        port = re.fullmatch(r"site preview: http://127\.0\.0\.1:(\d+)/specs/", first).group(1)
        self.assertEqual(second, f"also under:   http://127.0.0.1:{port}/omnibus/specs/")
        conn = http.client.HTTPConnection("127.0.0.1", int(port), timeout=10)
        conn.request("GET", "/omnibus/specs/changes/favorite-shelves/")
        res = conn.getresponse()
        self.assertEqual(res.status, 200)
        self.assertIn("<title>Favorite shelves · Omnibus specs</title>", res.read().decode())
        conn.close()


if __name__ == "__main__":
    unittest.main()
