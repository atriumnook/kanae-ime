#!/usr/bin/env python3
"""エミュレーターに入れた Kanae で、人の速さと指のぶれをまねて文を続けて打ち、欄に入った字を確かめる。

使い方: tools/typing-check.py <apk> [<試験の名前>...]
reading と returning は「reading/速い」のように、速さを1つに絞れる。
device-check.py は1つずつの機能を、こちらは普段の打ち方を見る。タッチを入力デバイスへ直接書くので、root になれるエミュレーター専用。
"""
import importlib.util
import math
import random
import re
import subprocess
import sys
import tempfile
import time
import traceback
from pathlib import Path

HERE = Path(__file__).parent
spec = importlib.util.spec_from_file_location("device_check", HERE / "device-check.py")
d = importlib.util.module_from_spec(spec)
spec.loader.exec_module(d)

REPLAY = "/data/local/tmp/touch-replay"
MARK, KANA_KEY, KINDS = "濁点・半濁点・小文字", "カタカナにする", "日本語、英字、数字の切り替え"
KANA_ROWS = {"あ": "あいうえお", "か": "かきくけこ", "さ": "さしすせそ", "た": "たちつてと", "な": "なにぬねの", "は": "はひふへほ",
             "ま": "まみむめも", "や": "や「ゆ」よ", "ら": "らりるれろ", "わ": "わをんー〜", "、": "、。？！…"}
LATIN_ROWS = {"@": "@#/_1", "a": "abc 2", "d": "def 3", "g": "ghi 4", "j": "jkl 5", "m": "mno 6", "p": "pqrs7", "t": "tuv 8", "w": "wxyz9"}
MOVES = [(0, 0), (-1, 0), (0, -1), (1, 0), (0, 1)]
FLICKS = {c: (key, MOVES[i]) for rows in (LATIN_ROWS, KANA_ROWS) for key, row in rows.items() for i, c in enumerate(row) if c != " "}
CYCLES = ["かが", "きぎ", "くぐ", "けげ", "こご", "さざ", "しじ", "すず", "せぜ", "そぞ", "ただ", "ちぢ", "つっづ", "てで", "とど", "はばぱ", "ひびぴ",
          "ふぶぷ", "へべぺ", "ほぼぽ", "あぁ", "いぃ", "うぅゔ", "えぇ", "おぉ", "やゃ", "ゆゅ", "よょ", "わゎ"]
MARKED = {c: (cycle[0], n) for cycle in CYCLES for n, c in enumerate(cycle) if n}


class Finger:
    """タッチの列を作って、まとめて流す"""

    def __init__(self, density, seed):
        self.dp = density / 160
        self.random = random.Random(seed)
        self.keys = {}
        self.events = []  # (マイクロ秒, 指, 種類, 横, 縦)
        self.now = 0.0
        self.count = 0
        self.free_at = [0.0, 0.0]
        listing = d.shell("getevent -lp")
        block = next(b for b in re.split(r"(?=add device)", listing) if re.search(r'virtio_input_multi_touch_1"', b))
        self.device = re.search(r"(/dev/input/event\d+)", block)[1]
        self.max = [int(re.search(rf"ABS_MT_POSITION_{a}.*?max (\d+)", block)[1]) for a in "XY"]
        self.look_at_screen()

    def look_at_screen(self):
        """画面の大きさを変えているので、キーの場所を、タッチの座標へ直す式を調べる"""
        lines = [line for line in d.shell("dumpsys input").splitlines() if "Viewport INTERNAL" in line]
        for line in lines:
            found = re.search(r"orientation=(\d).*?logicalFrame=\[([^]]*)\], physicalFrame=\[([^]]*)\], deviceSize=\[([^]]*)\]", line)
            if not found:
                continue
            self.turned = int(found[1])
            self.logical, self.physical, self.size = [[float(n) for n in g.split(",")] for g in found.groups()[1:]]
            if self.logical[2] > 0 and self.size[0] > 0 and self.turned in (0, 1):
                return
        raise AssertionError(f"画面の座標がわからない: {lines}")

    def learn(self):
        """いま出ているキーの場所を覚える。タブレットでは、キーボードが出たあとにタスクバーが隠れて、キーが下へ動くことがある"""
        same, last, end = 0, None, time.time() + 40
        while same < 2:
            nodes = d.screen()
            keys = {n.description: n.center for n in nodes if n.package == d.PACKAGE and n.description}
            # 重なった所を押すと、隣のアプリが開く
            covered = [f"{n.description} {n.box}" for n in nodes if (n.package.endswith("launcher") or n.package == "com.android.systemui") and self.is_over(n, nodes)]
            same = same + 1 if keys == last and not covered else 0
            if last is not None and not same:
                print(f"    キーの場所が落ち着くのを待つ: あ {last.get('あ')} → {keys.get('あ')}、重なり {covered}", flush=True)
            last = keys
            assert time.time() < end, f"キーが動き続けるか、タスクバーと重なっている: {covered}"
            time.sleep(1)
        self.keys = last
        # 何も打っていない間は、同じ場所のキーが別の名前になっている
        for name, idle in (("確定", "改行"), (KANA_KEY, "確定を取り消す")):
            if idle in self.keys:
                self.keys.setdefault(name, self.keys[idle])

    @staticmethod
    def is_over(node, nodes):
        a = node.box
        boxes = [n.box for n in nodes if n.package == d.PACKAGE and n.description in ("あ", "空白", "確定", "改行", "わ", "、")]
        return any(a[0] < b[2] and b[0] < a[2] and a[1] < b[3] and b[1] < a[3] for b in boxes)

    def check_place(self):
        """打っている間に、キーの場所が動いていないか"""
        now = next((n.center for n in d.screen() if n.package == d.PACKAGE and n.description == "あ"), None)
        assert now == self.keys["あ"], f"キーボードが動いた: あ {self.keys['あ']} → {now}"

    def raw(self, point):
        out = []
        for i in (0, 1):
            low, high = self.logical[i], self.logical[i + 2]
            at = (point[i] - low) / (high - low) * (self.physical[i + 2] - self.physical[i]) + self.physical[i]
            out.append(at / self.size[i])
        # 横向きでも、タッチは縦のままの座標で届く
        if self.turned == 1:
            out = [1 - out[1], out[0]]
        return [round(a * m) for a, m in zip(out, self.max)]

    def stroke(self, key, path, ms, hold=0.0):
        """key から始めて path(中心からの距離、dp) を ms かけてなぞる。hold ミリ秒は、動かす前に止める"""
        r = self.random
        x, y = self.keys[key]
        x += max(-9, min(9, r.gauss(0, 3.5))) * self.dp
        y += max(-9, min(9, r.gauss(0, 3.5))) * self.dp
        slot = 0 if self.free_at[0] <= self.now else 1
        begin = max(self.now, self.free_at[slot])
        self.count += 1
        begin += 1
        self.events.append((begin, slot, "down", x, y))
        steps = max(2, round(ms / 8))
        for i in range(1, steps + 1):
            along = i / steps * (len(path) - 1)
            a = min(int(along), len(path) - 2)
            f = along - a
            # 出だしと終わりはゆっくり
            f = (1 - math.cos(math.pi * f)) / 2
            px = path[a][0] + (path[a + 1][0] - path[a][0]) * f + r.gauss(0, 0.3)
            py = path[a][1] + (path[a + 1][1] - path[a][1]) * f + r.gauss(0, 0.3)
            self.events.append((begin + hold + i / steps * ms, slot, "move", x + px * self.dp, y + py * self.dp))
        end = begin + hold + ms + 4
        self.events.append((end, slot, "up", 0, 0))
        self.free_at[slot] = end + 6
        self.last = begin
        return end

    def tap(self, key, gap, ms=None):
        r = self.random
        self.stroke(key, [(0, 0), (r.gauss(0, 1.5), r.gauss(0, 1.5))], ms or r.uniform(45, 95))
        self.wait(gap)

    def flick(self, key, direction, gap):
        r = self.random
        length = r.uniform(26, 60)
        base = math.atan2(direction[1], direction[0])
        turn = math.radians(max(-20, min(20, r.gauss(0, 8))))
        bow = math.radians(r.gauss(0, 7))  # 親指は付け根を中心に回るので、弓なりになる
        end = (length * math.cos(base + turn + bow), length * math.sin(base + turn + bow))
        middle = (length * 0.55 * math.cos(base + turn), length * 0.55 * math.sin(base + turn))
        back = 1 - r.uniform(0, 0.12)  # 離すときに少し戻る
        self.stroke(key, [(0, 0), middle, end, (end[0] * back, end[1] * back)], r.uniform(55, 130))
        self.wait(gap)

    def back(self, key, gap):
        """払って戻す"""
        r = self.random
        angle, length = r.choice([0, 0.5, 1, 1.5]) * math.pi + r.gauss(0, 0.12), r.uniform(32, 55)
        far = (length * math.cos(angle), length * math.sin(angle))
        rest = r.uniform(-0.1, 0.25)
        end = self.stroke(key, [(0, 0), far, (far[0] * rest + r.gauss(0, 2), far[1] * rest + r.gauss(0, 2))], r.uniform(130, 220))
        self.wait(gap)
        # 戻しきる前に次のキーに触れたら、払った字になる。戻してから次へ移る
        self.now = max(self.now, end + 8)

    def wait(self, ms):
        """次に触れるのは、いま触れたときから ms 後。短ければ、前の指が残っているうちに触れる"""
        self.now = max(self.last + ms, 0)

    def rest(self, ms):
        self.now = max([self.now, *self.free_at]) + ms

    def type(self, text, pace, by_flick=False):
        """[text] を打つ。「 」は手を止める所"""
        r = self.random
        for c in text:
            gap = max(50.0, r.gauss(pace, pace * 0.22))
            if c == " ":
                self.rest(r.uniform(300, 700))
                continue
            base, marks = MARKED.get(c, (c, 0))
            key, direction = FLICKS[base]
            if by_flick and marks == 1 and direction == (0, 0) and c != "っ":
                self.back(key, gap)
                continue
            if direction == (0, 0):
                self.tap(key, gap)
            else:
                self.flick(key, direction, gap)
            for _ in range(marks):
                self.tap(MARK, max(50.0, r.gauss(pace * 0.85, pace * 0.2)))

    def play(self):
        """ためた分を流し、終わるまで待つ"""
        lines, slot = [], None
        order = {"up": 0, "move": 1, "down": 2}
        touching, tracking = set(), 1
        for at, finger, kind, x, y in sorted(self.events, key=lambda e: (e[0], order[e[2]])):
            t = int(at * 1000)
            if finger != slot:
                lines.append((t, 3, 47, finger))
                slot = finger
            if kind == "up":
                lines.append((t, 3, 57, -1))
                touching.discard(finger)
                if not touching:
                    lines.append((t, 1, 330, 0))
            else:
                if kind == "down":
                    tracking += 1
                    lines.append((t, 3, 57, tracking))
                    if not touching:
                        lines.append((t, 1, 330, 1))
                    touching.add(finger)
                rx, ry = self.raw((x, y))
                lines += [(t, 3, 53, rx), (t, 3, 54, ry), (t, 3, 58, 1024)]
            lines.append((t, 0, 0, 0))
        text = "".join(f"{a} {b} {c} {e & 0xFFFFFFFF if e >= 0 else -1}\n" for a, b, c, e in lines)
        run = subprocess.run(["adb", "shell", f"{REPLAY} {self.device}"], input=text, capture_output=True, text=True, timeout=300)
        assert run.returncode == 0, run.stdout + run.stderr
        self.events, self.now, self.free_at = [], 0.0, [0.0, 0.0]


def text():
    return d.wait("欄1", lambda ns: d.fields(ns))[0].text


def katakana(reading):
    return "".join(chr(ord(c) + 0x60) if "ぁ" <= c <= "ゖ" else c for c in reading)


SENTENCES = [
    ("がっこうの じゅぎょうがおわったら、でんわしてください。", "学校の授業が終わったら、電話してください。"),
    ("きょうは ごごからびょういんにいきます。", "今日は午後から病院に行きます。"),
    ("しゅっぱつのじゅんびが できました。", "出発の準備ができました。"),
    ("ばんごはんは なにがいいですか？", "晩ご飯は何がいいですか？"),
    ("ぱそこんのでんげんが はいらない。", "パソコンの電源が入らない。"),
    ("ちょっとまってね、すぐにもどります。", "ちょっと待ってね、すぐに戻ります。"),
    ("げつようびのかいぎは じゅうじからです。", "月曜日の会議は十時からです。"),
    ("だいじょうぶです、もんだいありません。", "大丈夫です、問題ありません。"),
    ("ぶちょうにほうこくしてから へんじします。", "部長に報告してから返事します。"),
    ("べんとうをたべながら どうがをみていた。", "弁当を食べながら動画を見ていた。"),
    ("そのけんは わたしからせつめいしておきます。", "その件は私から説明しておきます。"),
    ("かさをわすれたので とりにかえります。", "傘を忘れたので取りに帰ります。"),
    ("えー！ほんとうにいくの？", "えー！本当に行くの？"),
    ("まあ、いいけど…またこんどね〜", "まあ、いいけど…また今度ね〜"),
]
PACES = {"ゆっくり": 260, "ふつう": 170, "速い": 115}


def fresh(size, density, seed, landscape=False):
    d.open_app(size, density, landscape)
    d.key("あ")
    time.sleep(1.5)
    finger = Finger(density, seed)
    finger.learn()
    return finger


def distance(a, b):
    row = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        row, last = [i], row
        for j, y in enumerate(b, 1):
            row.append(min(last[j] + 1, row[-1] + 1, last[j - 1] + (x != y)))
    return row[-1]


def readings(size=d.PHONE[0], density=d.PHONE[1], landscape=False, paces=PACES, ways=(False, True)):
    """打った読みが、そのまま入るか。カタカナにして確かめる"""
    wrong = []
    for by_flick in ways:
        for name, pace in paces.items():
            finger = fresh(size, density, len(name) * 100 + by_flick, landscape)
            typed = missed = 0
            for sentence, _ in SENTENCES:
                want = katakana(sentence.replace(" ", ""))
                finger.check_place()
                before = text()
                finger.type(sentence, pace, by_flick)
                finger.play()
                time.sleep(0.8)
                live = text()[len(before):]
                d.tap(d.key(KANA_KEY))
                time.sleep(0.6)
                got = text()[len(before):]
                d.tap(d.key("確定"))
                time.sleep(0.4)
                typed += len(want)
                errors = distance(want, got)
                missed += errors
                if errors:
                    wrong.append((name, by_flick, want, got))
                    print(f"    違う: {want} が {got} (自動変換では {live})")
            print(f"  {name} {'払って戻す濁点' if by_flick else '゛゜小のキー'}: {typed}字のうち {missed}字違う", flush=True)
    return wrong


def reading(paces=PACES):
    print("続けて打った読み (゛゜小のキー)")
    wrong = readings(ways=[False], paces=paces)
    assert not wrong, f"{len(wrong)}文で、打った字と違う"


def returning(paces=PACES):
    print("続けて打った読み (払って戻す濁点)")
    wrong = readings(ways=[True], paces=paces)
    assert not wrong, f"{len(wrong)}文で、打った字と違う"


def live():
    """手を止めたときと、変換キーと、次の文へ続けたとき"""
    print("自動変換")
    finger = fresh(*d.PHONE, 7)
    good = 0
    for sentence, want in SENTENCES:
        before = text()
        finger.type(sentence, 170)
        finger.play()
        time.sleep(2.5)
        got = text()[len(before):]
        good += got == want
        assert got != sentence.replace(" ", ""), f"変換されない: {got}"
        print(f"    {'○' if got == want else '△'} {got}", flush=True)
        # 確定の直後に、間を空けずに次の文を打つ
        finger.tap("確定", 130)
    finger.play()
    print(f"  {good}/{len(SENTENCES)} 文が、直さずに思ったとおり")
    print("止めてから濁点")
    finger = fresh(*d.PHONE, 8)
    for _ in range(4):
        finger.type("わたし", 170)
        finger.tap("か", 60)
        finger.rest(700)  # 自動変換が済んでから
        finger.tap(MARK, 200)
        finger.type("いく", 170)
        finger.rest(100)
        finger.play()
        d.tap(d.key(KANA_KEY))
        time.sleep(0.5)
        d.tap(d.key("確定"))
        time.sleep(0.4)
    assert text() == "ワタシガイク" * 4, text()


def editing():
    """消して打ち直す、変換してそのまま続ける、読みの途中へ戻って直す"""
    print("消して打ち直す")
    finger = fresh(*d.PHONE, 9)
    finger.type("ありかと", 150)
    for _ in range(2):
        finger.tap("削除", 140)
    finger.type("がとう", 150)
    finger.play()
    time.sleep(1)
    d.tap(d.key(KANA_KEY))
    time.sleep(0.5)
    assert text() == "アリガトウ", text()
    print("変換してそのまま続ける")
    finger = fresh(*d.PHONE, 10)
    for word in ("がっこう", "に", "でんしゃ", "で", "いく"):
        finger.type(word, 150)
        finger.tap("空白", 150)
    finger.tap("確定", 200)
    finger.play()
    time.sleep(1.5)
    print("   ", text())
    assert text() == "学校に電車で行く", text()
    print("空白の長押しで、読みの途中へ")
    for steps, seed in ((1, 11), (2, 12), (3, 13), (4, 14)):
        finger = fresh(*d.PHONE, seed)
        finger.type("たまこやき", 170)
        finger.rest(500)
        far = -(14 * steps + 5)
        finger.stroke("空白", [(0, 0), (far * 0.6, 4), (far, 9)], 260 + 60 * steps, hold=480)
        finger.rest(250)
        finger.type("ん", 170)
        finger.play()
        time.sleep(0.8)
        got = text()
        print(f"    {steps}つ左: {got}")
        assert got == "たまこやき"[:5 - steps] + "ん" + "たまこやき"[5 - steps:], got
    print("空白の長押しで、確定した文の中を行き来")
    finger = fresh(*d.PHONE, 15)
    finger.type("あいうえお", 170)
    finger.tap("確定", 200)
    finger.rest(600)
    finger.stroke("空白", [(0, 0), (-50, 5), (-50, 5), (-25, 8)], 900, hold=480)
    finger.rest(400)
    finger.type("ん", 170)
    finger.tap("確定", 200)
    finger.play()
    time.sleep(0.8)
    print("   ", text())
    # 3つ左へ行って、1つ戻る
    assert text() == "あいうんえお", text()
    print("確定した文の中を、素早く動かす")
    for ms, seed in ((15, 19), (40, 20), (120, 21), (300, 22)):
        finger = fresh(*d.PHONE, seed)
        finger.type("あいうえお", 170)
        finger.tap("確定", 200)
        finger.rest(600)
        finger.stroke("空白", [(0, 0), (-49, 3)], ms, hold=480)
        finger.rest(400)
        finger.type("ん", 170)
        finger.tap("確定", 200)
        finger.play()
        time.sleep(0.8)
        print(f"    {ms}ミリ秒: {text()}")
        assert text() == "あいんうえお", text()


def stolen():
    """ホームへの払いや通知などで、指の動きを途中でシステムに取り上げられる"""
    print("取り上げられたあと")
    finger = fresh(*d.PHONE, 17)
    for name in ("あ", "わ", "空白", "削除", MARK, "確定"):
        x, y = finger.keys[name]
        for wait in ("0.05", "0.6"):
            d.tap(d.key("か"))
            time.sleep(0.5)
            before = text()
            d.shell(f"input motionevent DOWN {x} {y}; sleep {wait}; input motionevent MOVE {x} {y - 60}; input motionevent CANCEL {x} {y - 60}")
            time.sleep(0.5)
            after = text()
            if name != "削除":  # 押し続けた削除は、取り上げられる前に消してよい
                assert after == before, f"取り上げられた {name} が効いた: {before} が {after}"
            d.tap(d.key("さ"))
            time.sleep(0.5)
            assert text() == after + "さ", f"{name} のあとのタップが抜けた: {after} が {text()}"
            d.tap(d.key("確定"))
            time.sleep(0.5)


def kinds():
    """「あa1」を、打ちながら続けて押す"""
    print("あa1")
    finger = fresh(*d.PHONE, 16)
    japanese = finger.keys
    d.tap(d.key(KINDS))
    d.key("a")
    finger.learn()
    latin = finger.keys
    d.tap(d.key(KINDS))
    d.key("1")
    finger.learn()
    digits = finger.keys
    d.tap(d.key(KINDS))
    d.key("あ")
    for _ in range(2):
        finger.keys = japanese
        finger.type("ごご", 170)
        finger.tap(KINDS, 220)
        finger.tap(KINDS, 220)
        finger.keys = digits
        finger.tap("3", 200)
        finger.tap(KINDS, 220)
        finger.keys = japanese
        finger.type("じ", 170)
        finger.rest(900)
        finger.tap("確定", 250)
        finger.tap(KINDS, 250)
        finger.keys = latin
        for c in "ok":
            key, direction = FLICKS[c]
            finger.flick(key, direction, 220)
        finger.tap(KINDS, 220)
        finger.tap(KINDS, 220)
    finger.play()
    time.sleep(1)
    print("   ", text())
    assert text() == "午後3時ok" * 2, text()
    print("数字と読点の続き")
    finger = fresh(*d.PHONE, 18)
    for numbers, kana in (("10", "、"), ("11", "にち")):
        finger.keys = japanese
        finger.tap(KINDS, 220)
        finger.tap(KINDS, 220)
        finger.keys = digits
        for c in numbers:
            finger.tap(c, 200)
        finger.tap(KINDS, 220)
        finger.keys = japanese
        finger.type(kana, 170)
    finger.play()
    time.sleep(2)
    print("   ", text())
    assert text() == "10、11日", text()


def tablet():
    print("タブレットの12キー")
    size, density = d.TABLET
    # Tab S9+ と同じ3ボタンのナビゲーションにする
    d.use_buttons()
    # このエミュレーターのホームアプリは、高さ60dpのタスクバーを、キーボードにだけ48dpと伝える (dumpsys window の
    # insetsSizeOverrides)。どのキーボードも下が12dp隠れ、押すと別のアプリが開く。Kanae からは本当の高さを知れない
    d.shell("pm disable-user --user 0 com.google.android.apps.nexuslauncher")
    time.sleep(5)

    def twelve():
        if any(n.description == "12キーに切り替え" for n in d.screen()):
            d.tap(d.key("12キーに切り替え"))
            time.sleep(1.5)

    d.open_app(size, density, True)
    twelve()
    print("  ナビゲーションバー:", d.shell("dumpsys window | grep -E 'mSource=InsetsSource .*type=navigationBars'", check=False).strip() or "なし")
    wrong = readings(size, density, True, {"ふつう": 170})
    assert not wrong, f"{len(wrong)}文で、打った字と違う"


def become_root():
    """起動してすぐは接続が切れることがあるので、root になれたと確かめるまで頼み直す"""
    for _ in range(10):
        answer = d.adb("root", check=False)
        time.sleep(3)
        d.adb("wait-for-device")
        if d.shell("id -u", check=False).strip() == "0":
            return
        print("  root になれない:", answer.strip(), flush=True)
    raise AssertionError("root になれない")


def main():
    d.adb("install", "-r", "-t", sys.argv[1])
    d.reader.install()
    become_root()
    with tempfile.TemporaryDirectory() as out:
        subprocess.run(["cc", "-O2", "-static", "-o", f"{out}/touch-replay", str(HERE / "touch-replay.c")], check=True)
        d.adb("push", f"{out}/touch-replay", REPLAY)
    d.shell(f"chmod 755 {REPLAY}; settings put secure show_ime_with_hard_keyboard 1; settings put global window_animation_scale 0")
    d.settle()
    d.shell("logcat -c")
    failed = []
    for check in (reading, returning, live, editing, kinds, stolen, tablet):
        asked = [name.split("/") for name in sys.argv[2:]]
        if asked and check.__name__ not in [name for name, *_ in asked]:
            continue
        paces = {pace: PACES[pace] for name, *some in asked for pace in some if name == check.__name__}
        try:
            check(paces) if paces else check()
        except Exception:
            traceback.print_exc()
            d.shoot(f"failure-typing-{check.__name__}")
            # ほかのアプリへ移ったときに、何がきっかけかを残す
            print(d.shell("logcat -d | grep -E 'START u0|TouchInteractionService|SwipeUp' | tail -30", check=False))
            failed.append(check.__name__)
    if d.crashed():
        failed.append("クラッシュ")
    if failed:
        sys.exit(f"落ちた試験: {' '.join(failed)}")
    print("OK")


if __name__ == "__main__":
    main()
