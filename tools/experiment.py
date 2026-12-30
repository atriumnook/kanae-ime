"""一度だけの計測。画面の読み取りを速くした場合の、続け打ちと機能の確認の時間を比べる"""
import importlib.util, subprocess, sys, time, collections
from pathlib import Path
def load(name, path):
    s = importlib.util.spec_from_file_location(name, path); m = importlib.util.module_from_spec(s); s.loader.exec_module(m); return m
mode, idle, apk, checks = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4:]
sys.argv = ["x", apk, *checks]
spent, count = collections.Counter(), collections.Counter()
class Reader:
    p = None
    def start(self):
        self.p = subprocess.Popen(["adb", "shell", "CLASSPATH=/data/local/tmp/reader.jar:/system/framework/uiautomator.jar app_process / ScreenReader"], stdin=subprocess.PIPE, stdout=subprocess.PIPE)
        while True:
            line = self.p.stdout.readline()
            if line.strip() == b"READY": return
            if not line: raise RuntimeError("reader")
            print("   reader:", line.decode().strip())
    def read(self):
        for _ in range(8):
            try:
                if not self.p or self.p.poll() is not None: self.start()
                self.p.stdin.write(f"{idle}\n".encode()); self.p.stdin.flush()
                head = self.p.stdout.readline().decode().strip()
                n, ms, *why = head.split(" ", 2)
                xml = self.p.stdout.read(int(n)).decode()
                if why: print("   reader:", head)
                if xml.startswith("<"): return xml
            except Exception as e:
                print("   reader failed:", e)
                if self.p: self.p.kill()
                self.p = None
            time.sleep(1)
        raise RuntimeError("画面を読めない")
reader = Reader()
def timed(name, f):
    def g(*a, **k):
        t = time.time()
        try: return f(*a, **k)
        finally: spent[name] += time.time() - t; count[name] += 1
    return g
def patch(d):
    if mode == "fast":
        d.screen = lambda: [d.Node(e) for e in d.ET.fromstring(reader.read()).iter("node")]
    d.screen = timed("画面の読み取り", d.screen)
    old = d.shell
    def shell(c, check=True):
        t = time.time()
        try: return old(c, check)
        finally:
            k = "input" if c.startswith("input") else "shell"
            if "uiautomator" not in c and "ui.xml" not in c: spent[k] += time.time() - t; count[k] += 1
    d.shell = shell
    s = time.sleep
    def settle():
        t = time.time()
        while True:
            l = d.shell("cat /proc/loadavg").split()[0]
            print(f"  {time.time()-t:.0f}s 負荷 {l}", flush=True)
            if float(l) < 4 or time.time() - t > 300: break
            s(10)
        spent["落ち着くのを待つ"] += time.time() - t
    d.settle = settle
if checks and checks[0] == "device":
    d = load("device_check", "tools/device-check.py"); patch(d); mod = d
    names = checks[1:]
    sys.argv = ["x", apk]
    d.main_checks = names
    d.adb("install", "-r", "-t", apk); d.shell("settings put secure show_ime_with_hard_keyboard 1"); d.settle(); d.shell("logcat -c")
    d.select_ime(); d.shell("settings put global x 1", check=False)
    for n in names:
        t = time.time(); ok = d.passes(getattr(d, n)); print(f"## {n}: {'合格' if ok else '不合格'} {time.time()-t:.0f}s", flush=True)
else:
    m = load("typing_check", "tools/typing-check.py"); patch(m.d)
    t = time.time()
    try: m.main()
    except SystemExit as e: print("exit", e)
    print(f"## {checks}: {time.time()-t:.0f}s")
for k, v in spent.most_common(): print(f"## {k}: {v:.0f}s / {count[k]}回")
