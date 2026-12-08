# 핸드오프 — CarPlay HUD 목표 레이아웃(레퍼런스 사진) 구현

- 작성일: 2026-12-08
- 대상: MINI-Custom-App-Installer 원 작업자
- 범위: `nbtevo-carplay-advanced` 렌더러 패치 체인, HUD 에뮬레이터, 설치 엔진
- 상태: **코드 구현과 PC 검증 완료, 실차 미검증**

같은 날 진행한 코드 정리와 버그 수정(엔진 공통 바탕 `HuEngine`, 업로드 검증, 노드 처리 등)은 `HANDOFF.md` 11장에 있습니다. 이 문서는 그 다음 작업인 "레퍼런스 사진처럼 HUD 꾸미기"만 다룹니다. 영문 요약은 `HANDOFF.md` 12장에 있습니다.

---

## 1. 목표

레퍼런스 HUD 사진의 배치를 6WB 평면(221×158)에 재현하는 것이 목표입니다.

| 구역 | 목표 |
|---|---|
| 위 오른쪽 | 권장 차선 |
| 가운데 | 턴 화살표. 그 아래에 턴까지 거리, 다시 그 아래에 과속카메라 경고(거리 + 가까워질수록 줄어드는 막대) |
| 아래 오른쪽 | 제한속도 표지와 구간단속 |
| 과속 | 표지를 빨강으로 강조 |
| 위 왼쪽 | 도착시간과 남은거리. 실차에서 이 구역이 비어 있어 여기로 옮겼습니다 |

---

## 2. 목표와 기존 레이아웃의 차이

| 구역 | 목표 | 기존 | 막힌 이유 |
|---|---|---|---|
| 위 오른쪽 | 차선 | 도착시간·남은거리 | 차선 기본 위치가 아래 가운데였습니다. 차선을 옮겨도 화살표가 반으로 줄었습니다(업스트림 `shrinkPicture`) |
| 가운데 | 화살표 + 아래 거리·카메라 | 화살표 + 옆에 거리 | 카메라는 오른쪽 열 고정 좌표였고, 화살표를 옮겨도 따라오지 않았습니다 |
| 아래 왼쪽 | (보조) | 🔒 다음 턴 도로명 | 고정 칸이라 옮길 수 없습니다(프로토콜 한계) |
| 아래 오른쪽 | 제한속도·구간단속 | 제한속도는 오른쪽 위(ETA와 겹침) | 배치값 문제 |
| 과속 색 | 빨강 | 팔레트 인덱스 | 실측한 팔레트(F54 야간)에 빨강이 없습니다 |

🔒 표시는 BMW 내비 텍스트(현재·다음 턴 도로명)입니다. 내용(`SetText`)만 바꿀 수 있고 위치를 옮기는 명령이 HUDTerminal에 없습니다. 실차 기준 위치는 현재 턴이 왼쪽 가운데(y 64~92), 다음 턴이 왼쪽 바닥(y 124~152)입니다.

---

## 3. "제대로 안 된다"의 실제 원인

모든 원인은 PC 하네스나 에뮬레이터에서 재현해 확인했습니다.

| # | 원인 | 증상 | 조치 |
|---|---|---|---|
| 1 | 에뮬레이터가 꺼진 기능을 `hud_adas 0`, `hud_canvas 0`, `hud_lanes_yield 0`으로 내보냈습니다. 설치 엔진은 이 값을 그대로 파일로 썼는데, 렌더러의 `readSwitch`는 **파일이 있으면 켬**으로 읽습니다 | 끄려던 기능이 오히려 켜짐 | `InstallEngine`: 켜고 끄는 스위치(`FLAG_SWITCHES`)의 값이 `0`이면 파일을 지웁니다 |
| 2 | ADAS 폴리곤 번호가 200~254(55개)로 고정돼 있었습니다. 제한속도와 카메라만으로도 약 60개, 구간단속까지 더하면 약 145개가 필요합니다 | 카메라 거리와 구간단속이 **아무 표시 없이 잘림** | ADAS가 캔버스 다음 번호부터 이어 씁니다(190~199는 건너뜀). `hud_glyph_lite`로 약 35% 절약 |
| 3 | 워커가 길안내 그림이 바뀔 때만 다시 그렸습니다 | 숫자 캔버스를 끄면 카메라 거리와 과속 표시가 갱신되지 않음 | `adasHash()`: ADAS 표시값이 바뀌면 다시 그립니다. 거리는 50m(1km 이상은 0.1km) 단위로 반올림해 매 미터 다시 그리지 않습니다 |
| 4 | 차선이 뜨면 화살표를 위쪽 절반으로 줄였습니다 | 차선을 오른쪽 위로 옮겨도 화살표가 반 크기 | `hud_lanes_free` |
| 5 | 캔버스로 거리를 그려도 BMW 고정 거리 글자가 남았습니다 | 같은 거리가 두 번 보임 | `hud_oem_dist_off` |
| 6 | 에뮬레이터 좌표가 실제와 달랐습니다. 캔버스 글자는 실제의 약 40% 크기로 그렸고, 차선은 박스 좌표를 평면 좌표처럼 그렸으며, 화살표 위치·크기는 어림했고, 표지 지름도 틀렸습니다 | 에뮬레이터에서 맞춘 배치가 차에서 겹침 | 렌더러와 같은 글리프 표, 글자 폭, `wideOne` 변환, nudge를 쓰도록 바꿨습니다 |
| 7 | 차선 겹침 회피가 y 높이만 봤습니다 | 차선을 위로 옮기면 같은 높이의 왼쪽 ETA까지 숨겨짐 | x와 y를 모두 보는 사각형 판정(nudge 포함) |

---

## 4. 변경 파일

| 파일 | 내용 |
|---|---|
| `patch/hud_target.py` (신규) | `hud_lanes_free`, `hud_oem_dist_off`, `hud_glyph_lite`, `g_canvasEnd`(캔버스가 쓴 마지막 번호) |
| `patch/hud_adas.py` | 표시값 계산(`adasView`)과 그리기 분리, `adasHash` 다시 그리기, 번호 배정 `adasTake`, `hud_adas_cam_follow`, `hud_adas_cam_bar`, `hud_adas_over_fill`, 세 자리 제한속도 글자 축소, `cameras.bin` 경로를 `HUD_SWITCHES` 기준으로 변경(실차 경로는 같고 호스트 시험이 가능해짐) |
| `patch/hud_lanes_yield.py` | 사각형 겹침 판정(`laneHides`) |
| `.github/workflows/build-hud-release.yml` | `hud_target` 단계와 호스트 시험 단계 추가 |
| `tools/hud-emulator/index.html` | 전면 재작성. 실제 기하 사용, 겹침·폴리곤 예산 검사, 새 스위치, "목표 사진 배치" 버튼 |
| `tools/qa/hud-target-test.py` (신규) | 렌더러 호스트 시험(11항목). 업스트림 `tests/test_hud_issue46.py`의 가짜 클러스터 하네스를 재사용 |
| `installer/core/.../InstallEngine.java` | `FLAG_SWITCHES`: 값이 `0`이면 `rm -f` |
| `installer/core/src/test/...` | 엔진 기록 시험의 입력에 `hud_adas 0`을 추가하고 기준(golden) 파일 갱신 |
| `HANDOFF.md` | 4장 패치 순서 갱신, 12장 추가 |

패치 순서:

```
hud_eta → hud_mini → hud_layout → hud_canvas → hud_labels → hud_arrow → hud_divider →
hud_lanes_yield → hud_target → hud_adas → (CI) tools/qa/hud-target-test.py
```

---

## 5. 새 스위치

모두 `/var/opt/hmi/data/rw/carplaymenu/`에 둡니다. 없으면 예전과 똑같이 동작합니다.

| 스위치 | 값 | 동작 | 다시 읽는 시점 |
|---|---|---|---|
| `hud_lanes_free` | 있으면 켬 | 차선이 떠도 화살표를 줄이지 않음 | 세션마다(`hud_lanes_geom`과 같은 시점) |
| `hud_oem_dist_off` | 있으면 켬 | 캔버스 거리(크기>0)가 있으면 BMW 고정 거리 글자를 빈 글자로 보냄 | 약 2초 |
| `hud_glyph_lite` | 있으면 켬 | 글자 획 끝의 다이아몬드를 생략해 폴리곤이 약 35% 줄어듦. 끝이 각져 보임 | 약 2초 |
| `hud_adas_cam_follow` | 있으면 켬 | 카메라 블록이 `hud_box_nudge`만큼 화살표와 같이 움직임 | 그릴 때마다 |
| `hud_adas_cam_bar` | `"<폭> [범위m]"` | 카메라 거리 아래 막대. 범위(기본 1000m) 안에서 8단계로 줄어듦. 폭이 4 미만이면 끔 | 그릴 때마다 |
| `hud_adas_over_fill` | 있으면 켬 | 과속이면 표지 안을 과속색으로 채움(빨강이 없을 때 강조용) | 그릴 때마다 |

`hud_lanes_geom`은 **그림 박스 좌표**입니다. 평면 좌표로는 x−4, y는 `18+(y−20)×5/4`이고, 여기에 `hud_box_nudge`가 더해집니다. 에뮬레이터는 이 변환을 자동으로 합니다.

---

## 6. 목표 배치 값 (에뮬레이터 "목표 사진 배치")

```
hud_canvas 1
hud_canvas_dist 110 104 15
hud_canvas_eta 6 6 14
hud_canvas_rem 6 24 14
hud_canvas_next 6 106 14
hud_oem_dist_off 1
hud_glyph_lite 1
hud_zoned 1
hud_eta_handles 0 0
hud_eta_off 0
hud_lanes_yield 0
hud_lanes_free 1
hud_lanes_geom 17 42 140 206 22
hud_box_nudge 14 -10
hud_arrow_scale 50
hud_divider 10 92 212 0
hud_adas 1
hud_adas_limit 172 110 34
hud_adas_cam 94 132 14
hud_adas_sec 158 72 13
hud_adas_colour 5 4 5
hud_adas_cam_follow 1
hud_adas_cam_bar 44 1000
hud_adas_over_fill 1
```

평면 위치는 다음과 같습니다.

| 요소 | 평면 위치 |
|---|---|
| 차선 | x 150~216, y 5~35 |
| 화살표 | x 105~155, y 39~101 |
| 턴 거리 | 화살표 아래 (110,104) |
| 카메라 + 막대 | (108,122)~(152,142) |
| 제한속도 | (172,110)~(216,154) |
| 구간단속 | (158,72)~(217,97) |
| ETA·남은거리 | 왼쪽 위 |
| 다음 턴 거리 | 🔒 두 칸 사이 (6,106) |

에뮬레이터 검사 결과는 **겹침 없음**, 폴리곤 약 190/245입니다.

`hud_eta_handles 0 0`은 구역분리 고정 ETA 표면을 끕니다. 캔버스가 ETA를 그리므로 두 번 나오지 않게 하기 위해서입니다.

적용 방법은 두 가지입니다.
- **설치 기본값으로 굽기:** 빌드 입력 `layout_values`에 붙여 넣거나 `tools/hud-layout.sh` 2번 메뉴를 씁니다.
- **실차에서 바로 적용:** 스위치 파일을 직접 씁니다.

---

## 7. 검증 (PC, 실차 없음)

| 항목 | 결과 |
|---|---|
| freestanding 빌드 | 통과. 금지 보조 함수(`__aeabi_*` 등) 없음, 경고 0 |
| `tools/qa/hud-target-test.py` | 11/11 통과 (아래 세부) |
| 업스트림 `tests/` | 변경 전과 같은 결과. 실패하는 항목은 원래부터 실패하던 것(MINI 메뉴·한국어 패치 관련) |
| 에뮬레이터(헤드리스 Chromium) | JS 오류 0, 드래그·값 만들기 동작, 프리셋 겹침 없음 |
| 엔진 기록 시험 | `hud_adas 0` → `rm -f`, `hud_adas_cam_bar 0` → 숫자로 기록(렌더러가 끔으로 처리). 기준 갱신 |
| PC 앱 / Android 앱 컴파일 | 경고 0 |
| pyflakes, YAML, JS 문법 | 통과 |

호스트 시험 세부:
- **ADAS 번호:** 캔버스 4줄과 ADAS 3요소를 함께 켜도 ADAS 폴리곤 97개가 모두 그려집니다(ADAS만 켰을 때와 같은 수). 번호 중복 없음, 190~199 미사용, 255 미만입니다.
- **`hud_glyph_lite`:** 245개(상한 254에 걸려 잘림)가 183개로 줄었습니다.
- **다시 그리기:** 같은 상태면 0개, 제한속도가 60에서 80으로 바뀌면 다시 그립니다.
- **`hud_oem_dist_off`:** 고정 거리 글자가 빈 글자로 나갑니다.
- **카메라 따라가기:** 아이콘이 (94,132)에서 (108,122)로 nudge만큼 이동합니다.
- **카메라 막대:** 폴리곤이 1개 추가됩니다.
- **`hud_lanes_free`:** 차선 4개일 때 화살표 높이가 y 19~70에서 19~120으로 유지됩니다.

---

## 8. 실차에서 확인할 것

1. **꺼짐 처리:** 설치 후 `hud_adas` 등 `0`으로 준 스위치 파일이 실제로 없는지 확인합니다.
2. **차선 위치:** 6WB 평면은 위쪽이 좁은 원근 평면입니다. 오른쪽 위 차선(y 5~35)이 잘리거나 기울어 보이지 않는지 봅니다. 잘리면 `hud_lanes_geom`의 top/bottom을 몇 px 내립니다.
3. **화살표 크기:** `hud_lanes_free`에서 차선이 떠도 화살표 크기가 같은지 봅니다.
4. **거리 중복:** `hud_oem_dist_off` 상태에서 BMW 고정 거리 글자가 사라지는지 봅니다.
5. **클러스터 부하:** 그림 한 장이 약 180 폴리곤입니다. 업스트림 그림은 통짜 폴리곤이라 보통 수 개였습니다. issue #46처럼 클러스터가 깜빡이거나 재시작하는지 봅니다. 로그 `picture N polygons, M ms`를 확인하고, 문제가 있으면 캔버스 ETA·남은거리를 끄거나(크기 0) 글자 크기를 줄입니다.
6. **과속색:** `hud_adas_colour`의 세 번째 값을 바꿔 가며 빨간 계열 인덱스를 찾습니다. 없으면 `hud_adas_over_fill`(채움)로 강조합니다.
7. **ADAS 데이터:** 실데이터는 아직 없습니다. `adas-feed.sh`의 `read_gps`/`read_sli`가 STUB입니다. 그리기 확인은 앱의 ADAS 데모 좌표(`hud_adas_gps 3756650 12697800 0 60`)나 수동 스위치로 합니다.

---

## 9. 남은 한계와 다음 단계

- **ADAS는 길안내 중에만 보입니다.** 워커가 경로가 있을 때만 그림 평면을 그립니다. 길안내 없이 표지만 띄우려면 그림 평면을 단독으로 켜고 끄는 경로가 따로 필요합니다(미구현).
- **한글 도로명은 여전히 🔒 고정 칸에만 들어갑니다.** 자유 배치는 `HANDOFF.md` 8-2(빌드 시 한글→폴리곤 표)가 필요하고, 폴리곤 예산과도 충돌합니다.
- **빨강 없음:** 팔레트 한계입니다. 인덱스 탐색 또는 채움으로 대체합니다.
- **앱 안의 레이아웃 편집기**(`HudLayout`/`HudLayoutEngine`)는 새 스위치를 모릅니다. 쓰거나 지우지 않으므로 값이 깨지지는 않지만, 편집기에서 조정할 수는 없습니다. 에뮬레이터와 합칠지는 `HANDOFF.md` 8-3의 미결 사항입니다.
- **`tools/hud-layout.sh`의 에뮬레이터 링크(EMU_URL)는 예전 게시본입니다.** 새 `tools/hud-emulator/index.html`을 다시 게시하고 링크를 바꿔야 합니다.
- **MOST 부하:** ADAS 값이 바뀔 때마다(50m 단위) 그림 전체를 다시 그립니다. 업스트림의 그림 사이 쉬는 시간(`g_picFree`, 최대 2초)이 간격을 제한하지만, 실차 로그로 부하를 확인해야 합니다.

---

## 10. 로컬에서 다시 확인하는 방법

```bash
# 1) 업스트림 소스에 패치 체인 적용 + 빌드 (build-hud-release.yml 과 같은 순서)
unzip upstream/nbtevo-carplay-advanced-1.6.5.zip -d /tmp/w && ROOT=/tmp/w/nbtevo-carplay-advanced
for p in hud_eta hud_mini hud_layout hud_canvas hud_labels hud_arrow hud_divider hud_lanes_yield hud_target hud_adas; do
  python3 patch/$p.py "$ROOT/src"; done
(cd "$ROOT" && LLD=$(command -v ld.lld) zsh build.sh) && llvm-nm -u "$ROOT/plugin/libCarPlayMenu-hud.so" | grep -E '__aeabi|__div' || echo "금지 함수 없음"

# 2) 렌더러 호스트 시험 (clang++ 필요)
python3 tools/qa/hud-target-test.py "$ROOT"

# 3) 설치 엔진 기록 시험
tools/qa/engine-transcript.sh <jsch.jar>
```

에뮬레이터는 `tools/hud-emulator/index.html`을 브라우저로 열고 **목표 사진 배치**를 누르면 됩니다.
