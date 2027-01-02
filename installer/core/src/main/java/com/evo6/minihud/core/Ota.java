package com.evo6.minihud.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * OTA: GitHub 최신 릴리스에서 설치 payload(zip)를 받아 SHA-256 검증 후 압축을 푼다.
 * 순수 Java(안드로이드·PC 공용). 토큰 불필요(공개 저장소의 릴리스 자산).
 *
 * 흐름: fetchLatest() → download() → unzipTo().
 */
public final class Ota {

    public static final String OWNER = "shinjy0720";
    public static final String REPO = "MINI_Custom_Installer";
    /** CarPlay HUD Wide View(교차로 뷰 칸에 한 장짜리 그림) 릴리스 저장소. payload 는 MINI용 커스텀과 같은 포맷. */
    public static final String WIDEVIEW_REPO = "MINI_CP_Wide_View";   // 2026-12-05 이름 변경(예전 MINI-CarplayHUD-AndroidAuto → GitHub 가 넘겨줌)
    /** AA HUD Wide View(Wide View 0.2 의 Android Auto 판) 릴리스 저장소. payload 는 nbt-aahud 와 같은 포맷(nbtaahud/). */
    public static final String AAWIDE_REPO = "MINI_AA_Wide_View";
    public static final String AAWIDE_TAG_PREFIX = "aawide-";
    /** EntryNav2 CarPlay HUD Wide View(2026-12-16): 별도 저장소, en2wv- 프리릴리스, en2hud 와 같은 payload. */
    public static final String EN2WV_REPO = "MINI_EN2_CP_Wide_View";
    /** 2026-12-27 (사용자): EntryNav2 Android Auto 릴리스(한글판 en2aa-, Android Auto HUD aahud-)는 이 레포로 옮김. */
    public static final String EN2AA_REPO = "MINI_EN2_Android_Auto";
    public static final String EN2AA_TAG_PREFIX = "en2aa-";
    /** 2026-12-27 (사용자): EntryNav2 Android Auto HUD 릴리스(aahud-)는 이 레포로 옮김. */
    public static final String EN2AAHUD_REPO = "MINI_EN2_AA_Wide_View";
    // iDrive 게이지(MINI GP 한글판) gauge- 릴리스: 2026-12-19 설치 앱 레포에서 분리
    public static final String IDRIVE_DECK_REPO = "MINI_iDrive_Custom_Apps";
    // 2027-01-02: BMW F바디(10.25인치)용 BMW APPS — 같은 gauge- 태그, 자산 BMW-iDrive-Apps-KO.zip
    public static final String BMW_APPS_REPO = "BMW_Custom_Apps";
    public static final String EN2WV_TAG_PREFIX = "en2wv-";
    /** 2026-12-16: 'MINI용 커스텀' 빌드가 별도 레포로 분리되고 예전 릴리스도 그리로 옮겨짐 → 그 레포에서만 읽는다. */
    public static final String CP_CUSTOM_REPO = "Carplay_Hud_Custom";
    public static final String AA_CUSTOM_REPO = "AA_HUD_CUSTOM";
    /** Android Auto(NBT-AAD) 'MINI용 커스텀' 재포장(aa-v*)도 2026-12-16 별도 레포로(예전 릴리스도 옮김). */
    public static final String AA_REPACK_REPO = "MINI_Android_auto";

    /** 릴리스 자산 1개: 파일명 + 다운로드 URL + GitHub 가 계산해 둔 sha256(없으면 null). */
    public static final class Asset {
        public final String name, url, sha256;
        Asset(String name, String url, String sha256) { this.name = name; this.url = url; this.sha256 = sha256; }
    }

    /** 릴리스 요약: 태그 + 이름 + payload zip URL + SHA256SUMS URL (+ 전체 자산 목록, 프리릴리스 여부). */
    public static final class Release {
        public final String tag, name, payloadUrl, sumsUrl;
        public final boolean prerelease;
        public final List<Asset> assets;
        /** 발행 시각(published_at, ISO 8601: 글자 순 = 시간 순). 목록을 새것부터 정렬하는 데만 씀. */
        String published;
        Release(String tag, String name, String payloadUrl, String sumsUrl) {
            this(tag, name, payloadUrl, sumsUrl, false, new ArrayList<>());
        }
        Release(String tag, String name, String payloadUrl, String sumsUrl, boolean prerelease, List<Asset> assets) {
            this.tag = tag; this.name = name; this.payloadUrl = payloadUrl; this.sumsUrl = sumsUrl;
            this.prerelease = prerelease; this.assets = assets;
        }
        /** 화면 표시용: 릴리스 이름이 있으면 그대로, 없으면 태그. 프리릴리스면 표시를 붙인다. */
        public String label() {
            String base = name != null && !name.isEmpty() ? name : (tag != null ? tag : "(이름 없음)");
            // 12/20 사용자: 이름에 버전이 들어 있으면 이름만(예전에는 'aawide-V1.0.10 · AA Wide View V1.0.10' 처럼 태그가 앞에 붙었다).
            // 이름에 버전이 없을 때만 태그를 앞에 붙여 어떤 빌드인지 알 수 있게 한다.
            if (tag != null && name != null && !name.isEmpty() && !name.toLowerCase().contains(tagVersion(tag).toLowerCase())) base = tag + " · " + name;
            return prerelease ? base + "  [프리릴리스]" : base;
        }
        /** 태그에서 버전 부분: 'aawide-V1.0.10' → '1.0.10', 'en2wv-V0.1.0-beta.11' → '0.1.0-beta.11', 'aa-1.0.0' → '1.0.0'. 숫자 버전이 없으면 태그 그대로. */
        static String tagVersion(String tag) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)+(?:[-+][0-9A-Za-z.-]+)?)$").matcher(tag);
            return m.find() ? m.group(1) : tag;
        }
        /** 이름이 정확히 같은 자산(없으면 null). */
        public Asset asset(String fileName) {
            for (Asset a : assets) if (a.name.equals(fileName)) return a;
            return null;
        }
    }

    public interface Log { void line(String s); }

    private static final int TIMEOUT = 20000;

    // ---------------------------------------------------------------- HTTP

    /** 연결을 여는 방법(안드로이드: 휴대폰이 인터넷 없는 OBD Wi-Fi 에 붙어 있으면 모바일 데이터로). null = 기본 경로. */
    public interface Opener { java.net.URLConnection open(URL u) throws IOException; }
    public static volatile Opener opener;

    /** 정한 경로(opener)로 연결을 연다. 승인 서버(AccessGate)도 같은 경로를 써야 OBD Wi-Fi 에 붙은 채로 요청이 나간다. */
    static HttpURLConnection connect(String url) throws IOException {
        Opener o = opener;
        return (HttpURLConnection) (o != null ? o.open(new URL(url)) : new URL(url).openConnection());
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = connect(url);
        c.setConnectTimeout(TIMEOUT);
        c.setReadTimeout(TIMEOUT);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "MINI-Carplay-HUD-AndroidAuto");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        return c;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return b.toByteArray();
    }

    /** 로그·화면 글에서 인터넷 주소(http/https)를 지운다(2026-12-19 사용자: 릴리스 받는 주소는 안 보이게). */
    public static String hideUrls(String s) {
        if (s == null || s.indexOf("://") < 0) return s;
        // 라이선스 고지(PolyForm 의 Required Notice, 원작자 Copyright 줄)의 주소는 고지의 일부라 그대로 둔다
        if (s.contains("Required Notice") || s.contains("Copyright") || s.contains("(c) ")) return s;
        return s.replaceAll("(?i)\\b(?:https?|ftp)://[^\\s)\\]\"'<>]+", "(주소 생략)");
    }

    /** GET 본문(문자열). 리다이렉트는 따라가되, 크로스호스트 리다이렉트는 수동 처리. */
    static byte[] get(String url, Log log) throws IOException {
        String u = url;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection c = open(u);
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("리다이렉트에 Location 없음");
                u = new URL(new URL(u), loc).toString();   // 상대 주소(/path)로 와도 따라감
                continue;
            }
            if (code != 200) {
                String err = "";
                try { if (c.getErrorStream() != null) err = new String(readAll(c.getErrorStream())); } catch (Exception ignored) {}
                String remain = c.getHeaderField("X-RateLimit-Remaining");
                c.disconnect();
                // GitHub 는 로그인 없이 인터넷 주소(IP)당 시간당 60번까지만 답한다. 넘으면 403/429 + 영어 JSON 이라 사용자가 알아보기 어려웠다
                if ((code == 403 || code == 429) && ("0".equals(remain) || err.toLowerCase().contains("rate limit")))
                    throw new IOException("GitHub 요청 한도(인터넷 주소당 시간당 60번)를 넘었습니다. 잠시(최대 1시간) 뒤 다시 해 보세요. "
                            + "와이파이를 바꾸거나 모바일 데이터로 하면 바로 될 수도 있어요.");
                throw new IOException("HTTP " + code + " " + hideUrls(err));   // 주소는 안 보임
            }
            try (InputStream in = c.getInputStream()) { return readAll(in); }
            finally { c.disconnect(); }
        }
        throw new IOException("리다이렉트가 너무 많습니다");
    }

    // ---------------------------------------------------------------- 소스(저장소)

    /** 우리 저장소에서 Android Auto payload 릴리스 태그 접두사(예: aa-v1.9.124). HUD 목록에서는 빠진다. */
    public static final String AA_TAG_PREFIX = "aa-";

    /** 공식 NBT-AAD(Android Auto) 릴리스 자산 이름. */
    public static final String AA_DAEMON = "nbt-aad", AA_PLUGIN_ZIP = "Releases.zip", AA_PF = "pf_aa";
    /** v1.9.131+ : 계기판/HUD 에 AA 지도를 그리는 보조 프로그램(선택 — 구버전엔 없음). /opt/aa/kombi-player */
    public static final String AA_KOMBI = "kombi-player";

    /** 어느 제품의 payload 인지. */
    public enum Product { HUD, AA, NBT, ENTRY, APP, GAUGE, CPHUD, AAHUD, NBTAAHUD, EN2HUD }

    /** EntryNav2 CarPlay HUD(cerary) 릴리스 태그 접두사(예: cphud-409bd08). HUD 목록에서는 빠진다. */
    public static final String CPHUD_TAG_PREFIX = "cphud-";

    /** EntryNav2 Android Auto HUD(미니 커스텀 브리지) 릴리스 태그 접두사(예: aahud-abc1234). HUD 목록에서는 빠진다. */
    public static final String AAHUD_TAG_PREFIX = "aahud-";
    /** 2026-12-27 (사용자): EntryNav2 Android Auto HUD 를 Wide View 기반으로 새로 — 릴리스 en2aawv-V<버전> (예전 aahud- 는 안 씀). */
    public static final String EN2AAWV_TAG_PREFIX = "en2aawv-";

    /** NBT EVO Android Auto HUD(nbt-aad 에 LD_PRELOAD 하는 자작 shim) 릴리스 태그 접두사(예: nbt-aahud-V0.2.0-abc1234). HUD 목록에서 빠진다. */
    public static final String NBTAAHUD_TAG_PREFIX = "nbt-aahud-";

    /** EntryNav2 HUD 고급설정(NBT 플러그인 hud.h 를 EntryNav2 용으로 빌드한 mini_hud) 릴리스 태그 접두사(예: en2hud-V0.1.0-abc1234). HUD 목록에서 빠진다. */
    public static final String EN2HUD_TAG_PREFIX = "en2hud-";

    /** 앱 자체 업데이트 릴리스 태그 접두사(예: app-android-v1.0.57). 설치 payload 목록에서는 빠진다. */
    public static final String APP_TAG_PREFIX = "app-";

    /** iDrive 게이지(ID6 Apps) 릴리스 태그 접두사(예: gauge-v1). HUD 목록에서는 빠진다. */
    public static final String GAUGE_TAG_PREFIX = "gauge-";

    /**
     * 릴리스 소스.
     *  - OURS / UPSTREAM / WIDEVIEW : CarPlay HUD (MINI용 커스텀 / bugfinderx 원본 / Wide View)
     *  - AA_OURS / AA_OFFICIAL: Android Auto (우리 재포장 / Sq00ky NBT-AAD 공식)
     *  - NBT_JJ               : NBT AA/CP — JayJay3071/nbt-android-auto (구형 NBT 용)
     *  - ENTRY_J43            : EntryNav2 — Jiraiya43/EntryNav2-Android-Auto (…-armhf.tar)
     *  - ENTRY_OURS           : EntryNav2 — 우리 한글판(MINI_EN2_Android_Auto 의 en2aa-, 같은 …-armhf.tar 형식)
     *  - APP_ANDROID / APP_PC : 이 앱 자체의 업데이트(APK / Windows zip) — 로그인 없이 공개 릴리스에서 받음
     */
    public enum Source {
        OURS(Product.HUD, OWNER, CP_CUSTOM_REPO, null, AA_TAG_PREFIX + "|" + APP_TAG_PREFIX + "|" + GAUGE_TAG_PREFIX + "|" + CPHUD_TAG_PREFIX + "|" + AAHUD_TAG_PREFIX + "|" + NBTAAHUD_TAG_PREFIX + "|" + EN2HUD_TAG_PREFIX, "mini-hud-payload"),
        UPSTREAM(Product.HUD, "bugfinderx", "Carplay-advanced-installer", "UpdateFileOnly", null, null),  // "Update File Only" 라인만
        // CarPlay HUD Wide View: 별도 저장소의 릴리스. 설치 경로(InstallEngine)와 payload 포맷은 MINI용 커스텀과 같다
        WIDEVIEW(Product.HUD, OWNER, WIDEVIEW_REPO, null, null, "mini-hud-payload"),
        AA_OURS(Product.AA, OWNER, AA_REPACK_REPO, AA_TAG_PREFIX, null, "mini-aa-payload"),
        AA_OFFICIAL(Product.AA, "Sq00ky", "Supra-iDrive6-Android-Auto", null, null, null),
        NBT_JJ(Product.NBT, "JayJay3071", "nbt-android-auto", null, null, null),
        ENTRY_J43(Product.ENTRY, "Jiraiya43", "EntryNav2-Android-Auto", null, null, null),
        // EntryNav2 Android Auto 한글판: 공식 아카이브에 iDrive 한국어 메뉴를 넣어 다시 묶은 en2aa- 릴리스(실행 파일 그대로). 없으면 ENTRY_J43
        ENTRY_OURS(Product.ENTRY, OWNER, EN2AA_REPO, EN2AA_TAG_PREFIX, null, null),
        APP_ANDROID(Product.APP, OWNER, REPO, "app-android-v", null, null),
        APP_PC(Product.APP, OWNER, REPO, "app-pc-v", null, null),
        // iDrive 게이지: MINI 한글 커스텀(MINI_iDrive_Custom_Apps 의 gauge- 릴리스) / 원작자(inotbarnacle 릴리스 직접)
        GAUGE_KO(Product.GAUGE, OWNER, IDRIVE_DECK_REPO, GAUGE_TAG_PREFIX, null, null),
        GAUGE_BMW(Product.GAUGE, OWNER, BMW_APPS_REPO, GAUGE_TAG_PREFIX, null, null),
        GAUGE_UP(Product.GAUGE, "inotbarnacle", "ID6_apps_prerelease", null, null, null),
        // EntryNav2 CarPlay HUD: 우리 저장소의 cphud- 프리릴리스(cerary 코어를 스텁 링크로 크로스컴파일해 재포장)
        // 12/20 (the user): EntryNav2 builds all live in MINI_EN2_CP_Wide_View (cphud- / aahud- / en2hud- / en2wv-); the old releases copied there
        CPHUD(Product.CPHUD, OWNER, EN2WV_REPO, CPHUD_TAG_PREFIX, null, "mini-cphud-payload"),
        // EntryNav2 Android Auto HUD: 우리 저장소의 aahud- 프리릴리스(자작 shim 브리지)
        AAHUD(Product.AAHUD, OWNER, EN2AAHUD_REPO, EN2AAWV_TAG_PREFIX, null, "mini-en2aawv-payload"),
        // NBT EVO Android Auto HUD: 우리 저장소의 nbt-aahud- 프리릴리스(nbt-aad 에 LD_PRELOAD 하는 자작 shim, 렌더러 동봉)
        NBTAAHUD(Product.NBTAAHUD, OWNER, AA_CUSTOM_REPO, NBTAAHUD_TAG_PREFIX, null, "mini-nbt-aahud-payload"),
        // NBT EVO Android Auto HUD — Wide View 판: 별도 저장소의 aawide- 프리릴리스. 설치 경로(NbtAaHudInstallEngine)·payload 포맷은 위와 같다
        NBTAAHUD_WIDE(Product.NBTAAHUD, OWNER, AAWIDE_REPO, AAWIDE_TAG_PREFIX, null, "mini-nbt-aahud-payload"),
        // EntryNav2 HUD 고급설정: 우리 저장소의 en2hud- 프리릴리스(mini_hud: NBT 플러그인 그리기 코드의 EntryNav2 빌드)
        EN2HUD(Product.EN2HUD, OWNER, EN2WV_REPO, EN2HUD_TAG_PREFIX, null, "mini-en2hud-payload"),
        // EntryNav2 CarPlay HUD — Wide View 판: 별도 저장소의 en2wv- 프리릴리스(설치 경로·payload 는 en2hud 와 같음)
        EN2HUD_WIDE(Product.EN2HUD, OWNER, EN2WV_REPO, EN2WV_TAG_PREFIX, null, "mini-en2hud-payload");
        public final Product product;
        public final String owner, repo, tagPrefix, excludePrefix, zipPrefix;   // excludePrefix: '|' 로 여러 개
        Source(Product p, String o, String r, String tp, String ex, String zp) {
            product = p; owner = o; repo = r; tagPrefix = tp; excludePrefix = ex; zipPrefix = zp;
        }
        /** 공식 NBT-AAD 처럼 zip payload 대신 개별 파일(nbt-aad + Releases.zip)로 올라오는 소스. */
        public boolean isAaOfficial() { return this == AA_OFFICIAL; }
    }

    // ---------------------------------------------------------------- 릴리스 조회

    /** 최신 릴리스(우리 저장소). */
    public static Release fetchLatest(Log log) throws IOException { return fetchLatest(Source.OURS, log); }

    /** 소스의 최신 릴리스. 프리릴리스가 아닌 것 중 최신, 없으면 맨 위. */
    public static Release fetchLatest(Source src, Log log) throws IOException {
        // 태그로 걸러야 하는 소스가 많아(우리 저장소에 HUD·AA 가 함께 있음) 항상 목록에서 고른다.
        List<Release> rs = listReleases(src, log);
        if (rs.isEmpty()) throw new IOException("설치 가능한 릴리스를 찾지 못했습니다.");
        for (Release r : rs) if (!r.prerelease) { if (log != null) log.line("최신 릴리스: " + r.tag); return r; }
        if (log != null) log.line("최신 릴리스(프리릴리스): " + rs.get(0).tag);
        return rs.get(0);
    }

    public static List<Release> listReleases(Log log) throws IOException { return listReleases(Source.OURS, log); }

    /** EntryNav2 Android Auto: 우리 한글판(en2aa-) 최신 1개, 없거나 못 읽으면 원작자 최신 정식. */
    public static List<Release> listEntryLatest(Log log) throws IOException {
        try {
            List<Release> ours = listLatestOnly(Source.ENTRY_OURS, log);
            if (!ours.isEmpty()) return ours;
        } catch (IOException e) {
            if (log != null) log.line("한글판 목록을 못 읽었습니다 — 원작자 릴리스를 씁니다: " + e.getMessage());
        }
        if (log != null) log.line("한글판이 없어 원작자 릴리스를 씁니다.");
        return listLatestOnly(Source.ENTRY_J43, log);
    }

    /**
     * 앱 화면의 릴리스 고르기용(2026-12-19 사용자: 항상 최신 릴리스 1개만): 정식(프리릴리스 아님) 중 최신, 없으면 맨 위 하나만.
     * 앱 자체 업데이트(AppUpdate)·카메라 DB(AdasDb)는 전체 목록이 필요해 listReleases 를 그대로 쓴다.
     */
    public static List<Release> listLatestOnly(Source src, Log log) throws IOException {
        List<Release> rs = listReleases(src, log);
        List<Release> one = new ArrayList<>();
        if (rs.isEmpty()) return one;
        Release pick = null;
        for (Release r : rs) if (!r.prerelease) { pick = r; break; }
        one.add(pick != null ? pick : rs.get(0));
        if (log != null) log.line("최신 릴리스만 씁니다: " + one.get(0).tag);
        return one;
    }

    /** 화면에서 고른 릴리스(목록·번호가 맞을 때), 아니면 그 소스의 최신 릴리스. 두 앱의 탭마다 같은 코드가 있던 것을 모음. */
    public static Release pickOrLatest(List<Release> rs, int idx, Source src, Log log) throws IOException {
        if (rs != null && idx >= 0 && idx < rs.size()) {
            Release r = rs.get(idx);
            if (log != null) log.line("· 선택한 릴리스: " + r.tag);
            return r;
        }
        if (log != null) log.line("· 선택된 릴리스가 없어 최신 릴리스를 받습니다.");
        return fetchLatest(src, log);
    }

    /**
     * 소스의 릴리스를 최신순으로 돌려준다. payload(.zip) 자산이 있는 릴리스만,
     * tagPrefix 가 있으면 그 접두사 태그만.
     */
    public static List<Release> listReleases(Source src, Log log) throws IOException {
        List<Release> out = new ArrayList<>();
        String api = "https://api.github.com/repos/" + src.owner + "/" + src.repo + "/releases?per_page=100";
        if (log != null) log.line("릴리스 목록 확인 중…");   // 주소는 로그에 안 남김(2026-12-19 사용자)
        // 한 번에 100개까지만 옴 → 우리 저장소처럼 릴리스가 많으면 다음 쪽도 읽음(2026-12-13: AA 'MINI용 커스텀'
        // aa-v* 가 2쪽으로 밀려 목록에서 사라졌던 것). 100개보다 적게 오면 마지막 쪽. 최대 10쪽.
        for (int page = 1; page <= 10; page++) {
            String json = new String(get(page == 1 ? api : api + "&page=" + page, log), "UTF-8");
            if (addReleases(json, src, out) < 100) break;
        }
        // 새것부터(발행 시각). GitHub 목록은 태그 글자 순이라 v0.2.0-beta.9 가 beta.16 보다 위에 와서, 2026-12-16 Wide View
        // beta.16 이 목록 9번째에 묻히고 맨 위(기본 선택)가 beta.9 였다. 시각이 없는 것은 원래 순서대로 맨 뒤.
        java.util.List<Release> sorted = new ArrayList<>(out);
        sorted.sort((a, b) -> {
            if (a.published == null || b.published == null) return a.published == null ? (b.published == null ? 0 : 1) : -1;
            return b.published.compareTo(a.published);
        });
        if (log != null) log.line("릴리스 " + sorted.size() + "개 발견.");
        return sorted;
    }

    /** 릴리스 목록 JSON 한 쪽을 out 에 더한다. 그 쪽에 있던 릴리스 수(거른 것 포함)를 돌려줌. */
    private static int addReleases(String json, Source src, List<Release> out) {
        // 배열을 릴리스별로 나눈다: 각 릴리스 객체에 "tag_name"이 한 번씩 나타나므로
        // 한 tag_name 위치부터 다음 tag_name 직전까지가 그 릴리스의 범위(자산 포함).
        String key = "\"tag_name\"";
        List<Integer> starts = new ArrayList<>();
        int i = 0;
        while ((i = json.indexOf(key, i)) >= 0) { starts.add(i); i += key.length(); }
        for (int k = 0; k < starts.size(); k++) {
            int from = starts.get(k);
            int to = (k + 1 < starts.size()) ? starts.get(k + 1) : json.length();
            String seg = json.substring(from, to);
            String tag = firstString(seg, "tag_name");
            if (src.tagPrefix != null && (tag == null || !tag.startsWith(src.tagPrefix))) continue;
            if (src.excludePrefix != null && tag != null && startsWithAny(tag, src.excludePrefix)) continue;
            Release r = parseRelease(seg, src);
            if (r != null) {
                r.published = firstString(seg, "published_at");
                out.add(r);
            }
        }
        return starts.size();
    }

    /**
     * JSON 조각(릴리스 1개 범위)에서 Release를 만든다. 설치에 쓸 자산이 없으면 null.
     *  - zip payload 소스: payload(.zip) 필수, SHA256SUMS.txt 선택. zipPrefix 가 있으면 그 이름의 zip 을 우선.
     *  - AA 공식: nbt-aad + Releases.zip 필수 (pf_aa 선택).
     */
    static Release parseRelease(String json, Source src) {
        String tag = firstString(json, "tag_name");
        String name = firstString(json, "name");  // 릴리스 이름(태그 뒤 첫 "name"); 자산 name 보다 앞
        boolean pre = firstBool(json, "prerelease");
        List<Asset> assets = parseAssets(json);
        if (src != null && (src.product == Product.NBT || src.product == Product.APP || src.product == Product.GAUGE)) {
            // 설치는 개발자 설치 프로그램이 한다 — 파일이 하나라도 있으면 목록에 올린다
            if (assets.isEmpty()) return null;
            String sums = null;
            for (Asset a : assets) if (isSums(a.name)) sums = a.url;
            return new Release(tag, name, null, sums, pre, assets);
        }
        if (src != null && src.product == Product.ENTRY) {
            // 설치 아카이브 entrynav2-android-auto-<버전>-armhf.tar (0.12.0-rc.6 까지는 entry-aad-<버전>-armhf.tar)
            Asset tar = null;
            for (Asset a : assets) if (a.name.endsWith("-armhf.tar")) tar = a;
            if (tar == null) return null;
            return new Release(tag, name, tar.url, null, pre, assets);
        }
        if (src != null && src.isAaOfficial()) {
            Asset d = null, z = null;
            for (Asset a : assets) { if (a.name.equals(AA_DAEMON)) d = a; else if (a.name.equals(AA_PLUGIN_ZIP)) z = a; }
            if (d == null || z == null) return null;
            return new Release(tag, name, z.url, null, pre, assets);
        }
        String payload = null, preferred = null, sums = null;
        for (Asset a : assets) {
            String lower = a.name.toLowerCase();
            if (lower.endsWith("sha256sums.txt")) sums = a.url;
            else if (lower.endsWith(".zip")) {
                payload = a.url;
                if (src != null && src.zipPrefix != null && a.name.startsWith(src.zipPrefix)) preferred = a.url;
            }
        }
        if (preferred != null) payload = preferred;
        else if (src != null && src.product == Product.AA) payload = null;   // 우리 AA 릴리스는 이름이 맞는 zip 만
        return payload == null ? null : new Release(tag, name, payload, sums, pre, assets);
    }

    /**
     * 릴리스 조각에서 자산 목록을 뽑는다. GitHub 자산 객체는 browser_download_url 이 마지막 필드이므로,
     * 앞 자산의 URL 뒤부터 이 URL 까지가 한 자산의 범위다. 그 안의 "digest":"sha256:…"를 해시로 쓴다.
     */
    static List<Asset> parseAssets(String json) {
        List<Asset> out = new ArrayList<>();
        String key = "\"browser_download_url\"";
        int prev = 0, i;
        while ((i = json.indexOf(key, prev)) >= 0) {
            List<String> v = findStrings(json.substring(i), "browser_download_url", true);
            if (v.isEmpty()) break;
            String url = v.get(0);
            String region = json.substring(prev, i);
            String digest = null;
            List<String> ds = allStrings(region, "digest");
            if (!ds.isEmpty()) {
                String d = ds.get(ds.size() - 1);
                if (d.startsWith("sha256:")) digest = d.substring(7).toLowerCase();
            }
            String fname = url.substring(url.lastIndexOf('/') + 1);
            try { fname = java.net.URLDecoder.decode(fname, "UTF-8"); } catch (Exception ignored) {}
            out.add(new Asset(fname, url, digest));
            prev = i + key.length();   // 다음 자산의 범위는 이 키 뒤부터(이 URL 값 자체엔 digest 가 없음)
        }
        return out;
    }

    static boolean startsWithAny(String s, String prefixes) {
        for (String p : prefixes.split("\\|")) if (!p.isEmpty() && s.startsWith(p)) return true;
        return false;
    }

    /** SHA256SUMS.txt / SHA256SUMS-apk.txt 같은 해시 목록 파일인지. */
    static boolean isSums(String name) {
        String n = name.toLowerCase();
        return n.startsWith("sha256sums") && n.endsWith(".txt");
    }

    /** "key": true/false 첫 값(없으면 false). */
    static boolean firstBool(String json, String key) {
        String needle = "\"" + key + "\"";
        int i = json.indexOf(needle);
        if (i < 0) return false;
        int j = i + needle.length();
        while (j < json.length() && (json.charAt(j) == ' ' || json.charAt(j) == ':' || json.charAt(j) == '\t')) j++;
        return json.startsWith("true", j);
    }

    /**
     * 자산 1개를 받아 검증: GitHub digest 가 있으면 그것으로, 없으면 릴리스의 SHA256SUMS.txt 에서 이름으로 찾아 대조.
     * 둘 다 없으면 경고만 하고 받는다.
     */
    public static byte[] downloadVerified(Release r, Asset a, Log log) throws IOException {
        if (a.sha256 != null || r.sumsUrl == null || isSums(a.name)) return downloadAsset(a, log);
        String sums = new String(get(r.sumsUrl, log), "UTF-8");
        String want = null;
        for (String line : sums.split("\\r?\\n")) {
            String[] p = line.trim().split("\\s+\\*?", 2);
            if (p.length == 2 && p[1].trim().equals(a.name) && p[0].matches("[0-9a-fA-F]{64}")) want = p[0].toLowerCase();
        }
        if (want == null) {
            if (log != null) log.line("  참고: SHA256SUMS.txt 에 " + a.name + " 항목이 없어 해시 검증 없이 받습니다.");
            return downloadAsset(a, log);
        }
        return downloadAsset(new Asset(a.name, a.url, want), log);
    }

    /**
     * downloadVerified 와 같지만 해시가 하나도 없으면 받지 않는다. 앱 자체 업데이트처럼 실행 파일을 바꾸는 곳에 쓴다
     * (예전에는 해시가 없어도 경고만 하고 그대로 설치했다).
     */
    public static byte[] downloadVerifiedStrict(Release r, Asset a, Log log) throws IOException {
        Asset withHash = a;
        if (a.sha256 == null && r.sumsUrl != null) {
            String want = hashFor(new String(get(r.sumsUrl, log), "UTF-8"), a.name);
            if (want != null && want.matches("[0-9a-fA-F]{64}")) withHash = new Asset(a.name, a.url, want.toLowerCase());
        }
        if (withHash.sha256 == null)
            throw new IOException(a.name + " 의 SHA-256(GitHub 해시 또는 SHA256SUMS)을 찾지 못해 받지 않습니다 — 손상·변조를 확인할 수 없습니다.");
        return downloadAsset(withHash, log);
    }

    /** 자산 1개를 받아 GitHub digest(있으면)로 검증한다. 없으면 경고만. */
    public static byte[] downloadAsset(Asset a, Log log) throws IOException {
        if (log != null) log.line("다운로드: " + a.name);
        byte[] data = get(a.url, log);
        String got = sha256(data);
        if (a.sha256 != null) {
            if (!a.sha256.equalsIgnoreCase(got))
                throw new IOException(a.name + " SHA-256 불일치! 기대 " + a.sha256.substring(0, 12) + "… 실제 "
                        + got.substring(0, 12) + "… — 손상/변조 가능성이 있어 중단합니다.");
            if (log != null) log.line("  " + a.name + " " + String.format("%,d", data.length) + " 바이트, SHA-256 검증 완료 (" + got.substring(0, 16) + "…)");
        } else if (log != null) {
            log.line("  경고: " + a.name + " 에 GitHub 해시가 없어 검증을 건너뜁니다 (" + got.substring(0, 16) + "…).");
        }
        return data;
    }

    // ---------------------------------------------------------------- 다운로드 + 검증

    /** payload zip을 받아 SHA-256으로 검증한 바이트를 돌려준다. sums가 없으면 검증은 건너뛴다(로그로 알림). */
    public static byte[] download(Release r, Log log) throws IOException {
        String expected = null;
        String fname = r.payloadUrl.substring(r.payloadUrl.lastIndexOf('/') + 1);
        if (r.sumsUrl != null) {
            String sums = new String(get(r.sumsUrl, log), "UTF-8");
            expected = hashFor(sums, fname);
            if (expected == null && log != null) log.line("참고: SHA256SUMS 에 " + fname + " 항목이 없습니다 — GitHub 해시로 확인합니다.");
        }
        // SHA256SUMS 가 없거나 항목이 없으면 GitHub 가 계산해 둔 자산 해시(digest)로 확인한다(예전에는 검증 없이 받았다)
        if (expected == null) {
            for (Asset a : r.assets) if (a.url.equals(r.payloadUrl) && a.sha256 != null) expected = a.sha256;
        }
        if (log != null) log.line("payload 다운로드 중…");
        byte[] zip = get(r.payloadUrl, log);
        String got = sha256(zip);
        if (expected != null) {
            if (!expected.equalsIgnoreCase(got))
                throw new IOException("SHA-256 불일치! 기대 " + expected.substring(0, 12) + "… 실제 " + got.substring(0, 12)
                        + "… — 손상/변조 가능성이 있어 설치를 중단합니다.");
            if (log != null) log.line("SHA-256 검증 완료: " + got.substring(0, 16) + "…");
        } else if (log != null) {
            log.line("경고: SHA256SUMS·GitHub 해시가 모두 없어 검증을 건너뜁니다 (" + got.substring(0, 16) + "…).");
        }
        return zip;
    }

    /** zip 안의 파일들을 destDir 아래로 푼다. zip-slip 방지. 푼 파일 수를 돌려준다. */
    public static int unzipTo(byte[] zip, java.io.File destDir, Log log) throws IOException {
        if (!destDir.exists() && !destDir.mkdirs()) throw new IOException("폴더를 만들 수 없습니다: " + destDir);
        String root = destDir.getCanonicalPath() + java.io.File.separator;
        int n = 0;
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                java.io.File out = new java.io.File(destDir, e.getName());
                if (!out.getCanonicalPath().startsWith(root)) throw new IOException("안전하지 않은 zip 경로: " + e.getName());
                if (e.isDirectory()) { out.mkdirs(); continue; }
                java.io.File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                try (java.io.OutputStream os = new java.io.FileOutputStream(out)) {
                    byte[] buf = new byte[65536];
                    int c;
                    while ((c = zin.read(buf)) > 0) os.write(buf, 0, c);
                }
                n++;
            }
        }
        if (log != null) log.line("압축 해제 완료: " + n + "개 파일 → " + destDir);
        return n;
    }

    /**
     * 압축 푼 폴더에서 설치에 쓸 carplay 폴더를 만든다(두 레이아웃 지원).
     *  - 우리 포맷: carplay/ 안에 carplay-advanced.sh + 플러그인 파일 평면
     *  - 업스트림(bugfinderx): <root>/carplay-advanced.sh + <root>/plugin/*
     * carplay-advanced.sh 와 librghook.so 를 찾아 한 폴더(_carplay)로 모아 돌려준다.
     */
    public static java.io.File normalizePayload(java.io.File base, Log log) throws IOException {
        java.io.File script = findFile(base, "carplay-advanced.sh");
        java.io.File anySo = findFile(base, "librghook.so");
        if (script == null) throw new IOException("payload 에 carplay-advanced.sh 가 없습니다.");
        if (anySo == null) throw new IOException("payload 에 플러그인 파일(librghook.so)이 없습니다.");
        java.io.File soDir = anySo.getParentFile();
        // 이미 한 폴더에 다 있으면(우리 carplay/ 포맷) 그대로 사용
        if (script.getParentFile().equals(soDir)) { if (log != null) log.line("payload 정규화: 그대로 사용"); return soDir; }
        // 아니면 _carplay 로 모은다
        java.io.File norm = new java.io.File(base, "_carplay");
        if (!norm.isDirectory() && !norm.mkdirs()) throw new IOException("임시 폴더 생성 실패");
        copyInto(script, norm);
        java.io.File[] soFiles = soDir.listFiles();
        if (soFiles != null) for (java.io.File f : soFiles) if (f.isFile()) copyInto(f, norm);
        // 라이선스도 있으면 가져온다
        for (String n : new String[]{"LICENSE", "NOTICE"}) {
            java.io.File L = findFile(base, n);
            if (L != null) copyInto(L, norm);
        }
        if (log != null) log.line("payload 정규화: " + (soFiles == null ? 0 : soFiles.length) + "개 파일 + 스크립트 → 설치 폴더");
        return norm;
    }

    private static java.io.File findFile(java.io.File dir, String name) {
        java.io.File[] ch = dir.listFiles();
        if (ch == null) return null;
        for (java.io.File f : ch) if (f.isFile() && f.getName().equals(name)) return f;
        for (java.io.File f : ch) if (f.isDirectory()) { java.io.File r = findFile(f, name); if (r != null) return r; }
        return null;
    }

    private static void copyInto(java.io.File src, java.io.File destDir) throws IOException {
        java.io.File dst = new java.io.File(destDir, src.getName());
        try (java.io.InputStream in = new java.io.FileInputStream(src);
             java.io.OutputStream os = new java.io.FileOutputStream(dst)) {
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
    }

    // ---------------------------------------------------------------- 유틸

    public static String sha256(byte[] d) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(d);
            StringBuilder sb = new StringBuilder(h.length * 2);
            for (byte b : h) sb.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
            return sb.toString();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    /** "<hash>  <filename>" 줄들에서 해당 파일의 해시를 찾는다. */
    static String hashFor(String sums, String filename) {
        for (String line : sums.split("\n")) {
            String s = line.trim();
            if (s.isEmpty()) continue;
            int sp = s.indexOf(' ');
            if (sp < 0) continue;
            String h = s.substring(0, sp).trim();
            String f = s.substring(sp).trim();
            while (f.startsWith("*") || f.startsWith(" ")) f = f.substring(1);
            if (f.equals(filename) || f.endsWith("/" + filename)) return h;
        }
        return null;  // 못 찾으면 검증 생략(위에서 경고)
    }

    // 간단한 JSON 문자열 값 추출(GitHub 릴리스 JSON 형식에 맞춤; 외부 라이브러리 불필요)
    static String firstString(String json, String key) {
        List<String> v = findStrings(json, key, true);
        return v.isEmpty() ? null : v.get(0);
    }
    static List<String> allStrings(String json, String key) { return findStrings(json, key, false); }

    private static List<String> findStrings(String json, String key, boolean first) {
        List<String> out = new ArrayList<>();
        String needle = "\"" + key + "\"";
        int i = 0;
        while ((i = json.indexOf(needle, i)) >= 0) {
            int j = i + needle.length();
            while (j < json.length() && (json.charAt(j) == ' ' || json.charAt(j) == ':' || json.charAt(j) == '\t')) j++;
            if (j < json.length() && json.charAt(j) == '"') {
                StringBuilder sb = new StringBuilder();
                j++;
                while (j < json.length()) {
                    char ch = json.charAt(j);
                    if (ch == '\\' && j + 1 < json.length()) {
                        char nx = json.charAt(j + 1);
                        switch (nx) { case 'n': sb.append('\n'); break; case 't': sb.append('\t'); break;
                            case 'r': sb.append('\r'); break; case '/': sb.append('/'); break;
                            case '"': sb.append('"'); break; case '\\': sb.append('\\'); break;
                            case 'u': if (j + 5 < json.length()) { sb.append((char) Integer.parseInt(json.substring(j + 2, j + 6), 16)); j += 4; } break;
                            default: sb.append(nx); }
                        j += 2; continue;
                    }
                    if (ch == '"') break;
                    sb.append(ch); j++;
                }
                out.add(sb.toString());
                if (first) return out;
            }
            i = j;
        }
        return out;
    }

    private Ota() {}
}
