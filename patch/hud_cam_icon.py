#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI v1.6.50: 단속카메라 아이콘(hud_cam_icon), 색은 주황. v1.6.56: 순정 MINI HUD 아이콘 모양(둥근 네모 + 캠코더, 정사각형). hud_mini6wa 다음(src 루프 마지막)에 적용.

예전: v1.6.44 렌즈 구멍 사각형 → v1.6.50 단속카메라 표지(빛 다섯 줄). 이제 순정 아이콘처럼 둥근 네모 테두리 안 캠코더
(선 그림). 다각형은 모두 볼록 사각형(구멍·오목 없음 — 이 HUD 에서 키홀은 안 보였음).
크기: 폭 = 높이 = w(길안내 중 작은 것 97,3 폭 22 / 목적지 없을 때 큰 것 36,12 폭 48).
색(v1.6.57): 속도를 안 넘으면 hud_cam_ok_colour(기본 2 초록), 넘으면(카메라: 지금 속도, 구간: 평균) hud_cam_colour.
구간 평균 숫자도 안 넘으면 초록. 넘을 때 색: 스위치 hud_cam_colour "<번호>"(기본 11. 예전 2 는 MINI 실차에서 낮·밤 초록(2026-12-12 사진); 11 은 PirouetteFlip 6WB HUD 실측 낮·밤 주황).

사용법: python3 hud_cam_icon.py <src_dir>
"""
import os
import sys

FN_OLD_HEAD = "void adasCamRects(u16 buf, u16 &item, s16 x, s16 y, s16 w) {\n"
FN_NEW = r'''// MINI: hud_cam_icon — 순정 MINI HUD 단속카메라 아이콘(2026-12-12 실차 사진) 모양: 둥근 네모 테두리 안에 옆에서 본
// 캠코더(테두리 몸통 + 점 두 개 + 뒤 꼭지 + ◁ 렌즈). 48×48 HUD 픽셀 격자(×4 = 192 단위) → 폭·높이 w. 선은 모두 2픽셀(큰 것).
// 볼록 사각형만 22조각(큰 것). 작은 것(폭 32 이하)은 점 두 개를 뺀 20조각(점이 몸통을 뭉갬).
void camPoly(u16 buf, u16 &item, s16 x, s16 y, s16 w, const s16 *u, u32 n) {
  Pt q[8];
  for (u32 i = 0; i < n && i < 8; i++) {
    q[i].x = (s16)(x + (u[2 * i] * w + 96) / 192);
    q[i].y = (s16)(y + (u[2 * i + 1] * w + 96) / 192);
  }
  if (adasTake(item)) sendFill(buf, item++, q, n);
}
void adasCamRects(u16 buf, u16 &item, s16 x, s16 y, s16 w) {
  static const s16 kBigPts[] = { 24, 4, 168, 4, 163, 12, 29, 12, 168, 4, 188, 24, 180, 29, 163, 12, 188, 24, 188, 168, 180, 163, 180, 29, 188, 168, 168, 188, 163, 180, 180, 163, 168, 188, 24, 188, 29, 180, 163, 180, 24, 188, 4, 168, 12, 163, 29, 180, 4, 168, 4, 24, 12, 29, 12, 163, 4, 24, 24, 4, 29, 12, 12, 29, 52, 64, 120, 64, 116, 72, 56, 72, 120, 64, 128, 72, 120, 76, 116, 72, 128, 72, 128, 120, 120, 116, 120, 76, 128, 120, 120, 128, 116, 120, 120, 116, 120, 128, 52, 128, 56, 120, 116, 120, 52, 128, 44, 120, 52, 116, 56, 120, 44, 120, 44, 72, 52, 76, 52, 116, 44, 72, 52, 64, 56, 72, 52, 76, 60, 88, 76, 88, 76, 104, 60, 104, 96, 88, 112, 88, 112, 104, 96, 104, 28, 84, 44, 84, 44, 108, 28, 108, 128, 84, 160, 60, 160, 73, 128, 96, 128, 108, 160, 132, 160, 119, 128, 96, 154, 60, 164, 60, 164, 132, 154, 132 };
  static const u8 kBigIdx[] = { 0, 4, 4, 4, 8, 4, 12, 4, 16, 4, 20, 4, 24, 4, 28, 4, 32, 4, 36, 4, 40, 4, 44, 4, 48, 4, 52, 4, 56, 4, 60, 4, 64, 4, 68, 4, 72, 4, 76, 4, 80, 4, 84, 4 };
  static const s16 kSmallPts[] = { 24, 4, 168, 4, 163, 12, 29, 12, 168, 4, 188, 24, 180, 29, 163, 12, 188, 24, 188, 168, 180, 163, 180, 29, 188, 168, 168, 188, 163, 180, 180, 163, 168, 188, 24, 188, 29, 180, 163, 180, 24, 188, 4, 168, 12, 163, 29, 180, 4, 168, 4, 24, 12, 29, 12, 163, 4, 24, 24, 4, 29, 12, 12, 29, 52, 64, 120, 64, 116, 72, 56, 72, 120, 64, 128, 72, 120, 76, 116, 72, 128, 72, 128, 120, 120, 116, 120, 76, 128, 120, 120, 128, 116, 120, 120, 116, 120, 128, 52, 128, 56, 120, 116, 120, 52, 128, 44, 120, 52, 116, 56, 120, 44, 120, 44, 72, 52, 76, 52, 116, 44, 72, 52, 64, 56, 72, 52, 76, 28, 84, 44, 84, 44, 108, 28, 108, 128, 84, 160, 60, 160, 73, 128, 96, 128, 108, 160, 132, 160, 119, 128, 96, 154, 60, 164, 60, 164, 132, 154, 132 };
  static const u8 kSmallIdx[] = { 0, 4, 4, 4, 8, 4, 12, 4, 16, 4, 20, 4, 24, 4, 28, 4, 32, 4, 36, 4, 40, 4, 44, 4, 48, 4, 52, 4, 56, 4, 60, 4, 64, 4, 68, 4, 72, 4, 76, 4 };
  bool big = w > 32;
  const s16 *pts = big ? kBigPts : kSmallPts;
  const u8 *ix = big ? kBigIdx : kSmallIdx;
  u32 n = big ? 22u : 20u;
  for (u32 i = 0; i < n; i++)
    camPoly(buf, item, x, y, w, pts + 2 * ix[2 * i], ix[2 * i + 1]);
}
// MINI: hud_cam_icon — 카메라 아이콘 색(hud_cam_colour, 기본 11: 다른 BMW HUD 실측으로 낮·밤 주황, 2 는 MINI 에서 초록)
u8 camColour() {
  u32 c[1];
  return readNums("hud_cam_colour", c, 1) >= 1 && c[0] < 32 ? (u8)c[0] : 11;
}
// MINI: hud_cam_icon v1.6.57 — 속도를 안 넘으면 초록(hud_cam_ok_colour, 기본 2: MINI 실차 낮·밤 초록), 넘으면 주황(hud_cam_colour)
u8 camOkColour() {
  u32 c[1];
  return readNums("hud_cam_ok_colour", c, 1) >= 1 && c[0] < 32 ? (u8)c[0] : 2;
}
// 카메라(om 1): 지금 속도가 제한을 넘음(v.over) / 구간단속(om 2): 평균이 제한을 넘음
bool adasOver(const AdasView &v, int om) {
  if (om == 2)
    return v.secAvg > 0 && v.secLimit > 0 && v.secAvg > v.secLimit;
  return v.over != 0;
}
u8 adasStateColour(const AdasView &v, int om) {
  return adasOver(v, om) ? camColour() : camOkColour();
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
    t = t.replace(old, "callHB(kSetFillColor, buf, adasStateColour(v, om));  // MINI: hud_cam_icon — 안 넘으면 초록, 넘으면 주황\n      adasCamRects(buf, item, 97, 3, 22);")
    old = "callHB(kSetFillColor, buf, (u8)cWarn);\n    adasCamRects(buf, item, 36, 16, 48);"
    if t.count(old) != 1:
        raise SystemExit("[hud_cam_icon] 앵커 big %d회" % t.count(old))
    t = t.replace(old, "callHB(kSetFillColor, buf, adasStateColour(v, om));  // MINI: hud_cam_icon — 안 넘으면 초록, 넘으면 주황(정사각형 48: y 12..60)\n    adasCamRects(buf, item, 36, 12, 48);")
    old = "callHB(kSetFillColor, buf, (u8)(over ? cWarn : cNum));\n      adasStr(buf, item, av,"
    if t.count(old) != 1:
        raise SystemExit("[hud_cam_icon] 앵커 평균 %d회" % t.count(old))
    t = t.replace(old, "callHB(kSetFillColor, buf, (u8)(over ? cWarn : camOkColour()));  // MINI: 평균 안 넘으면 초록\n      adasStr(buf, item, av,")
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_cam_icon] 적용: 단속카메라 아이콘, 넘으면 hud_cam_colour(11) / 안 넘으면 hud_cam_ok_colour(2)")


if __name__ == "__main__":
    main()
