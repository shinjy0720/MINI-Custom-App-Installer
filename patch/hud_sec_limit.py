#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: hud_sec_limit — 구간단속 그림 칸의 작은 제한속도(평균 아래 "/80")를 얇은 글꼴 18 px 로.

실차(2026-12-13 사진): 굵은 글꼴 16 px 는 숫자가 뭉개져 읽기 어려움. '/' 는 글꼴에 없어 원래도 안 나왔으니 뺌.
hud_oem_slots·hud_strip_arrow(g_hfLite)·hud_font_px(크기별 픽셀 표) 다음.
사용법: python3 hud_sec_limit.py <src_dir>
"""
import os
import sys

OLD = """      lm[0] = '/';
      adasNum(lm + 1, (u32)v.secLimit);
      s16 w = hfStrW(lm, 16);
      callHB(kSetFillColor, buf, (u8)cNum);
      adasStr(buf, item, lm, (s16)(60 - w / 2), 44, 16);"""
NEW = """      adasNum(lm, (u32)v.secLimit);  // MINI: hud_sec_limit — 얇은 글꼴 18 px(굵은 16 px 는 뭉개짐)
      g_hfLite = true;
      s16 w = hfStrW(lm, 18);
      callHB(kSetFillColor, buf, (u8)cNum);
      adasStr(buf, item, lm, (s16)(60 - w / 2), 44, 18);
      g_hfLite = false;"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_sec_limit.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    if "hud_sec_limit" in t:
        print("[hud_sec_limit] 이미 적용됨")
        return
    if t.count(OLD) != 1:
        raise SystemExit(f"[hud_sec_limit] 앵커 {t.count(OLD)}회 매칭(1회여야 함)")
    open(p, "w", encoding="utf-8").write(t.replace(OLD, NEW))
    print("[hud_sec_limit] 적용: 구간 제한속도 얇은 글꼴 18 px")


if __name__ == "__main__":
    main()
