#!/usr/bin/env python3
"""書いてある試験が、本当に全部動いたかを数える。飛ばした試験や、動かし忘れたファイルがあれば落とす。

使い方: tools/count-tests.py <cargo test の出力> <JUnit の結果のフォルダー>
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def main():
    problems = []
    written = sum(len(re.findall(r"^\s*#\[test\]", f.read_text(encoding="utf-8"), re.M)) for f in (ROOT / "rust/kanae-core").glob("**/*.rs"))
    results = re.findall(r"^test result: \w+\. (\d+) passed; (\d+) failed; (\d+) ignored; \d+ measured; (\d+) filtered out", Path(sys.argv[1]).read_text(encoding="utf-8"), re.M)
    passed, *others = (sum(int(r[i]) for r in results) for i in range(4))
    print(f"Rust: 書いてある {written}件、合格 {passed}件")
    if passed != written or any(others):
        problems.append(f"Rust の試験が全部は動いていない (失敗、無効、除外: {others})")

    ran = {}
    for file in Path(sys.argv[2]).glob("TEST-*.xml"):
        suite = ET.parse(file).getroot()
        bad = sum(int(suite.get(k)) for k in ("failures", "errors", "skipped"))
        ran[suite.get("name").split(".")[-1]] = int(suite.get("tests")) - bad
    sources = [f for d in ("app/src/test", "core-ui/src/test", "core-bridge/src/test", "tools/host-check/src/test") for f in (ROOT / d).rglob("*.kt")]
    total = 0
    for source in sorted(sources):
        count = len(re.findall(r"^\s*@Test\b", source.read_text(encoding="utf-8"), re.M))
        total += count
        if ran.get(source.stem, 0) != count:
            problems.append(f"{source.stem}: 書いてある {count}件のうち、合格は {ran.get(source.stem, 0)}件")
    print(f"Kotlin: 書いてある {total}件、合格 {sum(ran.values())}件")
    if not written or not total:
        problems.append("試験が見つからない")
    if problems:
        sys.exit("\n".join(problems))


if __name__ == "__main__":
    main()
