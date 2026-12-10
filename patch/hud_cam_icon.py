#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI v1.6.50: 단속카메라 아이콘을 실제 단속카메라처럼(hud_cam_icon), 색은 주황. hud_mini6wa 다음(src 루프 마지막)에 적용.

예전(v1.6.44, hud_eta_fix): 렌즈 구멍이 뚫린 사각형(사진기 모양). 이제 옆에서 본 도로 단속카메라: 앞이 비스듬한 몸통,
위 차양, 몸통 앞의 렌즈(따로 떨어진 팔각형), 받침과 기둥 팔. 다각형은 모두 볼록(구멍·오목 없음 — 이 HUD 에서 키홀은 안 보였음).
크기: 폭 w, 높이 w*3/4(예전과 같은 자리: 길안내 중 작은 것 97,3 폭 22 / 목적지 없을 때 큰 것 36,16 폭 48).
색: 스위치 hud_cam_colour "<번호>"(기본 2 — F54 밤 주황. 낮에도 주황인지는 실차 확인; 아니면 11..31 중 하나로).

사용법: python3 hud_cam_icon.py <src_dir>
"""
import os
import sys

FN_OLD_HEAD = "void adasCamRects(u16 buf, u16 &item, s16 x, s16 y, s16 w) {\n"
FN_NEW = r'''// MINI: hud_cam_icon — 단속카메라(옆모습) 48×36 단위 → 폭 w. 볼록 다각형만.
void camPoly(u16 buf, u16 &item, s16 x, s16 y, s16 w, const s16 *u, u32 n) {
  Pt q[8];
  for (u32 i = 0; i < n && i < 8; i++) {
    q[i].x = (s16)(x + u[2 * i] * w / 48);
    q[i].y = (s16)(y + u[2 * i + 1] * w / 48);
  }
  if (adasTake(item)) sendFill(buf, item++, q, n);
}
void adasCamRects(u16 buf, u16 &item, s16 x, s16 y, s16 w) {
  static const s16 kVisor[] = { 9, 3, 46, 3, 46, 6, 13, 6 };                 // 차양(앞으로 조금 나옴)
  static const s16 kBody[] = { 15, 8, 46, 8, 46, 22, 15, 22, 11, 18, 11, 12 };  // 몸통(앞이 비스듬)
  static const s16 kLens[] = { 4, 11, 7, 9, 9, 11, 9, 19, 7, 21, 4, 19, 2, 17, 2, 13 };  // 렌즈(팔각, 몸통과 틈)
  static const s16 kMount[] = { 27, 22, 33, 22, 33, 27, 27, 27 };            // 받침
  static const s16 kArm[] = { 27, 27, 46, 27, 46, 30, 27, 30 };              // 기둥 팔
  static const s16 kPole[] = { 41, 30, 46, 30, 46, 36, 41, 36 };             // 기둥
  camPoly(buf, item, x, y, w, kVisor, 4);
  camPoly(buf, item, x, y, w, kBody, 6);
  camPoly(buf, item, x, y, w, kLens, 8);
  camPoly(buf, item, x, y, w, kMount, 4);
  camPoly(buf, item, x, y, w, kArm, 4);
  camPoly(buf, item, x, y, w, kPole, 4);
}
// MINI: hud_cam_icon — 카메라 아이콘 색(hud_cam_colour, 기본 2 = 주황)
u8 camColour() {
  u32 c[1];
  return readNums("hud_cam_colour", c, 1) >= 1 && c[0] < 32 ? (u8)c[0] : 2;
}
void adasCamRectsOld(u16 buf, u16 &item, s16 x, s16 y, s16 w) {
'''


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_cam_icon.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    if t.count(FN_OLD_HEAD) != 1:
        raise SystemExit("[hud_cam_icon] 앵커 adasCamRects %d회" % t.count(FN_OLD_HEAD))
    t = t.replace(FN_OLD_HEAD, FN_NEW)
    old = "callHB(kSetFillColor, buf, (u8)cWarn);\n      adasCamRects(buf, item, 97, 3, 22);"
    if t.count(old) != 1:
        raise SystemExit("[hud_cam_icon] 앵커 small %d회" % t.count(old))
    t = t.replace(old, "callHB(kSetFillColor, buf, camColour());  // MINI: hud_cam_icon — 주황\n      adasCamRects(buf, item, 97, 3, 22);")
    old = "callHB(kSetFillColor, buf, (u8)cWarn);\n    adasCamRects(buf, item, 36, 16, 48);"
    if t.count(old) != 1:
        raise SystemExit("[hud_cam_icon] 앵커 big %d회" % t.count(old))
    t = t.replace(old, "callHB(kSetFillColor, buf, camColour());  // MINI: hud_cam_icon — 주황\n    adasCamRects(buf, item, 36, 16, 48);")
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_cam_icon] 적용: 단속카메라 모양 아이콘, 색 hud_cam_colour(기본 2)")


if __name__ == "__main__":
    main()
