#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI v1.6.49: 차 메뉴 'MINI 6WA 아날로그 계기판 + HUD'(mini_menu.py 가 업스트림 'BMW 6WA cluster', hud_car=6wa 를 고쳐 단 라벨)를
MINI 로 다룬다(hud_mini6wa). 업스트림은 6wa 를 BMW 차로 보고 그림 상자를 BMW 6WA 상자 (70,20)-(170,120) 로 시작했다 — HUD 가
그림 칸 크기(120×72)에 답하면 MINI 상자로 바뀌지만, 답이 없으면 화살표가 HUD 밖에 그려지고 우리 그림(PirouetteFlip 화살표,
g_boxMode == kBoxMini 일 때만)도 꺼졌다. 이제 6wa 도 carMini(): 처음부터 MINI 상자, 6WA 칸 배치(원래와 같음).
'MINI + HUD'(mini_hud)와 다른 점은 다른 HUDTerminal(82/02, 6WB 계기판 쪽)로 복사하지 않는 것뿐 — 아날로그 계기판엔 그 칸이 없음.

사용법: python3 hud_mini6wa.py <src_dir>
"""
import os
import sys

OLD = "bool carMini() {  // a MINI, with or without a HUD\n  return g_car == kCarMini || g_car == kCarMiniHud;\n}\n"
NEW = ("bool carMini() {  // a MINI, with or without a HUD\n"
       "  return g_car == kCarMini || g_car == kCarMiniHud || g_car == kCar6wa;  // MINI: hud_mini6wa — 메뉴 'MINI 6WA 아날로그 계기판 + HUD'\n"
       "}\n")


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_mini6wa.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    if t.count(OLD) != 1:
        raise SystemExit("[hud_mini6wa] 앵커 carMini %d회" % t.count(OLD))
    open(p, "w", encoding="utf-8").write(t.replace(OLD, NEW))
    print("[hud_mini6wa] 적용: hud_car=6wa 도 MINI 상자")


if __name__ == "__main__":
    main()
