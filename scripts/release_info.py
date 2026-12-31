#!/usr/bin/env python3
"""Checks that a release can be made, writes its notes and prints its version.

Usage: release_info.py [--tag v0.2.0] [--notes notes.md]

The version is the one in app/build.gradle.kts. Its part of CHANGELOG.md must have the same number of entries in Chinese and in
English, at most 6, and each of them one short sentence: people read them on the phone before an update. With --tag, the tag must fit to the version, the part must not be marked as unreleased, and versionCode must be higher
than in all earlier releases: Android never goes back.
"""
import argparse
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BUILD = "app/build.gradle.kts"
# The app looks for these headings, see updates_notes_heading in strings_update.xml.
LANGUAGES = ("中文", "English")
UNRELEASED = "not released yet"
MOST_ENTRIES = 6
# The letters of one entry. A Chinese sentence needs fewer.
LONGEST = {"中文": 40, "English": 100}


class NotReady(Exception):
    pass


def version(build):
    """The versionName and the versionCode in the text of the build file."""
    name = re.search(r'^\s*versionName = "([^"]+)"$', build, re.M)
    code = re.search(r"^\s*versionCode = (\d+)$", build, re.M)
    if not name or not code or not re.fullmatch(r"\d+\.\d+\.\d+", name[1]):
        raise NotReady(BUILD + " needs a versionCode, and a versionName with three numbers")
    return name[1], int(code[1])


def release_notes(changelog, name):
    """The heading of one version and the text below it."""
    for part in re.split(r"^## +", changelog, flags=re.M)[1:]:
        heading, _, text = part.partition("\n")
        if heading.split()[:1] == [name]:
            return heading.strip(), text.strip() + "\n"
    raise NotReady("CHANGELOG.md has no part for version " + name)


def check_languages(notes):
    entries = {}
    for part in re.split(r"^### +", notes, flags=re.M)[1:]:
        heading, _, text = part.partition("\n")
        entries[heading.strip()] = len(re.findall(r"^- +\S", text, re.M))
    if set(entries) != set(LANGUAGES) or notes.count("\n### ") + notes.startswith("### ") != len(LANGUAGES):
        raise NotReady("The notes need exactly these headings: " + ", ".join("### " + language for language in LANGUAGES))
    if len(set(entries.values())) != 1 or 0 in entries.values():
        raise NotReady("Every change must be there in both languages, but the notes have "
                       + ", ".join("%d entries in %s" % (entries[language], language) for language in LANGUAGES))


def check_short(notes):
    for part in re.split(r"^### +", notes, flags=re.M)[1:]:
        heading, _, text = part.partition("\n")
        entries = [" ".join(entry.split()) for entry in re.split(r"^- +", text, flags=re.M)[1:]]
        if len(entries) > MOST_ENTRIES:
            raise NotReady("The notes have %d entries in %s. More than %d is too much to read" % (len(entries), heading.strip(), MOST_ENTRIES))
        if re.search(r"^\s*[*+] +\S", text, re.M):
            raise NotReady("Every entry in %s must start with a hyphen, or nobody counts it" % heading.strip())
        for entry in entries:
            if re.search(r"[。！？]\s*\S|[.!?] +[A-Z]", entry):
                raise NotReady("One sentence is enough: " + entry)
            if len(entry) > LONGEST[heading.strip()]:
                raise NotReady("This entry has %d letters, and %d are enough: %s" % (len(entry), LONGEST[heading.strip()], entry))


def check_tag(tag, name, code, heading, earlier):
    """earlier: {tag: versionCode} of the other releases."""
    if tag != "v" + name:
        raise NotReady("The tag %s does not fit to version %s in %s" % (tag, name, BUILD))
    if UNRELEASED in heading:
        raise NotReady("CHANGELOG.md still says that version %s is %s. Write the date instead" % (name, UNRELEASED))
    for other, used in earlier.items():
        if used >= code:
            raise NotReady("versionCode %d is not higher than %d in %s" % (code, used, other))


def git(*args):
    return subprocess.run(["git", "-C", str(ROOT), *args], check=True, capture_output=True, text=True).stdout


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--tag")
    parser.add_argument("--notes")
    options = parser.parse_args()
    try:
        name, code = version((ROOT / BUILD).read_text())
        heading, notes = release_notes((ROOT / "CHANGELOG.md").read_text(), name)
        check_languages(notes)
        check_short(notes)
        if options.tag:
            others = [tag for tag in git("tag", "--list", "v*").split() if tag != options.tag]
            check_tag(options.tag, name, code, heading, {tag: version(git("show", tag + ":" + BUILD))[1] for tag in others})
    except NotReady as problem:
        sys.exit("Not ready for a release: %s." % problem)
    if options.notes:
        Path(options.notes).write_text(notes)
    print(name)


if __name__ == "__main__":
    main()
