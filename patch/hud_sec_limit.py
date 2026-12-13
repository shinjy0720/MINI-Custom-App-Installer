#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: hud_sec_limit — 구간단속 그림 칸: 카메라 아이콘 + 평균속도(작은 제한속도 숫자는 뺌).

실차(2026-12-13 사진): 평균 아래 작은 제한(굵은 16 px)이 뭉개짐. 제한은 글자 칸 '구간 80' 에 이미 있으니 사용자 제안대로
그 자리를 카메라로: 카메라 20 px(x 30..50), 평균 34 px(x 66..105 안, 세 자리면 오른쪽 105 에 맞춤). 색은 둘 다
adasStateColour(안 넘으면 초록, 넘으면 주황). MINI 그림 칸의 보이는 가로 범위는 미측정이라 x 30..105 안에만(v1.6.67).
hud_oem_slots·hud_strip_arrow(g_hfLite)·hud_font_px(크기별 픽셀 표) 다음.
사용법: python3 hud_sec_limit.py <src_dir>
"""
import os
import sys

OLD = """    bool over = v.secAvg > 0 && v.secLimit > 0 && v.secAvg > v.secLimit;
    if (v.secAvg > 0) {
      char av[8];
      adasNum(av, (u32)v.secAvg);
      s16 w = hfStrW(av, 30);
      callHB(kSetFillColor, buf, (u8)(over ? cWarn : camOkColour()));  // MINI: 평균 안 넘으면 초록
      adasStr(buf, item, av, (s16)(60 - w / 2), 8, 30);
    }
    if (v.secLimit > 0) {
      char lm[10];
      lm[0] = '/';
      adasNum(lm + 1, (u32)v.secLimit);
      s16 w = hfStrW(lm, 16);
      callHB(kSetFillColor, buf, (u8)cNum);
      adasStr(buf, item, lm, (s16)(60 - w / 2), 44, 16);
    }"""
NEW = """    // MINI: hud_sec_limit — 제한은 글자 칸에 '구간 80' 으로 이미 나옴 → 그림 칸은 카메라 + 평균(같은 색: 안 넘으면 초록,
    // 넘으면 주황). 작은 제한 숫자(굵은 16 px)는 실차에서 뭉개져 뺌.
    u8 sc = adasStateColour(v, om);
    callHB(kSetFillColor, buf, sc);
    // 보이는 폭: MINI 그림 칸에서 실제로 보이는 가로 범위는 미측정(BMW F80 HUD 는 x 38..104 만 보임) → x 30..105 안에만.
    adasCamRects(buf, item, 30, 26, 20);  // 카메라 20 px: x 30..50, y 26..46 (세 자리 평균도 안 겹치게)
    if (v.secAvg > 0) {
      char av[8];
      adasNum(av, (u32)v.secAvg);
      s16 w = hfStrW(av, 34);
      s16 x = (s16)(82 - w / 2);
      if (x + w > 105) x = (s16)(105 - w);  // 세 자리도 오른쪽 105 안
      adasStr(buf, item, av, x, 19, 34);
    }"""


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
    print("[hud_sec_limit] 적용: 구간단속 그림 칸 = 카메라 + 평균")


if __name__ == "__main__":
    main()
