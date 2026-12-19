#!/usr/bin/env python3
"""patch_hud_en2.py <src dir> — the EntryNav2 copy of the patched plugin source (build-en2hud.sh's step 2).

hud.h:
  * request()/dsiOpen() under HUD_VMOST go to en2_main.c's libvmostclient transport (en2_request / en2_open);
  * hud_lanes_strip "1" on EntryNav2 means our own 1./2.LaneGuidance instances (g_en2LaneA/B), not NBT's 9/10;
  * the distance bar's NBT fallback handle 0x16 is no handle of ours on EntryNav2 (maybe the factory navigation's): 0 = no call;
  * the no-route screen (drive time, hud_offart picture, song) only with the test switch hud_en2_idle; the compass and its heading
    band only with a GPS (EntryNav2 gets none today).
Every edit must match exactly once (or the counted number of times): a changed upstream fails the build instead of drawing wrong.
"""
import pathlib
import sys

src = pathlib.Path(sys.argv[1])
h = src / "hud.h"
t = h.read_text(encoding="utf-8")


def once(old, new, count=1):
    global t
    n = t.count(old)
    if n != count:
        sys.exit(f"patch_hud_en2: expected {count}x, found {n}x: {old[:70]!r}")
    t = t.replace(old, new)


once("bool request(u32 id, const Buf &p) {  // only with the client connected; serialised by g_lock\n",
     "bool request(u32 id, const Buf &p) {  // only with the client connected; serialised by g_lock\n"
     "#ifdef HUD_VMOST\n  return en2_request(id, p.b, p.n) != 0;  // EntryNav2: libvmostclient (en2_main.c)\n#endif\n")
once("bool dsiOpen() {\n",
     "bool dsiOpen() {\n#ifdef HUD_VMOST\n  return en2_open() != 0;  // EntryNav2: connected by en2_main.c\n#endif\n")
once("  } else if (sn == 1 && sv[0] == 1) {\n    st = true;\n    a = 9;\n    b = 10;\n  }",
     "  } else if (sn == 1 && sv[0] == 1) {\n    st = true;\n    a = 9;\n    b = 10;\n"
     "#ifdef HUD_VMOST\n    if (g_en2LaneA && g_en2LaneB) {  // EntryNav2: our 1./2.LaneGuidance instances\n"
     "      a = g_en2LaneA;\n      b = g_en2LaneB;\n    }\n#endif\n  }")
once("bool readLiveSwitches(bool init) {\n",
     "#ifdef HUD_VMOST\nu16 g_en2LaneA, g_en2LaneB;  // EntryNav2: the lane strip instances en2_main.c created (en2h_map)\n#endif\n"
     "bool readLiveSwitches(bool init) {\n")
once("    g_registered = 1;\n    lock();\n    S.setNotif(g_cli, kAttrCommState);\n    unlock();\n",
     "    g_registered = 1;\n#ifndef HUD_VMOST  // EntryNav2: no DSI client to subscribe\n    lock();\n    S.setNotif(g_cli, kAttrCommState);\n"
     "    unlock();\n#endif\n")
once("  bool y = readSwitch(\"hud_cam_yield_off\", 0, 0);\n  static bool said;\n",
     "  bool y = readSwitch(\"hud_cam_yield_off\", 0, 0);\n"
     "#ifdef HUD_VMOST  // EntryNav2: no factory position / GPS on our MOST client: the no-route screen only with hud_en2_idle (시험)\n"
     "  if (!readSwitch(\"hud_en2_idle\", 0, 0))\n    a = c = s = false;\n#endif\n  static bool said;\n")
# EntryNav2: 나침반·방위띠는 GPS 가 있을 때만(없으면 그림 칸은 글자 그림만, 방위띠 없음)
once("  if (!g_optCompass) {\n    cmpClear();\n    return;\n  }\n  if (g_offArtDirty) {",
     "  if (!g_optCompass) {\n    cmpClear();\n    return;\n  }\n"
     "#ifdef HUD_VMOST\n  if (!g_offArt && !g_offStrip && !gpsRecent()) {  // EntryNav2: no GPS, nothing to draw\n    cmpClear();\n    return;\n  }\n#endif\n"
     "  if (g_offArtDirty) {")
once("  if (g_strip && strip) {  // 방위띠: 차선 칸(그 빌드 HUD 셀 3, y 73..89)\n",
     "#ifdef HUD_VMOST\n  if (g_strip && strip && (gpsRecent() || g_offStrip)) {  // EntryNav2: the heading band only with a GPS, NOT NORMAL always\n#else\n"
     "  if (g_strip && strip) {  // 방위띠: 차선 칸(그 빌드 HUD 셀 3, y 73..89)\n#endif\n")
once("  else\n    cmpCellDraw(hidden, 2, dir, lost, night, 24 + g_boxDx, g_boxDy);",
     "#ifdef HUD_VMOST\n  else if (gpsRecent())  // EntryNav2: the compass only with a GPS\n#else\n  else\n#endif\n"
     "    cmpCellDraw(hidden, 2, dir, lost, night, 24 + g_boxDx, g_boxDy);")
# 12/19 (the user: some EntryNav2 head units have a GNSS; the F57-HUD package showed cameras with it): the speed cameras' position from
# en2_gps.c (the unit's GNSS ring, read only) when NBT's MOST GPS (hud_offnavi, c17) has none, i.e. always on EntryNav2. A heading
# below 0.5 m/s comes as -1: the last one is kept.
once("  if (ng < 3 && gpsLive() && g_gpsFix == 4) {  // MINI: hud_offnavi \u2014 \uc21c\uc815 \ub0b4\ube44\uc758 GPS(c17)\n",
     "#ifdef HUD_VMOST\n  if (ng < 3) {  // EntryNav2: its own GNSS ring (en2_gps.c), on head units that have one\n"
     "    static int s_en2Hdg;\n    int e[4];\n    if (en2_gps(e)) {\n      if (e[2] >= 0)\n        s_en2Hdg = e[2];\n"
     "      gp[0] = (u32)e[0];\n      gp[1] = (u32)e[1];\n      gp[2] = (u32)s_en2Hdg;\n      gp[3] = (u32)e[3];\n      ng = 4;\n    }\n  }\n#endif\n"
     "  if (ng < 3 && gpsLive() && g_gpsFix == 4) {  // MINI: hud_offnavi \u2014 \uc21c\uc815 \ub0b4\ube44\uc758 GPS(c17)\n")
n16 = t.count("hBar ? hBar : 0x16")
if n16 < 4:
    sys.exit(f"patch_hud_en2: the bar fallback 0x16 found {n16}x (4 expected)")
t = t.replace("hBar ? hBar : 0x16", "hBar ? hBar : HUD_BAR_FALLBACK")
once("  u16 h = g_barH ? g_barH : hBar ? hBar : HUD_BAR_FALLBACK;\n  AdasView v;\n",
     "  u16 h = g_barH ? g_barH : hBar ? hBar : HUD_BAR_FALLBACK;\n  if (!h)  // EntryNav2: no bar instance of ours\n    return;\n"
     "  AdasView v;\n")
once("namespace hud {\n\ntypedef unsigned char u8;",
     "#ifndef HUD_BAR_FALLBACK\n#ifdef HUD_VMOST\n#define HUD_BAR_FALLBACK 0  // EntryNav2: no bar of ours (callHB skips 0)\n"
     "#else\n#define HUD_BAR_FALLBACK 0x16\n#endif\n#endif\nnamespace hud {\n\ntypedef unsigned char u8;")
h.write_text(t, encoding="utf-8")
print(f"patch_hud_en2: hud.h patched ({n16} bar fallbacks)")
