#!/usr/bin/env bash
# 使い方: tools/check-apk.sh <apk>
# APK がリリースビルドで、権限を求めず、arm64 だけを含み、16KB ページの端末でも読めることを確かめる。
set -euo pipefail
apk=$(realpath "$1")
sdk=${ANDROID_HOME:?ANDROID_HOME を設定してください}
tools=$(ls -d "$sdk"/build-tools/3[5-9]* | sort -V | tail -1)
fail() { echo "NG: $1" >&2; exit 1; }

permissions=$("$tools/aapt2" dump permissions "$apk")
echo "$permissions"
# AndroidX が、アプリの中だけで使うために自分で決めて自分で持つもの。ほかは、ライブラリが足したものも含めて認めない
own="uses-permission: name='app.kanae.ime.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'"
if grep '^uses-permission' <<<"$permissions" | grep -vxF "$own"; then fail "権限を求めている"; fi

if "$tools/aapt2" dump badging "$apk" | grep '^application-debuggable'; then fail "デバッグビルドになっている"; fi
# Compose が持っている、先に機械語にしておくコードの一覧。ないと、入れた直後の描画が遅い
unzip -l "$apk" assets/dexopt/baseline.prof >/dev/null || fail "ベースラインプロファイルがない"

"$tools/aapt2" dump badging "$apk" | grep "^package: name='app.kanae.ime' " || fail "アプリの ID が違う。入れてある Kanae に上書きできない"
# R8 が名前を変えると、クラッシュログの場所の名前が読めなくなる。ファイル名と行番号は R8 がいつも書き換えるので見ない
code=$(mktemp -d)
unzip -q "$apk" 'classes*.dex' -d "$code"
for dex in "$code"/*.dex; do "$tools/dexdump" "$dex"; done > "$code/all.txt"
for name in ime/KeyboardController ime/SpeedLog bridge/RustInputEngine; do
    grep "Class descriptor  : 'Lapp/kanae/$name;'" "$code/all.txt" || fail "$name の名前が変わっている"
done

licenses=(IBM-Plex-Sans-JP Mozc emojibase AOSP-English-Dictionary nagamochi llama.cpp libraries Rust-Standard-Library)
libraries=(libkanae_core libkanae_mozc libjnidispatch libkanae_zenz libkanae_zenz_fast)
unzip -l "$apk" assets/nagamochi.gguf >/dev/null || fail "変換モデルがない"
if unzip -l "$apk" assets/zenz.gguf >/dev/null; then fail "前の変換モデルが残っている"; fi
for name in "${licenses[@]}"; do
    unzip -l "$apk" "assets/licenses/$name.txt" >/dev/null || fail "$name のライセンス文がない"
done

work=$(mktemp -d)
unzip -q "$apk" 'lib/*' -d "$work"
[ "$(ls "$work/lib")" = arm64-v8a ] || fail "arm64-v8a 以外の ABI がある"
for name in "${libraries[@]}"; do
    [ -f "$work/lib/arm64-v8a/$name.so" ] || fail "$name.so がない"
done
for so in "$work"/lib/arm64-v8a/*.so; do
    align=$(readelf -lW "$so" | awk '$1 == "LOAD" { print $NF }' | sort -u)
    echo "$(basename "$so"): $align"
    for a in $align; do (( a >= 0x4000 )) || fail "$(basename "$so") が 16KB に揃っていない"; done
done
"$tools/zipalign" -c -P 16 4 "$apk" || fail "APK 内の .so が 16KB に揃っていない"
ls -l "$apk"
echo OK
