package com.evo6.minihud.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * CarPlay HUD 설치 파일을 릴리스 대신 직접 고른 zip 으로(12/21 사용자: "설치파일을 직접 선택할 수 있게").
 * 형식은 릴리스 payload 와 같다(mini-hud-payload-V….zip: carplay/ 안에 carplay-advanced.sh + 플러그인). 예: BMW F 바디용 별도 빌드.
 * 고른 zip 은 앱 저장소에 복사해 두고(다음에 다시 열어도 유지), 풀어서 normalizePayload 로 확인한다.
 * 릴리스와 달리 SHA256SUMS 로 확인할 대상이 없으므로 파일의 SHA-256 을 로그에 남기기만 한다.
 */
public final class LocalPayload {
    private LocalPayload() {}

    /** 저장해 둔 zip 이름(화면 표시용). */
    public static final String SAVED_NAME = "local-cp-payload.zip";

    /** zip 을 풀어 carplay 폴더를 돌려준다. 같은 내용이면 지난번에 푼 것을 쓴다. 형식이 아니면 IOException. */
    public static File prepare(File zip, File cacheRoot, Ota.Log log) throws IOException {
        if (zip == null || !zip.isFile()) throw new IOException("직접 고른 설치 파일이 없습니다 — 다시 골라 주세요.");
        byte[] data = Files.readAllBytes(zip.toPath());
        String sha = Ota.sha256(data);
        File base = new File(cacheRoot, "LOCAL_" + sha.substring(0, 16));
        File done = new File(base, ".done");
        if (!done.isFile()) {
            deleteRec(base);
            Ota.unzipTo(data, base, log);
            //noinspection ResultOfMethodCallIgnored
            done.createNewFile();
        }
        if (log != null) log.line("· 직접 고른 설치 파일 사용 (SHA-256 " + sha.substring(0, 16) + "…, 릴리스 해시 확인 없음)");
        try {
            return Ota.normalizePayload(base, log);
        } catch (IOException e) {
            deleteRec(base);
            throw new IOException("CarPlay HUD 설치 파일이 아닙니다: " + e.getMessage());
        }
    }

    private static void deleteRec(File f) {
        File[] k = f.listFiles();
        if (k != null) for (File c : k) deleteRec(c);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
