#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI v1.6.47: 2번 칸(도로명 줄)의 긴 글자를 옆으로 흘려 다 보이게(hud_scroll). hud_fast 다음(src 루프 마지막)에 적용.

2번 칸 글자는 계기판 글꼴이라 크기를 못 바꾼다(v1.6.45). 그래서 칸에 다 안 들어가는 글자(길 이름, 곡 제목, 동·도로)는
보이는 만큼만 잘라 보내고, 2초 멈춘 뒤 0.5초마다 한 글자씩 앞으로 밀고, 끝이 보이면 1.5초 멈췄다가 처음부터 다시.
한 걸음 = 글자 칸 호출 하나(그림은 다시 안 그림). 글자가 바뀌면 처음부터.
  - 칸 폭: 반각 글자 수(한글 = 2) 스위치 hud_scroll_w(10..60, 기본 24 = 한글 12자).
  - 차 메뉴 HUD 효과 '긴 글자 흘려 보기'(파일 hud_scroll_off 가 있으면 끔 → 예전처럼 '/' 로 나뉜 긴 길 이름은 앞부분만), 5초 안에 적용.
  - v1.6.50: 곡 제목(♬ 제목 - 가수)은 5초만 보였다 → 길면 끝까지 흘러가 보일 만큼(최대 20초) 보인다.

사용법: python3 hud_scroll.py <src_dir>
"""
import os
import sys


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_scroll] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


DECL_OLD = "void composeStreet(Guide &g) {\n"
DECL_NEW = """bool g_scrollOn = true;  // MINI: hud_scroll — 메뉴 '긴 글자 흘려 보기'(hud_scroll_off 면 false)
u32 g_scrollW = 24;      // MINI: hud_scroll — 2번 칸에 보이는 반각 글자 수(hud_scroll_w)
void composeStreet(Guide &g) {
"""

TRUNC_OLD = "    if (n > 12)\n      for (u32 i = 1; i + 2 < n; i++)\n"
TRUNC_NEW = "    if (n > 12 && !g_scrollOn)  // MINI: hud_scroll — 흘려 보기면 자르지 않음\n      for (u32 i = 1; i + 2 < n; i++)\n"

FN_OLD = "void showRound(const Guide &gIn) {\n"
FN_NEW = """// MINI: hud_scroll — 긴 2번 칸 글자를 보이는 만큼 잘라 시간에 따라 민다. 잘랐으면 true.
u32 g_mqHash, g_mqMs;
Guide g_mqGuide;
bool marquee(char *road, u32 cap) {
  u32 h = 2166136261u;
  for (const char *q = road; *q; q++)
    h = (h ^ (u8)*q) * 16777619u;
  u32 now = nowMs();
  if (h != g_mqHash || !g_mqMs) {  // 다른 글자: 처음부터
    g_mqHash = h;
    g_mqMs = now ? now : 1;
  }
  if (!g_scrollOn || g_streetRuler)
    return false;
  u32 cp[96], n = utf8Dec(road, cp, 96);
  if (cpsWidth(cp, n) <= g_scrollW)
    return false;
  u32 maxOff = 0;  // 끝이 다 보이는 첫 위치
  while (maxOff < n && cpsWidth(cp + maxOff, n - maxOff) > g_scrollW)
    maxOff++;
  u32 el = now - g_mqMs, off = 0;
  if (el >= 2000) {  // 2초 멈춤, 0.5초마다 한 글자, 끝에서 1.5초 멈춤
    off = (u32)udiv((int)(el - 2000), 500) + 1;
    if (off >= maxOff) {
      off = maxOff;
      if (el >= 2000 + (maxOff - 1) * 500 + 1500) {
        g_mqMs = now ? now : 1;
        off = 0;
      }
    }
  }
  u32 m = 0;
  while (off + m < n && cpsWidth(cp + off, m + 1) <= g_scrollW)
    m++;
  utf8Enc(cp + off, m, road, cap);
  return true;
}
void showRound(const Guide &gIn) {
"""

APPLY_OLD = "  const Guide &g = *gp;\n  char dn[9], du[8];\n  splitDist(g, dn, du);\n"
APPLY_NEW = """  {  // MINI: hud_scroll — 긴 2번 칸 글자는 사본에서 잘라 흘림
    static char s_mq[128];
    copyS(s_mq, sizeof s_mq, gp->road);
    if (marquee(s_mq, sizeof s_mq)) {
      if (gp != &g_mqGuide) {
        g_mqGuide = *gp;
        gp = &g_mqGuide;
      }
      copyS(g_mqGuide.road, sizeof g_mqGuide.road, s_mq);
    }
  }
  const Guide &g = *gp;
  char dn[9], du[8];
  splitDist(g, dn, du);
"""

OPT_OLD = "void viewOptRead() {  // MINI: hud_view_opts\n"
OPT_NEW = """void viewOptRead() {  // MINI: hud_view_opts
  {  // MINI: hud_scroll — 메뉴 '긴 글자 흘려 보기', 칸 폭 hud_scroll_w
    bool on = !readSwitch("hud_scroll_off", 0, 0);
    u32 w[1];
    u32 sw = readNums("hud_scroll_w", w, 1) >= 1 && w[0] >= 10 && w[0] <= 60 ? w[0] : 24;
    if (on != g_scrollOn || sw != g_scrollW) {
      g_scrollOn = on;
      g_scrollW = sw;
      logf1(on ? "CarPlayMenu: HUD: long text in the street line scrolls (%u half-width characters shown)"
               : "CarPlayMenu: HUD: long text in the street line does not scroll (%u)", sw);
    }
  }
"""


SONG_OLD = """    g_songUntil = now + kSongMs ? now + kSongMs : 1;
    if (g_log) {
      char m[200];
      snprintf(m, sizeof m, "CarPlayMenu: HUD: song title for 5 s: %s", g_songLine);"""
SONG_NEW = """    u32 showMs = songShowMs(g_songLine);  // MINI: hud_scroll — 길면 끝까지 흐를 만큼
    g_songUntil = now + showMs ? now + showMs : 1;
    if (g_log) {
      char m[200];
      snprintf(m, sizeof m, "CarPlayMenu: HUD: song title for %u s: %s", showMs / 1000, g_songLine);"""
SONGFN_OLD = "const char *songStep() {"
SONGFN_NEW = """// MINI: hud_scroll — 곡 줄을 보일 시간: 칸에 들어가면 5초, 길면 2초 멈춤 + 0.5초씩 끝까지 + 1.5초(최대 20초)
u32 songShowMs(const char *s) {
  u32 cp[96], n = utf8Dec(s, cp, 96);
  if (!g_scrollOn || cpsWidth(cp, n) <= g_scrollW)
    return 5000;
  u32 maxOff = 0;
  while (maxOff < n && cpsWidth(cp + maxOff, n - maxOff) > g_scrollW)
    maxOff++;
  u32 ms = 2000 + (maxOff - 1) * 500 + 1500;  // marquee() 한 바퀴(끝에서 처음으로 돌아가기 전까지)
  return ms < 5000 ? 5000 : ms > 20000 ? 20000 : ms;
}
const char *songStep() {"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_scroll.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    t = repl(t, DECL_OLD, DECL_NEW, "decl")
    t = repl(t, TRUNC_OLD, TRUNC_NEW, "trunc")
    t = repl(t, FN_OLD, FN_NEW, "fn")
    t = repl(t, APPLY_OLD, APPLY_NEW, "apply")
    t = repl(t, OPT_OLD, OPT_NEW, "opts")
    t = repl(t, SONG_OLD, SONG_NEW, "song")
    t = repl(t, SONGFN_OLD, SONGFN_NEW, "song fn")
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_scroll] 적용: 2번 칸 긴 글자 흘려 보기(hud_scroll_off, hud_scroll_w)")


if __name__ == "__main__":
    main()
