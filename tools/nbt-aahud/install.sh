#!/bin/ksh
# aa-hud install/uninstall on the NBT EVO head unit. Run on the HU (the app pipes this over SSH).
#   install.sh install   : back up the stock nbt-aad, drop the wrapper + libaahud.so, restart the daemon
#   install.sh uninstall : restore the stock nbt-aad
# The wrapper preloads libaahud.so into nbt-aad and runs it in shadow HUD mode; the CarPlay-HUD renderer
# (installed separately) draws the Android Auto guidance. Fully reversible.
set -u
AA=/opt/aa
S=${AADIR:-/dev/shmem/aahud-stage}     # where the app staged libaahud.so + wrapper/nbt-aad
say(){ echo "aa-hud: $*"; }
die(){ echo "aa-hud: ERROR: $*" >&2; exit 1; }

stop(){ if pidin 2>/dev/null | grep nbt-aad >/dev/null 2>&1; then slay -f nbt-aad >/dev/null 2>&1; sleep 1; fi; }

do_install(){
  [ -f "$S/libaahud.so" ] || die "staged libaahud.so missing"
  [ -f "$S/nbt-aad" ]     || die "staged wrapper nbt-aad missing"
  [ -f "$AA/nbt-aad" ]    || die "$AA/nbt-aad not found (install NBT-AAD first)"
  stop
  # keep the stock daemon as nbt-aad.real (only the first time; never overwrite a real backup with the wrapper)
  if [ ! -f "$AA/nbt-aad.real" ]; then
    mv "$AA/nbt-aad" "$AA/nbt-aad.real" || die "could not back up stock nbt-aad"
  fi
  cp "$S/libaahud.so" "$AA/libaahud.so" && chmod 755 "$AA/libaahud.so" || die "copy libaahud.so failed"
  cp "$S/nbt-aad" "$AA/nbt-aad" && chmod 755 "$AA/nbt-aad" || die "install wrapper failed"
  rm -f "$AA/aa-hud-off"
  grep -- 'libaahud.so' "$AA/nbt-aad" >/dev/null 2>&1 || die "wrapper verify failed"
  say "installed. wrapper + libaahud.so in $AA (stock kept as nbt-aad.real)."
  say "note: ensure the CarPlay HUD renderer (CarPlayMenu) is installed, and restart the head unit once."
}

do_uninstall(){
  stop
  if [ -f "$AA/nbt-aad.real" ]; then
    rm -f "$AA/nbt-aad"
    mv "$AA/nbt-aad.real" "$AA/nbt-aad" || die "could not restore stock nbt-aad"
    rm -f "$AA/libaahud.so" "$AA/aa-hud-off"
    say "restored stock nbt-aad."
  else
    say "no backup found; nothing to restore (already stock?)."
  fi
}

case "${1:-}" in
  install)   do_install ;;
  uninstall) do_uninstall ;;
  *) die "usage: install.sh install|uninstall" ;;
esac
