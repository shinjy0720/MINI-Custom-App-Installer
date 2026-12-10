#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 순정 내비처럼 거리 숫자를 반올림하고, 카메라 문구에 "과속주의"를 붙인다. hud_text_cover 다음.

실차 순정 내비 HUD 로그(2026-12-10, MINI F54, 순정 안내만):
  - 거리(3/4번 칸): 100m 아래는 10m 단위(90, 80 … 10, 0), 100~999m 는 50m 단위(800, 750, 700 …), 1km 부터 "1.2 km".
    우리는 iPhone 의 미터 값을 그대로(207, 190, 172 …) 보내 숫자가 더 자주 바뀌었다.
  - 카메라 경고(2번 칸): "30 km/h " 또는 "30 km/h 과속주의"(제한보다 빠를 때로 추정), 3/4번은 카메라까지 거리.

여기서는
  - splitDist(3/4번 칸 글자를 만드는 곳)의 끝에서 단위가 "m" 이고 숫자만이면 위처럼 반올림(975m 부터 "1.0 km", 그 위는 0.1km 단위).
    끄려면 hud_dist_round_off 파일. 나눗셈은 상수만.
  - oemOverride(hud_adas_oem, 카메라)에서 v.over(현재 속도 > 제한, GPS 속도)면 "N km/h 과속주의".

사용법: python3 hud_oem_text.py <src_dir>
"""
import sys, os


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_oem_text] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


SPLIT_OLD = """void splitDist(const Guide &g, char *num_, char *unit) {
  splitDistText(g, num_, unit);
  if (g.distS[0] && !unit[0]) {
    static const char *const kU[5] = { "km", "mi", "m", "yd", "ft" };
    if (g.units < 5)
      copyS(unit, 8, kU[g.units]);
  }
}"""
SPLIT_NEW = """bool g_distRoundOff;  // MINI: hud_dist_round_off — 순정식 거리 반올림 끔
void splitDist(const Guide &g, char *num_, char *unit) {
  splitDistText(g, num_, unit);
  if (g.distS[0] && !unit[0]) {
    static const char *const kU[5] = { "km", "mi", "m", "yd", "ft" };
    if (g.units < 5)
      copyS(unit, 8, kU[g.units]);
  }
  // MINI: hud_oem_text — 순정처럼 100m 아래 10m, 그 위 50m 단위(실차 순정 로그 2026-12-10)
  if (!g_distRoundOff && unit[0] == 'm' && unit[1] == 0 && num_[0]) {
    u32 m = 0;
    bool ok = true;
    for (const char *c = num_; *c; c++) {
      if (*c < '0' || *c > '9' || m > 100000) {
        ok = false;
        break;
      }
      m = m * 10 + (u32)(*c - '0');
    }
    if (ok) {
      if (m >= 975) {  // 1km 부터 "x.y km"(0.1km 반올림; 예전 1.6.31~34 는 m 단위로 1km 넘게 와도 늘 "1.0")
        u32 h = (m + 50) / 100;
        snprintf(num_, 9, "%u.%u", h / 10, h % 10);
        copyS(unit, 8, "km");
      } else
        snprintf(num_, 9, "%u", m < 100 ? (m + 5) / 10 * 10 : (m + 25) / 50 * 50);
    }
  }
}"""

CAM_OLD = """    if (v.camLimit > 0)
      snprintf(g.road, sizeof g.road, "%d km/h", v.camLimit);"""
CAM_NEW = """    if (v.camLimit > 0 && v.over)  // MINI: hud_oem_text — 순정처럼 빠를 때 "과속주의"
      snprintf(g.road, sizeof g.road, "%d km/h \\xEA\\xB3\\xBC\\xEC\\x86\\x8D\\xEC\\xA3\\xBC\\xEC\\x9D\\x98", v.camLimit);
    else if (v.camLimit > 0)
      snprintf(g.road, sizeof g.road, "%d km/h", v.camLimit);"""

SW_OLD = """    g_adasOem = readSwitch("hud_adas_oem", 0, 0);"""
SW_NEW = """    g_adasOem = readSwitch("hud_adas_oem", 0, 0);
    g_distRoundOff = readSwitch("hud_dist_round_off", 0, 0);  // MINI: hud_oem_text"""

DECL_OLD = "extern u16 hStreet, hDist, hUnit;  // MINI: hud_text_cover (정의는 아래)"
DECL_NEW = DECL_OLD + "\nextern bool g_distRoundOff;  // MINI: hud_oem_text (정의는 아래)"


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_oem_text.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    s = open(p, encoding="utf-8").read()
    s = repl(s, SPLIT_OLD, SPLIT_NEW, "oem_text.split")
    s = repl(s, CAM_OLD, CAM_NEW, "oem_text.cam")
    s = repl(s, SW_OLD, SW_NEW, "oem_text.sw")
    s = repl(s, DECL_OLD, DECL_NEW, "oem_text.decl")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (hud_oem_text: 순정식 거리 반올림 + 과속주의)")


if __name__ == "__main__":
    main()
