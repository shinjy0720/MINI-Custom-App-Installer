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
        int files = -1;
        if (!done.isFile()) {
            deleteRec(base);
            try {
                files = Ota.unzipTo(data, base, log);
            } catch (IOException e) {
                String what = describe(data, base, -1);
                deleteRec(base);
                if (log != null) log.line("· 고른 파일: " + what);
                throw new IOException("설치 파일을 풀 수 없습니다(손상·덜 받음?): " + e.getMessage() + " [" + what + "]");
            }
            //noinspection ResultOfMethodCallIgnored
            done.createNewFile();
            dropCache(cacheRoot, base.getName());   // 12/21 정리: 예전에 고른 파일을 푼 폴더는 지움(고를 때마다 쌓이던 것)
        }
        if (log != null) log.line("· 직접 고른 설치 파일 사용 (SHA-256 " + sha.substring(0, 16) + "…, 릴리스 해시 확인 없음)");
        try {
            return Ota.normalizePayload(base, log);
        } catch (IOException e) {
            // 12/21: 무엇을 받았는지 같이 (크기, 앞 4바이트, 푼 파일 수와 이름 몇 개) — zip 이 아니거나 다른 파일을 고른 경우를 바로 알 수 있게
            String what = describe(data, base, files);
            deleteRec(base);
            if (log != null) log.line("· 고른 파일: " + what);
            throw new IOException("CarPlay HUD 설치 파일이 아닙니다: " + e.getMessage() + " [" + what + "]");
        }
    }

    /** 직접 고른 파일을 푼 폴더(cache/LOCAL_*)를 지운다. keep 이름은 남김(null: 모두). */
    public static void dropCache(File cacheRoot, String keep) {
        File[] k = cacheRoot == null ? null : cacheRoot.listFiles();
        if (k == null) return;
        for (File c : k)
            if (c.isDirectory() && c.getName().startsWith("LOCAL_") && !c.getName().equals(keep)) deleteRec(c);
    }

    private static String describe(byte[] d, File base, int files) {
        StringBuilder b = new StringBuilder();
        b.append(String.format("%,d 바이트", d.length));
        boolean zip = d.length >= 4 && d[0] == 'P' && d[1] == 'K';
        b.append(zip ? ", zip" : ", zip 아님");
        if (d.length >= 4) b.append(String.format(" (앞 4바이트 %02x %02x %02x %02x)", d[0] & 255, d[1] & 255, d[2] & 255, d[3] & 255));
        if (files >= 0) b.append(", 안에 파일 ").append(files).append("개");
        java.util.List<String> names = new java.util.ArrayList<>();
        list(base, base, names);
        if (!names.isEmpty()) b.append(": ").append(String.join(", ", names));
        return b.toString();
    }

    private static void list(File root, File f, java.util.List<String> out) {
        File[] k = f.listFiles();
        if (k == null) return;
        for (File c : k) {
            if (out.size() >= 6) return;
            if (c.getName().equals(".done")) continue;
            if (c.isDirectory()) list(root, c, out);
            else out.add(root.toPath().relativize(c.toPath()).toString());
        }
    }

    private static void deleteRec(File f) {
        File[] k = f.listFiles();
        if (k != null) for (File c : k) deleteRec(c);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
