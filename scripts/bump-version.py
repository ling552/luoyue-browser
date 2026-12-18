#!/usr/bin/env python3
"""落月浏览器版本号递增（唯一版本来源：app/build.gradle.kts）。

规则（用户定）：
  prerelease  预发布（默认，修 BUG 等）: 只 +1 第三位，如 0.3.26 -> 0.3.27
  release     正式发行版（用户明确说明时）: 第二位 +1、第三位归零，如 0.3.27 -> 0.4.0
  major       大版本（大变化、大更新时）: 第一位 +1、其余归零，如 0.4.0 -> 1.0.0
每次递增 versionCode 也 +1。

用法：
  python3 scripts/bump-version.py prerelease [--dry-run]
"""
from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

BUILD_FILE = Path(__file__).resolve().parent.parent / "app" / "build.gradle.kts"


def bump(version: str, kind: str) -> str:
    major, minor, patch = (int(part) for part in version.split("."))
    if kind == "prerelease":
        patch += 1
    elif kind == "release":
        minor, patch = minor + 1, 0
    elif kind == "major":
        major, minor, patch = major + 1, 0, 0
    else:
        raise ValueError(kind)
    return f"{major}.{minor}.{patch}"


def main() -> int:
    parser = argparse.ArgumentParser(description="落月浏览器版本号递增")
    parser.add_argument("kind", choices=["prerelease", "release", "major"])
    parser.add_argument("--dry-run", action="store_true", help="只打印，不修改文件")
    args = parser.parse_args()

    text = BUILD_FILE.read_text(encoding="utf-8")
    name = re.search(r'versionName\s*=\s*"([^"]+)"', text)
    code = re.search(r"versionCode\s*=\s*(\d+)", text)
    if not name or not code:
        print("找不到 versionName / versionCode: " + str(BUILD_FILE), file=sys.stderr)
        return 1

    old_version, old_code = name.group(1), int(code.group(1))
    new_version, new_code = bump(old_version, args.kind), old_code + 1
    print(f"{old_version} ({old_code}) -> {new_version} ({new_code})")
    if args.dry_run:
        return 0

    text = re.sub(r'(versionName\s*=\s*")[^"]+(")', lambda m: m.group(1) + new_version + m.group(2), text, count=1)
    text = re.sub(r'(versionCode\s*=\s*)\d+', lambda m: m.group(1) + str(new_code), text, count=1)
    BUILD_FILE.write_text(text, encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
