/* fake_vmost.c — host tests only: the OEM libvmostclient API with a pretend vmostd and HUDTerminal 82/00 at 0101 in-process.
 * Every message mini_hud sends is written to $FAKE_LOG as one line: "TX dev fb inst fkt op pack len hex". The HUD answers like the
 * EntryNav2 terminal cerary recorded: CreateInstance → ResultAck [handle][instance 0x10+handle]; ImageGetSize → [inst][w][h]
 * (pictures 120 x 72, lanes 184 x 17); every other call → ResultAck [first two bytes]. Calls to unknown instances → ErrorAck.
 * $FAKE_REFUSE=1: every call is refused (a terminal that lost our instances).
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <unistd.h>

#include "vmost_api.h"

static VMost_MsgReceivedCb g_cb;
static int g_sp[2] = { -1, -1 };
static FILE *g_log;
typedef struct {
  VMost_Msg_t m;
  uint8_t d[64];
} Ans;
static Ans g_ans[4096];
static unsigned g_an_h, g_an_t;
static int g_created[16];

static void ans(uint16_t dev, uint8_t fb, uint8_t inst, uint16_t fkt, uint8_t op, const uint8_t *d, uint16_t n) {
  if (g_an_t - g_an_h >= 4096)
    return;
  Ans *a = &g_ans[g_an_t++ % 4096];
  memset(a, 0, sizeof *a);
  a->m.dev_addr = dev;
  a->m.fblock_id = fb;
  a->m.inst_id = inst;
  a->m.func_id = fkt;
  a->m.op_type = op;
  if (n > sizeof a->d)
    n = sizeof a->d;
  memcpy(a->d, d, n);
  a->m.data_len = n;
  a->m.data = a->d;
  char c = 1;
  if (write(g_sp[1], &c, 1) < 0) {
  }
}

int vmostConnect(VMost_MsgReceivedCb cb, void *u, uint8_t g) {
  (void)u;
  (void)g;
  g_cb = cb;
  if (socketpair(AF_UNIX, SOCK_STREAM, 0, g_sp) != 0)
    return -1;
  const char *p = getenv("FAKE_LOG");
  g_log = fopen(p ? p : "/dev/null", "w");
  setvbuf(g_log, 0, _IOLBF, 0);
  return 0;
}
int vmostDisconnect(void) {
  if (g_log)
    fprintf(g_log, "DISCONNECT\n");
  return 0;
}
int vmostFileDescriptorGet(int *fd) {
  *fd = g_sp[0];
  return 0;
}
int vmostProcessMessages(void) {
  char c[256];
  if (read(g_sp[0], c, sizeof c) < 0) {
  }
  while (g_an_h != g_an_t) {
    Ans a = g_ans[g_an_h++ % 4096];
    a.m.data = a.d;
    if (g_cb)
      g_cb(&a.m, 0);
  }
  return 0;
}
int vmostOwnAddrGet(uint16_t *a) {
  *a = 0x0100;
  return 0;
}
int vmostMPRGet(uint8_t *a) {
  *a = 0;
  return 0;
}
int vmostGetNetworkMasterConfigurationStatus(uint32_t *a) {
  *a = 0;
  return 0;
}
int vmostRegisterToEvents(VMost_NetEventCb a) {
  (void)a;
  return 0;
}
int vmostRegisterToEventsExt(VMost_NetEventCbExt a) {
  (void)a;
  return 0;
}
int vmostFblockShadowRegister(uint8_t f, uint8_t i) {
  fprintf(g_log, "SHADOW %02x %02x\n", f, i);
  return 0;
}
int vmostFblockShadowDeregister(uint8_t f, uint8_t i) {
  fprintf(g_log, "UNSHADOW %02x %02x\n", f, i);
  return 0;
}
int vmostGetRegisteredFblocks(VMost_FBlock_Registration_t *r, uint32_t *n) {
  r[0].fblock_id = 0x82;
  r[0].inst_id = 0;
  r[0].dev_addr = 0x0101;
  *n = 1;
  return 0;
}
int vmostGetRegisteredFblockShadows(VMost_FBlock_Registration_t *r, uint32_t *n) {
  (void)r;
  *n = 0;
  return 0;
}
int vmostMostMsgSend(VMost_Msg_t *m) {
  const uint8_t *d = m->data;
  uint16_t n = m->data_len;
  fprintf(g_log, "TX %04x %02x %02x %03x %x %u %u ", m->dev_addr, m->fblock_id, m->inst_id, m->func_id, (unsigned)m->op_type,
          (unsigned)m->reserved_14, n);
  for (unsigned i = 0; i < n; i++)
    fprintf(g_log, "%02x", d[i]);
  fprintf(g_log, "\n");
  if (m->fblock_id == 0xF1 && m->inst_id == 0x05) {
    uint8_t s[8] = { 1, 1, 0x82, 0, 3, 0, 0, 0 };
    ans(0x0100, 0xF1, 0x06, 0x0000, VMOST_OP_STATUS, s, 8);
    return 0;
  }
  if (m->fblock_id != 0x82)
    return 0;
  int refuse = getenv("FAKE_REFUSE") && atoi(getenv("FAKE_REFUSE"));
  uint16_t h = n >= 2 ? (uint16_t)(d[0] << 8 | d[1]) : 0;
  if (m->func_id == 0x200 && n >= 4) {
    uint8_t a[4] = { d[0], d[1], 0, (uint8_t)(0x10 + h) };
    if (h < 16)
      g_created[h] = 1;
    ans(0x0101, 0x82, 0, 0x200, 0x0D, a, 4);
    return 0;
  }
  int known = h >= 0x11 && h < 0x10 + 16 && g_created[h - 0x10];
  if (refuse || (!known && m->func_id != 0x300)) {
    uint8_t e[3] = { d[0], d[1], 0x05 };
    ans(0x0101, 0x82, 0, m->func_id, 0x09, e, 3);
    return 0;
  }
  if (m->func_id == 0xC04) {
    int lane = h == 0x17 || h == 0x18;
    uint8_t a[6] = { d[0], d[1], 0, (uint8_t)(lane ? 184 : 120), 0, (uint8_t)(lane ? 17 : 72) };
    ans(0x0101, 0x82, 0, 0xC04, 0x0D, a, 6);
    return 0;
  }
  if (m->func_id == 0x203 && h >= 0x11 && h < 0x20)
    g_created[h - 0x10] = 0;
  uint8_t a[2] = { d[0], d[1] };
  ans(0x0101, 0x82, 0, m->func_id, m->op_type == VMOST_OP_START_RESULT || m->op_type == VMOST_OP_SET ? 0x0C : 0x0D, a, 2);
  return 0;
}
int vmostMostPacketizerFlush(uint16_t a, uint8_t b, uint8_t c, uint16_t d, uint32_t e) {
  (void)a;
  (void)b;
  (void)c;
  (void)d;
  (void)e;
  fprintf(g_log, "FLUSH\n");
  return 0;
}
const char *vmostErrToString(int a) {
  (void)a;
  return "fake";
}
char *vmostMessageToString(const VMost_Msg_t *a) {
  (void)a;
  return 0;
}
int LogDefaultDomainSet(const char *a) {
  (void)a;
  return 0;
}
int LogSetDLTApplicationID(const char *a, const char *b) {
  (void)a;
  (void)b;
  return 0;
}
