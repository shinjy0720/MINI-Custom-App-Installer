#!/bin/bash
# pack-aa-tile.sh <out_dir> — builds deathwalker80/nbt-aa-tile (third_party/nbt-aa-tile, PolyForm Noncommercial 1.0.0) and puts a
# ready folder in <out_dir>/aatile for the AA HUD payload:
#   aatile/aa-tile.sh            our wrapper (runs on the head unit, omap shell): test | install | remove | status | look | unlook
#   aatile/nbt-aa-tile/          aa-tile + aa-tile.size + the original scripts (test-ram, install-boot, remove-boot, status, launcher, hook)
#   aatile/aa-menu-look/         aa-look + aa-look.size + install/restore/list-images + empty images/ (labels only, no logo images)
# The original scripts look for a USB stick (/mnt/umass*/<folder>). Here the only change is one line after that search:
# [ -n "$AATILE_ROOT" ] && U="$AATILE_ROOT" — so the installer app's upload folder works as the "stick". Nothing else changes.
set -euo pipefail
OUT=$(cd "$1" && pwd)/aatile
HERE=$(cd "$(dirname "$0")/../.." && pwd)
SRC=$HERE/third_party/nbt-aa-tile
W=$(mktemp -d)
cp -r "$SRC/." "$W/"
( cd "$W" && sh build/build.sh >/dev/null && sh extras/menu-look/build/build.sh >/dev/null )
rm -rf "$OUT" && mkdir -p "$OUT/nbt-aa-tile" "$OUT/aa-menu-look"
cp "$W/out/aa-tile" "$W/out/aa-tile.size" "$OUT/nbt-aa-tile/"
for f in aa-tile-launcher.sh hook.txt test-ram.sh install-boot.sh remove-boot.sh status.sh; do cp "$W/scripts/$f" "$OUT/nbt-aa-tile/"; done
cp "$W/extras/menu-look/out/aa-look" "$W/extras/menu-look/out/aa-look.size" "$OUT/aa-menu-look/"
for f in install.sh restore.sh list-images.sh; do cp "$W/extras/menu-look/scripts/$f" "$OUT/aa-menu-look/"; done
cp -r "$W/extras/menu-look/images" "$OUT/aa-menu-look/images"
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
#   test [follow|always]   120 s from RAM, installs nothing (always first)
#   install [follow|always] boot start (start_webserver.sh hook, original kept)   remove   status
#   look                   CarLife labels -> "Android Auto" (MINI text.db, backup first)   unlook   puts them back
A=$(cd "$(dirname "$0")" && pwd)
AATILE_ROOT=$A; export AATILE_ROOT
rw() { mount -o remount rw /fs/sda0 2>/dev/null && RW=1; }
ro() { [ -n "$RW" ] && mount -o remount ro /fs/sda0 2>/dev/null; RW=""; }
brand() { for b in mini bmw; do [ -f /opt/hmi/ID5/data/ro/$b/db/text.db ] && { echo $b; return; }; done; echo mini; }
case "$1" in
  test)    sh "$A/nbt-aa-tile/test-ram.sh" "${2:-follow}"; R=$? ;;
  install) rw; sh "$A/nbt-aa-tile/install-boot.sh" "${2:-follow}"; R=$?; ro ;;
  remove)  rw; sh "$A/nbt-aa-tile/remove-boot.sh"; R=$?; ro ;;
  status)  sh "$A/nbt-aa-tile/status.sh"; R=$?
           echo "== menu look =="; if [ -f /opt/aa/menu-look-backup/brand ]; then echo "applied ($(cat /opt/aa/menu-look-backup/brand))"; else echo "not applied"; fi ;;
  look)    rw; sh "$A/aa-menu-look/install.sh" "$(brand)" "Android Auto"; R=$?; ro ;;
  unlook)  rw; if [ -f /opt/aa/menu-look-backup/restore.sh ]; then sh /opt/aa/menu-look-backup/restore.sh; else sh "$A/aa-menu-look/restore.sh"; fi; R=$?; ro ;;
  *) echo "usage: aa-tile.sh test|install|remove|status|look|unlook [follow|always]"; R=2 ;;
esac
exit $R
EOF
chmod 755 "$OUT/aa-tile.sh"
sh -n "$OUT/aa-tile.sh"
for f in "$OUT"/nbt-aa-tile/*.sh "$OUT"/aa-menu-look/*.sh; do sh -n "$f"; done
rm -rf "$W"
echo "aa-tile: $(cat "$OUT/nbt-aa-tile/aa-tile.size") bytes, aa-look: $(cat "$OUT/aa-menu-look/aa-look.size") bytes -> $OUT"
