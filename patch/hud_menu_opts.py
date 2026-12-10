#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
차 메뉴 "HUD 효과"에 hud_offnavi 스위치 4줄을 넣는다 (재부팅 없이 5초 안에 적용).

  경로 없을 때 동·도로·주행 시간   → 파일 hud_offnavi_off   (파일이 있으면 끔)
  경로 없을 때 나침반              → 파일 hud_compass_off
  곡이 바뀌면 제목 5초             → 파일 hud_song_off
  순정 카메라 경고 때 양보         → 파일 hud_cam_yield_off
  지연속도 줄이기(v1.6.47)         → 파일 hud_fast_off      (hud_fast)
  긴 글자 흘려 보기(v1.6.47)       → 파일 hud_scroll_off    (hud_scroll)

체크가 켜짐 = 기능 켜짐 = 파일 없음 (기본값이 켜짐이라 Option 에 inv 를 둔다).
hud.h offOptRead 가 5초마다 같은 폴더(/var/opt/hmi/data/rw/carplaymenu/)를 다시 읽는다.

빌드 전에 소스에 적용: src/cpm.cpp, plugin/CarPlayMenu.xml, src/texts.py
HUD 전용 메뉴(build.sh 가 state 81 을 그대로 남김)에도 들어간다.

기존 세 줄도 우리 화면에 맞게 바꾼다(hud_view_opts, 같은 5초 적용, id 그대로):
  진행 방향으로 채우기 → 현재 턴 방향 안내 (hud_turn_off)
  다음 턴 미리보기     → ETA 보기          (hud_eta_off: 다음 턴·도착시간·남은거리)
  큰 차선 화살표       → 차선 안내         (hud_lanes_off)
ids: action 230/234/238/242/250/254, model +1, textModel +2, checkbox +3. 텍스트 id 37~40, 42, 43(41 은 hud_usb).

사용법: python3 hud_menu_opts.py <upstream_root>
"""
import os
import sys

ROWS = [  # enum, file, action, label, text id, stub
    ("OPT_OFFNAVI", "hud_offnavi_off", 230, "Street and drive time (no route)", 37, "onOffNavi"),
    ("OPT_COMPASS", "hud_compass_off", 234, "Compass (no route)", 38, "onCompass"),
    ("OPT_SONG", "hud_song_off", 238, "Song title on change", 39, "onSong"),
    ("OPT_CAMYIELD", "hud_cam_yield_off", 242, "Yield to the car's camera warning", 40, "onCamYield"),
    ("OPT_FAST", "hud_fast_off", 250, "Reduce latency", 42, "onFast"),  # v1.6.47 hud_fast
    ("OPT_SCROLL", "hud_scroll_off", 254, "Scroll long text", 43, "onScroll"),  # v1.6.47 hud_scroll
]


def sub(text, old, new, what, count=1):
    n = text.count(old)
    if n != count:
        raise SystemExit("hud_menu_opts: %s: 기준 문자열 %d개 (기대 %d)" % (what, n, count))
    return text.replace(old, new)


# 기존 줄을 우리 화면에 맞게 (hud_view_opts): 파일·라벨만 바꾸고 action/model/text id 는 그대로
RETARGET = [  # 옛 g_options 줄, 새 줄, texts.py 옛 줄, 새 줄
    ('  { "hud_fill", 84, 85, "Fill toward the turn", false },', '  { "hud_turn_off", 84, 85, "Turn arrow", true, true },',
     "    19: 'Fill toward the turn',", "    19: 'Turn arrow',"),
    ('  { "hud_next", 151, 152, "Show the next turn", false },', '  { "hud_eta_off", 151, 152, "Arrival time and distance", true, true },',
     "    34: 'Show the next turn',", "    34: 'Arrival time and distance',"),
    ('  { "hud_lanes_large", 155, 156, "Large lane arrows", false },', '  { "hud_lanes_off", 155, 156, "Lane guidance", true, true },',
     "    35: 'Large lane arrows',", "    35: 'Lane guidance',"),
]


def patch_cpm(path):
    t = open(path, encoding="utf-8").read()
    if "OPT_OFFNAVI" in t:
        print("hud_menu_opts: cpm.cpp 이미 적용됨")
        return
    t = sub(t, "  const char *label;\n  bool on;\n};",
            "  const char *label;\n  bool on;\n  bool inv;  // hud_menu_opts: file present = off (on by default)\n};", "Option")
    t = sub(t, "  OPT_LANES,  // 1.5.4 (ghackt issue #44)\n  OPT_N",
            "  OPT_LANES,  // 1.5.4 (ghackt issue #44)\n" + "".join("  %s,  // hud_menu_opts\n" % r[0] for r in ROWS) + "  OPT_N",
            "enum")
    t = sub(t, '  { "hud_lanes_large", 155, 156, "Large lane arrows", false },  // hudshapes.h laneGeom, read when the HUD starts\n',
            '  { "hud_lanes_large", 155, 156, "Large lane arrows", false },  // hudshapes.h laneGeom, read when the HUD starts\n'
            + "".join('  { "%s", %d, %d, "%s", true, true },  // hud_offnavi offOptRead, every 5 s\n' % (r[1], r[2], r[2] + 1, r[3])
                      for r in ROWS), "g_options")
    for old, new, _, _ in RETARGET:
        t = sub(t, old, new, "retarget " + old.split('"')[1])
    t = sub(t, "    g_options[i].on = flagGet(p);\n", "    g_options[i].on = flagGet(p) != g_options[i].inv;\n", "loadOptions")
    t = sub(t, "  mkdir(kCfgDir, 0777);\n  flagSet(p, on);\n  g_app->updateModel(o.model, on);",
            "  mkdir(kCfgDir, 0777);\n  flagSet(p, on != o.inv);\n  g_app->updateModel(o.model, on);", "setOpt")
    t = sub(t, "  return i == OPT_HUD || i == OPT_FILL || i == OPT_BLINK || i == OPT_HUDDBG || i == OPT_NEXT || i == OPT_LANES ||\n",
            "  return i == OPT_HUD || i == OPT_FILL || i == OPT_BLINK || i == OPT_HUDDBG || i == OPT_NEXT || i == OPT_LANES ||\n"
            "         i == OPT_OFFNAVI || i == OPT_COMPASS || i == OPT_SONG || i == OPT_CAMYIELD || i == OPT_FAST || i == OPT_SCROLL ||\n",
            "inHudMenu")
    # 안전 모드 검사 앞: 파일만 바꾸면 HUD(HMI 안 또는 mm-ipod)가 5초 안에 본다
    t = sub(t, "  if (g_safe) {  // saved only: applied after Restart to apply, which leaves safe mode\n",
            "  if (g_options[i].inv) {  // hud_menu_opts: the HUD reads these files every 5 s (hud_offnavi offOptRead)\n"
            "    char b[160];\n"
            '    snprintf(b, sizeof b, "CarPlayMenu: %s -> %s (applies within 5 s)", g_options[i].label, on ? "ON" : "OFF");\n'
            "    logLine(b);\n"
            "    return true;\n"
            "  }\n"
            "  if (g_safe) {  // saved only: applied after Restart to apply, which leaves safe mode\n", "toggle")
    t = sub(t, "bool onLanes(void *, const bmw::Parcel &) {\n  return toggle(OPT_LANES);\n}\n",
            "bool onLanes(void *, const bmw::Parcel &) {\n  return toggle(OPT_LANES);\n}\n"
            + "".join("bool %s(void *, const bmw::Parcel &) {\n  return toggle(%s);\n}\n" % (r[5], r[0]) for r in ROWS), "stubs fn")
    t = sub(t, "onHud,        onFill, onBlink, onHudDbg, onNext, onLanes };",
            "onHud,        onFill, onBlink, onHudDbg, onNext, onLanes,\n                                     "
            + ", ".join(r[5] for r in ROWS) + " };", "stubs[]")
    open(path, "w", encoding="utf-8").write(t)
    print("hud_menu_opts: cpm.cpp %d줄 추가" % len(ROWS))


def patch_xml(path):
    t = open(path, encoding="utf-8").read()
    if 'raAction id="230"' in t:
        print("hud_menu_opts: CarPlayMenu.xml 이미 적용됨")
        return
    t = sub(t, '      <raAction id="155"/>\n    </actions>',
            '      <raAction id="155"/>\n' + "".join('      <raAction id="%d"/>\n' % r[2] for r in ROWS) + "    </actions>",
            "actions")
    t = sub(t, '      <textIdModel id="157" textId="35"><synonyms/></textIdModel>\n    </models>',
            '      <textIdModel id="157" textId="35"><synonyms/></textIdModel>\n'
            + "".join('      <raBoolModel id="%d"/>\n      <textIdModel id="%d" textId="%d"><synonyms/></textIdModel>\n'
                      % (r[2] + 1, r[2] + 2, r[4]) for r in ROWS) + "    </models>", "models")
    # 디버그 로그 줄 앞에
    t = sub(t, '          <checkbox action="108" id="111" model="109" text="" textModel="110"/>\n',
            "".join('          <checkbox action="%d" id="%d" model="%d" text="" textModel="%d"/>\n'
                    % (r[2], r[2] + 3, r[2] + 1, r[2] + 2) for r in ROWS)
            + '          <checkbox action="108" id="111" model="109" text="" textModel="110"/>\n', "state 81")
    open(path, "w", encoding="utf-8").write(t)
    print("hud_menu_opts: CarPlayMenu.xml 4줄 추가")


def patch_texts(path):
    t = open(path, encoding="utf-8").read()
    if "    37: " in t:
        print("hud_menu_opts: texts.py 이미 적용됨")
        return
    t = sub(t, "    35: 'Large lane arrows',\n    25: 'HUD debug log',\n",
            "    35: 'Large lane arrows',\n" + "".join("    %d: %r,\n" % (r[4], r[3]) for r in ROWS)
            + "    25: 'HUD debug log',\n", "TEXTS")
    for _, _, old, new in RETARGET:
        t = sub(t, old + "\n", new + "\n", "texts " + old.strip())
    open(path, "w", encoding="utf-8").write(t)
    print("hud_menu_opts: texts.py 문구 4개 추가")


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_menu_opts.py <upstream_root>")
    root = sys.argv[1]
    patch_cpm(os.path.join(root, "src", "cpm.cpp"))
    patch_xml(os.path.join(root, "plugin", "CarPlayMenu.xml"))
    patch_texts(os.path.join(root, "src", "texts.py"))


if __name__ == "__main__":
    main()
