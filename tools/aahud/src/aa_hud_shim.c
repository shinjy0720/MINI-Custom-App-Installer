/*
 * aa_hud_shim.c — "EntryNav2 Android Auto -> 윈드실드 HUD" 브리지 shim (미니 커스텀)
 *
 * 무엇:  entry-aad(Jiraiya43/EntryNav2-Android-Auto)에 LD_PRELOAD 되어, entry-aad 가 이미
 *        디코드해 계기판(KOMBI, SOME/IP 서비스 0xB006)으로 보내는 Android Auto 턴바이턴을
 *        가로채서, cerary HUD 가 읽는 iAP2 RouteGuidance(RGD) 메시지로 바꿔 윈드실드 HUD 로
 *        흘려보낸다(/tmp/carplay_rgd.sock → cerary hud_bridge → 광학 MOST HUD 0x82/0x00).
 *
 * 왜 이렇게:  entry-aad 는 상류(read-only)라 수정하지 않고, aa-supervisor 가 posix_spawn 으로
 *        넘긴 환경을 그대로 상속하는 점을 이용해 LD_PRELOAD 로 붙는다(설치는 /opt/aa/entry-aad 래퍼).
 *        윈드실드 렌더링은 cerary hud_bridge(설치 앱의 "EntryNav2 CarPlay HUD" 탭)를 재사용한다.
 *
 * 안전:  send()/sendto() 만 후킹하고, 호출은 언제나 원래 libc 로 그대로 통과시킨다(원본 동작 불변).
 *        0xB006(client 0x7E01) 요청만 들여다보고, 실패해도 조용히 무시한다. comm 가 entry-aad 가
 *        아니거나 /var/local/data/AA/aa-hud-off 가 있으면 아무것도 하지 않는다.
 *
 * 상태:  v1 = 배관 완성 + 캡처. iAP2 RGD 생성/송신은 완성돼 있고, 0xB006 그래프 본문을
 *        maneuver 로 되디코드하는 decode_guidance_graph() 는 실차 캡처로 보정하는 지점으로 격리했다.
 *        /var/local/data/AA/aa-hud-capture 가 있으면 0xB006 본문을 로그로 남겨 테스터가 샘플을 모은다.
 *
 * 라이선스: 이 shim 은 미니 커스텀 자작 코드. entry-aad/cerary 바이너리는 포함하지 않는다.
 */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/types.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

/* ---------------- 환경 경로/스위치 ---------------- */
#define RGD_SOCK_PATH   "/tmp/carplay_rgd.sock"
#define OFF_FLAG        "/var/local/data/AA/aa-hud-off"       /* 있으면 shim 비활성 */
#define CAPTURE_FLAG    "/var/local/data/AA/aa-hud-capture"   /* 있으면 0xB006 본문 캡처 로그 */
#define CAPTURE_LOG     "/var/local/data/AA/aa-hud-capture.log"
#define SHIM_LOG        "/tmp/aa-hud-shim.log"

/* ---------------- SOME/IP (BMW.IC.Guidance) ---------------- */
#define SOMEIP_SERVICE_GUIDANCE  0xB006
#define SOMEIP_CLIENT_ARROWS     0x7E01   /* entry-aad 의 arrows client id (kombi_someip.hpp) */
#define SOMEIP_HDR               16

/* ---------------- iAP2 RouteGuidance (cerary hud_bridge 입력) ---------------- */
#define IAP2_MSG_ROUTE_GUIDANCE_UPDATE    0x5201
#define IAP2_MSG_ROUTE_GUIDANCE_MANEUVER  0x5202
#define IAP2_MSG_STOP_ROUTE_GUIDANCE      0x5203
#define IAP2_MSG_LANE_GUIDANCE_INFO       0x5204
/* 0x5201 params */
#define RGU_STATE                 0x0001
#define RGU_MANEUVER_STATE        0x0002
#define RGU_DIST_TO_NEXT_MANEUVER 0x000A
#define RGU_MANEUVER_COUNT        0x000E
/* 0x5202 params */
#define RGM_INDEX                 0x0001
#define RGM_MANEUVER_TYPE         0x0003
#define RGM_DIST_BETWEEN          0x0005
#define RGM_DRIVING_SIDE          0x0008

/* ---------------- 원본 libc 포인터 ---------------- */
typedef ssize_t (*send_fn)(int, const void *, size_t, int);
typedef ssize_t (*sendto_fn)(int, const void *, size_t, int,
                             const struct sockaddr *, socklen_t);
static send_fn   real_send;
static sendto_fn real_sendto;

static int   g_active = -1;   /* -1 미정, 0 비활성, 1 활성 */
static int   g_rgd_fd = -1;
static pthread_mutex_t g_lk = PTHREAD_MUTEX_INITIALIZER;

/* ---------------- 유틸 ---------------- */
static uint16_t be16(const uint8_t *p) { return (uint16_t)((p[0] << 8) | p[1]); }

static void put_be16(uint8_t *p, uint16_t v) { p[0] = (uint8_t)(v >> 8); p[1] = (uint8_t)v; }
static void put_be32(uint8_t *p, uint32_t v) {
    p[0] = (uint8_t)(v >> 24); p[1] = (uint8_t)(v >> 16);
    p[2] = (uint8_t)(v >> 8);  p[3] = (uint8_t)v;
}

static void shim_log(const char *fmt, ...) {
    FILE *f = fopen(SHIM_LOG, "a");
    if (!f) return;
    char ts[32]; time_t t = time(NULL); struct tm tm;
    if (localtime_r(&t, &tm)) { strftime(ts, sizeof ts, "%H:%M:%S", &tm); fprintf(f, "%s ", ts); }
    va_list ap; va_start(ap, fmt); vfprintf(f, fmt, ap); va_end(ap);
    fputc('\n', f); fclose(f);
}

static int file_exists(const char *p) { return access(p, F_OK) == 0; }

/* entry-aad(래퍼가 exec 한 entry-aad.orig 포함) 안에서만 동작 */
static int in_entry_aad(void) {
    char comm[64] = {0};
    FILE *f = fopen("/proc/self/comm", "r");
    if (!f) return 0;
    if (!fgets(comm, sizeof comm, f)) { fclose(f); return 0; }
    fclose(f);
    return strstr(comm, "entry-aad") != NULL;
}

static void ensure_active(void) {
    if (g_active >= 0) return;
    if (!in_entry_aad() || file_exists(OFF_FLAG)) { g_active = 0; return; }
    g_active = 1;
    shim_log("aa-hud-shim active (pid %ld)", (long)getpid());
}

/* ---------------- iAP2 RGD 송신 ---------------- */
/* 하나의 iAP2 메시지를 만들어 /tmp/carplay_rgd.sock 으로 보낸다.
 * 프레이밍: 40 40 | len(be16) | msgID(be16) | TLV…   (cerary hud_render.c rgd_state_ingest)
 * TLV: len(be16, 헤더4 포함) | pid(be16) | value */
typedef struct { uint8_t b[512]; size_t n; } Msg;

static void msg_begin(Msg *m, uint16_t mid) {
    m->b[0] = 0x40; m->b[1] = 0x40;
    put_be16(m->b + 2, 0);        /* 길이: 끝에서 채움 */
    put_be16(m->b + 4, mid);
    m->n = 6;
}
static void msg_tlv(Msg *m, uint16_t pid, const uint8_t *val, uint16_t vlen) {
    if (m->n + 4 + vlen > sizeof m->b) return;
    put_be16(m->b + m->n, (uint16_t)(vlen + 4));
    put_be16(m->b + m->n + 2, pid);
    if (vlen) memcpy(m->b + m->n + 4, val, vlen);
    m->n += 4 + vlen;
}
static void msg_tlv_u8(Msg *m, uint16_t pid, uint8_t v) { msg_tlv(m, pid, &v, 1); }
static void msg_tlv_be32(Msg *m, uint16_t pid, uint32_t v) {
    uint8_t t[4]; put_be32(t, v); msg_tlv(m, pid, t, 4);
}
static void msg_send(Msg *m) {
    put_be16(m->b + 2, (uint16_t)m->n);   /* 전체 길이 기록(hud_bridge 는 검증 안 하지만 맞춰 둠) */
    pthread_mutex_lock(&g_lk);
    if (g_rgd_fd < 0) g_rgd_fd = socket(AF_UNIX, SOCK_DGRAM, 0);
    if (g_rgd_fd >= 0) {
        struct sockaddr_un a; memset(&a, 0, sizeof a);
        a.sun_family = AF_UNIX;
        snprintf(a.sun_path, sizeof a.sun_path, "%s", RGD_SOCK_PATH);
        (void)real_sendto(g_rgd_fd, m->b, m->n, MSG_DONTWAIT,
                          (struct sockaddr *)&a, (socklen_t)sizeof a);
    }
    pthread_mutex_unlock(&g_lk);
}

/* 디코드된 maneuver (실차 보정 지점에서 채움) */
typedef struct {
    int     valid;
    uint8_t route_state;      /* 0x5201 STATE: 1=guiding */
    uint8_t maneuver_type;    /* iAP2 maneuver type (cerary hud_render 매핑) */
    uint32_t dist_to_maneuver_m;
    uint8_t driving_side;     /* 0=right, 1=left */
    uint8_t has_maneuver;
} Maneuver;

static void emit_rgd(const Maneuver *mv) {
    /* 0x5201 RouteGuidanceUpdate */
    Msg u; msg_begin(&u, IAP2_MSG_ROUTE_GUIDANCE_UPDATE);
    msg_tlv_u8(&u, RGU_STATE, mv->route_state);
    msg_tlv_u8(&u, RGU_MANEUVER_STATE, mv->has_maneuver ? 1 : 0);
    if (mv->has_maneuver) msg_tlv_be32(&u, RGU_DIST_TO_NEXT_MANEUVER, mv->dist_to_maneuver_m);
    msg_tlv_u8(&u, RGU_MANEUVER_COUNT, mv->has_maneuver ? 1 : 0);
    msg_send(&u);
    /* 0x5202 ManeuverUpdate */
    if (mv->has_maneuver) {
        Msg g; msg_begin(&g, IAP2_MSG_ROUTE_GUIDANCE_MANEUVER);
        msg_tlv_u8(&g, RGM_INDEX, 0);
        msg_tlv_u8(&g, RGM_MANEUVER_TYPE, mv->maneuver_type);
        msg_tlv_be32(&g, RGM_DIST_BETWEEN, mv->dist_to_maneuver_m);
        msg_tlv_u8(&g, RGM_DRIVING_SIDE, mv->driving_side);
        msg_send(&g);
    }
}

static void emit_stop(void) {
    Msg s; msg_begin(&s, IAP2_MSG_STOP_ROUTE_GUIDANCE); msg_send(&s);
}

/* ---------------- 0xB006 IC.Guidance 그래프 → maneuver (실차 보정 지점) ---------------- */
/*
 * entry-aad 가 보내는 0xB006 요청의 body 는 BMW IC.Guidance 그래프(arrow/maneuver/lane graph,
 * Jiraiya43 platform/kombi_graph*; cerary kombi.h 가 동일 포맷을 인코딩 → 포맷 레퍼런스).
 * 그래프 포맷은 공개 스펙이 없으므로 실차 캡처(aa-hud-capture)로 샘플을 모아 여기서 보정한다.
 * 보정 전에는 0(미해독)을 돌려주고, 배관(iAP2 RGD 생성/송신)은 이미 검증 가능하다.
 *
 * method 의미(kombi_someip.hpp isAllowedMethod 참고): 0x0001 create/dispose 는 제외(팩토리 소유).
 *   길안내 그래프 갱신/차선/취소 메서드가 들어온다. 캡처로 각 method 의 body 구조를 특정한다.
 */
static int decode_guidance_graph(uint16_t method, const uint8_t *body, size_t blen, Maneuver *out) {
    (void)method; (void)body; (void)blen;
    memset(out, 0, sizeof *out);
    /* TODO(실차): 캡처 샘플로 body → {maneuver_type, dist_to_maneuver_m, driving_side} 매핑.
     * maneuver_type 은 cerary hud_render.c 가 기대하는 iAP2 maneuver type 으로 변환
     * (entry-aad kombi_display.cpp clusterDirection 테이블이 반대 방향 레퍼런스). */
    return 0;
}

static void capture_body(uint16_t method, const uint8_t *body, size_t blen) {
    static time_t last = 0; time_t now = time(NULL);
    if (now == last) return;            /* 초당 1건으로 제한 */
    last = now;
    FILE *f = fopen(CAPTURE_LOG, "a");
    if (!f) return;
    fprintf(f, "method=0x%04X len=%zu ", method, blen);
    size_t cap = blen > 96 ? 96 : blen;
    for (size_t i = 0; i < cap; i++) fprintf(f, "%02x", body[i]);
    if (cap < blen) fputs("..", f);
    fputc('\n', f);
    fclose(f);
}

/* 0xB006 요청 한 건 처리 */
static void inspect_someip(const uint8_t *buf, size_t len) {
    if (len < SOMEIP_HDR) return;
    if (be16(buf) != SOMEIP_SERVICE_GUIDANCE) return;      /* service 0xB006 아님 */
    if (be16(buf + 8) != SOMEIP_CLIENT_ARROWS) return;     /* 우리 arrows client 아님 */
    uint16_t method = be16(buf + 2);
    const uint8_t *body = buf + SOMEIP_HDR;
    size_t blen = len - SOMEIP_HDR;

    if (file_exists(CAPTURE_FLAG)) capture_body(method, body, blen);

    Maneuver mv;
    if (decode_guidance_graph(method, body, blen, &mv) && mv.valid) {
        if (mv.route_state == 0) emit_stop();
        else emit_rgd(&mv);
    }
}

/* ---------------- 후킹된 send/sendto ---------------- */
static void init_reals(void) {
    if (!real_send)   real_send   = (send_fn)dlsym(RTLD_NEXT, "send");
    if (!real_sendto) real_sendto = (sendto_fn)dlsym(RTLD_NEXT, "sendto");
}

ssize_t send(int fd, const void *buf, size_t n, int flags) {
    init_reals();
    ssize_t r = real_send(fd, buf, n, flags);      /* 원본 동작 그대로 먼저 */
    ensure_active();
    if (g_active == 1 && buf && n >= SOMEIP_HDR) inspect_someip((const uint8_t *)buf, n);
    return r;
}

ssize_t sendto(int fd, const void *buf, size_t n, int flags,
               const struct sockaddr *to, socklen_t tolen) {
    init_reals();
    ssize_t r = real_sendto(fd, buf, n, flags, to, tolen);
    ensure_active();
    if (g_active == 1 && buf && n >= SOMEIP_HDR) inspect_someip((const uint8_t *)buf, n);
    return r;
}
