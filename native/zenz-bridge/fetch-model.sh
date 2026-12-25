#!/usr/bin/env bash
# 変換モデル zenz-v3-small(CC BY-SA 4.0)を model/zenz.gguf に取ってくる。72MB ある。
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
revision=d48369e21adb9f49903eb7c54be1a1d9723eb805
url=https://huggingface.co/Miwa-Keita/zenz-v3-small-gguf/resolve/$revision/ggml-model-Q5_K_M.gguf
out=$here/model/zenz.gguf

if [ ! -f "$out" ]; then
    mkdir -p "$here/model"
    curl -fsSL --retry 3 -o "$out.part" "$url"
    mv "$out.part" "$out"
fi
sha256sum "$out"
(cd "$here/model" && sha256sum -c "$here/model.sha256")
