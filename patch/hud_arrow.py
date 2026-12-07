#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI용 화살표 크기 조정 (hud_eta→hud_mini→hud_layout→hud_canvas→hud_labels 다음 적용).

hud_arrow_scale "<percent>" (30~300, 기본 100): 현재 진행방향 화살표만 박스 중심 기준으로 확대/축소.
차선은 scaleShape 전(addLanes 뒤가 아니라 shapeOf 직후)에 적용하므로 영향 없음. 워커가 2초마다 재읽기.

사용법: python3 hud_arrow.py <src_dir>
"""
import sys, os


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_arrow] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


GLOB_OLD = "s16 g_boxDx, g_boxDy;"
GLOB_NEW = "s16 g_boxDx, g_boxDy;\nint g_arrowScale = 100;  // MINI: hud_arrow_scale 퍼센트(화살표만 확대/축소)"

# scaleShape 정의를 drawPicture 앞에
SCALE_ANCHOR = "void drawPicture(u16 buf, const Guide &g, u32 level, bool high) {"
SCALE_NEW = """void scaleShape(Shape &s, int pct) {  // MINI: 화살표 모양을 6WA 박스 중심 기준으로 확대/축소
  const int cx = 120, cy = 70;
  for (u32 i = 0; i < s.n; i++)
    for (u32 j = 0; j < s.k[i]; j++) {
      s.p[i][j].x = (s16)(cx + (s.p[i][j].x - cx) * pct / 100);
      s.p[i][j].y = (s16)(cy + (s.p[i][j].y - cy) * pct / 100);
    }
}
void drawPicture(u16 buf, const Guide &g, u32 level, bool high) {"""

# shapeOf 직후(차선 추가 전)에 화살표만 스케일
CALL_OLD = "  s = shapeOf(g.type, g.angle, g.side, g.jtype, g.ang, g.nang);"
CALL_NEW = """  s = shapeOf(g.type, g.angle, g.side, g.jtype, g.ang, g.nang);
  if (g_arrowScale != 100 && g_arrowScale >= 30 && g_arrowScale <= 300)
    scaleShape(s, g_arrowScale);  // MINI: 화살표만(차선 전)"""

# reReadCanvas 에 hud_arrow_scale 추가(2초 라이브)
READ_OLD = """  if (readSigned2("hud_box_nudge", &dx, &dy) == 2) {
    g_boxDx = (s16)dx;
    g_boxDy = (s16)dy;
  }
}"""
READ_NEW = """  if (readSigned2("hud_box_nudge", &dx, &dy) == 2) {
    g_boxDx = (s16)dx;
    g_boxDy = (s16)dy;
  }
  u32 as_ = 0;
  g_arrowScale = (readNums("hud_arrow_scale", &as_, 1) == 1 && as_ >= 30 && as_ <= 300) ? (int)as_ : 100;
}"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_arrow.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    s = open(p, encoding="utf-8").read()
    s = repl(s, GLOB_OLD, GLOB_NEW, "arrow.glob")
    s = repl(s, SCALE_ANCHOR, SCALE_NEW, "arrow.scaleFn")
    s = repl(s, CALL_OLD, CALL_NEW, "arrow.call")
    s = repl(s, READ_OLD, READ_NEW, "arrow.read")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (화살표 크기 hud_arrow_scale)")


if __name__ == "__main__":
    main()
