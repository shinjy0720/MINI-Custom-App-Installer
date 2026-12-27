package com.evo6.minihud.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * 설치 엔진 공통 바탕. 엔진마다 따로 갖고 있던 같은 코드(로그, 명령 실행, 인용, 출력 읽기, NBT Evo 노드 판별,
 * hu-omap 으로 들어가 실행, 올리고 다시 읽어 확인, 파일 크기, HMI 앱 리셋)를 한곳에 모았다.
 *
 * NBT Evo 는 SSH 가 hu-jacinto 에 붙는 차가 있다. 그때 설치 파일·스위치 폴더(/fs/sda1, /var/opt/hmi)는 hu-omap 쪽이라
 * 명령을 "on -f hu-omap /bin/sh -c '…'" 로 감싸 hu-omap 에서 돌린다. 감싸지 않으면 ';', '&&', '|' 뒤는 jacinto 에서
 * 돌아 버린다(그래서 명령 전체를 한 번에 감싼다).
 */
abstract class HuEngine {

    public interface Log { void line(String s); }

    /** HMI 앱 리셋 명령 후보(안심주행 패처·HUD·게이지 엔진에서 같이 쓰던 목록). shutdown/reboot 아님. */
    static final String[] APPRESET_CMDS = {
            "on -f hu-jacinto /opt/car/bin/OnOffDSICommander appreset",
            "/opt/car/bin/OnOffDSICommander appreset",
            "/opt/core/bin/OnOffDSICommander appreset",
            "on -f hu-omap /opt/core/bin/OnOffDSICommander appreset"
    };

    protected final ShellExec hu;
    protected final Log log;
    private final long defaultTimeoutMs;
    /** "" = 지금 셸이 hu-omap(또는 NBT Evo 가 아님), "on -f hu-omap " = jacinto 에서 omap 으로 들어감. */
    protected String on = "";
    private boolean nodeKnown;

    protected HuEngine(ShellExec hu, Log log, long defaultTimeoutMs) {
        this.hu = hu;
        this.log = log == null ? s -> {} : log;
        this.defaultTimeoutMs = defaultTimeoutMs;
    }

    // ------------------------------------------------------------------ 로그 · 인용 · 출력

    protected final void say(String s) { log.line(s); }

    protected static String q(String s) { return HuShell.q(s); }

    /** 표준출력만 UTF-8 로(앞뒤 공백 제거). 헤드유닛 스크립트 출력은 한글이라 latin1(HuShell.Result.text) 대신 쓴다. */
    protected static String utf8(HuShell.Result r) {
        return r.out == null ? "" : new String(r.out, StandardCharsets.UTF_8).trim();
    }

    /** 표준출력 + 표준오류(UTF-8). */
    protected static String text(HuShell.Result r) {
        String o = r.out == null ? "" : new String(r.out, StandardCharsets.UTF_8);
        String e = r.err == null ? "" : r.err;
        return (o + (e.isEmpty() ? "" : "\n" + e)).trim();
    }

    // ------------------------------------------------------------------ 명령

    /** 지금 셸에서 그대로 실행(노드 전환 없음). */
    protected final HuShell.Result exec(String cmd, long timeoutMs) throws IOException {
        return hu.exec(cmd, null, null, 0, timeoutMs);
    }

    protected final HuShell.Result run(String cmd) throws IOException { return exec(cmd, defaultTimeoutMs); }

    protected final boolean ok(String cmd) throws IOException { return run(cmd).ok(); }

    // ------------------------------------------------------------------ NBT Evo 노드

    /**
     * NBT Evo 노드 확인 → on 접두사. requireQnx: 리눅스(EntryNav2)면 막는다. strict: hu-jacinto/hu-omap 이 아니면 막는다
     * (아니면 지금 셸에서 그대로 시도).
     */
    protected final void detectEvoNode(boolean requireQnx, boolean strict) throws IOException {
        HuShell.Result r = exec("uname -s; uname -n", 60000);
        if (!r.ok()) throw new IOException("헤드유닛이 SSH 연결에 응답하지 않습니다.");
        String[] ln = utf8(r).split("\n");
        String os = ln.length > 0 ? ln[0].trim() : "";
        String node = ln.length > 1 ? ln[1].trim() : "";
        if (requireQnx && !os.equals("QNX"))
            throw new IOException("QNX(NBT Evo) 헤드유닛이 아닙니다 (uname: " + os + "). EntryNav2 는 리눅스라 다른 탭을 쓰세요.");
        nodeKnown = true;
        if (node.startsWith("hu-omap")) { on = ""; say("노드: hu-omap (직접)"); }
        else if (node.startsWith("hu-jacinto")) { on = "on -f hu-omap "; say("노드: hu-jacinto → on -f hu-omap 로 진입"); }
        else if (strict) { nodeKnown = false; throw new IOException("예상치 못한 노드 '" + node + "' — NBT Evo(hu-jacinto/hu-omap)가 아닙니다."); }
        else { on = ""; say("노드: '" + node + "' (예상과 다름 — 그대로 시도)"); }
    }

    /** 노드를 아직 모르면 한 번만 확인(느슨하게). */
    protected final void ensureEvoNode() throws IOException {
        if (!nodeKnown) detectEvoNode(false, false);
    }

    /** hu-omap 에서 실행할 명령(stderr 합치지 않음 — 파일 내용을 그대로 읽을 때). */
    protected final String omapCmd(String inner) {
        return on.isEmpty() ? inner : "on -f hu-omap /bin/sh -c " + q(inner);
    }

    /** hu-omap 에서 실행(stderr 를 stdout 에 합침). */
    protected final HuShell.Result omap(String inner, long timeoutMs) throws IOException {
        return exec(omapCmd(inner) + " 2>&1", timeoutMs);
    }

    /**
     * hu-omap RAM 의 큰 파일 하나를 받는다: 먼저 헤드유닛 안에서 복사본을 만들고(그 순간 크기 고정 — 쓰는 중인 파일은 cat 이 끝을 못
     * 따라잡음, 12/26 실차) 그 복사본만, 10 %마다 진행률을 보이며. 없거나 비었으면 null.
     */
    protected final byte[] fetchOmapSnapshot(String src, String label) {
        final String snap = src.substring(0, src.lastIndexOf('/') + 1) + "." + src.substring(src.lastIndexOf('/') + 1) + ".snap";
        try {
            HuShell.Result st = omap("[ -s " + src + " ] && cp " + src + " " + snap + " && ls -l " + snap, 60000);
            long size = -1;
            if (st.ok() && st.out != null) {
                String[] f = new String(st.out, "ISO-8859-1").trim().split("\\s+");
                if (f.length >= 5) try { size = Long.parseLong(f[4]); } catch (NumberFormatException ignore) { }
            }
            if (size <= 0) return null;
            say("· " + label + ": " + String.format("%,d", size) + " 바이트 받는 중…");
            final int[] shown = { 0 };
            final long t0 = System.currentTimeMillis();
            HuShell.Result r = hu.exec(omapCmd("cat " + snap), null, (done, all) -> {
                int pct = all > 0 ? (int) (done * 100 / all) : 0;
                if (pct >= shown[0] + 10 && pct < 100) {
                    shown[0] = pct - pct % 10;
                    long sec = Math.max(1, (System.currentTimeMillis() - t0) / 1000);
                    say("  " + label + " " + shown[0] + " % (" + String.format("%,d", done / 1024 / sec) + " KB/s)");
                }
            }, size, 120000L + size / 50);   // 2 min + 20 s a MB (24 MB over the slow hu-jacinto -> hu-omap hop took close to 2 min)
            if (!r.ok() || r.out == null || r.out.length == 0) return null;
            long sec = Math.max(1, (System.currentTimeMillis() - t0) / 1000);
            say("· " + label + ": " + String.format("%,d", r.out.length) + " 바이트 (" + sec + "초)");
            return r.out;
        } catch (Exception e) {
            say("· " + label + ": 받기 실패 (" + e.getMessage() + ")");
            return null;
        } finally {
            try { omap("rm -f " + snap, 30000); } catch (Exception ignore) { }
        }
    }

    // ------------------------------------------------------------------ 파일

    /** 올리고 다시 읽어 바이트 비교(hu-omap 쪽 경로면 on 으로 들어감). 다르면 예외. */
    protected final void sendVerified(byte[] data, String path, String label, long timeoutMs) throws IOException {
        HuShell.Result w = hu.exec(omapCmd("cat > " + q(path)), data, null, 0, timeoutMs);
        if (!w.ok()) throw new IOException(label + " 업로드 실패: " + text(w));
        HuShell.Result rb = hu.exec(omapCmd("cat " + q(path)), null, null, data.length, Math.max(60000, timeoutMs / 2));
        if (!rb.ok()) throw new IOException(label + " 검증 읽기 실패: " + rb.err);
        if (!Arrays.equals(rb.out, data))
            throw new IOException(label + " 업로드 검증 실패(원본과 다름). 중단합니다.");
    }

    /** 임시 이름으로 올리고 → 다시 읽어 비교 → chmod → 제자리로 옮기기. 반쪽 파일이 제 이름으로 남지 않는다. */
    protected final void putAtomic(byte[] data, String target, String mode, long timeoutMs) throws IOException {
        String tmp = target + ".tmp";
        HuShell.Result w = hu.exec(omapCmd("cat > " + q(tmp)), data, null, 0, timeoutMs);
        if (!w.ok()) throw new IOException(target + " 쓰기 실패: " + text(w));
        HuShell.Result back = hu.exec(omapCmd("cat " + q(tmp)), null, null, data.length, Math.max(60000, timeoutMs / 2));
        if (!back.ok() || !Arrays.equals(back.out, data)) {
            omap("rm -f " + q(tmp), 60000);
            throw new IOException("다시 읽은 내용이 다릅니다: " + target);
        }
        HuShell.Result mv = omap("chmod " + mode + " " + q(tmp) + " && mv " + q(tmp) + " " + q(target), 60000);
        if (!mv.ok()) throw new IOException(target + " 자리 옮기기 실패: " + utf8(mv));
    }

    // ------------------------------------------------------------------ 재시작

    /** EntryNav2(리눅스) 재시작: 동기화 후 1초 뒤 reboot(명령이 돌아온 다음 끊기게). 연결이 끊겨도 재시작 중으로 본다. */
    /**
     * EntryNav2 CARPLAY.service 재시작. 이 유닛은 KillMode=none 이라 'systemctl restart' 하면 예전 CARPLAY 가 남은 채
     * 새로 떠서 shim 이 안 들어가거나 둘이 부딪힌다 → stop, 남은 CARPLAY 에 TERM 후 최대 25초 기다림, 그래도 있으면 KILL, start.
     */
    protected final void restartCarplaySafely() throws IOException {
        say("  CarPlay 를 안전하게 다시 시작합니다(멈춤 확인 후 시작, 최대 30초)…");
        exec("systemctl stop CARPLAY.service 2>/dev/null; "
                + "if command -v pidof >/dev/null 2>&1; then "
                + "for p in $(pidof CARPLAY 2>/dev/null); do kill -TERM $p 2>/dev/null; done; "
                + "i=0; while [ $i -lt 25 ] && [ -n \"$(pidof CARPLAY 2>/dev/null)\" ]; do sleep 1; i=$((i+1)); done; "
                + "for p in $(pidof CARPLAY 2>/dev/null); do kill -KILL $p 2>/dev/null; done; sleep 1; fi; "
                + "systemctl start CARPLAY.service 2>/dev/null; true", 90000);
    }

    /**
     * 다른 사람이 만든 F57-HUD v5(딸깍툴) 가 깔려 있으면 그 경로들을 돌려준다(없으면 빈 문자열).
     * v5 의 drop-in 이름(zz-f57v5*.conf)이 우리 것보다 이름순으로 뒤라 우리 설정을 덮어쓰고, 단독 유닛(f57-hud-v5.service)이면
     * 렌더러 둘이 HUD 를 두고 다툰다 → 우리 EntryNav2 HUD 설치 전에 먼저 지우게 한다.
     */
    protected final String f57v5Traces() throws IOException {
        StringBuilder c = new StringBuilder("for f in");
        for (String d : new String[]{"/etc/systemd/system", "/run/systemd/system"})
            c.append(' ').append(d).append("/f57-hud-v5.service ").append(d).append("/hud-bridge.service.d/zz-f57v5.conf ")
             .append(d).append("/CARPLAY.service.d/zz-f57v5-shim.conf");
        c.append(" /opt/f57-hud-v5 /tmp/f57-hud-v5; do [ -e \"$f\" ] && echo \"$f\"; done; true");
        return text(run(c.toString())).trim();
    }

    /** F57-HUD v5 흔적이 있으면 설치를 멈춘다(지우는 방법 안내). */
    protected final void refuseIfF57v5() throws IOException {
        String t = f57v5Traces();
        if (t.isEmpty()) return;
        boolean persist = t.contains("/opt/f57-hud-v5") || t.contains("/etc/systemd");
        throw new IOException("이 차에는 다른 HUD 패키지(F57-HUD v5, 딸깍툴)가 깔려 있습니다:\n  " + t.replace("\n", "\n  ")
                + "\n같이 두면 그쪽 설정(zz-f57v5)이 우리 설정을 덮어쓰거나 렌더러 둘이 HUD 를 다툽니다. 먼저 지우세요: "
                + (persist ? "딸깍툴 [8] 영구 설치 제거, 또는 SSH 로 'sh /opt/f57-hud-v5/tool.sh uninstall'."
                           : "딸깍툴 [4] 테스트 종료, 또는 헤드유닛 재부팅.")
                + " 지운 뒤 다시 설치하세요.");
    }

    protected final boolean rebootLinux() {
        say("헤드유닛을 재시작합니다 (화면이 꺼졌다가 돌아옵니다)…");
        try {
            exec("sync; (sleep 1; reboot) >/dev/null 2>&1 &", 15000);
        } catch (IOException e) {
            say("연결이 끊겼습니다: 재시작 중입니다.");
        }
        return true;
    }

    // ------------------------------------------------------------------ HMI 앱 리셋

    /** OnOffDSICommander appreset 후보를 차례로(재부팅·셧다운 아님). 연결이 끊기면 리셋이 시작된 것으로 본다. */
    protected final boolean appReset(String doneFmt, String droppedMsg, String failMsg, long timeoutMs, boolean merge) {
        for (String cmd : APPRESET_CMDS) {
            try {
                HuShell.Result r = exec(merge ? cmd + " 2>&1" : cmd, timeoutMs);
                if (r.ok()) { say(String.format(doneFmt, cmd)); return true; }
            } catch (HuShell.Disconnected d) {
                say(droppedMsg);
                return true;
            } catch (IOException ignored) { /* 다음 후보 */ }
        }
        say(failMsg);
        return false;
    }
}
