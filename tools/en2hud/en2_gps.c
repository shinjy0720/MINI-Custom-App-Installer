/* en2_gps.c — EntryNav2's own GNSS for the speed cameras (12/19, the user: "GPS 가 들어오는 엔트리내비도 있다").
 *
 * Some EntryNav2 head units keep their GNSS fixes in a shared-memory ring, /dev/shm/Shm_GnsssvGpsInfo. Read only: open O_RDONLY,
 * two whole reads that must match (the ring is written while we read; a torn read is dropped), every 500 ms at most. Nothing is
 * written, signalled or registered. The layouts (facts, as published with Jiraiya43/EntryNav2-Android-Auto platform/evo_gps.hpp and
 * the F57-HUD package's notes; this file is our own code):
 *   24,648 bytes (0x6048) "external": 16 slots of 0x600 at 0x48, the newest = the largest u64 stamp at slot+0;
 *     +8 double lat, +16 double lon, +28 u32 position flags ((f & 3) == 3: a valid fix), +40 float speed m/s, +48 float heading deg,
 *     +52 u32 course flags (bit 0 speed, bit 2 heading).
 *   16,984 bytes (0x4258) "internal": u32 next index at 0, 64 slots of 0x108 at 0x44; the newest slot walking back from next with
 *     [0] == 4 and [1] == 0x11 and u32 length at +4 in 0x3a..256; its payload at slot+8: [0] kind 1 or 2, [4] south, [5] west,
 *     [6] lat degrees + u32 @8 / 6,000,000, [12] lon degrees + u32 @16 / 6,000,000, u32 @28 speed mm/s, u16 @44 course 0.01 deg.
 * A fix whose record has not changed for 5 s is stale (no fix). The heading only above 0.5 m/s (the receiver's own rule there).
 *
 * en2_gps(out): out[0] lat 1e-5 deg, out[1] lon 1e-5 deg, out[2] heading deg (0 north, clockwise; -1 unknown), out[3] km/h.
 * Returns 1 with a fresh valid fix. hud.h (patch_hud_en2.py) uses it for the cameras when its own GPS (NBT's MOST) has none.
 */
#include <fcntl.h>
#include <stdint.h>
#include <string.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>
#include <pthread.h>

#ifndef EN2_GPS_PATH
#define EN2_GPS_PATH "/dev/shm/Shm_GnsssvGpsInfo"
#endif
#define GPS_EXT 0x6048u
#define GPS_INT 0x4258u

static uint8_t g_ga[GPS_EXT], g_gb[GPS_EXT];
static pthread_mutex_t g_gl = PTHREAD_MUTEX_INITIALIZER;
static uint64_t g_gPollMs, g_gSeenMs, g_gFp;
static int g_gHave, g_gOut[4], g_gValid;

static uint64_t gps_now(void) {
  struct timespec t;
  clock_gettime(CLOCK_MONOTONIC, &t);
  return (uint64_t)t.tv_sec * 1000u + (uint64_t)t.tv_nsec / 1000000u;
}
/* no libm: round to the nearest 1e-5 degree */
static int e5(double d) { d *= 100000.0; return (int)(d < 0 ? d - 0.5 : d + 0.5); }
#define isfinite(x) __builtin_isfinite(x)
static uint32_t gu32(const uint8_t *p) { uint32_t v; memcpy(&v, p, 4); return v; }
static uint64_t gu64(const uint8_t *p) { uint64_t v; memcpy(&v, p, 8); return v; }
static double gf64(const uint8_t *p) { double v; memcpy(&v, p, 8); return v; }
static float gf32(const uint8_t *p) { float v; memcpy(&v, p, 4); return v; }
static uint64_t gfnv(const uint8_t *p, unsigned n) {
  uint64_t h = 1469598103934665603ULL;
  for (unsigned i = 0; i < n; i++)
    h = (h ^ p[i]) * 1099511628211ULL;
  return h;
}

static int readAll(int fd, uint8_t *b, unsigned len) {
  for (unsigned d = 0; d < len;) {
    ssize_t n = pread(fd, b + d, len - d, (off_t)d);
    if (n <= 0)
      return 0;
    d += (unsigned)n;
  }
  return 1;
}

/* decode the newest record: 1 with a valid fix (o filled), *fp = its fingerprint (changes when the receiver writes a new one) */
static int decode(const uint8_t *b, unsigned len, int o[4], uint64_t *fp) {
  *fp = 0;
  if (len == GPS_EXT) {
    int best = -1;
    uint64_t bt = 0;
    for (int i = 0; i < 16; i++) {
      uint64_t t = gu64(b + 0x48 + (unsigned)i * 0x600);
      if (t > bt)
        bt = t, best = i;
    }
    if (best < 0)
      return 0;
    const uint8_t *r = b + 0x48 + (unsigned)best * 0x600;
    *fp = gfnv(r, 56);
    double lat = gf64(r + 8), lon = gf64(r + 16);
    if ((gu32(r + 28) & 3u) != 3u || !isfinite(lat) || !isfinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180)
      return 0;
    uint32_t cf = gu32(r + 52);
    float sp = gf32(r + 40), hd = gf32(r + 48);
    int kmh = -1, hdg = -1;
    if ((cf & 1u) && isfinite(sp) && sp >= 0 && sp < 70)
      kmh = (int)(sp * 3.6f + 0.5f);
    if (kmh >= 0 && (cf & 4u) && isfinite(hd) && hd >= 0 && hd < 360 && sp >= 0.5f)
      hdg = (int)hd;
    o[0] = e5(lat), o[1] = e5(lon), o[2] = hdg, o[3] = kmh < 0 ? 0 : kmh;
    return 1;
  }
  if (len == GPS_INT) {
    uint32_t next = gu32(b);
    if (next >= 64u)
      return 0;
    const uint8_t *r = 0;
    for (unsigned age = 1; age < 64u && !r; age++) {
      const uint8_t *c = b + 0x44 + ((next + 64u - age) & 63u) * 0x108u;
      uint32_t l = gu32(c + 4);
      if (c[0] == 4 && c[1] == 0x11 && l >= 0x3au && l <= 256u)
        r = c;
    }
    if (!r)
      return 0;
    const uint8_t *p = r + 8;
    *fp = gfnv(p, 0x3a);
    uint32_t lf = gu32(p + 8), of = gu32(p + 16);
    if ((p[0] != 1 && p[0] != 2) || p[4] > 1 || p[5] > 1 || lf >= 6000000u || of >= 6000000u)
      return 0;
    double lat = p[6] + lf / 6000000.0, lon = p[12] + of / 6000000.0;
    if (p[4]) lat = -lat;
    if (p[5]) lon = -lon;
    if (lat < -90 || lat > 90 || lon < -180 || lon > 180)
      return 0;
    uint32_t mms = gu32(p + 28);
    uint16_t crs;
    memcpy(&crs, p + 44, 2);
    double sp = mms / 1000.0;
    int kmh = sp < 70 ? (int)(sp * 3.6 + 0.5) : 0;
    o[0] = e5(lat), o[1] = e5(lon);
    o[2] = (sp >= 0.5 && sp < 70 && crs < 36000u) ? crs / 100 : -1;
    o[3] = kmh;
    return 1;
  }
  return 0;
}

int en2_gps(int out[4]) {
  pthread_mutex_lock(&g_gl);
  uint64_t now = gps_now();
  if (!g_gPollMs || now - g_gPollMs >= 500u) {
    g_gPollMs = now | 1u;
    int fd = open(EN2_GPS_PATH, O_RDONLY | O_CLOEXEC | O_NONBLOCK);
    if (fd >= 0) {
      struct stat st;
      unsigned len = fstat(fd, &st) == 0 && S_ISREG(st.st_mode) ? (unsigned)st.st_size : 0;
      if (len == GPS_EXT || len == GPS_INT) {
        int same = 0;
        for (int k = 0; k < 3 && !same; k++)
          same = readAll(fd, g_ga, len) && readAll(fd, g_gb, len) && !memcmp(g_ga, g_gb, len);
        if (same) {
          int o[4];
          uint64_t fp;
          int ok = decode(g_ga, len, o, &fp);
          if (!g_gHave || fp != g_gFp) {  // a new record
            g_gHave = 1, g_gFp = fp, g_gSeenMs = now;
            g_gValid = ok;
            if (ok)
              memcpy(g_gOut, o, sizeof o);
          }
        }
      }
      close(fd);
    }
  }
  int fresh = g_gHave && g_gValid && now - g_gSeenMs <= 5000u;
  if (fresh)
    memcpy(out, g_gOut, sizeof g_gOut);
  pthread_mutex_unlock(&g_gl);
  return fresh;
}
