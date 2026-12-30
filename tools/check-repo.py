#!/usr/bin/env python3
"""ビルドしなくてもわかる決まりを確かめる。落ちた決まりは全部出す。

使い方: tools/check-repo.py <比べる元のコミット>
"""
import csv
import re
import subprocess
import sys
import tomllib
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
# これが変わると、APK の中身が変わる
SHIPPED = ("app/src/main/", "app/build.gradle.kts", "app/proguard-rules.pro", "core-ui/src/main/", "core-bridge/src/main/",
           "rust/Cargo", "rust/rust-toolchain.toml", "rust/kanae-core/Cargo.toml", "rust/kanae-core/src/", "rust/kanae-core/data/",
           "gradle/libs.versions.toml", "build.gradle.kts", "native/")
# native/ のうち、APK に入らないもの
NOT_SHIPPED = re.compile(r"\.md$|^native/zenz-bridge/(check\.py|examples\.tsv)$|\.gitignore$")
SECRETS = {
    "秘密鍵": re.compile(r"-----BEGIN [A-Z ]*PRIVATE KEY-----"),
    "PKCS12 らしい長い文字列": re.compile(r"\bMII[A-Za-z0-9+/]{400,}"),
    "GitHub のトークン": re.compile(r"\b(gh[pousr]_[A-Za-z0-9]{30,}|github_pat_\w{30,})"),
    "Claude のプロジェクトへのリンク": re.compile(r"claude\.ai/(code|chat|project)/\w"),
}
KEY_FILES = re.compile(r"\.(keystore|jks|p12|pfx|pem|key)$")


def git(*args, check=True):
    return subprocess.run(["git", *args], cwd=ROOT, check=check, capture_output=True, text=True, errors="replace").stdout


def read(path):
    return (ROOT / path).read_text(encoding="utf-8")


def version(text):
    return int(re.search(r"versionCode = (\d+)", text)[1]), re.search(r'versionName = "([^"]+)"', text)[1]


def versions(base):
    """APK の中身を変えたら版を上げる。同じ版で中身の違う APK があると、端末にどちらが入っているかわからない"""
    code, name = version(read("app/build.gradle.kts"))
    before, _ = version(git("show", f"{base}:app/build.gradle.kts"))
    shipped = [f for f in git("diff", "--name-only", base).splitlines() if f.startswith(SHIPPED) and not NOT_SHIPPED.search(f)]
    if shipped and code <= before:
        yield f"APK に入る {shipped[0]} など {len(shipped)}ファイルを変えたのに、versionCode が {before} から上がっていない"
    if code < before:
        yield f"versionCode が {before} から {code} に下がっている。上書きで入れられない"
    if f"いまは v{name}(" not in read("README.md"):
        yield f"README の「いまは v…」が、versionName の {name} と違う"


def test_names(show, files):
    """試験の名前。ファイルを移しただけなら同じとみなす"""
    names = Counter()
    for file in files:
        if file.endswith(".kt"):
            names.update(re.findall(r"@Test\s+fun\s+(?:`([^`]+)`)", show(file)))
            names.update(re.findall(r"@Test\s+fun\s+(\w+)", show(file)))
        elif file.endswith(".rs"):
            names.update(re.findall(r"#\[test\]\s+fn\s+(\w+)", show(file)))
        elif file in ("tools/device-check.py", "tools/typing-check.py"):
            for group in re.findall(r"(?:everything = |for check in )\(([\w, ]+)\)", show(file)):
                names.update(f"{Path(file).stem}: {name.strip()}" for name in group.split(","))
    return names


def tests(base):
    """試験を消すときは、消した理由をコミットに残す。直す代わりに消して通すのを防ぐ"""
    before = test_names(lambda f: git("show", f"{base}:{f}"), git("ls-tree", "-r", "--name-only", base).splitlines())
    after = test_names(read, git("ls-files").splitlines())
    if not after:
        yield "試験が1つも見つからない"
    excused = set(re.findall(r"^Removed-Test: (.+?) \| \S.*$", git("log", "--format=%B", f"{base}..HEAD"), re.M))
    for name in sorted((before - after).keys() - excused):
        yield f"試験「{name}」がなくなった。わけがあって消すときは、コミットの説明に「Removed-Test: {name} | 理由」と書く"


def baseline(base):
    """変換の正解の基準を下げるときは、理由をコミットに残す。基準のほうを下げて通すのを防ぐ"""
    file = "rust/kanae-core/eval/baseline.tsv"
    before, after = right_answers(git("show", f"{base}:{file}", check=False)), right_answers(read(file))
    excused = set(re.findall(r"^Lowered-Baseline: (.+?) \| \S.*$", git("log", "--format=%B", f"{base}..HEAD"), re.M))
    for name, count in before.items():
        if after[name] < count and name not in excused:
            yield f"基準の {name} が {count} から {after[name]} に減った。わけがあるときは、コミットの説明に「Lowered-Baseline: {name} | 理由」と書く"


def right_answers(text):
    """{問題集(側)のMozcかAI変換: 正解の数}"""
    counts = Counter()
    for row in csv.DictReader(text.splitlines(), delimiter="\t"):
        for key in ("Mozc", "AI変換"):
            counts[f"{row['問題集']}({row['側']})の{key}"] += row[key] == "1"
    return counts


def jobs(_):
    """最後の「test is ok」が、全部のジョブを待っているか。端末の試験を分けた組に、抜けがないか"""
    workflow = read(".github/workflows/ci.yml")
    names = set(re.findall(r"^  ([\w-]+):$", workflow.split("\njobs:\n")[1], re.M))
    waited = re.search(r"^  verdict:\n(?:    .*\n)*?    needs: \[([^]]*)\]", workflow, re.M)
    waited = {n.strip() for n in waited[1].split(",")} if waited else set()
    if names - {"verdict"} != waited:
        yield f"「test is ok」が待っていないジョブがある: {sorted(names - {'verdict'} ^ waited)}"
    for file in sorted((ROOT / ".github").rglob("*.yml")):
        if "continue-on-error" in file.read_text(encoding="utf-8"):
            yield f"{file.relative_to(ROOT)} に、落ちても通す設定 (continue-on-error) がある"
    typing, device = read("tools/typing-check.py"), read("tools/device-check.py")
    split = lambda text: re.findall(r"[^\s,\[\]]+", text)
    paces = re.findall(r'"([^"]+)":', re.search(r"^PACES = \{(.*)\}", typing, re.M)[1])
    written = {
        "typing": [f"{name}/{pace}" if name in ("reading", "returning") else name
                   for name in split(re.search(r"for check in \(([\w, ]+)\)", typing)[1])
                   for pace in (paces if name in ("reading", "returning") else [""])],
        "device": split(re.search(r"everything = \(([\w, ]+)\)", device)[1]),
    }
    for job, checks in written.items():
        found = re.search(rf"^  {job}:\n(?:    .*\n|\n)*?        check:((?: \[.*\]\n)|(?:\n          - .*)+)", workflow, re.M)
        ran = [name for name in split(found[1]) if name != "-"] if found else []
        if sorted(ran) != sorted(checks):
            yield f"{job}-check.py の試験と、CI で動かす組が違う: {sorted(set(ran) ^ set(checks)) or '同じ試験が2回ある'}"


def licenses(_):
    """ライブラリの版を上げたら、ライセンス文も作り直す"""
    text = read("app/src/main/assets/licenses/libraries.txt")
    library = tomllib.loads(read("gradle/libs.versions.toml"))["versions"]
    wanted = {name: library[key] for name, key in (
        ("Jetpack Compose", "composeBom"), ("Activity", "activity"), ("Lifecycle", "lifecycle"), ("SavedState", "savedstate"),
        ("Autofill", "autofill"), ("Kotlin", "kotlin"), ("Java Native Access (JNA)", "jna"))}
    tree = subprocess.run(["cargo", "tree", "--locked", "-p", "kanae-core", "-e", "normal,no-proc-macro", "--target", "aarch64-linux-android",
                           "--prefix", "none", "-f", "{p}"], cwd=ROOT / "rust", check=True, capture_output=True, text=True).stdout
    wanted |= {name: number.lstrip("v") for name, number, *_ in (line.split() for line in tree.splitlines() if line) if name != "kanae-core"}
    for name, number in wanted.items():
        if not re.search(rf"(^|[ 、]){re.escape(name)} {re.escape(number)}(?![\w.])", text, re.M):
            yield f"ライセンス文 libraries.txt に {name} {number} がない。tools/library-licenses.py で作り直す"


def secrets(base):
    """公開のリポジトリなので、鍵や本人用のリンクを入れない。途中のコミットに一度でも入ったら落とす"""
    for file in git("ls-files").splitlines():
        if KEY_FILES.search(file):
            yield f"鍵のファイル {file} がある"
    tracked = git("ls-files", "--", ":!app/src/main/res/font", ":!*.jar").splitlines()
    added = {"いまのファイル": "\n".join((ROOT / f).read_text(encoding="utf-8", errors="replace") for f in tracked)}
    for commit in git("rev-list", "--no-merges", f"{base}..HEAD").split():
        added[f"コミット {commit[:9]}"] = "\n".join(line[1:] for line in git("show", "--format=", "-p", commit).splitlines() if line.startswith("+"))
    for where, text in added.items():
        for what, pattern in SECRETS.items():
            if pattern.search(text):
                yield f"{where}に、{what}がある"


def main():
    base = git("merge-base", sys.argv[1], "HEAD").strip() or sys.exit(f"{sys.argv[1]} が見つからない")
    failed = False
    for rule in (versions, tests, baseline, jobs, licenses, secrets):
        problems = list(rule(base))
        failed |= bool(problems)
        print("OK" if not problems else "NG", rule.__doc__.splitlines()[0])
        for problem in problems:
            print("   ", problem)
    if failed:
        sys.exit(1)


if __name__ == "__main__":
    main()
