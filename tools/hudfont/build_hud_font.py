#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
build_hud_font.py — HUD 캔버스 숫자용 외곽선 폴리곤 표(hudfont.h) 생성기.

예전 캔버스 숫자는 직선 획을 토막으로 이어 그려(0=팔각형, 이음매 홈) 작은 크기에서 읽기 어려웠고,
글리프 폭(~48/90)이 글자 간격(46/90)보다 커서 글자끼리 겹쳤다. 이 도구는 실제 글꼴(Roboto Condensed,
SIL OFL 1.1)의 외곽선을 빌드 시 미리 폴리곤으로 바꿔 렌더러에 표로 넣는다(런타임은 정수 좌표만 배치).

- 격자: 기존 획 글리프와 같은 세로 기준(숫자 윗선 y=8, 기준선 y=84, 0..90). 그래서 배치값(크기)이 그대로 맞는다.
- 구멍(0 4 6 8 9 등)은 짝홀(even-odd) 채우기에 기대지 않는다. 구멍 윤곽을 바깥 윤곽에 폭 0인 다리로 이어
  "키홀" 단일 폴리곤으로 만든다. 클러스터는 비볼록 단일 폴리곤을 채우는 것이 실차에서 확인됐다(F54, 2026-11-13).
- 글자당 폴리곤 1개(':' 은 점 2개라 2개). 점 수 상한 96(kPolyPts).

필요: pip install fonttools skia-pathops
사용:  python3 build_hud_font.py --out hudfont.h [--preview preview.png]
"""
import argparse, math, sys
from pathlib import Path

from fontTools.ttLib import TTFont
from fontTools.varLib import instancer
from fontTools.pens.recordingPen import DecomposingRecordingPen

FONT = "/usr/share/fonts/truetype/google-fonts/ofl/roboto/Roboto[wdth,wght].ttf"
CHARS = "0123456789.:km"
TOP, BASE = 8, 84            # 숫자 윗선/기준선(격자)
TRACK = 0.93                 # 글자 간격 배율(오른쪽 끝 영역에 들어가도록 약간 좁힘, 잉크는 안 겹침)
WDTH = 75                    # --wdth: 75 Condensed, 100 보통
EXTRA = 0                    # --extra: 글자 사이에 더할 간격(격자 단위, 90 = 글자 크기)
TOL = 0.8                    # 단순화 허용오차(격자 단위)
MAXPTS = 96


def flatten(rec, steps=8):
    """RecordingPen 값 → 닫힌 윤곽 목록(점 리스트, 폰트 단위). TrueType 2차 베지어 평탄화."""
    contours, cur, start = [], [], None

    def qpt(p0, p1, p2, t):
        return ((1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0],
                (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1])

    def cpt(p0, p1, p2, p3, t):
        u = 1 - t
        return (u ** 3 * p0[0] + 3 * u * u * t * p1[0] + 3 * u * t * t * p2[0] + t ** 3 * p3[0],
                u ** 3 * p0[1] + 3 * u * u * t * p1[1] + 3 * u * t * t * p2[1] + t ** 3 * p3[1])

    for op, args in rec:
        if op == "moveTo":
            cur = [args[0]]; start = args[0]
        elif op == "lineTo":
            cur.append(args[0])
        elif op == "qCurveTo":
            pts = list(args)
            p0 = cur[-1]
            # 암시적 중간점 처리
            offs, on = pts[:-1], pts[-1]
            if on is None:
                offs = pts[:-1]; on = None
            seq = []
            for i, c in enumerate(offs):
                nxt = offs[i + 1] if i + 1 < len(offs) else on
                if i + 1 < len(offs):
                    nxt = ((c[0] + offs[i + 1][0]) / 2, (c[1] + offs[i + 1][1]) / 2)
                seq.append((c, nxt))
            for c, e in seq:
                for k in range(1, steps + 1):
                    cur.append(qpt(p0, c, e, k / steps))
                p0 = e
        elif op == "curveTo":
            p0 = cur[-1]
            c1, c2, e = args
            for k in range(1, steps + 1):
                cur.append(cpt(p0, c1, c2, e, k / steps))
        elif op in ("closePath", "endPath"):
            if len(cur) > 1 and cur[0] == cur[-1]:
                cur.pop()
            if len(cur) >= 3:
                contours.append(cur)
            cur = []
    return contours


def area(c):
    return sum(c[i][0] * c[(i + 1) % len(c)][1] - c[(i + 1) % len(c)][0] * c[i][1] for i in range(len(c))) / 2


def inside(p, c):
    x, y = p; r = False
    for i in range(len(c)):
        x1, y1 = c[i]; x2, y2 = c[(i + 1) % len(c)]
        if (y1 > y) != (y2 > y) and x < (x2 - x1) * (y - y1) / (y2 - y1) + x1:
            r = not r
    return r


def rdp(pts, tol):
    if len(pts) < 3:
        return pts
    a, b = pts[0], pts[-1]
    dx, dy = b[0] - a[0], b[1] - a[1]; L = math.hypot(dx, dy) or 1e-9
    best, bi = -1, 0
    for i in range(1, len(pts) - 1):
        d = abs(dy * (pts[i][0] - a[0]) - dx * (pts[i][1] - a[1])) / L
        if d > best:
            best, bi = d, i
    if best <= tol:
        return [a, b]
    return rdp(pts[:bi + 1], tol)[:-1] + rdp(pts[bi:], tol)


def rdp_closed(c, tol):
    # 시작점에서 가장 먼 점을 두 번째 앵커로(닫힌 윤곽이 퇴화하지 않게)
    i0 = 0
    far = max(range(len(c)), key=lambda i: (c[i][0] - c[0][0]) ** 2 + (c[i][1] - c[0][1]) ** 2)
    a = rdp(c[i0:far + 1], tol)
    b = rdp(c[far:] + [c[0]], tol)
    out = a[:-1] + b[:-1]
    return out


def _cross(a, b, c, d):
    """선분 ab 와 cd 가 끝점이 아닌 곳에서 만나면 True."""
    if a in (c, d) or b in (c, d):
        return False
    def o(p, q, r):
        v = (q[0] - p[0]) * (r[1] - p[1]) - (q[1] - p[1]) * (r[0] - p[0])
        return (v > 1e-9) - (v < -1e-9)
    o1, o2, o3, o4 = o(a, b, c), o(a, b, d), o(c, d, a), o(c, d, b)
    return o1 * o2 < 0 and o3 * o4 < 0


def keyhole(outer, holes):
    """구멍들을 바깥 윤곽에 폭 0 다리로 이어 단일 폴리곤으로. 다리는 어떤 윤곽선과도 교차하지 않는 가장 짧은 것."""
    poly = list(outer)
    for hi, h in enumerate(holes):
        others = [hh for k, hh in enumerate(holes) if k != hi]
        edges = []
        for c in [poly, h] + others:
            edges += [(c[k], c[(k + 1) % len(c)]) for k in range(len(c))]
        cands = sorted(((p[0] - q[0]) ** 2 + (p[1] - q[1]) ** 2, i, j)
                       for i, p in enumerate(poly) for j, q in enumerate(h))
        best = None
        for d, i, j in cands:
            a, b = poly[i], h[j]
            mid = ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
            if not inside(mid, outer) or inside(mid, h):   # 다리는 잉크 위로만(글자 밖·구멍 안 금지)
                continue
            if any(_cross(a, b, e0, e1) for e0, e1 in edges):
                continue
            best = (d, i, j); break
        if best is None:
            raise SystemExit("키홀 다리를 찾지 못함")
        _, i, j = best
        hh = h[j:] + h[:j] + [h[j]]
        poly = poly[:i + 1] + hh + poly[i:]
    return poly


def dedupe(p):
    out = []
    for q in p:
        if not out or out[-1] != q:
            out.append(q)
    if len(out) > 1 and out[0] == out[-1]:
        out.pop()
    return out


def _circle(cx, cy, r, n=24):
    return [(cx + r * math.cos(math.radians(-90 + k * 360 / n)), cy + r * math.sin(math.radians(-90 + k * 360 / n)))
            for k in range(n)]


def icons():
    """캔버스 아이콘(격자 같음): 1=시계(도착시간) 꽉 찬 원판 + 바늘을 키홀 구멍으로, 2=깃발(남은거리) 기둥 + 물결 깃발.
    작은 크기(14px)에서 획/링 모양은 뭉개져 채운 도형으로 바꿨다."""
    cx, cy, ro, h, tip = 38, 46, 38, 5, 12
    disc = _circle(cx, cy, ro)
    top = (cx, cy - ro + tip)
    hole = [top, (cx - h, cy - ro + tip), (cx - h, cy + h), (cx + ro - tip, cy + h), (cx + ro - tip, cy - h),
            (cx + h, cy - h), (cx + h, cy - ro + tip)]
    clock = disc + [disc[0]] + hole + [top]          # 원판 꼭대기 → 바늘 끝으로 폭 0 다리
    flag = [(4, 6), (13, 6), (13, 9), (28, 4), (44, 10), (60, 14), (76, 8), (76, 44), (60, 50), (44, 46), (28, 40),
            (13, 45), (13, 86), (4, 86)]
    q = lambda p: dedupe([(int(round(x)), int(round(y))) for x, y in p])
    return {"\x01": (84, [q(clock)]), "\x02": (84, [q(flag)])}


def build(wght=800):
    f = instancer.instantiateVariableFont(TTFont(FONT), {"wdth": WDTH, "wght": wght})
    # 가변 글꼴은 본체·꼬리 윤곽이 겹쳐 있다(6, 9 등) → 겹침을 합쳐 깨끗한 바깥/구멍 윤곽으로(skia-pathops 필요)
    from fontTools.ttLib.removeOverlaps import removeOverlaps
    removeOverlaps(f, glyphNames=[f.getBestCmap()[ord(c)] for c in CHARS])
    gs = f.getGlyphSet(); cmap = f.getBestCmap()
    from fontTools.pens.boundsPen import BoundsPen
    bp = BoundsPen(gs); gs[cmap[ord('0')]].draw(bp)
    cap = bp.bounds[3]
    s = (BASE - TOP) / cap
    table = {}
    for ch in CHARS:
        g = gs[cmap[ord(ch)]]
        rec = DecomposingRecordingPen(gs); g.draw(rec)
        cons = flatten(rec.value)
        # 격자 변환(실수) → 단순화 → 반올림
        gc = []
        for c in cons:
            pts = [(x * s * TRACK + (1 - TRACK) * 0, BASE - y * s) for (x, y) in c]
            gc.append(pts)
        outers = [c for c in gc if area(c) > 0]   # y 뒤집힘 → 바깥(폰트 CW)이 양수
        holes = [c for c in gc if area(c) <= 0]
        if not outers:   # 방향이 반대인 글꼴 대비
            outers, holes = holes, outers
        polys = []
        for o in outers:
            hs = [h for h in holes if inside(h[0], o)]
            o2 = rdp_closed(o, TOL)
            hs2 = [rdp_closed(h, TOL) for h in hs]
            p = keyhole(o2, hs2)
            p = dedupe([(int(round(x)), int(round(y))) for x, y in p])
            if len(p) > MAXPTS:
                raise SystemExit(f"{ch}: 점 {len(p)} > {MAXPTS}")
            polys.append(p)
        adv = int(round(g.width * s * TRACK)) + EXTRA
        table[ch] = (adv, polys)
    table.update(icons())
    return table


def emit(table, out, suffix="", wght=800):
    data, idx = [], {}
    for ch in table:
        adv, polys = table[ch]
        idx[ch] = len(data)
        data += [adv, len(polys)]
        for p in polys:
            data.append(len(p))
            for x, y in p:
                assert 0 <= x <= 255 and 0 <= y <= 255, (ch, x, y)
                data += [x, y]
    lines = [f"// 자동 생성(tools/hudfont/build_hud_font.py --wght {wght} --wdth {WDTH} --extra {EXTRA}) — Roboto (wdth {WDTH}, wght {wght}) 외곽선(SIL OFL 1.1).",
             "// 격자: 숫자 윗선 y=8, 기준선 y=84 (기존 획 글리프와 같은 세로 기준). 글자: [간격][폴리곤 수]([점 수][x,y]*)*",
             "// 구멍은 폭 0 다리로 바깥 윤곽에 이은 키홀 단일 폴리곤(짝홀 채우기에 의존하지 않음).",
             f"static const u8 kHudFont{suffix}[] = {{"]
    for i in range(0, len(data), 24):
        lines.append("  " + ", ".join(str(v) for v in data[i:i + 24]) + ",")
    lines.append("};")
    lines.append(f"inline int hfIndex{suffix}(char c) {{")
    lines.append("  switch (c) {")
    for ch in table:
        lines.append(f"    case {ord(ch)}: return {idx[ch]};  // " + (repr(ch) if ch >= " " else ("clock" if ch == "\x01" else "flag")))
    lines.append("    default: return -1;")
    lines.append("  }")
    lines.append("}")
    Path(out).write_text("\n".join(lines) + "\n", encoding="utf-8")
    return len(data)


def preview(table, out):
    from PIL import Image, ImageDraw
    S = 4; text = "\x01 16:32 \x02 4.3km 0123456789"
    W = sum((table[c][0] if c in table else 30) for c in text) * S + 40
    img = Image.new("RGB", (W, 100 * S), (10, 12, 16)); d = ImageDraw.Draw(img)
    x = 20
    for c in text:
        if c not in table:
            x += 30 * S; continue
        adv, polys = table[c]
        for p in polys:
            d.polygon([(x + px * S, py * S) for px, py in p], fill=(235, 245, 255))
        x += adv * S
    img.save(out)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--preview")
    ap.add_argument("--wght", type=int, default=800, help="굵기(가변 글꼴 wght, 기본 800 ExtraBold)")
    ap.add_argument("--suffix", default="", help="표·함수 이름 뒤에 붙일 글자(예: L → kHudFontL, hfIndexL)")
    ap.add_argument("--extra", type=int, default=0, help="글자 사이에 더할 간격(격자 단위; 크기 17 에서 11 ≈ 2픽셀)")
    ap.add_argument("--wdth", type=int, default=75, help="폭(가변 글꼴 wdth, 기본 75 Condensed, 100 보통)")
    ap.add_argument("--chars", default=None, help="글자 목록(기본 0123456789.:km)")
    a = ap.parse_args()
    if a.chars:
        CHARS = a.chars
    EXTRA = a.extra
    WDTH = a.wdth
    t = build(a.wght)
    n = emit(t, a.out, a.suffix, a.wght)
    for ch in t:
        adv, polys = t[ch]
        print(f"  {ch!r}: 간격 {adv}, 폴리곤 {len(polys)}, 점 {[len(p) for p in polys]}")
    print(f"표 {n} 바이트 → {a.out}")
    if a.preview:
        preview(t, a.preview)
