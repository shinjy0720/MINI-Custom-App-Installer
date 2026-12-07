package com.evo6.minihud.core;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Android Auto(NBT-AAD) payload 받기 + 캐시. 안드로이드·PC 공용.
 *
 * 두 소스를 같은 폴더 모양으로 맞춘다(= 우리 AA payload 포맷):
 * <pre>
 *   androidauto/
 *     nbt-aad              ← 데몬 (헤드유닛 /opt/aa/nbt-aad)
 *     pf_aa                ← 방화벽 규칙 도구 (있으면)
 *     plugin/              ← iDrive 플러그인 5개 (헤드유닛 /opt/hmi/ID5/data/ro/Plugins/NbtAad/)
 *       libNbtAad.so  NbtAad.manifest  NbtAad.xml  NbtAad_ALL_Texts.zip  NbtAad_ALL_Images.zip
 *     VERSION.txt          ← 원본 태그
 * </pre>
 *  - AA_OFFICIAL (Sq00ky): 릴리스 자산 nbt-aad / Releases.zip / pf_aa 를 각각 받아 GitHub sha256 으로 검증 후 조립.
 *  - AA_OURS (우리 재포장): mini-aa-payload-*.zip 을 SHA256SUMS 로 검증 후 압축 해제.
 */
public final class AaPayload {

    /** 플러그인 필수 파일(공식 make_nbtpkg.py 의 PLUGIN_FILES 와 동일). */
    public static final String[] PLUGIN_FILES = {
            "libNbtAad.so", "NbtAad.manifest", "NbtAad.xml", "NbtAad_ALL_Texts.zip", "NbtAad_ALL_Images.zip"
    };

    private static final long MAX_FILE = 64L << 20;   // 공식 패키저와 같은 상한

    /**
     * 선택 릴리스의 androidauto/ 폴더를 돌려준다. cacheRoot/AA_<소스>_<태그>/ 에 받아 두고,
     * 이미 받아 둔(.done) 버전이면 다운로드를 건너뛴다.
     */
    public static File ensure(Ota.Release r, Ota.Source src, File cacheRoot, Ota.Log log) throws IOException {
        if (src.product != Ota.Product.AA) throw new IOException("Android Auto 소스가 아닙니다: " + src);
        File base = new File(cacheRoot, src.name() + "_" + safe(r.tag));
        File done = new File(base, ".done");
        File dir = new File(base, "androidauto");
        if (done.isFile() && dir.isDirectory()) {
            say(log, "캐시 사용: " + r.tag + " (다운로드 생략)");
            validate(dir, log);
            return dir;
        }
        deleteRec(base);
        if (!base.mkdirs() && !base.isDirectory()) throw new IOException("폴더를 만들 수 없습니다: " + base);
        say(log, "Android Auto 다운로드: " + r.tag + (src.isAaOfficial() ? " (공식)" : " (우리 재포장)"));
        if (src.isAaOfficial()) assembleOfficial(r, dir, log);
        else {
            byte[] zip = Ota.download(r, log);
            File tmp = new File(base, "_unzip");
            Ota.unzipTo(zip, tmp, log);
            File daemon = findFile(tmp, Ota.AA_DAEMON);
            if (daemon == null) throw new IOException("payload 에 nbt-aad 가 없습니다.");
            File root = daemon.getParentFile();
            if (!root.renameTo(dir)) throw new IOException("payload 정리 실패: " + root);
            deleteRec(tmp);
        }
        validate(dir, log);
        //noinspection ResultOfMethodCallIgnored
        done.createNewFile();
        say(log, "받기 완료 → " + dir.getAbsolutePath());
        return dir;
    }

    /** 공식 릴리스: nbt-aad + Releases.zip(+ pf_aa) 를 받아 androidauto/ 로 조립. */
    private static void assembleOfficial(Ota.Release r, File dir, Ota.Log log) throws IOException {
        Ota.Asset daemon = r.asset(Ota.AA_DAEMON), plugZip = r.asset(Ota.AA_PLUGIN_ZIP), pf = r.asset(Ota.AA_PF);
        if (daemon == null || plugZip == null) throw new IOException("공식 릴리스에 nbt-aad / Releases.zip 이 없습니다.");
        File plugin = new File(dir, "plugin");
        if (!plugin.mkdirs() && !plugin.isDirectory()) throw new IOException("폴더 생성 실패: " + plugin);

        write(new File(dir, Ota.AA_DAEMON), Ota.downloadAsset(daemon, log));
        if (pf != null) write(new File(dir, Ota.AA_PF), Ota.downloadAsset(pf, log));
        else say(log, "  (이 릴리스엔 pf_aa 가 없습니다 — 최신 nbt-aad 는 방화벽 규칙을 스스로 설치합니다)");

        byte[] zip = Ota.downloadAsset(plugZip, log);
        int n = extractPlugin(zip, plugin);
        say(log, "  Releases.zip → 플러그인 " + n + "개 파일");

        // 원작자 릴리스의 나머지 자산을 전부 extra/ 로 받는다(kombi-player 등 /opt/aa 보조 프로그램, 미래 파일 포함).
        File extra = new File(dir, "extra");
        int ex = 0;
        if (r.assets != null) for (Ota.Asset a : r.assets) {
            if (a.name == null || isExtraSkip(a.name)) continue;
            byte[] d = Ota.downloadAsset(a, log);
            if (!isElf(d)) continue;   // /opt/aa 프로그램(ELF)만 — nbtpkg·json·zip 등은 제외
            if (ex == 0 && !extra.mkdirs() && !extra.isDirectory()) throw new IOException("폴더 생성 실패: " + extra);
            write(new File(extra, a.name), d);
            ex++;
        }
        if (ex > 0) say(log, "  추가 프로그램 " + ex + "개(extra): " + listNames(extra));

        write(new File(dir, "VERSION.txt"), ((r.tag == null ? "" : r.tag) + "\n").getBytes("UTF-8"));
    }

    /** extra/ 로 담지 않을(= 특수처리·메타·다른 설치방식) 자산 이름인가. */
    private static boolean isExtraSkip(String name) {
        if (name.equals(Ota.AA_DAEMON) || name.equals(Ota.AA_PLUGIN_ZIP) || name.equals(Ota.AA_PF)) return true;
        String l = name.toLowerCase();
        return l.startsWith("sha256sums") || l.endsWith(".txt") || l.endsWith(".md") || l.endsWith(".sha256")
                || l.endsWith(".nbtpkg") || l.endsWith(".json") || l.endsWith(".zip");
    }

    /** 32비트 ARM 여부까지는 안 보고 ELF 매직만 — /opt/aa 프로그램만 추린다. */
    private static boolean isElf(byte[] d) {
        return d != null && d.length >= 4 && d[0] == 0x7f && d[1] == 'E' && d[2] == 'L' && d[3] == 'F';
    }

    private static String listNames(File dir) {
        File[] fs = dir.listFiles();
        if (fs == null) return "";
        StringBuilder b = new StringBuilder();
        for (File f : fs) { if (b.length() > 0) b.append(", "); b.append(f.getName()); }
        return b.toString();
    }

    /** androidauto/extra/ 의 추가 /opt/aa 프로그램 목록(없으면 빈 목록). */
    public static java.util.List<File> extraBins(File aaDir) {
        File extra = new File(aaDir, "extra");
        java.util.List<File> out = new java.util.ArrayList<>();
        File[] fs = extra.listFiles();
        if (fs != null) for (File f : fs) if (f.isFile()) out.add(f);
        return out;
    }

    /** Releases.zip 에서 PLUGIN_FILES 만 plugin/ 으로 꺼낸다(폴더 구조 무시, 그 외 파일·경로는 버림). */
    static int extractPlugin(byte[] zip, File plugin) throws IOException {
        java.util.Set<String> want = new java.util.HashSet<>(java.util.Arrays.asList(PLUGIN_FILES));
        int n = 0;
        try (ZipInputStream zin = new ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String nm = e.getName().replace('\\', '/');
                nm = nm.substring(nm.lastIndexOf('/') + 1);
                if (!want.contains(nm)) continue;
                File out = new File(plugin, nm);
                try (OutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[65536]; int c; long total = 0;
                    while ((c = zin.read(buf)) > 0) {
                        total += c;
                        if (total > MAX_FILE) throw new IOException(nm + " 이(가) 너무 큽니다.");
                        os.write(buf, 0, c);
                    }
                }
                n++;
            }
        }
        return n;
    }

    /** 설치에 필요한 파일이 다 있고, nbt-aad 가 32비트 ARM ELF 인지 확인. */
    public static void validate(File dir, Ota.Log log) throws IOException {
        File d = new File(dir, Ota.AA_DAEMON);
        if (!d.isFile()) throw new IOException("nbt-aad 가 없습니다.");
        byte[] h = new byte[20];
        try (java.io.InputStream in = new java.io.FileInputStream(d)) {
            if (in.read(h) != h.length) throw new IOException("nbt-aad 가 너무 작습니다.");
        }
        boolean elf = h[0] == 0x7f && h[1] == 'E' && h[2] == 'L' && h[3] == 'F';
        boolean arm32le = h[4] == 1 && h[5] == 1 && (h[18] & 0xff) == 40 && h[19] == 0;   // ELFCLASS32, LSB, EM_ARM
        if (!elf || !arm32le) throw new IOException("nbt-aad 가 헤드유닛용(32비트 ARM) 프로그램이 아닙니다.");
        File plugin = new File(dir, "plugin");
        for (String f : PLUGIN_FILES)
            if (!new File(plugin, f).isFile()) throw new IOException("플러그인 파일이 없습니다: " + f);
        say(log, "파일 확인 완료: nbt-aad + 플러그인 " + PLUGIN_FILES.length + "개"
                + (new File(dir, Ota.AA_PF).isFile() ? " + pf_aa" : ""));
    }

    /** 캐시에 받아 둔 버전인지. */
    public static boolean isCached(Ota.Release r, Ota.Source src, File cacheRoot) {
        File base = new File(cacheRoot, src.name() + "_" + safe(r.tag));
        return new File(base, ".done").isFile();
    }

    // ---------------------------------------------------------------- 유틸

    static String safe(String t) { return t == null ? "latest" : t.replaceAll("[^A-Za-z0-9._-]", "_"); }

    private static void write(File f, byte[] data) throws IOException {
        try (OutputStream os = new FileOutputStream(f)) { os.write(data); }
    }

    private static File findFile(File dir, String name) {
        File[] ch = dir.listFiles();
        if (ch == null) return null;
        for (File f : ch) if (f.isFile() && f.getName().equals(name)) return f;
        for (File f : ch) if (f.isDirectory()) { File r = findFile(f, name); if (r != null) return r; }
        return null;
    }

    static void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) { File[] ch = f.listFiles(); if (ch != null) for (File c : ch) deleteRec(c); }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static void say(Ota.Log log, String s) { if (log != null) log.line(s); }

    private AaPayload() {}
}
