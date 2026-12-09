#!/bin/ksh
# hmi-who-sends.sh — 순정 내비가 HUD(HUDTerminal 82/00)로 그리는 명령을 "어느 프로세스"가 보내는지 찾기 위한 정보 수집.
# 헤드유닛(QNX) SSH 셸에서 실행. 읽기만 함 — 시스템 파일을 고치거나 프로세스를 건드리지 않음.
#
#   사용:  ksh /tmp/hmi-who-sends.sh [출력폴더] [copy]
#          출력폴더 기본 /tmp/hmiprobe → 안 되면 /dev/shmem/hmiprobe, /var/tmp/hmiprobe. 첫 줄에 OUTDIR=… 출력.
#          copy 를 붙이면 분석용 바이너리(HmiMain3D, libsys_dsi_colibry*, 내비 후보)도 복사(수십 MB, 공간 확인).
#   결과:  출력폴더의 텍스트 파일들(앱의 'HMI 프로세스 수집'이 한 파일로 모아 옴).
#
# 수집하는 것
#   ps.txt          모든 프로세스 + 실행 인자 (pidin arg)
#   threads.txt     프로세스/스레드 상태 (pidin)
#   names.txt       이름 붙은 채널 (/dev/name/local, global) — DSI 서버 이름 확인
#   dsi_users.txt   libsys_dsi_colibry 를 올린 프로세스 목록(= MOST 서버와 DSI로 말하는 후보)
#   mem_<pid>.txt   그 후보들의 메모리 맵(올린 라이브러리 전체)
#   fds_<pid>.txt   그 후보들의 연결(fd/채널) — 누가 MOST 서버에 붙어 있는지
#   most.txt        MOST 관련 프로세스(이름에 most/dsi)
#   files.txt       HmiMain3D·DSI 라이브러리·내비 바이너리 위치와 크기
#   sums.txt        그 파일들의 해시(빌드 식별)

OUT=$1
COPY=$2
# hu-jacinto 는 /tmp 에 폴더를 못 만듦(실차 2026-12-10: "Function not implemented") → 쓸 수 있는 곳을 차례로
for d in "$OUT" /tmp/hmiprobe /dev/shmem/hmiprobe /var/tmp/hmiprobe; do
  [ -n "$d" ] || continue
  if mkdir -p "$d" 2>/dev/null && : > "$d/.w" 2>/dev/null; then OUT=$d; rm -f "$d/.w"; break; fi
  OUT=
done
[ -n "$OUT" ] || { echo "출력 폴더를 못 만듦 (/tmp, /dev/shmem, /var/tmp 모두 실패)"; exit 1; }
echo "OUTDIR=$OUT"
# 명령이 멈추면(실차 2026-12-10: hu-jacinto 에서 10분 넘게 응답 없음) 몇 초 뒤 끊는다. 유닛엔 timeout 명령이 없다.
tmo() {
  s=$1; shift
  "$@" &
  p=$!; w=0
  while kill -0 $p 2>/dev/null; do
    if [ $w -ge $s ]; then kill -9 $p 2>/dev/null; echo "(시간 초과 ${s}s: $*)"; return 1; fi
    sleep 1; w=$((w+1))
  done
  wait $p
}


cd "$OUT" || exit 1
echo "== hmi-who-sends: $OUT"
date > info.txt 2>&1
uname -a >> info.txt 2>&1
cat /etc/version* >> info.txt 2>/dev/null

echo "-- 프로세스"
tmo 30 pidin arg > ps.txt 2>&1
tmo 30 pidin > threads.txt 2>&1

echo "-- 이름 채널"
{ echo "# /dev/name/local"; ls -l /dev/name/local; echo "# /dev/name/global"; ls -l /dev/name/global; } > names.txt 2>&1

echo "-- MOST/DSI·HMI·내비 후보 프로세스"
# 모든 프로세스를 보지 않고 이름으로 추린 후보만(전에는 전부 pidin mem 하다 멈춤)
grep -i -E 'most|dsi|hmi|nav|apn|nbtcar|kombi|hud|connectivity|mm-ipod' ps.txt > most.txt 2>&1
: > dsi_users.txt
while read -r pid rest; do
  case "$pid" in ''|*[!0-9]*) continue ;; esac
  echo "   pid $pid"
  tmo 8 pidin -p "$pid" mem > "mem_$pid.txt" 2>&1
  tmo 8 pidin -p "$pid" fds > "fds_$pid.txt" 2>&1
  if grep -i -E 'dsi_colibry|libsys_dsi|libmost' "mem_$pid.txt" > /dev/null 2>&1; then
    echo "$pid $rest" >> dsi_users.txt
  fi
done < most.txt

echo "-- 바이너리 위치(알려진 경로만; find 는 오래 걸리거나 없음)"
: > .paths
for f in /opt/hmi/bin/zipped/HmiMain3D /opt/hmi/bin/HmiMain3D /fs/sda0/opt/hmi/ID5/bin/zipped/HmiMain3D /opt/sys/bin/most \
         /opt/sys/bin/DSYSMOSTServer /opt/sys/bin/MOSTSubSystemServer /opt/nav/asn/bin/apnnavk /opt/nav/eceusa/bin/NavigationPositioning \
         /opt/car/bin/NBTCarHU /lib/libsys_dsi_colibry.gpp.so.8 /opt/sys/lib/libsys_dsi_colibry.gpp.so.8 /usr/lib/libsys_dsi_colibry.gpp.so.8; do
  [ -f "$f" ] && echo "$f" >> .paths
done
# 후보 프로세스의 메모리 맵에 나온 DSI/MOST 라이브러리 경로도
for m in mem_*.txt; do
  [ -f "$m" ] || continue
  while read -r w1 w2 w3 w4 w5 w6 rest; do
    for x in $w1 $w2 $w3 $w4 $w5 $w6 $rest; do
      case "$x" in /*dsi*|/*most*|/*MOST*) [ -f "$x" ] && echo "$x" >> .paths ;; esac
    done
  done < "$m"
done
: > files.txt
: > sums.txt
seen=" "
while read -r f; do
  case "$seen" in *" $f "*) continue ;; esac
  seen="$seen$f "
  ls -l "$f" >> files.txt 2>&1
  tmo 20 cksum "$f" >> sums.txt 2>/dev/null
done < .paths

if [ "$COPY" = "copy" ]; then
  echo "-- 바이너리 복사"
  mkdir -p bin
  while read -r f; do
    case "$f" in */HmiMain3D*|*libsys_dsi_colibry*|*DSYSMOST*|*MOSTSub*) cp "$f" bin/ 2>/dev/null && echo "복사: $f" ;; esac
  done < .paths
fi
rm -f .paths

cd /
echo "== 끝: 폴더 $OUT (앱은 자동으로 모아 옵니다)"
echo "DSI 후보 프로세스:"
cat "$OUT/dsi_users.txt"
