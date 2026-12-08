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

# /opt/aa 는 보통 읽기전용으로 마운트됨 → 쓰기 전에 그 파티션을 rw 로 remount(carplay-advanced.sh 와 동일 방식).
# 설치 당시엔 어쩌다 rw 였어도 재부팅 후 제거 때 ro 라 복원이 실패하던 버그를 막는다.
AA_MP=""
remount_rw(){
  AA_MP=$(df "$AA" 2>/dev/null | tail -1 | awk '{print $NF}')
  [ -n "$AA_MP" ] || AA_MP=/opt
  if mount -o remount rw "$AA_MP" 2>/dev/null; then say "remounted $AA_MP read-write."
  else say "note: could not remount $AA_MP rw (maybe already rw)."; fi
}
# 가능하면 다시 읽기전용으로(실패해도 치명적 아님).
remount_ro(){ [ -n "$AA_MP" ] && mount -o remount ro "$AA_MP" 2>/dev/null; return 0; }
# 쓰기 가능 여부 실검증: 못 쓰면 die.
assert_writable(){ t="$AA/.aahud-wtest.$$"; ( : > "$t" ) 2>/dev/null && rm -f "$t" 2>/dev/null \
  || die "$AA 에 쓸 수 없습니다(읽기전용). remount 실패 — 헤드유닛 상태 확인 필요."; }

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
  remount_rw
  assert_writable
  if [ ! -f "$AA/nbt-aad.real" ]; then
    mv "$AA/nbt-aad" "$AA/nbt-aad.real" || die "could not back up stock nbt-aad"
  fi
  cp "$S/libaahud.so" "$AA/libaahud.so" && chmod 755 "$AA/libaahud.so" || die "copy libaahud.so failed"
  cp "$S/nbt-aad" "$AA/nbt-aad" && chmod 755 "$AA/nbt-aad" || die "install wrapper failed"
  rm -f "$AA/aa-hud-off"
  grep -- 'libaahud.so' "$AA/nbt-aad" >/dev/null 2>&1 || die "wrapper verify failed"
  remount_ro
  say "installed. Restart the head unit once, then start Android Auto navigation."
}

do_uninstall(){
  stop_aad
  if [ -f "$AA/nbt-aad.real" ]; then
    remount_rw
    assert_writable
    rm -f "$AA/nbt-aad" || die "could not remove wrapper nbt-aad (read-only?)"
    mv "$AA/nbt-aad.real" "$AA/nbt-aad" || die "could not restore stock nbt-aad"
    rm -f "$AA/libaahud.so" "$AA/aa-hud-off"
    # 실검증: 복원된 nbt-aad 에 libaahud.so 참조가 남아 있으면 아직 래퍼다.
    if grep -- 'libaahud.so' "$AA/nbt-aad" >/dev/null 2>&1; then die "restore verify failed — nbt-aad is still the wrapper."; fi
    [ -f "$AA/libaahud.so" ] && die "libaahud.so still present after uninstall (read-only?)."
    say "stock nbt-aad restored."
  elif [ -f "$AA/libaahud.so" ] || grep -- 'libaahud.so' "$AA/nbt-aad" >/dev/null 2>&1; then
    # 백업이 없는데 래퍼 흔적이 있으면(이전 반쪽 설치/제거) 최소한 shim 은 떼어낸다.
    remount_rw; assert_writable
    rm -f "$AA/libaahud.so" "$AA/aa-hud-off"
    say "no wrapper backup, but removed libaahud.so. If nbt-aad is still a wrapper, reinstall then uninstall to restore cleanly."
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
  remount_ro
}

case "${1:-}" in
  install)   do_install ;;
  uninstall) do_uninstall ;;
  *) die "usage: install.sh install|uninstall" ;;
esac
