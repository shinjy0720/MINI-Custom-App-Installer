#!/bin/ksh
# adas-feed.sh — ADAS v2/v3 피드 업데이터 (헤드유닛 상주, QNX ksh)
#
# 역할: 실차 신호(GPS 위치/방위/속도 + KAFAS/SLI 제한속도·표지판)를 읽어 렌더러가 보는
#       스위치 파일로 써 준다. 렌더러(libCarPlayMenu-hud.so 의 drawAdas)는 이 스위치만 읽는다.
#       → QNX SDP 없이(셸만으로) v2/v3 의 "실시간 데이터" 경로를 완성하는 유일한 방법.
#
# 왜 셸인가: 새 QNX ARM 바이너리는 QNX SDP 6.5 가 있어야 빌드되는데 없음. ksh 는 유닛에 이미 있음.
#
# ★ 실차 캡쳐 전까지 비어 있는 곳은 read_gps / read_sli 둘뿐이다(아래 STUB).
#   캡쳐로 "어디서 위치/제한속도가 나오는지" 특정되면 그 두 함수 본문만 채우면 전체가 동작한다.
#   (게이지 컬렉터의 HSFZ/UDS 읽기, /dev/shmem, DSI 신호, 특정 파일 등 — 캡쳐 결과에 따라)
#
# 쓰는 스위치(/var/opt/hmi/data/rw/carplaymenu/):
#   hud_adas_gps      "lat_e5 lon_e5 heading speed_kmh"   (위치/방위/속도)
#   hud_adas_sli      "limit sign_type"                   (실시간 제한속도; 없으면 파일 삭제)
#   hud_adas_section  "active avg remain_m limit"         (구간단속 상태; v3)
#   ※ 이 파일을 안 쓰면 렌더러가 GPS + 공공데이터(구간 시점/종점·길이)로 직접 계산한다(patch/hud_adas_gpssec.py).
#     즉 KAFAS 구간 신호를 못 찾아도 read_gps 만 채우면 구간단속이 동작한다.
#
# 설치/실행: 유닛에 올려 'ksh adas-feed.sh &' 또는 systemd/슈퍼바이저로 상주. ~2Hz 루프.

DIR=/var/opt/hmi/data/rw/carplaymenu
HZ=2                     # 초당 갱신 횟수
# (구간 평균 과속 판정 여유는 렌더러 쪽에서 한다 — 여기서는 평균만 계산)

# ── 스위치 원자적 쓰기/삭제 ────────────────────────────────────────────────
put() {  # put <name> <value...>
  name=$1; shift
  printf '%s' "$*" > "$DIR/$name.tmp" 2>/dev/null && mv "$DIR/$name.tmp" "$DIR/$name" 2>/dev/null
}
del() { rm -f "$DIR/$1" 2>/dev/null; }

# ── ★ STUB 1: GPS 위치/방위/속도 ──────────────────────────────────────────
# 출력(stdout) 한 줄: "lat_e5 lon_e5 heading_deg speed_kmh"  (정수, e5 = 1e-5도)
# 값이 없으면 아무것도 출력하지 말 것(빈 줄).
# 실차 캡쳐로 소스 특정 후 채운다. 예시(게이지 컬렉터처럼 HSFZ/UDS 로 DME/측위 ECU 질의):
#   resp=$(nbtevo-pos-read ...); parse → echo "$lat_e5 $lon_e5 $head $spd"
read_gps() {
  : # TODO(capture): 실차 GPS 소스 연결. 지금은 빈 출력(렌더러는 hud_adas_gps 를 수동/데모로 받음).
}

# ── ★ STUB 2: KAFAS/SLI 실시간 제한속도 + 표지판 종류 ─────────────────────
# 출력(stdout) 한 줄: "limit sign_type"   limit=km/h, sign_type: 0 제한 1 해제 2 추월금지 …
# 제한이 특별 코드일 때(구간 시작/끝)는 sign_type 으로 구분해 read_loop 가 구간 상태를 잡는다.
# 값 없으면 빈 줄.
read_sli() {
  : # TODO(capture): KAFAS/SLI 신호 연결(제한속도 값 + 표지판 종류 신호 ID). 지금은 빈 출력.
}

# KAFAS 구간단속 신호 코드(캡쳐로 확정 전까지 가정값). read_sli 의 sign_type 으로 들어온다고 가정.
SEC_START_CODE=10   # 구간단속 시작 표지
SEC_END_CODE=11     # 구간단속 끝 표지

# ── 구간 평균속도 상태머신(v3) ────────────────────────────────────────────
# KAFAS 로 구간 시작/끝을 알 수 있으면, 그 사이를 셸이 타이밍해 평균속도를 낸다.
# 평균 = 적분(속도×dt)거리 / 경과시간. DB 없이도 속도 샘플만으로 참 평균을 계산.
# 거리는 cm 로 쌓는다: m 로 쌓으면 0.5초마다 소수점 아래가 버려져 평균이 최대 7% 낮게 나왔음(과속인데 아님으로 보임).
#   km/h × ms ÷ 36 = cm,  평균 km/h = cm × 36 ÷ ms.  100 km 구간도 32비트 셸 정수(약 21억) 안에 들어감.
sec_active=0; sec_dist_cm=0; sec_elapsed_ms=0; sec_limit=0; sec_last_ms=0
# 밀리초 시계. QNX date 는 %N(나노초)을 모를 수 있어(글자 그대로 나오거나 비어 옴) 그때는 초×1000 으로 쓴다.
now_ms() {
  n=$(date +%s%N 2>/dev/null)
  case "$n" in
    *[!0-9]*|'') echo $(( $(date +%s) * 1000 )) ;;
    *) if [ ${#n} -ge 16 ]; then echo $(( n / 1000000 )); else echo $(( $(date +%s) * 1000 )); fi ;;
  esac
}

section_update() {  # section_update <sign_type> <limit> <speed_kmh>
  st=$1; lim=$2; spd=$3
  tnow=$(now_ms)
  if [ "$sec_active" = 0 ] && [ "$st" = "$SEC_START_CODE" ]; then
    sec_active=1; sec_dist_cm=0; sec_elapsed_ms=0; sec_limit=$lim; sec_last_ms=$tnow
  elif [ "$sec_active" = 1 ]; then
    dt=$((tnow - sec_last_ms)); [ "$dt" -lt 0 ] && dt=0; [ "$dt" -gt 2000 ] && dt=500
    sec_last_ms=$tnow
    # 거리(cm) += spd(km/h) × dt(ms) ÷ 36
    sec_dist_cm=$((sec_dist_cm + spd*dt/36))
    sec_elapsed_ms=$((sec_elapsed_ms + dt))
    avg=0
    [ "$sec_elapsed_ms" -gt 0 ] && avg=$(( (sec_dist_cm*36 + sec_elapsed_ms/2) / sec_elapsed_ms ))   # cm/ms → km/h, 반올림
    put hud_adas_section "1 $avg 0 $sec_limit"
    if [ "$st" = "$SEC_END_CODE" ]; then
      sec_active=0; del hud_adas_section
    fi
  fi
}

# ── 메인 루프 ─────────────────────────────────────────────────────────────
sleep_frac() { s=$((1000/HZ)); sleep "$(printf '0.%03d' "$s" 2>/dev/null)" 2>/dev/null || sleep 1; }

trap 'del hud_adas_gps; del hud_adas_sli; del hud_adas_section; exit 0' INT TERM

while :; do
  g=$(read_gps)
  spd=0
  if [ -n "$g" ]; then
    put hud_adas_gps "$g"
    spd=$(echo "$g" | awk '{print $4+0}')
  else
    del hud_adas_gps            # 위치를 잃으면 지난 위치로 카메라를 계속 보여 주지 않게
  fi
  s=$(read_sli)
  if [ -n "$s" ]; then
    lim=$(echo "$s" | awk '{print $1+0}')
    st=$(echo "$s" | awk '{print $2+0}')
    if [ "$lim" -gt 0 ] 2>/dev/null; then put hud_adas_sli "$lim $st"; else del hud_adas_sli; fi
    section_update "$st" "$lim" "$spd"
  else
    del hud_adas_sli            # 표지 신호가 없으면 지난 제한속도를 남기지 않음
    section_update "" 0 "$spd"  # 구간 안이면 표지가 없는 동안에도 평균을 계속 쌓는다
  fi
  sleep_frac
done
