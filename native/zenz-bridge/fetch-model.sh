#!/usr/bin/env bash
# 変換モデル nagamochi-v1-stage2(重みは Apache-2.0、トークナイザは CC BY-SA 4.0)を model/nagamochi.gguf に取ってくる。79MB ある。
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
revision=f8c94fb3efe4915b21dddf8bdeafd3a27682d8d4
url=https://huggingface.co/Miwa-Keita/nagamochi-v1-stage2-gguf/resolve/$revision/model-Q5_K_M.gguf
out=$here/model/nagamochi.gguf

# model/ の中身はすべて APK に入る。前のモデルが残っていれば消す
rm -f "$here/model/zenz.gguf"

if [ ! -f "$out" ]; then
    mkdir -p "$here/model"
    curl -fsSL --retry 3 -o "$out.part" "$url"
    mv "$out.part" "$out"
fi
sha256sum "$out"
(cd "$here/model" && sha256sum -c "$here/model.sha256")
