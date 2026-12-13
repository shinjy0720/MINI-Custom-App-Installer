#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI v1.6.56: 단속 경고 중 글자 칸(2번 도로명 = "50 km/h", 3·4번 거리·단위 = "50 m")도 주황으로 (hud_cam_text).
hud_cam_icon 다음에 적용(camColour() 사용).

글자 칸 색은 기록이 없다(글자 칸은 HUD 내장 글꼴). 그림 칸과 같은 SetFillColor(0x21B)를 글자 칸 핸들에 보내 보는 시험:
- 경고(카메라·구간단속) 중 2·3·4번 칸에 0x21B: 속도를 안 넘으면 hud_cam_ok_colour(2 초록), 넘으면 hud_cam_colour(11 주황), 바뀔 때마다 → 글자를 다시 보냄(색이 다음 글자부터 먹을 수 있어서).
- 경고가 끝나면(길안내 화면·경로 끝 drawClear·경로 없는 위치 화면 offStep) 0x21B <되돌릴 색> → 글자 다시 보냄.
  다른 클라이언트가 덮은 뒤(redrawSoon)엔 색을 모름으로 두고 다음 틱에 다시 보냄.
스위치 hud_cam_text "<켜기 0/1> <되돌릴 색>": v1.6.60 부터 기본 끔(파일 없음). 실차(2026-12-13 사진)에서 글자 칸은 0x21B 를
색으로 안 받음(흰 그대로) → 쓸데없는 호출만 됨. 글자 색 방법을 찾으면(앱 '글자 칸 색 시험') "1 4" 로 켬.
글자 칸이 0x21B 를 거부하면(ErrorAck) 그냥 흰 글자 그대로라 손해 없음.

사용법: python3 hud_cam_text.py <src_dir>
"""
import os
import sys

HELPER = r'''// MINI: hud_cam_text — 단속 경고 중 글자 칸(도로명·거리·단위) 색. 스위치 hud_cam_text "<켜기> <되돌릴 색>"(기본 1 4).
// v1.6.57: 속도를 안 넘으면 초록, 넘으면 주황(adasStateColour) — 바뀔 때마다 다시 보냄
u8 g_camTextCol = 0;  // 0 = 경고 아님(기본 글자색), 0xff = 모름(다시 그리기 뒤: 다음 틱에 다시 보냄)
// 바뀌면 true(글자를 다시 보내야 함)
bool camTextColour(int om, const AdasView &v) {
  if (!om && !g_camTextCol)  // 경고 없음 + 이미 기본색: 파일도 안 읽음(매 틱)
    return false;
  u32 c[2];
  int n = readNums("hud_cam_text", c, 2);
  bool en = n >= 1 && c[0] != 0;  // v1.6.60: 기본 끔(실차 2026-12-13: 글자 칸은 0x21B 를 안 받음)
  u8 want = en && om != 0 ? adasStateColour(v, om) : 0;
  if (want == g_camTextCol)
    return false;
  u8 col = want ? want : (u8)(n >= 2 && c[1] < 32 ? c[1] : 4);
  callHB(kSetFillColor, hStreet, col);
  callHB(kSetFillColor, hDist, col);
  callHB(kSetFillColor, hUnit, col);
  g_camTextCol = want;
  return true;
}
// 경고가 아닌 화면(경로 끝, 경로 없는 위치 화면)으로 갈 때: 색을 기본으로
bool camTextOff() {
  static AdasView none;
  return camTextColour(0, none);
}
'''

ANCHOR_FN = "void drawClear() {  // the state the BMW navigation leaves the terminal in at the end of a route\n"
CLEAR_OLD = ANCHOR_FN + "  callHB(kSetVisibility, hFrame, 0);\n"
CLEAR_NEW = ANCHOR_FN + "  camTextOff();  // MINI: hud_cam_text — 경로 끝: 순정 내비 글자가 우리 색으로 남지 않게\n  callHB(kSetVisibility, hFrame, 0);\n"
SOON_OLD = "void redrawSoon() {\n  g_shown = false;\n"
SOON_NEW = "void redrawSoon() {\n  g_camTextCol = 0xff;  // MINI: hud_cam_text — 다른 클라이언트가 덮었을 수 있음: 글자 칸 색 다시\n  g_shown = false;\n"
OFF_OLD = "void offStep(const char *song) {\n  static u32 fileTick;\n"
OFF_NEW = OFF_OLD + "  if (camTextOff())  // MINI: hud_cam_text — 경로 없을 때 단속 화면이 끝나면 글자 칸 색 기본으로(글자 다시)\n    g_offRedo = true;\n"
OLD_OM = """    int om = adasOemMode(ov);
    if (om) {
      g_oemGuide = gIn;"""
NEW_OM = """    int om = adasOemMode(ov);
    if (camTextColour(om, ov)) {  // MINI: hud_cam_text — 색이 바뀌면 글자 칸 셋 다 다시 보냄
      g_lastRoad[0] = '\\x7f';
      g_lastNum[0] = '\\x7f';
      g_lastUnit[0] = '\\x7f';
    }
    if (om) {
      g_oemGuide = gIn;"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_cam_text.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    if "bool camTextColour(" in t:
        print("[hud_cam_text] 이미 적용됨")
        return
    for name, a in (("drawClear", CLEAR_OLD), ("redrawSoon", SOON_OLD), ("offStep", OFF_OLD), ("om", OLD_OM)):
        if t.count(a) != 1:
            raise SystemExit("[hud_cam_text] 앵커 %s %d회" % (name, t.count(a)))
    if "u8 adasStateColour(" not in t:
        raise SystemExit("[hud_cam_text] hud_cam_icon 먼저")
    for v in ("g_lastRoad[", "g_lastNum[", "g_lastUnit["):
        if v not in t:
            raise SystemExit("[hud_cam_text] %s 없음" % v)
    t = t.replace(CLEAR_OLD, HELPER + CLEAR_NEW)
    t = t.replace(SOON_OLD, SOON_NEW)
    t = t.replace(OFF_OLD, OFF_NEW)
    t = t.replace(OLD_OM, NEW_OM)
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_cam_text] 적용: 단속 경고 중 글자 칸 색(hud_cam_text, 기본 끔 — '1 4' 로 켬)")


if __name__ == "__main__":
    main()
