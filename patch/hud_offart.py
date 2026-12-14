#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI v1.6.59: 경로 없을 때 그림 칸에 나침반 대신 글자 그림을 고르는 차 메뉴 (hud_offart).

차 메뉴 "HUD 효과 > 경로 없음 — 그림": 라디오 5개(5번째 "없음" = 단속 안내만, v1.6.69) → 파일 hud_offart
  0 나침반(기본) · 1 MINI · 2 MINI S · 3 MINI JCW   (그림 칸 120×72)
차 메뉴 "HUD 효과 > 경로 없음 — 아래 칸": 라디오 4개(4번째 "없음", v1.6.69) → 파일 hud_offstrip
  0 방위표(기본) · 1 NOT NORMAL · 2 BIG LOVE(v1.6.64)                       (아래 9/10 차선 칸, 방위띠 E 와 같은 높이 10)
  글자는 크기 12 픽셀 표(hud_font_px 의 kHudPxNN, tools/hudfont/bake_px.py) — 글자 사이 간격만 예전 외곽선 글꼴
  (tools/hudfont/hudfont_nn.h, Roboto wght 350)의 advance 를 씀. 그 칸은 다각형 10개·800 바이트 상한
  (넘으면 HUD 재시작, 12/11 실차) → 글자 하나 = 다각형 하나(NOT NORMAL 9개, BIG LOVE 7개).
- 둘은 따로 고른다(그림을 바꿔도 아래 칸은 그대로).
- 글자 그림은 tools/offart/hudoffart.h (make_offart.py 가 DejaVu Serif Bold 로 만든 글자별 다각형, v1.6.69), 흰색(4).
- HUD 는 5초마다(offOptRead) 파일을 다시 읽고, 바뀌면 다음 틱에 다시 그린다(재시작 불필요).
- "경로 없을 때 그림·방위띠"(hud_compass_off, 예전 이름 "경로 없을 때 나침반")를 끄면 그림 칸·아래 칸 둘 다 안 그린다.
- 아래 칸은 차선 칸을 쓰는 설정(hud_lanes_strip)일 때만 그린다(방위표와 같음).

ids(281 까지 사용 중): 그림 — 버튼 hmiAction 290 → state 291, 버튼 id 292, 제목 textIdModel 293(text 48).
  라디오 k=0..3: raAction 294+k, raBoolModel 298+k, textIdModel 302+k(text 49+k), radiobutton id 306+k.
  v1.6.69 없음: 그림 raAction 330 · radiobutton 331 · raBoolModel 332 · textIdModel 333, 아래 칸 334 · 335 · 336 · 337 (둘 다 text 58).
아래 칸 — 버튼 hmiAction 310 → state 311, 버튼 id 312, 제목 textIdModel 313(text 53).
  라디오 k=0..1: raAction 314+k, raBoolModel 316+k, textIdModel 318+k(text 54+k), radiobutton id 320+k.
  k=2(BIG LOVE, v1.6.64): raAction 326, raBoolModel 327, textIdModel 328(text 57), radiobutton id 329.
HUD 전용 메뉴(build.sh keep_states)에도 291, 311 을 넣는다.

빌드 전에 소스에 적용(hud_menu_live 다음): src/hud.h, src/cpm.cpp, plugin/CarPlayMenu.xml, src/texts.py, build.sh
사용법: python3 hud_offart.py <upstream_root>
"""
import os
import re
import sys
from pathlib import Path

ART_H = (Path(__file__).resolve().parent.parent / "tools" / "offart" / "hudoffart.h").read_text(encoding="utf-8")
# 아래 칸 글자 간격: 예전 외곽선 글꼴(hudfont_nn.h)의 advance(90 격자)만 뽑아 씀 — 모양은 hud_font_px 의 픽셀 표.
NN_H = (Path(__file__).resolve().parent.parent / "tools" / "hudfont" / "hudfont_nn.h").read_text(encoding="utf-8")


def nn_adv_fn():
    """hudfont_nn.h 의 글자별 advance(각 글자 블록의 첫 바이트) → C++ switch. 외곽선 다각형은 안 넣음."""
    data = [int(x) for x in re.findall(r"\d+", NN_H.split("kHudFontN[] = {", 1)[1].split("};", 1)[0])]
    cases = re.findall(r"case (\d+): return (\d+);  // '(.)'", NN_H)
    if not cases:
        raise SystemExit("hud_offart: hudfont_nn.h 에서 글자 목록을 못 찾음")
    body = "".join("    case '%s': return %d;\n" % (ch, data[int(off)]) for code, off, ch in cases)
    return ("// MINI: hud_offstrip — 아래 칸 글자 간격(hudfont_nn.h advance, 90 격자). 0 = 그 글자 없음\n"
            "inline int offNnAdv(char c) {\n  switch (c) {\n" + body + "    default: return 0;\n  }\n}\n"
            )
LABELS = ["Compass", "MINI", "MINI S", "MINI JCW"]


def sub(t, old, new, what, count=1):
    n = t.count(old)
    if n != count:
        raise SystemExit("hud_offart: %s: 기준 문자열 %d개 (기대 %d)" % (what, n, count))
    return t.replace(old, new)


def patch_hud(p):
    t = open(p, encoding="utf-8").read()
    if "offArtDraw(" in t:
        print("hud_offart: hud.h 이미 적용됨")
        return
    # 그림 데이터 + 상태: 나침반 표 바로 뒤
    t = sub(t, '#include "hudcompass.h"  // MINI: hud_offnavi — 경로 없을 때 나침반(PirouetteFlip tools/art/compass_px.py)\n',
            '#include "hudcompass.h"  // MINI: hud_offnavi — 경로 없을 때 나침반(PirouetteFlip tools/art/compass_px.py)\n'
            "// MINI: hud_offart — 경로 없을 때 그림 칸에 나침반 대신 글자 그림(tools/offart/hudoffart.h)\n" + ART_H
            , "include")
    # 5초마다 스위치 읽기: 0 나침반, 1..3 글자 그림. 바뀌면 다음 틱에 다시 그림
    t = sub(t, "void offOptRead() {\n  viewOptRead();\n",
            "u32 g_offArt;         // MINI: hud_offart — 0 나침반, 1 MINI, 2 MINI S, 3 MINI JCW\n"
            "u32 g_offStrip;       // MINI: hud_offstrip — 아래 차선 칸: 0 방위표, 1 NOT NORMAL, 2 BIG LOVE\n"
            "bool g_offArtDirty;  // 바뀜: 다음 틱에 그림 칸 다시\n"
            "void offOptRead() {\n  viewOptRead();\n"
            "  {  // MINI: hud_offart\n"
            "    u32 v[1];\n"
            "    u32 a = readNums(\"hud_offart\", v, 1) >= 1 && v[0] <= (u32)offart::kArts + 1 ? v[0] : 0;  // kArts+1 = 없음(v1.6.69)\n"
            "    u32 b = readNums(\"hud_offstrip\", v, 1) >= 1 && v[0] <= 3 ? v[0] : 0;  // 3 = 없음(v1.6.69)\n"
            "    if (a != g_offArt || b != g_offStrip) {\n"
            "      g_offArt = a;\n"
            "      g_offStrip = b;\n"
            "      g_offArtDirty = true;\n"
            "      if (g_log) {\n"
            "        char m[100];\n"
            "        snprintf(m, sizeof m, \"CarPlayMenu: HUD: without a route: picture %u, strip %u\", a, b);\n"
            "        g_log(m);\n"
            "      }\n"
            "    }\n"
            "  }\n", "offOptRead")
    # 그림 칸: 글자 그림이면 그것, 아니면 나침반. 방위띠(차선 칸)는 그대로
    t = sub(t, "  cmpCellDraw(hidden, 2, dir, lost, night, 24 + g_boxDx, g_boxDy);  // HUD 그림 셀(72x72, x 24..95)\n",
            "  if (g_offArt)  // MINI: hud_offart — 그림 칸만 글자 그림, 아래 방위띠는 그대로\n"
            "    offArtDraw(hidden, (int)g_offArt - 1);\n"
            "  else\n"
            "    cmpCellDraw(hidden, 2, dir, lost, night, 24 + g_boxDx, g_boxDy);  // HUD 그림 셀(72x72, x 24..95)\n", "cmpDraw")
    t = sub(t, "    cmpCellDraw(nx, 3, dir, lost, night, 0, g_stripY0);\n",
            "    if (g_offStrip)  // MINI: hud_offstrip — 방위띠 대신 글자(방위띠 E 와 같은 자리·높이)\n"
            "      offStripDraw(nx, (int)g_offStrip - 1);\n"
            "    else\n"
            "      cmpCellDraw(nx, 3, dir, lost, night, 0, g_stripY0);\n", "strip")
    t = sub(t, "void cmpDraw(int dir, bool lost, bool night) {\n",
            "// MINI: hud_font_px 가 정의(아래): 픽셀 다각형 블록 그리기, 아래 칸 크기 12 글자 블록\n"
            "bool pxGlyph(u16 buf, u16 &item, const unsigned char *p, s16 ox, s16 oy, int mode);\n"
            "const unsigned char *nnGlyph(char c, int size);\n"
            "// MINI: hud_offart — 글자 그림 하나를 그림 칸(120×72) 가운데에, 흰색(4). 글자마다 다각형 하나(v1.6.69: 예전 사각형 60~102개 →\n"
            "// 4~7개, 단속 화면 뒤 다시 그리는 시간 몇 초 → 1초 안). k == kArts 는 '없음'(아무것도 안 그림)\n"
            "void offArtDraw(u16 h, int k) {\n"
            "  if (k < 0 || k >= offart::kArts)\n"
            "    return;\n"
            "  const offart::Art &A = offart::kArt[k];\n"
            "  callHB(kSetFillColor, h, 4);\n"
            "  u16 idx = 1;\n"
            "  pxGlyph(h, idx, offart::kPoly + A.at, (s16)((120 - A.w) / 2 + g_boxDx), (s16)((72 - A.h) / 2 + g_boxDy), -1);\n"
            "}\n"
            + nn_adv_fn() +
            "// MINI: hud_offstrip — 아래 차선 칸(184 폭) 가운데 NOT NORMAL / BIG LOVE, 방위띠 글자와 같은 높이(g_stripY0 + 2), 흰 4.\n"
            "// 크기 12 픽셀 표 글자 하나 = 다각형 하나. 차선 칸 상한(10개·800 바이트)을 켜 둔다.\n"
            "void offStripDraw(u16 h, int k) {\n"
            "  if (k < 0 || k > 1)\n"
            "    return;\n"
            "  const char *txt = k == 0 ? \"NOT NORMAL\" : \"BIG LOVE\";\n"
            "  const s16 sz = 12, spc = 6;\n"
            "  int w = 0;\n"
            "  for (const char *c = txt; *c; c++)\n"
            "    w += offNnAdv(*c) ? (offNnAdv(*c) * sz + 45) / 90 : spc;\n"
            "  int x = (184 - w) / 2, oy = g_stripY0 + 2;\n"
            "  g_capH = h;  // 차선 칸 상한\n"
            "  g_capN = g_capBytes = 0;\n"
            "  g_capHit = false;\n"
            "  callHB(kSetFillColor, h, 4);\n"
            "  u16 idx = 1;\n"
            "  for (const char *c = txt; *c; c++) {\n"
            "    int adv = offNnAdv(*c);\n"
            "    if (!adv) {\n"
            "      x += spc;\n"
            "      continue;\n"
            "    }\n"
            "    if (const unsigned char *g = nnGlyph(*c, sz))\n"
            "      pxGlyph(h, idx, g, (s16)x, (s16)oy, -1);\n"
            "    x += (adv * sz + 45) / 90;\n"
            "  }\n"
            "  g_capH = 0;\n"
            "}\n"
            "void cmpDraw(int dir, bool lost, bool night) {\n", "offArtDraw")
    t = sub(t, "  bool lost;\n  cmpPick(lost);\n  bool night = g_night == 1;\n  if (g_cmpDir == g_cmpWant",
            "  if (g_offArtDirty) {  // MINI: hud_offart — 메뉴에서 바꾸면 그림 칸 다시\n"
            "    g_offArtDirty = false;\n"
            "    g_cmpDir = -1;\n"
            "  }\n"
            "  bool lost;\n  cmpPick(lost);\n  bool night = g_night == 1;\n  if (g_cmpDir == g_cmpWant", "offStep")
    open(p, "w", encoding="utf-8").write(t)
    print("hud_offart: hud.h 적용 (그림 %d개)" % ART_H.count("},  //"))


CPM_CODE = r'''
// MINI: hud_offart — "HUD effects > Picture without a route": 경로 없을 때 그림 칸(나침반 / MINI / MINI S / MINI JCW / 없음).
// 파일 hud_offart 0..4(4 = 없음: 단속 안내만, v1.6.69), HUD 가 5초 안에 다시 읽음(재시작 불필요). 아래 칸은 따로.
const unsigned kOffArtActs[5] = { 294, 295, 296, 297, 330 }, kOffArtModels[5] = { 298, 299, 300, 301, 332 };
const char *const kOffArtFile = "/var/opt/hmi/data/rw/carplaymenu/hud_offart";
const char *const kOffArtLabel[5] = { "Compass", "MINI", "MINI S", "MINI JCW", "None" };
int offArtLevel() {
  return (int)flagNum(kOffArtFile, 0, 0, 4);
}
bool setOffArt(int k) {
  char v[8];
  int n = snprintf(v, sizeof v, "%d", k);
  mkdir(kCfgDir, 0777);
  int fd = open(kOffArtFile, O_WRONLY | O_CREAT | O_TRUNC, 0666);
  if (fd >= 0) {
    long w = write(fd, v, (unsigned long)n);
    (void)w;
    close(fd);
  }
  for (int j = 0; j < 5; j++)
    g_app->updateModel(kOffArtModels[j], j == k);
  char b[120];
  snprintf(b, sizeof b, "CarPlayMenu: Picture without a route -> %s (applies within 5 s)", kOffArtLabel[k]);
  logLine(b);
  return true;
}
bool onOffArt0(void *, const bmw::Parcel &) {
  return setOffArt(0);
}
bool onOffArt1(void *, const bmw::Parcel &) {
  return setOffArt(1);
}
bool onOffArt2(void *, const bmw::Parcel &) {
  return setOffArt(2);
}
bool onOffArt3(void *, const bmw::Parcel &) {
  return setOffArt(3);
}
bool onOffArt4(void *, const bmw::Parcel &) {
  return setOffArt(4);
}
// MINI: hud_offstrip — "HUD effects > Below without a route": 아래 9/10 칸, 0 방위표 / 1 NOT NORMAL / 2 BIG LOVE / 3 없음 (파일 hud_offstrip)
const char *const kOffStripFile = "/var/opt/hmi/data/rw/carplaymenu/hud_offstrip";
const unsigned kOffStripActs[4] = { 314, 315, 326, 334 }, kOffStripModels[4] = { 316, 317, 327, 336 };  // v1.6.64 BIG LOVE 326/327, v1.6.69 없음 334/336
const char *const kOffStripLabel[4] = { "Heading band", "NOT NORMAL", "BIG LOVE", "None" };
int offStripLevel() {
  return (int)flagNum(kOffStripFile, 0, 0, 3);
}
bool setOffStrip(int k) {
  char v[8];
  int n = snprintf(v, sizeof v, "%d", k);
  mkdir(kCfgDir, 0777);
  int fd = open(kOffStripFile, O_WRONLY | O_CREAT | O_TRUNC, 0666);
  if (fd >= 0) {
    long w = write(fd, v, (unsigned long)n);
    (void)w;
    close(fd);
  }
  for (int j = 0; j < 4; j++)
    g_app->updateModel(kOffStripModels[j], j == k);
  char b[120];
  snprintf(b, sizeof b, "CarPlayMenu: Below without a route -> %s (applies within 5 s)", kOffStripLabel[k]);
  logLine(b);
  return true;
}
bool onOffStrip0(void *, const bmw::Parcel &) {
  return setOffStrip(0);
}
bool onOffStrip1(void *, const bmw::Parcel &) {
  return setOffStrip(1);
}
bool onOffStrip2(void *, const bmw::Parcel &) {
  return setOffStrip(2);
}
bool onOffStrip3(void *, const bmw::Parcel &) {
  return setOffStrip(3);
}
'''


def patch_cpm(p):
    t = open(p, encoding="utf-8").read()
    if "setOffArt(" in t:
        print("hud_offart: cpm.cpp 이미 적용됨")
        return
    t = sub(t, "bool onColWhite(void *, const bmw::Parcel &) {\n  return setColour(2);\n}\n",
            "bool onColWhite(void *, const bmw::Parcel &) {\n  return setColour(2);\n}\n" + CPM_CODE, "stubs")
    t = sub(t, "  static const Stub cols[3] = { onColOrange, onColGrey, onColWhite };\n",
            "  static const Stub offArts[5] = { onOffArt0, onOffArt1, onOffArt2, onOffArt3, onOffArt4 };  // MINI: hud_offart\n"
            "  for (int k = 0; k < 5; k++) {\n"
            "    bmw::ActionDelegate d;\n"
            "    d.object = self;\n"
            "    d.stub = offArts[k];\n"
            "    self->addHandler(kOffArtActs[k], d);\n"
            "  }\n"
            "  static const Stub offStrips[4] = { onOffStrip0, onOffStrip1, onOffStrip2, onOffStrip3 };  // MINI: hud_offstrip\n"
            "  for (int k = 0; k < 4; k++) {\n"
            "    bmw::ActionDelegate d;\n"
            "    d.object = self;\n"
            "    d.stub = offStrips[k];\n"
            "    self->addHandler(kOffStripActs[k], d);\n"
            "  }\n"
            "  static const Stub cols[3] = { onColOrange, onColGrey, onColWhite };\n", "handlers")
    t = sub(t, "  int cl = colourLevel();\n",
            "  int oa = offArtLevel();  // MINI: hud_offart\n"
            "  for (int k = 0; k < 5; k++)\n"
            "    self->updateModel(kOffArtModels[k], k == oa);\n"
            "  int os = offStripLevel();  // MINI: hud_offstrip\n"
            "  for (int k = 0; k < 4; k++)\n"
            "    self->updateModel(kOffStripModels[k], k == os);\n"
            "  int cl = colourLevel();\n", "onInit")
    open(p, "w", encoding="utf-8").write(t)
    print("hud_offart: cpm.cpp 적용")


def patch_xml(p):
    t = open(p, encoding="utf-8").read()
    if 'hmiAction id="290"' in t:
        print("hud_offart: CarPlayMenu.xml 이미 적용됨")
        return
    t = sub(t, '      <hmiAction id="92" target="93"/>\n',
            '      <hmiAction id="92" target="93"/>\n      <hmiAction id="290" target="291"/>\n      <hmiAction id="310" target="311"/>\n'
            + "".join('      <raAction id="%d"/>\n' % (294 + k) for k in range(4))
            + "".join('      <raAction id="%d"/>\n' % (314 + k) for k in range(2)) + '      <raAction id="326"/>\n'
            + '      <raAction id="330"/>\n      <raAction id="334"/>\n', "actions")
    t = sub(t, '      <textIdModel id="94" textId="21"><synonyms/></textIdModel>\n',
            '      <textIdModel id="94" textId="21"><synonyms/></textIdModel>\n'
            '      <textIdModel id="293" textId="48"><synonyms/></textIdModel>\n'
            + "".join('      <raBoolModel id="%d"/>\n      <textIdModel id="%d" textId="%d"><synonyms/></textIdModel>\n'
                      % (298 + k, 302 + k, 49 + k) for k in range(4))
            + '      <textIdModel id="313" textId="53"><synonyms/></textIdModel>\n'
            + "".join('      <raBoolModel id="%d"/>\n      <textIdModel id="%d" textId="%d"><synonyms/></textIdModel>\n'
                      % (316 + k, 318 + k, 54 + k) for k in range(2))
            + '      <raBoolModel id="327"/>\n      <textIdModel id="328" textId="57"><synonyms/></textIdModel>\n'
            + '      <raBoolModel id="332"/>\n      <textIdModel id="333" textId="58"><synonyms/></textIdModel>\n'
            + '      <raBoolModel id="336"/>\n      <textIdModel id="337" textId="58"><synonyms/></textIdModel>\n', "models")
    # "경로 없을 때 나침반" 줄 바로 다음에 하위 메뉴 버튼
    t = sub(t, '          <checkbox action="234" id="237" model="235" text="" textModel="236"/>\n',
            '          <checkbox action="234" id="237" model="235" text="" textModel="236"/>\n'
            '          <button action="290" id="292" model="293" text=""/>\n'
            '          <button action="310" id="312" model="313" text=""/>\n', "state 81")
    t = sub(t, '      <hmiState id="93" text="Effect colour" textModel="94">\n',
            '      <hmiState id="291" text="Picture without a route" textModel="293">\n        <components>\n'
            + "".join('          <radiobutton action="%d" id="%d" model="%d" text="" textModel="%d"/>\n'
                      % (294 + k, 306 + k, 298 + k, 302 + k) for k in range(4))
            + '          <radiobutton action="330" id="331" model="332" text="" textModel="333"/>\n'
            + '        </components>\n      </hmiState>\n'
            '      <hmiState id="311" text="Below without a route" textModel="313">\n        <components>\n'
            + "".join('          <radiobutton action="%d" id="%d" model="%d" text="" textModel="%d"/>\n'
                      % (314 + k, 320 + k, 316 + k, 318 + k) for k in range(2))
            + '          <radiobutton action="326" id="329" model="327" text="" textModel="328"/>\n'
            + '          <radiobutton action="334" id="335" model="336" text="" textModel="337"/>\n'
            + '        </components>\n      </hmiState>\n'
            '      <hmiState id="93" text="Effect colour" textModel="94">\n', "state 291")
    import xml.etree.ElementTree as ET
    ET.fromstring(t[t.index("<pluginApps"):])
    open(p, "w", encoding="utf-8").write(t)
    print("hud_offart: CarPlayMenu.xml 하위 메뉴 추가")


def patch_texts(p):
    t = open(p, encoding="utf-8").read()
    if "    48: " in t:
        print("hud_offart: texts.py 이미 적용됨")
        return
    t = sub(t, "    38: 'Compass (no route)',\n",
            "    38: 'Compass (no route)',\n    48: 'Picture without a route',\n"
            + "".join("    %d: %r,\n" % (49 + k, LABELS[k]) for k in range(4))
            + "    53: 'Below without a route',\n    54: 'Heading band',\n    55: 'NOT NORMAL',\n    57: 'BIG LOVE',\n    58: 'None (cameras only)',\n", "TEXTS")
    open(p, "w", encoding="utf-8").write(t)
    print("hud_offart: texts.py 문구 8개")


def patch_build(p):
    t = open(p, encoding="utf-8").read()
    if "keep_states = {20, 81, 93, 291, 311," in t:
        print("hud_offart: build.sh 이미 적용됨")
        return
    t = sub(t, "keep_states = {20, 81, 93, 121, 41, 44, 50}", "keep_states = {20, 81, 93, 291, 311, 121, 41, 44, 50}", "keep_states")
    open(p, "w", encoding="utf-8").write(t)
    print("hud_offart: build.sh HUD 전용 메뉴에 291, 311")


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_offart.py <upstream_root>")
    r = sys.argv[1]
    patch_hud(os.path.join(r, "src", "hud.h"))
    patch_cpm(os.path.join(r, "src", "cpm.cpp"))
    patch_xml(os.path.join(r, "plugin", "CarPlayMenu.xml"))
    patch_texts(os.path.join(r, "src", "texts.py"))
    patch_build(os.path.join(r, "build.sh"))


if __name__ == "__main__":
    main()
