#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
build_turn_glyphs.py — 기동(턴) 화살표 폴리곤 템플릿 생성기.

내비 표준 기동(직진/좌우/완만/급/대각/유턴/분기/합류/회전교차로/목적지 등)을 '중심선 + 굵기'로
정의하고, 리본(채운 외곽) + 화살촉으로 폴리곤화한다. 카카오내비 등의 실제 아이콘 아트워크를
복제하지 않는다 — 같은 기동 종류를 우리 오리지널 모양으로 그리는 것(기능 동등).

고정된 소수 세트라 외부 데이터 파일 없이 렌더러에 내장(C 헤더)한다. 격자 0..100(중심 50, 위=진행방향).
freestanding 친화: 정수 폴리곤.

사용:
  python3 build_turn_glyphs.py --preview /tmp/turns.svg          # 전종 미리보기
  python3 build_turn_glyphs.py --header tools/turnglyphs/turn_glyphs.h
"""
import argparse
import math
from pathlib import Path

G = 100  # 격자


# ── 중심선 정의(격자 좌표, y 아래로). 끝점에 화살촉. 각 기동: (centerline, head_dir or None, extra) ──
# head_dir: 화살촉이 향하는 방향 각도(도, 0=오른쪽, 90=아래, 270=위). None이면 마지막 세그먼트 방향.
def centerlines():
    S = {}
    # 직진
    S["straight"] = ([(50, 92), (50, 14)], None)
    # 우회전 / 좌회전 (ㄱ자)
    S["right"] = ([(30, 92), (30, 46), (84, 46)], None)
    S["left"] = ([(70, 92), (70, 46), (16, 46)], None)
    # 완만 우/좌 (사선)
    S["slight_right"] = ([(38, 92), (38, 58), (82, 20)], None)
    S["slight_left"] = ([(62, 92), (62, 58), (18, 20)], None)
    # 급 우/좌 (예각: 올라와 아래쪽으로 크게 되꺾기 — 마지막 구간을 길게 해 화살촉이 또렷)
    S["sharp_right"] = ([(38, 86), (38, 38), (80, 74)], None)
    S["sharp_left"] = ([(62, 86), (62, 38), (20, 74)], None)
    # 분기(fork) 우/좌: 갈라지는 두 갈래 중 택한 쪽만 화살표(나머지는 아래 build 에서 가는 리본)
    S["fork_right"] = ([(50, 92), (50, 56), (78, 22)], None)
    S["fork_left"] = ([(50, 92), (50, 56), (22, 22)], None)
    # 대각 우/좌(45도 진출)
    S["diag_right"] = ([(30, 92), (78, 30)], None)
    S["diag_left"] = ([(70, 92), (22, 30)], None)
    # 유턴 우/좌 (반원 + 복귀)
    S["uturn_left"] = (_arc_uturn(left=True), None)
    S["uturn_right"] = (_arc_uturn(left=False), None)
    # 합류 우/좌 (완만히 합쳐짐)
    S["merge_right"] = ([(40, 92), (40, 60), (66, 40), (66, 14)], None)
    S["merge_left"] = ([(60, 92), (60, 60), (34, 40), (34, 14)], None)
    # 목적지(깃발은 head 없이 별도 처리) → 아래서 특수
    return S


def _arc_uturn(left=True):
    # 아래→위로 올라와 반원 돌아 다시 아래로. 끝에서 화살촉 아래로.
    pts = [(62, 92), (62, 46)]
    cx, cy, r = 50, 46, 12
    for a in range(0, 181, 20):
        rad = math.radians(a)
        x = cx + r * math.cos(rad) * (1 if left else -1)
        y = cy - r * math.sin(rad)
        pts.append((x, y))
    pts.append((38 if left else 62, 92))
    return pts


# ── 중심선 → 채운 리본 폴리곤(+화살촉) ──
def stroke_ribbon(center, width, headlen=26, headw=34):
    """center 폴리라인을 굵기 width 리본으로. 마지막 세그먼트에 화살촉 삼각형."""
    pts = [(float(x), float(y)) for x, y in center]
    # 화살촉: 마지막 점을 끝으로, 그 전 방향으로 headlen 만큼 앞에서 몸통 종료
    ex, ey = pts[-1]
    px, py = pts[-2]
    dx, dy = ex - px, ey - py
    L = math.hypot(dx, dy) or 1
    ux, uy = dx / L, dy / L            # 진행 방향
    nx, ny = -uy, ux                   # 법선
    # 몸통 끝(화살촉 밑변 중심)
    bx, by = ex - ux * headlen, ey - uy * headlen
    body = pts[:-1] + [(bx, by)]
    hw = width / 2
    # 좌/우 오프셋 라인
    left_side, right_side = [], []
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
        left_side.append((x + ox * hw, y + oy * hw))
        right_side.append((x - ox * hw, y - oy * hw))
    # 화살촉 삼각형
    head = [(bx + nx * headw / 2, by + ny * headw / 2),
            (ex, ey),
            (bx - nx * headw / 2, by - ny * headw / 2)]
    # 폴리곤: 좌측 전진 → 화살촉 → 우측 후진
    poly = left_side + head + list(reversed(right_side))
    return [(int(round(x)), int(round(y))) for x, y in poly]


def flag_glyph():
    # 목적지 깃발(채운 폴리곤 2개: 기둥 + 삼각기)
    pole = [(44, 90), (50, 90), (50, 16), (44, 16)]
    flag = [(50, 18), (86, 30), (50, 46)]
    return [pole, flag]


def roundabout_glyph(exit_angle_deg):
    """회전교차로: 고리(annulus, even-odd) + 진입(아래) + 진출 화살표(고리 가장자리→바깥, 화살촉 또렷).
    exit_angle_deg: 진출 방향(화면각, 0=오른쪽, 90=아래, 270=위). 직진=270, 우=0, 좌=180."""
    cx, cy, ro, ri = 50, 40, 22, 13
    outer = [(int(round(cx + ro * math.cos(math.radians(a)))), int(round(cy + ro * math.sin(math.radians(a))))) for a in range(0, 360, 15)]
    inner = [(int(round(cx + ri * math.cos(math.radians(a)))), int(round(cy + ri * math.sin(math.radians(a))))) for a in range(0, 360, 15)]
    # 진입: 바닥에서 고리까지(화살촉 없음)
    entry = stroke_ribbon([(50, 94), (50, cy + ro - 2)], 12, headlen=0, headw=1)
    # 진출: 고리 안쪽 가장자리에서 바깥으로 쭉, 화살촉 고리 밖
    rad = math.radians(exit_angle_deg)
    sx, sy = cx + (ri - 1) * math.cos(rad), cy + (ri - 1) * math.sin(rad)
    ex, ey = cx + (ro + 16) * math.cos(rad), cy + (ro + 16) * math.sin(rad)
    out = stroke_ribbon([(sx, sy), (ex, ey)], 12, headlen=16, headw=26)
    return {"evenodd": [outer, inner], "fill": [entry, out]}


def fork_other_branch(name):
    """분기에서 택하지 않은 갈래(가는 리본, 화살촉 없음)."""
    if name == "fork_right":
        c = [(50, 56), (22, 24)]
    else:
        c = [(50, 56), (78, 24)]
    return stroke_ribbon(c, 8, headlen=0, headw=1)


def overpass_glyph(up=True):
    """고가도로(위로)/지하차도(아래로): 진행 화살표 + 경사 램프 표현.
    고가=위로 솟는 사선 화살표 + 아래 수평 도로선, 지하=아래로 꺼졌다 올라오는 사선 + 위 덮개선."""
    if up:
        arrow = stroke_ribbon([(34, 88), (34, 58), (76, 20)], 15)   # 올라가는 램프
        road = [(8, 92), (92, 92), (92, 86), (8, 86)]               # 하부 도로선
        return {"fill": [road, arrow]}
    else:
        arrow = stroke_ribbon([(24, 24), (50, 58), (50, 88)], 15)   # 내려갔다 진행
        cover = [(8, 20), (92, 20), (92, 14), (8, 14)]              # 상부 덮개(터널 입구)
        return {"fill": [cover, arrow]}


def tollgate_glyph():
    """톨게이트(요금소): 차단바(수평 막대) 사이로 직진 화살표."""
    arrow = stroke_ribbon([(50, 90), (50, 16)], 14)
    bar_l = [(6, 44), (34, 44), (34, 54), (6, 54)]
    bar_r = [(66, 44), (94, 44), (94, 54), (66, 54)]
    booth_l = [(10, 54), (22, 54), (22, 78), (10, 78)]
    booth_r = [(78, 54), (90, 54), (90, 78), (78, 78)]
    return {"fill": [bar_l, bar_r, booth_l, booth_r, arrow]}


def ploop_glyph():
    """P턴(좌회전 대신 우측 루프 후 직진 횡단): 우측으로 돌아 되돌아오는 루프 화살표."""
    pts = [(46, 92), (46, 60)]
    cx, cy, r = 62, 48, 16
    for a in range(200, -140, -25):   # 시계방향 큰 루프
        rad = math.radians(a)
        pts.append((cx + r * math.cos(rad), cy + r * math.sin(rad)))
    pts.append((34, 44))
    return {"fill": [stroke_ribbon(pts, 11, headlen=15, headw=24)]}


def build():
    glyphs = {}
    S = centerlines()
    for name, (center, _) in S.items():
        glyphs[name] = {"fill": [stroke_ribbon(center, 16)]}
    # 분기: 택한 갈래(화살표) + 나머지 갈래(가는 리본)
    for fk in ("fork_left", "fork_right"):
        glyphs[fk]["fill"].append(fork_other_branch(fk))
    glyphs["destination"] = {"fill": flag_glyph()}
    # 회전교차로: 진출 각도(화면각). 직진=270(위), 우=0, 좌=180, 1/2/3출구=우측부터
    glyphs["roundabout"] = roundabout_glyph(270)
    glyphs["roundabout_right"] = roundabout_glyph(0)
    glyphs["roundabout_left"] = roundabout_glyph(180)
    # 진출은 진입(바닥) 반대편 상단 호에만. 1출구=우측 앞, 2출구=직진, 3출구=좌측 앞
    glyphs["roundabout_ex1"] = roundabout_glyph(340)   # 1출구(우측 앞 위)
    glyphs["roundabout_ex2"] = roundabout_glyph(285)   # 2출구(거의 직진)
    glyphs["roundabout_ex3"] = roundabout_glyph(225)   # 3출구(좌측 앞 위)
    glyphs["overpass"] = overpass_glyph(up=True)
    glyphs["underpass"] = overpass_glyph(up=False)
    glyphs["tollgate"] = tollgate_glyph()
    glyphs["ploop"] = ploop_glyph()
    return glyphs


ORDER = ["straight", "left", "right", "slight_left", "slight_right", "sharp_left", "sharp_right",
         "diag_left", "diag_right", "uturn_left", "uturn_right", "merge_left", "merge_right",
         "fork_left", "fork_right", "roundabout", "roundabout_left", "roundabout_right",
         "roundabout_ex1", "roundabout_ex2", "roundabout_ex3",
         "overpass", "underpass", "tollgate", "ploop", "destination"]
LABEL = {"straight": "직진", "left": "좌회전", "right": "우회전", "slight_left": "완만좌", "slight_right": "완만우",
         "sharp_left": "급좌", "sharp_right": "급우", "diag_left": "대각좌", "diag_right": "대각우",
         "uturn_left": "좌유턴", "uturn_right": "우유턴", "merge_left": "좌합류", "merge_right": "우합류",
         "fork_left": "좌분기", "fork_right": "우분기",
         "roundabout": "회전직진", "roundabout_left": "회전좌", "roundabout_right": "회전우",
         "roundabout_ex1": "회전1출구", "roundabout_ex2": "회전2출구", "roundabout_ex3": "회전3출구",
         "overpass": "고가도로", "underpass": "지하차도", "tollgate": "톨게이트", "ploop": "P턴", "destination": "목적지"}


def preview_svg(glyphs, path, cell=120, cols=6):
    items = [n for n in ORDER if n in glyphs]
    rows = (len(items) + cols - 1) // cols
    W, H = cols * cell, rows * cell + 10
    out = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">',
           f'<rect width="{W}" height="{H}" fill="#050505"/>']
    for i, name in enumerate(items):
        cx = (i % cols) * cell + 10
        cy = (i // cols) * cell + 10
        s = (cell - 30) / G
        g = glyphs[name]
        for c in g.get("fill", []):
            pts = " ".join(f"{cx + x * s:.1f},{cy + y * s:.1f}" for x, y in c)
            out.append(f'<polygon points="{pts}" fill="#F2A22C"/>')
        if "evenodd" in g:
            d = []
            for c in g["evenodd"]:
                d.append("M" + " L".join(f"{cx + x * s:.1f},{cy + y * s:.1f}" for x, y in c) + "Z")
            out.append(f'<path d="{" ".join(d)}" fill="#F2A22C" fill-rule="evenodd"/>')
        out.append(f'<text x="{cx + (cell - 30) * s * 0 + (cell - 20) / 2}" y="{cy + cell - 20}" '
                   f'fill="#9aa0aa" font-family="sans-serif" font-size="12" text-anchor="middle">{LABEL.get(name, name)}</text>')
    out.append("</svg>")
    Path(path).write_text("\n".join(out), encoding="utf-8")


def emit_header(glyphs, path):
    lines = ["// 자동 생성(build_turn_glyphs.py). 기동 화살표 폴리곤(freestanding, 정수, 격자 0..100).",
             f"#define TG_GRID {G}",
             "typedef struct { const char* name; unsigned char nPoly, evenodd, polyOff; } TgGlyph;",
             "typedef struct { unsigned char nPt, ptOff; } TgPoly;"]
    pts, polys, rows = [], [], []
    for name in ORDER:
        if name not in glyphs:
            continue
        g = glyphs[name]
        poff = len(polys)
        allc = list(g.get("fill", [])) + list(g.get("evenodd", []))
        for c in allc:
            ps = len(pts)
            for (x, y) in c:
                pts.append((max(0, min(255, x)), max(0, min(255, y))))
            polys.append((len(c), ps))
        rows.append((name, len(allc), 1 if "evenodd" in g else 0, poff))
    lines.append("static const unsigned char tgPts[][2]={" + ",".join("{%d,%d}" % p for p in pts) + "};")
    lines.append("static const TgPoly tgPoly[]={" + ",".join("{%d,%d}" % p for p in polys) + "};")
    lines.append("static const TgGlyph tgGlyph[]={" +
                 ",".join('{"%s",%d,%d,%d}' % r for r in rows) + "};")
    lines.append(f"#define TG_NGLYPH {len(rows)}")
    Path(path).write_text("\n".join(lines) + "\n", encoding="utf-8")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--preview")
    ap.add_argument("--header")
    a = ap.parse_args()
    glyphs = build()
    if a.preview:
        preview_svg(glyphs, a.preview)
        print("preview →", a.preview)
    if a.header:
        emit_header(glyphs, a.header)
        print("header →", a.header)
    # 폴리곤/점 요약
    for n in ORDER:
        if n in glyphs:
            g = glyphs[n]
            allc = list(g.get("fill", [])) + list(g.get("evenodd", []))
            print(f"  {LABEL.get(n,n)}: {len(allc)} 폴리곤, {sum(len(c) for c in allc)} 점")


if __name__ == "__main__":
    main()
