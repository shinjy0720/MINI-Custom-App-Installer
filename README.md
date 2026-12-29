**한국어** · [English](README.en.md)

# MINI Custom App Installer

BMW/MINI 헤드유닛(NBT Evo · EntryNav2 · 구형 NBT)에 CarPlay HUD 길안내, Android Auto, iDrive 게이지 같은 커스텀 기능을
**유선 ENET 또는 무선 Wi-Fi OBD 로 한 번에 설치해 주는 앱**입니다. Android 앱과 Windows PC 프로그램이 같은 설치 코드를 씁니다.

- 설치 파일은 앱에 들어 있지 않습니다. 설치할 때 각 기능의 GitHub 릴리스에서 최신 것을 받아 SHA-256 으로 확인한 뒤 차에 올립니다.
  그래서 기능 쪽 릴리스만 새로 올리면 앱을 바꾸지 않아도 다음 설치부터 새 버전이 깔립니다.
- 앱 자체도 이 저장소의 공개 릴리스로 자동 업데이트됩니다.
- 무료 배포. 상업적 사용 금지(포함된 원작자 코드 다수가 PolyForm Noncommercial 1.0.0).
- **재배포 금지.** '무료 배포'는 제가 이 저장소의 릴리스로 직접 나눠 준다는 뜻입니다. 제가 쓴 코드와 빌드(앱·설치 파일)를 다른 곳에 다시 올리거나, 고친 판을 만들어 나눠 주는 것은 허락하지 않습니다(포크해서 올린 빌드 포함). 받을 때는 이 저장소의 릴리스에서만 받으세요. 포함된 원작자 코드는 각 원작자의 라이선스를 따릅니다(아래 '라이선스 / 크레딧').
- 지금 버전: Android 3.2.54, PC 3.2.49 (2026-12-22).

> ⚠️ 본인 소유 차량에서, 본인 책임하에만 사용하세요. 주행 중 조작 금지. 무보증.

## 받기

[Releases](https://github.com/shinjy0720/MINI-Custom-App-Installer/releases) 에서

- **Android**: `app-android-v…` 의 APK
- **PC(Windows)**: `app-pc-v…` 의 zip — 쓰기 가능한 폴더에 풀고 exe 실행

한 번 설치하면 이후 버전은 앱이 알려 주고 바로 업데이트합니다.

## 화면

### PC (Windows)

| 차 고르기 | 초보용 (대화형) |
|---|---|
| ![PC 차 고르기](docs/screenshots/pc-home.png) | ![PC 초보용](docs/screenshots/pc-beginner.png) |

**전문가용** — 연결, 기능 탭, 릴리스 고르기를 한 화면에서. 오른쪽은 실시간 로그.

![PC 전문가용](docs/screenshots/pc-expert.png)

## 지원 차량과 기능

앱을 켜면 차(헤드유닛)를 먼저 고르고, 그 차에서 되는 기능만 보입니다.

| 차 | 기능 | 설치 파일을 받는 곳 |
|---|---|---|
| **NBT Evo** (iDrive 5·6) | CarPlay HUD 길안내 — Wide View | [Carplay-Hud-Wide-View](https://github.com/shinjy0720/Carplay-Hud-Wide-View) |
| | Android Auto (NBT-AAD) — MINI용 커스텀 | [AA-Custom](https://github.com/shinjy0720/AA-Custom) |
| | Android Auto HUD 길안내 — Wide View | [AA_HUD_WIDE_VIEW](https://github.com/shinjy0720/AA_HUD_WIDE_VIEW) |
| | iDrive 게이지 — MINI 한글 커스텀 | [MINI_iDrive_Deck](https://github.com/shinjy0720/MINI_iDrive_Deck) |
| | CarPlay 안심주행 (목적지 없을 때 안내음 패치) | 앱 안에서 처리 |
| **EntryNav2** (리눅스) | Android Auto (한글판) | [shinjy0720/Entrynav2_Android_auto](https://github.com/shinjy0720/Entrynav2_Android_auto) ← 원본 [Jiraiya43/EntryNav2-Android-Auto](https://github.com/Jiraiya43/EntryNav2-Android-Auto) |
| | CarPlay HUD 길안내 — Wide View | [Entrynav2_Carplay_Hud_Wide_View](https://github.com/shinjy0720/Entrynav2_Carplay_Hud_Wide_View) |
| | Android Auto HUD 길안내 — Wide View | [Entrynav2_AA_HUD_Wide_View](https://github.com/shinjy0720/Entrynav2_AA_HUD_Wide_View) |
| | (개발용) 순정 CarPlay 엔진 조사 · 화면 캡처 시험 — 읽기만 함, 결과를 파일로 | 앱 안에서 처리 |
| **NBT** (구형 iDrive) | Android Auto · CarPlay | [JayJay3071/nbt-android-auto](https://github.com/JayJay3071/nbt-android-auto) |

각 기능마다 설치 · 되돌리기(제거) · 상태확인 · 재부팅이 있고, 기능에 따라 진단 로그 가져오기, HUD 설정 등이 더 있습니다.

### 쓰기 편하게 해 둔 것

- **초보용 / 전문가용**: 초보용은 대화하듯 한 단계씩 묻고 진행합니다. 전문가용은 모든 버튼을 한 화면에 보여 줍니다(무제한 승인 기기만). EntryNav2·구형 NBT·iDrive 게이지도 무제한 승인 기기만 씁니다.
- **최신 빌드 전부 미리 받기**: 무선 OBD 에 붙으면 인터넷이 끊길 수 있어서, 집에서 미리 받아 두고 차에서는 받은 파일로 설치합니다.
- **자동 연결**: IP 를 비워 두면 헤드유닛을 찾아 연결하고, 비밀번호는 한 번 넣으면 기억합니다.
  Android 는 폰이 OBD Wi-Fi 에 붙어 있어도 인터넷(릴리스 받기·승인)은 모바일 데이터로 보냅니다.
- **예전 HUD 흔적 정리**: 예전 CarPlay HUD(다른 앱으로 깐 것 포함) 위에 덮어 설치해서 남은 파일이 화면에 끼어들 때, 찾아서 백업 폴더로 옮깁니다. Wide View 설치·HUD 되돌리기 때 자동으로도 합니다.
- **설치 파일 직접 선택 (zip)**: 릴리스 대신 손에 있는 payload zip 을 골라 설치(시험판·비공개 빌드용). 받아 둔 압축 해제 파일은 새로 고르거나 해제할 때 정리합니다. 초보용에서도 됩니다.
- **풀스크린 기록 받기** (iDrive 게이지 탭): MINI APPS 풀스크린 판(gauge-v0.9~)이 헤드유닛에 남기는 기록(화면 창 · 타이어 · 정비 주기/기어)을 한 파일로 다운로드 폴더에 저장합니다. 읽기만 합니다. 기록은 헤드유닛이 꺼지면 지워지므로 문제가 보인 뒤 시동을 끄기 전에 받으세요.
- **과속카메라 DB 업데이트**: Wide View 최신 릴리스의 전국 단속 카메라 목록을 헤드유닛에 넣습니다.
- **연결 유지**: 작업 중이거나 연결돼 있는 동안 화면이 꺼지거나 다른 앱으로 넘어가도 끊기지 않습니다(Android).

## 접속 승인 (텔레그램)

앱을 켜면 닉네임으로 승인을 요청하고, 관리자가 텔레그램에서 기간(1시간 ~ 무제한)을 골라 승인하면 그 기기만 열립니다.
승인 증서는 서버가 서명하고 앱이 내장 공개키로 확인하므로, 승인받은 뒤에는 인터넷이 없어도(무선 OBD) 기간 동안 쓸 수 있습니다.

- `/list` — 승인 목록과 취소
- 요청 메시지의 **⛔ 차단**, `/ban 기기코드`, `/unban 기기코드`, `/bans` — 기기 차단.
  차단된 기기는 승인 요청·작업·앱 업데이트가 모두 막히고, 앱을 지웠다 다시 깔아도(폰 Widevine ID / PC 메인보드 UUID 로 확인) 막힙니다.

서버(Cloudflare Worker) 만들기와 고치기: [server/telegram-access/README.md](server/telegram-access/README.md).
저장소 변수 `AUTH_URL` / `AUTH_PUBKEY` 가 없으면 잠금 없이 빌드됩니다.

## 저장소 구성

| 경로 | 내용 |
|---|---|
| `installer/core/` | 공용 Java(안드로이드·스윙 의존 없음): 릴리스 받기(`Ota`), SSH(`HuShell`), 기능별 설치 엔진(`*InstallEngine`), 승인(`AccessGate`), 앱 업데이트(`AppUpdate`) |
| `installer/app/` | Android 앱 (`MainActivity` 가 화면 전체) |
| `installer/desktop/` | Windows PC 프로그램 (Swing, `DesktopMain`) |
| `installer/core/src/test/` | 설치 엔진 회귀 시험(`EngineTranscript` + 기준 파일) |
| `server/telegram-access/` | 접속 승인 서버(Cloudflare Worker `worker.js`) |
| `tools/` | HUD 빌드가 함께 쓰는 도구: `adas/`(카메라 DB), `art_pf/`, `qa/`, `usb/`, `hudfont/`, `hud-sim/`, `hud-emulator/` 등. **Carplay_Hud_Custom · AA_HUD_CUSTOM 빌드가 이 저장소를 체크아웃해 씁니다** — 지우거나 옮기면 그쪽 빌드가 깨집니다. |
| `third_party/` | 함께 쓰는 외부 코드(`nbt-aa-tile`) |
| `HANDOFF.md` | 새 관리자용 인수인계(영문, 일부 오래된 내용 있음) |

HUD 렌더러·Android Auto 패키지 같은 **설치 파일의 빌드는 각 기능 저장소에서** 합니다(위 표). 이 저장소는 앱만 빌드합니다.

## 빌드와 릴리스

`installer/**` 가 `main` 에 들어가면 워크플로가 앱을 빌드해 공개 릴리스로 올립니다(각각 최신 3개만 남김).

| 워크플로 | 하는 일 |
|---|---|
| `installer-apk.yml` | 설치 엔진 회귀 시험 → APK 빌드(고정 서명 키) → `app-android-v3.2.<패치>-<빌드>` |
| `installer-exe.yml` | Windows 실행 파일(jpackage) → `app-pc-v3.2.<패치>-<빌드>` zip |
| `delete-release.yml` · `delete-moved-releases.yml` | 릴리스 정리(수동) |

**PR 을 올리면 두 워크플로가 빌드·시험만 하고 릴리스는 안 올립니다** — 초록이면 합칩니다. APK 는 Actions 에서 수동 실행하고 `publish` 를 `false` 로 두면 릴리스 없이 빌드만 확인합니다(EXE 워크플로는 main 에서 실행하면 항상 릴리스를 올림).
버전 비교는 태그 끝의 빌드 번호로 하므로 표시 버전(3.2.x)이 같아도 빌드 번호가 크면 새 버전입니다.

저장소 Secrets/Variables:

- `SIGNING_KEYSTORE_BASE64`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`, `SIGNING_STORE_PASSWORD` — APK 고정 서명(키가 바뀌면 업데이트 설치가 안 됨)
- `AUTH_URL`, `AUTH_PUBKEY` (Variables) — 접속 승인 서버

### 로컬 확인

```sh
# PC 컴파일 + 엔진 회귀 시험 (PR 전에)
sh tools/preflight.sh
# 설치 엔진 회귀 시험만 (JSch jar 필요)
tools/qa/engine-transcript.sh path/to/jsch-0.2.16.jar
# 엔진 동작을 일부러 바꿨으면 기준 갱신
tools/qa/engine-transcript.sh path/to/jsch-0.2.16.jar --update
```

## 라이선스 / 크레딧

- 설치 앱: Made by 'I Love Mini' Musthav. 저작권은 만든 사람에게 있고, 재배포·수정본 배포는 허락하지 않습니다(위 '재배포 금지').
- 앱이 설치하는 각 기능은 원작자 라이선스를 따릅니다:
  CarPlay HUD 렌더러 `nbtevo-carplay-advanced` · NBT-AAD (c) nanaisu · nbt-android-auto (c) Valentin Radu ·
  EntryNav2-Android-Auto (Jiraiya43) — PolyForm Noncommercial 1.0.0 / iDrive 게이지 원작 inotbarnacle ID6 Apps (MIT).
- 예전 이름: MINI Carplay HUD & Android Auto (저장소 `MINI-CarplayHUD-AndroidAuto` → `MINI-Custom-App-Installer`).
