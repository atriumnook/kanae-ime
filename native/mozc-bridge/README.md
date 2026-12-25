# mozc-bridge

Mozc の変換エンジンと OSS 版の辞書を、`libkanae_mozc.so` 1つにまとめる。

- `kanae_mozc.h` / `kanae_mozc.cc`: C の関数だけの窓口。Rust の `kanae-core` が実行時に読み込む。
- `BUILD.bazel`: Mozc のソースの `src/kanae/` に重ねて置く。Mozc の側は書き換えない。
- `MOZC_COMMIT`: 使う Mozc の版。上げるときはここだけを変える。
- `build.sh`: 取得からビルドまで。APK を作る前に一度実行する(`out/arm64-v8a/` に置かれる)。
