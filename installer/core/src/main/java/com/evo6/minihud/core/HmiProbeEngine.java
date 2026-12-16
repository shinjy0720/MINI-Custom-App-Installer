package com.evo6.minihud.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * 순정 내비가 HUD(HUDTerminal 82/00)에 그리는 명령을 어느 프로세스가 보내는지 찾기 위한 정보 수집.
 * tools/probe/hmi-who-sends.sh(읽기만 함)를 /tmp 에 올려 실행하고, 결과 파일들을 한 텍스트로 모아 돌려준다.
 * NBT Evo 는 노드가 둘(hu-jacinto, hu-omap)이라 지금 노드와 다른 노드 양쪽에서 돌린다(다른 노드는 on -f 로).
 * 끝나면 /tmp 의 스크립트와 결과는 지운다.
 */
public final class HmiProbeEngine extends HuEngine {
    private static final String SCRIPT = "/tmp/hmi-who-sends.sh";
    private static final String OUT = "/tmp/hmiprobe";

    public HmiProbeEngine(ShellExec hu, Log log) { super(hu, log, 240000); }

    private static String wrap(String pre, String inner) {
        return pre.isEmpty() ? inner : pre + "/bin/sh -c " + q(inner);
    }

    /** 수집 → 보고서 텍스트(노드별). */
    public String collect() throws IOException {
        HuDiag.enter("HMI 프로세스 수집");  // one diagnostic at a time (2026-12-16)
        try {
            return collect0();
        } finally {
            HuDiag.exit();
        }
    }

    private String collect0() throws IOException {
        byte[] script = Base64.getDecoder().decode(HmiProbeScript.B64);
        HuShell.Result u = exec("uname -n", 60000);
        if (!u.ok()) throw new IOException("헤드유닛이 SSH 연결에 응답하지 않습니다.");
        String cur = utf8(u).trim();
        // hu-omap 먼저(HmiMain3D·내비·mm-ipod 가 있는 노드, 실차 2026-12-10). hu-jacinto 는 그다음(거기서 멈춘 적 있음).
        List<String> nodes = new ArrayList<>();
        if (cur.startsWith("hu-jacinto")) { nodes.add("hu-omap"); nodes.add(cur); }
        else if (cur.startsWith("hu-omap")) { nodes.add(cur); nodes.add("hu-jacinto"); }
        else nodes.add(cur);

        StringBuilder rep = new StringBuilder();
        rep.append("hmi-who-sends 보고서 (SSH 노드: ").append(cur).append(")\n\n");
        for (String node : nodes) {
            String pre = node.equals(cur) ? "" : "on -f " + node + " ";
            say("· " + node + ": 정보 수집 중 (최대 4분, 읽기만 함)…");
            rep.append("################ node ").append(node).append(" ################\n");
            try {
                HuShell.Result w = hu.exec(wrap(pre, "cat > " + SCRIPT), script, null, 0, 60000);
                if (!w.ok()) { rep.append("스크립트 올리기 실패: ").append(text(w)).append("\n\n"); say("· " + node + ": 올리기 실패"); continue; }
                HuShell.Result r = exec(wrap(pre, "(ksh " + SCRIPT + " " + OUT + " || sh " + SCRIPT + " " + OUT + ") 2>&1"), 240000);
                String out = text(r);
                rep.append(out).append("\n");
                // 스크립트가 실제로 쓴 폴더(hu-jacinto 는 /tmp 에 폴더를 못 만들어 /dev/shmem 등으로 감)
                String dir = OUT;
                for (String ln : out.split("\n")) {
                    ln = ln.trim();
                    if (ln.startsWith("OUTDIR=") && ln.length() > 7 && ln.substring(7).matches("[A-Za-z0-9_/.-]+")) dir = ln.substring(7);
                }
                HuShell.Result d = exec(wrap(pre, "cd " + q(dir) + " 2>/dev/null && for f in *; do echo \"===== $f\"; cat \"$f\"; done; "
                        + "cd /; rm -rf " + q(dir) + " " + SCRIPT), 180000);
                rep.append(utf8(d)).append("\n\n");
                say("· " + node + ": 완료");
            } catch (HuShell.Disconnected e) {
                throw e;
            } catch (IOException e) {
                rep.append("실패: ").append(e.getMessage()).append("\n\n");
                say("· " + node + ": 실패 — " + e.getMessage());
            }
        }
        return rep.toString();
    }
}
