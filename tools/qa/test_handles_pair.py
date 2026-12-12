#!/usr/bin/env python3
"""hud_handles_pair (patch/hud_handles_pair.py) 시험: 패치된 <upstream>/src/hudhandles.h 를 호스트용으로 빌드.
실차 AA 로그(2026-12-12): 순정 내비가 그림 칸만 다시 추가(5,6,9,10,7,8) → 예전엔 10/7 로 배워 차선 칸과 겹침.
사용법: python3 test_handles_pair.py <upstream_root>"""
import subprocess, sys, tempfile
from pathlib import Path

SRC = Path(sys.argv[1]) / 'src'
H = r'''
#include <stdio.h>
#include <string.h>
#include "hudhandles.h"
static unsigned hx(const char *s, unsigned char *o) { unsigned n = 0, v; int k; while (sscanf(s, "%x%n", &v, &k) == 1) { o[n++] = (unsigned char)v; s += k; } return n; }
int main() {
  hudh::Learner L; L.reset(); char line[256];
  while (fgets(line, sizeof line, stdin)) {
    unsigned char b[64]; unsigned n = hx(line + 2, b);
    if (line[0] == 'a') { if (L.added(b, n)) puts("COMPLETE"); }
    else if (line[0] == 'p') { hudh::Map m; bool ok = hudh::parse(line + 2, m); char t[64] = "\n"; if (ok) hudh::format(m, t, sizeof t); printf("PARSE %d %s", ok, t); }
    else if (line[0] == 'm') printf("MAP %d %u %u %u %u %u %u %u\n", L.complete(), L.m.frame, L.m.street, L.m.dist, L.m.unit, L.m.bufA, L.m.bufB, L.m.bar);
  }
}
'''
def a(item, kind, f=1): return 'a 00 %02x 00 %02x 01 00 %02x' % (f, item, kind)
# 이 차(MINI F54 실차): 글자 칸 먼저, 그다음 그림 5,6,9,10,7,8, 막대 22
TEXTS = [a(2, 3), a(4, 2), a(3, 5)]
PICS = [a(5, 4), a(6, 4), a(9, 4), a(10, 4), a(7, 4), a(8, 4)]
BAR = ['a 00 01 00 16 0f 00 06']

with tempfile.TemporaryDirectory() as d:
    c = Path(d) / 'h.cpp'; c.write_text(H); exe = Path(d) / 'h'
    subprocess.run(['c++', '-std=c++11', '-I', str(SRC), '-o', str(exe), str(c)], check=True)
    run = lambda lines: subprocess.run([str(exe)], input='\n'.join(lines) + '\n', capture_output=True, text=True, check=True).stdout.splitlines()
    fails = 0
    def check(name, got, want):
        global fails
        ok = got == want
        fails += not ok
        print(('PASS ' if ok else 'FAIL ') + name + ('' if ok else f': {got!r} != {want!r}'))
    out = run(TEXTS + PICS + BAR + ['m'])
    check('처음 세팅 → 7/8', out[-1], 'MAP 1 1 2 3 4 7 8 22')
    out = run(TEXTS + PICS + BAR + PICS + BAR + ['m'])
    check('그림만 다시 세팅 → 그대로 7/8', out[-1], 'MAP 1 1 2 3 4 7 8 22')
    # 이전 세팅의 그림 하나를 이미 센 채로(하나 밀림) 시작 → 9/10, 10/7 같은 쌍은 배우지 않음
    out = run(TEXTS + [a(8, 4)] + PICS + ['m'])
    check('하나 밀려도 잘못된 쌍 안 배움', [l for l in out if l.startswith('MAP')][-1].split()[5:7] != ['10', '7'], True)
    check('하나 밀려도 9/10 안 배움', [l for l in out if l.startswith('MAP')][-1].split()[5:7] != ['9', '10'], True)
    out = run(['p 1 2 3 4 10 7 22', 'p 1 2 3 4 9 10 22', 'p 1 2 3 4 7 8 22', 'p 1 2 3 4 5 6', 'p 1 2 3 4 6 5'])
    check('파일 읽기', out, ['PARSE 1 1 2 3 4 7 8 22', 'PARSE 0 ', 'PARSE 1 1 2 3 4 7 8 22', 'PARSE 1 1 2 3 4 5 6 0', 'PARSE 1 1 2 3 4 5 6 0'])
    sys.exit(1 if fails else 0)
