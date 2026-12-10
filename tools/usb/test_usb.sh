#!/bin/sh
# PC 시험: mksh(QNX ksh 와 같은 pdksh 계열)로 usb.sh update 를 가짜 USB·가짜 설치 스크립트로 돌린다.
set -e
HERE=$(cd "$(dirname "$0")" && pwd)
T=$(mktemp -d)
trap 'rm -rf "$T"' 0
K=${KSH:-mksh}
FILES="librghook.so librghook-kombi.so librghook-most.so librghook-both.so libcpprobe.so libcpreboot.so boot.sh restart.sh CarPlayMenu.manifest CarPlayMenu-hud.xml CarPlayMenu_ALL_Texts.zip libCarPlayMenu-hud.so"
mkpay() {  # $1 dir, $2 version, $3 installer exit
  mkdir -p "$1/carplay"
  echo "$2" > "$1/carplay/VERSION.txt"
  for f in $FILES; do echo "$f $2" > "$1/carplay/$f"; done
  printf '#!/bin/sh\necho "args: $*"\nls "$3" > %s/installed_list\necho "installed %s" > %s/installed\n[ %s = 0 ] && echo "SUCCESS: install completed. Previous files: x"\nexit %s\n' "$T" "$2" "$T" "$3" "$3" > "$1/carplay/carplay-advanced.sh"
  printf 'hud_lanes_strip 1\nhud_eta_off 0\nhud_adas_colour 5 4 5\n' > "$1/carplay/carplaymenu-defaults"
}
run() {
  rm -f "$T/res" "$T/installed"
  USB_RES=$T/res USB_LOG=$T/log USB_ULOG=$T/ulog USB_LOCK=$T/lock USB_STAGE=$T/stage USB_SW=$T/sw USB_MNT=$T/mnt USB_SH=/bin/sh \
    $K "$HERE/usb.sh" update test || true
  cat "$T/res"
}
fail() { echo "FAIL: $*"; cat "$T/log" 2>/dev/null | tail -5; exit 1; }
mkdir -p "$T/sw" "$T/mnt"
r=$(run); case "$r" in "fail no USB stick"*) ;; *) fail "no stick: $r" ;; esac
mkdir -p "$T/mnt/umass0"
r=$(run); case "$r" in "fail no payload folder"*) ;; *) fail "empty stick: $r" ;; esac
mkpay "$T/mnt/umass0/old" V1.6.9-musthav 0
mkpay "$T/mnt/umass0/mini-hud-payload-V1.6.39-musthav" V1.6.39-musthav 0
mkpay "$T/mnt/umass0/zip/inner" V1.6.10-musthav 0
echo x > "$T/sw/hud_eta_off"
r=$(run); case "$r" in "ok V1.6.39-musthav installed: press Restart to apply") ;; *) fail "install: $r" ;; esac
grep -q "installed V1.6.39" "$T/installed" || fail "highest version not installed"
grep -q "args: install --payload $T/stage/CarPlayMenu --kind id6 --mode hud --yes" "$T/ulog" || fail "installer args"
[ "$(wc -l < "$T/installed_list")" -eq 12 ] || fail "staged files: $(cat "$T/installed_list")"
[ ! -d "$T/stage" ] || fail "stage not removed"
[ "$(cat "$T/sw/hud_lanes_strip")" = 1 ] && [ ! -f "$T/sw/hud_eta_off" ] && [ "$(cat "$T/sw/hud_adas_colour")" = "5 4 5" ] || fail "defaults"
[ "$(cat "$T/sw/installed_version")" = V1.6.39-musthav ] || fail "installed_version"
ls "$T/mnt/umass0"/mini_hud_update_*.log >/dev/null 2>&1 || fail "log on the stick"
[ ! -f "$T/lock" ] || fail "lock left"
echo small > "$T/mnt/umass0/mini-hud-payload-V1.6.39-musthav/carplay/cameras.bin"
echo old > "$T/sw/cameras.bin"
r=$(run); case "$r" in "ok V1.6.39-musthav installed: press"*) ;; *) fail "small db: $r" ;; esac
[ "$(cat "$T/sw/cameras.bin")" = old ] || fail "small demo DB replaced the real one"
dd if=/dev/zero of="$T/mnt/umass0/cameras.bin" bs=1024 count=3 2>/dev/null
r=$(run); case "$r" in "ok V1.6.39-musthav installed, camera DB updated: press"*) ;; *) fail "db with payload: $r" ;; esac
[ "$(wc -c < "$T/sw/cameras.bin")" -eq 3072 ] || fail "db size"
rm -rf "$T/mnt/umass0"/old "$T/mnt/umass0"/mini-hud-* "$T/mnt/umass0"/zip
r=$(run); case "$r" in "ok camera DB updated (no plugin folder on the stick)") ;; *) fail "db only: $r" ;; esac
mkpay "$T/mnt/umass0/bad" V1.6.40-musthav 3
r=$(run); case "$r" in "fail V1.6.40-musthav not installed (exit 3): see mini_hud_update_"*) ;; *) fail "installer failure: $r" ;; esac
rm "$T/mnt/umass0/bad/carplay/libcpprobe.so"
r=$(run); case "$r" in "ok camera DB updated"*) ;; *) fail "incomplete payload must be skipped: $r" ;; esac
echo $$ > "$T/lock"
r=$(run); case "$r" in "fail another run"*) ;; *) fail "lock: $r" ;; esac
rm -f "$T/lock"
# v1.6.47 logs
runl() {
  rm -f "$T/res"
  USB_RES=$T/res USB_LOG=$T/log USB_ULOG=$T/ulog USB_LOCK=$T/lock USB_SW=$T/sw USB_MNT=$T/mnt USB_HLOG=$T/hlog USB_RGLOG=$T/rglog \
    $K "$HERE/usb.sh" logs test || true
  cat "$T/res"
}
rm -f "$T/ulog" "$T/hlog" "$T/rglog"
r=$(runl); case "$r" in "fail no logs yet"*) ;; *) fail "logs none: $r" ;; esac
printf 'CarPlayMenu: HUD: picture\000 x\n' > "$T/hlog"
echo "RG 0x5201 0=1" > "$T/rglog"
echo 1 > "$T/sw/hud_lanes_strip"
r=$(runl); case "$r" in "ok 2 logs copied to mini_hud_logs/carplay-hud-"*) ;; *) fail "logs: $r" ;; esac
L=$(ls "$T/mnt/umass0/mini_hud_logs"/carplay-hud-*.log.txt | head -1)
grep -q "HUD 그리기 로그" "$L" && grep -q "RG 0x5201" "$L" && grep -q "^hud_lanes_strip 1" "$L" || fail "log content"
[ "$(tr -d -c '\000' < "$L" | wc -c)" -eq 0 ] || fail "NUL left"
mv "$T/mnt/umass0" "$T/mnt/x"
r=$(runl); case "$r" in "fail no USB stick"*) ;; *) fail "logs no stick: $r" ;; esac
echo "usb.sh: ALL OK"
