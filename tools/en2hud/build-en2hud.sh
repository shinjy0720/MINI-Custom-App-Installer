#!/usr/bin/env bash
# build-en2hud.sh <ROOT> <cerary src> <dist> [version] [target]
#   ROOT        : the unpacked upstream plugin tree with the CarPlay HUD release's MINI patches applied
#                 (tools/nbt-aahud/apply-hud-patches.sh), so EntryNav2 draws like the NBT plugin of the same commit
#   cerary src  : cerary/mini-entrynav2-carplay-hud checkout (include/vmost_api.h: the OEM libvmostclient API)
#   dist        : output; dist/en2hud/bin/mini_hud
#   target      : zig target, default arm-linux-gnueabihf.2.15 (EntryNav2). "native" = a host build for the tests (fake vmost).
# The OEM libraries (libvmost*) are not shipped: linked against symbol-only stubs, loaded from /usr/local/lib on the unit.
set -euo pipefail
ROOT=$(cd "$1" && pwd)
CER=$(cd "$2" && pwd)
DIST="$3"
VER="${4:-dev}"
TGT="${5:-arm-linux-gnueabihf.2.15}"
HERE="$(cd "$(dirname "$0")" && pwd)"
ZIG="${ZIG:-zig}"
command -v "$ZIG" >/dev/null 2>&1 || ZIG="python3 -m ziglang"

W=$(mktemp -d)
trap '[ -n "${KEEP_WORK:-}" ] && echo "work: $W" || rm -rf "$W"' EXIT
mkdir -p "$W/src" "$W/obj" "$W/lib" "$DIST/en2hud/bin"
cp -r "$ROOT/src/." "$W/src/"

SWD="${EN2_SW_DIR:-/var/local/data/minihud}"   # the settings folder (tests: a folder of their own)
TMPD="${EN2_TMP_DIR:-/tmp}"                     # RAM files: logs, the routeguidance record, sockets
echo "[1/5] paths: NBT settings folder -> $SWD, /dev/shmem -> $TMPD"
for f in "$W"/src/*.h "$W"/src/rghook.c; do
  sed -i -e "s#/var/opt/hmi/data/rw/carplaymenu#$SWD#g" \
         -e "s#/fs/sda1/opt/hmi/data/ID5/carplaymenu#$SWD#g" \
         -e "s#/var/opt/hmi/data/rw/Plugins/CarPlayMenu#$SWD/plugin#g" \
         -e "s#/dev/shmem/carplaymenu#$TMPD/minihud#g" "$f"
done
if grep -n '"/var/opt/\|"/dev/shmem/\|"/fs/sda' "$W/src/hud.h" "$W/src/rghook.c" | grep -v '/var/iap/'; then
  echo "NBT paths left in hud.h / rghook.c (above): the rename rules need an update"; exit 1
fi

echo "[2/5] hud.h for the libvmost transport"
python3 "$HERE/patch_hud_en2.py" "$W/src"
cp "$HERE/en2_hud.cpp" "$HERE/rg_core.c" "$HERE/en2_main.c" "$HERE/en2_gps.c" "$W/src/"

if [ "$TGT" = native ]; then T=(); else T=(-target "$TGT" -mcpu=cortex_a15+neon); fi
echo "[3/5] compile ($TGT)"
$ZIG c++ "${T[@]}" -Os -std=gnu++17 -fno-exceptions -fno-rtti -fno-threadsafe-statics -Wno-everything -DHUD_VMOST \
  -c "$W/src/en2_hud.cpp" -o "$W/obj/en2_hud.o"
$ZIG cc "${T[@]}" -Os -std=gnu11 -Wno-everything -c "$W/src/rg_core.c" -I"$W/src" -o "$W/obj/rg_core.o"
GPSDEF=(); [ -n "${EN2_GPS_PATH:-}" ] && GPSDEF=(-DEN2_GPS_PATH="\"$EN2_GPS_PATH\"")   # host tests: a ring file of their own
$ZIG cc "${T[@]}" -Os -std=gnu11 -Wall -Wextra -Werror "${GPSDEF[@]}" -c "$W/src/en2_gps.c" -o "$W/obj/en2_gps.o"  # 12/19: the GNSS ring
$ZIG cc "${T[@]}" -Os -std=gnu11 -Wall -Wextra -Werror -Wno-unused-parameter -DEN2_VERSION="\"$VER\"" -DEN2_SW="\"$SWD/\"" -DEN2_TMP="\"$TMPD/\"" -I"$CER/include" \
  ${EN2_EXTRA_CFLAGS:-} -c "$W/src/en2_main.c" -o "$W/obj/en2_main.o"

echo "[4/5] link"
if [ -n "${EN2_FAKE_VMOST:-}" ]; then
  # host tests: a fake vmostd + HUD in the same binary
  $ZIG cc "${T[@]}" -O1 -std=gnu11 -I"$CER/include" -c "$EN2_FAKE_VMOST" -o "$W/obj/fake.o"
  $ZIG cc "${T[@]}" "$W"/obj/*.o -lpthread -ldl -o "$DIST/en2hud/bin/mini_hud"
else
  $ZIG cc "${T[@]}" -O2 -shared -fPIC -I"$CER/include" "$HERE/../cphud/vmost_stub.c" -Wl,-soname,libvmostclient.so.1 \
    -o "$W/lib/libvmostclient.so.1"
  $ZIG cc "${T[@]}" -O2 -shared -fPIC -I"$CER/include" "$HERE/../cphud/vmost_stub.c" -Wl,-soname,libvmost.so.1 \
    -o "$W/lib/libvmost.so.1"
  ln -sf libvmostclient.so.1 "$W/lib/libvmostclient.so"
  ln -sf libvmost.so.1 "$W/lib/libvmost.so"
  # as cerary's hud_bridge: both OEM libraries (the API is in libvmostclient; it may lean on libvmost)
  $ZIG cc "${T[@]}" -s "$W"/obj/*.o -L"$W/lib" -lvmostclient -lvmost -lpthread -ldl -Wl,-rpath,/usr/local/lib -Wl,--allow-shlib-undefined \
    -o "$DIST/en2hud/bin/mini_hud"
fi
chmod 0755 "$DIST/en2hud/bin/mini_hud"

echo "[5/5] check"
if [ "$TGT" != native ]; then
  python3 - "$DIST/en2hud/bin/mini_hud" <<'PY'
import struct, sys
h = open(sys.argv[1], "rb").read(20)
ok = h[:4] == b"\x7fELF" and h[4] == 1 and h[5] == 1 and struct.unpack("<H", h[18:20])[0] == 40
print("mini_hud: 32-bit ARM ELF" if ok else "mini_hud: NOT a 32-bit ARM ELF")
sys.exit(0 if ok else 1)
PY
  # undefined symbols must all be libc / libpthread / libdl / libvmostclient ones (no QNX leftovers)
  if [ -z "${EN2_FAKE_VMOST:-}" ] && command -v readelf >/dev/null; then
    UND=$(readelf -W --dyn-syms "$DIST/en2hud/bin/mini_hud" | awk '$7=="UND" && $8!="" {print $8}' | sed 's/@.*//' | sort -u)
    BAD=$(echo "$UND" | grep -E '^(spawnle|getprio|setprio|dsiOpen|_ZN1[0-9]CDSI)' || true)
    [ -z "$BAD" ] || { echo "QNX-only symbols left: $BAD"; exit 1; }
    echo "$UND" | grep -q '^vmostMostMsgSend$' || { echo "vmostMostMsgSend not linked"; exit 1; }
  fi
fi
echo "$VER" > "$DIST/en2hud/VERSION.txt"
ls -la "$DIST/en2hud/bin"
