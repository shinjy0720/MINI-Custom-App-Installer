#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 실험 스위치를 재시작 없이 2초 안에 반영한다. hud_calib 다음.

실차(2026-12-10, v1.6.33): 앱 '실험 칸' 에서 차선 칸 / 거리 바 / 정보 줄을 켜도 아무 변화가 없었다. hud_lanes_strip,
hud_bar, hud_lanes_free, hud_adas_oem, hud_dist_round_off, hud_gps_log 는 readStreetSwitches(플러그인 시작 때 한 번)에서만
읽혔다. 여기서는 워커가 2초마다 부르는 reReadCanvas 에서 다시 읽고, 바뀌면 그림을 다시 그린다(worker 의 chg).
차선 칸을 끄면 두 칸을 비우고, 거리 바를 끄면 숨긴다.

사용법: python3 hud_live_switches.py <src_dir>
"""
import sys, os


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_live_switches] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


ANCHOR = "void reReadCanvas() {  // MINI: 캔버스/nudge/zoned 스위치만 다시 읽음(워커가 주기적으로 호출 → 드래그 적용 즉시 반영)"
FN = """// MINI: hud_live_switches — 실험 스위치 다시 읽기(재시작 없이). 바뀌면 true.
volatile bool g_liveChg;
void reReadLive() {
  bool oStrip = g_strip, oBar = g_barOn, oFree = lanesFree(), oOem = g_adasOem, oInfo = g_stripInfoOff;
  u16 oA = g_stripA, oB = g_stripB, oBarH = g_barH;
  u32 bv[1];
  lanesFree() = readSwitch("hud_lanes_free", 0, 0);
  g_barOn = readSwitch("hud_bar", 0, 0);
  g_barH = (g_barOn && readNums("hud_bar", bv, 1) == 1 && bv[0] >= 2 && bv[0] < 0x100) ? (u16)bv[0] : 0;
  g_adasOem = readSwitch("hud_adas_oem", 0, 0);
  g_distRoundOff = readSwitch("hud_dist_round_off", 0, 0);
  g_gpsLog = readSwitch("hud_gps_log", 0, 0);
  bool st = false;
  u16 a = 0, b = 0;
  u32 sv[2];
  int sn = readNums("hud_lanes_strip", sv, 2);
  if (sn == 2 && sv[0] && sv[1] && sv[0] < 0x100 && sv[1] < 0x100 && sv[0] != sv[1]) {
    st = true;
    a = (u16)sv[0];
    b = (u16)sv[1];
  } else if (sn == 1 && sv[0] == 1) {
    st = true;
    a = 9;
    b = 10;
  }
  if (oStrip && (!st || a != oA || b != oB)) {  // 꺼지거나 칸이 바뀌면 예전 칸을 비움
    callH(kRemoveAll, oA);
    callH(kRemoveAll, oB);
  }
  g_strip = st;
  if (st) {
    g_stripA = a;
    g_stripB = b;
    if (!g_stripVis || (g_stripVis != a && g_stripVis != b))
      g_stripVis = b;
    lanesFree() = true;
    g_stripInfoOff = !readSwitch("hud_strip_info", 0, 0);
  }
  if (oBar && !g_barOn)  // 거리 바를 끄면 숨김
    callHB(kSetVisibility, oBarH ? oBarH : hBar ? hBar : 0x16, 0);
  if (oStrip != g_strip || oA != g_stripA || oB != g_stripB || oBar != g_barOn || oBarH != g_barH || oFree != lanesFree() ||
      oOem != g_adasOem || oInfo != g_stripInfoOff) {
    g_liveChg = true;
    if (g_log)
      logf1("CarPlayMenu: HUD: switches re-read: lanes strip %u, bar %u, lanes free %u (applied without a restart)",
            (u32)g_strip, (u32)g_barOn, (u32)lanesFree());
  }
}
""" + ANCHOR
CALL_OLD = ANCHOR + "\n  g_zoned = readSwitch(\"hud_zoned\", 0, 0);"
CALL_NEW = ANCHOR + "\n  reReadLive();  // MINI: hud_live_switches\n  g_zoned = readSwitch(\"hud_zoned\", 0, 0);"

CHG_OLD = "        bool chg = pc != g_canvas || pz != g_zoned || pbx != g_boxDx || pby != g_boxDy;"
CHG_NEW = """        bool chg = pc != g_canvas || pz != g_zoned || pbx != g_boxDx || pby != g_boxDy || g_liveChg;  // MINI: + hud_live_switches
        g_liveChg = false;"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_live_switches.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    s = open(p, encoding="utf-8").read()
    s = repl(s, CALL_OLD, CALL_NEW, "live.call")
    s = repl(s, ANCHOR, FN, "live.fn")
    s = repl(s, CHG_OLD, CHG_NEW, "live.chg")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (hud_live_switches: 실험 스위치 즉시 반영)")


if __name__ == "__main__":
    main()
