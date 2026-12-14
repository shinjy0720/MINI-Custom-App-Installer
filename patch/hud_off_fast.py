#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: hud_off_fast — 경로 없을 때 단속(카메라·구간) 화면이 끝난 뒤 원래 화면이 빨리, 빈 화면 없이 돌아오게 (v1.6.69).

사용자 보고(2026-12-14): 목적지 없이 달리다 단속 안내가 끝나면 단속 화면 → 아무것도 없는 화면 → 가운데 그림 → 아래 칸 순으로
몇 초씩 걸림. 원인 셋:
  1. 단속이 끝나면 drawClear(경로 끝과 같은 정리: 틀 숨김, 그림·아래 칸·글자 다 지움) → 빈 화면. 그다음 offStep 이 글자를 다시
     쓰고 그림 칸 두 쪽을 또 지운 뒤 나침반/글자 그림을 그림.
  2. 가운데 그림(MINI 글자 그림)이 사각형 60~102개 = 계기판 호출 그만큼(하나에 50~110 ms) → hud_offart 가 글자마다 다각형
     하나(4~7개)로 바꿈(v1.6.69).
  3. 가운데 그림을 다 그린 다음에야 아래 칸.
고침:
  - 단속이 끝나면 화면은 그대로 두고 상태만 되돌림(offAdasEnd). offStep 은 그림 칸을 지우지 않고(g_offSoft) 숨은 쪽에 새 그림을
    그려 바꿈 → 단속 그림이 새 그림으로 바로 바뀜(빈 화면 없음).
  - cmpDraw 는 아래 칸(다각형 10개 안) 먼저, 가운데 그림 다음.
  - 방향이 바뀌어도 방향과 상관없는 칸(글자 그림, NOT NORMAL·BIG LOVE, 없음)은 다시 안 그림(예전엔 방향 바뀔 때마다 둘 다).
hud_offnavi·hud_offart·hud_font_px·hud_arrow_warn 다음.
사용법: python3 hud_off_fast.py <src_dir>
"""
import os
import sys


def sub(t, old, new, what):
    if t.count(old) != 1:
        raise SystemExit("hud_off_fast: 앵커 %r: %d개" % (what, t.count(old)))
    return t.replace(old, new)


CMP_OLD_HEAD = "void cmpDraw(int dir, bool lost, bool night) {\n"
CMP_NEW = """// MINI: hud_off_fast — pic/strip: 다시 그릴 칸. 아래 칸 먼저(다각형 10개 안이라 금방), 가운데 그림 다음(숨은 쪽에 그려 바꿈).
void cmpDraw(int dir, bool lost, bool night, bool pic = true, bool strip = true) {
  if (g_strip && strip) {  // 방위띠: 차선 칸(그 빌드 HUD 셀 3, y 73..89)
    u16 sh = g_stripVis, nx = sh == g_stripA ? g_stripB : g_stripA;
    callH(kRemoveAll, nx);
    callHB(kSetLineWidth, nx, 0);
    if (g_offStrip)  // MINI: hud_offstrip — 방위띠 대신 글자(방위띠 E 와 같은 자리·높이), 3 = 없음
      offStripDraw(nx, (int)g_offStrip - 1);
    else
      cmpCellDraw(nx, 3, dir, lost, night, 0, g_stripY0);
    switchVis(sh, nx);
    callHB(kSetVisibility, nx, 1);
    callHB(kSetVisibility, sh, 0);
    callH(kRemoveAll, sh);
    g_stripVis = nx;
  }
  if (!pic)
    return;
  u16 hidden = otherBuf(g_visible);
  callH(kRemoveAll, hidden);
  callHB(kSetLineWidth, hidden, 0);
  if (g_offArt)  // MINI: hud_offart — 글자 그림, kArts+1 = 없음
    offArtDraw(hidden, (int)g_offArt - 1);
  else
    cmpCellDraw(hidden, 2, dir, lost, night, 24 + g_boxDx, g_boxDy);  // HUD 그림 셀(72x72, x 24..95)
  showBuf(g_visible, hidden);
  callH(kRemoveAll, g_visible);
  g_visible = hidden;
}
"""

END_FN = """// MINI: hud_off_fast — 경로 없을 때 단속 화면이 끝나면: drawClear(틀 숨김·다 지움 → 빈 화면) 대신 상태만 되돌린다.
// 그림 칸·아래 칸은 offStep 이 숨은 쪽에 새로 그려 바꾸고(g_offSoft), 글자 칸은 offStep 이 다시 씀.
bool g_offSoft;
void offAdasEnd() {
  camTextOff();
  g_arrowWarn = 0;
  g_nextOemLast[1][0] = g_nextOemLast[2][0] = 0;
  if (g_zoned)
    clearZone();
  g_lastCanvasHash = ~0u;
  g_shown = false;
  g_fresh = true;
  g_lastType = g_lastIndex = ~0u;
  g_blinking = false;
  g_level = ~0u;
}
void offStep(const char *song) {
"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_off_fast.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    if "g_offSoft" in t:
        print("[hud_off_fast] 이미 적용됨")
        return
    # 1) cmpDraw 통째로(아래 칸 먼저, 칸별로)
    a = t.index(CMP_OLD_HEAD)
    b = t.index("void cmpClear() {\n", a)
    t = t[:a] + CMP_NEW + t[b:]
    # 2) 단속 끝: 상태만 되돌림
    t = sub(t, "void offStep(const char *song) {\n", END_FN, "offStep")
    t = sub(t, "        if (g_offAdas) {\n          drawClear();\n          g_offAdas = false;\n          g_offRedo = true;\n        }\n",
            "        if (g_offAdas) {  // MINI: hud_off_fast — 빈 화면 없이: 상태만 되돌리고 그림은 숨은 쪽에 그려 바꿈\n"
            "          offAdasEnd();\n          g_offAdas = false;\n          g_offRedo = g_offSoft = true;\n        }\n", "worker")
    t = sub(t, "  if (redo) {\n    callH(kRemoveAll, hBufA);\n    callH(kRemoveAll, hBufB);\n    if (g_strip) {\n"
               "      callH(kRemoveAll, g_stripA);\n      callH(kRemoveAll, g_stripB);\n    }\n",
            "  if (redo) {\n    if (!g_offSoft) {  // MINI: hud_off_fast — 단속 화면 뒤엔 지우지 않음(cmpDraw 가 숨은 쪽에 그려 바꿈)\n"
            "      callH(kRemoveAll, hBufA);\n      callH(kRemoveAll, hBufB);\n      if (g_strip) {\n"
            "        callH(kRemoveAll, g_stripA);\n        callH(kRemoveAll, g_stripB);\n      }\n    }\n    g_offSoft = false;\n", "redo")
    # 3) 방향과 상관없는 칸은 방향이 바뀌어도 다시 안 그림
    t = sub(t, "  if (g_cmpDir == g_cmpWant && lost == g_cmpLost && (lost || night == g_cmpNight))\n    return;\n"
               "  cmpDraw(g_cmpWant, lost, night);\n",
            "  bool all = g_cmpDir < 0;\n"
            "  if (!all && g_cmpDir == g_cmpWant && lost == g_cmpLost && (lost || night == g_cmpNight))\n    return;\n"
            "  // MINI: hud_off_fast — 방향(·GPS 끊김·밤낮)이 바뀌면 나침반·방위띠만 다시. 글자 그림·NOT NORMAL·BIG LOVE·없음은 그대로\n"
            "  bool pic = all || !g_offArt, strip = all || !g_offStrip;\n"
            "  g_cmpDir = g_cmpWant;\n  g_cmpLost = lost;\n  g_cmpNight = night;\n"
            "  if (!pic && !strip)\n    return;\n"
            "  cmpDraw(g_cmpWant, lost, night, pic, strip);\n", "redraw")
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_off_fast] 적용: 단속 화면 뒤 빈 화면 없이 바로, 아래 칸 먼저, 방향과 상관없는 칸은 그대로")


if __name__ == "__main__":
    main()
