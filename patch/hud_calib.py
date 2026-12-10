#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 그림 칸의 실제로 보이는 영역을 재는 눈금(hud_calib). hud_gps_log 다음.

실차(2026-12-10, v1.6.33): '구간단속 표시 시험' 의 평균속도 "76" 이 그림 칸에서 "7" 만 보이고 "6"·"/80" 은 잘렸다. 이 차는
그림을 7/8 칸에 그린다(순정 셋업에서 배운 번호). 그 칸이 HUD 의 어느 부분까지 보이는지 모르므로, hud_calib 파일이 있으면
그림마다 칸 전체(120x72)에 눈금을 함께 그린다:
  - 테두리(1px) + 위·아래 10px 마다 눈금(20 의 배수는 길게) + 위쪽에 x/10 숫자(2 4 6 8 10)
  - 왼쪽·오른쪽 10px 마다 눈금 + 왼쪽에 y/10 숫자(2 4 6)
사진 한 장으로 보이는 x·y 범위를 읽는다. 좌표는 그림 칸 그대로(MINI 박스 변환 없음, sendFill).

차선 칸(9/10, 184x17, y 73..89)도(v1.6.41): 실차 사진에서 정보 줄이 화살표 폭만큼만 보이고 양옆이 잘렸다. 눈금을 켜면 차선 칸에는
정보 줄·차선 대신 위·아래 10px 눈금(20 의 배수는 길게) + x/10 숫자(2 4 … 18)를 그린다.

사용법: python3 hud_calib.py <src_dir>
"""
import sys, os


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_calib] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


OLD = """  drawStrip(g);  // MINI: 차선 칸(hud_lanes_strip)
}"""
NEW = """  drawCalib(buf);  // MINI: 보이는 영역 눈금(hud_calib)
  drawStrip(g);  // MINI: 차선 칸(hud_lanes_strip)
}"""

FN_ANCHOR = "void drawPicture(u16 buf, const Guide &g, u32 level, bool high) {"
FN = """// MINI: hud_calib — 그림 칸(120x72 가정, 실제 크기면 그것) 전체에 눈금. 보이는 영역 측정용.
void drawCalib(u16 buf) {
  u16 adasEnd = g_itemHigh;  // 이번 그림의 ADAS 가 쓴 번호 다음(겹쳐 그리면 ADAS 표시가 지워짐)
  g_itemHigh = 0;
  if (!readSwitch("hud_calib", 0, 0))
    return;
  s16 W = 120, H = 72;
  u16 item = adasEnd > g_canvasEnd ? adasEnd : g_canvasEnd;
  callHB(kSetFillColor, buf, 4);
  adasRect(buf, item, 0, 0, W, 1);
  adasRect(buf, item, 0, (s16)(H - 1), W, H);
  adasRect(buf, item, 0, 0, 1, H);
  adasRect(buf, item, (s16)(W - 1), 0, W, H);
  for (s16 x = 10; x < W; x = (s16)(x + 10)) {
    s16 len = (x % 20 == 0) ? 7 : 4;
    adasRect(buf, item, x, 0, (s16)(x + 1), len);
    adasRect(buf, item, x, (s16)(H - len), (s16)(x + 1), H);
    if (x % 20 == 0) {
      char t[4];
      adasNum(t, (u32)(x / 10));
      adasStr(buf, item, t, (s16)(x + 2), 8, 11);
    }
  }
  for (s16 y = 10; y < H; y = (s16)(y + 10)) {
    s16 len = (y % 20 == 0) ? 7 : 4;
    adasRect(buf, item, 0, y, len, (s16)(y + 1));
    adasRect(buf, item, (s16)(W - len), y, W, (s16)(y + 1));
    if (y % 20 == 0) {
      char t[4];
      adasNum(t, (u32)(y / 10));
      adasStr(buf, item, t, 9, (s16)(y - 5), 11);
    }
  }
  g_itemHigh = 0;  // 눈금이 쓴 번호는 다음 그림의 ADAS 끝으로 치지 않음
}
""" + FN_ANCHOR


STRIP_FN = """// MINI: hud_calib — 차선 칸(184x17, y g_stripY0..+16) 눈금: 보이는 x 범위 측정용
void stripCalib(u16 buf) {
  u16 item = 0;
  s16 y0 = (s16)g_stripY0, y1 = (s16)(g_stripY0 + 17);
  callHB(kSetLineWidth, buf, 0);
  callHB(kSetFillColor, buf, 4);
  adasRect(buf, item, 0, y0, 184, (s16)(y0 + 1));
  adasRect(buf, item, 0, (s16)(y1 - 1), 184, y1);
  adasRect(buf, item, 0, y0, 1, y1);
  adasRect(buf, item, 183, y0, 184, y1);
  for (s16 x = 10; x < 184; x = (s16)(x + 10)) {
    s16 len = (x % 20 == 0) ? 5 : 3;
    adasRect(buf, item, x, y0, (s16)(x + 1), (s16)(y0 + len));
    adasRect(buf, item, x, (s16)(y1 - len), (s16)(x + 1), y1);
    if (x % 20 == 0) {
      char t[4];
      adasNum(t, (u32)(x / 10));
      adasStr(buf, item, t, (s16)(x + 2), (s16)(y0 + 3), 9);
    }
  }
}
void drawStrip(const Guide &g) {"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_calib.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    s = open(p, encoding="utf-8").read()
    s = repl(s, OLD, NEW, "calib.call")
    s = repl(s, FN_ANCHOR, FN, "calib.fn")
    s = repl(s, "void drawStrip(const Guide &g) {", STRIP_FN, "calib.stripfn")
    s = repl(s, "  if (!g.nl && !g_stripInfoOff) {  // 차선이 없을 때", "  bool cal = readSwitch(\"hud_calib\", 0, 0);  // MINI: hud_calib\n  if (cal)\n    stripCalib(hid);\n  if (!cal && !g.nl && !g_stripInfoOff) {  // 차선이 없을 때", "calib.stripinfo")
    s = repl(s, "  if (g.nl) {\n    Shape &t = g_stripShape;", "  if (cal) {\n  } else if (g.nl) {\n    Shape &t = g_stripShape;", "calib.striplanes")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (hud_calib: 그림 칸 눈금)")


if __name__ == "__main__":
    main()
