#!/bin/bash
# pack-aa-tile.sh <out_dir> — builds deathwalker80/nbt-aa-tile (third_party/nbt-aa-tile, PolyForm Noncommercial 1.0.0) and puts a
# ready folder in <out_dir>/aatile for the AA HUD payload:
#   aatile/aa-tile.sh            our wrapper (runs on the head unit, omap shell): test | install | remove | status
#   aatile/nbt-aa-tile/          aa-tile + aa-tile.size + the original scripts (test-ram, install-boot, remove-boot, status, launcher, hook)
#   aatile/aa-menu-look/         aa-look + aa-look.size + install/restore/list-images + images/ (our own tile icon, transparent
#                                battery) + images.base/ (battery only: fallback when this head unit's picture sizes differ)
# The original scripts look for a USB stick (/mnt/umass*/<folder>). Changes to them: one line after that search,
# [ -n "$AATILE_ROOT" ] && U="$AATILE_ROOT" (the installer app's upload folder works as the "stick"), the gpp DSI library
# as the next candidate in aa_tile.c, and the launcher reading the library path saved at install (/opt/aa-tile/libpath).
set -euo pipefail
OUT=$(cd "$1" && pwd)/aatile
HERE=$(cd "$(dirname "$0")/../.." && pwd)
SRC=$HERE/third_party/nbt-aa-tile
W=$(mktemp -d)
cp -r "$SRC/." "$W/"
# MINI(실차 2026-12-13, NBTEvo_ID5_2307): libsys_dsi_colibry.cpp-ne.so.8 이 없어 시작 실패(코드 1). 우리 HUD 플러그인이 쓰는 gpp 판을
# 다음 후보로(같은 배치: CDSIClient 채널 +0x130, 소켓 +0x138, fd +0x140, 0x14c 바이트 — hud.h 주석과 aa_tile.c 가 같음).
sed -i 's|"libsys_dsi_colibry.cpp-ne.so.8", 0 };|"libsys_dsi_colibry.cpp-ne.so.8",\n        "/opt/sys/lib/libsys_dsi_colibry.gpp.so.8", "libsys_dsi_colibry.gpp.so.8", 0 };|' "$W/src/aa_tile.c"
grep -q 'colibry.gpp.so.8' "$W/src/aa_tile.c" || { echo "gpp fallback patch failed"; exit 1; }
( cd "$W" && sh build/build.sh >/dev/null && sh extras/menu-look/build/build.sh >/dev/null )
rm -rf "$OUT" && mkdir -p "$OUT/nbt-aa-tile" "$OUT/aa-menu-look"
cp "$W/out/aa-tile" "$W/out/aa-tile.size" "$OUT/nbt-aa-tile/"
for f in aa-tile-launcher.sh hook.txt test-ram.sh install-boot.sh remove-boot.sh status.sh; do cp "$W/scripts/$f" "$OUT/nbt-aa-tile/"; done
# 부팅 때도 설치 시 저장한 라이브러리 경로를 씀(있으면)
L='/opt/aa-tile/aa-tile $MODE </dev/null'
grep -q "^$L" "$OUT/nbt-aa-tile/aa-tile-launcher.sh"
sed -i "s|^$L|[ -f /opt/aa-tile/libpath ] \&\& { LD_LIBRARY_PATH=\$(cat /opt/aa-tile/libpath); export LD_LIBRARY_PATH; }\n&|" "$OUT/nbt-aa-tile/aa-tile-launcher.sh"
grep -q 'aa-tile/libpath' "$OUT/nbt-aa-tile/aa-tile-launcher.sh"
cp "$W/extras/menu-look/out/aa-look" "$W/extras/menu-look/out/aa-look.size" "$OUT/aa-menu-look/"
for f in install.sh restore.sh list-images.sh; do cp "$W/extras/menu-look/scripts/$f" "$OUT/aa-menu-look/"; done
cp -r "$W/extras/menu-look/images" "$OUT/aa-menu-look/images"
# MINI: the battery-with-"?" under the CarLife tile (phone battery unknown) -> a transparent 32x32 RGBA (the author's suggestion).
# No Android Auto logo (Google's trademark; the original kit ships none either) — the tile icon below is our own design.
python3 - "$OUT/aa-menu-look/images/mini/id6l/assetDB/2D/Baukasten/MainMenu/Widget_Icons_32x32/Icon_BatteryCharging/icon_kommunikation_batterie_error.png" <<'PY'
import struct, sys, zlib
def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
w = h = 32
raw = b"".join(b"\0" + b"\0\0\0\0" * w for _ in range(h))
png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")
open(sys.argv[1], "wb").write(png)
PY
# 타일 아이콘(MINI Custom App Installer 자작, 2026-12-13): tools/nbt-aahud/aatile-icons/images 를 얹음.
# 원작 키트 그림(배터리)만 있는 images.base 도 같이 둬서, 이 차의 그림 크기가 달라 설치가 거절되면 이름만 바꾸고 다시 시도.
cp -r "$OUT/aa-menu-look/images" "$OUT/aa-menu-look/images.base"
cp -r "$(dirname "$0")/aatile-icons/images/." "$OUT/aa-menu-look/images/"
cp "$SRC/LICENSE.md" "$OUT/LICENSE.md"; cp "$SRC/UPSTREAM.txt" "$OUT/UPSTREAM.txt"
# the stick search -> also our folder
for f in "$OUT"/nbt-aa-tile/*.sh "$OUT"/aa-menu-look/*.sh; do
  if grep -q '^for d in /mnt/umass\*; do' "$f"; then
    sed -i '/^for d in \/mnt\/umass\*; do/a [ -n "$AATILE_ROOT" ] \&\& U="$AATILE_ROOT"  # MINI Custom App Installer: upload folder as the stick' "$f"
    grep -q 'AATILE_ROOT' "$f" || { echo "patch failed: $f"; exit 1; }
  fi
done
cat > "$OUT/aa-tile.sh" <<'EOF'
#!/bin/sh
# aa-tile.sh (MINI Custom App Installer) — Android Auto main-menu tile, deathwalker80/nbt-aa-tile. Runs in the omap shell.
#   test [follow|always]   120 s from RAM, installs nothing (follow: tile only while Android Auto is connected)
#   install [follow|always] boot start (start_webserver.sh hook, original kept) + the tile's name fixed to "Android Auto"
#                          (aa-menu-look on the MINI/BMW text.db, factory copy backed up first)
#   remove                 boot start out + the CarLife name back   status
A=${0%/*}  # QNX omap 셸에는 dirname 이 없음(실차 2026-12-13)
case "$A" in /*) ;; *) A=$PWD/$A ;; esac
AATILE_ROOT=$A; export AATILE_ROOT
# 시험 로그는 업로드 폴더 밖에 복사(앱이 동작마다 업로드 폴더를 지우고 다시 올려, 거기 두면 다음 '상태'에서 사라짐)
TLOG=/fs/sda1/opt/mini-aa-tile-test.log
rw() { mount -o remount rw /fs/sda0 2>/dev/null && RW=1; }
ro() { [ -n "$RW" ] && mount -o remount ro /fs/sda0 2>/dev/null; RW=""; }
# 라이브러리 경로: SSH 셸의 LD_LIBRARY_PATH 는 HMI 보다 짧아 DSI 라이브러리의 의존 라이브러리를 못 찾음
# (실차 2026-12-13: 파일은 있는데 dlopen 'Library cannot be found'). 돌고 있는 프로세스 중 /opt/sys/lib 를 가진 가장 긴 것을 씀.
# pidin env 는 한 프로세스의 환경을 한 줄에 빈칸으로 이어 보여 줌 → 값은 첫 빈칸까지(실차: /boot/lib:/lib:/opt/sys/lib:/usr/lib:/opt/car/lib:/opt/share/lib:/opt/conn/lib).
libpath() {
  LP=$(pidin env 2>/dev/null | grep 'LD_LIBRARY_PATH=' | grep '/opt/sys/lib' | sed 's/.*LD_LIBRARY_PATH=//; s/ .*//' | while read l; do echo "${#l} $l"; done | sort -n | tail -1 | sed 's/^[0-9]* //')
  LP="${LP:+$LP:}/opt/sys/lib:/opt/hmi/lib:/opt/conn/lib:/opt/mm/lib:/opt/sys/lib/dll:/proc/boot:/lib:/lib/dll:/usr/lib${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
  LD_LIBRARY_PATH=$LP; export LD_LIBRARY_PATH
}
deps() {  # DSI 라이브러리가 부르는 .so 이름과, 경로에서 찾았는지
  for L in /opt/sys/lib/libsys_dsi_colibry.cpp-ne.so.8 /opt/sys/lib/libsys_dsi_colibry.gpp.so.8; do [ -f "$L" ] || continue
    echo "== needs of ${L##*/} =="
    tr -c 'A-Za-z0-9._+-' '\n' < "$L" 2>/dev/null | grep '^lib.*\.so' | sort -u | head -30 | while read n; do
      f=""; IFS=:; for d in $LD_LIBRARY_PATH; do [ -f "$d/$n" ] && { f="$d"; break; }; done; unset IFS
      echo "  $n ${f:-MISSING}"; done; done
}
stoptile() {  # 다시 설치: 돌고 있는 aa-tile 이 파일을 잡고 있어 cp 가 'Resource busy'(실차 2026-12-13) → 먼저 끔(SIGTERM = 타일 숨기고 정상 종료)
  P=$(pidin 2>/dev/null | grep 'aa-tile/aa-tile' | grep -v grep | while read p r; do echo $p; done)
  [ -z "$P" ] && return 0
  echo "== stopping the running aa-tile ($P) =="; for p in $P; do kill $p 2>/dev/null; done
  i=0; while [ $i -lt 10 ] && pidin 2>/dev/null | grep 'aa-tile/aa-tile' | grep -v grep >/dev/null; do sleep 1; i=$((i+1)); done
  for p in $P; do kill -9 $p 2>/dev/null; done; return 0
}
brand() { for b in mini bmw; do [ -f /opt/hmi/ID5/data/ro/$b/db/text.db ] && { echo $b; return; }; done; echo mini; }
case "$1" in
  test)    libpath; echo "LD_LIBRARY_PATH=$LD_LIBRARY_PATH"
           sh "$A/nbt-aa-tile/test-ram.sh" "${2:-follow}"; R=$?  # follow: Android Auto 가 연결됐을 때만 타일
           L=""; for f in "$A"/nbt-aa-tile/test*.log; do [ -f "$f" ] && L=$f; done
           if [ -n "$L" ]; then cp "$L" "$TLOG" 2>/dev/null; echo "== $L (dsi) =="; grep "dsi\]" "$L" | tail -20; fi
           echo "== DSI libraries =="; ls /opt/sys/lib/libsys_dsi_colibry* 2>&1; [ $R -eq 1 ] && deps ;;
  install) libpath; rw; stoptile; sh "$A/nbt-aa-tile/install-boot.sh" "${2:-follow}"; R=$?
           [ $R -eq 0 ] && echo "$LD_LIBRARY_PATH" > /opt/aa-tile/libpath
           if [ $R -eq 0 ]; then echo "== name + icon: Android Auto =="; sh "$A/aa-menu-look/install.sh" "$(brand)" "Android Auto"; R=$?
             if [ $R -ne 0 ] && [ -d "$A/aa-menu-look/images.base" ]; then
               echo "== icon refused on this head unit: name only =="; rm -rf "$A/aa-menu-look/images"; cp -r "$A/aa-menu-look/images.base" "$A/aa-menu-look/images"
               sh "$A/aa-menu-look/install.sh" "$(brand)" "Android Auto"; R=$?; fi; fi; ro ;;
  remove)  rw; sh "$A/nbt-aa-tile/remove-boot.sh"; R=$?; rm -f /opt/aa-tile/libpath
           if [ -f /opt/aa/menu-look-backup/brand ]; then echo "== name back =="
             if [ -f /opt/aa/menu-look-backup/restore.sh ]; then sh /opt/aa/menu-look-backup/restore.sh; else sh "$A/aa-menu-look/restore.sh"; fi; fi; ro ;;
  status)  sh "$A/nbt-aa-tile/status.sh"; R=$?
           if [ -f "$TLOG" ]; then echo "== last test log ($TLOG) =="; tail -40 "$TLOG"; fi
           [ -f /dev/shmem/aa-tile.log ] && { echo "== /dev/shmem/aa-tile.log =="; tail -20 /dev/shmem/aa-tile.log; }
           echo "== menu look =="; if [ -f /opt/aa/menu-look-backup/brand ]; then echo "applied ($(cat /opt/aa/menu-look-backup/brand))"; else echo "not applied"; fi ;;
  *) echo "usage: aa-tile.sh test|install|remove|status [follow|always]"; R=2 ;;
esac
exit $R
EOF
chmod 755 "$OUT/aa-tile.sh"
sh -n "$OUT/aa-tile.sh"
for f in "$OUT"/nbt-aa-tile/*.sh "$OUT"/aa-menu-look/*.sh; do sh -n "$f"; done
rm -rf "$W"
echo "aa-tile: $(cat "$OUT/nbt-aa-tile/aa-tile.size") bytes, aa-look: $(cat "$OUT/aa-menu-look/aa-look.size") bytes -> $OUT"
