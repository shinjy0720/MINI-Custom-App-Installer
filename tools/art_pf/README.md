# 턴·차선 그림 (PirouetteFlip CPA_own)

`hudart.h`, `hudartpx.h` 는 **PirouetteFlip/bmw-evo-id6-carplay-advanced-6wb** (CPA_own 1.9, 커밋 `b88c5f5`, 2026-12-10) 의
`src/hudart.h`, `src/hudartpx.h` 를 **바꾸지 않고** 가져온 것입니다(그 빌드의 `tools/hud_art.py`, `tools/hud_art_px.py` 가 만든 파일).

- 출처: https://github.com/PirouetteFlip/bmw-evo-id6-carplay-advanced-6wb
- 라이선스: PolyForm Noncommercial License 1.0.0 (우리와 같음, 비상업 목적만). 
  Required Notice: Copyright 2026 nbtevo-carplay-advanced contributors
- 그림은 그 빌드 작성자가 내비 앱(네이버 지도)의 모양을 참고해 새로 그린 다각형입니다. 네이버·BMW·Apple 과 관계없습니다.
- 쓰는 곳: `patch/hud_art.py` (MINI HUD 그림 칸 120x72 에 72 px 픽셀 그림, 차선 칸 9/10 에 17줄 차선 그림).

다시 가져올 때는 두 파일만 그 저장소의 같은 경로에서 복사하고, 이 README 의 커밋을 바꿉니다.

## 나침반 (`hudcompass.h`)

같은 저장소의 `src/hudcompass.h` (커밋 `7e1b2f6`) 를 바꾸지 않고 가져왔습니다. 같은 라이선스입니다.
- 방위 글자(N·E·S·W)는 Inter Display Bold 의 외곽선입니다 (Copyright 2016 The Inter Project Authors, SIL Open Font License 1.1).
- 쓰는 곳: `patch/hud_offnavi.py` (경로 없을 때 그림 칸과 차선 칸에 나침반).
