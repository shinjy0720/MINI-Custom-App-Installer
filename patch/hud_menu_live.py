#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
차 메뉴(CarPlay HUD 고급설정 / AA HUD 고급설정)에 실험 칸 스위치 3줄을 넣는다 — 앱 없이 iDrive 에서 켜고 끄기.

  차선·다음 턴 칸(9/10)          → 파일 hud_lanes_strip  (있으면 켬, 값 "1") — 9/10 은 차선, 차선 없으면 다음 턴만
  거리 바                         → 파일 hud_bar
  단속 카메라(과속·구간)          → 파일 hud_adas
남은 거리·도착 시간은 도로명 줄에 나오며 메뉴의 기존 'ETA 보기'(hud_eta_off)가 켜고 끈다(차선 칸 정보 줄 hud_strip_info 는 쓰지 않음).

체크 = 파일 있음 = 켬(hud_menu_opts 의 반대 줄들과 달리 inv 아님). 렌더러가 다시 읽는다: hud_lanes_strip·hud_bar 는
2초마다(readLiveSwitches), hud_adas 는 그림마다 — 그래서 재시작 없이 바로(live). 릴리스 설치 기본값(carplaymenu-defaults,
AA 는 aahud-defaults)이 켜 두는 것과 같은 스위치다.

hud_menu_opts.py 다음에 적용(그 Option.inv 를 쓴다): src/cpm.cpp, plugin/CarPlayMenu.xml, src/texts.py.
HUD 전용 메뉴(build.sh)와 AA HUD 고급설정 메뉴(tools/nbt-aahud/build-aa-variant.sh)도 이 XML 에서 나오므로 함께 들어간다.
ids: action 270/274/278, model +1, textModel +2, checkbox +3 (261 까지 사용 중). 텍스트 id 45~47.
+ v1.6.62 과속 때 화살표 주황 → 파일 hud_arrow_warn_off (inv: 체크 = 파일 없음 = 켬), action 322, 텍스트 56.

사용법: python3 hud_menu_live.py <upstream_root>
"""
import os
import sys

ROWS = [  # enum, file, action, label, text id, stub
    ("OPT_STRIP", "hud_lanes_strip", 270, "Lanes or next turn below the arrow", 45, "onStrip"),
    ("OPT_BAR", "hud_bar", 274, "Distance bar", 46, "onBar"),
    ("OPT_ADAS", "hud_adas", 278, "Speed cameras", 47, "onAdas"),
    # v1.6.62 hud_arrow_warn: 기본 켬 → 파일 있음 = 끔(inv). hud.h 가 단속 중 5초마다 다시 읽음(live)
    ("OPT_ARROWWARN", "hud_arrow_warn_off", 322, "Orange turn arrow when speeding", 56, "onArrowWarn", True),
]


def sub(text, old, new, what, count=1):
    n = text.count(old)
    if n != count:
        raise SystemExit("hud_menu_live: %s: 기준 문자열 %d개 (기대 %d)" % (what, n, count))
    return text.replace(old, new)


def patch_cpm(path):
    t = open(path, encoding="utf-8").read()
    if "OPT_STRIP," in t:
        print("hud_menu_live: cpm.cpp 이미 적용됨")
        return
    t = sub(t, "  bool inv;  // hud_menu_opts: file present = off (on by default)\n};",
            "  bool inv;  // hud_menu_opts: file present = off (on by default)\n"
            "  bool live;  // hud_menu_live: the HUD reads the file again by itself (no restart)\n};", "Option")
    t = sub(t, "  OPT_SCROLL,  // hud_menu_opts\n  OPT_N",
            "  OPT_SCROLL,  // hud_menu_opts\n" + "".join("  %s,  // hud_menu_live\n" % r[0] for r in ROWS) + "  OPT_N", "enum")
    t = sub(t, '  { "hud_scroll_off", 254, 255, "Scroll long text", true, true },  // hud_offnavi offOptRead, every 5 s\n',
            '  { "hud_scroll_off", 254, 255, "Scroll long text", true, true },  // hud_offnavi offOptRead, every 5 s\n'
            + "".join('  { "%s", %d, %d, "%s", %s, %s, true },  // hud_menu_live: read again by the HUD\n'
                      % (r[1], r[2], r[2] + 1, r[3], "true" if r[6:] else "false", "true" if r[6:] else "false") for r in ROWS), "g_options")
    t = sub(t, "         i == OPT_OFFNAVI || i == OPT_COMPASS || i == OPT_SONG || i == OPT_CAMYIELD || i == OPT_FAST || i == OPT_SCROLL ||\n",
            "         i == OPT_OFFNAVI || i == OPT_COMPASS || i == OPT_SONG || i == OPT_CAMYIELD || i == OPT_FAST || i == OPT_SCROLL ||\n"
            "         i == OPT_STRIP || i == OPT_BAR || i == OPT_ADAS || i == OPT_ARROWWARN ||\n", "inHudMenu")
    t = sub(t, "  if (g_options[i].inv) {  // hud_menu_opts: the HUD reads these files every 5 s (hud_offnavi offOptRead)\n",
            "  if (g_options[i].inv || g_options[i].live) {  // hud_menu_opts / hud_menu_live: the HUD reads these files again by itself\n",
            "toggle")
    t = sub(t, "bool onScroll(void *, const bmw::Parcel &) {\n  return toggle(OPT_SCROLL);\n}\n",
            "bool onScroll(void *, const bmw::Parcel &) {\n  return toggle(OPT_SCROLL);\n}\n"
            + "".join("bool %s(void *, const bmw::Parcel &) {\n  return toggle(%s);\n}\n" % (r[5], r[0]) for r in ROWS), "stubs fn")
    t = sub(t, "onOffNavi, onCompass, onSong, onCamYield, onFast, onScroll };",
            "onOffNavi, onCompass, onSong, onCamYield, onFast, onScroll,\n                                     "
            + ", ".join(r[5] for r in ROWS) + " };", "stubs[]")
    open(path, "w", encoding="utf-8").write(t)
    print("hud_menu_live: cpm.cpp %d줄 추가" % len(ROWS))


def patch_xml(path):
    t = open(path, encoding="utf-8").read()
    if 'raAction id="270"' in t:
        print("hud_menu_live: CarPlayMenu.xml 이미 적용됨")
        return
    t = sub(t, '      <raAction id="254"/>\n',
            '      <raAction id="254"/>\n' + "".join('      <raAction id="%d"/>\n' % r[2] for r in ROWS), "actions")
    t = sub(t, '      <textIdModel id="256" textId="43"><synonyms/></textIdModel>\n',
            '      <textIdModel id="256" textId="43"><synonyms/></textIdModel>\n'
            + "".join('      <raBoolModel id="%d"/>\n      <textIdModel id="%d" textId="%d"><synonyms/></textIdModel>\n'
                      % (r[2] + 1, r[2] + 2, r[4]) for r in ROWS), "models")
    t = sub(t, '          <checkbox action="254" id="257" model="255" text="" textModel="256"/>\n',
            '          <checkbox action="254" id="257" model="255" text="" textModel="256"/>\n'
            + "".join('          <checkbox action="%d" id="%d" model="%d" text="" textModel="%d"/>\n'
                      % (r[2], r[2] + 3, r[2] + 1, r[2] + 2) for r in ROWS), "checkboxes")
    import xml.etree.ElementTree as ET
    ET.fromstring(t)
    open(path, "w", encoding="utf-8").write(t)
    print("hud_menu_live: CarPlayMenu.xml %d줄 추가" % len(ROWS))


def patch_texts(path):
    t = open(path, encoding="utf-8").read()
    if "    45: " in t:
        print("hud_menu_live: texts.py 이미 적용됨")
        return
    t = sub(t, "    43: 'Scroll long text',\n",
            "    43: 'Scroll long text',\n" + "".join("    %d: %r,\n" % (r[4], r[3]) for r in ROWS), "TEXTS")
    open(path, "w", encoding="utf-8").write(t)
    print("hud_menu_live: texts.py 문구 %d개 추가" % len(ROWS))


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_menu_live.py <upstream_root>")
    root = sys.argv[1]
    patch_cpm(os.path.join(root, "src", "cpm.cpp"))
    patch_xml(os.path.join(root, "plugin", "CarPlayMenu.xml"))
    patch_texts(os.path.join(root, "src", "texts.py"))


if __name__ == "__main__":
    main()
