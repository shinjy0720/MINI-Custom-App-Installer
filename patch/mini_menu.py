#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
업스트림 nbtevo-carplay-advanced payload 의 "Car and HUD type" 메뉴를
MINI 전용 3종으로 줄이고 라벨을 한국어로 바꾼다. 재컴파일 없음.

- XML(일반/HUD): 차량선택 라디오버튼을 아래 3개만, 이 순서로 남긴다.
    action 159 (hud_car=mini_hud)  → MINI 6WB 전자식 계기판 + HUD
    action 128 (hud_car=mini)      → MINI 6WB 전자식 계기판
    action 125 (hud_car=6wa)       → MINI 6WA 아날로그 계기판 + HUD
  나머지(124 auto, 126 6wb, 127 6wb_hud, 147 hud_only)는 제거.
  action/model/text id 는 건드리지 않으므로 libCarPlayMenu.so 핸들러가 그대로 동작한다.

- 텍스트(CarPlayMenu_ALL_Texts.zip): 모든 언어 파일에서 아래 id 의 문자열만 교체(폴백 대비 전 언어 적용).
    28 → MINI 6WA 아날로그 계기판 + HUD
    31 → MINI 6WB 전자식 계기판
    36 → MINI 6WB 전자식 계기판 + HUD

사용법: python3 mini_menu.py <plugin_dir>
"""
import io
import os
import re
import sys
import zipfile

# 유지할 차량선택 action 과 원하는 표시 순서
CAR_ACTIONS_ALL = {"124", "125", "126", "127", "128", "147", "159"}
KEEP_ORDER = ["159", "128", "125"]

# 텍스트 id → 새 라벨 (한국어)
LABELS = {
    "28": "MINI 6WA 아날로그 계기판 + HUD",
    "31": "MINI 6WB 전자식 계기판",
    "36": "MINI 6WB 전자식 계기판 + HUD",
}

RB_RE = re.compile(r'<radiobutton\s+action="(\d+)"[^>]*/>')


def patch_xml(path):
    with open(path, "r", encoding="utf-8") as f:
        text = f.read()

    lines = text.split("\n")
    # 차량선택 라디오버튼이 들어있는 연속 구간을 찾는다(해당 action 들만).
    idxs = [i for i, ln in enumerate(lines)
            if (m := RB_RE.search(ln)) and m.group(1) in CAR_ACTIONS_ALL]
    if not idxs:
        raise SystemExit(f"[{path}] 차량선택 라디오버튼을 찾지 못함")
    first, last = idxs[0], idxs[-1]
    if idxs != list(range(first, last + 1)):
        raise SystemExit(f"[{path}] 차량선택 라디오버튼이 연속이 아님: {idxs}")

    # action → 원본 줄(들여쓰기 포함) 매핑
    by_action = {}
    for i in idxs:
        a = RB_RE.search(lines[i]).group(1)
        by_action[a] = lines[i]
    for a in KEEP_ORDER:
        if a not in by_action:
            raise SystemExit(f"[{path}] 필요한 action {a} 없음")

    new_block = [by_action[a] for a in KEEP_ORDER]
    new_lines = lines[:first] + new_block + lines[last + 1:]
    out = "\n".join(new_lines)

    # XML 유효성(파싱) 확인
    import xml.etree.ElementTree as ET
    ET.fromstring(out)

    with open(path, "w", encoding="utf-8") as f:
        f.write(out)
    print(f"[{path}] 라디오버튼 {len(idxs)}개 → {len(KEEP_ORDER)}개 (순서 {','.join(KEEP_ORDER)})")


def patch_texts(zip_path):
    with zipfile.ZipFile(zip_path, "r") as z:
        names = z.namelist()
        data = {n: z.read(n) for n in names}

    changed = 0
    out = {}
    for n in names:
        body = data[n].decode("utf-8")
        new_lines = []
        for ln in body.split("\n"):
            m = re.match(r"^(\d+)=", ln)
            if m and m.group(1) in LABELS:
                new_lines.append(f"{m.group(1)}={LABELS[m.group(1)]}")
                changed += 1
            else:
                new_lines.append(ln)
        out[n] = "\n".join(new_lines)

    # 동일 파일명/순서로 다시 압축(고정 타임스탬프)
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as z:
        for n in names:
            zi = zipfile.ZipInfo(n, date_time=(2026, 11, 11, 0, 0, 0))
            z.writestr(zi, out[n].encode("utf-8"), zipfile.ZIP_DEFLATED)
    with open(zip_path, "wb") as f:
        f.write(buf.getvalue())
    assert open(zip_path, "rb").read(4) == b"PK\x03\x04", "zip 서명 오류"
    print(f"텍스트: {len(names)}개 언어 파일, {changed}개 라벨 교체")


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 mini_menu.py <plugin_dir>")
    pd = sys.argv[1]
    for xml in ("CarPlayMenu.xml", "CarPlayMenu-hud.xml"):
        p = os.path.join(pd, xml)
        if os.path.isfile(p):
            patch_xml(p)
        else:
            print(f"(건너뜀, 없음: {xml})")
    patch_texts(os.path.join(pd, "CarPlayMenu_ALL_Texts.zip"))
    print("메뉴 패치 완료 (MINI 3종).")


if __name__ == "__main__":
    main()
