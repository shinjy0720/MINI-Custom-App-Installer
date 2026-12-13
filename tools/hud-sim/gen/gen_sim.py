#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
시뮬레이터(tools/hud-sim/index.html)를 지금 빌드의 렌더러 출력으로 다시 만든다.

  python3 tools/hud-sim/gen/gen_sim.py <패치 적용된 nbtevo-carplay-advanced 폴더> <버전>

1) QA 하네스(tools/qa/hud-target-test.py 의 harness())에 다각형·색·글자 출력을 더해 PC 용으로 컴파일
2) 상황마다(턴 15종, 카메라·구간, 차로 1~8 × 모양 3, 다음 턴 4 × 거리 7, 출발·도착·경로 없음 등) 돌려 다각형을 모음
3) template.html 의 __DATA__ / __VER__ 를 채워 ../index.html 에 씀
필요: clang++, 카메라 데모 DB(tools/adas/build_camera_db.py --demo).
"""
import importlib.util, json, shutil, subprocess, sys, tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[2]


def build_harness(root, d):
    spec = importlib.util.spec_from_file_location('qa', REPO / 'tools/qa/hud-target-test.py')
    q = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(q)
    h = q.harness(root)
    rep = [  # (찾을 것, 바꿀 것) — 하네스에 출력 추가
        ('  if (fkt == 0x204 && n >= 39)',
         '  if (fkt == 0x220) printf("CLR %u\\n", (unsigned)(p[36] << 8 | p[37]));\n'
         '  if (fkt == 0x210 && n > 39) { printf("U8 %u ", (unsigned)(p[36] << 8 | p[37])); for (unsigned i = 39; i + 1 < n && (p[i] || p[i+1]); i += 2) '
         '{ unsigned c = p[i] << 8 | p[i+1]; if (c < 0x80) putchar(c); else if (c < 0x800) { putchar(0xc0 | c >> 6); putchar(0x80 | (c & 63)); } '
         'else { putchar(0xe0 | c >> 12); putchar(0x80 | ((c >> 6) & 63)); putchar(0x80 | (c & 63)); } } printf("\\n"); }\n'
         '  if (fkt == 0x204 && n >= 39)'),
        ('strcpy(g.nStr, t_nexts[0] ? t_nexts : "1.4km"); g.hasNext = true; g.nType = 1;',
         'strcpy(g.nStr, t_nStr); g.hasNext = true; g.nType = t_nType; g.angle = t_angle;'),
        ('static char g_dsOv[32], t_nexts[32];', 'static char g_dsOv[32], t_nexts[32]; unsigned t_nType = 1; char t_nStr[16] = "850m"; int t_angle = 0;'),
        ('    else if (!strcmp(cmd, "camheld"))',
         '    else if (!strcmp(cmd, "offadas")) { if (offAdasWanted()) offAdasRound(0); else printf("NOADAS\\n"); }\n'
         '    else if (!strcmp(cmd, "ntype")) { t_nType = a; sscanf(line, "%*s %*u %15s", t_nStr); }\n'
         '    else if (!strcmp(cmd, "angle")) sscanf(line, "%*s %d", &t_angle);\n'
         '    else if (!strcmp(cmd, "camheld"))'),
    ]
    for a, b in rep:
        if h.count(a) < 1:
            raise SystemExit('하네스에 없음: ' + a[:60])
        h = h.replace(a, b, 1)
    (d / 'h.cpp').write_text(h)
    subprocess.run(['clang++', '-std=c++11', '-w', '-DHUD_FAKE_CLOCK', '-DHUD_SWITCHES="%s/sw/"' % d, '-DHUD_PPS="%s/rg"' % d,
                    '-DHUD_POS="%s/pos"' % d, '-I', str(root), '-I', str(root / 'src'), '-o', str(d / 'h'), str(d / 'h.cpp')], check=True)


def c17(lat, lon, hdg, kmh, fix=4):  # 순정 GPS 메시지(52/00 c17)
    la = int(round(lat / 360 * 2**32)) & 0xffffffff
    lo = int(round(lon / 360 * 2**32)) & 0xffffffff
    hv = int(round((360 - hdg) % 360 * 65536 / 360)) & 0xffff
    sp = int(kmh * 100000 / 3600)
    return 'msg 52 0 200d 2022 c17 c ' + (lo.to_bytes(4, 'big') + la.to_bytes(4, 'big') + bytes([fix, 0, 0, 0]) + sp.to_bytes(2, 'big')
                                          + hv.to_bytes(2, 'big') + bytes(8)).hex()


def drive(kmh, final, n=45, lat0=37.6005):  # 데모 DB 구간단속 시작점(37.6015)으로 북쪽 주행
    cmds, lat = [], lat0
    for s in range(n):
        cmds += [f'clock {2000 + s * 1000}', c17(lat, 126.978, 0, kmh)] + (final if isinstance(final, list) else [final])
        lat += kmh / 3.6 / 111000
    return cmds


class Runner:
    def __init__(self, d):
        self.d = d

    def run(self, cmds, sw=None):
        swd = self.d / 'sw'
        shutil.rmtree(swd, ignore_errors=True)
        swd.mkdir()
        subprocess.run([sys.executable, '-I', str(REPO / 'tools/adas/build_camera_db.py'), '--demo', '--out', str(swd / 'cameras.bin')],
                       check=True, capture_output=True)
        base = {'hud_lanes_strip': '1', 'hud_adas': '1', 'hud_adas_oem': '1', 'hud_bar': '1'}
        base.update(sw or {})
        for k, v in base.items():
            (swd / k).write_text(v + '\n')
        out = subprocess.run([str(self.d / 'h')], input='\n'.join(['mode 0', 'minibox', 'reread', 'viewopt', 'clock 1000'] + cmds) + '\n',
                             capture_output=True, text=True, errors='replace').stdout.splitlines()
        P, col, T, bar, vis = {}, {}, {}, None, {}
        for l in out:
            if l.startswith('CLR '):
                P[int(l.split()[1])] = []
            elif l.startswith('COL '):
                _, hh, cc = l.split()
                col[int(hh)] = int(cc)
            elif l.startswith('PTS '):
                ps = l.split()
                hh = int(ps[1])
                P.setdefault(hh, []).append([col.get(hh, 4), [list(map(int, x.split(','))) for x in ps[3:]]])  # PTS 칸 번호 점들
            elif l.startswith('U8 '):
                p = l.split(' ', 2)
                T[p[1]] = p[2] if len(p) > 2 else ''
            elif l.startswith('POT '):
                bar = int(l.split()[2])
            elif l.startswith('VIS '):
                vis[int(l.split()[1])] = int(l.split()[2])
        if vis.get(22) == 0:
            bar = None
        pic = [x for hh in (5, 6, 7, 8) for x in P.get(hh, [])]
        strip = [x for hh in (9, 10) for x in P.get(hh, [])]
        return {'p': pic, 's': strip, 't': T, 'bar': bar}


TURNS = [(2, '우회전'), (1, '좌회전'), (3, '직진'), (50, '오른쪽 비스듬히'), (49, '왼쪽 비스듬히'), (48, '오른쪽 급회전'), (47, '왼쪽 급회전'),
         (14, '오른쪽 갈림길'), (13, '왼쪽 갈림길'), (4, '유턴'), (8, '진출(오른쪽)'), (22, '진출(왼쪽)'), (9, '합류'), (15, '페리'),
         # 회전교차로: 출구 방향(시계 기준 각도, + 오른쪽 · - 왼쪽 · 0 직진) — AA 는 exit_angle 로, CarPlay 는 maneuver_exit_angle 로 옴
         ('30@30', '회전교차로 1시'), ('30@90', '회전교차로 3시'), ('30@150', '회전교차로 5시'), ('30@0', '회전교차로 12시(직진)'),
         ('30@-150', '회전교차로 7시'), ('30@-90', '회전교차로 9시'), ('30@-30', '회전교차로 11시'), (19, '회전교차로 유턴'),
         (6, '회전교차로 진입'), (7, '회전교차로 나감')]
OFFART = [(0, '나침반'), (1, 'MINI'), (2, 'MINI S'), (3, 'MINI JCW')]
OFFSTRIP = [(0, '방위표'), (1, 'NOT NORMAL'), (2, 'BIG LOVE')]
NTURNS = [(1, '좌회전'), (2, '우회전'), (5, '직진'), (4, '유턴')]
NDISTS = ['150m', '300m', '500m', '850m', '1.2km', '2.6km', '5.0km']


def collect(r):
    cam = [c17(37.5695, 126.978, 0, 60), 'clock 1200']
    D = {'turns': TURNS, 'nturns': NTURNS, 'ndists': NDISTS, 'pic': {}, 'cam': {}, 'sec': {}, 'lanes': {}, 'next': {}, 'misc': {}}
    fast = [c17(37.5695, 126.978, 0, 95), 'clock 1200']  # 카메라 제한 넘김 → 화살표 주황(hud_arrow_warn)
    D['camover'] = {}
    for t, _ in TURNS:
        ty, _, an = str(t).partition('@')
        rd = [f'angle {an or 0}', f'round {ty} 1 0 0 Main 300']
        rf = [f'angle {an or 0}', f'round {ty} 1 0 0 Main 900']
        D['pic'][t] = r.run(rd)['p']
        D['cam'][t] = r.run(cam + rf)
        D['camover'][t] = r.run(fast + rf)
        D['sec'][t] = r.run(drive(105, rf))
    for nl in range(1, 9):
        for w in (1, 2, 3):
            D['lanes'][f'{nl}_{w}'] = r.run([f'round 2 1 {nl} {w} Main 150'])['s']
    for t, _ in NTURNS:
        for s in NDISTS:
            D['next'][f'{t}_{s}'] = r.run([f'ntype {t} {s}', 'round 2 1 0 0 Main 300'])['s']
    pos = 'msg 52 0 200d 2022 27b c ' + '02' + '서울특별시\n동작구\n상도동\n상도로'.encode().hex() + '00'
    M = D['misc']
    M['start'] = r.run(['round 11 0 0 0 Main 50'])
    M['arrive'] = r.run(['round 12 9 0 0 Main 80'])
    M['arriveL'] = r.run(['round 24 9 0 0 Main 80'])
    M['arriveR'] = r.run(['round 25 9 0 0 Main 80'])
    M['noroute'] = r.run([pos, c17(37.5, 127.0, 45, 40), 'clock 1300', 'songstep', 'offstep'])
    D['offart'], D['offstrip'], D['nr'] = OFFART, OFFSTRIP, {}
    for a, _ in OFFART:
        for k, _ in OFFSTRIP:
            D['nr'][f'{a}_{k}'] = r.run([pos, c17(37.5, 127.0, 45, 40), 'clock 1300', 'offopt', 'offstep'],
                                        {'hud_offart': str(a), 'hud_offstrip': str(k)})
    M['noroute_cam'] = r.run(cam + ['offadas'])
    M['noroute_sec'] = r.run(drive(95, 'offadas'))
    return D


def main():
    if len(sys.argv) != 3:
        raise SystemExit('usage: gen_sim.py <patched nbtevo-carplay-advanced> <version>')
    root, ver = Path(sys.argv[1]).resolve(), sys.argv[2]
    with tempfile.TemporaryDirectory() as td:
        d = Path(td)
        build_harness(root, d)
        D = collect(Runner(d))
    data = json.dumps(D, ensure_ascii=False, separators=(',', ':'))
    t = (HERE / 'template.html').read_text(encoding='utf-8')
    out = HERE.parent / 'index.html'
    out.write_text(t.replace('__DATA__', data).replace('__VER__', ver), encoding='utf-8')
    print(f'{out} ({out.stat().st_size:,} bytes, v{ver})')


if __name__ == '__main__':
    main()
