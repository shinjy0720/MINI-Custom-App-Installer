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


# ---- ADAS 값은 그림 한 번에 한 번만 계산(1.6.35) ----
# showRound 한 틱에 adasView 가 5번까지 불렸다(adasOemMode·adasHash·drawPicture 안의 adasOemMode/drawAdas·barUpdate). 매번 스위치
# 파일 6~7개를 읽고 카메라 목록을 찾았고, 구간 상태가 그 사이에 바뀌면 같은 틱 안에서 값이 달라 그림을 한 번 더 그렸다.
# 이제 계산은 adasViewNow, adasView 는 세대(g_adasGen)가 바뀔 때만 다시 계산한 값을 돌려준다. 세대는 showRound 와 drawPicture 시작에서.
VIEW_DEF_OLD = "bool adasView(AdasView &v) {\n"
VIEW_DEF_NEW = "bool adasViewNow(AdasView &v) {  // MINI: 계산(그림마다 한 번 — adasView 가 저장해 둠)\n"
VIEW_END_OLD = "  return v.curLimit > 0 || v.limitOff || v.camFound || v.secActive;\n}\n"
VIEW_END_NEW = VIEW_END_OLD + """// MINI: 지금 그릴 ADAS 값(이번 세대에 처음 부를 때만 계산). 그릴 것이 없거나 꺼져 있으면 false.
u32 g_adasGen = 1, g_adasViewGen;
AdasView g_adasViewV;
bool g_adasViewOk;
inline void adasNewPass() { g_adasGen++; }
bool adasView(AdasView &v) {
  if (g_adasViewGen != g_adasGen) {
    g_adasViewOk = adasViewNow(g_adasViewV);
    g_adasViewGen = g_adasGen;
  }
  v = g_adasViewV;
  return g_adasViewOk;
}
"""
ROUND_OLD = "void showRound(const Guide &gIn) {\n  const Guide *gp = &gIn;\n"
ROUND_NEW = "void showRound(const Guide &gIn) {\n  adasNewPass();  // MINI: ADAS 값은 이 틱에 한 번 계산\n  const Guide *gp = &gIn;\n"
PIC_OLD = "void drawPicture(u16 buf, const Guide &g, u32 level, bool high) {\n  Shape &s = g_shape;\n"
PIC_NEW = "void drawPicture(u16 buf, const Guide &g, u32 level, bool high) {\n  adasNewPass();  // MINI: 그림은 그 순간의 ADAS 값으로\n  Shape &s = g_shape;\n"


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_adas_stale.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    s = open(p, encoding="utf-8").read()
    s = repl(s, OLD, NEW, "adas_stale.gps")
    s = repl(s, VIEW_DEF_OLD, VIEW_DEF_NEW, "stale.viewdef")
    s = repl(s, VIEW_END_OLD, VIEW_END_NEW, "stale.viewend")
    s = repl(s, ROUND_OLD, ROUND_NEW, "stale.round")
    s = repl(s, PIC_OLD, PIC_NEW, "stale.pic")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (hud_adas_stale: 멈춘 GPS 값 2분 뒤 무시)")


if __name__ == "__main__":
    main()
