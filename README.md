# Kanae

完全ローカルの Android 日本語 IME。仕様は [docs/SPEC.md](docs/SPEC.md)。いまは v0.1(試作)。

## ビルド

必要なもの: JDK 17 以上、Android SDK 36、NDK 27.3.13750724、Rust(stable)、`cargo install cargo-ndk --version 4.1.2 --locked`

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Rust のビルドと UniFFI の Kotlin 生成は Gradle から自動で動く。

## 試験

```sh
cd rust && cargo test && cargo clippy --all-targets   # 入力コア
./gradlew test                                        # Kotlin(本物の Rust を呼ぶ)
LC_ALL=C.UTF-8 gradle -p tools/host-check test        # Android SDK なしで画面と接続を確かめる
tools/check-apk.sh app/build/outputs/apk/debug/app-debug.apk
tools/device-check.py app/build/outputs/apk/debug/app-debug.apk  # エミュレーターで実際に打つ
```

`tools/host-check` は、先に `cd rust && cargo build -p kanae-core` が要る。画面の画像を `build/screenshots/` に出す。

## 境界

- Kotlin と Rust の境界は `rust/kanae-core/src/kanae.udl`、変換エンジンの抽象は `core-bridge` の `InputEngine`。
- UI は `KeyAction` を出すだけ。文字の解釈は `KeyboardController` と `kanae-core` が受け持つ。
- `app.kanae.ime.android` だけが Android に依存する。ほかは PC 上で試験できる。

## v0.1 で決めたこと

- パスワード・数字・電話の欄では、文字を変換エンジンに渡さず直接入力する。学習とクリップボード履歴は、まだ機能自体がない。
- 地球儀のキーは日本語と英字の切り替えだけに使う。他のキーボードアプリへ移るキーは置かない(移るときは Android のキーボード切り替えを使う)。
- スマートフォンの左上のキーで、12キーと QWERTY を切り替える。選択は言語ごとに端末に保存する。パスワードなどの直接入力の欄では、全部の記号が打てるように必ず QWERTY にする。
- 英字の12キーは、中央・左・上・右の順に英字、下に電話と同じ並びの数字を置く。
- 記号のキーは文字ではなく単色の線で描く。書体にない字は端末の絵文字で補われ、色が付くことがあるため。
- 英語と判定した語の後ろの空白キーは、変換せずに語を確定して半角空白を入れる。
- 文の途中での日英の切り分けはしない。判定は未確定の1かたまりごと(Phase 3 で扱う)。
- 辞書は自作の約190語。Phase 2 で Mozc に置き換える。
- 書体は IBM Plex Sans JP 3.0.0(Regular と Medium)。SIL OFL 1.1 で、名前「Plex」が予約されているため、字を間引かず公式の npm パッケージの WOFF2 を TTF に戻しただけで同梱する。ライセンス文は APK の `assets/licenses/` に入る。
