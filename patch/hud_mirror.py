#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 계기판이 우리 호출의 답을 순정 내비(200d)에게도 똑같이 보내는 것(복사본)을 '남이 그림'으로 보지 않는다. hud_text_cover 다음.

실차(2026-12-10 밤 주행 로그, v1.6.41): "HUD in 0101>205e fkt 210 op d ..."(우리에게 온 답) 바로 뒤에 같은 내용의
"HUD seen 0101>200d fkt 210 op d ..."(내비에게 간 답)가 매번 온다 — 우리 곡 제목 글자까지 그대로. hud_text_cover 는
"우리가 보낸 것(isOurs)이 아닌 글자 칸 답"을 다른 쪽(순정 카메라 경고 등)이 쓴 것으로 보는데, isOurs 의 최근 기록(g_recent)은
그림 호출 20여 개에 금방 밀려나서, 늦게 온 복사본이 '남의 글자'가 됐다 → 덮임 → 4초 뒤 그림 전체를 다시 그림(약 0.6초,
20여 호출) → 그 호출들이 또 기록을 밀어냄 → 5초마다 같은 그림을 계속 다시 그렸다(정차 중에도, 로그의 "the other client is done:
CarPlay guidance drawn again" 수십 번).

우리에게 온 답(dst = 우리)은 우리 호출의 답이라 덮임으로 안 본다(전에는 isOurs 기록이 밀려나면 이것도 덮임이 됐다).
그리고 우리에게 온 답(op ResultAck, dst = 우리)을 최근 32개 기억하고, 다른 곳으로 간 답이 3초 안의 같은 답(fkt·길이·내용)이면
복사본으로 보고 무시한다. 순정이 진짜로 쓴 글자(우리 답과 다른 내용)는 그대로 덮임으로 잡힌다.

v1.6.60(실차 2026-12-13 AA 로그): 계기판이 바쁘면(답 150 ms 넘게 늦음) 복사본이 우리 호출 5초 뒤에, 그것도 우리 답보다
먼저(200d → 우리 순서) 온다 → isOurs(5초)도 ansMirror(우리 답 먼저)도 못 잡아 막대 카운트다운마다 "another client drew over"
→ 4초 멈춤 → 그림 전체 다시(호출 더 늘어 더 늦어짐). 그래서 우리가 글자 칸에 보낸 글자(0x210) 최근 24개를 60초 동안 따로
기억하고, 다른 곳으로 간 답이 그중 하나와 같으면 우리 것으로 본다. 순정 경고 글자는 우리 글자와 내용이 달라 그대로 덮임.

사용법: python3 hud_mirror.py <src_dir>
"""
import os
import sys


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_mirror] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


FN = """// MINI: hud_mirror — 우리에게 온 답 최근 32개(fkt·길이·해시·시각). 다른 곳으로 간 같은 답 = 계기판의 복사본.
struct AnsSeen {
  u32 t, h, n;
  u16 fkt;
};
const u32 kAnsN = 32;
AnsSeen g_ans[kAnsN];
volatile u32 g_ansAt, g_mirrorN;
void ansRemember(u16 fkt, const u8 *d, u32 n) {
  u32 i = g_ansAt++ % kAnsN, t = nowMs();
  g_ans[i].t = t ? t : 1;
  g_ans[i].h = hashOf(d, n);
  g_ans[i].n = n;
  g_ans[i].fkt = fkt;
}
bool ansMirror(u16 fkt, const u8 *d, u32 n) {
  u32 h = hashOf(d, n), now = nowMs();
  for (u32 i = 0; i < kAnsN; i++) {
    const AnsSeen &a = g_ans[i];
    if (a.t && a.fkt == fkt && a.n == n && a.h == h && now - a.t < 3000) {
      if (g_mirrorN++ == 0 && g_log)
        g_log("CarPlayMenu: HUD: the cluster copies its answers to our calls to the BMW navigation (200d): those copies are not another client");
      return true;
    }
  }
  return false;
}
"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_mirror.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    t = open(p, encoding="utf-8").read()
    if "g_txtSent" in t:
        print("[hud_mirror] 이미 적용됨")
        return
    t = repl(t, "void noteSent(u16 fkt, const u8 *d, u32 n) {\n",
             "// MINI: hud_mirror v1.6.60 — 우리가 글자 칸에 보낸 글자(0x210) 최근 24개, 60초: 늦게(우리 답보다 먼저) 온 복사본도 우리 것\n"
             "struct TxtSent {\n  u32 t, h, n;\n};\nconst u32 kTxtSentN = 24;\nTxtSent g_txtSent[kTxtSentN];\nvolatile u32 g_txtSentAt;\n"
             "bool txtOurs(const u8 *d, u32 n) {\n  u32 h = hashOf(d, n), now = nowMs();\n  for (u32 i = 0; i < kTxtSentN; i++)\n"
             "    if (g_txtSent[i].t && g_txtSent[i].n == n && g_txtSent[i].h == h && now - g_txtSent[i].t < 60000)\n      return true;\n"
             "  return false;\n}\n"
             "void noteSent(u16 fkt, const u8 *d, u32 n) {\n"
             "  if (fkt == 0x210) {  // MINI: hud_mirror v1.6.60\n    TxtSent &w = g_txtSent[g_txtSentAt++ % kTxtSentN];\n"
             "    u32 t0 = nowMs();\n    w.t = t0 ? t0 : 1;\n    w.h = hashOf(d, n);\n    w.n = n;\n  }\n", "txtsent")
    t = repl(t, "extern u16 hStreet, hDist, hUnit;  // MINI: hud_text_cover (정의는 아래)\n",
             FN + "extern u16 hStreet, hDist, hUnit;  // MINI: hud_text_cover (정의는 아래)\n", "fn")
    t = repl(t, "    // MINI: hud_text_cover — 다른 쪽이 우리 글자 칸(도로명/거리/단위)을 쓴 답: 끝나면 전체를 다시 그린다\n",
             "    if (op == kOpResultAck && dst == g_self && src != g_self && normal)  // MINI: hud_mirror\n"
             "      ansRemember(fkt, dd, dn);\n"
             "    // MINI: hud_text_cover — 다른 쪽이 우리 글자 칸(도로명/거리/단위)을 쓴 답: 끝나면 전체를 다시 그린다\n", "remember")
    t = repl(t, "fkt == 0x210 && dn >= 2 && !isOurs(fkt, dd, dn)) {\n      u16 th",
             "fkt == 0x210 && dn >= 2 && !isOurs(fkt, dd, dn) &&\n        dst != g_self && !ansMirror(fkt, dd, dn) && !txtOurs(dd, dn)) {  // MINI: hud_mirror — 우리에게 온 답은 우리 호출의 답\n      u16 th",
             "cover")
    open(p, "w", encoding="utf-8").write(t)
    print("[hud_mirror] 적용: 계기판이 내비에게 보내는 우리 답의 복사본은 덮임으로 안 봄(늦은 복사본: 보낸 글자 60초 기억)")


if __name__ == "__main__":
    main()
