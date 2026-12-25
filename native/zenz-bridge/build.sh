#!/usr/bin/env bash
# llama.cpp と窓口を libkanae_zenz*.so にまとめる。
#   native/zenz-bridge/build.sh          Android arm64-v8a 用 → out/arm64-v8a/
#   native/zenz-bridge/build.sh linux    手元の Linux での試験用 → out-linux/
# 必要なもの: git、cmake、ninja。Android 用には ANDROID_NDK_HOME か ANDROID_NDK も。llama.cpp は自動で取ってくる。
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
target=${1:-android}
llama=${LLAMA_DIR:-$here/.llama.cpp}
commit=$(cat "$here/LLAMA_COMMIT")

if [ ! -d "$llama/.git" ]; then git init -q "$llama"; fi
if [ "$(git -C "$llama" rev-parse -q --verify HEAD || true)" != "$commit" ]; then
    git -C "$llama" fetch -q --depth 1 https://github.com/ggml-org/llama.cpp "$commit"
    git -C "$llama" checkout -q --force "$commit"
fi

# build <置き場所> <ファイル名> <cmake の引数...>
build() {
    local out=$1 name=$2 work
    shift 2
    work=$here/.build/$name
    cmake -S "$here" -B "$work" -G Ninja -DCMAKE_BUILD_TYPE=Release -DLLAMA_DIR="$llama" "$@" > /dev/null
    cmake --build "$work" --target kanae_zenz
    mkdir -p "$out"
    cp "$work/libkanae_zenz.so" "$out/$name"
}

case $target in
android)
    ndk=${ANDROID_NDK_HOME:-${ANDROID_NDK:?NDK の場所を ANDROID_NDK_HOME に入れる}}
    android=(-DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a
        -DANDROID_PLATFORM=android-31 -DANDROID_STL=c++_static)
    out=$here/out/arm64-v8a
    # 新しい CPU の命令を使うものは速いが、古い端末と仮想端末では動かない。両方を入れ、動かすときに選ぶ
    build "$out" libkanae_zenz.so "${android[@]}" -DGGML_CPU_ARM_ARCH=armv8-a
    build "$out" libkanae_zenz_fast.so "${android[@]}" -DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+i8mm+fp16
    strip=$(ls "$ndk"/toolchains/llvm/prebuilt/*/bin/llvm-strip)
    "$strip" --strip-unneeded "$out"/libkanae_zenz*.so
    ;;
linux)
    out=$here/out-linux
    build "$out" libkanae_zenz.so
    ;;
*) echo "使い方: $0 [android|linux]" >&2; exit 2 ;;
esac
ls -l "$out"
