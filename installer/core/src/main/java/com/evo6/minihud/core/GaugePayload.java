package com.evo6.minihud.core;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * iDrive 게이지(ID6 Apps, NBT Evo HMI 플러그인) 설치 payload.
 *
 * zip 레이아웃(원작 영문 / 우리 한글 공통):
 *   &lt;App&gt;/&lt;App&gt;.manifest, &lt;App&gt;/&lt;App&gt;.xml, &lt;App&gt;/lib&lt;App&gt;.so,
 *   &lt;App&gt;/&lt;App&gt;_ALL_Images.zip, &lt;App&gt;/&lt;app&gt;-collector-qnx(있을 수 있음) …
 *   최상위 LICENSE / README / SHA256SUMS.
 *
 * 각 App 폴더는 헤드유닛의 /var/opt/hmi/data/ID5/Plugins/&lt;App&gt;/ 로 그대로 들어간다.
 * manifest 의 &lt;file&gt;{pluginDir}/&lt;App&gt; 와 폴더 이름이 일치해야 하므로 폴더 이름은 보존한다.
 *
 * 한글 커스텀(4종)은 화면 XML·이미지를 MINI GP 스타일로 바꿨고 .so·작업 프로그램은 원본과 같다.
 * 최상위 _defaults/ 안의 파일은 ID5 폴더에 설정 파일이 없을 때만 써 주는 MINI 기본값이다.
 */
public final class GaugePayload {

    /** 헤드유닛 플러그인 루트. */
    public static final String ID5_ROOT = "/var/opt/hmi/data/ID5";
    public static final String PLUGINS = ID5_ROOT + "/Plugins";

    /** 릴리스(태그 gauge-…) 안의 두 자산 이름. */
    public static final String ASSET_UPSTREAM = "MINI-iDrive-ID6Apps-EN.zip";   // 원작자 릴리스 전체(영문, 무변경)
    public static final String ASSET_KO       = "MINI-iDrive-Gauges-KO.zip";    // MINI 한글 커스텀(게이지 4종 + 엠비언트 MINIAmbient, 바탕·칸 투명 — gauge-v14 부터 테마 하나)
    public static final String ASSET_BMW      = "BMW-iDrive-Apps-KO.zip";       // BMW F바디용 BMW APPS (BMW_Custom_Apps, 같은 패키지 짜임 — 테마 없음)

    /** 설치 가능한 앱 1개(폴더 이름 + 폴더 안 상대경로→내용). */
    /** iDrive 화면 테마(gauge-v0.9.17~): 패키지의 themes/<키>.mth. 설치 앱의 '설치할 테마 고르기'에 보이는 순서와 이름. */
    public static final String[][] THEMES = {{"gp", "GP"}, {"tailored", "테일러드"}, {"spring", "핑크 (봄)"}, {"summer", "아쿠아 (여름)"},
            {"autumn", "오렌지 (가을)"}, {"winter", "아이스 블루 (겨울)"}, {"coral", "코랄"}};

    public static final class App {
        public final String name;                 // 폴더 이름 = 플러그인 이름(예: BoostDeck)
        public final Map<String, byte[]> files;    // App 폴더 기준 상대경로 → 내용
        App(String name, Map<String, byte[]> files) { this.name = name; this.files = files; }
        public long bytes() { long n = 0; for (byte[] d : files.values()) n += d.length; return n; }
        /** manifest 안의 autoStart 여부(참고용). */
        public boolean hasManifest() { return files.containsKey(name + ".manifest"); }
    }

    public final String fileName;      // 받은 zip 이름
    public final String variant;       // "KO"(한글) / "EN"(영문) — 파일명에서 추정
    public final List<App> apps;       // 포함된 앱들(폴더 순)
    /** _defaults/ 의 파일 이름 → 내용(ID5 폴더에 없을 때만 설치). 없으면 빈 맵. */
    public final Map<String, byte[]> defaults;

    private GaugePayload(String fileName, String variant, List<App> apps) {
        this(fileName, variant, apps, new LinkedHashMap<>());
    }

    private GaugePayload(String fileName, String variant, List<App> apps, Map<String, byte[]> defaults) {
        this.fileName = fileName; this.variant = variant; this.apps = apps; this.defaults = defaults;
    }

    /** 기본값 파일 이름으로 허용하는 형식(예: BoostDeck.prefs, ShiftDeck.v2.prefs). */
    private static final Pattern DEFAULT_NAME = Pattern.compile("[A-Za-z0-9]+(\\.[A-Za-z0-9]+)*\\.(prefs|signals)");

    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._/+-]+");
    /** 폴더 이름(최상위 1depth)로 허용되는 플러그인 이름. */
    private static final Pattern APP_NAME = Pattern.compile("[A-Za-z0-9_+-]+");

    public static boolean isCached(Ota.Release r, File cacheRoot) {
        return new File(dir(r, cacheRoot), ".done").isFile();
    }

    private static File dir(Ota.Release r, File cacheRoot) { return new File(cacheRoot, "GAUGE_" + AaPayload.safe(r.tag)); }

    /** 릴리스에서 이름이 정확히 일치하는 zip 자산(없으면 null). */
    public static Ota.Asset pickByName(Ota.Release r, String assetName) {
        for (Ota.Asset a : r.assets) if (a.name.equals(assetName)) return a;
        return null;
    }

    /** 릴리스에서 게이지 zip 자산을 고른다(fallback: iDrive 가 든 zip). */
    public static Ota.Asset pickZip(Ota.Release r) {
        for (Ota.Asset a : r.assets) if (a.name.toLowerCase().contains("idrive") && a.name.toLowerCase().endsWith(".zip")) return a;
        for (Ota.Asset a : r.assets) if (a.name.toLowerCase().endsWith(".zip")) return a;
        return null;
    }

    /** 선택 릴리스의 특정 zip 자산을 받아(캐시) 읽고 검증한다. */
    public static GaugePayload ensure(Ota.Release r, Ota.Asset a, File cacheRoot, Ota.Log log) throws IOException {
        if (a == null) throw new IOException("이 릴리스에 게이지 설치 zip 이 없습니다.");
        File base = dir(r, cacheRoot);
        File zipFile = new File(base, a.name), done = new File(base, a.name + ".done");
        if (!done.isFile() || !zipFile.isFile()) {
            // 같은 릴리스의 다른 테마 zip 캐시는 남겨 두고 이 파일만 새로 받는다
            //noinspection ResultOfMethodCallIgnored
            zipFile.delete();
            if (!base.mkdirs() && !base.isDirectory()) throw new IOException("폴더를 만들 수 없습니다: " + base);
            say(log, "게이지 다운로드: " + r.tag + " / " + a.name);
            byte[] data = Ota.downloadVerified(r, a, log);
            Files.write(zipFile.toPath(), data);
            //noinspection ResultOfMethodCallIgnored
            done.createNewFile();
        } else {
            say(log, "캐시 사용: " + r.tag + " / " + a.name + " (다운로드 생략)");
        }
        return load(a.name, Files.readAllBytes(zipFile.toPath()), log);
    }

    /**
     * 원작자(inotbarnacle/ID6_apps_prerelease) 릴리스에서 직접 설치: 릴리스의 모든 .zip 자산을 받아
     * (Trio 수집기 제외) 앱 폴더를 전부 합친다. 각 zip 은 GitHub 해시로 검증하고 안의 파일은 load() 가
     * SHA256SUMS 로 검증한다. 결과는 영문(EN) 전체 세트.
     */
    public static GaugePayload ensureUpstream(Ota.Release r, File cacheRoot, Ota.Log log) throws IOException {
        File base = new File(cacheRoot, "GAUGEUP_" + AaPayload.safe(r.tag));
        List<App> all = new ArrayList<>();
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        int zips = 0;
        for (Ota.Asset a : r.assets) {
            String low = a.name.toLowerCase();
            if (!low.endsWith(".zip") || low.contains("trio-collector")) continue;
            File f = new File(base, a.name), done = new File(base, a.name + ".done");
            byte[] data;
            if (done.isFile() && f.isFile()) {
                data = Files.readAllBytes(f.toPath());
            } else {
                if (!base.mkdirs() && !base.isDirectory()) throw new IOException("폴더를 만들 수 없습니다: " + base);
                say(log, "원작 다운로드: " + a.name);
                data = Ota.downloadVerified(r, a, log);
                Files.write(f.toPath(), data);
                //noinspection ResultOfMethodCallIgnored
                done.createNewFile();
            }
            GaugePayload p;
            try { p = load(a.name, data, log); }
            catch (IOException e) { say(log, "  건너뜀(" + a.name + "): " + e.getMessage()); continue; }
            for (App app : p.apps) if (seen.add(app.name)) all.add(app);
            zips++;
        }
        if (all.isEmpty()) throw new IOException("원작 릴리스에서 설치 가능한 게이지 앱을 찾지 못했습니다.");
        StringBuilder names = new StringBuilder();
        for (App a : all) names.append(names.length() == 0 ? "" : ", ").append(a.name);
        say(log, "원작 패키지(" + r.tag + "): zip " + zips + "개 → 앱 " + all.size() + "개 [" + names + "]");
        return new GaugePayload(r.tag + " (원작 전체)", "EN", all);
    }

    /** zip 바이트를 읽어 앱별 파일을 모으고, SHA256SUMS 가 있으면 검증한다. */
    public static GaugePayload load(String fileName, byte[] zip, Ota.Log log) throws IOException {
        Map<String, Map<String, byte[]>> byApp = new LinkedHashMap<>();
        Map<String, byte[]> top = new LinkedHashMap<>();   // 최상위 파일(LICENSE/README/SHA256SUMS)
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            byte[] buf = new byte[65536];
            while ((e = zin.getNextEntry()) != null) {
                String name = e.getName().replace('\\', '/');
                while (name.startsWith("./")) name = name.substring(2);
                if (e.isDirectory()) continue;
                if (name.isEmpty() || name.contains("..") || name.startsWith("/") || !SAFE.matcher(name).matches())
                    throw new IOException("zip 안 경로가 이상합니다: " + name);
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                int c; while ((c = zin.read(buf)) > 0) bo.write(buf, 0, c);
                byte[] data = bo.toByteArray();
                int slash = name.indexOf('/');
                if (slash < 0) { top.put(name, data); continue; }
                String app = name.substring(0, slash), rel = name.substring(slash + 1);
                if (!APP_NAME.matcher(app).matches()) throw new IOException("앱 폴더 이름이 이상합니다: " + app);
                if (rel.isEmpty()) continue;
                byApp.computeIfAbsent(app, k -> new LinkedHashMap<>()).put(rel, data);
            }
        }
        // manifest 가 있는 폴더만 설치 가능한 앱으로 본다
        List<App> apps = new ArrayList<>();
        for (Map.Entry<String, Map<String, byte[]>> en : byApp.entrySet()) {
            String app = en.getKey();
            Map<String, byte[]> files = en.getValue();
            if (!files.containsKey(app + ".manifest")) continue;      // 플러그인 폴더가 아님
            if (!files.containsKey(app + ".xml")) throw new IOException(app + ": " + app + ".xml 이 없습니다.");
            if (!files.containsKey("lib" + app + ".so")) throw new IOException(app + ": lib" + app + ".so 가 없습니다.");
            // ELF(ARM) 간단 확인
            byte[] so = files.get("lib" + app + ".so");
            if (so.length < 20 || so[0] != 0x7f || so[1] != 'E' || so[2] != 'L' || so[3] != 'F')
                throw new IOException(app + ": lib" + app + ".so 가 ELF 가 아닙니다.");
            apps.add(new App(app, files));
        }
        if (apps.isEmpty()) throw new IOException("zip 에서 설치 가능한 게이지 앱(매니페스트 포함 폴더)을 찾지 못했습니다.");

        // SHA256SUMS 검증(있으면). 형식: "<hex>  <상대경로>" (경로는 ./App/파일 또는 App/파일)
        byte[] sums = top.get("SHA256SUMS");
        if (sums != null) {
            int checked = 0;
            for (String line : new String(sums, StandardCharsets.UTF_8).split("\\r?\\n")) {
                String t = line.trim();
                if (t.isEmpty()) continue;
                int sp = t.indexOf(' ');
                if (sp < 0) continue;
                String hex = t.substring(0, sp).trim();
                String path = t.substring(sp).trim();
                while (path.startsWith("*") || path.startsWith(" ")) path = path.substring(1);
                while (path.startsWith("./")) path = path.substring(2);
                if (!hex.matches("[0-9a-fA-F]{64}")) continue;
                byte[] d = resolve(byApp, top, path);
                if (d == null) continue;   // README 등 설치 외 파일은 건너뜀
                if (!sha256(d).equalsIgnoreCase(hex)) throw new IOException("패키지 손상(SHA-256 불일치): " + path);
                checked++;
            }
            say(log, "SHA256SUMS 검증 " + checked + "개 완료");
        }

        String variant = fileName.toUpperCase().contains("-KO") ? "KO"
                : fileName.toUpperCase().contains("-EN") ? "EN" : "?";
        StringBuilder names = new StringBuilder();
        for (App a : apps) names.append(names.length() == 0 ? "" : ", ").append(a.name);
        say(log, "게이지 패키지 읽음: " + apps.size() + "개 앱 [" + names + "]"
                + (variant.equals("?") ? "" : " · " + (variant.equals("KO") ? "한글" : "영문")));
        Map<String, byte[]> defaults = new LinkedHashMap<>();
        Map<String, byte[]> d = byApp.get("_defaults");
        if (d != null) for (Map.Entry<String, byte[]> en : d.entrySet())
            if (DEFAULT_NAME.matcher(en.getKey()).matches() && en.getValue().length <= 64) defaults.put(en.getKey(), en.getValue());
        if (!defaults.isEmpty()) say(log, "MINI 기본 설정 " + defaults.size() + "개 포함(차에 없을 때만 씀)");
        return new GaugePayload(fileName, variant, apps, defaults);
    }

    private static byte[] resolve(Map<String, Map<String, byte[]>> byApp, Map<String, byte[]> top, String path) {
        if (top.containsKey(path)) return top.get(path);
        int slash = path.indexOf('/');
        if (slash < 0) return null;
        Map<String, byte[]> f = byApp.get(path.substring(0, slash));
        return f == null ? null : f.get(path.substring(slash + 1));
    }

    /** 이름으로 앱 찾기(없으면 null). */
    public App app(String name) { for (App a : apps) if (a.name.equals(name)) return a; return null; }

    static byte[] digest(String alg, byte[] d) {
        try { return MessageDigest.getInstance(alg).digest(d); } catch (Exception e) { throw new RuntimeException(e); }
    }
    static String sha256(byte[] d) { return hex(digest("SHA-256", d)); }
    static String hex(byte[] h) {
        StringBuilder sb = new StringBuilder(h.length * 2);
        for (byte x : h) sb.append(Character.forDigit((x >> 4) & 0xf, 16)).append(Character.forDigit(x & 0xf, 16));
        return sb.toString();
    }
    private static void say(Ota.Log log, String s) { if (log != null) log.line(s); }
}
