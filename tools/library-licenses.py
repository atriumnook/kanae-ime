#!/usr/bin/env python3
"""APK に入る Android と Rust のライブラリの著作権表示とライセンス文をまとめる。ライブラリの版を上げたら作り直す。

使い方: tools/library-licenses.py <uniffi-rs の LICENSE> <JNA の native/libffi/LICENSE>
app/src/main/assets/licenses/ の libraries.txt と Rust-Standard-Library.txt を書き換える。
"""
import html
import json
import pathlib
import re
import subprocess
import sys
import tomllib

root = pathlib.Path(__file__).resolve().parent.parent
assets = root / "app/src/main/assets/licenses"
mpl, libffi = (pathlib.Path(p).read_text(encoding="utf-8").strip() for p in sys.argv[1:3])
versions = tomllib.loads((root / "gradle/libs.versions.toml").read_text(encoding="utf-8"))["versions"]


def run(*command):
    return subprocess.run(command, cwd=root / "rust", check=True, capture_output=True, text=True).stdout


def section(title, text):
    return f"\n{'=' * 78}\n{title}\n{'=' * 78}\n\n{text}\n"


# libkanae_core.so に入る crate。ビルドのときだけ使うものは除く
tree = run("cargo", "tree", "-p", "kanae-core", "-e", "normal,no-proc-macro",
           "--target", "aarch64-linux-android", "--prefix", "none", "-f", "{p}")
linked = {tuple(line.split()[:2]) for line in tree.splitlines() if line}
packages = [p for p in json.loads(run("cargo", "metadata", "--format-version", "1"))["packages"]
            if (p["name"], "v" + p["version"]) in linked and p["name"] != "kanae-core"]

apache = None
texts, uniffi = {}, []
for p in sorted(packages, key=lambda p: p["name"]):
    name = f"{p['name']} {p['version']} ({p['repository']})"
    folder = pathlib.Path(p["manifest_path"]).parent
    if p["license"] == "MPL-2.0":
        uniffi.append(name)
        continue
    # 選べるものは MIT を選ぶ。1つしかないものは LICENSE に入っている
    file = next((f for f in (folder / "LICENSE-MIT", folder / "LICENSE") if f.exists()), None)
    if file is None or not re.search(r"\b(MIT|ISC)\b", p["license"]):
        sys.exit(f"ライセンス文を選べない: {name} {p['license']}")
    texts.setdefault(file.read_text(encoding="utf-8").strip(), []).append(name)
    if p["name"] == "serde":
        apache = (folder / "LICENSE-APACHE").read_text(encoding="utf-8").strip("\n")

out = "Kanae は、変換エンジンなどのほかに、次のライブラリを含みます。\n"
out += section("Android と Kotlin のライブラリ", f"""\
- AndroidX: Jetpack Compose {versions['composeBom']}、Activity {versions['activity']}、Lifecycle {versions['lifecycle']}、\
SavedState {versions['savedstate']}、Autofill {versions['autofill']} と、それらが使う AndroidX のライブラリ
  Copyright The Android Open Source Project
- Kotlin {versions['kotlin']}、kotlinx.coroutines、kotlinx.serialization
  Copyright JetBrains s.r.o. and contributors
- JSpecify
  Copyright The JSpecify Authors
- Guava ListenableFuture
  Copyright The Guava Authors
- Java Native Access (JNA) {versions['jna']}
  Copyright Timothy Wall and contributors
  Apache License 2.0 と LGPL 2.1 以降のうち、Apache License 2.0 を選んで使っています。

どれも Apache License 2.0 で配布されています。全文は次のとおりです。

{apache}""")
out += section("libffi(JNA に含まれる)", libffi)
out += section("UniFFI", "\n".join(f"- {name}" for name in uniffi) + f"""

Mozilla Public License 2.0 で配布されています。Kanae は変更せずに使っています。
ソースコードは https://github.com/mozilla/uniffi-rs/tree/v{uniffi[0].split()[1]} で入手できます。

{mpl}""")
for text, names in sorted(texts.items(), key=lambda item: item[1]):
    out += section("\n".join(names), text)
(assets / "libraries.txt").write_text(out, encoding="utf-8")

page = pathlib.Path(run("rustc", "--print", "sysroot").strip(), "share/doc/rust/COPYRIGHT-library.html")
body = page.read_text(encoding="utf-8").split("</head>")[-1]
plain = html.unescape(re.sub(r"<[^>]+>", "", body))
plain = "\n".join(line.rstrip() for line in plain.splitlines())
(assets / "Rust-Standard-Library.txt").write_text(re.sub(r"\n{3,}", "\n\n", plain).strip() + "\n", encoding="utf-8")
