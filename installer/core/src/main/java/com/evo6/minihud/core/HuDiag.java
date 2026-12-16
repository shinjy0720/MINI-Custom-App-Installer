package com.evo6.minihud.core;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 헤드유닛 진단 작업(차량 데이터 찾기, HMI 프로세스 수집)은 한 번에 하나만(2026-12-16 실차: 차량 데이터 찾기 도중 HMI 프로세스 수집을
 * 누르자 같은 SSH 연결에서 둘이 겹쳐 연결이 끊기고 둘 다 결과 없이 실패).
 */
public final class HuDiag {
    private static final AtomicReference<String> RUNNING = new AtomicReference<>();

    private HuDiag() {}

    public static void enter(String name) throws IOException {
        if (!RUNNING.compareAndSet(null, name))
            throw new IOException("'" + RUNNING.get() + "' 이(가) 아직 진행 중입니다. 끝난 뒤 다시 누르세요.");
    }

    public static void exit() {
        RUNNING.set(null);
    }
}
