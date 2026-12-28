"""記録した呼び出しを同じ順で計算し直し、1回の選び直しにかかる時間とメモリを測る。
使い方: python3 -I replay.py <.so> <モデル> <記録> <時間切れ ms>"""
import ctypes as C, sys, time


class Limit(C.Structure):
    _fields_ = [("ms", C.c_int32), ("stop", C.c_void_p)]


P, S = C.c_void_p, C.c_char_p
lib = C.CDLL(sys.argv[1])
abi = lib.kanae_zenz_abi()
lib.kanae_zenz_open.restype, lib.kanae_zenz_open.argtypes = P, [S, C.c_int]
lib.kanae_zenz_read.argtypes = [P, S, S, P, Limit] if abi == 1 else [P, S, S, S, P, Limit]
lib.kanae_zenz_score.argtypes = [P, S, S, S, C.c_size_t, C.c_int, P, Limit]
NO_LIMIT, limit = Limit(60000, None), int(sys.argv[4])
h = lib.kanae_zenz_open(sys.argv[2].encode(), 0)
assert h
totals, last, failed = [], None, 0
for line in open(sys.argv[3], newline="\n"):
    kind, prompt, prefix, body, *ends = line.rstrip("\n").split("\x1e")[:-1]
    if prompt != last:
        totals.append(0)
        last = prompt
    p, x, b = prompt.encode(), prefix.encode(), body.encode()
    count = body.count("\x1f") + 1
    out = (C.c_float * (len(b) + 1))()
    start = time.perf_counter()
    if kind == "score":
        ok = lib.kanae_zenz_score(h, p, x, b, count, int(ends[0]), out, NO_LIMIT)
    elif abi == 1:
        ok = lib.kanae_zenz_read(h, p, b, out, NO_LIMIT)
    else:
        ok = lib.kanae_zenz_read(h, p, x, b, out, NO_LIMIT)
    totals[-1] += (time.perf_counter() - start) * 1000
    failed += ok != 1
status = dict(l.split(":", 1) for l in open("/proc/self/status") if ":" in l)
mb = {k: int(status[k].split()[0]) // 1024 for k in ("VmHWM", "RssAnon", "RssFile")}
totals.sort()
at = lambda q: totals[(len(totals) - 1) * q // 100]
print(f"{len(totals)}回、半分は {at(50):.0f} ms、95% は {at(95):.0f} ms まで、{limit} ms に収まる {sum(t <= limit for t in totals) * 100 // len(totals)}%、失敗 {failed}、メモリ MB {mb}")
