#!/usr/bin/env python3
"""つながっている端末かエミュレーターに APK を入れ、実際に押して入力を確かめる。

使い方: tools/device-check.py <apk>
画面の大きさを変えるので、普段使いの端末ではなくエミュレーター向け。
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = "app.kanae.ime"
IME = f"{PACKAGE}/.android.KanaeInputMethodService"
PHONE = ("1080x2340", 480)  # Galaxy S24 相当: 最小幅 360dp
TABLET = ("1752x2800", 340)  # Galaxy Tab S9+ 相当: 最小幅 824dp


def adb(*args, check=True):
    run = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=180)
    if check and run.returncode:
        raise RuntimeError(f"adb {' '.join(args)}: {run.stdout}{run.stderr}")
    return run.stdout.strip()


def shell(command, check=True):
    return adb("shell", command, check=check)


class Node:
    def __init__(self, element):
        self.text = element.get("text", "")
        self.description = element.get("content-desc", "")
        self.type = element.get("class", "")
        self.package = element.get("package", "")
        self.box = [int(n) for n in re.findall(r"-?\d+", element.get("bounds", ""))]

    @property
    def center(self):
        left, top, right, bottom = self.box
        return (left + right) // 2, (top + bottom) // 2


def screen():
    for _ in range(5):
        shell("rm -f /sdcard/ui.xml; uiautomator dump --windows /sdcard/ui.xml", check=False)
        xml = shell("cat /sdcard/ui.xml", check=False)
        if xml.startswith("<"):
            return [Node(e) for e in ET.fromstring(xml).iter("node")]
        time.sleep(1)
    raise RuntimeError("画面を読めない")


def wait(what, find, seconds=30):
    end = time.time() + seconds
    while True:
        nodes = screen()
        found = find(nodes)
        if found:
            return found
        if time.time() > end:
            for n in nodes:
                if n.text or n.description:
                    print("   ", n.package, n.type, repr(n.text), repr(n.description), n.box)
            raise AssertionError(f"{what} が見つからない")
        time.sleep(0.5)


def key(name):
    return wait(f"キー {name}", lambda ns: next((n for n in ns if n.description == name and n.package == PACKAGE), None))


def fields(nodes):
    return [n for n in nodes if n.type == "android.widget.EditText"]


def expect_text(index, expected):
    wait(f"欄{index + 1}の「{expected}」", lambda ns: len(fields(ns)) > index and fields(ns)[index].text == expected, 15)
    print(f"  欄{index + 1}: {expected}")


def tap(node):
    x, y = node.center
    shell(f"input tap {x} {y}")


def flick(name, dx, dy, density):
    x, y = key(name).center
    step = 40 * density // 160
    shell(f"input swipe {x} {y} {x + dx * step} {y + dy * step} 120")


def candidate(text):
    # 入力欄と同じ文字のことがあるので、欄は除く
    return wait(f"候補 {text}", lambda ns: next(
        (n for n in ns if n.text == text and n.type != "android.widget.EditText"), None))


def select_ime():
    # 導入の直後は、システムがキーボードの一覧を作り直し終えていないことがある
    for _ in range(30):
        shell(f"ime enable {IME}; ime set {IME}", check=False)
        if shell("settings get secure default_input_method") == IME:
            return
        time.sleep(2)
    raise AssertionError("Kanae をキーボードとして選べない")


def expect_ime():
    current = shell("settings get secure default_input_method")
    assert current == IME, f"別のキーボードに移っている: {current}"
    print("  Kanae のまま")


def open_app(size, density, landscape=False):
    shell(f"wm size {size}; wm density {density}")
    shell(f"settings put system accelerometer_rotation 0; settings put system user_rotation {int(landscape)}")
    time.sleep(3)
    select_ime()
    # 欄を空にするため画面を作り直す。強制停止すると、システムが別のキーボードへ戻してしまう
    shell(f"am start -W -f 0x10008000 -n {PACKAGE}/.android.SettingsActivity")
    tap(wait("試し打ちの欄", lambda ns: fields(ns))[0])


def phone():
    size, density = PHONE
    open_app(size, density)
    print("12キーフリック")
    flick("か", -1, 0, density)  # き
    flick("や", 0, 1, density)  # よ
    tap(key("濁点・半濁点・小文字"))  # ょ
    flick("あ", 0, -1, density)  # う
    expect_text(0, "きょう")
    tap(candidate("今日"))
    expect_text(0, "今日")
    tap(key("は"))
    tap(key("改行・確定"))
    expect_text(0, "今日は")
    x, y = key("空白").center
    shell(f"input swipe {x} {y} {x - 24 * density // 160} {y} 150")  # 1文字ぶん左へ
    tap(key("削除"))
    expect_text(0, "今は")

    print("地球儀で英字の12キーへ")
    tap(key("日本語と英字の切り替え"))
    tap(key("シフト"))
    tap(key("G"))
    flick("g", 0, -1, density)  # i
    tap(key("t"))
    flick("@", 0, 1, density)  # 1
    expect_text(0, "今Git1は")
    tap(key("QWERTYに切り替え"))
    tap(key("q"))
    expect_text(0, "今Git1qは")
    tap(key("12キーに切り替え"))
    tap(key("日本語と英字の切り替え"))
    key("あ")
    expect_ime()

    print("パスワード欄")
    tap(fields(screen())[1])
    for c in "ab1":
        tap(key(c))
    wait("伏せ字3つ", lambda ns: len(fields(ns)) > 1 and len(fields(ns)[1].text) == 3, 15)
    shown = [n.text for n in screen() if n.text in ("a", "ab", "ab1", "あb1")]
    assert not shown, f"パスワードが候補に出ている: {shown}"
    print("  伏せ字3文字、候補なし")


def tablet():
    size, density = TABLET
    for landscape, name in ((True, "横"), (False, "縦")):
        open_app(size, density, landscape)
        print(f"タブレット {name}")
        q, p, t, y = (key(c).box for c in "qpty")
        gap, width = y[0] - t[2], q[2] - q[0]
        print(f"  t と y の間 {gap}px、キーの幅 {width}px")
        assert (gap > width) == landscape, "横は分割、縦は全面のはず"
        for c in "kyou":
            tap(key(c))
        expect_text(0, "きょう")
        tap(candidate("今日"))
        expect_text(0, "今日")
        tap(key("日本語と英字の切り替え"))
        for c in "ok":
            tap(key(c))
        expect_text(0, "今日ok")
        expect_ime()


def main():
    print("ABI:", shell("getprop ro.product.cpu.abilist"), "/ Android", shell("getprop ro.build.version.release"))
    print(adb("install", "-r", "-t", sys.argv[1]))
    shell("settings put secure show_ime_with_hard_keyboard 1")
    shell("logcat -c")
    try:
        phone()
        tablet()
        print("ダークテーマ")
        shell("cmd uimode night yes")
        phone()
        print("OK")
    except AssertionError:
        print("使用中:", shell("settings get secure default_input_method"), "/ 一覧:", shell("ime list -a -s"))
        print(shell("logcat -d | grep -iE 'InputMethodManager|kanae' | tail -60", check=False))
        raise
    finally:
        crash = shell("logcat -d -b crash", check=False)
        anr = shell(f"logcat -d | grep -E 'ANR in {PACKAGE}' || true", check=False)
        if PACKAGE in crash or anr:
            print(crash[-6000:], anr)
            sys.exit("Kanae が落ちたか、応答しなくなった")
        print("クラッシュと ANR: なし")


main()
