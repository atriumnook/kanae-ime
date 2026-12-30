#!/usr/bin/env python3
"""絵文字・顔文字・記号の一覧を作る。元のデータの版を上げたら作り直す。

使い方: symbols.py <Mozc のソース> <emojibase-data を広げた所> > app/src/main/assets/symbols.tsv
1行が1つの分類で、種類、分類の名前、中身をタブで区切る。
"""
import json
import pathlib
import sys

EMOJI = {0: "顔", 1: "人", 3: "動物・自然", 4: "食べ物", 5: "場所・乗り物", 6: "行事・遊び", 7: "物", 8: "マーク", 9: "旗"}
KAOMOJI = {"SMILE": "笑う", "SADNESS": "悲しい", "SWEAT": "焦る", "DISPLEASURE": "怒る", "SURPRISE": "驚く", "OTHER": "そのほか"}
SYMBOL = {"GENERAL": "よく使う", "PARENTHESIS": "かっこ・罫線", "ARROW": "矢印・番号", "MATH": "単位・数学", "HALF": "約物"}

data = pathlib.Path(sys.argv[1], "src/data")


def rows(name):
    for line in (data / name).read_text(encoding="utf-8").splitlines():
        if line.strip() and not line.startswith("#"):
            yield line.split("\t")


def grouped(names, pairs):
    """分類ごとに、出てきた順で重なりなく集める"""
    groups = {key: {} for key in names}
    for item, categories in pairs:
        key = categories.split(" ")[0]
        if key in groups and item.strip():
            groups[key][item] = None
    return [(names[key], list(items)) for key, items in groups.items()]


emoji = json.loads(pathlib.Path(sys.argv[2], "ja/data.json").read_text(encoding="utf-8"))
emoji.sort(key=lambda e: e.get("order", 0))
sections = {
    "絵文字": [(label, [e["emoji"] for e in emoji if e.get("group") == group]) for group, label in EMOJI.items()],
    "顔文字": grouped(
        KAOMOJI,
        [(r[0], r[2]) for r in rows("emoticon/emoticon.tsv") if len(r) > 2] + [(r[0], r[1]) for r in rows("emoticon/categorized.tsv")],
    ),
    "記号": grouped(SYMBOL, [(r[0], r[1]) for r in rows("symbol/categorized.tsv")]),
}
for kind, groups in sections.items():
    for label, items in groups:
        if not items:
            sys.exit(f"{kind}の「{label}」が空。元のデータの書き方が変わっている")
        print(kind, label, *items, sep="\t")
