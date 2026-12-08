package com.evo6.minihud.core;

/**
 * CarPlay HUD(nbtevo-carplay-advanced 플러그인, QNX NBT Evo) 의 캔버스 숫자 배치 모델.
 * 좌표는 그림 평면 좌표(6WB 0x1F 평면 {@link #PLANE_W}×{@link #PLANE_H}).
 * 각 요소는 {x, y, size}; size &le; 0 이면 안 그림. 드래그 편집기(PC/Android)가 이 값을 만들고
 * {@link HudLayoutEngine} 가 헤드유닛 스위치 파일로 쓴다.
 */
public final class HudLayout {
    public static final int PLANE_W = 221, PLANE_H = 158;

    public boolean canvas;   // hud_canvas — 둥근 숫자 캔버스 켜기
    public boolean zoned;    // hud_zoned  — 구역분리(클러스터 텍스트) 켜기(선택)
    public boolean lanesYield;  // hud_lanes_yield — 차선 뜰 때 겹치는 요소 잠시 숨김
    public boolean adas;     // hud_adas — 과속카메라/제한속도 오버레이(cameras.bin + hud_adas_gps 필요)

    // {x, y, size} — 기본 레이아웃(안 겹치게): 거리 상단, ETA/남은거리 우상단, 다음턴 하단
    // 실차 구역분리 배열 기준: 현재거리=현재 턴(위) 옆, 다음거리=다음 턴(아래) 옆, 도착/남은=오른쪽
    public final int[] dist = {30, 8, 16};    // 현재 거리 "12m" (현재 턴 블록 화살표 옆)
    public final int[] eta  = {150, 8, 15};   // 도착시간 "16:32" (오른쪽 위)
    public final int[] rem  = {150, 30, 15};  // 남은거리 "4.3km" (오른쪽, 도착 아래)
    public final int[] next = {30, 76, 16};   // 다음 거리 "1.1km" (다음 턴 블록 화살표 옆)

    public int boxDx, boxDy;  // hud_box_nudge — 화살표+차로 박스 미세 이동(px, 음수 가능)
    public int arrowScale = 100;  // hud_arrow_scale — 화살표 크기 퍼센트(30~300)

    // hud_divider — 현재 안내 ↔ 다음 안내 수평 구분선 {x0, y, x1, thickness}(평면 좌표). thickness≤0 또는 x1≤x0 = 안 그림
    public final int[] divider = {10, 92, 212, 2};

    // hud_lanes_geom — 차선 스트립 위치/크기 {top, bottom, left, right, maxW} (그림 박스 좌표)
    public final int[] lane = {72, 119, 70, 170, 36};

    // ADAS 요소별 위치 {x, y, size}(평면 좌표). 렌더러 hud_adas_limit/cam/sec. 드래그로 각각 배치.
    public final int[] adasLimit = {150, 20, 42};   // 제한속도 표지(원형 테)
    public final int[] adasCam   = {150, 82, 21};   // 전방 카메라 아이콘+거리
    public final int[] adasSec   = {150, 113, 21};  // 구간단속 평균/제한+남은거리

    public HudLayout() {}

    public HudLayout copy() {
        HudLayout m = new HudLayout();
        m.canvas = canvas;
        m.zoned = zoned;
        m.lanesYield = lanesYield;
        m.adas = adas;
        System.arraycopy(dist, 0, m.dist, 0, 3);
        System.arraycopy(eta, 0, m.eta, 0, 3);
        System.arraycopy(rem, 0, m.rem, 0, 3);
        System.arraycopy(next, 0, m.next, 0, 3);
        System.arraycopy(lane, 0, m.lane, 0, 5);
        System.arraycopy(divider, 0, m.divider, 0, 4);
        System.arraycopy(adasLimit, 0, m.adasLimit, 0, 3);
        System.arraycopy(adasCam, 0, m.adasCam, 0, 3);
        System.arraycopy(adasSec, 0, m.adasSec, 0, 3);
        m.boxDx = boxDx;
        m.boxDy = boxDy;
        m.arrowScale = arrowScale;
        return m;
    }

    /** 평면 안으로 좌표를 가둔다(음수/초과 방지). size 는 8..90 로 제한. */
    public static void clampPlace(int[] p) {
        if (p[2] != 0 && p[2] < 8) p[2] = 8;
        if (p[2] > 90) p[2] = 90;
        if (p[0] < 0) p[0] = 0;
        if (p[0] > PLANE_W) p[0] = PLANE_W;
        if (p[1] < 0) p[1] = 0;
        if (p[1] > PLANE_H) p[1] = PLANE_H;
    }

    public void clampAll() {
        clampPlace(dist);
        clampPlace(eta);
        clampPlace(rem);
        clampPlace(next);
        clampPlace(adasLimit);
        clampPlace(adasCam);
        clampPlace(adasSec);
    }
}
