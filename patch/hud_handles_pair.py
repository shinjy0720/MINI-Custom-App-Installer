#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
그림 칸 쌍(hud_handles 의 picture A/B) 잘못 배우는 문제 막기.

실차 AA 로그(2026-12-12): 순정 내비가 시동 중에 그림 칸만 다시 추가(5,6,9,10,7,8 순서, 글자 칸은 안 다시 보냄)했는데,
배우는 쪽(Learner)의 그림 개수 세기가 이전 것에서 이어져 그림 칸을 "10/7" 로 배우고 hud_handles 에 저장했다.
그 뒤 시작한 hud.h 는 화살표를 차선 칸(9/10)의 10번에 그리고, 차선 칸 그리기가 그걸 다시 지워 → 화살표·9/10 둘 다 깨지고
"다른 클라이언트가 덮어씀" 으로 착각해 계속 다시 그림(응답 지연).

고친 것 (hudhandles.h):
  1. 그림 칸 쌍은 이어진 번호(B = A + 1)이고 9/10(MINI 차선 칸 184x17)이 아니어야 함 — 배울 때도, 파일 읽을 때도.
     지금까지 본 모든 차: 5/6, 7/8, 0x1f/0x20, 21/22, 0x31/0x32 … 전부 이어진 번호.
  2. 이미 센 그림 칸이 다시 추가되면 = 순정 내비가 그림을 다시 세팅 → 그림 세기를 처음부터(글자 칸은 그대로 둠).
  3. 파일에 이미 저장된 잘못된 쌍(예 "10 7"): B < A 이고 B 가 쌍의 시작으로 쓸 수 있으면 B/B+1 로 고쳐 읽음(10/7 → 7/8: 하나씩
     밀려 배운 모양), 아니면 버림(기본값). 다음 순정 세팅 때 올바른 값으로 다시 저장됨.

사용법: python3 hud_handles_pair.py <upstream_root>
"""
import os
import sys


def sub(text, old, new, what, count=1):
    n = text.count(old)
    if n != count:
        raise SystemExit("hud_handles_pair: %s: 기준 문자열 %d개 (기대 %d)" % (what, n, count))
    return text.replace(old, new)


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_handles_pair.py <upstream_root>")
    p = os.path.join(sys.argv[1], "src", "hudhandles.h")
    t = open(p, encoding="utf-8").read()
    if "picPairOk" in t:
        print("hud_handles_pair: 이미 적용됨")
        return
    t = sub(t, "struct Learner {\n",
            "// MINI: hud_handles_pair — 그림 칸 쌍: 이어진 번호, 9/10(MINI 차선 칸 184x17) 아님\n"
            "inline bool picPairOk(unsigned a, unsigned b) {\n"
            "  return a && b == a + 1 && a != 9;\n"
            "}\n"
            "struct Learner {\n", "picPairOk")
    t = sub(t, "  bool have, done, textFirst;  // textFirst: a text came before any picture = frames 11-13\n",
            "  bool have, done, textFirst;  // textFirst: a text came before any picture = frames 11-13\n"
            "  unsigned long long seen4;    // MINI: hud_handles_pair — 이번 세팅에서 센 그림 칸(번호 < 64)\n", "seen4 field")
    t = sub(t, "    pics = 0;\n    have = done = textFirst = false;\n",
            "    pics = 0;\n    have = done = textFirst = false;\n    seen4 = 0;\n", "reset")
    t = sub(t, "    return m.frame && m.street && m.dist && m.unit && m.bufA && m.bufB;\n",
            "    return m.frame && m.street && m.dist && m.unit && m.bufA && m.bufB && picPairOk(m.bufA, m.bufB);  // MINI: hud_handles_pair\n",
            "complete")
    t = sub(t, "      case 4: {\n        unsigned char a = textFirst ? 4 : 0;  // which pictures are the guiding icon's two buffers\n",
            "      case 4: {\n"
            "        if (item < 64) {  // MINI: hud_handles_pair — 센 그림 칸이 또 오면 그림만 다시 세팅: 처음부터 센다\n"
            "          if (seen4 >> item & 1) {\n"
            "            pics = 0;\n"
            "            seen4 = 0;\n"
            "            m.bufA = m.bufB = 0;\n"
            "            done = false;\n"
            "          }\n"
            "          seen4 |= 1ull << item;\n"
            "        }\n"
            "        unsigned char a = textFirst ? 4 : 0;  // which pictures are the guiding icon's two buffers\n", "case 4")
    t = sub(t, "  m.frame = v[0];\n  m.street = v[1];\n  m.dist = v[2];\n  m.unit = v[3];\n  m.bufA = v[4];\n  m.bufB = v[5];\n",
            "  if (!picPairOk(v[4], v[5])) {  // MINI: hud_handles_pair — 잘못 배운 쌍: B 가 쌍의 시작이 될 수 있으면 B/B+1, 아니면 버림\n"
            "    unsigned short b = v[5], b1 = (unsigned short)(v[5] + 1);\n"
            "    if (v[5] > v[4] || !picPairOk(b, b1))  // 하나 밀려 배운 모양(B < A, 예 10 7)만 고침\n"
            "      return false;\n"
            "    for (unsigned i = 0; i < 4; i++)\n"
            "      if (v[i] == b1)\n"
            "        return false;\n"
            "    v[4] = b;\n"
            "    v[5] = b1;\n"
            "  }\n"
            "  m.frame = v[0];\n  m.street = v[1];\n  m.dist = v[2];\n  m.unit = v[3];\n  m.bufA = v[4];\n  m.bufB = v[5];\n",
            "parse")
    open(p, "w", encoding="utf-8").write(t)
    print("hud_handles_pair: hudhandles.h 패치 완료")


if __name__ == "__main__":
    main()
