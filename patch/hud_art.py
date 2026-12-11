#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 턴 그림·차선 그림을 PirouetteFlip 의 그림으로(hud_art). 체인의 마지막(hud_live_switches 다음).

그림 출처: PirouetteFlip/bmw-evo-id6-carplay-advanced-6wb (CPA_own 1.9, 커밋 b88c5f5, 2026-12-10) 의 src/hudart.h,
src/hudartpx.h — tools/art_pf/ 에 그대로 둠(PolyForm Noncommercial 1.0.0, 우리와 같은 라이선스. tools/art_pf/README.md).
그 빌드는 BMW F33 LCI(6WB + 윈드실드 HUD, 한국)에서 HUD 그림 칸 120x72 에 72 px 정사각형 그림을 HUD 픽셀 그대로 그린다.
MINI 그림 칸도 120x72 라 같은 픽셀 그림(kPts1)을 칸 가운데(x 24..95)에 그대로 보낸다(sendFill: MINI 박스 변환 없음).

  - 턴 그림: 기동 종류 0..53(출발 11·도착 12/24/25 포함) art::px::kTurn, 회전교차로는 출구 각도로 kRb + 출구 번호 kNumber
    (링 가운데 kRbCentre 기준). 좌측통행은 그 빌드 규칙대로 좌우 뒤집기(artMirror).
  - 차선: 차선 칸(hud_lanes_strip, 9/10 의 y 73..89)에 그 빌드의 HUD 차선 칸 그림(kSimple: 직진·좌·우·유턴, 17줄) — 차선마다
    한 방향, 22 px 간격, 가운데 정렬. 밝게(4)/흐리게(3) 고르는 규칙도 그대로(lcHud).
  - 차선이 그림 칸 안에 들어가야 할 때(차선 칸 꺼짐 + 차선 있음): 차선은 예전대로 그림 칸 아래쪽, 그 위 40 px 정사각형(x 40..79,
    y 0..39)에 같은 그림의 벡터판(hudart.h)을 줄여서. 카메라·구간 순정식 표시 중엔 예전대로.
  - 위치 hud_art_at "<x> <y>"(기본 24 0, hud_box_nudge 도 더함). 끄기: hud_art_off.

사용법: python3 hud_art.py <src_dir>
"""
import os
import shutil
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ART = os.path.join(HERE, "..", "tools", "art_pf")


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_art] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


INC_OLD = '#include "hudshapes.h"\n'
INC_NEW = INC_OLD + '''// MINI: hud_art — PirouetteFlip/bmw-evo-id6-carplay-advanced-6wb 의 턴·차선 그림(PolyForm Noncommercial 1.0.0, tools/art_pf)
#include "hudart.h"
#include "hudartpx.h"
'''

FN_ANCHOR = "void drawStrip(const Guide &g) {"  # 차선 칸(drawStrip)과 그림(drawPicture) 둘 다 이 뒤에서 씀
FN = r'''// ===== MINI: hud_art — PirouetteFlip 의 그림(tools/art_pf, CPA_own 1.9) =====
// 그 빌드의 artMirror / artPic / laneWay / lcHud 를 MINI 에 맞게 옮김(픽셀 그림 kPts1 = HUD 72 px, kSimple = HUD 차선 칸 17줄).
bool artWanted() { return !readSwitch("hud_art_off", 0, 0); }
bool artMirrorPF(const Guide &g) {  // 좌측통행: 유턴은 오른쪽, 진입로는 반대쪽, 회전교차로는 시계 방향(그림을 뒤집음)
  bool lht = g.side == 1;
  u32 t = g.type;
  if (t == 8)
    return g.angle ? g.angle < 0 : lht;
  if (t == 4 || t == 18 || t == 26 || t == 9 || t == 6 || t == 7 || t == 19 || (t >= 28 && t <= 46))
    return lht;
  return false;
}
// 이 기동의 그림: 회전교차로면 rb(출구 각도에 가장 가까운 그림)와 출구 번호 num, 아니면 kTurn. 그림이 없으면 false.
bool artPicPF(const Guide &g, art::Pic &p, art::Pic &num, int &rb) {
  u32 t = g.type;
  num.at = 0;
  num.n = 0;
  rb = -1;
  if (t == 6 || t == 7 || t == 19 || (t >= 28 && t <= 46)) {
    int ga = g.side == 1 ? -g.angle : g.angle;  // 좌측통행: 우측통행 링의 출구를 뒤집어서
    int a = t == 19 ? -140 : ga < -150 ? -150 : ga > 150 ? 150 : ga;
    int best = -1, bd = 1000;
    for (int i = 0; i < art::kRbN; i++) {
      if (art::kRbAngle[i] == -140 && t != 19)
        continue;
      int dd = art::kRbAngle[i] - a;
      dd = dd < 0 ? -dd : dd;
      if (dd < bd) {
        bd = dd;
        best = i;
      }
    }
    if (best < 0)
      return false;
    p = art::px::kRb[best];
    rb = best;
    if (t >= 28)
      num = art::px::kNumber[t - 27];
    return p.n > 0;
  }
  if (t >= 54)
    return false;
  p = art::px::kTurn[t];
  return p.n > 0 && art::kTurn[t].n > 0;
}
bool artHasPic(const Guide &g) {
  art::Pic p, num;
  int rb;
  return artPicPF(g, p, num, rb);
}
// 픽셀 다각형 하나(점 pp[0..k), 폭 wd 안에서 mx 면 좌우 뒤집기)를 (ox, oy) 에. 다음 아이템 번호를 돌려줌.
u16 artPoly(u16 buf, u16 idx, const short *pp, u32 k, int ox, int oy, bool mx, int wd) {
  if (k < 3 || k > kPolyPts || idx >= 190)
    return idx;
  static Pt q[kPolyPts];
  for (u32 i = 0; i < k; i++) {
    int x = pp[2 * i], y = pp[2 * i + 1];
    x = (mx ? wd - 1 - x : x) + ox;
    y = y + oy;
    q[i].x = (s16)(x < 0 ? 0 : x > 1023 ? 1023 : x);
    q[i].y = (s16)(y < 0 ? 0 : y > 1023 ? 1023 : y);
  }
  sendFill(buf, idx, q, k);
  return (u16)(idx + 1);
}
// 턴 그림을 그림 칸에(아이템 0 부터). 보낸 다각형 수.
u32 artDrawPx(u16 buf, const Guide &g) {
  art::Pic p, num;
  int rb;
  if (!artPicPF(g, p, num, rb))
    return 0;
  const int side = art::px::kSide[1];  // 72
  int ox = (120 - side) / 2, oy = 0;
  {
    int ax = 0, ay = 0;
    if (readSigned2("hud_art_at", &ax, &ay) == 2) {
      ox = ax;
      oy = ay;
    }
  }
  ox += g_boxDx;
  oy += g_boxDy;
  bool mir = artMirrorPF(g);
  u32 tone = 99;
  u16 idx = 0;
  for (int pass = 0; pass < 2; pass++) {  // 0: 그림, 1: 회전교차로 출구 번호(뒤집지 않음, 링 가운데 기준)
    const art::Pic &pc = pass ? num : p;
    int ax = 0, ay = 0;
    bool mx = mir;
    if (pass) {
      if (rb < 0)
        break;
      const unsigned char *cc = art::px::kRbCentre[rb] + 3;  // HUD 크기의 가운데 x, y, 뒤집은 링의 x
      ax = mir ? cc[2] : cc[0];
      ay = cc[1];
      mx = false;
    }
    for (u32 i = 0; i < pc.n; i++) {
      const art::px::Slot &sl = art::px::kSlot[pc.at + i];
      if (pc.at + i > 0) {  // 그 빌드: 다른 단말 몫으로 늘린 반복 다각형은 안 보냄
        const art::px::Slot &pv = art::px::kSlot[pc.at + i - 1];
        if (i && pv.at[1] == sl.at[1] && pv.n[1] == sl.n[1])
          continue;
      }
      u32 t = art::kPolys[sl.base].tone;
      if (t != tone) {
        tone = t;
        callHB(kSetFillColor, buf, toneColour(tone));
      }
      const short *pp = art::px::kPts1 + 2 * sl.at[1];
      if (pass) {  // 번호: 링 가운데로부터의 상대 좌표
        static short tmp[2 * kPolyPts];
        u32 k = sl.n[1] <= kPolyPts ? sl.n[1] : kPolyPts;
        for (u32 j = 0; j < k; j++) {
          tmp[2 * j] = (short)(pp[2 * j] + ax);
          tmp[2 * j + 1] = (short)(pp[2 * j + 1] + ay);
        }
        idx = artPoly(buf, idx, tmp, k, ox, oy, false, side);
      } else
        idx = artPoly(buf, idx, pp, sl.n[1], ox, oy, mx, side);
    }
  }
  static bool said;
  if (!said && g_log) {
    said = true;
    logf1("CarPlayMenu: HUD: turn pictures from PirouetteFlip's CPA_own (72 px, at x %u; switch hud_art_off)", (u32)ox);
  }
  return idx;
}
// 차선이 그림 칸 안에 있을 때(차선 칸 꺼짐): 같은 그림의 벡터판(hudart.h, 1/16 6WA 박스 단위)을 (ox, oy) 의 size px 정사각형에
// 줄여서, 아이템 idx 부터. 다음 아이템 번호를 돌려줌. 회전교차로 출구 번호는 링 가운데(kRbCentre, 뒤집힌 링이면 그 거울 위치)에.
u16 artDrawVec(u16 buf, const Guide &g, int ox, int oy, int size, u16 idx) {
  art::Pic p, num;
  int rb;
  if (!artPicPF(g, p, num, rb))
    return idx;
  // 벡터판은 px 판과 그림 번호가 다름: 회전교차로는 art::kRb / art::kNumber, 아니면 art::kTurn
  u32 t = g.type;
  art::Pic vp = rb >= 0 ? art::kRb[rb] : art::kTurn[t];
  art::Pic vn = {0, 0};
  if (rb >= 0 && t >= 28 && t <= 46)
    vn = art::kNumber[t - 27];
  bool mir = artMirrorPF(g);
  int cx = 0, cy = 0;
  if (rb >= 0) {
    cx = mir ? (70 + 170) * art::kF - art::kRbCentre[rb][0] : art::kRbCentre[rb][0];
    cy = art::kRbCentre[rb][1];
  }
  u32 tone = 99;
  for (int pass = 0; pass < 2; pass++) {
    const art::Pic &pc = pass ? vn : vp;
    for (u32 i = 0; i < pc.n && idx < 190; i++) {
      const art::Poly &q = art::kPolys[pc.at + i];
      u32 k = q.n;
      if (k < 3 || k > kPolyPts)
        continue;
      if (q.tone != tone) {
        tone = q.tone;
        callHB(kSetFillColor, buf, toneColour(tone));
      }
      static Pt o[kPolyPts];
      const short *pt = art::kPts + 2 * q.at;
      for (u32 j = 0; j < k; j++) {
        int x = pt[2 * j], y = pt[2 * j + 1];
        if (pass) {  // 번호: 링 가운데로부터(뒤집지 않음)
          x += cx;
          y += cy;
        } else if (mir)
          x = (70 + 170) * art::kF - x;
        x -= 70 * art::kF;
        y -= 20 * art::kF;
        x = ox + (x * size + (x >= 0 ? 800 : -800)) / 1600;  // 상수 나눗셈(변수 나눗셈 금지)
        y = oy + (y * size + (y >= 0 ? 800 : -800)) / 1600;
        o[j].x = (s16)(x < 0 ? 0 : x > 1023 ? 1023 : x);
        o[j].y = (s16)(y < 0 ? 0 : y > 1023 ? 1023 : y);
      }
      sendFill(buf, idx++, o, k);
    }
  }
  return idx;
}
// 차선 하나의 방향(그 빌드 laneWay): s 직진, x/y 살짝 왼/오른쪽, l/r 왼/오른쪽, u 유턴
char artLaneWay(int a) {
  a = normLane(a);
  int m = a < 0 ? -a : a;
  return m <= 20 ? 's' : m < 60 ? (a < 0 ? 'x' : 'y') : m < 160 ? (a < 0 ? 'l' : 'r') : 'u';
}
char artMerge(char w) { return w == 'x' ? 'l' : w == 'y' ? 'r' : w; }  // 살짝 꺾임은 꺾임으로
// 차선 칸(hid)에 차선을 그 빌드의 HUD 차선 칸 그림으로(lcHud): 차선마다 한 방향, 22 px 간격, 칸 가운데, y 는 g_stripY0(73) 부터.
// 권장 차선이 있으면 그 차선만 밝게, 없으면 한 방향뿐인 갈 수 있는 차선을 밝게, 그것도 없으면 갈 수 있는 차선 모두. 나머지 흐리게.
int g_laneTop = 1, g_laneH = 16;  // MINI: 차선 칸 차선의 세로 범위(칸 안, 17줄 중)
void artStripLanes(u16 hid, const Guide &g) {
  {
    int a = 0, b = 0;
    if (readSigned2("hud_strip_lane", &a, &b) == 2 && a >= 0 && b >= 6 && a + b <= 17) {
      g_laneTop = a;
      g_laneH = b;
    } else {
      g_laneTop = 1;
      g_laneH = 16;
    }
  }
  u32 nl = g.nl > 8 ? 8 : g.nl;
  bool lht = g.side == 1;
  int glyph[8];
  bool bright[8], rec = false, any = false;
  for (u32 i = 0; i < nl; i++)
    rec = rec || g.lanes[i].status >= 2;
  char mw = artMerge(artLaneWay(g.angle));
  for (u32 i = 0; i < nl; i++) {
    const Lane &L = g.lanes[i];
    bool has[128] = {false};
    u32 nw = 0;
    char only = 's';
    for (u32 j = 0; j < L.na && j < 4; j++) {
      char w = artMerge(artLaneWay(L.ang[j]));
      if (!has[(int)w])
        nw++, only = w;
      has[(int)w] = true;
    }
    if (L.hl != 1000 && !has[(int)artMerge(artLaneWay(L.hl))]) {
      char w = artMerge(artLaneWay(L.hl));
      has[(int)w] = true;
      nw++, only = w;
    }
    if (!nw) {
      has['s'] = true;
      nw = 1;
    }
    char side = 2 * i + 1 < nl ? 'l' : 'r';  // 줄에서 이 차선이 있는 쪽(가운데는 오른쪽)
    char w;
    if (L.status) {
      if (L.hl != 1000)
        w = artMerge(artLaneWay(L.hl));
      else if (nw == 1)
        w = only;
      else if (has[(int)mw])
        w = mw;
      else
        w = has['s'] ? 's' : has['l'] && has['r'] ? side : has['l'] ? 'l' : has['r'] ? 'r' : 'u';
      bright[i] = rec ? L.status >= 2 : nw == 1;
    } else {
      w = has['u'] ? 'u' : has['l'] && has['r'] ? side : has['l'] ? 'l' : has['r'] ? 'r' : 's';
      bright[i] = false;
    }
    glyph[i] = w == 'l' ? 1 : w == 'r' ? 2 : w == 'u' ? 3 : 0;
    any = any || bright[i];
  }
  if (!any)
    for (u32 i = 0; i < nl; i++)
      bright[i] = g.lanes[i].status != 0;
  const int pitch = 22;
  int span = pitch * (int)nl, left = (184 - span) >> 1;
  if (left < 0)
    left = 0;
  callHB(kSetLineWidth, hid, 0);
  u16 idx = 1;
  for (int pass = 0; pass < 2; pass++) {  // 흐린 것 먼저, 밝은 것 위에
    bool first = true;
    for (u32 i = 0; i < nl; i++) {
      if (bright[i] != (pass == 1))
        continue;
      if (first)  // 추천 차선(아이폰 status 2): hud_lane_colour 색(F54: 5 = 낮 초록, 밤 주황), 아니면 흰색. 나머지는 회색
        callHB(kSetFillColor, hid, pass ? (rec && lanePref() ? toneColour(3) : 4) : 3);
      first = false;
      int k = glyph[i], wd = art::px::kSimpleW[k];
      const art::Pic &pc = art::px::kSimple[k];
      bool mx = lht && k == 3;  // 좌측통행: 유턴을 오른쪽으로
      for (u32 j = 0; j < pc.n; j++) {
        const art::Pic &q = art::px::kSimplePoly[pc.at + j];
        // 실차(12/10): 17줄을 꽉 채우면 위쪽(화살표 끝)이 흐리게 비친다 → 칸 안 top..top+h 로 줄여 그림(hud_strip_lane "top h", 기본 3 14 → v1.6.53 부터 1 16: 14줄은 찌그러져 보임)
        static short sp[2 * kPolyPts];
        u32 qn = q.n > kPolyPts ? kPolyPts : q.n;
        const short *src = art::px::kPtsS + 2 * q.at;
        for (u32 m = 0; m < qn; m++) {
          sp[2 * m] = src[2 * m];
          sp[2 * m + 1] = (short)(g_laneTop + (src[2 * m + 1] * g_laneH + art::px::kSimpleH / 2) / art::px::kSimpleH);
        }
        idx = artPoly(hid, idx, sp, qn, left + (int)i * pitch + ((pitch - wd) >> 1), g_stripY0, mx, wd);
      }
    }
  }
}
''' + FN_ANCHOR

DEC_OLD = """  int oemM = adasOemMode(oemV);
  if (oemM)
    s.n = 0;
"""
DEC_NEW = """  int oemM = adasOemMode(oemV);
  if (oemM)
    s.n = 0;
  // MINI: hud_art — 차선이 그림 칸에 없으면(차선 칸이거나 차선 없음) PirouetteFlip 의 72 px 그림. 업스트림 화살표는 보내지 않음.
  // 픽셀 그림은 MINI 그림 칸(120x72) 기준: MINI 박스일 때만(다른 차는 예전 그림)
  bool artOn = !oemM && !high && g_boxMode == kBoxMini && artWanted() && artHasPic(g);
  bool artFull = artOn && (g_strip || !g.nl || lanesFree());  // 72 px(차선이 그림 칸에 없거나 겹쳐도 되면), 아니면 작게 차선 위에
  if (artOn)
    s.n = 0;  // 업스트림 화살표는 안 보냄(차선은 아래 addLanes 가 그대로)
"""
DRAW_OLD = "  g_laneN = (u32)g.nl;  // MINI: 차선 겹침 회피용(hud_lanes_yield)\n"
DRAW_NEW = """  if (artFull)
    g_picPolys = artDrawPx(buf, g);  // MINI: hud_art(72 px)
  else if (artOn) {  // MINI: hud_art — 차선이 그림 칸 아래쪽(MINI y 41..65)에 있으니 그 위 40 px 에 작게
    int ax = 40, ay = 0;
    g_picPolys = artDrawVec(buf, g, ax + g_boxDx, ay + g_boxDy, 40, (u16)g_picPolys);
  }
""" + DRAW_OLD
LANE_OLD = """if (g.nl) {
    Shape &t = g_stripShape;"""
LANE_NEW = """if (g.nl && artWanted()) {  // MINI: hud_art — 차선 칸 그림도 PirouetteFlip 의 것
    artStripLanes(hid, g);
  } else if (g.nl) {
    Shape &t = g_stripShape;"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_art.py <src_dir>")
    src = sys.argv[1]
    for f in ("hudart.h", "hudartpx.h"):
        shutil.copyfile(os.path.join(ART, f), os.path.join(src, f))
    p = os.path.join(src, "hud.h")
    s = open(p, encoding="utf-8").read()
    s = repl(s, INC_OLD, INC_NEW, "art.include")
    s = repl(s, FN_ANCHOR, FN, "art.fn")
    s = repl(s, DEC_OLD, DEC_NEW, "art.decide")
    s = repl(s, DRAW_OLD, DRAW_NEW, "art.draw")
    s = repl(s, LANE_OLD, LANE_NEW, "art.lanes")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (hud_art: PirouetteFlip 의 턴·차선 그림)")


if __name__ == "__main__":
    main()
