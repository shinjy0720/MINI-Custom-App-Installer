#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
build_hangul_table.py — 빌드 시 한글 음절을 폴리곤 표로 추출(HANDOFF §8-2).

OEM 클러스터 텍스트(도로명)는 위치를 못 옮긴다(HUDTerminal 한계). 자유 위치에 그리려면
우리가 그림 평면(0x1F)에 직접 폴리곤으로 그려야 한다. 이 도구는 Noto Sans CJK KR 외곽선에서
필요한 음절만 뽑아 작은 격자(기본 64)로 정규화한 '컨투어 폴리곤 표'를 만든다.
런타임(렌더러)은 음절 코드로 표를 찾아 (x,y,size)에 점을 놓기만 하면 된다 — 폰트 래스터라이저
불필요, 정수 전용.

출력:
  - <out>.json  : 미리보기/검증용 (음절→컨투어 목록)
  - <out>.h     : 렌더러용 C 배열(freestanding; 정수 점, 음절 인덱스)

사용:
  python3 build_hangul_table.py --names 교차로 사거리 강남대로 --out /tmp/hangul
  python3 build_hangul_table.py --names-file roadnames.txt --grid 64 --tol 18 --out tools/hangul/hangul_table
"""
import argparse
import json
import sys
from pathlib import Path

FONT = "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"
FACE = 0  # 교 등 한글을 매핑하는 face


def load_glyphset(font_path, face):
    from fontTools.ttLib import TTFont
    f = TTFont(font_path, fontNumber=face)
    return f, f.getBestCmap(), f.getGlyphSet(), f["head"].unitsPerEm


class FlattenPen:
    """글리프 커맨드를 받아 베지어를 선분으로 평탄화, 컨투어(점 목록) 수집."""
    def __init__(self, upm, steps=8):
        self.contours = []
        self.cur = None
        self.start = None
        self.steps = steps

    def moveTo(self, p):
        self.cur = [p]
        self.start = p

    def lineTo(self, p):
        self.cur.append(p)

    def _quad(self, p0, c, p1):
        for i in range(1, self.steps + 1):
            t = i / self.steps
            mt = 1 - t
            x = mt * mt * p0[0] + 2 * mt * t * c[0] + t * t * p1[0]
            y = mt * mt * p0[1] + 2 * mt * t * c[1] + t * t * p1[1]
            self.cur.append((x, y))

    def _cubic(self, p0, c1, c2, p1):
        for i in range(1, self.steps + 1):
            t = i / self.steps
            mt = 1 - t
            x = mt**3 * p0[0] + 3 * mt * mt * t * c1[0] + 3 * mt * t * t * c2[0] + t**3 * p1[0]
            y = mt**3 * p0[1] + 3 * mt * mt * t * c1[1] + 3 * mt * t * t * c2[1] + t**3 * p1[1]
            self.cur.append((x, y))

    def qCurveTo(self, *pts):
        # TrueType 2차 베지어(암시 on-curve 점 처리 포함)
        pts = list(pts)
        on_last = pts[-1]
        ctrls = pts[:-1]
        p0 = self.cur[-1]
        # 연속 off-curve 사이 암시 on-curve
        for i in range(len(ctrls)):
            c = ctrls[i]
            if i < len(ctrls) - 1:
                nxt = ctrls[i + 1]
                mid = ((c[0] + nxt[0]) / 2, (c[1] + nxt[1]) / 2)
                self._quad(p0, c, mid)
                p0 = mid
            else:
                end = on_last if on_last is not None else self.start
                self._quad(p0, c, end)
                p0 = end

    def curveTo(self, *pts):
        p0 = self.cur[-1]
        c1, c2, p1 = pts
        self._cubic(p0, c1, c2, p1)

    def closePath(self):
        if self.cur:
            self.contours.append(self.cur)
            self.cur = None

    def endPath(self):
        self.closePath()

    # fontTools pen 호환 noop
    def addComponent(self, *a, **k):
        pass


def rdp(points, eps):
    """Ramer–Douglas–Peucker 단순화(점 수 줄이기)."""
    if len(points) < 3:
        return points
    dmax, idx = 0.0, 0
    a, b = points[0], points[-1]
    dx, dy = b[0] - a[0], b[1] - a[1]
    nrm = (dx * dx + dy * dy) ** 0.5 or 1.0
    for i in range(1, len(points) - 1):
        px, py = points[i]
        d = abs((px - a[0]) * dy - (py - a[1]) * dx) / nrm
        if d > dmax:
            dmax, idx = d, i
    if dmax > eps:
        left = rdp(points[: idx + 1], eps)
        right = rdp(points[idx:], eps)
        return left[:-1] + right
    return [a, b]


def rdp_closed(points, eps):
    """닫힌 컨투어 단순화: 시작점과 가장 먼 점을 두 앵커로 잡아 두 반쪽을 RDP.
    (열린 RDP 를 닫힌 원형에 쓰면 시작/끝이 인접해 기준선이 퇴화 → 통째로 사라짐)"""
    n = len(points)
    if n < 4:
        return points
    a = points[0]
    far = max(range(n), key=lambda i: (points[i][0] - a[0]) ** 2 + (points[i][1] - a[1]) ** 2)
    first = rdp(points[: far + 1], eps)
    second = rdp(points[far:] + [points[0]], eps)
    merged = first[:-1] + second[:-1]
    return merged if len(merged) >= 3 else points


def syllable_contours(gs, cmap, upm, ch, grid, tol, steps):
    """한 음절 → [컨투어...], 각 컨투어는 격자(0..grid, y 아래로) 정수 점."""
    gname = cmap.get(ord(ch))
    if gname is None:
        return []
    pen = FlattenPen(upm, steps=steps)
    gs[gname].draw(pen)
    pen.closePath()
    out = []
    s = grid / upm
    for c in pen.contours:
        # 폰트 좌표(y 위) → 격자(y 아래)
        pts = [(x * s, (upm - y) * s) for (x, y) in c]
        pts = rdp_closed(pts, tol * s)
        # 정수화 + 연속 중복 제거
        ip, last = [], None
        for (x, y) in pts:
            q = (int(round(x)), int(round(y)))
            if q != last:
                ip.append(q)
                last = q
        if len(ip) >= 3:
            out.append(ip)
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--names", nargs="*", default=[])
    ap.add_argument("--names-file")
    ap.add_argument("--grid", type=int, default=64, help="음절 셀 격자 크기(점 좌표 범위)")
    ap.add_argument("--tol", type=float, default=18.0, help="단순화 허용오차(폰트 EM 단위, 클수록 점↓)")
    ap.add_argument("--steps", type=int, default=6, help="베지어 분할 수")
    ap.add_argument("--font", default=FONT)
    ap.add_argument("--face", type=int, default=FACE)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()

    names = list(a.names)
    if a.names_file:
        names += [ln.strip() for ln in Path(a.names_file).read_text(encoding="utf-8").splitlines() if ln.strip()]
    syllables = []
    seen = set()
    for nm in names:
        for ch in nm:
            if "가" <= ch <= "힣" and ch not in seen:
                seen.add(ch)
                syllables.append(ch)
    if not syllables:
        sys.exit("음절이 없습니다. --names 또는 --names-file 로 한글을 주세요.")

    _, cmap, gs, upm = load_glyphset(a.font, a.face)

    table = {}
    stats = []
    for ch in syllables:
        cs = syllable_contours(gs, cmap, upm, ch, a.grid, a.tol, a.steps)
        table[ch] = cs
        npt = sum(len(c) for c in cs)
        stats.append((ch, len(cs), npt))

    meta = {"grid": a.grid, "tol": a.tol, "font": Path(a.font).name, "upm": upm}
    out_json = Path(a.out).with_suffix(".json")
    out_json.write_text(json.dumps({"meta": meta, "table": table}, ensure_ascii=False), encoding="utf-8")

    # C 헤더: freestanding 정수 표. 음절은 U+AC00 오프셋 인덱스로.
    emit_c_header(Path(a.out).with_suffix(".h"), table, a.grid)

    print(f"음절 {len(syllables)}개 → {out_json}")
    print("음절 | 컨투어(폴리곤) | 점수")
    for ch, nc, npt in stats:
        print(f"  {ch}  |  {nc}  |  {npt}")
    print(f"이름별 폴리곤 합(예산 ~256/그림):")
    for nm in names:
        tot = sum(len(table.get(ch, [])) for ch in nm if ch in table)
        pts = sum(sum(len(c) for c in table.get(ch, [])) for ch in nm if ch in table)
        print(f"  {nm}: {tot} 폴리곤, {pts} 점")


def emit_c_header(path, table, grid):
    # 음절 코드(U+AC00..)별 컨투어를 평탄 배열로. 렌더러는 idx 로 찾는다.
    items = sorted(table.items(), key=lambda kv: ord(kv[0]))
    lines = ["// 자동 생성(build_hangul_table.py). 한글 음절 폴리곤 표(freestanding, 정수).",
             f"#define HG_GRID {grid}", "typedef struct { unsigned short code; unsigned char nContour, off; } HgSyl;",
             "typedef struct { unsigned char nPt, ptOff; } HgContour;"]
    pts_flat = []       # (x,y) 바이트쌍
    cont_flat = []      # (nPt, ptOff)
    syl_rows = []
    for ch, cs in items:
        coff = len(cont_flat)
        for c in cs:
            poff = len(pts_flat)
            for (x, y) in c:
                pts_flat.append((max(0, min(255, x)), max(0, min(255, y))))
            cont_flat.append((len(c), poff))
        syl_rows.append((ord(ch), len(cs), coff))
    lines.append("static const unsigned char hgPts[][2] = {" +
                 ",".join("{%d,%d}" % (x, y) for x, y in pts_flat) + "};")
    lines.append("static const HgContour hgCont[] = {" +
                 ",".join("{%d,%d}" % (n, o) for n, o in cont_flat) + "};")
    lines.append("static const HgSyl hgSyl[] = {" +
                 ",".join("{%d,%d,%d}" % (c, n, o) for c, n, o in syl_rows) + "};")
    lines.append(f"#define HG_NSYL {len(syl_rows)}")
    # ptOff 가 255 넘을 수 있으니 주석으로 한계 경고
    if len(pts_flat) > 255:
        lines.append(f"// 주의: 점 총수 {len(pts_flat)} > 255 — ptOff 를 unsigned short 로 넓혀야 함")
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
