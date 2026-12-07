#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI용 HUD 고정 라벨 + 차선 위치 (hud_eta→hud_mini→hud_layout→hud_canvas 다음 적용).

1) 구역(zoned) ETA/남은거리에 고정 한글 라벨을 값 앞에 박아 넣는다 — "도착시간 16:32", "남은거리 4.3km".
   한글은 우리 폴리곤으로 못 그리므로 클러스터의 진짜 폰트(setText)로 그린다(위치는 표면 고정, 글꼴은 제대로).
   도로명은 기존대로 hStreet 에 상시 표시.
2) 차선 스트립 위치/크기 조정: hud_lanes_geom "top bottom left right [maxW]" 로 laneGeom 을 덮어쓴다
   (그림 박스 좌표계). 값 없으면 기존(크게) 그대로.

사용법: python3 hud_labels.py <src_dir>
"""
import sys, os


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_labels] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


# g_zRem/g_zEta 버퍼 확대(라벨+값)
GLOB_OLD = "char g_zRem[20], g_zEta[20], g_zND[16], g_zNR[112];"
GLOB_NEW = "char g_zRem[40], g_zEta[40], g_zND[16], g_zNR[112];  // MINI: 라벨+값"

# drawZone: ETA/남은거리에 라벨 prepend
ZONE_OLD = """  setZone(hRem, g.remS, g_zRem, sizeof g_zRem, 1);
  setZone(hEta, g.etaS, g_zEta, sizeof g_zEta, 1);"""
ZONE_NEW = """  char rl[40], el[40];  // MINI: 고정 한글 라벨을 값 앞에(클러스터 폰트로 그려짐)
  prefixLabel(rl, sizeof rl, "남은거리 ", g.remS);
  prefixLabel(el, sizeof el, "도착시간 ", g.etaS);
  setZone(hRem, g.remS[0] ? rl : "", g_zRem, sizeof g_zRem, 1);
  setZone(hEta, g.etaS[0] ? el : "", g_zEta, sizeof g_zEta, 1);"""

# prefixLabel 헬퍼를 setZone 앞에 정의(= drawZone 보다 앞)
HELPER_OLD = "void drawZone(const Guide &g) {"
HELPER_NEW = """void prefixLabel(char *out, u32 cap, const char *label, const char *val) {  // MINI: "<라벨> <값>"
  u32 k = 0;
  for (const char *p = label; *p && k + 1 < cap; p++)
    out[k++] = *p;
  for (const char *p = val; *p && k + 1 < cap; p++)
    out[k++] = *p;
  out[k] = 0;
}
void drawZone(const Guide &g) {"""

# 차선 위치/크기 override
LANE_OLD = "  laneGeom() = large ? kLanesLarge : kLanesNormal;"
LANE_NEW = """  laneGeom() = large ? kLanesLarge : kLanesNormal;
  {  // MINI: hud_lanes_geom "top bottom left right [maxW]" — 차선 스트립 위치/크기(그림 박스 좌표)
    u32 lg[5];
    int ln = readNums("hud_lanes_geom", lg, 5);
    if (ln >= 4) {
      laneGeom().top = (int)lg[0];
      laneGeom().bottom = (int)lg[1];
      laneGeom().left = (int)lg[2];
      laneGeom().right = (int)lg[3];
      if (ln >= 5)
        laneGeom().maxW = (int)lg[4];
      if (g_log)
        logf1("CarPlayMenu: HUD: lane strip geom top %u bottom %u (switch hud_lanes_geom)", (u32)laneGeom().top, (u32)laneGeom().bottom);
    }
  }"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_labels.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    s = open(p, encoding="utf-8").read()
    s = repl(s, GLOB_OLD, GLOB_NEW, "labels.glob")
    s = repl(s, HELPER_OLD, HELPER_NEW, "labels.helper")
    s = repl(s, ZONE_OLD, ZONE_NEW, "labels.zone")
    s = repl(s, LANE_OLD, LANE_NEW, "labels.lane")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (고정 라벨 + 차선 위치)")


if __name__ == "__main__":
    main()
