#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 실차(2026-12-11 0시) — 차선 칸 ETA 줄이 "잘려" 보인 진짜 이유와 2번 칸, 카메라 아이콘. hud_oem_arrow 다음.

1) rghook.c: 아이폰(한국어) 0x5201 의 남은거리 글자(필드 8)는 단위 없이 "44"(단위는 필드 9: 0 km, 1 mi, 2 m, 3 yd, 4 ft),
   도착시간 글자(필드 6)는 글자가 아니라 남은 초(이진값)라 비어 있었다 → 정보 줄이 "↱850m  ⚑44" 처럼 짧고 이상했다.
   이제 남은거리에 단위를 붙이고("44km", "850m"), 도착시간 글자가 없으면 필드 5(도착 시각, 유닉스 초)로 "HH:MM" 을 만든다.
   시간대: 스위치 hud_tz "<분>"(예 540), 없으면 +9시간(KST).
2) hud.h composeStreet: 차선 칸(hud_lanes_strip)을 쓰면 2번 칸에 다음 턴을 붙이지 않는다. 남은거리·도착시간은 차선 칸 정보 줄이
   켜졌을 때(hud_strip_info)만 2번 칸에서 빼고, 꺼져 있으면(기본, v1.6.45) 예전처럼 턴 1 km 밖에서 2번 칸에.
2b) 2번 칸 글자는 계기판 글꼴이라 크기를 못 바꾼다 → 짧게: 남은거리·도착시간 "44km · 0:39"(전엔 "44km 남음 0:39 도착"),
   '/' 로 나뉜 12자 넘는 길 이름은 앞부분만("노량진 삼거리 / 장승배기역" → "노량진 삼거리").
3) hud.h 카메라 아이콘: 키홀(바깥선 → 틈 → 렌즈 원) 한 다각형은 이 HUD 에서 안 보였다(실차 사진: 아이콘 자리가 비어 있음).
   직사각형 6개(뷰파인더 + 몸통에서 렌즈 구멍을 뺀 4개 + 렌즈 점)로 그린다 — 직사각형은 눈금·막대에서 잘 보이는 것을 확인함.
4) tools/adas/adas_query.h 의 앞쪽 범위에 옆 거리 한도: 진행 방향 선에서 옆으로 40 m + 거리의 15% 넘게 떨어진 카메라는 다른 길로
   본다(실차: 50 km/h 길에서 옆 큰길의 80 km/h 카메라). hud.h 의 카메라 찾기에서만(구간단속 판단은 그대로).

사용법: python3 hud_eta_fix.py <src_dir>
"""
import os
import sys


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_eta_fix] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


RG_FN = r'''
/* MINI: hud_eta_fix — 남은거리 글자에 단위(필드 9), 도착시간 글자가 없으면 도착 시각(필드 5, 유닉스 초)으로 "HH:MM" */
static void rg_rem_str(char *o, unsigned cap) {
  static const char *const un[5] = {"km", "mi", "m", "yd", "ft"};
  int letter = 0;
  for (const char *p = st.rem_s; *p; p++)
    if ((*p >= 'a' && *p <= 'z') || (*p >= 'A' && *p <= 'Z') || (unsigned char)*p >= 0x80)
      letter = 1;
  if (!st.rem_s[0] || letter || st.rem_units > 4)
    snprintf(o, cap, "%s", st.rem_s);
  else
    snprintf(o, cap, "%s%s", st.rem_s, un[st.rem_units]);
}
static void rg_eta_str(char *o, unsigned cap) {
  if (st.eta_s[0] || st.eta < 1500000000u) {
    snprintf(o, cap, "%s", st.eta_s);
    return;
  }
  int off = 540; /* 분: KST */
  char b[16];
  int n = rg_file_read("/var/opt/hmi/data/rw/carplaymenu/hud_tz", b, sizeof b);
  if (n > 0) {
    int sg = 1, v = 0, k = 0, any = 0;
    if (b[0] == '-') sg = -1, k = 1;
    else if (b[0] == '+') k = 1;
    for (; k < n && b[k] >= '0' && b[k] <= '9'; k++) v = v * 10 + (b[k] - '0'), any = 1;
    if (any && v <= 14 * 60) off = sg * v;
  }
  long long t = (long long)st.eta + (long long)off * 60;
  unsigned day = (unsigned)(t % 86400);
  snprintf(o, cap, "%u:%02u", day / 3600, (day / 60) % 60);
}
static void publish(void) {'''

ICON_FN = r'''// MINI: hud_eta_fix — 카메라 아이콘을 직사각형으로(키홀 다각형은 이 HUD 에서 안 보였다). 폭 w, 높이 약 w*3/4.
void adasCamRects(u16 buf, u16 &item, s16 x, s16 y, s16 w) {
  s16 h = (s16)(w * 3 / 4), bt = (s16)(y + h / 5);            // 몸통 위
  s16 lx0 = (s16)(x + w * 7 / 20), lx1 = (s16)(x + w * 13 / 20);  // 렌즈 구멍
  s16 ly0 = (s16)(bt + (h - h / 5) * 3 / 10), ly1 = (s16)(bt + (h - h / 5) * 7 / 10);
  s16 bb = (s16)(y + h);
  adasRect(buf, item, (s16)(x + w / 6), y, (s16)(x + w / 2), bt);   // 뷰파인더
  adasRect(buf, item, x, bt, (s16)(x + w), ly0);                    // 몸통 위
  adasRect(buf, item, x, ly1, (s16)(x + w), bb);                    // 몸통 아래
  adasRect(buf, item, x, ly0, lx0, ly1);                            // 왼쪽
  adasRect(buf, item, lx1, ly0, (s16)(x + w), ly1);                 // 오른쪽
  s16 cx = (s16)((lx0 + lx1) / 2), cy = (s16)((ly0 + ly1) / 2), r = (s16)((lx1 - lx0) / 5 + 1);
  adasRect(buf, item, (s16)(cx - r), (s16)(cy - r), (s16)(cx + r), (s16)(cy + r));  // 렌즈 점
}
'''


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_eta_fix.py <src_dir>")
    src = sys.argv[1]
    # 1) rghook.c
    p = os.path.join(src, "rghook.c")
    t = open(p, encoding="utf-8").read()
    if "rg_rem_str" not in t:
        t = repl(t, "\nstatic void publish(void) {", RG_FN, "rg publish")
        t = repl(t, "  char ds[32];\n  if (st.has_cur)\n    cur = cur_view(&dist, ds, sizeof ds);",
                 "  char ds[32], rs[40], es[24];\n  rg_rem_str(rs, sizeof rs);\n  rg_eta_str(es, sizeof es);\n"
                 "  if (st.has_cur)\n    cur = cur_view(&dist, ds, sizeof ds);", "rg vars")
        t = repl(t, "st.route_state, st.maneuver_state, dist, st.dist_units, ds, st.rem, st.rem_s, st.road, st.dest, st.src, st.eta,\n               st.eta_s);",
                 "st.route_state, st.maneuver_state, dist, st.dist_units, ds, st.rem, rs, st.road, st.dest, st.src, st.eta,\n               es);",
                 "rg args")
        open(p, "w", encoding="utf-8").write(t)
    # 2..4) hud.h
    p = os.path.join(src, "hud.h")
    t = open(p, encoding="utf-8").read()
    if "adasCamRects" in t:
        print("[hud_eta_fix] 이미 적용됨")
        return
    # v1.6.45(실차 12/11 0시 반): 차선 칸 정보 줄(글자 다각형 30여 개)을 그리면 HUD 가 꺼졌다 켜졌다(레지스트리에서 HUDTerminal 이
    # 사라짐, 1.6.29 와 같은 증상) → 정보 줄은 기본 끔(hud_strip_info 없음). 그때 남은거리·도착시간은 예전처럼 2번 칸(턴 1 km 밖).
    # 다음 턴("← 850m")은 차선 칸을 쓰면 2번 칸에 안 붙임(실차 요청).
    t = repl(t, "  bool etaInStrip = g_strip && !g_stripInfoOff && !(g.nl && !g_lanesOff);  // MINI: hud_view_opts — 차선 칸 정보 줄이 대신 보임",
             "  bool etaInStrip = g_strip && !g_stripInfoOff;  // MINI: hud_eta_fix — 정보 줄이 켜졌을 때만 2번 칸에서 뺌\n"
             "  {  // MINI: hud_eta_fix — 2번 칸 글자 크기는 계기판 것이라 못 바꿈: '/' 로 나뉜 긴 길 이름(12자 넘음)은 앞부분만\n"
             "    u32 cp[80], n = utf8Dec(g.road, cp, 80);\n"
             "    if (n > 12)\n"
             "      for (u32 i = 1; i + 2 < n; i++)\n"
             "        if (cp[i] == ' ' && cp[i + 1] == '/' && cp[i + 2] == ' ') {\n"
             "          utf8Enc(cp, i, g.road, sizeof g.road);\n"
             "          break;\n"
             "        }\n"
             "  }", "etaInStrip")
    # 남은거리·도착시간을 짧게: "44km 남음 0:39 도착" → "44km · 0:39"
    t = repl(t, "    u32 o[64], k = etaLine(g, o, 64, true);  // \"6.9km 남음 11:25 도착\"\n",
             "    u32 o[64], k = etaLine(g, o, 64, false);  // MINI: hud_eta_fix — 짧게 \"44km · 0:39\"\n"
             "    for (u32 q = 0; q < k; q++)\n      if (o[q] == '/')\n        o[q] = 0xB7;\n", "eta short")
    t = repl(t, "  if (!g_zoned && g_nextOn && !g_etaOff && !etaInStrip && g.hasNext) {",
             "  if (!g_zoned && g_nextOn && !g_etaOff && !g_strip && g.hasNext) {  // MINI: hud_eta_fix — 차선 칸을 쓰면 다음 턴 안 붙임", "next prefix")
    t = repl(t, "void adasIcon(u16 buf, u16 &item, const u8 *g, s16 ox, s16 oy, s16 size) {",
             ICON_FN + "void adasIcon(u16 buf, u16 &item, const u8 *g, s16 ox, s16 oy, s16 size) {", "icon fn")
    t = repl(t, "      adasIcon(buf, item, kIcoCam, 97, 3, 18);", "      adasCamRects(buf, item, 97, 3, 22);", "small icon")
    t = repl(t, "    adasIcon(buf, item, kIcoCam, 37, 18, 40);  // 폭 110*40/90 ≈ 49, 높이 ≈ 39",
             "    adasCamRects(buf, item, 36, 16, 48);  // MINI: hud_eta_fix — 직사각형 카메라(폭 48, 높이 36)", "big icon")
    t = repl(t, "h = adas_query_buf(g_adasDb, (int32_t)gp[0], (int32_t)gp[1], (int)gp[2], curSpeed >= 80 ? 1200 : 700, 60, 90);",
             "g_adasLatMax = 1;  // MINI: hud_eta_fix — 옆으로 먼 카메라(다른 길) 빼기\n"
             "    h = adas_query_buf(g_adasDb, (int32_t)gp[0], (int32_t)gp[1], (int)gp[2], curSpeed >= 80 ? 1200 : 700, 60, 90);\n"
             "    g_adasLatMax = 0;", "query")
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_eta_fix] 적용: 남은거리 단위·도착시간, 2번 칸 길 이름만, 직사각형 카메라, 옆길 카메라 빼기")


if __name__ == "__main__":
    main()
