// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// aa_draw.cpp — part of libaahud.so (nbt-aahud): Android Auto directions drawn on the cluster's MOST HUDTerminal from inside
// NBT-AAD's daemon (nbt-aad), with the SAME drawing code as the CarPlay HUD 고급설정 (src/hud.h of nbtevo-carplay-advanced with every
// MINI patch), built as an AA copy by build-aa-variant.sh:
//   * paths renamed so nothing is shared with CarPlay: switches /var/opt/hmi/data/rw/aahudmenu/ (the "AA HUD 고급설정" menu writes
//     them), record /dev/shmem/aahud-routeguidance (aa_hud_shim.c writes it), log /dev/shmem/aahud.log, MOST client "AaHud".
//   * the model is rghud.cpp (librghook-most: hud.h in mm-ipod for one CarPlay session). Here the host is nbt-aad, which lives for the
//     Android Auto session; aa_draw_kick() is called by the shim on the session's first message (before any route, for the no-route screen).
//   * CarPlay and Android Auto never project at the same time, so the two hud.h copies (mm-ipod's, ours) never draw together.
extern "C" {
char *getenv(const char *);
int getpid(void);
int open(const char *, int, ...);
long read(int, void *, unsigned long);
long write(int, const void *, unsigned long);
int close(int);
int unlink(const char *);
int snprintf(char *, unsigned long, const char *, ...);
void *memcpy(void *, const void *, __SIZE_TYPE__);
void *memset(void *, int, __SIZE_TYPE__);
void *dlopen(const char *, int);
void *dlsym(void *, const char *);
}
#include "hud.h"
extern "C" int aa_song(char *title, char *artist, unsigned cap, unsigned *seq);  // aa_hud_shim.c: AA's now playing (channel 12)

extern "C" {  // clang's EABI helpers for aligned block copies; QNX's libc.so.3 does not export them
__attribute__((visibility("hidden"))) void __aeabi_memcpy8(void *d, const void *s, __SIZE_TYPE__ n) { memcpy(d, s, n); }
__attribute__((visibility("hidden"))) void __aeabi_memcpy4(void *d, const void *s, __SIZE_TYPE__ n) { memcpy(d, s, n); }
__attribute__((visibility("hidden"))) void __aeabi_memcpy(void *d, const void *s, __SIZE_TYPE__ n) { memcpy(d, s, n); }
__attribute__((visibility("hidden"))) void __aeabi_memclr8(void *p, __SIZE_TYPE__ n) { memset(p, 0, n); }
__attribute__((visibility("hidden"))) void __aeabi_memclr4(void *p, __SIZE_TYPE__ n) { memset(p, 0, n); }
__attribute__((visibility("hidden"))) void __aeabi_memclr(void *p, __SIZE_TYPE__ n) { memset(p, 0, n); }
}

#ifndef AA_SW
#define AA_SW "/var/opt/hmi/data/rw/aahudmenu/"
#endif
#ifndef AA_LOG
#define AA_LOG "/dev/shmem/aahud.log"
#endif

namespace {

volatile int g_started;
volatile int g_logBytes;

bool sw(const char *name) {
  char p[128];
  snprintf(p, sizeof p, "%s%s", AA_SW, name);
  int fd = open(p, 0);
  if (fd < 0)
    return false;
  close(fd);
  return true;
}

// One line to /dev/shmem/aahud.log (RAM; capped at 256 KB like rghook.log so a long drive cannot fill it).
void logLine(const char *s) {
  if (g_logBytes > 256 * 1024)
    return;
  char b[320];
  int n = snprintf(b, sizeof b, "%s\n", s);
  if (n <= 0)
    return;
  if (n > (int)sizeof b - 1)
    n = sizeof b - 1;
  int fd = open(AA_LOG, 0x109 /* QNX O_WRONLY|O_APPEND|O_CREAT */, 0644);
  if (fd < 0)
    return;
  write(fd, b, (unsigned long)n);
  close(fd);
  g_logBytes += n;
}

volatile int g_dbg = -1;
bool debugLog() {  // the menu's "HUD debug log" (hud_debug) or debug_log, read once per daemon
  if (g_dbg < 0)
    g_dbg = (sw("debug_log") || sw("hud_debug")) ? 1 : 0;
  return g_dbg != 0;
}

// The calling thread's priority down to at most max (QNX getprio / setprio, looked up at run time), as rghook.c does for mm-ipod:
// hud.h's threads are made from this one and inherit it, so nbt-aad's own threads (USB/AOA, video, audio) keep theirs.
int lowerPriority(int max) {
  void *h = dlopen("libc.so.3", 2);
  int (*gp)(int) = h ? (int (*)(int))dlsym(h, "getprio") : 0;
  int (*sp)(int, int) = h ? (int (*)(int, int))dlsym(h, "setprio") : 0;
  if (!gp || !sp)
    return -1;
  int p = gp(0);
  if (p > max)
    sp(0, max);
  return p;
}

void *drawThread(void *) {
  int prio = lowerPriority(10);
  if (prio > 10) {
    char b[96];
    snprintf(b, sizeof b, "aahud: HUD threads at priority 10 (nbt-aad's thread was %d)", prio);
    logLine(b);
  }
  hud::enable(true);
  return 0;
}

}  // namespace

// Starts hud.h once per nbt-aad (its own MOST client and drawing threads). "Android Auto directions in HUD" off in the AA HUD 고급설정
// menu (no hud_guidance file) = not started: nothing of ours touches the HUDTerminal for this session.
extern "C" void aa_draw_kick(void) {
  if (g_started)
    return;
  if (!sw("hud_guidance")) {
    if (!__atomic_exchange_n(&g_started, 2, __ATOMIC_ACQ_REL))
      logLine("aahud: 'Android Auto directions in HUD' is off (AA HUD 고급설정): not drawing this session");
    return;
  }
  if (__atomic_exchange_n(&g_started, 1, __ATOMIC_ACQ_REL))
    return;
  hud::g_log = logLine;
  hud::g_debug = debugLog;
  hud::g_song = aa_song;  // the song line (hud_offnavi "Song title on change"), as rghud.cpp does with CarPlay's rg_song
  char b[96];
  snprintf(b, sizeof b, "aahud: Android Auto directions on the MOST HUDTerminal, from nbt-aad (pid %d)", getpid());
  logLine(b);
  int t;
  if (pthread_create(&t, 0, drawThread, 0) != 0) {
    logLine("aahud: start thread failed: started here");
    hud::enable(true);
  }
}
