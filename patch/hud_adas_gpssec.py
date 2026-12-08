#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 구간단속을 GPS + 공공데이터만으로 계산한다(KAFAS 없이). hud_oem_slots 다음에 적용.

전에는 구간 시작/끝을 KAFAS 표지 신호로 알아내는 설계라(adas-feed.sh), 실제 구간단속을 지나가 신호를 캡처해야만 했다.
공공데이터(전국무인교통단속카메라표준데이터)에는 단속구간위치구분(시점/종점)과 과속단속구간길이가 있고, cameras.bin 이
그 종류(4 시작, 5 끝)와 길이(10m 단위)를 담는다. 그래서 렌더러가 GPS(hud_adas_gps "lat lon heading speed")만으로:
  - 진행 방향 앞 40m 안에 구간 시작점이 오면 구간 시작(제한 = 그 점의 제한속도, 길이 = DB 길이),
  - 0.5초마다 GPS 속도를 쌓아 달린 거리(cm)와 시간(ms)을 재고, 평균 = cm×36÷ms(5초 뒤부터),
  - 남은 거리 = 길이 − 달린 거리(길이를 모르면 앞쪽 가장 가까운 구간 끝점까지 직선거리, 20km 안),
  - 구간 끝점 40m 안 / 길이+300m 넘게 달림 / 1시간 지나면 끝.
피드(adas-feed.sh)가 hud_adas_section 을 써 주면 그 값이 우선(예전 동작). 나눗셈은 상수이거나 adas_divu(shift).
재생 시험용: hud_adas_test 파일이 있으면 cameras.bin 대신 cameras-test.bin(데모 DB)을 쓴다(켜고 끌 때 다시 읽음, 진짜 DB 는 안 건드림).

사용법: python3 hud_adas_gpssec.py <src_dir>
"""
import sys, os


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_adas_gpssec] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


FN_ANCHOR = "bool adasView(AdasView &v) {"
FN = """// MINI: 재생 시험(hud_adas_test) — cameras-test.bin 을 대신 읽는다
bool g_adasTestDb;
static void adasLoadTestDb() {
  g_adasDbLen = 0;
  int fd = open(HUD_SWITCHES "cameras-test.bin", 0);
  if (fd < 0) return;
  int total = 0;
  for (;;) {
    long n = read(fd, g_adasDb + total, (long)(ADAS_DB_MAX - total));
    if (n <= 0) break;
    total += (int)n;
    if (total >= ADAS_DB_MAX) break;
  }
  close(fd);
  if (total >= 64 && adas_rd32(g_adasDb) == 0x42444341u) g_adasDbLen = total;
}
// MINI: hud_adas_gpssec — 구간단속을 GPS + 공공데이터(시점/종점·길이)로. 상태는 0.5초에 한 번만 갱신(adasView 는 한 틱에 여러 번 불림).
bool g_gsOn;
int g_gsLimit;
u32 g_gsLen, g_gsCm, g_gsMs, g_gsLast, g_gsRemain;
void gpsSection(AdasView &v, const u32 *gp, int ng) {
  if (g_adasDbLen <= 0 || ng < 4)
    return;
  int lat = (int)gp[0], lon = (int)gp[1], head = (int)gp[2], spd = (int)gp[3];
  u32 now = nowMs();
  if (!g_gsLast || (u32)(now - g_gsLast) >= 500) {
    u32 dt = g_gsLast ? (u32)(now - g_gsLast) : 0;
    if (dt > 5000)
      dt = 5000;
    g_gsLast = now ? now : 1;
    if (!g_gsOn) {
      adas_qhit_t s = adas_query_type_buf(g_adasDb, lat, lon, head, 60, 60, 60, ADAS_CAM_SEC_S);
      if (s.found && s.dist_m <= 40) {
        g_gsOn = true;
        g_gsLimit = (int)s.limit;
        g_gsLen = (u32)s.sec_len10 * 10;
        g_gsCm = g_gsMs = 0;
        if (g_log)
          logf1("CarPlayMenu: HUD: average speed zone entered (limit %u, %u m, from the camera list)", (u32)g_gsLimit, g_gsLen);
      }
    } else {
      if (spd > 0 && spd < 300) {
        g_gsCm += (u32)spd * dt / 36;  // km/h × ms ÷ 36 = cm
        g_gsMs += dt;
      }
      u32 trav = g_gsCm / 100;
      adas_qhit_t e = adas_query_type_buf(g_adasDb, lat, lon, head, 60, 60, 60, ADAS_CAM_SEC_E);
      if ((e.found && e.dist_m <= 40) || (g_gsLen && trav > g_gsLen + 300) || g_gsMs > 3600000u) {
        g_gsOn = false;
        if (g_log)
          logf1("CarPlayMenu: HUD: average speed zone left (%u m in %u s)", trav, g_gsMs / 1000);
      }
    }
    if (g_gsOn) {
      u32 trav = g_gsCm / 100;
      if (g_gsLen)
        g_gsRemain = trav < g_gsLen ? g_gsLen - trav : 0;
      else {
        adas_qhit_t e = adas_query_type_buf(g_adasDb, lat, lon, head, 20000, 60, 90, ADAS_CAM_SEC_E);
        g_gsRemain = e.found ? (u32)e.dist_m : 0;
      }
    }
  }
  if (!g_gsOn)
    return;
  v.secActive = 1;
  v.secLimit = g_gsLimit;
  v.secAvg = g_gsMs >= 5000 ? (int)adas_divu((uint64_t)g_gsCm * 36u, (uint64_t)g_gsMs) : 0;  // 평균 km/h = cm × 36 ÷ ms
  v.secRemain = adasRoundDist(g_gsRemain);
}
bool adasView(AdasView &v) {"""

LOAD_OLD = "  if (g_adasDbLen < 0) adasLoadDb();                    // 1회 로드(없어도 SLI/구간은 그림)"
LOAD_NEW = """  {  // MINI: 재생 시험(hud_adas_test) 켜고 끌 때 DB 다시 읽기 + 구간 상태 초기화
    bool t = readSwitch("hud_adas_test", 0, 0);
    if (t != g_adasTestDb) {
      g_adasTestDb = t;
      g_adasDbLen = -1;
      g_gsOn = false;
      g_gsLast = 0;
    }
  }
  if (g_adasDbLen < 0) {
    if (g_adasTestDb) adasLoadTestDb(); else adasLoadDb();  // 1회 로드(없어도 SLI/구간은 그림)
  }"""
SEC_OLD = "  v.secLimit  = nsec >= 4 ? (int)sc[3] : 0;"
SEC_NEW = """  v.secLimit  = nsec >= 4 ? (int)sc[3] : 0;
  if (nsec < 1)  // MINI: 피드가 구간 상태를 안 써 주면 GPS + 공공데이터로(hud_adas_gpssec)
    gpsSection(v, gp, ng);"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_adas_gpssec.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    s = open(p, encoding="utf-8").read()
    s = repl(s, FN_ANCHOR, FN, "gpssec.fn")
    s = repl(s, SEC_OLD, SEC_NEW, "gpssec.sec")
    s = repl(s, LOAD_OLD, LOAD_NEW, "gpssec.load")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (hud_adas_gpssec: GPS + 공공데이터 구간단속)")


if __name__ == "__main__":
    main()
