#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 차선 칸(9/10)에 차선이 없을 때 '다음 턴'만 그린다 — 차선 안내와 같은 화살표 모양 + 거리. hud_eta_fix 다음.

실차(2026-12-11): 차선 칸 정보 줄(다음 턴 + 시계 + 남은거리, 다각형 18개·1,416 바이트)을 그리면 HUD 가 재시작했다.
같은 칸에 다각형 10개·약 820 바이트(짧은 줄)는 12번 넘게 문제없었고, 차선(3~5개)도 괜찮다. 그래서:
  - 정보 줄이 꺼져 있으면(hud_strip_info 없음, 기본) 차선이 없을 때 다음 턴만: PirouetteFlip 의 차선 화살표(곧게/왼/오른/유턴,
    차선 칸과 같은 14줄 크기) + "850m". 다각형 5~7개.
  - 안전장치: 차선 칸에 한 번에 보내는 양이 다각형 10개나 800 바이트를 넘으면 나머지는 보내지 않는다(어떤 그림이든).
  - 끄기: 스위치 hud_strip_next_off(5초 안에 적용), 또는 메뉴 'ETA 보기' 끔(다음 턴도 숨김).

사용법: python3 hud_strip_next.py <src_dir>
"""
import os
import sys


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_strip_next] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


CAP = """// MINI: hud_strip_next — 한 칸에 한 번에 보내는 양의 상한(차선 칸: HUD 재시작 방지). g_capH 가 0 이면 꺼짐.
u16 g_capH;
u32 g_capN, g_capBytes, g_capMaxN = 10, g_capMaxBytes = 800;
bool g_capHit;
bool sendFill(u16 h, u16 idx, const Pt *q, u32 k) {  // 채운 폴리곤(type 3)만
  if (g_capH && h == g_capH) {
    if (g_capN + 1 > g_capMaxN || g_capBytes + 6 + 4 * k > g_capMaxBytes) {
      g_capHit = true;
      return false;
    }
    g_capN++;
    g_capBytes += 6 + 4 * k;
  }
"""

NEXT = """  bool cal = readSwitch("hud_calib", 0, 0);  // MINI: hud_calib
  g_capH = hid;  // MINI: hud_strip_next — 차선 칸 상한
  g_capN = g_capBytes = 0;
  g_capHit = false;
  if (!cal && !g.nl && g_stripInfoOff && g_stripNext && g.hasNext && g.nStr[0]) {  // MINI: hud_strip_next — 다음 턴만
    u32 a = nextArrow(g.nType, g.nAngle, g.nSide == 1, false);
    int k = a == 0x2190 || a == 0x2196 ? 1 : a == 0x2192 || a == 0x2197 ? 2 : a == 'U' ? 3 : a ? 0 : -1;
    char s[20];
    u32 n = 0;
    for (const char *p = g.nStr; *p && n < 8; p++)
      if (*p != ' ')
        s[n++] = *p;
    s[n] = 0;
    s16 sz = 13, tw = hfStrW(s, sz);
    int wd = k >= 0 ? art::px::kSimpleW[k] : 0, gap = k >= 0 ? 5 : 0;
    int x0 = (184 - (wd + gap + tw)) / 2;
    if (x0 < 0)
      x0 = 0;
    callHB(kSetLineWidth, hid, 0);
    u16 idx = 1;
    if (k >= 0) {
      callHB(kSetFillColor, hid, 4);
      const art::Pic &pc = art::px::kSimple[k];
      static short sp[2 * kPolyPts];
      for (u32 j = 0; j < pc.n; j++) {
        const art::Pic &q = art::px::kSimplePoly[pc.at + j];
        u32 qn = q.n > kPolyPts ? kPolyPts : q.n;
        const short *src = art::px::kPtsS + 2 * q.at;
        for (u32 m = 0; m < qn; m++) {  // 차선 칸 차선과 같은 세로 범위(위 3줄 비움, 14줄)
          sp[2 * m] = src[2 * m];
          sp[2 * m + 1] = (short)(3 + (src[2 * m + 1] * 14 + art::px::kSimpleH / 2) / art::px::kSimpleH);
        }
        idx = artPoly(hid, idx, sp, qn, x0, g_stripY0, g.nSide == 1 && k == 3, wd);
      }
    }
    callHB(kSetFillColor, hid, kFill);
    u16 item = idx;
    drawCanvasStr(hid, item, s, (s16)(x0 + wd + gap), (s16)(g_stripY0 + 3 + ((14 - sz) >> 1)), sz);
  }
"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_strip_next.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    if "hud_strip_next" in t:
        print("[hud_strip_next] 이미 적용됨")
        return
    t = repl(t, "bool sendFill(u16 h, u16 idx, const Pt *q, u32 k) {  // 채운 폴리곤(type 3)만\n", CAP, "sendFill")
    t = repl(t, "  bool cal = readSwitch(\"hud_calib\", 0, 0);  // MINI: hud_calib\n", NEXT, "drawStrip")
    # 끝에서 상한 해제
    t = repl(t, "  switchVis(old, hid);\n  callHB(kSetVisibility, hid, 1);",
             "  if (g_capHit && g_log)  // MINI: hud_strip_next\n"
             "    logf1(\"CarPlayMenu: HUD: lane strip: more than 10 polygons / 800 bytes held back (%u sent) to keep the HUD up\", g_capN);\n"
             "  g_capH = 0;\n"
             "  switchVis(old, hid);\n  callHB(kSetVisibility, hid, 1);", "drawStrip end")
    # 스위치(5초마다, hud_view_opts viewOptRead)
    t = repl(t, "bool g_turnOff, g_etaOff, g_lanesOff;", "bool g_turnOff, g_etaOff, g_lanesOff, g_stripNext = true;", "flag")
    t = repl(t, "void viewOptRead() {  // MINI: hud_view_opts\n",
             "void viewOptRead() {  // MINI: hud_view_opts\n"
             "  {  // MINI: hud_strip_next\n"
             "    bool sn = !readSwitch(\"hud_strip_next_off\", 0, 0);\n"
             "    if (sn != g_stripNext) {\n"
             "      g_stripNext = sn;\n"
             "      g_stripDrawn = 0;\n"
             "      redrawSoon();\n"
             "    }\n"
             "  }\n", "viewOptRead")
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_strip_next] 적용: 차선 칸에 다음 턴(차선 화살표 + 거리), 칸 상한 10개/800 바이트")


if __name__ == "__main__":
    main()
