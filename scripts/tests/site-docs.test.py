#!/usr/bin/env python3
"""Tests for scripts/site_docs.py, which stamps the shared chrome into the
marketing site's docs pages and checks them.

    python3 scripts/tests/site-docs.test.py
"""

from __future__ import annotations

import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS))

import site_docs  # noqa: E402

NAV = {
    "groups": [
        {"title": "Getting started", "pages": [
            {"file": "index.html", "title": "Introduction"},
            {"file": "install.html", "title": "Install"},
        ]},
        {"title": "Reference", "pages": [
            {"file": "faq.html", "title": "FAQ & help"},
        ]},
    ]
}


def make_site(root: Path) -> Path:
    """A minimal site: the nav, the files the chrome links to, no pages yet."""
    site = root / "site"
    (site / "src" / "docs").mkdir(parents=True)
    (site / "src" / "assets" / "fonts").mkdir(parents=True)
    (site / "docs-nav.json").write_text(json.dumps(NAV))
    (site / "src" / "index.html").write_text('<main id="journey"><a href="docs/">Docs</a></main>')
    (site / "src" / "assets" / "omnibus-stoat.png").write_bytes(b"")
    (site / "src" / "assets" / "fonts" / "InstrumentSans-Regular.woff2").write_bytes(b"")
    (site / "src" / "docs" / "docs.css").write_text("")
    (site / "src" / "docs" / "docs.js").write_text("")
    return site


def page(site: Path, name: str) -> Path:
    return site / "src" / "docs" / name


class StampTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.site = make_site(Path(self.tmp.name))

    def tearDown(self):
        self.tmp.cleanup()

    def test_stamp_fails_on_a_missing_page_unless_asked_to_create_it(self):
        with self.assertRaises(SystemExit):
            site_docs.stamp(self.site)
        site_docs.stamp(self.site, create_missing=True)
        self.assertTrue(page(self.site, "faq.html").exists())

    def test_stamp_marks_the_current_page_and_escapes_titles(self):
        site_docs.stamp(self.site, create_missing=True)
        text = page(self.site, "install.html").read_text()
        self.assertIn('<a href="install.html" aria-current="page">Install</a>', text)
        self.assertIn('<a href="./">Introduction</a>', text)
        self.assertIn("FAQ &amp; help", text)
        self.assertIn("<title>Install · Omnibus docs</title>", text)
        self.assertEqual(text.count('aria-current="page"'), 1)

    def test_stamp_links_previous_and_next_in_nav_order_across_groups(self):
        site_docs.stamp(self.site, create_missing=True)
        install = page(self.site, "install.html").read_text()
        self.assertIn('class="prev" href="./"', install)
        self.assertIn('class="next" href="faq.html"', install)
        first = page(self.site, "index.html").read_text()
        self.assertNotIn('class="prev"', first)
        last = page(self.site, "faq.html").read_text()
        self.assertNotIn('class="next"', last)
        self.assertIn("› Reference</p>", last)

    def test_stamp_is_idempotent_and_keeps_the_body(self):
        site_docs.stamp(self.site, create_missing=True)
        path = page(self.site, "install.html")
        path.write_text(path.read_text().replace("This page is being written.", "Run the container."))
        self.assertEqual(site_docs.stamp(self.site), [])
        self.assertIn("Run the container.", path.read_text())

    def test_stamp_only_leaves_other_pages_alone(self):
        site_docs.stamp(self.site, create_missing=True)
        other = page(self.site, "faq.html")
        other.write_text(other.read_text().replace("Omnibus docs</title>", "stale</title>"))
        changed = site_docs.stamp(self.site, only=["install.html"])
        self.assertEqual(changed, [])
        self.assertIn("stale</title>", other.read_text())

    def test_stamp_fails_when_a_page_lost_its_markers(self):
        site_docs.stamp(self.site, create_missing=True)
        path = page(self.site, "install.html")
        path.write_text(path.read_text().replace("<!-- /docs:pager -->", ""))
        with self.assertRaises(SystemExit):
            site_docs.stamp(self.site)


class ChromeDepthTests(unittest.TestCase):
    def test_chrome_prefixes_every_link_for_a_page_at_the_site_root(self):
        head = site_docs.render_head("Specs · Omnibus specs", root="", docs="docs/")
        header = site_docs.render_header(root="", docs="docs/", section=("Specs", "specs/"))
        for want in ('href="assets/omnibus-stoat.png"', 'href="docs/docs.css"', "<title>Specs · Omnibus specs</title>"):
            self.assertIn(want, head)
        for want in ('href="index.html"', 'href="index.html#journey"', '<a class="brand-docs" href="specs/">Specs</a>',
                     'href="docs/install.html"'):
            self.assertIn(want, header)


class CheckTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.site = make_site(Path(self.tmp.name))
        site_docs.stamp(self.site, create_missing=True)

    def tearDown(self):
        self.tmp.cleanup()

    def edit_body(self, name: str, old: str, new: str) -> None:
        path = page(self.site, name)
        text = path.read_text()
        self.assertIn(old, text)
        path.write_text(text.replace(old, new))

    def test_check_passes_on_freshly_stamped_pages(self):
        self.assertEqual(site_docs.check(self.site), [])

    def test_check_reports_stale_chrome(self):
        self.edit_body("install.html", "Omnibus docs</title>", "old</title>")
        self.assertEqual(len(site_docs.check(self.site)), 1)
        self.assertIn("install.html: chrome is stale", site_docs.check(self.site)[0])

    def test_check_reports_a_page_missing_from_the_nav(self):
        page(self.site, "orphan.html").write_text(page(self.site, "faq.html").read_text())
        problems = site_docs.check(self.site)
        self.assertTrue(any("orphan.html: not listed in docs-nav.json" in p for p in problems))

    def test_check_reports_a_missing_file_and_a_missing_anchor(self):
        self.edit_body("faq.html", '<p class="lede">', '<p><a href="gone.html">x</a> <a href="install.html#nope">y</a></p><p class="lede">')
        problems = site_docs.check(self.site)
        self.assertTrue(any("gone.html points at a missing file" in p for p in problems))
        self.assertTrue(any("install.html#nope names an id" in p for p in problems))

    def test_check_accepts_anchors_that_exist_and_external_links(self):
        self.edit_body("install.html", '<p class="lede">', '<h2 id="ports">Ports</h2><p class="lede">')
        self.edit_body("faq.html", '<p class="lede">', '<p><a href="install.html#ports">a</a> <a href="https://example.com/x.html">b</a> <a href="../index.html#journey">c</a></p><p class="lede">')
        self.assertEqual(site_docs.check(self.site), [])

    def test_check_reports_a_heading_without_an_id_and_a_duplicate_id(self):
        self.edit_body("faq.html", '<p class="lede">', '<h2>Plain</h2><h3 id="x">a</h3><h3 id="x">b</h3><p class="lede">')
        problems = site_docs.check(self.site)
        self.assertTrue(any("“Plain” has no id" in p for p in problems))
        self.assertTrue(any("id “x” is used more than once" in p for p in problems))

    def test_check_reports_an_empty_description_and_a_second_h1(self):
        self.edit_body("faq.html", 'content="FAQ &amp; help in Omnibus."', 'content=""')
        self.edit_body("faq.html", '<p class="lede">', '<h1>Again</h1><p class="lede">')
        problems = site_docs.check(self.site)
        self.assertTrue(any("empty <meta" in p for p in problems))
        self.assertTrue(any("has 2 <h1> elements" in p for p in problems))

    def test_check_reports_a_link_out_of_the_site(self):
        self.edit_body("faq.html", '<p class="lede">', '<p><a href="../../docs-nav.json">x</a></p><p class="lede">')
        self.assertTrue(any("leaves site/src" in p for p in site_docs.check(self.site)))

    def test_main_check_only_filters_to_the_named_pages_and_sets_the_exit_code(self):
        self.edit_body("faq.html", "Omnibus docs</title>", "old</title>")
        out, err = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            self.assertEqual(site_docs.main(["--site", str(self.site), "check", "--only", "install.html"]), 0)
            self.assertEqual(site_docs.main(["--site", str(self.site), "check", "--only", "faq.html"]), 1)
        self.assertIn("faq.html: chrome is stale", err.getvalue())


if __name__ == "__main__":
    unittest.main()
