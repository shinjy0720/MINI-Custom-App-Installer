#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI용 HUD 차선 겹침 회피 (hud_canvas → hud_divider 다음에 적용).

차선 안내가 떠 있는 동안(그 틱에 g.nl>0), 차선 스트립과 세로로 겹치는 캔버스 요소(거리/ETA/남은거리/다음거리/구분선)를
잠시 숨기고, 차선이 사라지면 자동으로 되살린다. 매 틱 다시 그리므로 전환이 자연스럽다.

스위치: hud_lanes_yield "1" (켜면 동작). 없음=끔. 판정은 Y 밴드 교차(차선은 보통 가로 전체를 쓰므로 x 무시).
차선 스트립은 박스 좌표(hud_lanes_geom), 캔버스는 평면 좌표 → 차선 top/bottom 을 wideOne 과 같은 식(18+(y-20)*5/4)으로
평면 Y 로 바꿔 비교. 6WB 평면에서만 동작.

사용법: python3 hud_lanes_yield.py <src_dir>
"""
import sys, os


def repl(text, old, new, label, count=1):
    n = text.count(old)
    if n != count:
        raise SystemExit(f"[hud_lanes_yield] 앵커 '{label}' {n}회 매칭({count}회여야 함)")
    return text.replace(old, new, count)


GLOBALS_OLD = "s16 g_boxDx, g_boxDy;"
GLOBALS_NEW = """s16 g_boxDx, g_boxDy;
// MINI: 차선 겹침 회피 — hud_lanes_yield. g_laneN = 이번 틱 차선 개수(drawPicture 가 설정)
bool g_lanesYield;
u32 g_laneN;"""

HELPER_ANCHOR = "void drawCanvas(u16 buf, const Guide &g) {"
HELPER_NEW = """// MINI: 박스 Y → 평면 Y (wideOne 과 동일: 18 + (y-20)*5/4). 차선(박스좌표)을 캔버스(평면좌표)와 같은 공간에서 비교하려고.
int planeYbox(int by) {
  int y = 18 + (((by) - 20) * 5 >> 2);
  return y < 0 ? 0 : y > kWideH ? kWideH : y;
}
// 이번 틱에 차선이 떠 있고(hud_lanes_yield 켜짐·6WB), [y, y+h] 평면 밴드가 차선 스트립 평면 밴드와 겹치면 true → 그 요소는 숨긴다.
bool laneHidesY(s16 y, s16 h) {
  if (!g_lanesYield || g_laneN == 0 || !g_6wb)
    return false;
  int lt = planeYbox(laneGeom().top), lb = planeYbox(laneGeom().bottom);
  return (int)y < lb && (int)(y + h) > lt;
}
void drawCanvas(u16 buf, const Guide &g) {"""

# g.nl 을 전역에 저장(drawDivider 는 g 가 없으므로 전역으로 넘긴다). drawCanvas/드로우디바이더 호출 직전.
SETN_OLD = "  drawCanvas(buf, g);  // MINI: 캔버스 숫자(hud_canvas)"
SETN_NEW = "  g_laneN = (u32)g.nl;  // MINI: 차선 겹침 회피용(hud_lanes_yield)\n  drawCanvas(buf, g);  // MINI: 캔버스 숫자(hud_canvas)"

# 캔버스 4요소 게이팅
DIST_OLD = "  if (g_cDist[2] > 0) {"
DIST_NEW = "  if (g_cDist[2] > 0 && !laneHidesY(g_cDist[1], g_cDist[2])) {"
ETA_OLD = "  if (g_cEta[2] > 0 && g.etaS[0]) {"
ETA_NEW = "  if (g_cEta[2] > 0 && g.etaS[0] && !laneHidesY(g_cEta[1], g_cEta[2])) {"
REM_OLD = "  if (g_cRem[2] > 0 && g.remS[0]) {"
REM_NEW = "  if (g_cRem[2] > 0 && g.remS[0] && !laneHidesY(g_cRem[1], g_cRem[2])) {"
NEXT_OLD = "  if (g_cNext[2] > 0 && g.hasNext) {"
NEXT_NEW = "  if (g_cNext[2] > 0 && g.hasNext && !laneHidesY(g_cNext[1], g_cNext[2])) {"

# 구분선 게이팅(두께 가드 뒤)
DIV_OLD = """  if (th <= 0 || x1 <= x0 || x1 > 1000 || y > 1000)
    return;"""
DIV_NEW = """  if (th <= 0 || x1 <= x0 || x1 > 1000 || y > 1000)
    return;
  if (laneHidesY(y, th))  // MINI: 차선 겹침 회피(hud_lanes_yield)
    return;"""

# 스위치 읽기(g_canvas 읽는 두 곳 뒤에 모두)
READ_OLD = '  g_canvas = readSwitch("hud_canvas", 0, 0);'
READ_NEW = '  g_canvas = readSwitch("hud_canvas", 0, 0);\n  g_lanesYield = readSwitch("hud_lanes_yield", 0, 0);'


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_lanes_yield.py <src_dir>")
    hud = os.path.join(sys.argv[1], "hud.h")
    if not os.path.isfile(hud):
        raise SystemExit("[hud_lanes_yield] hud.h 없음: " + hud)
    s = open(hud, encoding="utf-8").read()
    s = repl(s, GLOBALS_OLD, GLOBALS_NEW, "globals")
    s = repl(s, HELPER_ANCHOR, HELPER_NEW, "helper")
    s = repl(s, SETN_OLD, SETN_NEW, "setN")
    s = repl(s, DIST_OLD, DIST_NEW, "dist")
    s = repl(s, ETA_OLD, ETA_NEW, "eta")
    s = repl(s, REM_OLD, REM_NEW, "rem")
    s = repl(s, NEXT_OLD, NEXT_NEW, "next")
    s = repl(s, DIV_OLD, DIV_NEW, "divider")
    s = repl(s, READ_OLD, READ_NEW, "read", count=2)
    open(hud, "w", encoding="utf-8").write(s)
    print("[hud_lanes_yield] hud.h 에 차선 겹침 회피(hud_lanes_yield) 추가 완료")


if __name__ == "__main__":
    main()
