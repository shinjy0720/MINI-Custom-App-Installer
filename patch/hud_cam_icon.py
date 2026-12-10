#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI v1.6.50: 단속카메라 아이콘을 실제 단속카메라처럼(hud_cam_icon), 색은 주황. hud_mini6wa 다음(src 루프 마지막)에 적용.

예전(v1.6.44, hud_eta_fix): 렌즈 구멍이 뚫린 사각형(사진기 모양). 이제 앞에서 본 도로 단속카메라: 기둥 위 상자(테),
그 안 큰 렌즈(고리 + 가운데 점), 위 플래시. 다각형은 모두 볼록(구멍·오목 없음 — 이 HUD 에서 키홀은 안 보였음).
크기: 폭 w, 높이 w*3/4(예전과 같은 자리: 길안내 중 작은 것 97,3 폭 22 / 목적지 없을 때 큰 것 36,16 폭 48).
색: 스위치 hud_cam_colour "<번호>"(기본 2 — F54 밤 주황. 낮에도 주황인지는 실차 확인; 아니면 11..31 중 하나로).

사용법: python3 hud_cam_icon.py <src_dir>
"""
import os
import sys

FN_OLD_HEAD = "void adasCamRects(u16 buf, u16 &item, s16 x, s16 y, s16 w) {\n"
FN_NEW = r'''// MINI: hud_cam_icon — 단속카메라(앞모습: 기둥 위 상자, 큰 렌즈, 위 플래시) 48×36 단위(×4) → 폭 w. 볼록 다각형만.
// 큰 것(폭 32 넘음): 렌즈 = 고리(조각 10개) + 가운데 점. 작은 것: 렌즈 = 꽉 찬 팔각형(고리는 점 1~2개라 뭉개짐).
void camPoly(u16 buf, u16 &item, s16 x, s16 y, s16 w, const s16 *u, u32 n) {
  Pt q[8];
  for (u32 i = 0; i < n && i < 8; i++) {
    q[i].x = (s16)(x + (u[2 * i] * w + 96) / 192);
    q[i].y = (s16)(y + (u[2 * i + 1] * w + 96) / 192);
  }
  if (adasTake(item)) sendFill(buf, item++, q, n);
}
void adasCamRects(u16 buf, u16 &item, s16 x, s16 y, s16 w) {
  static const s16 kBigPts[] = { 68, 0, 124, 0, 124, 12, 68, 12, 28, 16, 164, 16, 164, 28, 28, 28, 28, 96, 164, 96, 164, 108, 28, 108, 28, 28, 42, 28, 42, 96, 28, 96, 150, 28, 164, 28, 164, 96, 150, 96, 86, 108, 106, 108, 106, 144, 86, 144, 125, 62, 119, 79, 111, 73, 114, 62, 119, 79, 105, 89, 102, 79, 111, 73, 105, 89, 87, 89, 90, 79, 102, 79, 87, 89, 73, 79, 81, 73, 90, 79, 73, 79, 67, 62, 78, 62, 81, 73, 67, 62, 73, 45, 81, 51, 78, 62, 73, 45, 87, 35, 90, 45, 81, 51, 87, 35, 105, 35, 102, 45, 90, 45, 105, 35, 119, 45, 111, 51, 102, 45, 119, 45, 125, 62, 114, 62, 111, 51, 105, 66, 100, 71, 92, 71, 87, 66, 87, 58, 92, 53, 100, 53, 105, 58 };
  static const u8 kBigIdx[] = { 0, 4, 4, 4, 8, 4, 12, 4, 16, 4, 20, 4, 24, 4, 28, 4, 32, 4, 36, 4, 40, 4, 44, 4, 48, 4, 52, 4, 56, 4, 60, 4, 64, 8 };
  static const s16 kSmallPts[] = { 68, 0, 124, 0, 124, 12, 68, 12, 28, 16, 164, 16, 164, 28, 28, 28, 28, 96, 164, 96, 164, 108, 28, 108, 28, 28, 42, 28, 42, 96, 28, 96, 150, 28, 164, 28, 164, 96, 150, 96, 86, 108, 106, 108, 106, 144, 86, 144, 117, 71, 105, 83, 87, 83, 75, 71, 75, 53, 87, 41, 105, 41, 117, 53 };
  static const u8 kSmallIdx[] = { 0, 4, 4, 4, 8, 4, 12, 4, 16, 4, 20, 4, 24, 8 };
  bool big = w > 32;
  const s16 *pts = big ? kBigPts : kSmallPts;
  const u8 *ix = big ? kBigIdx : kSmallIdx;
  u32 n = big ? 17u : 7u;
  for (u32 i = 0; i < n; i++)
    camPoly(buf, item, x, y, w, pts + 2 * ix[2 * i], ix[2 * i + 1]);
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
