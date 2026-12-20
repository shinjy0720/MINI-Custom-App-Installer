package com.evo6.minihud.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * ADAS 과속카메라 DB(cameras.bin) 업데이트.
 *
 * 12/20: 예전에는 이 레포의 adas-db 릴리스에서 받았는데, 레포 분리 뒤 그 릴리스가 없어 버튼이 항상 실패했다.
 * 지금은 Wide View 최신 릴리스 payload(zip)의 carplay/cameras.bin 을 꺼내(payload SHA-256 검증) 헤드유닛 스위치 폴더로 넣는다.
 * Wide View 빌드가 전국 카메라 DB 를 함께 싣기 때문에 그쪽이 최신이다.
 */
public final class AdasDb {
    public static final String FILE = "cameras.bin";

    private AdasDb() {}

    /** Wide View 최신 릴리스 payload 에서 cameras.bin 바이트를 꺼낸다(zip SHA-256 검증). 인터넷 필요. */
    public static byte[] fetchLatest(Ota.Log log) throws IOException {
        Ota.Release r = Ota.fetchLatest(Ota.Source.WIDEVIEW, log);
        byte[] zip = Ota.download(r, log);
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                String n = e.getName();
                if (e.isDirectory() || !(n.equals(FILE) || n.endsWith("/" + FILE))) continue;
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[65536];
                for (int c; (c = z.read(buf)) > 0; ) b.write(buf, 0, c);
                if (log != null) log.line("과속카메라 DB: " + r.tag + " 의 " + FILE + " (" + String.format("%,d", b.size()) + " 바이트)");
                return b.toByteArray();
            }
        }
        throw new IOException(r.tag + " 설치 파일에 " + FILE + " 이 없습니다.");
    }

    /** 받아서 바로 헤드유닛에 적용(인터넷 + 차 연결 모두 필요). */
    public static void update(ShellExec hu, Ota.Log log) throws IOException {
        byte[] db = fetchLatest(log);
        new HudLayoutEngine(hu, log::line).pushCameraDb(db);
    }
}
