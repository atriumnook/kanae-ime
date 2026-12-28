変換モデル nagamochi を動かす部分。v0.10 までは Zenz を使っていたので、フォルダーや関数の名前に zenz が残っている。llama.cpp(`LLAMA_COMMIT` に固定)を、`kanae_zenz.h` の窓口だけを見せる `.so` にまとめる。

- `build.sh`: Android arm64 用に2つ作る。`libkanae_zenz_fast.so` は新しい CPU の命令を使い、`libkanae_zenz.so` はどの arm64 でも動く。どちらを読むかは、動かすときに kanae-core が選ぶ。`build.sh linux` で PC 用。
- `fetch-model.sh`: モデル(nagamochi-v1-stage2、重みは Apache-2.0、トークナイザは CC BY-SA 4.0、79MB)を `model/` に取ってくる。中身は `model.sha256` で確かめる。リポジトリには入れない。
- `check.py`: 途中の状態を使い回した計算が、初めから計算したときと同じ値になることを確かめる。
- `examples.tsv`: 変換の良さを測るときに、いっしょに見る文。

APK を作る前に、上の2つを動かしておく。
変換の良さは `.github/workflows/zenz-bench.yml` が AJIMEE-Bench で測る。

## 途中の状態の控え

nagamochi は再帰型(RWKV-7)のモデルで、読んだ字のうち後ろの一部だけを取り消すことができない。そこで、前の文まで、読みまで、変換結果の途中まで、の3か所の状態を控えておき、使える一番長いものから読み直す。控えは llama.cpp の外に置くので、次のキーで計算をやめたあとも使える。
