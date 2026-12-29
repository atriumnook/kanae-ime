#!/usr/bin/env python3
"""libkanae_mozc.so に入るものの著作権表示とライセンス文を1つにまとめる。MOZC_COMMIT を上げたら作り直す。

使い方: licenses.py <Mozc のソース> <zlib の LICENSE> > app/src/main/assets/licenses/Mozc.txt
"""
import html
import pathlib
import re
import sys

# Mozc の一覧のうち、変換エンジンと辞書には入らないもの
NOT_USED = {"Qt Base", "Windows Implementation Library"}

credits = pathlib.Path(sys.argv[1], "src/data/installer/credits_en.html").read_text(encoding="utf-8")
sections = {}
for part in credits.split('<span class="title">')[1:]:
    title, body = part.split("</span>", 1)
    text = html.unescape(re.sub(r"<[^>]+>", "", body.split("</pre>")[0]))
    text = re.sub(r"\A\s*homepage\s*", "", text)
    sections[html.unescape(title).strip()] = text.strip("\n")

missing = NOT_USED - sections.keys()
if missing or "Mozc" not in sections:
    sys.exit(f"credits_en.html の書き方が変わっている: {missing}")
sections = {k: v for k, v in sections.items() if k not in NOT_USED}
sections["zlib"] = pathlib.Path(sys.argv[2]).read_text(encoding="utf-8").strip()

print("Kanae の変換エンジン(libkanae_mozc.so)は、次のソフトウェアと辞書を含みます。\n")
print("\n".join(f"- {title}" for title in sections))
for title, text in sections.items():
    print(f"\n{'=' * 78}\n{title}\n{'=' * 78}\n\n{text}")
