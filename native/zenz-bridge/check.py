"""途中の状態を使い回した計算が、初めから計算したときと同じ値になることを確かめる。

使い方: python3 -I native/zenz-bridge/check.py <libkanae_zenz.so> <モデル>
打ち足す、消す、読みの途中を替える、候補を比べる、計算を途中でやめる、を乱数の順で行う。
量子化したモデルは、まとめて計算する字数でも値が少し変わる。許す差は、替えるかどうかの境目(MARGIN)より小さくしてある。
"""
import ctypes as C, random, sys

ALLOWED = 0.8


class Limit(C.Structure):
    _fields_ = [("ms", C.c_int32), ("stop", C.c_void_p)]


lib = C.CDLL(sys.argv[1])
text = C.c_char_p
lib.kanae_zenz_open.restype = C.c_void_p
lib.kanae_zenz_open.argtypes = [text, C.c_int]
lib.kanae_zenz_close.argtypes = [C.c_void_p]
lib.kanae_zenz_read.argtypes = [C.c_void_p, text, text, text, C.c_void_p, Limit]
lib.kanae_zenz_score.argtypes = [C.c_void_p, text, text, text, C.c_size_t, C.c_int, C.c_void_p, Limit]


def open_model():
    h = lib.kanae_zenz_open(sys.argv[2].encode(), 0)
    assert h
    return h


def read(h, prompt, prefix, body, ms=60_000):
    out = (C.c_float * (len(body.encode()) + 1))()
    ok = lib.kanae_zenz_read(h, prompt.encode(), prefix.encode(), body.encode(), out, Limit(ms, None))
    return list(out) if ok else None


def score(h, prompt, prefix, candidates, ends, ms=60_000):
    out = (C.c_float * len(candidates))()
    joined = "\x1f".join(candidates).encode()
    ok = lib.kanae_zenz_score(h, prompt.encode(), prefix.encode(), joined, len(candidates), ends, out, Limit(ms, None))
    return list(out) if ok else None


rng = random.Random(3)
word = lambda chars, low, high: "".join(rng.choice(chars) for _ in range(rng.randint(low, high)))
KANA, KANJI = "アイウエオカキクケコサシスセソタチツテト", "一丁七万丈三上下不与世両並中人今仕会"
used, reading, context = open_model(), "", word(KANJI, 10, 30)
worst, calls, stopped = 0, 0, 0
for step in range(12):
    kind = rng.random()
    if kind < 0.15:
        reading = reading[:-2]
    elif kind < 0.3:
        reading = reading[:-1] + "ガ"
    elif kind < 0.4:
        context, reading = context + word(KANJI, 1, 4), ""
    reading += word(KANA, 1, 2)
    prompt = f"\uee02{context}\uee00{reading}\uee01"
    parts = [word(KANJI, 1, 3) for _ in range(rng.randint(1, 4))]
    work = [(read, prompt, "", "".join(parts))]
    for i in range(len(parts)):
        candidates = [word(KANJI, 1, 4) for _ in range(rng.randint(2, 8))]
        work.append((score, prompt, "".join(parts[:i]), candidates, int(i + 1 == len(parts))))
    work.append((read, prompt, parts[0], "".join(parts[1:])))
    for f, *args in work:
        # 途中でやめたあとも、値は変わらない
        if rng.random() < 0.3:
            stopped += f(used, *args, ms=rng.randint(1, 15)) is None
        fresh = open_model()
        got, expected = f(used, *args), f(fresh, *args)
        lib.kanae_zenz_close(fresh)
        assert got and expected, args
        worst = max(worst, max(abs(a - b) for a, b in zip(got, expected)))
        calls += 1
print(f"{calls} 回、途中でやめたのは {stopped} 回、最大の差 {worst:.3f}")
assert worst < ALLOWED
