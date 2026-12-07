#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI용 구역분리 HUD 레이아웃 (사진4 기반). hud_eta.py, hud_mini.py 다음에 적용.

배경: 공유 HUD 터미널(FBlock 0x82)은 순정 내비가 만들어 둔 표면 핸들이 고정이라, 업스트림은 남은거리·도착시간·다음턴을
"도로명 한 줄"에 몰아넣는다(composeStreet). 사진4처럼 ETA/남은거리 블록과 다음턴 행을 각자 구역에 두려면 별도 표면에
그려야 하는데, 어느 표면이 HUD 어디인지는 차마다 달라 차에서 매핑해야 한다. 그래서:

1) 구역분리 모드(hud_zoned): 켜면 composeStreet 가 ETA/다음턴을 도로명 줄에 몰지 않고(도로명만), 대신 워커가 매 틱
   drawZone() 으로 전용 표면에 그린다. ETA·남은거리는 카운트다운을 따라 매 틱 갱신(변하지 않으면 MOST 콜 안 보냄).
2) 표면 할당 스위치(재빌드 없이 차에서 설정):
   - hud_eta_handles "<남은거리> <도착시간>"   (예: "0x02 0x0b")
   - hud_next_handles "<다음거리> <다음도로명>" (예: "0x15 0x13")
   0 = 그 요소 안 그림. 후보 표면은 설치기의 hud-probe(ImageGetSize 0x01..0x40)로 크기를 보고 고른다.
3) 다음턴 도로명: rghook 가 next_maneuver_road 를 발행(업스트림은 다음턴에 도로명이 없었다). hud.h 가 g.nRoad 로 읽어
   다음턴 행에 "<화살표> <도로명>" 으로 표시(화살표 글리프는 HUD 글꼴에 있는 것, nextArrow — MINI 는 ← → ↖ ↗ ↑ U).

실차 절차(요약): hud_zoned 파일 생성 → hud-probe 로 빈 표면 찾기 → hud_eta_handles/hud_next_handles 에 핸들 써서
표면을 구역에 맞춰 이동 → HUD 보며 조정. 표면은 차마다 다르므로 핸들 값은 테스터가 확정한다.

사용법: python3 hud_layout.py <src_dir>
"""
import sys, os


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_layout] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


# ---- rghook.c: 다음턴 도로명 발행 ----------------------------------------------------------------------------------------
def patch_rghook(p):
    s = open(p, encoding="utf-8").read()
    s = repl(
        s,
        '          "next_maneuver_step_length:n:%u\\nnext_maneuver_step_string::%s\\n",',
        '          "next_maneuver_step_length:n:%u\\nnext_maneuver_step_string::%s\\nnext_maneuver_road::%s\\n",  /* MINI: next road for the zoned next-turn row */',
        "rghook.nextFmt",
    )
    s = repl(
        s,
        "          nx, N->type, N->exit_angle, N->side, N->dist, ns);",
        "          nx, N->type, N->exit_angle, N->side, N->dist, ns, N->road);",
        "rghook.nextArgs",
    )
    open(p, "w", encoding="utf-8").write(s)
    print("rghook.c 패치 완료 (next_maneuver_road 발행)")


# ---- hud.h ----------------------------------------------------------------------------------------------------------------
GUIDE_OLD = """  char nStr[16];
  char remS[20], etaS[20];  // iPhone-formatted remaining distance + arrival time"""
GUIDE_NEW = """  char nStr[16];
  char nRoad[96];  // MINI: the next maneuver's road, for the zoned next-turn row (next_maneuver_road)
  char remS[20], etaS[20];  // iPhone-formatted remaining distance + arrival time"""

READGUIDE_OLD = """    else if (keyIs(l, "next_maneuver_step_string"))
      copyS(g.nStr, sizeof g.nStr, v);"""
READGUIDE_NEW = """    else if (keyIs(l, "next_maneuver_step_string"))
      copyS(g.nStr, sizeof g.nStr, v);
    else if (keyIs(l, "next_maneuver_road"))
      copyS(g.nRoad, sizeof g.nRoad, v);"""

GLOBALS_OLD = "u16 hFrame = 1, hStreet = 2, hDist = 3, hUnit = 4, hBufA = 5, hBufB = 6, hBar;"
GLOBALS_NEW = """u16 hFrame = 1, hStreet = 2, hDist = 3, hUnit = 4, hBufA = 5, hBufB = 6, hBar;
// MINI: zoned HUD layout (hud_zoned) — the remaining distance, arrival time and the next turn on their own cluster surfaces instead
// of crammed into the street line. The surfaces are assigned on the car with hud_eta_handles / hud_next_handles (no rebuild); 0 = not
// drawn. Change-tracked so a steady value sends no MOST call. Find candidate surfaces with the installer's hud-probe.
bool g_zoned;
u16 hRem, hEta, hNextDist, hNextRoad;
char g_zRem[20], g_zEta[20], g_zND[16], g_zNR[112];
bool g_zoneFresh = true;"""

ETA_OLD = "  if (g_etaOn && (g.remS[0] || g.etaS[0]) && (g.dist >= g_etaNear || !g.road[0])) {"
ETA_NEW = "  if (!g_zoned && g_etaOn && (g.remS[0] || g.etaS[0]) && (g.dist >= g_etaNear || !g.road[0])) {  // MINI: zoned draws these on their own surfaces"

NEXT_OLD = "  if (g_nextOn && g.hasNext) {"
NEXT_NEW = "  if (!g_zoned && g_nextOn && g.hasNext) {  // MINI: zoned next-turn row is on its own surface"

HELPERS = """// MINI: zoned layout helpers (hud_zoned). drawZone runs every worker tick while a maneuver is shown, so the remaining distance and
// arrival time follow the countdown; the next-turn row shows the arrow glyph the HUD font has (via nextArrow) and the next road.
bool sameStrZ(const char *a, const char *b) {
  u32 i = 0;
  while (a[i] && a[i] == b[i])
    i++;
  return a[i] == b[i];
}
void buildNextRow(const Guide &g, char *out, u32 cap) {
  u32 k = 0;
  if (g.hasNext) {
    u32 a = nextArrow(g.nType, g.nAngle, g.nSide == 1, g_nextAscii);
    if (a) {
      u32 cp[2];
      cp[0] = a;
      cp[1] = ' ';
      utf8Enc(cp, 2, out, cap);
      while (out[k])
        k++;
    }
    for (const char *q = g.nRoad; *q && k + 1 < cap; q++)
      out[k++] = *q;
  }
  out[k] = 0;
}
void setZone(u16 h, const char *s, char *last, u32 lastCap, u8 vis) {
  if (!h)
    return;
  if (!g_zoneFresh && sameStrZ(s, last))
    return;
  callHB(kSetVisibility, h, vis);
  setText(h, s);
  copyS(last, lastCap, s);
}
void drawZone(const Guide &g) {
  char nr[112];
  buildNextRow(g, nr, sizeof nr);
  setZone(hRem, g.remS, g_zRem, sizeof g_zRem, 1);
  setZone(hEta, g.etaS, g_zEta, sizeof g_zEta, 1);
  setZone(hNextDist, g.hasNext ? g.nStr : "", g_zND, sizeof g_zND, (u8)(g.hasNext ? 1 : 0));
  setZone(hNextRoad, nr, g_zNR, sizeof g_zNR, (u8)(g.hasNext ? 1 : 0));
  g_zoneFresh = false;
}
void clearZone() {
  g_zoneFresh = true;
  if (hRem) {
    setText(hRem, "");
    callHB(kSetVisibility, hRem, 0);
  }
  if (hEta) {
    setText(hEta, "");
    callHB(kSetVisibility, hEta, 0);
  }
  if (hNextDist) {
    setText(hNextDist, "");
    callHB(kSetVisibility, hNextDist, 0);
  }
  if (hNextRoad) {
    setText(hNextRoad, "");
    callHB(kSetVisibility, hNextRoad, 0);
  }
}
void drawManeuver(const Guide &g, const char *dn, const char *du, u32 level = 0) {"""
HELPERS_ANCHOR = "void drawManeuver(const Guide &g, const char *dn, const char *du, u32 level = 0) {"

DRAWCLEAR_OLD = """  setText(hStreet, "");
  setText(hDist, "");
  setText(hUnit, "");
  callHB(kSetVisibility, hStreet, 0);"""
DRAWCLEAR_NEW = """  setText(hStreet, "");
  setText(hDist, "");
  setText(hUnit, "");
  callHB(kSetVisibility, hStreet, 0);
  if (g_zoned)
    clearZone();"""

ZONEOVERRIDE = """// MINI: zoned layout switches, re-read each session (from textOverride). hud_zoned turns it on; hud_eta_handles "<remaining> <arrival>"
// and hud_next_handles "<distance> <road>" assign the surfaces (decimal or 0x hex; 0 = that element not drawn). The next-turn arrow is a
// glyph in the road text, as hud_next does. Find candidate surfaces with the installer's hud-probe.
void zoneOverride() {
  g_zoned = readSwitch("hud_zoned", 0, 0);
  u32 e[2], n[2];
  hRem = hEta = hNextDist = hNextRoad = 0;
  if (readNums("hud_eta_handles", e, 2) == 2 && e[0] < 0x100 && e[1] < 0x100) {
    hRem = (u16)e[0];
    hEta = (u16)e[1];
  }
  if (readNums("hud_next_handles", n, 2) == 2 && n[0] < 0x100 && n[1] < 0x100) {
    hNextDist = (u16)n[0];
    hNextRoad = (u16)n[1];
  }
  if (g_zoned && g_log) {
    char m[160];
    snprintf(m, sizeof m,
             "CarPlayMenu: HUD: zoned layout on: remaining %u, arrival %u, next distance %u, road %u (hud_eta_handles, hud_next_handles)",
             (u32)hRem, (u32)hEta, (u32)hNextDist, (u32)hNextRoad);
    g_log(m);
  }
}
void textOverride() {"""
ZONEOVERRIDE_ANCHOR = "void textOverride() {"

ZONECALL_OLD = """    logf1("CarPlayMenu: HUD: texts on street %u, distance %u, unit %u (learnt from the BMW navigation's texts, hud_texts_seen)",
          hStreet, hDist, hUnit);
  }
}"""
ZONECALL_NEW = """    logf1("CarPlayMenu: HUD: texts on street %u, distance %u, unit %u (learnt from the BMW navigation's texts, hud_texts_seen)",
          hStreet, hDist, hUnit);
  }
  zoneOverride();
}"""

WORKER_OLD = """    if (!roadSame)
      setText(hStreet, g.road);  // 1.5.9: another street, the same picture
  }
  if (!defer) {  // a picture put off: its state stays unseen, so the next round draws it"""
WORKER_NEW = """    if (!roadSame)
      setText(hStreet, g.road);  // 1.5.9: another street, the same picture
  }
  if (g_zoned)
    drawZone(g);
  if (!defer) {  // a picture put off: its state stays unseen, so the next round draws it"""

NAVYIELD_OLD = """      if (g_shown) {
        g_shown = false;
        g_fresh = true;
        g_lastType = g_lastIndex = ~0u;
        g_blinking = false;
        g_level = ~0u;
      }"""
NAVYIELD_NEW = """      if (g_shown) {
        g_shown = false;
        g_fresh = true;
        g_lastType = g_lastIndex = ~0u;
        g_blinking = false;
        g_level = ~0u;
        if (g_zoned)
          clearZone();
      }"""


def patch_hud(p):
    s = open(p, encoding="utf-8").read()
    s = repl(s, GUIDE_OLD, GUIDE_NEW, "hud.guideNRoad")
    s = repl(s, READGUIDE_OLD, READGUIDE_NEW, "hud.readGuideNRoad")
    s = repl(s, GLOBALS_OLD, GLOBALS_NEW, "hud.zoneGlobals")
    s = repl(s, ETA_OLD, ETA_NEW, "hud.composeEtaGuard")
    s = repl(s, NEXT_OLD, NEXT_NEW, "hud.composeNextGuard")
    s = repl(s, HELPERS_ANCHOR, HELPERS, "hud.zoneHelpers")
    s = repl(s, DRAWCLEAR_OLD, DRAWCLEAR_NEW, "hud.drawClearZone")
    s = repl(s, ZONEOVERRIDE_ANCHOR, ZONEOVERRIDE, "hud.zoneOverrideDef")
    s = repl(s, ZONECALL_OLD, ZONECALL_NEW, "hud.zoneOverrideCall")
    s = repl(s, WORKER_OLD, WORKER_NEW, "hud.workerDrawZone")
    s = repl(s, NAVYIELD_OLD, NAVYIELD_NEW, "hud.navYieldClear")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (구역분리 레이아웃)")


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_layout.py <src_dir>")
    d = sys.argv[1]
    patch_rghook(os.path.join(d, "rghook.c"))
    patch_hud(os.path.join(d, "hud.h"))
    print("구역분리 레이아웃 패치 완료.")


if __name__ == "__main__":
    main()
