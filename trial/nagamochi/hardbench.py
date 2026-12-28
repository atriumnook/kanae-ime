"""KanaKanji-HardBench の問題を、AJIMEE-Bench と同じ形に直す。使い方: python3 -I hardbench.py <questions> <answers> <出力>"""
import json, sys

rows = lambda path: [json.loads(line) for line in open(path) if line.strip()]
answers = {a["id"]: a["accepted_outputs"] for a in rows(sys.argv[2])}
items = [
    {"context_text": q["context_text"], "input": q["input"], "expected_output": answers[q["id"]]}
    for q in rows(sys.argv[1])
]
json.dump(items, open(sys.argv[3], "w"), ensure_ascii=False)
print(len(items), "問")
