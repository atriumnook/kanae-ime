"""一度だけの確認。空白の長押しで3つ左へ動かす速さを変え、入力欄で実際に動いた数を数える"""
import collections, importlib.util, sys, time
s = importlib.util.spec_from_file_location("t", "tools/typing-check.py"); t = importlib.util.module_from_spec(s); s.loader.exec_module(t)
sys.argv = ["x", "kanae.apk", "none"]
try: t.main()
except SystemExit as e: print(e)
d = t.d
for ms in (15, 40, 120, 300, 900):
    moved = collections.Counter()
    finger = t.fresh(*d.PHONE, 15)
    for n in range(12):
        finger.random.seed(n)
        finger.type("あいうえお", 170); finger.tap("確定", 200); finger.rest(600)
        finger.stroke("空白", [(0, 0), (-49, 3)], ms, hold=480)
        finger.rest(400); finger.type("ん", 170); finger.tap("確定", 200); finger.play()
        time.sleep(0.6)
        got = t.text(); moved[5 - got.index("ん")] += 1
        for _ in range(3):  # 末尾へ
            finger.stroke("空白", [(0, 0), (49, 3)], 900, hold=480); finger.rest(300)
        finger.play(); time.sleep(0.3)
        d.open_app(*d.PHONE); time.sleep(0.5)
    print(f"## {ms}ms で3つ分滑らせた: 動いた数 {dict(moved)}", flush=True)
