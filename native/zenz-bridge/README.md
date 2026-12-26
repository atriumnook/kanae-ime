変換モデル Zenz を動かす部分。llama.cpp(`LLAMA_COMMIT` に固定)を、`kanae_zenz.h` の窓口だけを見せる `.so` にまとめる。

- `build.sh`: Android arm64 用に2つ作る。`libkanae_zenz_fast.so` は新しい CPU の命令を使い、`libkanae_zenz.so` はどの arm64 でも動く。どちらを読むかは、動かすときに kanae-core が選ぶ。`build.sh linux` で PC 用。
- `fetch-model.sh`: モデル(zenz-v3-small、CC BY-SA 4.0、72MB)を `model/` に取ってくる。中身は `model.sha256` で確かめる。リポジトリには入れない。
- `examples.tsv`: 変換の良さを測るときに、いっしょに見る文。

APK を作る前に、上の2つを動かしておく。
変換の良さは `.github/workflows/zenz-bench.yml` が AJIMEE-Bench で測る。
