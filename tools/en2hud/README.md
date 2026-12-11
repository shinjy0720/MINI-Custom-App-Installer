# en2hud — EntryNav2 HUD 고급설정 (mini_hud)

NBT Evo 'CarPlay HUD 고급설정'과 **같은 그리기 코드**(업스트림 `src/hud.h` + MINI 패치 37개, 같은 커밋)를
BMW/MINI EntryNav2(EntryEVO, 리눅스 ARMv7)에서 돌리는 렌더러.

## 구조

```
CARPLAY ─ cerary carplay-shim ─┐
entry-aad ─ 우리 aa-hud-shim ──┴─> /tmp/carplay_rgd.sock (iAP2 길안내)
                                      │
                                mini_hud (hud-bridge.service 자리)
                                 ├ rg_core.c   : NBT 의 rghook.c 디코더 그대로 → 길안내 기록(/tmp/minihud-routeguidance)
                                 ├ en2_hud.cpp : NBT 의 hud.h 그대로(그림·글자·배치·차선·속도 맞추기)
                                 └ en2_main.c  : EntryNav2 전송 — OEM libvmostclient, 인스턴스 만들기, 순정 내비 양보
                                      │
                                HUDTerminal 82/00 (0101)
```

* **달라진 곳은 전송뿐**: NBT 에서 hud.h 는 QNX DSI MOST 클라이언트(`request()`, `onData()`).
  EntryNav2 에서는 `request()` 가 en2_main.c 의 큐로 가고(메인 스레드가 vmost 로 보냄), 받은 MOST 메시지는
  hud.h 가 읽는 DSI 메시지 모양으로 되돌려 `onData()` 에 넣는다. 답을 기다리는 속도 맞추기, 박스 맞추기,
  양보 규칙은 그대로 돈다.
* **인스턴스**: EntryNav2 순정 내비는 우리 대신 인스턴스를 만들어 주지 않으므로 순정(apnnavc)과 같은 이름으로
  직접 만든다 — `TopFrame, Distance, Unit, ComingStreet, 1./2.GuidingIcon(120×72), 1./2.LaneGuidance(184×17)`.
  그 핸들을 hud.h 에 "배운 셋업"으로 넘긴다(NBT 에서 BMW 내비 셋업을 배우는 길과 같음). 순서·OpType·패킷타이저는
  cerary hud_bridge(2021 MINI F56 실차 확인) 그대로.
* **세션**: 길안내가 있을 때만 인스턴스를 잡고, 끝나고 ~12초 뒤(그림을 지운 뒤) 돌려준다(cerary 와 같음).
* **양보**: cerary apnl6-hud-shim 이 `/tmp/hud_oem_obs.sock` 으로 알려 주는 순정 내비 HUD 호출 → 우리 프레임 숨김 +
  hud.h 대기, 떠나면 다시 그림.
* **QNX 차이 맞춤**: `open()` 플래그 값(QNX O_CREAT 0x100…), `clock_gettime(2)`, `pthread_create(int*)`,
  rghook 의 `dlopen("libc.so.3")`/`spawnle`. NBT 경로는 빌드 때 이름만 바꾼다
  (`/var/opt/hmi/data/rw/carplaymenu` → `/var/local/data/minihud`, `/dev/shmem/carplaymenu` → `/tmp/minihud`).
* **EntryNav2 에서 끈 것**: 경로 없을 때 위치·나침반·곡 화면(순정 위치/GPS MOST 를 안 받음), NBT 거리 막대 기본 핸들 0x16.

## 설치(앱: 'EntryNav2 CarPlay HUD' 탭 ③)

먼저 cerary CarPlay HUD(①②) 또는 EntryNav2 AA HUD 가 설치돼 `hud-bridge.service` 가 있어야 한다.

* RAM 설치: `/tmp/mini_hud` + `/run/systemd/system/hud-bridge.service.d/minihud.conf` (재부팅하면 원래대로)
* 영구 설치: `/opt/hud-port/mini_hud` + `/etc/systemd/system/hud-bridge.service.d/minihud.conf`
* drop-in 은 ExecStart 만 바꾼다. 한 부팅에 5번 시작되면(죽고 재시작 반복) 또는 `/var/local/data/minihud/renderer-off`
  가 있으면 cerary `hud_bridge` 로 돈다. 제거 = drop-in 삭제 → cerary 렌더러.
* 설정: `/var/local/data/minihud/` 스위치 파일(NBT 와 같은 이름). 기본값 `hud_guidance`, `hud_car=mini_hud`,
  `hud_layout=6wa`, `hud_tx=0`. 몇 초마다 다시 읽음.
* 로그/상태(RAM): `/tmp/minihud.log`, `/tmp/minihud-rg.log`, `/tmp/minihud.state`.
* 시험 스위치: `en2_direct`(패킷타이저 대신 일반 메시지), `en2_op_nbt`(모든 호출을 NBT 처럼 OpType 6).

## 빌드 / 시험

```
tools/nbt-aahud/apply-hud-patches.sh <업스트림 트리>            # CarPlay HUD 릴리스와 같은 MINI 패치
tools/en2hud/build-en2hud.sh <트리> <cerary 체크아웃> out V0.1.0  # ARMv7 (zig), OEM 라이브러리는 스텁 링크

# 가짜 vmostd + HUD 로 호스트 시험 (CI 는 같은 시험을 ARM 빌드로 qemu 에서도 돌림)
EN2_SW_DIR=/tmp/t/sw EN2_TMP_DIR=/tmp/t/tmp EN2_FAKE_VMOST=$PWD/tools/en2hud/test/fake_vmost.c \
  tools/en2hud/build-en2hud.sh <트리> <cerary> /tmp/t/dist test native
python3 tools/en2hud/test/run_test.py /tmp/t/dist/en2hud/bin/mini_hud /tmp/t/sw /tmp/t/tmp
```

시험이 확인하는 것: 경로가 오면 인스턴스 8개를 이름으로 만들고 프레임에 넣음 → 화살표(AddPolygon, OpType 8)·도로명·거리 →
프레임 보이기, 모든 호출 패킷타이저, 인스턴스 0 호출 없음, 순정 내비 양보 후 다시 그림, 경로 끝나면 그림 안 그리고 해제,
SIGTERM 에 깨끗이 종료. **실차 확인 전**: 실제 vmostd 의 답(OpType 0x0C/0x0D, 섀도 수신 범위)과 다를 수 있다 —
첫 시험은 RAM 설치 + '상태확인' 로그로.

크레딧: 그리기 st1ng/nbtevo-carplay-advanced + MINI 패치, HUD 연결 연구 (c) 2026 cerary — 둘 다 PolyForm Noncommercial 1.0.0 (판매 금지).
