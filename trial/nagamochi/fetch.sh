#!/usr/bin/env bash
# 比べるモデルと llama.cpp を、決まった版で取ってくる。使い方: fetch.sh <置き場所>
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
to=$1
mkdir -p "$to"
"$here/../../native/zenz-bridge/fetch-model.sh"
curl -fsSL --retry 3 -o "$to/nagamochi.gguf" \
    https://huggingface.co/Miwa-Keita/nagamochi-v1-stage2-gguf/resolve/f8c94fb3efe4915b21dddf8bdeafd3a27682d8d4/model-Q5_K_M.gguf
echo "bac5d6a0e9dd3a110c51b242eb9239f278e1bf8a5747a8611de8b0af9743c05c  $to/nagamochi.gguf" | sha256sum -c
git init -q "$to/llama"
git -C "$to/llama" fetch -q --depth 1 https://github.com/ggml-org/llama.cpp 620d2225cc436ab0b001e3200e590e3b286ef9ab
git -C "$to/llama" checkout -q FETCH_HEAD
curl -fsSL --retry 3 -o "$to/items.json" \
    https://raw.githubusercontent.com/azooKey/AJIMEE-Bench/401666cd56d1a570c2021798b64b6da4396bfd45/JWTD_v2/v1/evaluation_items.json
echo "e9eb668fd6aa14b1e26436f429b5550108af0a1dfd443b8cea0bcb3ab3028fca  $to/items.json" | sha256sum -c
for name in questions answer_key; do
    curl -fsSL --retry 3 -o "$to/$name.jsonl" \
        "https://raw.githubusercontent.com/fangquinlan/KanaKanji-HardBench/efc8e5e6497c5e28f151a8373b0fe5944432ee91/data/$name.jsonl"
done
(cd "$to" && sha256sum -c) <<'SUM'
d1a16c3584ba5d5ddebd95f6f86070b59dcc51457983fe47445de92ef579ed48  questions.jsonl
ef313e41f3911b2f250b5c1051400739a6ca8c7e4d759169f63ad6cb8d6a1abc  answer_key.jsonl
SUM
python3 -I "$here/hardbench.py" "$to/questions.jsonl" "$to/answer_key.jsonl" "$to/hard.json"
