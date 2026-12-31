#!/usr/bin/env python3
"""Tests of release_info.py. Run: python3 scripts/test_release_info.py"""
import unittest

import release_info
from release_info import NotReady, check_languages, check_short, check_tag, release_notes, version

CHANGELOG = """# Changelog

## 0.10.0 (not released yet)

### 中文

- 一
- 二

### English

- One,
  in two lines
- Two

## 0.1.0 (2026-12-24)

### 中文

### English
"""


class ReleaseInfoTest(unittest.TestCase):
    def test_version(self):
        build = 'defaultConfig {\n    versionCode = 12\n    versionName = "0.10.0"\n}'
        self.assertEqual(("0.10.0", 12), version(build))
        for wrong in ("", build.replace("12", '"12"'), build.replace("0.10.0", "0.10"), build.replace("versionCode", "// versionCode")):
            with self.assertRaises(NotReady):
                version(wrong)

    def test_the_repository_has_a_version(self):
        version((release_info.ROOT / release_info.BUILD).read_text())

    def test_notes_of_one_version(self):
        heading, notes = release_notes(CHANGELOG, "0.10.0")
        self.assertEqual("0.10.0 (not released yet)", heading)
        self.assertTrue(notes.startswith("### 中文\n\n- 一\n"))
        self.assertTrue(notes.endswith("- Two\n"))
        for missing in ("0.1", "0.10", "0.2.0"):
            with self.assertRaises(NotReady):
                release_notes(CHANGELOG, missing)

    def test_the_notes_are_short(self):
        def notes(chinese, english):
            return "### 中文\n\n%s\n### English\n\n%s" % ("".join("- %s\n" % entry for entry in chinese), "".join("- %s\n" % entry for entry in english))
        check_short(notes(["一" * 40] * 6, ["O" * 100] * 6))
        check_short(release_notes(CHANGELOG, "0.10.0")[1])
        # A long entry has several lines.
        for wrong in (notes(["一"] * 7, ["One"] * 7), notes(["一" * 41], ["One"]), notes(["一"], ["One and\n  " + "two " * 30]),
                      notes(["一。二。"], ["One"]), notes(["一"], ["One. Two."]), notes(["一"], ["One"]) + "\n* Two\n"):
            with self.assertRaises(NotReady, msg=wrong):
                check_short(wrong)

    def test_the_notes_of_this_version_are_ready(self):
        name, _ = version((release_info.ROOT / release_info.BUILD).read_text())
        notes = release_notes((release_info.ROOT / "CHANGELOG.md").read_text(), name)[1]
        check_languages(notes)
        check_short(notes)

    def test_both_languages_have_the_same_entries(self):
        check_languages(release_notes(CHANGELOG, "0.10.0")[1])
        complete = "### 中文\n\n- 一\n\n### English\n\n- One\n"
        check_languages(complete)
        wrong = [release_notes(CHANGELOG, "0.1.0")[1], "", "- One\n", "### English\n\n- One\n", complete + "- Two\n",
                 complete.replace("### 中文", "### Chinese"), complete + "\n### English\n\n- One\n", complete.replace("- 一", "-")]
        for notes in wrong:
            with self.assertRaises(NotReady, msg=notes):
                check_languages(notes)

    def test_the_tag_must_fit(self):
        check_tag("v0.10.0", "0.10.0", 12, "0.10.0 (2026-12-24)", {"v0.1.0": 1, "v0.9.0": 11})
        check_tag("v0.10.0", "0.10.0", 1, "0.10.0", {})
        for tag, code, heading in (("v0.1.0", 12, "0.10.0"), ("0.10.0", 12, "0.10.0"), ("v0.10.0", 11, "0.10.0"),
                                   ("v0.10.0", 12, "0.10.0 (not released yet)")):
            with self.assertRaises(NotReady):
                check_tag(tag, "0.10.0", code, heading, {"v0.9.0": 11})


if __name__ == "__main__":
    unittest.main()
