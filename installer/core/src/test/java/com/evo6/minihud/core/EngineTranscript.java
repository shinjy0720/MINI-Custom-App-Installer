package com.evo6.minihud.core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;

/**
 * 엔진 회귀 시험(실차 없이): 가짜 헤드유닛 셸에 각 엔진의 공개 동작을 돌려, 보낸 명령·올린 바이트·로그·결과를
 * 한 줄씩 적는다. 리팩터링 전후 출력이 같아야 한다(의도한 변경만 달라야 함).
 * 실행: tools/qa/engine-transcript.sh (JSch jar 가 필요) → 결과를 engine-transcript.golden.txt 와 비교.
 */
public final class EngineTranscript {

    static final StringBuilder OUT = new StringBuilder();
    static void w(String s) { OUT.append(s).append('\n'); }

    /** 가짜 헤드유닛: 올린 파일을 기억했다가 cat 으로 다시 읽어 준다. */
    static final class Fake implements HuShell.Backend {
        final String unameS, unameN;
        final Map<String, byte[]> fs = new LinkedHashMap<>();
        int n;
        /** true = 지운 폴더의 스크립트는 실행되지 않는다(실제 헤드유닛처럼 'No such file or directory', 코드 1). */
        boolean strictScripts;
        /** true = 차에 cksum 이 있다(12/31 큰 파일 비교). 값은 리눅스 cksum 으로 미리 뽑아 둔 것만 안다 — 시험 대상 코드의 계산을 쓰지 않는다. */
        boolean cksum;
        /** true = 차에 cksum 은 없고, 올라간 테마 도구가 --sum 으로 같은 값을 낸다(게이지 0.9.21~). */
        boolean toolSum;
        static final Map<String, String> KNOWN = new HashMap<>();   // 내용의 sha256 → cksum 출력
        Fake(String unameS, String unameN) { this.unameS = unameS; this.unameN = unameN; }
        public boolean alive() { return true; }
        public void close() {}
        public HuShell.Result run(String cmd, byte[] stdin, HuShell.Progress prog, long expectOut, long idle) {
            n++;
            String shown = cmd.replaceAll("echo \\d{6,}", "echo <시각>");     // 매번 바뀌는 값은 가린다
            boolean volatileIn = cmd.contains(".installed-by");                // 설치 표시 파일엔 날짜가 들어감
            w(String.format("  $%02d [t=%d e=%d%s] %s", n, idle, expectOut,
                    stdin == null ? "" : " in=" + stdin.length + (volatileIn ? "" : ":" + sha(stdin).substring(0, 10)), shown));
            if (cksum && cmd.contains("echo abc | cksum")) return ok("1112837078 4\n");
            if (cksum && cmd.contains("cksum ")) {
                byte[] d = find(cmd);
                return ok(d == null ? "" : KNOWN.getOrDefault(sha(d), "0 " + d.length) + " f\n");
            }
            if (toolSum && cmd.contains(" --sum ")) {
                if (cmd.contains(".sumtest")) return ok(fs.keySet().stream().anyMatch(k -> k.endsWith("/mini-theme-qnx")) ? "1112837078 4\n" : "");
                java.util.regex.Matcher sm = java.util.regex.Pattern.compile(" --sum '([^']+)'").matcher(cmd);   // 도구 경로가 아니라 잰 파일
                byte[] d = sm.find() ? fs.get(sm.group(1)) : null;
                return ok(d == null ? "" : KNOWN.getOrDefault(sha(d), "0 " + d.length) + "\n");
            }
            if (cksum || toolSum) {                                   // 임시 이름으로 올린 파일을 제자리로(mv)
                java.util.regex.Matcher mv = java.util.regex.Pattern.compile("mv '([^']+)' '([^']+)'").matcher(cmd);
                if (mv.find() && fs.containsKey(mv.group(1))) fs.put(mv.group(2), fs.remove(mv.group(1)));
            }
            if (stdin != null && cmd.contains("cat > ")) {
                fs.put(strip(cmd.substring(cmd.lastIndexOf("cat > ") + 6)), stdin);
                return ok("");
            }
            if (strictScripts) {
                java.util.regex.Matcher rm = java.util.regex.Pattern.compile("rm -rf (/[^ ;'\"]+)").matcher(cmd);
                while (rm.find()) { String d = rm.group(1); fs.keySet().removeIf(p -> p.equals(d) || p.startsWith(d + "/")); }
                java.util.regex.Matcher sh = java.util.regex.Pattern.compile("/bin/k?sh (/[^ ;'\"]+\\.sh)").matcher(cmd);
                if (sh.find() && !fs.containsKey(sh.group(1)))
                    return new HuShell.Result(1, ("/bin/ksh: " + sh.group(1) + ": No such file or directory\n").getBytes(StandardCharsets.UTF_8), "");
            }
            StringBuilder echo = new StringBuilder();
            java.util.regex.Matcher em = java.util.regex.Pattern.compile("echo ([@A-Z_][A-Za-z0-9_@:-]*)").matcher(cmd);
            while (em.find()) echo.append(em.group(1)).append('\n');
            if (cmd.equals("uname -n")) return ok(unameN + "\n");
            if (cmd.startsWith("uname -s; uname -n; uname -r")) return ok(unameS + "\n" + unameN + "\n6.5.0\n");
            if (cmd.startsWith("uname -s; uname -n")) return ok(unameS + "\n" + unameN + "\n" + (cmd.contains("/etc/version") ? "24-03-540\n" : "") + echo);
            if (cmd.startsWith("uname -s;")) return ok(unameS + "\n" + (cmd.contains("/etc/version") ? "24-03-540\n" : "") + echo);
            if (cmd.contains("uname")) return ok(unameS + " " + unameN + "\n");
            if (cmd.contains("ls -l ")) {
                byte[] d = find(cmd);
                if (d != null) return ok("-rw-r--r--  1 root root " + d.length + " Dec 08 12:00 f\n");
            }
            if (cmd.contains("md5sum")) {
                byte[] d = find(cmd);
                return ok((d == null ? "0" : md5(d)) + "  x\n");
            }
            if (cmd.contains("cat ") && !cmd.contains("cat >")) {
                byte[] d = find(cmd);
                if (d != null) return new HuShell.Result(0, d, "");
            }
            if (cmd.contains("plclean.sh scan")) return ok("  있음: iDrive 앱 (이 설치 앱): MINIApps\nPL_CLEAN_LEFT 1\n");
            if (cmd.contains("plclean.sh clean")) return ok("지운 뒤:\nPL_CLEAN_OK\n");
            if (cmd.contains("cpclean.sh scan")) return ok("  있음: 백업 폴더 (/var/opt/carplay-advanced-backups)\nCP_CLEAN_LEFT 1\n");
            if (cmd.contains("cpclean.sh clean")) return ok("지운 뒤:\nCP_CLEAN_OK\n");
            if (cmd.contains("clean.sh scan")) return ok("  있음: Android Auto 설정 (/var/opt/aa)\nAA_CLEAN_LEFT 1\n");
            if (cmd.contains("clean.sh clean")) return ok("지운 뒤:\nAA_CLEAN_OK\n");
            if (cmd.contains("aa.sh") || cmd.contains("install.sh")) return ok("step 1\nAA_OK\n");
            if (cmd.startsWith("test -e ") || cmd.contains(" test -e ")) return new HuShell.Result(1, new byte[0], "");
            // 명령 안의 "echo 표시어"(OKWRITE, @hmi, DONE 등)는 그대로 돌려준다 — 조건이 모두 참인 헤드유닛으로 본다
            return ok(echo.toString());
        }
        byte[] find(String cmd) {
            String best = null;
            for (String p : fs.keySet()) if (cmd.contains(p) && (best == null || p.length() > best.length())) best = p;
            return best == null ? null : fs.get(best);
        }
        static String strip(String s) {
            s = s.trim();
            while (!s.isEmpty() && "'\\\"".indexOf(s.charAt(0)) >= 0) s = s.substring(1);
            while (!s.isEmpty() && "'\\\"".indexOf(s.charAt(s.length() - 1)) >= 0) s = s.substring(0, s.length() - 1);
            int sp = s.indexOf(' ');
            return sp > 0 ? s.substring(0, sp).replaceAll("['\\\\\"]+$", "") : s;
        }
        static HuShell.Result ok(String out) { return new HuShell.Result(0, out.getBytes(StandardCharsets.UTF_8), ""); }
    }

    interface Act { Object run() throws Exception; }

    static void step(String name, Act a) {
        w("- " + name);
        try {
            Object r = a.run();
            String s = r instanceof byte[] ? "bytes:" + ((byte[]) r).length : String.valueOf(r);
            if (r != null && r.getClass().getName().contains("$")) s = describe(r);
            w("  => " + s.replace("\n", " | "));
        } catch (Exception e) {
            w("  !! " + e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()).replace("\n", " | "));
        }
    }

    static String describe(Object o) {
        StringBuilder b = new StringBuilder(o.getClass().getSimpleName()).append('{');
        for (java.lang.reflect.Field f : o.getClass().getFields()) {
            try {
                Object v = f.get(o);
                b.append(f.getName()).append('=').append(v instanceof int[] ? Arrays.toString((int[]) v) : String.valueOf(v)).append(' ');
            } catch (Exception ignored) {}
        }
        return b.append('}').toString();
    }

    static HuShell shell(Fake f) { return new HuShell(f, "10.0.0.1"); }
    static Ota.Log ologger() { return s -> w("  · " + s); }

    static byte[] elf() {
        byte[] b = new byte[64];
        b[0] = 0x7f; b[1] = 'E'; b[2] = 'L'; b[3] = 'F'; b[4] = 1; b[5] = 1; b[6] = 1; b[18] = 40;
        return b;
    }
    static void put(File f, byte[] d) throws IOException { f.getParentFile().mkdirs(); Files.write(f.toPath(), d); }
    static void put(File f, String s) throws IOException { put(f, s.getBytes(StandardCharsets.UTF_8)); }

    public static void main(String[] args) throws Exception {
        File tmp = Files.createTempDirectory("engtx").toFile();

        // ---------------------------------------------------------------- CarPlay HUD
        File cp = new File(tmp, "carplay");
        put(new File(cp, "carplay-advanced.sh"), "#!/bin/sh\necho hi\n");
        for (String f : InstallEngine.FILES_HUD) put(new File(cp, f), "data-" + f);
        put(new File(cp, "cameras.bin"), "ACDBxxxx");
        put(new File(cp, "carplaymenu-defaults"), "# c\nhud_canvas 1\nhud_divider 10 60 200 2\nbad-name 3\nhud_only\nhud_adas 0\nhud_adas_cam_bar 0\n");
        for (String node : new String[]{"hu-jacinto", "hu-omap"}) {
            w("== InstallEngine " + node);
            Fake f = new Fake("QNX", node);
            InstallEngine e = new InstallEngine(shell(f), cp, s -> w("  · " + s));
            step("install", e::install);
            step("status", e::status);
            step("enableDebugLog", e::enableDebugLog);
            step("fetchLog", () -> e.fetchLog("카플레이"));
            step("disableDebugLog", e::disableDebugLog);
            step("uninstall", e::uninstall);
            step("reboot", e::reboot);
        }
        for (String node : new String[]{"hu-jacinto"}) {
            w("== CpCleanEngine " + node);
            Fake f = new Fake("QNX", node);
            CpCleanEngine e = new CpCleanEngine(shell(f), cp, s -> w("  · " + s));
            step("scan", () -> e.scan().left);
            step("clean", () -> e.clean().left);
        }
        for (String node : new String[]{"hu-jacinto"}) {
            w("== PlCleanEngine " + node);
            Fake f = new Fake("QNX", node);
            PlCleanEngine e = new PlCleanEngine(shell(f), s -> w("  · " + s));
            step("scan", () -> e.scan().left);
            step("clean", () -> e.clean().left);
        }
        w("== InstallEngine wrong node");
        step("install", () -> new InstallEngine(shell(new Fake("QNX", "nbt")), cp, s -> w("  · " + s)).install());

        // ---------------------------------------------------------------- Android Auto (NBT-AAD)
        File aa = new File(tmp, "androidauto");
        put(new File(aa, Ota.AA_DAEMON), elf());
        for (String f : AaPayload.PLUGIN_FILES) put(new File(aa, "plugin/" + f), "p-" + f);
        put(new File(aa, Ota.AA_PF), elf());
        put(new File(aa, "VERSION.txt"), "v1.9.130\n");
        put(new File(aa, AaPayload.class.getField("PLUGIN_FILES") != null ? Ota.AA_KOMBI : "x"), elf());
        for (String node : new String[]{"hu-jacinto", "hu-omap"}) {
            w("== AaInstallEngine " + node);
            Fake f = new Fake("QNX", node);
            AaInstallEngine e = new AaInstallEngine(shell(f), aa, s -> w("  · " + s));
            step("install", e::install);
            step("status", e::status);
            step("uninstall", e::uninstall);
            step("reboot", e::reboot);
        }
        for (String node : new String[]{"hu-jacinto", "hu-omap"}) {
            w("== AaCleanEngine " + node);
            Fake f = new Fake("QNX", node);
            File rs = new File(tmp, "restore.sh"); put(rs, "#!/bin/sh\n");
            AaCleanEngine e = new AaCleanEngine(shell(f), rs, s -> w("  · " + s));
            step("scan", () -> e.scan().left);
            step("clean", () -> e.clean().left);
        }

        // ---------------------------------------------------------------- NBT EVO AA HUD
        File nh = new File(tmp, "nbtaahud");
        put(new File(nh, "libaahud.so"), elf());
        put(new File(nh, "install.sh"), "#!/bin/ksh\n");
        put(new File(nh, "README.md"), "r");
        put(new File(nh, "VERSION.txt"), "V0.2.0\n");
        put(new File(nh, "NOTICE.txt"), "n");
        put(new File(nh, "AaHudMenu/AaHudMenu.manifest"), "<plugin/>");
        put(new File(nh, "AaHudMenu/AaHudMenu.xml"), "<pluginApps/>");
        put(new File(nh, "AaHudMenu/AaHudMenu_ALL_Texts.zip"), "PK");
        put(new File(nh, "AaHudMenu/libAaHudMenu.so"), elf());
        for (String node : new String[]{"hu-jacinto"}) {
            w("== NbtAaHudInstallEngine " + node);
            Fake f = new Fake("QNX", node);
            NbtAaHudInstallEngine e = new NbtAaHudInstallEngine(shell(f), nh, s -> w("  · " + s));
            step("validate", () -> { NbtAaHudInstallEngine.validate(nh); return "ok"; });
            step("install", e::install);
            step("status", e::status);
            step("uninstall", e::uninstall);
            step("reboot", e::reboot);
        }
        // 홈 화면 타일(aatile)이 든 설치 파일: 타일 단계가 업로드 폴더를 지운 뒤에도 install.sh 가 실행돼야 한다(실차 12/23 제거 코드 1)
        put(new File(nh, "aatile/aa-tile.sh"), "#!/bin/sh\n");
        put(new File(nh, "aatile/aa-menu-look/restore.sh"), "#!/bin/sh\n");
        for (String node : new String[]{"hu-jacinto", "hu-omap"}) {
            w("== NbtAaHudInstallEngine +aatile " + node);
            Fake f = new Fake("QNX", node);
            f.strictScripts = true;
            NbtAaHudInstallEngine e = new NbtAaHudInstallEngine(shell(f), nh, s -> w("  · " + s));
            step("install", e::install);
            step("uninstall", e::uninstall);
            step("collectLogs", () -> e.collectLogs().replaceAll("수집 시각[^\n]*", "수집 시각 <시각>"));
        }

        // ---------------------------------------------------------------- Gauge
        java.io.ByteArrayOutputStream zb = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(zb)) {
            for (String app : new String[]{"BoostGauge", "WarmUp"}) {
                for (String[] fe : new String[][]{{app + ".manifest", "m"}, {app + ".xml", "<x/>"}, {"lib" + app + ".so", null}, {"bin/collector", null}}) {
                    z.putNextEntry(new java.util.zip.ZipEntry(app + "/" + fe[0]));
                    z.write(fe[1] == null ? elf() : fe[1].getBytes(StandardCharsets.UTF_8));
                    z.closeEntry();
                }
            }
            z.putNextEntry(new java.util.zip.ZipEntry("LICENSE")); z.write("L".getBytes()); z.closeEntry();
        }
        for (String node : new String[]{"hu-jacinto", "hu-omap"}) {
            w("== GaugeInstallEngine " + node);
            Fake f = new Fake("QNX", node);
            GaugeInstallEngine e = new GaugeInstallEngine(shell(f), s -> w("  · " + s));
            step("load+install", () -> e.install(GaugePayload.load("g.zip", zb.toByteArray(), ologger()), null));
            step("install only WarmUp", () -> e.install(GaugePayload.load("g.zip", zb.toByteArray(), ologger()), Arrays.asList("WarmUp")));
            step("restartHmi", e::restartHmi);
            step("diagnose", e::diagnose);
            step("status", e::status);
            step("uninstall", () -> e.uninstall(null));
        }
        w("== GaugeInstallEngine linux");
        step("install", () -> new GaugeInstallEngine(shell(new Fake("Linux", "entry")), s -> w("  · " + s))
                .install(GaugePayload.load("g.zip", zb.toByteArray(), ologger()), null));

        // ---- 12/31: 큰 파일은 차의 cksum 으로 비교, iDrive 화면 테마는 고른 것만
        w("== GaugeInstallEngine themes");
        step("cksum of 123456789 / empty / abc", () -> GaugeInstallEngine.posixCksum("123456789".getBytes()) + " " + GaugeInstallEngine.posixCksum(new byte[0])
                + " " + GaugeInstallEngine.posixCksum("abc\n".getBytes()) + " (리눅스 cksum: 930766865 4294967295 1112837078)");
        byte[] big = new byte[300000];
        for (int i = 0; i < big.length; i++) big[i] = (byte) ((i * 7 + 3) % 251);
        Fake.KNOWN.put(sha(big), "1282350445 300000");
        java.io.ByteArrayOutputStream tb = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(tb)) {
            for (String[] fe : new String[][]{{"MINIApps.manifest", "m"}, {"MINIApps.xml", "<x/>"}, {"libMINIApps.so", null}, {"themes/themes.txt", "gp\tGP\n"}}) {
                z.putNextEntry(new java.util.zip.ZipEntry("MINIApps/" + fe[0])); z.write(fe[1] == null ? elf() : fe[1].getBytes(StandardCharsets.UTF_8)); z.closeEntry();
            }
            for (String k : new String[]{"gp", "spring"}) { z.putNextEntry(new java.util.zip.ZipEntry("MINIApps/themes/" + k + ".mth")); z.write(big); z.closeEntry(); }
            // 0.9.18~: 테마의 둘째 파일(아이콘) — 같은 테마로 같이 고르거나 같이 빠진다
            for (String k : new String[]{"gp", "spring"}) { z.putNextEntry(new java.util.zip.ZipEntry("MINIApps/themes/" + k + ".icons.mth")); z.write(("icons of " + k).getBytes()); z.closeEntry(); }
        }
        {
            Fake f = new Fake("QNX", "hu-omap"); f.cksum = true;
            GaugeInstallEngine e = new GaugeInstallEngine(shell(f), s -> w("  · " + s));
            step("install, theme gp only", () -> e.install(GaugePayload.load("t.zip", tb.toByteArray(), ologger()), null, new HashSet<>(Arrays.asList("gp"))));
            step("themes on the car", () -> String.join(" ", new TreeSet<>(f.fs.keySet()).stream().filter(k -> k.contains("/themes/")).toArray(String[]::new)));
            step("install again, gp and spring: gp is not sent again", () -> e.install(GaugePayload.load("t.zip", tb.toByteArray(), ologger()), null, new HashSet<>(Arrays.asList("gp", "spring"))));
            step("install, no theme chosen", () -> e.install(GaugePayload.load("t.zip", tb.toByteArray(), ologger()), null, new HashSet<String>()));
            Fake.KNOWN.put(sha(big), "7 300000");                       // 차에서 다른 값이 나오면: 올린 파일을 믿지 않는다
            Fake g = new Fake("QNX", "hu-omap"); g.cksum = true;
            step("a wrong checksum on the car", () -> new GaugeInstallEngine(shell(g), s -> w("  · " + s)).install(GaugePayload.load("t.zip", tb.toByteArray(), ologger()), null, null));
            step("no cksum on the car: the old way, all themes", () -> new GaugeInstallEngine(shell(new Fake("QNX", "hu-omap")), s -> w("  · " + s)).install(GaugePayload.load("t.zip", tb.toByteArray(), ologger()), null, null));
            // 12/31 16:40: cksum 이 없는 차(ID4 → ID6) — 패키지의 테마 도구(--sum)로 비교. 도구는 작은 파일이라 먼저 올라간다.
            Fake.KNOWN.put(sha(big), "1282350445 300000");
            java.io.ByteArrayOutputStream tb2 = new java.io.ByteArrayOutputStream();
            try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(tb2)) {
                // 큰 테마 파일이 도구보다 앞에 적힌 패키지: 그래도 도구가 먼저 올라가야 한다
                for (String[] fe : new String[][]{{"MINIApps.manifest", "m"}, {"themes/gp.mth", "BIG"}, {"MINIApps.xml", "<x/>"}, {"libMINIApps.so", null}, {"mini-theme-qnx", null}}) {
                    z.putNextEntry(new java.util.zip.ZipEntry("MINIApps/" + fe[0])); z.write("BIG".equals(fe[1]) ? big : fe[1] == null ? elf() : fe[1].getBytes(StandardCharsets.UTF_8)); z.closeEntry();
                }
            }
            Fake h = new Fake("QNX", "hu-omap"); h.toolSum = true;
            GaugeInstallEngine eh = new GaugeInstallEngine(shell(h), s -> w("  · " + s));
            step("no cksum, the theme tool sums: install", () -> eh.install(GaugePayload.load("t2.zip", tb2.toByteArray(), ologger()), null, null));
            step("no cksum, the theme tool sums: again, the big file is not sent", () -> eh.install(GaugePayload.load("t2.zip", tb2.toByteArray(), ologger()), null, null));
            step("no cksum, an older theme tool without --sum: the old way", () -> new GaugeInstallEngine(shell(new Fake("QNX", "hu-omap")), s -> w("  · " + s)).install(GaugePayload.load("t2.zip", tb2.toByteArray(), ologger()), null, null));
        }

        // ---------------------------------------------------------------- ADAS capture + HUD layout
        for (String node : new String[]{"hu-jacinto", "hu-omap"}) {
            w("== AdasCaptureEngine " + node);
            Fake f = new Fake("QNX", node);
            AdasCaptureEngine e = new AdasCaptureEngine(shell(f), s -> w("  · " + s));
            step("scan", e::scan);
            step("startLog", () -> { e.startLog(30); return "ok"; });
            step("stopLog", () -> { e.stopLog(); return "ok"; });
            step("fetchLog", e::fetchLog);
        }
        {
            w("== HudLayoutEngine");
            Fake f = new Fake("QNX", "hu-jacinto");
            HudLayoutEngine e = new HudLayoutEngine(shell(f), s -> w("  · " + s));
            step("available", e::available);
            step("read", () -> describe(e.read()));
            step("apply", () -> { e.apply(e.read()); return "ok"; });
            step("setAdas", () -> { e.setAdas(true); return "ok"; });
            step("enableAdasDemo", () -> { e.enableAdasDemo(); return "ok"; });
            step("setAdasGps", () -> { e.setAdasGps(3756650, 12697800, 90, 80); return "ok"; });
            step("clearAdasGps", () -> { e.clearAdasGps(); return "ok"; });
            step("pushCameraDb", () -> { e.pushCameraDb("ACDB1234".getBytes()); return "ok"; });
        }

        // ---------------------------------------------------------------- NBT (old) AA/CP
        File nb = new File(tmp, "nbtpkg");
        byte[] svc = elf(), so = elf(), man = "m".getBytes();
        put(new File(nb, "rt/native_service"), svc);
        put(new File(nb, "rt/nbt_decoder"), elf());
        put(new File(nb, "rt/nbt_reset"), elf());
        put(new File(nb, "plugin/libNbtAndroidAuto.so"), so);
        put(new File(nb, "plugin/NbtAndroidAuto.manifest"), man);
        String RT = NbtPayload.RT_DIR, PL = NbtPayload.PLUGIN_DIR;
        StringBuilder mj = new StringBuilder("{\"version\":\"2026.12.05.06-KO\",\"files\":[");
        String[][] ents = {{"rt/native_service", RT + "/native_service", "700"}, {"rt/nbt_decoder", RT + "/nbt_decoder", "700"},
                {"rt/nbt_reset", RT + "/nbt_reset", "700"}, {"plugin/NbtAndroidAuto.manifest", PL + "/NbtAndroidAuto.manifest", "644"},
                {"plugin/libNbtAndroidAuto.so", PL + "/libNbtAndroidAuto.so", "644"}};
        for (int i = 0; i < ents.length; i++) {
            byte[] d = Files.readAllBytes(new File(nb, ents[i][0]).toPath());
            mj.append(i > 0 ? "," : "").append("{\"source\":\"").append(ents[i][0]).append("\",\"target\":\"").append(ents[i][1])
              .append("\",\"mode\":\"").append(ents[i][2]).append("\",\"sha256\":\"").append(Ota.sha256(d)).append("\"}");
        }
        put(new File(nb, "manifest.json"), mj.append("]}").toString());
        {
            w("== NbtInstallEngine nbt");
            Fake f = new Fake("QNX", "nbt-hu");
            NbtInstallEngine e = new NbtInstallEngine(shell(f), "10.0.0.1", s -> w("  · " + s));
            step("install", () -> e.install(NbtPayload.load(nb, ologger()), "192.168.000.010"));
            step("status", e::status);
            step("restart", () -> e.restart("10.0.0.20"));
            step("uninstall", e::uninstall);
            step("bad gateway", () -> NbtInstallEngine.checkedGateway("300.1.1.1"));
        }
        w("== NbtInstallEngine evo");
        step("install", () -> new NbtInstallEngine(shell(new Fake("QNX", "hu-jacinto")), "h", s -> w("  · " + s))
                .install(NbtPayload.load(nb, ologger()), ""));

        // ---------------------------------------------------------------- EntryNav2 (Linux)
        String top = "entrynav2-android-auto-0.13.0";
        Map<String, byte[]> tf = new LinkedHashMap<>();
        tf.put("opt/aa/entry-aad", elf());
        tf.put("opt/aa/aa-supervisor", "#!/bin/sh\n".getBytes());
        tf.put("opt/hmi/data/ro/Plugins/EntryAad/libEntryAad.so", elf());
        StringBuilder sums = new StringBuilder();
        for (Map.Entry<String, byte[]> en : tf.entrySet()) sums.append(md5(en.getValue())).append("  ").append(en.getKey()).append('\n');
        tf.put("MD5SUMS", sums.toString().getBytes());
        byte[] tar = tar(top, tf);
        {
            w("== EntryInstallEngine");
            Fake f = new Fake("Linux", "idc23");
            EntryInstallEngine e = new EntryInstallEngine(shell(f), s -> w("  · " + s));
            step("checkUnit", e::checkUnit);
            step("check", () -> describe(e.check(EntryPayload.load(top + "-armhf.tar", tar, ologger()))));
            step("install", () -> e.install(EntryPayload.load(top + "-armhf.tar", tar, ologger())));
            step("status", e::status);
            step("uninstall", e::uninstall);
            step("reboot", e::reboot);
        }

        // ---------------------------------------------------------------- EntryNav2 HUDs
        File ah = new File(tmp, "ah/aahud");
        put(new File(ah, "bin/" + AahudPayload.SHIM), elf());
        put(new File(ah, "bin/" + AahudPayload.HUD_BRIDGE), elf());
        put(new File(ah, "systemd/hud-bridge.service"), "[Unit]\n");
        put(new File(ah, "systemd/hud-bridge-persist.service"), "[Unit]\nP\n");
        put(new File(ah, "entry-aad.wrapper"), "#!/bin/sh\nexec x\n");
        put(new File(ah, "VERSION.txt"), "aahud-1\n");
        {
            w("== AahudInstallEngine");
            Fake f = new Fake("Linux", "idc23");
            AahudInstallEngine e = new AahudInstallEngine(shell(f), s -> w("  · " + s));
            step("checkUnit", () -> { e.checkUnit(); return "ok"; });
            step("install", () -> e.install(AahudPayload.load(ah.getParentFile(), ologger())));
            step("verify", () -> describe(e.verify()));
            step("status", e::status);
            step("uninstall", e::uninstall);
            step("reboot", e::reboot);
        }
        // 단독 판(en2aawv-V1.0.1~): 자기 렌더러·서비스·메뉴, CarPlay HUD 파일은 안 건드림
        File ao = new File(tmp, "ao/aahud");
        put(new File(ao, "bin/" + AahudPayload.SHIM), elf());
        put(new File(ao, "bin/mini_hud_aa"), elf());
        put(new File(ao, "systemd/en2-aa-hud.service"), "[Service]\nExecStart=/opt/aa-hud/mini_hud_aa\n");
        put(new File(ao, "menu/En2AaHudMenu/libEn2AaHudMenu.so"), elf());
        put(new File(ao, "menu/En2AaHudMenu/En2AaHudMenu.xml"), "<pluginApps/>\n");
        put(new File(ao, "cameras.bin"), "CAM");
        put(new File(ao, "entry-aad.wrapper"), "#!/bin/sh\nexec x\n");
        put(new File(ao, "VERSION.txt"), "en2aawv-V1.0.1\n");
        {
            w("== AahudInstallEngine (standalone)");
            Fake f = new Fake("Linux", "idc23");
            AahudInstallEngine e = new AahudInstallEngine(shell(f), s -> w("  · " + s));
            step("installStandalone", () -> e.installStandalone(AahudPayload.load(ao.getParentFile(), ologger()), null));
            step("verify", () -> describe(e.verify()));
            step("status", e::status);
            step("uninstall", e::uninstall);
        }
        File ch = new File(tmp, "ch/cphud");
        for (String b : CpHudPayload.BINS) put(new File(ch, "bin/" + b), elf());
        for (String u : CpHudPayload.UNITS) put(new File(ch, "systemd/" + u), "[Unit]\n#" + u + "\n");
        put(new File(ch, "VERSION.txt"), "cphud-1\n");
        {
            w("== CpHudInstallEngine");
            Fake f = new Fake("Linux", "idc23");
            CpHudInstallEngine e = new CpHudInstallEngine(shell(f), s -> w("  · " + s));
            step("checkUnit", e::checkUnit);
            step("installRam", () -> e.installRam(CpHudPayload.load(ch.getParentFile(), ologger())));
            step("verify", () -> describe(e.verify()));
            step("testDraw", e::testDraw);
            step("installPersistent", () -> e.installPersistent(CpHudPayload.load(ch.getParentFile(), ologger())));
            step("status", e::status);
            step("uninstall", e::uninstall);
            step("reboot", e::reboot);
        }

        String text = OUT.toString().replace(tmp.getAbsolutePath(), "<TMP>");
        System.out.print(text);
    }

    static byte[] tar(String top, Map<String, byte[]> files) throws IOException {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        for (Map.Entry<String, byte[]> en : files.entrySet()) {
            byte[] h = new byte[512];
            byte[] name = (top + "/" + en.getKey()).getBytes(StandardCharsets.US_ASCII);
            if (name.length > 100) {
                int cut = top.length();
                byte[] pre = top.getBytes(StandardCharsets.US_ASCII), nm = en.getKey().getBytes(StandardCharsets.US_ASCII);
                System.arraycopy(nm, 0, h, 0, nm.length);
                System.arraycopy(pre, 0, h, 345, Math.min(pre.length, 155));
                if (cut < 0) throw new IOException();
            } else System.arraycopy(name, 0, h, 0, name.length);
            byte[] sz = String.format("%011o", en.getValue().length).getBytes();
            System.arraycopy(sz, 0, h, 124, sz.length);
            h[156] = '0';
            o.write(h);
            o.write(en.getValue());
            int pad = (512 - en.getValue().length % 512) % 512;
            o.write(new byte[pad]);
        }
        o.write(new byte[1024]);
        return o.toByteArray();
    }

    static String sha(byte[] d) { return hex("SHA-256", d); }
    static String md5(byte[] d) { return hex("MD5", d); }
    static String hex(String alg, byte[] d) {
        try {
            StringBuilder b = new StringBuilder();
            for (byte x : MessageDigest.getInstance(alg).digest(d)) b.append(String.format("%02x", x));
            return b.toString();
        } catch (Exception e) { throw new RuntimeException(e); }
    }
}
