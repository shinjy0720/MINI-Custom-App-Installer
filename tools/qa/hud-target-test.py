#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
hud-target-test.py — 목표 레이아웃 렌더러 변경(hud_target, hud_adas)의 호스트 시험.

패치를 모두 적용한 업스트림 소스 트리(src/hud.h)를 PC용으로 컴파일한다. 업스트림 tests/test_hud_issue46.py 의 가짜 클러스터
하네스를 그대로 가져와(DSI 스트림만 흉내) AddPolygon/SetText 를 기록하고 다음을 확인한다.

  1. ADAS 아이템: 캔버스 4줄 + 제한속도 + 카메라 + 구간단속을 켜도 잘리는 폴리곤이 없다(예전 200..254 한도),
     190..199(split/구분선 예약)와 255 이상을 쓰지 않고, 한 그림 안에서 아이템 번호가 겹치지 않는다.
  2. hud_glyph_lite: 같은 그림의 폴리곤 수가 줄어든다.
  3. 다시 그리기: 길안내가 그대로여도 ADAS 값(제한속도)이 바뀌면 그림을 다시 그리고, 안 바뀌면 다시 그리지 않는다.
  4. hud_oem_dist_off: 캔버스 거리가 켜져 있으면 BMW 고정 거리 글자를 빈 글자로 보낸다.
  5. hud_adas_cam_follow / hud_adas_cam_bar: 카메라 아이콘이 hud_box_nudge 만큼 움직이고 막대가 하나 더 그려진다.
  6. hud_lanes_free: 차선이 있어도 화살표가 줄지 않는다(그림 전체 높이 비교).
  7. hud_lanes_strip: 차선이 그림 칸이 아니라 차선 칸(9/10, 184x17)에 그려지고, y 73..89(그림 칸 아래로 이어지는 좌표, hud_strip_y 0 이면
     예전 칸 자기 좌표)이며, 쌍을 번갈아 쓴다.
     차선이 없으면 hud_strip_info 가 있을 때만 같은 칸에 정보 줄(다음 턴·도착시간·남은거리).
  9. hud_adas_gpssec: 구간단속을 GPS + 공공데이터(시점/종점·길이)만으로 진입·종료.
  13. hud_offnavi: 순정 GPS(c17)로 카메라 경고, GPS 안 잡힘·끊김이면 안 씀, 경로 없을 때 동·도로·주행 시간·나침반, 카메라 양보.
  12. hud_art: MINI 박스에서 PirouetteFlip 의 72 px 턴 그림·차선 칸 그림(끄기·다른 박스·그림 칸 차선이면 예전 그림).
  10. hud_live_switches: hud_bar / hud_lanes_strip 를 재시작 없이 켜고 끈다(끄고 다시 켜면 막대 보이기부터).
  11. hud_oem_text: 거리 글자 반올림(1km 부터 x.y km).
  8. hud_bar: 순정처럼 남은 m(최대 500, u32, 끝 바이트 2 — 순정 00 과 구별)를 보낸다(500m 밖이면 안 보냄). hud_adas_oem: 구간단속/카메라 값이 있으면 화살표 대신
     그 표시를 그리고 2번 칸 글자가 바뀐다.

사용법: python3 tools/qa/hud-target-test.py <패치된 업스트림 루트(build.sh 있는 곳)>
        (로컬: /home/claude/deps/hudbuild.sh 가 /tmp/hudw/... 에 만든다. CI: build-hud-release.yml 의 $ROOT)
"""
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]


def harness(root: Path) -> str:
    src = (root / 'tests' / 'test_hud_issue46.py').read_text(encoding='utf-8')
    h = re.search(r"HARNESS = r'''(.*?)'''", src, re.S).group(1)
    # AddPolygon / SetText 기록(payload 는 send() 요청의 36바이트 헤더 뒤: [핸들 be16][아이템 be16][종류][점 수][x,y be16]...)
    h = h.replace("  if (fkt == kAddPolygon) t_adds++;",
                  "  if (fkt == kAddPolygon) { t_adds++; unsigned idx = p[38] << 8 | p[39], k = p[41];\n"
                  "    int miny = 9999, maxy = -9999, minx = 9999, maxx = -9999;\n"
                  "    for (unsigned i = 0; i < k && 42 + 4 * i + 3 < n; i++) { int x = (short)(p[42 + 4 * i] << 8 | p[43 + 4 * i]), y = (short)(p[44 + 4 * i] << 8 | p[45 + 4 * i]);\n"
                  "      if (x < minx) minx = x; if (x > maxx) maxx = x; if (y < miny) miny = y; if (y > maxy) maxy = y; }\n"
                  "    printf(\"POLY %u %d %d %d %d %u\\n\", idx, minx, miny, maxx, maxy, (unsigned)(p[36] << 8 | p[37]));\n"
                  "    printf(\"PTS %u %u\", (unsigned)(p[36] << 8 | p[37]), idx); for (unsigned i = 0; i < k && 42 + 4 * i + 3 < n; i++) printf(\" %d,%d\", (short)(p[42 + 4 * i] << 8 | p[43 + 4 * i]), (short)(p[44 + 4 * i] << 8 | p[45 + 4 * i])); printf(\"\\n\"); }")
    h = h.replace("  if (fkt == 0x210) g_texts++;",
                  "  if (fkt == 0x210) { g_texts++; unsigned hh = p[36] << 8 | p[37]; printf(\"TEXT %u %u\\n\", hh, n > 38 ? n - 38 : 0); }\n"
                  "  if (fkt == 0x227 && n >= 43) printf(\"POT %u %u %u\\n\", (unsigned)(p[36] << 8 | p[37]), (unsigned)(p[40] << 8 | p[41]), (unsigned)p[42]);\n"
                  "  if (fkt == 0x20e && n >= 40) printf(\"SW %u %u\\n\", (unsigned)(p[36] << 8 | p[37]), (unsigned)(p[38] << 8 | p[39]));\n"
                  "  if (fkt == 0x220 && n >= 38) printf(\"RA %u\\n\", (unsigned)(p[36] << 8 | p[37]));\n"
                  "  if (fkt == 0x204 && n >= 39) printf(\"VIS %u %u\\n\", (unsigned)(p[36] << 8 | p[37]), (unsigned)p[38]);\n"
                  "  if (fkt == 0x21b && n >= 39) printf(\"COL %u %u\\n\", (unsigned)(p[36] << 8 | p[37]), (unsigned)p[38]);\n"
                  "  if (fkt == 0x229 && n >= 54) printf(\"RANGE %u %u %u\\n\", (unsigned)(p[36] << 8 | p[37]), (unsigned)(p[46] << 8 | p[47]), (unsigned)p[52]);\n"
                  "  if (fkt == 0x210 && n > 39) { char t[80]; unsigned k = 0; for (unsigned i = 39; i + 1 < n && k < 79 && (p[i] || p[i + 1]); i += 2) t[k++] = (!p[i] && p[i + 1] < 0x80) ? (char)p[i + 1] : '?';\n"
                  "    t[k] = 0; printf(\"STR %u %s\\n\", (unsigned)(p[36] << 8 | p[37]), t); }")
    h = h.replace("Guide guide(unsigned type", "char g_dsOv[32], t_nexts[32];\n"
                  "char t_songT[128], t_songA[128]; unsigned t_songSeq;\n"
                  "int t_song(char *t, char *a, unsigned cap, unsigned *seq) { snprintf(t, cap, \"%s\", t_songT); snprintf(a, cap, \"%s\", t_songA); *seq = t_songSeq; return t_songSeq != 0; }\n"
                  "Guide guide(unsigned type", 1)
    # 명령 추가: 스위치 다시 읽기, 캔버스 문자열이 있는 round
    h = h.replace('    else if (!strcmp(cmd, "pacing")) g_pacing = a;',
                  '    else if (!strcmp(cmd, "minibox")) g_boxMode = kBoxMini;\n'
                  '    else if (!strcmp(cmd, "blinkon")) g_blinkOn = true;\n'
                  '    else if (!strcmp(cmd, "offstep")) offStep(0);\n'
                  '    else if (!strcmp(cmd, "offadas")) { if (offAdasWanted()) offAdasRound(0); else offStep(0); }\n'
                  '    else if (!strcmp(cmd, "offloop")) { if (offAdasWanted()) { if (g_offShown) offHide(); g_offAdas = true; offAdasRound(0); }\n'
                  '      else { if (g_offAdas) { offAdasEnd(); g_offAdas = false; g_offRedo = g_offSoft = true; } offStep(0); } printf("ENDLOOP\\n"); }\n'
                  '    else if (!strcmp(cmd, "mark")) printf("MARK\\n");\n'
                  '    else if (!strcmp(cmd, "offopt")) offOptRead();\n'
                  '    else if (!strcmp(cmd, "song")) { g_song = t_song; t_songT[0] = t_songA[0] = 0; sscanf(line, "%*s %u %127[^|]|%127[^\\n]", &t_songSeq, t_songT, t_songA); }\n'
                  '    else if (!strcmp(cmd, "songstep")) { offOptRead(); const char *s = songStep(); printf("SONG %s\\n", s ? s : "-"); }\n'
                  '    else if (!strcmp(cmd, "viewopt")) viewOptRead();\n'
                  '    else if (!strcmp(cmd, "car6wa")) { g_car = kCar6wa; printf("CARMINI %d\\n", carMini() ? 1 : 0); g_car = kCarAuto; }\n'
                  '    else if (!strcmp(cmd, "cover")) { printf("COVER %d\\n", g_coverMs ? 1 : 0); g_coverMs = 0; }\n'
                  '    else if (!strcmp(cmd, "compose")) { Guide g = guide(2, 1, 0, b, 1, "Main"); g.dist = a; strcpy(g.etaS, "16:32"); strcpy(g.remS, "4.3km");\n'
                  '      strcpy(g.nStr, "1.4km"); g.hasNext = true; g.nType = 1; composeStreet(g); char o[200]; unsigned k = 0;\n'
                  '      for (const char *q = g.road; *q && k < 199; q++) o[k++] = (unsigned char)*q < 0x80 ? *q : \'?\'; o[k] = 0; printf("ROAD %s\\n", o); }\n'
                  '    else if (!strcmp(cmd, "camheld")) printf("CAM %d\\n", camHeld() ? 1 : 0);\n'
                  '    else if (!strcmp(cmd, "msg")) { unsigned fb, in, sr, ds, fk, opx; char hx[700] = ""; sscanf(line, "%*s %x %x %x %x %x %x %699s", &fb, &in, &sr, &ds, &fk, &opx, hx);\n'
                  '      static unsigned char m[400]; memset(m, 0, sizeof m); m[4] = 2; m[12] = (unsigned char)ds; m[13] = (unsigned char)(ds >> 8); m[14] = (unsigned char)sr; m[15] = (unsigned char)(sr >> 8);\n'
                  '      m[16] = (unsigned char)fb; m[17] = (unsigned char)in; m[18] = (unsigned char)fk; m[19] = (unsigned char)(fk >> 8); m[20] = (unsigned char)opx;\n'
                  '      unsigned n = 0; for (unsigned i = 0; hx[2 * i] && hx[2 * i + 1] && n < 300; i++) { unsigned v; sscanf(hx + 2 * i, "%2x", &v); m[32 + n++] = (unsigned char)v; }\n'
                  '      m[28] = (unsigned char)n; static char is[0x50]; memset(is, 0, sizeof is); *(unsigned *)(is + 0x48) = kInfoMessage; *(unsigned *)(is + 0x08) = 32 + n;\n'
                  '      *(const unsigned char **)(is + 0x10) = m; onData(0, is); }\n'
                  '    else if (!strcmp(cmd, "reread")) { reReadCanvas(); readStreetSwitches(); printf("HDIST %u\\n", (unsigned)hDist); }\n'
                  '    else if (!strcmp(cmd, "sw")) { char nm[64] = "", v[64] = "", path[200]; sscanf(line, "%*s %63s %63[^\\n]", nm, v);\n'
                  '      snprintf(path, sizeof path, HUD_SWITCHES "%s", nm); FILE *f = fopen(path, "w"); if (f) { fprintf(f, "%s\\n", v); fclose(f); } }\n'
                  '    else if (!strcmp(cmd, "unsw")) { char nm[64] = "", path[200]; sscanf(line, "%*s %63s", nm); snprintf(path, sizeof path, HUD_SWITCHES "%s", nm); remove(path); }\n'
                  '    else if (!strcmp(cmd, "dists")) { g_dsOv[0] = 0; sscanf(line, "%*s %31[^\\n]", g_dsOv); }\n'
                  '    else if (!strcmp(cmd, "nexts")) { t_nexts[0] = 0; sscanf(line, "%*s %31[^\\n]", t_nexts); }\n'
                  '    else if (!strcmp(cmd, "pacing")) g_pacing = a;')
    h = h.replace('      Guide g = guide(a, b, 0, c, d, road[0] ? road : "Main");\n      if (e) g.dist = e;',
                  '      Guide g = guide(a, b, 0, c, d, road[0] ? road : "Main");\n      if (e) g.dist = e;\n'
                  '      strcpy(g.etaS, "16:32"); strcpy(g.remS, "4.3km"); strcpy(g.nStr, t_nexts[0] ? t_nexts : "1.4km"); g.hasNext = true; g.nType = 1;\n'
                  '      strcpy(g.nRoad, "Gangnam-daero");\n'
                  '      if (g_dsOv[0]) strcpy(g.distS, g_dsOv);\n'
                  '      printf("BEGIN\\n");')
    return h


class Rig:
    def __init__(self, root: Path):
        self.tmp = tempfile.TemporaryDirectory(prefix='hud-target-')
        self.dir = Path(self.tmp.name)
        (self.dir / 'h.cpp').write_text(harness(root), encoding='utf-8')
        self.exe = self.dir / 'h'
        subprocess.run(['clang++', '-std=c++11', '-w', '-DHUD_FAKE_CLOCK', '-DHUD_SWITCHES="%s/sw/"' % self.dir,
                        '-DHUD_PPS="%s/rg"' % self.dir, '-I', str(root), '-I', str(root / 'src'), '-o', str(self.exe),
                        str(self.dir / 'h.cpp')], check=True)

    def switches(self, sw: dict):
        d = self.dir / 'sw'
        if d.exists():
            shutil.rmtree(d)
        d.mkdir()
        for k, v in sw.items():
            (d / k).write_text(v + '\n')
        subprocess.run([sys.executable, '-I', str(REPO / 'tools' / 'adas' / 'build_camera_db.py'), '--demo',
                        '--out', str(d / 'cameras.bin')], check=True, capture_output=True)

    def run(self, *cmds):
        r = subprocess.run([str(self.exe)], input='\n'.join(cmds) + '\n', capture_output=True, text=True, timeout=60)
        if r.returncode:
            raise SystemExit('harness failed: ' + r.stderr)
        return r.stdout.splitlines()


def rounds(out):
    """round 별 (polys[(idx,minx,miny,maxx,maxy)], texts[(handle,len)])"""
    res, cur = [], None
    for l in out:
        if l == 'BEGIN':
            cur = {'polys': [], 'texts': []}
            res.append(cur)
        elif cur is not None and l.startswith('POLY '):
            cur['polys'].append(tuple(int(x) for x in l.split()[1:]))
        elif cur is not None and l.startswith('TEXT '):
            cur['texts'].append(tuple(int(x) for x in l.split()[1:]))
        elif cur is not None and l.startswith('POT '):
            cur.setdefault('pots', []).append(tuple(int(x) for x in l.split()[1:]))
    return res


BASE = {
    'hud_canvas': '1', 'hud_canvas_dist': '110 104 15', 'hud_canvas_eta': '6 6 14', 'hud_canvas_rem': '6 24 14',
    'hud_canvas_next': '6 106 14',
    'hud_adas': '1', 'hud_adas_gps': '3756650 12697800 0 90', 'hud_adas_sli': '60 0', 'hud_adas_section': '1 88 1200 80',
    'hud_adas_limit': '172 110 34', 'hud_adas_cam': '94 132 14', 'hud_adas_sec': '158 72 13',
}
ROUND = ['mode 0', 'reread', 'round 2 1 0 0']        # type 2(우회전), index 1, 차선 0
FAIL = []


def check(name, ok, detail=''):
    print(('PASS ' if ok else 'FAIL ') + name + (('  — ' + detail) if detail else ''))
    if not ok:
        FAIL.append(name)


def tangled(pts):
    """꼭짓점이 하나라도 겹치거나(키홀 포함, v1.6.63) 이웃 아닌 변끼리 엇갈리면 True — MINI 계기판은 그런 다각형을 안 그림."""
    n = len(pts)
    from collections import Counter
    if n < 3 or max(Counter(pts).values()) > 1:  # v1.6.63: 겹친 꼭짓점 자체가 안 됨(키홀 포함)
        return True
    def o(p, q, r):
        v = (q[0] - p[0]) * (r[1] - p[1]) - (q[1] - p[1]) * (r[0] - p[0])
        return (v > 0) - (v < 0)
    segs = [(pts[k], pts[(k + 1) % n]) for k in range(n)]
    for i in range(n):
        for j in range(i + 2, n):
            if i == 0 and j == n - 1:
                continue
            a, b = segs[i]; c, d = segs[j]
            if a in (c, d) or b in (c, d):
                continue
            if o(a, b, c) * o(a, b, d) < 0 and o(c, d, a) * o(c, d, b) < 0:
                return True
    return False


def strip_pts(out):
    r = []
    for l in out:
        if l.startswith('PTS '):
            f = l.split()
            if f[1] in ('9', '10'):
                r.append([tuple(int(v) for v in x.split(',')) for x in f[3:]])
    return r


def main():
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    root = Path(sys.argv[1])
    rig = Rig(root)

    # 1. 아이템 배정(목표 배치 = hud_glyph_lite 켬)
    LITE = dict(BASE, hud_glyph_lite='1')
    rig.switches(LITE)
    r = rounds(rig.run(*ROUND))[0]
    idx = [p[0] for p in r['polys']]
    check('아이템 255 미만', all(i < 255 for i in idx), str(max(idx)))
    check('아이템 번호 중복 없음', len(idx) == len(set(idx)), f'{len(idx)}개')
    check('190..199 안 씀(구분선 없음)', not any(190 <= i < 200 for i in idx))
    full = len(r['polys'])

    def adas_split(sw):
        n = lambda d: len(rounds(rig.run(*ROUND))[0]['polys']) if rig.switches(d) is None else 0
        return (n(sw) - n({k: v for k, v in sw.items() if k != 'hud_adas'}),
                n({k: v for k, v in sw.items() if k != 'hud_canvas'}) - n({k: v for k, v in sw.items() if k in ('hud_glyph_lite', 'hud_font_stroke')}))
    a, b = adas_split(LITE)
    check('ADAS 폴리곤이 캔버스와 함께여도 잘리지 않음', a == b and a > 0, f'캔버스와 함께 {a}개 = ADAS만 {b}개')
    STROKE = dict(LITE, hud_font_stroke='1')            # 예전 획 숫자: 양이 많아도(55 초과) 번호 배정이 맞는지
    a, b = adas_split(STROKE)
    check('예전 획 숫자에서도 ADAS 가 잘리지 않음(예전 한도 55 초과)', a == b and a > 55, f'캔버스와 함께 {a}개 = ADAS만 {b}개')

    # 2. 외곽선 숫자(hud_font): 같은 배치의 폴리곤이 크게 준다. hud_font_stroke 로 되돌리면 예전 양.
    rig.switches(STROKE)
    stroke = len(rounds(rig.run(*ROUND))[0]['polys'])
    check('외곽선 숫자로 폴리곤 감소(hud_font)', full < stroke * 0.6, f'획 {stroke} → 외곽선 {full}')
    # glyph lite: 예전 획 숫자에서 끄면 아이템 상한(254)에 걸린다
    rig.switches(dict(BASE, hud_font_stroke='1'))
    heavy = rounds(rig.run(*ROUND))[0]['polys']
    check('hud_glyph_lite 로 폴리곤 감소(획 숫자)', stroke < len(heavy) * 0.8, f'{len(heavy)}(상한 {max(q[0] for q in heavy)}) → {stroke}')

    # 3. 다시 그리기
    rig.switches(BASE)
    out = rig.run('mode 0', 'reread', 'round 2 1 0 0', 'idle 3000', 'round 2 1 0 0', 'idle 3000')
    (rig.dir / 'sw' / 'hud_adas_sli').write_text('80 0\n')
    out += rig.run('mode 0', 'reread', 'round 2 1 0 0', 'idle 3000', 'round 2 1 0 0', 'idle 3000', 'round 2 1 0 0')
    rs = rounds(out)
    check('ADAS 같으면 다시 안 그림', len(rs[1]['polys']) == 0, str(len(rs[1]['polys'])))
    rig.switches(BASE)
    rs = rounds(rig.run('mode 0', 'reread', 'round 2 1 0 0', 'idle 3000', 'round 2 1 0 0', 'idle 3000',
                        'sw hud_adas_sli 80 0', 'round 2 1 0 0'))
    check('ADAS 제한속도가 바뀌면 다시 그림', len(rs) == 3 and len(rs[1]['polys']) == 0 and len(rs[2]['polys']) > 0,
          str([len(x['polys']) for x in rs]))

    # 4. OEM 거리 숨김
    def dist_texts(sw):
        rig.switches(sw)
        out = rig.run(*ROUND)
        hd = int([l for l in out if l.startswith('HDIST')][0].split()[1])
        return [t for t in rounds(out)[0]['texts'] if t[0] == hd]
    on = dist_texts(dict(BASE, hud_oem_dist_off='1'))
    off = dist_texts(BASE)
    check('hud_oem_dist_off: 고정 거리 글자 빈 글자', bool(on) and bool(off) and max(t[1] for t in on) < max(t[1] for t in off),
          f'on {on} / off {off}')
    # 4b. 다음 도로명 → 비워 둔 순정 거리 칸(hud_next_road_oem dist): "Gangnam-daero" 13자 = UTF-16 26바이트(+ 앞 1바이트)
    nr = dist_texts(dict(BASE, hud_oem_dist_off='1', hud_next_road_oem='dist'))
    check('hud_next_road_oem: 순정 거리 칸에 다음 도로명', bool(nr) and max(t[1] for t in nr) >= 26, f'{nr}')
    nr0 = dist_texts(dict(BASE, hud_oem_dist_off='1'))
    check('hud_next_road_oem 없으면 예전처럼 빈 글자', bool(nr0) and max(t[1] for t in nr0) == max(t[1] for t in on), f'{nr0}')

    # 5. 카메라 따라가기 + 막대
    def cam_polys(sw):
        rig.switches(sw)
        return rounds(rig.run(*ROUND))[0]['polys']
    # 카메라 아이콘(hud_adas_style, 크기 14): 격자 x 0..110, y 16..88 → 평면 (x, y+2)..(x+17, y+14)
    base_c = [q for q in cam_polys(dict(BASE, hud_box_nudge='0 0')) if (q[1], q[2], q[3], q[4]) == (94, 134, 111, 146)]
    fol = [q for q in cam_polys(dict(BASE, hud_box_nudge='14 -10', hud_adas_cam_follow='1')) if (q[1], q[2], q[3], q[4]) == (108, 124, 125, 136)]
    check('카메라 아이콘이 화살표 오프셋만큼 이동', len(base_c) == 1 and len(fol) == 1, f'{len(base_c)} / {len(fol)}')
    nb = len(cam_polys(LITE))
    wb = len(cam_polys(dict(LITE, hud_adas_cam_bar='44 1000')))
    check('카메라 접근 막대 8칸 추가', wb == nb + 8, f'{nb} → {wb}')

    # 6. 차선 자유 배치: 차선 4개가 있는 그림의 화살표 높이(차선 줄 위쪽 폴리곤의 y 범위)
    def arrow_h(sw):
        rig.switches(sw)
        r = rounds(rig.run('mode 0', 'reread', 'round 2 1 4 1'))[0]['polys']
        ys = [q for q in r if q[0] < 100]                   # 화살표+차선(캔버스 없음)
        return min(q[2] for q in ys), max(q[4] for q in ys)
    geom = {'hud_lanes_geom': '17 42 140 206 22'}
    a0 = arrow_h(dict(geom))
    a1 = arrow_h(dict(geom, hud_lanes_free='1'))
    check('hud_lanes_free: 차선이 있어도 화살표가 줄지 않음', (a1[1] - a1[0]) > (a0[1] - a0[0]), f'y 범위 {a0} → {a1}')

    # 7. 차선 칸(hud_lanes_strip): 차선 4개 → 9/10 칸에, 그림 칸(5/6)에는 차선 없음
    def by_handle(sw, cmds):
        rig.switches(sw)
        rs = rounds(rig.run(*cmds))
        return [[q for q in r['polys']] for r in rs]
    plain = by_handle({}, ['mode 0', 'reread', 'round 2 1 4 1'])[0]
    strip = by_handle({'hud_lanes_strip': '1'}, ['mode 0', 'reread', 'clock 1000', 'round 2 1 4 1', 'clock 9000', 'round 3 2 3 1'])
    s0 = strip[0]
    on_strip = [q for q in s0 if q[5] in (9, 10)]
    pic_plain = [q for q in plain if q[5] in (5, 6)]
    pic_strip = [q for q in s0 if q[5] in (5, 6)]
    check('hud_lanes_strip: 차선이 차선 칸(9/10)에 그려짐', len(on_strip) > 0, f'{len(on_strip)}개')
    check('hud_lanes_strip: 차선 칸 좌표 x 0..184, y 73..90(그림 칸 아래로 이어지는 좌표)', all(0 <= q[1] and q[3] <= 184 and 73 <= q[2] and q[4] <= 90 for q in on_strip),
          str(sorted({(q[1], q[2], q[3], q[4]) for q in on_strip})[:3]))
    check('hud_lanes_strip: 그림 칸에서 차선이 빠짐', len(pic_strip) < len(pic_plain), f'그림 칸 {len(pic_plain)} → {len(pic_strip)}')
    h1 = {q[5] for q in strip[0] if q[5] in (9, 10)}
    h2 = {q[5] for q in strip[1] if q[5] in (9, 10)} if len(strip) > 1 else set()
    check('hud_lanes_strip: 다음 그림은 차선 칸 반대쪽에', len(h1) == 1 and len(h2) == 1 and h1 != h2, f'{h1} → {h2}')
    info = by_handle({'hud_lanes_strip': '1', 'hud_strip_info': '1'}, ['mode 0', 'reread', 'round 2 1 0 0'])[0]
    inf = [q for q in info if q[5] in (9, 10)]
    check('hud_strip_info: 차선 없으면 정보 줄(다음 턴·도착·남은거리, 상한 10개)', len(inf) == 10 and all(0 <= q[1] and q[3] <= 184 and 73 <= q[2] and q[4] <= 90 for q in inf),
          f'{len(inf)}개, x {min(q[1] for q in inf) if inf else 0}..{max(q[3] for q in inf) if inf else 0}')
    off = by_handle({'hud_lanes_strip': '1'}, ['mode 0', 'reread', 'round 2 1 0 0'])[0]
    nx = [q for q in off if q[5] in (9, 10)]
    check('hud_lanes_strip 기본(v1.6.46): 정보 줄 대신 다음 턴만(차선 화살표 + 거리), 다각형 10개 이하, y 74..89 (v1.6.53: 위 1줄 비우고 16줄)',
          0 < len(nx) <= 10 and min(q[2] for q in nx) >= 74 and max(q[4] for q in nx) <= 89, f'{len(nx)}개, y {min(q[2] for q in nx) if nx else 0}..{max(q[4] for q in nx) if nx else 0}')
    capped = by_handle({'hud_lanes_strip': '1', 'hud_strip_info': '1'}, ['mode 0', 'reread', 'round 2 1 0 0'])[0]
    check('차선 칸 상한: 한 번에 다각형 10개를 넘겨 보내지 않음(HUD 재시작 방지)', len([q for q in capped if q[5] in (9, 10)]) <= 10,
          str(len([q for q in capped if q[5] in (9, 10)])))
    nxo = by_handle({'hud_lanes_strip': '1', 'hud_strip_next_off': '1'}, ['mode 0', 'reread', 'viewopt', 'round 2 1 0 0'])[0]
    check('hud_strip_next_off: 다음 턴도 안 그림', not [q for q in nxo if q[5] in (9, 10)])
    old = by_handle({'hud_lanes_strip': '1', 'hud_strip_y': '0'}, ['mode 0', 'reread', 'round 2 1 4 1'])[0]
    oq = [q for q in old if q[5] in (9, 10)]
    check('hud_strip_y 0: 예전처럼 칸 자기 좌표(y 0..17)', len(oq) > 0 and all(0 <= q[2] and q[4] <= 17 for q in oq),
          str(sorted({(q[2], q[4]) for q in oq})[:3]))
    s9 = by_handle({'hud_lanes_strip': '0x0e 0x0f'}, ['mode 0', 'reread', 'round 2 1 4 1'])[0]
    check('hud_lanes_strip "<A> <B>": 지정한 칸 쌍', {q[5] for q in s9 if q[5] not in (5, 6)} <= {14, 15} and any(q[5] in (14, 15) for q in s9))

    # 8. 막대(hud_bar) + 순정식 ADAS(hud_adas_oem)
    def pots(sw, dist):
        rig.switches(sw)
        rs = rounds(rig.run('mode 0', 'reread', f'round 2 1 0 0 Main {dist}'))
        return [p for r in rs for p in r.get('pots', [])]
    p300 = pots({'hud_bar': '22'}, 300)
    check('hud_bar: 300m 에서 순정식 값 300, 끝 바이트 2(순정 00 과 구별)', len(p300) == 1 and p300[0][0] == 22 and p300[0][1] == 300 and p300[0][2] == 2, str(p300))
    check('hud_bar: 500m 밖이면 막대 값 안 보냄', not pots({'hud_bar': '22'}, 800))
    check('hud_bar 없으면 막대 값 안 보냄', not pots({}, 500))
    rig.switches({'hud_bar': '22'})
    out = rig.run('mode 0', 'reread', 'round 2 1 0 0 Main 300', 'round 2 1 0 0 Main 250')
    rg = [l for l in out if l.startswith('RANGE ')]
    order = [l.split()[0] for l in out if l.startswith(('VIS 22 1', 'RANGE ', 'POT '))]
    check('hud_bar: 보일 때 범위 0..500(229) 한 번, 보이기 → 범위 → 값 순서', rg == ['RANGE 22 500 1'] and order[:3] == ['VIS', 'RANGE', 'POT'],
          f'{rg} {order[:4]}')
    p1 = pots({'hud_bar': '1'}, 300)
    check('hud_bar 1: 셋업 못 봤으면 0x16', len(p1) == 1 and p1[0][0] == 0x16, str(p1))
    rig.switches(dict(BASE))
    r0 = rounds(rig.run(*ROUND))[0]
    rig.switches(dict(BASE, hud_adas_oem='1'))
    r1 = rounds(rig.run(*ROUND))[0]
    st0 = [t for t in r0['texts'] if t[0] == 2]
    st1 = [t for t in r1['texts'] if t[0] == 2]
    check('hud_adas_oem: 구간단속이면 2번 칸 글자가 바뀜(구간 80)', st0 and st1 and st0[-1][1] != st1[-1][1], f'{st0[-1:]} → {st1[-1:]}')
    nocanvas = {k: v for k, v in BASE.items() if not k.startswith('hud_canvas')}
    rig.switches(dict(nocanvas, hud_adas_oem='1'))
    big = [q for q in rounds(rig.run(*ROUND))[0]['polys'] if q[5] in (5, 6)]
    rig.switches({k: v for k, v in nocanvas.items() if not k.startswith('hud_adas')})
    plainp = [q for q in rounds(rig.run(*ROUND))[0]['polys'] if q[5] in (5, 6)]
    # v1.6.43(실차 12/10 "바가 뜰 때 방향도"): 길안내 중엔 그림 칸은 턴 그림 그대로, 평균속도는 2번 칸 글자로
    check('hud_adas_oem: 길안내 중 구간단속이어도 그림 칸은 턴 그림 그대로(평균은 글자 칸)', len(big) == len(plainp) > 0, f'{len(plainp)} → {len(big)}개')

    # 9. 구간단속을 GPS + 공공데이터만으로(hud_adas_gpssec): 데모 DB 의 시작점(+0.035)에서 진입, 끝점(+0.050)에서 종료
    # v1.6.47: 진행 방향 선을 따라 80 m 넘게 앞에서부터 다가와야 진입(중간 합류 거르기) — 200 m 앞에서 시작
    rig.switches({'hud_adas': '1', 'hud_adas_oem': '1', 'hud_adas_gps': '3759970 12697800 0 90'})  # 시작점 약 200m 앞
    out = rig.run('mode 0', 'reread', 'clock 1000', 'round 2 1 0 0',
                  'sw hud_adas_gps 3760060 12697800 0 90', 'clock 2000', 'round 2 1 0 0',
                  'sw hud_adas_gps 3760125 12697800 0 90', 'clock 3000', 'round 2 1 0 0',
                  'sw hud_adas_gps 3760550 12697800 0 90', 'clock 11000', 'round 2 1 0 0',
                  'sw hud_adas_gps 3761625 12697800 0 90', 'clock 12000', 'round 2 1 0 0')
    ent = [l for l in out if 'average speed zone entered' in l]
    lft = [l for l in out if 'average speed zone left' in l]
    check('GPS 구간단속: 시작점에서 진입(제한 100, 길이 1670m — DB)', len(ent) == 1 and 'limit 100' in ent[0] and '1670 m' in ent[0], ent[0] if ent else '없음')
    check('GPS 구간단속: 끝점에서 종료', len(lft) == 1, lft[0] if lft else '없음')
    rs = rounds(out)[2:]
    st = [[t for t in r['texts'] if t[0] == 2] for r in rs]
    check('GPS 구간단속: 구간 중 2번 칸이 구간 글자, 끝나면 바뀜', len(rs) >= 3 and st[0] and st[2] and st[0][-1][1] != st[2][-1][1],
          str([x[-1:] for x in st]))
    # v1.6.47(실차 12/11): 구간 중간 합류 — 시작점 곁(10 m 뒤)에서 처음 잡히면 진입 안 함
    rig.switches({'hud_adas': '1', 'hud_adas_oem': '1', 'hud_adas_gps': '3760160 12697800 0 90'})
    out = rig.run('mode 0', 'reread', 'clock 1000', 'round 2 1 0 0',
                  'sw hud_adas_gps 3760190 12697800 0 90', 'clock 2000', 'round 2 1 0 0')
    check('GPS 구간단속: 시작점을 따라 다가오지 않았으면(중간 합류) 진입 안 함', not any('zone entered' in l for l in out),
          str([l for l in out if 'zone' in l]))
    # 옆 합류로(동쪽 40 m 평행)로 시작점 곁을 지나감 — 진입 안 함
    rig.switches({'hud_adas': '1', 'hud_adas_oem': '1', 'hud_adas_gps': '3759970 12697844 0 90'})
    out = rig.run('mode 0', 'reread', 'clock 1000', 'round 2 1 0 0',
                  'sw hud_adas_gps 3760060 12697844 0 90', 'clock 2000', 'round 2 1 0 0',
                  'sw hud_adas_gps 3760140 12697844 0 90', 'clock 3000', 'round 2 1 0 0',
                  'sw hud_adas_gps 3760200 12697844 0 90', 'clock 4000', 'round 2 1 0 0')
    check('GPS 구간단속: 40 m 옆 평행 도로로 지나가면 진입 안 함', not any('zone entered' in l for l in out),
          str([l for l in out if 'zone' in l]))

    # 9-1. v1.6.47(실차 12/11 주차장): 보이던 카메라에서 30 m 넘게 멀어지면 뺌, 시속 15 미만이면 새 안내 시작 안 함
    rig.switches({'hud_adas': '1', 'hud_adas_oem': '1', 'hud_adas_gps': '3757050 12697800 0 50'})  # 고정 카메라 약 445m 앞
    out = rig.run('mode 0', 'reread', 'clock 1000', 'round 2 1 0 0',
                  'sw hud_adas_gps 3757080 12697800 0 50', 'clock 2000', 'round 2 1 0 0',
                  'sw hud_adas_gps 3757020 12697800 0 50', 'clock 3000', 'round 2 1 0 0')
    check('카메라: 가장 가까웠을 때보다 30 m 넘게 멀어지면 안내 뺌', any('not shown: moving away' in l for l in out),
          str([l for l in out if 'camera' in l][-3:]))
    rig.switches({'hud_adas': '1', 'hud_adas_oem': '1', 'hud_adas_gps': '3757050 12697800 0 10'})
    out = rig.run('mode 0', 'reread', 'clock 1000', 'round 2 1 0 0',
                  'sw hud_adas_gps 3757080 12697800 0 10', 'clock 2000', 'round 2 1 0 0',
                  'sw hud_adas_gps 3757020 12697800 0 10', 'clock 3000', 'round 2 1 0 0')
    check('카메라: 시속 15 미만에선 새 안내 시작 안 함(그래서 멀어짐도 없음)', not any('moving away' in l for l in out),
          str([l for l in out if 'camera' in l][-3:]))

    # 9-1b. v1.6.56: 순정 모양 카메라 아이콘(작은 것 20조각, 97..119 × 3..25 정사각형) + 경고 중 글자 칸 색(hud_cam_text)
    #       v1.6.57: 속도를 안 넘으면 초록(2), 넘으면 주황(11) — 아이콘·글자 칸 모두
    def camrun(sw, kmh=50):
        base = {'hud_adas': '1', 'hud_adas_oem': '1', 'hud_adas_gps': f'3757050 12697800 0 {kmh}'}
        base.update(sw)
        rig.switches(base)
        return rig.run('mode 0', 'reread', 'clock 1000', 'round 2 1 0 0 Main 2000',
                       f'sw hud_adas_gps 3757080 12697800 0 {kmh}', 'clock 2000', 'round 2 1 0 0 Main 1900',
                       f'sw hud_adas_gps 3757020 12697800 0 {kmh}', 'clock 3000', 'round 2 1 0 0 Main 1800')
    def camicon(out, col):
        seg, on = [], False
        for l in out:
            if l == f'COL 5 {col}':
                on, seg = True, []
            elif on and l.startswith('POLY '):
                seg.append([int(v) for v in l.split()[1:6]])
            elif on and seg and not l.startswith("PTS "):
                break
        return seg
    out = camrun({'hud_cam_text': '1 4'})  # v1.6.60: hud_cam_text 기본 끔 → 켜고 시험
    seg = camicon(out, 2)
    box = (min(p[1] for p in seg), min(p[2] for p in seg), max(p[3] for p in seg), max(p[4] for p in seg)) if seg else None
    check('hud_cam_icon: 작은 카메라 20조각, 97..119 × 3..25 안(정사각형), 제한 안 넘으면 초록 2', len(seg) == 20 and box == (97, 3, 119, 25), f'{len(seg)} {box}')
    cols = [l for l in out if l.startswith(('COL 2 ', 'COL 3 ', 'COL 4 ', 'STR 2 '))]
    check('hud_cam_text: 안 넘을 때 2·3·4번 칸 초록 2, 그다음 글자', cols[:4] == ['COL 2 2', 'COL 3 2', 'COL 4 2', 'STR 2 60 km/h'], str(cols[:4]))
    back = [l for l in cols if l.endswith(' 4') and l.startswith('COL')]
    check('hud_cam_text: 경고 끝나면 4번(흰)으로 되돌리고 도로명 다시', back == ['COL 2 4', 'COL 3 4', 'COL 4 4'] and cols[-1] == 'STR 2 Main', str(cols))
    out = camrun({'hud_cam_text': '1 4'}, 90)
    cols = [l for l in out if l.startswith(('COL 2 ', 'COL 3 ', 'COL 4 '))]
    check('넘으면(시속 90 > 60): 카메라 아이콘·글자 칸 주황 11', len(camicon(out, 11)) == 20 and cols[:3] == ['COL 2 11', 'COL 3 11', 'COL 4 11'], str(cols[:3]))
    # v1.6.62 hud_arrow_warn: 단속 중 제한을 넘으면 현재 턴 화살표(경로 색 부분)도 카메라 색 11, 안 넘으면 평소 4, 끄기 파일이면 4
    def arrowcols(out):
        cur, big = {}, []
        for l in out:
            f = l.split()
            if l.startswith('COL ') and f[1] in ('5', '6'):
                cur[f[1]] = f[2]
            elif l.startswith('POLY ') and f[6] in ('5', '6') and int(f[4]) - int(f[2]) >= 30:
                big.append(cur.get(f[6]))
        return big
    a_over, a_ok, a_off = arrowcols(camrun({}, 90)), arrowcols(camrun({})), arrowcols(camrun({'hud_arrow_warn_off': '1'}, 90))
    check('hud_arrow_warn: 넘는 동안 화살표 11(주황), 경고 끝나면 4, 안 넘으면 4, 끄기 파일이면 4',
          '11' in a_over and a_over[-1] == '4' and a_ok and '11' not in a_ok and a_off and '11' not in a_off,  # 마지막 틱은 경고 끝: 4 로 돌아옴
          f'{a_over[-3:]} {a_ok[-3:]} {a_off[-3:]}')
    out = camrun({})
    check('hud_cam_text 기본(파일 없음, v1.6.60): 글자 칸 색은 안 보냄, 아이콘 색은 그대로', len(camicon(out, 2)) == 20 and not any(l.startswith(('COL 2 ', 'COL 3 ', 'COL 4 ')) for l in out))

    # 9-2. 재생 시험: hud_adas_test 면 cameras-test.bin(데모)을 읽는다 — 진짜 cameras.bin 은 없어도 됨
    rig.switches({'hud_adas': '1', 'hud_adas_oem': '1', 'hud_adas_test': '1', 'hud_adas_gps': '3759970 12697800 0 90'})
    sw = rig.dir / 'sw'
    (sw / 'cameras.bin').rename(sw / 'cameras-test.bin')
    out = rig.run('mode 0', 'reread', 'clock 1000', 'round 2 1 0 0',
                  'sw hud_adas_gps 3760125 12697800 0 90', 'clock 2000', 'round 2 1 0 0')
    check('hud_adas_test: cameras-test.bin 으로 구간 진입', any('average speed zone entered' in l for l in out))

    # 10. 실험 스위치 즉시 반영(hud_live_switches): 재시작 없이 켜고 끄기
    rig.switches({})
    out = rig.run('mode 0', 'reread', 'round 2 1 0 0 Main 300',
                  'sw hud_bar 22', 'reread', 'round 2 1 0 0 Main 290',
                  'unsw hud_bar', 'reread', 'round 2 1 0 0 Main 280',
                  'sw hud_bar 22', 'reread', 'round 2 1 0 0 Main 270')
    seq = [l for l in out if l.startswith(('VIS 22 ', 'POT 22 ', 'BEGIN'))]
    marks = [i for i, l in enumerate(seq) if l == 'BEGIN']
    part = [seq[marks[i]:marks[i + 1]] if i + 1 < len(marks) else seq[marks[i]:] for i in range(len(marks))]
    check('live: hud_bar 를 켜면 다음 틱에 막대(보이기 + 값)', len(part) == 4 and 'VIS 22 1' in part[1] and any(l.startswith('POT 22 ') for l in part[1]),
          str(part[1] if len(part) > 1 else part))
    # 끄는 재읽기는 둘째 틱 뒤(그 출력 끝)에 숨김을 보내고, 셋째 틱은 막대를 건드리지 않는다
    check('live: hud_bar 를 끄면 숨기고 값 안 보냄', len(part) == 4 and part[1][-1:] == ['VIS 22 0'] and part[2] == ['BEGIN'],
          str(part[1:3]))
    check('live: 다시 켜면 다시 보이기부터(1.6.34 버그)', len(part) == 4 and 'VIS 22 1' in part[3], str(part[3] if len(part) == 4 else part))
    rig.switches({})
    rs = rounds(rig.run('mode 0', 'reread', 'clock 1000', 'round 2 1 4 1',
                        'sw hud_lanes_strip 1', 'reread', 'clock 9000', 'round 2 1 4 1'))
    on0 = [q for q in rs[0]['polys'] if q[5] in (9, 10)] if rs else []
    on1 = [q for q in rs[1]['polys'] if q[5] in (9, 10)] if len(rs) > 1 else []
    check('live: hud_lanes_strip 를 켜면 같은 길안내도 차선이 차선 칸으로', not on0 and len(on1) > 0, f'{len(on0)} → {len(on1)}')

    # 10-1. v1.6.49: 메뉴 'MINI 6WA 아날로그 계기판 + HUD'(hud_car=6wa)도 MINI(상자)
    out = rig.run('mode 0', 'car6wa')
    check('hud_mini6wa: hud_car=6wa 도 carMini()', 'CARMINI 1' in out, str([l for l in out if 'CARMINI' in l]))

    # 10-2. v1.6.47 지연속도 줄이기(hud_fast): 그림 바로 뒤 새 턴도 미루지 않음, 끄면 예전처럼 미룸
    def pics(sw):
        rig.switches(sw)
        out = rig.run('mode 0', 'reread', 'viewopt', 'clock 1000', 'round 2 1 0 0 Main 300', 'round 3 2 0 0 Main 200',
                      'round 2 3 0 0 Main 100')
        return len([r for r in rounds(out) if r.get('polys')])
    pf, ps = pics({}), pics({'hud_fast_off': '1'})
    check('hud_fast: 새 턴 세 번 → 켜면 그림 3장, 끄면 미뤄서 1장', pf == 3 and ps == 1, f'{pf} / {ps}')

    # 10-3. v1.6.47 긴 글자 흘려 보기(hud_scroll): 2번 칸 24 반각 넘으면 잘라서 2초 뒤부터 밀기, 끄면 그대로
    LONG = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ0123'
    def strs(sw):
        rig.switches(sw)
        out = rig.run('mode 0', 'reread', 'viewopt', 'clock 1000', f'round 2 1 0 0 {LONG} 300', 'clock 2500', f'round 2 1 0 0 {LONG} 300',
                      'clock 3600', f'round 2 1 0 0 {LONG} 300', 'clock 4100', f'round 2 1 0 0 {LONG} 300',
                      'clock 9000', f'round 2 1 0 0 {LONG} 300')
        return [l.split(' ', 2)[2] for l in out if l.startswith('STR 2 ')]
    sc = strs({})
    check('hud_scroll: 처음 24자, 2초 멈춘 뒤 0.5초마다 밀림, 끝에서 멈췄다 처음으로', len(sc) >= 3 and sc[0] == LONG[:24] and sc[1] == LONG[2:26]
          and sc[2] == LONG[3:27] and sc[-1] == LONG[:24], str(sc))
    ns = strs({'hud_scroll_off': '1'})
    check('hud_scroll_off: 긴 글자 그대로 한 번', ns == [LONG], str(ns))

    # 11. 순정식 거리 글자(hud_oem_text): 1km 부터 x.y km(1.6.34 까지 m 로 1km 넘게 오면 늘 "1.0")
    rig.switches({'hud_fast_off': '1'})  # v1.6.47: 지연속도 줄이기를 켜면 새 턴마다 그림 전체(단위 칸도) 다시 보냄
    out = rig.run('mode 0', 'reread', 'viewopt', 'dists 1250 m', 'round 2 1 0 0 Main 1250', 'dists 980 m', 'round 3 2 0 0 Main 980',
                  'dists 437 m', 'round 2 3 0 0 Main 437', 'dists 63 m', 'round 3 4 0 0 Main 63')
    num = [l.split(' ', 2)[2] for l in out if l.startswith('STR 3 ')]  # 숫자 칸(단위 칸은 바뀔 때만 다시 보냄)
    unit = [l.split(' ', 2)[2] for l in out if l.startswith('STR 4 ')]
    check('거리 반올림: 1250→1.3 km, 980→1.0 km, 437→450 m, 63→60 m', num == ['1.3', '1.0', '450', '60'] and unit == ['km', 'm'],
          f'{num} / {unit}')

    # 12. PirouetteFlip 의 그림(hud_art): MINI 박스 + 차선 칸이면 72 px 그림을 그림 칸 가운데에, 차선은 차선 칸 그림
    def pic(sw, cmds):
        rig.switches(sw)
        return rounds(rig.run(*cmds))
    art = pic({'hud_lanes_strip': '1'}, ['mode 0', 'minibox', 'reread', 'clock 1000', 'round 2 1 4 1', 'clock 9000', 'round 28 2 0 0'])
    a0 = [q for q in art[0]['polys'] if q[5] in (5, 6)] if art else []
    check('hud_art: MINI 박스에서 턴 그림이 72 px 칸(x 24..96, y 0..72) 안', a0 and all(24 <= q[1] and q[3] <= 96 and 0 <= q[2] and q[4] <= 72 for q in a0)
          and max(q[4] for q in a0) - min(q[2] for q in a0) >= 60, str(sorted({q[1:5] for q in a0})[:4]))
    # hud_blink_art: 턴 가까이 깜빡임의 밝은 쪽(다른 그림 칸)도 우리 72 px 그림(업스트림 굵은 화살표 아님)
    bl = pic({'hud_lanes_strip': '1', 'hud_blink': '1'}, ['mode 0', 'minibox', 'reread', 'blinkon', 'round 2 1 0 0 Main 30'])
    bp = [q for q in bl[0]['polys'] if q[5] in (5, 6)] if bl else []
    bufs = {q[5] for q in bp}
    def bbox(h):
        qs = [q for q in bp if q[5] == h]
        return (min(q[1] for q in qs), min(q[2] for q in qs), max(q[3] for q in qs), max(q[4] for q in qs)) if qs else None
    check('hud_blink_art: 깜빡임 두 그림 칸이 같은 모양(우리 72 px 그림, 업스트림 굵은 화살표 아님)', len(bufs) == 2 and len({bbox(h) for h in bufs}) == 1,
          f'칸 {sorted(bufs)}, ' + str([bbox(h) for h in sorted(bufs)]))
    l0 = [q for q in art[0]['polys'] if q[5] in (9, 10)] if art else []
    check('hud_art: 차선 칸에 차선 4개(17줄 그림, y 73..89, 22 px 간격 가운데)', len(l0) == 4 and all(73 <= q[2] and q[4] <= 89 for q in l0)
          and min(q[1] for q in l0) >= 46 and max(q[3] for q in l0) <= 138, str(sorted(q[1:5] for q in l0)))
    rb = [q for q in art[1]['polys'] if q[5] in (5, 6)] if len(art) > 1 else []
    check('hud_art: 회전교차로 1번 출구 = 링 + 출구 번호', len(rb) >= 3, f'{len(rb)}개')
    off = pic({'hud_lanes_strip': '1', 'hud_art_off': '1'}, ['mode 0', 'minibox', 'reread', 'round 2 1 4 1'])
    o0 = [q for q in off[0]['polys'] if q[5] in (5, 6)] if off else []
    check('hud_art_off: 예전 그림(MINI 박스 35..85)', o0 and all(30 <= q[1] and q[3] <= 90 for q in o0), str(sorted({q[1:5] for q in o0})[:3]))
    six = pic({'hud_lanes_strip': '1'}, ['mode 0', 'reread', 'round 2 1 4 1'])
    s0 = [q for q in six[0]['polys'] if q[5] in (5, 6)] if six else []
    check('hud_art: MINI 박스가 아니면 예전 그림', s0 and max(q[3] for q in s0) > 120, str(max(q[3] for q in s0) if s0 else '없음'))
    inpic = pic({}, ['mode 0', 'minibox', 'reread', 'round 2 1 4 1'])
    i0 = [q for q in inpic[0]['polys'] if q[5] in (5, 6)] if inpic else []
    arrow = [q for q in i0 if q[4] <= 41]
    lanes = [q for q in i0 if q[2] >= 40]
    check('hud_art: 차선이 그림 칸 안이면 작은 그림(위 40 px) + 예전 차선(아래)', arrow and lanes and all(40 <= q[1] and q[3] <= 80 for q in arrow)
          and max(q[4] for q in arrow) - min(q[2] for q in arrow) >= 30, f'그림 {sorted({q[1:5] for q in arrow})[:2]} 차선 {len(lanes)}개')

    # 13. 순정 내비 GPS(c17)·위치(27b)·카메라 경고(hud_offnavi)
    def c17(lat, lon, hdg_deg, kmh, fix=4):
        la = int(round(lat / 360 * 2**32)) & 0xffffffff
        lo = int(round(lon / 360 * 2**32)) & 0xffffffff
        hv = int(round((360 - hdg_deg) % 360 * 65536 / 360)) & 0xffff
        sp = int(kmh * 100000 / 3600)
        b = lo.to_bytes(4, 'big') + la.to_bytes(4, 'big') + bytes([fix, 0, 0, 0]) + sp.to_bytes(2, 'big') + hv.to_bytes(2, 'big') + bytes(8)
        return 'msg 52 0 200d 2022 c17 c ' + b.hex()
    sw = {k: v for k, v in BASE.items() if k not in ('hud_adas_gps', 'hud_adas_section', 'hud_adas_sli')}
    sw['hud_adas_oem'] = '1'
    rig.switches(sw)
    no = rig.run('mode 0', 'reread', 'clock 1000', 'round 2 1 0 0 Main 300')
    yes = rig.run('mode 0', 'reread', 'clock 1000', c17(37.5665, 126.978, 0, 90), 'clock 1200', 'round 2 1 0 0 Main 300')
    s2n = [l for l in no if l.startswith('STR 2 ')]
    s2y = [l for l in yes if l.startswith('STR 2 ')]
    check('c17: 순정 GPS 로 카메라 경고(hud_adas_gps 없이) — 2번 칸이 "N km/h"', s2y and 'km/h' in s2y[-1] and not any('km/h' in l for l in s2n),
          f'{s2n[-1:]} → {s2y[-1:]}')
    lost = rig.run('mode 0', 'reread', 'clock 1000', c17(37.5665, 126.978, 0, 90, fix=2), 'clock 1200', 'round 2 1 0 0 Main 300')
    check('c17: GPS 안 잡힘(02, 마지막 위치)이면 안 씀', not any('km/h' in l for l in lost if l.startswith('STR 2 ')), str([l for l in lost if l.startswith('STR 2 ')][-1:]))
    zero = rig.run('mode 0', 'reread', 'clock 1000', c17(0.0, 0.0, 90, 0), 'clock 1200', 'offstep')
    check('c17: 부팅 직후 "fix 04 인데 0,0" 은 GPS 없음(나침반 회색)', any('GPS lost' in l for l in zero), str([l for l in zero if 'compass' in l]))
    gap = rig.run('mode 0', 'reread', 'clock 1000', c17(37.5665, 126.978, 0, 30), 'clock 1200', 'offstep', 'clock 6000', 'offstep', 'clock 12000', 'offstep')
    cl = [l for l in gap if 'compass:' in l]
    check('나침반: c17 이 5초 끊겨도 회색 안 됨, 10초 넘으면 회색', len(cl) == 2 and 'GPS lost' not in cl[0] and 'GPS lost' in cl[1], str(cl))
    old = rig.run('mode 0', 'reread', 'clock 1000', c17(37.5665, 126.978, 0, 90), 'clock 5000', 'round 2 1 0 0 Main 300')
    check('c17: 3초 넘게 안 오면 안 씀', not any('km/h' in l for l in old if l.startswith('STR 2 ')), str([l for l in old if l.startswith('STR 2 ')][-1:]))
    # v1.6.59: 차선 칸 다음 턴 거리(얇은 글꼴 굵기 400, 넓은 간격): 1 km 미만·이상 모두 다각형 10개·800 바이트 안, 칸 안
    for ds, dv in (('850 m', 850), ('50 m', 50), ('1.4 km', 1400), ('12.5 km', 12500), ('999 m', 999)):
        rig.switches({'hud_lanes_strip': '1'})
        out = rig.run('mode 0', 'minibox', 'reread', 'clock 1000', f'nexts {ds}', 'dists 400 m', 'round 2 1 0 0 Main 400')
        ps = [[int(v) for v in l.split()[1:7]] for l in out if l.startswith('POLY ') and int(l.split()[6]) in (9, 10)]
        held = any('held back' in l for l in out)
        check(f'차선 칸 다음 턴 {ds}: 다각형 {len(ps)}개 ≤ 10, 잘림 없음, x 0..184',
              0 < len(ps) <= 10 and not held and min(p[1] for p in ps) >= 0 and max(p[3] for p in ps) <= 184, f'{ps[:2]} held {held}')

    # v1.6.59: 경로 없을 때 그림(hud_offart): 그림 칸만 글자 그림(흰 4), 아래 방위띠는 그대로
    def offart(v):
        sw = {'hud_lanes_strip': '1'}
        if v is not None:
            sw['hud_offart'] = v
        rig.switches(sw)
        return rig.run('mode 0', 'minibox', 'reread', 'offopt', 'clock 1000', c17(37.5, 127.0, 90, 30), 'clock 1100', 'offstep')
    def bufs(out):
        n = {}
        for l in out:
            if l.startswith('POLY '):
                h = int(l.split()[6])
                n[h] = n.get(h, 0) + 1
        return n
    base = bufs(offart(None))
    for v, want in (('1', 4), ('2', 5), ('3', 7)):  # v1.6.69: 글자마다 다각형 하나(예전 사각형 60/74/102)
        out = offart(v)
        n = bufs(out)
        pic = max((c for h, c in n.items() if h in (5, 6)), default=0)
        strip = sum(c for h, c in n.items() if h in (9, 10))
        cols = [l for l in out if l.startswith(('COL 5 ', 'COL 6 '))]
        pp = [[tuple(int(q) for q in x.split(',')) for x in l.split()[3:]] for l in out if l.startswith(('PTS 5 ', 'PTS 6 '))]
        xs = [p[0] for q in pp for p in q]
        ys = [p[1] for q in pp for p in q]
        check(f'hud_offart {v}: 글자 그림 다각형 꼬임·겹친 꼭짓점 없음, 점 96개 안, 칸(120×72) 안',
              pp and not any(tangled(q) for q in pp) and max(len(q) for q in pp) <= 96 and min(xs) >= 0 and max(xs) <= 120 and min(ys) >= 0 and max(ys) <= 72,
              f'{[len(q) for q in pp]} {[i for i, q in enumerate(pp) if tangled(q)]} x {min(xs) if xs else None}..{max(xs) if xs else None} y {min(ys) if ys else None}..{max(ys) if ys else None}')
        check(f'hud_offart {v}: 그림 칸 글자 그림 {want}조각(흰 4), 방위띠는 나침반 그대로',
              pic == want and 'COL 5 4' in cols + ['COL 6 4'] and strip == sum(c for h, c in base.items() if h in (9, 10)) and strip > 0,
              f'{n} {cols[:3]}')
    n = bufs(offart('9'))
    check('hud_offart 범위 밖(9): 나침반', n == base, f'{n} {base}')
    # v1.6.69: hud_offart 4 = 없음(그림 칸 비움), 아래 칸은 그대로
    n = bufs(offart('4'))
    check('hud_offart 4(없음): 그림 칸 비움, 방위띠는 그대로', n.get(5, 0) + n.get(6, 0) == 0
          and sum(c for h, c in n.items() if h in (9, 10)) == sum(c for h, c in base.items() if h in (9, 10)), f'{n}')
    rig.switches({'hud_lanes_strip': '1', 'hud_offart': '4', 'hud_offstrip': '3'})
    out = rig.run('mode 0', 'minibox', 'reread', 'offopt', 'clock 1000', c17(37.5, 127.0, 90, 30), 'clock 1100', 'offstep')
    strs = [l for l in out if l.startswith(('STR 2 ', 'STR 3 '))]
    check('없음 + 없음(hud_offart 4, hud_offstrip 3): 그림·아래 칸 비움, 동·도로·주행 시간은 그대로', not bufs(out) and len(strs) == 2,
          f'{bufs(out)} {strs}')
    # v1.6.59: 아래 칸 hud_offstrip 1 = NOT NORMAL(73조각), 방위띠 글자(가장 큰 조각)와 같은 높이, 그림 칸은 그대로(나침반)
    def stripys(out):
        return [(int(l.split()[3]), int(l.split()[5])) for l in out if l.startswith('POLY ') and int(l.split()[6]) in (9, 10)]
    rig.switches({'hud_lanes_strip': '1'})
    b0 = stripys(rig.run('mode 0', 'minibox', 'reread', 'offopt', 'clock 1000', c17(37.5, 127.0, 90, 30), 'clock 1100', 'offstep'))
    letter = max(b0, key=lambda r: r[1] - r[0]) if b0 else (0, 0)
    rig.switches({'hud_lanes_strip': '1', 'hud_offstrip': '1'})
    out = rig.run('mode 0', 'minibox', 'reread', 'offopt', 'clock 1000', c17(37.5, 127.0, 90, 30), 'clock 1100', 'offstep')
    n = bufs(out)
    ys = stripys(out)
    check('hud_offstrip 1: 아래 칸 NOT NORMAL 9조각(글자 하나 = 다각형 하나, 칸 상한 안), 방위띠 글자와 같은 높이, 그림 칸 그대로',
          n.get(5, 0) + n.get(6, 0) == base.get(5, 0) + base.get(6, 0) and sum(c for h, c in n.items() if h in (9, 10)) == 9
          and not any('held back' in l for l in out)
          and ys and (min(a for a, b in ys), max(b for a, b in ys)) == letter, f'{n} {letter} {ys[:3]}')

    # v1.6.69: 경로 없을 때 단속 화면이 끝나면 빈 화면 없이: 보이는 그림 칸·틀을 안 지우고 숨은 쪽에 그려 바꿈, 아래 칸 먼저
    for art in ('0', '1'):
        rig.switches({'hud_adas': '1', 'hud_adas_oem': '1', 'hud_lanes_strip': '1', 'hud_offart': art})
        out = rig.run('mode 0', 'minibox', 'reread', 'offopt', 'clock 1000', c17(37.5665, 126.978, 0, 90), 'clock 1100', 'offloop',
                      'clock 1900', 'offloop', c17(37.5, 127.0, 0, 90), 'clock 2100', 'offloop')
        e = [i for i, l in enumerate(out) if l == 'ENDLOOP']
        adas, back = out[:e[1]], out[e[1]:e[2]]
        # 그림 칸 바꾸기: SW 숨길 보일 (SwitchVisibility) — 단속 때 마지막으로 보인 쪽
        on = [l.split()[2] for l in adas if l.startswith('SW ') and l.split()[2] in ('5', '6')]
        shownA = on[-1] if on else None
        ra = [i for i, l in enumerate(back) if l == 'RA %s' % shownA]
        newon = [i for i, l in enumerate(back) if l.startswith('SW ') and l.split()[1] == shownA]
        okSwap = shownA is not None and newon and all(i > newon[0] for i in ra)
        first_poly = next((l.split()[6] for l in back if l.startswith('POLY ')), None)
        hid = [l for l in back if l.startswith('VIS ') and l.split()[2] == '0' and l.split()[1] not in ('5', '6', '9', '10')]
        check(f'단속 끝(경로 없음, hud_offart {art}): 빈 화면 없이 숨은 쪽에 그려 바꿈, 틀 안 숨김, 아래 칸 먼저',
              okSwap and first_poly in ('9', '10') and (art == '1' or any(l.startswith('POLY ') and l.split()[6] in ('5', '6') for l in back))
              and not [h for h in hid if h.split()[1] in ('1', '2', '3', '4')],
              f'shown {shownA} RA {ra} on {newon[:2]} first {first_poly} hid {hid} vis {[l for l in back if l.startswith("VIS ")][:8]}')
    # v1.6.69: 방향만 바뀌면 글자 그림(hud_offart 1)은 다시 안 그리고 방위띠만
    rig.switches({'hud_lanes_strip': '1', 'hud_offart': '1'})
    out = rig.run('mode 0', 'minibox', 'reread', 'offopt', 'clock 1000', c17(37.5, 127.0, 90, 30), 'clock 1100', 'offstep', 'mark',
                  c17(37.5, 127.0, 180, 30), 'clock 1300', 'offstep')
    n2 = bufs(out[out.index('MARK') + 1:] if 'MARK' in out else [])
    check('방향 바뀜(hud_offart 1): 글자 그림은 그대로, 방위띠만 다시', n2.get(5, 0) + n2.get(6, 0) == 0 and sum(c for h, c in n2.items() if h in (9, 10)) > 0, f'{n2}')
    # v1.6.58: 경로 없을 때 단속 화면이 끝나 위치 화면(offStep)으로 가면 글자 칸 색을 기본(4)으로 되돌림
    rig.switches({'hud_adas': '1', 'hud_adas_oem': '1', 'hud_cam_text': '1 4'})
    out = rig.run('mode 0', 'minibox', 'reread', 'clock 1000', c17(37.5665, 126.978, 0, 90), 'clock 1100', 'offadas',
                  c17(37.5, 127.0, 0, 90), 'clock 2100', 'offadas')
    cols = [l for l in out if l.startswith(('COL 2 ', 'COL 3 ', 'COL 4 '))]
    check('hud_cam_text: 경로 없을 때 단속(주황 11) → 위치 화면이면 4번으로 되돌림', cols[:3] == ['COL 2 11', 'COL 3 11', 'COL 4 11'] and cols[3:6] == ['COL 2 4', 'COL 3 4', 'COL 4 4'],
          str(cols))
    rig.switches({'hud_adas': '1', 'hud_adas_oem': '1'})
    def drive(kmh, every, n=90, lat=37.598):
        cmds = ['mode 0', 'reread']
        for s in range(n):
            cmds += [f'clock {2000 + s * 1000}', c17(lat, 126.978, 0, kmh)]
            if s % every == every - 1:
                cmds.append('round 2 1 0 0 Main 300')
            lat += kmh / 3.6 / 111000
        return [l for l in rig.run(*cmds) if 'average speed zone' in l]
    z1, z2 = drive(105, 1), drive(130, 2)
    check('c17 구간단속: 1초마다 확인하면 시작점 40 m 안에서 진입·끝점에서 종료', len(z1) == 2 and 'entered' in z1[0] and 'passed' not in z1[0] and 'left' in z1[1], str(z1))
    check('c17 구간단속: 확인 사이에 시작점을 지나쳐도 진입(지나침 판단), 끝점에서 종료', len(z2) == 2 and 'start passed between fixes' in z2[0] and 'left' in z2[1], str(z2))
    rig.switches({'hud_lanes_strip': '1'})
    pos = '02' + 'Seoul\nGangnam-gu\nYeoksam-dong\nTeheran-ro'.encode().hex() + '00'
    out = rig.run('mode 0', 'minibox', 'reread', 'clock 1000', 'msg 52 0 200d 2022 27b c ' + pos, c17(37.5, 127.0, 90, 30), 'clock 1100',
                  'offstep')
    st = [l for l in out if l.startswith('STR ')]
    polys = [l for l in out if l.startswith('POLY ')]
    check('경로 없을 때: 2번 칸 "동 · 도로", 3번 칸 주행 시간', any(l.startswith('STR 2 Yeoksam-dong ? Teheran-ro') for l in st) and any(l.startswith('STR 3 0:0') for l in st),
          str(st[:4]))
    pic = [l for l in polys if int(l.split()[1].split(',')[0] if ',' in l.split()[1] else 0) >= 0]
    check('경로 없을 때: 나침반(그림 칸 + 차선 칸 방위띠)', len(polys) >= 10, f'{len(polys)}개')
    rig.switches({})
    out = rig.run('mode 0', 'reread', 'clock 1000', 'camheld', 'msg 82 0 0101 200d 227 d 00160000012c00', 'camheld', 'clock 60000', 'camheld',
                  'msg 82 0 0101 200d 227 d 00160000000000', 'camheld', 'msg 82 0 0101 200d 227 d 00160000012c02', 'camheld')
    cams = [l for l in out if l.startswith('CAM ')]
    check('카메라 양보: 순정 막대 답(끝 00)이면 잡고, 0 이면 놓고, 우리 막대(끝 02)는 무시', cams == ['CAM 0', 'CAM 1', 'CAM 1', 'CAM 0', 'CAM 0'], str(cams))

    out = rig.run('mode 0', 'reread', 'clock 1000', 'song 1 Old|Someone', 'songstep', 'song 2 Hype Boy (feat. X)|NewJeans', 'clock 1100', 'songstep',
                  'clock 5900', 'songstep', 'clock 6200', 'songstep', 'sw hud_song_off 1', 'song 3 Ditto|NewJeans', 'songstep', 'unsw hud_song_off')
    songs = [l for l in out if l.startswith('SONG ')]
    check('곡: 처음 곡은 안 띄움, 바뀌면 "♬ 제목 - 가수" 5초(괄호 뺌), 끄면 안 띄움',
          songs == ['SONG -', 'SONG \u266c Hype Boy - NewJeans', 'SONG \u266c Hype Boy - NewJeans', 'SONG -', 'SONG -'], str(songs))
    # v1.6.50: 칸(반각 24)에 안 들어가는 곡 줄은 끝까지 흐를 만큼 보임 — 이 줄(반각 44)은 2초 + 20×0.5초 + 1.5초 = 13.5초
    out = rig.run('mode 0', 'reread', 'clock 1000', 'song 1 Old|Someone', 'songstep', 'song 2 Supernatural Remix Version|NewJeans Band',
                  'clock 1100', 'songstep', 'clock 6200', 'songstep', 'clock 14000', 'songstep', 'clock 15000', 'songstep')
    songs = [l for l in out if l.startswith('SONG ')]
    check('곡: 긴 곡 줄은 5초 넘게(끝까지 흐를 만큼) 보이고 끝나면 사라짐', len(songs) == 5 and songs[2] != 'SONG -' and songs[3] != 'SONG -'
          and songs[4] == 'SONG -', str(songs))

    # 14. 메뉴 HUD 효과(hud_view_opts): 현재 턴 방향 안내 / ETA 보기 / 차선 안내 — 파일로 끄고 viewOptRead(5초마다) 뒤 다음 그림
    def cells(sw, rnd):
        rig.switches(sw)
        r = rounds(rig.run('mode 0', 'minibox', 'reread', 'viewopt', 'clock 1000', rnd))
        ps = r[0]['polys'] if r else []
        return [q for q in ps if q[5] in (5, 6)], [q for q in ps if q[5] in (9, 10)]
    p_on, s_on = cells({'hud_lanes_strip': '1', 'hud_strip_info': '1'}, 'round 2 1 0 0')
    p_off, s_off = cells({'hud_lanes_strip': '1', 'hud_strip_info': '1', 'hud_turn_off': '1'}, 'round 2 1 0 0')
    check('현재 턴 방향 안내 끔: 그림 칸에 턴 그림 없음, 차선 칸 정보 줄은 그대로', p_on and not p_off and len(s_off) == len(s_on) > 0,
          f'그림 {len(p_on)}→{len(p_off)}, 차선 칸 {len(s_on)}→{len(s_off)}')
    _, s_eta = cells({'hud_lanes_strip': '1', 'hud_strip_info': '1', 'hud_eta_off': '1'}, 'round 2 1 0 0')
    check('ETA 보기 끔: 차선 칸 정보 줄(다음 턴·도착시간·남은거리) 없음', s_on and not s_eta, f'{len(s_on)}→{len(s_eta)}')
    def road(sw, d):
        rig.switches(sw)
        return [l for l in rig.run('mode 0', 'reread', 'viewopt', f'compose {d}') if l.startswith('ROAD ')]
    e_on, e_near, e_off, n_on, n_off = (road({}, 1500), road({}, 300), road({'hud_eta_off': '1'}, 1500),
                                        road({'hud_next': '1'}, 300), road({'hud_next': '1', 'hud_eta_off': '1'}, 300))
    check('ETA 보기: 켜면 턴이 1 km 넘게 남았을 때 2번 칸 남은거리·도착시간(가까우면 길 이름), 끄면 늘 길 이름',
          e_on and '4.3km' in e_on[0] and '16:32' in e_on[0] and e_near == ['ROAD Main'] and e_off == ['ROAD Main'], f'{e_on} {e_near} {e_off}')
    st_on = {'hud_lanes_strip': '1', 'hud_strip_info': '1'}
    s_free, s_lane, s_laneoff = (road(st_on, 1500), road(st_on, '1500 4'), road(dict(st_on, hud_lanes_off='1'), '1500 4'))
    s_next, s_next_lane = road(dict(st_on, hud_next='1'), 300), road(dict(st_on, hud_next='1'), '300 4')
    check('다음 턴: 차선 칸을 쓰면 2번 칸에 안 붙음(차선이 있어도, v1.6.44)', s_next == ['ROAD Main'] and s_next_lane == ['ROAD Main'],
          f'{s_next} {s_next_lane}')
    s_noinfo = road({'hud_lanes_strip': '1'}, 1500)
    check('ETA 자리: 정보 줄이 켜지면 2번 칸은 길 이름, 꺼지면(기본, v1.6.45) 턴 1 km 밖에서 2번 칸에 남은거리·도착시간',
          s_free == ['ROAD Main'] and s_lane == ['ROAD Main'] and s_laneoff == ['ROAD Main'] and s_noinfo and '4.3km' in s_noinfo[0], f'{s_free} {s_lane} {s_laneoff} {s_noinfo}')
    check('ETA 보기 끔: 길 이름 앞 다음 턴(hud_next)도 안 보임', n_on and '1.4km' in n_on[0] and n_off == ['ROAD Main'], f'{n_on} {n_off}')
    p_l, s_l = cells({'hud_lanes_strip': '1', 'hud_strip_info': '1'}, 'round 2 1 4 1')
    p_lo, s_lo = cells({'hud_lanes_strip': '1', 'hud_strip_info': '1', 'hud_lanes_off': '1'}, 'round 2 1 4 1')
    check('차선 안내 끔: 차선 칸에 차선 대신 정보 줄(차선 없을 때와 같음)', len(s_l) == 4 and len(s_lo) == len(s_on), f'{len(s_l)}→{len(s_lo)}')
    p_in, _ = cells({}, 'round 2 1 4 1')
    p_ino, _ = cells({'hud_lanes_off': '1'}, 'round 2 1 4 1')
    check('차선 안내 끔(차선 칸 안 씀): 그림 칸 차선 없이 턴 그림만 72 px', len(p_ino) < len(p_in) and max(q[4] for q in p_ino) - min(q[2] for q in p_ino) >= 60,
          f'{len(p_in)}→{len(p_ino)}')
    rig.switches({})

    # 15. 실차 12/10: 계기판이 우리 글자 답을 내비(200d)에게도 복사 → 덮임으로 오인해 5초마다 다시 그림(hud_mirror)
    rig.switches({})
    ans = '000300003200' + '2e00' + '3400' + '0000'  # handle 3 "2.4"
    out = rig.run('mode 0', 'reread', 'clock 1000', 'cover', f'msg 82 0 0101 205b 210 d {ans}', 'cover', f'msg 82 0 0101 200d 210 d {ans}', 'cover',
                  'msg 82 0 0101 200d 210 d 0003000033002e00350000', 'cover')
    cv = [l for l in out if l.startswith('COVER')]
    check('계기판의 복사본(우리 답과 같은 내용, 200d 로)은 덮임 아님, 다른 내용은 덮임', cv == ['COVER 0', 'COVER 0', 'COVER 0', 'COVER 1'], str(cv))
    # 15b. 실차 12/13(CarPlay 로그 rghook-org-musthav, 덮임 228번): 계기판은 우리 글자 칸(0x210) 답의 복사본을 200d 로 우리 답보다
    #      먼저 보내고, 내용은 [칸][00] 3바이트뿐. 우리가 보낸 수만큼은 우리 것(v1.6.68), 안 보냈는데 온 답(순정 경고)은 덮임.
    out = rig.run('mode 0', 'reread', 'clock 1000', 'round 2 1 4 1', 'clock 6000', 'cover', 'msg 82 0 0101 200d 210 d 000300', 'cover',
                  'msg 82 0 0101 200d 210 d 000300', 'cover', 'clock 30000', 'round 2 1 4 1', 'cover', 'clock 47000',
                  'msg 82 0 0101 200d 210 d 000200', 'cover')
    cv = [l for l in out if l.startswith('COVER')]
    check('글자 칸 답 복사본([칸][00], 우리 답보다 먼저): 보낸 만큼은 덮임 아님, 더 오면 덮임, 15초 지난 건 덮임',
          cv == ['COVER 0', 'COVER 0', 'COVER 1', 'COVER 0', 'COVER 1'], str(cv))
    # 16. 차선 칸 차선: 위 3줄 비우고 14줄(y 76..89), 추천 차선은 hud_lane_colour 색(기본 5)
    rig.switches({'hud_lanes_strip': '1'})
    out = rig.run('mode 0', 'minibox', 'reread', 'clock 1000', 'round 2 1 4 1')
    sp = [l.split() for l in out if l.startswith('POLY ') and l.split()[-1] in ('9', '10')]
    cols = {l.split()[2] for l in out if l.startswith('COL ') and l.split()[1] in ('9', '10')}
    check('차선 칸 차선: y 74..89 안(맨 위 1줄 비움, v1.6.53)', sp and min(int(q[3]) for q in sp) >= 74 and max(int(q[5]) for q in sp) <= 89,
          str([(q[3], q[5]) for q in sp][:4]))
    check('차선 칸 차선: 추천 차선은 색 5(낮 초록·밤 주황), 나머지 회색 3', '5' in cols and '3' in cols, str(cols))
    rig.switches({})

    # 17. v1.6.61 실차 12/13: 차선 칸 NOT NORMAL 의 O·R·A(구멍 글자)가 안 나옴 = 작은 크기 키홀이 꼬임 → 픽셀 표(hud_font_px)
    rig.switches({'hud_adas': '1', 'hud_adas_oem': '1', 'hud_lanes_strip': '1', 'hud_offstrip': '1'})
    out = rig.run('mode 0', 'minibox', 'reread', 'offopt', 'clock 1000', c17(37.5, 127.0, 90, 30), 'clock 1100', 'offstep')
    sp = strip_pts(out)
    check('NOT NORMAL: 9글자 모두, 꼬인 다각형 없음(구멍 글자 O·O·R 포함)', len(sp) == 9 and not any(tangled(q) for q in sp),
          f'{len(sp)} {[len(q) for q in sp]} {[i for i, q in enumerate(sp) if tangled(q)]}')
    # v1.6.64: hud_offstrip 2 = BIG LOVE(7글자), 같은 높이·가운데, 꼬임 없음
    rig.switches({'hud_adas': '1', 'hud_adas_oem': '1', 'hud_lanes_strip': '1', 'hud_offstrip': '2'})
    out = rig.run('mode 0', 'minibox', 'reread', 'offopt', 'clock 1000', c17(37.5, 127.0, 90, 30), 'clock 1100', 'offstep')
    bl = strip_pts(out)
    bx = [p[0] for q in bl for p in q]
    check('hud_offstrip 2: BIG LOVE 7글자, 꼬인 다각형 없음, NOT NORMAL 과 같은 높이·칸 가운데',
          len(bl) == 7 and not any(tangled(q) for q in bl) and bl and sp
          and (min(p[1] for q in bl for p in q), max(p[1] for q in bl for p in q)) == (min(p[1] for q in sp for p in q), max(p[1] for q in sp for p in q))
          and abs((min(bx) + max(bx)) - 184) <= 4, f'{len(bl)} {min(bx) if bx else None}..{max(bx) if bx else None}')
    rig.switches({'hud_lanes_strip': '1'})
    bad = []
    for ds in ('50m', '850m', '999m', '1.4km', '12.5km', '608m', '0.9km'):
        out = rig.run('mode 0', 'minibox', 'reread', 'clock 1000', f'nexts {ds}', 'dists 400 m', 'round 2 1 0 0 Main 400')
        sp = strip_pts(out)
        if not sp or any(tangled(q) for q in sp):
            bad.append((ds, len(sp)))
    check('차선 칸 다음 턴 거리 숫자: 꼬인 다각형 없음(0 4 6 8 9 포함)', not bad, str(bad))
    rig.switches({})

    # 18. v1.6.63 실차 12/13: MINI 계기판은 꼭짓점이 겹친 다각형(연달은 같은 점·뾰족·키홀)을 받기만 하고 안 그림 → hud_poly_clean
    rig.switches(dict(BASE))
    dup = []
    for t in (3, 30, 6, 4, 47, 2):
        out = rig.run('mode 0', 'minibox', 'reread', 'clock 1000', f'round {t} 1 4 1 Main 300')
        for l in out:
            if l.startswith('PTS '):
                pts = [tuple(int(v) for v in x.split(',')) for x in l.split()[3:]]
                if len(set(pts)) != len(pts) or tangled(pts):
                    dup.append((t, l.split()[1], len(pts)))
    rig.switches({})
    check('어느 그림에도 꼭짓점 겹친(또는 꼬인) 다각형 없음(직진·회전교차로·유턴·단속 링·숫자)', not dup, str(dup[:5]))

    # 20. v1.6.67 구간단속 그림 칸(경로 없음): 카메라 + 평균, 보이는 폭 미측정이라 x 30..105 안, 세 자리 평균도
    rig.switches({k: v for k, v in BASE.items() if k != 'hud_adas_gps'})
    spans = []
    for avg, lim in ((59, 80), (105, 100)):
        rig.switches({**{k: v for k, v in BASE.items() if k != 'hud_adas_gps'}, 'hud_adas_oem': '1', 'hud_adas_section': f'1 {avg} 300 {lim}'})
        out = rig.run('mode 0', 'minibox', 'reread', 'offopt', 'clock 1000', c17(37.5, 127.0, 0, 45), 'clock 1100', 'offadas')
        pp = [[tuple(int(v) for v in x.split(',')) for x in l.split()[3:]] for l in out if l.startswith('PTS ') and l.split()[1] in ('5', '6', '7', '8')]
        xs = [p[0] for q in pp if max(p[1] for p in q) <= 72 for p in q]  # 그림 칸(높이 72) 안의 다각형만
        spans.append((avg, min(xs) if xs else None, max(xs) if xs else None))
    rig.switches({})
    check('구간단속 그림(카메라 + 평균 59·105): x 30..105 안', all(a is not None and a >= 30 and b <= 105 for _, a, b in spans), str(spans))

    # 19. v1.6.65 실차 12/13 부산 번영로 북쪽(전국 DB): 진짜 구간 시작이 '끝이 뒤에 있음'으로 버려지고(자료 길이 1000 m < 실제 1.6 km),
    #     길이 0 시작점에서 짧은 가짜 구간이 잡혔다 → 한 구간으로 끝점까지
    import math as _m
    rig.switches({'hud_adas': '1', 'hud_adas_oem': '1'})
    shutil.copy(REPO / 'tools' / 'adas' / 'data' / 'cameras.bin', rig.dir / 'sw' / 'cameras.bin')
    trk = [(35.22429, 129.11753, 67), (35.22927, 129.11743, 58), (35.23384, 129.11579, 61), (35.23782, 129.11218, 62),
           (35.24193, 129.10954, 55), (35.24640, 129.10815, 60), (35.24880, 129.10418, 50), (35.24933, 129.09939, 47)]
    cmds, tm = ['mode 0', 'minibox', 'reread', 'offopt'], 1000
    for a, b in zip(trk, trk[1:]):
        hd = (_m.degrees(_m.atan2((b[1] - a[1]) * _m.cos(_m.radians(35.2)), b[0] - a[0])) + 360) % 360
        for k in range(30):
            tm += 1000
            cmds += [f'clock {tm}', c17(a[0] + (b[0] - a[0]) * k / 30, a[1] + (b[1] - a[1]) * k / 30, hd, a[2]), f'clock {tm + 10}', 'round 2 1 0 0 Main 900']
    out = rig.run(*cmds)
    ent = [l for l in out if 'zone entered' in l]
    left = [l for l in out if 'zone left' in l]
    check('번영로 북쪽(전국 DB): 구간 한 번 진입(제한 80), 끝점까지 1.5 km 넘게', len(ent) == 1 and 'limit 80' in ent[0] and len(left) == 1
          and int(left[0].split('left (')[1].split(' m')[0]) > 1500, str(ent + left)[:300])
    rig.switches({})

    print('\n결과:', '전부 통과' if not FAIL else f'{len(FAIL)}개 실패: {FAIL}')
    sys.exit(1 if FAIL else 0)


if __name__ == '__main__':
    main()
