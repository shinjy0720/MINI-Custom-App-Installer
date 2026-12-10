#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 다른 쪽(순정 HMI/내비)이 우리 글자 칸을 덮어쓰면, 끝난 뒤 카플레이 화면 전체를 다시 그린다. hud_adas_gpssec 다음.

실차 로그(2026-12-10, v1.6.29, MINI F54): 카플레이 길안내 중 순정 내비 안내를 끄자 계기판의 c01 알림 뒤에 다른 쪽이 글자 칸
2/3/4 와 0x0c 0x0d 0x11 0x12 를 빈칸(" ")으로 지웠다. 그 요청은 우리 쪽에서 안 보이고 계기판의 답(ResultAck, 우리가 보낸 것이
아님)만 보인다. 업스트림의 '덮임(cover)' 처리(1.4.5, navSeen → coverStep)는 다른 쪽의 그리기 요청(op <= 8)으로만 켜져서,
이 경우 우리는 거리 숫자만 다시 보내고 도로명·그림은 다음 턴까지 빈 채였다.

여기서는 우리 터미널(g_inst)의 SetText(210) 답이 우리 것(isOurs)이 아니면 다른 쪽이 글자를 쓴 것으로 보고 g_coverMs 를 켠다.
그러면 coverStep 이 kCoverMs(4초) 조용해질 때까지 기다린 뒤 redrawSoon 으로 그림·글자 전체를 다시 보낸다. 다른 쪽이 계속
쓰면(15초 넘게) 업스트림과 같이 이 세션은 무시한다. 순정 내비가 동시에 안내 중이면 그 글자마다 4초 양보한다.

사용법: python3 hud_text_cover.py <src_dir>
"""
import sys, os


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_text_cover] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


OLD = """    if (op == kOpResultAck && src != g_self && dst != g_self && normal && inst == g_inst && fkt == 0x210 && dn >= 2)
      textSeen((u16)(dd[0] << 8 | dd[1]), nowMs());"""
NEW = """    if (op == kOpResultAck && src != g_self && dst != g_self && normal && inst == g_inst && fkt == 0x210 && dn >= 2)
      textSeen((u16)(dd[0] << 8 | dd[1]), nowMs());
    // MINI: hud_text_cover — 다른 쪽이 우리 글자 칸(도로명/거리/단위)을 쓴 답: 끝나면 전체를 다시 그린다
    if (op == kOpResultAck && src != g_self && normal && inst == g_inst && fkt == 0x210 && dn >= 2 && !isOurs(fkt, dd, dn)) {
      u16 th = (u16)(dd[0] << 8 | dd[1]);
      if (th && (th == hStreet || th == hDist || th == hUnit)) {
        u32 t = nowMs();
        g_coverMs = t ? t : 1;
        g_barShown = false;  // 1.6.36: 순정 카메라 경고는 막대 범위도 바꾼다 → 다음 틱에 보이기 + 범위(229)부터 다시
      }
    }"""


DECL_OLD = "void onData(void *, void *is) {"
DECL_NEW = "extern u16 hStreet, hDist, hUnit;  // MINI: hud_text_cover (정의는 아래)\nextern bool g_barShown;  // MINI: hud_bar (hudshapes.h)\nvoid onData(void *, void *is) {"


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_text_cover.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    s = open(p, encoding="utf-8").read()
    s = repl(s, OLD, NEW, "text_cover.seen")
    s = repl(s, DECL_OLD, DECL_NEW, "text_cover.decl")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (hud_text_cover: 다른 쪽이 글자를 지우면 다시 그림)")


if __name__ == "__main__":
    main()
