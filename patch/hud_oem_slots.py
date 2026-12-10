#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 순정 내비처럼 칸을 쓴다 — 거리 막대(hud_bar) + 카메라/구간단속 순정식 표시(hud_adas_oem). hud_lanes_strip 다음에 적용.

실차 순정 내비 사진(MINI, 2026-12-09):
  - 턴 안내: 2번 칸 도로명, 3/4번 거리, 막대(0x16) 초록으로 남은 거리, 그림 칸 화살표, 차선 칸 차선.
  - 카메라 경고: 2번 칸 "60 km/h", 3/4번 카메라까지 거리, 그림 칸 카메라 아이콘(주황), 막대.

1) hud_bar: 업스트림은 막대(셋업에서 배운 hBar)를 늘 숨긴다(값을 안 보내므로). 켜면 매 틱 PotentiometerSetValue(0x227)
   [inst u16][value i32][02] 로 남은 비율(0..255, 가득 = 멀다)을 보낸다: 턴은 1km 이내만(밖이면 숨김), 카메라 1km, 구간 5km
   범위. 값이 3 이상 바뀔 때만 보낸다. 파일 내용 "1" = 셋업의 막대 칸, 2 이상 숫자 = 그 칸 번호(셋업이 막대를 못 배운 차).
2) hud_adas_oem: ADAS(hud_adas) 값이 있을 때 그림 칸 다각형 대신 순정처럼 —
   카메라: 2번 칸 "<제한> km/h", 3/4번 카메라 거리, 그림 칸에 카메라 아이콘(경고색 = hud_adas_colour 3번째, 기본 5).
   구간단속(우선): 2번 칸 "구간 <제한>", 3/4번 남은 거리, 그림 칸에 평균속도(넘으면 경고색) + "/제한".
   그 동안 턴 화살표는 그리지 않는다(순정과 같음). 제한속도 표지는 그리지 않는다(계기판이 자기 표지판 인식으로 그림).
   실제 값은 ADAS 피드(adas-feed.sh: GPS/KAFAS — 아직 STUB)가 hud_adas_gps / hud_adas_section 에 써 준다.
변수 나눗셈 없음(상수 나눗셈만).

사용법: python3 hud_oem_slots.py <src_dir>
"""
import sys, os


def repl(text, old, new, label, count=1):
    n = text.count(old)
    if n != count:
        raise SystemExit(f"[hud_oem_slots] 앵커 '{label}' {n}회 매칭({count}회여야 함)")
    return text.replace(old, new)


SHAPES_OLD = "// MINI: hud_lanes_strip — 차선 칸 쌍과 지금 보이는 쪽, 차선만 담는 모양(hud.h drawStrip)"
SHAPES_NEW = """// MINI: hud_bar / hud_adas_oem — 순정식 칸 사용(hud.h, hud_oem_slots)
bool g_barOn, g_barShown, g_adasOem;
unsigned short g_barH;  // 0 = 셋업에서 배운 막대(hBar)
int g_barVal;
// MINI: hud_lanes_strip — 차선 칸 쌍과 지금 보이는 쪽, 차선만 담는 모양(hud.h drawStrip)"""

READ_OLD = """  {  // MINI: hud_lanes_strip — 차선을 차선 칸(F54 9/10, 184x17)에"""
READ_NEW = """  {  // MINI: hud_bar — 순정 거리 막대에 남은 비율 / hud_adas_oem — 카메라·구간단속을 순정 칸에
    u32 bv[1];
    g_barOn = readSwitch("hud_bar", 0, 0);
    g_barH = (g_barOn && readNums("hud_bar", bv, 1) == 1 && bv[0] >= 2 && bv[0] < 0x100) ? (u16)bv[0] : 0;
    g_adasOem = readSwitch("hud_adas_oem", 0, 0);
    if (g_log && g_barOn)
      logf1("CarPlayMenu: HUD: distance bar driven (switch hud_bar, handle %u, 0 = the set-up's)", (u32)g_barH);
    if (g_log && g_adasOem)
      g_log("CarPlayMenu: HUD: cameras / average speed zones on the factory texts (switch hud_adas_oem)");
  }
  {  // MINI: hud_lanes_strip — 차선을 차선 칸(F54 9/10, 184x17)에"""

FUNCS_ANCHOR = "// MINI: hud_lanes_strip — 차선 칸 내용의 해시(차선 수 + 정보 줄 글자). 바뀌면 워커가 그림을 다시 그린다."
FUNCS = """// MINI: hud_adas_oem — 지금 순정식으로 보일 ADAS: 0 없음, 1 카메라, 2 구간단속(우선)
int adasOemMode(AdasView &v) {
  if (!g_adasOem || !adasView(v))
    return 0;
  if (v.secActive)
    return 2;
  if (v.camFound)
    return 1;
  return 0;
}
void oemDistStr(char *o, u32 cap, u32 m) {  // "350 m" / "1.2 km" (상수 나눗셈)
  if (m >= 1000)
    snprintf(o, cap, "%u.%u km", m / 1000, (m % 1000) / 100);
  else
    snprintf(o, cap, "%u m", m);
}
// showRound 가 쓸 안내 사본에 순정식 글자를 넣는다(2번 칸 = road, 3/4번 = distS)
void oemOverride(Guide &g, const AdasView &v, int om) {
  if (om == 1) {
    if (v.camLimit > 0)
      snprintf(g.road, sizeof g.road, "%d km/h", v.camLimit);
    else
      copyS(g.road, sizeof g.road, "\\xEC\\xB9\\xB4\\xEB\\xA9\\x94\\xEB\\x9D\\xBC");  // 카메라
    oemDistStr(g.distS, sizeof g.distS, v.camDist);
    g.dist = v.camDist;
  } else {
    if (v.secLimit > 0)
      snprintf(g.road, sizeof g.road, "\\xEA\\xB5\\xAC\\xEA\\xB0\\x84 %d", v.secLimit);  // 구간 80
    else
      copyS(g.road, sizeof g.road, "\\xEA\\xB5\\xAC\\xEA\\xB0\\x84\\xEB\\x8B\\xA8\\xEC\\x86\\x8D");  // 구간단속
    oemDistStr(g.distS, sizeof g.distS, v.secRemain);
    g.dist = v.secRemain;
  }
}
// 그림 칸: 카메라 아이콘 / 구간 평균속도. 좌표는 그림 칸 그대로(MINI 120x72: 순정 아이콘 자리 x 37..83).
void drawAdasOem(u16 buf, const AdasView &v, int om) {
  g_adasDrawn = adasHashOf(v);
  u32 col[4];
  int ncol = readNums("hud_adas_colour", col, 4);
  u32 cNum = ncol >= 2 ? col[1] : 4;
  u32 cWarn = ncol >= 3 ? col[2] : (ncol >= 1 ? col[0] : 5);
  u16 item = g_canvasEnd;
  if (om == 1) {
    callHB(kSetFillColor, buf, (u8)cWarn);
    adasIcon(buf, item, kIcoCam, 37, 18, 40);  // 폭 110*40/90 ≈ 49, 높이 ≈ 39
  } else {
    bool over = v.secAvg > 0 && v.secLimit > 0 && v.secAvg > v.secLimit;
    if (v.secAvg > 0) {
      char av[8];
      adasNum(av, (u32)v.secAvg);
      s16 w = hfStrW(av, 30);
      callHB(kSetFillColor, buf, (u8)(over ? cWarn : cNum));
      adasStr(buf, item, av, (s16)(60 - w / 2), 8, 30);
    }
    if (v.secLimit > 0) {
      char lm[10];
      lm[0] = '/';
      adasNum(lm + 1, (u32)v.secLimit);
      s16 w = hfStrW(lm, 16);
      callHB(kSetFillColor, buf, (u8)cNum);
      adasStr(buf, item, lm, (s16)(60 - w / 2), 44, 16);
    }
  }
}
// 막대: 매 틱. 가득(255) = 멀다, 0 = 도착. 턴은 1km 안에서만 보임.
void barUpdate(const Guide &g) {
  if (!g_barOn)
    return;
  // 셋업을 못 본 세션(실차 로그 2026-12-09: "bar 0 (the profile's)")에도 순정 막대 칸 0x16
  u16 h = g_barH ? g_barH : hBar ? hBar : 0x16;
  AdasView v;
  int om = adasOemMode(v);
  bool show = true;
  int val;
  // 순정 내비 실차 로그(2026-12-09 MINI): 227 [00 16][u32 남은 m, 최대 500][00] — 500m 부터 0 까지 줄어듦
  if (om == 2) {
    u32 d = v.secRemain;
    val = d >= 5000 ? 500 : (int)(d / 10);
  } else if (om == 1) {  // 실차(12/10): 카메라가 500 m 밖이면 꽉 찬 막대가 늘 떠 있었다 → 500 m 안에서만
    u32 d = v.camDist;
    show = d <= 500;
    val = (int)d;
  } else {
    show = g.dist <= 500;
    val = (int)g.dist;
  }
  if (!show) {
    if (g_barShown) {
      callHB(kSetVisibility, h, 0);
      g_barShown = false;
    }
    return;
  }
  if (!g_barShown) {
    callHB(kSetVisibility, h, 1);
    // 1.6.36: 범위 0..500 m 를 보일 때 한 번(PotentiometerSetRange 229). 안 정하면 0..255 로 읽어 255 m 위는 꽉 찬 막대.
    // 6WB + HUD 실차(PirouetteFlip findings/distance-bar.md): 229 로 정한 범위는 다시 정할 때까지 남고, 순정 내비는 카메라 경고마다
    // 자기 범위를 정한다(그래서 다른 쪽이 글자를 쓰고 나면 hud_text_cover 가 g_barShown 을 내려 여기서 다시 보냄).
    // 형식 [칸 u16][a u8][min i32][i8][max i32][i8][x i32][i8] — 그 빌드의 첫 형식(a 0, x 1).
    u8 r[18];
    for (int i = 0; i < 18; i++)
      r[i] = 0;
    be16(r, h);
    r[10] = (u8)(500 >> 8);
    r[11] = (u8)500;
    r[16] = 1;
    call(0x229, r, 18);
    g_barShown = true;
    g_barVal = -100;
  }
  int dv = val - g_barVal;
  if (dv >= 5 || dv <= -5 || (val == 0 && g_barVal != 0)) {
    u8 d[7];
    be16(d, h);
    d[2] = 0;
    d[3] = 0;
    d[4] = (u8)(val >> 8);
    d[5] = (u8)val;
    d[6] = 0;  // 순정과 같음(이전 02)
    call(0x227, d, 7);
    g_barVal = val;
  }
}
"""

PIC_OLD = """  if (!g_strip)  // MINI: hud_lanes_strip 이면 차선은 차선 칸에(drawStrip)"""
PIC_NEW = """  AdasView oemV;  // MINI: hud_adas_oem — 카메라/구간이면 화살표 대신 그 표시(순정과 같음)
  int oemM = adasOemMode(oemV);
  if (oemM)
    s.n = 0;
  if (!g_strip)  // MINI: hud_lanes_strip 이면 차선은 차선 칸에(drawStrip)"""

ADAS_OLD = "  drawAdas(buf);  // MINI: ADAS 과속카메라/제한속도(hud_adas)"
ADAS_NEW = """  if (oemM)
    drawAdasOem(buf, oemV, oemM);  // MINI: hud_adas_oem
  else if (g_adasOem)
    g_adasDrawn = adasHash();  // MINI: hud_adas_oem 이고 카메라·구간이 없으면 그리지 않음(제한속도는 계기판이 자기 표지로)
  else
    drawAdas(buf);  // MINI: ADAS 과속카메라/제한속도(hud_adas)"""

ROUND_OLD = "void showRound(const Guide &g) {"
ROUND_NEW = """Guide g_oemGuide;  // MINI: hud_adas_oem — 순정식 글자를 넣은 안내 사본
void showRound(const Guide &gIn) {
  const Guide *gp = &gIn;
  {
    AdasView ov;
    int om = adasOemMode(ov);
    if (om) {
      g_oemGuide = gIn;
      oemOverride(g_oemGuide, ov, om);
      gp = &g_oemGuide;
    }
  }
  const Guide &g = *gp;"""

ZONE_OLD = "  if (g_zoned)\n    drawZone(g);\n  if (!defer) {"
ZONE_NEW = "  barUpdate(g);  // MINI: hud_bar\n  if (g_zoned)\n    drawZone(g);\n  if (!defer) {"

BAR_OLD = "  if (hBar)\n    callHB(kSetVisibility, hBar, 0);"
BAR_NEW = "  if (hBar && !g_barOn)  // MINI: hud_bar 면 barUpdate 가 보이고 값을 보냄\n    callHB(kSetVisibility, hBar, 0);"

CLEAR_OLD = """  if (g_strip) {  // MINI: hud_lanes_strip — 차선 칸 둘 다 비움"""
CLEAR_NEW = """  if (g_barOn && g_barShown) {  // MINI: hud_bar — 경로 끝에 막대 숨김
    callHB(kSetVisibility, g_barH ? g_barH : hBar ? hBar : 0x16, 0);
    g_barShown = false;
  }
  if (g_strip) {  // MINI: hud_lanes_strip — 차선 칸 둘 다 비움"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_oem_slots.py <src_dir>")
    d = sys.argv[1]
    ps, ph = os.path.join(d, "hudshapes.h"), os.path.join(d, "hud.h")
    t = open(ps, encoding="utf-8").read()
    t = repl(t, SHAPES_OLD, SHAPES_NEW, "oem.shapes")
    open(ps, "w", encoding="utf-8").write(t)
    s = open(ph, encoding="utf-8").read()
    s = repl(s, READ_OLD, READ_NEW, "oem.read")
    s = repl(s, FUNCS_ANCHOR, FUNCS + FUNCS_ANCHOR, "oem.funcs")
    s = repl(s, PIC_OLD, PIC_NEW, "oem.pic")
    s = repl(s, ADAS_OLD, ADAS_NEW, "oem.adas")
    s = repl(s, ROUND_OLD, ROUND_NEW, "oem.round")
    s = repl(s, ZONE_OLD, ZONE_NEW, "oem.zone")
    s = repl(s, BAR_OLD, BAR_NEW, "oem.bar")
    s = repl(s, CLEAR_OLD, CLEAR_NEW, "oem.clear")
    open(ph, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (hud_bar, hud_adas_oem)")


if __name__ == "__main__":
    main()
