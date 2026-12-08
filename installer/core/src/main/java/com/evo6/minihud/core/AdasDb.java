package com.evo6.minihud.core;

import java.io.IOException;
import java.util.List;

/**
 * ADAS 과속카메라 DB(cameras.bin) 자동 업데이트.
 *
 * adas-db 프리릴리스(adas-db-release.yml 이 data.go.kr 표준데이터로 빌드해 올림)의 cameras.bin 을
 * 받아(sha256 검증) 헤드유닛 스위치 폴더로 push 한다. 폰이 인터넷에 있을 때 받고, 차에 연결됐을 때 적용.
 */
public final class AdasDb {
    public static final String TAG = "adas-db";
    public static final String FILE = "cameras.bin";

    private AdasDb() {}

    /** adas-db 릴리스에서 cameras.bin 바이트를 받아 반환(sha256 검증). 인터넷 필요. */
    public static byte[] fetchLatest(Ota.Log log) throws IOException {
        List<Ota.Release> rels = Ota.listReleases(log);
        for (Ota.Release r : rels) {
            if (TAG.equals(r.tag)) {
                Ota.Asset a = r.asset(FILE);
                if (a == null) throw new IOException("adas-db 릴리스에 " + FILE + " 이 없습니다.");
                return Ota.downloadVerified(r, a, log);
            }
        }
        throw new IOException("adas-db 릴리스를 찾을 수 없습니다 — 'ADAS camera DB' 워크플로를 먼저 실행하세요.");
    }

    /** 받아서 바로 헤드유닛에 적용(인터넷 + 차 연결 모두 필요). */
    public static void update(ShellExec hu, Ota.Log log) throws IOException {
        byte[] db = fetchLatest(log);
        new HudLayoutEngine(hu, log::line).pushCameraDb(db);
    }
}
