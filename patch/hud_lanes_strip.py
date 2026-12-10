#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 차선을 순정 내비처럼 그림 칸 아래의 '차선 칸'(F54: 9/10, 184x17)에 그린다. hud_next_road 다음에 적용.

배경: 업스트림은 차선을 화살표와 같은 그림 칸(5/6, MINI 120x72)에 같이 그려 화살표 자리가 좁아진다. 실차 순정 내비 사진
(MINI, 2026-12-09)에서 차선은 그림 아래의 납작한 칸에 따로 나오고, F54 셋업 기록(1번 묶음 그림 9/10 = 184x17)과 맞는다.

스위치 hud_lanes_strip:
  - 없음 = 기존대로(그림 칸에 차선)
  - "1" = 차선 칸 9/10
  - "<A> <B>" = 그 칸 쌍(10진 또는 0x)
켜면: 그림 칸에는 차선을 넣지 않고(화살표도 줄이지 않음), 그림을 새로 그릴 때마다 차선 칸의 숨은 쪽에 차선을 그리고 바꿔 보인다.
좌표는 차선 칸의 x 0..183, y 73..89(hud_strip_y, 1.6.36 — 6WB HUD 의 같은 칸이 이 좌표에서만 보였음): 그림 칸의 MINI 박스 변환(toMini/hud_box_nudge)을 거치지 않으려고 sendFill 로 보낸다.
경로 끝(drawClear)에서 두 칸을 비운다. 변수 나눗셈 없음(udiv 는 업스트림 것).
차선이 없을 때(대부분의 시간)는 같은 칸에 정보 줄 "<다음 턴 화살표> 1.4km  ⏰16:32  ⚑4.3km" 를 그린다(drawCanvasStr: hud_font
외곽선 숫자 + 시계/깃발 아이콘, 폭에 맞춰 13→9 크기). 정보가 바뀌면(stripHash) 그림을 다시 그린다. 정보 줄은
hud_strip_info 파일이 있을 때만(1.6.29부터 기본 끔: 실차에서 HUD 전체가 재시작 — 한글 다각형 수 의심). 차선 다각형은 60개까지.

사용법: python3 hud_lanes_strip.py <src_dir>
"""
import sys, os


def repl(text, old, new, label, count=1):
    n = text.count(old)
    if n != count:
        raise SystemExit(f"[hud_lanes_strip] 앵커 '{label}' {n}회 매칭({count}회여야 함)")
    return text.replace(old, new)


# 스위치 읽기: hud_lanes_free 읽는 곳 바로 뒤
READ_OLD = """  lanesFree() = readSwitch("hud_lanes_free", 0, 0);  // MINI: 차선 자유 배치(화살표 축소 안 함)"""
READ_NEW = """  lanesFree() = readSwitch("hud_lanes_free", 0, 0);  // MINI: 차선 자유 배치(화살표 축소 안 함)
  {  // MINI: hud_lanes_strip — 차선을 차선 칸(F54 9/10, 184x17)에
    g_strip = false;
    u32 sv[2];
    int sn = readNums("hud_lanes_strip", sv, 2);
    if (sn == 2 && sv[0] && sv[1] && sv[0] < 0x100 && sv[1] < 0x100 && sv[0] != sv[1]) {
      g_strip = true;
      g_stripA = (u16)sv[0];
      g_stripB = (u16)sv[1];
    } else if (sn == 1 && sv[0] == 1) {
      g_strip = true;
      g_stripA = 9;
      g_stripB = 10;
    }
    if (g_strip) {
      if (!g_stripVis || (g_stripVis != g_stripA && g_stripVis != g_stripB))
        g_stripVis = g_stripB;
      lanesFree() = true;  // 차선이 그림 칸에 없으니 화살표를 줄이지 않는다
      g_stripInfoOff = !readSwitch("hud_strip_info", 0, 0);  // 정보 줄은 hud_strip_info 가 있을 때만(1.6.29: 한글 다각형이 많아 실차 HUD 재시작 의심)
      if (g_log)
        logf1("CarPlayMenu: HUD: lanes on their own strip %u/%u (switch hud_lanes_strip)", (u32)g_stripA, (u32)g_stripB);
    }
  }"""

# 전역: hudshapes.h 의 lanesFree() 뒤(스위치 읽는 곳보다 앞이어야 함)
GLOB_OLD = """inline void addLanes(Shape &s, const Lane *lanes, u32 n, bool lht = false) {"""
GLOB_NEW = """// MINI: hud_lanes_strip — 차선 칸 쌍과 지금 보이는 쪽, 차선만 담는 모양(hud.h drawStrip)
bool g_strip;
unsigned short g_stripA, g_stripB, g_stripVis;
unsigned g_stripDrawn;  // 마지막으로 그린 정보 줄/차선의 해시
bool g_stripInfoOff;    // hud_strip_info 가 없으면 차선 없을 때 정보 줄 안 그림
// 차선 칸 안에서 그리는 y 시작. 6WB + HUD 의 같은 칸(184x17, 그림 칸 바로 아래)은 칸 자기 좌표 y 0..16 에 그리면 답만 하고 안 보이고,
// 그림 칸 아래로 이어지는 y 73..89 에 그려야 보였다(PirouetteFlip/bmw-evo-id6-carplay-advanced-6wb findings/lane-cells.md,
// 2026-12-06). MINI 9/10 도 같은 크기·배치라 기본 73. 스위치 hud_strip_y "<y>" (0 = 예전처럼 칸 자기 좌표).
int g_stripY0 = 73;
Shape g_stripShape;
inline void addLanes(Shape &s, const Lane *lanes, u32 n, bool lht = false) {"""

# drawPicture: 그림 칸에 차선을 넣지 않음 + 끝에서 차선 칸 그림
LANES_OLD = "  addLanes(s, g.lanes, g.nl, g.side == 1);  // the iPhone's lanes under the arrow, while it shows them"
LANES_NEW = """  if (!g_strip)  // MINI: hud_lanes_strip 이면 차선은 차선 칸에(drawStrip)
    addLanes(s, g.lanes, g.nl, g.side == 1);  // the iPhone's lanes under the arrow, while it shows them"""

STRIP_FN = """// MINI: hud_lanes_strip — 차선 칸 내용의 해시(차선 수 + 정보 줄 글자). 바뀌면 워커가 그림을 다시 그린다.
unsigned stripHash(const Guide &g) {
  u32 h = 2166136261u;
  for (const char *p = g.nStr; *p; p++) h = (h ^ (u8)*p) * 16777619u;
  for (const char *p = g.etaS; *p; p++) h = (h ^ (u8)*p) * 16777619u;
  for (const char *p = g.remS; *p; p++) h = (h ^ (u8)*p) * 16777619u;
  return h * 131 + (u32)g.nl * 7 + (g.hasNext ? 1u : 0u) + g.nType * 977u;
}
// MINI: hud_lanes_strip — 차선을 차선 칸(184x17)의 숨은 쪽에 그리고 바꿔 보인다. 그림을 새로 그릴 때마다 함께(차선이 바뀌면
// 그림도 다시 그려진다: 업스트림 규칙). 좌표는 차선 칸 그대로라 MINI 박스 변환을 거치지 않게 sendFill 로 보낸다.
void drawStrip(const Guide &g) {
  if (!g_strip)
    return;
  u16 old = g_stripVis, hid = old == g_stripA ? g_stripB : g_stripA;
  callH(kRemoveAll, hid);
  g_stripDrawn = stripHash(g);
  if (!g.nl && !g_stripInfoOff) {  // 차선이 없을 때: 정보 줄(다음 턴 + 도착시간 + 남은거리)
    char s[64];
    u32 k = 0;
    if (g.hasNext) {
      char a = canvasArrow(g.nType);
      if (a) { s[k++] = a; s[k++] = ' '; }
      for (const char *p = g.nStr; *p && k < 18; p++)
        if (*p != ' ') s[k++] = *p;
    }
    if (g.etaS[0]) {
      if (k) { s[k++] = ' '; s[k++] = ' '; s[k++] = ' '; }
      s[k++] = 1;
      for (const char *p = g.etaS; *p && k < 38; p++)
        if (*p != ' ') s[k++] = *p;
    }
    if (g.remS[0]) {
      if (k) { s[k++] = ' '; s[k++] = ' '; s[k++] = ' '; }
      s[k++] = 2;
      for (const char *p = g.remS; *p && k < 60; p++)
        if (*p != ' ') s[k++] = *p;
    }
    s[k] = 0;
    if (k) {
      s16 sz = 13;
      while (sz > 9 && hfStrW(s, sz) > 182)
        sz--;
      s16 w = hfStrW(s, sz), x = (s16)((184 - w) >> 1), y = (s16)(g_stripY0 + ((17 - sz) >> 1));
      if (x < 0) x = 0;
      callHB(kSetLineWidth, hid, 0);
      callHB(kSetFillColor, hid, kFill);
      u16 item = 0;
      drawCanvasStr(hid, item, s, x, y, sz);
    }
  }
  if (g.nl) {
    Shape &t = g_stripShape;
    t.n = 0;
    t.tone = 0;
    LaneGeom keep = laneGeom();
    laneGeom().top = g_stripY0 + 1;
    laneGeom().bottom = g_stripY0 + 16;
    laneGeom().left = 0;
    laneGeom().right = 184;
    laneGeom().maxW = 22;
    addLanes(t, g.lanes, g.nl, g.side == 1);
    laneGeom() = keep;
    callHB(kSetLineWidth, hid, 0);
    u32 tone = 255;
    for (u32 i = 0; i < t.n && i < 60; i++) {  // 작은 칸: 다각형 수 제한
      if (t.t[i] != tone) {
        tone = t.t[i];
        callHB(kSetFillColor, hid, toneColour(tone));
      }
      sendFill(hid, (u16)i, t.p[i], t.k[i]);
    }
  }
  switchVis(old, hid);
  callHB(kSetVisibility, hid, 1);
  callHB(kSetVisibility, old, 0);
  callH(kRemoveAll, old);
  g_stripVis = hid;
}
void drawPicture(u16 buf, const Guide &g, u32 level, bool high) {"""

DRAWEND_OLD = "  drawAdas(buf);  // MINI: ADAS 과속카메라/제한속도(hud_adas)\n}"
DRAWEND_NEW = "  drawAdas(buf);  // MINI: ADAS 과속카메라/제한속도(hud_adas)\n  drawStrip(g);  // MINI: 차선 칸(hud_lanes_strip)\n}"

CLEAR_OLD = """void drawClear() {  // the state the BMW navigation leaves the terminal in at the end of a route
  callHB(kSetVisibility, hFrame, 0);"""
CLEAR_NEW = """void drawClear() {  // the state the BMW navigation leaves the terminal in at the end of a route
  callHB(kSetVisibility, hFrame, 0);
  if (g_strip) {  // MINI: hud_lanes_strip — 차선 칸 둘 다 비움
    callH(kRemoveAll, g_stripA);
    callH(kRemoveAll, g_stripB);
  }"""


WOLD = """  if (adasHash() != g_adasDrawn)  // MINI: ADAS(제한속도/과속/카메라 거리/구간단속)가 바뀌면 그림 다시
    want = true;"""
WNEW = """  if (adasHash() != g_adasDrawn)  // MINI: ADAS(제한속도/과속/카메라 거리/구간단속)가 바뀌면 그림 다시
    want = true;
  if (g_strip && stripHash(g) != g_stripDrawn)  // MINI: 차선 칸 정보 줄(다음 턴·도착시간·남은거리)이 바뀌면 그림 다시
    want = true;"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_lanes_strip.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    if not os.path.isfile(p):
        raise SystemExit(f"[hud_lanes_strip] hud.h 없음: {p}")
    ps = os.path.join(sys.argv[1], "hudshapes.h")
    t = open(ps, encoding="utf-8").read()
    t = repl(t, GLOB_OLD, GLOB_NEW, "strip.glob")
    open(ps, "w", encoding="utf-8").write(t)
    s = open(p, encoding="utf-8").read()
    s = repl(s, READ_OLD, READ_NEW, "strip.read")
    s = repl(s, LANES_OLD, LANES_NEW, "strip.lanes")
    s = repl(s, "void drawPicture(u16 buf, const Guide &g, u32 level, bool high) {", STRIP_FN, "strip.fn")
    s = repl(s, DRAWEND_OLD, DRAWEND_NEW, "strip.drawend")
    s = repl(s, CLEAR_OLD, CLEAR_NEW, "strip.clear")
    s = repl(s, WOLD, WNEW, "strip.worker")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (hud_lanes_strip: 차선 칸 9/10)")


if __name__ == "__main__":
    main()
