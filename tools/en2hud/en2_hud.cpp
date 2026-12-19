// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// en2_hud.cpp — the CarPlay HUD 고급설정 drawing code (src/hud.h with the MINI patches, the same commit as the NBT Evo plugin) built for
// EntryNav2 (Linux, ARMv7). Only the transport underneath changes:
//   * NBT Evo: hud.h is a DSI client of the QNX MOST service (request(), onData()).
//   * EntryNav2: en2_main.c owns the OEM libvmostclient connection. hud.h's request() hands each ProcessMessage to en2_request() (queued,
//     sent from the main thread), and every MOST message for us is turned back into the DSI message layout hud.h's onData() reads
//     (en2h_rx below), so the drawing, the pacing (each call waits for its answer), the box fitting and the yield logic run unchanged.
//   * EntryNav2's navigation does not create the HUD instances for us: en2_main.c creates them by name as the factory navigation does
//     (TopFrame, Distance, Unit, ComingStreet, 1./2.GuidingIcon, 1./2.LaneGuidance) and hands the handles over as a "learnt" set-up
//     (en2h_map), the path hud.h already uses for the BMW navigation's set-up on NBT.
// The QNX-isms of hud.h are mapped here: open() flags (QNX O_CREAT 0x100 ...) and clock_gettime(2 = QNX CLOCK_MONOTONIC).
// No system header is included in this file: hud.h declares the libc functions it uses itself (QNX style).

#include <stdint.h>

extern "C" {
char *getenv(const char *);
int getpid(void);
int en2_qopen(const char *, int, ...);
long read(int, void *, __SIZE_TYPE__);
long write(int, const void *, __SIZE_TYPE__);
int close(int);
int snprintf(char *, __SIZE_TYPE__, const char *, ...);
void *memcpy(void *, const void *, __SIZE_TYPE__);
void *memset(void *, int, __SIZE_TYPE__);
int en2_request(uint32_t id, const uint8_t *b, uint32_t n);
int en2_open(void);
int en2_gps(int *out);  // en2_gps.c (12/19): EntryNav2's own GNSS ring, for the speed cameras
int rg_song(char *title, char *artist, unsigned cap, unsigned *seq);  // rg_core.c (rghook.c): the song line, 0x5001 via en2_main
}
#define open en2_qopen
#define pthread_create en2_pthread_create  // hud.h's int thread id (QNX) vs pthread_t
#define clock_gettime en2_clock  // hud.h declares it: int en2_clock(int, struct hud_timespec *)
#define HUD_VMOST 1
#include "hud.h"
#undef open
#undef pthread_create
#undef clock_gettime

namespace {
volatile int g_en2Started;
}

extern "C" {

void en2h_set_log(void (*fn)(const char *)) {
  hud::g_log = fn;
}

// a message as hud.h's DSI callback gets it: the stream object with the id at +0x48, the size at +0x08 and the data at +0x10
static void deliver(uint32_t id, const uint8_t *p, uint32_t len) {
  alignas(8) char s[0x60];
  memset(s, 0, sizeof s);
  *(uint32_t *)(s + 0x48) = id;
  *(uint32_t *)(s + 0x08) = len;
  *(const uint8_t **)(s + 0x10) = p;
  hud::onData(0, s);
}
static void le16(uint8_t *o, uint16_t v) {
  o[0] = (uint8_t)v;
  o[1] = (uint8_t)(v >> 8);
}
static void le32(uint8_t *o, uint32_t v) {
  for (int i = 0; i < 4; i++)
    o[i] = (uint8_t)(v >> (8 * i));
}

// the MOST connection is up and the HUDTerminal 82/00 found at hudDev: registered (our address self), the registry with 82/00
void en2h_attach(uint16_t self, uint16_t hudDev) {
  hud::g_attached = 1;
  uint8_t r[8];
  le32(r, 1);
  le16(r + 4, self);
  r[6] = r[7] = 0;
  deliver(hud::kInfoClientResponse, r, 6);
  uint8_t g[8];
  le32(g, 1);
  le16(g + 4, hudDev);
  le16(g + 6, (uint16_t)(0x82 << 8));
  deliver(hud::kAttrRegistry, g, 8);
}

// the HUD session ended (instances released, or the HUD gone): the worker stops calling until the next attach
void en2h_detach(void) {
  hud::g_host = 0;
  hud::g_shown = false;
  hud::g_fresh = true;
  hud::g_lastType = hud::g_lastIndex = ~0u;
  hud::g_offShown = false;  // the no-route screen (hud_en2_idle) is drawn again on the next session's instances
  hud::g_offAdas = false;
  hud::g_cmpDir = -1;
  hud::g_camTextCol = 0;  // new instances: the default text colour
}

// one MOST message: src/dst in hud.h's terms (answers to us: dst = our address)
void en2h_rx(uint16_t src, uint16_t dst, uint8_t fb, uint8_t inst, uint16_t fkt, uint8_t op, const uint8_t *d, uint32_t n) {
  static uint8_t m[32 + 1024];
  if (n > 1024)
    n = 1024;
  memset(m, 0, 32);
  le32(m + 0, 0);  // transmission type
  le32(m + 4, 2);  // the "normal" variant (not a send status of ours)
  le32(m + 8, 0);
  le16(m + 12, dst);
  le16(m + 14, src);
  m[16] = fb;
  m[17] = inst;
  le16(m + 18, fkt);
  m[20] = op;
  le32(m + 28, n);
  if (n)
    memcpy(m + 32, d, n);
  deliver(hud::kInfoMessage, m, 32 + n);
}

// the instances created for us (en2_main.c): taken by the worker like the BMW navigation's set-up (takeLearnt → useMap)
void en2h_map(uint16_t frame, uint16_t street, uint16_t dist, uint16_t unit, uint16_t bufA, uint16_t bufB, uint16_t laneA,
              uint16_t laneB) {
  hudh::Map m;
  m.frame = frame;
  m.street = street;
  m.dist = dist;
  m.unit = unit;
  m.bufA = bufA;
  m.bufB = bufB;
  m.bar = 0;
  hud::g_en2LaneA = laneA;
  hud::g_en2LaneB = laneB;
  hud::g_learntMap[0] = m;
  __atomic_store_n(&hud::g_learnt[0], 1, __ATOMIC_RELEASE);
  hud::g_liveChg = true;  // the lane strip's handles are read again
}

// the factory navigation (apnl6) uses the HUD: hud.h yields (its "BMW navigation draws" rule) while this is refreshed
void en2h_nav(int active) {
  hud::u32 t = hud::nowMs();
  hud::g_navMs = active ? (t ? t : 1) : 0;
}

int en2h_shown(void) {
  return hud::g_shown ? 1 : 0;
}
uint16_t en2h_frame(void) {
  return hud::hFrame;
}

void en2h_enable(int on) {
  hud::g_enabled = on ? 1 : 0;
}

void en2h_start(void) {
  if (__atomic_exchange_n(&g_en2Started, 1, __ATOMIC_ACQ_REL))
    return;
  hud::g_song = rg_song;  // the no-route song line (hud_en2_idle), when a NowPlayingUpdate comes in
  hud::enable(true);
}

}  // extern "C"
