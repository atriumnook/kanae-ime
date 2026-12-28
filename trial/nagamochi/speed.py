"""モデルの部品だけの速さとメモリを測る。Mozc は使わない。端末での速さは測れない。

使い方: python3 -I speed.py <.so> <モデル> <evaluation_items.json>
"""
import ctypes as C, json, sys, time


class Limit(C.Structure):
    _fields_ = [("ms", C.c_int32), ("stop", C.c_void_p)]


lib = C.CDLL(sys.argv[1])
lib.kanae_zenz_open.restype = C.c_void_p
lib.kanae_zenz_open.argtypes = [C.c_char_p, C.c_int]
lib.kanae_zenz_read.argtypes = [C.c_void_p, C.c_char_p, C.c_char_p, C.c_void_p, Limit]
lib.kanae_zenz_score.argtypes = [C.c_void_p, C.c_char_p, C.c_char_p, C.c_char_p, C.c_size_t, C.c_int, C.c_void_p, Limit]
NO_LIMIT = Limit(60000, None)


failed = 0


def memory():
    lines = dict(l.split(":", 1) for l in open("/proc/self/status") if ":" in l)
    return {k: int(lines[k].split()[0]) // 1024 for k in ("VmHWM", "VmRSS", "RssAnon", "RssFile")}


def timed(f):
    start = time.perf_counter()
    f()
    return (time.perf_counter() - start) * 1000


def summary(times):
    times = sorted(times)
    at = lambda p: times[(len(times) - 1) * p // 100]
    return f"半分は {at(50):.0f} ms、95% は {at(95):.0f} ms まで({len(times)}回)"


print("始める前のメモリ MB", memory())
start = time.perf_counter()
h = lib.kanae_zenz_open(sys.argv[2].encode(), 0)
assert h
print(f"読み込み {(time.perf_counter() - start) * 1000:.0f} ms、メモリ MB", memory())


def read(prompt, text):
    out = (C.c_float * (len(text.encode()) + 1))()
    global failed
    failed += lib.kanae_zenz_read(h, prompt.encode(), text.encode(), out, NO_LIMIT) != 1


def score(prompt, prefix, candidates, ends):
    out = (C.c_float * len(candidates))()
    joined = "\x1f".join(candidates).encode()
    global failed
    failed += lib.kanae_zenz_score(h, prompt.encode(), prefix.encode(), joined, len(candidates), ends, out, NO_LIMIT) != 1


items = json.load(open(sys.argv[3]))[:int(sys.argv[4]) if len(sys.argv) > 4 else 100]
reads, scores, typing = [], [], []
for item in items:
    context, answer = item["context_text"][-40:], item["expected_output"][0]
    if " " in answer:
        continue
    head = (f"\uee02{context}" if context else "") + "\uee00"
    prompt = head + item["input"] + "\uee01"
    reads.append(timed(lambda: read(prompt, answer)))
    # 文の真ん中の語を6つの候補で比べ、続けて文の終わりの語を比べる
    for at, ends in ((len(answer) // 2, 0), (max(len(answer) - 3, 0), 1)):
        word = answer[at:at + 3]
        candidates = [word, word[:1], word[:2], word + "の", "の" + word, "候補"]
        scores.append(timed(lambda: score(prompt, answer[:at], candidates, ends)))
for item in items[:15]:
    context, answer, reading = item["context_text"][-40:], item["expected_output"][0], item["input"]
    if " " in answer:
        continue
    head = (f"\uee02{context}" if context else "") + "\uee00"
    # 1文字打つたびに、そこまでの変換結果を読む
    for n in range(1, len(reading) + 1):
        text = answer[:max(1, len(answer) * n // len(reading))]
        typing.append(timed(lambda: read(head + reading[:n] + "\uee01", text)))
print("文全体を初めて読む:", summary(reads))
print("6つの候補を比べる:", summary(scores))
print("1文字打つたびに読む:", summary(typing))
print("計算できなかった回数:", failed)
print("終わったあとのメモリ MB", memory())
