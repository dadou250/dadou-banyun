#!/usr/bin/env bash
# 不开游戏就能跑的测试，要有 JDK 21。
#   offline-test/run.sh plain 1 241     照真实大小铺一圈
#   offline-test/run.sh mess-push 50    之前留下的水没收拾、路上一直被撞，跑 50 遍
set -e
cd "$(dirname "$0")/.."
out=build/offline-test
mkdir -p "$out"
javac -encoding UTF-8 -d "$out" src/main/java/dadou/pushui/core/*.java offline-test/dadou/pushui/*.java
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp "$out" dadou.pushui.RingSim "$@"
