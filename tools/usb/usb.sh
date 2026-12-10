#!/bin/ksh
# MINI HUD: "USB에서 업데이트" — 컴퓨터·휴대폰 없이 USB 로 플러그인과 카메라 DB 를 업데이트한다.
# (PirouetteFlip/bmw-evo-id6-carplay-advanced-6wb 의 plugin/usb.sh 를 MINI 설치 방식에 맞게 줄임. PolyForm Noncommercial 1.0.0)
#
#   usb.sh update [who]
#   usb.sh logs [who]     (v1.6.47 "로그 USB에 옮기기": HUD 그리기 로그 + 카플레이 데이터 로그를 앱 '로그 가져오기'와 같은 모양으로
#                          USB 맨 위 mini_hud_logs/carplay-hud-<시각>.log.txt 에. 메뉴 'HUD 디버그 로그'를 켜고 달린 뒤 누름)
#
# USB 맨 위에 둘 것(둘 중 하나 또는 둘 다):
#   - 릴리즈의 mini-hud-payload-V<버전>.zip 을 푼 폴더(이름 아무거나). 그 안이나 한 단계 아래에 carplay/ 폴더
#     (carplay/VERSION.txt, carplay/carplay-advanced.sh, 플러그인 파일들). 여러 개면 VERSION.txt 의 버전이 가장 높은 것.
#     USB 맨 위에 carplay/ 가 바로 있어도 됨.
#   - cameras.bin (단속카메라 DB, 1 KB 넘는 것): 그것만 있어도 DB 만 업데이트.
# 설치는 앱과 같다: carplay-advanced.sh install --payload <폴더> --kind id6 --mode hud --yes (설치 스크립트가 백업·되돌리기),
# 그다음 cameras.bin, carplaymenu-defaults(앱의 '레이아웃 기본값'과 같은 규칙).
#
# 메뉴 플러그인(HMI)이 이 스크립트를 /dev/shmem/carplaymenu-usb.sh 로 써 두고 요청 파일(/dev/shmem/carplaymenu-usbreq)을 쓰면,
# mm-ipod 안의 HUD(카플레이 연결 중, root) 가 실행한다. 3초 안에 아무도 안 가져가면 메뉴가 직접 실행(안 될 수 있음).
# 결과: /dev/shmem/carplaymenu-usb.result ("run ...", 그다음 "ok ..." / "fail ...").
# 과정: /dev/shmem/carplaymenu-usb.log, 설치 출력: /dev/shmem/carplaymenu-update.log (USB 에도 mini_hud_update_*.log 로 복사).
# 실차에서 PirouetteFlip 이 찾은 것: mm-ipod 의 LD_PRELOAD 를 물려받으면 업데이트가 그 라이브러리를 옮긴 뒤 모든 명령이 실패 →
# 맨 먼저 지움. /dev/shmem 에는 폴더를 못 만듦 → 잠금은 파일. touch 없음.
unset LD_PRELOAD
PATH=/bin:/usr/bin:/sbin:/usr/sbin:/proc/boot:$PATH
export PATH
ACT=$1
WHO=${2:-?}
RES=${USB_RES:-/dev/shmem/carplaymenu-usb.result}
LOG=${USB_LOG:-/dev/shmem/carplaymenu-usb.log}
ULOG=${USB_ULOG:-/dev/shmem/carplaymenu-update.log}
LOCK=${USB_LOCK:-/dev/shmem/carplaymenu-usb.lock}
STAGE=${USB_STAGE:-/fs/sda1/opt/carplay-advanced-upload}
SW=${USB_SW:-/var/opt/hmi/data/rw/carplaymenu}
MNT=${USB_MNT:-/mnt}          # USB_*: PC 시험용
HLOG=${USB_HLOG:-/dev/shmem/carplaymenu.log}
RGLOG=${USB_RGLOG:-/var/iap/rghook.log}
SH=${USB_SH:-/bin/sh}
FILES_HUD="librghook.so librghook-kombi.so librghook-most.so librghook-both.so libcpprobe.so libcpreboot.so boot.sh restart.sh CarPlayMenu.manifest CarPlayMenu-hud.xml CarPlayMenu_ALL_Texts.zip libCarPlayMenu-hud.so"
# 앱(InstallEngine.FLAG_SWITCHES)과 같은 목록: "파일이 있으면 켬" 스위치는 기본값 0 이면 파일을 지운다
FLAGS=" hud_canvas hud_zoned hud_lanes_yield hud_lanes_free hud_lanes_large hud_lane_pref_off hud_oem_dist_off hud_glyph_lite hud_eta_off hud_next hud_street_ruler hud_comma hud_convex hud_blink hud_adas hud_adas_cam_follow hud_adas_over_fill hud_font_stroke hud_lanes_strip hud_bar hud_adas_oem hud_strip_info_off hud_strip_info hud_gps_log hud_calib "

log() { echo "usb.sh ($WHO): $*" >> $LOG; }
result() { echo "$*" > $RES; log "$*"; }

# 한 번에 하나: pid 를 담은 잠금 파일(noclobber). 죽은 실행의 잠금은 지움.
take_lock() { ( set -C; echo $$ > $LOCK ) 2>/dev/null; }
if ! take_lock; then
  op=$(cat $LOCK 2>/dev/null)
  if [ -n "$op" ] && [ "$op" != "$$" ] && kill -0 "$op" 2>/dev/null; then
    result "fail another run ($op) is going on"
    exit 0
  fi
  rm -f $LOCK
  take_lock || log "no lock ($LOCK): going on without it"
fi
trap 'rm -f $LOCK' 0
result "run $ACT"

usb_dirs() { for d in $MNT/umass*; do [ -d "$d" ] && echo "$d"; done; }
stamp() { s=$(date +%m%d_%H%M 2>/dev/null); [ -n "$s" ] && echo "$s" || echo "x$$"; }
fsize() {  # ls 의 크기(hu-omap 에서 wc 가 안 될 때가 있음)
  set -f
  set -- $(ls -ld "$1" 2>/dev/null)
  set +f
  case $5 in [0-9]*) echo "$5"; return 0 ;; esac
  wc -c < "$1" 2>/dev/null | tr -d ' '
}
vkey() {  # "V1.6.39-musthav" -> 1006039 (세 숫자로 비교; 앞의 0 은 ksh 가 8진수로 읽으므로 뺌)
  v=$1
  v=${v#*[Vv]}
  v=${v%%[!0-9.]*}
  a=${v%%.*}; r=${v#"$a"}; r=${r#.}
  b=${r%%.*}; r=${r#"$b"}; r=${r#.}
  c=${r%%.*}
  while [ "${a#0}" != "$a" ]; do a=${a#0}; done
  while [ "${b#0}" != "$b" ]; do b=${b#0}; done
  while [ "${c#0}" != "$c" ]; do c=${c#0}; done
  echo $(( ${a:-0} * 1000000 + ${b:-0} * 1000 + ${c:-0} ))
}
complete() {  # $1 = carplay 폴더: 설치에 필요한 파일이 다 있나
  [ -f "$1/VERSION.txt" ] && [ -f "$1/carplay-advanced.sh" ] || return 1
  for f in $FILES_HUD; do [ -f "$1/$f" ] || return 1; done
  return 0
}

apply_defaults() {  # $1 = carplaymenu-defaults (앱 InstallEngine 과 같은 규칙)
  [ -f "$1" ] || return 0
  n=0
  while read -r name val; do
    case "$name" in ''|'#'*) continue ;; esac
    case "$name" in *[!a-zA-Z0-9_]*) continue ;; esac
    [ -n "$val" ] || val=1
    case "$FLAGS" in
      *" $name "*) if [ "$val" = 0 ]; then rm -f "$SW/$name"; n=$((n + 1)); continue; fi ;;
    esac
    echo "$val" > "$SW/$name" && n=$((n + 1))
  done < "$1"
  log "update: layout defaults applied ($n switches)"
}

install_db() {  # $1 = cameras.bin: 1 KB 넘는 것만(릴리즈에 든 작은 시험용 DB 가 진짜 DB 를 덮지 않게)
  sz=$(fsize "$1")
  if [ "${sz:-0}" -le 1024 ]; then
    log "update: $1 ($sz bytes) is the small demo DB: the installed DB is kept"
    return 1
  fi
  mkdir -p "$SW" 2>/dev/null
  if cp "$1" "$SW/cameras.bin.new" 2>/dev/null && mv -f "$SW/cameras.bin.new" "$SW/cameras.bin"; then
    log "update: camera DB installed from $1 ($sz bytes)"
    return 0
  fi
  rm -f "$SW/cameras.bin.new"
  log "update: camera DB from $1 could not be copied"
  return 2
}

update() {
  best= bestk=-1 bestv= db=
  for u in $(usb_dirs); do
    for c in "$u/carplay" "$u"/*/carplay "$u"/*/*/carplay; do
      [ -d "$c" ] || continue
      if ! complete "$c"; then log "update: $c is not a complete payload (VERSION.txt, carplay-advanced.sh, plugin files)"; continue; fi
      read -r v < "$c/VERSION.txt"
      k=$(vkey "$v")
      log "update: found $c ($v)"
      if [ "$k" -gt "$bestk" ]; then best=$c; bestk=$k; bestv=$v; fi
    done
    [ -z "$db" ] && [ -f "$u/cameras.bin" ] && db=$u/cameras.bin
  done
  if [ -z "$best" ] && [ -z "$db" ]; then
    if [ -n "$(usb_dirs)" ]; then result "fail no payload folder (carplay/ with VERSION.txt) and no cameras.bin on the USB stick"
    else result "fail no USB stick ($MNT/umass*)"; fi
    return 1
  fi
  if [ -z "$best" ]; then  # DB 만
    install_db "$db"
    case $? in
      0) result "ok camera DB updated (no plugin folder on the stick)"; return 0 ;;
      1) result "fail cameras.bin on the stick is too small (1 KB or less)"; return 1 ;;
      *) result "fail camera DB could not be copied"; return 1 ;;
    esac
  fi
  u=${best%/carplay}  # the stick's top folder for the log copy
  for t in $(usb_dirs); do case "$best" in "$t"/*) u=$t ;; esac; done
  # 설치 스크립트의 잠금이 죽은 실행의 것이면 지움(앱 설치와 같은 폴더)
  IL=/var/opt/carplay-advanced.lock
  if [ -d $IL ]; then
    ip=$(cat $IL/pid 2>/dev/null)
    if [ -n "$ip" ] && kill -0 "$ip" 2>/dev/null; then result "fail another install ($ip) is going on"; return 1; fi
    rm -rf $IL && log "update: the installer's stale lock removed (pid ${ip:-none})"
  fi
  rm -rf "$STAGE"
  mkdir -p "$STAGE/CarPlayMenu" || { result "fail cannot make $STAGE"; return 1; }
  cp "$best/carplay-advanced.sh" "$STAGE/carplay-advanced.sh" || { result "fail cannot copy carplay-advanced.sh"; return 1; }
  for f in $FILES_HUD; do
    cp "$best/$f" "$STAGE/CarPlayMenu/$f" || { result "fail cannot copy $f from the stick"; rm -rf "$STAGE"; return 1; }
    if [ "$(fsize "$best/$f")" != "$(fsize "$STAGE/CarPlayMenu/$f")" ]; then
      result "fail $f copied with another size (the stick?)"; rm -rf "$STAGE"; return 1
    fi
  done
  log "update: installing $bestv from $best"
  echo "=== $(date 2>/dev/null) $bestv from $best ($WHO)" > $ULOG
  ( unset LD_PRELOAD; $SH "$STAGE/carplay-advanced.sh" install --payload "$STAGE/CarPlayMenu" --kind id6 --mode hud --yes ) >> $ULOG 2>&1
  rc=$?
  rm -rf "$STAGE"
  ok=
  [ $rc -eq 0 ] && grep -q 'SUCCESS' $ULOG && ok=1
  dbm=
  if [ -n "$ok" ]; then
    mkdir -p "$SW" 2>/dev/null
    d2=$db
    [ -z "$d2" ] && [ -f "$best/cameras.bin" ] && d2=$best/cameras.bin
    if [ -n "$d2" ]; then install_db "$d2" && dbm=", camera DB updated"; fi
    apply_defaults "$best/carplaymenu-defaults"
    echo "$bestv" > "$SW/installed_version" 2>/dev/null
  fi
  ts=$(stamp)
  cat $LOG >> $ULOG 2>/dev/null
  cp $ULOG "$u/mini_hud_update_$ts.log" 2>/dev/null || log "update: the log could not be copied to $u"
  if [ -n "$ok" ]; then
    result "ok $bestv installed$dbm: press Restart to apply"
    return 0
  fi
  result "fail $bestv not installed (exit $rc): see mini_hud_update_$ts.log on the stick"
  return 1
}

logs() {  # v1.6.47: 로그를 첫 USB 에
  u=
  for t in $(usb_dirs); do u=$t; break; done
  [ -n "$u" ] || { result "fail no USB stick ($MNT/umass*)"; return 1; }
  ts=$(stamp)
  d=$u/mini_hud_logs
  mkdir -p "$d" 2>/dev/null
  [ -d "$d" ] || { result "fail cannot make mini_hud_logs on the stick (read-only?)"; return 1; }
  out=$d/carplay-hud-$ts.log.txt
  n=0
  {
    echo "#################### 캡처 시나리오: USB (차 메뉴 '로그 USB에 옮기기') #################### ($(date 2>/dev/null))"
    for f in "$HLOG:HUD 그리기 로그 (carplaymenu.log)" "$RGLOG:카플레이 데이터 로그 (rghook.log)" \
             "$ULOG:USB 업데이트 설치 로그 (carplaymenu-update.log)"; do
      p=${f%%:*}; title=${f#*:}
      [ -s "$p" ] || continue
      echo ""
      echo "==================== $title : $p ($(fsize "$p") 바이트) ===================="
      tr -d '\000' < "$p" 2>/dev/null || cat "$p"
      echo ""
      n=$((n + 1))
    done
    echo ""
    echo "==================== 스위치 ($SW) ===================="
    for w in "$SW"/*; do
      [ -f "$w" ] || continue
      case "$w" in *.bin|*.bin.new) continue ;; esac
      v=; read -r v < "$w" 2>/dev/null
      echo "${w##*/} $v"
    done
  } > "$out" 2>/dev/null
  if [ "$n" -eq 0 ]; then
    rm -f "$out"
    result "fail no logs yet: turn on the HUD debug log in the menu, drive a route, then press again"
    return 1
  fi
  sync 2>/dev/null
  sz=$(fsize "$out")
  if [ "${sz:-0}" -le 0 ]; then result "fail the log could not be written to the stick"; return 1; fi
  result "ok $n logs copied to mini_hud_logs/carplay-hud-$ts.log.txt ($sz bytes)"
  return 0
}

case "$ACT" in
  update) update ;;
  logs) logs ;;
  *) result "fail unknown action '$ACT'" ;;
esac
