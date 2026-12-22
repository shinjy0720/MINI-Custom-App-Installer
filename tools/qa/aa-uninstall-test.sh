#!/usr/bin/env bash
# Android Auto 제거(aa.sh uninstall)를 임시 폴더에서 실제로 돌려 본다(실차 없음). 절대 경로만 임시 폴더로 바꾼다.
#   tools/qa/aa-uninstall-test.sh <aa.sh>
set -euo pipefail
SRC=$1; W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
mkdir -p "$W/bin"
# 헤드유닛 명령 흉내(아무것도 안 함): pidin, slay, mount
printf '#!/bin/sh\nexit 0\n' > "$W/bin/pidin"; cp "$W/bin/pidin" "$W/bin/slay"; cp "$W/bin/pidin" "$W/bin/mount"
SHELLS=bash; for s in dash mksh ksh; do command -v $s >/dev/null && SHELLS="$SHELLS $s"; done
STOCK=$'block all\npass on uap0 proto tcp to port 5000\n# 5277 pass: comment only\n'
RULE=$'pass quick on uap0 proto tcp from 172.16.224/24 to 172.16.224.1 port 5277 keep state\n'
fresh() { R=$W/r; rm -rf "$R"; mkdir -p "$R/fs/sda0/etc" "$R/fs/sda0/opt/aa" "$R/opt" "$R/bin" "$R/dev/shmem" "$R/var/opt/aa" "$R/opt/hmi/ID5/data/ro/Plugins/NbtAad"
  ln -s "$R/fs/sda0/opt/aa" "$R/opt/aa"; printf 'ELF\0--pf-uninstall\0' > "$R/opt/aa/nbt-aad"
  printf '%s' "$STOCK" > "$R/opt/aa/pf.bak"; printf '%s%s' "$STOCK" "$RULE" > "$R/fs/sda0/etc/pf.conf"
  printf '#!/bin/sh\nexit 0\n' > "$R/bin/pfctl"; chmod 755 "$R/bin/pfctl" "$W"/bin/*
  sed -E "s#(^|[= \"'(])/(opt|fs|var|dev/shmem|etc|bin/pfctl)#\1$R/\2#g" "$SRC" > "$W/aa.sh"; }
run() { OUT=$(PATH="$W/bin:$PATH" $S "$W/aa.sh" uninstall "$W/stage" 2>&1) && RC=0 || RC=$?; }
fail() { echo "FAIL [$S] $1"; echo "$OUT"; exit 1; }
gone() { [ "$RC" = 0 ] && [[ $OUT == *AA_OK* ]] && [ ! -e "$R/fs/sda0/opt/aa" ] && [ ! -e "$R/var/opt/aa" ] && [ ! -e "$R/opt/hmi/ID5/data/ro/Plugins/NbtAad" ] || fail "$1"; }
kept() { [ "$RC" != 0 ] && [[ $OUT != *AA_OK* ]] && [ -f "$R/opt/aa/nbt-aad" ] && [ -d "$R/opt/hmi/ID5/data/ro/Plugins/NbtAad" ] && [ -d "$R/var/opt/aa" ] && grep -q "port 5277 keep" "$R/fs/sda0/etc/pf.conf" || fail "$1"; }
stock() { [ "$(cat "$R/fs/sda0/etc/pf.conf"; echo x)" = "${STOCK}x" ] || fail "$1: pf.conf 가 순정이 아님"; }
for S in $SHELLS; do
  fresh; run; gone 정상제거; stock 정상제거
  fresh; printf '%s' "$STOCK" > "$R/fs/sda0/etc/pf.conf"; run; gone 규칙없음; stock 규칙없음
  fresh; rm "$R/opt/aa/pf.bak"; printf '%s' "$STOCK" > "$R/fs/sda0/etc/pf.conf"; run; gone 백업없음; stock 백업없음
  fresh; printf '%s' "$RULE" >> "$R/opt/aa/pf.bak"; run; kept 순정아닌백업
  fresh; : > "$R/opt/aa/pf.bak"; run; kept 빈백업
  fresh; printf '#!/bin/sh\necho syntax error; exit 1\n' > "$R/bin/pfctl"; run; kept 문법오류
  fresh; mkdir "$R/opt/aa/menu-look-backup"; echo x > "$R/opt/aa/menu-look-backup/files.txt"; echo mini > "$R/opt/aa/menu-look-backup/brand"; run; kept 타일남음
  [ -f "$R/opt/aa/menu-look-backup/files.txt" ] || fail "타일 백업이 지워짐"
  # 쓰다가 실패(cp 가 반만 쓰고 오류): 원래 내용으로 돌아와야 한다
  fresh; printf '#!/bin/sh\ncase "$1" in */pf.bak) echo half > "$2"; exit 1;; esac\nexec /bin/cp "$@"\n' > "$W/bin/cp"; chmod 755 "$W/bin/cp"; run; rm "$W/bin/cp"; kept 쓰기실패
done
echo "Android Auto 제거 시험 통과 ($SHELLS)"
