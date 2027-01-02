#!/usr/bin/env bash
# Android Auto 클린 삭제(clean.sh)를 임시 폴더에서 실제로 돌려 본다(실차 없음). 절대 경로만 임시 폴더로 바꾼다.
#   tools/qa/aa-clean-test.sh <clean.sh>
set -euo pipefail
SRC=$1; W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
mkdir -p "$W/bin" "$W/stage"
printf '#!/bin/sh\nexit 0\n' > "$W/bin/pidin"; cp "$W/bin/pidin" "$W/bin/slay"; cp "$W/bin/pidin" "$W/bin/mount"; cp "$W/bin/pidin" "$W/bin/sleep"; chmod 755 "$W"/bin/*
SHELLS=bash; for s in dash mksh ksh; do command -v $s >/dev/null && SHELLS="$SHELLS $s"; done
STOCK=$'block all\npass on uap0 proto tcp to port 5000\n# 5277 pass: comment only\n'
RULE=$'pass quick on uap0 proto tcp from 172.16.224/24 to 172.16.224.1 port 5277 keep state\n'
WEB0=$'#!/bin/sh\n# factory start_webserver\necho web\n'
HOOK=$'# nbt-aa-tile hook - removed by remove-boot.sh\n[ -f /opt/aa-tile/aa-tile-launcher.sh ] && /bin/sh /opt/aa-tile/aa-tile-launcher.sh </dev/null >/dev/null 2>&1 &\n'
BLOCK=$'# >>> aahud (MINI Custom App Installer: removed by AA HUD uninstall)\nLD_PRELOAD=/var/opt/aahud/libaahud.so\nNBT_HUDTERM=log\n# <<< aahud\n'
PKG=com.github.sq00ky.android-auto
fresh() { R=$W/r; rm -rf "$R"; rm -f "$W/bin/cp" "$W/stage/restore.sh"
  mkdir -p "$R/fs/sda0/etc" "$R/fs/sda0/opt/aa/menu-look-backup" "$R/fs/sda1/opt/mini-nbt-aahud-upload" "$R/opt/aa-tile" "$R/opt/conn/bin" "$R/bin" \
    "$R/dev/shmem" "$R/var/opt/aa" "$R/var/opt/aa-tile" "$R/var/opt/aahud/prefs" "$R/opt/hmi/ID5/data/ro/Plugins/NbtAad" \
    "$R/var/opt/hmi/data/rw/Plugins/AaHudMenu" "$R/var/opt/hmi/data/rw/Plugins/CarPlayMenu" "$R/var/opt/hmi/data/rw/aahudmenu" "$R/var/opt/hmi/data/rw/carplaymenu"
  ln -s "$R/fs/sda0/opt/aa" "$R/opt/aa"
  echo ELF > "$R/opt/aa/nbt-aad"; echo old > "$R/opt/aa/nbt-aad.old"; echo x > "$R/opt/aa/.mini-aa-extra"; echo v > "$R/var/opt/aa/vehicle"
  printf '%s' "$STOCK" > "$R/opt/aa/pf.bak"; printf '%s%s' "$STOCK" "$RULE" > "$R/fs/sda0/etc/pf.conf"
  printf '#!/bin/sh\nexit 0\n' > "$R/bin/pfctl"; chmod 755 "$R/bin/pfctl"
  echo so > "$R/opt/hmi/ID5/data/ro/Plugins/NbtAad/libNbtAad.so"
  echo so > "$R/var/opt/aahud/libaahud.so"; echo rec > "$R/var/opt/aahud/prefs/kombi_nav"; echo m > "$R/var/opt/hmi/data/rw/Plugins/AaHudMenu/AaHudMenu.xml"
  echo 1 > "$R/var/opt/hmi/data/rw/aahudmenu/hud_guidance"
  echo cp > "$R/var/opt/hmi/data/rw/Plugins/CarPlayMenu/libCarPlayMenu.so"; echo 1 > "$R/var/opt/hmi/data/rw/carplaymenu/hud_guidance"; : > "$R/var/opt/hmi/data/rw/carplaymenu/.owner-aahud"
  echo t > "$R/opt/aa-tile/aa-tile"; echo l > "$R/opt/aa-tile/aa-tile-launcher.sh"; echo follow > "$R/var/opt/aa-tile/mode"
  printf '%s' "$WEB0" > "$R/opt/aa-tile/start_webserver.sh.original"; printf '%s%s' "$WEB0" "$HOOK" > "$R/opt/conn/bin/start_webserver.sh"
  echo "mini/db/text.db" > "$R/opt/aa/menu-look-backup/files.txt"; echo mini > "$R/opt/aa/menu-look-backup/brand"
  printf '#!/bin/sh\necho "restored: mini/db/text.db"\nexec rm -rf "%s"\n' "$R/opt/aa/menu-look-backup" > "$R/opt/aa/menu-look-backup/restore.sh"
  echo log > "$R/dev/shmem/aahud.log"; echo log > "$R/dev/shmem/aahud-rghook.log"; echo log > "$R/dev/shmem/nbt-aad.log"; echo 999999 > "$R/dev/shmem/other-keep"
  echo up > "$R/fs/sda1/opt/mini-nbt-aahud-upload/install.sh"; echo t > "$R/fs/sda1/opt/mini-aa-tile-test.log"
  sed -E "s#(^|[= \"'(])/(opt|fs|var|tmp|dev/shmem|etc|bin/pfctl)#\1$R/\2#g" "$SRC" | sed 's#^    /bin/ksh "#    sh "#' > "$W/clean.sh"; }
run() { OUT=$(PATH="$W/bin:$PATH" $S "$W/clean.sh" "${1:-clean}" "$W/stage" 2>&1) && RC=0 || RC=$?; }
fail() { echo "FAIL [$S] $1"; echo "$OUT"; exit 1; }
AAPATHS="fs/sda0/opt/aa var/opt/aa opt/hmi/ID5/data/ro/Plugins/NbtAad var/opt/aahud var/opt/hmi/data/rw/Plugins/AaHudMenu var/opt/hmi/data/rw/aahudmenu opt/aa-tile var/opt/aa-tile fs/sda1/opt/mini-nbt-aahud-upload fs/sda1/opt/mini-aa-tile-test.log dev/shmem/aahud.log dev/shmem/aahud-rghook.log dev/shmem/nbt-aad.log var/opt/hmi/data/rw/carplaymenu/.owner-aahud"
ok() { [ "$RC" = 0 ] && [[ $OUT == *AA_CLEAN_OK* ]] || fail "$1: AA_CLEAN_OK 없음"; }
left() { [[ $OUT == *AA_CLEAN_LEFT* ]] && [[ $OUT != *AA_CLEAN_OK* ]] || fail "$1: AA_CLEAN_LEFT 없음"; }
gone() { for p in $AAPATHS; do case " ${2:-} " in *" $p "*) continue;; esac; [ ! -e "$R/$p" ] || fail "$1: 남음 $p"; done; }
stock() { [ "$(cat "$R/fs/sda0/etc/pf.conf"; echo x)" = "${STOCK}x" ] || fail "$1: pf.conf 가 순정이 아님"; }
web() { [ "$(cat "$R/opt/conn/bin/start_webserver.sh"; echo x)" = "${WEB0}x" ] || fail "$1: start_webserver.sh 가 순정이 아님"; }
carplay() { [ -f "$R/var/opt/hmi/data/rw/Plugins/CarPlayMenu/libCarPlayMenu.so" ] && [ -f "$R/var/opt/hmi/data/rw/carplaymenu/hud_guidance" ] && [ -f "$R/dev/shmem/other-keep" ] || fail "$1: CarPlay HUD 쪽을 건드림"; }
tree() { (cd "$R" && find . \( -type f -o -type l \) | sort | while read f; do echo "$f $(cksum < "$f" 2>/dev/null)"; done; find . -type d | sort); }
for S in $SHELLS; do
  fresh; run; ok 전부; gone 전부; stock 전부; web 전부; carplay 전부
  run; ok 두번째; [[ $OUT == *"이미 깨끗합니다"* ]] || fail "두번째: 이미 깨끗하다고 하지 않음"
  fresh; B=$(tree); run scan; left 점검; [ "$B" = "$(tree)" ] || fail "점검이 무언가 바꿈"
  fresh; rm "$R/opt/aa/pf.bak"; run; ok 방화벽백업없음; gone 방화벽백업없음; stock 방화벽백업없음
  fresh; printf '%s' "$RULE" >> "$R/opt/aa/pf.bak"; run; ok 순정아닌백업; stock 순정아닌백업
  fresh; : > "$R/opt/aa/pf.bak"; run; ok 빈백업; stock 빈백업
  fresh; printf '#!/bin/sh\necho syntax error; exit 1\n' > "$R/bin/pfctl"; run; left 문법오류; gone 문법오류 "fs/sda0/opt/aa"
  grep -q "port 5277 keep" "$R/fs/sda0/etc/pf.conf" && [ -f "$R/opt/aa/pf.bak" ] && [ ! -e "$R/opt/aa/nbt-aad" ] || fail "문법오류: 규칙·백업이 그대로가 아니거나 nbt-aad 가 남음"
  fresh; printf '#!/bin/sh\ncase "$2" in */pf.conf) case "$1" in */mini-aa-clean.pf) echo half > "$2"; exit 1;; esac;; esac\nexec /bin/cp "$@"\n' > "$W/bin/cp"; chmod 755 "$W/bin/cp"; run; rm "$W/bin/cp"
  left 방화벽쓰기실패; [ "$(cat "$R/fs/sda0/etc/pf.conf"; echo x)" = "${STOCK}${RULE}x" ] || fail "방화벽쓰기실패: 원래 내용으로 안 돌아옴"
  fresh; rm "$R/opt/aa-tile/start_webserver.sh.original"; run; ok 부팅파일백업없음; gone 부팅파일백업없음; web 부팅파일백업없음
  fresh; printf '%s%s' "$WEB0" "$HOOK" > "$R/opt/aa-tile/start_webserver.sh.original"; run; ok 부팅파일백업에도줄; web 부팅파일백업에도줄
  fresh; printf '#!/bin/sh\necho "ERROR: cannot rename"\nexit 1\n' > "$R/opt/aa/menu-look-backup/restore.sh"; run; left 이름복구실패; gone 이름복구실패 "fs/sda0/opt/aa"
  [ -f "$R/opt/aa/menu-look-backup/files.txt" ] && [ ! -e "$R/opt/aa/nbt-aad" ] && [ ! -e "$R/opt/aa/.mini-aa-extra" ] || fail "이름복구실패: 순정 백업이 지워졌거나 다른 것이 남음"
  fresh; mv "$R/opt/aa/menu-look-backup/restore.sh" "$W/stage/restore.sh"; run; ok 올린복구스크립트; gone 올린복구스크립트
  fresh; rm "$R/opt/aa/menu-look-backup/restore.sh"; run; left 복구스크립트없음; [ -f "$R/opt/aa/menu-look-backup/files.txt" ] || fail "복구스크립트없음: 순정 백업이 지워짐"
  # NBTApps: 설치한 앱은 모두 NBTApps 의 nbtctl 로(플러그인 마지막), 그다음 에이전트를 멈추고 /var/opt/nbtapp 삭제
  nbt() { N=$R/var/opt/nbtapp; mkdir -p "$N/apps/$PKG" "$N/apps/org.nbtapp.ssh" "$N/data/$PKG" "$N/agent/1.8.0" "$R/tmp/nbtapp" "$R/opt/hmi/ID5/data/ro/Plugins/NbtApp"; echo ELF > "$N/apps/$PKG/nbt-aad"
    rm -rf "$R/fs/sda0/opt/aa" "$R/opt/aa" "$R/var/opt/aa"; printf '%s' "$STOCK" > "$N/data/$PKG/pf.bak"
    printf 'NBT_VID_RES=720\n#aahud-off# NBT_HUDTERM=most\n%s' "$BLOCK" > "$N/data/$PKG/nbt-aad.env"
    echo 1.8.0 > "$N/agent/current"; echo db > "$N/phones.json"
    printf 'org.nbtapp.agent 1.8.0 -\norg.nbtapp.plugin 1.3.0 -\norg.nbtapp.ssh 1.0.0 -\n%s 1.9.133 -\n' "$PKG" > "$R/nbt.list"
    cat > "$N/agent/1.8.0/nbtctl" <<CTL
#!/bin/sh
R="$R"
[ -e "\$R/tmp/nbtagent.sock" ] || { echo "cannot connect"; exit 3; }
case "\$1" in
  list) cat "\$R/nbt.list" ;;
  stop) rm -f "\$R/tmp/nbtagent.sock"; echo stop >> "\$R/nbtctl.calls" ;;
  remove) echo "\$*" >> "\$R/nbtctl.calls"; [ -f "\$R/nbt.refuse" ] && { echo "error: busy"; exit 1; }
    shift; [ "\$1" = --delete-data ] && shift
    for id in "\$@"; do grep -v "^\$id " "\$R/nbt.list" > "\$R/nbt.list.n"; mv "\$R/nbt.list.n" "\$R/nbt.list"; rm -rf "\$R/var/opt/nbtapp/apps/\$id" "\$R/var/opt/nbtapp/data/\$id"
      [ "\$id" = org.nbtapp.plugin ] && rm -rf "\$R/opt/hmi/ID5/data/ro/Plugins/NbtApp"; [ "\$id" = "$PKG" ] && rm -rf "\$R/opt/hmi/ID5/data/ro/Plugins/NbtAad"; done
    echo "job done, restart needed: hmi" ;;
esac
exit 0
CTL
    chmod 755 "$N/agent/1.8.0/nbtctl"; }
  fresh; nbt; : > "$R/tmp/nbtagent.sock"; run; ok NBTApps; gone NBTApps; stock NBTApps; carplay NBTApps
  [ "$(cat "$R/nbtctl.calls")" = "remove --delete-data org.nbtapp.ssh $PKG"$'\n'"remove --delete-data org.nbtapp.plugin"$'\nstop' ] || fail "NBTApps: nbtctl 호출 순서가 다름: $(cat "$R/nbtctl.calls")"
  [ ! -e "$R/var/opt/nbtapp" ] && [ ! -e "$R/tmp/nbtapp" ] && [ ! -e "$R/tmp/nbtagent.sock" ] && [ ! -e "$R/opt/hmi/ID5/data/ro/Plugins/NbtApp" ] || fail "NBTApps: 남은 것이 있음"
  # 에이전트가 꺼져 있고 런처가 있으면 런처로 켠 뒤 지운다
  fresh; nbt; printf ': > "%s/tmp/nbtagent.sock"\n' "$R" > "$R/var/opt/nbtapp/agent/launcher"; run; ok NBTApps런처; [ ! -e "$R/var/opt/nbtapp" ] || fail "NBTApps런처: 남음"
  # 에이전트를 못 켜면: 아무 패키지도 손으로 지우지 않고 NBTApps 도 그대로, 나머지(AA Wide View 등)는 지운다
  fresh; nbt; run; left NBTApps에이전트없음; [ ! -e "$R/nbtctl.calls" ] && [ -f "$R/var/opt/nbtapp/apps/$PKG/nbt-aad" ] && [ -f "$R/var/opt/nbtapp/phones.json" ] && [ -f "$R/opt/hmi/ID5/data/ro/Plugins/NbtAad/libNbtAad.so" ] || fail "NBTApps에이전트없음: 손으로 지움"
  [ "$(cat "$R/var/opt/nbtapp/data/$PKG/nbt-aad.env")" = $'NBT_VID_RES=720\nNBT_HUDTERM=most' ] && [ ! -e "$R/var/opt/aahud" ] || fail "NBTApps에이전트없음: 설정 줄이 다르거나 AA Wide View 가 남음"
  # 에이전트가 거절하면: 그대로 두고 남음
  fresh; nbt; : > "$R/tmp/nbtagent.sock"; : > "$R/nbt.refuse"; run; left NBTApps거절; [ -f "$R/var/opt/nbtapp/apps/$PKG/nbt-aad" ] && [ -f "$R/var/opt/nbtapp/phones.json" ] || fail "NBTApps거절: 손으로 지움"
  # 앱이 하나도 없는 NBTApps(에이전트만, 꺼져 있음): 폴더째 지운다
  fresh; nbt; rm -rf "$R/var/opt/nbtapp/apps" "$R/opt/hmi/ID5/data/ro/Plugins/NbtApp"; run; ok NBTApps에이전트만; [ ! -e "$R/var/opt/nbtapp" ] || fail "NBTApps에이전트만: 남음"
  # 일부만 남은 차: 타일 프로그램 없이 부팅 줄만, AA 는 없고 HUD 설정만
  fresh; rm -rf "$R/fs/sda0/opt/aa" "$R/opt/aa-tile" "$R/var/opt/aahud" "$R/opt/hmi/ID5/data/ro/Plugins/NbtAad"; rm "$R/opt/aa"; run; ok 일부만; gone 일부만; web 일부만; stock 일부만; carplay 일부만
done
echo "Android Auto 클린 삭제 시험 통과 ($SHELLS)"
