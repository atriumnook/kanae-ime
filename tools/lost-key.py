"""一時的な調査: 打鍵が抜ける条件を探す"""
import re, subprocess, sys, time
import types
dc = types.ModuleType("dc")
exec(compile(open("tools/device-check.py").read().removesuffix("\nmain()\n"), "dc", "exec"), dc.__dict__)
sh = dc.shell
size, density = dc.PHONE
dc.adb("install", "-r", "-t", sys.argv[1])
dc.adb("root", check=False); time.sleep(5); dc.adb("wait-for-device")
for t in ("InputDispatcherInboundEvent", "InputDispatcherDroppedEventsVerbose", "InputDispatcherOutboundEvent", "InputDispatcherDispatchCycle"):
    sh(f"setprop log.tag.{t} DEBUG", check=False)
sh("settings put secure show_ime_with_hard_keyboard 1")
sh("logcat -G 16M", check=False)
print(sh("wm size; wm density; settings get secure navigation_mode; nproc; getprop ro.build.type"))
log = open("full.log", "w")
subprocess.Popen(["adb", "logcat", "-v", "time"], stdout=log)
WORD = "ここにはきものをおいてはいけない"
MOVES = [(0, 0), (-1, 0), (0, -1), (1, 0), (0, 1)]
ROWS = {"あ": "あいうえお", "か": "かきくけこ", "な": "なにぬねの", "は": "はひふへほ", "ま": "まみむめも", "た": "たちつてと", "わ": "わをんー"}
def reading(nodes):
    found = [n for n in nodes if n.package == dc.PACKAGE and n.type.endswith("TextView") and re.fullmatch("[ぁ-んー]{3,}", n.text) and n.box[0] < 60]
    return found[0].text if found else None

def sentence(i):
    dc.open_app(size, density)
    seen = []
    old = dc.shell
    def watched(command, check=True):
        out = old(command, check)
        if command.startswith(("input swipe", "input tap")):
            seen.append((old("date +%H:%M:%S.%N")[:12], command, old("dumpsys input | grep -A12 RecentQueue | cut -c1-260", False)))
        return out
    dc.shell = watched
    try:
        dc.press_all("ここて", density); dc.tap(dc.key("濁点・半濁点・小文字"))
        dc.press_all("はきものをぬく", density); dc.tap(dc.key("濁点・半濁点・小文字"))
    finally:
        dc.shell = old
    want = "ここではきものをぬぐ"
    time.sleep(4)
    got = next((r for r in (reading(dc.screen()) for _ in range(6)) if r), "")
    print(f"{i}: {'OK' if got == want else 'NG ' + got}", flush=True)
    if got != want:
        n = next((k for k, (a, b) in enumerate(zip(got, want)) if a != b), len(got))
        for at, command, queue in seen[max(0, n - 1):n + 4]:
            print(at, command); print(queue)
        log.flush(); time.sleep(1)
        lines = open("full.log", errors="replace").read().splitlines()
        first = seen[max(0, n - 1)][0][:8]
        near = [l for l in lines if first <= l[6:14]]
        print("\n".join(l[:260] for l in near[:500]), flush=True)
    dc.tap(dc.key("確定"))
    return got != want

lost = total = 0
dc.start()
end = time.time() + 27 * 60
while time.time() < end and lost < 3:
    dc.zenz()
    for _ in range(3):
        total += 1
        lost += sentence(total)
print(f"== 抜けた文 {lost}/{total}")
