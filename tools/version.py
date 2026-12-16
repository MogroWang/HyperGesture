#!/usr/bin/env python3
"""版本号算术：x.y.z 正式版末位 9，x.y.z-beta.N 预发布末位 N。

    python3 tools/version.py code 1.0.0-beta.1   -> 10001
    python3 tools/version.py code 1.0.0          -> 10009
"""
import re
import sys

PATTERN = re.compile(r"^(\d+)\.(\d+)\.(\d+)(?:-beta\.([1-8]))?$")


def code(version: str) -> int:
    m = PATTERN.match(version.strip())
    if not m:
        raise SystemExit("无法识别的版本号：%r（应形如 1.0.0 或 1.0.0-beta.1）" % version)
    major, minor, patch, beta = m.groups()
    base = int(major) * 10000 + int(minor) * 100 + int(patch) * 10
    return base + (int(beta) if beta else 9)


if __name__ == "__main__":
    if len(sys.argv) != 3 or sys.argv[1] != "code":
        raise SystemExit("用法：version.py code <version>")
    print(code(sys.argv[2]))
