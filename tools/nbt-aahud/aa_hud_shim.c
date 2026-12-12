/* aa_hud_shim.c - LD_PRELOAD shim for the prebuilt nbt-aad daemon (Android Auto -> the HUD, AA HUD 고급설정).
 *
 * nbt-aad decrypts each AA frame payload with SSL_read (src/aa_cryptor.cpp). We interpose SSL_read, and for each
 * returned plaintext that looks like an Android Auto channel-10 navigation message (a 2-byte big-endian id of
 * 0x8003/0x8006/0x8007 plus a structurally valid body), we parse it (aa_nav.h) and translate it (aa_to_rg.h) into
 * a routeguidance record of our own (/dev/shmem/aahud-routeguidance). The HUD drawing code of the CarPlay HUD
 * 고급설정 (hud.h, 6WA+6WB), built as an AA copy into this same library (aa_draw.cpp), runs inside nbt-aad and draws it:
 * CarPlay's copy lives in mm-ipod for a CarPlay session, ours in nbt-aad for an Android Auto session. nbt-aad's own HUD
 * output is left off (shadow mode, NBT_HUDTERM=log) so only ours owns the HUDTerminal.
 *
 * 무충돌 규칙
 *  - nbt-aad: every hook calls the real function first and returns its result untouched. Nothing is blocked,
 *    delayed or changed; we only read the plaintext nbt-aad already got.
 *  - children: LD_PRELOAD (set in nbt-aad.env) is inherited by what nbt-aad spawns (pfctl, LayerManagerControl,
 *    kombi-player...). The shim acts only when its process is nbt-aad (/proc/self/exefile); elsewhere every hook is a
 *    plain pass-through.
 *  - CarPlay HUD 고급설정: nothing is shared. Our record, switches (/var/opt/hmi/data/rw/aahudmenu), log and MOST client
 *    name are our own; CarPlay's files are never opened. (A record is still only cleared when it is ours.)
 *  - stale arrow: SSL_new (a new AA session) and SSL_free (the session's teardown: phone unplugged, AA stopped) clear
 *    our record, and so does the shim's first call in a new nbt-aad (a daemon killed mid-route left one behind).
 *
 * Freestanding like librghook: no system headers; libc/dl symbols are declared here and resolved at run time inside
 * nbt-aad (link against the stub libc.so.3 soname, --allow-shlib-undefined). No nbt-aad rebuild, no QNX SDP.
 * Build: build-nbt-aahud.sh. Loaded by LD_PRELOAD=/var/opt/aahud/libaahud.so in nbt-aad.env (install.sh).
 */
#include "aa_to_rg.h"   /* -> aa_nav.h: stdint/stddef + memcpy/memset externs; snprintf extern */

/* OpenSSL / libc / libdl symbols, declared (not included); resolved at run time in the host process. */
typedef struct ssl_st SSL;
typedef struct ssl_ctx_st SSL_CTX;
extern void* dlsym(void*, const char*);
extern void* dlopen(const char*, int);
/* QNX has no useful RTLD_NEXT (rghook.c says so too; car 2026-12-11: dlsym(RTLD_NEXT) gave nothing, our SSL_read returned -1
 * and Android Auto never got its TLS up). The real OpenSSL functions are looked up on libssl's own handle instead. */
extern int  open(const char*, int, ...);
extern long read(int, void*, unsigned long);
extern long write(int, const void*, unsigned long);
extern int  close(int);

#ifndef RG_PPS
#define RG_PPS         "/dev/shmem/aahud-routeguidance"   /* our own record: hud.h's kPps in the AA copy (build-aa-variant.sh) */
#endif
#define RG_PPS_SIZE    2048
#define O_RDONLY_      0x000
#define O_WRONLY_CREAT 0x101   /* QNX O_WRONLY|O_CREAT, NO O_TRUNC (rghook.c: /dev/shmem has no rename, O_TRUNC leaves a tail) */
#define OUR_SOURCE     "source::androidauto"

typedef int   (*ssl_read_fn)(SSL*, void*, int);
typedef SSL*  (*ssl_new_fn)(SSL_CTX*);
typedef void  (*ssl_free_fn)(SSL*);
/* nbt-aad's NEEDED is libssl.so.2 (RPATH /opt/mm/lib:/lib:/usr/lib); dlopen of a loaded library returns its handle. Never our own
 * function (no recursion). */
static void* real_sym(const char* name, void* self) {
    static const char* const libs[] = { "libssl.so.2", "libssl.so", "/usr/lib/libssl.so.2", "/lib/libssl.so.2",
                                        "/opt/mm/lib/libssl.so.2", 0 };
    for (int i = 0; libs[i]; i++) {
        void* h = dlopen(libs[i], 2 /* RTLD_NOW */);
        void* f = h ? dlsym(h, name) : 0;
        if (f && f != self) return f;
    }
    return 0;
}
static ssl_read_fn real_ssl_read = 0;
static ssl_new_fn  real_ssl_new  = 0;
static ssl_free_fn real_ssl_free = 0;
static aa_nav_t g_nav;
static int g_on = -1;          /* -1 not decided, 0 not nbt-aad (pass-through), 1 nbt-aad */
static SSL* g_ssl = 0;         /* the AA session's SSL object (the one SSL_read has seen nav on) */

/* ---- small freestanding helpers ------------------------------------------------------------------------------ */
static int ends_with(const char* s, unsigned long n, const char* tail) {
    unsigned long t = 0; while (tail[t]) t++;
    if (n < t) return 0;
    for (unsigned long i = 0; i < t; i++) if (s[n - t + i] != tail[i]) return 0;
    return n == t || s[n - t - 1] == '/';
}
static int contains(const char* s, unsigned long n, const char* needle) {
    unsigned long m = 0; while (needle[m]) m++;
    for (unsigned long i = 0; i + m <= n; i++) {
        unsigned long j = 0; while (j < m && s[i + j] == needle[j]) j++;
        if (j == m) return 1;
    }
    return 0;
}

/* Is this process nbt-aad? QNX: /proc/self/exefile holds the executable's path. Unknown -> assume yes only if the
 * file can't be read at all (the hooks below fire only on OpenSSL calls, which in practice is nbt-aad). */
static int is_nbt_aad(void) {
    char p[256];
    int fd = open("/proc/self/exefile", O_RDONLY_);
    if (fd < 0) return 1;
    long n = read(fd, p, sizeof p - 1);
    close(fd);
    if (n <= 0) return 1;
    while (n > 0 && (p[n - 1] == '\n' || p[n - 1] == 0)) n--;
    return ends_with(p, (unsigned long)n, "nbt-aad");
}

/* ---- the record ---------------------------------------------------------------------------------------------- */
/* Write the whole fixed record at offset 0, NUL-padded, in one write() (matches librghook's publish on /dev/shmem). */
static void write_record(const aa_nav_t* nav) {
    char rec[RG_PPS_SIZE];
    memset(rec, 0, sizeof rec);
    int k = aa_to_rg_text(nav, rec, sizeof rec);
    if (k <= 0) return;
    int fd = open(RG_PPS, O_WRONLY_CREAT, 0644);
    if (fd < 0) return;
    write(fd, rec, sizeof rec);
    close(fd);
}
/* Is the record on disk ours (written by this shim)? A CarPlay record (librghook) is never ours. */
static int record_is_ours(void) {
    char rec[RG_PPS_SIZE];
    int fd = open(RG_PPS, O_RDONLY_);
    if (fd < 0) return 0;
    long n = read(fd, rec, sizeof rec);
    close(fd);
    if (n <= 0) return 0;
    unsigned long len = 0; while (len < (unsigned long)n && rec[len]) len++;
    return contains(rec, len, OUR_SOURCE);
}
/* Guidance gone: forget it and, if the record is ours, replace it with an inactive one (route_state 0). */
static void clear_ours(void) {
    memset(&g_nav, 0, sizeof g_nav);
    g_nav.active = -1;
    if (!record_is_ours()) return;
    aa_nav_t off;
    memset(&off, 0, sizeof off);
    off.active = 2;            /* INACTIVE -> route_state 0, no maneuver */
    write_record(&off);
}

/* The drawing (aa_draw.cpp: hud.h in this process). A weak reference: absent (a test build) = no drawing. */
extern void aa_draw_kick(void) __attribute__((weak));

static int on(void) {
    if (g_on < 0) {
        g_on = is_nbt_aad();
        memset(&g_nav, 0, sizeof g_nav);
        g_nav.active = -1;
        if (g_on) clear_ours();  /* a new daemon: an arrow a killed one left behind goes */
    }
    return g_on;
}

/* Does this plaintext look like a channel-10 nav message we use? Structural check keeps other channels' ids out. */
static int nav_looks(uint16_t id, const uint8_t* b, unsigned long n) {
    if (id == 0x8003) { uint64_t s; return n <= 6 && aa_scan(b, (size_t)n, 1, 0, 0, 0, &s) && s >= 1 && s <= 3; }
    if (id == 0x8006) { const uint8_t* sp; size_t sl; return aa_scan(b, (size_t)n, 1, 2, &sp, &sl, 0); }
    if (id == 0x8007) { const uint8_t* sp; size_t sl; return aa_scan(b, (size_t)n, 1, 2, &sp, &sl, 0); }
    return 0;   /* legacy 0x8004/0x8005 only via aa_tap (fd-correlated) */
}

/* ---- now playing (AA media channel 12, 0x8003 MediaPlaybackMetadata {1 song, 2 artist, 3 album, 4 album art, ...}) ------------
 * For hud.h's song line (hud_offnavi "Song title on change"), the same rules as CarPlay's rg_song (rghook.c): the last title/artist
 * kept, seq++ when either changes, the session's first song not counted as a change. Nav's 0x8003 (NavigationStatus) starts with a
 * varint field 1 (key 0x08); the media one with a string field 1 (key 0x0a): that tells them apart. A message with album art arrives
 * in fragments; song and artist come first, so the first fragment is read leniently up to where it is cut. */
#define NP_CAP 128
static struct { char title[NP_CAP], artist[NP_CAP]; unsigned seq, known; } g_np;
static volatile int g_npLock;
static void np_lock(void) { while (__atomic_test_and_set(&g_npLock, __ATOMIC_ACQUIRE)) {} }
static void np_unlock(void) { __atomic_clear(&g_npLock, __ATOMIC_RELEASE); }
static void np_copy(char* d, unsigned cap, const uint8_t* s, unsigned long n) {
    unsigned i = 0;
    for (; i < n && i + 1 < cap && s[i]; i++) d[i] = (char)s[i];
    d[i] = 0;
}
static int np_same(const char* a, const char* b) {
    unsigned i = 0;
    for (; a[i] && a[i] == b[i]; i++) {}
    return a[i] == b[i];
}
/* body = the bytes after the 2-byte id. Returns 1 when it was media metadata with a title. */
static int media_meta(const uint8_t* b, unsigned long n) {
    if (n < 2 || b[0] != 0x0a) return 0;          /* field 1, length-delimited */
    char t[NP_CAP], a[NP_CAP];
    t[0] = a[0] = 0;
    unsigned long i = 0;
    while (i < n) {
        uint64_t key, len;
        size_t p = i;
        if (!aa_rd_varint(b, (size_t)n, &p, &key)) break;
        int f = (int)(key >> 3), w = (int)(key & 7);
        if (w == 0) { uint64_t v; if (!aa_rd_varint(b, (size_t)n, &p, &v)) break; i = p; continue; }
        if (w != 2) break;
        if (!aa_rd_varint(b, (size_t)n, &p, &len)) break;
        unsigned long avail = n - p, take = len < avail ? (unsigned long)len : avail;
        if (f == 1) np_copy(t, sizeof t, b + p, take);
        else if (f == 2) np_copy(a, sizeof a, b + p, take);
        if (len > avail) break;                     /* cut here (a fragment): what came before is kept */
        i = p + (unsigned long)len;
    }
    if (!t[0]) return 0;
    np_lock();
    if (!np_same(t, g_np.title) || !np_same(a, g_np.artist)) {
        np_copy(g_np.title, NP_CAP, (const uint8_t*)t, NP_CAP);
        np_copy(g_np.artist, NP_CAP, (const uint8_t*)a, NP_CAP);
        if (g_np.known) g_np.seq++;
        g_np.known = 1;
    }
    np_unlock();
    return 1;
}
/* hud.h's g_song (aa_draw.cpp). 1 = a song is known. */
int aa_song(char* title, char* artist, unsigned cap, unsigned* seq) {
    np_lock();
    np_copy(title, cap, (const uint8_t*)g_np.title, NP_CAP);
    np_copy(artist, cap, (const uint8_t*)g_np.artist, NP_CAP);
    *seq = g_np.seq;
    int k = g_np.known != 0;
    np_unlock();
    return k;
}

/* ---- hooks: real call first, result untouched ---------------------------------------------------------------- */
int SSL_read(SSL* ssl, void* buf, int num) {
    if (!real_ssl_read) real_ssl_read = (ssl_read_fn)real_sym("SSL_read", (void*)SSL_read);
    int ret = real_ssl_read ? real_ssl_read(ssl, buf, num) : -1;
    if (ret > 2 && buf && on()) {
        const uint8_t* p = (const uint8_t*)buf;
        uint16_t id = (uint16_t)((p[0] << 8) | p[1]);
        /* once per daemon: starts hud.h (if the AA HUD 고급설정 switch is on) on the session's first message, not only when
           navigation speaks: without a route hud.h still draws the no-route screen (compass, road, song, cameras) in 9/10, as the
           CarPlay copy does from the moment CarPlay connects (실차 2026-12-12: no compass before a route was started) */
        if (aa_draw_kick) aa_draw_kick();
        if (nav_looks(id, p + 2, (unsigned long)ret - 2)) {
            g_ssl = ssl;
            aa_nav_feed(&g_nav, id, p + 2, (size_t)ret - 2);
            write_record(&g_nav);
        } else if (id == 0x8003) {
            media_meta(p + 2, (unsigned long)ret - 2);
        }
    }
    return ret;
}

SSL* SSL_new(SSL_CTX* ctx) {
    if (!real_ssl_new) real_ssl_new = (ssl_new_fn)real_sym("SSL_new", (void*)SSL_new);
    SSL* s = real_ssl_new ? real_ssl_new(ctx) : 0;
    if (s && on()) {                                  /* a new AA session starts with no arrow and no song */
        g_ssl = 0; clear_ours();
        np_lock(); g_np.title[0] = g_np.artist[0] = 0; g_np.known = 0; np_unlock();
    }
    return s;
}

void SSL_free(SSL* ssl) {
    if (!real_ssl_free) real_ssl_free = (ssl_free_fn)real_sym("SSL_free", (void*)SSL_free);
    if (ssl && on() && (ssl == g_ssl || !g_ssl)) { g_ssl = 0; clear_ours(); }   /* session over: arrow off */
    if (real_ssl_free) real_ssl_free(ssl);
}
