"""記録した呼び出しを、同じ順でもう一度計算し、1文あたりの時間を測る。

使い方: python3 -I replay.py <.so> <モデル> <記録>
"""
import ctypes as C, json, statistics, sys, time


class Limit(C.Structure):
    _fields_ = [("ms", C.c_int32), ("stop", C.c_void_p)]


lib = C.CDLL(sys.argv[1])
lib.kanae_zenz_open.restype = C.c_void_p
lib.kanae_zenz_open.argtypes = [C.c_char_p, C.c_int]
lib.kanae_zenz_read.argtypes = [C.c_void_p, C.c_char_p, C.c_char_p, C.c_void_p, Limit]
lib.kanae_zenz_score.argtypes = [C.c_void_p, C.c_char_p, C.c_char_p, C.c_char_p, C.c_size_t, C.c_int, C.c_void_p, Limit]
NO_LIMIT = Limit(60000, None)


h = lib.kanae_zenz_open(sys.argv[2].encode(), 0)
assert h
totals, last = [], None
for line in open(sys.argv[3], newline="\n"):
    kind, prompt, *rest = line.rstrip("\n").split("\x1e")[:-1]
    if prompt != last:
        totals.append(0)
        last = prompt
    if kind == "read":
        out = (C.c_float * (len(rest[0].encode()) + 1))()
        start = time.perf_counter()
        lib.kanae_zenz_read(h, prompt.encode(), rest[0].encode(), out, NO_LIMIT)
    else:
        prefix, candidates, ends = rest
        count = candidates.count("\x1f") + 1
        out = (C.c_float * count)()
        start = time.perf_counter()
        lib.kanae_zenz_score(h, prompt.encode(), prefix.encode(), candidates.encode(), count, int(ends), out, NO_LIMIT)
    totals[-1] += (time.perf_counter() - start) * 1000
totals.sort()
at = lambda p: totals[(len(totals) - 1) * p // 100]
within = sum(t <= 300 for t in totals) * 100 // len(totals)
print(f"{len(totals)}文、半分は {at(50):.0f} ms、95% は {at(95):.0f} ms まで、0.3秒に収まる文 {within}%")
