/*
 * vmost_stub.c — 링크 전용 스텁(실행 시엔 안 쓰임).
 *
 * cerary/mini-entrynav2-carplay-hud 의 hud_probe/hud_bridge 는 헤드유닛의 OEM
 * libvmostclient.so.1 / libvmost.so.1 (/usr/local/lib) 에 링크된다. 그 라이브러리는
 * OEM 독점이라 재배포할 수 없으므로, CI 에서는 "심볼만 정의한" 이 스텁 .so 로 링크만
 * 맞춘다. 실제 실행은 유닛의 진짜 라이브러리(-rpath /usr/local/lib)에서 이뤄진다.
 *
 * 심볼 목록은 cerary 의 include/vmost_api.h 선언과 1:1.
 */
#include "vmost_api.h"

int vmostConnect(VMost_MsgReceivedCb a, void *b, uint8_t c) { (void)a; (void)b; (void)c; return 0; }
int vmostDisconnect(void) { return 0; }
int vmostFileDescriptorGet(int *a) { (void)a; return 0; }
int vmostProcessMessages(void) { return 0; }
int vmostOwnAddrGet(uint16_t *a) { (void)a; return 0; }
int vmostMPRGet(uint8_t *a) { (void)a; return 0; }
int vmostGetNetworkMasterConfigurationStatus(uint32_t *a) { (void)a; return 0; }

int vmostRegisterToEvents(VMost_NetEventCb a) { (void)a; return 0; }
int vmostRegisterToEventsExt(VMost_NetEventCbExt a) { (void)a; return 0; }

int vmostFblockShadowRegister(uint8_t a, uint8_t b) { (void)a; (void)b; return 0; }
int vmostFblockShadowDeregister(uint8_t a, uint8_t b) { (void)a; (void)b; return 0; }

int vmostGetRegisteredFblocks(VMost_FBlock_Registration_t *a, uint32_t *b) { (void)a; (void)b; return 0; }
int vmostGetRegisteredFblockShadows(VMost_FBlock_Registration_t *a, uint32_t *b) { (void)a; (void)b; return 0; }

int vmostMostMsgSend(VMost_Msg_t *a) { (void)a; return 0; }
int vmostMostPacketizerFlush(uint16_t a, uint8_t b, uint8_t c, uint16_t d, uint32_t e) {
    (void)a; (void)b; (void)c; (void)d; (void)e; return 0;
}

const char *vmostErrToString(int a) { (void)a; return ""; }
char *vmostMessageToString(const VMost_Msg_t *a) { (void)a; return (char *)0; }
int LogDefaultDomainSet(const char *a) { (void)a; return 0; }
int LogSetDLTApplicationID(const char *a, const char *b) { (void)a; (void)b; return 0; }
