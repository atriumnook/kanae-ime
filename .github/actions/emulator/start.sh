#!/usr/bin/env bash
# エミュレーターを動かし、使えるようになるまで待つ。保存した状態を戻せないときは、普通に起動する
set -eu
# 既定の1コアだと、起動直後は Android 自体が応答しなくなることがある
nohup "$ANDROID_HOME/emulator/emulator" -avd kanae -no-window -no-audio -no-boot-anim \
  -no-metrics -gpu swiftshader_indirect -memory 4096 -cores 4 "$@" > emulator.log 2>&1 &
emulator=$!
began=$SECONDS
for _ in $(seq 600); do
  kill -0 $emulator || { cat emulator.log; exit 1; }
  if [ "$(timeout 10 "$ANDROID_HOME/platform-tools/adb" shell getprop sys.boot_completed 2> /dev/null)" = 1 ]; then
    grep -i 'loaded snapshot' emulator.log || true
    echo "$((SECONDS - began))秒で使えるようになった"
    exit 0
  fi
  sleep 1
done
tail -50 emulator.log
exit 1
