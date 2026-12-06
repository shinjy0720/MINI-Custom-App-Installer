#!/usr/bin/env bash
# CarPlay HUD (EntryNav2) 바이너리 빌드.
#   $1 = cerary 소스 디렉터리 (mini-entrynav2-carplay-hud 체크아웃)
#   $2 = 출력 dist 디렉터리
# OEM 독점 라이브러리(libvmost*) 대신 링크 전용 스텁을 생성해 ARM 크로스컴파일만 맞춘다.
# 실행은 유닛의 /usr/local/lib 실제 라이브러리에서(-rpath). cerary build.sh 의 호스트 테스트는
# 컴파일러 버전마다 -Werror 경고로 깨질 수 있어 쓰지 않고, ARM 크로스 단계만 그대로 재현한다.
set -euo pipefail

SRC="$1"; DIST="$2"
HERE="$(cd "$(dirname "$0")" && pwd)"
LIBDIR="$(mktemp -d)"
ZT=(-target arm-linux-gnueabihf.2.15 -mcpu=cortex_a15+neon)

echo "[stub] libvmostclient / libvmost (심볼만, 링크 전용)"
zig cc "${ZT[@]}" -O2 -shared -fPIC -I"$SRC/include" "$HERE/vmost_stub.c" \
  -Wl,-soname,libvmostclient.so.1 -o "$LIBDIR/libvmostclient.so.1"
zig cc "${ZT[@]}" -O2 -shared -fPIC -I"$SRC/include" "$HERE/vmost_stub.c" \
  -Wl,-soname,libvmost.so.1 -o "$LIBDIR/libvmost.so.1"
ln -sf libvmostclient.so.1 "$LIBDIR/libvmostclient.so"
ln -sf libvmost.so.1 "$LIBDIR/libvmost.so"

cd "$SRC"
mkdir -p build

echo "[1/5] carplay-shim.so"
zig cc "${ZT[@]}" -O2 -Wall -Wextra -shared -fPIC -Iinclude src/carplay_shim.c \
  -ldl -lpthread -Wl,-soname,carplay-shim.so -o build/carplay-shim.so

echo "[2/5] rgd_listen"
zig cc "${ZT[@]}" -O2 -Wall -Wextra -Iinclude src/rgd_listen.c -o build/rgd_listen

echo "[3/5] apnl6-hud-shim.so"
zig cc "${ZT[@]}" -O2 -Wall -Wextra -shared -fPIC -Iinclude src/apnl6_shim.c \
  -ldl -lpthread -Wl,-soname,apnl6-hud-shim.so -o build/apnl6-hud-shim.so

echo "[4/5] hud_probe"
zig cc "${ZT[@]}" -O2 -Wall -Wextra -Iinclude src/hud_probe.c \
  -L"$LIBDIR" -lvmostclient -lvmost -Wl,-rpath,/usr/local/lib -Wl,--allow-shlib-undefined \
  -o build/hud_probe

echo "[5/5] hud_bridge"
zig cc "${ZT[@]}" -O2 -Wall -Wextra -Iinclude src/hud_bridge.c src/hud_render.c \
  -L"$LIBDIR" -lvmostclient -lvmost -lm -Wl,-rpath,/usr/local/lib -Wl,--allow-shlib-undefined \
  -o build/hud_bridge

echo "[collect] -> $DIST"
mkdir -p "$DIST/cphud/bin" "$DIST/cphud/systemd"
for b in carplay-shim.so rgd_listen hud_probe apnl6-hud-shim.so hud_bridge; do
  cp "build/$b" "$DIST/cphud/bin/$b"
done
chmod 0755 "$DIST/cphud/bin/"*
cp -r systemd/. "$DIST/cphud/systemd/"
cp LICENSE "$DIST/cphud/LICENSE"

echo "[verify] 32비트 ARM ELF 확인"
python3 - "$DIST/cphud/bin" <<'PY'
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
