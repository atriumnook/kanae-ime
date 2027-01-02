#!/usr/bin/env python3
"""つながっている端末かエミュレーターに APK を入れ、実際に押して入力を確かめる。

使い方: tools/device-check.py <apk> [<前の版のapk> | <試験の名前>...]
前の版を渡すと、前の版での学習、登録した単語、設定が、上書きで更新したあとも残ることだけを確かめる。
画面の大きさを変えるので、普段使いの端末ではなくエミュレーター向け。
"""
import base64
import os
import re
import struct
import subprocess
import sys
import tempfile
import threading
import time
import traceback
import xml.etree.ElementTree as ET
import zlib
from pathlib import Path

PACKAGE = "app.kanae.ime"
IME = f"{PACKAGE}/.android.KanaeInputMethodService"
SETTINGS = f"{PACKAGE}/.android.SettingsActivity"
PHONE = ("1080x2340", 480)  # Galaxy S24 相当: 最小幅 360dp
TABLET = ("1752x2800", 340)  # Galaxy Tab S9+ 相当: 最小幅 824dp
# 地球儀は、ふだんの配列が12キーなら GLOBE、QWERTY なら LANGUAGES という名前になる
GLOBE, LANGUAGES, KINDS = "12キーとQWERTYの切り替え", "日本語と英字の切り替え", "日本語、英字、数字の切り替え"
SHOTS = Path("shots")
READER = "/data/local/tmp/screen-reader.jar"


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
        self.is_password = element.get("password") == "true"
        self.box = [int(n) for n in re.findall(r"-?\d+", element.get("bounds", ""))]

    @property
    def center(self):
        left, top, right, bottom = self.box
        return (left + right) // 2, (top + bottom) // 2


class Reader:
    """端末の上の ScreenReader.java に、画面の内容を聞く。端末を再起動したら、つなぎ直す"""

    process = None

    @staticmethod
    def install():
        sdk = Path(os.environ["ANDROID_HOME"])
        newest = lambda paths: max(paths, key=lambda p: [int(n) for n in re.findall(r"\d+", p.name)])
        android = newest(sdk.glob("platforms/android-*")) / "android.jar"
        with tempfile.TemporaryDirectory() as out:
            subprocess.run(["javac", "-nowarn", "--release", "11", "-cp", android, "-d", out, Path(__file__).parent / "ScreenReader.java"], check=True)
            subprocess.run([newest(sdk.glob("build-tools/*")) / "d8", "--min-api", "31", "--lib", android, "--output", f"{out}/reader.jar",
                            *Path(out).glob("*.class")], check=True)
            adb("push", f"{out}/reader.jar", READER)

    def start(self):
        self.process = subprocess.Popen(
            ["adb", "shell", f"CLASSPATH={READER}:/system/framework/uiautomator.jar app_process / ScreenReader"],
            stdin=subprocess.PIPE, stdout=subprocess.PIPE)
        while line := self.process.stdout.readline():
            if line.strip() == b"READY":
                return
            print("  画面の読み取り:", line.decode(errors="replace").strip())
        raise RuntimeError("画面を読む部品が動かない")

    def read(self):
        """画面の XML。読めなければ空"""
        if not self.process or self.process.poll() is not None:
            self.start()
        # 端末が応えなくなったときに、待ち続けない
        limit = threading.Timer(60, self.process.kill)
        limit.start()
        try:
            self.process.stdin.write(b"300\n")
            self.process.stdin.flush()
            size, problem = self.process.stdout.readline().decode().rstrip("\n").split(" ", 1)
            xml = self.process.stdout.read(int(size)).decode()
            if problem:
                print("  画面の読み取り:", problem)
            return xml
        finally:
            limit.cancel()


reader = Reader()


def screen():
    for _ in range(5):
        try:
            xml = reader.read()
            if xml.startswith("<"):
                return [Node(e) for e in ET.fromstring(xml).iter("node")]
        except (OSError, ValueError, RuntimeError, ET.ParseError) as problem:
            print("  画面の読み取り:", problem)
            if reader.process:
                reader.process.kill()
                reader.process = None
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


def press_all(kana, density):
    """かなを1文字ずつフリックで打つ"""
    rows = {"あ": "あいうえお", "か": "かきくけこ", "さ": "さしすせそ", "た": "たちつてと", "な": "なにぬねの",
            "は": "はひふへほ", "ま": "まみむめも", "ら": "らりるれろ", "や": "や ゆ よ", "わ": "わをんー"}
    # 中央、左、上、右、下の順
    moves = [(0, 0), (-1, 0), (0, -1), (1, 0), (0, 1)]
    for c in kana:
        name, index = next((k, row.index(c)) for k, row in rows.items() if c in row)
        dx, dy = moves[index]
        if index:
            flick(name, dx, dy, density)
        else:
            tap(key(name))


def converted():
    """変換が済んだこと。画面には出さず、読み上げで伝える。AI変換が選び直したときは、そちらの名前になる"""
    return wait("変換の表示", lambda ns: next((n for n in ns if n.description in ("Mozc 変換", "AI 適用済み") and n.package == PACKAGE), None))


def shown(text):
    return wait(f"「{text}」の表示", lambda ns: next((n for n in ns if n.text == text and n.package == PACKAGE), None))


def candidate(text):
    # 入力欄や、上の段の読みと同じ文字のことがある
    return wait(f"候補 {text}", lambda ns: max(
        (n for n in ns if n.text == text and n.type != "android.widget.EditText"), key=lambda n: n.box[1], default=None))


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
    start_settings()
    tap(wait("下の入力欄", lambda ns: fields(ns))[0])


def start_settings():
    # 欄を空にするため画面を作り直す。強制停止すると、システムが別のキーボードへ戻してしまう
    shell(f"am start -W -f 0x10008000 -n {SETTINGS}")


def open_tab(name):
    """設定のタブを開く。同じ文字のキーがあっても、上にある方を選ぶ"""
    def find(ns):
        found = [n for n in ns if n.text == name and n.package == PACKAGE]
        return min(found, key=lambda n: n.box[1]) if found else None
    tap(wait(f"タブ {name}", find))


def find_password(nodes):
    return next((n for n in fields(nodes) if n.is_password), None)


def start():
    """まだ使えないときの案内から、有効にする画面と、切り替える画面へ進む"""
    size, density = PHONE
    shell(f"wm size {size}; wm density {density}")
    print("使い始めるまで")
    shell(f"ime disable {IME}", check=False)
    start_settings()
    tap(shown("Kanaeを有効にする"))
    wait("端末の設定", lambda ns: any(n.package == "com.android.settings" for n in ns))
    print("  端末の設定が開いた")
    for _ in range(30):
        shell(f"ime enable {IME}", check=False)
        if IME in shell("ime list -s"):
            break
        time.sleep(2)
    start_settings()
    tap(shown("Kanaeに切り替える"))
    wait("入力方法の一覧", lambda ns: any(n.text == "Kanae" and n.package != PACKAGE for n in ns))
    shoot("start")
    press("BACK")
    select_ime()
    start_settings()
    wait("下の入力欄", lambda ns: fields(ns))
    assert not any(n.text.startswith("Kanaeに") for n in screen()), "使えるのに案内が残っている"
    key("あ")
    print("  選んだあとは、案内が消えてキーボードが出る")


def choose(text):
    press_all("こうえん", PHONE[1])
    tap(key("空白"))
    tap(candidate(text))


def first():
    """欄を空にしてから変換し、先頭の候補を見る"""
    open_app(*PHONE)
    press_all("こうえん", PHONE[1])
    time.sleep(1)
    tap(key("空白"))
    time.sleep(1)
    return fields(screen())[0].text


def add_word():
    """ユーザー辞書の画面で、「かなえ」と打って「Kanae」が出るようにする"""
    tap(shown("単語を追加"))

    def dialog_fields():
        """品詞のボタンのすぐ上にある2つ"""
        def find(ns):
            part = next((n for n in ns if n.text == "品詞: 名詞"), None)
            above = part and sorted((f for f in fields(ns) if f.box[3] <= part.box[1]), key=lambda f: f.box[1])
            return above[-2:] if above and len(above) >= 2 else None
        return wait("語と読みの欄", find)

    tap(dialog_fields()[0])
    # 英字にしておけば、外付けキーボードの文字はそのまま入力先に入る
    # 更新の試験では、地球儀の名前が違う前の版でも動かす
    tap(wait("地球儀", lambda ns: next((n for n in ns if n.description in (GLOBE, LANGUAGES)), None)))
    shell("input text Kanae")
    tap(dialog_fields()[1])
    time.sleep(1)
    press_all("かなえ", PHONE[1])
    tap(key("確定"))
    tap(shown("保存"))
    shown("かなえ　名詞")


def use_buttons():
    """3ボタンのナビゲーションに替える"""
    shell("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton")
    for _ in range(30):
        if shell("settings get secure navigation_mode") == "0":
            break
        time.sleep(1)
    else:
        raise AssertionError("3ボタンのナビゲーションにならない")
    time.sleep(5)


def upgrade():
    """前の版での学習、登録した単語、設定が、新しい版を上書きで入れても残っている"""
    print("前の版からの更新")
    size, density = PHONE
    # ジェスチャーナビゲーションだと、一番下の「わ」のフリックがホームの操作に取られることがある
    use_buttons()
    other = "講演" if first() != "講演" else "公園"
    open_app(size, density)
    choose(other)
    assert first() == other, "前の版で学習していない"
    settings_item(size, "辞書", "ユーザー辞書")
    add_word()
    open_app(size, density)
    tap(key("QWERTYに切り替え"))
    key("q")
    # Mozc は、キーボードを閉じたときに学習を書き出す
    shell("input keyevent KEYCODE_HOME")
    time.sleep(3)

    def version():
        return shell(f"dumpsys package {PACKAGE} | grep -m1 versionName").strip()

    before = version()
    print(adb("install", "-r", "-t", sys.argv[1]))
    open_app(size, density)
    key("q")
    print("  キーボードの種類: QWERTY のまま")
    tap(key("12キーに切り替え"))
    after = first()
    assert after == other, f"更新したら学習が消えた: {after}"
    print(f"  {before} → {version()}: {after} のまま")
    open_app(size, density)
    press_all("かなえ", density)
    tap(candidate("Kanae"))
    expect_text(0, "Kanae")


def mozc():
    """本物の変換: 文、文節、自動変換、学習とその取り消し、再起動や更新のあとの学習"""
    size, density = PHONE
    open_app(size, density)
    print("Mozc の変換")
    press_all("ここて", density)
    tap(key("濁点・半濁点・小文字"))
    press_all("はきものをぬく", density)
    tap(key("濁点・半濁点・小文字"))
    # 手を止めると自動で変換される
    expect_text(0, "ここでは着物を脱ぐ")
    converted()
    key("文節 着物を")
    tap(key("空白"))
    x, y = key("空白").center
    shell(f"input swipe {x} {y} {x + 34 * density // 160} {y} 150")  # 次の文節へ
    tap(candidate("きものを"))
    expect_text(0, "ここではきものを脱ぐ")
    tap(key("読みに戻す"))
    expect_text(0, "ここではきものをぬぐ")
    tap(key("空白"))
    tap(key("確定"))

    print("もしかして")
    open_app(size, density)
    press_all("ふいんき", density)
    shown("もしかして")
    tap(candidate("雰囲気"))
    expect_text(0, "雰囲気")

    print("濁点と小文字の省略")
    open_app(size, density)
    press_all("かつこう", density)
    tap(key("候補をすべて見る"))
    tap(candidate("学校"))
    expect_text(0, "学校")

    print("打っていない濁点を、勝手に付けない")
    open_app(size, density)
    press_all("た", density)
    tap(key("濁点・半濁点・小文字"))
    press_all("いかく", density)
    for step in ("自動変換", "変換キー"):
        if step == "変換キー":
            tap(key("空白"))
        time.sleep(3)
        text = wait("欄1", lambda ns: fields(ns) and fields(ns)[0].text)
        assert text and "学" not in text, f"{step}で、打っていない濁点が付いた: {text}"
        print(f"  {step}: {text}")

    print("学習と取り消し")
    open_app(size, density)

    before = first()
    other = "講演" if before != "講演" else "公園"
    print(f"  はじめ: {before}")
    open_app(size, density)
    choose(other)
    tap(key("削除"))
    after = first()
    assert after == before, f"確定直後に消したのに学習が残っている: {after}"
    print(f"  選んで消したあと: {after}")
    open_app(size, density)
    choose(other)
    after = first()
    assert after == other, f"学習していない: {after}"
    print(f"  選んだあと: {after}")
    shell("input keyevent KEYCODE_HOME")
    time.sleep(3)
    pid = shell(f"pidof {PACKAGE}")
    shell(f"am force-stop {PACKAGE}")
    time.sleep(2)
    after = first()
    assert shell(f"pidof {PACKAGE}") != pid, "再起動していない"
    assert after == other, f"再起動したら学習が消えた: {after}"
    print(f"  再起動したあと: {after}")
    adb("install", "-r", "-t", sys.argv[1])
    after = first()
    assert after == other, f"上書きで入れ直したら学習が消えた: {after}"
    print(f"  上書きで入れ直したあと: {after}")


def segments():
    """文節の区切りを、押してつなぐ、引いて動かす、1文字ずつ開いて分ける、元に戻す。

    mozc() より先に行う。あちらは「きものを」を選んで覚えさせるので、初めの変換が変わる。
    """
    size, density = PHONE
    dp = density / 160
    open_app(size, density)
    print("文節を直す")

    def expect(*names):
        def find(ns):
            found = sorted((n for n in ns if n.description.startswith("文節 ") and n.package == PACKAGE), key=lambda n: n.box[0])
            return [n.description[3:] for n in found] == list(names) and found
        found = wait(f"文節 {names}", find)
        print("  " + "|".join(names))
        return found

    def boundary(index):
        def find(ns):
            found = sorted((n for n in ns if "の区切り。" in n.description), key=lambda n: n.box[0])
            return found[index] if len(found) > index else None
        return wait(f"区切り{index + 1}", find)

    press_all("ここて", density)
    tap(key("濁点・半濁点・小文字"))
    press_all("はきものをぬく", density)
    tap(key("濁点・半濁点・小文字"))
    expect_text(0, "ここでは着物を脱ぐ")
    tap(key("空白"))
    whole = "ここでは", "着物を", "脱ぐ"
    boxes = [n.box for n in expect(*whole)]
    print(f"  文節の高さ {(boxes[0][3] - boxes[0][1]) / dp:.0f}dp")
    shoot("segments")
    log_picture("segments")

    tap(boundary(1))
    expect("ここでは", "着物を脱ぐ")
    tap(key("1つ前に戻す"))
    expect(*whole)
    gone("戻すボタンがないこと", "1つ前に戻す")

    x, y = boundary(0).center
    shell(f"input motionevent DOWN {x} {y}")
    for step in (6, 12, 16):
        shell(f"input motionevent MOVE {x - round(step * dp)} {y}")
    time.sleep(1)
    shoot("segments-drag")
    log_picture("segments-drag")
    expect_text(0, "ここでは着物を脱ぐ")
    shell(f"input motionevent UP {x - round(16 * dp)} {y}")
    wait("動いた区切り", lambda ns: any(n.description == "文節 ここで" for n in ns))
    print("  動かしたあと:", fields(screen())[0].text)
    tap(key("1つ前に戻す"))
    expect(*whole)

    # 候補を選んでも、押した文節にとどまる
    tap(key("文節 着物を"))
    tap(candidate("きものを"))
    expect_text(0, "ここではきものを脱ぐ")
    tap(candidate("着物を"))
    expect_text(0, "ここでは着物を脱ぐ")

    hold(key("文節 着物を"))
    shoot("segments-opened")
    tap(key("「き」と「ものを」に分ける"))
    wait("分けた文節", lambda ns: sum(n.description.startswith("文節 ") for n in ns) == 4)
    print("  分けたあと:", fields(screen())[0].text)
    tap(key("1つ前に戻す"))
    expect(*whole)
    tap(key("確定"))
    expect_text(0, "ここでは着物を脱ぐ")


def zenz():
    """端末内AI: 打っている間の選び直し"""
    size, density = PHONE
    print("AI変換(nagamochi)")
    shell("settings put global kanae_zenz_patience 60")
    try:
        open_app(size, density)
        press_all("このくすりか", density)
        tap(key("濁点・半濁点・小文字"))
        wait("この薬が", lambda ns: fields(ns)[0].text == "この薬が", 90)
        tap(key("確定"))
        press_all("よくきく", density)
        wait("選び直した変換", lambda ns: fields(ns)[0].text == "この薬がよく効く", 90)
        key("AI 適用済み")
        shoot("zenz-refined")
    finally:
        shell("settings delete global kanae_zenz_patience")


def phone():
    size, density = PHONE
    open_app(size, density)
    print("12キーフリック")
    flick("か", -1, 0, density)  # き
    flick("や", 0, 1, density)  # よ
    tap(key("濁点・半濁点・小文字"))  # ょ
    flick("あ", 0, -1, density)  # う
    tap(candidate("今日"))
    expect_text(0, "今日")
    tap(key("は"))
    expect_text(0, "今日は")
    tap(key("確定"))
    x, y = key("空白").center
    shell(f"input swipe {x} {y} {x - 24 * density // 160} {y} 150")  # 1文字ぶん左へ
    tap(key("削除"))
    expect_text(0, "今は")

    print("長押しのカーソル移動と、払って戻す濁点")
    open_app(size, density)
    press_all("さい", density)
    drag(key("空白"), (-20, 0), density)  # 長押ししてから1文字ぶん左へ
    x, y = key("か").center
    step = 40 * density // 160
    motion((x, y), (x - step, y), (x, y))
    expect_text(0, "さがい")
    tap(key("カタカナにする"))
    expect_text(0, "サガイ")
    tap(key("確定"))
    drag(key("空白"), (-20, 0), density)
    tap(key("削除"))
    expect_text(0, "サイ")
    # 欄の端まで動かしても、ほかの欄へ移らず、キーボードも閉じない
    for by in ((-90, 0), (0, -90), (0, 90)):
        drag(key("空白"), by, density)
    tap(key("絵文字・顔文字・記号"))
    tap(key("文字に戻る"))

    print("ツールバー")
    press_all("か", density)
    tap(key("ツールバーを出す"))
    shoot("tools-typing")
    tap(key("ツールの一覧"))
    shoot("tools")
    tap(shown("テーマ"))
    wait("外観の設定", lambda ns: any(n.text == "壁紙の色を使う" for n in ns))

    print("「あa1」で英字の12キーへ、地球儀で英語の QWERTY へ")
    open_app(size, density)
    tap(key(KINDS))
    tap(key("シフト"))
    tap(key("G"))
    flick("g", 0, -1, density)  # i
    tap(key("t"))
    flick("@", 0, 1, density)  # 1
    expect_text(0, "Git1")
    tap(key(GLOBE))
    tap(key("q"))
    expect_text(0, "Git1q")
    shoot("globe")
    tap(key(GLOBE))
    key("あ")
    expect_ime()

    print("パスワード欄")
    settings_item(size, "その他", "パスワードの欄", find_password)
    tap(key("a"))
    flick("a", -1, 0, density)
    tap(key("英字と数字の切り替え"))
    tap(key("1"))
    tap(key(GLOBE))
    tap(key("q"))
    wait("伏せ字4つ", lambda ns: any(n.is_password and len(n.text) == 4 for n in fields(ns)), 15)
    tap(key(GLOBE))
    key("英字と数字の切り替え")
    leaked = [n.text for n in screen() if n.text in ("ab", "ab1", "ab1q", "あb1")]
    assert not leaked, f"パスワードが候補に出ている: {leaked}"
    print("  12キーと QWERTY で伏せ字4文字、候補なし")


def daily():
    """毎日の打鍵: 数字の画面、絵文字、単語の削除、片手、候補の一覧"""
    size, density = PHONE
    open_app(size, density)
    print("数字と絵文字")
    tap(key(KINDS))
    tap(key(KINDS))
    tap(key("1"))
    tap(key("2"))
    # 日本語に戻っても、読みは続いている
    tap(key(KINDS))
    press_all("か", density)
    tap(key("濁点・半濁点・小文字"))
    press_all("つ", density)
    tap(key("空白"))
    expect_text(0, "12月")
    tap(key("確定"))
    tap(key("絵文字・顔文字・記号"))
    tap(shown("記号"))
    tap(shown("矢印・番号"))
    tap(candidate("→"))
    tap(shown("絵文字"))
    face = wait("絵文字", lambda ns: next(
        (n for n in ns if n.package == PACKAGE and n.type != "android.widget.EditText" and n.text == "😀"), None))
    tap(face)
    expect_text(0, "12月→😀")
    tap(key("文字に戻る"))

    print("左スワイプの削除")
    for rest in ("12月→", "12月", "12"):
        x, y = key("削除").center
        shell(f"input swipe {x} {y} {x - 40 * density // 160} {y} 200")
        expect_text(0, rest)

    print("片手と候補の一覧")
    wide = key("あ").box
    tap(key("片手モードにする"))
    narrow = wait("狭くなったキー", lambda ns: next(
        (n for n in ns if n.description == "あ" and n.box[2] - n.box[0] < wide[2] - wide[0]), None))
    assert narrow.box[0] > wide[0], "右に寄っていない"
    tap(key("両手の幅に戻す"))
    wait("元の幅のキー", lambda ns: next((n for n in ns if n.description == "あ" and n.box == wide), None))
    press_all("かん", density)
    tap(key("候補をすべて見る"))
    key("候補の一覧を閉じる")
    tap(candidate("缶"))
    expect_text(0, "12缶")
    key("あ")


def hold_control(letter):
    shell(f"input keycombination KEYCODE_CTRL_LEFT KEYCODE_{letter}")


def words():
    """単語登録、定型文、コピーした文、確定の取り消し、変換し直し、速さ"""
    size, density = PHONE
    open_app(size, density)
    print("単語登録")
    tap(key("ユーザー辞書"))
    add_word()
    open_app(size, density)
    press_all("かなえ", density)
    tap(candidate("Kanae"))
    expect_text(0, "Kanae")

    print("クリップボードと定型文")
    hold_control("A")
    key("選んだ語を単語登録")
    hold_control("C")
    tap(key("クリップボードと定型文"))
    tap(key("定型文にする"))
    open_app(size, density)
    shell(f"am force-stop {PACKAGE}")
    time.sleep(2)
    open_app(size, density)
    tap(key("クリップボードと定型文"))
    tap(candidate("Kanae"))
    expect_text(0, "Kanae")
    tap(key("文字に戻る"))

    print("確定の取り消しと、変換し直し")
    open_app(size, density)
    press_all("かなえ", density)
    tap(key("空白"))
    key("読みに戻す")
    converted = fields(screen())[0].text
    tap(key("確定"))
    tap(key("確定を取り消す"))
    key("読みに戻す")
    expect_text(0, converted)
    tap(key("確定"))
    hold_control("A")
    tap(key("選んだ所を変換し直す"))
    key("読みに戻す")
    tap(key("確定"))
    expect_text(0, converted)

    print("速さ")
    settings_item(size, "その他", "更新")
    result = wait("測った結果", lambda ns: next((n.text for n in ns if n.text.startswith("中央値")), None))
    print("  仮想端末での", result)


def press(*names):
    for name in names:
        shell(f"input keyevent KEYCODE_{name}")


def gone(what, name):
    wait(what, lambda ns: not any(n.description == name and n.package == PACKAGE for n in ns))


def hardware():
    """外付けキーボード: 候補バーだけの表示、変換、字の種類、言語の切り替え、確定してからの矢印"""
    size, density = TABLET
    assert "qwerty" in shell("am get-config"), "仮想端末に外付けキーボードがない"
    shell("settings put secure show_ime_with_hard_keyboard 0")
    open_app(size, density)
    print("外付けキーボード")
    key("画面のキーを出す")
    gone("画面のキーがないこと", "q")
    shoot("bar")

    # ローマ字の打ち間違い: 読めない k だけが残り、Mozc が前後を変換する
    def mistyped(what):
        text = wait(what, lambda ns: next((f.text for f in fields(ns)[:1] if f.text.startswith("今日は") and f.text.endswith("です")), None))
        assert "k" in text and "kyou" not in text, text
        print(f"  {what}: {text}")

    shell("input text kyouhaiitenkdesu")
    mistyped("打ち間違いを含む自動変換")
    press("ESCAPE")
    expect_text(0, "きょうはいいてんkです")
    press("SPACE")
    mistyped("打ち間違いを含む変換")
    press("ESCAPE", "ESCAPE")
    # 読めない綴りでも、アドレスは英字のまま
    shell("input text kanagawa.jp")
    expect_text(0, "kanagawa.jp")
    press("ESCAPE")

    shell("input text kyou")
    expect_text(0, "今日")  # 自動変換
    press("SPACE", "SPACE")
    shoot("bar-candidates")
    press("ESCAPE")
    expect_text(0, "きょう")
    press("F7")
    expect_text(0, "キョウ")
    press("ENTER", "DPAD_LEFT", "DEL")
    expect_text(0, "キウ")
    # 確定した直後の矢印で、入力欄がその文字を未確定に戻すことがある。毎回ではないので、くり返す
    for times in range(1, 6):
        shell("input text a")
        press("DPAD_LEFT")
        shell("input text i")
        press("ENTER")
        expect_text(0, "キ" + "い" * times + "あ" * times + "ウ")
    press("ZENKAKU_HANKAKU")
    shown("A")
    shell("input text ok")
    expect_text(0, "キいいいいいokあああああウ")
    tap(key("画面のキーを出す"))
    key("q")
    tap(key("画面のキーをしまう"))
    gone("画面のキーがないこと", "q")
    # 閉じていても、打ち始めれば出る
    press("BACK")
    gone("候補バーがないこと", "画面のキーを出す")
    press("ZENKAKU_HANKAKU")
    shell("input text ka")
    shown("か")
    press("ENTER")
    expect_text(0, "キいいいいいokかあああああウ")
    shell("settings put secure show_ime_with_hard_keyboard 1")
    expect_ime()


def floating():
    """タブレットで浮かせ、つまみで動かし、外のタップがアプリに届くことを見る"""
    size, density = TABLET
    open_app(size, density, landscape=True)
    print("フローティング")
    tap(key("フローティングにする"))
    before = key("あ").box
    x, y = key("動かすつまみ").center
    shell(f"input swipe {x} {y} {x - 1000} {y - 60} 600")
    after = wait("動いたキー", lambda ns: next((n for n in ns if n.description == "あ" and n.box[0] < before[0] - 500), None)).box
    print(f"  「あ」の場所: {before[:2]} から {after[:2]}")
    shoot("floating")
    tap(key("か"))
    expect_text(0, "か")
    tap(key("確定"))
    open_tab("その他")
    tap(wait("パスワードの欄", find_password))
    key("英字と数字の切り替え")
    print("  外のタップで、パスワード欄に移れた")
    tap(wait("テキストの欄", lambda ns: next((n for n in fields(ns) if not n.is_password), None)))
    tap(key("フローティングを解除"))
    gone("つまみがないこと", "動かすつまみ")


def motion(*points):
    """1本の指で、折れ線をなぞる"""
    (x, y), *rest = points
    moves = [f"input motionevent DOWN {x} {y}"] + [f"input motionevent MOVE {a} {b}" for a, b in rest]
    shell("; ".join(moves + [f"input motionevent UP {points[-1][0]} {points[-1][1]}"]))


def drag(node, by, density):
    """長押しして、カーソルを動かす形になってから、by だけ動かして離す"""
    x, y = node.center
    to = x + by[0] * density // 160, y + by[1] * density // 160
    shell(f"input motionevent DOWN {x} {y}; sleep 0.7; input motionevent MOVE {to[0]} {to[1]}; input motionevent UP {to[0]} {to[1]}")


def hold(node):
    x, y = node.center
    shell(f"input swipe {x} {y} {x} {y} 800")


def settings_item(size, tab, text, find=None):
    """キーボードを閉じ、タブを開いて、項目を押す"""
    key("削除")  # 出る前に閉じようとすると、あとから出てくる
    tap(key("キーボードを閉じる"))
    gone("キーボードがないこと", "削除")
    open_tab(tab)
    tap(scroll_to(size, text, find or (lambda ns: next((n for n in ns if n.text == text), None))))


def scroll_to(size, what, find, start=None, end=None):
    """下へ送りながら探す。start と end は、指を置く場所と離す場所の y"""
    x, y = (int(n) for n in size.split("x"))
    for _ in range(25):
        item = find(screen())
        if item and item.center[1] < y * 9 // 10:
            return item
        shell(f"input swipe {x // 2} {start or y * 3 // 4} {x // 2} {end or y * 2 // 5} 800")
        time.sleep(1)
    raise AssertionError(f"「{what}」がない")


def rules():
    """英単語の候補、長押しの記号、候補の固定、キー配列"""
    size, density = PHONE
    open_app(size, density)
    print("英単語の候補と、長押しの記号")
    tap(key(GLOBE))
    for c in "keyb":
        tap(key(c))
    shoot("english")
    tap(candidate("keyboard"))
    for c in "ok":
        tap(key(c))
    hold(key("q"))
    expect_text(0, "keyboard ok%")
    tap(key(GLOBE))

    print("候補の固定")
    open_app(size, density)
    press_all("き", density)
    press_all("よ", density)
    tap(key("濁点・半濁点・小文字"))
    press_all("う", density)
    time.sleep(1)  # 自動変換が終わるまで、候補は並び替わる
    def bar(ns):
        """候補を、並んでいる順に"""
        first = next((n for n in ns if n.text == "今日" and n.type != "android.widget.EditText"), None)
        return first and sorted((n for n in ns if n.text and n.box[1] == first.box[1] and n.package == PACKAGE), key=lambda n: n.box[0])
    second = wait("2つ以上の候補", lambda ns: len(bar(ns) or []) > 1 and bar(ns)[1])
    print(f"  固定する候補: {second.text}")
    hold(second)
    shoot("candidate-menu")
    tap(shown("先頭に固定"))
    hold(wait("先頭に来た候補", lambda ns: bar(ns) and bar(ns)[0].text == second.text and bar(ns)[0]))
    tap(shown("固定を解除"))
    tap(key("確定"))

    print("キー配列")
    open_app(size, density)
    settings_item(size, "その他", "配列とローマ字")
    tap(shown("大西配列"))
    shoot("layouts")
    open_app(size, density)
    tap(key("QWERTYに切り替え"))
    q, l, i = (key(c).box for c in "qli")
    assert q[1] == l[1] < i[1], "大西配列の並びになっていない"
    for c in "kana":
        tap(key(c))
    expect_text(0, "かな")
    tap(key("確定"))
    tap(key("12キーに切り替え"))
    settings_item(size, "その他", "配列とローマ字")
    tap(shown("QWERTY"))


def look():
    """キーボードを出したまま、タブを替えて設定を変えると、すぐに伝わる"""
    size, density = PHONE
    open_app(size, density)
    print("打ちながら変える設定")

    def height():
        top, bottom = key("あ").box[1::2]
        return bottom - top

    before = height()
    # タブと入力欄の間だけが送れる。キーが高くなっても隠れないよう、入力欄から離れるまで少しずつ送る
    top, bottom = shown("外観").box[3], fields(screen())[0].box[1]
    print(f"  設定の見えている範囲 {top}〜{bottom}")
    tap(scroll_to(size, "キーの高さを上げる", lambda ns: next(
        (n for n in ns if n.description == "キーの高さを上げる" and top < n.box[1] and n.box[3] < bottom - 90), None), bottom - 30, bottom - 150))
    wait("高くなったキー", lambda ns: height() > before)
    tap(key("キーの高さを下げる"))
    wait("元の高さのキー", lambda ns: height() == before)
    shoot("settings-keys")
    open_tab("変換")
    shoot("settings-conversion")
    open_tab("外観")
    for choice, name in (("ブラック", "black"), ("端末の設定", "auto")):
        tap(shown(choice))
        key("あ")
        time.sleep(1)
        shoot(f"look-{name}")


def report():
    """計測結果をコピーし、欄に貼って読む。「その他」のタブを開いてから呼ぶ"""
    tap(min((n for n in screen() if n.text == "コピー" and n.package == PACKAGE), key=lambda n: n.box[1]))
    # 欄は上にあるので、タブを開き直して先頭に戻す。貼った文も消える
    open_tab("外観")
    open_tab("その他")
    tap(wait("テキストの欄", lambda ns: fields(ns))[0])
    shell("input keyevent KEYCODE_PASTE")
    text = wait("貼った計測結果", lambda ns: next((n.text for n in fields(ns) if "計測時間" in n.text), None))
    print(text)
    return dict(line.split(": ", 1) for line in text.splitlines() if ": " in line)


def speed():
    """計測をリセットして決まった回数だけ打ち、回数、AI変換の終わり方、CPU時間が、打ったとおりになる"""
    size, density = PHONE
    print("計測結果")
    touch, drawn, live, space = "入力の遅延(タッチから描画まで)", "キーの処理から描画まで", "AI変換(入力中)", "AI変換(空白キー)"
    open_app(size, density)
    settings_item(size, "その他", "計測結果")
    tap(shown("リセット"))
    shoot("speed")
    empty = report()
    for name in (touch, drawn, "うち変換などの処理", live, space, "うち開いて最初の1回", "うちAI変換の計算中", "うちそれ以外"):
        assert empty[name] == "計測データなし", f"リセットしたのに、{name}が残っている"

    open_app(size, density)
    taps = {name: "input tap {} {}".format(*key(name).center) for name in ("か", "な", "空白", "改行")}
    taps["確定"] = taps.pop("改行")  # 打っている間は、同じキーの名前が替わる
    kana = [taps[c] for c in "かなかな"]
    # 自動変換のAI変換が始まってから空白を押し、途中でやめさせる。画面を読むと待ちが入るので、まとめて押す
    shell("; ".join(kana + ["sleep 0.8", taps["空白"], "sleep 2", taps["確定"]]))
    # 今度は、AI変換が終わるか時間切れになるまで待つ
    shell("; ".join(kana + ["sleep 4", taps["確定"]]))
    # 押した直後に閉じる。描画を待っている分を、次に開いたときに数えない
    shell("; ".join([taps["か"], "input keyevent KEYCODE_HOME", "sleep 10"]))
    start_settings()
    tap(wait("下の入力欄", lambda ns: fields(ns))[0])
    settings_item(size, "その他", "計測結果")
    result = report()

    def numbers(name):
        return [int(n) for n in re.findall(r"\d+", result[name])]

    for name in (touch, drawn):
        median, slow, count = (n for n in numbers(name) if n != 95)
        # 押したのは12回。最後の1回は、閉じる前に描画が終わったときだけ数える
        assert count in (11, 12), f"{name}: 押した回数と違う: {count}回"
        assert 0 < median <= slow < 5000, f"{name}: 閉じていた時間まで数えている: {slow} ms"
    kinds = {name: numbers(name)[-1] if "回)" in result[name] else 0 for name in ("うち開いて最初の1回", "うちAI変換の計算中", "うちそれ以外")}
    print("  場面ごとの回数:", kinds)
    assert sum(kinds.values()) == numbers(touch)[-1], "場面ごとの回数の合計が、全部の回数と違う"
    # 開いてから打つまでに計測をリセットし、そのあと開いて打ったのは1度だけ
    assert kinds["うち開いて最初の1回"] == 1, "開いて最初の1回を、1回と数えていない"
    assert kinds["うちAI変換の計算中"] >= 1, "計算をやめさせた空白を、計算中に数えていない"
    ends = {name: [int(n) for n in re.search(r"完了 (\d+)、時間切れ (\d+)、中断 (\d+)", result[name]).groups()] for name in (live, space)}
    print("  完了、時間切れ、中断:", ends)
    assert ends[live][2] >= 1, "空白で止めた自動変換を、中断に数えていない"
    assert sum(ends[live][:2]) >= 1 and sum(ends[space]) >= 1, "AI変換を数えていない"
    total, ai = (float(n) for n in re.findall(r"([\d.]+)秒", result["CPU時間"]))
    waited = ends[live][1] * 1.5 + ends[space][1] * 0.3
    print(f"  CPU時間: 全体 {total}秒、AI変換 {ai}秒、時間切れまで計算した時間 {waited}秒")
    assert ai <= total, "AI変換の CPU 時間が全体より長い"
    # 4コアの仮想端末では、4つのスレッドで計算する。1つのスレッドの分しか数えないと、かかった時間を超えない
    assert ai > waited * 1.5, "ほかのスレッドの CPU 時間を数えていない"
    assert not re.search("[かな]{3}|仮名", "".join(result.values()).replace("計測データなし", "")), "打った文字が入っている"


def troubles():
    """わざと落とし、記録が残って、打った文字が入らないことを見る"""
    size, density = PHONE
    if crashed():
        raise AssertionError("ここまでに、すでに落ちている")
    print("不具合の記録")
    shell(f"am crash {PACKAGE}")
    time.sleep(3)
    shell("logcat -b crash -c")
    open_app(size, density)
    press_all("か", density)
    tap(key("確定"))
    # 行の下の端まで画面に入れる
    note = "1件(入力内容は含まれません)"
    settings_item(size, "その他", note, lambda ns: next((n for n in ns if n.text == note and n.package == PACKAGE), None))
    shoot("troubles")
    tap(shown("削除"))
    shown("0件(入力内容は含まれません)")


def user_state():
    return next(iter(re.findall(r"RUNNING_(?:UN)?LOCKED", shell("dumpsys user"))), "")


def locked():
    """再起動し、ロックを外す前のパスワードを Kanae で打つ。外れたあとは、本物の変換に戻る"""
    size, density = PHONE
    open_app(size, density)
    print("ロックを外す前")
    shell("locksettings set-password abcd")
    adb("reboot")
    adb("wait-for-device")
    for _ in range(60):
        if shell("getprop sys.boot_completed", check=False) == "1":
            break
        time.sleep(3)
    time.sleep(10)
    assert user_state() == "RUNNING_LOCKED", f"ロックされていない: {user_state()}"
    shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    tap(key("a"))
    flick("a", -1, 0, density)
    flick("a", 0, -1, density)
    tap(key("d"))
    shoot("locked")
    press("ENTER")
    for _ in range(20):
        if user_state() == "RUNNING_UNLOCKED":
            break
        time.sleep(2)
    assert user_state() == "RUNNING_UNLOCKED", "Kanae で打ったパスワードで、ロックが外れない"
    print("  Kanae で打って、ロックが外れた")
    shell("locksettings clear --old abcd")
    time.sleep(3)
    open_app(size, density)
    press_all("き", density)
    press_all("よ", density)
    tap(key("濁点・半濁点・小文字"))
    press_all("う", density)
    converted()
    candidate("今日")
    wait("本物の変換", lambda ns: not any(n.text == "仮辞書" for n in ns))


def shoot(name):
    """あとで目で見るための画像"""
    SHOTS.mkdir(exist_ok=True)
    with open(SHOTS / f"{name}.png", "wb") as file:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=file, timeout=60, check=True)


def log_picture(name):
    """画面を、縦横半分の白黒にしてログに出す。画像を取り出せないときに、ログだけで見るため"""
    raw = subprocess.run(["adb", "exec-out", "screencap"], capture_output=True, timeout=60, check=True).stdout
    width, full = struct.unpack("<II", raw[:8])
    pixels = raw[len(raw) - width * full * 4:]
    rows = [b"\0" + pixels[(y * width) * 4 + 1:(y + 1) * width * 4:8] for y in range(0, full, 2)]
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", len(rows[0]) - 1, len(rows), 8, 0, 0, 0, 0)) \
        + chunk(b"IDAT", zlib.compress(b"".join(rows), 9)) + chunk(b"IEND", b"")
    text = base64.b64encode(png).decode()
    for at in range(0, len(text), 2000):
        print(f"  画像 {name}: {text[at:at + 2000]}")


def tablet():
    size, density = TABLET
    for landscape, name in ((True, "横"), (False, "縦")):
        open_app(size, density, landscape)
        print(f"タブレット {name}")
        q, p, t, y = (key(c).box for c in "qpty")
        gap, width = y[0] - t[2], q[2] - q[0]
        print(f"  t と y の間 {gap}px、キーの幅 {width}px")
        assert (gap > width) == landscape, "横は分割、縦は分割なしのはず"
        for c in "kyou":
            tap(key(c))
        expect_text(0, "今日")  # 自動変換
        tap(candidate("今日"))
        expect_text(0, "今日")
        tap(key(LANGUAGES))
        for c in "ok":
            tap(key(c))
        expect_text(0, "今日ok")
        expect_ime()
        if landscape:
            wide_keys(size, density)
        twelve_keys(size, density, landscape)


def wide_keys(size, density):
    """横のタブレットで、PC と同じ並びに替えて打つ"""
    open_app(size, density, landscape=True)
    tap(key("分割を解除"))
    key("Tab")
    # wm size で頼んだ大きさどおりとは限らないので、画面の幅との比で見る
    pitch, width = (key("p").box[0] - key("q").box[0]) / 9, max(n.box[2] for n in screen())
    print(f"  フル配列のキーの間隔 {pitch:.0f}px、画面の幅 {width}px")
    assert abs(width / pitch - 14) < 0.2, "横に14個分の並びになっていない"
    shoot("tablet-wide")
    for c in ("r", "a", "長音", "m", "e", "n", "n"):
        tap(key(c))
    expect_text(0, "ラーメン")
    tap(key("確定"))
    tap(key("分割にする"))
    key("分割を解除")


def twelve_keys(size, density, landscape):
    """タブレットで12キーに替え、机に置く配置と両手で持つ配置で打つ"""
    open_app(size, density, landscape)
    tap(key("12キーに切り替え"))
    width = max(n.box[2] for n in screen())  # wm size で頼んだ大きさどおりとは限らない

    def measure(what):
        first, last, kana, delete = (key(c).box for c in ("1", "3", "あ", "削除"))
        print(f"  {what}: 左の余白 {first[0]}px、右の余白 {width - delete[2]}px、「あ」の幅 {kana[2] - kana[0]}px")
        assert abs(first[0] - (width - delete[2])) < 20, "左右の余白が違う"
        assert last[2] < key("確定を取り消す").box[0], "数字とかなが重なっている"
        return first[0], kana[2] - kana[0]

    name = "landscape" if landscape else "portrait"
    margin, wide = measure("机に置く配置")
    assert abs(margin / width - 151 / 1280) < 0.01, "余白が違う"
    shoot(f"tablet-12keys-{name}")
    tap(key("両手持ちにする"))
    wait("替わったキー", lambda ns: next((n for n in ns if n.description == "1" and n.box[0] != margin), None))
    margin, narrow = measure("両手で持つ配置")
    assert 50 < margin * 160 / density < 65 and narrow <= wide, "両手で持つ幅になっていない"
    shoot(f"tablet-12keys-hold-{name}")
    tap(key("両手持ちを解除"))
    tap(key(GLOBE))
    key("q")
    tap(key(GLOBE))
    press_all("きのう", density)
    tap(candidate("昨日"))
    expect_text(0, "昨日")
    tap(key("1"))
    tap(key("2"))
    press_all("か", density)
    tap(key("濁点・半濁点・小文字"))
    press_all("つ", density)
    tap(candidate("12月"))
    expect_text(0, "昨日12月")
    start_settings()
    tap(wait("下の入力欄", lambda ns: fields(ns))[0])
    tap(key("QWERTYに切り替え"))
    key("q")


def dark():
    print("ダークテーマ")
    shell("cmd uimode night yes")
    phone()


def passes(check):
    shell("settings put secure show_ime_with_hard_keyboard 1")
    try:
        check()
        return True
    except Exception:
        traceback.print_exc()
        shoot(f"failure-{check.__name__}")
        print("使用中:", shell("settings get secure default_input_method"), "/ 一覧:", shell("ime list -a -s"))
        # 文字が抜けたとき、キーボードに指の動きが届いたかを見分ける
        print(shell("cat /proc/loadavg; dumpsys input | grep -A12 RecentQueue | cut -c1-240", check=False))
        print(shell("logcat -d | grep -iE 'InputMethodManager|kanae' | grep -v NodeInfoDumper | tail -40", check=False))
        return False


def settle():
    """起動直後は裏の処理で混み、打った文字が抜けることがある。落ち着いてから始める"""
    for _ in range(60):
        load = float(shell("cat /proc/loadavg").split()[0])
        if load < 4:
            break
        time.sleep(5)
    print(f"負荷 {load} で始める")


def crashed():
    crash = shell("logcat -d -b crash", check=False)
    anr = shell(f"logcat -d | grep -E 'ANR in {PACKAGE}' || true", check=False)
    found = PACKAGE in crash or bool(anr)
    if found:
        print(crash[-6000:], anr)
    return found


def main():
    print("ABI:", shell("getprop ro.product.cpu.abilist"), "/ Android", shell("getprop ro.build.version.release"))
    apk, *rest = sys.argv[1:]
    old = rest[0] if rest and rest[0].endswith(".apk") else None
    print(adb("install", "-r", "-t", old or apk))
    reader.install()
    shell("settings put secure show_ime_with_hard_keyboard 1")
    settle()
    shell("logcat -c")
    try:
        everything = (start, zenz, segments, mozc, phone, daily, words, tablet, floating, hardware, dark, rules, look, speed, troubles, locked)
        checks = (start, upgrade) if old else [check for check in everything if not rest or check.__name__ in rest]
        assert checks, f"試験 {rest} がない"
        # 1つ落ちても残りを確かめる。どれも、アプリを開き直すところから始まる
        failed = [check.__name__ for check in checks if not passes(check)]
        if failed:
            sys.exit(f"落ちた試験: {' '.join(failed)}")
        print("OK")
    finally:
        if crashed():
            sys.exit("Kanae が落ちたか、応答しなくなった")
        print("クラッシュと ANR: なし")


if __name__ == "__main__":
    main()
