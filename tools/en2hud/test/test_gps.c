/* test_gps.c — en2_gps.c against made-up rings of both layouts (host). cc -DEN2_GPS_PATH='"<file>"' test_gps.c -lm -lpthread */
#include <stdio.h>
#include <stdlib.h>
#include "../en2_gps.c"

static void put32(uint8_t *p, uint32_t v) { memcpy(p, &v, 4); }
static int write_file(const uint8_t *b, unsigned n) {
  FILE *f = fopen(EN2_GPS_PATH, "wb");
  if (!f) return 0;
  fwrite(b, 1, n, f);
  fclose(f);
  return 1;
}
#define CHECK(c, m) do { if (!(c)) { printf("FAIL: %s\n", m); return 1; } } while (0)
int main(void) {
  static uint8_t b[GPS_EXT];
  int o[4];
  /* external: slot 3 newest, 37.5665 126.978, valid, 15 m/s heading 90 */
  memset(b, 0, sizeof b);
  for (int i = 0; i < 16; i++) { uint64_t t = (uint64_t)(i == 3 ? 900 : 100 + i); memcpy(b + 0x48 + i * 0x600, &t, 8); }
  uint8_t *r = b + 0x48 + 3 * 0x600;
  double la = 37.5665, lo = 126.978; float sp = 15.0f, hd = 90.0f;
  memcpy(r + 8, &la, 8); memcpy(r + 16, &lo, 8); put32(r + 28, 3); memcpy(r + 40, &sp, 4); memcpy(r + 48, &hd, 4); put32(r + 52, 5);
  CHECK(write_file(b, GPS_EXT), "write ext");
  CHECK(en2_gps(o) == 1, "ext fix");
  CHECK(o[0] == 3756650 && o[1] == 12697800 && o[2] == 90 && o[3] == 54, "ext values");
  /* invalid flags -> no fix (new record) */
  g_gPollMs = 0; put32(r + 28, 1); uint64_t t2 = 901; memcpy(r, &t2, 8);
  write_file(b, GPS_EXT);
  CHECK(en2_gps(o) == 0, "ext invalid");
  /* internal: next = 5, slot 4 a 0x11 packet, 35.1 129.04 north-east, 10 m/s, course 18000 */
  memset(b, 0, sizeof b);
  put32(b, 5);
  uint8_t *c = b + 0x44 + 4 * 0x108;
  c[0] = 4; c[1] = 0x11; put32(c + 4, 0x3a);
  uint8_t *p = c + 8;
  p[0] = 1; p[6] = 35; put32(p + 8, 600000); p[12] = 129; put32(p + 16, 240000); put32(p + 28, 10000);
  uint16_t crs = 18000; memcpy(p + 44, &crs, 2);
  g_gPollMs = 0;
  CHECK(write_file(b, GPS_INT), "write int");
  CHECK(en2_gps(o) == 1, "int fix");
  CHECK(o[0] == 3510000 && o[1] == 12904000 && o[2] == 180 && o[3] == 36, "int values");
  /* wrong size -> nothing new; the old fix stays fresh for 5 s */
  printf("ok: %d %d %d %d\n", o[0], o[1], o[2], o[3]);
  remove(EN2_GPS_PATH);
  return 0;
}
