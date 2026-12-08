package com.evo6.minihud.core;

import java.io.IOException;
import java.util.List;

/**
 * 한글 도로명 표(hangul.bin) 자동 업데이트.
 *
 * musthav 프리릴리스(hangul-db-release.yml 이 data.go.kr 도로명주소 CSV 로 빌드해 올림)의 hangul.bin 을
 * 받아(sha256 검증) 헤드유닛 스위치 폴더로 push 한다. 렌더러(hud_street)가 거기서 읽어 도로명을 폴리곤으로 그린다.
 * 폰이 인터넷에 있을 때 받고, 차에 연결됐을 때 적용.
 */
public final class HangulDb {
    public static final String TAG = "musthav";
    public static final String FILE = "hangul.bin";

    private HangulDb() {}

    /** musthav 릴리스에서 hangul.bin 바이트를 받아 반환(sha256 검증). 인터넷 필요. */
    public static byte[] fetchLatest(Ota.Log log) throws IOException {
        List<Ota.Release> rels = Ota.listReleases(log);
        for (Ota.Release r : rels) {
            if (TAG.equals(r.tag)) {
                Ota.Asset a = r.asset(FILE);
                if (a == null) throw new IOException("musthav 릴리스에 " + FILE + " 이 없습니다.");
                return Ota.downloadVerified(r, a, log);
            }
        }
        throw new IOException("musthav(한글 표) 릴리스를 찾을 수 없습니다 — 'musthav 한글 표' 워크플로를 먼저 실행하세요.");
    }

    /** 받아서 바로 헤드유닛에 적용(인터넷 + 차 연결 모두 필요). */
    public static void update(ShellExec hu, Ota.Log log) throws IOException {
        byte[] db = fetchLatest(log);
        new HudLayoutEngine(hu, log::line).pushHangulDb(db);
    }
}
