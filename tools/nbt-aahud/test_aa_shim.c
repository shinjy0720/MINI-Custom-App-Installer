/* Host test for aa_hud_shim.c's no-conflict rules (gcc on the build host; the real target is QNX ARM).
 *  1) nav plaintext from SSL_read -> our record (source::androidauto), nbt-aad's data returned untouched
 *  2) SSL_free (session over) -> our record turns inactive (no stale arrow)
 *  3) a record that is not ours (no source::androidauto) is NEVER overwritten by a clear
 *  4) non-nav plaintext (other channels) leaves the record alone
 * dlsym is redirected to fakes standing in for OpenSSL. */
#define RG_PPS "/tmp/aahud-test-routeguidance"
#define dlsym test_dlsym
void* test_dlsym(void*, const char*);
static int kicks;
void aa_draw_kick(void) { kicks++; }
#include "aa_hud_shim.c"
#include <assert.h>
#include <stdio.h>
#include <string.h>

/* ---- fake OpenSSL ---- */
static const uint8_t* q_data; static int q_len;
static int fake_read(SSL* s, void* b, int n) { (void)s; if (q_len <= 0 || q_len > n) return -1; memcpy(b, q_data, q_len); int r = q_len; q_len = 0; return r; }
static int fake_obj;
static SSL* fake_new(SSL_CTX* c) { (void)c; return (SSL*)&fake_obj; }
static int freed;
static void fake_free(SSL* s) { (void)s; freed++; }
void* test_dlsym(void* h, const char* n) {
    (void)h;
    if (!strcmp(n, "SSL_read")) return (void*)fake_read;
    if (!strcmp(n, "SSL_new"))  return (void*)fake_new;
    if (!strcmp(n, "SSL_free")) return (void*)fake_free;
    return 0;
}

/* ---- helpers ---- */
typedef struct { uint8_t b[512]; size_t n; } pb;
static void vput(pb* o, uint64_t v) { do { uint8_t c = v & 0x7f; v >>= 7; if (v) c |= 0x80; o->b[o->n++] = c; } while (v); }
static void key(pb* o, int f, int w) { vput(o, ((uint64_t)f << 3) | (uint64_t)w); }
static void vf(pb* o, int f, uint64_t v) { key(o, f, 0); vput(o, v); }
static void ld(pb* o, int f, const uint8_t* s, size_t n) { key(o, f, 2); vput(o, n); memcpy(o->b + o->n, s, n); o->n += n; }
static void msg(pb* out, uint16_t id, const pb* body) { out->n = 0; out->b[0] = id >> 8; out->b[1] = id & 0xff; out->n = 2; memcpy(out->b + 2, body->b, body->n); out->n += body->n; }

static void put_record(const char* text) {
    char rec[RG_PPS_SIZE]; memset(rec, 0, sizeof rec); strncpy(rec, text, sizeof rec - 1);
    FILE* f = fopen(RG_PPS, "wb"); assert(f); fwrite(rec, 1, sizeof rec, f); fclose(f);
}
static void get_record(char* out) {
    FILE* f = fopen(RG_PPS, "rb"); assert(f); size_t n = fread(out, 1, RG_PPS_SIZE, f); fclose(f); out[n < RG_PPS_SIZE ? n : RG_PPS_SIZE - 1] = 0;
}
static void feed(SSL* s, const pb* m) {
    uint8_t buf[512]; q_data = m->b; q_len = (int)m->n;
    int r = SSL_read(s, buf, sizeof buf);
    assert(r == (int)m->n && !memcmp(buf, m->b, m->n));       /* nbt-aad gets exactly what OpenSSL returned */
}

int main(void) {
    char rec[RG_PPS_SIZE];
    const char* carplay = "@routeguidance\nroute_state:n:1\nmaneuver_state:n:1\nmaneuver_type:n:2\ncurrent_road::CarPlay Rd\n";

    /* 3a) a new daemon/session must not wipe a CarPlay record */
    put_record(carplay);
    SSL* s = SSL_new((SSL_CTX*)0);
    get_record(rec); assert(!strcmp(rec, carplay));

    /* 4) non-nav plaintext (e.g. a media message) leaves the record alone */
    { pb b; b.n = 0; vf(&b, 1, 77); pb m; msg(&m, 0x8001, &b); feed(s, &m); }
    get_record(rec); assert(!strcmp(rec, carplay));

    /* 1) AA nav -> our record */
    { pb b; b.n = 0; vf(&b, 1, 1); pb m; msg(&m, 0x8003, &b); feed(s, &m); }                       /* ACTIVE */
    { pb mv; mv.n = 0; vf(&mv, 1, 17); pb rd; rd.n = 0; ld(&rd, 1, (const uint8_t*)"Gangnam-daero", 13);
      pb st; st.n = 0; ld(&st, 1, mv.b, mv.n); ld(&st, 2, rd.b, rd.n);
      pb b; b.n = 0; ld(&b, 1, st.b, st.n); pb m; msg(&m, 0x8006, &b); feed(s, &m); }
    get_record(rec);
    assert(strstr(rec, "source::androidauto") && strstr(rec, "route_state:n:1") && strstr(rec, "Gangnam-daero"));
    assert(kicks >= 1);                                          /* the drawing was started on navigation */

    /* 2) session teardown -> inactive record, real SSL_free still called */
    SSL_free(s);
    assert(freed == 1);
    get_record(rec);
    assert(strstr(rec, "source::androidauto") && strstr(rec, "route_state:n:0") && !strstr(rec, "Gangnam-daero"));

    /* 3b) CarPlay takes over afterwards; another AA teardown must not touch it */
    put_record(carplay);
    s = SSL_new((SSL_CTX*)0);
    SSL_free(s);
    get_record(rec); assert(!strcmp(rec, carplay));

    remove(RG_PPS);
    printf("AA-SHIM OK (nav->record, teardown clears ours, CarPlay record untouched, pass-through intact)\n");
    return 0;
}
