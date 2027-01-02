#!/usr/bin/env bash
# CarPlay HUD 클린 삭제의 뒷정리(cpclean.sh)를 임시 폴더에서 실제로 돌려 본다(실차 없음). 절대 경로만 임시 폴더로 바꾼다.
#   tools/qa/cp-clean-test.sh <cpclean.sh>
set -euo pipefail
SRC=$1; W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
SHELLS=bash; for s in dash mksh ksh; do command -v $s >/dev/null && SHELLS="$SHELLS $s"; done
fresh() { R=$W/r; rm -rf "$R"
  mkdir -p "$R/bin" "$R/dev/shmem" "$R/var/opt/carplay-advanced-backups/originals" "$R/var/opt/carplay-advanced-backups/20261220-1" "$R/fs/sda1/opt/carplay-advanced-backups" \
    "$R/fs/sda1/opt/carplay-advanced-upload" "$R/var/opt/hmi/data/rw/Plugins/AaHudMenu" "$R/var/opt/hmi/data/rw/clusterhud/users" "$R/var/opt/aahud" \
    "$R/opt/conn/bin/carplay" "$R/opt/conn/data/carplay" "$R/opt/hmi/data/ro/mini/id5/widget/generated"
  printf '#!/bin/sh\necho screen\n' > "$R/bin/start_screen.sh"; echo orig > "$R/var/opt/carplay-advanced-backups/originals/start_screen.sh"
  echo elf > "$R/opt/conn/bin/carplay/mm-ipod"; echo elf > "$R/opt/conn/bin/Connectivity"; echo ini > "$R/opt/conn/data/carplay/carplay.ini"
  echo pbw > "$R/opt/hmi/data/ro/mini/id5/widget/generated/Spec_State_Merged.pbw"
  : > "$R/var/opt/carplay-advanced.lock"; echo sh > "$R/fs/sda1/opt/carplay-advanced-upload/carplay-advanced.sh"
  echo l > "$R/dev/shmem/carplaymenu-diag.log"; echo l > "$R/dev/shmem/carplay-screencam"; echo 1 > "$R/dev/shmem/clusterhud-pid"; echo l > "$R/dev/shmem/aahud.log"
  echo aa > "$R/var/opt/aahud/libaahud.so"; echo aa > "$R/var/opt/hmi/data/rw/clusterhud/users/aahud"
  sed -E "s#(^|[= \"'(])/(opt|fs|var|dev/shmem|bin/start_screen)#\1$R/\2#g" "$SRC" > "$W/clean.sh"; }
run() { OUT=$($S "$W/clean.sh" "${1:-clean}" 2>&1) && RC=0 || RC=$?; }
fail() { echo "FAIL [$S] $1"; echo "$OUT"; exit 1; }
ok() { [ "$RC" = 0 ] && [[ $OUT == *CP_CLEAN_OK* ]] || fail "$1: CP_CLEAN_OK 없음"; }
left() { [[ $OUT == *CP_CLEAN_LEFT* ]] && [[ $OUT != *CP_CLEAN_OK* ]] || fail "$1: CP_CLEAN_LEFT 없음"; }
swept() { for p in var/opt/carplay-advanced-backups fs/sda1/opt/carplay-advanced-backups var/opt/carplay-advanced.lock fs/sda1/opt/carplay-advanced-upload dev/shmem/carplaymenu-diag.log dev/shmem/carplay-screencam; do [ ! -e "$R/$p" ] || fail "$1: 남음 $p"; done; }
kept() { [ -f "$R/var/opt/carplay-advanced-backups/originals/start_screen.sh" ] && [ -d "$R/fs/sda1/opt/carplay-advanced-backups" ] || fail "$1: 백업이 지워짐"; }
others() { [ -f "$R/var/opt/aahud/libaahud.so" ] && [ -f "$R/var/opt/hmi/data/rw/clusterhud/users/aahud" ] && [ -d "$R/var/opt/hmi/data/rw/Plugins/AaHudMenu" ] && [ -f "$R/dev/shmem/clusterhud-pid" ] && [ -f "$R/dev/shmem/aahud.log" ] && [ -f "$R/bin/start_screen.sh" ] || fail "$1: 다른 것을 건드림"; }
tree() { (cd "$R" && find . \( -type f -o -type l \) | sort | while read f; do echo "$f $(cksum < "$f" 2>/dev/null)"; done; find . -type d | sort); }
for S in $SHELLS; do
  fresh; run; ok 순정상태; swept 순정상태; others 순정상태
  run; ok 두번째; [[ $OUT == *"이미 깨끗합니다"* ]] || fail "두번째: 이미 깨끗하다고 하지 않음"
  fresh; B=$(tree); run scan; left 점검; [ "$B" = "$(tree)" ] || fail "점검이 무언가 바꿈"
  # 아직 걸려 있는 것이 하나라도 있으면 백업을 지우지 않는다
  fresh; mkdir -p "$R/var/opt/hmi/data/rw/Plugins/CarPlayMenu"; B=$(tree); run; left 플러그인남음; [ "$B" = "$(tree)" ] || fail "플러그인남음: 무언가 지움"
  fresh; mkdir -p "$R/fs/sda1/opt/hmi/data/ID5/Plugins/CarPlayMenu"; run; left 플러그인남음디스크; kept 플러그인남음디스크
  fresh; mkdir -p "$R/var/opt/hmi/data/rw/carplaymenu"; run; left 설정남음; kept 설정남음
  fresh; echo '/var/opt/x/boot.sh & # CarPlayMenu boot hook' >> "$R/bin/start_screen.sh"; run; left 부팅줄남음; kept 부팅줄남음
  fresh; rm "$R/opt/conn/bin/carplay/mm-ipod"; ln -s /nowhere "$R/opt/conn/bin/carplay/mm-ipod"; run; left 링크남음; kept 링크남음
  fresh; rm "$R/opt/hmi/data/ro/mini/id5/widget/generated/Spec_State_Merged.pbw"; ln -s /nowhere "$R/opt/hmi/data/ro/mini/id5/widget/generated/Spec_State_Merged.pbw"; run; left 화면링크남음; kept 화면링크남음
  fresh; : > "$R/var/opt/hmi/data/rw/clusterhud/users/carplay"; run; left 서비스등록남음; kept 서비스등록남음
done
echo "CarPlay HUD 클린 삭제 시험 통과 ($SHELLS)"
