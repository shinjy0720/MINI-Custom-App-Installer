/* freestanding 정수 전용 카메라 질의 — 렌더러(QNX, -ffreestanding -nostdlib, 소프트플로트/나눗셈 금지)와
 * 호스트 테스트가 공유. 부동소수·libm·stdio 없음. 한국 한정 flat-earth 근사.
 * cameras.bin 포맷은 build_camera_db.py / adas_db.h 와 동일. DB 전체를 메모리에 올려 포인터로 넘긴다.
 * 렌더러 패치(patch/hud_adas.py)가 이 파일 본문을 그대로 주입하므로 외부 의존을 두지 않는다. */
#ifndef ADAS_QUERY_H
#define ADAS_QUERY_H
#include <stdint.h>

/* 한국(위도 ~36°) flat-earth 스케일: e5(1e-5deg) 당 미터.  lat 1e-5deg=1.1132m, lon=cos(36°)*1.1132≈0.9007m */
#define ADAS_MM_PER_E5_LAT 1113   /* 1.1132 m * 1000 */
#define ADAS_MM_PER_E5_LON 901    /* 0.9007 m * 1000 */
#define ADAS_Q_SCALE 10000        /* 벡터 고정소수 스케일 */
/* 진행 방향 선에서 옆으로 먼 카메라는 뺀다(다른 길). 0 = 안 봄,
 * 1 = 단속카메라: 20 m + 거리의 18% (v1.6.47: 가까운 쪽을 좁힘 — 예전 40 m + 15%, 실차 2026-12-11 주차장 앞 옆길 카메라),
 * 2 = 구간단속 시작·끝점: 25 m + 거리의 5% (중간 합류로정 옆 본선 시작점은 안 잡게). */
static int g_adasLatMax = 0;
/* 건너뛸 카메라(좌표). 멀어지는 카메라를 렌더러가 여기 넣는다(v1.6.47). */
#define ADAS_SKIP_MAX 4
static int32_t g_adasSkip[ADAS_SKIP_MAX][2];
static int g_adasSkipN = 0;

/* 0..90도 sin*10000 테이블(1도 간격). */
static const int16_t adas_sin90[91] = {
0,175,349,523,698,872,1045,1219,1392,1564,1736,1908,2079,2250,2419,2588,2756,2924,3090,3256,
3420,3584,3746,3907,4067,4226,4384,4540,4695,4848,5000,5150,5299,5446,5592,5736,5878,6018,6157,6293,
6428,6561,6691,6820,6947,7071,7193,7314,7431,7547,7660,7771,7880,7986,8090,8192,8290,8387,8480,8572,
8660,8746,8829,8910,8988,9063,9135,9205,9272,9336,9397,9455,9511,9563,9613,9659,9703,9744,9781,9816,
9848,9877,9903,9925,9945,9962,9976,9986,9994,9998,10000 };

static inline int adas_sin(int deg){            /* sin(deg)*10000, deg 0..359 */
    deg %= 360; if (deg < 0) deg += 360;
    if (deg <= 90)  return  adas_sin90[deg];
    if (deg <= 180) return  adas_sin90[180 - deg];
    if (deg <= 270) return -adas_sin90[deg - 180];
    return                 -adas_sin90[360 - deg];
}
static inline int adas_cos(int deg){ return adas_sin(deg + 90); }

static inline uint64_t adas_divu(uint64_t n, uint64_t d){  /* floor(n/d), shift 기반(변수 나눗셈 __aeabi_idiv 회피) */
    if (d == 0) return 0;
    uint64_t q = 0, r = 0;
    for (int i = 63; i >= 0; i--){
        r = (r << 1) | ((n >> i) & 1u);
        if (r >= d){ r -= d; q |= (uint64_t)1 << i; }
    }
    return q;
}

static inline int32_t adas_isqrt(int64_t n){    /* floor(sqrt), 나눗셈 없이 비트방식 */
    if (n <= 0) return 0;
    int64_t x = 0, b = 1;
    while (b <= n) b <<= 2;
    while (b > 1){ b >>= 2; int64_t t = x + b; x >>= 1; if (n >= t){ n -= t; x += b; } }
    return (int32_t)x;
}

/* ---- DB 접근 (build_camera_db.py 포맷; 전부 LE 리틀엔디안 가정, ARM LE) ---- */
#define ADAS_DBQ_MAGIC 0x42444341u
typedef struct { int32_t lat_e5, lon_e5; uint8_t limit, type; uint16_t bearing, sec_len10, section_id; } adas_qcam_t;
/* 레코드 16바이트: lat(0) lon(4) limit(8) type(9) bearing(10) 구간길이/10m(12, 0=모름) section_id(14) */
#define ADAS_CAM_SEC_S 4   /* 구간단속 시작 */
#define ADAS_CAM_SEC_E 5   /* 구간단속 끝 */

static inline uint32_t adas_rd32(const uint8_t* p){ return (uint32_t)p[0]|((uint32_t)p[1]<<8)|((uint32_t)p[2]<<16)|((uint32_t)p[3]<<24); }
static inline int32_t  adas_rdi32(const uint8_t* p){ return (int32_t)adas_rd32(p); }

typedef struct {
    int found; int dist_m; uint8_t limit, type; uint16_t bearing, section_id, sec_len10; int32_t lat_e5, lon_e5;
} adas_qhit_t;

/* db=cameras.bin 전체 버퍼. (lat_e5,lon_e5)=현재위치, head_deg=진행방위(0=북,시계).
 * max_m 이내, 전방 cone(fwd_deg) + 단속방향 일치(dir_deg; bearing 65535=미상은 통과)인 최근접 카메라. */
/* want_type: 0 = 모든 종류, 아니면 그 종류만(구간단속 시작/끝 찾기). */
static inline adas_qhit_t adas_query_type_buf(const uint8_t* db, int32_t lat_e5, int32_t lon_e5,
                                              int head_deg, int max_m, int fwd_deg, int dir_deg, int want_type){
    adas_qhit_t best; best.found = 0; best.dist_m = max_m + 1;
    best.limit = best.type = 0; best.bearing = best.section_id = best.sec_len10 = 0; best.lat_e5 = best.lon_e5 = 0;
    if (!db || adas_rd32(db) != ADAS_DBQ_MAGIC) return best;
    uint32_t count = adas_rd32(db + 8);
    int32_t  min_lat = adas_rdi32(db + 12), min_lon = adas_rdi32(db + 16);
    uint32_t cell = adas_rd32(db + 20), cols = adas_rd32(db + 24), rows = adas_rd32(db + 28);
    uint32_t grid_off = adas_rd32(db + 32), cam_off = adas_rd32(db + 36);
    if (count == 0 || cell == 0 || cols == 0 || rows == 0) return best;
    const uint8_t* grid = db + grid_off;
    const uint8_t* cams = db + cam_off;

    int hx = adas_sin(head_deg), hy = adas_cos(head_deg);     /* 진행 단위벡터 *1e4 (동,북) */
    int cosfwd_q = adas_cos(fwd_deg < 0 ? 0 : fwd_deg);       /* cos(fwd)*1e4 */
    int cosdir_q = adas_cos(dir_deg < 0 ? 0 : dir_deg);       /* cos(dir)*1e4 */

    /* 셀 반경: max_m 를 셀(=cell e5)당 미터로 나눠 */
    int cell_m = ((int)cell * ADAS_MM_PER_E5_LAT) / 1000;   /* /1000 상수 → 곱셈으로 */
    int reach = cell_m > 0 ? (int)adas_divu((uint64_t)max_m, (uint64_t)cell_m) + 1 : 1;
    /* 격자 칸 번호(내림). DB 범위 서쪽·남쪽(가장 바깥 카메라보다 바깥)이면 음수 — 예전엔 음수를 부호 없는 수로 나눠 엄청 큰 칸 번호가
       되어 아무 카메라도 못 찾았다(가장자리 카메라 바로 옆 1e-5도 바깥에서도). 음수 칸은 아래 루프가 건너뛰고 이웃 칸은 찾는다. */
    long dlon = (long)lon_e5 - min_lon, dlat = (long)lat_e5 - min_lat;
    long col0 = dlon >= 0 ? (long)adas_divu((uint64_t)dlon, (uint64_t)cell)
                          : -(long)adas_divu((uint64_t)(-dlon + (long)cell - 1), (uint64_t)cell);
    long row0 = dlat >= 0 ? (long)adas_divu((uint64_t)dlat, (uint64_t)cell)
                          : -(long)adas_divu((uint64_t)(-dlat + (long)cell - 1), (uint64_t)cell);

    for (long r = row0 - reach; r <= row0 + reach; r++){
        if (r < 0 || r >= (long)rows) continue;
        for (long c = col0 - reach; c <= col0 + reach; c++){
            if (c < 0 || c >= (long)cols) continue;
            uint32_t ci = (uint32_t)(r * (long)cols + c);
            uint32_t s = adas_rd32(grid + ci*4), e = adas_rd32(grid + (ci+1)*4);
            for (uint32_t i = s; i < e && i < count; i++){
                const uint8_t* cp = cams + i * 16u;
                if (want_type && cp[9] != (uint8_t)want_type) continue;
                int32_t clat = adas_rdi32(cp), clon = adas_rdi32(cp + 4);
                { int sk = 0; for (int k = 0; k < g_adasSkipN; k++) if (g_adasSkip[k][0] == clat && g_adasSkip[k][1] == clon) sk = 1;
                  if (sk) continue; }
                int dy_m = ((clat - lat_e5) * ADAS_MM_PER_E5_LAT) / 1000; /* 북 성분 */
                int dx_m = ((clon - lon_e5) * ADAS_MM_PER_E5_LON) / 1000; /* 동 성분 */
                int64_t d2 = (int64_t)dx_m*dx_m + (int64_t)dy_m*dy_m;
                int dist = adas_isqrt(d2);
                if (dist > max_m || dist >= best.dist_m) continue;
                /* 전방 cone: dot(head,to)/dist >= cos(fwd). dot = hx*dx+hy*dy (스케일 1e4) */
                int64_t dot = (int64_t)hx*dx_m + (int64_t)hy*dy_m;             /* = 1e4*dist*cos(angle) */
                if (dot <= 0) continue;                                       /* 뒤쪽 */
                if (dot < (int64_t)cosfwd_q * dist) continue;                 /* cone 밖 */
                if (g_adasLatMax) {                                           /* 옆 거리 = |head x to| (스케일 1e4) */
                    int64_t cr = (int64_t)hx*dy_m - (int64_t)hy*dx_m;
                    if (cr < 0) cr = -cr;
                    int lim = g_adasLatMax == 2 ? 25 + dist * 5 / 100 : 20 + dist * 18 / 100;
                    if (cr > (int64_t)lim * ADAS_Q_SCALE) continue;
                }
                /* 단속방향: cam bearing 벡터와 head 벡터 dot >= cos(dir)*1e8 */
                uint16_t brg = (uint16_t)(cp[10] | (cp[11] << 8));
                if (brg != 65535){
                    int bx = adas_sin(brg), by = adas_cos(brg);
                    int64_t dotb = (int64_t)hx*bx + (int64_t)hy*by;           /* 1e8*cos(angdiff) */
                    if (dotb < (int64_t)cosdir_q * ADAS_Q_SCALE) continue;
                }
                best.found = 1; best.dist_m = dist; best.lat_e5 = clat; best.lon_e5 = clon;
                best.limit = cp[8]; best.type = cp[9];
                best.bearing = brg; best.section_id = (uint16_t)(cp[14] | (cp[15] << 8));
                best.sec_len10 = (uint16_t)(cp[12] | (cp[13] << 8));
            }
        }
    }
    if (!best.found) best.dist_m = 0;
    return best;
}
static inline adas_qhit_t adas_query_buf(const uint8_t* db, int32_t lat_e5, int32_t lon_e5,
                                         int head_deg, int max_m, int fwd_deg, int dir_deg){
    return adas_query_type_buf(db, lat_e5, lon_e5, head_deg, max_m, fwd_deg, dir_deg, 0);
}

#endif
