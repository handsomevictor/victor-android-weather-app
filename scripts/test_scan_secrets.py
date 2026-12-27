#!/usr/bin/env python3
"""Regression test for scripts/scan-secrets.sh. Takes a few seconds.

Works in a throw-away clone under .toolchain/tmp. Files contain only the word
"example" in the shape of a key. Random strings are piped to gitleaks and never
written to a file.

Each batch is scanned once. The set of reported files must be exactly the set of
files that should be refused, so a miss and a false alarm both fail.
"""
import ast
import os
import random
import re
import shutil
import string
import struct
import subprocess
import sys
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CLONE = ROOT / ".toolchain" / "tmp" / ("scan-test-%d" % os.getpid())
E = "example"
TOKEN = ".".join([E * 4, E * 5 + "=", E * 3]) + "\n"
ASSIGN = 'val apiKey = "%s"' % (E * 3)
STORE = b"\xfe\xed\xfe\xed\x00\x00\x00\x02"  # how a Java keystore starts

PNG = b"\x89PNG\r\n\x1a\n" + b"".join(
    struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    for kind, data in ((b"IHDR", struct.pack(">IIBBBBB", 1, 1, 8, 0, 0, 0, 0)), (b"IDAT", zlib.compress(b"\0\0")), (b"IEND", b"")))
WEBP = b"RIFF" + struct.pack("<I", 12) + b"WEBPVP8 " + b"\0\0\0\0"

# gitleaks skips all of these by name.
SKIPPED_NAMES = [
    "logo.svg", "app/src/main/assets/map.svg", "gradlew", "gradle.lockfile", "gradle/verification-metadata.xml", "package-lock.json",
    "go.sum", "node_modules/a.js", "notes.pdf", "data.bin", "font.ttf", "table.xlsx", "a.min.js", "yarn.lock",
]

REFUSED_NAMES = [
    "app.keystore", "app/release.jks", "RELEASE.JKS", "key.bks", "key.bcfks", "k.JCEKS", "x.p8", "x.p12", "plain.pem",
    "local.properties", "app/Local.Properties", ".env", ".env.prod", "a/.ENV", ".gitleaksignore", "a/.gitleaksignore",
    'a"b/release.keystore', 'a"b/local.properties', 'my"key.jks', "a\\b/local.properties", "t\tab/x.jks",
    "new\nline.jks", "new\nlocal.properties", "签名.keystore", "应用/local.properties",
]
REFUSED = {
    **{name: "" for name in REFUSED_NAMES},
    **{name: STORE for name in ["store.bin", "no-extension", "logo.png", "a.webp", "a.jpg", "other.jar"]},
    "gradle/wrapper/gradle-wrapper.jar": STORE,
    **{name: "text\n" + TOKEN for name in SKIPPED_NAMES},
    "hidden.pdf": b"%PDF-1.7\n" + TOKEN.encode(),
    "png-with-more.png": PNG + STORE,
    "png-with-token.png": PNG[:-12] + struct.pack(">I", len(TOKEN)) + b"tEXt" + TOKEN.encode() + b"\0\0\0\0" + PNG[-12:],
    "webp-with-more.webp": WEBP + STORE,
    "app/schemas/example/2.json": '{ "other": "%s" }\n' % ("fedcba9876543210" * 2),
    "photo.jpg": b"\xff\xd8\xff\x00",
    "header.kt": 'val h = "Authorization: Bearer %s"\n' % (E * 4),
    "header.txt": "apikey: %s\n" % (E * 4),
    "password.kt": 'val password = "%s"\n' % (E * 3),
    "address.kt": 'val url = "https://example.org/?appid=%s"\n' % (E * 3),
    "not-utf8.txt": b"caf\xe9\n",
    "a.kt": 'val t = "%s"\n' % TOKEN.strip(),
    "with space/c.txt": TOKEN,
    "b.kt": ASSIGN + "\n",
    "c.kt": ASSIGN + " // gitleaks:allow\n",
}
ACCEPTED = {
    **{name: "plain words\n" for name in ["说明.md", 'a"b/normal.kt', "local.properties.md", "docs/keystore-guide.md", "monkey.txt", "environment.md"]},
    "icon.png": PNG,
    "app/schemas/example/1.json": '{ "identityHash": "%s" }\n' % ("0123456789abcdef" * 2),
    "notes-about-tables.md": "The hash is %s.\n" % ("0123456789abcdef" * 2),
    "a/icon.webp": WEBP,
    "picture.svg": '<svg><path d="M7 17a4 4 0 0 1 .5-8 5 5 0 0 1 9.6 1.2A3.5 3.5 0 0 1 17 17H7z"/></svg>\n',
    "sums.txt": "%s  sha256\n%s  commit\n" % ("89abcdef" * 8, "0a1b2c3d4e" * 4),
    "short.kt": 'val apiKey = "k"\n',
    "long-name.kt": "fun oneRequestAtATimeWhenTwoCallersAskAtTheSameTime() = Unit\n",
}
WRAPPER = {"gradle/wrapper/gradle-wrapper.jar": (ROOT / "gradle/wrapper/gradle-wrapper.jar").read_bytes() }
failures = []


def git(*args, check=True):
    env = {**os.environ, "GIT_CONFIG_GLOBAL": "/dev/null", "GIT_CONFIG_SYSTEM": "/dev/null"}
    return subprocess.run(["git", "-c", "core.hooksPath=/dev/null", "-c", "user.name=test", "-c", "user.email=test", *args],
                          cwd=CLONE, check=check, capture_output=True, text=True, env=env)


def write(files):
    for name, data in files.items():
        path = CLONE / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data if isinstance(data, bytes) else data.encode())
    git("add", "-f", "--", *files)


def expect(what, mode, refused):
    result = subprocess.run(["scripts/scan-secrets.sh", mode], cwd=CLONE, capture_output=True, text=True)
    reported = {ast.literal_eval(name) for name in re.findall(r"^[A-Z][\w -]+: ('.*'|\".*\")$", result.stderr, re.M)}
    reported |= set(re.findall(r"^File: +(.*)$", result.stdout, re.M))
    problems = ["missed %a" % n for n in sorted(refused - reported)] + ["false alarm for %a" % n for n in sorted(reported - refused)]
    if (result.returncode != 0) != bool(refused):
        problems.append("exit code %d" % result.returncode)
    print("%s: %d refused as expected%s" % (what, len(refused & reported), "".join("\n  WRONG: " + p for p in problems)))
    failures.extend(problems)


def staged():
    for what, files, refused in (("staged, mixed", {**ACCEPTED, **REFUSED}, set(REFUSED)), ("staged, harmless only", {**ACCEPTED, **WRAPPER}, set())):
        write(files)
        expect(what, "staged", refused)
        git("reset", "-q", "--hard")


def random_strings():
    """Random strings without any context, as a password manager makes them. They never reach a file:
    gitleaks reads them from a pipe, and looks_random is called directly."""
    code = compile((ROOT / "scripts/scan_files.py").read_text().replace("\nmain()\n", "\n"), "scan_files.py", "exec")
    scan = {"__name__": "scan"}
    exec(code, scan)
    source = random.Random(20261223)
    mixed, lower, digits = string.ascii_letters + string.digits, string.ascii_lowercase + string.digits, "0123456789abcdef"
    for what, alphabet, length, needed in (("mixed", mixed, 24, 75), ("mixed", mixed, 32, 92), ("mixed", mixed, 40, 98), ("mixed", mixed, 64, 100),
                                           ("lower case", lower, 32, 95), ("hexadecimal", digits, 32, 100), ("base64", mixed + "+/", 43, 90)):
        words = ["".join(source.choice(alphabet) for _ in range(length)) for _ in range(100)]
        result = subprocess.run([str(ROOT / ".toolchain/bin/gitleaks"), "stdin", "--redact", "--verbose", "--no-banner", "--no-color",
                                 "--log-level", "error", "--config", str(CLONE / ".gitleaks.toml")],
                                input="\n".join(words), capture_output=True, text=True)
        by_rule = len(re.findall(r"^RuleID: ", result.stdout, re.M))
        found = max(by_rule, sum(scan["looks_random"](w) or scan["looks_like_base64"](w) for w in words))
        print("random strings, %s, %d characters: %d of 100 found, at least %d needed" % (what, length, found, needed))
        if found < needed:
            failures.append("random strings, %s, %d characters" % (what, length))


def history():
    expect("history, clean", "history", set())
    base = git("rev-parse", "HEAD").stdout.strip()
    # Added in one commit and deleted in the next.
    deleted = {'gone"1.jks': "", "gone-2.txt": TOKEN, "gone.svg": TOKEN, "gone-3.kt": ASSIGN + " // gitleaks:allow\n", "gone-4.png": STORE}
    git("checkout", "-q", "-b", "deleted", base)
    write(deleted)
    git("commit", "-q", "-m", "add")
    git("rm", "-q", "--", *deleted)
    git("commit", "-q", "-m", "remove")
    # Content that neither parent of a merge commit has.
    git("checkout", "-q", "-b", "side", base)
    write({"merged.txt": "side\n"})
    git("commit", "-q", "-m", "side")
    git("checkout", "-q", "-b", "merge", base)
    write({"merged.txt": "main\n"})
    git("commit", "-q", "-m", "main")
    git("merge", "side", check=False)
    write({"merged.txt": TOKEN, "merged.jks": ""})
    git("commit", "-q", "-m", "merge")
    if len(git("rev-list", "--parents", "-n1", "HEAD").stdout.split()) != 3:
        failures.append("the test did not create a merge commit")
    git("commit", "-q", "--allow-empty", "-m", "message with " + TOKEN)
    expect("history, deleted files, a merge and a message", "history", {*deleted, "merged.txt", "merged.jks", "(commit messages)"})


def main():
    CLONE.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(["git", "clone", "-q", "--no-hardlinks", str(ROOT), str(CLONE)], check=True)
    try:
        # Test the scan as it is in the working tree, committed or not.
        for file in ("scripts/scan-secrets.sh", "scripts/scan_files.py", ".gitleaks.toml", ".gitignore"):
            shutil.copy(ROOT / file, CLONE / file)
        os.symlink(ROOT / ".toolchain", CLONE / ".toolchain")
        git("add", "-A")
        git("commit", "-q", "--allow-empty", "-m", "scan under test")
        staged()
        random_strings()
        history()
    finally:
        shutil.rmtree(CLONE, ignore_errors=True)
    print("FAILED: %d problems" % len(failures) if failures else "All secret scan cases behave as expected.")
    sys.exit(1 if failures else 0)


main()
