#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI용 HUD 목표 레이아웃 보조 (hud_lanes_yield 다음, hud_adas 앞에 적용). 레퍼런스 사진 배치(차선 오른쪽 위, 화살표 가운데,
그 아래 거리·카메라, 표지 오른쪽 아래)를 만들 때 막히던 두 가지를 푼다.

1) 차선 자유 배치 — 업스트림은 차선이 뜨면 화살표를 박스 위쪽으로 줄여(shrinkPicture, 8/16) 그 아래 차선 줄 자리를 비운다. 차선을
hud_lanes_geom 으로 다른 곳(예: 오른쪽 위)에 옮기면 이 축소가 필요 없는데도 화살표가 반으로 작아진다.

스위치: hud_lanes_free "1" (켜면 동작). 차선이 떠도 화살표를 줄이지 않는다. 차선 위치는 hud_lanes_geom 그대로(박스 좌표).
화살표와 차선이 겹치지 않게 놓는 것은 배치값(에뮬레이터)의 몫. 세션마다(hud_lanes_geom 과 같은 곳에서) 다시 읽는다.

2) OEM 거리 글자 숨김 — 숫자 캔버스(hud_canvas)로 거리를 원하는 곳에 그려도, BMW 내비 거리 글자(hDist/hUnit, 위치 고정)가
   그대로 남아 같은 거리가 두 번 보였다. 스위치: hud_oem_dist_off "1" → 캔버스 거리(hud_canvas_dist 크기>0)가 켜져 있으면
   고정 거리 글자를 빈 글자로 보낸다. 캔버스를 끄면 고정 글자가 다시 나온다(다음 거리 변화 때).

3) 폴리곤 예산 — 숫자 글리프는 획마다 선분 + 양 끝 다이아몬드 2개라 글자 하나가 6~11개 폴리곤이다. 캔버스 4줄 + ADAS 3요소면
   아이템 상한(캔버스 <190, ADAS 200..254 = 55개)을 넘어 뒤 요소(카메라 거리, 구간단속)가 소리 없이 잘렸다.
   - hud_glyph_lite "1": 획 끝 다이아몬드를 생략(점 하나짜리 '.' ':' 는 유지). 글자당 폴리곤 약 35% 감소, 끝이 각지게 보인다.
   - g_canvasEnd: 캔버스가 쓴 마지막 아이템. hud_adas 가 여기서 이어 쓰고 190..199(split/구분선 예약)는 건너뛴다.

사용법: python3 hud_target.py <src_dir>
"""
import sys, os


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_target] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


SHAPES_DECL_OLD = "inline void addLanes(Shape &s, const Lane *lanes, u32 n, bool lht = false) {"
SHAPES_DECL_NEW = """inline bool &lanesFree() {  // MINI: hud_lanes_free — 차선이 화살표 아래가 아닌 곳에 있으면 화살표를 줄이지 않는다
  static bool f = false;
  return f;
}
inline void addLanes(Shape &s, const Lane *lanes, u32 n, bool lht = false) {"""

SHRINK_OLD = "  shrinkPicture(s);\n  const LaneGeom &G = laneGeom();"
SHRINK_NEW = "  if (!lanesFree())  // MINI: hud_lanes_free\n    shrinkPicture(s);\n  const LaneGeom &G = laneGeom();"

READ_OLD = '  bool large = readSwitch("hud_lanes_large", 0, 0);'
READ_NEW = '''  bool large = readSwitch("hud_lanes_large", 0, 0);
  lanesFree() = readSwitch("hud_lanes_free", 0, 0);  // MINI: 차선 자유 배치(화살표 축소 안 함)
  if (lanesFree() && g_log)
    g_log("CarPlayMenu: HUD: lanes placed freely: the arrow keeps its size while lanes show (switch hud_lanes_free)");'''


OEMDIST_GLOB_OLD = "bool g_lanesYield;"
OEMDIST_GLOB_NEW = """bool g_lanesYield;
bool g_oemDistOff;  // MINI: hud_oem_dist_off — 캔버스 거리가 있으면 고정 거리 글자 숨김
bool g_glyphLite;   // MINI: hud_glyph_lite — 글리프 획 끝 다이아몬드 생략(폴리곤 절약)
u16 g_canvasEnd;    // MINI: 캔버스가 쓴 다음 아이템 번호(ADAS 가 이어 씀)
inline bool oemDistHidden() {
  return g_oemDistOff && g_canvas && g_cDist[2] > 0;
}"""
OEMDIST_READ_OLD = '  g_lanesYield = readSwitch("hud_lanes_yield", 0, 0);'
OEMDIST_READ_NEW = OEMDIST_READ_OLD + '\n  g_oemDistOff = readSwitch("hud_oem_dist_off", 0, 0);\n  g_glyphLite = readSwitch("hud_glyph_lite", 0, 0);'
OEMDIST_SET = [
    ("  setText(hDist, dn);\n  setText(hUnit, du);",
     "  setText(hDist, oemDistHidden() ? \"\" : dn);  // MINI: hud_oem_dist_off\n  setText(hUnit, oemDistHidden() ? \"\" : du);"),
    ("      setText(hDist, dn);", "      setText(hDist, oemDistHidden() ? \"\" : dn);  // MINI: hud_oem_dist_off"),
    ("      setText(hUnit, du);", "      setText(hUnit, oemDistHidden() ? \"\" : du);"),
]

GLYPH_OLD = "    for (u32 e = 0; e < (np > 1 ? 2u : 1u); e++) {"
GLYPH_NEW = "    for (u32 e = 0; e < (np > 1 ? (g_glyphLite ? 0u : 2u) : 1u); e++) {  // MINI: hud_glyph_lite"
CEND_START_OLD = """void drawCanvas(u16 buf, const Guide &g) {
  if (!g_canvas)
    return;"""
CEND_START_NEW = """void drawCanvas(u16 buf, const Guide &g) {
  g_canvasEnd = (u16)(g_picPolys < 189 ? g_picPolys : 189);  // MINI: 캔버스를 안 그리면 화살표 바로 뒤부터
  if (!g_canvas)
    return;"""
CEND_END_OLD = """    drawCanvasStr(buf, item, nx, g_cNext[0], g_cNext[1], g_cNext[2]);
  }
}"""
CEND_END_NEW = """    drawCanvasStr(buf, item, nx, g_cNext[0], g_cNext[1], g_cNext[2]);
  }
  g_canvasEnd = item;  // MINI: ADAS 가 여기서 이어 씀
}"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_target.py <src_dir>")
    shp = os.path.join(sys.argv[1], "hudshapes.h")
    hud = os.path.join(sys.argv[1], "hud.h")
    for f in (shp, hud):
        if not os.path.isfile(f):
            raise SystemExit("[hud_target] 없음: " + f)
    s = open(shp, encoding="utf-8").read()
    if "lanesFree()" in s:
        print("[hud_target] 이미 적용됨 — 건너뜀")
        return
    s = repl(s, SHAPES_DECL_OLD, SHAPES_DECL_NEW, "shapes.decl")
    s = repl(s, SHRINK_OLD, SHRINK_NEW, "shapes.shrink")
    open(shp, "w", encoding="utf-8").write(s)
    h = open(hud, encoding="utf-8").read()
    h = repl(h, READ_OLD, READ_NEW, "hud.read")
    h = repl(h, OEMDIST_GLOB_OLD, OEMDIST_GLOB_NEW, "hud.oemDistGlob")
    n = h.count(OEMDIST_READ_OLD)
    if n != 2:
        raise SystemExit(f"[hud_target] 앵커 'hud.oemDistRead' {n}회 매칭(2회여야 함)")
    h = h.replace(OEMDIST_READ_OLD, OEMDIST_READ_NEW)
    for i, (o, nw) in enumerate(OEMDIST_SET):
        h = repl(h, o, nw, f"hud.oemDistSet{i}")
    h = repl(h, GLYPH_OLD, GLYPH_NEW, "hud.glyphLite")
    h = repl(h, CEND_START_OLD, CEND_START_NEW, "hud.canvasEndStart")
    h = repl(h, CEND_END_OLD, CEND_END_NEW, "hud.canvasEndEnd")
    open(hud, "w", encoding="utf-8").write(h)
    print("[hud_target] 차선 자유 배치(hud_lanes_free) + OEM 거리 숨김(hud_oem_dist_off) + 폴리곤 절약(hud_glyph_lite, g_canvasEnd) 추가 완료")


if __name__ == "__main__":
    main()
