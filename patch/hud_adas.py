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
// 원형 테(제한속도 표지용). 단색 채움 폴리곤만 가능 → 12조각(30°) 볼록 사각형으로 링을 근사.
// 정수 trig(adas_sin/adas_cos ×10000) + 상수 나눗셈만 → __aeabi 헬퍼 안 씀.
void adasRing(u16 buf, u16 &item, s16 cx, s16 cy, s16 rO, s16 rI) {
  for (int k = 0; k < 12; k++) {
    int a0 = k * 30, a1 = a0 + 30;
    int c0 = adas_cos(a0), s0 = adas_sin(a0), c1 = adas_cos(a1), s1 = adas_sin(a1);
    Pt q[4];
    q[0].x = (s16)(cx + rO * c0 / 10000); q[0].y = (s16)(cy + rO * s0 / 10000);
    q[1].x = (s16)(cx + rO * c1 / 10000); q[1].y = (s16)(cy + rO * s1 / 10000);
    q[2].x = (s16)(cx + rI * c1 / 10000); q[2].y = (s16)(cy + rI * s1 / 10000);
    q[3].x = (s16)(cx + rI * c0 / 10000); q[3].y = (s16)(cy + rI * s0 / 10000);
    if (item < 255) sendFill(buf, item++, q, 4);
  }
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
// 거리 문자열: 1000m 이상이면 "X.Ykm", 아니면 "Nm" (상수 나눗셈만 → __aeabi 안 씀)
void adasDistStr(char *out, u32 m) {
  int i = 0;
  if (m >= 1000) {
    u32 km = m / 1000, f = (m % 1000) / 100;
    char a[8]; adasNum(a, km);
    for (int j = 0; a[j]; j++) out[i++] = a[j];
    out[i++] = '.'; out[i++] = (char)('0' + (f % 10)); out[i++] = 'k'; out[i++] = 'm';
  } else {
    char a[8]; adasNum(a, m);
    for (int j = 0; a[j]; j++) out[i++] = a[j];
    out[i++] = 'm';
  }
  out[i] = 0;
}

// ADAS 오버레이(v2/v3): 실시간 제한속도(SLI 우선) + 과속경고 + 전방 카메라 예고 + 구간단속.
// 스위치: hud_adas_gps "lat_e5 lon_e5 head [spd]", hud_adas_sli "limit sign_type",
//         hud_adas_section "active avg remain_m limit", hud_adas_at "x y [size]",
//         hud_adas_colour "<테두리> <숫자> [<과속테두리>]" (클러스터 팔레트 인덱스, 기본 5/4).
// sign_type: 0 제한, 1 해제(제한 없음), 2 추월금지 … (표시는 숫자 위주, 해제는 미표시)
// 제한속도 표지는 원형 테 + 숫자. 과속(현재속도>제한)이면 같은 표지가 테 두껍게 + 과속테두리색(통합 표기).
void drawAdas(u16 buf) {
  if (!readSwitch("hud_adas", 0, 0)) return;           // 기능 OFF
  if (g_adasDbLen < 0) adasLoadDb();                    // 1회 로드(없어도 SLI/구간은 그림)

  u32 gp[4];
  int ng = readNums("hud_adas_gps", gp, 4);
  int curSpeed = ng >= 4 ? (int)gp[3] : -1;

  // v2: KAFAS/SLI 실시간 제한속도 + 표지판 종류
  u32 sv[2];
  int nsli = readNums("hud_adas_sli", sv, 2);
  int sliLimit = nsli >= 1 ? (int)sv[0] : 0;
  int signType = nsli >= 2 ? (int)sv[1] : 0;

  // 전방 최근접 카메라(공공데이터 DB + 위치)
  adas_qhit_t h; h.found = 0; h.limit = 0; h.type = 0; h.dist_m = 0;
  if (g_adasDbLen > 0 && ng >= 3)
    h = adas_query_buf(g_adasDb, (s32)gp[0], (s32)gp[1], (int)gp[2], 2000, 60, 90);

  // v2 교차검증: 실시간 제한(SLI) 우선, 없으면 카메라 DB 제한. 둘 다 있고 다르면 mismatch.
  int curLimit = (sliLimit > 0) ? sliLimit : (h.found ? (int)h.limit : 0);
  int mismatch = (sliLimit > 0 && h.found && h.limit > 0 && sliLimit != (int)h.limit);
  int limitOff = (signType == 1);                       // 제한해제 표지

  // v3: 구간단속 상태(외부 피드가 평균/남은거리 계산해 써 줌)
  u32 sc[4];
  int nsec = readNums("hud_adas_section", sc, 4);
  int secActive = nsec >= 1 ? (int)sc[0] : 0;
  int secAvg    = nsec >= 2 ? (int)sc[1] : 0;
  u32 secRemain = nsec >= 3 ? sc[2] : 0;
  int secLimit  = nsec >= 4 ? (int)sc[3] : 0;

  if (curLimit <= 0 && !limitOff && !h.found && !secActive) return;  // 그릴 것 없음

  u32 at[3];
  s16 ax = 150, ay = 20, sz = 42;
  if (readNums("hud_adas_at", at, 3) >= 2) {
    ax = (s16)at[0]; ay = (s16)at[1];
    if (at[2] >= 16 && at[2] <= 120) sz = (s16)at[2];
  }
  // 색 인덱스(클러스터 팔레트): hud_adas_colour "<테두리> <숫자> [<과속테두리>]".
  // 기본 5(주황)/4(흰). 클러스터 팔레트엔 보통 빨강이 없음 → 차에서 인덱스를 바꿔 확인.
  u32 col[3];
  int ncol = readNums("hud_adas_colour", col, 3);
  u32 cRing = ncol >= 1 ? col[0] : 5;      // 제한 테두리
  u32 cNum  = ncol >= 2 ? col[1] : 4;      // 숫자
  u32 cWarn = ncol >= 3 ? col[2] : cRing;  // 과속 시 테두리(차에서 빨강 인덱스 찾으면 지정)

  u16 item = 200;
  int over = (curSpeed > 0 && curLimit > 0 && curSpeed > curLimit);

  // 요소별 위치/크기: 미설정이면 hud_adas_at 기준 기본 스택. 설정 시 그 요소만 원하는 곳으로.
  //   hud_adas_limit "x y [size]"  제한속도 표지
  //   hud_adas_cam   "x y [size]"  전방 카메라
  //   hud_adas_sec   "x y [size]"  구간단속
  s16 rO0 = (s16)(sz * 2 / 3);
  u32 pp[3];
  s16 lx = ax, ly = ay, lsz = sz;
  if (readNums("hud_adas_limit", pp, 3) >= 2) { lx = (s16)pp[0]; ly = (s16)pp[1]; if (pp[2] >= 16 && pp[2] <= 120) lsz = (s16)pp[2]; }
  s16 camx = ax, camy = (s16)(ay + 2 * rO0 + 6), csz = (s16)(sz / 2);
  if (readNums("hud_adas_cam", pp, 3) >= 2) { camx = (s16)pp[0]; camy = (s16)pp[1]; if (pp[2] >= 12 && pp[2] <= 120) csz = (s16)pp[2]; }
  s16 secx = ax, secy = (s16)(ay + 2 * rO0 + sz / 2 + 16), ssz = (s16)(sz / 2);
  if (readNums("hud_adas_sec", pp, 3) >= 2) { secx = (s16)pp[0]; secy = (s16)pp[1]; if (pp[2] >= 12 && pp[2] <= 120) ssz = (s16)pp[2]; }

  // (A) 제한속도 표지(원형 테 + 숫자). 과속이면 같은 표지가 테 두껍게 + 경고색.
  if (curLimit > 0 || limitOff) {
    s16 rO = (s16)(lsz * 2 / 3);
    s16 cx = (s16)(lx + rO), cy = (s16)(ly + rO);
    s16 rI = (s16)(rO - (over ? 9 : 6));
    callHB(kSetFillColor, buf, over ? cWarn : cRing);
    adasRing(buf, item, cx, cy, rO, rI);
    if (curLimit > 0) {
      callHB(kSetFillColor, buf, cNum);
      char num[8]; adasNum(num, (u32)curLimit);
      adasStr(buf, item, num, (s16)(cx - lsz * 46 / 90), (s16)(cy - lsz / 2), lsz);
    }
  }
  callHB(kSetFillColor, buf, cNum);        // 이후 카메라/구간은 숫자색으로 그림

  // (B) 전방 카메라 예고 — 아이콘 + 거리. mismatch 면 카메라 DB 제한도 작게 병기.
  if (h.found && h.type != 0) {
    adasRect(buf, item, camx, camy, (s16)(camx + 10), (s16)(camy + 8));   // 카메라 아이콘(단색 사각)
    char ds[12]; adasDistStr(ds, (u32)h.dist_m);
    adasStr(buf, item, ds, (s16)(camx + 16), camy, csz);
    if (mismatch && h.limit > 0) {
      char cl[8]; adasNum(cl, (u32)h.limit);
      adasStr(buf, item, cl, (s16)(camx + 16), (s16)(camy + csz + 2), (s16)(csz * 4 / 5));
    }
  }

  // (C) 구간단속 — 마커 + 윗줄 평균/제한 + 아랫줄 남은거리.
  if (secActive) {
    adasRect(buf, item, secx, secy, (s16)(secx + 14), (s16)(secy + 4));
    adasRect(buf, item, secx, (s16)(secy + 7), (s16)(secx + 14), (s16)(secy + 11));
    if (secAvg > 0) {
      s16 adv = (s16)(ssz * 46 / 90);
      char av[8]; adasNum(av, (u32)secAvg);
      int na = 0; while (av[na]) na++;
      s16 x = (s16)(secx + 20);
      adasStr(buf, item, av, x, secy, ssz);                  // 평균속도
      if (secLimit > 0) {
        s16 sx = (s16)(x + na * adv + 4);                    // 사선 구분선(평균/제한)
        Pt sl[4];
        sl[0].x = (s16)(sx + ssz / 3);     sl[0].y = secy;
        sl[1].x = (s16)(sx + ssz / 3 + 2); sl[1].y = secy;
        sl[2].x = (s16)(sx - 2);           sl[2].y = (s16)(secy + ssz);
        sl[3].x = (s16)(sx - 4);           sl[3].y = (s16)(secy + ssz);
        if (item < 255) sendFill(buf, item++, sl, 4);
        char lm[8]; adasNum(lm, (u32)secLimit);
        adasStr(buf, item, lm, (s16)(sx + ssz / 3 + 7), secy, ssz);   // 제한속도
      }
    }
    if (secRemain > 0) { char rm[12]; adasDistStr(rm, secRemain); adasStr(buf, item, rm, (s16)(secx + 20), (s16)(secy + ssz + 2), (s16)(ssz * 4 / 5)); }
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
