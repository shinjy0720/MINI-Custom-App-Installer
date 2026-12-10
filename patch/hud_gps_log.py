#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: MOST 위치 후보 메시지를 디버그 로그에 남긴다(hud_gps_log). hud_adas_stale 다음.

실차 로그(rghook-org4, 2026-12-09)의 MOST 줄에서 위치처럼 보이는 값이 나왔다(단위 360°/2^32):
  - cc/00 fkt 410 (2000 > 5000)  "00 00 5a 38 f5 20 1a a7 42 01"  → 경도 126.875°, 위도 37.481°
  - 52/00 fkt c17 (200d, 내비)    같은 좌표 + 날짜·시각 2026-12-07 10:35
그런데 그날 차를 쓰지 않았다 → 실시간 GPS 인지, 저장된 위치(최근 목적지 등)인지 모른다. 주행 중 값이 바뀌는지 보려고
FBlock 0xCC·0x52·0x05 메시지를 기능(fkt)마다 "HUD gps cc/00 … fkt …" 줄로 남긴다: 내용이 바뀌면(1초에 한 번까지), 그대로면
10초에 한 번. 디버그 HUD 줄 한도와 따로 8000줄까지(1.6.35: 예전엔 같은 600/5000줄을 나눠 써 주행 기록이 금방 끊김). 스위치 hud_gps_log 파일이 있을 때만. 아무것도 보내지 않고 읽기만 한다.

사용법: python3 hud_gps_log.py <src_dir>
"""
import sys, os


def repl(text, old, new, label):
    n = text.count(old)
    if n != 1:
        raise SystemExit(f"[hud_gps_log] 앵커 '{label}' {n}회 매칭(1회여야 함)")
    return text.replace(old, new)


HOOK_OLD = """    if (fb != kFBlock)
      return;
    if (op == kOpResultAck && dst == g_self)
      g_answers++;"""
HOOK_NEW = """    if (g_gpsLog && (fb == 0xCC || fb == 0x52 || fb == 0x05))  // MINI: hud_gps_log — 위치 후보 메시지(읽기만)
      gpsLogMsg(fb, inst, fkt, op, src, dst, p + 32, an);
    if (fb != kFBlock)
      return;
    if (op == kOpResultAck && dst == g_self)
      g_answers++;"""

FN_OLD = "extern u16 hStreet, hDist, hUnit;  // MINI: hud_text_cover (정의는 아래)"
FN_NEW = FN_OLD + """
// MINI: hud_gps_log — FBlock 0xCC/0x52/0x05 메시지를 (FBlock, fkt) 마다: 내용이 바뀌면(1초에 한 번까지), 안 바뀌어도 10초에 한 번.
// 디버그 줄 한도(g_dbgCap: 다른 HUD 줄과 같이 600/5000)와 따로 센다 — 주행 기록이 1~2분 만에 끊기지 않게(1.6.33 버그).
volatile bool g_gpsLog;
const u32 kGpsLines = 8000;
u32 g_gpsLines;
struct GpsSeen { u16 key; u32 ms, hash; };
GpsSeen g_gpsSeen[48];
void gpsLogMsg(u8 fb, u8 inst, u16 fkt, u8 op, u16 src, u16 dst, const u8 *d, u32 n) {
  if (!g_log || g_gpsLines >= kGpsLines)
    return;
  u16 key = (u16)((fb << 12 ^ fkt) & 0xffff);  // fb 0xCC/0x52/0x05 → 윗 4비트 c/2/5 로 겹치지 않음
  u32 hash = 2166136261u ^ op;
  for (u32 i = 0; i < n && i < 64; i++)
    hash = (hash ^ d[i]) * 16777619u;
  u32 now = nowMs();
  int slot = -1;
  for (int i = 0; i < 48; i++) {
    if (g_gpsSeen[i].key == key && g_gpsSeen[i].ms) {
      u32 age = now - g_gpsSeen[i].ms;
      if (age < 1000 || (hash == g_gpsSeen[i].hash && age < 10000))
        return;
      slot = i;
      break;
    }
    if (slot < 0 && !g_gpsSeen[i].ms)
      slot = i;
  }
  if (slot < 0)
    slot = (int)(now & 31);
  g_gpsSeen[slot].key = key;
  g_gpsSeen[slot].ms = now ? now : 1;
  g_gpsSeen[slot].hash = hash;
  g_gpsLines++;
  char m[240];
  int k = snprintf(m, sizeof m, "CarPlayMenu: HUD gps %02x/%02x %04x>%04x fkt %03x op %x len %u:", fb, inst, src, dst, fkt, op, n);
  for (u32 i = 0; i < n && i < 64 && k < (int)sizeof m - 4; i++)
    k += snprintf(m + k, sizeof m - k, " %02x", d[i]);
  g_log(m);
}"""

CAP_OLD = """        g_dbg = 0;
        g_foreignLogged = 0;
        if (g_dbgCap < kCaptureCap)"""
CAP_NEW = """        g_dbg = 0;
        g_foreignLogged = 0;
        g_gpsLines = 0;  // MINI: hud_gps_log — 새 캡처면 위치 기록 한도도 다시
        if (g_dbgCap < kCaptureCap)"""

SW_OLD = """    g_distRoundOff = readSwitch("hud_dist_round_off", 0, 0);  // MINI: hud_oem_text"""
SW_NEW = SW_OLD + """
    g_gpsLog = readSwitch("hud_gps_log", 0, 0);  // MINI: hud_gps_log"""


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: python3 hud_gps_log.py <src_dir>")
    p = os.path.join(sys.argv[1], "hud.h")
    s = open(p, encoding="utf-8").read()
    s = repl(s, FN_OLD, FN_NEW, "gps_log.fn")
    s = repl(s, HOOK_OLD, HOOK_NEW, "gps_log.hook")
    s = repl(s, SW_OLD, SW_NEW, "gps_log.sw")
    s = repl(s, CAP_OLD, CAP_NEW, "gps_log.cap")
    open(p, "w", encoding="utf-8").write(s)
    print("hud.h 패치 완료 (hud_gps_log: MOST 위치 후보 메시지 기록)")


if __name__ == "__main__":
    main()
