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
LW = 9               # 획 굵기
HL, HW = 12, 17      # 화살촉 길이/폭


def _shaft():
    # 밑동 → 분기점(화살촉 없음). 모든 조합의 공통 기둥.
    return _stroke([(BX, BASE_Y), (BX, BR_Y)], LW, headlen=0, headw=1)


def _arm(code):
    if code == "S":                     # 직진: 분기점 → 꼭대기
        return _stroke([(BX, BR_Y + 2), (BX, 7)], LW, HL, HW)
    if code == "L":                     # 좌회전: 올라가 좌로 꺾어 화살촉 좌향
        return _stroke([(BX, BR_Y + 2), (BX, 20), (9, 20)], LW, HL, HW)
    if code == "R":
        return _stroke([(BX, BR_Y + 2), (BX, 20), (CELL_W - 9, 20)], LW, HL, HW)
    if code == "l":                     # 완만좌: 분기점에서 좌상 대각
        return _stroke([(BX, BR_Y + 2), (9, 9)], LW, HL, HW)
    if code == "r":
        return _stroke([(BX, BR_Y + 2), (CELL_W - 9, 9)], LW, HL, HW)
    return _stroke([(BX, BR_Y + 2), (BX, 7)], LW, HL, HW)


def _uturn(left=True):
    """차로 유턴(독립 글리프): 한쪽 올라와 윗반원 돌아 반대쪽 내려가 화살촉 아래."""
    r = 8
    up_x = BX + r if left else BX - r
    dn_x = BX - r if left else BX + r
    cy = 22
    pts = [(up_x, BASE_Y), (up_x, cy)]
    pts += _arc(BX, cy, r, 0, -180, 20) if left else _arc(BX, cy, r, 180, 360, 20)
    pts.append((dn_x, BASE_Y - 8))
    return _stroke(pts, 8, 11, 16)


def _arc(cx, cy, r, a0, a1, step):
    pts, a = [], a0
    d = step if a1 >= a0 else -step
    while (a <= a1) if d > 0 else (a >= a1):
        pts.append((cx + r * math.cos(math.radians(a)), cy + r * math.sin(math.radians(a))))
        a += d
    pts.append((cx + r * math.cos(math.radians(a1)), cy + r * math.sin(math.radians(a1))))
    return pts


def lane_cell(codes):
    """한 차로의 허용 방향 조합 → 폴리곤 목록(공통 축 + 가지). 유턴은 독립 글리프."""
    if codes == ["U"]:
        return [_uturn(left=True)]
    if codes == ["u"]:
        return [_uturn(left=False)]
    polys = [_shaft()]
    for c in codes:
        if c == "U":
            polys.append(_uturn(left=True))
        elif c == "u":
            polys.append(_uturn(left=False))
        else:
            polys.append(_arm(c))
    return polys


LANE_TYPES = ["S", "L", "R", "l", "r", "U", "u", "SL", "SR", "LR", "SLR", "SU"]
LANE_LABEL = {"S": "직진", "L": "좌회전", "R": "우회전", "l": "완만좌", "r": "완만우", "U": "좌유턴", "u": "우유턴",
              "SL": "직진+좌", "SR": "직진+우", "LR": "좌+우", "SLR": "직+좌+우", "SU": "직진+좌유턴"}


def strip_svg(lanes, rec, ok, out, cell_px=72, pad=6):
    """차선 띠 SVG. lanes: [codes...]; rec: 추천(초록) 1-base 집합; ok: 주행가능(흰색) 1-base 집합.
    rec 도 아니고 ok 도 아니면 회색."""
    n = len(lanes)
    sx = (cell_px - 2 * pad) / CELL_W
    sy = (cell_px - 2 * pad) / CELL_H
    W = n * cell_px
    H = cell_px + 8
    out_s = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">',
             f'<rect width="{W}" height="{H}" fill="#0b0f14"/>']
    for i, codes in enumerate(lanes):
        x0 = i * cell_px + pad
        ln = i + 1
        if ln in rec:
            col = GREEN
        elif ln in ok:
            col = WHITE
        else:
            col = GREY
        if ln in rec:   # 추천 하이라이트 박스(초록 톤)
            out_s.append(f'<rect x="{i*cell_px+2}" y="2" width="{cell_px-4}" height="{cell_px}" rx="6" '
                         f'fill="#163a1a" stroke="#4CA83A" stroke-width="1"/>')
        for poly in lane_cell(codes):
            pts = " ".join(f"{x0 + x*sx:.1f},{4 + y*sy:.1f}" for x, y in poly)
            out_s.append(f'<polygon points="{pts}" fill="{col}"/>')
    out_s.append("</svg>")
    Path(out).write_text("\n".join(out_s), encoding="utf-8")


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
