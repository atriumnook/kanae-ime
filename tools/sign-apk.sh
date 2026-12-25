#!/usr/bin/env bash
# 使い方: KANAE_SIGNING_KEY=... tools/sign-apk.sh <元のapk> <署名したapk>
# signing/kanae.p12 の鍵で APK を署名し直す。KANAE_SIGNING_KEY は、その鍵を開けるパスワード。
set -euo pipefail
sdk=${ANDROID_HOME:?ANDROID_HOME を設定してください}
tools=$(ls -d "$sdk"/build-tools/3[5-9]* | sort -V | tail -1)
signing=$(dirname "$0")/../signing
: "${KANAE_SIGNING_KEY:?鍵のパスワードがない}"

"$tools/apksigner" sign --ks "$signing/kanae.p12" --ks-type PKCS12 --ks-pass env:KANAE_SIGNING_KEY --out "$2" "$1"

# 証明書は公開してよい情報。これが変わると、入れてある Kanae に上書きできない
signer=$("$tools/apksigner" verify --print-certs "$2" | sed -n 's/.*certificate SHA-256 digest: //p')
echo "署名した証明書: $signer"
[ "$signer" = "$(cat "$signing/certificate.sha256")" ] || { echo "NG: いつもの鍵ではない" >&2; exit 1; }
