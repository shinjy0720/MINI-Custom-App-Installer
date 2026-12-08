#!/bin/ksh
# purge-all.sh — NBT EVO(QNX) 헤드유닛에서 이 설치 앱이 넣은 "모든 카테고리"를 안전하게 제거/원복.
#
# 안전 원칙:
#   · 백업/마커가 있을 때만 복원·삭제한다(없으면 손대지 않고 건너뜀 → 순정을 망가뜨리지 않음).
#   · /opt(플래시)는 쓰기 전에 remount rw, 끝나면 ro 로 되돌림.
#   · --dry-run 으로 무엇을 할지 먼저 볼 수 있다.
#
# 실행(헤드유닛에서, root):
#   uname -n 이 hu-jacinto 면:  on -f hu-omap /bin/ksh purge-all.sh [--dry-run]
#   hu-omap 이면:               /bin/ksh purge-all.sh [--dry-run]
#
# 대상 카테고리: CarPlay HUD 렌더러 · NBT AA HUD(shim) · NBT AA/CP(NbtAad) · 게이지(ID5 Plugins)
#               · 안심주행 패치(Connectivity) · HUD 스위치 폴더.  (EntryNav2/Linux 는 대상 아님)
set -u
DRY=0; [ "${1:-}" = "--dry-run" ] && DRY=1
AA=/opt/aa
CONN=/opt/conn/bin
RWROOT=/var/opt/hmi/data/rw
ID5PLUG=/var/opt/hmi/data/ID5/Plugins
SW=$RWROOT/carplaymenu
MARK=.installed-by-mini-installer
say(){ echo "purge: $*"; }
run(){ if [ "$DRY" = 1 ]; then echo "  [dry] $*"; else eval "$*"; fi; }
have(){ [ -e "$1" ]; }

MP=""
remount_rw(){
  MP=$(df "$AA" 2>/dev/null | tail -1 | awk '{print $NF}'); [ -n "$MP" ] || MP=/opt
  if [ "$DRY" = 1 ]; then echo "  [dry] mount -o remount rw $MP"; return 0; fi
  mount -o remount rw "$MP" 2>/dev/null && say "remounted $MP rw" || say "note: remount $MP rw 실패(이미 rw 일 수 있음)"
}
remount_ro(){ [ -n "$MP" ] && [ "$DRY" != 1 ] && mount -o remount ro "$MP" 2>/dev/null; return 0; }

say "=== 헤드유닛 전체 정리 시작 ($([ "$DRY" = 1 ] && echo DRY-RUN || echo 실제실행)) ==="
remount_rw

# ── 1) NBT AA HUD (shim 래퍼) ──────────────────────────────────────────────
if have "$AA/nbt-aad.real"; then
  say "[AA HUD] 래퍼 → 순정 복원"
  if pidin 2>/dev/null | grep -q nbt-aad; then run "slay -f nbt-aad >/dev/null 2>&1; sleep 1"; fi
  run "rm -f '$AA/nbt-aad'"; run "mv '$AA/nbt-aad.real' '$AA/nbt-aad'"
  run "rm -f '$AA/libaahud.so' '$AA/aa-hud-off'"
  run "rm -f '$SW/.owner-aahud'"
else
  say "[AA HUD] 백업(nbt-aad.real) 없음 — 건너뜀"
  have "$AA/libaahud.so" && run "rm -f '$AA/libaahud.so' '$AA/aa-hud-off'"   # shim 흔적만 있으면 제거
fi

# ── 2) NBT AA/CP (NbtAad 플러그인 + 방화벽) ─────────────────────────────────
if have "$AA/nbt-aad" && grep -q -- 'pf' "$AA/nbt-aad" 2>/dev/null; then :; fi
if have /opt/hmi/ID5/data/ro/Plugins/NbtAad || have "$RWROOT/Plugins/NbtAad"; then
  say "[AA/CP] 방화벽 규칙 복구 + NbtAad 플러그인 제거"
  # 방화벽 복구(있는 수단으로)
  if have "$AA/pf_aa"; then run "/bin/ksh '$AA/pf_aa' --uninstall >/dev/null 2>&1 || true"
  elif have "$AA/nbt-aad"; then run "'$AA/nbt-aad' --pf-uninstall >/dev/null 2>&1 || true"; fi
  run "rm -rf /opt/hmi/ID5/data/ro/Plugins/NbtAad '$RWROOT/Plugins/NbtAad'"
  run "rm -f '$AA/NbtAad.old' '$AA/nbt-aad.old'"
  run "rm -rf /var/opt/aa"
else
  say "[AA/CP] NbtAad 플러그인 없음 — 건너뜀"
fi

# ── 3) CarPlay HUD 렌더러 + 스위치 ─────────────────────────────────────────
if have "$RWROOT/Plugins/CarPlayMenu"; then
  say "[CarPlay HUD] 렌더러(CarPlayMenu) 제거"
  run "rm -rf '$RWROOT/Plugins/CarPlayMenu'"
else
  say "[CarPlay HUD] 렌더러 없음 — 건너뜀"
fi
if have "$SW"; then
  say "[HUD 스위치] 폴더 제거($SW)"
  run "rm -rf '$SW'"
fi

# ── 4) 게이지 (ID5 Plugins, 우리 마커가 있는 앱만) ─────────────────────────
if have "$ID5PLUG"; then
  found=0
  for d in "$ID5PLUG"/*; do
    [ -d "$d" ] || continue
    if have "$d/$MARK"; then say "[게이지] 제거: $(basename "$d")"; run "rm -rf '$d'"; found=1; fi
  done
  [ "$found" = 0 ] && say "[게이지] 우리 설치 표시($MARK) 가진 앱 없음 — 건너뜀"
fi

# ── 5) 안심주행 패치 (Connectivity) ────────────────────────────────────────
if have "$CONN/Connectivity.orig"; then
  say "[안심주행] Connectivity → 순정(.orig) 복원"
  run "cp '$CONN/Connectivity.orig' '$CONN/Connectivity' && chmod 755 '$CONN/Connectivity'"
  run "rm -f '$CONN/Connectivity.new' '$CONN/Connectivity.rst'"
else
  say "[안심주행] 백업(.orig) 없음 — 건너뜀(순정이거나 복원 불가)"
fi

remount_ro
say "=== 완료. 재부팅하세요. (안 지워진 항목은 위 '건너뜀' 로그 참고) ==="
[ "$DRY" = 1 ] && say "DRY-RUN 이었습니다. 실제로 지우려면 --dry-run 없이 다시 실행하세요."
