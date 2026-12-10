#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 길안내 중 카메라·구간단속 경고 때도 턴 방향 그림을 그대로 둔다. hud_mirror 다음.

실차(2026-12-10 밤, v1.6.42): 카메라 경고가 뜨면(hud_adas_oem) 그림 칸이 턴 그림 대신 카메라 아이콘이 되어, 거리 막대와 카메라
글자만 남고 어디로 꺾는지가 사라졌다("바가 뜰 때 방향도 떠야"). 이제 길안내 중에는:
  - 그림 칸: 턴 그림 그대로 + 카메라면 오른쪽 위(x 97..119)에 작은 카메라 아이콘. 구간단속은 그림 칸에 아무것도 더하지 않음.
  - 2번 칸: 카메라 "30 km/h"(과속주의) / 구간 "구간 100 · 평균 93", 3/4번 칸: 카메라·구간까지 거리(예전과 같음).
  - 막대: 카메라 500 m 안 / 구간 남은 거리(예전과 같음).
  - 턴까지 300 m 미만이면 카메라·구간 대신 길안내(턴 거리 글자·막대)가 먼저.
경로가 없을 때(hud_offnavi 카메라 화면)는 예전처럼 그림 칸 가운데 카메라 아이콘 / 큰 평균속도.

사용법: python3 hud_oem_arrow.py <src_dir>
"""
import os
import sys


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_oem_arrow] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_oem_arrow.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    if "g_turnDistReal" in t:
        print("[hud_oem_arrow] 이미 적용됨")
        return
    t = repl(t, "int adasOemMode(AdasView &v) {\n  if (!g_adasOem || !adasView(v))\n    return 0;\n",
             "volatile u32 g_turnDistReal = ~0u;  // MINI: hud_oem_arrow — 이번 안내의 진짜 턴 거리(showRound 가 덮어쓰기 전)\n"
             "int adasOemMode(AdasView &v) {\n  if (!g_adasOem || !adasView(v))\n    return 0;\n"
             "  if (!g_adasOnly && g_turnDistReal < 300)  // MINI: hud_oem_arrow — 턴 300 m 미만은 길안내가 먼저\n    return 0;\n",
             "adasOemMode")
    # g_adasOnly 는 hud_offnavi 가 drawPicture 앞에 extern 으로 선언 — adasOemMode 앞에도 필요
    if "extern bool g_adasOnly;" not in t.split("int adasOemMode(AdasView &v) {")[0]:
        t = t.replace("volatile u32 g_turnDistReal = ~0u;", "extern bool g_adasOnly;\nvolatile u32 g_turnDistReal = ~0u;", 1)
    t = repl(t, "  if (oemM)\n    s.n = 0;\n  // MINI: hud_art",
             "  // MINI: hud_oem_arrow — 카메라·구간이어도 턴 그림은 그대로(경로 없을 땐 아래 g_adasOnly 가 비움)\n  // MINI: hud_art",
             "drawPicture s.n")
    t = repl(t, "  bool artOn = !g_turnOff && !g_adasOnly && !oemM && !high",
             "  bool artOn = !g_turnOff && !g_adasOnly && !high", "artOn")
    t = repl(t, "  u16 item = g_canvasEnd;\n  if (om == 1) {\n    callHB(kSetFillColor, buf, (u8)cWarn);\n",
             "  u16 item = g_canvasEnd;\n"
             "  if (!g_adasOnly) {  // MINI: hud_oem_arrow — 길안내 중: 턴 그림 옆 작은 카메라만(구간은 글자 칸에)\n"
             "    if (om == 1) {\n      callHB(kSetFillColor, buf, (u8)cWarn);\n      adasIcon(buf, item, kIcoCam, 97, 3, 18);\n    }\n"
             "    return;\n  }\n"
             "  if (om == 1) {\n    callHB(kSetFillColor, buf, (u8)cWarn);\n", "drawAdasOem")
    t = repl(t, "    if (v.secLimit > 0)\n      snprintf(g.road, sizeof g.road, \"\\xEA\\xB5\\xAC\\xEA\\xB0\\x84 %d\", v.secLimit);  // 구간 80\n",
             "    if (!g_adasOnly && v.secLimit > 0 && v.secAvg > 0)  // MINI: hud_oem_arrow — 길안내 중엔 평균도 글자로(그림 칸은 턴)\n"
             "      snprintf(g.road, sizeof g.road, \"\\xEA\\xB5\\xAC\\xEA\\xB0\\x84 %d \\xC2\\xB7 \\xED\\x8F\\x89\\xEA\\xB7\\xA0 %d\", v.secLimit, v.secAvg);  // 구간 100 · 평균 93\n"
             "    else if (v.secLimit > 0)\n      snprintf(g.road, sizeof g.road, \"\\xEA\\xB5\\xAC\\xEA\\xB0\\x84 %d\", v.secLimit);  // 구간 80\n",
             "oemOverride sec")
    t = repl(t, "  const Guide *gp = &gIn;\n  {\n    AdasView ov;\n    int om = adasOemMode(ov);\n",
             "  const Guide *gp = &gIn;\n  g_turnDistReal = gIn.dist;  // MINI: hud_oem_arrow\n  {\n    AdasView ov;\n    int om = adasOemMode(ov);\n",
             "showRound")
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_oem_arrow] 적용: 길안내 중 카메라·구간 경고에도 턴 그림 유지")


if __name__ == "__main__":
    main()
