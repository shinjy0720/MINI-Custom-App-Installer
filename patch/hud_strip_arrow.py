#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
차선 칸(9/10, 184x17)의 '다음 턴' 화살표 크기를 스위치로 (실차: "많이 찌그러져 알아보기 힘들다").

예전: 17줄로 그린 화살표(kSimple, 폭 15~19)를 칸 안 위 3줄을 비우고 14줄에 눌러 넣었다(차선과 같은 세로 범위) → 세로로 찌그러짐.
이제 스위치 hud_strip_arrow "<가로 %> [위 줄] [줄 수]" (2초마다 다시 읽음, 재시작 없음):
  가로 %   50~300, 기본 120   — 화살표 폭(칸의 HUD 화면 비율에 맞춰 넓히면 덜 찌그러져 보임)
  위 줄    0~8,    기본 1     — 칸 안에서 화살표가 시작하는 줄
  줄 수    6~17,   기본 16    — 화살표 높이(위 줄 + 줄 수 ≤ 17)
기본(파일 없음) = "120 1 16": 맨 위 1줄만 비움(17줄 꽉 채우면 위가 흐리게 비침, 12/10 실차), 조금 넓게.
차선 칸 차선도 같은 높이(hud_art.py 기본 hud_strip_lane "1 16").
예: "160 1 16" 더 넓게, "100 0 17" 꽉, "100 3 14" 예전과 같게.
옆의 거리 숫자는 화살표 폭에 맞춰 자리가 밀리고, 높이도 화살표와 같은 줄을 꽉 채운다(기본 16줄 → 글꼴 17).
거리 숫자·k·m 은 얇은 글꼴(v1.6.59: Roboto 보통 폭 굵기 400, 글자 사이 넓게 — 실차 요청 '높이 15, 획 2, 폭 66'; 예전 굵기 600 좁은 폭).
글자 하나 = 다각형 하나라 차선 칸 상한(10개·800 바이트) 안. hud_strip_bold 있으면 예전 굵은 글꼴. 나눗셈은 상수(100, kSimpleH)만.

사용법: python3 hud_strip_arrow.py <upstream_root>
"""
import os
import sys
from pathlib import Path

LITE = (Path(__file__).resolve().parent.parent / "tools" / "hudfont" / "hudfont_lite.h").read_text(encoding="utf-8")


def sub(text, old, new, what, count=1):
    n = text.count(old)
    if n != count:
        raise SystemExit("hud_strip_arrow: %s: 기준 문자열 %d개 (기대 %d)" % (what, n, count))
    return text.replace(old, new)


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_strip_arrow.py <upstream_root>")
    p = os.path.join(sys.argv[1], "src", "hud.h")
    t = open(p, encoding="utf-8").read()
    if "g_stripArrW" in t:
        print("hud_strip_arrow: 이미 적용됨")
        return
    # 스위치 읽기: readLiveSwitches 의 hud_strip_y 다음(2초마다), 바뀌면 그림 다시
    t = sub(t, '    g_stripY0 = readNums("hud_strip_y", &yv, 1) == 1 && yv <= 200 ? (int)yv : 73;\n',
            '    g_stripY0 = readNums("hud_strip_y", &yv, 1) == 1 && yv <= 200 ? (int)yv : 73;\n'
            '    {  // MINI: hud_strip_arrow — 다음 턴 화살표 "<가로 %> [위 줄] [줄 수]"\n'
            '      u32 av[3] = { 120, 1, 16 };\n'
            '      int an = readNums("hud_strip_arrow", av, 3);\n'
            '      int w = an >= 1 && av[0] >= 50 && av[0] <= 300 ? (int)av[0] : 120;\n'
            '      int top = an >= 2 && av[1] <= 8 ? (int)av[1] : 1;\n'
            '      int h = an >= 3 && av[2] >= 6 && av[2] <= 17 ? (int)av[2] : 16;\n'
            '      if (top + h > 17)\n'
            '        h = 17 - top;\n'
            '      if (w != g_stripArrW || top != g_stripArrTop || h != g_stripArrH) {\n'
            '        g_stripArrW = w;\n'
            '        g_stripArrTop = top;\n'
            '        g_stripArrH = h;\n'
            '        if (!init)\n'
            '          g_liveChg = true;\n'
            '      }\n'
            '    }\n', "readLiveSwitches")
    t = sub(t, "bool readLiveSwitches(bool init) {\n",
            "int g_stripArrW = 120, g_stripArrTop = 1, g_stripArrH = 16;  // MINI: hud_strip_arrow\n"
            "bool readLiveSwitches(bool init) {\n", "decl")
    # 그리기: 폭과 세로 범위
    t = sub(t, "    int wd = k >= 0 ? art::px::kSimpleW[k] : 0, gap = k >= 0 ? 5 : 0;\n",
            "    int wd = k >= 0 ? (art::px::kSimpleW[k] * g_stripArrW + 50) / 100 : 0, gap = k >= 0 ? 5 : 0;  // MINI: hud_strip_arrow\n",
            "width")
    t = sub(t, "        for (u32 m = 0; m < qn; m++) {  // 차선 칸 차선과 같은 세로 범위(위 3줄 비움, 14줄)\n"
               "          sp[2 * m] = src[2 * m];\n"
               "          sp[2 * m + 1] = (short)(3 + (src[2 * m + 1] * 14 + art::px::kSimpleH / 2) / art::px::kSimpleH);\n",
            "        for (u32 m = 0; m < qn; m++) {  // MINI: hud_strip_arrow — 기본 위 1줄 비우고 16줄(예전: 위 3줄 비우고 14줄로 눌러 찌그러짐)\n"
            "          sp[2 * m] = (short)((src[2 * m] * g_stripArrW + 50) / 100);\n"
            "          sp[2 * m + 1] = (short)(g_stripArrTop + (src[2 * m + 1] * g_stripArrH + art::px::kSimpleH / 2) / art::px::kSimpleH);\n",
            "points")
    # 거리 숫자: 화살표와 같은 세로 범위를 꽉 채움(글꼴 90칸 상자: 숫자 y 8..85, k 는 5 부터 → 5..85 를 칸에)
    t = sub(t, "    s16 sz = 13, tw = hfStrW(s, sz);\n    int wd = k >= 0 ? (art::px::kSimpleW[k]",
            "    s16 sz = (s16)(g_stripArrH * 90 / 77);  // MINI: hud_strip_arrow — 숫자 높이 = 화살표 높이\n"
            "    while (sz > 9 && (85 * sz + 45) / 90 - (5 * sz + 45) / 90 > g_stripArrH - 1)\n"
            "      sz--;\n"
            "    s16 tw = hfStrW(s, sz);\n"
            "    int wd = k >= 0 ? (art::px::kSimpleW[k]", "text size")
    t = sub(t, "    drawCanvasStr(hid, item, s, (s16)(x0 + wd + gap), (s16)(g_stripY0 + 3 + ((14 - sz) >> 1)), sz);\n",
            "    drawCanvasStr(hid, item, s, (s16)(x0 + wd + gap), (s16)(g_stripY0 + g_stripArrTop - (5 * sz + 45) / 90), sz);  // MINI: hud_strip_arrow\n",
            "text y")
    # 거리 숫자 글꼴: 얇은 표(tools/hudfont/hudfont_lite.h, v1.6.59 굵기 400 보통 폭). 굵기 800 은 17px 에서 0·8 구멍이 막힘. hud_strip_bold 있으면 예전 굵기
    t = sub(t, "bool g_fontStroke;   // MINI: hud_font_stroke",
            "// MINI: hud_strip_arrow — 차선 칸 거리 숫자용 얇은 글꼴(tools/hudfont/hudfont_lite.h, --wght 600)\n" + LITE +
            "bool g_hfLite;       // 켜져 있는 동안 hfDraw/hfAdv 가 얇은 표를 씀\n"
            "bool g_stripBold;    // hud_strip_bold: 차선 칸 숫자도 굵은 표\n"
            "inline const u8 *hfTab() { return g_hfLite ? kHudFontL : kHudFont; }\n"
            "inline int hfIdx(char c) { return g_hfLite ? hfIndexL(c) : hfIndex(c); }\n"
            "bool g_fontStroke;   // MINI: hud_font_stroke", "lite table")
    t = sub(t, "return (s16)((kHudFont[hfIndex(c)] * size + 45) / 90); }",
            "return (s16)((hfTab()[hfIdx(c)] * size + 45) / 90); }", "hfAdv")
    t = sub(t, "  int i = hfIndex(c);\n  if (i < 0)\n    return;\n  const u8 *p = kHudFont + i + 1;",
            "  int i = hfIdx(c);\n  if (i < 0)\n    return;\n  const u8 *p = hfTab() + i + 1;", "hfDraw")
    t = sub(t, '  g_fontStroke = readSwitch("hud_font_stroke", 0, 0);',
            '  g_fontStroke = readSwitch("hud_font_stroke", 0, 0);\n  g_stripBold = readSwitch("hud_strip_bold", 0, 0);  // MINI: hud_strip_arrow', "bold switch")
    t = sub(t, "    s16 tw = hfStrW(s, sz);\n    int wd = k >= 0 ? (art::px::kSimpleW[k]",
            "    g_hfLite = !g_stripBold;\n    s16 tw = hfStrW(s, sz);\n    g_hfLite = false;\n    int wd = k >= 0 ? (art::px::kSimpleW[k]", "lite width")
    t = sub(t, "    drawCanvasStr(hid, item, s, (s16)(x0 + wd + gap), (s16)(g_stripY0 + g_stripArrTop - (5 * sz + 45) / 90), sz);  // MINI: hud_strip_arrow\n",
            "    g_hfLite = !g_stripBold;\n"
            "    drawCanvasStr(hid, item, s, (s16)(x0 + wd + gap), (s16)(g_stripY0 + g_stripArrTop - (5 * sz + 45) / 90), sz);  // MINI: hud_strip_arrow\n"
            "    g_hfLite = false;\n", "lite draw")
    open(p, "w", encoding="utf-8").write(t)
    print("hud_strip_arrow: hud.h 패치 완료 (hud_strip_arrow)")


if __name__ == "__main__":
    main()
