#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
플러그인 메뉴를 한국어로. CarPlayMenu_ALL_Texts.zip 에 ko-KR.txt / ko.txt(한국어)를 추가한다.
한국어 헤드유닛이면 이 파일을 읽어 메뉴가 한글로 나온다(재컴파일 없음, 다른 언어 영향 없음).
차량선택 3종 라벨(28/31/36)은 MINI 메뉴 패치와 동일하게 맞춘다.

사용법: python3 ko_texts.py <plugin_dir>
"""
import io, sys, os, zipfile

# textId -> 한국어
KO = {
    100000: "한국어",
    1: "HUD 고급설정",
    2: "전체화면 CarPlay",
    3: "노브 기울임 사용",
    4: "터치패드 사용",
    5: "HUD에 CarPlay 길안내 표시",
    6: "적용하려면 재시작",
    7: "두 손가락 탭으로 뒤로",
    9: "iDrive 조작",
    10: "터치패드",
    11: "터치패드 탭을 클릭으로",
    12: "터치패드 감도",
    13: "낮음",
    14: "보통",
    15: "높음",
    16: "회전을 확대/축소로",
    18: "HUD 효과",
    19: "현재 턴 방향 안내",
    20: "턴 근처에서 깜빡임",
    21: "효과 색상",
    22: "주황",
    23: "회색",
    24: "흰색",
    25: "HUD 디버그 로그",
    26: "차량 및 HUD 종류",
    27: "자동",
    28: "MINI 6WA 아날로그 계기판 + HUD",
    29: "BMW 6WB 계기판",
    30: "BMW 6WB 계기판 + HUD",
    31: "MINI 6WB 전자식 계기판",
    33: "BMW 6WB, HUD 전용",
    34: "ETA 보기",
    35: "차선 안내",
    36: "MINI 6WB 전자식 계기판 + HUD",
    37: "경로 없을 때 동·도로·주행 시간",
    38: "경로 없을 때 그림·방위띠",
    48: "경로 없음 — 그림",
    49: "나침반",
    50: "MINI",
    51: "MINI S",
    52: "MINI JCW",
    53: "경로 없음 — 아래 칸",
    54: "방위표",
    55: "NOT NORMAL",
    56: "과속 때 화살표 주황",
    57: "BIG LOVE",
    58: "없음 (단속 안내만)",
    39: "곡이 바뀌면 제목 5초",
    40: "순정 카메라 경고 때 양보",
    41: "USB에서 업데이트",
    42: "지연속도 줄이기",
    43: "긴 글자 흘려 보기",
    44: "로그 USB에 옮기기",
    45: "차선·다음 턴 칸 (화살표 아래)",
    46: "거리 바",
    47: "단속 카메라 (과속·구간)",
}

def body():
    ids = [100000] + sorted(i for i in KO if i != 100000)
    return "\n".join("%d=%s" % (i, KO[i]) for i in ids) + "\n"

def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 ko_texts.py <plugin_dir>")
    zip_path = os.path.join(sys.argv[1], "CarPlayMenu_ALL_Texts.zip")
    with zipfile.ZipFile(zip_path, "r") as z:
        names = z.namelist()
        data = {n: z.read(n) for n in names}
    ko = body().encode("utf-8")
    add = ["ko-KR.txt", "ko.txt"]
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as z:
        for n in names:
            # 이미 ko 파일이 있으면(업스트림이 넣었거나 두 번 실행) 우리 문구로 바꾼다 — 예전에는 옛 내용이 그대로 남았음
            z.writestr(zipfile.ZipInfo(n, (2026, 11, 11, 0, 0, 0)), ko if n in add else data[n], zipfile.ZIP_DEFLATED)
        for n in add:
            if n not in names:
                z.writestr(zipfile.ZipInfo(n, (2026, 11, 11, 0, 0, 0)), ko, zipfile.ZIP_DEFLATED)
    with open(zip_path, "wb") as f:
        f.write(buf.getvalue())
    assert open(zip_path, "rb").read(4) == b"PK\x03\x04"
    print("한국어 텍스트 추가: ko-KR.txt, ko.txt (%d개 문구)" % len(KO))

if __name__ == "__main__":
    main()
