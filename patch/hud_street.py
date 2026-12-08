#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
hud_street.py — 한글 도로명을 그림 평면(0x1F)에 우리 폴리곤으로 직접 그린다(hud_street_canvas).

OEM 도로명 텍스트는 위치 고정(HUDTerminal 한계). 자유 위치에 그리려면 평면에 폴리곤으로 그려야 한다.
빌드 시 만든 hangul.bin(tools/hangul/build_hangul_table.py, 음절→컨투어 폴리곤, 격자 100)을
/var/opt/hmi/data/rw/carplaymenu/hangul.bin 에서 1회 로드해 이진탐색으로 음절을 찾아 sendFill 로 채운다.
없는 음절은 '?' 로 표기. freestanding(정수 전용, 변수 나눗셈·float·__aeabi 없음).

스위치:
  hud_street_canvas "x y size"   도로명을 (x,y)에 글자높이 size 로 그림(없으면 미표시)
  hud_street_colour "<idx>"      글자색 팔레트 인덱스(기본 4=흰). 추후 야간 등 조정용

주의(실차 확인): 구멍(ㅇㅁㅂ 내부)은 컨투어를 따로 채우므로 메워질 수 있음(첫 통합). 클러스터가
even-odd 로 채우면 그대로, 아니면 구멍은 빌드 시 keyhole 브리지로 처리 필요. item 예산(~256/그림)은
캔버스+ADAS 와 공유 — 긴 이름은 hud_street_max 로 제한.
"""
import os
import sys

DRAW_BLOCK = r"""
// ===== 한글 도로명 폴리곤(hud_street_canvas) — hangul.bin, freestanding 정수 =====
#ifndef STREET_DB_MAX
#define STREET_DB_MAX 262144
#endif
static u8  g_streetDb[STREET_DB_MAX];
static int g_streetDbLen = -1;         // -1 미시도, 0 없음/실패, >0 바이트수
static u32 g_hgNSyl = 0, g_hgIdxOff = 16, g_hgContOff = 0, g_hgPtOff = 0;

static inline u32 st_rd16(const u8 *p) { return (u32)p[0] | (u32)p[1] << 8; }
static inline u32 st_rd32(const u8 *p) { return (u32)p[0] | (u32)p[1] << 8 | (u32)p[2] << 16 | (u32)p[3] << 24; }

static void streetLoadDb() {
  g_streetDbLen = 0;
  int fd = open(HUD_SWITCHES "hangul.bin", 0);   // 스위치 폴더(실차 /var/opt/hmi/data/rw/carplaymenu/)
  if (fd < 0) return;
  int total = 0;
  for (;;) {
    long n = read(fd, g_streetDb + total, (long)(STREET_DB_MAX - total));
    if (n <= 0) break;
    total += (int)n;
    if (total >= STREET_DB_MAX) break;
  }
  close(fd);
  if (total < 16 || st_rd32(g_streetDb) != 0x42444748u) return;   // 'HGDB'
  // 헤더: magic(4) ver(4) grid(2) nSyl(2) nPoint(4). 격자는 빌드 기본 100 가정(상수 나눗셈).
  g_hgNSyl   = st_rd16(g_streetDb + 10);
  g_hgIdxOff = 16;
  g_hgContOff = g_hgIdxOff + g_hgNSyl * 6;
  u32 ncont = 0;
  for (u32 i = 0; i < g_hgNSyl; i++) {
    u32 cs = st_rd16(g_streetDb + g_hgIdxOff + i * 6 + 2);
    u32 nc = st_rd16(g_streetDb + g_hgIdxOff + i * 6 + 4);
    if (cs + nc > ncont) ncont = cs + nc;
  }
  g_hgPtOff = g_hgContOff + ncont * 4;
  g_streetDbLen = total;
}

// 음절 코드 → 인덱스(코드 오름차순 이진탐색). 못 찾으면 -1.
static int hgFind(u32 code) {
  int lo = 0, hi = (int)g_hgNSyl - 1;
  while (lo <= hi) {
    int mid = (lo + hi) >> 1;
    u32 c = st_rd16(g_streetDb + g_hgIdxOff + mid * 6);
    if (c == code) return mid;
    if (c < code) lo = mid + 1; else hi = mid - 1;
  }
  return -1;
}

// 한 음절의 컨투어들을 (ox,oy)에 글자높이 size 로 채운다(격자 100 → 상수 나눗셈).
static void drawHgSyl(u16 buf, u16 &item, u32 colour, int si, s16 ox, s16 oy, s16 size) {
  u32 cs = st_rd16(g_streetDb + g_hgIdxOff + si * 6 + 2);
  u32 nc = st_rd16(g_streetDb + g_hgIdxOff + si * 6 + 4);
  (void)colour;
  for (u32 ci = cs; ci < cs + nc; ci++) {
    u32 ps = st_rd16(g_streetDb + g_hgContOff + ci * 4);
    u32 np = st_rd16(g_streetDb + g_hgContOff + ci * 4 + 2);
    if (np < 3) continue;
    Pt q[96];
    u32 k = 0;
    for (u32 j = 0; j < np && k < 96; j++) {
      u32 px = g_streetDb[g_hgPtOff + (ps + j) * 2];
      u32 py = g_streetDb[g_hgPtOff + (ps + j) * 2 + 1];
      q[k].x = (s16)(ox + (int)px * size / 100);
      q[k].y = (s16)(oy + (int)py * size / 100);
      k++;
    }
    if (item < 255) sendFill(buf, item++, q, k);
  }
}

// '?' 글리프(없는 음절). 격자 0..100 기준 두 폴리곤(갈고리 + 점). 비볼록 OK.
static void drawHgQ(u16 buf, u16 &item, s16 ox, s16 oy, s16 size) {
  static const s16 hook[][2] = { {30,20},{58,10},{80,26},{76,44},{56,56},{56,66},{40,66},{40,52},{58,44},{64,30},{50,22},{34,30} };
  static const s16 dot[][2]  = { {40,78},{56,78},{56,92},{40,92} };
  Pt q[12];
  u32 n = sizeof hook / sizeof hook[0];
  for (u32 i = 0; i < n; i++) { q[i].x = (s16)(ox + hook[i][0] * size / 100); q[i].y = (s16)(oy + hook[i][1] * size / 100); }
  if (item < 255) sendFill(buf, item++, q, n);
  for (u32 i = 0; i < 4; i++) { q[i].x = (s16)(ox + dot[i][0] * size / 100); q[i].y = (s16)(oy + dot[i][1] * size / 100); }
  if (item < 255) sendFill(buf, item++, q, 4);
}

// 도로명을 평면에 그린다. g.road(UTF-8) → 코드포인트 → 한글은 표에서, 없으면 '?'.
void drawStreet(u16 buf, const Guide &g) {
  u32 pp[3];
  if (readNums("hud_street_canvas", pp, 3) < 3) return;      // 꺼짐
  s16 ox = (s16)pp[0], oy = (s16)pp[1], size = (s16)pp[2];
  if (size < 8 || size > 120) return;
  if (g_streetDbLen < 0) streetLoadDb();
  if (g_streetDbLen <= 0) return;                            // 표 없음
  u32 cv[1];
  u32 colour = readNums("hud_street_colour", cv, 1) >= 1 ? cv[0] : 4;  // 기본 흰(4)
  callHB(kSetFillColor, buf, (u8)colour);     // 글자색 직접 지정(순서 무관, hud_street_colour 반영)
  u32 cp[32];
  u32 k = utf8Dec(g.road, cp, 32);
  u16 item = g_canvasEnd;                    // 캔버스 다음부터; 뒤에 ADAS 가 g_canvasEnd 로 이어 씀
  s16 x = ox;
  for (u32 i = 0; i < k; i++) {
    if (item >= 186) break;                  // 190..199(split/구분선) · 200..254(ADAS) 침범 금지
    u32 c = cp[i];
    if (c == ' ') { x = (s16)(x + size / 3); continue; }
    if (isHangul(c)) {
      int si = hgFind(c);
      if (si >= 0) drawHgSyl(buf, item, colour, si, x, oy, size);
      else drawHgQ(buf, item, x, oy, size);
      x = (s16)(x + size + size / 16);
    } else {
      // 숫자/영문 등은 폭만 전진(필요하면 추후 기존 획 글리프로)
      x = (s16)(x + size * 46 / 90);
    }
    if (x > 221) break;
  }
  g_canvasEnd = item;                        // ADAS 가 여기서 이어 쓰도록 반영
}
"""

DEF_ANCHOR = "void drawPicture(u16 buf, const Guide &g, u32 level, bool high) {"
CALL_ADAS = "  drawAdas(buf);  // MINI: ADAS 과속카메라/제한속도(hud_adas)"
CALL_CANVAS = "  drawCanvas(buf, g);  // MINI: 캔버스 숫자(hud_canvas)"
CALL_STREET = "\n  drawStreet(buf, g);  // MINI: 한글 도로명 평면 그리기(hud_street_canvas)"


def repl(s, old, new, label, n=1):
    c = s.count(old)
    if c != n:
        raise SystemExit(f"[hud_street] 앵커 '{label}' {c}회 매칭({n}회여야 함)")
    return s.replace(old, new)


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_street.py <src_dir>")
    hud = os.path.join(sys.argv[1], "hud.h")
    if not os.path.isfile(hud):
        raise SystemExit("[hud_street] hud.h 없음: " + hud)
    with open(hud, encoding="utf-8") as f:
        s = f.read()
    if "drawStreet(" in s:
        print("[hud_street] 이미 적용됨 — 건너뜀")
        return
    # 정의: drawPicture 정의 직전
    s = repl(s, DEF_ANCHOR, DRAW_BLOCK + "\n" + DEF_ANCHOR, "drawPicture 정의")
    # 호출: 캔버스 뒤·ADAS 앞 — 캔버스→한글→ADAS 가 g_canvasEnd 로 아이템을 순차 분배
    if CALL_CANVAS in s:
        s = repl(s, CALL_CANVAS, CALL_CANVAS + CALL_STREET, "drawCanvas 호출")
    elif CALL_ADAS in s:
        s = repl(s, CALL_ADAS, CALL_STREET + "\n" + CALL_ADAS, "drawAdas 호출")
    else:
        raise SystemExit("[hud_street] 호출 앵커 없음(drawCanvas/drawAdas)")
    with open(hud, "w", encoding="utf-8") as f:
        f.write(s)
    print("[hud_street] hud.h 에 한글 도로명(drawStreet) 주입 완료 — DB=hangul.bin, 스위치 hud_street_canvas")


if __name__ == "__main__":
    main()
