#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI v1.6.47: 턴이 바뀌면 더 빨리 그린다(hud_fast). hud_cam_tight 다음(src 루프 마지막)에 적용.
차 메뉴 HUD 효과 '지연속도 줄이기'(파일 hud_fast_off 가 있으면 끔 → 아래 1)~3) 모두 예전 값, 5초 안에 적용). 기본 켬.

실차(2026-12-11 "골목·도심처럼 턴이 자잘하게 많으면 반응이 살짝 느림"). 로그로 본 지연 두 가지:
  1) 그리는 쪽은 0.5초마다 한 번 깨어 길안내를 읽었다 → 턴이 바뀌어도 평균 0.25초, 최대 0.5초 기다림.
     이제 0.1초마다 길안내 파일의 '턴 번호·종류·경로 상태·차선'만 보고, 바뀌면 바로 깨어 그린다(거리만 바뀌면 예전처럼 0.5초).
  2) HUD 에 보내는 호출마다 답을 기다린 뒤에도 최소 20 ms 를 쉬었다 → 한 장(22~30 호출)에 0.5~0.67초.
     답은 그대로 기다리고(최대 150 ms), 최소 쉬는 시간만 10 ms 로(스위치 hud_pace_ms 5..20, 기본 10; 20 이면 예전과 같음).
     그림 로그에 호출당 평균 답 시간을 적어 둔다("avg answer N ms").
  3) 그림을 그린 뒤 그만큼(최대 2초) 다음 그림을 미뤘다(1.5.9) → 새 턴이면 미루지 않는다(거리·차선만 바뀐 그림은 예전처럼 미룸).

사용법: python3 hud_fast.py <src_dir>
"""
import os
import sys


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_fast] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_fast.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    t = repl(t, "void paceAfter(bool sent, FktAns *fa, u32 before) {\n",
             "u32 g_paceMs = 10, g_picWait;  // MINI: hud_fast — 호출 사이 최소 쉬는 시간(hud_pace_ms), 이번 그림의 답 기다린 합\n"
             "bool g_fastOn = true;  // MINI: hud_fast — 메뉴 '지연속도 줄이기'(hud_fast_off 면 false: 예전 20 ms·0.5초·미루기)\n"
             "void paceAfter(bool sent, FktAns *fa, u32 before) {\n", "pace decl")
    t = repl(t, "  if (waited < 20)\n    usleep((20 - waited) * 1000);\n}\n",
             "  g_picWait += waited;\n"
             "  u32 floorMs = g_fastOn ? g_paceMs : 20;  // MINI: hud_fast — 예전 20 ms 고정\n"
             "  if (waited < floorMs)\n"
             "    usleep((floorMs - waited) * 1000);\n}\n", "pace floor")
    t = repl(t, "    g_picCalls = g_picBytes = g_picLate = 0;\n",
             "    g_picCalls = g_picBytes = g_picLate = 0;\n    g_picWait = 0;  // MINI: hud_fast\n", "pic reset")
    t = repl(t, "%u answers late (maneuver %u type %u, %u lanes%s%s)\",\n"
                "               g_picPolys, g_picCalls, g_picBytes, took, g_picLate, g.index,",
             "%u answers late, avg answer %u ms (maneuver %u type %u, %u lanes%s%s)\",\n"
             "               g_picPolys, g_picCalls, g_picBytes, took, g_picLate, g_picCalls ? udiv(g_picWait, g_picCalls) : 0u, g.index,",
             "pic log")
    t = repl(t, "void viewOptRead() {  // MINI: hud_view_opts\n",
             "void viewOptRead() {  // MINI: hud_view_opts\n"
             "  {  // MINI: hud_fast — 메뉴 '지연속도 줄이기'\n"
             "    bool f = !readSwitch(\"hud_fast_off\", 0, 0);\n"
             "    if (f != g_fastOn) {\n"
             "      g_fastOn = f;\n"
             "      if (g_log)\n"
             "        g_log(f ? \"CarPlayMenu: HUD: reduce latency on (new turn at once, 10 ms between calls)\"\n"
             "              : \"CarPlayMenu: HUD: reduce latency off (as before: 0.5 s, 20 ms between calls)\");\n"
             "    }\n"
             "  }\n"
             "  {  // MINI: hud_fast — hud_pace_ms 5..20(기본 10)\n"
             "    u32 pm[1];\n"
             "    u32 v = readNums(\"hud_pace_ms\", pm, 1) >= 1 && pm[0] >= 5 && pm[0] <= 20 ? pm[0] : 10;\n"
             "    if (v != g_paceMs) {\n"
             "      g_paceMs = v;\n"
             "      logf1(\"CarPlayMenu: HUD: at least %u ms between calls (hud_pace_ms)\", v);\n"
             "    }\n"
             "  }\n", "opts")
    t = repl(t, "void *worker(void *) {\n",
             """// MINI: hud_fast — 길안내 파일에서 턴이 바뀌었는지만(턴 번호·종류·경로 상태·차선·다음 턴 종류의 해시, 0 = 파일 없음)
u32 guideKey() {
  int fd = open(kPps, 0);
  if (fd < 0)
    return 0;
  char b[2048];
  long n = read(fd, b, sizeof b - 1);
  close(fd);
  if (n <= 0)
    return 0;
  b[n] = 0;
  u32 h = 2166136261u;
  for (char *l = b; *l;) {
    char *e = l;
    while (*e && *e != '\\n')
      e++;
    char sv = *e;
    *e = 0;
    if (keyIs(l, "maneuver_index") || keyIs(l, "maneuver_type") || keyIs(l, "route_state") || keyIs(l, "lanes") ||
        keyIs(l, "next_maneuver_type"))
      for (const char *q = l; *q; q++)
        h = (h ^ (u8)*q) * 16777619u;
    *e = sv;
    l = *e ? e + 1 : e;
  }
  return h ? h : 1u;
}
void *worker(void *) {
""", "key fn")
    t = repl(t, "    usleep(g_noFile && !g_shown ? 1000000 : g_shown && (g_fillOn || g_blinkOn) ? 300000 : 500000);\n",
             """    {  // MINI: hud_fast — 0.1초씩 자며 턴이 바뀌면 바로 깨어남(거리만 바뀌면 예전 간격)
      static u32 s_key;
      u32 nap = g_noFile && !g_shown ? 1000000 : g_shown && (g_fillOn || g_blinkOn) ? 300000 : 500000;
      for (u32 w = 0; w < nap; w += 100000) {
        if (!g_fastOn) {  // 메뉴에서 끔: 예전처럼 한 번에
          usleep(nap - w);
          break;
        }
        usleep(100000);
        if (g_noFile && !g_shown)
          continue;
        u32 k = guideKey();
        if (k != s_key) {
          s_key = k;
          break;
        }
      }
    }
""", "nap")
    t = repl(t, "  bool defer = want && !first && (int)(g_picFree - nowMs()) > 0;\n",
             "  bool defer = want && !first && !(g_fastOn && newMan) && (int)(g_picFree - nowMs()) > 0;  // MINI: hud_fast — 새 턴은 안 미룸\n",
             "defer")
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_fast] 적용: 턴이 바뀌면 0.1초 안에 깨어 그림, 호출 사이 최소 10 ms(hud_pace_ms)")


if __name__ == "__main__":
    main()
