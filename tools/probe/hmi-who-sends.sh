#!/bin/ksh
# hmi-who-sends.sh — 순정 내비가 HUD(HUDTerminal 82/00)로 그리는 명령을 "어느 프로세스"가 보내는지 찾기 위한 정보 수집.
# 헤드유닛(QNX) SSH 셸에서 실행. 읽기만 함 — 시스템 파일을 고치거나 프로세스를 건드리지 않음.
#
#   사용:  ksh /tmp/hmi-who-sends.sh [출력폴더] [copy]
#          출력폴더 기본 /tmp/hmiprobe (RAM, 재부팅하면 사라짐). USB가 꽂혀 있으면 /fs/usb0/hmiprobe 등.
#          copy 를 붙이면 분석용 바이너리(HmiMain3D, libsys_dsi_colibry*, 내비 후보)도 복사(수십 MB, 공간 확인).
#   결과:  <출력폴더>.tar (tar 가 없으면 폴더 그대로) → PC로 가져와 그대로 전달.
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

OUT=${1:-/tmp/hmiprobe}
COPY=$2
mkdir -p "$OUT" || { echo "출력 폴더를 못 만듦: $OUT"; exit 1; }
cd "$OUT" || exit 1
echo "== hmi-who-sends: $OUT"
date > info.txt 2>&1
uname -a >> info.txt 2>&1
cat /etc/version* >> info.txt 2>/dev/null

echo "-- 프로세스"
pidin arg > ps.txt 2>&1
pidin > threads.txt 2>&1

echo "-- 이름 채널"
{ echo "# /dev/name/local"; ls -l /dev/name/local; echo "# /dev/name/global"; ls -l /dev/name/global; } > names.txt 2>&1

echo "-- MOST/DSI 관련 프로세스"
grep -i -E 'most|dsi' ps.txt > most.txt 2>&1

echo "-- DSI 라이브러리를 올린 프로세스 찾는 중 (1~2분)"
: > dsi_users.txt
# pidin arg 의 첫 칸이 pid
for pid in $(awk 'NR>1 && $1 ~ /^[0-9]+$/ {print $1}' ps.txt); do
  pidin -p "$pid" mem > /tmp/.hmiprobe_mem 2>/dev/null || continue
  if grep -i -E 'dsi_colibry|libsys_dsi|libmost|most' /tmp/.hmiprobe_mem > /dev/null 2>&1; then
    name=$(grep -E "^ *$pid " ps.txt | head -1)
    echo "$name" >> dsi_users.txt
    cp /tmp/.hmiprobe_mem "mem_$pid.txt"
    pidin -p "$pid" fds > "fds_$pid.txt" 2>&1
  fi
done
rm -f /tmp/.hmiprobe_mem
# MOST 이름 프로세스는 위에 없어도 연결을 따로 남김
for pid in $(awk '{print $1}' most.txt); do
  case "$pid" in *[!0-9]*|'') continue ;; esac
  [ -f "fds_$pid.txt" ] || pidin -p "$pid" fds > "fds_$pid.txt" 2>&1
done

echo "-- 바이너리 위치"
: > files.txt
for d in /opt /usr /lib /proc/boot; do  # /mnt 는 내비 DB가 커서 뺌
  [ -d "$d" ] || continue
  find "$d" \( -name 'HmiMain3D*' -o -name 'libsys_dsi_colibry*' -o -name '*DSYSMOST*' -o -name '*MOSTSub*' \
              -o -iname '*navi*core*' -o -iname 'navcore*' -o -iname '*NaviServer*' -o -iname 'libnav*' \) \
       -type f 2>/dev/null
done | sort -u > .paths
while read -r f; do ls -l "$f"; done < .paths >> files.txt 2>&1
: > sums.txt
while read -r f; do
  s=$( (sha256sum "$f" || md5sum "$f" || cksum "$f") 2>/dev/null | head -1)
  echo "$s  $f" >> sums.txt
done < .paths

if [ "$COPY" = "copy" ]; then
  echo "-- 바이너리 복사"
  mkdir -p bin
  while read -r f; do
    case "$f" in */HmiMain3D*|*libsys_dsi_colibry*|*DSYSMOST*|*MOSTSub*) cp "$f" bin/ 2>/dev/null && echo "복사: $f" ;; esac
  done < .paths
fi
rm -f .paths

cd ..
base=$(basename "$OUT")
if tar -cf "$base.tar" "$base" 2>/dev/null; then
  echo "== 끝: $(dirname "$OUT")/$base.tar 를 PC로 가져와 주세요"
else
  echo "== 끝: 폴더 $OUT 를 통째로 PC로 가져와 주세요 (tar 없음)"
fi
echo "DSI 후보 프로세스:"
cat "$OUT/dsi_users.txt"
