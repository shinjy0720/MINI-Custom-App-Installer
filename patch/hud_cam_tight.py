#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI v1.6.47: 단속카메라 안내를 더 좁게(hud_cam_tight). hud_strip_next 다음(src 루프 마지막)에 적용.

실차(2026-12-11): 목적지 주차장에 거의 다 왔는데도 카메라 안내가 떠 있었다. 그래서:
  1) 옆 거리 한도 20 m + 거리의 18%(adas_query.h, 예전 40 m + 15% — 먼 쪽은 거의 같고 가까운 쪽만 좁힘).
  2) 보이던 카메라가 가장 가까웠을 때보다 30 m 넘게 멀어지면(길을 벗어남·주차장으로 들어감) 그 카메라는 2분 동안 뺀다.
  3) 시속 15 km 미만(주차장·골목)에서는 새 카메라 안내를 시작하지 않는다(이미 보이던 것은 신호 대기 중에도 유지).
  4) 길안내 중 남은 거리(아이폰)가 카메라까지 거리보다 짧으면(목적지 너머 카메라) 빼고, 남은 거리 100 m 안이면 안 띄움.
또 예전 코드는 `if (DB && 좌표)` 가 첫 줄(g_adasLatMax = 1)만 감싸 질의가 늘 돌았다 — 중괄호로 묶음.

사용법: python3 hud_cam_tight.py <src_dir>
"""
import os
import sys


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_cam_tight] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


Q_OLD = """  if (g_adasDbLen > 0 && ng >= 3)
    // 실차(12/10): 2 km 앞까지 찾으니 서울 시내에선 경고가 거의 끊이지 않았다 → 시속 80 미만 700 m, 이상 1200 m(순정 내비와 비슷)
    g_adasLatMax = 1;  // MINI: hud_eta_fix — 옆으로 먼 카메라(다른 길) 빼기
    h = adas_query_buf(g_adasDb, (int32_t)gp[0], (int32_t)gp[1], (int)gp[2], curSpeed >= 80 ? 1200 : 700, 60, 90);
    g_adasLatMax = 0;
"""
Q_NEW = """  if (g_adasDbLen > 0 && ng >= 3) {
    // 실차(12/10): 2 km 앞까지 찾으니 서울 시내에선 경고가 거의 끊이지 않았다 → 시속 80 미만 700 m, 이상 1200 m(순정 내비와 비슷)
    u32 now = nowMs();
    for (int k = 0; k < g_adasSkipN; k++)  // MINI: hud_cam_tight — 뺀 카메라는 2분 뒤 다시
      if ((u32)(now - g_camSkipMs[k]) > 120000) {
        g_adasSkip[k][0] = g_adasSkip[g_adasSkipN - 1][0];
        g_adasSkip[k][1] = g_adasSkip[g_adasSkipN - 1][1];
        g_camSkipMs[k] = g_camSkipMs[g_adasSkipN - 1];
        g_adasSkipN--;
        k--;
      }
    g_adasLatMax = 1;  // MINI: hud_eta_fix/hud_cam_tight — 옆으로 먼 카메라(다른 길) 빼기(20 m + 18%)
    h = adas_query_buf(g_adasDb, (int32_t)gp[0], (int32_t)gp[1], (int)gp[2], curSpeed >= 80 ? 1200 : 700, 60, 90);
    g_adasLatMax = 0;
    if (h.found) {
      const char *why = 0;
      bool same = h.lat_e5 == g_camLat && h.lon_e5 == g_camLon;
      bool remFresh = g_remM && now - g_remMs < 3000;  // 아이폰 남은 거리(길안내 중, 3초 안에 읽은 것)
      if (same && (u32)h.dist_m < g_camMin)
        g_camMin = (u32)h.dist_m;
      if (same && (u32)h.dist_m > g_camMin + 30) {
        why = "moving away";
        if (g_adasSkipN == ADAS_SKIP_MAX) {  // 꽉 참: 가장 오래된 것(0)을 버리고 당김
          for (int j = 0; j + 1 < ADAS_SKIP_MAX; j++) {
            g_adasSkip[j][0] = g_adasSkip[j + 1][0];
            g_adasSkip[j][1] = g_adasSkip[j + 1][1];
            g_camSkipMs[j] = g_camSkipMs[j + 1];
          }
          g_adasSkipN--;
        }
        int k = g_adasSkipN++;
        g_adasSkip[k][0] = h.lat_e5;
        g_adasSkip[k][1] = h.lon_e5;
        g_camSkipMs[k] = now ? now : 1;
      } else if (!same && curSpeed >= 0 && curSpeed < 15)
        h.found = 0;  // 기어가는 중엔 새 안내 시작 안 함(매 틱이라 로그 없음)
      else if (remFresh && g_remM <= 100)
        why = "arriving";
      else if (remFresh && (u32)h.dist_m > g_remM + 30)
        why = "beyond the destination";
      if (why) {
        if (g_log && !(g_camWhyLat == h.lat_e5 && g_camWhyLon == h.lon_e5)) {  // 같은 카메라는 한 번만 로그
          char m[160];
          snprintf(m, sizeof m, "CarPlayMenu: HUD: camera %u m (limit %u) not shown: %s (closest %u m, to go %u m)", (u32)h.dist_m,
                   (u32)h.limit, why, same ? g_camMin : (u32)h.dist_m, g_remM);
          g_log(m);
          g_camWhyLat = h.lat_e5;
          g_camWhyLon = h.lon_e5;
        }
        h.found = 0;
      }
      if (h.found && !same) {
        g_camLat = h.lat_e5;
        g_camLon = h.lon_e5;
        g_camMin = (u32)h.dist_m;
      }
      if (!h.found && same)
        g_camLat = g_camLon = 0;
    } else
      g_camLat = g_camLon = 0;
  }
"""

FN_OLD = "void composeStreet(Guide &g) {\n"
FN_NEW = """// MINI: hud_cam_tight — 아이폰의 남은 거리(m, 0 = 모름)와 받은 시각: 목적지 너머 카메라 빼기
u32 g_remM, g_remMs;
u32 g_camSkipMs[4], g_camMin;
int g_camLat, g_camLon, g_camWhyLat, g_camWhyLon;
u32 remMetres(const char *s) {  // "6.9 km" / "6.9km" / "350 m" -> m
  u32 n = 0, f = 0, fd = 0;
  bool dot = false, any = false;
  for (; *s; s++) {
    if (*s >= '0' && *s <= '9') {
      any = true;
      if (dot) {
        if (fd < 1) { f = (u32)(*s - '0'); fd++; }
      } else
        n = n * 10 + (u32)(*s - '0');
    } else if (*s == '.' || *s == ',') {
      if (*s == '.') dot = true;
    } else if (*s == ' ')
      continue;
    else
      break;
  }
  if (!any)
    return 0;
  if (*s == 'k' || *s == 'K')
    return n * 1000 + f * 100;
  if (*s == 'm' || *s == 'M')
    return n ? n : 1;
  return 0;
}
void composeStreet(Guide &g) {
  g_remM = g.active ? remMetres(g.remS) : 0;  // MINI: hud_cam_tight
  g_remMs = nowMs();
"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_cam_tight.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    t = repl(t, Q_OLD, Q_NEW, "query")
    t = repl(t, FN_OLD, FN_NEW, "compose")
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_cam_tight] 적용: 카메라 옆 거리 좁힘, 멀어지는 카메라 빼기, 저속 새 안내 안 함, 목적지 너머 빼기")


if __name__ == "__main__":
    main()
