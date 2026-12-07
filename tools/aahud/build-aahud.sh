#!/usr/bin/env bash
# "EntryNav2 Android Auto -> 윈드실드 HUD" payload 빌드.
#   $1 = 출력 dist 디렉터리
#   $2 = cerary/mini-entrynav2-carplay-hud 소스 디렉터리 (렌더러 hud_bridge 빌드용)
#
# 담는 것:
#   aahud/bin/aa-hud-shim.so   ← 우리 자작 shim (entry-aad 에 LD_PRELOAD, AA 0xB006 -> iAP2 RGD)
#   aahud/bin/hud_bridge       ← cerary 렌더러 (iAP2 RGD -> 광학 MOST HUD). 자체완결 설치용으로 동봉
#   aahud/systemd/hud-bridge.service, hud-bridge-persist.service  ← cerary 유닛
#   aahud/entry-aad.wrapper, aahud/LICENSE.cerary
# 모두 32비트 ARM 크로스컴파일. OEM 라이브러리(libvmost*)는 넣지 않고 링크용 스텁만 쓴다(실행은 /usr/local/lib).
set -euo pipefail

DIST="$1"
SRC="${2:-}"
HERE="$(cd "$(dirname "$0")" && pwd)"
STUBSRC="$HERE/../cphud/vmost_stub.c"   # cphud 와 공용 스텁 재사용
ZT=(-target arm-linux-gnueabihf.2.15 -mcpu=cortex_a15+neon)

mkdir -p "$DIST/aahud/bin" "$DIST/aahud/systemd"

echo "[1/3] aa-hud-shim.so (자작)"
zig cc "${ZT[@]}" -O2 -Wall -Wextra -shared -fPIC -std=gnu11 \
  "$HERE/src/aa_hud_shim.c" -ldl -lpthread \
  -Wl,-soname,aa-hud-shim.so -o "$DIST/aahud/bin/aa-hud-shim.so"
chmod 0755 "$DIST/aahud/bin/aa-hud-shim.so"

if [ -n "$SRC" ] && [ -d "$SRC" ]; then
  echo "[2/3] hud_bridge (cerary 렌더러, 스텁 링크 + ARM 크로스)"
  LIBDIR="$(mktemp -d)"
  zig cc "${ZT[@]}" -O2 -shared -fPIC -I"$SRC/include" "$STUBSRC" \
    -Wl,-soname,libvmostclient.so.1 -o "$LIBDIR/libvmostclient.so.1"
  zig cc "${ZT[@]}" -O2 -shared -fPIC -I"$SRC/include" "$STUBSRC" \
    -Wl,-soname,libvmost.so.1 -o "$LIBDIR/libvmost.so.1"
  ln -sf libvmostclient.so.1 "$LIBDIR/libvmostclient.so"
  ln -sf libvmost.so.1 "$LIBDIR/libvmost.so"
  zig cc "${ZT[@]}" -O2 -Wall -Wextra -I"$SRC/include" "$SRC/src/hud_bridge.c" "$SRC/src/hud_render.c" \
    -L"$LIBDIR" -lvmostclient -lvmost -lm -Wl,-rpath,/usr/local/lib -Wl,--allow-shlib-undefined \
    -o "$DIST/aahud/bin/hud_bridge"
  chmod 0755 "$DIST/aahud/bin/hud_bridge"
  cp "$SRC/systemd/hud-bridge.service" "$DIST/aahud/systemd/hud-bridge.service"
  cp "$SRC/systemd/hud-bridge-persist.service" "$DIST/aahud/systemd/hud-bridge-persist.service"
  cp "$SRC/LICENSE" "$DIST/aahud/LICENSE.cerary"
else
  echo "[2/3] (cerary 소스 없음 — hud_bridge 는 건너뜀: 자체완결 설치 불가 payload)"
fi

echo "[3/3] wrapper"
cp "$HERE/wrapper/entry-aad" "$DIST/aahud/entry-aad.wrapper"
chmod 0755 "$DIST/aahud/entry-aad.wrapper"

echo "[verify] 32비트 ARM ELF 확인"
python3 - "$DIST/aahud/bin" <<'PY'
import struct, sys, os, glob
bad = []
for f in sorted(glob.glob(os.path.join(sys.argv[1], "*"))):
    h = open(f, "rb").read(20)
    ok = h[:4] == b"\x7fELF" and h[4] == 1 and h[5] == 1 and struct.unpack("<H", h[18:20])[0] == 40
    print(("OK  " if ok else "BAD ") + os.path.basename(f))
    if not ok: bad.append(os.path.basename(f))
if bad: sys.exit("ARM ELF 아님: " + ", ".join(bad))
PY
echo "done"
