#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
공공데이터(data.go.kr "전국무인교통단속카메라표준데이터") CSV -> cameras.bin (adas_db.h 포맷).
그리드 공간인덱스 포함. 헤더명은 관대하게 매칭(한글/영문), 인코딩 utf-8/cp949 자동.

사용:
  python3 build_camera_db.py --csv 무인단속카메라.csv --out cameras.bin [--cell 0.02]
  python3 build_camera_db.py --demo --out cameras.bin      # 테스트용 소형 DB(서울 인근 몇 개)

CSV 최소 필요: 위도/경도. 선택: 제한속도, 단속구분(종류), 단속구간위치구분(구간 시점/종점), 과속단속구간길이, 단속방향(bearing), 구간ID.
표준데이터 컬럼(data.go.kr 15028200): … 위도 경도 설치장소 단속구분 제한속도 단속구간위치구분 과속단속구간길이 …
"""
import struct, argparse, csv, io

MAGIC = 0x42444341  # 'ACDB'
# ADAS_CAM_* (adas_rec.h 와 동일)
NONE, FIXED, SIGNAL, BUSLANE, SEC_S, SEC_E, MOBILE, OTHER = range(8)
BRG_UNKNOWN = 65535


SKIP = -1
# 표준데이터(data.go.kr 15028200) 단속구분 숫자 코드: 1 과속, 2 신호, 1+2 과속+신호, 3 버스전용, 4 불법주정차, 99 기타.
# 실차(2026-12-10): 숫자 코드가 전부 OTHER 가 되고 주정차 카메라(1.1만 개)까지 들어갔다 → 코드대로 나누고 주정차·버스·기타는 뺀다.
CODE = {"1": FIXED, "2": SIGNAL, "1+2": FIXED, "2+1": FIXED, "3": BUSLANE, "4": SKIP, "99": SKIP}


def map_type(s):
    s = (s or "").strip()
    if not s:
        return FIXED
    k = "+".join(x.strip().lstrip("0") or "0" for x in s.split("+"))
    if k in CODE:
        return CODE[k]
    if "구간" in s and ("시작" in s or "시점" in s):
        return SEC_S
    if "구간" in s and ("끝" in s or "종료" in s or "종점" in s):
        return SEC_E
    if "구간" in s:
        return SEC_S
    if "버스" in s:
        return BUSLANE
    if "신호" in s:
        return SIGNAL
    if "이동" in s:
        return MOBILE
    if "과속" in s or "고정" in s:
        return FIXED
    return OTHER


def pick(row, *names):
    for n in names:
        for k in row:
            if k and n in k.replace(" ", ""):
                v = row[k]
                if v is not None and str(v).strip() != "":
                    return str(v).strip()
    return ""


def read_rows(path):
    raw = open(path, "rb").read()
    for enc in ("utf-8-sig", "cp949", "euc-kr", "utf-8"):
        try:
            text = raw.decode(enc)
            break
        except UnicodeDecodeError:
            continue
    else:
        text = raw.decode("utf-8", "replace")
    rd = csv.DictReader(io.StringIO(text))
    for row in rd:
        yield row


def parse(path):
    cams = []
    for row in read_rows(path):
        slat = pick(row, "위도", "latitude", "lat", "ycrdnt", "y좌표")
        slon = pick(row, "경도", "longitude", "lon", "lng", "xcrdnt", "x좌표")
        try:
            lat = float(slat); lon = float(slon)
        except ValueError:
            continue
        if not (-90 <= lat <= 90 and -180 <= lon <= 180):
            continue
        try:
            limit = int(float(pick(row, "제한속도", "limit", "speed") or 0))
        except ValueError:
            limit = 0
        typ = map_type(pick(row, "단속구분", "단속종류", "type", "violation"))
        pos = pick(row, "단속구간위치구분", "구간위치")       # 구간단속 시점/종점(표준데이터, "1"/"01" 시점, "2"/"02" 종점)
        pk = pos.strip().lstrip("0")
        if pos:
            if any(w in pos for w in ("시점", "시작", "진입")) or pk in ("1", "S", "s"):
                typ = SEC_S
            elif any(w in pos for w in ("종점", "종료", "끝", "진출")) or pk in ("2", "E", "e"):
                typ = SEC_E
        if typ in (SKIP, BUSLANE, OTHER):  # 주정차·버스전용·기타: HUD 에 띄우지 않음
            continue
        try:
            slen = float(pick(row, "과속단속구간길이", "구간길이") or 0)
        except ValueError:
            slen = 0.0
        if 0 < slen < 100:            # km 로 적힌 값(예: 4.5) → m
            slen *= 1000
        len10 = int(round(slen / 10)) if typ in (SEC_S, SEC_E) else 0
        # 단속 방향(도 단위)은 표준데이터에 없다. "방향"으로 찾으면 도로노선방향(1 상행/2 하행/3 양방향)이 걸려서 1~3도로 읽혀
        # 방향 필터가 거의 모든 카메라를 버렸다(2026-12-10) → 정확한 이름만, 도로노선방향은 제외.
        sbrg = ""
        for k in row:
            kk = (k or "").replace(" ", "")
            if kk in ("단속방향각", "단속방향(도)", "bearing", "heading", "Bearing", "Heading") and str(row[k] or "").strip():
                sbrg = str(row[k]).strip()
                break
        try:
            brg = int(float(sbrg)) % 360 if sbrg else BRG_UNKNOWN
        except ValueError:
            brg = BRG_UNKNOWN
        try:
            sec = int(float(pick(row, "구간id", "sectionid", "구간번호") or 0))
        except ValueError:
            sec = 0
        cams.append((lat, lon, max(0, min(255, limit)), typ, brg, sec & 0xFFFF, max(0, min(65535, len10))))
    return cams


def demo():
    # 서울 시청 인근 가상 카메라 (테스트용). base 에서 heading 0(북)으로 가는 상황 기준.
    base_lat, base_lon = 37.5665, 126.9780
    out = []
    for dlat, dlon, lim, typ, brg in [
        (0.008, 0.000, 60, FIXED, 0),        # 전방 북 ~890m, 북향단속 → 매치
        (0.020, 0.000, 80, SIGNAL, BRG_UNKNOWN),  # 전방 북, 방향미상 → 매치(방향필터 없음)
        (0.035, 0.000, 100, SEC_S, 0),       # 구간시작 (길이 0.015° ≈ 1670 m)
        (0.050, 0.000, 100, SEC_E, 0),       # 구간끝
        (-0.010, 0.000, 70, FIXED, 0),       # 후방 남 → 전방필터로 제외
        (0.000, 0.012, 50, FIXED, 90),       # 동쪽 → 전방필터로 제외
    ]:
        out.append((base_lat + dlat, base_lon + dlon, lim, typ, brg, 0, 167 if typ in (SEC_S, SEC_E) else 0))
    return out


def build(cams, cell_deg):
    if not cams:
        raise SystemExit("카메라 0개 — CSV 컬럼(위도/경도) 확인")
    cell_e5 = max(1, int(round(cell_deg * 1e5)))
    lat_e5 = [int(round(c[0] * 1e5)) for c in cams]
    lon_e5 = [int(round(c[1] * 1e5)) for c in cams]
    min_lat, min_lon = min(lat_e5), min(lon_e5)
    max_lat, max_lon = max(lat_e5), max(lon_e5)
    cols = (max_lon - min_lon) // cell_e5 + 1
    rows = (max_lat - min_lat) // cell_e5 + 1
    ncell = cols * rows

    def cell_of(i):
        c = (lon_e5[i] - min_lon) // cell_e5
        r = (lat_e5[i] - min_lat) // cell_e5
        return r * cols + c

    order = sorted(range(len(cams)), key=cell_of)
    counts = [0] * ncell
    for i in order:
        counts[cell_of(i)] += 1
    grid = [0] * (ncell + 1)
    for c in range(ncell):
        grid[c + 1] = grid[c] + counts[c]

    HDR = 64
    cam_off = HDR + (ncell + 1) * 4
    buf = bytearray()
    buf += struct.pack("<IIiiIIIIII", MAGIC, 1, len(cams), min_lat, min_lon,
                       cell_e5, cols, rows, HDR, cam_off)
    buf += b"\x00" * (HDR - len(buf))
    for g in grid:
        buf += struct.pack("<I", g)
    for i in order:
        lat, lon, lim, typ, brg, sec, len10 = cams[i]
        buf += struct.pack("<iiBBHHH", lat_e5[i], lon_e5[i], lim & 0xFF, typ & 0xFF,
                           brg & 0xFFFF, len10 & 0xFFFF, sec & 0xFFFF)
    return bytes(buf)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--csv")
    ap.add_argument("--out", required=True)
    ap.add_argument("--cell", type=float, default=0.02)
    ap.add_argument("--demo", action="store_true")
    a = ap.parse_args()
    cams = demo() if a.demo else parse(a.csv)
    data = build(cams, a.cell)
    open(a.out, "wb").write(data)
    print("cameras=%d  bytes=%d  -> %s" % (len(cams), len(data), a.out))


if __name__ == "__main__":
    main()
