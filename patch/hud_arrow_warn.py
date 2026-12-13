#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: hud_arrow_warn — 단속(카메라·구간) 중 제한을 넘으면 현재 턴 화살표(경로 색 부분)를 카메라 색(주황 11)으로.

글자 칸 색은 계기판이 안 받는다(2026-12-13 실차, 앱 '글자 칸 색 시험'). 화살표는 우리 다각형이라 0x21B 가 먹는다.
- 조건은 카메라 아이콘이 주황이 되는 것과 같다(adasOver: 카메라 = 현재 속도, 구간 = 평균 속도 > 제한).
- 회색 주변 도로(안 가는 길, 회전교차로 링)는 그대로. 깜빡임 밝은 쪽도 주황(hud_blink_art 의 g_artHigh).
- 색이 바뀔 때만 그림을 한 번 다시 그림(g_lastType). 경로 끝(drawClear)에서 원래대로.
- 끄기: 파일 hud_arrow_warn_off (차 메뉴 'HUD 효과' > '과속 때 화살표 주황', hud_menu_opts). 5초마다 다시 읽음.

hud_cam_icon · hud_cam_text · hud_blink_art 다음.
사용법: python3 hud_arrow_warn.py <src_dir>
"""
import os
import sys


def sub(t, old, new, label, count=1):
    n = t.count(old)
    if n != count:
        raise SystemExit(f"[hud_arrow_warn] 앵커 '{label}' {n}회 매칭({count}회여야 함)")
    return t.replace(old, new)


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_arrow_warn.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    if "hud_arrow_warn" in t:
        print("[hud_arrow_warn] 이미 적용됨")
        return
    t = sub(t, "u8 toneColour(u32 t) {\n",
            "u8 g_arrowWarn = 0;  // MINI: hud_arrow_warn — 0 = 평소, 아니면 경로 색 대신 이 색(과속 중 단속)\n"
            "u8 toneColour(u32 t) {\n", "global")
    t = sub(t, "  return t == 2 ? fxColour() : t == 1 ? g_fillDim : (u8)kFill;\n}",
            "  return t == 2 ? fxColour() : t == 1 ? g_fillDim : g_arrowWarn ? g_arrowWarn : (u8)kFill;  // MINI: hud_arrow_warn\n}",
            "toneColour")
    t = sub(t, "callHB(kSetFillColor, buf, g_artHigh ? fxColour() : toneColour(tone));  // MINI: hud_blink_art",
            "callHB(kSetFillColor, buf, g_artHigh ? (g_arrowWarn && tone == 0 ? g_arrowWarn : fxColour()) : toneColour(tone));  // MINI: hud_blink_art, hud_arrow_warn",
            "blink", 2)  # 픽셀 그림·벡터 그림 둘 다
    t = sub(t, "  callHB(kSetFillColor, buf, kFill);          // as the BMW navigation does\n  u32 tone = 0;\n",
            "  callHB(kSetFillColor, buf, toneColour(0));  // as the BMW navigation does (kFill); MINI: hud_arrow_warn\n  u32 tone = 0;\n",
            "drawPicture")
    t = sub(t, """    if (om) {
      g_oemGuide = gIn;
      oemOverride(g_oemGuide, ov, om);""", """    {  // MINI: hud_arrow_warn — 단속 중 제한 넘음: 화살표 경로 색을 카메라 색으로(바뀔 때만 그림 다시)
      static u32 optAt;
      static bool optOff;
      u32 now = nowMs();
      if (om && (!optAt || now - optAt > 5000)) {
        optOff = readSwitch("hud_arrow_warn_off", 0, 0);
        optAt = now ? now : 1;
      }
      u8 aw = om && !optOff && adasOver(ov, om) ? camColour() : 0;
      if (aw != g_arrowWarn) {
        g_arrowWarn = aw;
        g_lastType = ~0u;  // 새 그림
      }
    }
    if (om) {
      g_oemGuide = gIn;
      oemOverride(g_oemGuide, ov, om);""", "showRound")
    t = sub(t, "  camTextOff();  // MINI: hud_cam_text — 경로 끝: 순정 내비 글자가 우리 색으로 남지 않게\n",
            "  camTextOff();  // MINI: hud_cam_text — 경로 끝: 순정 내비 글자가 우리 색으로 남지 않게\n"
            "  g_arrowWarn = 0;  // MINI: hud_arrow_warn\n", "drawClear")
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_arrow_warn] 적용: 단속 중 과속이면 현재 턴 화살표를 카메라 색으로(끄기 hud_arrow_warn_off)")


if __name__ == "__main__":
    main()
