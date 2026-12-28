# nagamochi を試すためのコード

Kanae 本体では使わない。Zenz を nagamochi v1 Stage 2 に替えたときの、変換の正しさ、速さ、メモリを比べるためだけのもの。取り込まない。

- `kanae_zenz.cc`: `native/zenz-bridge` のものを、新しい llama.cpp(v0.7.0)と再帰型のモデルに合わせた版。途中の状態を控えておき、そこから読み直す。関数の形は同じ
- `check.py`: 控えを使った値が、毎回初めから計算した値と同じかを確かめる
- `speed.py`: モデルの部品だけの速さとメモリを測る
- `replay.py`: 実際の変換で呼ばれた順に計算し直し、1文あたりの時間を測る
- `accuracy.yml`、`speed.yml`: 測り終えたワークフロー。動かすときは `.github/workflows/` に置く
