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
