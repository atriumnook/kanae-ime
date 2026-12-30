#!/usr/bin/env python3
"""変えた行をわざと壊し、試験が気づくかを調べる。気づかない所が1つでもあれば落ちる。

使い方: tools/mutation-check.py <比べる元のコミット> [rust|kotlin]

「不等号を逆にする」「呼び出しを消す」のような壊し方を1つずつ当て、そのたびに試験を動かす。どれも落ちなければ、
その行が間違っていても試験では見つからない、ということになる。試験を足すか、消してよいコードなら消す。
壊しても動きが変わらない所と、わざと試験しない所は、その行か1つ上の行に「// 試験なし: 理由」と書く。

Kotlin で調べるのは、画面の部品 (@Composable) がないファイルだけ。画面の部品は、コンパイラが足す分岐が多くて見分けられない。
"""
import os
import re
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
HOST = ROOT / "tools/host-check"
KOTLIN = ["app/src/main/kotlin", "core-ui/src/main/kotlin", "core-bridge/src/main/kotlin"]
ANDROID_ONLY = "app/src/main/kotlin/app/kanae/ime/android/"  # PC では動かない
# data class などで、コンパイラが作るもの
GENERATED = re.compile(r"^(hashCode|toString|equals|copy(\$default)?|component\d+|values|valueOf|<clinit>)$")
MARK = re.compile(r"//\s*試験なし[:：]\s*\S")


def git(*args):
    return subprocess.run(["git", *args], cwd=ROOT, check=True, capture_output=True, text=True).stdout


def changed_lines(base, paths):
    """{ファイル: 足したか変えた行の番号}"""
    lines, file = {}, None
    for line in git("diff", "-U0", "--no-color", "--no-ext-diff", base, "--", *paths).splitlines():
        if line.startswith("+++ "):
            file = line[6:] if line.startswith("+++ b/") else None
        elif file and (hunk := re.match(r"@@ -\S+ \+(\d+)(?:,(\d+))? @@", line)):
            start, count = int(hunk[1]), int(hunk[2] or 1)
            lines.setdefault(file, set()).update(range(start, start + count))
    return lines


def is_marked(file, line):
    text = (ROOT / file).read_text(encoding="utf-8").splitlines()
    above = text[line - 2].strip() if line >= 2 else ""
    return bool(MARK.search(text[line - 1]) or (above.startswith("//") and MARK.search(above)))


def rust(base):
    """(調べた数, [(ファイル, 行, 壊し方)])"""
    diff = git("diff", "--relative=rust", base, "--", "rust/kanae-core/src")
    if not diff:
        return 0, []
    with tempfile.TemporaryDirectory() as work:
        (Path(work) / "changes.diff").write_text(diff, encoding="utf-8")
        run = subprocess.run(
            ["cargo", "mutants", "-p", "kanae-core", "--in-diff", f"{work}/changes.diff", "-j", "2", "--no-shuffle", "--output", work],
            cwd=ROOT / "rust")
        # 2 は見逃しあり、3 は時間切れあり(壊すと終わらなくなるので、気づいたのと同じ)。ほかは、調べること自体の失敗
        if run.returncode not in (0, 2, 3):
            sys.exit(f"cargo mutants が動かない (終了コード {run.returncode})")
        out = Path(work) / "mutants.out"
        if not out.exists():
            return 0, []
        read = lambda name: (out / name).read_text(encoding="utf-8").splitlines() if (out / name).exists() else []
        missed = [re.match(r"(.+?):(\d+):\d+: (.*)", line).groups() for line in read("missed.txt")]
        total = sum(len(read(name)) for name in ("missed.txt", "caught.txt", "timeout.txt"))
    return total, [(f"rust/{file}", int(line), what) for file, line, what in missed]


def kotlin(base):
    lines = {}
    for file, changed in changed_lines(base, KOTLIN).items():
        path = ROOT / file
        if file.startswith(ANDROID_ONLY) or not path.exists():
            continue
        if "androidx.compose.runtime.Composable\n" not in path.read_text(encoding="utf-8"):
            lines[file] = changed
    classes = []
    for file in lines:
        text = (ROOT / file).read_text(encoding="utf-8")
        package = re.search(r"^package (\S+)", text, re.M)[1]
        names = re.findall(r"^(?:[a-z]+ )*(?:class|object|interface) (\w+)", text, re.M) + [Path(file).stem + "Kt"]
        classes += [f"{package}.{name}{inner}" for name in names for inner in ("", "$*")]
    if not classes:
        return 0, []
    report = HOST / "build/mutation"
    shutil.rmtree(report, ignore_errors=True)
    gradle = os.environ.get("GRADLE", str(ROOT / "gradlew")).split()
    subprocess.run([*gradle, "-p", str(HOST), "mutation", f"-PmutationClasses={','.join(classes)}", "--console=plain"], cwd=ROOT, check=True)
    by_name = {Path(file).name: file for file in lines}
    assert len(by_name) == len(lines), "同じ名前のファイルがあり、結果を見分けられない"
    total, missed = 0, []
    for mutation in ET.parse(report / "mutations.xml").getroot():
        found = {child.tag: child.text or "" for child in mutation}
        file, line = by_name.get(found["sourceFile"]), int(found["lineNumber"])
        if not file or line not in lines[file] or GENERATED.match(found["mutatedMethod"]):
            continue
        if "Composer;" in found["methodDescription"] or "kotlin/jvm/internal/Intrinsics" in found["description"]:
            continue
        # コルーチンのために、コンパイラが足すもの
        if "kotlin/ResultKt::throwOnFailure" in found["description"] or (found["mutatedMethod"] == "invokeSuspend" and found["mutator"].endswith("NullReturnValsMutator")):
            continue
        # 値を持つだけのプロパティ
        source = (ROOT / file).read_text(encoding="utf-8").splitlines()
        if found["mutatedMethod"].startswith("get") and "get()" not in source[line - 1] and "ReturnVals" in found["mutator"].replace("PrimitiveReturns", "ReturnVals"):
            continue
        total += 1
        if mutation.get("status") in ("SURVIVED", "NO_COVERAGE"):
            missed.append((file, line, found["description"]))
    return total, missed


def main():
    base, only = git("merge-base", sys.argv[1], "HEAD").strip(), sys.argv[2:]
    if not only:
        only = ["rust", "kotlin"]
    report, failed = [], False
    for name in only:
        total, missed = {"rust": rust, "kotlin": kotlin}[name](base)
        missed = set(missed)
        unmarked = sorted(m for m in missed if not is_marked(*m[:2]))
        failed |= bool(unmarked)
        report.append(f"{name}: {total}か所を壊し、気づかなかったのは {len(unmarked)}か所(ほかに、理由を書いて外したもの {len(missed) - len(unmarked)}か所)")
        report += [f"- `{file}:{line}` {what}" for file, line, what in unmarked]
    print("\n".join(report))
    if summary := os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(summary, "a", encoding="utf-8") as f:
            f.write("### 壊して確かめる\n\n" + "\n\n".join(r for r in report if not r.startswith("-")) + "\n\n" + "\n".join(r for r in report if r.startswith("-")) + "\n")
    if failed:
        sys.exit("壊しても試験が気づかない所がある")


if __name__ == "__main__":
    main()
