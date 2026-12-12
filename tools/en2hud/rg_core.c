/* SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 * rg_core.c — the CarPlay route guidance decoder of the NBT Evo plugin (src/rghook.c, the same commit, paths renamed by the build)
 * reused on EntryNav2. On NBT it is a read()/write() hook inside mm-ipod; here nothing is hooked: its read/write definitions are
 * renamed out of the way, and en2_main.c feeds it the iAP2 messages cerary's carplay-shim (or our Android Auto shim) sends to
 * /tmp/carplay_rgd.sock. It writes the same routeguidance record hud.h reads ($RGHOOK_PPS).
 * QNX-isms mapped: dlopen("libc.so.3") → the process's libc, open() flags (QNX O_CREAT 0x100 ...), spawnle (QNX only: never used here).
 */
#define read rgh_hook_read
#define write rgh_hook_write
#define dlopen rg_dlopen
#define dlsym rg_dlsym
#include "rghook.c"
#undef read
#undef write
#undef dlopen
#undef dlsym

extern void *dlopen(const char *, int);
extern void *dlsym(void *, const char *);
extern int en2_qopen(const char *, int, ...);

static char g_libc_tag;
void *rg_dlopen(const char *name, int flags) {
  (void)flags;
  if (name && !strcmp(name, "libc.so.3"))
    return &g_libc_tag;
  return dlopen(name, flags);
}
void *rg_dlsym(void *h, const char *n) {
  if (h == &g_libc_tag) {
    if (!strcmp(n, "open"))
      return (void *)en2_qopen;
    return dlsym((void *)0 /* RTLD_DEFAULT */, n);
  }
  return dlsym(h, n);
}
int spawnle(int mode, const char *path, const char *arg0, ...) {
  (void)mode;
  (void)path;
  (void)arg0;
  return -1;
}

/* one iAP2 route guidance message (id, then its parameters) */
void rg_feed(unsigned mid, const unsigned char *p, unsigned n) {
  init();
  on_rg(mid, p, n);
}
/* one iAP2 NowPlayingUpdate (0x5001) body: the song line (rg_song), if a shim ever forwards it */
void rg_np(const unsigned char *p, unsigned n) {
  init();
  on_np(p, n);
}
/* a new iPhone session (IdentificationAccepted) or the route stopped: the old route is forgotten (as a new mm-ipod on NBT) */
void rg_reset(void) {
  init();
  rg_clear();
}
