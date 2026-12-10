#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
hud_adas_style.py — ADAS 카메라 예고·구간단속 표시를 다시 디자인한다(hud_font 다음에 적용).

카메라(hud_adas_cam):
  - 아이콘: 사각 덩어리 → 렌즈 구멍이 있는 카메라 모양(키홀 단일 폴리곤 — 짝홀 채우기에 의존하지 않음)
  - 거리: 외곽선 숫자(hud_font)
  - 접근 막대(hud_adas_cam_bar "<폭> [범위m]"): 한 줄 막대 → 8칸. 남은 칸은 숫자색, 지난 칸은 흐린색
  - 가까워지면 경고색: hud_adas_cam_near "<m>"(기본 300, 0 이면 끔) 이내에서 아이콘·거리를 경고색으로
제한속도 표지(hud_adas_limit):
  - 채운 원 12각형 → 36각형, 링 12조각 → 키홀 단일 폴리곤(바깥·안쪽 각 37점). 더 둥글고 폴리곤 12 → 1.
  - 숫자 크기를 원 안에 맞춤(링이면 안쪽 지름, 채운 원이면 전체 지름, 여백 3px) — 링 침범 방지.
구간단속(hud_adas_sec):
  - 아이콘: "=" 두 줄 → 시작·끝 기둥 사이 화살표("구간")
  - 윗줄: 평균속도 / 제한(같은 크기 — 작은 글자는 HUD 해상도에서 뭉개짐). 평균 > 제한 이면 평균·아이콘을 경고색
  - 아랫줄: 남은거리
색: hud_adas_colour "<테두리> <숫자> [<경고>] [<흐림>]" — 넷째 값(흐림, 기본 3=회색) 추가.
freestanding: 상수 나눗셈만.
"""
import math, os, sys

GRID = 90   # 높이 90 = 글자 크기(size)


def u8s(polys):
    out = [len(polys)]
    for p in polys:
        out.append(len(p))
        for x, y in p:
            x, y = int(round(x)), int(round(y))
            assert 0 <= x <= 255 and 0 <= y <= 255
            out += [x, y]
    return out


def camera_icon():
    # 몸체(모서리 깎음) + 왼쪽 위 뷰파인더 혹 + 렌즈 구멍(키홀: 위 모서리 B 에서 렌즈 꼭대기로 폭 0 다리)
    cx, cy, r = 58, 58, 21
    B = (58, 28)
    outer = [B, (104, 28), (110, 34), (110, 82), (104, 88), (6, 88), (0, 82), (0, 34), (6, 28),
             (14, 28), (20, 16), (44, 16), (50, 28)]
    lens = []
    for k in range(13):                       # 꼭대기에서 시작해 반대 방향(화면상 반시계)으로 한 바퀴
        t = math.radians(-90 - k * 30)
        lens.append((cx + r * math.cos(t), cy + r * math.sin(t)))
    poly = outer + [(B[0], B[1])] + lens + [(cx, cy - r)]
    # 다리: B → 렌즈 꼭대기 → 한 바퀴 → 렌즈 꼭대기 → (닫힘) B
    dedup = []
    for q in poly:
        q = (round(q[0]), round(q[1]))
        if not dedup or dedup[-1] != q:
            dedup.append(q)
    return [dedup], 110


def section_icon():
    # 시작 기둥 | 화살표 → | 끝 기둥
    left = [(0, 16), (12, 16), (12, 86), (0, 86)]
    right = [(98, 16), (110, 16), (110, 86), (98, 86)]
    arrow = [(18, 45), (68, 45), (68, 31), (92, 51), (68, 71), (68, 57), (18, 57)]
    return [left, arrow, right], 110


CAM, CAM_W = camera_icon()
SEC, SEC_W = section_icon()


def arr(name, data):
    return f"static const u8 {name}[] = {{{', '.join(str(v) for v in data)}}};"


STYLE_BLOCK = r'''
// ===== MINI: ADAS 카메라/구간단속 표시(hud_adas_style) — 격자 높이 90 = size =====
''' + arr("kIcoCam", u8s(CAM)) + "\n" + arr("kIcoSec", u8s(SEC)) + f'''
const int kIcoCamW = {CAM_W}, kIcoSecW = {SEC_W};
''' + r'''
// 격자 폴리곤 묶음([폴리곤 수]([점 수][x,y]*)*)을 (ox,oy)에 크기 size 로
void adasIcon(u16 buf, u16 &item, const u8 *g, s16 ox, s16 oy, s16 size) {
  u32 np = *g++;
  for (u32 k = 0; k < np; k++) {
    u32 n = *g++;
    Pt q[48];
    u32 m = 0;
    for (u32 j = 0; j < n; j++, g += 2) {
      s16 x = (s16)(ox + (g[0] * size + 45) / 90), y = (s16)(oy + (g[1] * size + 45) / 90);
      if (m && q[m - 1].x == x && q[m - 1].y == y) continue;
      if (m < 48) { q[m].x = x; q[m].y = y; m++; }
    }
    if (m > 1 && q[0].x == q[m - 1].x && q[0].y == q[m - 1].y) m--;
    if (m >= 3 && adasTake(item)) sendFill(buf, item++, q, m);
  }
}
// 제한속도 원: rI=0 이면 채운 원, 아니면 링(키홀 단일 폴리곤 — 바깥 37점 → 꼭대기 다리 → 안쪽 37점 반대 방향).
// 10° 간격(정수 삼각표, 1° 단위), 반올림. 예전: 채운 원 12각형, 링 12조각.
void adasRound(u16 buf, u16 &item, s16 cx, s16 cy, s16 rO, s16 rI) {
  Pt q[80];
  u32 m = 0;
  for (int pass = 0; pass < (rI > 0 ? 2 : 1); pass++) {
    int r = pass ? rI : rO;
    for (int k = 0; k <= 36; k++) {
      if (!pass && k == 36 && rI <= 0) break;       // 채운 원은 닫힘 점 불필요
      int a = pass ? 270 - k * 10 : 270 + k * 10;   // 꼭대기(화면 위 = 270°)에서 시작, 안쪽은 반대 방향
      int c = adas_cos(a), sn = adas_sin(a);
      Pt pt;
      pt.x = (s16)(cx + (r * c + (c >= 0 ? 5000 : -5000)) / 10000);
      pt.y = (s16)(cy + (r * sn + (sn >= 0 ? 5000 : -5000)) / 10000);
      if (m && q[m - 1].x == pt.x && q[m - 1].y == pt.y) continue;
      if (m < 80) q[m++] = pt;
    }
  }
  if (m > 1 && q[0].x == q[m - 1].x && q[0].y == q[m - 1].y) m--;
  if (m >= 3 && adasTake(item)) sendFill(buf, item++, q, m);
}
'''

ANCHOR_DEF = "void drawAdas(u16 buf) {"

COL_OLD = "  u32 cWarn = ncol >= 3 ? col[2] : cRing;  // 과속 시 테두리(차에서 빨강 인덱스 찾으면 지정)"
COL_NEW = COL_OLD + "\n  u32 cDim  = ncol >= 4 ? col[3] : 3;      // MINI: hud_adas_style — 흐린색(지난 막대 칸)"
COLREAD_OLD = "  int ncol = readNums(\"hud_adas_colour\", col, 3);"
COLREAD_NEW = "  int ncol = readNums(\"hud_adas_colour\", col, 4);"
COLDECL_OLD = "  u32 col[3];\n  int ncol"
COLDECL_NEW = "  u32 col[4];\n  int ncol"

RING_START = "    if (over && readSwitch(\"hud_adas_over_fill\", 0, 0)) {"
RING_END = "      adasRing(buf, item, cx, cy, rO, rI);\n"
RING_FN_START = "// 원형 테(제한속도 표지용). 단색 채움 폴리곤만 가능 → 12조각(30°) 볼록 사각형으로 링을 근사."
RING_FN_END = "// u32 → 10진 문자열"
RING_NEW = """    bool fillDisc = over && readSwitch("hud_adas_over_fill", 0, 0);
    if (fillDisc)                                           // 안을 채운 원(36각형) — 테까지 덮으므로 링 대신 (MINI: hud_adas_style)
      adasRound(buf, item, cx, cy, rO, 0);
    else
      adasRound(buf, item, cx, cy, rO, rI);                 // 링: 키홀 단일 폴리곤(예전 12조각)
"""

NSZ_OLD = "      s16 nsz = nd >= 3 ? (s16)(lsz * 3 / 4) : lsz;        // 세 자리(100+)는 테 안에 들어가게 작게"
NSZ_NEW = """      s16 inner = (s16)((fillDisc ? rO : rI) * 2 - 6);     // 숫자가 들어갈 지름(여백 3px): 링이면 안쪽, 채운 원이면 전체
      s16 nsz = lsz;                                       // 링을 침범하지 않게 폭·높이(윗선 8..기준선 84)로 맞춤
      while (nsz > 8 && (hfStrW(num, nsz) > inner || nsz * 76 / 90 > inner)) nsz--;
      (void)nd;"""

BC_START = "  // (B) 전방 카메라 예고"
BC_END = "}\n\nvoid drawPicture(u16 buf"

BC_NEW = r'''  // (B) 전방 카메라 예고 — 카메라 아이콘 + 거리 + 8칸 접근 막대. 가까우면 경고색. (MINI: hud_adas_style)
  if (v.camFound) {
    u32 nr[1];
    int nearM = readNums("hud_adas_cam_near", nr, 1) >= 1 ? (int)nr[0] : 300;
    bool near = nearM > 0 && (int)v.camDist <= nearM;
    s16 iw = (s16)((kIcoCamW * csz + 45) / 90);
    callHB(kSetFillColor, buf, near ? cWarn : cNum);
    adasIcon(buf, item, kIcoCam, camx, camy, csz);
    char ds[12]; adasDistStr(ds, v.camDist);
    adasStr(buf, item, ds, (s16)(camx + iw + 4), camy, csz);
    if (near) callHB(kSetFillColor, buf, cNum);
    s16 below = (s16)(camy + csz + 3);
    u32 bar[2];
    int nb = readNums("hud_adas_cam_bar", bar, 2);
    if (nb >= 1 && bar[0] >= 16 && bar[0] <= 200) {
      int range = (nb >= 2 && bar[1] >= 100 && bar[1] <= 5000) ? (int)bar[1] : 1000;
      int d = (int)v.camDist < range ? (int)v.camDist : range;
      int lvl = udiv(d * 8 + range - 1, range);            // 남은 칸 1..8 (0 = 도착)
      int cw = ((int)bar[0] - 7) >> 3;                      // 칸 폭(칸 사이 1px)
      if (cw < 1) cw = 1;
      for (int pass = 0; pass < 2; pass++) {                // 0: 남은 칸(숫자색), 1: 지난 칸(흐린색) — 색 바꿈 1번
        callHB(kSetFillColor, buf, pass ? cDim : cNum);
        for (int k = 0; k < 8; k++) {
          if ((k < lvl) == (pass != 0)) continue;
          s16 x0 = (s16)(camx + k * (cw + 1));
          adasRect(buf, item, x0, below, (s16)(x0 + cw), (s16)(below + 3));
        }
      }
      callHB(kSetFillColor, buf, cNum);
      below = (s16)(below + 6);
    }
    if (v.mismatch && v.camLimit > 0) {
      char cl[8]; adasNum(cl, (u32)v.camLimit);
      adasStr(buf, item, cl, (s16)(camx + iw + 4), below, (s16)(csz * 4 / 5));
    }
  }

  // (C) 구간단속 — "구간" 아이콘 + 윗줄 평균(크게)/제한(작게) + 아랫줄 남은거리. 평균 > 제한 이면 경고색.
  if (v.secActive) {
    int secAvg = v.secAvg, secLimit = v.secLimit;
    bool sover = secAvg > 0 && secLimit > 0 && secAvg > secLimit;
    s16 iw = (s16)((kIcoSecW * ssz + 45) / 90);
    callHB(kSetFillColor, buf, sover ? cWarn : cNum);
    adasIcon(buf, item, kIcoSec, secx, secy, ssz);
    s16 x = (s16)(secx + iw + 4);
    if (secAvg > 0) {
      char av[8]; adasNum(av, (u32)secAvg);
      adasStr(buf, item, av, x, secy, ssz);                  // 평균속도(크게)
      if (sover) callHB(kSetFillColor, buf, cNum);
      if (secLimit > 0) {
        s16 lsz2 = ssz, ly2 = secy;                          // 같은 크기(작게 쓰면 이 해상도에서 뭉개짐)
        s16 sx = (s16)(x + hfStrW(av, ssz) + 2);
        Pt sl[4];                                            // 사선(/), 작은 글자 높이
        sl[0].x = (s16)(sx + lsz2 / 3 + 1); sl[0].y = ly2;
        sl[1].x = (s16)(sx + lsz2 / 3 + 3); sl[1].y = ly2;
        sl[2].x = (s16)(sx + 1);            sl[2].y = (s16)(secy + ssz);
        sl[3].x = (s16)(sx - 1);            sl[3].y = (s16)(secy + ssz);
        if (adasTake(item)) sendFill(buf, item++, sl, 4);
        char lm[8]; adasNum(lm, (u32)secLimit);
        adasStr(buf, item, lm, (s16)(sx + lsz2 / 3 + 5), ly2, lsz2);   // 제한속도(작게)
      }
    }
    if (v.secRemain > 0) { char rm[12]; adasDistStr(rm, v.secRemain); adasStr(buf, item, rm, x, (s16)(secy + ssz + 3), (s16)(ssz * 4 / 5)); }
  }
'''


def repl(s, old, new, label):
    c = s.count(old)
    if c != 1:
        raise SystemExit(f"[hud_adas_style] 앵커 '{label}' {c}회 매칭(1회여야 함)")
    return s.replace(old, new)


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_adas_style.py <src_dir>")
    hud = os.path.join(sys.argv[1], "hud.h")
    with open(hud, encoding="utf-8") as f:
        s = f.read()
    if "kIcoCam" in s:
        print("[hud_adas_style] 이미 적용됨 — 건너뜀"); return
    if "hfStrW(" not in s:
        raise SystemExit("[hud_adas_style] hud_font 가 먼저 적용돼야 합니다")
    s = repl(s, ANCHOR_DEF, STYLE_BLOCK + "\n" + ANCHOR_DEF, "drawAdas 정의")
    s = repl(s, COLDECL_OLD, COLDECL_NEW, "색 배열")
    s = repl(s, COLREAD_OLD, COLREAD_NEW, "색 읽기")
    s = repl(s, COL_OLD, COL_NEW, "경고색")
    i = s.find(RING_START); j = s.find(RING_END, i)
    if i < 0 or j < 0:
        raise SystemExit("[hud_adas_style] 제한속도 원 블록을 찾지 못함")
    s = s[:i] + RING_NEW + s[j + len(RING_END):]
    i = s.find(RING_FN_START); j = s.find(RING_FN_END, i)  # 12조각 링은 이제 안 씀(adasRound) — 정의도 지움
    if i < 0 or j < 0:
        raise SystemExit("[hud_adas_style] adasRing 정의를 찾지 못함")
    s = s[:i] + s[j:]
    if s.count(NSZ_OLD) != 1:
        raise SystemExit("[hud_adas_style] 제한속도 숫자 크기 줄을 찾지 못함")
    s = s.replace(NSZ_OLD, NSZ_NEW)
    i = s.find(BC_START); j = s.find(BC_END, i)
    if i < 0 or j < 0:
        raise SystemExit("[hud_adas_style] 카메라/구간 블록을 찾지 못함")
    s = s[:i] + BC_NEW + s[j:]
    with open(hud, "w", encoding="utf-8") as f:
        f.write(s)
    print("[hud_adas_style] 카메라·구간단속 표시 새 디자인 적용 — 스위치 hud_adas_cam_near, hud_adas_colour 넷째 값")


if __name__ == "__main__":
    main()
