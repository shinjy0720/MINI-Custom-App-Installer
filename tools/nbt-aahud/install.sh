#!/bin/ksh
# nbt-aahud install/uninstall on the NBT EVO head unit (the app pipes this over SSH, AADIR=<stage>).
#   install.sh install     : shim + env lines + (if missing) the shared HUD renderer
#   install.sh uninstall   : take the env lines and the shim out; the renderer only if AA-HUD put it there
#   install.sh status      : what is installed
#
# 별개 플러그인 · 무충돌 원칙
#  1) nbt-aad 바이너리는 건드리지 않는다. NBT-AAD 의 iDrive 앱은 nbt-aad 를 띄울 때(수동 시작·자동시작 모두
#     launchDaemon()) conf 폴더의 nbt-aad.env 를 읽어 KEY=VALUE 를 환경변수로 넘긴다. 거기에 표시 블록 두 줄
#     (LD_PRELOAD=<shim>, NBT_HUDTERM=log)만 넣고 뺀다. → NBT-AAD 를 업데이트해도 유지, 수동·패키지 설치 둘 다 동작.
#  2) shim(libaahud.so)은 NBT-AAD 폴더가 아닌 우리 폴더 /var/opt/aahud 에 둔다(영속 파티션, 런타임 쓰기 가능).
#  3) HUD 에 그리는 것은 우리 HUD 고급설정 플러그인(CarPlayMenu HUD 렌더러) 하나뿐. AA-HUD 는 그 렌더러가 읽는
#     routeguidance 기록만 채운다. 렌더러가 없으면 동봉본을 설치하고 ".renderer-by-aahud" 로 표시한다.
#     - AA-HUD 제거: 렌더러를 AA-HUD 가 설치했고 아무도 인수하지 않았을 때만 렌더러도 제거.
#     - HUD 고급설정 설치(앱): ".renderer-by-aahud" 를 지워 렌더러를 인수.
#     - HUD 고급설정 제거(앱): ".owner-aahud" 가 있으면 거부(AA HUD 가 꺼지므로) — 앱의 InstallEngine 이 확인.
#  4) 옛 래퍼 방식(nbt-aad → 셸 래퍼, 원본 nbt-aad.real)이 남아 있으면 원본으로 되돌린다.
set -u
S=${AADIR:-/dev/shmem/aahud-stage}       # staged payload: libaahud.so, install.sh, renderer/
HOME_D=/var/opt/aahud                    # our own folder (shim lives here)
LIB=$HOME_D/libaahud.so
SW=/var/opt/hmi/data/rw/carplaymenu      # renderer switch dir: owner markers
PLUGIN=/var/opt/hmi/data/rw/Plugins/CarPlayMenu
PKG_ID=com.github.sq00ky.android-auto
HAND_APP=/opt/aa                         # hand install: daemon + conf dir
PKG_APP=/var/opt/nbtapp/apps/$PKG_ID     # NBTApps package: daemon
PKG_CONF=/var/opt/nbtapp/data/$PKG_ID    # NBTApps package: conf dir
TAG_BEGIN='# >>> aahud (MINI Custom App Installer: removed by AA HUD uninstall)'
TAG_END='# <<< aahud'
DIS='#aahud-off# '                       # prefix for a user's own NBT_HUDTERM / LD_PRELOAD line we parked

say(){ echo "aa-hud: $*"; }
die(){ echo "aa-hud: ERROR: $*" >&2; exit 1; }
stop_aad(){ if pidin 2>/dev/null | grep nbt-aad >/dev/null 2>&1; then slay -f nbt-aad >/dev/null 2>&1; sleep 1; fi; }

# ---- read-only partitions (hand install: /opt/aa) -------------------------------------------------------------
MP_DONE=""
rw_for(){   # rw_for <dir>: make the partition holding <dir> writable (once), verify by writing
  d=$1; t="$d/.aahud-wtest.$$"
  if ( : > "$t" ) 2>/dev/null; then rm -f "$t"; return 0; fi
  mp=$(df "$d" 2>/dev/null | tail -1 | awk '{print $NF}'); [ -n "$mp" ] || mp=/opt
  mount -o remount rw "$mp" 2>/dev/null && say "remounted $mp read-write."
  MP_DONE="$MP_DONE $mp"
  ( : > "$t" ) 2>/dev/null && rm -f "$t" && return 0
  die "$d 에 쓸 수 없습니다(읽기전용). 헤드유닛 상태 확인 필요."
}
ro_back(){ for mp in $MP_DONE; do mount -o remount ro "$mp" 2>/dev/null; done; MP_DONE=""; return 0; }

# ---- which NBT-AAD installs are on this unit: "<daemon dir>:<conf dir>" -----------------------------------------
targets(){
  [ -f "$HAND_APP/nbt-aad" ] || [ -f "$HAND_APP/nbt-aad.real" ] && echo "$HAND_APP:$HAND_APP"
  [ -f "$PKG_APP/nbt-aad" ] && echo "$PKG_APP:$PKG_CONF"
  return 0
}

# ---- env file block ---------------------------------------------------------------------------------------------
env_strip(){   # env_strip <file>: our block out, parked user lines back. Prints nothing; edits in place.
  f=$1; [ -f "$f" ] || return 0
  tmp="$f.aahud.$$"
  awk -v b="$TAG_BEGIN" -v e="$TAG_END" -v p="$DIS" '
    $0 == b { skip = 1; next }
    skip && $0 == e { skip = 0; next }
    skip { next }
    index($0, p) == 1 { print substr($0, length(p) + 1); next }
    { print }' "$f" > "$tmp" || { rm -f "$tmp"; return 1; }
  cat "$tmp" > "$f" && rm -f "$tmp"     # cat >: keeps the file (no rename across links/perms)
  [ -s "$f" ] || rm -f "$f"             # we created it and nothing else is in it: remove
  return 0
}
env_add(){     # env_add <file>: park a user's NBT_HUDTERM / LD_PRELOAD, append our block
  f=$1
  env_strip "$f"
  tmp="$f.aahud.$$"
  { if [ -f "$f" ]; then
      awk -v p="$DIS" '/^[ \t]*(NBT_HUDTERM|LD_PRELOAD)[ \t]*=/ { print p $0; next } { print }' "$f"
    fi
    echo "$TAG_BEGIN"
    echo "LD_PRELOAD=$LIB"
    echo "NBT_HUDTERM=log"
    echo "$TAG_END"
  } > "$tmp" || { rm -f "$tmp"; return 1; }
  n=$(grep -c '=' "$tmp")
  [ "$n" -le 63 ] || { rm -f "$tmp"; die "$f: 설정 줄이 63개를 넘습니다(NBT-AAD 한도)."; }
  cat "$tmp" > "$f" && rm -f "$tmp"
  grep -x "LD_PRELOAD=$LIB" "$f" >/dev/null 2>&1 || die "$f 검증 실패(LD_PRELOAD 줄 없음)."
}
env_has(){ [ -f "$1" ] && grep -x "LD_PRELOAD=$LIB" "$1" >/dev/null 2>&1; }

# ---- legacy wrapper (nbt-aahud ≤ 0.2.x) -------------------------------------------------------------------------
unwrap_legacy(){
  a=$HAND_APP
  [ -f "$a/nbt-aad.real" ] || return 0
  if grep -- 'libaahud.so' "$a/nbt-aad" >/dev/null 2>&1 || [ ! -f "$a/nbt-aad" ]; then
    rw_for "$a"
    rm -f "$a/nbt-aad" && mv "$a/nbt-aad.real" "$a/nbt-aad" || die "옛 래퍼를 원본 nbt-aad 로 되돌리지 못했습니다."
    rm -f "$a/libaahud.so" "$a/aa-hud-off"
    say "옛 래퍼 방식 정리: 원본 nbt-aad 복원."
  else
    # nbt-aad 가 이미 새 원본(AA 탭 업데이트로 덮임) — 남은 옛 백업만 치운다
    rw_for "$a"; rm -f "$a/nbt-aad.real" "$a/libaahud.so" "$a/aa-hud-off"
    say "옛 래퍼 잔재(nbt-aad.real) 정리."
  fi
}

# ---- renderer (shared with HUD 고급설정) -------------------------------------------------------------------------
ensure_renderer(){
  mkdir -p "$SW" 2>/dev/null
  if [ -f "$PLUGIN/libCarPlayMenu.so" ]; then
    say "HUD 고급설정 렌더러가 이미 있음: 그대로 사용(설정·레이아웃 유지)."
  else
    [ -f "$S/renderer/carplay-advanced.sh" ] || die "렌더러가 payload 에 없습니다(renderer/)."
    say "HUD 렌더러 설치(CarPlayMenu, --mode hud)…"
    /bin/sh "$S/renderer/carplay-advanced.sh" install --payload "$S/renderer" --kind id6 --mode hud --yes \
      || die "렌더러 설치 실패"
    mkdir -p "$SW" 2>/dev/null; : > "$SW/.renderer-by-aahud"
  fi
  : > "$SW/.owner-aahud"
}

do_install(){
  [ -f "$S/libaahud.so" ] || die "payload 에 libaahud.so 가 없습니다."
  T=$(targets); [ -n "$T" ] || die "NBT-AAD(Android Auto)가 설치돼 있지 않습니다. Android Auto 탭에서 먼저 설치하세요."
  stop_aad
  unwrap_legacy
  ensure_renderer
  mkdir -p "$HOME_D" || die "$HOME_D 를 만들 수 없습니다."
  cp "$S/libaahud.so" "$LIB.new" && chmod 755 "$LIB.new" && mv -f "$LIB.new" "$LIB" || die "libaahud.so 복사 실패"
  diff "$S/libaahud.so" "$LIB" >/dev/null 2>&1 || die "libaahud.so 검증 실패"
  for t in $T; do
    conf=${t#*:}; mkdir -p "$conf" 2>/dev/null; rw_for "$conf"
    env_add "$conf/nbt-aad.env"; say "적용: $conf/nbt-aad.env"
  done
  ro_back
  say "설치 완료. iDrive 의 Android Auto 설정에서 'Turn arrows in cluster/HUD' 는 꺼 두세요(켜도 shadow 로 막지만 권장)."
  say "Android Auto 를 다시 시작(또는 헤드유닛 재시작)하면 적용됩니다. 자동시작도 그대로 동작합니다."
}

do_uninstall(){
  stop_aad
  for t in $(targets); do
    conf=${t#*:}
    if [ -f "$conf/nbt-aad.env" ] && grep -e "$TAG_BEGIN" -e "^$DIS" "$conf/nbt-aad.env" >/dev/null 2>&1; then
      rw_for "$conf"; env_strip "$conf/nbt-aad.env"; say "정리: $conf/nbt-aad.env"
    fi
  done
  unwrap_legacy
  rm -f "$LIB" 2>/dev/null
  rmdir "$HOME_D" 2>/dev/null
  rm -f "$SW/.owner-aahud"
  if [ -f "$SW/.renderer-by-aahud" ] || [ "${2:-}" = "--purge-renderer" ]; then
    if [ -f "$S/renderer/carplay-advanced.sh" ]; then
      say "AA HUD 가 설치했던 렌더러 제거…"
      /bin/sh "$S/renderer/carplay-advanced.sh" uninstall --yes || say "렌더러 제거 중 문제(그대로 둠)."
    fi
    rm -f "$SW/.renderer-by-aahud"
  else
    say "HUD 고급설정 렌더러는 그대로 둠(HUD 고급설정 소유)."
  fi
  ro_back
  for t in $(targets); do env_has "${t#*:}/nbt-aad.env" && die "${t#*:}/nbt-aad.env 에 아직 shim 줄이 남아 있습니다."; done
  say "제거 완료. 원작자 nbt-aad 는 손대지 않은 상태입니다."
}

do_status(){
  for t in $(targets); do
    d=${t%%:*}; conf=${t#*:}
    if env_has "$conf/nbt-aad.env"; then say "$d: AA HUD 적용됨 ($conf/nbt-aad.env)"; else say "$d: AA HUD 미적용"; fi
  done
  [ -n "$(targets)" ] || say "NBT-AAD 없음"
  [ -f "$LIB" ] && say "shim: $LIB" || say "shim: 없음"
  [ -f "$HAND_APP/nbt-aad.real" ] && say "옛 래퍼 방식 흔적 있음(설치/제거 시 정리됨)"
  if [ -f "$PLUGIN/libCarPlayMenu.so" ]; then
    [ -f "$SW/.renderer-by-aahud" ] && say "렌더러: AA HUD 가 설치" || say "렌더러: HUD 고급설정 소유"
  else say "렌더러: 없음"; fi
}

case "${1:-}" in
  install)   do_install ;;
  uninstall) do_uninstall "$@" ;;
  status)    do_status ;;
  *) die "usage: install.sh install|uninstall [--purge-renderer]|status" ;;
esac
