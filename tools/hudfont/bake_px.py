#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
bake_px.py — 작은 크기(차선 칸 9/10) 글자를 크기마다 '픽셀 그대로' 미리 만든 표(hudpx_<이름>.h).

왜: 실차(2026-12-13 사진)에서 차선 칸 NOT NORMAL 중 구멍 있는 글자(O O R A)만 안 나왔다(N T N M L 은 나옴).
90 격자 키홀 폴리곤을 12 px 로 줄여 반올림하면 획(약 1 px)의 안·밖 윤곽이 겹치거나 엇갈려 꼬인(자기교차) 다각형이
되고, 계기판은 그런 AddPolygon 을 버린다. 큰 크기(그림 칸)의 키홀은 문제없다(F54, 2026-11-13).

어떻게: 글꼴 윤곽(실수) → 크기 px 로 축소 → shapely set_precision(1 px 격자, 유효한 도형 유지) → 단순화 → 다시 격자.
구멍이 남으면 구멍 꼭짓점과 바깥 꼭짓점을 잇는 가장 짧은, 아무 선과도 안 만나는 다리로 키홀(겹친 꼭짓점은 다리 끝
두 개뿐, 꼬임 없음). 너무 작아 닫힌 구멍은 채운 글자가 된다. 결과는 크기마다 글자당 폴리곤(보통 1개).

출력 형식(u8): kHudPx<S>[] = 크기별 블록. hfPx<S>(char c, int size) → 글자 블록 위치(-1 없음).
블록: [폴리곤 수]([점 수][x,y]*)*, 좌표는 글자 원점(ox, oy)에서의 px(격자 (p*size+45)/90 와 같은 자리).

사용: python3 bake_px.py --suffix L --wght 400 --wdth 100 --extra 24 --sizes 9-22 --out hudpx_lite.h [--preview p.png]
필요: pip install fonttools skia-pathops shapely
"""
import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_hud_font as B  # noqa: E402

from fontTools.ttLib import TTFont  # noqa: E402
from fontTools.varLib import instancer  # noqa: E402
from fontTools.pens.recordingPen import DecomposingRecordingPen  # noqa: E402
from fontTools.pens.boundsPen import BoundsPen  # noqa: E402
import shapely  # noqa: E402
from shapely.geometry import Polygon, MultiPolygon, LineString  # noqa: E402


def grid_contours(wght, wdth, chars):
    f = instancer.instantiateVariableFont(TTFont(B.FONT), {"wdth": wdth, "wght": wght})
    from fontTools.ttLib.removeOverlaps import removeOverlaps
    removeOverlaps(f, glyphNames=[f.getBestCmap()[ord(c)] for c in chars])
    gs = f.getGlyphSet()
    cmap = f.getBestCmap()
    bp = BoundsPen(gs)
    gs[cmap[ord('0')]].draw(bp)
    s = (B.BASE - B.TOP) / bp.bounds[3]
    out = {}
    for ch in chars:
        g = gs[cmap[ord(ch)]]
        rec = DecomposingRecordingPen(gs)
        g.draw(rec)
        cons = [[(x * s * B.TRACK, B.BASE - y * s) for (x, y) in c] for c in B.flatten(rec.value)]
        out[ch] = (g.width * s * B.TRACK, cons)
    return out


def to_shape(cons):
    outers = [c for c in cons if B.area(c) > 0]
    holes = [c for c in cons if B.area(c) <= 0]
    if not outers:
        outers, holes = holes, outers
    polys = []
    for o in outers:
        hs = [h for h in holes if B.inside(h[0], o)]
        polys.append(Polygon(o, hs))
    return shapely.unary_union(polys)


def ring_pts(ring):
    pts = [(int(round(x)), int(round(y))) for x, y in ring.coords]
    if len(pts) > 1 and pts[0] == pts[-1]:
        pts.pop()
    out = []
    for p in pts:
        if not out or out[-1] != p:
            out.append(p)
    if len(out) > 1 and out[0] == out[-1]:
        out.pop()
    return out


def crosses(a, b, rings):
    """다리 ab 가 어떤 링 선분과 끝점 아닌 곳에서 만나거나 겹치면 True."""
    seg = LineString([a, b])
    for r in rings:
        n = len(r)
        for k in range(n):
            e0, e1 = r[k], r[(k + 1) % n]
            if {e0, e1} & {a, b}:
                if seg.overlaps(LineString([e0, e1])) or LineString([e0, e1]).contains(seg) or seg.contains(LineString([e0, e1])):
                    return True
                continue
            if seg.intersects(LineString([e0, e1])):
                return True
    return False


def keyhole_px(poly):
    ext = ring_pts(poly.exterior)
    holes = [ring_pts(h) for h in poly.interiors]
    holes = [h for h in holes if len(h) >= 3]
    cur = list(ext)
    for hi, h in enumerate(holes):
        rings = [ext] + holes
        cands = sorted(((p[0] - q[0]) ** 2 + (p[1] - q[1]) ** 2, i, j)
                       for i, p in enumerate(cur) for j, q in enumerate(h))
        best = None
        for d, i, j in cands:
            a, b = cur[i], h[j]
            if a == b:
                continue
            mid = ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
            if not poly.contains(shapely.Point(mid)):
                continue
            if crosses(a, b, rings):
                continue
            # 앞서 붙인 다리와도 안 만나게: cur 의 다리 선분은 rings 에 이미 꼭짓점으로 들어 있음(같은 링 위)
            best = (i, j)
            break
        if best is None:
            return None
        i, j = best
        hh = h[j:] + h[:j] + [h[j]]
        cur = cur[:i + 1] + hh + cur[i:]
    return cur


def raster(cons, size, thr):
    """글자를 그 크기의 픽셀로(8배 그려 면적 평균, 문턱 thr) → 켜진 픽셀 집합. 대각선으로만 닿은 픽셀은 이어 줌."""
    from PIL import Image, ImageDraw
    Z = 8
    sc = size / 90.0
    W = int(max(x for c in cons for x, _ in c) * sc) + 4
    H = int(max(y for c in cons for _, y in c) * sc) + 4
    img = Image.new("L", (W * Z, H * Z), 0)
    d = ImageDraw.Draw(img)
    outers = [c for c in cons if B.area(c) > 0] or cons
    holes = [c for c in cons if B.area(c) <= 0] if any(B.area(c) > 0 for c in cons) else []
    for c in outers:
        d.polygon([(x * sc * Z, y * sc * Z) for x, y in c], fill=255)
    for c in holes:
        d.polygon([(x * sc * Z, y * sc * Z) for x, y in c], fill=0)
    small = img.resize((W, H), Image.BOX)
    on = {(x, y) for y in range(H) for x in range(W) if small.getpixel((x, y)) >= thr * 255}
    for (x, y) in list(on):  # 대각선만 닿음 → 사이 칸 하나 켬(꼭짓점 하나로 닿는 다각형 방지)
        for dx in (-1, 1):
            if (x + dx, y + 1) in on and (x + dx, y) not in on and (x, y + 1) not in on:
                on.add((x + dx, y) if (x + dx, y - 1) in on or (x + 2 * dx, y) in on else (x, y + 1))
    return on


def slit(on):
    """구멍마다 바깥까지 1 px 줄을 지워 구멍을 바깥과 잇는다 → 구멍 없는 단순 다각형(꼭짓점 안 겹침).
    줄은 구멍에서 곧장 바깥(다른 구멍을 안 지나감)으로, 지우는 픽셀이 가장 적은 쪽(같으면 아래·위·오른쪽·왼쪽 순, 가운데 쪽)."""
    on = set(on)
    for _ in range(8):
        xs = [x for x, _ in on]; ys = [y for _, y in on]
        x0, x1, y0, y1 = min(xs) - 1, max(xs) + 1, min(ys) - 1, max(ys) + 1
        out, st = set(), [(x0, y0)]
        while st:  # 바깥 빈칸(4방향)
            c = st.pop()
            if c in out or c in on or not (x0 <= c[0] <= x1 and y0 <= c[1] <= y1):
                continue
            out.add(c)
            st += [(c[0] + 1, c[1]), (c[0] - 1, c[1]), (c[0], c[1] + 1), (c[0], c[1] - 1)]
        holes = [(x, y) for x in range(x0, x1 + 1) for y in range(y0, y1 + 1) if (x, y) not in on and (x, y) not in out]
        if not holes:
            return on
        hs = set(holes)
        comp, st = set(), [holes[0]]
        while st:
            c = st.pop()
            if c in comp or c not in hs:
                continue
            comp.add(c)
            st += [(c[0] + 1, c[1]), (c[0] - 1, c[1]), (c[0], c[1] + 1), (c[0], c[1] - 1)]
        cx = sum(x for x, _ in comp) / len(comp)
        best = None
        for (x, y) in comp:
            for pri, (dx, dy) in enumerate(((0, 1), (0, -1), (1, 0), (-1, 0))):
                run, px, py = [], x + dx, y + dy
                while (px, py) in on:
                    run.append((px, py)); px += dx; py += dy
                if not run or (px, py) not in out:
                    continue  # 다른 구멍으로 가거나 바로 바깥이 아님
                key = (len(run) + (3 if dx < 0 else 0), pri, abs(x - cx))  # 왼쪽(세로 기둥: B·R·P)은 되도록 안 자름
                if best is None or key < best[0]:
                    best = (key, run)
        if best is None:
            return on
        for c in best[1]:
            on.discard(c)
    return on


def bake_glyph(cons, size, thr=0.42, clip=False):
    on = raster(cons, size, thr)
    if clip:  # 기준선 아래 줄은 버림(얇은 글꼴 문턱을 낮추면 O·R 아래가 한 줄 삐져나옴 → 방위띠 글자 높이 그대로)
        lim = B.BASE * size / 90.0 + 0.5
        on = {(x, y) for x, y in on if y + 1 <= lim}
    for t in (0.3, 0.2, 0.1):  # 작은 점(. :)이 문턱에 다 지워지면 낮춰서 다시
        if on:
            break
        on = raster(cons, size, t)
    if not on:  # 그래도 없으면 글자 가운데 한 픽셀
        sc = size / 90.0
        pts = [p for c in cons for p in c]
        on = {(int(sum(x for x, _ in pts) / len(pts) * sc), int(sum(y for _, y in pts) / len(pts) * sc))}
    on = slit(on)  # v1.6.63: 구멍 → 1 px 틈(키홀 없음: MINI 계기판은 꼭짓점이 겹치는 다각형을 안 그림)
    from shapely.geometry import box
    g = shapely.unary_union([box(x, y, x + 1, y + 1) for x, y in on])
    g2 = g.simplify(0.75, preserve_topology=True)
    if not g2.is_empty and g2.is_valid and g2.area >= 0.6 * g.area:
        g = g2
    parts = [g] if isinstance(g, Polygon) else [p for p in getattr(g, "geoms", []) if isinstance(p, Polygon)]
    out = []
    for p in parts:
        if p.is_empty or p.area < 1:
            continue
        if len(p.interiors):
            raise SystemExit("구멍이 남음(틈 내기 실패)")
        k = ring_pts(p.exterior)
        if len(k) >= 3:
            out.append(k)
    return out


def check(poly):
    """키홀 다각형: 다리 끝 두 점 말고는 꼭짓점이 안 겹치고, 다리 아닌 선분끼리 안 꼬임."""
    n = len(poly)
    if len(set(poly)) != n:
        return False  # v1.6.63: 꼭짓점 겹침 금지(키홀 없음)
    segs = [(poly[k], poly[(k + 1) % n]) for k in range(n)]
    for i in range(n):
        for j in range(i + 2, n):
            if i == 0 and j == n - 1:
                continue
            a, b = segs[i]
            c, d = segs[j]
            if {a, b} == {c, d}:
                continue  # 다리(같은 선분 왕복)
            if B._cross(a, b, c, d):
                return False
    return True


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--suffix", required=True)
    ap.add_argument("--wght", type=int, required=True)
    ap.add_argument("--wdth", type=int, default=100)
    ap.add_argument("--extra", type=int, default=0)
    ap.add_argument("--chars", default="0123456789.:km")
    ap.add_argument("--sizes", default="9-22")
    ap.add_argument("--out", required=True)
    ap.add_argument("--preview")
    ap.add_argument("--clip", action="store_true", help="기준선 아래로 삐진 줄 버림")
    ap.add_argument("--thr", type=float, default=0.42, help="픽셀 켜는 문턱(얇은 글꼴은 0.36: B 가운데 줄·A 가로줄이 살아남)")
    a = ap.parse_args()
    lo, _, hi = a.sizes.partition("-")
    sizes = list(range(int(lo), int(hi or lo) + 1))
    gc = grid_contours(a.wght, a.wdth, a.chars)
    data, idx = [], {}
    stats = {}
    for sz in sizes:
        for ch in a.chars:
            polys = bake_glyph(gc[ch][1], sz, a.thr, a.clip)
            for p in polys:
                assert check(p), (ch, sz, p)
            if ch not in ' ' and not polys:
                raise SystemExit(f'{ch!r} {sz}px: 빈 글자')
                assert len(p) <= 96, (ch, sz, len(p))
            idx[(sz, ch)] = len(data)
            data.append(len(polys))
            for p in polys:
                data.append(len(p))
                for x, y in p:
                    assert 0 <= x <= 255 and 0 <= y <= 255, (ch, sz, x, y)
                    data += [x, y]
            stats[(sz, ch)] = [len(p) for p in polys]
    S = a.suffix
    lines = [f"// 자동 생성(tools/hudfont/bake_px.py --suffix {S} --wght {a.wght} --wdth {a.wdth} --chars {a.chars} --sizes {a.sizes} --thr {a.thr}{" --clip" if a.clip else ""}) — Roboto 외곽선(SIL OFL 1.1).",
             "// 크기마다 픽셀 격자에 맞춘 꼬임 없는 다각형(구멍은 꼭짓점 두 개만 겹치는 키홀). [폴리곤 수]([점 수][x,y]*)*",
             f"static const u8 kHudPx{S}[] = {{"]
    for i in range(0, len(data), 24):
        lines.append("  " + ", ".join(str(v) for v in data[i:i + 24]) + ",")
    lines.append("};")
    lines.append(f"inline int hfPx{S}(char c, int size) {{")
    lines.append("  switch (size) {")
    for sz in sizes:
        lines.append(f"    case {sz}:")
        lines.append("      switch (c) {")
        for ch in a.chars:
            lines.append(f"        case {ord(ch)}: return {idx[(sz, ch)]};  // {ch!r}")
        lines.append("        default: return -1;")
        lines.append("      }")
    lines.append("    default: return -1;")
    lines.append("  }")
    lines.append("}")
    Path(a.out).write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"{a.out}: {len(data)} 바이트, 크기 {sizes[0]}..{sizes[-1]}")
    for sz in (sizes[0], 12, 17, sizes[-1]):
        if (sz, a.chars[0]) in stats:
            print(f"  {sz}px:", " ".join(f"{ch}{stats[(sz, ch)]}" for ch in a.chars))
    if a.preview:
        from PIL import Image, ImageDraw
        Z = 8
        rows = [sz for sz in sizes]
        W = 40 + sum(int(gc[c][0] * max(sizes) / 90 + 4) for c in a.chars) * Z
        img = Image.new("RGB", (W, sum(r + 6 for r in rows) * Z + 20), (10, 12, 16))
        d = ImageDraw.Draw(img)
        yy = 10
        for sz in rows:
            x = 20
            for ch in a.chars:
                p0 = idx[(sz, ch)]
                n = data[p0]
                q = p0 + 1
                for _ in range(n):
                    m = data[q]
                    pts = [(x + data[q + 1 + 2 * t] * Z, yy + data[q + 2 + 2 * t] * Z) for t in range(m)]
                    q += 1 + 2 * m
                    d.polygon(pts, fill=(240, 240, 240))
                x += int((gc[ch][0] * sz / 90) + 3) * Z
            yy += (sz + 6) * Z
        img.save(a.preview)


if __name__ == "__main__":
    main()
