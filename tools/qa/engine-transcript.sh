#!/usr/bin/env bash
# 설치 엔진 회귀 시험(실차 없음): 가짜 헤드유닛에 모든 엔진 동작을 돌려 보낸 명령·올린 바이트·로그를 기록하고
# installer/core/src/test/resources/engine-transcript.golden.txt 와 비교한다.
#   tools/qa/engine-transcript.sh [jsch.jar]          → 다르면 차이를 보여 주고 실패(1)
#   tools/qa/engine-transcript.sh [jsch.jar] --update → 기준 파일을 지금 결과로 바꿈(의도한 변경일 때만)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
JSCH="${1:-$ROOT/build/libs/jsch-0.2.16.jar}"
[ -f "$JSCH" ] || { echo "JSch jar 가 없습니다: $JSCH (installer-exe.yml 의 Download JSch 단계와 같은 파일)"; exit 2; }
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
find "$ROOT/installer/core/src/main/java" "$ROOT/installer/core/src/test/java" -name '*.java' > "$OUT/src.txt"
javac --release 17 -encoding UTF-8 -nowarn -cp "$JSCH" -d "$OUT/classes" @"$OUT/src.txt"
java -Dstdout.encoding=UTF-8 -Dfile.encoding=UTF-8 -cp "$OUT/classes:$JSCH" com.evo6.minihud.core.EngineTranscript > "$OUT/now.txt"
java -Dfile.encoding=UTF-8 -cp "$OUT/classes:$JSCH" com.evo6.minihud.core.AaScriptDump > "$OUT/aa.sh"
bash "$ROOT/tools/qa/aa-uninstall-test.sh" "$OUT/aa.sh"
java -Dfile.encoding=UTF-8 -cp "$OUT/classes:$JSCH" com.evo6.minihud.core.AaCleanScriptDump > "$OUT/clean.sh"
bash "$ROOT/tools/qa/aa-clean-test.sh" "$OUT/clean.sh"
java -Dfile.encoding=UTF-8 -cp "$OUT/classes:$JSCH" com.evo6.minihud.core.CpCleanScriptDump > "$OUT/cpclean.sh"
bash "$ROOT/tools/qa/cp-clean-test.sh" "$OUT/cpclean.sh"
java -Dfile.encoding=UTF-8 -cp "$OUT/classes:$JSCH" com.evo6.minihud.core.PlCleanScriptDump > "$OUT/plclean.sh"
bash "$ROOT/tools/qa/pl-clean-test.sh" "$OUT/plclean.sh"
GOLD="$ROOT/installer/core/src/test/resources/engine-transcript.golden.txt"
if [ "${2:-}" = "--update" ]; then cp "$OUT/now.txt" "$GOLD"; echo "기준 갱신: $GOLD"; exit 0; fi
if diff -u "$GOLD" "$OUT/now.txt"; then echo "엔진 동작 기준과 같음 ($(wc -l < "$GOLD") 줄)"; else echo "엔진 동작이 기준과 다릅니다(위 차이). 의도한 변경이면 --update"; exit 1; fi
