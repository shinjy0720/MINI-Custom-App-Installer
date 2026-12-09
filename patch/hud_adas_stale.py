#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 멈춘 GPS 값(hud_adas_gps)은 2분 뒤 무시한다. hud_oem_text 다음.

실차(2026-12-10, v1.6.31): 길안내 대신 HUD 에 "60 km/h / 900 m" 만 계속 떴다. 앱의 'ADAS 켜기 (데모 좌표로 확인)' 가 써 둔
데모 좌표(서울 북향, 890m 앞 제한 60 카메라)가 그대로 남아, 순정식 카메라 표시(hud_adas_oem)가 도로명·거리·화살표를
계속 덮었다. 실제 GPS 피드는 값을 계속 바꿔 쓰므로, 내용이 2분 넘게 그대로인 hud_adas_gps 는 오래된 값으로 보고 쓰지 않는다
(정차해 있어도 2분 뒤엔 경고가 사라질 뿐). 데모를 계속 보려면 hud_adas_hold 파일.

사용법: python3 hud_adas_stale.py <src_dir>
"""
import sys, os


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_adas_stale] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


OLD = """  u32 gp[4];
  int ng = readNums("hud_adas_gps", gp, 4);
  int curSpeed = ng >= 4 ? (int)gp[3] : -1;"""
NEW = """  u32 gp[4];
  int ng = readNums("hud_adas_gps", gp, 4);
  {  // MINI: hud_adas_stale — 2분 넘게 그대로인 좌표(앱 데모가 남긴 값)는 무시
    static u32 s_gpH, s_gpMs;
    u32 h = (u32)ng * 2654435761u;
    for (int i = 0; i < ng && i < 4; i++)
      h = (h ^ gp[i]) * 16777619u;
    u32 t = nowMs();
    if (h != s_gpH || !s_gpMs) {
      s_gpH = h;
      s_gpMs = t ? t : 1;
    } else if (ng > 0 && t - s_gpMs > 120000 && !readSwitch("hud_adas_hold", 0, 0))
      ng = 0;
  }
  int curSpeed = ng >= 4 ? (int)gp[3] : -1;"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_adas_stale.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    s = open(p, encoding="utf-8").read()
    s = repl(s, OLD, NEW, "adas_stale.gps")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (hud_adas_stale: 멈춘 GPS 값 2분 뒤 무시)")


if __name__ == "__main__":
    main()
