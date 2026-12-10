#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 실험 스위치를 재시작 없이 2초 안에 반영한다. hud_calib 다음(체인의 마지막).

실차(2026-12-10, v1.6.33): 앱 '실험 칸' 에서 차선 칸 / 거리 바 / 정보 줄을 켜도 아무 변화가 없었다. hud_lanes_strip,
hud_bar, hud_lanes_free, hud_adas_oem, hud_dist_round_off, hud_gps_log 는 readStreetSwitches(플러그인 시작 때 한 번)에서만
읽혔다.

이 패치는 앞 패치들이 readStreetSwitches 에 넣은 그 블록들을 잘라 한 함수 readLiveSwitches(init) 로 옮긴다. 시작 때
(readStreetSwitches)와 워커가 2초마다 부르는 reReadCanvas 가 같은 함수를 쓴다(예전 1.6.34: 같은 읽기 코드가 두 벌).
워커에서 바뀌면 그림을 다시 그린다(g_liveChg → worker 의 chg). 차선 칸을 끄거나 칸이 바뀌면 예전 두 칸을 비우고,
거리 바를 끄거나 칸이 바뀌면 예전 칸을 숨기고 g_barShown 을 내린다(다시 켤 때 SetVisibility 1 이 나가게 — 1.6.34 버그).

같은 식으로 캔버스·nudge 스위치 읽기(zoneOverride 와 reReadCanvas 에 같은 코드 두 벌)를 readCanvasSwitches 하나로 모은다.

사용법: python3 hud_live_switches.py <src_dir>
"""
import sys, os


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_live_switches] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


# ---- readStreetSwitches 에서 잘라낼 블록(앞 패치들이 넣은 그대로) ----
FREE_LINE = '  lanesFree() = readSwitch("hud_lanes_free", 0, 0);  // MINI: 차선 자유 배치(화살표 축소 안 함)\n'
BAR_BLOCK = '''  {  // MINI: hud_bar — 순정 거리 막대에 남은 비율 / hud_adas_oem — 카메라·구간단속을 순정 칸에
    u32 bv[1];
    g_barOn = readSwitch("hud_bar", 0, 0);
    g_barH = (g_barOn && readNums("hud_bar", bv, 1) == 1 && bv[0] >= 2 && bv[0] < 0x100) ? (u16)bv[0] : 0;
    g_adasOem = readSwitch("hud_adas_oem", 0, 0);
    g_distRoundOff = readSwitch("hud_dist_round_off", 0, 0);  // MINI: hud_oem_text
    g_gpsLog = readSwitch("hud_gps_log", 0, 0);  // MINI: hud_gps_log
    if (g_log && g_barOn)
      logf1("CarPlayMenu: HUD: distance bar driven (switch hud_bar, handle %u, 0 = the set-up's)", (u32)g_barH);
    if (g_log && g_adasOem)
      g_log("CarPlayMenu: HUD: cameras / average speed zones on the factory texts (switch hud_adas_oem)");
  }
'''
STRIP_BLOCK = '''  {  // MINI: hud_lanes_strip — 차선을 차선 칸(F54 9/10, 184x17)에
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
  }
  if (lanesFree() && g_log)
    g_log("CarPlayMenu: HUD: lanes placed freely: the arrow keeps its size while lanes show (switch hud_lanes_free)");
'''
CUT_OLD = FREE_LINE + BAR_BLOCK + STRIP_BLOCK
CUT_NEW = "  readLiveSwitches(true);  // MINI: hud_lanes_free / hud_bar / hud_adas_oem / hud_lanes_strip … (hud_live_switches)\n"

DECL_ANCHOR = "void readStreetSwitches() {\n"
DECL_NEW = "bool readLiveSwitches(bool init);  // MINI: hud_live_switches (정의는 아래)\n" + DECL_ANCHOR

# ---- reReadCanvas: 실험 스위치 + 캔버스 스위치 ----
CANVAS_BODY = '''  g_canvas = readSwitch("hud_canvas", 0, 0);
  g_lanesYield = readSwitch("hud_lanes_yield", 0, 0);
  g_oemDistOff = readSwitch("hud_oem_dist_off", 0, 0);
  g_glyphLite = readSwitch("hud_glyph_lite", 0, 0);
  g_fontStroke = readSwitch("hud_font_stroke", 0, 0);  // MINI: hud_font
  {  // MINI: hud_next_road_oem "dist" | "unit"
    char w[8];
    readWord("hud_next_road_oem", w, sizeof w);
    g_nextOem = (w[0] == 'd' || w[0] == '1') ? 1u : (w[0] == 'u' || w[0] == '2') ? 2u : 0u;
  }
  readPlace("hud_canvas_dist", g_cDist);
  readPlace("hud_canvas_eta", g_cEta);
  readPlace("hud_canvas_rem", g_cRem);
  readPlace("hud_canvas_next", g_cNext);
'''
RRC_HEAD = "void reReadCanvas() {  // MINI: 캔버스/nudge/zoned 스위치만 다시 읽음(워커가 주기적으로 호출 → 드래그 적용 즉시 반영)\n"
RRC_OLD = RRC_HEAD + '''  g_zoned = readSwitch("hud_zoned", 0, 0);
''' + CANVAS_BODY + '''  int dx = 0, dy = 0;
  g_boxDx = g_boxDy = 0;
  if (readSigned2("hud_box_nudge", &dx, &dy) == 2) {
    g_boxDx = (s16)dx;
    g_boxDy = (s16)dy;
  }
  u32 as_ = 0;
  g_arrowScale = (readNums("hud_arrow_scale", &as_, 1) == 1 && as_ >= 30 && as_ <= 300) ? (int)as_ : 100;
}
'''
RRC_NEW = r'''// MINI: hud_live_switches — 실험 스위치(시작 때 readStreetSwitches 와 워커의 2초 재읽기가 함께 씀). init 이 아니면 바뀐 것을
// 화면에 반영(예전 차선 칸 비우기, 예전 막대 숨기기)하고 g_liveChg 로 그림을 다시 그리게 한다. 바뀌면 true.
volatile bool g_liveChg;
bool readLiveSwitches(bool init) {
  bool oStrip = g_strip, oBar = g_barOn, oFree = lanesFree(), oOem = g_adasOem, oInfo = g_stripInfoOff;
  int oY0 = g_stripY0;
  u16 oA = g_stripA, oB = g_stripB, oBarH = g_barH;
  u32 bv[1];
  g_barOn = readSwitch("hud_bar", 0, 0);
  g_barH = (g_barOn && readNums("hud_bar", bv, 1) == 1 && bv[0] >= 2 && bv[0] < 0x100) ? (u16)bv[0] : 0;
  g_adasOem = readSwitch("hud_adas_oem", 0, 0);
  g_distRoundOff = readSwitch("hud_dist_round_off", 0, 0);  // MINI: hud_oem_text
  g_gpsLog = readSwitch("hud_gps_log", 0, 0);               // MINI: hud_gps_log
  bool st = false;
  u16 a = 0, b = 0;
  u32 sv[2];
  int sn = readNums("hud_lanes_strip", sv, 2);  // "1" = 9/10, "<A> <B>" = 그 칸 쌍
  if (sn == 2 && sv[0] && sv[1] && sv[0] < 0x100 && sv[1] < 0x100 && sv[0] != sv[1]) {
    st = true;
    a = (u16)sv[0];
    b = (u16)sv[1];
  } else if (sn == 1 && sv[0] == 1) {
    st = true;
    a = 9;
    b = 10;
  }
  if (!init && oStrip && (!st || a != oA || b != oB)) {  // 꺼지거나 칸이 바뀌면 예전 칸을 비움
    callH(kRemoveAll, oA);
    callH(kRemoveAll, oB);
  }
  g_strip = st;
  // 차선이 그림 칸에 없으면(차선 칸) 화살표를 줄이지 않는다
  lanesFree() = st || readSwitch("hud_lanes_free", 0, 0);
  if (st) {
    g_stripA = a;
    g_stripB = b;
    if (!g_stripVis || (g_stripVis != a && g_stripVis != b))
      g_stripVis = b;
    // 정보 줄은 hud_strip_info 가 있을 때만(1.6.29: 실차 HUD 재시작 의심으로 기본 끔)
    g_stripInfoOff = !readSwitch("hud_strip_info", 0, 0);
    u32 yv = 0;  // 차선 칸 안 y 시작(기본 73, 0 = 칸 자기 좌표)
    g_stripY0 = readNums("hud_strip_y", &yv, 1) == 1 && yv <= 200 ? (int)yv : 73;
  }
  if (!init && oBar && (!g_barOn || oBarH != g_barH) && g_barShown) {  // 거리 바를 끄거나 칸을 바꾸면 예전 칸을 숨김
    callHB(kSetVisibility, oBarH ? oBarH : hBar ? hBar : 0x16, 0);
    g_barShown = false;  // 다시 켜면 barUpdate 가 SetVisibility 1 부터
  }
  bool chg = oStrip != g_strip || oA != g_stripA || oB != g_stripB || oBar != g_barOn || oBarH != g_barH || oFree != lanesFree() ||
             oOem != g_adasOem || oInfo != g_stripInfoOff || oY0 != g_stripY0;
  if (g_log && (init || chg)) {
    char m[200];
    snprintf(m, sizeof m,
             "CarPlayMenu: HUD: %s: lanes strip %u (%u/%u at y %d, info %u), lanes free %u, bar %u (handle %u), cameras on factory texts %u",
             init ? "switches" : "switches re-read, applied without a restart", (u32)g_strip, (u32)g_stripA, (u32)g_stripB, g_stripY0,
             (u32)(g_strip && !g_stripInfoOff), (u32)lanesFree(), (u32)g_barOn, (u32)g_barH, (u32)g_adasOem);
    g_log(m);
  }
  if (!init && chg)
    g_liveChg = true;
  return chg;
}
// MINI: 캔버스 숫자·nudge·화살표 크기 스위치(세션 시작 때 zoneOverride 와 워커의 2초 재읽기가 함께 씀)
void readCanvasSwitches() {
''' + CANVAS_BODY + '''  int dx = 0, dy = 0;
  g_boxDx = g_boxDy = 0;
  if (readSigned2("hud_box_nudge", &dx, &dy) == 2) {
    g_boxDx = (s16)dx;
    g_boxDy = (s16)dy;
  }
  u32 as_ = 0;
  g_arrowScale = (readNums("hud_arrow_scale", &as_, 1) == 1 && as_ >= 30 && as_ <= 300) ? (int)as_ : 100;
}
''' + RRC_HEAD + '''  readLiveSwitches(false);  // MINI: hud_live_switches
  g_zoned = readSwitch("hud_zoned", 0, 0);
  readCanvasSwitches();
}
'''

ZO_OLD = CANVAS_BODY + '''  {
    int dx = 0, dy = 0;
    g_boxDx = g_boxDy = 0;
    if (readSigned2("hud_box_nudge", &dx, &dy) == 2) {
      g_boxDx = (s16)dx;
      g_boxDy = (s16)dy;
    }
  }
  if ((g_canvas || g_boxDx || g_boxDy) && g_log)'''
ZO_NEW = '''  readCanvasSwitches();  // MINI: hud_live_switches(워커의 재읽기와 같은 함수)
  if ((g_canvas || g_boxDx || g_boxDy) && g_log)'''

CHG_OLD = "        bool chg = pc != g_canvas || pz != g_zoned || pbx != g_boxDx || pby != g_boxDy;"
CHG_NEW = """        bool chg = pc != g_canvas || pz != g_zoned || pbx != g_boxDx || pby != g_boxDy || g_liveChg;  // MINI: + hud_live_switches
        g_liveChg = false;"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_live_switches.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    s = open(p, encoding="utf-8").read()
    s = repl(s, CUT_OLD, CUT_NEW, "live.cut")
    s = repl(s, DECL_ANCHOR, DECL_NEW, "live.decl")
    s = repl(s, RRC_OLD, RRC_NEW, "live.reread")
    s = repl(s, ZO_OLD, ZO_NEW, "live.zone")
    s = repl(s, CHG_OLD, CHG_NEW, "live.chg")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (hud_live_switches: 실험 스위치 즉시 반영, 스위치 읽기 한 곳으로)")


if __name__ == "__main__":
    main()
