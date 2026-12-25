# mozc-bridge

Mozc の変換エンジンと OSS 版の辞書を、`libkanae_mozc.so` 1つにまとめる。

- `kanae_mozc.h` / `kanae_mozc.cc`: C の関数だけの窓口。Rust の `kanae-core` が実行時に読み込む。
- `BUILD.bazel`: Mozc のソースの `src/kanae/` に重ねて置く。Mozc の側は書き換えない。
- `MOZC_COMMIT`: 使う Mozc の版。上げるときはここを変え、`licenses.py` で APK に入れるライセンス文を作り直す。
- `build.sh`: 取得からビルドまで。APK を作る前に一度実行する(`out/arm64-v8a/` に置かれる)。

PC で本物の Mozc とつないで試すとき:

```sh
native/mozc-bridge/build.sh linux
cd rust && KANAE_MOZC_LIBRARY=$PWD/../native/mozc-bridge/out-linux/libkanae_mozc.so cargo test --test mozc
```
