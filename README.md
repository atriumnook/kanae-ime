# Kanae

完全ローカルの Android 日本語 IME。仕様は [docs/SPEC.md](docs/SPEC.md)。いまは v0.2(Mozc による変換)。

## ビルド

必要なもの: JDK 17 以上、Android SDK 36、NDK 27.3.13750724、Rust(stable)、`cargo install cargo-ndk --version 4.1.2 --locked`

```sh
native/mozc-bridge/build.sh   # 変換エンジン。初回だけ、10分以上かかる
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Rust のビルドと UniFFI の Kotlin 生成は Gradle から自動で動く。Mozc は時間がかかるので別にしてある([native/mozc-bridge](native/mozc-bridge/README.md))。

## 試験

```sh
cd rust && cargo test && cargo clippy --all-targets   # 入力コア
./gradlew test                                        # Kotlin(本物の Rust を呼ぶ)
LC_ALL=C.UTF-8 gradle -p tools/host-check test        # Android SDK なしで画面と接続を確かめる
tools/check-apk.sh app/build/outputs/apk/debug/app-debug.apk
tools/device-check.py app/build/outputs/apk/debug/app-debug.apk  # エミュレーターで実際に打つ
```

`tools/host-check` は、先に `cd rust && cargo build -p kanae-core` が要る。画面の画像を `build/screenshots/` に出す。
PC 向けにビルドした Mozc の場所を `KANAE_MOZC_LIBRARY` に入れると、`cargo test` と `host-check` が本物の変換でも確かめる。

## 署名の鍵

ふだんは作り直さない。作り直すと、入れてある Kanae に上書きできなくなる。作り直すときは次の1行で作り、Secrets の `KANAE_SIGNING_KEY` と控えに貼って、`tools/signing-certificate.sha256` を CI の「署名した証明書」の値に替える。

```sh
openssl req -x509 -newkey rsa:3072 -sha256 -days 36500 -noenc -subj /CN=Kanae -keyout - 2>/dev/null | openssl pkcs12 -export -passout pass:kanae | base64 -w0 | wl-copy
```

`kanae` は PKCS12 の形式に要る決まった値で、秘密ではない。

## 境界

- Kotlin と Rust の境界は `rust/kanae-core/src/kanae.udl`、変換エンジンの抽象は `core-bridge` の `InputEngine`。
- UI は `KeyAction` を出すだけ。文字の解釈は `KeyboardController` と `kanae-core` が受け持つ。
- `app.kanae.ime.android` だけが Android に依存する。ほかは PC 上で試験できる。

## v0.1 で決めたこと

- パスワード・数字・電話の欄では、文字を変換エンジンに渡さず直接入力する。クリップボード履歴は、まだ機能自体がない。
- 地球儀のキーは日本語と英字の切り替えだけに使う。他のキーボードアプリへ移るキーは置かない(移るときは Android のキーボード切り替えを使う)。
- スマートフォンの左上のキーで、12キーと QWERTY を切り替える。選択は言語ごとに端末に保存する。パスワードなどの直接入力の欄では、全部の記号が打てるように必ず QWERTY にする。
- 英字の12キーは、中央・左・上・右の順に英字、下に電話と同じ並びの数字を置く。
- 記号のキーは文字ではなく単色の線で描く。書体にない字は端末の絵文字で補われ、色が付くことがあるため。
- 英語と判定した語の後ろの空白キーは、変換せずに語を確定して半角空白を入れる。
- 文の途中での日英の切り分けはしない。判定は未確定の1かたまりごと(Phase 3 で扱う)。
- 書体は IBM Plex Sans JP 3.0.0(Regular と Medium)。SIL OFL 1.1 で、名前「Plex」が予約されているため、字を間引かず公式の npm パッケージの WOFF2 を TTF に戻しただけで同梱する。ライセンス文は APK の `assets/licenses/` に入る。

## v0.2 で決めたこと

- Mozc は公式のソースをコミットで固定し、変換エンジンと辞書だけを `libkanae_mozc.so` にまとめる。Mozc の画面やサーバーは入れない。
- Mozc を読み込めなかったときは自作の約190語の辞書で動き、候補バーに「仮辞書」と出す。黙って切り替えない。
- 変換中の矢印キーは文節を短く・長くする。空白キーを左右に滑らせると文節を移る。候補をタップすると次の文節へ進む。
- 自動変換は、打つのを止めて250ミリ秒、3文字から。設定で切るか、150〜400ミリ秒と1〜8文字の範囲で変えられる。続けて打つと、変換した部分はそのままで後ろに字が付き、手を止めるたびに全体を変換し直す。
- 数字と英字は半角で出す。
- 学習は端末内の `filesDir/mozc` だけに置く。パスワードの欄と、アプリが学習しないよう求めた欄(シークレットタブなど)では、学習も履歴の利用もしない。
- 確定した直後に削除キーを押すと、その確定で覚えた内容をまとめて取り消す。Mozkey は、末尾だけ消したときに残った部分の学習を残すが、Kanae はまだ分けない。
- 「もしかして」は Mozc 自身の表に、外来語19語の表(`rust/kanae-core/data/corrections.tsv`)を足したもの。
- 端末に入れる APK は、CI が GitHub Actions の Secrets(`KANAE_SIGNING_KEY`)の鍵で署名した `kanae-apk`。同じ鍵の間は上書きで更新でき、学習も残る。手元でビルドした APK は署名が違うので、上書きできない。
- 鍵は Secrets とパスワード管理アプリの2か所だけに置く。Secrets の値は後から読めないので、控えをなくすと上書きで更新できなくなる。証明書は `tools/signing-certificate.sha256` に固定してあり、違う鍵なら CI が落ちる。
- 12月25日に一時リポジトリへ置いた鍵(証明書 `06760e14…`)は Git の履歴に残っているが、使わない。
- `libkanae_mozc.so` に入るソフトウェアと辞書のライセンス文は、APK の `assets/licenses/Mozc.txt` にまとめる。
