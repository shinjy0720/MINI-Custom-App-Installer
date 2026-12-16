package com.evo6.minihud.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 차량 데이터 찾기(2026-12-16): A/C·시트열선·핸들열선·RPM 같은 차 정보가 헤드유닛 어디로 들어오는지 찾는 자료 모으기. 읽기만 한다.
 *
 *  1. hu-omap 에서 시스템 로그를 secs 초 동안 받는다(sloginfo -w, 안 되면 앞뒤 스냅숏의 새 줄). 그동안 사용자가 공조·열선 버튼을 누른다.
 *  2. 두 노드의 프로세스 목록(pidin).
 *  3. 헤드유닛 프로그램·라이브러리 중 공조·열선 이름이 들어 있는 파일을 찾고(grep -l), 받아서 PC/폰에서 문자열을 뽑아
 *     관련 이름(CPxy… 클래스, Klima/Climate, SeatHeating, SteeringWheel…)만 남긴다. 작은 파일은 원본도 zip 에 넣는다
 *     (HMI 의 클래스에서 MOST 블록·함수 번호를 차 없이 찾을 때 씀).
 * 결과: zip(report.txt, slog-*.txt, strings/*.txt, bin/*).
 */
public final class VehicleProbeEngine extends HuEngine {
    private static final String SLOG = "/dev/shmem/vprobe-slog.txt", SLOG0 = "/dev/shmem/vprobe-slog0.txt";
    /** 헤드유닛에서 파일 고르기(grep -l -i -E): 공조·열선 이름. */
    static final String FIND_RE = "SeatHeat|Sitzheiz|SteeringWheelHeat|Lenkradheiz|LenkradHeiz|Klima|Climate|IHKA|AirCondition";
    /** 뽑은 문자열에서 남길 것(대소문자 무시). */
    static final Pattern KEEP = Pattern.compile(
            "CPxy|Klima|Climate|IHKA|Heiz|Heat|Seat|Sitz|Lenkrad|SteeringWheel|Blower|Gebl|AirCon|Kompressor|Compressor|Defrost"
                    + "|EngineSpeed|Drehzahl|FBlock|Fkt[A-Z_]|_AC_|\\bAC\\b|ACMode|Temperatur",
            Pattern.CASE_INSENSITIVE);
    static final String LOG_RE = "ihka|klima|climate|heiz|heat|seat|sitz|lenkrad|steering|blower|aircon|a/c|car|vehicle|kombi|most";
    private static final long MAX_FILE = 60L << 20, MAX_READ = 400L << 20, MAX_RAW_FILE = 24L << 20, MAX_RAW = 64L << 20;

    public VehicleProbeEngine(ShellExec hu, Log log) { super(hu, log, 300000); }

    /** secs 초 동안 버튼을 누르게 하고 자료를 모아 zip 으로. */
    private static final java.util.concurrent.atomic.AtomicBoolean RUNNING = new java.util.concurrent.atomic.AtomicBoolean();

    public byte[] collect(int secs) throws IOException {
        if (!RUNNING.compareAndSet(false, true))  // 2026-12-16: pressed twice → two runs on one connection, both failed
            throw new IOException("차량 데이터 찾기가 이미 진행 중입니다. 끝날 때까지 기다리세요.");
        try {
            return collect0(secs);
        } finally {
            RUNNING.set(false);
        }
    }

    private byte[] collect0(int secs) throws IOException {
        detectEvoNode(false, false);
        StringBuilder rep = new StringBuilder();
        rep.append("차량 데이터 찾기 (").append(new java.util.Date()).append(")\n")
                .append("목적: A/C·AUTO·송풍·온도, 시트열선, 핸들열선, RPM 이 헤드유닛 어디로 들어오는지. 읽기만 함.\n\n");
        ByteArrayOutputStream zbytes = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(zbytes)) {
            // ---- 1. 시스템 로그 (버튼 누르는 동안)
            // the log before the presses (a background "sloginfo -w" made "on -f hu-omap" wait for it: timed out in the car, 12/16)
            try {
                omap("rm -f " + SLOG + " " + SLOG0 + "; sloginfo > " + SLOG0 + " 2>&1; echo ok", 60000);
            } catch (HuShell.Disconnected e) {
                throw e;
            } catch (IOException e) {
                say("· 처음 로그 저장 실패: " + e.getMessage());
            }
            say("· 지금부터 " + secs + "초 동안 차에서 버튼을 눌러 주세요: A/C 켜고 끄기 → 핸들열선 켜고 끄기 → 운전석 열선 3·2·1단·끄기 → 조수석 열선 3·2·1단·끄기 → 온도·송풍 한두 번.");
            for (int left = secs; left > 0; left -= 10) {
                say("  … 남은 시간 " + left + "초");
                try { Thread.sleep(Math.min(10, left) * 1000L); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            }
            say("· 시간 끝. 자료 모으는 중 (몇 분 걸릴 수 있음)…");
            byte[] newer = new byte[0], after = new byte[0];
            try {  // the lines that came after the first snapshot (and the whole log now, in case the ring buffer turned over)
                after = omap("sloginfo 2>&1 | tail -n 3000", 120000).out;
                newer = omap("sloginfo > " + SLOG + ".2 2>&1; n=$(wc -l < " + SLOG0 + "); tail -n +$((n+1)) " + SLOG + ".2; rm -f " + SLOG + " "
                        + SLOG + ".2 " + SLOG0, 120000).out;
            } catch (HuShell.Disconnected e) {
                throw e;
            } catch (IOException e) {
                rep.append("== 시스템 로그: 실패 (").append(e.getMessage()).append(")\n");
            }
            put(z, "slog-new-lines.txt", newer);
            put(z, "slog-last-3000.txt", after);
            rep.append("== 시스템 로그: 버튼 누르는 동안 새로 생긴 줄 ").append(lines(newer)).append("줄 (slog-new-lines.txt, 전체 끝 3000줄 slog-last-3000.txt)\n");
            rep.append("-- 그중 공조·열선·차 관련 낱말이 든 줄 --\n");
            appendMatching(rep, newer.length > 0 ? newer : after, Pattern.compile(LOG_RE, Pattern.CASE_INSENSITIVE), 300);
            rep.append('\n');

            // ---- 2. 프로세스
            String pOmap = "", pHere = "";
            try {
                pOmap = utf8(omap("pidin -f an 2>&1", 60000));
                pHere = on.isEmpty() ? "" : utf8(exec("pidin -f an 2>&1", 60000));
            } catch (HuShell.Disconnected e) {
                throw e;
            } catch (IOException e) {
                rep.append("== 프로세스: 실패 (").append(e.getMessage()).append(")\n");
            }
            put(z, "pidin-omap.txt", pOmap.getBytes(StandardCharsets.UTF_8));
            if (!pHere.isEmpty()) put(z, "pidin-jacinto.txt", pHere.getBytes(StandardCharsets.UTF_8));
            rep.append("== 프로세스: hu-omap ").append(pOmap.split("\n").length).append("개 줄 (pidin-omap.txt)\n");
            appendMatching(rep, pOmap.getBytes(StandardCharsets.UTF_8),
                    Pattern.compile("hmi|car|veh|klima|ihka|most|dsi|kombi|diag|seat|clim", Pattern.CASE_INSENSITIVE), 80);
            rep.append('\n');

            // ---- 3. 공조·열선 이름이 든 프로그램·라이브러리
            say("· 헤드유닛 프로그램 중 공조·열선 이름이 든 파일 찾는 중 (최대 5분)…");
            // 2026-12-16 (car): one search over everything took over 5 minutes and the whole run failed. Now one folder at a time,
            // programs and libraries only (no pictures, sounds, map or text data), 3 minutes each; a slow folder is noted and skipped.
            StringBuilder fb = new StringBuilder();
            String[] dirs = { "/opt/hmi", "/opt/car", "/opt/sys/bin", "/opt/sys/lib", "/opt/conn", "/usr/lib", "/lib" };
            for (String d : dirs) {
                say("  · " + d + " …");
                try {
                    fb.append(utf8(omap("find " + d + " -type f -size +8 2>/dev/null | while read f; do case \"$f\" in "
                            + "*.png|*.PNG|*.jpg|*.bmp|*.zip|*.db|*.ttf|*.otf|*.wav|*.mp3|*.ogg|*.xml|*.txt|*.json|*.html|*.js|*.css|*.dat|*.bin|*.img|"
                            + "*.ifs|*.ini|*.cfg|*.lst|*.map|*.idx|*.pak|*.tar|*.gz) continue ;; esac; "
                            + "if grep -l -i -E " + q(FIND_RE) + " \"$f\" > /dev/null 2>&1; then s=$(ls -l \"$f\" 2>/dev/null); echo \"F|$f|$s\"; fi; done",
                            180000))).append('\n');
                } catch (HuShell.Disconnected e) {
                    throw e;
                } catch (IOException e) {
                    rep.append("  (").append(d).append(": 찾기 시간 초과·실패, 건너뜀 — ").append(e.getMessage()).append(")\n");
                    say("  · " + d + ": 건너뜀 (" + e.getMessage() + ")");
                }
            }
            String found = fb.toString();
            List<String[]> files = new ArrayList<>();
            for (String ln : found.split("\n")) {
                String[] p = ln.trim().split("\\|", 3);
                if (p.length < 2 || !p[0].equals("F") || !p[1].matches("[A-Za-z0-9_/.+-]+")) continue;
                long size = -1;
                if (p.length == 3) { String[] w = p[2].trim().split("\\s+"); if (w.length > 4) try { size = Long.parseLong(w[4]); } catch (NumberFormatException ignored) {} }
                files.add(new String[]{p[1], Long.toString(size)});
            }
            rep.append("== 공조·열선 이름이 든 파일 ").append(files.size()).append("개 (").append(FIND_RE).append(")\n");
            long read = 0, raw = 0;
            for (String[] f : files) {
                String path = f[0];
                long size = Long.parseLong(f[1]);
                rep.append("  ").append(path).append("  ").append(size >= 0 ? String.format("%,d", size) + " 바이트" : "크기 모름");
                if (size > MAX_FILE || read + Math.max(size, 0) > MAX_READ) { rep.append("  (커서 건너뜀)\n"); continue; }
                HuShell.Result r;
                try {
                    r = exec(omapCmd("cat " + q(path)), 600000);
                } catch (HuShell.Disconnected e) {
                    throw e;
                } catch (IOException e) {
                    rep.append("  (읽기 실패: ").append(e.getMessage()).append(")\n");
                    continue;
                }
                if (!r.ok() || r.out == null || r.out.length == 0) { rep.append("  (읽기 실패)\n"); continue; }
                read += r.out.length;
                String name = path.replaceAll("^/", "").replace('/', '_');
                List<String> keep = strings(r.out, KEEP, 6000);
                put(z, "strings/" + name + ".txt", String.join("\n", keep).getBytes(StandardCharsets.UTF_8));
                rep.append("  → 관련 문자열 ").append(keep.size()).append("개");
                if (r.out.length <= MAX_RAW_FILE && raw + r.out.length <= MAX_RAW) {
                    put(z, "bin/" + name, r.out);
                    raw += r.out.length;
                    rep.append(", 원본 포함");
                }
                rep.append('\n');
                say("· " + path + ": 관련 문자열 " + keep.size() + "개");
            }
            put(z, "report.txt", rep.toString().getBytes(StandardCharsets.UTF_8));
        }
        say("· 차량 데이터 찾기: 끝 (" + String.format("%,d", zbytes.size()) + " 바이트)");
        return zbytes.toByteArray();
    }

    private static void put(ZipOutputStream z, String name, byte[] data) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        if (data != null) z.write(data);
        z.closeEntry();
    }

    private static int lines(byte[] b) {
        if (b == null) return 0;
        int n = 0;
        for (byte x : b) if (x == '\n') n++;
        return n;
    }

    private static void appendMatching(StringBuilder rep, byte[] text, Pattern p, int max) {
        if (text == null) return;
        int n = 0;
        for (String ln : new String(text, StandardCharsets.ISO_8859_1).split("\n")) {
            if (!p.matcher(ln).find()) continue;
            rep.append("  ").append(ln.length() > 300 ? ln.substring(0, 300) : ln).append('\n');
            if (++n >= max) { rep.append("  …\n"); break; }
        }
    }

    /** 바이너리에서 5글자 이상 인쇄 가능한 ASCII 줄을 뽑아 keep 에 맞는 것만(중복 없이, 최대 max). */
    static List<String> strings(byte[] b, Pattern keep, int max) {
        List<String> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i <= b.length && out.size() < max; i++) {
            int c = i < b.length ? b[i] & 0xff : 0;
            if (c >= 0x20 && c < 0x7f) { if (cur.length() < 400) cur.append((char) c); continue; }
            if (cur.length() >= 5) {
                String s = cur.toString();
                if (keep.matcher(s).find() && seen.add(s)) out.add(s);
            }
            cur.setLength(0);
        }
        return out;
    }
}
