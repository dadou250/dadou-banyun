#!/usr/bin/env bash
# 不开游戏就能跑的测试。要有 JDK 25，和能上网（第一次会下载一个 gson）。
#   offline-test/run.sh FlowTest 20        流程：各种故障乱来，每种跑 20 遍
#   offline-test/run.sh DangerTest 40      在别人基地里碰到事，每种跑 40 遍
#   offline-test/run.sh TransferTest 100000   搬箱子
#   offline-test/run.sh HubTest            两个号之间的联系
#   offline-test/run.sh PhoneTest          手机通知
#   offline-test/run.sh ClockTest          服务器快慢
#   offline-test/run.sh hunt.HuntTest 300  狩猎：门、牌子、地形年代、本子、手机
#   offline-test/run.sh hunt.RouteTest 6000  阶段飞行
#   offline-test/run.sh LootTest           战利品分类    MeterTest 预计时间    VeilTest 录制模式
set -e
cd "$(dirname "$0")/.."
out=build/offline-test
mkdir -p "$out"
gson="$out/gson.jar"
[ -f "$gson" ] || curl -fsSL -o "$gson" https://repo1.maven.org/maven2/com/google/code/gson/gson/2.13.1/gson-2.13.1.jar
src=src/main/java/dadou/banyun
javac -encoding UTF-8 -cp "$gson" -d "$out/classes" $(find $src/core $src/flow $src/hunt -name '*.java') $src/Account.java $src/Meter.java $src/Store.java $src/Hub.java $src/Phone.java $src/ui/Text.java $(find offline-test/dadou -name '*.java')
mkdir -p "$out/classes/assets/dadou-banyun/hunt"
cp src/main/resources/assets/dadou-banyun/hunt/natural.txt "$out/classes/assets/dadou-banyun/hunt/"
test=${1:-FlowTest}
[ $# -gt 0 ] && shift
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp "$out/classes:$gson" "dadou.banyun.$test" "$@"
