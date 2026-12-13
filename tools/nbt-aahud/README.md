# nbt-aahud — AA HUD 고급설정 (Android Auto 길안내를 NBT EVO HUD/계기판에)

NBT-AAD(Sq00ky)의 Android Auto 길안내를 HUD·계기판(6WA·6WB)에 그립니다. iDrive **Connected 메뉴에 'AA HUD 고급설정'**이
생기고, 옵션은 CarPlay HUD 고급설정과 같지만 **설정은 따로 저장**됩니다. NBT-AAD 재빌드 없음, QNX SDP 없음.

## 구조
```
휴대폰 ─AA ch10─▶ nbt-aad (원작자 바이너리 그대로)
                   └ LD_PRELOAD libaahud.so
                       ├ aa_hud_shim.c : SSL_read 에서 길안내(ch10)와 지금 재생 곡(ch12 0x8003 제목·가수) 읽음 → /dev/shmem/aahud-routeguidance, aa_song()
                       └ aa_draw.cpp   : CarPlay HUD 고급설정과 같은 hud.h(MINI 패치 전부, AA 사본)를 nbt-aad 안에서 실행 → HUDTerminal
iDrive HMI ── Plugins/AaHudMenu ('AA HUD 고급설정', 메뉴만) ── 설정 → /var/opt/hmi/data/rw/aahudmenu/
```
CarPlay 는 같은 그리기 코드를 mm-ipod(CarPlay 세션) 안에서, AA 는 nbt-aad(AA 세션) 안에서 돌립니다. 둘은 동시에 연결되지 않으므로
HUD 에 동시에 그리지 않습니다.

## 빌드 (CI: `.github/workflows/nbt-aahud-release.yml`)
1. `apply-hud-patches.sh <ROOT>` — 업스트림 소스에 `build-hud-release.yml` 과 **똑같은** MINI 패치 적용(그 워크플로의 패치 단계를 읽어 실행).
2. 업스트림 `build.sh` + `patch/mini_menu.py` + `patch/ko_texts.py`.
3. `build-aa-variant.sh <ROOT> <OUT>` — AA 사본:
   - 경로·이름 치환: `rw/carplaymenu`→`rw/aahudmenu`, `/dev/shmem/carplaymenu*`→`/dev/shmem/aahud*`, `Plugins/CarPlayMenu`→`Plugins/AaHudMenu`,
     `CarPlayMenu_create`→`AaHudMenu_create`, MOST 클라이언트 `CarPlayHud`→`AaHud`. 남은 CarPlay 경로가 있으면 빌드 실패.
   - 메뉴 플러그인 `AaHudMenu`(cpm.cpp `CPM_HUD_ONLY` + `CPM_AA_MENU`): mm-ipod 바꿔치기(routeGuidanceOn/Off) 무력화, 연결 ID 205,
     Connected 메뉴(state 50 / focus 7514), CarPlay 전용 줄(iDrive 조작·재시작·USB 업데이트·로그 복사) 제거, 이름 'AA HUD 고급설정',
     'HUD에 Android Auto 길안내 표시'. `-Bsymbolic`(같은 코드의 CarPlayMenu 와 심볼이 섞이지 않게).
   - `libaahud.so` = shim + aa_draw.cpp(hud.h).

## 충돌하지 않게 한 것
**원작자 NBT-AAD 와** — nbt-aad 바이너리 교체·수정 없음. NBT-AAD iDrive 앱이 nbt-aad 를 띄울 때(수동 시작·**자동시작** 모두
`launchDaemon()`) 읽는 `nbt-aad.env` 에 표시 블록만 넣고 뺍니다:
```
# >>> aahud (MINI Custom App Installer: removed by AA HUD uninstall)
LD_PRELOAD=/var/opt/aahud/libaahud.so
NBT_HUDTERM=log
# <<< aahud
```
수동 설치(`/opt/aa/nbt-aad.env`)·NBTApps 패키지(`/var/opt/nbtapp/data/com.github.sq00ky.android-auto/nbt-aad.env`) 모두, NBT-AAD 업데이트
후에도 유지. 사용자의 `NBT_HUDTERM`/`LD_PRELOAD` 줄은 잠시 주석 처리했다가 제거 때 원복. `NBT_HUDTERM=log` 로 원작자 HUD 그리기는 shadow
('Turn arrows in cluster/HUD' 도 꺼 두길 권장). shim 후킹은 진짜 함수를 먼저 부르고 결과 그대로, `/proc/self/exefile` 이 nbt-aad 일 때만 동작.

**우리 CarPlay HUD 고급설정과** — 파일·이름을 하나도 공유하지 않습니다(그리기 코드는 같은 소스의 사본). CarPlay 의 `Plugins/CarPlayMenu`,
`rw/carplaymenu`, mm-ipod 는 처음 설치 때 설정값을 **읽어 복사**하는 것 외엔 열지 않습니다. 어느 쪽을 먼저 설치·제거해도 됩니다.

**남는 화살표 방지** — 새 AA 세션(SSL_new), 세션 종료(SSL_free), 새 nbt-aad 시작 때 기록을 비활성으로.

## 설치 / 제거 (헤드유닛, 앱이 SSH 로 실행)
```
AADIR=<업로드 폴더> ksh install.sh install | uninstall | status
```
설치: `/var/opt/aahud/libaahud.so`, `Plugins/AaHudMenu/`, `rw/aahudmenu/`(처음이면 CarPlay 설정값 + `hud_guidance` 켜짐 + `cluster`),
`cameras.bin`, env 블록. 재부팅하면 메뉴가 생기고 적용. 제거: 전부 삭제(CarPlay 쪽은 그대로). 옛 래퍼(≤0.2.x)·0.3.0 표시 자동 정리.

## 시험 (빌드 PC)
```
gcc -std=gnu99 test_aa_nav.c && ./a.out ; gcc -std=gnu99 test_aa_tap.c && ./a.out ; gcc -std=gnu99 test_aa_to_rg.c && ./a.out
: > /tmp/aahud-test-routeguidance; gcc -std=gnu99 -w test_aa_shim.c && ./a.out
./test_install_hu.sh   # install.sh 를 헤드유닛 명령만으로(awk·sed·tail 없음, mksh) 임시 루트에서 설치→상태→제거
```

곡 제목: hud.h 의 곡 줄(HUD 효과 '곡 바뀔 때 제목')에 CarPlay 처럼 AA 곡이 나옵니다(aa_song = rg_song 과 같은 규칙: 세션 첫 곡은 표시 안 함,
바뀌면 표시). 길안내 0x8003(첫 필드 숫자)과 곡 0x8003(첫 필드 문자열)은 첫 바이트로 구분, 앨범 이미지로 잘린 조각에서도 제목·가수를 읽습니다.

## 실차에서 확인할 것
- Connected 메뉴에 'AA HUD 고급설정'이 뜨는지(연결 ID 205, iDrive6 는 A4A 코딩 필요 — CarPlay HUD 고급설정과 같음).
- nbt-aad 안의 그리기(MOST 클라이언트 'AaHud')가 HUD 에 그리는지: `/dev/shmem/aahud.log`.
- SSL_read 내용 판별이 채널 10 만 정확히 잡는지(아니면 `aa_tap.h` 경로로), 회전 종류 매핑(로터리·목적지).
- nbt-aad 가 강제 종료되면 마지막 그림이 남을 수 있음(CarPlay 쪽 watcher 같은 정리는 아직 없음).
- 곡이 바뀔 때 HUD 에 제목이 나오는지(휴대폰 음악 앱이 메타데이터를 보내야 함).

## 홈 화면 Android Auto 타일 (V0.5.16~, 선택)

`aatile/` 에 deathwalker80/nbt-aa-tile(PolyForm Noncommercial 1.0.0, third_party/nbt-aa-tile 그대로 빌드)이 같이 들어 있다.
HMI 의 CarLife 타일 자리를 빌려 Android Auto 가 연결된 동안 메인 화면에 타일을 띄우고, 누르면 Android Auto 로 돌아간다.
설치 앱 AA HUD 탭 '홈 화면 Android Auto 타일': ① 시험(120초 RAM, 설치 안 함) → ② 설치(start_webserver.sh 에 두 줄, 원본 보관) →
재부팅. '이름을 Android Auto 로'는 aa-menu-look(text.db 백업 후 CarLife 문구만 바꿈), '이름 원래대로'로 되돌림.
헤드유닛에서는 `aatile/aa-tile.sh test|install|remove|status|look|unlook` 이 원작 스크립트를 업로드 폴더(USB 대신)로 부른다.
