#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI용 HUD 수평 구분선 (hud_eta→hud_mini→hud_layout→hud_canvas 다음에 적용).

사진의 '현재 안내 ↔ 다음 안내' 사이 가로선을 우리가 그린다. 재빌드 없이 차에서 위치/두께/길이를 스위치로 지정:
    hud_divider "<x0> <y> <x1> <thickness>"   (그림 평면 좌표, 6WB 0x1F 평면 221x158 기준)
       x0,x1 = 선의 좌/우 끝 x (길이),  y = 세로 위치,  thickness = 두께(px)
       파일이 없거나 thickness<=0 또는 x1<=x0 이면 안 그림.
예) hud_divider "10 92 212 2"  → y=92 에 10~212 px, 두께 2 px 가로선.

hud_canvas 와 같은 '둥근 획 폴리곤' 렌더러의 sendFill 을 재사용해 예약된 split 아이템(192)에 채운 사각형으로 그린다.
hud_canvas 가 꺼져 있어도(숫자 자유배치 안 써도) 선만 따로 그릴 수 있다. '움직임'=x0/y/x1 값으로 자유 이동.

사용법: python3 hud_divider.py <src_dir>
"""
import sys, os


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_divider] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


# drawDivider 정의를 drawPicture 앞에 넣는다(sendFill/Pt/kFill 은 hud_canvas 의 CANVAS_BLOCK 이 이미 정의).
DEF_ANCHOR = "void drawPicture(u16 buf, const Guide &g, u32 level, bool high) {"
DEF_NEW = """// MINI: 수평 구분선(hud_divider) — 현재 안내와 다음 안내 사이의 가로선을 채운 사각형으로 그린다.
// hud_divider "<x0> <y> <x1> <thickness>" (평면좌표). 매 그림마다 다시 읽어 차에서 값만 바꿔도 즉시 반영(드래그 조정).
void drawDivider(u16 buf) {
  u32 v[4];
  if (readNums("hud_divider", v, 4) != 4)
    return;
  s16 x0 = (s16)v[0], y = (s16)v[1], x1 = (s16)v[2], th = (s16)v[3];
  if (th <= 0 || x1 <= x0 || x1 > 1000 || y > 1000)
    return;
  callHB(kSetFillColor, buf, kFill);
  Pt q[4];
  q[0].x = x0; q[0].y = y;
  q[1].x = x1; q[1].y = y;
  q[2].x = x1; q[2].y = (s16)(y + th);
  q[3].x = x0; q[3].y = (s16)(y + th);
  sendFill(buf, 192, q, 4);  // 예약된 split 아이템(192) — 화살표/캔버스(0..190)와 충돌 없음
}
""" + DEF_ANCHOR

CALL_OLD = "  drawCanvas(buf, g);  // MINI: 캔버스 숫자(hud_canvas)"
CALL_NEW = "  drawCanvas(buf, g);  // MINI: 캔버스 숫자(hud_canvas)\n  drawDivider(buf);  // MINI: 수평 구분선(hud_divider)"


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_divider.py <src_dir>")
    src = sys.argv[1]
    hud = os.path.join(src, "hud.h")
    if not os.path.isfile(hud):
        raise SystemExit("[hud_divider] hud.h 없음: " + hud)
    s = open(hud, encoding="utf-8").read()
    s = repl(s, DEF_ANCHOR, DEF_NEW, "divider.def")
    s = repl(s, CALL_OLD, CALL_NEW, "divider.call")
    open(hud, "w", encoding="utf-8").write(s)
    print("[hud_divider] hud.h 에 drawDivider(hud_divider) 추가 완료")


if __name__ == "__main__":
    main()
