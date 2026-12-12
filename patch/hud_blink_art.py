#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
깜빡임(hud_blink, 메뉴 "HUD 효과 > 깜빡임")의 밝은 쪽 그림도 우리 턴 그림(hud_art, PirouetteFlip 72 px)으로.

실차 사진(2026-12-12 밤): 턴 가까이에서 깜빡일 때 두 번째 그림이 업스트림의 굵은 화살표(효과 색)라 모양이 우리 그림과 달랐다.
drawPicture(..., high=true) 가 artOn 조건의 !high 때문에 우리 그림을 건너뛰고 업스트림 화살표를 allTone(효과 색)으로 보냈음.
이제 high 에서도 우리 그림을 그리고, 그 그림의 모든 색을 효과 색(fxColour)으로 칠한다(예전 밝은 쪽과 같은 색, 모양만 우리 것).

사용법: python3 hud_blink_art.py <upstream_root>
"""
import os
import sys


def sub(text, old, new, what, count=1):
    n = text.count(old)
    if n != count:
        raise SystemExit("hud_blink_art: %s: 기준 문자열 %d개 (기대 %d)" % (what, n, count))
    return text.replace(old, new)


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_blink_art.py <upstream_root>")
    p = os.path.join(sys.argv[1], "src", "hud.h")
    t = open(p, encoding="utf-8").read()
    if "g_artHigh" in t:
        print("hud_blink_art: 이미 적용됨")
        return
    # 우리 그림 두 함수(72 px / 벡터판)의 색: 깜빡임 밝은 쪽이면 전부 효과 색
    a = t.index("u32 artDrawPx(u16 buf, const Guide &g) {")
    b = t.index("\n}\n", t.index("u16 artDrawVec(u16 buf, const Guide &g, int ox, int oy, int size, u16 idx) {")) + 3
    body = t[a:b]
    body = sub(body, "        callHB(kSetFillColor, buf, toneColour(tone));\n",
               "        callHB(kSetFillColor, buf, g_artHigh ? fxColour() : toneColour(tone));  // MINI: hud_blink_art\n",
               "art colours", 2)
    t = t[:a] + "bool g_artHigh;  // MINI: hud_blink_art — 깜빡임 밝은 쪽: 우리 그림을 효과 색으로\n" + body + t[b:]
    t = sub(t, "  bool artOn = !g_turnOff && !g_adasOnly && !high && g_boxMode == kBoxMini && artWanted() && artHasPic(g);\n",
            "  bool artOn = !g_turnOff && !g_adasOnly && g_boxMode == kBoxMini && artWanted() && artHasPic(g);  // MINI: hud_blink_art — 깜빡임 밝은 쪽도\n",
            "artOn")
    t = sub(t, "  if (artFull)\n    g_picPolys = artDrawPx(buf, g);  // MINI: hud_art(72 px)\n",
            "  g_artHigh = high;  // MINI: hud_blink_art\n  if (artFull)\n    g_picPolys = artDrawPx(buf, g);  // MINI: hud_art(72 px)\n",
            "set high")
    t = sub(t, "    g_picPolys = artDrawVec(buf, g, ax + g_boxDx, ay + g_boxDy, 40, (u16)g_picPolys);\n  }\n",
            "    g_picPolys = artDrawVec(buf, g, ax + g_boxDx, ay + g_boxDy, 40, (u16)g_picPolys);\n  }\n  g_artHigh = false;  // MINI: hud_blink_art\n",
            "reset high")
    open(p, "w", encoding="utf-8").write(t)
    print("hud_blink_art: hud.h 패치 완료")


if __name__ == "__main__":
    main()
