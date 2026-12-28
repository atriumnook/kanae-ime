

# ここから下は、Kanae の tools/device-check.py の最後の main() と置き換えてつなぐ。
# v0.10 の上に v0.11 を入れて、前のモデルが消え、変換できることを確かめる。引数は v0.10 と v0.11 の apk
def files():
    return shell(f"run-as {PACKAGE} ls -l no_backup")


def version():
    return shell(f"dumpsys package {PACKAGE} | grep -E 'versionName|versionCode|InstallTime'")


def sentence():
    size, density = PHONE
    open_app(size, density)
    press_all("このくすりか", density)
    tap(key("濁点・半濁点・小文字"))
    wait("この薬が", lambda ns: fields(ns)[0].text == "この薬が", 90)
    tap(key("確定"))
    press_all("よくきく", density)
    wait("選び直した変換", lambda ns: fields(ns)[0].text == "この薬がよく効く", 90)
    key("AI 適用済み")


print("初めに入れる:", adb("install", "-r", "-t", sys.argv[1]), version())
shell("settings put secure show_ime_with_hard_keyboard 1")
settle()
shell("settings put global kanae_zenz_patience 60")
start()
sentence()
before = files()
print("v0.10 のファイル:", before)
assert "zenz.gguf" in before
print("上書き:", adb("install", "-r", "-t", sys.argv[2]), version())
time.sleep(5)
print("使っているキーボード:", shell("settings get secure default_input_method"))
sentence()
after = files()
print("v0.11 のファイル:", after)
assert "nagamochi.gguf" in after and "zenz.gguf" not in after
assert not crashed()
print("OK")
