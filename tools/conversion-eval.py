#!/usr/bin/env python3
"""変換の正しさを測る問題をそろえ、結果を基準と比べる。進め方は docs/EVAL.md。

使い方:
  tools/conversion-eval.py fetch <問題.json>             公開の問題集を取ってきて、1つの形にそろえる
  tools/conversion-eval.py compare <結果.tsv>            基準と比べる。正解が減っていれば 1 で終わる
  tools/conversion-eval.py accept <結果.tsv>             結果を新しい基準にする
"""
import csv
import hashlib
import json
import sys
import urllib.request
from collections import Counter
from pathlib import Path

HERE = Path(__file__).parent
BASELINE = HERE / "../rust/kanae-core/eval/baseline.tsv"
DAILY = HERE / "../rust/kanae-core/eval/daily.tsv"
RAW = "https://raw.githubusercontent.com/"
# AJIMEE-Bench は CC BY-SA 3.0。どちらの問題も、リポジトリには置かない
AJIMEE = ("azooKey/AJIMEE-Bench/401666cd56d1a570c2021798b64b6da4396bfd45/JWTD_v2/v1/evaluation_items.json",
          "e9eb668fd6aa14b1e26436f429b5550108af0a1dfd443b8cea0bcb3ab3028fca")
HARD = "fangquinlan/KanaKanji-HardBench/efc8e5e6497c5e28f151a8373b0fe5944432ee91/data/"
QUESTIONS = (HARD + "questions.jsonl", "d1a16c3584ba5d5ddebd95f6f86070b59dcc51457983fe47445de92ef579ed48")
ANSWERS = (HARD + "answer_key.jsonl", "ef313e41f3911b2f250b5c1051400739a6ca8c7e4d759169f63ad6cb8d6a1abc")
KEYS = ["問題集", "番号", "側", "Mozc", "AI変換"]


def download(source):
    path, digest = source
    with urllib.request.urlopen(RAW + path, timeout=60) as response:
        data = response.read()
    if hashlib.sha256(data).hexdigest() != digest:
        sys.exit(f"中身が違う: {path}")
    return data.decode()


def fetch(to):
    items = [{"set": "AJIMEE-Bench", "id": i["index"], "context": i["context_text"], "input": i["input"], "expected": i["expected_output"]}
             for i in json.loads(download(AJIMEE))]
    answers = {a["id"]: a["accepted_outputs"] for a in map(json.loads, download(ANSWERS).splitlines())}
    items += [{"set": "HardBench", "id": q["id"], "context": q["context_text"], "input": q["input"], "expected": answers[q["id"]]}
              for q in map(json.loads, download(QUESTIONS).splitlines())]
    for number, line in enumerate(DAILY.read_text().splitlines(), 1):
        reading, *expected = line.split("\t")
        items.append({"set": "普段の文", "id": str(number), "context": "", "input": reading, "expected": expected})
    Path(to).write_text(json.dumps(items, ensure_ascii=False))
    print(dict(Counter(i["set"] for i in items)))


def read(path):
    with open(path, newline="") as f:
        return {(r["問題集"], r["番号"]): r for r in csv.DictReader(f, delimiter="\t", quoting=csv.QUOTE_NONE)}


def count(rows, key):
    return sum(r[key] == "1" for r in rows)


def compare(path):
    old, new = read(BASELINE), read(path)
    if old.keys() != new.keys():
        sys.exit("問題が基準と違う。accept で基準を作り直す")
    print("| 問題集 | 側 | 問題 | Mozc だけ | AI変換あり |\n|---|---|---|---|---|")
    worse = []
    groups = list(dict.fromkeys((r["問題集"], r["側"]) for r in new.values()))
    for group in sorted(groups):
        keys = [k for k, r in new.items() if (r["問題集"], r["側"]) == group]
        a, b = [old[k] for k in keys], [new[k] for k in keys]
        print(f"| {group[0]} | {group[1]} | {len(keys)} | {count(a, 'Mozc')} → {count(b, 'Mozc')} | {count(a, 'AI変換')} → {count(b, 'AI変換')} |")
        # 端末では省電力の間など、Mozc だけの結果も使う
        worse += [f"{group[0]}({group[1]})の{key}" for key in ("Mozc", "AI変換") if count(b, key) < count(a, key)]
    for name, before, after in (("正解でなくなった問題", "1", "0"), ("正解になった問題", "0", "1")):
        changed = [f"{k[0]} {k[1]}: {new[k]['出た文']}" for k in new if old[k]["AI変換"] == before and new[k]["AI変換"] == after]
        print(f"\n{name}: {len(changed)}")
        print("".join(f"- {line}\n" for line in changed), end="")
    if worse:
        sys.exit("\n正解が基準より減った: " + "、".join(worse))
    print("\n合格: どの問題集でも、正解は基準より減っていない")


def accept(path):
    rows = read(path).values()
    BASELINE.write_text("".join("\t".join(line) + "\n" for line in [KEYS, *([r[k] for k in KEYS] for r in rows)]))
    print(f"{len(rows)}問を基準にした")


if __name__ == "__main__":
    commands = {"fetch": fetch, "compare": compare, "accept": accept}
    if len(sys.argv) != 3 or sys.argv[1] not in commands:
        sys.exit(__doc__)
    commands[sys.argv[1]](sys.argv[2])
