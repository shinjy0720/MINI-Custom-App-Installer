#!/usr/bin/env bash
# iDrive 앱 클린 삭제(plclean.sh)를 임시 폴더에서 실제로 돌려 본다(실차 없음). 절대 경로만 임시 폴더로 바꾼다.
#   tools/qa/pl-clean-test.sh <plclean.sh>
set -euo pipefail
SRC=$1; W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
mkdir -p "$W/bin"; printf '#!/bin/sh\nexit 0\n' > "$W/bin/pidin"; chmod 755 "$W/bin/pidin"
SHELLS=bash; for s in dash mksh ksh; do command -v $s >/dev/null && SHELLS="$SHELLS $s"; done
tool() { printf '#!/bin/sh\necho "$0 $*" >> "%s/tool.calls"\necho "restore -> done"\nexit %s\n' "$R" "$2" > "$1"; chmod 755 "$1"; }
fresh() { R=$W/r; rm -rf "$R"; I=$R/var/opt/hmi/data/ID5; P=$I/Plugins
  mkdir -p "$P/MINIApps" "$P/RealtimeGauge" "$P/BoostDeck" "$P/DeckAppearance" "$P/CarPlayMenu" "$P/AaHudMenu" "$I/MINITheme/factory/mini" "$I/DeckAppearance-accent/factory" "$I/PluginBackups/20261201" "$I/other" "$R/dev/shmem"
  : > "$P/MINIApps/.installed-by-mini-installer"; : > "$P/RealtimeGauge/.installed-by-mini-installer"
  tool "$P/MINIApps/mini-theme-qnx" 0; tool "$P/DeckAppearance/deck-accent-qnx" 0
  echo so > "$P/CarPlayMenu/libCarPlayMenu.so"; echo so > "$P/AaHudMenu/libAaHudMenu.so"; echo so > "$P/BoostDeck/libBoostDeck.so"
  echo f > "$I/MINITheme/factory/mini/bg.png"; echo f > "$I/DeckAppearance-accent/factory/x.pbc"
  for f in MINIDeck.engine MINIApps.fit MINIAmbient.prefs LaunchDeck.records BoostDeck.prefs ShiftDeck.v3.prefs ID6DctTemperature.prefs sportdeck-prefs.bin gateway-ip.txt; do echo d > "$I/$f"; done
  echo keep > "$I/other/factory.dat"; echo keep > "$I/persist.bin"; mkdir -p "$I/carplaymenu"; echo 1 > "$I/carplaymenu/hud_guidance"
  echo l > "$R/dev/shmem/miniapps-gear"; echo l > "$R/dev/shmem/carplaymenu-pos"
  sed -E "s#(^|[= \"'(])/(var|dev/shmem)#\1$R/\2#g" "$SRC" > "$W/clean.sh"; }
run() { OUT=$(PATH="$W/bin:$PATH" $S "$W/clean.sh" "${1:-clean}" 2>&1) && RC=0 || RC=$?; }
fail() { echo "FAIL [$S] $1"; echo "$OUT"; exit 1; }
ok() { [ "$RC" = 0 ] && [[ $OUT == *PL_CLEAN_OK* ]] || fail "$1: PL_CLEAN_OK 없음"; }
left() { [[ $OUT == *PL_CLEAN_LEFT* ]] && [[ $OUT != *PL_CLEAN_OK* ]] || fail "$1: PL_CLEAN_LEFT 없음"; }
others() { [ -f "$P/CarPlayMenu/libCarPlayMenu.so" ] && [ -f "$P/AaHudMenu/libAaHudMenu.so" ] && [ -f "$I/other/factory.dat" ] && [ -f "$I/persist.bin" ] && [ -f "$I/carplaymenu/hud_guidance" ] && [ -f "$R/dev/shmem/carplaymenu-pos" ] || fail "$1: 다른 것을 건드림"; }
onlyskip() { [ "$(ls "$P" | tr '\n' ' ')" = "AaHudMenu CarPlayMenu " ] || fail "$1: 앱 폴더가 남음: $(ls "$P" | tr '\n' ' ')"; }
nodata() { [ "$(ls "$I" | tr '\n' ' ')" = "Plugins carplaymenu other persist.bin " ] || fail "$1: 데이터가 남음: $(ls "$I" | tr '\n' ' ')"; }
tree() { (cd "$R" && find . \( -type f -o -type l \) | sort | while read f; do echo "$f $(cksum < "$f" 2>/dev/null)"; done; find . -type d | sort); }
for S in $SHELLS; do
  fresh; run; ok 전부; onlyskip 전부; nodata 전부; others 전부
  [ "$(cat "$R/tool.calls")" = "$P/MINIApps/mini-theme-qnx --restore"$'\n'"$P/DeckAppearance/deck-accent-qnx --restore" ] || fail "전부: 되돌리기 도구 호출이 다름: $(cat "$R/tool.calls")"
  [ ! -e "$R/dev/shmem/miniapps-gear" ] || fail "전부: 임시 기록 남음"
  run; ok 두번째; [[ $OUT == *"이미 깨끗합니다"* ]] || fail "두번째: 이미 깨끗하다고 하지 않음"
  fresh; B=$(tree); run scan; left 점검; [ "$B" = "$(tree)" ] || fail "점검이 무언가 바꿈"
  # 테마 되돌리기가 실패하면: 그 도구가 든 앱과 순정 사본은 남고, 나머지는 지운다
  fresh; tool "$P/MINIApps/mini-theme-qnx" 19; run; left 테마되돌리기실패; others 테마되돌리기실패
  [ -f "$P/MINIApps/mini-theme-qnx" ] && [ -f "$I/MINITheme/factory/mini/bg.png" ] && [ ! -e "$P/BoostDeck" ] && [ ! -e "$P/RealtimeGauge" ] && [ ! -e "$I/DeckAppearance-accent" ] || fail "테마되돌리기실패: 도구·사본이 지워졌거나 다른 앱이 남음"
  # 파티션이 쓰기 가능으로 남았다는 코드 17 은 되돌리기 성공
  fresh; tool "$P/MINIApps/mini-theme-qnx" 17; run; ok 코드17; onlyskip 코드17
  # 순정 사본만 있고 도구가 없으면: 사본은 남긴다
  fresh; rm -rf "$P/DeckAppearance"; run; left 도구없음; [ -f "$I/DeckAppearance-accent/factory/x.pbc" ] && [ ! -e "$I/MINITheme" ] && [ ! -e "$P/MINIApps" ] || fail "도구없음: 사본이 지워졌거나 다른 것이 남음"
  # 앱이 하나도 없고 플러그인 폴더도 없는 차
  fresh; rm -rf "$P" "$I/MINITheme" "$I/DeckAppearance-accent" "$I/PluginBackups"; for f in "$I"/*.*; do case "$f" in */persist.bin) ;; *) rm -f "$f";; esac; done; rm -f "$I/sportdeck-prefs.bin"; run; ok 없음
done
echo "iDrive 앱 클린 삭제 시험 통과 ($SHELLS)"
