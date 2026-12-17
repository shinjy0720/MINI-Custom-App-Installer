package com.evo6.minihud.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.HashMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 차량 데이터 찾기(2026-12-16): A/C·시트열선·핸들열선·RPM 같은 차 정보가 헤드유닛 어디로 들어오는지 찾는 자료 모으기. 읽기만 한다.
 *
 *  1. hu-omap 에서 시스템 로그를 secs 초 동안 받는다(sloginfo -w, 안 되면 앞뒤 스냅숏의 새 줄). 그동안 사용자가 공조·열선 버튼을 누른다.
 *  2. 두 노드의 프로세스 목록(pidin).
 *  3. 메뉴 'MOST 기록'이 켜져 있으면 그동안 새로 생긴 MOST 메시지를 FBlock·기능별로 정리(바뀐 값이 버튼과 관련).
 *     (12/16 까지 하던 프로그램·라이브러리 문자열 찾기는 몇십 분 걸려 뺐음.)
 * 결과: zip(report.txt, slog-*.txt, pidin-*.txt, most-new-lines.txt). 버튼 시간 + 1~2분이면 끝난다.
 */
public final class VehicleProbeEngine extends HuEngine {
    private static final String SLOG = "/dev/shmem/vprobe-slog.txt", SLOG0 = "/dev/shmem/vprobe-slog0.txt";
    private static final String MOSTLOG = "/dev/shmem/carplaymenu-most.log";
    static final String LOG_RE = "ihka|klima|climate|heiz|heat|seat|sitz|lenkrad|steering|blower|aircon|a/c|car|vehicle|kombi|most";

    public VehicleProbeEngine(ShellExec hu, Log log) { super(hu, log, 300000); }

    /** secs 초 동안 버튼을 누르게 하고 자료를 모아 zip 으로. */
    public byte[] collect(int secs) throws IOException {
        HuDiag.enter("차량 데이터 찾기");  // one diagnostic at a time (this one and HMI 프로세스 수집 on one connection: both failed, 12/16)
        try {
            return collect0(secs);
        } finally {
            HuDiag.exit();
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
            long mostLines0 = -1;  // the MOST capture's lines before the presses (-1: no capture file: the menu's switch is off)
            boolean mostFull = false;  // the capture stops at 2 MB (Wide View hud_rx.inc wvCapture): nothing new would come
            try {
                String[] c = utf8(omap("[ -f " + MOSTLOG + " ] && { wc -l < " + MOSTLOG + "; wc -c < " + MOSTLOG + "; } || echo none", 30000))
                        .trim().split("\\s+");
                if (c.length == 2 && c[0].matches("\\d+") && c[1].matches("\\d+")) {
                    mostLines0 = Long.parseLong(c[0]);
                    mostFull = Long.parseLong(c[1]) >= (2L << 20);
                }
            } catch (HuShell.Disconnected e) {
                throw e;
            } catch (IOException e) {
                say("· MOST 기록 확인 실패: " + e.getMessage());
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
            byte[] mostNew = new byte[0];
            if (mostLines0 >= 0) {
                try {
                    // 2026-12-17 (car: "head: cannot execute", the capture lost): hu-omap has no head; the capture stops at 2 MB anyway
                    mostNew = omap("tail -n +" + (mostLines0 + 1) + " " + MOSTLOG, 120000).out;
                } catch (HuShell.Disconnected e) {
                    throw e;
                } catch (IOException e) {
                    rep.append("== MOST 기록: 읽기 실패 (").append(e.getMessage()).append(")\n");
                }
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

            // ---- 3. MOST 기록 (메뉴 'MOST 기록'): 버튼 누르는 동안 새로 생긴 메시지, FBlock·기능별로
            // 2026-12-16 (the user: "it will never end"): the program/library search (7 folders x 3 min, then up to 400 MB read over
            // Wi-Fi) is gone. What a button changes shows on MOST: the capture's new lines while the buttons were pressed.
            byte[] most = mostNew;
            put(z, "most-new-lines.txt", most);
            if (mostLines0 < 0) {
                rep.append("== MOST 기록: 꺼져 있음 — 메뉴 'Wide View (HUD)' > 'MOST 기록'을 켜고 헤드유닛을 재시작한 뒤 다시 하면, 버튼마다 어떤 MOST 메시지가 바뀌는지 나옵니다.\n");
                say("· MOST 기록이 꺼져 있어 버튼별 MOST 메시지는 못 모았습니다 (메뉴에서 'MOST 기록' 켜고 재시작 후 다시).");
            } else if (mostFull) {
                rep.append("== MOST 기록: 가득 참(2MB) — 새 줄이 더 쌓이지 않습니다. 헤드유닛을 재시작하면 비워지니, 재시작 뒤 바로 다시 해 주세요.\n");
                say("· MOST 기록이 가득 차(2MB) 새 메시지를 못 모았습니다. 재시작 뒤 바로 다시 해 주세요.");
            } else {
                rep.append("== MOST 기록: 버튼 누르는 동안 새로 생긴 줄 ").append(lines(most)).append("줄 (most-new-lines.txt)\n");
                rep.append(mostSummary(most));
            }
            put(z, "report.txt", rep.toString().getBytes(StandardCharsets.UTF_8));
        }
        say("· 차량 데이터 찾기: 끝 (" + String.format("%,d", zbytes.size()) + " 바이트)");
        return zbytes.toByteArray();
    }

    /** MOST 기록 줄("ms fb.inst fkt op len: bytes")을 FBlock·기능별로: 줄 수, 서로 다른 값 수, 마지막 값 몇 개. */
    static String mostSummary(byte[] most) {
        TreeMap<String, LinkedHashSet<String>> vals = new TreeMap<>();
        Map<String, Integer> cnt = new HashMap<>();
        for (String ln : new String(most, StandardCharsets.ISO_8859_1).split("\n")) {
            String[] w = ln.trim().split("\\s+", 5);
            if (w.length < 5 || !w[1].matches("[0-9a-f]{2}\\.[0-9a-f]{2}")) continue;
            String k = w[1] + " " + w[2] + " op " + w[3];
            int c = w[4].indexOf(':');
            String v = c >= 0 ? w[4].substring(c + 1).trim() : w[4];
            vals.computeIfAbsent(k, x -> new LinkedHashSet<>()).add(v);
            cnt.merge(k, 1, Integer::sum);
        }
        StringBuilder b = new StringBuilder("-- FBlock.inst 기능 op: 줄 수 / 서로 다른 값 수 (값이 여러 번 바뀐 것이 버튼과 관련 있을 가능성이 큼) --\n");
        for (Map.Entry<String, LinkedHashSet<String>> e : vals.entrySet()) {
            List<String> l = new ArrayList<>(e.getValue());
            b.append("  ").append(e.getKey()).append(": ").append(cnt.get(e.getKey())).append("줄 / 값 ").append(l.size()).append("가지");
            if (l.size() > 1) b.append("  예: ").append(String.join("  |  ", l.subList(Math.max(0, l.size() - 6), l.size())));
            b.append('\n');
        }
        return b.append('\n').toString();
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

}
