#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI v1.6.56: 단속 경고 중 글자 칸(2번 도로명 = "50 km/h", 3·4번 거리·단위 = "50 m")도 주황으로 (hud_cam_text).
hud_cam_icon 다음에 적용(camColour() 사용).

글자 칸 색은 기록이 없다(글자 칸은 HUD 내장 글꼴). 그림 칸과 같은 SetFillColor(0x21B)를 글자 칸 핸들에 보내 보는 시험:
- 경고(카메라·구간단속) 중 2·3·4번 칸에 0x21B: 속도를 안 넘으면 hud_cam_ok_colour(2 초록), 넘으면 hud_cam_colour(11 주황), 바뀔 때마다 → 글자를 다시 보냄(색이 다음 글자부터 먹을 수 있어서).
- 경고가 끝나면 0x21B <되돌릴 색> → 글자 다시 보냄.
스위치 hud_cam_text "<켜기 0/1> <되돌릴 색>" (기본 "1 4": 켬, 끝나면 4번 = MINI 흰 글자). "0" 이면 아무것도 안 보냄.
글자 칸이 0x21B 를 거부하면(ErrorAck) 그냥 흰 글자 그대로라 손해 없음.

사용법: python3 hud_cam_text.py <src_dir>
"""
import os
import sys

HELPER = r'''// MINI: hud_cam_text — 단속 경고 중 글자 칸(도로명·거리·단위) 색. 스위치 hud_cam_text "<켜기> <되돌릴 색>"(기본 1 4).
// v1.6.57: 속도를 안 넘으면 초록, 넘으면 주황(adasStateColour) — 바뀔 때마다 다시 보냄
u8 g_camTextCol = 0;  // 0 = 경고 아님(기본 글자색)
// 바뀌면 true(글자를 다시 보내야 함)
bool camTextColour(int om, const AdasView &v) {
  u32 c[2];
  int n = readNums("hud_cam_text", c, 2);
  bool en = n < 1 || c[0] != 0;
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
'''

ANCHOR_FN = "void showRound(const Guide &gIn) {\n"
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
    if t.count(ANCHOR_FN) != 1 or t.count(OLD_OM) != 1:
        raise SystemExit("[hud_cam_text] 앵커 showRound %d / om %d" % (t.count(ANCHOR_FN), t.count(OLD_OM)))
    if "u8 adasStateColour(" not in t:
        raise SystemExit("[hud_cam_text] hud_cam_icon 먼저")
    for v in ("g_lastRoad[", "g_lastNum[", "g_lastUnit["):
        if v not in t:
            raise SystemExit("[hud_cam_text] %s 없음" % v)
    t = t.replace(ANCHOR_FN, HELPER + ANCHOR_FN)
    t = t.replace(OLD_OM, NEW_OM)
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_cam_text] 적용: 단속 경고 중 글자 칸 색(hud_cam_text, 기본 켬, 되돌릴 색 4)")


if __name__ == "__main__":
    main()
