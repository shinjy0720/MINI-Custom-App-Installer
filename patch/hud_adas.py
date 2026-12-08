#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
hud_adas.py — ADAS v1: 과속카메라/제한속도 HUD 오버레이를 렌더러에 내장한다.

왜 렌더러 내장인가:
  별도 QNX 수집 바이너리는 QNX SDP 6.5 가 있어야 빌드되는데 우리에겐 없다.
  그래서 질의 로직(tools/adas/adas_query.h, freestanding·정수 전용·나눗셈/플로트 헬퍼 0)을
  CarPlayMenu HUD 렌더러(libCarPlayMenu-hud.so, 같은 freestanding 제약) 안에 그대로 주입한다.

v1 동작:
  * cameras.bin(공공데이터 data.go.kr 전국무인교통단속카메라 → tools/adas/build_camera_db.py)을
    /var/opt/hmi/data/rw/carplaymenu/cameras.bin 에서 1회 메모리 로드.
  * 위치/방위는 스위치 파일 hud_adas_gps "<lat_e5> <lon_e5> <heading> [speed]" 로 받는다.
    - 지금은 수동/페이크(테스트로 좌표를 직접 써 넣어 표지가 뜨는지 확인 = 사용자의 'A 해보기').
    - 실차 GPS/KAFAS 피드는 아직 어디서 나오는지 미확인 → 'A 안 뜨면 실차 신호 캡쳐' 후,
      캡쳐한 피드를 이 스위치에 써 주는 작은 업데이터를 붙이면 그대로 동작(포맷 동일).
  * 전방 cone(기본 60°) + 카메라 방위 일치(기본 ±90°) 필터로 가장 가까운 카메라 1개를 골라
    제한속도 표지(테두리 사각 + 숫자) + 카메라 거리(아이콘 + m)를 그린다.

스위치:
  hud_adas            존재 시 기능 ON
  hud_adas_gps        "<lat_e5> <lon_e5> <heading_deg> [speed_kmh]"
  hud_adas_at         "<x> <y> [size]"  표지 앵커(평면좌표). 기본 150 20 42

아이템 번호: 200~254 사용(캔버스 0..190 / divider 192 와 충돌 없음, 평면 최대 256).
그리기 프리미티브(sendFill/Pt/kFill/callHB/glyphOf/isqrtZ/floorDiv)는 hud_canvas 가 이미 정의.
파일 I/O(open/read/close)는 HMI 프로세스 libc 에 동적 링크(기존 readSwitch 와 동일).

사용법: python3 patch/hud_adas.py <src_dir>    (hud_canvas, hud_divider 적용 후, 체인 마지막)
"""
import os
import sys

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
QUERY_H = os.path.join(REPO, "tools", "adas", "adas_query.h")


def load_query_body():
    """adas_query.h 본문을 inject 용으로 읽는다(include guard 제거, stdint 유지)."""
    with open(QUERY_H, encoding="utf-8") as f:
        src = f.read()
    out = []
    for ln in src.splitlines():
        s = ln.strip()
        if s in ("#ifndef ADAS_QUERY_H", "#define ADAS_QUERY_H", "#endif",
                 "#endif /* ADAS_QUERY_H */", "#endif // ADAS_QUERY_H"):
            continue
        out.append(ln)
    return "\n".join(out).strip()


# ── 190+ 아이템대 전용 그리기 + drawAdas ──────────────────────────────────────
# hud_canvas 의 drawGlyph 는 item<190 하드캡이라 200번대를 못 그린다. glyphOf/sendFill/
# Pt/isqrtZ/floorDiv 는 그대로 재사용하고 가드만 255 로 올린 복제본을 둔다.
DRAW_BLOCK = r"""
// ===== ADAS 그리기 (전용 글리프 드로어 + drawAdas) — item 200..254 =====
#ifndef ADAS_DB_MAX
#define ADAS_DB_MAX (320 * 1024)   // 전국 무인단속 ~2만대 커버(16B/대 + 그리드)
#endif
static u8  g_adasDb[ADAS_DB_MAX];
static int g_adasDbLen = -1;       // -1 미시도, 0 없음/실패, >0 바이트수

static void adasLoadDb() {
  g_adasDbLen = 0;
  int fd = open("/var/opt/hmi/data/rw/carplaymenu/cameras.bin", 0);
  if (fd < 0) return;
  int total = 0;
  for (;;) {
    long n = read(fd, g_adasDb + total, (long)(ADAS_DB_MAX - total));
    if (n <= 0) break;
    total += (int)n;
    if (total >= ADAS_DB_MAX) break;
  }
  close(fd);
  if (total >= 64 && adas_rd32(g_adasDb) == 0x42444341u) g_adasDbLen = total;  // 'ACDB'
}

// item<255 가드만 다른 drawGlyph 복제(hud_canvas 의 것과 획/다이아몬드 동일)
void adasGlyph(u16 buf, u16 &item, const u8 *g, s16 ox, s16 oy, s16 size) {
  s16 half = (s16)(size / 13);
  if (half < 1) half = 1;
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
      if (!len) continue;
      int nx = floorDiv((s64)(-dy * half), (s64)len), ny = floorDiv((s64)(dx * half), (s64)len);
      Pt q[4];
      q[0].x = (s16)(px[i] + nx);     q[0].y = (s16)(py[i] + ny);
      q[1].x = (s16)(px[i + 1] + nx); q[1].y = (s16)(py[i + 1] + ny);
      q[2].x = (s16)(px[i + 1] - nx); q[2].y = (s16)(py[i + 1] - ny);
      q[3].x = (s16)(px[i] - nx);     q[3].y = (s16)(py[i] - ny);
      if (item < 255) sendFill(buf, item++, q, 4);
    }
    u32 ends[2] = {0, np ? np - 1 : 0};
    for (u32 e = 0; e < (np > 1 ? 2u : 1u); e++) {
      u32 vi = ends[e];
      Pt dmd[4];
      dmd[0].x = (s16)(px[vi] + half); dmd[0].y = py[vi];
      dmd[1].x = px[vi];               dmd[1].y = (s16)(py[vi] + half);
      dmd[2].x = (s16)(px[vi] - half); dmd[2].y = py[vi];
      dmd[3].x = px[vi];               dmd[3].y = (s16)(py[vi] - half);
      if (item < 255) sendFill(buf, item++, dmd, 4);
    }
  }
}
void adasStr(u16 buf, u16 &item, const char *s, s16 ox, s16 oy, s16 size) {
  s16 adv = (s16)(size * 46 / 90);
  s16 x = ox;
  for (; *s; s++) {
    char c = *s;
    if (c == ' ') { x = (s16)(x + adv * 3 / 5); continue; }
    const u8 *g = glyphOf(c);
    if (g) adasGlyph(buf, item, g, x, oy, size);
    x = (s16)(x + ((c == '.' || c == ':') ? adv * 2 / 5 : adv));
  }
}
// 채운 사각형(표지 테두리/아이콘). x0<x1, y0<y1.
void adasRect(u16 buf, u16 &item, s16 x0, s16 y0, s16 x1, s16 y1) {
  Pt q[4];
  q[0].x = x0; q[0].y = y0; q[1].x = x1; q[1].y = y0;
  q[2].x = x1; q[2].y = y1; q[3].x = x0; q[3].y = y1;
  if (item < 255) sendFill(buf, item++, q, 4);
}
// u32 → 10진 문자열(상수 /10 %10 → 컴파일러가 곱셈치환, __aeabi_uidiv 안 씀)
void adasNum(char *out, u32 v) {
  if (v == 0) { out[0] = '0'; out[1] = 0; return; }
  char tmp[12];
  int n = 0;
  while (v && n < 11) { tmp[n++] = (char)('0' + (v % 10)); v /= 10; }
  int k = 0;
  while (n) out[k++] = tmp[--n];
  out[k] = 0;
}

// ADAS 오버레이: 가장 가까운 전방 카메라의 제한속도 표지 + 거리.
void drawAdas(u16 buf) {
  if (!readSwitch("hud_adas", 0, 0)) return;          // 기능 OFF
  if (g_adasDbLen < 0) adasLoadDb();                   // 1회 로드
  if (g_adasDbLen <= 0) return;                        // DB 없음
  u32 gp[4];
  int ng = readNums("hud_adas_gps", gp, 4);
  if (ng < 3) return;                                  // lat lon head [speed]
  s32 lat = (s32)gp[0], lon = (s32)gp[1];
  int head = (int)gp[2];
  adas_qhit_t h = adas_query_buf(g_adasDb, lat, lon, head, 2000, 60, 90);
  if (!h.found) return;
  u32 at[3];
  s16 ax = 150, ay = 20, sz = 42;
  if (readNums("hud_adas_at", at, 3) >= 2) {
    ax = (s16)at[0]; ay = (s16)at[1];
    if (at[2] >= 16 && at[2] <= 120) sz = (s16)at[2];
  }
  callHB(kSetFillColor, buf, kFill);
  u16 item = 200;
  // 제한속도 표지: 테두리 사각(4변) + 숫자
  if (h.limit > 0) {
    char num[8];
    adasNum(num, (u32)h.limit);
    s16 w = (s16)(sz * 5 / 3), hh = (s16)(sz + 10);
    s16 x0 = ax, y0 = ay, x1 = (s16)(ax + w), y1 = (s16)(ay + hh);
    s16 t = 3;
    adasRect(buf, item, x0, y0, x1, (s16)(y0 + t));    // 상
    adasRect(buf, item, x0, (s16)(y1 - t), x1, y1);    // 하
    adasRect(buf, item, x0, y0, (s16)(x0 + t), y1);    // 좌
    adasRect(buf, item, (s16)(x1 - t), y0, x1, y1);    // 우
    adasStr(buf, item, num, (s16)(x0 + 8), (s16)(y0 + 5), sz);
  }
  // 카메라 거리: 아이콘(작은 채운 사각) + m
  if (h.type != 0) {
    char ds[12];
    adasNum(ds, (u32)h.dist_m);
    s16 cy = (s16)(ay + sz + 18);
    adasRect(buf, item, ax, cy, (s16)(ax + 10), (s16)(cy + 8));
    adasStr(buf, item, ds, (s16)(ax + 16), cy, (s16)(sz * 2 / 3));
  }
}
"""

DEF_ANCHOR = "void drawPicture(u16 buf, const Guide &g, u32 level, bool high) {"
# hud_divider 적용 후 drawPicture 안의 divider 호출부. hud_lanes_yield 는 이 줄은 안 건드림.
CALL_DIV = "  drawDivider(buf);  // MINI: 수평 구분선(hud_divider)"
CALL_CANVAS = "  drawCanvas(buf, g);  // MINI: 캔버스 숫자(hud_canvas)"
CALL_ADD = "\n  drawAdas(buf);  // MINI: ADAS 과속카메라/제한속도(hud_adas)"


def repl(s, old, new, label, n=1):
    c = s.count(old)
    if c != n:
        raise SystemExit(f"[hud_adas] 앵커 '{label}' {c}회 매칭({n}회여야 함)")
    return s.replace(old, new)


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_adas.py <src_dir>")
    hud = os.path.join(sys.argv[1], "hud.h")
    if not os.path.isfile(hud):
        raise SystemExit("[hud_adas] hud.h 없음: " + hud)
    with open(hud, encoding="utf-8") as f:
        s = f.read()

    if "drawAdas(" in s:
        print("[hud_adas] 이미 적용됨 — 건너뜀")
        return

    query = load_query_body()
    block = ("// ===== ADAS (과속카메라/제한속도) v1 — 렌더러 내장, freestanding 정수 전용 =====\n"
             "// 질의 코어: tools/adas/adas_query.h 본문을 그대로 주입(단일 소스). 한국 flat-earth 근사.\n"
             + query + "\n" + DRAW_BLOCK + "\n")

    # 1) 정의 삽입: drawPicture 정의 직전
    s = repl(s, DEF_ANCHOR, block + DEF_ANCHOR, "drawPicture 정의")

    # 2) 호출 삽입: divider 호출 뒤(없으면 canvas 호출 뒤)
    if CALL_DIV in s:
        s = repl(s, CALL_DIV, CALL_DIV + CALL_ADD, "divider 호출")
    elif CALL_CANVAS in s:
        s = repl(s, CALL_CANVAS, CALL_CANVAS + CALL_ADD, "canvas 호출")
    else:
        raise SystemExit("[hud_adas] 호출 앵커 없음(drawDivider/drawCanvas 둘 다 못 찾음)")

    with open(hud, "w", encoding="utf-8") as f:
        f.write(s)
    print("[hud_adas] hud.h 에 ADAS(drawAdas) 주입 완료 — item 200..254, DB=cameras.bin, GPS=hud_adas_gps")


if __name__ == "__main__":
    main()
