/* SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
 * en2_main.c — mini_hud: "HUD 고급설정" for EntryNav2 (BMW/MINI EntryEVO, Linux). Replaces cerary's hud_bridge in hud-bridge.service
 * (MINI Custom App Installer puts a drop-in on that unit; removing the drop-in gives cerary's renderer back).
 *
 *   input   /tmp/carplay_rgd.sock — iAP2 route guidance messages from cerary's carplay-shim in CARPLAY (and from our Android Auto shim
 *           in entry-aad), decoded by the NBT plugin's rghook.c (rg_core.c) into the routeguidance record hud.h reads.
 *   drawing the NBT plugin's hud.h with the MINI patches (en2_hud.cpp): the same pictures, texts, layout and switches as the
 *           CarPlay HUD 고급설정 on NBT Evo. Its switches live in /var/local/data/minihud (written by the installer app).
 *   output  the OEM MOST HUDTerminal 82/00 through the head unit's libvmostclient (/usr/local/lib), as the factory navigation does:
 *           instances created by name, calls through the MOST packetizer. The set-up sequence and the OpTypes follow cerary's
 *           hud_bridge (verified in a 2021 MINI F56 with EntryNav2 202005181837).
 *   yield   the factory navigation (apnl6) has priority: cerary's apnl6-hud-shim reports its HUD calls on /tmp/hud_oem_obs.sock; while
 *           it shows anything our frame is hidden and hud.h waits (its "BMW navigation draws" rule), then redraws.
 *   session the HUD instances are held only while a route is on (as cerary): created when guidance starts, released ~12 s after it
 *           ended and the picture was cleared, so the factory navigation has the terminal to itself otherwise. Test switch
 *           hud_en2_idle: held without a route too, for hud.h's no-route screen (drive time, hud_offart picture, song).
 * Logs: /tmp/minihud.log (this file and hud.h), /tmp/minihud-rg.log (the decoder). RAM only.
 * Credits: HUD set-up / transport research (c) 2026 cerary (mini-entrynav2-carplay-hud, PolyForm Noncommercial 1.0.0);
 *          hud.h / rghook.c st1ng/nbtevo-carplay-advanced (PolyForm Noncommercial 1.0.0) with the MINI patches.
 */
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <signal.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

#include "vmost_api.h"

#ifndef EN2_VERSION
#define EN2_VERSION "dev"
#endif
#ifndef EN2_SW
#define EN2_SW "/var/local/data/minihud/"
#endif
#ifndef EN2_TMP
#define EN2_TMP "/tmp/"
#endif
#define LOG_PATH EN2_TMP "minihud.log"
#define RG_LOG EN2_TMP "minihud-rg.log"
#define RG_STAGE EN2_TMP "minihud-rg.stage"
#define RG_REC EN2_TMP "minihud-routeguidance" /* hud.h's HUD_PPS (the build renames it to this) */
#define RGD_SOCK EN2_TMP "carplay_rgd.sock"
#define OEM_SOCK EN2_TMP "hud_oem_obs.sock"
#define STATE_FILE EN2_TMP "minihud.state"
#define SHIM_LOG_SOCK EN2_TMP "hud_log_ingest.sock" /* cerary carplay-shim's log lines (hud_bridge did this too) */

#define HUD_FB 0x82
#define HUD_INST 0x00
#define F_CREATE 0x200
#define F_RELEASE 0x203
#define F_SETVIS 0x204
#define F_ADDITEM 0x22B
#define F_TERMINAL 0x300

/* hud.h (en2_hud.cpp) */
void en2h_set_log(void (*fn)(const char *));
void en2h_attach(uint16_t self, uint16_t hudDev);
void en2h_detach(void);
void en2h_rx(uint16_t src, uint16_t dst, uint8_t fb, uint8_t inst, uint16_t fkt, uint8_t op, const uint8_t *d, uint32_t n);
void en2h_map(uint16_t frame, uint16_t street, uint16_t dist, uint16_t unit, uint16_t bufA, uint16_t bufB, uint16_t laneA,
              uint16_t laneB);
void en2h_nav(int active);
int en2h_shown(void);
void en2h_start(void);
void en2h_enable(int on);
/* rghook.c (rg_core.c) */
void rg_feed(unsigned mid, const unsigned char *p, unsigned n);
void rg_reset(void);
void rg_np(const unsigned char *p, unsigned n);

/* ------------------------------------------------------------------ time, log */
static uint64_t now_ms(void) {
  struct timespec t;
  clock_gettime(CLOCK_MONOTONIC, &t);
  return (uint64_t)t.tv_sec * 1000u + (uint64_t)t.tv_nsec / 1000000u;
}
static pthread_mutex_t g_log_mu = PTHREAD_MUTEX_INITIALIZER;
static int g_log_fd = -1;
static int g_stderr_log = 0;
static void log_raw(const char *s) {
  pthread_mutex_lock(&g_log_mu);
  if (g_log_fd < 0)
    g_log_fd = open(LOG_PATH, O_WRONLY | O_CREAT | O_APPEND, 0644);
  if (g_log_fd >= 0) {
    struct stat sb;
    if (fstat(g_log_fd, &sb) == 0 && sb.st_size > 512 * 1024)
      if (ftruncate(g_log_fd, 0) != 0) {
      }
    char b[600];
    uint64_t t = now_ms();
    int n = snprintf(b, sizeof b, "%llu.%03u %s%s", (unsigned long long)(t / 1000), (unsigned)(t % 1000), s,
                     s[0] && s[strlen(s) - 1] == '\n' ? "" : "\n");
    if (n > (int)sizeof b - 1)
      n = (int)sizeof b - 1;
    if (write(g_log_fd, b, (size_t)n) < 0) {
    }
    if (g_stderr_log && write(2, b, (size_t)n) < 0) {
    }
  }
  pthread_mutex_unlock(&g_log_mu);
}
static void elog(const char *fmt, ...) __attribute__((format(printf, 1, 2)));
static void elog(const char *fmt, ...) {
  char b[512];
  va_list ap;
  va_start(ap, fmt);
  vsnprintf(b, sizeof b, fmt, ap);
  va_end(ap);
  log_raw(b);
}

/* ------------------------------------------------------------------ QNX-isms of hud.h / rghook.c */
/* open() with QNX flag values (O_CREAT 0x100, O_TRUNC 0x200, O_APPEND 0x08, O_EXCL 0x400); Linux values pass as they are */
int en2_qopen(const char *path, int f, ...) {
  int lf = f;
  if (f & (0x100 | 0x08)) {
    lf = f & 3;
    if (f & 0x100)
      lf |= O_CREAT;
    if (f & 0x200)
      lf |= O_TRUNC;
    if (f & 0x08)
      lf |= O_APPEND;
    if (f & 0x400)
      lf |= O_EXCL;
  }
  int mode = 0;
  if (lf & O_CREAT) { /* the mode argument is only there with O_CREAT */
    va_list ap;
    va_start(ap, f);
    mode = va_arg(ap, int);
    va_end(ap);
  }
  return open(path, lf | O_CLOEXEC, (mode_t)mode);
}
int en2_pthread_create(int *id, const void *attr, void *(*fn)(void *), void *arg) {
  (void)attr;
  pthread_t th;
  int rc = pthread_create(&th, 0, fn, arg);
  if (rc == 0) {
    pthread_detach(th);
    if (id)
      *id = 1;
  }
  return rc;
}
int en2_clock(int id, void *ts) {
  (void)id; /* hud.h asks for QNX's CLOCK_MONOTONIC (2) */
  return clock_gettime(CLOCK_MONOTONIC, (struct timespec *)ts);
}

/* ------------------------------------------------------------------ switches */
static int sw_exists(const char *name) {
  char p[192];
  snprintf(p, sizeof p, EN2_SW "%s", name);
  return access(p, F_OK) == 0;
}

/* ------------------------------------------------------------------ MOST state */
static volatile sig_atomic_t g_run = 1;
static uint16_t g_self = 0x0100;     /* our MOST address (hud.h compares answers with it) */
static uint16_t g_dev = 0;           /* HUDTerminal 82/00's device */
static volatile uint16_t g_seen_dev; /* a device seen answering for 82/00 */
static volatile int g_mhp_ready;
static int g_vfd = -1;
static int g_direct;  /* switch en2_direct: plain MOST messages instead of the packetizer (test) */
static int g_op_nbt;  /* switch en2_op_nbt: every call as StartResultAck (6), as on NBT (test) */

enum { H_FRAME = 1, H_DIST, H_UNIT, H_STREET, H_ICON1, H_ICON2, H_LANE1, H_LANE2, H_MAX };
static const char *const kNames[H_MAX] = { "", "TopFrame", "Distance", "Unit", "ComingStreet", "1.GuidingIcon", "2.GuidingIcon",
                                           "1.LaneGuidance", "2.LaneGuidance" };
static const uint8_t kTypes[H_MAX] = { 0, 8, 1, 1, 1, 4, 4, 4, 4 };
static volatile uint16_t g_created[H_MAX];
static volatile int g_created_seen[H_MAX];
static volatile int g_opening;
static int g_open;         /* instances held, hud.h attached */
static uint16_t g_inst[H_MAX];
static uint64_t g_open_ms; /* when the session opened */
/* errors on the terminal (a session that lost its instances: HUD reset, or the factory navigation took the terminal) */
static unsigned g_err_run;
static volatile int g_session_bad;

static void put_be16(uint8_t *p, uint16_t v) {
  p[0] = (uint8_t)(v >> 8);
  p[1] = (uint8_t)v;
}
static uint16_t be16(const uint8_t *p) {
  return (uint16_t)(p[0] << 8 | p[1]);
}

/* the OpTypes the factory navigation uses on EntryNav2 (cerary vmost_api.h, from libVMostAdapter.so / apnnavc) */
static uint8_t op_for(uint16_t fkt, uint8_t op) {
  if (g_op_nbt)
    return op;
  switch (fkt) {
    case 0x204: /* SetVisibility */
    case 0x20E: /* SwitchVisibility */
    case 0x219: /* SetLineWidth */
    case 0x21B: /* SetFillColor */
    case 0x21C: /* SetFillMode */
    case 0x21D: /* AddPolygon */
    case 0x21E: /* AddCircle */
    case 0x21F:
    case 0x220: /* RemoveAllItems */
      return VMOST_OP_START_RESULT;
    case 0x218: /* SetLineColor */
      return VMOST_OP_SET;
    default:
      return op;
  }
}

static int raw_send(uint16_t dev, uint8_t fb, uint8_t inst, uint16_t fkt, uint8_t op, const uint8_t *d, uint16_t n, int pack) {
  static uint8_t empty[4];
  VMost_Msg_t m;
  memset(&m, 0, sizeof m);
  m.dev_addr = dev;
  m.fblock_id = fb;
  m.inst_id = inst;
  m.func_id = fkt;
  m.op_type = op;
  m.data_len = n;
  m.data = (d && n) ? (uint8_t *)d : empty;
  m.reserved_14 = pack ? 2 : 0;
  return vmostMostMsgSend(&m);
}
static int hud_send(uint16_t fkt, uint8_t op, const uint8_t *d, uint16_t n) {
  return raw_send(g_dev, HUD_FB, HUD_INST, fkt, op_for(fkt, op), d, n, !g_direct);
}
static void hud_flush(void) {
  if (!g_direct)
    vmostMostPacketizerFlush(g_dev, HUD_FB, HUD_INST, F_TERMINAL, 0);
}

/* ------------------------------------------------------------------ calls from hud.h's worker (queued; sent by the main thread) */
typedef struct {
  uint16_t dst, fkt;
  uint8_t fb, inst, op;
  uint16_t n;
  uint8_t d[512];
} Out;
#define QN 128
static Out g_q[QN];
static unsigned g_qh, g_qt;
static pthread_mutex_t g_qmu = PTHREAD_MUTEX_INITIALIZER;
static int g_wake[2] = { -1, -1 };
static volatile unsigned g_qdrop;

static uint32_t le32(const uint8_t *p) {
  return (uint32_t)p[0] | (uint32_t)p[1] << 8 | (uint32_t)p[2] << 16 | (uint32_t)p[3] << 24;
}
/* hud.h's ProcessMessage buffer (send()): client, tx, 1, 0, dst u16, self u16, fb, inst, fkt u16, op, (align) seq u32, len u32, data */
int en2_request(uint32_t id, const uint8_t *b, uint32_t n) {
  if (id != 2 || n < 36 || !g_open)
    return 0;
  uint32_t dn = le32(b + 32);
  if (36 + dn > n || dn > sizeof g_q[0].d)
    return 0;
  pthread_mutex_lock(&g_qmu);
  if (g_qt - g_qh >= QN) {
    pthread_mutex_unlock(&g_qmu);
    g_qdrop++;
    return 0;
  }
  Out *o = &g_q[g_qt % QN];
  o->dst = (uint16_t)(b[16] | b[17] << 8);
  o->fb = b[20];
  o->inst = b[21];
  o->fkt = (uint16_t)(b[22] | b[23] << 8);
  o->op = b[24];
  o->n = (uint16_t)dn;
  memcpy(o->d, b + 36, dn);
  g_qt++;
  pthread_mutex_unlock(&g_qmu);
  char c = 1;
  if (write(g_wake[1], &c, 1) < 0) {
  }
  return 1;
}
int en2_open(void) {
  return 1; /* the connection is made by main() */
}
static void drain_queue(void) {
  int sent = 0;
  for (;;) {
    Out o;
    pthread_mutex_lock(&g_qmu);
    if (g_qh == g_qt) {
      pthread_mutex_unlock(&g_qmu);
      break;
    }
    o = g_q[g_qh % QN];
    g_qh++;
    pthread_mutex_unlock(&g_qmu);
    if (!g_open)
      continue;
    int pack = !g_direct && o.fb == HUD_FB;
    int rc = raw_send(o.dst ? o.dst : g_dev, o.fb, o.inst, o.fkt, o.fb == HUD_FB ? op_for(o.fkt, o.op) : o.op, o.d, o.n, pack);
    if (rc != 0) {
      static unsigned said;
      if (said++ < 20)
        elog("send fkt %03X failed: %d (%s)", o.fkt, rc, vmostErrToString(rc));
    }
    sent++;
  }
  if (sent && g_open)
    hud_flush();
}

/* ------------------------------------------------------------------ MOST messages for us */
static void on_msg(const VMost_Msg_t *m, void *user) {
  (void)user;
  if (!m)
    return;
  const uint8_t *d = m->data;
  uint16_t n = d ? m->data_len : 0;
  uint8_t op = (uint8_t)m->op_type;
  if (m->fblock_id == 0xF1 && m->inst_id == 0x06 && m->func_id <= 5 && op == VMOST_OP_STATUS && n >= 8) {
    g_mhp_ready = 1; /* the packetizer connection to the HUD is open */
    return;
  }
  if (m->fblock_id != HUD_FB)
    return;
  if (m->inst_id == HUD_INST && m->dev_addr && m->dev_addr != 0xFFFF)
    g_seen_dev = m->dev_addr;
  int answer = op >= 9; /* ErrorAck 9, Status/Result C, ResultAck D, Error F (answers); 0..8 are calls (another client's) */
  if (g_opening) {
    if (m->func_id == F_CREATE && (op == 0x0C || op == 0x0D) && n >= 4) {
      uint16_t h = be16(d), inst = be16(d + 2);
      if (h > 0 && h < H_MAX) {
        g_created[h] = inst;
        g_created_seen[h] = 1;
      }
    } else if (answer && (op == 0x0F || op == 0x09)) {
      elog("set-up: refused fkt %03X op %X [%02x %02x %02x %02x]", m->func_id, op, n > 0 ? d[0] : 0, n > 1 ? d[1] : 0,
           n > 2 ? d[2] : 0, n > 3 ? d[3] : 0);
    }
    return;
  }
  if (!g_open)
    return;
  if (answer) {
    if (op == 0x0F || op == 0x09) {
      if (++g_err_run >= 10) /* 10 refusals in a row, nothing taken in between */
        g_session_bad = 1;
    } else
      g_err_run = 0;
    en2h_rx(g_dev, g_self, HUD_FB, m->inst_id, m->func_id, op == 0x0C ? 0x0D : op, d, n);
  } else {
    en2h_rx(0x0001 /* another client */, g_dev, HUD_FB, m->inst_id, m->func_id, op, d, n);
  }
}

static void pump(int ms, int (*pred)(void)) {
  uint64_t end = now_ms() + (uint64_t)ms;
  while (g_run) {
    if (pred && pred())
      return;
    uint64_t t = now_ms();
    if (t >= end)
      return;
    struct pollfd p = { .fd = g_vfd, .events = POLLIN, .revents = 0 };
    int left = (int)(end - t);
    int rc = poll(&p, 1, left > 50 ? 50 : left);
    if (rc > 0 && (p.revents & POLLIN)) {
      if (vmostProcessMessages() != 0)
        return;
    } else if (rc < 0 && errno != EINTR)
      return;
  }
}
static int mhp_ready(void) {
  return g_mhp_ready;
}
static int dev_seen(void) {
  return g_seen_dev != 0;
}
static int core_created(void) {
  return g_created_seen[H_FRAME] && g_created_seen[H_DIST] && g_created_seen[H_UNIT] && g_created_seen[H_STREET] &&
         g_created_seen[H_ICON1] && g_created_seen[H_ICON2];
}
static int all_created(void) {
  return core_created() && g_created_seen[H_LANE1] && g_created_seen[H_LANE2];
}

static uint16_t discover_dev(void) {
  VMost_FBlock_Registration_t *r = calloc(1024, sizeof *r);
  uint32_t cnt = 0;
  uint16_t found = 0;
  if (r && vmostGetRegisteredFblocks(r, &cnt) == 0)
    for (uint32_t i = 0; i < cnt && i < 1024; i++)
      if (r[i].fblock_id == HUD_FB && r[i].inst_id == HUD_INST && r[i].dev_addr && r[i].dev_addr != 0xFFFF) {
        found = r[i].dev_addr;
        break;
      }
  free(r);
  if (found)
    return found;
  if (g_seen_dev)
    return g_seen_dev;
  raw_send(0xFFFF, HUD_FB, HUD_INST, 0x0000, VMOST_OP_GET, 0, 0, 0);
  pump(600, dev_seen);
  if (g_seen_dev)
    return g_seen_dev;
  return 0x0101; /* the HUD's address in every EntryNav2 / NBT MINI seen so far */
}

static int g_shadows;
static void session_close(const char *why) {
  if (!g_open && !g_shadows)
    return;
  if (g_open) {
    en2h_detach();
    uint8_t b[3];
    if (g_inst[H_FRAME]) {
      put_be16(b, g_inst[H_FRAME]);
      b[2] = 0;
      hud_send(F_SETVIS, VMOST_OP_START_RESULT, b, 3);
    }
    for (int h = H_MAX - 1; h >= 1; h--)
      if (g_inst[h]) {
        put_be16(b, g_inst[h]);
        hud_send(F_RELEASE, VMOST_OP_START_RES_ACK, b, 2);
      }
    hud_flush();
    pump(300, 0);
  }
  if (g_shadows) {
    vmostFblockShadowDeregister(HUD_FB, HUD_INST);
    vmostFblockShadowDeregister(0xF1, 0x06);
    vmostFblockShadowDeregister(0xF1, 0x00);
    g_shadows = 0;
  }
  g_open = 0;
  memset(g_inst, 0, sizeof g_inst);
  /* the queue: calls hud.h made for the old instances are dropped */
  pthread_mutex_lock(&g_qmu);
  g_qh = g_qt;
  pthread_mutex_unlock(&g_qmu);
  elog("HUD session closed (%s)", why);
}

static int session_open(void) {
  g_opening = 1;
  for (int h = 0; h < H_MAX; h++) {
    g_created[h] = 0;
    g_created_seen[h] = 0;
  }
  g_mhp_ready = 0;
  int s1 = vmostFblockShadowRegister(0xF1, 0x06);
  int s2 = vmostFblockShadowRegister(0xF1, 0x00);
  int s3 = vmostFblockShadowRegister(HUD_FB, HUD_INST);
  g_shadows = 1;
  pump(250, 0);
  if (!g_dev)
    g_dev = discover_dev();
  elog("opening the HUD session: HUDTerminal 82/00 at %04x, our address %04x, shadows %d %d %d, %s, %s", g_dev, g_self, s1, s2,
       s3, g_direct ? "plain messages" : "packetizer", g_op_nbt ? "NBT OpTypes" : "EntryNav2 OpTypes");
  uint8_t mo[7];
  put_be16(mo, g_dev);
  mo[2] = HUD_FB;
  mo[3] = HUD_INST;
  put_be16(mo + 4, F_TERMINAL);
  mo[6] = 0;
  if (!g_direct) {
    raw_send(0x0100, 0xF1, 0x05, 0x0000, VMOST_OP_STATUS, mo, 7, 0); /* MostPackOpenConnectionReq, as apnl6 */
    pump(300, mhp_ready);
    elog("packetizer ready: %d", g_mhp_ready);
  }
  for (int attempt = 0; attempt < 2 && !all_created(); attempt++) {
    if (attempt) {
      elog("set-up: creating the missing instances again");
      if (!g_direct) {
        g_mhp_ready = 0;
        raw_send(0x0100, 0xF1, 0x05, 0x0000, VMOST_OP_STATUS, mo, 7, 0);
        pump(300, mhp_ready);
      }
    }
    for (int h = 1; h < H_MAX; h++) {
      if (g_created_seen[h])
        continue;
      uint8_t b[80];
      size_t nl = strlen(kNames[h]);
      put_be16(b, (uint16_t)h); /* our sender handle; the answer is [handle][instance] */
      b[2] = kTypes[h];
      b[3] = 0;
      b[4] = 0x01; /* ISO 8859 string */
      memcpy(b + 5, kNames[h], nl);
      b[5 + nl] = 0;
      raw_send(g_dev, HUD_FB, HUD_INST, F_CREATE, VMOST_OP_START_RES_ACK, b, (uint16_t)(6 + nl), !g_direct);
    }
    hud_flush();
    pump(4500, core_created);
    if (core_created()) {
      if (!all_created())
        pump(400, all_created);
      break;
    }
  }
  g_opening = 0;
  for (int h = 1; h < H_MAX; h++)
    g_inst[h] = g_created_seen[h] ? g_created[h] : 0;
  elog("instances: frame %u distance %u unit %u street %u picture %u/%u lanes %u/%u", g_inst[H_FRAME], g_inst[H_DIST],
       g_inst[H_UNIT], g_inst[H_STREET], g_inst[H_ICON1], g_inst[H_ICON2], g_inst[H_LANE1], g_inst[H_LANE2]);
  if (!core_created()) {
    elog("HUD set-up failed: not every instance was created (is this an EntryNav2 with a HUD, and the ignition on?)");
    g_open = 1; /* release what was created */
    session_close("set-up failed");
    return -1;
  }
  g_open = 1;
  g_open_ms = now_ms();
  g_err_run = 0;
  g_session_bad = 0;
  /* into the frame with the factory navigation's roles (apnnavc's 22B): distance 5, unit 2, street 3, pictures 4 */
  static const uint16_t kRole[H_MAX] = { 0, 0, 5, 2, 3, 4, 4, 4, 4 };
  for (int h = H_DIST; h < H_MAX; h++) {
    if (!g_inst[h])
      continue;
    uint8_t b[7];
    put_be16(b, g_inst[H_FRAME]);
    put_be16(b + 2, g_inst[h]);
    b[4] = 0;
    put_be16(b + 5, kRole[h]);
    hud_send(F_ADDITEM, VMOST_OP_START_RES_ACK, b, 7);
  }
  /* the state the BMW navigation leaves (hud.h's starting point): frame hidden, texts shown, picture B the visible buffer */
  static const uint8_t kVis[H_MAX] = { 0, 0, 1, 1, 1, 0, 1, 0, 1 };
  for (int h = H_FRAME; h < H_MAX; h++) {
    if (!g_inst[h])
      continue;
    uint8_t b[3];
    put_be16(b, g_inst[h]);
    b[2] = kVis[h];
    hud_send(F_SETVIS, VMOST_OP_START_RESULT, b, 3);
  }
  hud_flush();
  pump(150, 0);
  en2h_map(g_inst[H_FRAME], g_inst[H_STREET], g_inst[H_DIST], g_inst[H_UNIT], g_inst[H_ICON1], g_inst[H_ICON2], g_inst[H_LANE1],
           g_inst[H_LANE2]);
  en2h_attach(g_self, g_dev);
  elog("HUD session open: hud.h draws now");
  return 0;
}

/* ------------------------------------------------------------------ the factory navigation (apnl6) on the HUD */
typedef struct {
  uint8_t magic[2];
  uint8_t kind, val;
  uint16_t func_id, obj_inst, extra_inst, op_type;
} OemEvent; /* cerary hud_oem_obs.h, 12 bytes */
#define OEM_MAX 16
static uint16_t g_oem[OEM_MAX];
static int g_oem_n;
static uint64_t g_oem_refresh;
static int oem_find(uint16_t i) {
  for (int k = 0; k < g_oem_n; k++)
    if (g_oem[k] == i)
      return k;
  return -1;
}
static void oem_add(uint16_t i) {
  if (i && oem_find(i) < 0 && g_oem_n < OEM_MAX)
    g_oem[g_oem_n++] = i;
}
static void oem_del(uint16_t i) {
  int k = oem_find(i);
  if (k >= 0)
    g_oem[k] = g_oem[--g_oem_n];
}
static int is_ours(uint16_t i) {
  for (int h = 1; h < H_MAX; h++)
    if (g_open && g_inst[h] == i)
      return 1;
  return 0;
}
static void oem_event(const OemEvent *e) {
  if (e->magic[0] != 'O' || e->magic[1] != 'M')
    return;
  int was = g_oem_n > 0;
  switch (e->kind) {
    case 1: /* SetVisibility */
      if (is_ours(e->obj_inst))
        break;
      if (e->val)
        oem_add(e->obj_inst);
      else
        oem_del(e->obj_inst);
      break;
    case 2: /* ReleaseInstance */
      oem_del(e->obj_inst);
      break;
    case 4: /* SwitchVisibility */
      oem_del(e->obj_inst);
      if (!is_ours(e->extra_inst))
        oem_add(e->extra_inst);
      break;
    default:
      return;
  }
  int now = g_oem_n > 0;
  if (now && !was) {
    elog("the factory navigation shows on the HUD (fkt %03X instance %u): ours yields", e->func_id, e->obj_inst);
    en2h_nav(1);
    g_oem_refresh = now_ms();
    if (g_open && g_inst[H_FRAME]) {
      uint8_t b[3];
      put_be16(b, g_inst[H_FRAME]);
      b[2] = 0;
      hud_send(F_SETVIS, VMOST_OP_START_RESULT, b, 3);
      hud_flush();
    }
  } else if (!now && was) {
    elog("the factory navigation left the HUD: ours draws again");
    en2h_nav(0);
  }
}

/* ------------------------------------------------------------------ route guidance in */
static uint64_t g_last_rgd;
static unsigned g_rx[4];
static void copy_record(void) {
  char b[2048];
  int fd = open(RG_STAGE, O_RDONLY | O_CLOEXEC);
  if (fd < 0) {
    unlink(RG_REC);
    return;
  }
  ssize_t n = read(fd, b, sizeof b);
  close(fd);
  if (n <= 0)
    return;
  if (n < (ssize_t)sizeof b)
    memset(b + n, 0, sizeof b - (size_t)n);
  int o = open(RG_REC, O_WRONLY | O_CREAT | O_CLOEXEC, 0644);
  if (o < 0)
    return;
  if (write(o, b, sizeof b) < 0) { /* one write over the old record: a reader sees the old one or the new one */
  }
  close(o);
}
/* route state of the record hud.h reads: -1 none */
static int record_state(int *has_maneuver) {
  char b[2049];
  *has_maneuver = 0;
  int fd = open(RG_REC, O_RDONLY | O_CLOEXEC);
  if (fd < 0)
    return -1;
  ssize_t n = read(fd, b, sizeof b - 1);
  close(fd);
  if (n <= 0)
    return -1;
  b[n] = 0;
  *has_maneuver = strstr(b, "\nmaneuver_index:") != 0;
  const char *p = strstr(b, "route_state:n:");
  return p ? atoi(p + 14) : -1;
}
static void on_rgd(const uint8_t *b, ssize_t n) {
  if (n < 6 || b[0] != 0x40 || b[1] != 0x40)
    return;
  unsigned mid = be16(b + 4);
  g_last_rgd = now_ms();
  if (mid == 0x1D02) { /* IdentificationAccepted: a new iPhone session */
    elog("route guidance: new CarPlay session: the old route is forgotten");
    rg_reset();
  } else if (mid == 0x5203) { /* StopRouteGuidanceUpdates */
    elog("route guidance: stopped");
    rg_reset();
  } else if (mid == 0x5001) { /* NowPlayingUpdate: the no-route song line (hud_en2_idle), if a shim forwards it */
    rg_np(b + 6, (unsigned)(n - 6));
    return;
  } else if (mid == 0x5201 || mid == 0x5202 || mid == 0x5204) {
    g_rx[mid & 3]++;
    rg_feed(mid, b + 6, (unsigned)(n - 6));
  } else
    return;
  copy_record();
}

static int bind_dgram(const char *path) {
  unlink(path);
  int fd = socket(AF_UNIX, SOCK_DGRAM | SOCK_NONBLOCK | SOCK_CLOEXEC, 0);
  if (fd < 0)
    return -1;
  struct sockaddr_un a;
  memset(&a, 0, sizeof a);
  a.sun_family = AF_UNIX;
  snprintf(a.sun_path, sizeof a.sun_path, "%s", path);
  if (bind(fd, (struct sockaddr *)&a, sizeof a) != 0) {
    close(fd);
    return -1;
  }
  chmod(path, 0666); /* CARPLAY runs as user carplay */
  return fd;
}

static void write_state(const char *s) {
  int fd = open(STATE_FILE, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644);
  if (fd < 0)
    return;
  if (write(fd, s, strlen(s)) < 0) {
  }
  close(fd);
}

static void on_term(int s) {
  (void)s;
  g_run = 0;
}

int main(int argc, char **argv) {
  for (int i = 1; i < argc; i++) {
    if (!strcmp(argv[i], "--version")) {
      printf("mini_hud %s\n", EN2_VERSION);
      return 0;
    }
    if (!strcmp(argv[i], "-v"))
      g_stderr_log = 1;
  }
  signal(SIGPIPE, SIG_IGN);
  signal(SIGHUP, SIG_IGN);
  struct sigaction sa;
  memset(&sa, 0, sizeof sa);
  sa.sa_handler = on_term;
  sigaction(SIGTERM, &sa, 0);
  sigaction(SIGINT, &sa, 0);

  setenv("RGHOOK_PPS", RG_STAGE, 1);
  setenv("RGHOOK_LOG", RG_LOG, 1);
  setenv("RGHOOK_CFG", EN2_SW, 1);
  unlink(RG_REC);
  g_direct = sw_exists("en2_direct");
  g_op_nbt = sw_exists("en2_op_nbt");
  elog("mini_hud %s: HUD 고급설정 for EntryNav2 (switches %s)", EN2_VERSION, EN2_SW);

  if (pipe2(g_wake, O_NONBLOCK | O_CLOEXEC) != 0) {
    elog("pipe failed");
    return 1;
  }
  int rgd = bind_dgram(RGD_SOCK);
  if (rgd < 0) {
    elog("cannot bind %s: %s", RGD_SOCK, strerror(errno));
    return 1;
  }
  int oem = bind_dgram(OEM_SOCK);
  int shimlog = bind_dgram(SHIM_LOG_SOCK);
  int rc = vmostConnect(on_msg, 0, 0);
  if (rc != 0) {
    elog("vmostConnect failed: %d (%s)", rc, vmostErrToString(rc));
    unlink(RGD_SOCK);
    return 1;
  }
  vmostFileDescriptorGet(&g_vfd);
  uint16_t own = 0;
  if (vmostOwnAddrGet(&own) == 0 && own && own != 0xFFFF)
    g_self = own;
  if (g_self == 0x0101)
    g_self = 0x0100;
  elog("connected to vmostd (fd %d, our address %04x); listening on %s%s", g_vfd, g_self, RGD_SOCK,
       oem >= 0 ? ", factory navigation on " OEM_SOCK : "");

  en2h_set_log(log_raw);
  en2h_start();

  uint64_t retry_at = 0, inactive_since = 0, last_state = 0;
  int stale = 0;
  unsigned bad_runs = 0;
  while (g_run) {
    struct pollfd p[5];
    int np = 0;
    p[np].fd = g_vfd;
    p[np++].events = POLLIN;
    p[np].fd = rgd;
    p[np++].events = POLLIN;
    p[np].fd = g_wake[0];
    p[np++].events = POLLIN;
    int ioem = -1, ishim = -1;
    if (oem >= 0) {
      ioem = np;
      p[np].fd = oem;
      p[np++].events = POLLIN;
    }
    if (shimlog >= 0) {
      ishim = np;
      p[np].fd = shimlog;
      p[np++].events = POLLIN;
    }
    int prc = poll(p, (nfds_t)np, 100);
    if (prc < 0 && errno != EINTR)
      break;
    if (prc > 0) {
      if (p[0].revents & (POLLERR | POLLHUP) && !(p[0].revents & POLLIN)) {
        elog("vmostd connection lost: exit (systemd starts us again)");
        break;
      }
      if (p[0].revents & POLLIN)
        if (vmostProcessMessages() != 0) {
          elog("vmostProcessMessages failed: exit (systemd starts us again)");
          break;
        }
      if (p[1].revents & POLLIN) {
        uint8_t b[4096];
        for (int k = 0; k < 32; k++) {
          ssize_t n = recv(rgd, b, sizeof b, MSG_DONTWAIT);
          if (n <= 0)
            break;
          on_rgd(b, n);
        }
        stale = 0;
      }
      if (p[2].revents & POLLIN) {
        char c[64];
        while (read(g_wake[0], c, sizeof c) > 0) {
        }
      }
      if (ishim >= 0 && (p[ishim].revents & POLLIN)) {
        char b[601];
        for (int k = 0; k < 64; k++) {
          ssize_t n = recv(shimlog, b, sizeof b - 1, MSG_DONTWAIT);
          if (n <= 0)
            break;
          while (n > 0 && (b[n - 1] == '\n' || b[n - 1] == '\r'))
            n--;
          b[n] = 0;
          if (n > 0)
            elog("[SHIM] %s", b);
        }
      }
      if (ioem >= 0 && (p[ioem].revents & POLLIN)) {
        OemEvent e;
        for (int k = 0; k < 64; k++) {
          ssize_t n = recv(oem, &e, sizeof e, MSG_DONTWAIT);
          if (n < (ssize_t)sizeof e)
            break;
          oem_event(&e);
        }
      }
    }
    drain_queue();

    uint64_t t = now_ms();
    if (g_oem_n > 0 && t - g_oem_refresh > 1000) { /* hud.h's yield lasts 5 s from the last sign */
      g_oem_refresh = t;
      en2h_nav(1);
    }
    static int man = 0, rs = -1;
    static uint64_t last_rec;
    if (t - last_rec >= 250 || (prc > 0 && (p[1].revents & POLLIN))) { /* the record: 4x a second, and after each message */
      last_rec = t;
      rs = record_state(&man);
    }
    /* no message from the phone for 3 min while a route was on (a phone that went away without ending its route): hidden */
    if (!stale && rs >= 0 && g_last_rgd && t - g_last_rgd > 180000) {
      stale = 1;
      unlink(RG_REC);
      elog("route guidance: nothing from the phone for 3 min: the HUD is cleared");
      rs = -1;
    }
    static int enabled = 1, idle_sw = 0;
    static uint64_t last_sw;
    if (t - last_sw >= 1000) { /* the menu switch "HUD 길안내 표시": once a second, also for hud.h (off = it clears the HUD) */
      last_sw = t;
      int e = sw_exists("hud_guidance");
      if (e != enabled)
        elog("HUD 길안내 표시: %s", e ? "켬" : "끔");
      enabled = e;
      en2h_enable(enabled);
      int i = sw_exists("hud_en2_idle"); /* 시험: 경로 없어도 HUD 를 잡고 경로 없을 때 화면(주행 시간·그림·곡) */
      if (i != idle_sw)
        elog("경로 없을 때 화면(hud_en2_idle): %s", i ? "켬" : "끔");
      idle_sw = i;
    }
    int route = enabled && man && (rs == 1 || rs == 2 || rs == 3 || rs == 4 || rs == 5 || rs == 6);
    int active = route || (enabled && idle_sw); /* hud_en2_idle: the session is held without a route too */
    if (active)
      inactive_since = 0;
    else if (!inactive_since)
      inactive_since = t;

    if (g_open && g_session_bad && t - g_open_ms > 3000) {
      session_close("the HUD refuses our calls: its instances are gone or the factory navigation took the terminal");
      if (bad_runs < 6)
        bad_runs++;
      retry_at = t + 5000u * bad_runs; /* 5 s, then longer: a terminal that keeps refusing is not hammered */
      elog("trying again in %u s", 5u * bad_runs);
    }
    if (!g_open && active && g_oem_n == 0 && t >= retry_at) {
      if (session_open() != 0)
        retry_at = now_ms() + 3000;
    } else if (g_open && bad_runs && t - g_open_ms > 60000) {
      bad_runs = 0; /* a minute without trouble */
    } else if (g_open && !active && inactive_since && t - inactive_since > 12000 && !en2h_shown()) {
      session_close("no route");
    }
    if (t - last_state > 2000) {
      last_state = t;
      char s[300];
      snprintf(s, sizeof s,
               "version=%s\nsession=%d\nhud_dev=%04x\nself=%04x\nroute_state=%d\nmaneuver=%d\nguidance_switch=%d\noem_active=%d\n"
               "rx_5201=%u\nrx_5202=%u\nrx_5204=%u\nqueue_drops=%u\nshown=%d\nidle=%d\n",
               EN2_VERSION, g_open, g_dev, g_self, rs, man, enabled, g_oem_n, g_rx[1], g_rx[2], g_rx[0], g_qdrop, en2h_shown(), idle_sw);
      write_state(s);
    }
  }
  elog("stopping");
  session_close("stop");
  drain_queue();
  vmostDisconnect();
  close(rgd);
  unlink(RGD_SOCK);
  if (oem >= 0) {
    close(oem);
    unlink(OEM_SOCK);
  }
  if (shimlog >= 0) {
    close(shimlog);
    unlink(SHIM_LOG_SOCK);
  }
  unlink(RG_REC);
  unlink(STATE_FILE);
  return 0;
}
