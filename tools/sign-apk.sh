#!/usr/bin/env bash
# 使い方: KANAE_SIGNING_KEY=... tools/sign-apk.sh <元のapk> <署名したapk>
# GitHub の Secrets にある鍵で APK を署名し直す。鍵の作り方は tools/new-signing-key.ps1。
set -euo pipefail
sdk=${ANDROID_HOME:?ANDROID_HOME を設定してください}
tools=$(ls -d "$sdk"/build-tools/3[5-9]* | sort -V | tail -1)
: "${KANAE_SIGNING_KEY:?鍵がない}"

umask 077
work=$(mktemp -d)
trap 'rm -f "${work:?}/key.p12"; rmdir "${work:?}"' EXIT
base64 -di <<<"$KANAE_SIGNING_KEY" > "$work/key.p12"
unset KANAE_SIGNING_KEY
# "kanae" は PKCS12 の形式に要る決まった値で、秘密ではない。秘密は Secrets の値そのもの
"$tools/apksigner" sign --ks "$work/key.p12" --ks-type PKCS12 --ks-pass pass:kanae --out "$2" "$1"

signer=$("$tools/apksigner" verify --print-certs "$2" | sed -n 's/.*certificate SHA-256 digest: //p')
echo "署名した証明書: $signer"
# 証明書は公開してよい情報。これと違う鍵では、入れてある Kanae に上書きできない
expected=$(dirname "$0")/signing-certificate.sha256
if [ -f "$expected" ] && [ "$signer" != "$(cat "$expected")" ]; then
    echo "NG: いつもの鍵ではない。$expected と違う" >&2
    exit 1
fi
