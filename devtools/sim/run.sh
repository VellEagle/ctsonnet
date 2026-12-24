#!/bin/sh
# マイクラを起動せずに、CT Sonnet の AI を Kuruma の物理で走らせるテスト。
# 使い方: sh devtools/sim/run.sh <Kuruma のソースのフォルダ> [コース名|all] [周回数]
# 例:     sh devtools/sim/run.sh ../kuruma all 3
set -e
KURUMA="$1"
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$HERE/../.."
OUT="$HERE/out"
mkdir -p "$OUT" "$HERE/../../build/sim"
javac -d "$OUT" "$KURUMA"/core/src/main/java/com/jdmmc/kurumamod/physics/*.java \
    $(find "$ROOT/src/main/java/com/velleagle/ctsonnet/ai" -name '*.java') "$HERE"/*.java
java -cp "$OUT" DriveTest "${2:-all}" "${3:-3}"
