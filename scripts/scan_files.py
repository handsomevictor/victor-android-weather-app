#!/usr/bin/env python3
"""File checks for scripts/scan-secrets.sh: names, binaries, and content without regard to names.

  scan_files.py staged    files in the index that differ from HEAD
  scan_files.py history   every version of every file on every branch, merges and messages included

gitleaks skips files by name, for example every .svg and every lock file. So the content of each file
is scanned here a second time under a neutral name. Binary files are refused unless they are complete
images or the pinned Gradle wrapper.
"""
import collections
import hashlib
import json
import math
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path.cwd()
NAMES = re.compile(r"(local|secrets|keystore)\.properties|google-services\.json|\.env.*|\.gitleaksignore", re.I | re.S)
TYPES = re.compile(r".*\.(keystore|jks|jceks|ks|bks|bcfks|ubr|p12|pfx|p8|pem|key|der|cer|crt|asc|gpg|kdbx|apk|aab)", re.I | re.S)
WRAPPER = "gradle/wrapper/gradle-wrapper.jar"
WRAPPER_SHA256 = "621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8"  # from services.gradle.org
HEADER = re.compile(r"\n*:\d{6} \d{6} [0-9a-f]+ ([0-9a-f]+) [A-Z]\d*")
RAW = ["--raw", "-z", "--no-renames", "--no-abbrev", "--diff-filter=ACMRT"]
# Pushes the first bytes of a file away from where gitleaks looks for binary formats.
PADDING = b" " * 600 + b"\n"
HEX32 = re.compile(r"[0-9a-f]{32}|[0-9A-F]{32}")
WORD = re.compile(r"(?<![A-Za-z0-9_/+-])[A-Za-z0-9_-]{24,}(?![A-Za-z0-9_/+-])")
BASE64 = re.compile(r"(?<![A-Za-z0-9+/])[A-Za-z0-9+/]{40,}={0,2}(?![A-Za-z0-9+/=])")
# Long names that are no secrets. Exact matches only.
KNOWN_WORDS = set()


def git(*args):
    return subprocess.run(["git", *args], check=True, capture_output=True).stdout


def changed(mode):
    """Yield (blob id, path). Names arrive NUL-separated, so no character can hide one."""
    out = git("diff", "--cached", *RAW) if mode == "staged" else git("log", "--all", "-m", "--format=", *RAW)
    fields = iter(out.split(b"\0"))
    for field in fields:
        header = HEADER.fullmatch(field.decode("utf-8", "surrogateescape"))
        if header:
            yield header.group(1), next(fields).decode("utf-8", "surrogateescape")
        elif field.strip():
            sys.exit("scan_files.py: cannot parse the output of git")


def complete_png(data):
    """True when the file is a PNG that ends where the image ends."""
    if not data.startswith(b"\x89PNG\r\n\x1a\n"):
        return False
    at = 8
    while at + 12 <= len(data):
        kind = data[at + 4:at + 8]
        at += 12 + int.from_bytes(data[at:at + 4], "big")
        if kind == b"IEND":
            return at == len(data)
    return False


def complete_webp(data):
    return data[:4] == b"RIFF" and data[8:12] == b"WEBP" and int.from_bytes(data[4:8], "little") + 8 == len(data)


def is_text(data):
    try:
        return b"\0" not in data and data.decode("utf-8") is not None
    except UnicodeDecodeError:
        return False


def problem(kind, data, path):
    # A newline in a name counts as a separator, like a slash.
    if NAMES.fullmatch(re.split(r"[/\n]", path)[-1]) or TYPES.fullmatch(path):
        return "Forbidden file"
    if kind != b"blob":
        return "Not a normal file"
    if path == WRAPPER:
        return None if hashlib.sha256(data).hexdigest() == WRAPPER_SHA256 else "Not the pinned Gradle wrapper"
    if re.search(r"\.png$", path, re.I):
        return None if complete_png(data) else "Not a complete image"
    if re.search(r"\.webp$", path, re.I):
        return None if complete_webp(data) else "Not a complete image"
    return None if is_text(data) else "Unknown binary file"


def looks_random(word):
    """Digits and letters mixed all over, the way a key is made and a name is not."""
    if word in KNOWN_WORDS:
        return False
    if HEX32.fullmatch(word):
        return True
    plain = re.sub(r"[_-]", "", word)
    if re.fullmatch(r"[0-9a-fA-F]+", plain):
        return False  # commit ids, checksums, UUIDs
    switches = sum(a.isdigit() != b.isdigit() for a, b in zip(plain, plain[1:]))
    counts = collections.Counter(plain)
    entropy = -sum(n / len(plain) * math.log2(n / len(plain)) for n in counts.values())
    return switches >= max(4, len(plain) // 8) and entropy >= 3.6


def looks_like_base64(text):
    """32 or more random bytes. Paths have no digits all over, checksums have no capitals."""
    plain = text.rstrip("=")
    switches = sum(a.isdigit() != b.isdigit() for a, b in zip(plain, plain[1:]))
    return switches >= 5 and all(re.search(kind, plain) for kind in ("[0-9]", "[a-z]", "[A-Z]")) and len(set(plain)) >= 20


def scan_content(files):
    """files: {label: data}. Yields (reason, label, line)."""
    folder = Path(tempfile.mkdtemp(prefix="scan-", dir=ROOT / ".toolchain" / "tmp"))
    try:
        content = folder / "content"
        content.mkdir()
        labels = list(files)
        for number, label in enumerate(labels):
            data = files[label]
            if not is_text(data):
                data = re.sub(rb"[^\x20-\x7e]+", b"\n", data)
            (content / ("%d.txt" % number)).write_bytes(PADDING + data)
        report = folder / "report.json"
        result = subprocess.run(
            [str(ROOT / ".toolchain/bin/gitleaks"), "dir", str(content), "--redact", "--no-banner", "--no-color", "--log-level", "error",
             "--ignore-gitleaks-allow", "--config", str(ROOT / ".gitleaks.toml"), "--report-format", "json", "--report-path", str(report)],
            capture_output=True, text=True)
        if result.returncode not in (0, 1) or not report.exists():
            sys.exit("scan_files.py: gitleaks failed: " + result.stderr)
        for finding in json.loads(report.read_text() or "[]") or []:
            yield "Secret " + finding["RuleID"], labels[int(Path(finding["File"]).stem)], finding["StartLine"] - 1
    finally:
        shutil.rmtree(folder, ignore_errors=True)
    # Room's hash of the tables. Only these exact values are allowed, in any file.
    schemas = [data for (path, _), data in files.items() if path.startswith("app/schemas/")]
    schemas += [path.read_bytes() for path in ROOT.glob("app/schemas/**/*.json")]
    table_hashes = {found.decode() for data in schemas for found in re.findall(rb'"identityHash": "([0-9a-f]{32})"', data)}
    for label, data in files.items():
        if is_text(data):
            for number, line in enumerate(data.decode("utf-8").splitlines(), 1):
                words = [word for word in WORD.findall(line) if word not in table_hashes]
                if any(map(looks_random, words)) or any(map(looks_like_base64, BASE64.findall(line))):
                    yield "Secret random word", label, number


def main():
    if len(sys.argv) != 2 or sys.argv[1] not in ("staged", "history"):
        sys.exit(__doc__)
    (ROOT / ".toolchain" / "tmp").mkdir(parents=True, exist_ok=True)
    found = set()
    files = {}
    with subprocess.Popen(["git", "cat-file", "--batch"], stdin=subprocess.PIPE, stdout=subprocess.PIPE) as reader:
        for blob, path in dict.fromkeys(changed(sys.argv[1])):
            reader.stdin.write(blob.encode() + b"\n")
            reader.stdin.flush()
            header = reader.stdout.readline().split()
            kind, data = header[1], b""
            if kind != b"missing":
                data = reader.stdout.read(int(header[2]) + 1)[:-1]
            reason = problem(kind, data, path)
            if reason:
                found.add((reason, path, 0))
            if path != WRAPPER:
                files[(path, blob)] = data
        reader.stdin.close()
    if sys.argv[1] == "history":
        files[("(commit messages)", "")] = git("log", "--all", "--format=%B")
    found |= {(reason, path, line) for reason, (path, _), line in scan_content(files)}
    for reason, path, line in sorted(found):
        print("%s%s: %s" % (reason, " in line %d" % line if line else "", ascii(path)), file=sys.stderr)
    sys.exit(1 if found else 0)


main()
