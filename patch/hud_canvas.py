#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI용 HUD 캔버스/미세배치 (hud_eta→hud_mini→hud_layout 다음 적용).

1) hud_box_nudge "<dx> <dy>": 화살표+차로(그림 박스)를 평면에서 dx,dy 픽셀만큼 통째로 미세 이동(음수 가능).
2) 캔버스 숫자(hud_canvas): 거리·도착시간·남은거리·다음거리를 우리가 '둥근 획 폴리곤'으로 직접 그려
   원하는 좌표에 자유 배치. 각 요소 위치는 재빌드 없이 차에서 스위치로 지정:
     hud_canvas              (존재=켬)
     hud_canvas_dist "x y size"   (예: "120 60 40")  size=글자 높이(평면 px), 0=안 그림
     hud_canvas_eta  "x y size"
     hud_canvas_rem  "x y size"
     hud_canvas_next "x y size"   (다음턴: 화살표 글리프 + 다음거리)
   좌표는 그림 평면 좌표(6WB 0x1F 평면 221x158 기준). 한글 도로명은 글꼴 때문에 여기 안 그림(클러스터 텍스트 유지).
   숫자는 카운트다운을 따라 매 틱 갱신(값이 바뀌면 그림을 다시 그림).

주의: 6WB 평면용. 폴리곤은 화살표(아이템 0..g_picPolys)와 split(192+) 사이 범위에 그려 충돌 피함(상한 190, 넘으면 중단).

사용법: python3 hud_canvas.py <src_dir>
"""
import sys, os


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_canvas] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


# ---- 전역 (hud_layout 의 g_zoneFresh 뒤에 붙임) ----
GLOBALS_ANCHOR = "bool g_zoneFresh = true;"
GLOBALS_NEW = """bool g_zoneFresh = true;
// MINI: 캔버스 숫자(hud_canvas) + 박스 미세 오프셋(hud_box_nudge)
bool g_canvas;
s16 g_cDist[3], g_cEta[3], g_cRem[3], g_cNext[3];  // x,y,size (평면 좌표); size 0 = 안 그림
u32 g_lastCanvasHash = ~0u;
s16 g_boxDx, g_boxDy;"""

# ---- polygon() 에 박스 미세 오프셋: toWide 블록 뒤 ----
NUDGE_ANCHOR = """  if (g_6wb) {  // the 6WB's junction-view plane 0x1F/0x20 (hudshapes.h toWide: x 1:1, y 5/4 against its perspective, as 1.2.12)
    k = whole ? toWidePoly(q, k) : toWide(q, k);
    if (k < 3)
      return true;
  }"""
NUDGE_NEW = NUDGE_ANCHOR + """
  if (g_boxDx || g_boxDy)  // MINI: hud_box_nudge — 화살표/차로 박스 통째 미세 이동
    for (u32 i = 0; i < k; i++) {
      q[i].x = (s16)(q[i].x + g_boxDx);
      q[i].y = (s16)(q[i].y + g_boxDy);
    }"""

# ---- 캔버스 렌더러 (drawPicture 앞에 정의) ----
CANVAS_BLOCK = r"""// MINI: 캔버스 숫자 렌더러 — 숫자/기호를 '둥근 획 폴리곤'으로 직접 그려 평면 좌표에 자유 배치. 획은 각 선분을 사각형(quad)으로,
// 끝점은 다이아몬드로 둥글게. 채움만 보냄(6WB 외곽선 없음: 작은 숫자가 깔끔). 한글은 여기서 안 그림.
u32 isqrtZ(u32 v) {
  u32 r = 0, b = 1u << 30;
  while (b > v)
    b >>= 2;
  while (b) {
    if (v >= r + b) {
      v -= r + b;
      r = (r >> 1) + b;
    } else
      r >>= 1;
    b >>= 2;
  }
  return r;
}
bool sendFill(u16 h, u16 idx, const Pt *q, u32 k) {  // 채운 폴리곤(type 3)만
  static u8 d[kPolyMsg];
  be16(d, h);
  be16(d + 2, idx);
  d[4] = 3;
  d[5] = (u8)k;
  for (u32 i = 0; i < k; i++) {
    be16(d + 6 + 4 * i, (u16)q[i].x);
    be16(d + 8 + 4 * i, (u16)q[i].y);
  }
  return call(kAddPolygon, d, 6 + 4 * k);
}
// 글리프 인코딩: 획 반복 [점수 n][x,y]*n, 0 으로 끝. 격자 0..60(x) 0..90(y). (., : 는 1점 획 = 다이아몬드 점)
const u8 *glyphOf(char c) {
  static const u8 g0[] = {7, 30,6, 10,30, 10,60, 30,84, 50,60, 50,30, 30,6, 0};
  static const u8 g1[] = {3, 14,28, 30,10, 30,84, 2, 16,84, 44,84, 0};
  static const u8 g2[] = {5, 10,26, 30,8, 50,26, 14,84, 50,84, 0};
  static const u8 g3[] = {5, 10,16, 42,10, 26,46, 46,66, 10,84, 0};
  static const u8 g4[] = {4, 40,84, 40,8, 8,58, 56,58, 0};
  static const u8 g5[] = {6, 50,10, 16,10, 13,42, 44,42, 44,70, 12,86, 0};
  static const u8 g6[] = {7, 48,12, 20,14, 11,52, 28,84, 50,64, 32,44, 14,52, 0};
  static const u8 g7[] = {3, 8,10, 52,10, 22,84, 0};
  static const u8 g8[] = {5, 30,8, 14,22, 30,42, 46,22, 30,8, 5, 30,42, 12,64, 30,86, 48,64, 30,42, 0};
  static const u8 g9[] = {7, 12,82, 40,76, 49,38, 30,8, 11,28, 30,46, 49,38, 0};
  static const u8 gdot[] = {1, 30,84, 0};
  static const u8 gcol[] = {1, 30,34, 1, 30,66, 0};
  static const u8 gk[] = {2, 10,10, 10,84, 2, 40,44, 14,60, 2, 20,54, 44,84, 0};
  static const u8 gm[] = {2, 8,84, 8,46, 3, 8,50, 26,46, 26,84, 3, 26,50, 44,46, 44,84, 0};
  static const u8 gL[] = {2, 52,46, 12,46, 2, 12,46, 28,30, 2, 12,46, 28,62, 0};  // <
  static const u8 gR[] = {2, 8,46, 48,46, 2, 48,46, 32,30, 2, 48,46, 32,62, 0};   // >
  static const u8 gU[] = {2, 30,84, 30,14, 2, 30,14, 16,30, 2, 30,14, 44,30, 0};  // ^
  static const u8 gQ[] = {2, 48,66, 14,20, 2, 14,20, 34,22, 2, 14,20, 16,42, 0};  // up-left
  static const u8 gE[] = {2, 12,66, 46,20, 2, 46,20, 26,22, 2, 46,20, 44,42, 0};  // up-right
  static const u8 gu[] = {5, 14,18, 14,62, 30,84, 46,62, 46,18, 0};               // U-turn
  static const u8 gclock[] = {7, 30,10, 11,32, 11,58, 30,80, 49,58, 49,32, 30,10, 2, 30,45, 30,26, 2, 30,45, 42,52, 0};  // 시계(도착시간)
  static const u8 gflag[] = {2, 14,10, 14,84, 3, 14,16, 46,27, 14,38, 0};         // 깃발(남은거리)
  switch (c) {
    case 1: return gclock;
    case 2: return gflag;
    case '0': return g0;  case '1': return g1;  case '2': return g2;  case '3': return g3;
    case '4': return g4;  case '5': return g5;  case '6': return g6;  case '7': return g7;
    case '8': return g8;  case '9': return g9;  case '.': return gdot; case ':': return gcol;
    case 'k': return gk;  case 'm': return gm;  case '<': return gL;   case '>': return gR;
    case '^': return gU;  case 'q': return gQ;  case 'e': return gE;   case 'U': return gu;
    default: return 0;
  }
}
// 다음 아이템 번호를 쓸 수 있으면 true. mode 0: 캔버스(190 미만), 1: ADAS 등(190..199 split/구분선 예약은 건너뛰고 255 미만)
u16 g_itemHigh;  // mode 1 로 쓴 가장 높은 번호 + 1(눈금 hud_calib 가 그 뒤부터 그리려고; drawCalib 이 그림마다 0 으로)
inline bool itemTake(u16 &item, int mode) {
  if (!mode)
    return item < 190;
  if (item >= 190 && item < 200)
    item = 200;
  if (item >= 255)
    return false;
  if (item + 1 > g_itemHigh)
    g_itemHigh = (u16)(item + 1);
  return true;
}
void drawGlyph(u16 buf, u16 &item, const u8 *g, s16 ox, s16 oy, s16 size, int mode = 0) {
  s16 half = (s16)(size / 13);
  if (half < 1)
    half = 1;
  while (*g) {
    u8 ns = *g++;
    s16 px[16], py[16];
    u32 np = 0;
    for (u8 i = 0; i < ns && np < 16; i++) {
      int gx = *g++, gy = *g++;
      px[np] = (s16)(ox + gx * size / 90);
      py[np] = (s16)(oy + gy * size / 90);
      np++;
    }
    for (u32 i = 0; i + 1 < np; i++) {
      int dx = px[i + 1] - px[i], dy = py[i + 1] - py[i];
      u32 len = isqrtZ((u32)(dx * dx + dy * dy));
      if (!len)
        continue;
      int nx = floorDiv((s64)(-dy * half), (s64)len), ny = floorDiv((s64)(dx * half), (s64)len);  // 변수 나눗셈 금지 → floorDiv(shift-subtract)
      Pt q[4];
      q[0].x = (s16)(px[i] + nx);     q[0].y = (s16)(py[i] + ny);
      q[1].x = (s16)(px[i + 1] + nx); q[1].y = (s16)(py[i + 1] + ny);
      q[2].x = (s16)(px[i + 1] - nx); q[2].y = (s16)(py[i + 1] - ny);
      q[3].x = (s16)(px[i] - nx);     q[3].y = (s16)(py[i] - ny);
      if (itemTake(item, mode))
        sendFill(buf, item++, q, 4);
    }
    u32 ends[2] = {0, np ? np - 1 : 0};
    for (u32 e = 0; e < (np > 1 ? 2u : 1u); e++) {
      u32 vi = ends[e];
      Pt dmd[4];
      dmd[0].x = (s16)(px[vi] + half); dmd[0].y = py[vi];
      dmd[1].x = px[vi];               dmd[1].y = (s16)(py[vi] + half);
      dmd[2].x = (s16)(px[vi] - half); dmd[2].y = py[vi];
      dmd[3].x = px[vi];               dmd[3].y = (s16)(py[vi] - half);
      if (itemTake(item, mode))
        sendFill(buf, item++, dmd, 4);
    }
  }
}
void drawCanvasStr(u16 buf, u16 &item, const char *s, s16 ox, s16 oy, s16 size) {
  s16 adv = (s16)(size * 46 / 90);
  s16 x = ox;
  for (; *s; s++) {
    char c = *s;
    if (c == ' ') {
      x = (s16)(x + adv * 3 / 5);
      continue;
    }
    const u8 *g = glyphOf(c);
    if (g)
      drawGlyph(buf, item, g, x, oy, size);
    x = (s16)(x + ((c == '.' || c == ':') ? adv * 2 / 5 : adv));
  }
}
char canvasArrow(u32 t) {
  switch (t) {
    case 1: case 20: case 47: return '<';
    case 2: case 21: case 48: return '>';
    case 49: case 13: case 22: case 52: return 'q';
    case 50: case 14: case 23: case 53: return 'e';
    case 4: case 18: case 19: case 26: return 'U';
    default: return '^';
  }
}
u32 canvasHash(const Guide &g, const char *dn) {
  u32 h = 2166136261u;
  for (const char *p = dn; *p; p++)
    h = (h ^ (u8)*p) * 16777619u;
  for (const char *p = g.etaS; *p; p++)
    h = (h ^ (u8)*p) * 16777619u;
  for (const char *p = g.remS; *p; p++)
    h = (h ^ (u8)*p) * 16777619u;
  for (const char *p = g.nStr; *p; p++)
    h = (h ^ (u8)*p) * 16777619u;
  return h * 31 + (g.hasNext ? 1u : 0u);
}
void drawCanvas(u16 buf, const Guide &g) {
  if (!g_canvas)
    return;
  u16 item = (u16)(g_picPolys < 189 ? g_picPolys : 189);  // 화살표 메인(0..g_picPolys) 뒤, split(192+) 앞
  callHB(kSetFillColor, buf, kFill);
  char dn[9], du[8];
  splitDist(g, dn, du);
  if (g_cDist[2] > 0) {
    char s[16];
    u32 k = 0;
    for (const char *p = dn; *p && k < 13; p++)
      s[k++] = *p;
    for (const char *p = du; *p && k < 15; p++)
      s[k++] = *p;
    s[k] = 0;
    drawCanvasStr(buf, item, s, g_cDist[0], g_cDist[1], g_cDist[2]);
  }
  if (g_cEta[2] > 0 && g.etaS[0]) {
    char s[20];
    s[0] = 1;  // 시계 아이콘 + 도착시간
    s[1] = ' ';
    u32 k = 2;
    for (const char *p = g.etaS; *p && k < 19; p++)
      s[k++] = *p;
    s[k] = 0;
    drawCanvasStr(buf, item, s, g_cEta[0], g_cEta[1], g_cEta[2]);
  }
  if (g_cRem[2] > 0 && g.remS[0]) {
    char s[20];
    s[0] = 2;  // 깃발 아이콘 + 남은거리
    s[1] = ' ';
    u32 k = 2;
    for (const char *p = g.remS; *p && k < 19; p++)
      if (*p != ' ')
        s[k++] = *p;
    s[k] = 0;
    drawCanvasStr(buf, item, s, g_cRem[0], g_cRem[1], g_cRem[2]);
  }
  if (g_cNext[2] > 0 && g.hasNext) {
    char nx[20];
    u32 k = 0;
    char a = canvasArrow(g.nType);
    if (a) {
      nx[k++] = a;
      nx[k++] = ' ';
    }
    for (const char *p = g.nStr; *p && k < 19; p++)
      if (*p != ' ')
        nx[k++] = *p;
    nx[k] = 0;
    drawCanvasStr(buf, item, nx, g_cNext[0], g_cNext[1], g_cNext[2]);
  }
}
void readPlace(const char *name, s16 *o) {
  u32 v[3];
  o[0] = o[1] = o[2] = 0;
  if (readNums(name, v, 3) == 3) {
    o[0] = (s16)v[0];
    o[1] = (s16)v[1];
    o[2] = (s16)v[2];
  }
}
int readSigned2(const char *name, int *a, int *b) {
  char path[96];
  snprintf(path, sizeof path, HUD_SWITCHES "%s", name);
  int fd = open(path, 0);
  if (fd < 0)
    return -1;
  char t[64];
  long n = read(fd, t, sizeof t - 1);
  close(fd);
  if (n < 0)
    n = 0;
  t[n] = 0;
  int out[2];
  u32 k = 0;
  for (char *q = t; *q && k < 2;) {
    if (*q == '-' || (*q >= '0' && *q <= '9')) {
      int sg = 1;
      if (*q == '-') {
        sg = -1;
        q++;
      }
      int x = 0;
      while (*q >= '0' && *q <= '9')
        x = x * 10 + (*q++ - '0');
      out[k++] = sg * x;
    } else
      q++;
  }
  if (k == 2) {
    *a = out[0];
    *b = out[1];
    return 2;
  }
  return (int)k;
}
void reReadCanvas() {  // MINI: 캔버스/nudge/zoned 스위치만 다시 읽음(워커가 주기적으로 호출 → 드래그 적용 즉시 반영)
  g_zoned = readSwitch("hud_zoned", 0, 0);
  g_canvas = readSwitch("hud_canvas", 0, 0);
  readPlace("hud_canvas_dist", g_cDist);
  readPlace("hud_canvas_eta", g_cEta);
  readPlace("hud_canvas_rem", g_cRem);
  readPlace("hud_canvas_next", g_cNext);
  int dx = 0, dy = 0;
  g_boxDx = g_boxDy = 0;
  if (readSigned2("hud_box_nudge", &dx, &dy) == 2) {
    g_boxDx = (s16)dx;
    g_boxDy = (s16)dy;
  }
}
void drawPicture(u16 buf, const Guide &g, u32 level, bool high) {"""
CANVAS_ANCHOR = "void drawPicture(u16 buf, const Guide &g, u32 level, bool high) {"

# ---- drawPicture 끝에 캔버스 호출 ----
DRAWPIC_END_OLD = """      polygon(buf, (u16)i, s.p[i], s.k[i]);
    }
  }
}
// The buffer now shown: SwitchVisibility, as the navigation does;"""
DRAWPIC_END_NEW = """      polygon(buf, (u16)i, s.p[i], s.k[i]);
    }
  }
  drawCanvas(buf, g);  // MINI: 캔버스 숫자(hud_canvas)
}
// The buffer now shown: SwitchVisibility, as the navigation does;"""

# ---- zoneOverride 에 캔버스/nudge 스위치 읽기 추가 ----
ZONEREAD_OLD = """             (u32)hRem, (u32)hEta, (u32)hNextDist, (u32)hNextRoad);
    g_log(m);
  }
}
void textOverride() {"""
ZONEREAD_NEW = """             (u32)hRem, (u32)hEta, (u32)hNextDist, (u32)hNextRoad);
    g_log(m);
  }
  g_canvas = readSwitch("hud_canvas", 0, 0);
  readPlace("hud_canvas_dist", g_cDist);
  readPlace("hud_canvas_eta", g_cEta);
  readPlace("hud_canvas_rem", g_cRem);
  readPlace("hud_canvas_next", g_cNext);
  {
    int dx = 0, dy = 0;
    g_boxDx = g_boxDy = 0;
    if (readSigned2("hud_box_nudge", &dx, &dy) == 2) {
      g_boxDx = (s16)dx;
      g_boxDy = (s16)dy;
    }
  }
  if ((g_canvas || g_boxDx || g_boxDy) && g_log)
    g_log("CarPlayMenu: HUD: canvas numbers / box nudge on (hud_canvas, hud_canvas_dist/eta/rem/next \\"x y size\\", hud_box_nudge \\"dx dy\\")");
}
void textOverride() {"""

# ---- 워커(showRound): 캔버스 숫자 변경 시 재그리기 ----
WANT_OLD = "  bool want = newMan || blinkZone != g_blinking || (!blinkZone && g_fillOn && level != g_level);"
WANT_NEW = """  bool want = newMan || blinkZone != g_blinking || (!blinkZone && g_fillOn && level != g_level);
  if (g_canvas && canvasHash(g, dn) != g_lastCanvasHash)  // MINI: 숫자(거리/ETA/남은거리/다음)가 바뀌면 그림 다시
    want = true;"""

LEVELSET_OLD = """    g_level = level;
    if (newMan && (first || verbose()) && g.roadFrom == 3 && g_log)"""
LEVELSET_NEW = """    g_level = level;
    if (g_canvas)
      g_lastCanvasHash = canvasHash(g, dn);
    if (newMan && (first || verbose()) && g.roadFrom == 3 && g_log)"""

# ---- drawClear 에서 캔버스 해시 리셋 ----
CLEAR_OLD = """  callHB(kSetVisibility, hStreet, 0);
  if (g_zoned)
    clearZone();"""
CLEAR_NEW = """  callHB(kSetVisibility, hStreet, 0);
  if (g_zoned)
    clearZone();
  g_lastCanvasHash = ~0u;"""

# ---- 워커: 2초마다 캔버스/nudge 스위치 재읽기 → 드래그 '적용'이 재연결 없이 반영 ----
RECHECK_OLD = """    runCmds();
    if (kombi)
      continue;"""
RECHECK_NEW = """    runCmds();
    {  // MINI: 캔버스/구역/nudge 스위치 live 재읽기(2초) — 편집기의 '적용'이 재연결 없이 HUD 에 반영
      static u32 g_cfgMs;
      u32 nowc = nowMs();
      if (nowc - g_cfgMs > 2000) {
        g_cfgMs = nowc;
        s16 pd[3], pe[3], pr[3], pn[3];
        for (int i = 0; i < 3; i++) {
          pd[i] = g_cDist[i];
          pe[i] = g_cEta[i];
          pr[i] = g_cRem[i];
          pn[i] = g_cNext[i];
        }
        s16 pbx = g_boxDx, pby = g_boxDy;
        bool pc = g_canvas, pz = g_zoned;
        reReadCanvas();
        bool chg = pc != g_canvas || pz != g_zoned || pbx != g_boxDx || pby != g_boxDy;
        for (int i = 0; i < 3; i++)
          if (pd[i] != g_cDist[i] || pe[i] != g_cEta[i] || pr[i] != g_cRem[i] || pn[i] != g_cNext[i])
            chg = true;
        if (chg) {  // 바뀌면 그림 다시(화살표 nudge + 숫자 위치 반영)
          g_shown = false;
          g_fresh = true;
          g_lastCanvasHash = ~0u;
        }
      }
    }
    if (kombi)
      continue;"""


def patch_hud(p):
    s = open(p, encoding="utf-8").read()
    s = repl(s, GLOBALS_ANCHOR, GLOBALS_NEW, "canvas.globals")
    s = repl(s, NUDGE_ANCHOR, NUDGE_NEW, "canvas.nudge")
    s = repl(s, CANVAS_ANCHOR, CANVAS_BLOCK, "canvas.block")
    s = repl(s, DRAWPIC_END_OLD, DRAWPIC_END_NEW, "canvas.drawPicEnd")
    s = repl(s, ZONEREAD_OLD, ZONEREAD_NEW, "canvas.zoneRead")
    s = repl(s, WANT_OLD, WANT_NEW, "canvas.want")
    s = repl(s, LEVELSET_OLD, LEVELSET_NEW, "canvas.levelSet")
    s = repl(s, CLEAR_OLD, CLEAR_NEW, "canvas.clearReset")
    s = repl(s, RECHECK_OLD, RECHECK_NEW, "canvas.recheck")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (캔버스 숫자 + 박스 미세 오프셋)")


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_canvas.py <src_dir>")
    patch_hud(os.path.join(sys.argv[1], "hud.h"))
    print("캔버스/미세배치 패치 완료.")


if __name__ == "__main__":
    main()
