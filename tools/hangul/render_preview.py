#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
render_preview.py — build_hangul_table.py 가 만든 표(.json)에서 도로명을 조합해 SVG 로 그린다.
표의 폴리곤만으로 글자가 읽히는지, 구멍(ㅇㅁㅂ 등)이 even-odd 로 맞는지, 폴리곤/점 수가 얼마인지 확인용.

사용: python3 render_preview.py <table.json> --names 교차로 강남대로 --size 40 --out /tmp/hg.svg
렌더러가 그림 평면에 그릴 때와 같은 배치(왼→오, 음절당 size 전진)를 흉내 낸다.
"""
import argparse
import json
from pathlib import Path


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("table")
    ap.add_argument("--names", nargs="+", required=True)
    ap.add_argument("--size", type=int, default=40, help="음절 높이(플레인 px)")
    ap.add_argument("--gap", type=int, default=2, help="음절 간격")
    ap.add_argument("--color", default="#F3F3F3")
    ap.add_argument("--out", default="/tmp/hg.svg")
    a = ap.parse_args()

    data = json.loads(Path(a.table).read_text(encoding="utf-8"))
    grid = data["meta"]["grid"]
    table = data["table"]
    s = a.size / grid

    rows = []
    maxw = 0
    y0 = 10
    for nm in a.names:
        x = 10
        paths = []
        for ch in nm:
            cs = table.get(ch)
            if not cs:
                x += a.size + a.gap
                continue
            # 한 음절의 모든 컨투어를 한 path(evenodd)로 → 구멍 처리
            d = []
            for c in cs:
                pts = [(x + px * s, y0 + py * s) for (px, py) in c]
                d.append("M" + " L".join(f"{X:.1f},{Y:.1f}" for X, Y in pts) + "Z")
            paths.append(f'<path d="{" ".join(d)}" fill="{a.color}" fill-rule="evenodd"/>')
            x += a.size + a.gap
        rows.append((y0, x, paths))
        maxw = max(maxw, x + 10)
        y0 += a.size + 16

    H = y0
    body = []
    for (yy, xx, paths) in rows:
        body += paths
    svg = (f'<svg xmlns="http://www.w3.org/2000/svg" width="{maxw}" height="{H}" '
           f'viewBox="0 0 {maxw} {H}"><rect width="{maxw}" height="{H}" fill="#050505"/>'
           + "".join(body) + "</svg>")
    Path(a.out).write_text(svg, encoding="utf-8")
    print("wrote", a.out, f"({maxw}x{H})")


if __name__ == "__main__":
    main()
