#!/usr/bin/env bash
# "EntryNav2 Android Auto -> 윈드실드 HUD" shim 빌드 (미니 커스텀 자작 코드).
#   $1 = 출력 dist 디렉터리
# aa-hud-shim.so 를 32비트 ARM(헤드유닛 TI Jacinto6 Cortex-A15)으로 크로스컴파일한다.
# libvmost 등 OEM 라이브러리는 필요 없다(shim 은 libc/dl/pthread 만 쓴다).
set -euo pipefail

DIST="$1"
HERE="$(cd "$(dirname "$0")" && pwd)"
ZT=(-target arm-linux-gnueabihf.2.15 -mcpu=cortex_a15+neon)

echo "[1/1] aa-hud-shim.so"
mkdir -p "$DIST/aahud/bin"
zig cc "${ZT[@]}" -O2 -Wall -Wextra -shared -fPIC -std=gnu11 \
  "$HERE/src/aa_hud_shim.c" -ldl -lpthread \
  -Wl,-soname,aa-hud-shim.so -o "$DIST/aahud/bin/aa-hud-shim.so"
chmod 0755 "$DIST/aahud/bin/aa-hud-shim.so"

echo "[collect] wrapper -> $DIST"
cp "$HERE/wrapper/entry-aad" "$DIST/aahud/entry-aad.wrapper"
chmod 0755 "$DIST/aahud/entry-aad.wrapper"

echo "[verify] 32비트 ARM ELF 확인"
python3 - "$DIST/aahud/bin/aa-hud-shim.so" <<'PY'
import struct, sys
h = open(sys.argv[1], "rb").read(20)
ok = h[:4] == b"\x7fELF" and h[4] == 1 and h[5] == 1 and struct.unpack("<H", h[18:20])[0] == 40
print(("OK  " if ok else "BAD ") + sys.argv[1])
if not ok: sys.exit("ARM ELF 아님")
PY
echo "done"
