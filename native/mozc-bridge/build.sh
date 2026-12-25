#!/usr/bin/env bash
# Mozc の変換エンジンと辞書を libkanae_mozc.so にまとめる。
#   native/mozc-bridge/build.sh          Android arm64-v8a 用 → out/arm64-v8a/
#   native/mozc-bridge/build.sh linux    手元の Linux での試験用 → out/linux/
# 必要なもの: git、python3、bazelisk(または bazel)。Mozc のソースと NDK は自動で取ってくる。
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
target=${1:-android}
bazel=${BAZEL:-bazelisk}
mozc=${MOZC_DIR:-$here/.mozc}
commit=$(cat "$here/MOZC_COMMIT")

if [ ! -d "$mozc/.git" ]; then git init -q "$mozc"; fi
if [ "$(git -C "$mozc" rev-parse -q --verify HEAD || true)" != "$commit" ]; then
    git -C "$mozc" fetch -q --depth 1 https://github.com/google/mozc "$commit"
    git -C "$mozc" checkout -q --force "$commit"
fi

mkdir -p "$mozc/src/kanae"
cp "$here"/{BUILD.bazel,exports.lds,kanae_mozc.cc,kanae_mozc.h} "$mozc/src/kanae/"

cd "$mozc/src"
# Mozc は、内部の部品を外のパッケージから使うことを Bazel の設定で止めている。Mozc の側は書き換えず、検査だけ外す
flags=(--config release_build --check_visibility=false)
case $target in
android)
    [ -d third_party/ndk ] || python3 build_tools/update_deps.py
    "$bazel" build //kanae:android_arm64 --config oss_android "${flags[@]}"
    built=$("$bazel" cquery //kanae:android_arm64 --config oss_android "${flags[@]}" --output=files 2>/dev/null)
    out=$here/out/arm64-v8a
    ;;
linux)
    "$bazel" build //kanae:libkanae_mozc.so --config oss_linux "${flags[@]}"
    built=bazel-bin/kanae/libkanae_mozc.so
    out=$here/out/linux
    ;;
*) echo "使い方: $0 [android|linux]" >&2; exit 2 ;;
esac
mkdir -p "$out"
install -m 755 "$built" "$out/libkanae_mozc.so"
ls -l "$out/libkanae_mozc.so"
