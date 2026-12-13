#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 구간단속을 GPS + 공공데이터만으로 계산한다(KAFAS 없이). hud_oem_slots 다음에 적용.

전에는 구간 시작/끝을 KAFAS 표지 신호로 알아내는 설계라(adas-feed.sh), 실제 구간단속을 지나가 신호를 캡처해야만 했다.
공공데이터(전국무인교통단속카메라표준데이터)에는 단속구간위치구분(시점/종점)과 과속단속구간길이가 있고, cameras.bin 이
그 종류(4 시작, 5 끝)와 길이(10m 단위)를 담는다. 그래서 렌더러가 GPS(hud_adas_gps "lat lon heading speed")만으로:
  - 진행 방향 앞 40m 안에 구간 시작점이 오면 구간 시작(제한 = 그 점의 제한속도, 길이 = DB 길이),
    GPS 1초 사이에 시작점을 지나쳐 버렸어도(앞 300m 안에서 다가오던 점이 뒤로 감) 시작(v1.6.40),
  - 0.5초마다 GPS 속도를 쌓아 달린 거리(cm)와 시간(ms)을 재고, 평균 = cm×36÷ms(5초 뒤부터),
  - 남은 거리 = 길이 − 달린 거리(길이를 모르면 앞쪽 가장 가까운 구간 끝점까지 직선거리, 20km 안),
  - 구간 끝점 40m 안(또는 지나침) / 길이+300m 넘게 달림 / 1시간 지나면 끝.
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
FN = """// MINI: 재생 시험(hud_adas_test) — cameras-test.bin 을 대신 읽는다(adasLoadDb 에 파일 이름)
bool g_adasTestDb;
// MINI: hud_adas_gpssec — 구간단속을 GPS + 공공데이터(시점/종점·길이)로. 상태는 0.5초에 한 번만 갱신(adasView 는 한 틱에 여러 번 불림).
bool g_gsOn;
int g_gsLimit;
u32 g_gsLen, g_gsCm, g_gsMs, g_gsLast, g_gsRemain;
u32 g_gsAppDist, g_gsAppLen, g_gsAppMs, g_gsEndDist, g_gsEndMs;  // MINI: 지나친 시작/끝점 판단(1초 GPS 사이)
int g_gsAppLimit;
u32 g_gsAppFar, g_gsRejMs;  // MINI v1.6.47: 다가오며 본 가장 먼 거리(중간 합류 거르기), 무시 로그 간격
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
    u32 step = (u32)(spd > 0 && spd < 300 ? spd : 0) * dt / 3600;  // 지난 확인 뒤 달린 m
    if (!g_gsOn) {
      // 앞 40m 안에 시작점이면 진입. 또 1초 GPS 사이에 지나쳤을 때(빠르거나 확인이 늦을 때): 300m 안에서 다가오던 시작점이
      // 이제 앞에 없고(뒤로 감), 마지막 거리가 그동안 달린 거리 + 60m 안이면 진입(MINI: 실차 대비)
      // v1.6.47(실차 12/11: 구간 중간에 합류했는데 구간단속이 뜸): 시작점은 진행 방향 선 바로 위(옆 25 m + 5%)만, 그리고 그 선을 따라
      // 80 m 넘게 앞에서부터 다가온 경우에만 진입 — 옆 합류로에서 본선 시작점 곁을 지나가면(실제로 단속 안 받음) 안 잡는다.
      g_adasLatMax = 2;
      adas_qhit_t s = adas_query_type_buf(g_adasDb, lat, lon, head, 300, 60, 60, ADAS_CAM_SEC_S);
      g_adasLatMax = 0;
      bool series = g_gsAppMs && (u32)(now - g_gsAppMs) < 15000;
      bool near = s.found && s.dist_m <= 40;
      bool passed = !near && series && !(s.found && s.dist_m < g_gsAppDist + 20) && g_gsAppDist <= step + 60;
      if ((near || passed) && !(series && g_gsAppFar >= 80)) {
        if (g_log && (!g_gsRejMs || (u32)(now - g_gsRejMs) > 30000))
          logf1("CarPlayMenu: HUD: average speed zone start nearby but not approached along the road (from %u m) - ignored (joined mid-zone?)",
                series ? g_gsAppFar : 0);
        g_gsRejMs = now ? now : 1;
        near = passed = false;
        g_gsAppMs = 0;
        g_gsAppFar = 0;
      }
      if (near || passed) {  // v1.6.47: 이 시작점의 끝점이 뒤에만 있으면(반대 방향 구간) 진입 안 함
        u32 L = near ? (u32)s.sec_len10 * 10 : g_gsAppLen;
        // v1.6.65(실차 12/13 번영로 북쪽): 자료의 길이(1000 m)보다 실제 끝이 멀었음(직선 1.6 km) → 앞 끝을 L×2+1 km 까지 찾음.
        // 전에는 L+500 이라 앞 끝을 못 찾고 반대편 끝(295 m 뒤)만 보여 진짜 구간을 '반대 방향'으로 버렸다.
        int lim = L ? (int)L * 2 + 1000 : 20000;
        adas_qhit_t fe = adas_query_type_buf(g_adasDb, lat, lon, head, lim, 70, 180, ADAS_CAM_SEC_E);
        adas_qhit_t be = adas_query_type_buf(g_adasDb, lat, lon, (head + 180) % 360, lim, 90, 180, ADAS_CAM_SEC_E);
        if (!fe.found && ((be.found && be.dist_m > 60) || L == 0)) {  // v1.6.65: 길이 0 + 앞 끝 없음도(짧은 가짜 구간)
          if (g_log)
            logf1(L == 0 && !(be.found && be.dist_m > 60)
                      ? "CarPlayMenu: HUD: average speed zone start ignored: no length and no end ahead (%u)"
                      : "CarPlayMenu: HUD: average speed zone start ignored: its end is behind (%u m) - the other direction",
                  be.found ? (u32)be.dist_m : 0);
          near = passed = false;
          g_gsAppMs = 0;
          g_gsAppFar = 0;
        }
      }
      if (near || passed) {
        g_gsOn = true;
        g_gsLimit = near ? (int)s.limit : g_gsAppLimit;
        g_gsLen = near ? (u32)s.sec_len10 * 10 : g_gsAppLen;
        g_gsCm = near ? 0 : (u32)(step > g_gsAppDist ? step - g_gsAppDist : 0) * 100;
        g_gsMs = 0;
        g_gsAppMs = 0;
        g_gsAppFar = 0;
        if (g_log)
          logf1(passed ? "CarPlayMenu: HUD: average speed zone entered (limit %u, %u m, from the camera list; start passed between fixes)"
                       : "CarPlayMenu: HUD: average speed zone entered (limit %u, %u m, from the camera list)", (u32)g_gsLimit, g_gsLen);
      } else if (s.found) {
        if (!series || (u32)s.dist_m > g_gsAppFar)  // 새로 다가오기 시작했으면 그 거리부터
          g_gsAppFar = (u32)s.dist_m;
        g_gsAppDist = (u32)s.dist_m;
        g_gsAppLimit = (int)s.limit;
        g_gsAppLen = (u32)s.sec_len10 * 10;
        g_gsAppMs = now ? now : 1;
      } else {
        g_gsAppMs = 0;
        g_gsAppFar = 0;
      }
    } else {
      if (spd > 0 && spd < 300) {
        g_gsCm += (u32)spd * dt / 36;  // km/h × ms ÷ 36 = cm
        g_gsMs += dt;
      }
      u32 trav = g_gsCm / 100;
      g_adasLatMax = 2;  // v1.6.47: 끝점도 진행 방향 선 위만
      adas_qhit_t e = adas_query_type_buf(g_adasDb, lat, lon, head, 300, 60, 60, ADAS_CAM_SEC_E);
      g_adasLatMax = 0;
      bool endPassed = g_gsEndMs && (u32)(now - g_gsEndMs) < 15000 && !(e.found && e.dist_m < g_gsEndDist + 20) && g_gsEndDist <= step + 60;
      if (e.found) {
        g_gsEndDist = (u32)e.dist_m;
        g_gsEndMs = now ? now : 1;
      } else
        g_gsEndMs = 0;
      // v1.6.65: 자료 길이보다 실제 구간이 길 때(번영로: 1000 m 인데 끝은 1.6 km) 길이로 나가지 않고 앞 1.5 km 안의 끝점까지 감
      bool lenOver = g_gsLen && trav > g_gsLen + 300;
      if (lenOver && trav < g_gsLen * 3 + 1000) {
        adas_qhit_t e2 = adas_query_type_buf(g_adasDb, lat, lon, head, 1500, 60, 90, ADAS_CAM_SEC_E);
        if (e2.found)
          lenOver = false;
      }
      if ((e.found && e.dist_m <= 40) || endPassed || lenOver || g_gsMs > 3600000u) {
        g_gsOn = false;
        g_gsEndMs = 0;
        if (g_log)
          logf1("CarPlayMenu: HUD: average speed zone left (%u m in %u s)", trav, g_gsMs / 1000);
      }
    }
    if (g_gsOn) {
      u32 trav = g_gsCm / 100;
      if (g_gsLen && trav < g_gsLen)
        g_gsRemain = g_gsLen - trav;
      else {  // 길이 모름, 또는 길이를 넘음(v1.6.65): 앞 끝점까지

        adas_qhit_t e = adas_query_type_buf(g_adasDb, lat, lon, head, 20000, 60, 90, ADAS_CAM_SEC_E);
        g_gsRemain = e.found ? (u32)e.dist_m : 0;
      }
    }
  }
  {  // MINI v1.6.65: 진단 — 20초마다 위치와 가까운 구간 시작·끝(옆 거리 제한 없이 1 km)을 로그(구간이 안 잡힐 때 원인 찾기)
    static u32 s_diagMs;
    if (g_log && (!s_diagMs || (u32)(now - s_diagMs) > 20000)) {
      s_diagMs = now ? now : 1;
      adas_qhit_t ds = adas_query_type_buf(g_adasDb, lat, lon, head, 1000, 90, 180, ADAS_CAM_SEC_S);
      adas_qhit_t de = adas_query_type_buf(g_adasDb, lat, lon, head, 1000, 90, 180, ADAS_CAM_SEC_E);
      char m[200];
      snprintf(m, sizeof m, "CarPlayMenu: HUD: zone check at %d,%d heading %d %d km/h: start ahead %d m (limit %u, %u m), end ahead %d m, in zone %d",
               lat, lon, head, spd, ds.found ? (int)ds.dist_m : -1, ds.found ? (u32)ds.limit : 0u, ds.found ? (u32)ds.sec_len10 * 10 : 0u,
               de.found ? (int)de.dist_m : -1, g_gsOn ? 1 : 0);
      g_log(m);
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

LOAD_OLD = "  if (g_adasDbLen < 0) adasLoadDb(\"cameras.bin\");       // 1회 로드(없어도 SLI/구간은 그림)"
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
    adasLoadDb(g_adasTestDb ? "cameras-test.bin" : "cameras.bin");  // 1회 로드(없어도 SLI/구간은 그림)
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
