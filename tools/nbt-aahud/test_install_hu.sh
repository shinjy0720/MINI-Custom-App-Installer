#!/bin/bash
# test_install_hu.sh — install.sh as the head unit would run it: only the commands the NBT EVO (QNX) has on PATH
# (no awk / sed / tail / head / wc — the car on 2026-12-11 had no awk), under a temporary root (AAHUD_TEST_ROOT).
# Runs with mksh (pdksh like QNX's ksh) when present, else bash. Checks install → status → uninstall, the user's env lines,
# the CarPlay HUD 고급설정 folder left untouched, and that nothing of ours is left.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
T=$(mktemp -d); trap '/bin/rm -rf "$T"' EXIT
R0=$T/root; BIN=$T/bin; ST=$T/stage
mkdir -p "$BIN" "$ST/AaHudMenu" "$R0/opt/aa" "$R0/var/opt/hmi/data/rw/carplaymenu" "$R0/var/opt/nbtapp/apps/com.github.sq00ky.android-auto" "$R0/dev/shmem"
for c in cp mv rm mkdir chmod diff grep cat sleep rmdir df mount; do
  p=/bin/$c; [ -x "$p" ] || p=/usr/bin/$c; [ -x "$p" ] && ln -s "$p" "$BIN/$c"
done
SH=$(command -v mksh || command -v bash)
# payload stand-in
for f in AaHudMenu.manifest AaHudMenu.xml AaHudMenu_ALL_Texts.zip libAaHudMenu.so; do echo "$f" > "$ST/AaHudMenu/$f"; done
echo lib > "$ST/libaahud.so"; echo cam > "$ST/cameras.bin"; cp "$HERE/aahud-defaults" "$ST/aahud-defaults"
# the car: NBT-AAD hand + package install, a user env file, CarPlay HUD 고급설정 switches
echo stock > "$R0/opt/aa/nbt-aad"; echo pkg > "$R0/var/opt/nbtapp/apps/com.github.sq00ky.android-auto/nbt-aad"
printf 'NBT_AUDIO_BT=1\n  NBT_HUDTERM=on\n# memo\nNBT_CLUSTER=6wa\n' > "$R0/opt/aa/nbt-aad.env"; cp "$R0/opt/aa/nbt-aad.env" "$T/env.orig"
CP=$R0/var/opt/hmi/data/rw/carplaymenu; echo 6wb > "$CP/hud_car"; echo most > "$CP/cluster"; : > "$CP/hud_blink"; echo x > "$CP/build.tab"
( cd "$CP" && ls -A ) > "$T/cp.before"
run(){ env -i PATH="$BIN" AADIR="$ST" AAHUD_TEST_ROOT="$R0" "$SH" "$HERE/install.sh" "$@" > "$T/out" 2>&1 || { cat "$T/out"; echo "FAIL: install.sh $*"; exit 1; }
       if grep -E 'not found|cannot execute' "$T/out" >/dev/null; then cat "$T/out"; echo "FAIL: a missing command"; exit 1; fi; }
fail(){ echo "FAIL: $*"; exit 1; }

run install
grep -x "LD_PRELOAD=$R0/var/opt/aahud/libaahud.so" "$R0/opt/aa/nbt-aad.env" >/dev/null || fail "hand env block"
grep -x "NBT_HUDTERM=log" "$R0/var/opt/nbtapp/data/com.github.sq00ky.android-auto/nbt-aad.env" >/dev/null || fail "package env block"
grep -x '#aahud-off#   NBT_HUDTERM=on' "$R0/opt/aa/nbt-aad.env" >/dev/null || fail "user NBT_HUDTERM not parked"
[ -f "$R0/var/opt/hmi/data/rw/Plugins/AaHudMenu/libAaHudMenu.so" ] || fail "menu comes with install (0.5.0)"
[ -f "$R0/var/opt/hmi/data/rw/aahudmenu/hud_guidance" ] && [ -f "$R0/var/opt/hmi/data/rw/aahudmenu/hud_car" ] || fail "settings seed"
[ ! -f "$R0/var/opt/hmi/data/rw/aahudmenu/build.tab" ] || fail "non-switch copied"
A=$R0/var/opt/hmi/data/rw/aahudmenu
[ -f "$A/hud_lanes_strip" ] && [ -f "$A/hud_bar" ] && [ -f "$A/hud_adas" ] && [ -f "$A/hud_adas_oem" ] || fail "release defaults (strip, bar, cameras)"
[ ! -f "$A/hud_zoned" ] && [ ! -f "$A/hud_canvas" ] || fail "a 0 default left a switch file"
grep -x "11 4 11" "$A/hud_adas_colour" >/dev/null && grep -x "100" "$A/hud_arrow_scale" >/dev/null || fail "value defaults"
run install                                         # again: idempotent, one block
[ "$(grep -c '^LD_PRELOAD=' "$R0/opt/aa/nbt-aad.env")" = 1 ] || fail "block twice"
run menu-on
[ -f "$R0/var/opt/hmi/data/rw/Plugins/AaHudMenu/libAaHudMenu.so" ] || fail "menu-on"
run menu-off
[ ! -e "$R0/var/opt/hmi/data/rw/Plugins/AaHudMenu" ] || fail "menu-off"
run install                                         # install after menu-off: the menu is back
[ -f "$R0/var/opt/hmi/data/rw/Plugins/AaHudMenu/libAaHudMenu.so" ] || fail "install brings the menu back"
run menu-on
run status
grep 'AA HUD 적용됨' "$T/out" >/dev/null || fail "status"
run uninstall
diff "$T/env.orig" "$R0/opt/aa/nbt-aad.env" >/dev/null || fail "user env not restored"
[ ! -e "$R0/var/opt/nbtapp/data/com.github.sq00ky.android-auto/nbt-aad.env" ] || fail "package env left"
[ ! -e "$R0/var/opt/hmi/data/rw/Plugins/AaHudMenu" ] && [ ! -e "$R0/var/opt/hmi/data/rw/aahudmenu" ] && [ ! -e "$R0/var/opt/aahud" ] || fail "ours left"
( cd "$CP" && ls -A ) | diff "$T/cp.before" - >/dev/null || fail "CarPlay folder changed"
echo "INSTALL-HU OK ($(basename "$SH"), PATH: $(ls "$BIN" | tr '\n' ' '))"
