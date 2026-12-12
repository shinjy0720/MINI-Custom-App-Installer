#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI v1.6.50: 단속카메라 아이콘을 실제 단속카메라처럼(hud_cam_icon), 색은 주황. hud_mini6wa 다음(src 루프 마지막)에 적용.

예전(v1.6.44, hud_eta_fix): 렌즈 구멍이 뚫린 사각형(사진기 모양). 이제 단속카메라 표지 그림: 몸통에 둥근 렌즈
구멍, 위 플래시, 빛 다섯 줄. 다각형은 모두 볼록(구멍·오목 없음 — 이 HUD 에서 키홀은 안 보였음).
크기: 폭 w, 높이 w*3/4(예전과 같은 자리: 길안내 중 작은 것 97,3 폭 22 / 목적지 없을 때 큰 것 36,16 폭 48).
색: 스위치 hud_cam_colour "<번호>"(기본 11. 예전 2 는 MINI 실차에서 낮·밤 초록(2026-12-12 사진); 11 은 PirouetteFlip 6WB HUD 실측 낮·밤 주황).

사용법: python3 hud_cam_icon.py <src_dir>
"""
import os
import sys

FN_OLD_HEAD = "void adasCamRects(u16 buf, u16 &item, s16 x, s16 y, s16 w) {\n"
FN_NEW = r'''// MINI: hud_cam_icon — 단속카메라 표지 그림(몸통 + 둥근 렌즈 구멍 + 플래시 + 빛 다섯 줄) 48×36 단위(×4) → 폭 w. 볼록 다각형만:
// 렌즈 구멍은 몸통을 네 조각으로 비우고 네모 구석을 부채꼴 삼각형으로 채워 원으로(구멍 다각형은 이 HUD 에서 안 보였음).
// 큰 것(폭 32 넘음): 빛 줄 두께 1.8 단위, 구석 3조각. 작은 것: 빛 줄 3.2 단위(가늘면 사라짐), 구석 2조각.
void camPoly(u16 buf, u16 &item, s16 x, s16 y, s16 w, const s16 *u, u32 n) {
  Pt q[8];
  for (u32 i = 0; i < n && i < 8; i++) {
    q[i].x = (s16)(x + (u[2 * i] * w + 96) / 192);
    q[i].y = (s16)(y + (u[2 * i + 1] * w + 96) / 192);
  }
  if (adasTake(item)) sendFill(buf, item++, q, n);
}
void adasCamRects(u16 buf, u16 &item, s16 x, s16 y, s16 w) {
  static const s16 kBigPts[] = { 32, 72, 71, 72, 71, 140, 32, 140, 121, 72, 160, 72, 160, 140, 121, 140, 71, 72, 121, 72, 121, 81, 71, 81, 71, 131, 121, 131, 121, 140, 71, 140, 121, 81, 96, 81, 108, 85, 121, 81, 108, 85, 117, 94, 121, 81, 117, 94, 121, 106, 71, 81, 71, 106, 75, 94, 71, 81, 75, 94, 84, 85, 71, 81, 84, 85, 96, 81, 71, 131, 96, 131, 84, 127, 71, 131, 84, 127, 75, 118, 71, 131, 75, 118, 71, 106, 121, 131, 121, 106, 117, 118, 121, 131, 117, 118, 108, 127, 121, 131, 108, 127, 96, 131, 72, 42, 120, 42, 120, 62, 72, 62, 92, 2, 92, 38, 100, 38, 100, 2, 71, 37, 47, 13, 41, 19, 65, 43, 127, 43, 151, 19, 145, 13, 121, 37, 65, 55, 33, 47, 31, 53, 63, 61, 129, 61, 161, 53, 159, 47, 127, 55 };
  static const u8 kBigIdx[] = { 0, 4, 4, 4, 8, 4, 12, 4, 16, 3, 19, 3, 22, 3, 25, 3, 28, 3, 31, 3, 34, 3, 37, 3, 40, 3, 43, 3, 46, 3, 49, 3, 52, 4, 56, 4, 60, 4, 64, 4, 68, 4, 72, 4 };
  static const s16 kSmallPts[] = { 32, 72, 71, 72, 71, 140, 32, 140, 121, 72, 160, 72, 160, 140, 121, 140, 71, 72, 121, 72, 121, 81, 71, 81, 71, 131, 121, 131, 121, 140, 71, 140, 121, 81, 96, 81, 114, 88, 121, 81, 114, 88, 121, 106, 71, 81, 71, 106, 78, 88, 71, 81, 78, 88, 96, 81, 71, 131, 96, 131, 78, 124, 71, 131, 78, 124, 71, 106, 121, 131, 121, 106, 114, 124, 121, 131, 114, 124, 96, 131, 72, 42, 120, 42, 120, 62, 72, 62, 90, 2, 90, 38, 102, 38, 102, 2, 73, 35, 49, 11, 39, 21, 63, 45, 129, 45, 153, 21, 143, 11, 119, 35, 66, 52, 34, 44, 30, 56, 62, 64, 130, 64, 162, 56, 158, 44, 126, 52 };
  static const u8 kSmallIdx[] = { 0, 4, 4, 4, 8, 4, 12, 4, 16, 3, 19, 3, 22, 3, 25, 3, 28, 3, 31, 3, 34, 3, 37, 3, 40, 4, 44, 4, 48, 4, 52, 4, 56, 4, 60, 4 };
  bool big = w > 32;
  const s16 *pts = big ? kBigPts : kSmallPts;
  const u8 *ix = big ? kBigIdx : kSmallIdx;
  u32 n = big ? 22u : 18u;
  for (u32 i = 0; i < n; i++)
    camPoly(buf, item, x, y, w, pts + 2 * ix[2 * i], ix[2 * i + 1]);
}
// MINI: hud_cam_icon — 카메라 아이콘 색(hud_cam_colour, 기본 11: 다른 BMW HUD 실측으로 낮·밤 주황, 2 는 MINI 에서 초록)
u8 camColour() {
  u32 c[1];
  return readNums("hud_cam_colour", c, 1) >= 1 && c[0] < 32 ? (u8)c[0] : 11;
}
'''


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_cam_icon.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    if t.count(FN_OLD_HEAD) != 1:
        raise SystemExit("[hud_cam_icon] 앵커 adasCamRects %d회" % t.count(FN_OLD_HEAD))
    a = t.index(FN_OLD_HEAD)
    pre = t.rfind("\n", 0, a - 1) + 1  # 예전 함수의 주석 줄(hud_eta_fix)도 같이
    if t.startswith("// MINI: hud_eta_fix — 카메라 아이콘을 직사각형으로", pre):
        a = pre
    b = t.index("\n}\n", a) + 3  # 예전 함수(hud_eta_fix 의 사각형 카메라) 몸통 끝
    t = t[:a] + FN_NEW + t[b:]
    old = "callHB(kSetFillColor, buf, (u8)cWarn);\n      adasCamRects(buf, item, 97, 3, 22);"
    if t.count(old) != 1:
        raise SystemExit("[hud_cam_icon] 앵커 small %d회" % t.count(old))
    t = t.replace(old, "callHB(kSetFillColor, buf, camColour());  // MINI: hud_cam_icon — 주황\n      adasCamRects(buf, item, 97, 3, 22);")
    old = "callHB(kSetFillColor, buf, (u8)cWarn);\n    adasCamRects(buf, item, 36, 16, 48);"
    if t.count(old) != 1:
        raise SystemExit("[hud_cam_icon] 앵커 big %d회" % t.count(old))
    t = t.replace(old, "callHB(kSetFillColor, buf, camColour());  // MINI: hud_cam_icon — 주황\n    adasCamRects(buf, item, 36, 16, 48);")
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_cam_icon] 적용: 단속카메라 모양 아이콘, 색 hud_cam_colour(기본 11)")


if __name__ == "__main__":
    main()
