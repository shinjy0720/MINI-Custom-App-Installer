package com.evo6.minihud.core;

import java.io.IOException;

/**
 * ADAS 실차 신호 캡쳐 — GPS 위치/속도 + KAFAS/SLI 제한속도·표지가 유닛 어디(PPS/shmem)서 나오는지 특정.
 *
 * 게이지 진단과 같은 방식(셸 명령을 조립해 hu-omap 에서 실행, 분할노드면 on -f 로 진입). QNX SDP 불필요.
 *  - scan():        PPS(/pps,/var/iap/pps)·/dev/shmem 에서 위치/속도/제한/표지 후보를 나열.
 *  - startLog(sec): 후보를 0.5s 간격으로 /tmp/adas_cap.log 에 백그라운드로 덤프(주행 중 끊겨도 유닛에 계속 쌓임).
 *  - fetchLog():    쌓인 로그를 받아 반환(주행 후). 로그의 변화 패턴으로 신호를 특정 → adas-feed.sh 에 꽂음.
 *
 * 유닛(hu-omap)에는 find/sed/sort/tr/cut/awk/basename 이 없다(실차 2026-12-10: 후보가 비어 캡쳐 로그 0줄). 그래서 셸 조각은
 * ksh 글롭·case·read·typeset 만 쓴다(grep/wc/cat/ls 는 있음).
 */
public final class AdasCaptureEngine extends HuEngine {
    public static final String LOG_PATH = "/tmp/adas_cap.log";
    // 위치/속도/제한속도/표지/구간/카파스 이름 패턴
    private static final String[] PAT = {
        "pos", "gps", "gnss", "nav", "loc", "coord", "lat", "lon", "head", "course", "speed", "veloc",
        "limit", "sli", "sign", "kafas", "rsd", "traffic", "section", "camera", "nmea", "location" };
    /** 후보를 찾는 위치(글롭, 깊이 3~4단계). */
    private static final String GLOBS =
        "/pps/* /pps/*/* /pps/*/*/* /pps/*/*/*/* /pps/*/*/*/*/* /pps/*/*/*/*/*/* /var/iap/pps/* /var/iap/pps/*/* /var/iap/pps/*/*/* "
      + "/var/pps/* /var/pps/*/* /var/pps/*/*/* /dev/shmem/*";

    /** 백그라운드 로거의 프로세스 번호(캡쳐 중지에 씀). */
    private static final String PID_PATH = "/tmp/adas_cap.pid";
    /** 로그 상한(RAM /tmp): 넘으면 로거가 스스로 멈춘다. */
    private static final long LOG_MAX_BYTES = 8L * 1024 * 1024;

    public AdasCaptureEngine(ShellExec hu, Log log) { super(hu, log, 120000); }

    private HuShell.Result sh(String inner, int timeoutMs) throws IOException { return omap(inner, timeoutMs); }

    /** NBT Evo 노드 확인 → on 접두사 결정(다른 노드면 그대로 시도). */
    public void detectNode() throws IOException { detectEvoNode(false, false); }

    /** 후보 목록을 $cands 에 만드는 셸 조각(글롭 + 소문자 이름 case 매칭). */
    static String candExpr() {
        StringBuilder c = new StringBuilder();
        for (String w : PAT) {
            if (c.length() > 0) c.append('|');
            c.append('*').append(w).append('*');
        }
        return "cands=''; for f in " + GLOBS + "; do [ -f \"$f\" ] || continue; typeset -l lf; lf=\"$f\"; "
             // 미디어 목록·소리·음성사전 파일은 이름이 걸려도 뺌(실차 스캔: composers, klong.wav)
             + "case \"$lf\" in *.wav|*.eco|*.composers|*.albums|*.artists|*.titles|*.genres|*.media|*.videos|*.uuid|*.log) continue ;; esac; "
             + "case \"$lf\" in " + c + ") set -- `ls -l \"$f\" 2>/dev/null`; "
             // 큰 바이너리(shmem)는 빼고(read 가 한 줄에 MB 를 읽을 수 있음), PPS 객체는 크기 0~수 KB
             + "[ \"${5:-0}\" -le 65536 ] 2>/dev/null && cands=\"$cands $f\" ;; esac; done";
    }

    /** 후보 스캔(정차 중). PPS 루트 + 이름매칭 후보 + shmem 목록을 텍스트로 반환. */
    public String scan() throws IOException {
        detectNode();
        say("ADAS 후보 스캔 중…");
        String s =
            "echo '== PPS roots =='; for d in /pps /var/iap/pps /var/pps; do [ -d \"$d\" ] && { echo \"[$d]\"; ls \"$d\" 2>/dev/null; }; done; "
          + "echo; echo '== name-matched candidates =='; " + candExpr() + "; n=0; for f in $cands; do echo \"$f\"; n=$((n+1)); done; "
          + "echo \"(후보 $n 개)\"; echo; echo '== /dev/shmem =='; ls /dev/shmem 2>/dev/null";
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
            candExpr() + "; : > " + LOG_PATH + "; n=0; for f in $cands; do n=$((n+1)); done; "
          + "echo \"# 후보 $n 개:$cands\" >> " + LOG_PATH + "; "
          // date +%s 나 소수 sleep 이 없을 수 있어 반복 횟수로 시간을 잰다(0.5s 가 안 되면 1s 간격)
          + "( trap '' HUP; if sleep 0.5 2>/dev/null; then max=$((" + secs + " * 2)); else max=" + secs + "; fi; i=0; "
          +   "while [ $i -lt $max ]; do ts=`date +%s 2>/dev/null`; case \"$ts\" in ''|*%*) ts=t$i ;; esac; "
          +     "for f in $cands; do v=''; k=0; while [ $k -lt 12 ] && read -r l; do v=\"$v $l\"; k=$((k+1)); done < \"$f\"; "
          +       "echo \"$ts  $f $v\" >> " + LOG_PATH + "; done; "
          // 상한을 넘으면 멈춤(RAM 보호)
          +     "[ `wc -c < " + LOG_PATH + " 2>/dev/null || echo 0` -gt " + LOG_MAX_BYTES + " ] && break; "
          // 표준입력까지 끊어야 on -f hu-omap 이 백그라운드를 기다리지 않고 바로 돌아온다(실차 2026-12-10: 시작이 시간 초과)
          +     "sleep 0.5 2>/dev/null || sleep 1; i=$((i+1)); done; rm -f " + PID_PATH + " ) </dev/null >/dev/null 2>&1 & "
          + "echo $! > " + PID_PATH + "; echo \"started pid $! (후보 $n 개)\"";
        String out;
        try {
            out = text(sh(inner, 20000));
        } catch (IOException e) {
            if (e instanceof HuShell.Disconnected) throw e;
            // on -f 가 백그라운드 로거를 기다리며 안 돌아와도 로거는 이미 돌고 있을 수 있다 → 번호 파일로 확인
            String p = text(sh("cat " + PID_PATH + " 2>/dev/null; read -r l < " + LOG_PATH + " 2>/dev/null && echo \"$l\"; true", 20000));
            if (p.trim().isEmpty()) throw e;
            out = "started (" + p.trim().replace('\n', ' ') + ")";
        }
        say("캡쳐 시작(" + secs + "초): " + out + " — 지금 주행하세요(정차→출발→제한속도구간→구간단속 시작/끝). 끝나면 '캡쳐 로그 받기'.");
    }

    /** 캡쳐 중지(백그라운드 로거 종료). */
    public void stopLog() throws IOException {
        detectNode();
        // 로거는 이름 없는 서브셸이라 ps 로 "adas_cap" 을 찾을 수 없었다 → 시작할 때 적어 둔 번호로 끈다
        sh("p=`cat " + PID_PATH + " 2>/dev/null`; [ -n \"$p\" ] && kill $p 2>/dev/null; rm -f " + PID_PATH + "; true", 30000);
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
