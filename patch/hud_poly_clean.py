#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: hud_poly_clean — 계기판에 보내는 모든 다각형(sendPoly·sendFill)에서 꼭짓점 겹침을 없앤다.

실차(2026-12-13): 구멍 있는 글자(NOT NORMAL 의 O·R·A, 단속 숫자 0·6·8·9), 직진 화살표, 회전교차로 링이 안 나왔다.
계기판은 AddPolygon 을 받아들이지만(거절 0) 꼭짓점이 겹치는 다각형은 그리지 않는다:
  - 같은 점이 연달아 두 번(길이 0 변) — 큰 그림을 작은 칸으로 줄일 때 생김(그림 화살표·회전교차로)
  - 갔다가 되돌아오는 뾰족(A→B→A)
  - 키홀(구멍을 폭 0 다리로 이은 것: A→B…B→A) — 글자·제한속도 링
앞의 둘은 그냥 지우고, 키홀은 되돌아오는 다리 두 점을 빼서 아주 좁은 틈으로 바꾼다(다각형 하나 그대로, 아이템 번호 안 늘어남).
틈으로 바꾼 다각형이 꼬이면 반대쪽 두 점을 빼 보고, 그래도 꼬이면 그대로 보낸다. 작은 글자는 hud_font_px 가 처음부터 틈.

사용법: python3 hud_poly_clean.py <src_dir>
"""
import os
import sys

FN = r'''// MINI: hud_poly_clean — 꼭짓점 겹침 없애기(계기판은 겹친 다각형을 안 그림). 새 점 수.
bool pcSame(const Pt &a, const Pt &b) { return a.x == b.x && a.y == b.y; }
int pcSide(const Pt &a, const Pt &b, const Pt &c) {
  long v = (long)(b.x - a.x) * (c.y - a.y) - (long)(b.y - a.y) * (c.x - a.x);
  return (v > 0) - (v < 0);
}
bool pcTangled(const Pt *q, u32 k) {  // 이웃 아닌 변끼리 엇갈림
  for (u32 i = 0; i < k; i++)
    for (u32 j = i + 2; j < k; j++) {
      if (i == 0 && j == k - 1)
        continue;
      const Pt &a = q[i], &b = q[i + 1], &c = q[j], &d = q[j + 1 == k ? 0 : j + 1];  // 나눗셈 없이(AA 빌드: aeabi 금지)
      if (pcSame(a, c) || pcSame(a, d) || pcSame(b, c) || pcSame(b, d))
        continue;
      if (pcSide(a, b, c) * pcSide(a, b, d) < 0 && pcSide(c, d, a) * pcSide(c, d, b) < 0)
        return true;
    }
  return false;
}
u32 pcDrop(Pt *q, u32 k, u32 a, u32 b) {  // a, b 자리를 빼고 앞으로 당김
  u32 m = 0;
  for (u32 i = 0; i < k; i++)
    if (i != a && i != b)
      q[m++] = q[i];
  return m;
}
u32 g_pcFixed;  // 고친 다각형 수(로그·시험)
u32 polyClean(Pt *q, u32 k) {
  u32 k0 = k;
  for (bool ch = true; ch && k >= 3;) {  // 연달은 같은 점, 갔다 오는 뾰족
    ch = false;
    for (u32 i = 0; i < k && k >= 3; i++) {
      u32 n1 = i + 1 >= k ? i + 1 - k : i + 1, n2 = i + 2 >= k ? i + 2 - k : i + 2;
      if (pcSame(q[i], q[n1])) {
        k = pcDrop(q, k, n1, n1);
        ch = true;
        break;
      }
      if (k >= 4 && pcSame(q[i], q[n2])) {
        k = pcDrop(q, k, n1, n2);
        ch = true;
        break;
      }
    }
  }
  static Pt t[kPolyPts];
  for (int pass = 0; pass < 6 && k >= 5; pass++) {  // 키홀 → 틈
    u32 fi = k, fj = k;
    for (u32 i = 0; i < k && fi == k; i++)
      for (u32 j = i + 2; j < k; j++)
        if (!(i == 0 && j == k - 1) && pcSame(q[i], q[j])) {
          fi = i;
          fj = j;
          break;
        }
    if (fi == k)
      break;
    u32 i = fi, j = fj;
    u32 i1 = i + 1 >= k ? 0 : i + 1, j1 = j == 0 ? k - 1 : j - 1;
    bool key = pcSame(q[i1], q[j1]);
    u32 tries[2][2] = {{j1, j}, {i, i1}};  // 되돌아오는 다리 두 점, 아니면 가는 다리 두 점
    if (!key) {  // 한 점에서만 닿음(두 고리): 뒤쪽 한 점만 빼 봄
      tries[0][0] = tries[0][1] = j;
      tries[1][0] = tries[1][1] = i;
    }
    bool done = false;
    for (int w = 0; w < 2 && !done; w++) {
      for (u32 m = 0; m < k; m++)
        t[m] = q[m];
      u32 n = pcDrop(t, k, tries[w][0], tries[w][1]);
      if (n >= 3 && !pcTangled(t, n)) {
        for (u32 m = 0; m < n; m++)
          q[m] = t[m];
        k = n;
        done = true;
      }
    }
    if (!done)
      break;
  }
  if (k != k0)
    g_pcFixed++;
  return k;
}
'''


def sub(t, old, new, label):
    n = t.count(old)
    if n != 1:
        raise SystemExit(f"[hud_poly_clean] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return t.replace(old, new)


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_poly_clean.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    if "hud_poly_clean" in t:
        print("[hud_poly_clean] 이미 적용됨")
        return
    t = sub(t, "// One polygon as it goes to the cluster: filled (type 3), on a 6WB also as its outline (item idx + 0x100).\n"
               "bool sendPoly(u16 h, u16 idx, const Pt *q, u32 k) {\n",
            FN + "// One polygon as it goes to the cluster: filled (type 3), on a 6WB also as its outline (item idx + 0x100).\n"
                 "bool sendPoly(u16 h, u16 idx, const Pt *qIn, u32 k) {\n"
                 "  static Pt q[kPolyPts];  // MINI: hud_poly_clean\n"
                 "  if (k > kPolyPts)\n    k = kPolyPts;\n"
                 "  for (u32 i = 0; i < k; i++)\n    q[i] = qIn[i];\n"
                 "  k = polyClean(q, k);\n"
                 "  if (k < 3)\n    return true;\n", "sendPoly")
    t = sub(t, "bool sendFill(u16 h, u16 idx, const Pt *q, u32 k) {  // 채운 폴리곤(type 3)만\n",
            "bool sendFill(u16 h, u16 idx, const Pt *qIn, u32 k) {  // 채운 폴리곤(type 3)만\n"
            "  static Pt q[kPolyPts];  // MINI: hud_poly_clean\n"
            "  if (k > kPolyPts)\n    k = kPolyPts;\n"
            "  for (u32 i = 0; i < k; i++)\n    q[i] = qIn[i];\n"
            "  k = polyClean(q, k);\n"
            "  if (k < 3)\n    return true;\n", "sendFill")
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_poly_clean] 적용: 모든 다각형에서 같은 점 연달아·뾰족·키홀(→ 틈) 없앰")


if __name__ == "__main__":
    main()
