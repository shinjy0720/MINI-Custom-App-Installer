#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
hud_next_road.py — 다음 턴 도로명을 순정 HUD 텍스트 칸(왼쪽 아래)에 쓴다. 칸 번호 탐색이 필요 없다.

MINI F54 클러스터의 순정 길안내 프레임에는 텍스트가 셋뿐이다(1 패널, 2 도로명, 3 거리, 4 단위, 5/6 그림, 0x16 막대;
car log 2026-11-13). 캔버스가 거리를 직접 그릴 때(hud_oem_dist_off) 렌더러는 순정 거리·단위 칸에 빈 글자를 보낸다.
이 패치는 그 빈 칸에 빈 글자 대신 다음 턴 도로명(rghook 의 next_maneuver_road, g.nRoad)을 보낸다.
칸 번호는 클러스터 설정에서 배운 값(hDist/hUnit)을 그대로 쓰므로 다른 차에서도 맞는다. 한글은 순정 HUD 폰트로 그려진다.

스위치(실차 /var/opt/hmi/data/rw/carplaymenu/):
  hud_next_road_oem "dist" | "unit"   다음 도로명을 순정 거리 칸 / 단위 칸에(없거나 다른 값이면 끔 — 예전처럼 빈 글자)
  hud_oem_dist_off 가 켜져 있을 때만 동작(그 칸이 비어 있을 때만 씀).
텍스트가 바뀔 때만 보냄(거리 카운트다운마다 다시 보내지 않음). 다음 턴이 없으면 빈 글자.

순서: ... hud_layout(구역분리, next_maneuver_road) ... hud_target(hud_oem_dist_off) → hud_next_road
"""
import os, sys

HELPERS = r'''// MINI: 다음 턴 도로명 → 순정 거리/단위 칸(hud_next_road_oem "dist"|"unit", hud_oem_dist_off 일 때)
char g_nextOemLast[3][96];
void setNextOem(u16 h, u32 slot, const Guide &g, bool force) {
  if (!h)
    return;
  const char *s = (g_nextOem == slot && g.hasNext) ? g.nRoad : "";
  if (!force && sameStrZ(s, g_nextOemLast[slot]))
    return;
  setText(h, s);
  copyS(g_nextOemLast[slot], sizeof g_nextOemLast[slot], s);
}
'''

DECL_OLD = "bool g_fontStroke;   // MINI: hud_font_stroke — 예전 획 숫자로 되돌림"
DECL_NEW = DECL_OLD + "\nu32 g_nextOem;       // MINI: hud_next_road_oem — 0 끔, 1 순정 거리 칸, 2 순정 단위 칸"

DEF_ANCHOR = "void drawManeuver(const Guide &g, const char *dn, const char *du, u32 level = 0) {"

FULL_OLD = """  setText(hDist, oemDistHidden() ? "" : dn);  // MINI: hud_oem_dist_off
  setText(hUnit, oemDistHidden() ? "" : du);
  callHB(kSetVisibility, hFrame, 1);"""
FULL_NEW = """  if (oemDistHidden()) {  // MINI: hud_oem_dist_off — 빈 순정 칸에 다음 도로명(hud_next_road_oem)
    setNextOem(hDist, 1, g, true);
    setNextOem(hUnit, 2, g, true);
  } else {
    setText(hDist, dn);
    setText(hUnit, du);
  }
  callHB(kSetVisibility, hFrame, 1);"""

UPD_OLD = """    if (!dSame)
      setText(hDist, oemDistHidden() ? "" : dn);  // MINI: hud_oem_dist_off
    if (!uSame)
      setText(hUnit, oemDistHidden() ? "" : du);"""
UPD_NEW = """    if (oemDistHidden()) {  // MINI: hud_oem_dist_off — 다음 도로명은 바뀔 때만(hud_next_road_oem)
      setNextOem(hDist, 1, g, false);
      setNextOem(hUnit, 2, g, false);
    } else {
      if (!dSame)
        setText(hDist, dn);
      if (!uSame)
        setText(hUnit, du);
    }"""

CLEAR_OLD = """  setText(hStreet, "");
  setText(hDist, "");
  setText(hUnit, "");
  callHB(kSetVisibility, hStreet, 0);"""
CLEAR_NEW = """  setText(hStreet, "");
  setText(hDist, "");
  setText(hUnit, "");
  g_nextOemLast[1][0] = g_nextOemLast[2][0] = 0;  // MINI: hud_next_road_oem
  callHB(kSetVisibility, hStreet, 0);"""

READ_OLD = '  g_fontStroke = readSwitch("hud_font_stroke", 0, 0);  // MINI: hud_font'
READ_NEW = READ_OLD + '''
  {  // MINI: hud_next_road_oem "dist" | "unit"
    char w[8];
    readWord("hud_next_road_oem", w, sizeof w);
    g_nextOem = (w[0] == 'd' || w[0] == '1') ? 1u : (w[0] == 'u' || w[0] == '2') ? 2u : 0u;
  }'''


def repl(s, old, new, label):
    c = s.count(old)
    if c != 1:
        raise SystemExit(f"[hud_next_road] 앵커 '{label}' {c}회 매칭(1회여야 함)")
    return s.replace(old, new)


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_next_road.py <src_dir>")
    hud = os.path.join(sys.argv[1], "hud.h")
    with open(hud, encoding="utf-8") as f:
        s = f.read()
    if "setNextOem(" in s:
        print("[hud_next_road] 이미 적용됨 — 건너뜀"); return
    if "oemDistHidden()" not in s or "nRoad" not in s:
        raise SystemExit("[hud_next_road] hud_layout·hud_target 가 먼저 적용돼야 합니다")
    s = repl(s, DECL_OLD, DECL_NEW, "선언(hud_font 옆)")
    s = repl(s, DEF_ANCHOR, HELPERS + DEF_ANCHOR, "drawManeuver 정의")
    s = repl(s, FULL_OLD, FULL_NEW, "그림 전체 텍스트")
    s = repl(s, UPD_OLD, UPD_NEW, "갱신 텍스트")
    s = repl(s, CLEAR_OLD, CLEAR_NEW, "drawClear")
    if READ_OLD not in s:
        raise SystemExit("[hud_next_road] 앵커 '스위치 읽기(hud_font 다음)' 없음 — hud_font 가 먼저 적용돼야 합니다")
    s = s.replace(READ_OLD, READ_NEW)   # 세션 시작·약 2초마다 두 곳 모두
    with open(hud, "w", encoding="utf-8") as f:
        f.write(s)
    print("[hud_next_road] 다음 도로명 → 순정 거리/단위 칸 주입 완료 — 스위치 hud_next_road_oem dist|unit")


if __name__ == "__main__":
    main()
