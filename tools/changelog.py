#!/usr/bin/env python3
"""从 CHANGELOG.md 提取某个版本的发布说明（供 CI 写 GitHub Release）。

    python3 tools/changelog.py 1.0.0-beta.1            # 打印到 stdout
    python3 tools/changelog.py 1.0.0-beta.1 --out x.md # 写入文件
"""
import re
import sys


def extract(version, changelog_path="CHANGELOG.md"):
    with open(changelog_path, encoding="utf-8") as f:
        text = f.read()
    pattern = re.compile(
        r"^##\s+\[" + re.escape(version) + r"\][^\n]*\n(.*?)(?=^##\s+\[|\Z)",
        re.MULTILINE | re.DOTALL,
    )
    m = pattern.search(text)
    if not m:
        return None
    return m.group(1).strip() + "\n"


def main(argv):
    if len(argv) < 2:
        raise SystemExit(__doc__)
    version = argv[1]
    body = extract(version)
    if body is None:
        raise SystemExit("CHANGELOG.md 里没有版本 " + version)
    out = None
    if len(argv) >= 4 and argv[2] == "--out":
        out = argv[3]
    if out:
        with open(out, "w", encoding="utf-8") as f:
            f.write(body)
        print("wrote " + out)
    else:
        sys.stdout.write(body)


if __name__ == "__main__":
    main(sys.argv)
