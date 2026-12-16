# MINI Custom App Installer

> **2026-12-16 레포 분리**: CarPlay HUD 'MINI용 커스텀' 빌드(패치 체인 `patch/`, 업스트림 zip, 릴리스 설명)는
> [Carplay_Hud_Custom](https://github.com/shinjy0720/Carplay_Hud_Custom), AA HUD 'MINI용 커스텀'(nbt-aahud, `tools/nbt-aahud`)은
> [AA_HUD_CUSTOM](https://github.com/shinjy0720/AA_HUD_CUSTOM), Android Auto(NBT-AAD) 'MINI용 커스텀' 재포장(aa-v*)은
> [AA-Custom](https://github.com/shinjy0720/AA-Custom) 으로 옮겼습니다(예전 릴리스도 함께). 앱은 새 레포에서 불러옵니다.
> 이 레포의 EntryNav2 HUD·옛 HUD 재포장 워크플로는 두 레포를 체크아웃해 예전 경로에 겹쳐 씁니다.

(이전 이름: MINI Carplay HUD & Android Auto · 저장소 shinjy0720/MINI-CarplayHUD-AndroidAuto → shinjy0720/MINI-Custom-App-Installer)

BMW/MINI **NBT Evo** 차량에 ① 아이폰 CarPlay 길안내를 계기판/HUD에 그려주는 플러그인(`nbtevo-carplay-advanced` 기반)과
② Android Auto(NBT-AAD, 길안내 계기판·HUD 표시 포함)를 **한 번에 설치해 주는 앱**(PC + Android)과 그 **설치 payload 릴리스**를 담는 저장소입니다.

- 대상: **MINI** (NBT Evo, iDrive 5·6 구분 없이 / 아날로그·디지털 계기판 구분 없이)
- 설치 범위: **HUD 길안내(turn-by-turn) 전용** — HMI 코드 패치가 없어 세대·빌드에 상관없이 설치됩니다. 계기판 종류는 플러그인이 실행 중 자동 감지합니다.

> ⚠️ 본인 소유 차량에서, 본인 책임하에만 사용하세요. 주행 중 조작 금지. 무보증.

## 왜 OTA(설치파일만 갱신)인가

기존 설치 앱은 payload(플러그인 `.so` + `carplay-advanced.sh`)를 **앱 안에 번들**해서, payload를 바꾸려면 앱을 새로 깔아야 했습니다.

이 프로젝트는 **앱은 고정, 설치파일만 그때그때 받는** 방식입니다:

```
앱(설치기, 고정)
  └─ 설치할 때: 이 저장소의 "최신 릴리스"에서 payload zip 다운로드
                → SHA-256 검증 → 차에 업로드 → carplay-advanced.sh 실행 → 재부팅
```

새 빌드를 **릴리스로 올리기만 하면**, 사용자는 앱 그대로 다음 설치부터 최신 payload를 받습니다.
릴리스 자산 다운로드는 GitHub 토큰이 필요 없으므로 **앱에 비밀키를 넣지 않습니다.** (단, 저장소가 **public**이어야 무인증 다운로드가 됩니다.)

## 저장소 구성

| 경로 | 내용 |
|---|---|
| `plugin-src/` | HUD 플러그인 소스(우리 포크, `nbtevo-carplay-advanced` 기반). 상류 업데이트를 반영해 빌드. |
| `payload/` | payload 구성 규칙·메타(실제 산출물은 릴리스 자산) |
| `installer/android/` | Android 설치 앱 |
| `installer/desktop/` | PC(Windows) 설치 앱 |
| `.github/workflows/` | ① 플러그인 빌드 → payload 릴리스(+SHA256SUMS) ② APK ③ EXE |

## 설치 방식 (앱 내부 동작)

검증된 `carplay-advanced.sh`의 **헤드유닛 쪽 절반**을 앱이 구동합니다(위험한 백업·트랜잭션·부팅훅은 스크립트가 유닛에서 그대로 실행):

1. SSH 연결(유선 ENET / WiFi OBD)
2. 최신 릴리스 payload 다운로드 + **SHA-256 검증**
3. 세대 감지(id5/id6) — HUD 전용은 세대 무관하게 동작
4. payload를 `/fs/sda1/opt/carplay-advanced-upload`에 업로드
5. 유닛에서 `sh carplay-advanced.sh install --payload <폴더> --mode hud --cluster most --kind <id5|id6>` 실행
6. 재부팅(SSH 재부팅 → 안 되면 ECU 리셋 6801 폴백)

SSH/재부팅/UI는 자매 프로젝트(안심주행 패처)의 검증된 코드를 재사용합니다.

## 상태

초기 스캐폴드. 다음 순서로 구현 예정:
1. `plugin-src` 반영 + payload 빌드/릴리스 워크플로
2. 공용 코어(OTA 다운로더 + SSH 설치 엔진)
3. Android / PC 앱 UI
4. 실차 검증

## Android Auto 탭 (NBT-AAD)

앱은 탭 네 개로 나뉩니다. 위쪽 [시작 전 확인]·[연결]은 공통이고, [연결]에는 고른 탭의 연결 방법이 따로 표시됩니다(EntryNav2 탭은 비밀번호를 따로 기억, 기본 `Entry0?Evo!1`).

| 탭 | 릴리스 소스 | 지금 되는 것 |
|---|---|---|
| CarPlay HUD | MINI용 커스텀(`v*` 태그) / bugfinderx 원본 | 목록·다운로드·설치·되돌리기·진단 로그 |
| Android Auto | MINI용 커스텀(`aa-*` 태그) / [Sq00ky 공식](https://github.com/Sq00ky/Supra-iDrive6-Android-Auto/releases) | 목록·미리 받기·설치·재부팅·되돌리기·상태확인 |
| NBT AA/CP | [JayJay3071/nbt-android-auto](https://github.com/JayJay3071/nbt-android-auto/releases) (구형 NBT 용, NBT Evo 미지원) | 목록·미리 받기·설치·재시작·되돌리기·상태확인 |
| EntryNav2 | [Jiraiya43/EntryNav2-Android-Auto](https://github.com/Jiraiya43/EntryNav2-Android-Auto/releases) (EntryNav2 용) | 목록·미리 받기·차량 확인·설치·재부팅·되돌리기·상태확인 |

- **공식**: 릴리스 자산 `nbt-aad` + `Releases.zip`(+ `pf_aa`)을 각각 받아 GitHub 가 기록한 SHA-256 으로 검증합니다.
- **MINI용 커스텀**: `Repack Android Auto (NBT-AAD) -> release` 워크플로가 공식 릴리스를 그대로(재빌드 없이) `mini-aa-payload-<태그>.zip` + `SHA256SUMS.txt` 로 묶어 `aa-<태그>` 릴리스로 발행합니다. Actions 에서 태그를 넣고(비우면 최신 정식) 실행하세요. `aa-` 릴리스는 HUD 탭 목록에 나오지 않습니다.
- **한국어 메뉴**(MINI용 커스텀만): 재포장 때 `patch/ko_aa_texts.py` 가 `NbtAad_ALL_Texts.zip` 에 `ko-KR.txt`/`ko.txt` 를 추가하고(한국어로 설정된 iDrive 에서 표시), 언어 설정과 상관없이 영어로 고정된 XML 라벨 몇 개(차량 제조사·자동·즐겨찾기 바 숨기기 등)도 한국어로 바꿉니다. 바이너리는 그대로입니다. 워크플로 입력 `korean` / `korean_xml` 로 끌 수 있고, 같은 태그를 다시 만들면 `aa-<태그>-r2` 처럼 새 릴리스가 됩니다. 새 버전에서 생긴 문구는 영어로 남고 워크플로 로그에 id 가 표시되니 `KO` 에 추가하면 됩니다.
- payload 모양(두 소스 공통): `androidauto/nbt-aad`, `androidauto/pf_aa`, `androidauto/plugin/`(libNbtAad.so, NbtAad.manifest, NbtAad.xml, NbtAad_ALL_Texts.zip, NbtAad_ALL_Images.zip), `VERSION.txt`.
- **설치**(`AaInstallEngine`): 공식 install.md / updating.md 의 손 설치를 그대로 자동화합니다 — 실행 중이면 멈춤 → 쓰기 모드 → `nbt-aad` 를 `/opt/aa/`, 플러그인 5개를 `/opt/hmi/ID5/data/ro/Plugins/NbtAad/` 로(업로드·복사 모두 바이트 검증). 이전 버전은 `/opt/aa/nbt-aad.old`, `/opt/aa/NbtAad.old` 로 남기고, 중간에 실패하면 이전 버전으로 되돌립니다. NBTApps 로 이미 설치돼 있으면 중단합니다. 차량 제조사 설정이 없으면 `mini` 로 둡니다. 설치 후 **재부팅**해야 미디어/라디오 메뉴에 나타납니다.
- **방화벽(PF) 규칙**: 최신 nbt-aad 는 첫 실행 때 스스로 설치합니다. `pf_aa` 가 든 옛 릴리스면 설치 때 `pf_aa --install`.
- **되돌리기(제거)**: 방화벽 규칙을 먼저 원래대로(`nbt-aad --pf-uninstall`, 옛 버전은 `pf_aa --uninstall`) → 플러그인·`/opt/aa`·`/var/opt/aa` 삭제. 규칙을 되돌릴 수 없으면 아무것도 지우지 않고 멈춥니다.
- **상태확인**: 설치 여부·버전·플러그인 개수·실행 여부·마지막 실행 Build.
- 실차 검증 전입니다. NBT-AAD 는 PolyForm Noncommercial 1.0.0 — 무료 배포만 가능.

## NBT AA/CP 탭 (구형 NBT)

JayJay3071/nbt-android-auto — 구형 BMW NBT(2013–2016)용 유선 Android Auto · CarPlay. 개발자 설치 프로그램
`installer/nbt_aa_installer.py`(2026.11.28)와 같은 동작을 `NbtInstallEngine` 으로 옮겼습니다.

- **설치**: 선택한 릴리스의 Python 패키지(`…Python….zip`)를 받아 `payload/manifest.json` 대로 설치. 모든 파일을 manifest 의 SHA-256 으로 검증하고, 대상 경로는 `/var/opt/hmi/data/rw/NbtAndroidAutoRT` · `/var/opt/hmi/data/rw/Plugins/NbtAndroidAuto` 두 폴더 안만 허용합니다. 각 파일은 `.tmp` 로 쓰고 다시 읽어 비교한 뒤 제자리로 옮기며, 플러그인 `.manifest` 가 맨 마지막입니다. `vid.dpi` 기본값, 소리 켜기(`iap.off` 삭제), 첫 설치 때 하드웨어 디코더(`decoder.hw`), 게이트웨이 주소 저장, `VERSION`.
- **재시작**: 설치된 `nbt_reset` 으로 차량 게이트웨이(ZGW)를 거쳐 진단 리셋. `/sbin/shutdown` 은 절대 쓰지 않습니다(부팅 잠김 — 개발자 경고). 게이트웨이는 입력값 → 저장값 → HSFZ 브로드캐스트(UDP 6811) 검색 순.
- **되돌리기**: 서비스·보조 프로그램 종료 후 위 두 폴더만 삭제.
- **상태확인**: 설치 버전·플러그인·실행 여부·소리·디코더·게이트웨이·NBT/HMI 버전·NBT 시계(2020년 이전이면 경고).
- NBT Evo(`hu-jacinto`/`hu-omap`)에 연결되면 아무것도 쓰지 않고 멈춥니다. 실차(구형 NBT) 검증 전입니다.
- 크레딧: NBT-AAD (c) 2026 nanaisu · nbt_decoder / nbt_carplay / nbt_reset Copyright (c) 2026 Valentin Radu — 바이너리 릴리스는 PolyForm Noncommercial 1.0.0, 소스 https://github.com/JayJay3071/nbt-android-auto

## EntryNav2 탭

Jiraiya43/EntryNav2-Android-Auto — BMW/MINI EntryNav2(EntryEVO, 리눅스)용 무선·유선 Android Auto. 개발자 설치 안내
`docs/INSTALLATION.md` 의 명령을 `EntryInstallEngine` 이 순서대로 실행합니다.

- **받기**: 릴리스의 `entrynav2-android-auto-<버전>-armhf.tar` 를 GitHub SHA-256(없으면 `.sha256` 자산)으로 검증하고, 안의 파일을 `MD5SUMS` 로 검증. 설치 파일 경로는 `/opt/aa`, `/opt/hmi/data/ro/Plugins/EntryAad` 안만 허용.
- **차량 확인**(아무것도 안 바꿈): tar 를 `/tmp` 에 올려 md5 확인 → 풀기 → `md5sum -c` → 남은 공간 16 MB → 로더로 라이브러리·함수 확인 → `aa-supervisor --compat`. `@block` 이 있으면 설치하지 않음(alps/uuid/spp 의 "wireless only" 는 USB 모드만 가능하다고 경고하고 진행).
- **설치**: Android Auto 가 실행 중이면 멈춤 요청 → `mount -o remount,rw /` → 두 폴더 비우고 복사·chmod·`.installed-by-entryaad` → `sync` → 읽기 전용 → `md5sum -c` 로 다시 확인. 그다음 **재부팅**(`reboot`).
- **되돌리기**: 안내의 Uninstalling 그대로(두 폴더 + `/var/local/data/AA`). `.installed-by-entryaad` 표시가 없으면 건드리지 않습니다.
- 연결: 유선 ENET 기본 `169.254.1.0`(자동 탐색이 먼저 시도), 비밀번호 기본 `Entry0?Evo!1`. NBT·NBT Evo(QNX)에 연결되면 멈춥니다. 실차 검증 전.

## 텔레그램 접속 승인

앱을 켜면 닉네임으로 승인을 요청하고, 관리자가 텔레그램에서 [1시간] [2시간] [무제한] [거절] 중 하나를 누르면 그 기기만 열립니다.
승인 후에는 인터넷 없이도(무선 OBD) 기간 동안 열립니다. 서버(Cloudflare Worker) 만드는 법: [server/telegram-access/README.md](server/telegram-access/README.md).
저장소 변수 `AUTH_URL` / `AUTH_PUBKEY` 가 있어야 잠금이 켜집니다.

## 앱 자동 업데이트

`installer/**` 가 바뀌어 빌드되면 워크플로가 공개 릴리스로 올립니다 — Android `app-android-v2.0.<패치>-<빌드>`(APK), PC `app-pc-v2.0.<패치>-<빌드>`(Windows zip). 2.0.0 부터 표시 버전은 2.0.x 이고, 태그 끝 빌드 번호로 새 버전을 판단합니다(예전 1.0.x 앱도 그대로 업데이트됨). 각각 최신 3개만 남깁니다. 공개 릴리스라 **로그인 없이** 받을 수 있습니다.

- **Android**: 앱을 열면 새 버전을 확인해 맨 위에 "새 버전이 있습니다 → 지금 업데이트"가 뜹니다. 누르면 APK 를 받아 GitHub SHA-256 으로 검증하고, 이 앱의 더 높은 버전인지(패키지 이름·버전 코드) 확인한 뒤 안드로이드 설치 화면으로 넘깁니다. 처음 한 번은 이 앱의 "출처를 알 수 없는 앱 설치" 허용이 필요합니다. 고정 서명 키(Secrets)로 서명된 빌드만 올라갑니다 — 키가 다르면 업데이트 설치가 안 됩니다.
- **PC**: 프로그램을 열면 확인해 "지금 업데이트"가 뜹니다. 누르면 zip 을 받아 검증·압축 해제하고, 프로그램이 닫히면 작은 배치 파일이 새 파일로 덮어쓴 뒤 다시 실행합니다. 설치된 exe 로 실행할 때만 동작합니다(쓰기 가능한 폴더에 풀어 두세요).
- 맨 아래 버전 글자를 누르면 직접 확인합니다. 이 기능은 이 기능이 들어간 버전부터 동작합니다(그 전 버전은 한 번 직접 받아 설치).
- HUD 탭의 MINI용 커스텀 목록에는 `app-` 릴리스가 나오지 않습니다.

## 라이선스 / 크레딧

플러그인은 `nbtevo-carplay-advanced` (PolyForm Noncommercial 1.0.0) 기반.
설치 앱: Made by 'I Love Mini' Musthav.
