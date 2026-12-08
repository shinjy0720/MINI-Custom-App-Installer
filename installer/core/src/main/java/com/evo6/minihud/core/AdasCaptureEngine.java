package com.evo6.minihud.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * ADAS 실차 신호 캡쳐 — GPS 위치/속도 + KAFAS/SLI 제한속도·표지가 유닛 어디(PPS/shmem)서 나오는지 특정.
 *
 * 게이지 진단과 같은 방식(셸 명령을 조립해 hu-omap 에서 실행, 분할노드면 on -f 로 진입). QNX SDP 불필요.
 *  - scan():        PPS(/pps,/var/iap/pps)·/dev/shmem 에서 위치/속도/제한/표지 후보를 나열.
 *  - startLog(sec): 후보를 0.5s 간격으로 /tmp/adas_cap.log 에 백그라운드로 덤프(주행 중 끊겨도 유닛에 계속 쌓임).
 *  - fetchLog():    쌓인 로그를 받아 반환(주행 후). 로그의 변화 패턴으로 신호를 특정 → adas-feed.sh 에 꽂음.
 */
public final class AdasCaptureEngine {
    public static final String LOG_PATH = "/tmp/adas_cap.log";
    // 위치/속도/제한속도/표지/구간/카파스 이름 패턴
    private static final String PAT =
        "pos|posi|gps|gnss|nav|loc|coord|lat|lon|head|course|speed|veloc|limit|sli|sign|kafas|rsd|traffic|section|camera";

    public interface Log { void line(String s); }

    private final ShellExec hu;
    private final Log log;
    private String on = "";   // "" (hu-omap 직접) 또는 "on -f hu-omap "

    public AdasCaptureEngine(ShellExec hu, Log log) {
        this.hu = hu;
        this.log = log == null ? s -> {} : log;
    }

    private void say(String s) { log.line(s); }
    private static String q(String s) { return HuShell.q(s); }

    private static String text(HuShell.Result r) {
        String o = r.out == null ? "" : new String(r.out, StandardCharsets.UTF_8);
        String e = r.err == null ? "" : r.err;
        return (o + (e.isEmpty() ? "" : "\n" + e)).trim();
    }

    private HuShell.Result sh(String inner, int timeoutMs) throws IOException {
        String cmd = on.isEmpty() ? inner : "on -f hu-omap /bin/sh -c " + q(inner);
        return hu.exec(cmd + " 2>&1", null, null, 0, timeoutMs);
    }

    /** NBT Evo 노드 확인 → on 접두사 결정(게이지/HUD 엔진과 동일). */
    public void detectNode() throws IOException {
        HuShell.Result r = hu.exec("uname -s; uname -n", null, null, 0, 60000);
        String[] ln = text(r).split("\n");
        String node = ln.length > 1 ? ln[1].trim() : "";
        if (node.startsWith("hu-omap")) { on = ""; say("노드: hu-omap (직접)"); }
        else if (node.startsWith("hu-jacinto")) { on = "on -f hu-omap "; say("노드: hu-jacinto → on -f hu-omap"); }
        else say("노드: '" + node + "' (예상과 다름 — 그대로 시도)");
    }

    // 후보 목록을 만드는 셸 조각(PPS 트리 + shmem, 이름 매칭).
    private String candExpr() {
        return "cands=`for d in /pps /var/iap/pps /var/pps; do [ -d \"$d\" ] && find \"$d\" -type f 2>/dev/null; done | grep -iE '" + PAT + "'; "
             + "ls -1 /dev/shmem 2>/dev/null | grep -iE '" + PAT + "' | sed 's|^|/dev/shmem/|'`";
    }

    /** 후보 스캔(정차 중). PPS 루트 + 이름매칭 후보 + shmem 일부를 텍스트로 반환. */
    public String scan() throws IOException {
        detectNode();
        say("ADAS 후보 스캔 중…");
        String s =
            "echo '== PPS roots =='; for d in /pps /var/iap/pps /var/pps; do [ -d \"$d\" ] && { echo \"[$d]\"; ls -1 \"$d\" 2>/dev/null | sed -n 1,40p; }; done; "
          + "echo; echo '== name-matched candidates =='; " + candExpr() + "; echo \"$cands\" | sort -u; "
          + "echo; echo '== /dev/shmem =='; ls -1 /dev/shmem 2>/dev/null | sed -n 1,60p";
        String out = text(sh(s, 120000));
        say("스캔 완료.");
        return out;
    }

    /** 백그라운드 로깅 시작(주행 전에 누르고 주행). secs 초 동안 0.5s 간격 덤프. */
    public void startLog(int secs) throws IOException {
        if (secs < 10) secs = 10;
        if (secs > 1800) secs = 1800;
        detectNode();
        String inner =
            candExpr() + "; : > " + LOG_PATH + "; "
          + "( end=$((`date +%s` + " + secs + ")); "
          +   "while [ \"`date +%s`\" -lt \"$end\" ]; do ts=`date +%s`; "
          +     "for f in $cands; do v=`cat \"$f\" 2>/dev/null | tr '\\n' ' ' | cut -c1-200`; echo \"$ts  $f  $v\" >> " + LOG_PATH + "; done; "
          +     "sleep 0.5; done ) >/dev/null 2>&1 & echo started pid $!";
        String out = text(sh(inner, 60000));
        say("캡쳐 시작(" + secs + "초): " + out + " — 지금 주행하세요(정차→출발→제한속도구간→구간단속 시작/끝). 끝나면 '캡쳐 로그 받기'.");
    }

    /** 캡쳐 중지(백그라운드 로거 종료). */
    public void stopLog() throws IOException {
        detectNode();
        sh("for p in `ps -A 2>/dev/null | grep adas_cap | grep -v grep | awk '{print $1}'`; do kill $p 2>/dev/null; done; true", 30000);
        say("캡쳐 중지 요청(로그는 그대로 남아 있음).");
    }

    /** 쌓인 캡쳐 로그를 받아 반환(주행 후). */
    public String fetchLog() throws IOException {
        detectNode();
        String out = text(sh("wc -l " + LOG_PATH + " 2>/dev/null; echo '----'; cat " + LOG_PATH + " 2>/dev/null", 120000));
        if (out.isEmpty()) { say("로그가 비었습니다 — 먼저 '캡쳐 시작' 후 주행하세요."); }
        else say("캡쳐 로그 회수 완료.");
        return out;
    }
}
