package com.evo6.minihud.core;

import java.io.IOException;
import java.util.List;

/**
 * 이 앱 자체의 업데이트 확인. GitHub 공개 릴리스(app-android-v2.0.P-N / app-pc-v2.0.P-N, 예전 v1.0.N)를 로그인 없이 읽는다.
 * 버전 비교는 태그 끝의 빌드 번호 N(안드로이드 versionCode, PC app.build)으로 한다.
 */
public final class AppUpdate {

    /** 새 버전 정보. */
    public static final class Info {
        public final Ota.Release release;
        public final Ota.Asset asset;
        public final int build;
        Info(Ota.Release r, Ota.Asset a, int b) { release = r; asset = a; build = b; }
        /** 화면 표시 버전: 태그 app-android-v2.0.3-41 → "2.0.3", 예전 태그 app-android-v1.0.35 → "1.0.35". */
        public String version() {
            String t = release.tag == null ? "" : release.tag;
            int v = t.lastIndexOf('v');
            String s = v >= 0 ? t.substring(v + 1) : t;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+\\.\\d+\\.\\d+)-\\d+").matcher(s);
            return m.matches() ? m.group(1) : s;
        }
    }

    /**
     * src 의 릴리스 중 빌드 번호가 가장 큰 정식 릴리스를 찾아, current 보다 크고 원하는 파일이 있으면 돌려준다(없으면 null).
     * fileSuffix: 받을 파일 이름의 끝(".apk" / ".zip"), fileContains: 이름에 들어 있어야 할 글자(없으면 null).
     */
    public static Info check(Ota.Source src, int current, String fileSuffix, String fileContains, Ota.Log log) throws IOException {
        List<Ota.Release> rs = Ota.listReleases(src, null);
        Info best = null;
        for (Ota.Release r : rs) {
            if (r.prerelease) continue;
            int b = buildOf(r.tag);
            if (b <= 0 || (best != null && b <= best.build)) continue;
            Ota.Asset pick = null;
            for (Ota.Asset a : r.assets) {
                String n = a.name.toLowerCase();
                if (n.endsWith(fileSuffix) && (fileContains == null || n.contains(fileContains))) pick = a;
            }
            if (pick != null) best = new Info(r, pick, b);
        }
        if (best == null || best.build <= current) return null;
        if (log != null) log.line("새 버전 있음: " + best.version() + " (지금 빌드 " + current + ")");
        return best;
    }

    /** 태그/버전 문자열의 마지막 숫자(app-android-v1.0.57 → 57). 없으면 -1. */
    public static int buildOf(String v) {
        if (v == null) return -1;
        int i = v.length();
        while (i > 0 && Character.isDigit(v.charAt(i - 1))) i--;
        if (i == v.length()) return -1;
        try { return Integer.parseInt(v.substring(i)); } catch (NumberFormatException e) { return -1; }
    }

    /** 받은 파일(GitHub digest 또는 SHA256SUMS 로 검증). 해시가 없으면 받지 않는다 — 실행 파일을 바꾸는 업데이트라서. */
    public static byte[] download(Info i, Ota.Log log) throws IOException {
        return Ota.downloadVerifiedStrict(i.release, i.asset, log);
    }

    private AppUpdate() {}
}
