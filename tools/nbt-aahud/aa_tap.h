/* aa_tap.h - reconstruct AA channel-10 nav from interposed recv()+SSL_read() streams (freestanding C).
 *
 * nbt-aad reads each aasdk frame header in plaintext from the socket, then (for encrypted frames) feeds the
 * ciphertext payload through a BIO and SSL_read to get the plaintext (src/aa_session.cpp, src/aa_cryptor.cpp).
 * SSL_read therefore yields plaintext WITHOUT the channel; the channel lives only in the plaintext socket header.
 * The RX path is single-threaded and strictly ordered: header -> payload(ciphertext) -> BIO_write+SSL_read ->
 * next header. So feeding this tap (a) every byte read from the socket and (b) every SSL_read plaintext lets it
 * recover, per frame, the channel and the decrypted payload by ordering, mirroring aa_session's framing and its
 * per-channel FIRST/MIDDLE/LAST/BULK reassembly. Only channel 10 (nav) is kept; other channels are skipped.
 * On a complete nav message it runs aa_nav.h and updates `nav`.
 *
 * aasdk frame header: [channel:1][flags:1][length:2 BE]; flags&0x03 = 0 MIDDLE,1 FIRST,2 LAST,3 BULK;
 * flags&0x08 = encrypted. A FIRST frame carries an extra 4-byte total size after the length (value unused here).
 */
#ifndef AA_TAP_H
#define AA_TAP_H
#include "aa_nav.h"   /* stdint/stddef + memcpy/memset externs (freestanding) */
#include <stdint.h>
#include <stddef.h>

#define AA_CH_NAV     10
#define AA_PTEXT_CAP  4096      /* one nav frame's plaintext (nav messages are small) */
#define AA_REASM_CAP  16384     /* reassembled nav message across fragments            */

enum { AA_ST_HDR = 0, AA_ST_EXT, AA_ST_PAY };

typedef struct {
    int st;                           /* framing state */
    uint8_t hdr[4]; int hdr_n;        /* collecting the 4-byte header */
    int ext_n;                        /* collecting FIRST's 4-byte total */
    uint32_t pay_remain;              /* payload bytes left in the current frame */
    uint8_t ch, flags; int enc;       /* current frame */
    int pending;                      /* current frame's payload consumed, flush at next header */

    uint8_t ptext[AA_PTEXT_CAP]; size_t ptext_n; int ptext_ovf;   /* current frame plaintext (ch==NAV only) */
    uint8_t reasm[AA_REASM_CAP]; size_t reasm_n; int reasm_on, reasm_ovf;  /* nav fragment reassembly */

    aa_nav_t nav; unsigned updates;   /* latest parsed guidance + change counter */
} aa_tap_t;

static void aa_tap_init(aa_tap_t* t) { memset(t, 0, sizeof *t); t->nav.active = -1; }

/* A finished frame (ch, flags, plaintext body) -> nav reassembly -> parser. Only channel 10 matters. */
static void aa_tap_frame(aa_tap_t* t) {
    if (t->ch != AA_CH_NAV || t->ptext_ovf) return;
    const uint8_t* body = t->ptext; size_t n = t->ptext_n;
    int ftype = t->flags & 0x03;
    const uint8_t* msg; size_t mlen;
    if (ftype == 0x03) { msg = body; mlen = n; }              /* BULK: standalone message */
    else {
        if (ftype == 0x01) { t->reasm_n = 0; t->reasm_on = 1; t->reasm_ovf = 0; }  /* FIRST */
        if (!t->reasm_on) return;                             /* MIDDLE/LAST with no FIRST */
        if (t->reasm_n + n > AA_REASM_CAP) t->reasm_ovf = 1;
        else { memcpy(t->reasm + t->reasm_n, body, n); t->reasm_n += n; }
        if (ftype != 0x02) return;                            /* wait for LAST */
        t->reasm_on = 0;
        if (t->reasm_ovf) return;
        msg = t->reasm; mlen = t->reasm_n;
    }
    if (mlen < 2) return;
    uint16_t id = (uint16_t)((msg[0] << 8) | msg[1]);
    aa_nav_feed(&t->nav, id, msg + 2, mlen - 2);
    t->updates++;
}

/* Feed bytes read from the AA socket (your recv()/read() hook). */
static void aa_tap_rx(aa_tap_t* t, const uint8_t* b, size_t n) {
    size_t i = 0;
    while (i < n) {
        if (t->st == AA_ST_HDR) {
            if (t->hdr_n == 0 && t->pending) { aa_tap_frame(t); t->pending = 0; }
            t->hdr[t->hdr_n++] = b[i++];
            if (t->hdr_n == 4) {
                t->ch = t->hdr[0]; t->flags = t->hdr[1]; t->enc = (t->flags & 0x08) ? 1 : 0;
                t->pay_remain = (uint32_t)((t->hdr[2] << 8) | t->hdr[3]);
                t->hdr_n = 0; t->ptext_n = 0; t->ptext_ovf = 0;
                if ((t->flags & 0x03) == 0x01) { t->st = AA_ST_EXT; t->ext_n = 0; }
                else if (t->pay_remain) { t->st = AA_ST_PAY; }
                else { t->pending = 1; t->st = AA_ST_HDR; }
            }
            continue;
        }
        if (t->st == AA_ST_EXT) {
            t->ext_n++; i++;
            if (t->ext_n == 4) {
                if (t->pay_remain) t->st = AA_ST_PAY;
                else { t->pending = 1; t->st = AA_ST_HDR; }
            }
            continue;
        }
        /* AA_ST_PAY */
        uint32_t avail = (uint32_t)(n - i);
        uint32_t take = t->pay_remain < avail ? t->pay_remain : avail;
        if (!t->enc && t->ch == AA_CH_NAV) {                  /* unencrypted nav: payload IS plaintext */
            if (t->ptext_n + take > AA_PTEXT_CAP) t->ptext_ovf = 1;
            else { memcpy(t->ptext + t->ptext_n, b + i, take); t->ptext_n += take; }
        }
        i += take; t->pay_remain -= take;
        if (t->pay_remain == 0) { t->pending = 1; t->st = AA_ST_HDR; }
    }
}

/* Feed plaintext returned by a successful SSL_read (your SSL_read hook). */
static void aa_tap_ssl(aa_tap_t* t, const uint8_t* b, size_t n) {
    if (!t->enc || t->ch != AA_CH_NAV) return;                /* only the nav channel's plaintext is kept */
    if (t->ptext_n + n > AA_PTEXT_CAP) { t->ptext_ovf = 1; return; }
    memcpy(t->ptext + t->ptext_n, b, n); t->ptext_n += n;
}

/* Call when the AA socket closes/resets. */
static void aa_tap_reset(aa_tap_t* t) {
    if (t->pending) aa_tap_frame(t);
    t->st = AA_ST_HDR; t->hdr_n = 0; t->ext_n = 0; t->pay_remain = 0;
    t->pending = 0; t->ptext_n = 0; t->ptext_ovf = 0; t->reasm_on = 0; t->reasm_n = 0;
}

#endif /* AA_TAP_H */
