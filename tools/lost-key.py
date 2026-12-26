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
def run(name, dumps, pause):
    lost = 0
    for i in range(6):
        dc.open_app(size, density)
        places = {k: dc.key(k).center for k in ROWS}
        times = []
        for c in WORD:
            k, index = next((k, r.index(c)) for k, r in ROWS.items() if c in r)
            x, y = dc.key(k).center if dumps else places[k]
            dx, dy = MOVES[index]; step = 40 * density // 160
            times.append((c, sh("date +%H:%M:%S.%N")[:12]))
            sh(f"input swipe {x} {y} {x+dx*step} {y+dy*step} 120" if index else f"input tap {x} {y}")
            time.sleep(pause)
        time.sleep(4)
        got = next((r for r in (reading(dc.screen()) for _ in range(5)) if r), "")
        ok = got == WORD
        lost += not ok
        print(f"{name} {i}: {'OK' if ok else 'NG ' + got + ' ' + str(times)}", flush=True)
        if not ok:
            print(sh("dumpsys input | grep -A14 RecentQueue | cut -c1-200", check=False))
        dc.tap(dc.key("確定"))
    print(f"== {name}: 抜けた文 {lost}/6", flush=True)
run("Zenzあり・画面を読みながら", True, 0)
run("Zenzあり・画面を読まない", False, 0.6)
sh("dumpsys battery unplug; settings put global low_power 1")
run("Zenzなし・画面を読みながら", True, 0)
log.flush()
