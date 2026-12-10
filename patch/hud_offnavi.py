#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 순정 내비의 GPS·위치로 ADAS + 경로 없을 때 화면 + 곡 제목 + 순정 카메라 경고 때 HUD 양보(hud_offnavi). hud_art 다음(마지막).

PirouetteFlip/bmw-evo-id6-carplay-advanced-6wb(CPA_own 1.9, 커밋 7e1b2f6)에서 찾은 신호와 방식을 MINI 에 옮김:
  - 52/00 fkt c17 op c (순정 내비 → HMI, 약 1초마다): [0-3] 경도, [4-7] 위도(i32, 2^32 = 360도), [8] 04 = GPS 잡힘 / 02 = 마지막
    위치, [12-13] 속도 cm/s, [14-15] 진행 방향(방위 = 360 - v * 360 / 65536). → 우리 카메라·구간단속(ADAS)의 위치로(hud_adas_gps
    파일이 없을 때), 나침반의 방향으로, 주행 거리로.
  - 52/00 fkt 27b op c (동이나 도로가 바뀔 때): 02, "시 \n 구 \n 동 \n 도로", 00 → 경로 없을 때 "동 · 도로".
    HMI 의 메뉴 리스너(부팅부터)가 /dev/shmem/carplaymenu-pos 에 쓰고, mm-ipod 의 그리는 쪽은 자기가 받기 전까지 그 파일을 읽음.
  - e0/xx fkt 543 op c (시동 03 00 꺼짐 / 03 01 켜짐) → 주행 시간을 다시 0:00 부터.
  - 순정 카메라 경고: 순정 내비가 HUD 막대(227)에 남은 m 를 보내고 HUD 의 답이 우리에게도 보임(끝 바이트 00, 우리 막대는 02 로
    구별). 값이 오는 동안(안전장치 300초, 막대 신호 없이 c17 로 150 m 가면 끝) HUD 에 우리 것을 보내지 않고, 0 이 오면 끝(이어지는
    순정 글자는 hud_text_cover 가 4초 조용할 때까지 기다림). 순정 패널 전환 c07 00 26 00 17 02 도 경고 시작으로. 예전엔 다른 쪽
    글자가 15초 넘게 이어지면 양보를 포기했다(카메라 경고는 보통 그보다 김).
  - 곡: rghook.c 가 iAP2 NowPlayingUpdate(0x5001)의 제목·가수를 rg_song 으로 넘김 → 곡이 바뀌면 길 이름 칸에 "♬ 제목 - 가수" 5초.

경로 없을 때 화면(카플레이 길안내 없음): 2번 칸 "동 · 도로", 3번 칸 주행 시간 "0:05", 그림 칸에 나침반판(진행 방향이 위, 16방위,
시속 5km 미만이면 그대로, GPS 끊기면 회색), 차선 칸(hud_lanes_strip 켰을 때)에 방위띠 — 그 빌드의 나침반 그림(tools/art_pf/
hudcompass.h, HUD 셀 2·3)을 그 좌표 그대로. 카메라·구간단속이 있으면(ADAS) 나침반 대신 길안내 때와 같은 카메라 화면.

스위치(파일이 있으면 끔, 차 메뉴 HUD effects 의 체크 줄과 같음, 5초 안에 적용): hud_offnavi_off(동·도로·주행 시간),
hud_compass_off(나침반), hud_song_off(곡 제목). hud_cam_yield_off: 순정 카메라 경고 때 양보 안 함.

사용법: python3 hud_offnavi.py <src_dir>
"""
import os
import shutil
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ART = os.path.join(HERE, "..", "tools", "art_pf")


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_offnavi] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


INC_OLD = '#include "hudartpx.h"\n'
INC_NEW = INC_OLD + '#include "hudcompass.h"  // MINI: hud_offnavi — 경로 없을 때 나침반(PirouetteFlip tools/art/compass_px.py)\n'

# ---- onData 앞: 순정 내비의 위치·GPS·시동, 카메라 경고 ----
RX_ANCHOR = "void onData(void *, void *is) {"
RX = r'''// ===== MINI: hud_offnavi — 순정 내비의 위치(27b)·GPS(c17)·시동(543)·카메라 경고 (PirouetteFlip CPA_own 1.9) =====
#ifndef HUD_POS
#define HUD_POS "/dev/shmem/carplaymenu-pos"
#endif
const char *const kPosFile = HUD_POS;
const u32 kPosF = 6, kPosL = 64;
struct PosTexts {
  u32 n;
  char f[6][64];
};
PosTexts g_pos;
volatile u32 g_posSeq, g_posWrite;
volatile bool g_posOwn;
volatile u32 g_posLines;
bool posSame(const PosTexts &a, const PosTexts &b) {
  if (a.n != b.n)
    return false;
  for (u32 i = 0; i < a.n; i++)
    for (u32 j = 0; j < kPosL; j++) {
      if (a.f[i][j] != b.f[i][j])
        return false;
      if (!a.f[i][j])
        break;
    }
  return true;
}
void posSet(const PosTexts &t) {
  if (posSame(t, g_pos))
    return;
  __sync_fetch_and_add(&g_posWrite, 1);
  g_pos = t;
  __sync_fetch_and_add(&g_posWrite, 1);
  __sync_fetch_and_add(&g_posSeq, 1);
}
bool posSnap(PosTexts &t, u32 &seq) {
  for (int k = 0; k < 50; k++) {
    u32 w = g_posWrite, sq = g_posSeq;
    if (w & 1)
      continue;
    t = g_pos;
    if (w == g_posWrite) {
      seq = sq;
      return sq != 0;
    }
  }
  return false;
}
void posField(char *o, const u8 *a, u32 n) {  // UTF-8, 글자 시작에서 자름, 제어 문자 뺌
  u32 k = 0;
  for (u32 i = 0; i < n && k + 1 < kPosL; i++) {
    u8 c = a[i];
    if (c < 0x20)
      continue;
    if ((c & 0xc0) != 0x80) {
      u32 len = c >= 0xf0 ? 4 : c >= 0xe0 ? 3 : c >= 0xc0 ? 2 : 1;
      if (k + len + 1 > kPosL)
        break;
    }
    o[k++] = (char)c;
  }
  o[k] = 0;
}
void posWriteFile(const PosTexts &t) {
  char b[6 * 65 + 16];
  u32 n = 0;
  const char *h = "pos1\n";
  while (*h)
    b[n++] = *h++;
  for (u32 i = 0; i < t.n; i++) {
    for (const char *q = t.f[i]; *q && n + 3 < sizeof b; q++)
      b[n++] = *q;
    b[n++] = '\n';
  }
  b[n++] = '.';
  b[n++] = '\n';
#if defined(O_CREAT)
  int fd = open(kPosFile, O_WRONLY | O_CREAT | O_TRUNC, 0666);
#elif defined(__arm__)
  int fd = open(kPosFile, 0x301 /* QNX: O_WRONLY | O_CREAT | O_TRUNC */, 0666);
#else
  int fd = open(kPosFile, 0x241 /* 호스트 시험(Linux) */, 0666);
#endif
  if (fd < 0)
    return;
  long w = write(fd, b, n);
  (void)w;
  close(fd);
}
bool posReadFile(PosTexts &t) {
  int fd = open(kPosFile, 0);
  if (fd < 0)
    return false;
  char b[6 * 65 + 16];
  long n = read(fd, b, sizeof b - 1);
  close(fd);
  if (n < 7 || b[0] != 'p' || b[1] != 'o' || b[2] != 's' || b[3] != '1' || b[4] != '\n')
    return false;
  if (b[n - 1] != '\n' || b[n - 2] != '.' || b[n - 3] != '\n')
    return false;
  for (u32 i = 0; i < sizeof t; i++)
    ((char *)&t)[i] = 0;
  long i = 5;
  while (i < n - 2 && t.n < kPosF) {
    long e = i;
    while (e < n && b[e] != '\n')
      e++;
    posField(t.f[t.n++], (const u8 *)b + i, (u32)(e - i));
    i = e + 1;
  }
  return true;
}
void posSeen(const u8 *d, u32 n) {  // 52/00 27b op c
  if (!n || d[0] != 0x02)
    return;
  PosTexts t;
  for (u32 i = 0; i < sizeof t; i++)
    ((char *)&t)[i] = 0;
  u32 e = 1;
  while (e < n && d[e])
    e++;
  for (u32 i = 1; i < e && t.n < kPosF;) {
    u32 j = i;
    while (j < e && d[j] != 0x0a)
      j++;
    posField(t.f[t.n++], d + i, j - i);
    i = j + 1;
  }
  g_posOwn = true;
  bool changed = !posSame(t, g_pos);
  posSet(t);
  if (changed && g_log && g_posLines < 3000) {
    g_posLines++;
    char m[6 * 66 + 80];
    int k = snprintf(m, sizeof m, "CarPlayMenu: HUD: position (52/00 27b):");
    for (u32 i = 0; i < t.n && k > 0 && (u32)k < sizeof m; i++)
      k += snprintf(m + k, sizeof m - (u32)k, "%s %s", i ? " |" : "", t.f[i]);
    g_log(m);
  }
  static bool wrote;
  if (g_listenOnly && (changed || !wrote)) {  // 메뉴 리스너만 파일에 씀(mm-ipod 는 읽기만)
    posWriteFile(t);
    wrote = true;
  }
}
// 순정 GPS(c17)
volatile u32 g_gpsMs, g_gpsFix, g_gpsSpd, g_gpsHdg, g_odoCm, g_gpsSeenN;
volatile int g_gpsLat, g_gpsLon;  // i32, 2^32 = 360도
inline bool gpsLive() {
  u32 t = g_gpsMs;
  return t && nowMs() - t < 3000;
}
void gpsSeen(const u8 *d, u32 n) {
  if (n < 16)
    return;
  u32 now = nowMs() ? nowMs() : 1;
  u32 spd = (u32)(d[12] << 8 | d[13]), raw = (u32)(d[14] << 8 | d[15]);
  u32 hdg = (3600 - ((raw * 3600u) >> 16)) % 3600u;
  u32 last = g_gpsMs;
  if (last && now - last <= 3000)
    g_odoCm += (g_gpsSpd + spd) * (now - last) / 2000u;
  g_gpsSpd = spd;
  g_gpsHdg = hdg;
  g_gpsLon = (int)((u32)d[0] << 24 | d[1] << 16 | d[2] << 8 | d[3]);
  g_gpsLat = (int)((u32)d[4] << 24 | d[5] << 16 | d[6] << 8 | d[7]);
  // 실차(v1.6.40): 부팅 직후 첫 c17 이 "fix 04" 인데 위치가 0,0(방향 90) — 위치 없음으로 본다
  g_gpsFix = (g_gpsLat == 0 && g_gpsLon == 0) ? 0 : d[8];
  g_gpsMs = now;
  u32 c = ++g_gpsSeenN;
  if (g_log && (c == 1 || (c <= 3000 && c % 30 == 0))) {  // 처음 + 30번에 한 번
    int la = (int)(((long long)g_gpsLat * 36000000LL) >> 32), lo = (int)(((long long)g_gpsLon * 36000000LL) >> 32);
    char m[180];
    snprintf(m, sizeof m, "CarPlayMenu: HUD: GPS (52/00 c17) #%u fix %02x %u km/h heading %u.%u odo %u m at %d.%05d %d.%05d", c,
             d[8], spd * 36u / 1000u, hdg / 10, hdg % 10, g_odoCm / 100u, la / 100000, (la < 0 ? -la : la) % 100000, lo / 100000,
             (lo < 0 ? -lo : lo) % 100000);
    g_log(m);
  }
}
// 위도·경도 1e-5 도(ADAS 의 hud_adas_gps 형식)
inline u32 gpsE5(int v) { return (u32)(int)(((long long)v * 36000000LL) >> 32); }
volatile u32 g_driveBase;
u8 g_ignWas = 0xff;
void ignSeen(const u8 *d, u32 n) {  // e0 543: [1] 01 켜짐 / 00 꺼짐
  if (n < 2)
    return;
  u8 on = d[1];
  if (on == 1 && g_ignWas == 0) {
    g_driveBase = nowMs();
    if (g_log)
      g_log("CarPlayMenu: HUD: ignition on again (e0 543): the driving time starts again");
  }
  g_ignWas = on;
}
// 순정 카메라 경고(막대 227 의 답, c07): 값이 오는 동안 HUD 양보
volatile u32 g_camMs, g_camOdo, g_camSince, g_camCnt, g_camLast;
volatile bool g_camYieldOff;
const u32 kCamHoldMs = 300000, kCamMoveCm = 15000;
inline bool camHeld() {
  u32 b = g_camMs;
  if (!b || g_camYieldOff)
    return false;
  u32 now = nowMs();
  if (now - b >= kCamHoldMs)
    return false;
  // 막대 신호 없이 150 m 갔으면(카메라 길을 벗어남) 끝(서 있으면 유지)
  if (now - b > 3000 && gpsLive() && g_odoCm - g_camOdo > kCamMoveCm)
    return false;
  return true;
}
void camBar(u32 val, bool panel) {
  u32 now = nowMs() ? nowMs() : 1;
  if (val || panel) {
    if (!camHeld()) {
      g_camSince = now;
      g_camCnt = 0;
      if (g_log) {
        char m[160];
        snprintf(m, sizeof m, "CarPlayMenu: HUD: factory speed camera warning (%s %u m): the HUD waits until it is over",
                 panel ? "panel switch c07," : "distance bar", val);
        g_log(m);
      }
    }
    g_camCnt++;
    if (val)
      g_camLast = val;
    g_camMs = now;
    g_camOdo = g_odoCm;
  } else if (g_camMs) {
    g_camMs = 0;
    if (g_log)
      logf1("CarPlayMenu: HUD: factory speed camera warning over (the bar said 0 after %u answers): CarPlay draws again when its texts are quiet",
            g_camCnt);
  }
}
''' + RX_ANCHOR

HOOK_OLD = "    if (g_gpsLog && (fb == 0xCC || fb == 0x52 || fb == 0x05))  // MINI: hud_gps_log"
HOOK_NEW = """    if (fb == 0x52 && inst == 0 && op == 0xC && fkt == 0x27B)  // MINI: hud_offnavi — 순정 내비의 위치 글자
      posSeen(p + 32, an);
    if (fb == 0x52 && inst == 0 && op == 0xC && fkt == 0xC17)  // MINI: hud_offnavi — 순정 GPS
      gpsSeen(p + 32, an);
    if (fb == 0xe0 && fkt == 0x543 && op == 0xC)  // MINI: hud_offnavi — 시동(주행 시간)
      ignSeen(p + 32, an);
""" + HOOK_OLD

CAM_OLD = "    u32 varTag = rd32(p + 4), varVal = rd32(p + 8);\n"
CAM_NEW = CAM_OLD + """    {  // MINI: hud_offnavi — 순정 카메라 경고: HUD 가 순정 내비에 보낸 막대(227) 답(끝 바이트 00; 우리 것은 02), 패널 전환 c07
      bool nrm = varTag == 2 && !(varVal >= 4 && varVal <= 9);
      const u8 *dd = p + 32;
      if (op == kOpResultAck && nrm && src != g_self && dst != g_self && inst == g_inst && an >= 6) {
        if (fkt == 0x227 && !(an >= 7 && dd[6] == 0x02) && !isOurs(fkt, dd, an))
          camBar((u32)(dd[4] << 8 | dd[5]), false);
        else if (fkt == 0xC07 && an >= 5 && dd[0] == 0x00 && dd[1] == 0x26 && dd[4] == 0x02 && !isOurs(fkt, dd, an))
          camBar(0, true);
      }
    }
"""

# 우리 막대의 끝 바이트 02(순정 00 과 구별; 그 빌드: 표시는 같음)
BAR_OLD = "  d[6] = 0;"
BAR_NEW = "  d[6] = 2;  // MINI: hud_offnavi — 순정 막대(끝 00)와 구별(PirouetteFlip: 표시는 같음)"

# ADAS: hud_adas_gps 파일이 없으면 순정 GPS(c17, 잡혔을 때)
ADAS_OLD = "  int curSpeed = ng >= 4 ? (int)gp[3] : -1;\n"
ADAS_NEW = """  if (ng < 3 && gpsLive() && g_gpsFix == 4) {  // MINI: hud_offnavi — 순정 내비의 GPS(c17)
    gp[0] = gpsE5(g_gpsLat);
    gp[1] = gpsE5(g_gpsLon);
    gp[2] = g_gpsHdg / 10u;
    gp[3] = g_gpsSpd * 36u / 1000u;
    ng = 4;
  }
""" + ADAS_OLD

# ---- 워커 앞: 경로 없을 때 화면, 곡, 카메라 양보 ----
OFF_ANCHOR = "void *worker(void *) {"
OFF = r'''// ===== MINI: hud_offnavi — 옵션(5초마다), 곡 제목, 경로 없을 때 화면, 카메라 양보 =====
bool g_optAddr = true, g_optCompass = true, g_optSong = true;
void offOptRead() {
  bool a = !readSwitch("hud_offnavi_off", 0, 0), c = !readSwitch("hud_compass_off", 0, 0), s = !readSwitch("hud_song_off", 0, 0);
  bool y = readSwitch("hud_cam_yield_off", 0, 0);
  static bool said;
  if (said && a == g_optAddr && c == g_optCompass && s == g_optSong && y == g_camYieldOff)
    return;
  said = true;
  g_optAddr = a;
  g_optCompass = c;
  g_optSong = s;
  g_camYieldOff = y;
  if (g_log) {
    char m[200];
    snprintf(m, sizeof m, "CarPlayMenu: HUD: options: position off navi %u, compass %u, song title %u, yield to factory camera warnings %u",
             (u32)a, (u32)c, (u32)s, (u32)!y);
    g_log(m);
  }
}
// 곡: rghook.c 의 rg_song(제목, 가수, 크기, 바뀐 횟수) — mm-ipod(librghook-most)에서만, HMI 에는 없음
int (*g_song)(char *, char *, unsigned, unsigned *) = 0;
const u32 kSongMs = 5000;
u32 g_songUntil;
char g_songLine[160];
void songTidy(const char *in, char *o, u32 cap) {  // 괄호 부분(Feat. 등) 빼고 빈칸 정리
  u32 k = 0;
  int depth = 0;
  bool sp = false;
  for (const char *q = in; *q && k + 1 < cap; q++) {
    char c = *q;
    if (c == '(' || c == '[') {
      depth++;
      continue;
    }
    if ((c == ')' || c == ']') && depth) {
      depth--;
      continue;
    }
    if (depth)
      continue;
    if (c == ' ') {
      sp = k > 0;
      continue;
    }
    if (sp && k + 2 < cap)
      o[k++] = ' ';
    sp = false;
    o[k++] = c;
  }
  o[k] = 0;
  if (!k)
    copyS(o, cap, in);
}
const char *songStep() {  // 지금 보일 곡 줄(5초), 없으면 0
  static u32 seen;
  static bool init;
  if (!g_song)
    return 0;
  char t[128], a[128];
  unsigned seq = 0;
  int known = g_song(t, a, sizeof t, &seq);
  if (!init || !g_optSong) {
    init = true;
    seen = seq;
    g_songUntil = 0;
    return 0;
  }
  if (known && seq != seen) {
    seen = seq;
    char tt[128], aa[128];
    songTidy(t, tt, sizeof tt);
    songTidy(a, aa, sizeof aa);
    if (aa[0])
      snprintf(g_songLine, sizeof g_songLine, "\xe2\x99\xac %s - %s", tt, aa);  // "♬ 제목 - 가수"
    else
      snprintf(g_songLine, sizeof g_songLine, "\xe2\x99\xac %s", tt);
    u32 now = nowMs();
    g_songUntil = now + kSongMs ? now + kSongMs : 1;
    if (g_log) {
      char m[200];
      snprintf(m, sizeof m, "CarPlayMenu: HUD: song title for 5 s: %s", g_songLine);
      g_log(m);
    }
  }
  if (!g_songUntil)
    return 0;
  if ((int)(nowMs() - g_songUntil) >= 0) {
    g_songUntil = 0;
    return 0;
  }
  return g_songLine;
}
// 카메라 양보(워커): 순정 경고 동안 우리 것은 아무것도 안 보냄, 끝나면 전부 다시
bool g_offRedo;
bool camStep() {
  static bool was;
  bool h = camHeld();
  if (h && !was) {
    redrawSoon();
    g_offRedo = true;
  }
  if (!h && was) {
    g_barShown = false;  // 막대는 보이기 + 범위부터 다시
    g_offRedo = true;
    if (g_log)
      g_log("CarPlayMenu: HUD: factory camera warning hold over");
  }
  was = h;
  return h;
}
// 경로 없을 때 화면
bool g_offShown, g_offAdas;
int g_cmpDir = -1, g_cmpWant = -1;
bool g_cmpLost, g_cmpNight;
u16 cmpCellDraw(u16 h, int cell, int dir, bool lost, bool night, int ox, int oy) {  // 그 빌드 cmpCell(한 조각씩)
  const compass::Dir &D = compass::kDir[cell][dir & 15];
  int cur = -1;
  u16 idx = 1;
  static Pt q[kPolyPts];
  for (u32 i = 0; i < D.n && idx < 190; i++) {
    const compass::Piece &P = compass::kPiece[D.at + i];
    if (lost && P.flag == 1)
      continue;  // GPS 끊기면 바늘 없이
    // 색: 그 빌드 HUD 번호 → MINI(F54) 팔레트. N(8, MINI 에선 회색)은 주황 2, 밤엔 흰 6. GPS 끊기면 전부 회색 3
    int col = lost ? 3 : P.flag == 2 ? (night ? 6 : 2) : P.col == 8 ? 2 : P.col;
    if (col != cur) {
      callHB(kSetFillColor, h, (u8)col);
      cur = col;
    }
    u32 k = P.n <= kPolyPts ? P.n : kPolyPts;
    const short *pp = compass::kPts + 2 * P.at;
    for (u32 j = 0; j < k; j++) {
      q[j].x = (s16)(pp[2 * j] + ox);
      q[j].y = (s16)(pp[2 * j + 1] + oy);
    }
    sendFill(h, idx++, q, k);
  }
  return idx;
}
// 나침반 회색은 c17 이 10초 넘게 없거나 fix 가 04 가 아닐 때만(실차: 연결 직후 MOST 가 붐빌 때 3초 넘는 틈이 자주 생겨
// 회색↔흰색이 계속 바뀌며 다시 그렸음). ADAS 는 그대로 3초(gpsLive).
inline bool gpsRecent() {
  u32 t = g_gpsMs;
  return t && nowMs() - t < 10000;
}
void cmpPick(bool &lost) {
  lost = !gpsRecent() || g_gpsFix != 4;
  if (!gpsRecent()) {
    if (g_cmpWant < 0)
      g_cmpWant = 0;  // c17 전: 북쪽, 회색
    return;
  }
  u32 h = g_gpsHdg;
  int near = (int)(((h + 112) / 225u) & 15);
  u32 d = h > (u32)g_cmpWant * 225 ? h - (u32)g_cmpWant * 225 : (u32)g_cmpWant * 225 - h;
  d = d > 1800 ? 3600 - d : d;
  if (g_cmpWant < 0)
    g_cmpWant = near;
  else if (!lost && g_gpsSpd >= 139 && d > 112 + 30)  // 시속 5km 이상, 칸 경계를 3도 넘으면
    g_cmpWant = near;
}
void cmpDraw(int dir, bool lost, bool night) {
  u16 hidden = otherBuf(g_visible);
  callH(kRemoveAll, hidden);
  callHB(kSetLineWidth, hidden, 0);
  cmpCellDraw(hidden, 2, dir, lost, night, 24 + g_boxDx, g_boxDy);  // HUD 그림 셀(72x72, x 24..95)
  showBuf(g_visible, hidden);
  callH(kRemoveAll, g_visible);
  g_visible = hidden;
  if (g_strip) {  // 방위띠: 차선 칸(그 빌드 HUD 셀 3, y 73..89)
    u16 sh = g_stripVis, nx = sh == g_stripA ? g_stripB : g_stripA;
    callH(kRemoveAll, nx);
    callHB(kSetLineWidth, nx, 0);
    cmpCellDraw(nx, 3, dir, lost, night, 0, g_stripY0);
    switchVis(sh, nx);
    callHB(kSetVisibility, nx, 1);
    callHB(kSetVisibility, sh, 0);
    callH(kRemoveAll, sh);
    g_stripVis = nx;
  }
}
void cmpClear() {
  if (g_cmpDir < 0)
    return;
  callH(kRemoveAll, hBufA);
  callH(kRemoveAll, hBufB);
  if (g_strip) {
    callH(kRemoveAll, g_stripA);
    callH(kRemoveAll, g_stripB);
  }
  g_cmpDir = -1;
}
void hmText(u32 min, char *o, u32 cap) { snprintf(o, cap, "%u:%02u", min / 60u, min % 60u); }
void offText(const PosTexts &t, char *o, u32 cap) {  // "동 · 도로"(도로 없으면 동만)
  const char *dong = t.n >= 3 ? t.f[2] : "", *road = t.n >= 4 ? t.f[3] : "";
  if (*dong && *road)
    snprintf(o, cap, "%s \xc2\xb7 %s", dong, road);
  else
    snprintf(o, cap, "%s", *dong ? dong : road);
}
void offHide() {
  if (!g_offShown)
    return;
  cmpClear();
  callHB(kSetVisibility, hFrame, 0);
  setText(hStreet, "");
  setText(hDist, "");
  setText(hUnit, "");
  callHB(kSetVisibility, hStreet, 0);
  g_offShown = false;
  g_fresh = true;
  if (g_log)
    g_log("CarPlayMenu: HUD: position screen hidden");
}
void offStep(const char *song) {
  static u32 fileTick;
  if (!g_posOwn && ++fileTick % 2 == 1) {  // 직접 받기 전엔 메뉴 리스너가 쓴 파일
    PosTexts ft;
    if (posReadFile(ft))
      posSet(ft);
  }
  PosTexts t;
  u32 seq = 0;
  if (!posSnap(t, seq))
    for (u32 i = 0; i < sizeof t; i++)
      ((char *)&t)[i] = 0;
  char txt[200], drv[16];
  offText(t, txt, sizeof txt);
  hmText((nowMs() - g_driveBase) / 60000u, drv, sizeof drv);
  if (!g_optAddr)
    txt[0] = drv[0] = 0;
  if (song)
    copyS(txt, sizeof txt, song);
  static char shown[200], shownDrv[16];
  bool redo = g_offRedo || !g_offShown;
  g_offRedo = false;
  if (redo) {
    callH(kRemoveAll, hBufA);
    callH(kRemoveAll, hBufB);
    if (g_strip) {
      callH(kRemoveAll, g_stripA);
      callH(kRemoveAll, g_stripB);
    }
    if (g_barOn && g_barShown) {
      callHB(kSetVisibility, g_barH ? g_barH : hBar ? hBar : 0x16, 0);
      g_barShown = false;
    }
    callHB(kSetVisibility, hStreet, 1);
    callHB(kSetVisibility, hDist, 1);
    callHB(kSetVisibility, hUnit, 1);
    setText(hStreet, txt);
    setText(hDist, drv);
    setText(hUnit, "");
    callHB(kSetVisibility, hFrame, 1);
    copyS(shown, sizeof shown, txt);
    copyS(shownDrv, sizeof shownDrv, drv);
    g_cmpDir = -1;
    if (!g_offShown && g_log) {
      char m[260];
      snprintf(m, sizeof m, "CarPlayMenu: HUD: position screen without a route: %s, %s", txt, drv);
      g_log(m);
    }
    g_offShown = true;
  } else {
    bool same = true;
    for (u32 i = 0; i < sizeof txt; i++) {
      if (txt[i] != shown[i]) {
        same = false;
        break;
      }
      if (!txt[i])
        break;
    }
    if (!same) {
      setText(hStreet, txt);
      copyS(shown, sizeof shown, txt);
    }
    bool sd = true;
    for (u32 i = 0; i < sizeof drv; i++) {
      if (drv[i] != shownDrv[i]) {
        sd = false;
        break;
      }
      if (!drv[i])
        break;
    }
    if (!sd) {
      setText(hDist, drv);
      copyS(shownDrv, sizeof shownDrv, drv);
    }
  }
  if (!g_optCompass) {
    cmpClear();
    return;
  }
  bool lost;
  cmpPick(lost);
  bool night = g_night == 1;
  if (g_cmpDir == g_cmpWant && lost == g_cmpLost && (lost || night == g_cmpNight))
    return;
  cmpDraw(g_cmpWant, lost, night);
  static u32 logs;
  if (g_log && logs < 400) {
    logs++;
    char m[180];
    snprintf(m, sizeof m, "CarPlayMenu: HUD: compass: heading %u.%u, %u cm/s, fix %02x: direction %d%s", g_gpsHdg / 10, g_gpsHdg % 10,
             g_gpsSpd, g_gpsFix, g_cmpWant, lost ? " (GPS lost: grey)" : "");
    g_log(m);
  }
  g_cmpDir = g_cmpWant;
  g_cmpLost = lost;
  g_cmpNight = night;
}
// 경로 없을 때 카메라·구간단속(ADAS)이 있으면: 화살표 없는 안내로 길안내 때와 같은 카메라 화면(showRound)
bool g_adasOnly;
bool offAdasWanted() {
  adasNewPass();  // v1.6.45: 경로 없을 땐 showRound 가 안 돌아 ADAS 값이 처음 계산한 '없음'에 멈춰 있었다 → 틱마다 새로
  AdasView v;
  if (!adasView(v))
    return false;
  return v.camFound || v.secActive || (v.over && v.curLimit > 0);
}
void offAdasRound(const char *song) {
  PosTexts t;
  u32 seq = 0;
  if (!posSnap(t, seq))
    for (u32 i = 0; i < sizeof t; i++)
      ((char *)&t)[i] = 0;
  Guide g;
  for (u32 i = 0; i < sizeof g; i++)
    ((char *)&g)[i] = 0;
  g.active = true;
  g.type = 0;
  g.index = 0xfff0u;
  g.units = 5;
  copyS(g.distS, sizeof g.distS, " ");
  offText(t, g.road, sizeof g.road);
  if (song)
    copyS(g.road, sizeof g.road, song);
  g_adasOnly = true;
  showRound(g);
  g_adasOnly = false;
}
''' + OFF_ANCHOR

# drawPicture: 경로 없을 때 카메라 화면이면 화살표(업스트림·그 빌드 그림) 없이
ART_OLD = "  bool artOn = !oemM && !high && g_boxMode == kBoxMini && artWanted() && artHasPic(g);\n"
ART_NEW = """  if (g_adasOnly)  // MINI: hud_offnavi — 경로 없을 때 카메라 화면: 화살표 없이
    s.n = 0;
  bool artOn = !g_adasOnly && !oemM && !high && g_boxMode == kBoxMini && artWanted() && artHasPic(g);
"""
ADAS_ONLY_DECL_OLD = "// ===== MINI: hud_art — PirouetteFlip 의 그림(tools/art_pf, CPA_own 1.9) ====="
ADAS_ONLY_DECL_NEW = "extern bool g_adasOnly;  // MINI: hud_offnavi (정의는 아래)\n" + ADAS_ONLY_DECL_OLD

# 워커: 카메라 양보 + 경로 없을 때 화면 + 곡
COVER_OLD = "    if (coverStep(nowMs()))  // another client's drawing over our picture (a speed camera warning): ours waits (1.4.5)\n      continue;\n"
COVER_NEW = """    if (++g_offTick % 10 == 1)  // MINI: hud_offnavi — 옵션은 5초마다(차 메뉴의 체크가 5초 안에)
      offOptRead();
    if (camStep())  // MINI: hud_offnavi — 순정 카메라 경고 동안 HUD 에 아무것도 안 보냄(끝나면 전부 다시)
      continue;
""" + COVER_OLD
TICK_DECL_OLD = "// ===== MINI: hud_offnavi — 옵션(5초마다), 곡 제목, 경로 없을 때 화면, 카메라 양보 ====="
TICK_DECL_NEW = "u32 g_offTick;\n" + TICK_DECL_OLD
ROUTE_OLD = """    if (!have) {
      if (g_shown) {
        drawClear();
        if (g_log)
          g_log("CarPlayMenu: HUD: cleared");
      }
      continue;
    }
    showRound(g);
"""
ROUTE_NEW = """    const char *song = songStep();  // MINI: hud_offnavi — 곡이 바뀌면 길 이름 칸에 5초
    if (!have) {
      if (g_shown && !g_offAdas) {
        drawClear();
        if (g_log)
          g_log("CarPlayMenu: HUD: cleared");
      }
      // MINI: hud_offnavi — 경로 없을 때: 카메라·구간단속이 있으면 카메라 화면, 아니면 동·도로·주행 시간·나침반
      if (g_enabled && (g_optAddr || g_optCompass || song)) {
        if (offAdasWanted()) {
          if (g_offShown)
            offHide();
          g_offAdas = true;
          offAdasRound(song);
          continue;
        }
        if (g_offAdas) {
          drawClear();
          g_offAdas = false;
          g_offRedo = true;
        }
        offStep(song);
      } else {
        if (g_offAdas) {
          drawClear();
          g_offAdas = false;
        }
        offHide();
      }
      continue;
    }
    if (g_offShown || g_offAdas) {  // MINI: hud_offnavi — 길안내가 시작되면 길안내 화면으로
      offHide();
      if (g_offAdas)
        drawClear();
      g_offAdas = false;
      redrawSoon();
    }
    if (song) {  // MINI: hud_offnavi
      g.roadFrom = 0;
      copyS(g.road, sizeof g.road, song);
    }
    showRound(g);
"""

# 카메라 양보 중엔 hud_text_cover 의 "15초 넘게 이어지면 포기" 도 안 함
COVEROFF_OLD = "    } else if (now - g_coverFrom > kCoverMaxMs) {"
COVEROFF_NEW = "    } else if (now - g_coverFrom > kCoverMaxMs && !g_camMs) {  // MINI: hud_offnavi — 카메라 경고 중엔 포기 안 함"


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_offnavi.py <src_dir>")
    src = sys.argv[1]
    shutil.copyfile(os.path.join(ART, "hudcompass.h"), os.path.join(src, "hudcompass.h"))
    p = os.path.join(src, "hud.h")
    s = open(p, encoding="utf-8").read()
    s = repl(s, INC_OLD, INC_NEW, "off.include")
    s = repl(s, RX_ANCHOR, RX, "off.rx")
    s = repl(s, HOOK_OLD, HOOK_NEW, "off.hook")
    s = repl(s, CAM_OLD, CAM_NEW, "off.cam")
    s = repl(s, BAR_OLD, BAR_NEW, "off.bar")
    s = repl(s, ADAS_OLD, ADAS_NEW, "off.adas")
    s = repl(s, OFF_ANCHOR, OFF, "off.worker")
    s = repl(s, TICK_DECL_OLD, TICK_DECL_NEW, "off.tick")
    s = repl(s, ART_OLD, ART_NEW, "off.art")
    s = repl(s, ADAS_ONLY_DECL_OLD, ADAS_ONLY_DECL_NEW, "off.adasdecl")
    s = repl(s, COVER_OLD, COVER_NEW, "off.cover")
    s = repl(s, ROUTE_OLD, ROUTE_NEW, "off.route")
    s = repl(s, COVEROFF_OLD, COVEROFF_NEW, "off.coveroff")
    open(p, "w", encoding="utf-8").write(s)

    # 곡: rghook.c (iAP2 NowPlayingUpdate 0x5001) → rg_song, rghud.cpp 가 hud::g_song 에
    rp = os.path.join(src, "rghook.c")
    r = open(rp, encoding="utf-8").read()
    r = repl(r, RG_ANCHOR, RG_NEW, "off.rg")
    r = repl(r, RG_PKT_OLD, RG_PKT_NEW, "off.rgpkt")
    open(rp, "w", encoding="utf-8").write(r)
    hp = os.path.join(src, "rghud.cpp")
    h = open(hp, encoding="utf-8").read()
    h = repl(h, HUD_SET_OLD, HUD_SET_NEW, "off.rghud")
    h = repl(h, HUD_DECL_OLD, HUD_DECL_NEW, "off.rghuddecl")
    open(hp, "w", encoding="utf-8").write(h)
    print("hud.h/rghook.c/rghud.cpp 패치 완료 (hud_offnavi: 순정 GPS·위치, 경로 없을 때 화면, 곡 제목, 카메라 양보)")


RG_ANCHOR = "static void packet_done(void) {"
RG_NEW = r'''/* MINI: hud_offnavi — 지금 나오는 곡(PirouetteFlip CPA_own 1.9 rghook.c on_np / rg_song). NowPlayingUpdate(0x5001): 파라미터 0
   MediaItem 속성, 그 안 1 제목, 12 가수(UTF-8). 바뀐 것만 오므로 마지막 값을 둔다. 제목이나 가수가 바뀌면 seq++(세션 첫 곡과
   같은 곡 다시는 아님). hud.h 가 rg_song 으로 가져감(librghook-most: 같은 프로세스). */
static struct {
  char title[128], artist[128];
  char ktitle[128], kartist[128];
  u32 seq, known;
} np;
static void np_copy(char *d, u32 cap, const char *s) {
  u32 i = 0;
  for (; s[i] && i + 1 < cap; i++)
    d[i] = s[i];
  d[i] = 0;
}
static void on_np(const u8 *p, u32 n) {
  int got = 0;
  st_lock();
  for (u32 i = 0; i + 4 <= n;) {
    u32 ln = be16(p + i), id = be16(p + i + 2);
    if (ln < 4 || i + ln > n)
      break;
    if (id == 0) {
      const u8 *g = p + i + 4;
      u32 gn = ln - 4;
      for (u32 j = 0; j + 4 <= gn;) {
        u32 l2 = be16(g + j), id2 = be16(g + j + 2);
        if (l2 < 4 || j + l2 > gn)
          break;
        if (id2 == 1) {
          cpstr(np.title, sizeof np.title, g + j + 4, l2 - 4);
          got = 1;
        } else if (id2 == 12) {
          cpstr(np.artist, sizeof np.artist, g + j + 4, l2 - 4);
          got = 1;
        }
        j += l2;
      }
    }
    i += ln;
  }
  int changed = 0, first = 0;
  if (got && np.title[0]) {
    int same = 1;
    for (u32 k = 0; same && k < sizeof np.title; k++) {
      if (np.title[k] != np.ktitle[k])
        same = 0;
      if (!np.title[k])
        break;
    }
    for (u32 k = 0; same && k < sizeof np.artist; k++) {
      if (np.artist[k] != np.kartist[k])
        same = 0;
      if (!np.artist[k])
        break;
    }
    if (!same) {
      np_copy(np.ktitle, sizeof np.ktitle, np.title);
      np_copy(np.kartist, sizeof np.kartist, np.artist);
      if (np.known)
        np.seq++, changed = 1;
      else
        first = 1;
      np.known = 1;
    }
  }
  st_unlock();
  if (changed || first) {
    char b[320];
    snprintf(b, sizeof b, "rghook: song %s: \"%s\" by \"%s\"\n", first ? "at the start (not shown)" : "changed", np.ktitle, np.kartist);
    log_text(b);
  }
}
int rg_song(char *title, char *artist, unsigned cap, unsigned *seq) {
  st_lock();
  np_copy(title, cap, np.ktitle);
  np_copy(artist, cap, np.kartist);
  *seq = np.seq;
  int k = np.known != 0;
  st_unlock();
  return k;
}
''' + RG_ANCHOR
RG_PKT_OLD = """    else if ((mid == 0x5201 || mid == 0x5202 || mid == 0x5204) && ml >= 6)
      on_rg(mid, pkt_buf + 6, ml - 6);
"""
RG_PKT_NEW = RG_PKT_OLD + """    else if (mid == 0x5001 && ml > 6)  /* MINI: hud_offnavi — 지금 나오는 곡 */
      on_np(pkt_buf + 6, ml - 6);
"""
HUD_SET_OLD = "  hud::g_debug = debugLog;\n"
HUD_SET_NEW = HUD_SET_OLD + "  hud::g_song = rg_song;  // MINI: hud_offnavi — 지금 나오는 곡(rghook.c)\n"
HUD_DECL_OLD = '#include "hud.h"'
HUD_DECL_NEW = '#include "hud.h"\nextern "C" int rg_song(char *title, char *artist, unsigned cap, unsigned *seq);  // MINI: hud_offnavi (rghook.c)'


if __name__ == "__main__":
    main()
