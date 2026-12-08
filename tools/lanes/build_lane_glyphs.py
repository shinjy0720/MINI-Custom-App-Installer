#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
build_lane_glyphs.py — T맵 스타일 차선/추천차선 안내 글리프.

각 차로가 허용하는 방향(직진/좌/우/좌유턴 등, 조합 가능)을 한 셀 안에 작은 화살표로 그린다.
추천 차로는 흰색(밝게), 비추천 차로는 회색. 하단 차선 띠로 조립.

차로 방향 코드: S 직진, L 좌회전, R 우회전, l 완만좌, r 완만우, U 좌유턴, u 우유턴.
한 차로는 여러 방향 조합 가능(예: "SR" = 직진+우회전).

사용:
  python3 build_lane_glyphs.py --preview /tmp/lanes.svg
  python3 build_lane_glyphs.py --strip "L,SL,S,SR,R" --rec 2,3 --preview /tmp/lane1.svg
  python3 build_lane_glyphs.py --header tools/lanes/lane_glyphs.h
"""
import argparse
import math
from pathlib import Path

CELL_W = 44          # 차로 셀 너비(격자)
CELL_H = 64          # 차로 셀 높이
# 3단계 색: 추천차로=초록, 주행가능차로=흰색, 나머지=회색
GREEN = "#5FC63C"    # 추천(권장) 차로
WHITE = "#F3F3F3"    # 주행 가능 차로(내 기동 가능하지만 권장은 아님)
GREY = "#5f6b76"     # 나머지(내 방향 아님)


def _stroke(center, width, headlen=14, headw=20):
    pts = [(float(x), float(y)) for x, y in center]
    ex, ey = pts[-1]
    px, py = pts[-2]
    dx, dy = ex - px, ey - py
    L = math.hypot(dx, dy) or 1
    ux, uy = dx / L, dy / L
    nx, ny = -uy, ux
    bx, by = ex - ux * headlen, ey - uy * headlen
    body = pts[:-1] + [(bx, by)]
    hw = width / 2
    left, right = [], []
    for i, (x, y) in enumerate(body):
        if i == 0:
            tx, ty = body[1][0] - x, body[1][1] - y
        elif i == len(body) - 1:
            tx, ty = x - body[i - 1][0], y - body[i - 1][1]
        else:
            ax, ay = x - body[i - 1][0], y - body[i - 1][1]
            bx2, by2 = body[i + 1][0] - x, body[i + 1][1] - y
            la = math.hypot(ax, ay) or 1
            lb = math.hypot(bx2, by2) or 1
            tx, ty = ax / la + bx2 / lb, ay / la + by2 / lb
        tl = math.hypot(tx, ty) or 1
        tx, ty = tx / tl, ty / tl
        ox, oy = -ty, tx
        left.append((x + ox * hw, y + oy * hw))
        right.append((x - ox * hw, y - oy * hw))
    head = [(bx + nx * headw / 2, by + ny * headw / 2), (ex, ey), (bx - nx * headw / 2, by - ny * headw / 2)]
    poly = left + head + list(reversed(right))
    return [(int(round(x)), int(round(y))) for x, y in poly]


# 공통 축 + 분기 가지 구조로 깔끔하게. 격자 CELL_W×CELL_H, 밑동 중앙 bx, 분기점 BR.
BX = CELL_W / 2
BASE_Y = CELL_H - 5
BR_Y = 30            # 분기점 높이(여기서 좌/우/직진이 갈라짐)
LW = 5               # 획 굵기(가늘게 — T맵 스타일)
HL, HW = 10, 12      # 화살촉 길이/폭(작고 깔끔한 삼각형)


def _shaft():
    # 밑동 → 분기점(화살촉 없음). 모든 조합의 공통 기둥.
    return _stroke([(BX, BASE_Y), (BX, BR_Y)], LW, headlen=0, headw=1)


def _bez(p0, p1, p2, n=10):
    """2차 베지어 샘플(곡선 중심선)."""
    out = []
    for i in range(1, n + 1):
        t = i / n
        mt = 1 - t
        out.append((mt * mt * p0[0] + 2 * mt * t * p1[0] + t * t * p2[0],
                    mt * mt * p0[1] + 2 * mt * t * p1[1] + t * t * p2[1]))
    return out


def _arm(code):
    # T맵 스타일: 직진은 수직, 좌/우회전은 올라가다 끝만 부드럽게 휘어 대각 화살촉.
    if code == "S":
        return _stroke([(BX, BR_Y + 2), (BX, 7)], LW, HL, HW)
    if code == "L":                     # 좌회전: 위로 올라가 90도 좌로 꺾고 화살촉 수평 좌향
        return _stroke([(BX, BASE_Y - 2), (BX, 18), (8, 18)], LW, HL, HW)
    if code == "R":
        return _stroke([(BX, BASE_Y - 2), (BX, 18), (CELL_W - 8, 18)], LW, HL, HW)
    if code == "l":                     # 완만좌(완만한 대각)
        c = [(BX, BASE_Y - 2), (BX, 40)] + _bez((BX, 40), (BX - 4, 26), (12, 16), n=12)
        return _stroke(c, LW, HL, HW)
    if code == "r":
        c = [(BX, BASE_Y - 2), (BX, 40)] + _bez((BX, 40), (BX + 4, 26), (CELL_W - 12, 16), n=12)
        return _stroke(c, LW, HL, HW)
    return _stroke([(BX, BR_Y + 2), (BX, 7)], LW, HL, HW)


def _uturn(left=True, cx=None, cy=22, r=8, top=None):
    """차로 유턴: 한쪽 올라와 윗반원 돌아 반대쪽 내려가 화살촉 아래.
    cx: 반원 중심 x(없으면 셀 중앙). 조합일 때 옆으로 빼서 기둥과 안 겹치게."""
    if cx is None:
        cx = BX
    if top is None:
        top = BASE_Y
    up_x = cx + r if left else cx - r
    dn_x = cx - r if left else cx + r
    pts = [(up_x, top), (up_x, cy)]
    pts += _arc(cx, cy, r, 0, -180, 20) if left else _arc(cx, cy, r, 180, 360, 20)
    pts.append((dn_x, top - 6))
    return _stroke(pts, LW, HL, HW)


def _arc(cx, cy, r, a0, a1, step):
    pts, a = [], a0
    d = step if a1 >= a0 else -step
    while (a <= a1) if d > 0 else (a >= a1):
        pts.append((cx + r * math.cos(math.radians(a)), cy + r * math.sin(math.radians(a))))
        a += d
    pts.append((cx + r * math.cos(math.radians(a1)), cy + r * math.sin(math.radians(a1))))
    return pts


MID_Y = 40           # 조합일 때 좌/우 가지가 기둥에서 갈라지는 중단 높이


def _straight():
    return _stroke([(BX, BASE_Y - 2), (BX, 7)], LW, HL, HW)


def _branch(code):
    """조합용: 직진 기둥 '중단부'에서 좌/우로 90도 꺾어 뻗는 짧은 가지(화살촉 수평)."""
    if code in ("L", "l"):
        c = [(BX, MID_Y), (8, MID_Y)]
    else:
        c = [(BX, MID_Y), (CELL_W - 8, MID_Y)]
    return _stroke(c, LW, HL, HW)


def lane_cell(codes):
    """한 차로 조합 → 폴리곤. 직진이 있으면 기둥(직진)+중단 가지, 없으면 단독 곡선 화살표."""
    s = "S" in codes
    turns = [c for c in codes if c in ("L", "R", "l", "r")]
    uts = [c for c in codes if c in ("U", "u")]
    polys = []
    if s:
        polys.append(_straight())                 # 직진 기둥(머리 위)
        for c in turns:
            polys.append(_branch(c))              # 중단부 좌/우 가지
    elif turns:
        if len(turns) == 1:
            polys.append(_arm(turns[0]))          # 단독 좌/우회전(+유턴): 전체 90도 꺾임
        else:
            polys.append(_stroke([(BX, BASE_Y - 2), (BX, 28)], LW, 0, 1))  # 짧은 기둥
            for c in turns:
                polys.append(_branch(c))
    combo = s or turns          # 다른 방향과 함께면 유턴을 작게·옆으로
    for c in uts:
        left = (c == "U")
        if combo:
            cx = BX - 11 if left else BX + 11     # 기둥 옆으로 빼기
            polys.append(_uturn(left, cx=cx, cy=30, r=6, top=BASE_Y))
        else:
            polys.append(_uturn(left))            # 단독: 중앙 큰 유턴
    if not polys:
        polys = [_straight()]
    return polys


LANE_TYPES = ["S", "L", "R", "U", "u",
              "SL", "SR", "LR", "SLR",
              "LU", "Ru", "SU", "Su", "SLU",
              "l", "r"]
LANE_LABEL = {"S": "직진", "L": "좌회전", "R": "우회전", "U": "좌유턴", "u": "우유턴",
              "SL": "직진+좌회전", "SR": "직진+우회전", "LR": "좌회전+우회전", "SLR": "직진+좌+우",
              "LU": "좌회전+좌유턴", "Ru": "우회전+우유턴", "SU": "직진+좌유턴", "Su": "직진+우유턴",
              "SLU": "직진+좌+좌유턴", "l": "완만좌", "r": "완만우"}


def strip_svg(lanes, rec, ok, out, cell_px=64):
    """T맵 스타일 차선 띠: 연속 바 + 차로 사이 점선 구분선 + 곡선 화살표.
    rec: 추천(초록) 1-base, ok: 주행가능(흰색) 1-base, 나머지 회색."""
    n = len(lanes)
    pad = int(cell_px * 0.16)
    sx = (cell_px - 2 * pad) / CELL_W
    sy = (cell_px - 2 * pad) / CELL_H
    W, H = n * cell_px, cell_px
    s = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">']
    # 연속 바 배경
    s.append(f'<rect x="0" y="0" width="{W}" height="{H}" rx="7" fill="#0a0a0b"/>')
    # 추천 차로 배경 살짝 강조
    for i, codes in enumerate(lanes):
        if (i + 1) in rec:
            s.append(f'<rect x="{i*cell_px+1}" y="1" width="{cell_px-2}" height="{H-2}" rx="5" fill="#13251a"/>')
    # 차로 사이 점선 구분선
    for i in range(1, n):
        x = i * cell_px
        s.append(f'<line x1="{x}" y1="{int(H*0.16)}" x2="{x}" y2="{int(H*0.84)}" '
                 f'stroke="#454b52" stroke-width="1.4" stroke-dasharray="4 4"/>')
    # 화살표
    for i, codes in enumerate(lanes):
        x0 = i * cell_px + pad
        ln = i + 1
        col = GREEN if ln in rec else (WHITE if ln in ok else GREY)
        for poly in lane_cell(codes):
            pts = " ".join(f"{x0 + x*sx:.1f},{pad + y*sy:.1f}" for x, y in poly)
            s.append(f'<polygon points="{pts}" fill="{col}"/>')
    s.append("</svg>")
    Path(out).write_text("\n".join(s), encoding="utf-8")


def catalog_svg(out, cell_px=96, cols=6):
    rows = (len(LANE_TYPES) + cols - 1) // cols
    W, H = cols * cell_px, rows * (cell_px + 22)
    sx = (cell_px - 20) / CELL_W
    sy = (cell_px - 20) / CELL_H
    s = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">',
         f'<rect width="{W}" height="{H}" fill="#0b0f14"/>']
    for i, t in enumerate(LANE_TYPES):
        cx = (i % cols) * cell_px
        cy = (i // cols) * (cell_px + 22)
        s.append(f'<rect x="{cx+4}" y="{cy+4}" width="{cell_px-8}" height="{cell_px-8}" rx="6" fill="#131a22"/>')
        for poly in lane_cell(list(t)):
            pts = " ".join(f"{cx + 10 + x*sx:.1f},{cy + 10 + y*sy:.1f}" for x, y in poly)
            s.append(f'<polygon points="{pts}" fill="{WHITE}"/>')
        s.append(f'<text x="{cx + cell_px/2}" y="{cy + cell_px + 14}" fill="#9aa0aa" '
                 f'font-family="sans-serif" font-size="13" text-anchor="middle">{LANE_LABEL.get(t,t)}</text>')
    s.append("</svg>")
    Path(out).write_text("\n".join(s), encoding="utf-8")


def emit_header(path):
    # 렌더러: 공통 축(shaft) + 방향별 가지(arm)를 조합해 그린다.
    lines = ["// 자동 생성(build_lane_glyphs.py). 차선 방향 화살표 폴리곤(freestanding, 정수).",
             f"#define LN_W {CELL_W}", f"#define LN_H {CELL_H}",
             "typedef struct { char code; unsigned char nPt, ptOff; } LnArm;"]
    pts, rows = [], []

    def add(code, poly):
        off = len(pts)
        for (x, y) in poly:
            pts.append((max(0, min(255, int(round(x)))), max(0, min(255, int(round(y))))))
        rows.append((code, len(poly), off))

    add("|", _shaft())   # '|' = 공통 축
    for c in ["S", "L", "R", "l", "r"]:
        add(c, _arm(c))
    add("U", _uturn(left=True))
    add("u", _uturn(left=False))
    lines.append("static const unsigned char lnPts[][2]={" + ",".join("{%d,%d}" % p for p in pts) + "};")
    lines.append("static const LnArm lnArm[]={" + ",".join("{'%s',%d,%d}" % r for r in rows) + "};")
    lines.append(f"#define LN_NARM {len(rows)}")
    Path(path).write_text("\n".join(lines) + "\n", encoding="utf-8")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--preview")
    ap.add_argument("--strip")
    ap.add_argument("--rec", default="", help="추천차로(초록) 1-base, 쉼표")
    ap.add_argument("--ok", default="", help="주행가능차로(흰색) 1-base, 쉼표")
    ap.add_argument("--header")
    a = ap.parse_args()
    if a.strip:
        lanes = [list(x) for x in a.strip.split(",")]
        rec = {int(x) for x in a.rec.split(",") if x.strip()}
        ok = {int(x) for x in a.ok.split(",") if x.strip()}
        strip_svg(lanes, rec, ok, a.preview or "/tmp/lane.svg")
        print("strip →", a.preview or "/tmp/lane.svg")
    elif a.preview:
        catalog_svg(a.preview)
        print("catalog →", a.preview)
    if a.header:
        emit_header(a.header)
        print("header →", a.header)


if __name__ == "__main__":
    main()
