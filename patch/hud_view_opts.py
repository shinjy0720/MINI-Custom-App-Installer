#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 차 메뉴 "HUD 효과"의 세 줄을 우리 화면에 맞게 — 켜고 끄면 5초 안에 적용(재부팅·재연결 없음). hud_offnavi 다음.

  현재 턴 방향 안내   파일 hud_turn_off  (있으면 끔): 그림 칸의 턴 그림(화살표·출발·도착)을 안 그림. 거리 글자·차선은 그대로.
  ETA 보기            파일 hud_eta_off   (있으면 끔): 다음 턴·도착시간·남은거리를 어디에도 안 보임
                      (길 이름 줄, 캔버스 칸, 차선 칸 정보 줄). 업스트림/hud_eta 의 hud_eta_off 와 같은 파일.
  차선 안내           파일 hud_lanes_off (있으면 끔): 차선을 안 그림(그림 칸 아래, 차선 칸 9/10 모두). 턴 그림은 큰 크기로.

ETA 자리: 차선 칸(9/10)을 쓰면 차선이 없을 때 그 칸 정보 줄(다음 턴 + 도착시간 + 남은거리)에, 2번 칸은 길 이름만.
차선이 차선 칸에 있을 때, 또는 차선 칸을 안 쓰면 2번 칸에(턴까지 1 km 넘게 남았을 때).

예전 메뉴 줄(진행 방향으로 채우기 hud_fill, 다음 턴 미리보기 hud_next, 큰 차선 화살표 hud_lanes_large)의 파일은 그대로 읽히지만
메뉴에서는 빠진다(hud_menu_opts 가 그 줄을 위 파일로 바꿈).

방법: showRound 에서 화면에 쓸 안내 사본(g_viewGuide)의 값만 비운다 — 다른 그리기 코드는 그대로.
offOptRead(5초마다)에서 파일을 읽고, 바뀌면 redrawSoon.

사용법: python3 hud_view_opts.py <src_dir>
"""
import os
import sys


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_view_opts] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_view_opts.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    if "g_viewGuide" in t:
        print("[hud_view_opts] 이미 적용됨")
        return
    t = repl(t, "void composeStreet(Guide &g) {",
             "bool g_turnOff, g_etaOff, g_lanesOff;  // MINI: hud_view_opts — 메뉴 HUD 효과(5초 안에 적용)\n"
             "void composeStreet(Guide &g) {\n"
             "  bool etaInStrip = g_strip && !g_stripInfoOff && !(g.nl && !g_lanesOff);  // MINI: hud_view_opts — 차선 칸 정보 줄이 대신 보임", "composeStreet")
    # 길 이름 줄 앞의 다음 턴(hud_next)도 ETA 보기를 따른다(남은거리+도착시간은 g_etaOn 으로 이미 따름)
    # 차선 칸 정보 줄이 보일 때(다음 턴이 거기 있음)는 길 이름 앞의 다음 턴도 빼서 겹치지 않게(실차 12/10: "→ 50m 교차로" 중복)
    t = repl(t, "  if (!g_zoned && g_nextOn && g.hasNext) {",
             "  if (!g_zoned && g_nextOn && !g_etaOff && !etaInStrip && g.hasNext) {", "composeStreet next")
    # 차선 칸(9/10)을 쓰고 지금 차선이 거기 없으면 남은거리·도착시간은 차선 칸 정보 줄에(우리 자리) — 2번 칸은 길 이름만.
    # 차선이 차선 칸을 쓰는 동안(차선 안내 켬 + 차선 있음)에는 예전처럼 2번 칸에.
    t = repl(t, "  if (!g_zoned && g_etaOn && (g.remS[0] || g.etaS[0]) && (g.dist >= g_etaNear || !g.road[0])) {",
             "  if (!g_zoned && g_etaOn && !etaInStrip && (g.remS[0] || g.etaS[0]) && (g.dist >= g_etaNear || !g.road[0])) {",
             "composeStreet eta")
    t = repl(t, "  bool artOn = !g_adasOnly && !oemM",
             "  if (g_turnOff)  // MINI: hud_view_opts — 현재 턴 방향 안내 끔: 턴 그림 없이(차선·카메라는 그대로)\n"
             "    s.n = 0;\n"
             "  bool artOn = !g_turnOff && !g_adasOnly && !oemM", "artOn")
    t = repl(t, "Guide g_oemGuide;  // MINI: hud_adas_oem — 순정식 글자를 넣은 안내 사본\n",
             "Guide g_oemGuide;  // MINI: hud_adas_oem — 순정식 글자를 넣은 안내 사본\n"
             "Guide g_viewGuide;  // MINI: hud_view_opts — ETA·차선을 끈 안내 사본\n", "g_oemGuide")
    t = repl(t, "  const Guide &g = *gp;\n  char dn[9], du[8];\n  splitDist(g, dn, du);",
             "  if (g_etaOff || g_lanesOff) {  // MINI: hud_view_opts — 화면에 쓸 사본에서 값만 비움\n"
             "    if (gp != &g_viewGuide) {\n"
             "      g_viewGuide = *gp;\n"
             "      gp = &g_viewGuide;\n"
             "    }\n"
             "    if (g_etaOff) {\n"
             "      g_viewGuide.remS[0] = g_viewGuide.etaS[0] = 0;\n"
             "      g_viewGuide.hasNext = false;\n"
             "    }\n"
             "    if (g_lanesOff)\n"
             "      g_viewGuide.nl = 0;\n"
             "  }\n"
             "  const Guide &g = *gp;\n  char dn[9], du[8];\n  splitDist(g, dn, du);", "showRound")
    t = repl(t, "void offOptRead() {\n",
             "void viewOptRead() {  // MINI: hud_view_opts\n"
             "  bool tu = readSwitch(\"hud_turn_off\", 0, 0), et = readSwitch(\"hud_eta_off\", 0, 0), la = readSwitch(\"hud_lanes_off\", 0, 0);\n"
             "  static bool said;\n"
             "  if (said && tu == g_turnOff && et == g_etaOff && la == g_lanesOff)\n"
             "    return;\n"
             "  bool redo = said;\n"
             "  said = true;\n"
             "  g_turnOff = tu;\n"
             "  g_etaOff = et;\n"
             "  g_lanesOff = la;\n"
             "  g_etaOn = !et;\n"
             "  if (g_log) {\n"
             "    char m[160];\n"
             "    snprintf(m, sizeof m, \"CarPlayMenu: HUD: view: turn picture %u, next turn + arrival + remaining %u, lanes %u\", (u32)!tu,\n"
             "             (u32)!et, (u32)!la);\n"
             "    g_log(m);\n"
             "  }\n"
             "  if (redo)\n"
             "    redrawSoon();\n"
             "}\n"
             "void offOptRead() {\n"
             "  viewOptRead();\n", "offOptRead")
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_view_opts] 적용: hud_turn_off / hud_eta_off / hud_lanes_off (5초 안에)")


if __name__ == "__main__":
    main()
