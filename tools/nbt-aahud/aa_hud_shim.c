/* aa_hud_shim.c - LD_PRELOAD shim for the prebuilt nbt-aad daemon (Android Auto -> our HUD renderer).
 *
 * nbt-aad decrypts each AA frame payload with SSL_read (src/aa_cryptor.cpp). We interpose SSL_read, and for each
 * returned plaintext that looks like an Android Auto channel-10 navigation message (a 2-byte big-endian id of
 * 0x8003/0x8006/0x8007 plus a structurally valid body), we parse it (aa_nav.h) and translate it (aa_to_rg.h) into
 * the carplay-advanced routeguidance record. The existing, car-proven HUD renderer (hud.h, 6WA+6WB) then draws
 * Android Auto guidance UNCHANGED. nbt-aad's own HUD output is left off (shadow mode, NBT_HUDTERM=log) so only our
 * renderer owns the HUDTerminal.
 *
 * Freestanding like librghook: no system headers; libc/dl symbols are declared here and resolved at run time inside
 * nbt-aad (link against the stub libc.so.3 soname, --allow-shlib-undefined for dlsym/SSL_read). No nbt-aad rebuild,
 * no QNX SDP.
 *
 * Build (matches build.sh): clang -target armv7-none-eabi -march=armv7-a -mfloat-abi=soft -ffreestanding -fPIC -Os
 *   -mno-unaligned-access -fno-exceptions -fno-rtti -nostdlib -Wno-everything -c aa_hud_shim.c
 *   ld.lld -shared ... -soname libaahud.so -o libaahud.so aa_hud_shim.o -L stubs -l:libc.so.3
 * then LD_PRELOAD=/opt/aa/libaahud.so on the nbt-aad process (the wrapper does this).
 */
#include "aa_to_rg.h"   /* -> aa_nav.h: stdint/stddef + memcpy/memset externs; snprintf extern */

/* OpenSSL / libc / libdl symbols, declared (not included); resolved at run time in the host process. */
typedef struct ssl_st SSL;
extern void* dlsym(void*, const char*);
#ifndef RTLD_NEXT
#define RTLD_NEXT ((void*)-1L)
#endif
extern int  open(const char*, int, ...);
extern long write(int, const void*, unsigned long);
extern int  close(int);

#define RG_PPS         "/dev/shmem/carplaymenu-routeguidance"
#define RG_PPS_SIZE    2048
#define O_WRONLY_CREAT 0x101   /* QNX O_WRONLY|O_CREAT, NO O_TRUNC (rghook.c: /dev/shmem has no rename, O_TRUNC leaves a tail) */

typedef int (*ssl_read_fn)(SSL*, void*, int);
static ssl_read_fn real_ssl_read = 0;
static aa_nav_t g_nav;

/* Write the whole fixed record at offset 0, NUL-padded, in one write() (matches librghook's publish on /dev/shmem). */
static void publish(void) {
    char rec[RG_PPS_SIZE];
    memset(rec, 0, sizeof rec);
    int k = aa_to_rg_text(&g_nav, rec, sizeof rec);
    if (k <= 0) return;
    int fd = open(RG_PPS, O_WRONLY_CREAT, 0644);
    if (fd < 0) return;
    write(fd, rec, sizeof rec);
    close(fd);
}

/* Does this plaintext look like a channel-10 nav message we use? Structural check keeps other channels' ids out. */
static int nav_looks(uint16_t id, const uint8_t* b, unsigned long n) {
    if (id == 0x8003) { uint64_t s; return n <= 6 && aa_scan(b, (size_t)n, 1, 0, 0, 0, &s) && s >= 1 && s <= 3; }
    if (id == 0x8006) { const uint8_t* sp; size_t sl; return aa_scan(b, (size_t)n, 1, 2, &sp, &sl, 0); }
    if (id == 0x8007) { const uint8_t* sp; size_t sl; return aa_scan(b, (size_t)n, 1, 2, &sp, &sl, 0); }
    return 0;   /* legacy 0x8004/0x8005 only via aa_tap (fd-correlated) */
}

int SSL_read(SSL* ssl, void* buf, int num) {
    static int inited = 0;
    if (!inited) { g_nav.active = -1; inited = 1; }   /* lazy init; no static constructor (freestanding) */
    if (!real_ssl_read) real_ssl_read = (ssl_read_fn)dlsym(RTLD_NEXT, "SSL_read");
    int ret = real_ssl_read ? real_ssl_read(ssl, buf, num) : -1;
    if (ret > 2 && buf) {
        const uint8_t* p = (const uint8_t*)buf;
        uint16_t id = (uint16_t)((p[0] << 8) | p[1]);
        if (nav_looks(id, p + 2, (unsigned long)ret - 2)) {
            aa_nav_feed(&g_nav, id, p + 2, (size_t)ret - 2);
            publish();
        }
    }
    return ret;
}
