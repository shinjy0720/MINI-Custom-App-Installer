# nbt-aahud — Android Auto 길안내를 NBT EVO HUD/계기판에 (별개 플러그인)

NBT-AAD(Sq00ky)의 Android Auto 길안내를 **우리 HUD 고급설정 렌더러**로 그립니다(6WA·6WB 포함).
NBT-AAD 재빌드 없음, QNX SDP 없음.

## 구조
```
휴대폰 ─AA ch10─▶ nbt-aad (원작자 바이너리 그대로)
                    └ LD_PRELOAD libaahud.so : SSL_read 에서 길안내만 읽음 → /dev/shmem/carplaymenu-routeguidance
HUD 고급설정 렌더러(CarPlayMenu, hud.h) ──────▶ HUDTerminal (HUD에 그리는 건 이 하나뿐)
```
- `aa_nav.h` AA 채널 10(NavigationStatus/State/Position) 파서, `aa_to_rg.h` androidx → iAP2 변환,
  `aa_hud_shim.c` 후킹(SSL_read / SSL_new / SSL_free), `aa_tap.h` 채널 짝짓기 경로(필요 시).
- clang+lld freestanding 빌드(`build-nbt-aahud.sh`).

## 충돌하지 않게 한 것
**원작자 NBT-AAD 와**
- nbt-aad 바이너리를 교체·수정하지 않습니다. NBT-AAD iDrive 앱은 nbt-aad 를 띄울 때(수동 시작·**자동시작** 모두
  `launchDaemon()`) `nbt-aad.env` 의 `KEY=VALUE` 를 환경변수로 넘깁니다. install.sh 는 여기에 표시 블록만 넣고 뺍니다:
  ```
  # >>> aahud (MINI Custom App Installer: removed by AA HUD uninstall)
  LD_PRELOAD=/var/opt/aahud/libaahud.so
  NBT_HUDTERM=log
  # <<< aahud
  ```
  수동 설치(`/opt/aa/nbt-aad.env`)·NBTApps 패키지(`/var/opt/nbtapp/data/com.github.sq00ky.android-auto/nbt-aad.env`) 모두.
  NBT-AAD 를 업데이트해도 유지되고, 사용자가 원래 넣어 둔 `NBT_HUDTERM`/`LD_PRELOAD` 줄은 잠시 주석 처리했다가 제거 때 그대로 돌려놓습니다.
- `NBT_HUDTERM=log`: 원작자 HUD 그리기는 shadow(계산만, 전송 안 함). iDrive 의 'Turn arrows in cluster/HUD' 도 꺼 두길 권장.
- shim 의 모든 후킹은 진짜 함수를 먼저 부르고 결과를 그대로 돌려줍니다(읽기만).
- nbt-aad 가 띄우는 자식 프로세스(pfctl, kombi-player…)에도 LD_PRELOAD 가 넘어가지만, shim 은 `/proc/self/exefile` 이
  nbt-aad 일 때만 동작합니다.

**우리 CarPlay HUD 고급설정과**
- 렌더러를 **공유**합니다(HUD에 두 프로그램이 동시에 그리지 않음). HUD 고급설정의 레이아웃·옵션이 AA 에도 그대로 적용.
- 렌더러가 이미 있으면 그대로 쓰고, 없을 때만 동봉본을 설치(`.renderer-by-aahud` 표시).
- AA HUD 제거: 렌더러는 AA HUD 가 설치했고 HUD 고급설정이 인수하지 않았을 때만 같이 제거.
- HUD 고급설정 설치(앱): `.renderer-by-aahud` 를 지워 렌더러를 인수.
- HUD 고급설정 되돌리기(앱): `.owner-aahud` 가 있으면 멈추고 "AA HUD 먼저 제거" 안내(지우면 AA HUD 가 조용히 꺼지므로).
- routeguidance 기록은 CarPlay(librghook)와 같은 파일. shim 은 `source::androidauto` 가 붙은 **자기 기록만** 지우고,
  CarPlay 기록은 절대 건드리지 않습니다. CarPlay 와 AA 는 동시에 연결되지 않으므로 번갈아 씁니다.

**남는 화살표 방지**: 새 AA 세션(SSL_new), 세션 종료(SSL_free: 폰 분리·AA 종료), 새 nbt-aad 시작 시 자기 기록을 비활성으로 바꿉니다.

## 설치 / 제거 (헤드유닛, 앱이 SSH 로 실행)
```
AADIR=<업로드 폴더> ksh install.sh install
AADIR=<업로드 폴더> ksh install.sh uninstall [--purge-renderer]
AADIR=<업로드 폴더> ksh install.sh status
```
설치 후 Android Auto 를 다시 시작(또는 헤드유닛 재시작)하면 적용. 옛 래퍼 방식(≤0.2.x, `nbt-aad.real`)이 있으면 자동으로 원본 복원.

## 시험 (빌드 PC)
```
gcc -std=gnu99 test_aa_nav.c && ./a.out ; gcc -std=gnu99 test_aa_tap.c && ./a.out ; gcc -std=gnu99 test_aa_to_rg.c && ./a.out
: > /tmp/aahud-test-routeguidance; gcc -std=gnu99 -w test_aa_shim.c && ./a.out   # 무충돌 규칙
```

## 실차에서 확인할 것
- 렌더러가 CarPlay 세션 없이 routeguidance 기록만으로 그리는지.
- SSL_read 내용 판별이 채널 10 만 정확히 잡는지(아니면 `aa_tap.h` 경로로 전환).
- 회전 종류 매핑(로터리·목적지) 보정.
