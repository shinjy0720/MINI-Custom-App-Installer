#!/bin/ksh
# adas-capture.sh — ADAS 실차 신호 캡쳐 도구 (헤드유닛 상주 ksh, QNX)
#
# 목적: GPS 위치/방위/속도 와 KAFAS/SLI 제한속도·표지가 "어디서 나오는지" 특정하기 위해,
#       유닛의 PPS/shmem 후보 객체를 타임스탬프와 함께 주기적으로 덤프한다.
#       주행하면서 받은 로그를 보면 "출발 시 증가(속도)", "표지 지날 때 60 등장(제한)" 같은
#       변화 패턴으로 신호를 집어낼 수 있다 → adas-feed.sh 의 read_gps/read_sli 에 꽂는다.
#
# QNX SDP 불필요(ksh/기본 유틸만). SSH 로 접속해 실행.
#
# 사용:
#   ksh adas-capture.sh scan              # 후보 객체 목록만 출력(주행 전 확인)
#   ksh adas-capture.sh log [초] [파일]   # 0.5s 간격 덤프(기본 180초) → 파일(기본 /tmp/adas_cap.log)
#   (주행: 정차→출발→알려진 제한속도 구간→구간단속 시작표지→끝표지 순서로. 각 이벤트 시각 메모)
#   끝나면 /tmp/adas_cap.log 를 내려받아 공유.

PPS_DIRS="/pps /var/iap/pps /var/pps"
SHM=/dev/shmem
# 위치/속도/제한속도/표지/구간/카파스 관련 이름 패턴
PAT='pos|posi|gps|gnss|nav|loc|coord|lat|lon|head|course|speed|veloc|limit|sli|sign|kafas|rsd|trafic|traffic|section|camera'

list_candidates() {
  # PPS: 디렉터리 트리에서 이름 매칭
  for d in $PPS_DIRS; do
    [ -d "$d" ] || continue
    find "$d" -type f 2>/dev/null | grep -iE "$PAT"
  done
  # shmem: 이름 매칭
  if [ -d "$SHM" ]; then
    for f in "$SHM"/*; do [ -e "$f" ] && printf "%s\n" "$f"; done | grep -iE "/[^/]*($PAT)[^/]*$"
  fi
}

cmd=${1:-scan}

case "$cmd" in
  scan)
    echo "== PPS 루트 =="
    for d in $PPS_DIRS; do [ -d "$d" ] && { echo "[$d]"; ls -1 "$d" 2>/dev/null | sed -n 1,40p; }; done
    echo
    echo "== 이름 매칭 후보(위치/속도/제한/표지/구간) =="
    list_candidates | sort -u
    echo
    echo "== shmem 전체(참고) =="
    ls -1 "$SHM" 2>/dev/null | sed -n 1,60p
    echo
    echo "힌트: PPS 객체는 'cat <파일>' 로 현재값(보통 key:json:value). 정차 vs 주행에서 바뀌는 걸 찾으면 그게 신호."
    ;;
  log)
    secs=${2:-180}
    out=${3:-/tmp/adas_cap.log}
    cand=$(list_candidates | sort -u)
    [ -z "$cand" ] && { echo "후보를 못 찾음 — 먼저 'scan' 으로 PPS 루트를 보고 PAT 를 넓히세요."; exit 1; }
    echo "캡쳐 대상:"; echo "$cand" | sed 's/^/  /'
    echo "→ $out 에 ${secs}초 기록. 지금부터 주행(정차→출발→제한속도구간→구간단속 시작/끝)."
    : > "$out"
    end=$(( $(date +%s) + secs ))
    while [ "$(date +%s)" -lt "$end" ]; do
      ts=$(date +%s)
      for f in $cand; do
        v=$(cat "$f" 2>/dev/null | tr '\n' ' ' | cut -c1-200)
        echo "$ts  $f  $v" >> "$out"
      done
      sleep 0.5
    done
    echo "완료: $out  (줄 수: $(wc -l < "$out"))"
    echo "이벤트 시각 메모와 함께 이 파일을 공유하면 신호를 특정해 adas-feed.sh 에 꽂아줄게요."
    ;;
  *)
    echo "usage: ksh adas-capture.sh [scan|log [초] [파일]]"; exit 2;;
esac
