#!/usr/bin/env bash
# CarPlay HUD (EntryNav2) 바이너리 빌드.
#   $1 = cerary 소스 디렉터리 (mini-entrynav2-carplay-hud 체크아웃)
#   $2 = 출력 dist 디렉터리
# OEM 독점 라이브러리(libvmost*) 대신 링크 전용 스텁을 생성해 ARM 크로스컴파일만 맞춘다.
# 실행은 유닛의 /usr/local/lib 실제 라이브러리에서 이뤄진다(재배포 없음).
set -euo pipefail

SRC="$1"; DIST="$2"
HERE="$(cd "$(dirname "$0")" && pwd)"
LIBDIR="$(mktemp -d)"

echo "[stub] libvmostclient.so.1.6.0 / libvmost.so.1.6.0 (심볼만)"
zig cc -target arm-linux-gnueabihf.2.15 -mcpu=cortex_a15+neon -O2 -shared -fPIC \
  -I"$SRC/include" "$HERE/vmost_stub.c" -Wl,-soname,libvmostclient.so.1 \
  -o "$LIBDIR/libvmostclient.so.1.6.0"
zig cc -target arm-linux-gnueabihf.2.15 -mcpu=cortex_a15+neon -O2 -shared -fPIC \
  -I"$SRC/include" "$HERE/vmost_stub.c" -Wl,-soname,libvmost.so.1 \
  -o "$LIBDIR/libvmost.so.1.6.0"

echo "[build] cerary build.sh (호스트 테스트 + ARM 크로스 + 검증)"
( cd "$SRC" && RUNTIME_LIB="$LIBDIR" bash ./build.sh )

echo "[collect] -> $DIST"
mkdir -p "$DIST/cphud/bin" "$DIST/cphud/systemd"
for b in carplay-shim.so rgd_listen hud_probe apnl6-hud-shim.so hud_bridge; do
  cp "$SRC/build/$b" "$DIST/cphud/bin/$b"
done
chmod 0755 "$DIST/cphud/bin/"*
cp -r "$SRC/systemd/." "$DIST/cphud/systemd/"
cp "$SRC/LICENSE" "$DIST/cphud/LICENSE"

echo "[verify] 산출물이 32비트 ARM ELF 인지"
python3 - "$DIST/cphud/bin" <<'PY'
import struct, sys, os, glob
bad = []
for f in sorted(glob.glob(os.path.join(sys.argv[1], "*"))):
    h = open(f, "rb").read(20)
    ok = h[:4] == b"\x7fELF" and h[4] == 1 and h[5] == 1 and struct.unpack("<H", h[18:20])[0] == 40
    print(("OK  " if ok else "BAD ") + os.path.basename(f))
    if not ok:
        bad.append(f)
if bad:
    sys.exit("32비트 ARM ELF 가 아닌 산출물: " + ", ".join(os.path.basename(x) for x in bad))
PY
echo "done"
