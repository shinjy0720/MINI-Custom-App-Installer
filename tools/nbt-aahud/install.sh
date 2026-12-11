#!/bin/ksh
# nbt-aahud (AA HUD 고급설정) install/uninstall on the NBT EVO head unit (the app pipes this over SSH, AADIR=<stage>).
#   install.sh install     : shim (+ HUD drawing) for nbt-aad, the iDrive menu "AA HUD 고급설정", its settings folder
#   install.sh uninstall   : all of it out again
#   install.sh status      : what is installed
#
# 별개 플러그인 · 무충돌
#  1) NBT-AAD: nbt-aad 바이너리는 건드리지 않는다. NBT-AAD 의 iDrive 앱은 nbt-aad 를 띄울 때(수동 시작·자동시작 모두
#     launchDaemon()) conf 폴더의 nbt-aad.env 를 읽어 KEY=VALUE 를 환경변수로 넘긴다. 거기에 표시 블록 두 줄
#     (LD_PRELOAD=<shim>, NBT_HUDTERM=log)만 넣고 뺀다. NBT-AAD 업데이트 후에도 유지, 수동·패키지 설치 둘 다.
#  2) CarPlay HUD 고급설정: 아무것도 공유하지 않는다. AA 는 자기 그리기 코드(libaahud.so 안, nbt-aad 에서 실행),
#     자기 메뉴 플러그인(Plugins/AaHudMenu, 연결 ID 205), 자기 설정 폴더(rw/aahudmenu), 자기 기록(/dev/shmem/aahud-*)을 쓴다.
#     CarPlay 의 Plugins/CarPlayMenu, rw/carplaymenu, mm-ipod 는 읽기만(처음 설정값 복사) 하고 절대 쓰지 않는다.
#     CarPlay 와 Android Auto 는 동시에 연결되지 않으므로 HUD 에 동시에 그리는 일도 없다.
#  3) 옛 방식 정리: ≤0.2.x 래퍼(nbt-aad.real), 0.3.0 의 렌더러 공유 표시(.owner-aahud / .renderer-by-aahud).
set -u
S=${AADIR:-/dev/shmem/aahud-stage}       # staged payload: libaahud.so, install.sh, AaHudMenu/, cameras.bin
HOME_D=/var/opt/aahud                    # the shim
LIB=$HOME_D/libaahud.so
RW=/var/opt/hmi/data/rw
MENU=$RW/Plugins/AaHudMenu               # the iDrive plugin "AA HUD 고급설정"
SW=$RW/aahudmenu                         # its switches (what the AA drawing reads)
CP_SW=$RW/carplaymenu                    # CarPlay HUD 고급설정's switches: only READ, once, as the first AA values
PKG_ID=com.github.sq00ky.android-auto
HAND_APP=/opt/aa                         # hand install: daemon + conf dir
PKG_APP=/var/opt/nbtapp/apps/$PKG_ID     # NBTApps package: daemon
PKG_CONF=/var/opt/nbtapp/data/$PKG_ID    # NBTApps package: conf dir
TAG_BEGIN='# >>> aahud (MINI Custom App Installer: removed by AA HUD uninstall)'
TAG_END='# <<< aahud'
DIS='#aahud-off# '                       # prefix for a user's own NBT_HUDTERM / LD_PRELOAD line we parked
MENU_FILES="AaHudMenu.manifest AaHudMenu.xml AaHudMenu_ALL_Texts.zip libAaHudMenu.so"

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
env_strip(){   # env_strip <file>: our block out, parked user lines back. Edits in place.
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

# ---- earlier nbt-aahud versions -----------------------------------------------------------------------------------
unwrap_legacy(){   # ≤0.2.x: /opt/aa/nbt-aad was a shell wrapper, the stock binary nbt-aad.real
  a=$HAND_APP
  [ -f "$a/nbt-aad.real" ] || return 0
  if grep -- 'libaahud.so' "$a/nbt-aad" >/dev/null 2>&1 || [ ! -f "$a/nbt-aad" ]; then
    rw_for "$a"
    rm -f "$a/nbt-aad" && mv "$a/nbt-aad.real" "$a/nbt-aad" || die "옛 래퍼를 원본 nbt-aad 로 되돌리지 못했습니다."
    rm -f "$a/libaahud.so" "$a/aa-hud-off"
    say "옛 래퍼 방식 정리: 원본 nbt-aad 복원."
  else
    rw_for "$a"; rm -f "$a/nbt-aad.real" "$a/libaahud.so" "$a/aa-hud-off"
    say "옛 래퍼 잔재(nbt-aad.real) 정리."
  fi
}
forget_v03(){      # 0.3.0 shared the CarPlay renderer and left markers in CarPlay's folder: take only our markers away
  if [ -f "$CP_SW/.renderer-by-aahud" ]; then
    say "참고: 0.3.0 이 설치했던 CarPlay HUD 렌더러(Plugins/CarPlayMenu)는 그대로 둡니다. 필요 없으면 'CarPlay HUD' 탭에서 되돌리기 하세요."
  fi
  rm -f "$CP_SW/.owner-aahud" "$CP_SW/.renderer-by-aahud" 2>/dev/null
  return 0
}

# ---- the iDrive menu plugin and its settings ------------------------------------------------------------------------
install_menu(){
  for f in $MENU_FILES; do [ -f "$S/AaHudMenu/$f" ] || die "payload 에 AaHudMenu/$f 가 없습니다."; done
  mkdir -p "$MENU" || die "$MENU 를 만들 수 없습니다."
  for f in $MENU_FILES; do
    cp "$S/AaHudMenu/$f" "$MENU/$f.new" && mv -f "$MENU/$f.new" "$MENU/$f" || die "$f 복사 실패"
    diff "$S/AaHudMenu/$f" "$MENU/$f" >/dev/null 2>&1 || die "$f 검증 실패"
  done
  chmod 755 "$MENU/libAaHudMenu.so"
  say "iDrive 메뉴 'AA HUD 고급설정' 설치: $MENU (Connected 메뉴, 다음 HMI 시작부터)"
}
seed_settings(){   # first install only: start from the CarPlay HUD 고급설정 values (same look), then they are AA's own
  if [ -d "$SW" ]; then say "AA HUD 설정 폴더 유지(이전 설정 그대로): $SW"; return 0; fi
  mkdir -p "$SW" || die "$SW 를 만들 수 없습니다."
  n=0
  if [ -d "$CP_SW" ]; then
    for f in "$CP_SW"/*; do
      [ -f "$f" ] || continue
      b=${f##*/}
      case "$b" in *.pbw|*.log|*.bak|cameras.bin|debug_log|hud_debug|touch_log|ctl_log|.*) continue ;; esac
      sz=$(ls -l "$f" 2>/dev/null | awk '{print $5}')
      [ -n "$sz" ] && [ "$sz" -le 4096 ] || continue      # switches are tiny; nothing big is a switch
      cp "$f" "$SW/$b" 2>/dev/null && n=$((n+1))
    done
  fi
  [ -f "$SW/cluster" ] || echo most > "$SW/cluster"     # MINI: the HUD is on MOST
  : > "$SW/hud_guidance"                                  # "Android Auto directions in HUD": on
  say "AA HUD 설정 폴더 생성: $SW (CarPlay HUD 고급설정 값 ${n}개로 시작, 이후 따로 저장)"
}
install_cameras(){
  if [ -f "$S/cameras.bin" ]; then cp "$S/cameras.bin" "$SW/cameras.bin" && say "과속카메라 DB 설치(AA 전용 폴더)."
  elif [ -f "$CP_SW/cameras.bin" ] && [ ! -f "$SW/cameras.bin" ]; then cp "$CP_SW/cameras.bin" "$SW/cameras.bin"; fi
  return 0
}

do_install(){
  [ -f "$S/libaahud.so" ] || die "payload 에 libaahud.so 가 없습니다."
  T=$(targets); [ -n "$T" ] || die "NBT-AAD(Android Auto)가 설치돼 있지 않습니다. Android Auto 탭에서 먼저 설치하세요."
  stop_aad
  unwrap_legacy
  forget_v03
  mkdir -p "$HOME_D" || die "$HOME_D 를 만들 수 없습니다."
  cp "$S/libaahud.so" "$LIB.new" && chmod 755 "$LIB.new" && mv -f "$LIB.new" "$LIB" || die "libaahud.so 복사 실패"
  diff "$S/libaahud.so" "$LIB" >/dev/null 2>&1 || die "libaahud.so 검증 실패"
  install_menu
  seed_settings
  install_cameras
  for t in $T; do
    conf=${t#*:}; mkdir -p "$conf" 2>/dev/null; rw_for "$conf"
    env_add "$conf/nbt-aad.env"; say "적용: $conf/nbt-aad.env"
  done
  ro_back
  say "설치 완료. 헤드유닛을 재시작하면 Connected 메뉴에 'AA HUD 고급설정'이 생기고, Android Auto 길안내가 HUD 에 나옵니다."
  say "iDrive 의 Android Auto 설정에서 'Turn arrows in cluster/HUD' 는 꺼 두세요(켜도 shadow 로 막지만 권장)."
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
  forget_v03
  rm -f "$LIB"; rmdir "$HOME_D" 2>/dev/null
  if [ -d "$MENU" ]; then rm -rf "$MENU" && say "iDrive 메뉴 'AA HUD 고급설정' 제거(다음 HMI 시작부터 사라짐)."; fi
  if [ -d "$SW" ]; then rm -rf "$SW" && say "AA HUD 설정 폴더 제거: $SW"; fi
  rm -f /dev/shmem/aahud-routeguidance /dev/shmem/aahud.log /dev/shmem/aahud-hudcmd /dev/shmem/aahud-pos 2>/dev/null
  ro_back
  for t in $(targets); do env_has "${t#*:}/nbt-aad.env" && die "${t#*:}/nbt-aad.env 에 아직 shim 줄이 남아 있습니다."; done
  [ -d "$MENU" ] && die "$MENU 를 지우지 못했습니다."
  say "제거 완료. 원작자 nbt-aad 와 CarPlay HUD 고급설정은 손대지 않은 상태입니다."
}

do_status(){
  for t in $(targets); do
    d=${t%%:*}; conf=${t#*:}
    if env_has "$conf/nbt-aad.env"; then say "$d: AA HUD 적용됨 ($conf/nbt-aad.env)"; else say "$d: AA HUD 미적용"; fi
  done
  [ -n "$(targets)" ] || say "NBT-AAD 없음"
  [ -f "$LIB" ] && say "shim(그리기 포함): $LIB" || say "shim: 없음"
  [ -f "$MENU/libAaHudMenu.so" ] && say "iDrive 메뉴 'AA HUD 고급설정': 설치됨" || say "iDrive 메뉴: 없음"
  if [ -d "$SW" ]; then
    [ -f "$SW/hud_guidance" ] && say "설정: HUD에 Android Auto 길안내 표시 = 켜짐" || say "설정: HUD에 Android Auto 길안내 표시 = 꺼짐"
  else say "설정 폴더: 없음"; fi
  [ -f "$HAND_APP/nbt-aad.real" ] && say "옛 래퍼 방식 흔적 있음(설치/제거 시 정리됨)"
  [ -f /dev/shmem/aahud.log ] && { say "최근 로그(/dev/shmem/aahud.log):"; tail -5 /dev/shmem/aahud.log 2>/dev/null; }
  return 0
}

case "${1:-}" in
  install)   do_install ;;
  uninstall) do_uninstall ;;
  status)    do_status ;;
  *) die "usage: install.sh install|uninstall|status" ;;
esac
