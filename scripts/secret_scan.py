#!/usr/bin/env python3
"""Scan tracked source files or staged additions for common credentials."""

import argparse
import re
import subprocess
import sys


PATTERNS = [
    re.compile(r"gh[pousr]_[A-Za-z0-9]{20,}"),
    re.compile(r"github_pat_[A-Za-z0-9_]{20,}"),
    re.compile(r"eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}"),
    re.compile(r"AIza[0-9A-Za-z_-]{20,}"),
    re.compile(r"KGAT_[A-Za-z0-9_-]{10,}"),
    re.compile(r"(?i)\bKAGGLE_KEY\s*[:=]\s*['\"]?[A-Za-z0-9_./+=-]{16,}"),
    re.compile(r"(?i)\b(?:api[_-]?key|access[_-]?token|client[_-]?secret)\s*[:=]\s*['\"][A-Za-z0-9_./+=-]{24,}['\"]"),
    re.compile(r"-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----"),
]


def git_output(*args: str) -> bytes:
    return subprocess.check_output(["git", *args])


def staged_files() -> list[str]:
    raw = git_output("diff", "--cached", "--name-only", "--diff-filter=ACMR", "-z")
    return [path.decode("utf-8", "surrogateescape") for path in raw.split(b"\0") if path]


def tracked_files() -> list[str]:
    raw = git_output("ls-files", "-z")
    return [path.decode("utf-8", "surrogateescape") for path in raw.split(b"\0") if path]


def file_contents(path: str, staged: bool) -> bytes:
    if staged:
        return git_output("show", f":{path}")
    with open(path, "rb") as source:
        return source.read()


def main() -> int:
    parser = argparse.ArgumentParser()
    scope = parser.add_mutually_exclusive_group(required=True)
    scope.add_argument("--all", action="store_true", help="scan all tracked files")
    scope.add_argument("--staged", action="store_true", help="scan staged files")
    args = parser.parse_args()

    failed = False
    for path in (tracked_files() if args.all else staged_files()):
        try:
            content = file_contents(path, args.staged)
            text = content.decode("utf-8")
        except (UnicodeDecodeError, OSError, subprocess.CalledProcessError):
            continue
        for line_number, line in enumerate(text.splitlines(), start=1):
            if any(pattern.search(line) for pattern in PATTERNS):
                print(f"Potential credential detected: {path}:{line_number}", file=sys.stderr)
                failed = True
    if not failed:
        print("Secret scan passed.")
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
