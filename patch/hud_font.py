#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
hud_font.py — HUD 캔버스/ADAS 숫자를 외곽선 폴리곤 글꼴(Roboto Condensed ExtraBold)로 그린다.

예전 숫자는 직선 획을 토막으로 이어 그려(0=팔각형, 이음매 홈) 작은 크기에서 읽기 어려웠고, 글리프 폭(~48/90)이
글자 간격(46/90)보다 커서 글자끼리 겹쳤다(예: 900m → "9CCm"). 이 패치는 빌드 시 미리 만든 외곽선 표
(tools/hudfont/hudfont.h, build_hud_font.py)를 렌더러에 넣고 숫자·. · : · k · m 을 그 표로 그린다.

- 글자당 폴리곤 1개(':' 2개). 구멍은 폭 0 다리로 이은 키홀 단일 폴리곤 → 짝홀 채우기에 의존하지 않음.
- 세로 기준(크기)은 예전 획 글리프와 같다 → 배치값 그대로. 글자 간격은 50/90(예전 46/90, 잉크 ~44 라 안 겹침).
- 아이콘(시계·깃발·화살표 < > ^ q e U)은 예전 획 글리프 그대로.
- 제한속도 숫자 가운데 정렬, 구간단속 "평균/제한" 간격을 새 폭으로 계산.
- 스위치 hud_font_stroke(있으면 켬): 예전 획 숫자로 되돌림(비교·문제 시 대비). 약 2초마다 다시 읽음.
- freestanding: 상수 나눗셈(/90)만, 변수 나눗셈 없음.

순서: ... hud_target → hud_adas → hud_font
"""
import os, sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
TABLE = (HERE.parent / "tools" / "hudfont" / "hudfont.h").read_text(encoding="utf-8")

FONT_BLOCK = "// ===== MINI: 외곽선 숫자 글꼴(hud_font) =====\n" + TABLE + r'''
bool g_fontStroke;   // MINI: hud_font_stroke — 예전 획 숫자로 되돌림
inline bool hfHas(char c) { return !g_fontStroke && hfIndex(c) >= 0; }
inline s16 hfAdv(char c, s16 size) { return (s16)((kHudFont[hfIndex(c)] * size + 45) / 90); }
// mode 0: 캔버스(item < 190), 1: ADAS(190..199 건너뜀, 255 미만)
void hfDraw(u16 buf, u16 &item, char c, s16 ox, s16 oy, s16 size, int mode) {
  int i = hfIndex(c);
  if (i < 0)
    return;
  const u8 *p = kHudFont + i + 1;
  u32 npoly = *p++;
  for (u32 k = 0; k < npoly; k++) {
    u32 n = *p++;
    Pt q[96];
    u32 m = 0;
    for (u32 j = 0; j < n; j++, p += 2) {
      s16 x = (s16)(ox + (p[0] * size + 45) / 90), y = (s16)(oy + (p[1] * size + 45) / 90);
      if (m && q[m - 1].x == x && q[m - 1].y == y)
        continue;                                  // 작은 크기에서 같은 픽셀로 겹친 점은 하나로
      if (m < 96) { q[m].x = x; q[m].y = y; m++; }
    }
    if (m > 1 && q[0].x == q[m - 1].x && q[0].y == q[m - 1].y)
      m--;
    if (m < 3)
      continue;
    if (mode) {
      if (item >= 190 && item < 200) item = 200;
      if (item >= 255) return;
    } else if (item >= 190) {
      return;
    }
    sendFill(buf, item++, q, m);
  }
}
// 문자열 폭(drawCanvasStr/adasStr 와 같은 간격 규칙)
s16 hfStrW(const char *s, s16 size) {
  s16 adv = (s16)(size * 46 / 90), w = 0;
  for (; *s; s++) {
    char c = *s;
    if (c == ' ') w = (s16)(w + adv * 3 / 5);
    else if (hfHas(c)) w = (s16)(w + hfAdv(c, size));
    else w = (s16)(w + ((c == '.' || c == ':') ? adv * 2 / 5 : adv));
  }
  return w;
}
'''

ANCHOR_DEF = "void drawCanvasStr(u16 buf, u16 &item, const char *s, s16 ox, s16 oy, s16 size) {"

CANVAS_OLD = """    const u8 *g = glyphOf(c);
    if (g)
      drawGlyph(buf, item, g, x, oy, size);"""
CANVAS_NEW = """    if (hfHas(c)) {  // MINI: hud_font
      hfDraw(buf, item, c, x, oy, size, 0);
      x = (s16)(x + hfAdv(c, size));
      continue;
    }
    const u8 *g = glyphOf(c);
    if (g)
      drawGlyph(buf, item, g, x, oy, size);"""

ADAS_OLD = """    const u8 *g = glyphOf(c);
    if (g) adasGlyph(buf, item, g, x, oy, size);"""
ADAS_NEW = """    if (hfHas(c)) { hfDraw(buf, item, c, x, oy, size, 1); x = (s16)(x + hfAdv(c, size)); continue; }  // MINI: hud_font
    const u8 *g = glyphOf(c);
    if (g) adasGlyph(buf, item, g, x, oy, size);"""

LIMIT_OLD = "adasStr(buf, item, num, (s16)(cx - nd * (nsz * 46 / 90) / 2), (s16)(cy - nsz / 2), nsz);"
LIMIT_NEW = "adasStr(buf, item, num, (s16)(cx - hfStrW(num, nsz) / 2), (s16)(cy - nsz / 2), nsz);  // MINI: hud_font 폭"

SEC1_OLD = "        s16 sx = (s16)(x + na * adv + 4);                    // 사선 구분선(평균/제한)"
SEC1_NEW = "        s16 sx = (s16)(x + hfStrW(av, ssz) + 3); (void)na; (void)adv;  // 사선 구분선(평균/제한) — MINI: hud_font 폭"
SEC2_OLD = "        adasStr(buf, item, lm, (s16)(sx + ssz / 3 + 7), secy, ssz);   // 제한속도"
SEC2_NEW = "        adasStr(buf, item, lm, (s16)(sx + ssz / 3 + 4), secy, ssz);   // 제한속도"

READ_OLD = '  g_glyphLite = readSwitch("hud_glyph_lite", 0, 0);'
READ_NEW = READ_OLD + '\n  g_fontStroke = readSwitch("hud_font_stroke", 0, 0);  // MINI: hud_font'


def repl(s, old, new, label, n=1):
    c = s.count(old)
    if c != n:
        raise SystemExit(f"[hud_font] 앵커 '{label}' {c}회 매칭({n}회여야 함)")
    return s.replace(old, new)


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_font.py <src_dir>")
    hud = os.path.join(sys.argv[1], "hud.h")
    with open(hud, encoding="utf-8") as f:
        s = f.read()
    if "hfDraw(" in s:
        print("[hud_font] 이미 적용됨 — 건너뜀")
        return
    if "adasStr(" not in s:
        raise SystemExit("[hud_font] hud_adas 가 먼저 적용돼야 합니다")
    s = repl(s, ANCHOR_DEF, FONT_BLOCK + "\n" + ANCHOR_DEF, "drawCanvasStr 정의")
    s = repl(s, CANVAS_OLD, CANVAS_NEW, "drawCanvasStr 글리프")
    s = repl(s, ADAS_OLD, ADAS_NEW, "adasStr 글리프")
    s = repl(s, LIMIT_OLD, LIMIT_NEW, "제한속도 가운데 정렬")
    s = repl(s, SEC1_OLD, SEC1_NEW, "구간단속 사선 위치")
    s = repl(s, SEC2_OLD, SEC2_NEW, "구간단속 제한 위치")
    s = repl(s, READ_OLD, READ_NEW, "hud_glyph_lite 읽기", n=s.count(READ_OLD) or 1)
    with open(hud, "w", encoding="utf-8") as f:
        f.write(s)
    print("[hud_font] hud.h 에 외곽선 숫자 글꼴 주입 완료 — 스위치 hud_font_stroke 로 예전 획 숫자")


if __name__ == "__main__":
    main()
