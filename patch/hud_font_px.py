#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: hud_font_px — 작은 글자(9..22 px)는 크기마다 픽셀에 맞춰 미리 만든 다각형으로(tools/hudfont/bake_px.py).

실차(2026-12-13 사진): 차선 칸 NOT NORMAL 에서 구멍 있는 글자(O O R A)만 안 나왔다. 90 격자 키홀 다각형을 12 px 로
줄여 반올림하면 1 px 획의 안·밖 윤곽이 엇갈려 꼬인 다각형이 되고, 계기판은 그런 AddPolygon 을 버린다. 같은 이유로
차선 칸 다음 턴 거리 숫자(0 4 6 8 9)도 빠질 수 있었다. 픽셀 그대로 그린 글자를 윤곽으로 따서(꼬임 없음, 구멍은 꼭짓점
두 개만 겹치는 키홀) 크기마다 표로 넣고, hfDraw(거리 숫자·ADAS 숫자)와 offStripDraw(NOT NORMAL)가 그 표를 쓴다.
22 px 넘는 큰 글자는 예전대로(키홀이 꼬이지 않음).

hud_strip_arrow·hud_offart 다음.
사용법: python3 hud_font_px.py <root>
"""
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
FONT = HERE.parent / "tools" / "hudfont"


def sub(t, old, new, label):
    n = t.count(old)
    if n != 1:
        raise SystemExit(f"[hud_font_px] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return t.replace(old, new)


DRAW = """// MINI: hud_font_px — 미리 만든 픽셀 다각형 한 글자(블록 [폴리곤 수]([점 수][x,y]*)*). 그린 다각형 수.
bool pxGlyph(u16 buf, u16 &item, const u8 *p, s16 ox, s16 oy, int mode) {
  u32 npoly = *p++;
  for (u32 k = 0; k < npoly; k++) {
    u32 n = *p++;
    Pt q[96];
    u32 m = 0;
    for (u32 j = 0; j < n; j++, p += 2)
      if (m < 96) {
        q[m].x = (s16)(ox + p[0]);
        q[m].y = (s16)(oy + p[1]);
        m++;
      }
    if (m < 3)
      continue;
    if (mode >= 0 && !itemTake(item, mode))
      return false;
    sendFill(buf, item++, q, m);
  }
  return true;
}
"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_font_px.py <root>")
    p = Path(sys.argv[1]) / "src" / "hud.h"
    t = p.read_text(encoding="utf-8")
    if "hud_font_px" in t:
        print("[hud_font_px] 이미 적용됨")
        return
    tabs = "".join((FONT / f).read_text(encoding="utf-8") for f in ("hudpx_bold.h", "hudpx_lite.h", "hudpx_nn.h"))
    # 1) 표 + 그리기 함수: hfDraw 바로 앞
    t = sub(t, "void hfDraw(u16 buf, u16 &item, char c, s16 ox, s16 oy, s16 size, int mode) {\n",
            "// MINI: hud_font_px — tools/hudfont/hudpx_*.h (bake_px.py)\n" + tabs + DRAW +
            "void hfDraw(u16 buf, u16 &item, char c, s16 ox, s16 oy, s16 size, int mode) {\n"
            "  {  // MINI: hud_font_px — 9..22 px(굵은 표는 9..48) 는 픽셀 표\n"
            "    int bi = g_hfLite ? hfPxL(c, size) : hfPxB(c, size);\n"
            "    if (bi >= 0) {\n"
            "      pxGlyph(buf, item, (g_hfLite ? kHudPxL : kHudPxB) + bi, ox, oy, mode);\n"
            "      return;\n"
            "    }\n"
            "  }\n", "hfDraw")
    # 2) NOT NORMAL: 크기 12 픽셀 표
    a = t.index("    const u8 *p = offnn::kHudFontN + i + 1;\n")
    b = t.index("    x += (offnn::kHudFontN[i] * sz + 45) / 90;\n", a)
    t = t[:a] + ("    {  // MINI: hud_font_px — 픽셀 표(꼬임 없는 다각형)\n"
                 "      int bi = hfPxNN(*c, sz);\n"
                 "      if (bi >= 0)\n"
                 "        pxGlyph(h, idx, kHudPxNN + bi, (s16)x, (s16)oy, -1);\n"
                 "    }\n") + t[b:]
    p.write_text(t, encoding="utf-8")
    print("[hud_font_px] 적용: 9..22 px 글자와 NOT NORMAL 을 픽셀 표(꼬임 없는 다각형)로")


if __name__ == "__main__":
    main()
