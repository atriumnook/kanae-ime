#!/usr/bin/env bash
# 使い方: tools/check-apk.sh <apk>
# APK がネット権限を持たず、いつもの鍵で署名され、arm64 だけを含み、16KB ページの端末でも読めることを確かめる。
set -euo pipefail
apk=$(realpath "$1")
sdk=${ANDROID_HOME:?ANDROID_HOME を設定してください}
tools=$(ls -d "$sdk"/build-tools/3[5-9]* | sort -V | tail -1)
fail() { echo "NG: $1" >&2; exit 1; }

permissions=$("$tools/aapt2" dump permissions "$apk")
echo "$permissions"
if grep -q 'android\.permission\.INTERNET' <<<"$permissions"; then fail "INTERNET 権限がある"; fi

# app/signing/kanae.keystore の証明書。これが変わると、入れてある Kanae に上書きできない
certificate=06760e1452b89eec91e0e787579fc196ac3c36da20df84d25e9d6e0805b69e02
signers=$("$tools/apksigner" verify --print-certs "$apk")
grep 'certificate SHA-256' <<<"$signers"
grep -q "certificate SHA-256 digest: $certificate" <<<"$signers" || fail "いつもの鍵で署名されていない"

for name in IBM-Plex-Sans-JP Mozc; do
    unzip -l "$apk" "assets/licenses/$name.txt" >/dev/null || fail "$name のライセンス文がない"
done

work=$(mktemp -d)
unzip -q "$apk" 'lib/*' -d "$work"
[ "$(ls "$work/lib")" = arm64-v8a ] || fail "arm64-v8a 以外の ABI がある"
[ -f "$work/lib/arm64-v8a/libkanae_core.so" ] || fail "libkanae_core.so がない"
[ -f "$work/lib/arm64-v8a/libkanae_mozc.so" ] || fail "libkanae_mozc.so がない"
[ -f "$work/lib/arm64-v8a/libjnidispatch.so" ] || fail "JNA のネイティブ部分がない"
for so in "$work"/lib/arm64-v8a/*.so; do
    align=$(readelf -lW "$so" | awk '$1 == "LOAD" { print $NF }' | sort -u)
    echo "$(basename "$so"): $align"
    for a in $align; do (( a >= 0x4000 )) || fail "$(basename "$so") が 16KB に揃っていない"; done
done
"$tools/zipalign" -c -P 16 4 "$apk" || fail "APK 内の .so が 16KB に揃っていない"
ls -l "$apk"
echo OK
