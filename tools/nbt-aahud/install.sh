#!/bin/ksh
# aa-hud install/uninstall on the NBT EVO head unit. Self-contained: it brings its own copy of the HUD renderer
# (the CarPlayMenu plugin), so Android Auto HUD can be installed WITHOUT installing CarPlay HUD first, and the two
# coexist. Run on the HU (the app pipes this over SSH).
#   install.sh install   : ensure the HUD renderer, drop the wrapper + libaahud.so into nbt-aad, restart
#   install.sh uninstall : remove the wrapper + libaahud.so; the shared renderer is left unless nobody else owns it
#
# Independence model: whoever installs the renderer records an owner marker in the switch dir. AA-HUD uninstall only
# removes the renderer when no other owner (e.g. CarPlay HUD) remains. The renderer idle draws nothing, so leaving it
# is harmless. The wrapper preloads libaahud.so and runs nbt-aad in shadow HUD mode; our renderer draws the guidance.
set -u
AA=/opt/aa
S=${AADIR:-/dev/shmem/aahud-stage}      # staged: libaahud.so, nbt-aad (wrapper), renderer/ (carplay-advanced.sh + FILES_HUD)
SW=/var/opt/hmi/data/rw/carplaymenu     # switch dir (survives); owner markers live here
PLUGIN=/var/opt/hmi/data/rw/Plugins/CarPlayMenu
say(){ echo "aa-hud: $*"; }
die(){ echo "aa-hud: ERROR: $*" >&2; exit 1; }
stop_aad(){ if pidin 2>/dev/null | grep nbt-aad >/dev/null 2>&1; then slay -f nbt-aad >/dev/null 2>&1; sleep 1; fi; }

ensure_renderer(){
  mkdir -p "$SW" 2>/dev/null
  if [ ! -f "$PLUGIN/libCarPlayMenu.so" ]; then
    [ -f "$S/renderer/carplay-advanced.sh" ] || die "renderer not staged (payload missing renderer/)"
    say "installing HUD renderer (CarPlayMenu, --mode hud)..."
    /bin/sh "$S/renderer/carplay-advanced.sh" install --payload "$S/renderer" --kind id6 --mode hud --yes \
      || die "renderer install failed"
  else
    say "HUD renderer already present (shared with CarPlay HUD): reusing."
  fi
  : > "$SW/.owner-aahud"                 # record AA-HUD as an owner of the renderer
}

do_install(){
  [ -f "$S/libaahud.so" ] || die "staged libaahud.so missing"
  [ -f "$S/nbt-aad" ]     || die "staged wrapper nbt-aad missing"
  [ -f "$AA/nbt-aad" ]    || die "$AA/nbt-aad not found (install NBT-AAD / Android Auto first)"
  ensure_renderer
  stop_aad
  if [ ! -f "$AA/nbt-aad.real" ]; then
    mv "$AA/nbt-aad" "$AA/nbt-aad.real" || die "could not back up stock nbt-aad"
  fi
  cp "$S/libaahud.so" "$AA/libaahud.so" && chmod 755 "$AA/libaahud.so" || die "copy libaahud.so failed"
  cp "$S/nbt-aad" "$AA/nbt-aad" && chmod 755 "$AA/nbt-aad" || die "install wrapper failed"
  rm -f "$AA/aa-hud-off"
  grep -- 'libaahud.so' "$AA/nbt-aad" >/dev/null 2>&1 || die "wrapper verify failed"
  say "installed. Restart the head unit once, then start Android Auto navigation."
}

do_uninstall(){
  stop_aad
  if [ -f "$AA/nbt-aad.real" ]; then
    rm -f "$AA/nbt-aad"; mv "$AA/nbt-aad.real" "$AA/nbt-aad" || die "could not restore stock nbt-aad"
    rm -f "$AA/libaahud.so" "$AA/aa-hud-off"
    say "stock nbt-aad restored."
  else
    say "no wrapper backup; nbt-aad already stock."
  fi
  rm -f "$SW/.owner-aahud"
  # The HUD renderer is shared with CarPlay HUD and draws nothing when idle, so it is LEFT IN PLACE by default:
  # removing it could break a CarPlay HUD install. Pass "uninstall --purge-renderer" to force-remove it.
  if [ "${2:-}" = "--purge-renderer" ] && [ -f "$S/renderer/carplay-advanced.sh" ]; then
    say "purging the HUD renderer as requested."
    /bin/sh "$S/renderer/carplay-advanced.sh" uninstall --yes || say "renderer uninstall reported an issue (left in place)."
  else
    say "HUD renderer left in place (shared with CarPlay HUD; idle it draws nothing). Use CarPlay HUD uninstall or --purge-renderer to remove."
  fi
}

case "${1:-}" in
  install)   do_install ;;
  uninstall) do_uninstall ;;
  *) die "usage: install.sh install|uninstall" ;;
esac
