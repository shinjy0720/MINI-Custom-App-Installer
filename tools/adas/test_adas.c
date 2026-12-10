/* 호스트 테스트: adas_query.h (렌더러가 쓰는 freestanding 정수 질의).
 *   build_camera_db.py --demo --out /tmp/cameras.bin  로 DB 만든 뒤 argv[1]=그 경로. */
#include <assert.h>
#include <stdio.h>
#include <stdlib.h>
#include "adas_query.h"

static uint8_t* load(const char* p, long* n){
    FILE* f = fopen(p, "rb"); if (!f) return 0;
    fseek(f, 0, SEEK_END); *n = ftell(f); fseek(f, 0, SEEK_SET);
    uint8_t* b = (uint8_t*)malloc(*n);
    if (fread(b, 1, *n, f) != (size_t)*n){ fclose(f); free(b); return 0; }
    fclose(f); return b;
}

int main(int argc, char** argv){
    /* sin/cos/isqrt */
    assert(adas_sin(0) == 0 && adas_cos(0) == 10000);
    assert(adas_sin(90) == 10000 && adas_cos(90) == 0);
    assert(adas_sin(180) == 0 && adas_cos(180) == -10000);
    assert(adas_isqrt(0) == 0 && adas_isqrt(144) == 12 && adas_isqrt(1000000) == 1000);
    printf("math OK\n");

    const char* path = argc > 1 ? argv[1] : "/tmp/cameras.bin";
    long n; uint8_t* db = load(path, &n);
    if (!db){ printf("DB load fail (%s) — run build_camera_db.py --demo first\n", path); return 2; }

    int32_t blat = 3756650, blon = 12697800;   /* 37.5665, 126.9780 (*1e5) */

    /* 북향(0): 전방 최근접 = +0.008 의 60/FIXED(1), ~889m */
    adas_qhit_t h = adas_query_buf(db, blat, blon, 0, 3000, 60, 60);
    assert(h.found == 1 && h.limit == 60 && h.type == 1);
    assert(h.dist_m > 820 && h.dist_m < 960);
    printf("north OK: %dm limit=%d type=%d\n", h.dist_m, h.limit, h.type);

    /* 남향(180): 전방-남 카메라는 북향단속이라 방향필터로 제외 → 없음 */
    adas_qhit_t s = adas_query_buf(db, blat, blon, 180, 3000, 60, 60);
    assert(s.found == 0);
    printf("south OK: none (dir filter)\n");

    /* +0.012 지점 북향: 60짜리 지나쳐 다음 = +0.020 의 SIGNAL(2, 방향미상도 통과) */
    adas_qhit_t h2 = adas_query_buf(db, blat + 1200, blon, 0, 2000, 60, 60);
    assert(h2.found == 1 && h2.type == 2);
    printf("unknown-bearing match OK: %dm type=%d\n", h2.dist_m, h2.type);

    /* 구간단속: 시작점만 찾기(종류 거름) + 길이(10m 단위) */
    adas_qhit_t ss = adas_query_type_buf(db, blat, blon, 0, 5000, 60, 60, ADAS_CAM_SEC_S);
    assert(ss.found == 1 && ss.type == ADAS_CAM_SEC_S && ss.sec_len10 == 167 && ss.limit == 100);
    adas_qhit_t se = adas_query_type_buf(db, blat + 3600, blon, 0, 3000, 60, 60, ADAS_CAM_SEC_E);
    assert(se.found == 1 && se.type == ADAS_CAM_SEC_E && se.dist_m > 1500 && se.dist_m < 1700);
    printf("section OK: start %dm len %d0m, end %dm\n", ss.dist_m, ss.sec_len10, se.dist_m);

    /* DB 범위 바로 바깥(가장 서쪽 카메라보다 1e-5도 서쪽, 가장 남쪽보다 남쪽)에서도 찾아야 함(1.6.38: 음수 칸 번호 버그) */
    adas_qhit_t w = adas_query_buf(db, blat, blon - 1, 0, 3000, 60, 60);
    adas_qhit_t w2 = adas_query_buf(db, blat - 300, blon - 1, 0, 3000, 60, 60);
    if (!w.found || !w2.found){ printf("edge FAIL: west %d, south-west %d\n", w.found, w2.found); return 1; }
    printf("edge OK: west of the DB %dm, south-west %dm\n", w.dist_m, w2.dist_m);
    free(db);
    printf("ALL OK\n");
    return 0;
}
