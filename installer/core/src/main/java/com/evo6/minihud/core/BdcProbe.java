package com.evo6.minihud.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Map;
import java.util.TreeMap;

/**
 * BDC 읽기 (12/19, 엠비언트 라이트 색 조사): MINI F5x BDC(바디 도메인 컨트롤러, 진단 주소 0x40)의 코딩 데이터와 상태 값을
 * UDS ReadDataByIdentifier(0x22)로만 읽어 글로 남긴다. 쓰기(0x2E)·코딩·루틴은 보내지 않는다(세션 바꾸기 0x10 03 과
 * TesterPresent 0x3E 만 더 씀 — 둘 다 아무것도 바꾸지 않음).
 *
 * 쓰는 법: 시동(또는 ACC) 켠 채 천장 토글로 엠비언트 색을 하나 고른 뒤 누르고, 다른 색으로 바꿔 한 번 더 — 두 파일의 차이로
 * '지금 몇 번째 색' 값과 색 목록(RGB) 자리를 찾는다.
 *
 * 3.2.20: 헤드유닛(진단 주소 0x63)의 코딩 데이터(0x3000-0x3FFF)도 같은 방법으로 읽고, 헤드유닛 파일 중 엠비언트 이름이 든
 * 설정·코딩 파일을 찾아 그 줄을 남긴다(SSH 로 읽기만). BMW 코딩에서 엠비언트 항목이 헤드유닛에도 있어서(메뉴·모드 연결).
 * 게이트웨이 연결이 안 돼도 헤드유닛 파일 부분은 한다.
 *
 * 연결: 폰/PC 가 차 ENET 링크에 있으면 게이트웨이(HSFZ 6801)에 직접, 아니면 헤드유닛 SSH 를 거쳐(direct-tcpip).
 * 12/20 실차: 게이트웨이 주소를 저장해 두지 않아 직접 연결을 건너뛰었고, 헤드유닛 경유는 'channel is not opened'(MINI 게이트웨이는
 * 헤드유닛 쪽에서 6801 을 안 받음 — 게이지도 그래서 MOST 로 읽음)로 실패했다. 그래서 주소가 비어 있으면 폰/PC 가 있는 차 네트워크
 * (ENET 케이블·무선 OBD)에 HSFZ 차량 식별 브로드캐스트(UDP 6811)를 보내 게이트웨이를 찾아 직접 붙는다.
 * HSFZ: [길이 4B][제어 2B: 0x0001 진단][보낸 쪽 F4][받는 쪽 40][UDS]. 게이트웨이는 먼저 0x0002(받음)로 되돌려 주고, 그다음 답.
 */
public final class BdcProbe {
    public interface Opener { Socket open(String host, int port, int timeoutMs) throws IOException; }

    static final int BDC = 0x40, HU = 0x63, TESTER = 0xF4, PORT = 6801;
    private int ecu = BDC;           // 지금 묻는 제어기(BDC, 그다음 헤드유닛)
    private final HuShell hu;
    private final HuEngine.Log log;
    private InputStream in;
    private OutputStream out;
    private long lastTp;
    private boolean extended;

    public BdcProbe(HuShell hu, HuEngine.Log log) { this.hu = hu; this.log = log; }

    /** iDrive 게이지(MINIAmbient 패키지)의 엠비언트 조사 도구 — 헤드유닛 MOST 진단 통로로 읽기만 함. */
    static final String TOOL = "/var/opt/hmi/data/ID5/Plugins/MINIAmbient/ambient-bdc-qnx";
    /** 12/22 (실차: SSH 로 띄우면 'no DSI library'): 게이지 수집기를 HMI 가 띄울 때와 같은 라이브러리 경로(diagnostic_worker.h launch). */
    static final String TOOL_ENV = "LD_LIBRARY_PATH=/lib:/usr/lib:/boot/lib:/opt/sys/lib:/opt/hmi/lib ";

    /**
     * 12/21 실차: NBT Evo 헤드유닛은 노드가 둘이라 SSH 는 hu-jacinto 에 붙고 iDrive 화면·게이지 플러그인(/var/opt/hmi/data/ID5)과
     * MOST 는 hu-omap 에 있다. 조사 도구·그 기록(/dev/shmem 은 노드마다 따로)·헤드유닛 파일 찾기는 hu-omap 에서 해야 한다
     * (예전에는 jacinto 에서 찾아 '도구 없음'이라고 잘못 알림). 지금 노드가 hu-omap 이면 그대로.
     */
    private HuShell om;
    private HuShell omap() throws IOException {
        if (om == null) {
            String node = HuEngine.text(hu.exec("uname -n", 15000)).trim();
            om = node.startsWith("hu-jacinto") ? hu.onNode("hu-omap") : hu;
            say("  (헤드유닛 노드: " + (node.isEmpty() ? "?" : node) + (om != hu ? " → hu-omap 에서 실행" : "") + ")");
        }
        return om;
    }

    private boolean hasTool() throws IOException {
        return HuEngine.text(omap().exec("[ -x " + TOOL + " ] && echo yes || echo no", 15000)).trim().startsWith("yes");
    }

    /*
     * 12/22 (실차 bdc-probe-20261222-185831): NBT Evo 헤드유닛(hu-omap)에는 head·tail 이 없다("/bin/sh: head: cannot execute") —
     * 도구가 남긴 결과를 못 가져와 MOST 통로 결과가 통째로 빠졌다. 파일은 셸(ksh) 내장 while read / print 로만 읽는다.
     */
    /** 앞 max 줄(head -n max 대신). */
    static String firstLines(String path, int max) {
        return "[ -f " + path + " ] && { n=0; while IFS= read -r l; do n=$((n+1)); [ $n -gt " + max + " ] && break; print -r -- \"$l\"; done < " + path + "; }";
    }

    /** 마지막 줄, 파일이 없으면 '(none)'(tail -n 1 대신). */
    static String lastLine(String path) {
        return "if [ -f " + path + " ]; then l=; while IFS= read -r x; do l=$x; done < " + path + "; print -r -- \"$l\"; else print '(none)'; fi";
    }

    /** 헤드유닛 파일 하나를 보고서에 붙임(빈 줄 빼고 최대 max 줄). 붙인 줄 수. */
    private int append(StringBuilder r, String path, int max) throws IOException {
        String all = HuEngine.text(omap().exec(firstLines(path, max + 1), 60000));
        int n = 0;
        for (String l : all.split("\n")) {
            if (l.trim().isEmpty()) continue;
            if (++n > max) { r.append("# … ").append(max).append("줄 넘음, 나머지 생략\n"); break; }
            r.append(l).append('\n');
        }
        return n;
    }

    private void say(String s) { if (log != null) log.line(s); }

    /** directGw: 앱에 저장된 게이트웨이 주소(없으면 ""), opener: 폰/PC 쪽 소켓(그 네트워크로). */
    public String run(String directGw, Opener opener) throws IOException { return run(directGw, opener, null); }

    /** binder: 게이트웨이 찾기 브로드캐스트를 차 쪽 네트워크로 보내게(안드로이드: 그 Wi-Fi 에 묶음), 없으면 null. */
    public String run(String directGw, Opener opener, NbtInstallEngine.SocketBinder binder) throws IOException {
        HuDiag.enter("BDC 읽기");
        StringBuilder r = new StringBuilder();
        Socket sock = null;
        HuShell.Tunnel tun = null;
        try {
            r.append("# BDC·헤드유닛 읽기 (엠비언트 조사) ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())).append('\n');
            r.append("# 읽기만: 0x22 ReadDataByIdentifier, 0x10 03 세션, 0x3E TesterPresent. 쓰기 없음.\n");
            String how = null;
            if ((directGw == null || directGw.isEmpty()) && opener != null && hu != null) {
                say("게이트웨이 주소가 없어 차 네트워크에서 찾는 중(3초)…");
                String found = NbtInstallEngine.findGateway(hu.host, 3000, binder);
                if (found != null) {
                    directGw = found;
                    r.append("# 게이트웨이 자동 찾기: ").append(found).append('\n');
                    say("  게이트웨이 찾음: " + found);
                } else {
                    r.append("# 게이트웨이 자동 찾기: 응답 없음 (폰/PC 가 ENET 케이블이나 무선 OBD 로 차에 붙어 있는지 확인)\n");
                    say("  게이트웨이를 찾지 못했습니다 — 헤드유닛을 거쳐 시도합니다.");
                }
            }
            if (directGw != null && !directGw.isEmpty() && opener != null) {
                try {
                    sock = opener.open(directGw, PORT, 3000);
                    sock.setSoTimeout(0);
                    in = sock.getInputStream();
                    out = sock.getOutputStream();
                    how = "직접 " + directGw + ":" + PORT;
                } catch (IOException e) {
                    say("  게이트웨이 직접 연결 실패(" + directGw + "): " + e.getMessage() + " — 헤드유닛을 거쳐 시도합니다.");
                }
            }
            try {
                if (how == null) {
                    if (hu == null || !hu.alive()) throw new IOException("헤드유닛에 연결되어 있지 않습니다.");
                    // 12/20: 기본값 169.254.21.3 하나만 시도하다 실패했다(그 주소에 장치가 없을 수 있음). 헤드유닛의 네트워크 정보를
                    // 남기고, 넣은 주소·설정 파일 주소·헤드유닛 ARP 표의 이웃을 차례로 6801 에 시도한다.
                    java.util.LinkedHashSet<String> cand = new java.util.LinkedHashSet<>();
                    if (directGw != null && !directGw.isEmpty()) cand.add(directGw);
                    cand.add(huGateway());
                    java.util.List<String> nets = new java.util.ArrayList<>();
                    cand.addAll(huNeighbours(r, nets));
                    String gw = null;
                    StringBuilder tried = new StringBuilder();
                    for (String c : cand) {
                        try {
                            tun = hu.openTcp(c, PORT, 3000);
                            gw = c;
                            break;
                        } catch (IOException e) {
                            tried.append("#   ").append(c).append(":").append(PORT).append(" → ").append(e.getMessage().replaceAll(".*: ", "")).append('\n');
                        }
                    }
                    if (tried.length() > 0) r.append("# 헤드유닛 경유 시도:\n").append(tried);
                    if (gw == null && !nets.isEmpty()) {   // 12/21: 헤드유닛 내부 차량 이더넷(예: vlan73 160.48.199.x/25) 전체를 6801 로
                        gw = scanNets(r, nets);
                        if (gw != null) tun = hu.openTcp(gw, PORT, 5000);
                    }
                    if (gw == null) {
                        // 헤드유닛 SSH 가 중계 자체를 막는지: 헤드유닛 자기 SSH(127.0.0.1:22)로 시험
                        String self;
                        try { hu.openTcp("127.0.0.1", 22, 3000).close(); self = "중계 자체는 됨(헤드유닛 SSH 에 닿음) → 게이트웨이 주소를 못 찾은 것"; }
                        catch (IOException e) { self = "중계 자체가 막혀 있음(헤드유닛 SSH 가 거절) → 이 길로는 안 됨"; }
                        r.append("# 헤드유닛 중계 시험: ").append(self).append('\n');
                        throw new IOException("헤드유닛을 거쳐 게이트웨이(6801)에 닿는 주소를 찾지 못했습니다 (" + cand.size() + "곳 시도, " + self + ")");
                    }
                    in = tun.in;
                    out = tun.out;
                    how = "헤드유닛 경유 " + gw + ":" + PORT;
                }
                r.append("# 연결: ").append(how).append('\n');
                say("BDC 읽기: " + how + " — 읽기만 합니다(BDC·헤드유닛 합쳐 4~8분).");
                ident(r);
                int pos = scan(r, 0x3000, 0x3FFF, "코딩 데이터 (0x3000-0x3FFF)");
                if (pos == 0) {  // nothing in the default session: the extended one (read-only too) and once more
                    if (session3(r)) scan(r, 0x3000, 0x3FFF, "코딩 데이터 (0x3000-0x3FFF, 확장 세션)");
                }
                scan(r, 0xD000, 0xDFFF, "상태 값 (0xD000-0xDFFF)");
                if (extended) request(new byte[]{0x10, 0x01}, 1000, null);  // back to the default session
                // 헤드유닛 코딩(0x63) — 같은 연결, 읽기만
                ecu = HU; extended = false;
                r.append("\n# ---- 헤드유닛(0x63) ----\n");
                say("헤드유닛 코딩 읽기(읽기만)…");
                ident(r);
                if (scan(r, 0x3000, 0x3FFF, "헤드유닛 코딩 데이터 (0x3000-0x3FFF)") == 0 && session3(r))
                    scan(r, 0x3000, 0x3FFF, "헤드유닛 코딩 데이터 (0x3000-0x3FFF, 확장 세션)");
                if (extended) request(new byte[]{0x10, 0x01}, 1000, null);
            } catch (IOException e) {
                r.append("# 게이트웨이(진단) 읽기 실패: ").append(e.getMessage()).append('\n');
                say("  게이트웨이 직접 읽기 실패: " + e.getMessage());
                viaGaugeTool(r);   // 12/20: 헤드유닛 안 MOST 진단 통로로(게이지 수집기가 엔진 값을 읽는 길)
            }
            huFiles(r);
            r.append("# 끝\n");
            say("BDC·헤드유닛 읽기 끝.");
            return r.toString();
        } finally {
            if (sock != null) try { sock.close(); } catch (IOException ignored) {}
            if (tun != null) tun.close();
            HuDiag.exit();
        }
    }

    /** 헤드유닛 파일 중 이름이나 내용에 엠비언트가 든 설정·코딩 파일을 찾아 그 줄만(읽기만, 최대 400줄). */
    private void huFiles(StringBuilder r) {
        r.append("\n## 헤드유닛 파일 (엠비언트·코딩)\n");
        if (hu == null || !hu.alive()) { r.append("# 헤드유닛에 연결되어 있지 않음 — 건너뜀\n"); return; }
        say("헤드유닛 파일에서 엠비언트 설정 찾는 중(읽기만, 1~2분)…");
        String cmd = "for d in /opt/conf /opt/sys/etc /etc /var/opt/sys /var/opt/hmi/data /opt/hmi/ID5/data/ro /var/opt/conf; do "
                + "[ -d $d ] || continue; "
                + "find $d -type f -size -600 \\( -name '*cafd*' -o -name '*CAFD*' -o -name '*cod*' -o -name '*Cod*' -o -name '*COD*' -o -name '*mbien*' -o -name '*MBIEN*' -o -name '*ight*' \\) -print 2>/dev/null | while read f; do echo \"NAME $f\"; done; "
                + "find $d -type f -size -600 2>/dev/null | while read f; do grep -i -l -e ambien -e AMBI_ -e ambiente \"$f\" 2>/dev/null; done | while read f; do "
                + "echo \"### $f\"; grep -i -n -e ambien -e AMBI_ -e ambiente \"$f\" 2>/dev/null; done; done; echo END";
        try {
            HuShell.Result res = omap().exec(cmd, 150000);
            String[] lines = HuEngine.text(res).split("\n");
            int n = 0;
            for (String l : lines) {
                if (l.trim().isEmpty() || l.trim().equals("END")) continue;
                if (++n > 400) { r.append("# … 400줄 넘음, 나머지 생략\n"); break; }
                r.append(l.length() > 300 ? l.substring(0, 300) + "…" : l).append('\n');
            }
            if (n == 0) r.append("# 찾은 것 없음\n");
        } catch (IOException e) {
            r.append("# 헤드유닛 파일 찾기 실패: ").append(e.getMessage()).append('\n');
        }
    }

    /**
     * 12/20: 게이트웨이에 닿지 못하면 iDrive 게이지(gauge-v41~)의 엠비언트 조사 도구(MINIAmbient/ambient-bdc-qnx)를 헤드유닛에서
     * 돌린다 — 게이지 수집기가 엔진 값을 읽는 헤드유닛 MOST 진단 통로(06.f0)로 UDS 22 만. 결과는 /dev/shmem/mini-ambient-bdc.log,
     * 'bdc read: done' 으로 끝. 읽기만. 최대 50분 기다린다.
     */
    private void viaGaugeTool(StringBuilder r) {
        r.append("\n## 헤드유닛 MOST 진단 통로로 읽기 (iDrive 게이지 gauge-v41 이상의 ambient-bdc-qnx)\n");
        if (hu == null || !hu.alive()) { r.append("# 헤드유닛에 연결되어 있지 않음 — 건너뜀\n"); return; }
        final String log = "/dev/shmem/mini-ambient-bdc.log";
        try {
            if (!hasTool()) {
                r.append("# 도구 없음 — iDrive 게이지를 gauge-v41 이상으로 설치(업데이트)해야 합니다\n");
                say("  iDrive 게이지 패키지에 조사 도구가 없습니다 — iDrive 게이지를 최신(gauge-v41 이상)으로 설치한 뒤 다시 해 주세요.");
                return;
            }
            // 12/22: 지난 실행의 결과가 RAM 에 남아 있으면(재부팅 전) 먼저 붙인다 — 결과를 못 가져온 예전 앱으로 돌린 것도 살림
            r.append("### 지난 실행 결과 (헤드유닛 RAM, 재부팅 전까지 남음)\n");
            if (append(r, log, 6000) == 0) r.append("# (없음)\n");
            r.append("### 이번 실행\n");
            say("헤드유닛 안 MOST 진단 통로로 읽기 시작(읽기만, 10~30분 — 그동안 iDrive 게이지 화면은 열지 마세요)…");
            // 표준입력까지 끊어야 on -f hu-omap 이 백그라운드를 기다리지 않고 바로 돌아온다(AdasCaptureEngine 과 같음)
            omap().exec("slay -f ambient-bdc-qnx >/dev/null 2>&1; rm -f " + log + "; " + TOOL_ENV + TOOL + " </dev/null > " + log + " 2>&1 & echo started", 20000);
            long start = System.currentTimeMillis(), lastSay = 0;
            boolean done = false;
            String last = "";
            while (System.currentTimeMillis() - start < 50 * 60_000L) {
                try { Thread.sleep(5000); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
                String t = HuEngine.text(omap().exec(lastLine(log), 15000)).trim();
                if (t.contains("bdc read: done")) { done = true; break; }
                if (!t.equals(last) && System.currentTimeMillis() - lastSay > 30000) {
                    say("  " + t);
                    lastSay = System.currentTimeMillis();
                }
                last = t;
            }
            int n = append(r, log, 6000);
            if (n == 0) r.append("# 도구가 아무것도 쓰지 않음(실행 안 됨?)\n");
            if (!done) r.append("# (끝까지 못 함 — 여기까지)\n");
            say(done ? "  헤드유닛 MOST 진단 통로 읽기 끝." : "  헤드유닛 MOST 진단 통로 읽기를 끝까지 못 했습니다.");
        } catch (IOException e) {
            r.append("# MOST 진단 통로 읽기 실패: ").append(e.getMessage()).append('\n');
        } finally {
            try { omap().exec("slay -f ambient-bdc-qnx >/dev/null 2>&1; echo ok", 15000); } catch (IOException ignored) { }
        }
    }

    /**
     * 12/21: 천장 토글 시험 — 헤드유닛에서 iDrive 게이지의 ambient-bdc-qnx watch(MOST C0.0A 앰비언트 색 CD0 후보, Get 만)와
     * sloginfo -w(시스템 로그), tcpdump(있으면, SSH 빼고)를 함께 돌리고, 그동안 운전자가 천장 토글을 눌러 바뀌는 값을 찾는다. 읽기만.
     * 10초마다 경과 시간을 앱 로그에 남겨 누른 시각과 맞출 수 있게 한다.
     */
    /**
     * 12/22 (사용자 승인): BDC 같은 값 다시 쓰기 시험 — 3076(엠비언트 색 표)을 읽고, 10 03 에서 읽은 바이트를 그대로 2E 로 써 보고 다시 읽음.
     * 값이 같으니 받아들여져도 차는 그대로; 거절 코드가 쓰기에 필요한 절차를 알려 줌. 코딩 지우기·보안 인증·서명은 하지 않음.
     * iDrive 게이지 gauge-v50 이상의 ambient-bdc-qnx rewrite 가 필요.
     */
    public String rewriteTest() throws IOException {
        if (hu == null || !hu.alive()) throw new IOException("헤드유닛에 연결되어 있지 않습니다.");
        HuDiag.enter("BDC 같은 값 다시 쓰기 시험");
        try {
            final String w = "/dev/shmem/mini-ambient-rewrite.log";
            if (!hasTool())
                throw new IOException("iDrive 게이지 패키지에 조사 도구가 없습니다 — iDrive 게이지를 최신(gauge-v50 이상)으로 설치해 주세요.");
            StringBuilder r = new StringBuilder();
            r.append("# BDC 같은 값 다시 쓰기 시험 (3076) ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())).append('\n');
            r.append("# 읽기 → 10 03 → 읽은 바이트를 그대로 2E → 다시 읽기. 코딩 지우기·보안 인증·서명 없음\n");
            omap().exec("slay -f ambient-bdc-qnx >/dev/null 2>&1; rm -f " + w + "; " + TOOL_ENV + TOOL + " rewrite 40 3076 </dev/null > " + w + " 2>&1 &"
                    + " echo started", 20000);
            say("BDC 같은 값 다시 쓰기 시험 중(1분 안쪽)…");
            long start = System.currentTimeMillis();
            boolean done = false;
            while (System.currentTimeMillis() - start < 120_000) {
                try { Thread.sleep(3000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
                if (HuEngine.text(omap().exec(lastLine(w), 15000)).contains("rewrite: done")) { done = true; break; }
            }
            if (!done) { omap().exec("slay -f ambient-bdc-qnx >/dev/null 2>&1", 10000); r.append("# 2분 안에 안 끝나서 멈춤\n"); }
            if (append(r, w, 200) == 0) r.append("# (기록 없음)\n");
            String res = r.toString();
            say(res.contains("WRITE ACCEPTED") ? "결과: BDC 가 같은 값 쓰기를 받아들였어요." : res.contains("refused") ? "결과: BDC 가 쓰기를 거절했어요(코드는 파일에)." : "결과: 파일을 보내 주세요.");
            return res;
        } finally { HuDiag.exit(); }
    }

    /**
     * 12/23 (사용자 승인): 엠비언트 색 런타임 쓰기 시험 — 두 로그 비교로 '살아있는 색'으로 확인된 DA5F(존별 색 표)에
     * 테스트 색을 써 보고 되읽어, 받아들여지는지·유지되는지·보안(27)이 필요한지 본다. 직접 게이트웨이(6801) 또는 헤드유닛 경유.
     * 되돌릴 수 있음: 끝에 원래 값을 다시 쓰고, 재시동하면 완전 원복. 코딩 지우기·27 보안 인증·서명은 하지 않는다.
     * 색 바이트(각 10바이트 항목의 1~3번)만 바꾸고 존 id·파라미터·종단 블록은 그대로 둔다.
     */
    public String writeTestDa5f(String directGw, Opener opener, NbtInstallEngine.SocketBinder binder) throws IOException {
        HuDiag.enter("엠비언트 색 쓰기 시험");
        StringBuilder r = new StringBuilder();
        Socket sock = null; HuShell.Tunnel tun = null;
        try {
            r.append("# 엠비언트 색 런타임 쓰기 시험 (DA5F) ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())).append('\n');
            r.append("# DA5F 읽기 → 테스트색 2E/2F 쓰기 → 되읽기 → 원복. 코딩 지우기·27 보안 인증·서명 없음.\n");
            String how = null;
            if ((directGw == null || directGw.isEmpty()) && opener != null && hu != null) {
                String found = NbtInstallEngine.findGateway(hu.host, 3000, binder);
                if (found != null) { directGw = found; r.append("# 게이트웨이 자동 찾기: ").append(found).append('\n'); }
            }
            if (directGw != null && !directGw.isEmpty() && opener != null) {
                try { sock = opener.open(directGw, PORT, 3000); sock.setSoTimeout(0); in = sock.getInputStream(); out = sock.getOutputStream(); how = "직접 " + directGw + ":" + PORT; }
                catch (IOException e) { say("  게이트웨이 직접 연결 실패(" + directGw + "): " + e.getMessage() + " — 헤드유닛 경유 시도."); }
            }
            if (how == null) {
                if (hu == null || !hu.alive()) throw new IOException("헤드유닛에 연결되어 있지 않습니다.");
                String gw = (directGw != null && !directGw.isEmpty()) ? directGw : huGateway();
                tun = hu.openTcp(gw, PORT, 4000); in = tun.in; out = tun.out; how = "헤드유닛 경유 " + gw + ":" + PORT;
            }
            r.append("# 연결: ").append(how).append('\n');
            say("엠비언트 색 쓰기 시험: " + how);
            ecu = BDC; extended = false;
            ident(r);
            byte[] orig = readDid(0xDA, 0x5F);
            if (orig == null) { r.append("# DA5F 를 읽지 못함 — 시험 중단\n"); say("DA5F 를 못 읽어서 중단."); return r.toString(); }
            r.append("# DA5F 원래값(").append(orig.length).append("B): ").append(hexs(orig)).append('\n');
            byte[] red = applyColor(orig, 0x25, 0x00, 0x00);
            byte[] green = applyColor(orig, 0x00, 0x25, 0x00);

            say("① 기본세션에서 '빨강'으로 써봅니다 — 천장·도어 조명 보세요 (6초).");
            writePhase(r, "A) 2E 기본세션 빨강", concat(new byte[]{0x2E, (byte) 0xDA, 0x5F}, red));

            session3(r);
            say("② 확장세션(10 03)에서 '빨강'으로 써봅니다 (6초).");
            writePhase(r, "B) 2E 확장세션 빨강", concat(new byte[]{0x2E, (byte) 0xDA, 0x5F}, red));

            keepAlive();
            say("③ 액추에이터 제어(2F shortTermAdjustment)로 '초록'으로 써봅니다 (6초).");
            writePhase(r, "C) 2F shortTermAdjustment 초록", concat(new byte[]{0x2F, (byte) 0xDA, 0x5F, 0x03}, green));
            logResp(r, "   2F returnControl", request(new byte[]{0x2F, (byte) 0xDA, 0x5F, 0x00}, 3000, new int[1]), 0x2F);

            say("원래 색으로 되돌립니다.");
            logResp(r, "원복 2E", request(concat(new byte[]{0x2E, (byte) 0xDA, 0x5F}, orig), 4000, new int[1]), 0x2E);
            byte[] back = readDid(0xDA, 0x5F);
            r.append("# 원복 후 DA5F: ").append(back == null ? "(못읽음)" : hexs(back)).append('\n');
            if (extended) request(new byte[]{0x10, 0x01}, 1000, null);
            r.append("# 끝 (완전 원복은 재시동)\n");
            say(r.toString().contains("ACCEPTED") ? "결과: 적어도 한 방식이 쓰기를 받아들였어요 — 로그와, 눈으로 본 색 변화를 알려주세요." : "결과: 모두 거절. 로그 보내주세요(보안/범위 코드 확인).");
            return r.toString();
        } finally {
            if (sock != null) try { sock.close(); } catch (IOException ignored) {}
            if (tun != null) tun.close();
            HuDiag.exit();
        }
    }

    private byte[] readDid(int hi, int lo) throws IOException {
        byte[] a = request(new byte[]{0x22, (byte) hi, (byte) lo}, 2000, new int[1]);
        return (a != null && (a[0] & 0xFF) == 0x62) ? java.util.Arrays.copyOfRange(a, 3, a.length) : null;
    }
    private void keepAlive() throws IOException { request(new byte[]{0x3E, 0x00}, 500, null); lastTp = System.currentTimeMillis(); }
    private static byte[] concat(byte[] a, byte[] b) { byte[] c = java.util.Arrays.copyOf(a, a.length + b.length); System.arraycopy(b, 0, c, a.length, b.length); return c; }
    /** 각 10바이트 항목의 색 바이트(1~3)만 바꾼다. 존 id(0번)가 0x00 인 종단/빈 블록은 건드리지 않는다. */
    private static byte[] applyColor(byte[] src, int rr, int gg, int bb) {
        byte[] d = src.clone();
        for (int i = 0; i + 9 < d.length; i += 10) {
            if ((d[i] & 0xFF) == 0x00) continue;
            d[i + 1] = (byte) rr; d[i + 2] = (byte) gg; d[i + 3] = (byte) bb;
        }
        return d;
    }
    private void writePhase(StringBuilder r, String label, byte[] uds) throws IOException {
        int[] nrc = new int[1];
        byte[] a = request(uds, 4000, nrc);
        boolean ok = a != null && (a[0] & 0xFF) == ((uds[0] & 0xFF) | 0x40);
        r.append("## ").append(label).append('\n');
        r.append("   쓰기 응답: ").append(a == null ? "답 없음" : ok ? "ACCEPTED (" + show(a) + ")" : "refused NRC " + hex(nrc[0]) + " (" + show(a) + ")").append('\n');
        try { Thread.sleep(6000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        byte[] back = readDid(0xDA, 0x5F);
        r.append("   6초 뒤 되읽기: ").append(back == null ? "(못읽음)" : hexs(back)).append('\n');
    }
    private void logResp(StringBuilder r, String label, byte[] a, int svc) {
        boolean ok = a != null && (a[0] & 0xFF) == ((svc & 0xFF) | 0x40);
        r.append(label).append(": ").append(a == null ? "답없음" : ok ? "OK (" + show(a) + ")" : "refused (" + show(a) + ")").append('\n');
    }
    static String hexs(byte[] a) { StringBuilder s = new StringBuilder(); for (byte x : a) s.append(String.format("%02X", x & 0xFF)); return s.toString(); }

    public String toggleWatch(int secs) throws IOException {
        if (hu == null || !hu.alive()) throw new IOException("헤드유닛에 연결되어 있지 않습니다.");
        HuDiag.enter("천장 토글 시험");
        try { return toggleWatch0(secs); } finally { HuDiag.exit(); }
    }

    private String toggleWatch0(int secs) throws IOException {
        final String w = "/dev/shmem/mini-ambient-watch.log", sl = "/dev/shmem/mini-ambient-slog.log", td = "/dev/shmem/mini-ambient-tcp.log";
        StringBuilder r = new StringBuilder();
        r.append("# 엠비언트 천장 토글 시험 ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())).append('\n');
        r.append("# 읽기만: MOST Get, 시스템 로그, 이더넷 캡처. 앱 로그의 'N초' 와 아래 ms 를 맞춰 누른 때를 찾음\n");
        if (!hasTool())
            throw new IOException("iDrive 게이지 패키지에 조사 도구가 없습니다 — iDrive 게이지를 최신(gauge-v42 이상)으로 설치해 주세요.");
        String tcp = HuEngine.text(omap().exec("for f in /usr/sbin/tcpdump /sbin/tcpdump /usr/bin/tcpdump /usr/local/bin/tcpdump; do [ -x $f ] && { print $f; break; }; done", 15000)).trim();
        r.append("# tcpdump: ").append(tcp.isEmpty() ? "없음" : tcp).append('\n');
        omap().exec("slay -f ambient-bdc-qnx >/dev/null 2>&1; rm -f " + w + " " + sl + " " + td
                + "; " + TOOL_ENV + TOOL + " watch " + secs + " </dev/null > " + w + " 2>&1 &"
                + " sloginfo -w </dev/null > " + sl + " 2>&1 &"
                + (tcp.isEmpty() ? "" : " " + tcp + " -n -l -c 5000 not port 22 </dev/null > " + td + " 2>&1 &")
                + " echo started", 20000);
        say("천장 토글 시험 시작 — 앞 20초 안에는 누르지 말고(MOST 훑기), '20초 — 토글 한 번'부터 10초 간격으로 한 번씩 눌러 주세요. 누를 때 아래 'N초'를 메모하면 좋아요.");
        long start = System.currentTimeMillis();
        boolean done = false;
        int lastTen = 0;   // 마지막으로 알린 10초 칸(5초 잠 + SSH 시간이 밀려도 칸마다 한 번씩만)
        while (System.currentTimeMillis() - start < (secs + 40) * 1000L) {
            try { Thread.sleep(1000); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
            int sec = (int) ((System.currentTimeMillis() - start) / 1000);
            if (sec / 10 > lastTen) {
                lastTen = sec / 10;
                int at = lastTen * 10;
                say("  " + at + "초" + (at >= 20 && at <= secs ? " — 토글 한 번" : ""));
                if (HuEngine.text(omap().exec(lastLine(w), 15000)).contains("watch: done")) { done = true; break; }
            }
        }
        try { omap().exec("slay -f ambient-bdc-qnx >/dev/null 2>&1; slay -f sloginfo >/dev/null 2>&1; slay -f tcpdump >/dev/null 2>&1; echo ok", 15000); }
        catch (IOException ignored) { }
        String[][] parts = { { "MOST (ambient-bdc-qnx watch)", w }, { "시스템 로그 sloginfo -w", sl }, { "이더넷 tcpdump", td } };
        for (String[] pt : parts) {
            r.append("\n## ").append(pt[0]).append('\n');
            if (append(r, pt[1], 6000) == 0) r.append("# (없음)\n");
        }
        if (!done) r.append("# (MOST 기록이 끝 표시 없이 멈춤)\n");
        say(done ? "천장 토글 시험 끝." : "천장 토글 시험: MOST 기록이 끝까지 가지 않았습니다(파일에 남은 것만).");
        return r.toString();
    }

    /** 헤드유닛 네트워크 정보(인터페이스·경로·ARP)를 보고서에 남기고, ARP 표의 IPv4 이웃(헤드유닛 자기 주소 빼고)을 돌려준다. */
    private java.util.List<String> huNeighbours(StringBuilder r, java.util.List<String> nets) {
        java.util.List<String> out = new java.util.ArrayList<>();
        try {
            HuShell.Result res = hu.exec("echo '== ifconfig'; ifconfig -a 2>&1; echo '== netstat -rn'; netstat -rn 2>&1; echo '== arp -an'; arp -an 2>&1", 15000);
            String t = HuEngine.text(res);
            r.append("\n## 헤드유닛 네트워크\n");
            int n = 0;
            for (String l : t.split("\n")) { if (++n > 120) break; r.append("# ").append(l).append('\n'); }
            java.util.Set<String> mine = new java.util.HashSet<>();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("inet (?:alias )?(\\d+\\.\\d+\\.\\d+\\.\\d+) netmask 0x([0-9a-f]{8})").matcher(t);
            while (m.find()) {
                mine.add(m.group(1));
                long ip = ipv4(m.group(1)), mask = Long.parseLong(m.group(2), 16);
                int hosts = (int) (~mask & 0xFFFFFFFFL);
                // 차 안쪽 작은 네트워크(호스트 254개 이하, 127·169.254·매장 192.168 은 빼고): 예) vlan73 160.48.199.99/25
                if (hosts >= 2 && hosts <= 255 && !m.group(1).startsWith("127.") && !m.group(1).startsWith("169.254.")
                        && !m.group(1).startsWith("192.168.") && !m.group(1).startsWith("10."))
                    nets.add(m.group(1) + "/" + Long.toBinaryString(mask).replace("0", "").length());
            }
            int arp = t.indexOf("== arp -an");
            if (arp >= 0) {
                m = java.util.regex.Pattern.compile("\\((\\d+\\.\\d+\\.\\d+\\.\\d+)\\)").matcher(t.substring(arp));
                while (m.find()) {
                    String ip = m.group(1);
                    if (!mine.contains(ip) && !ip.endsWith(".255") && !ip.startsWith("224.") && !out.contains(ip)) out.add(ip);
                }
            }
        } catch (IOException e) {
            r.append("# 헤드유닛 네트워크 정보 실패: ").append(e.getMessage()).append('\n');
        }
        return out;
    }

    private static long ipv4(String s) {
        long v = 0;
        for (String p : s.split("\\.")) v = v << 8 | Integer.parseInt(p);
        return v;
    }

    /** 내부 네트워크마다 모든 주소(자기 빼고)를 헤드유닛을 거쳐 6801 로 동시에(16개씩) 두드려 처음 열리는 곳. 못 찾으면 null. */
    private String scanNets(StringBuilder r, java.util.List<String> nets) {
        java.util.List<String> all = new java.util.ArrayList<>();
        for (String n : nets) {
            String[] a = n.split("/");
            long ip = ipv4(a[0]);
            int bits = Integer.parseInt(a[1]);
            long mask = bits == 0 ? 0 : (0xFFFFFFFFL << (32 - bits)) & 0xFFFFFFFFL, base = ip & mask, size = (~mask & 0xFFFFFFFFL) + 1;
            for (long h = 1; h < size - 1; h++) {
                long x = base + h;
                if (x == ip) continue;
                all.add(((x >> 24) & 255) + "." + ((x >> 16) & 255) + "." + ((x >> 8) & 255) + "." + (x & 255));
            }
        }
        say("  헤드유닛 내부 차량 네트워크(" + String.join(", ", nets) + ") " + all.size() + "곳을 6801 로 찾는 중(최대 1분)…");
        java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newFixedThreadPool(16);
        java.util.concurrent.atomic.AtomicReference<String> hit = new java.util.concurrent.atomic.AtomicReference<>();
        for (final String a : all)
            ex.submit(() -> {
                if (hit.get() != null) return;
                try { hu.openTcp(a, PORT, 2500).close(); hit.compareAndSet(null, a); } catch (Exception ignored) { }
            });
        ex.shutdown();
        try { ex.awaitTermination(90, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
        ex.shutdownNow();
        String g = hit.get();
        r.append("# 내부 네트워크 찾기(").append(String.join(", ", nets)).append(", ").append(all.size()).append("곳): ")
         .append(g == null ? "6801 이 열린 곳 없음" : "6801 열림 → " + g).append('\n');
        say(g == null ? "  내부 네트워크에서 게이트웨이를 못 찾았습니다." : "  게이트웨이 찾음(헤드유닛 내부 네트워크): " + g);
        return g;
    }

    private String huGateway() throws IOException {
        HuShell.Result res = omap().exec("ID5=/var/opt/hmi/data/ID5; for f in $ID5/gateway-ip.txt $ID5/Plugins/EngineCodes/gateway-ip.txt "
                + "$ID5/Plugins/BoostDeck/gateway-ip.txt; do [ -s $f ] && { cat $f; exit 0; }; done; echo 169.254.21.3", 15000);
        String g = HuEngine.text(res).trim();
        int nl = g.indexOf('\n');
        if (nl >= 0) g = g.substring(0, nl).trim();
        return g.isEmpty() ? "169.254.21.3" : g;
    }

    private void ident(StringBuilder r) throws IOException {
        int[][] ids = {{0xF1, 0x90}, {0xF1, 0x50}, {0xF1, 0x8C}, {0xF1, 0x00}};
        for (int[] d : ids) {
            byte[] a = request(new byte[]{0x22, (byte) d[0], (byte) d[1]}, 1500, null);
            r.append(String.format("id %02X%02X ", d[0], d[1])).append(a == null ? "(답 없음)" : show(a)).append('\n');
        }
    }

    private boolean session3(StringBuilder r) throws IOException {
        int[] nrc = new int[1];
        byte[] a = request(new byte[]{0x10, 0x03}, 2000, nrc);
        boolean ok = a != null && a.length > 0 && (a[0] & 0xFF) == 0x50;
        r.append("# 확장 세션(10 03): ").append(ok ? "됨" : a == null ? "답 없음" : "거절 NRC " + hex(nrc[0])).append('\n');
        extended = ok;
        lastTp = System.currentTimeMillis();
        return ok;
    }

    /** Reads every DID in [a, b]; positive replies in full, the refusals counted by their code. Returns the positive count. */
    private int scan(StringBuilder r, int a, int b, String title) throws IOException {
        long t0 = System.currentTimeMillis();
        r.append("\n## ").append(title).append('\n');
        Map<Integer, Integer> refused = new TreeMap<>();
        int pos = 0, silent = 0;
        for (int did = a; did <= b; did++) {
            if (extended && System.currentTimeMillis() - lastTp > 2000) {  // keep the extended session alive
                request(new byte[]{0x3E, 0x00}, 500, null);
                lastTp = System.currentTimeMillis();
            }
            int[] nrc = new int[1];
            byte[] ans = request(new byte[]{0x22, (byte) (did >> 8), (byte) did}, 400, nrc);
            if (ans == null) {
                if (++silent >= 40 && pos == 0 && did - a >= 40) {
                    r.append("# 40번 연속 답 없음 — 이 범위는 건너뜀\n");
                    break;
                }
                continue;
            }
            silent = 0;
            if ((ans[0] & 0xFF) == 0x62) {
                pos++;
                r.append(String.format("%04X ", did)).append(show(java.util.Arrays.copyOfRange(ans, 3, ans.length))).append('\n');
            } else {
                Integer k = nrc[0];
                refused.put(k, refused.containsKey(k) ? refused.get(k) + 1 : 1);
            }
            if ((did & 0xFF) == 0xFF)
                say(String.format("  %04X 까지 (읽힌 것 %d개)", did, pos));
        }
        StringBuilder nr = new StringBuilder();
        for (Map.Entry<Integer, Integer> e : refused.entrySet()) nr.append(' ').append(hex(e.getKey())).append('×').append(e.getValue());
        r.append(String.format("# 읽힌 것 %d개, 거절(NRC):%s, %.0f초\n", pos, nr.length() == 0 ? " 없음" : nr, (System.currentTimeMillis() - t0) / 1000.0));
        return pos;
    }

    // ---------------------------------------------------------------- HSFZ

    /** One UDS request to the BDC: its positive (or 7F) reply, null when none came in time. nrc[0] = the refusal's code. */
    private byte[] request(byte[] uds, int timeoutMs, int[] nrc) throws IOException {
        byte[] f = new byte[8 + uds.length];
        int len = 2 + uds.length;
        f[0] = (byte) (len >>> 24); f[1] = (byte) (len >>> 16); f[2] = (byte) (len >>> 8); f[3] = (byte) len;
        f[4] = 0; f[5] = 1; f[6] = (byte) TESTER; f[7] = (byte) ecu;
        System.arraycopy(uds, 0, f, 8, uds.length);
        out.write(f);
        out.flush();
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (true) {
            byte[][] fr = frame(deadline);
            if (fr == null) return null;
            int ctrl = ((fr[0][4] & 0xFF) << 8) | (fr[0][5] & 0xFF);
            byte[] p = fr[1];
            if (ctrl == 0x0002) continue;               // the gateway's acknowledgement (our request echoed)
            if (ctrl >= 0x0040 && ctrl <= 0x0045) {     // the gateway refused the frame (no such ECU, bad length, ...)
                if (nrc != null) nrc[0] = 0x1000 | ctrl;
                return new byte[]{0x7F, uds[0], 0};
            }
            if (ctrl != 0x0001 || p.length < 3 || (p[0] & 0xFF) != ecu) continue;   // not this ECU's answer to us
            byte[] u = java.util.Arrays.copyOfRange(p, 2, p.length);
            if ((u[0] & 0xFF) == 0x7F && u.length >= 3) {
                if ((u[2] & 0xFF) == 0x78) { deadline = System.currentTimeMillis() + 5000; continue; }   // response pending
                if (nrc != null) nrc[0] = u[2] & 0xFF;
                return u;
            }
            if ((u[0] & 0xFF) == ((uds[0] & 0xFF) | 0x40)) return u;
        }
    }

    /** Reads one HSFZ frame: {header 6 bytes, payload}, null at the deadline. */
    private byte[][] frame(long deadline) throws IOException {
        byte[] h = readN(6, deadline);
        if (h == null) return null;
        int len = ((h[0] & 0xFF) << 24) | ((h[1] & 0xFF) << 16) | ((h[2] & 0xFF) << 8) | (h[3] & 0xFF);
        if (len < 0 || len > 70000) throw new IOException("게이트웨이 응답 길이가 이상합니다: " + len);
        byte[] p = readN(len, deadline + 2000);
        if (p == null) throw new IOException("게이트웨이 응답이 중간에 끊겼습니다.");
        return new byte[][]{h, p};
    }

    private byte[] readN(int n, long deadline) throws IOException {
        byte[] b = new byte[n];
        int got = 0;
        while (got < n) {
            if (in.available() > 0) {
                int k = in.read(b, got, n - got);
                if (k < 0) throw new IOException("게이트웨이 연결이 끊겼습니다.");
                got += k;
            } else {
                if (System.currentTimeMillis() > deadline) {
                    if (got == 0) return null;
                    throw new IOException("게이트웨이 응답이 중간에 끊겼습니다.");
                }
                try { Thread.sleep(2); } catch (InterruptedException e) { throw new IOException("멈춤", e); }
            }
        }
        return b;
    }

    static String hex(int v) { return v >= 0x1000 ? String.format("HSFZ%04X", v & 0xFFF) : String.format("%02X", v); }

    static String show(byte[] a) {
        StringBuilder s = new StringBuilder();
        for (byte x : a) s.append(String.format("%02X", x & 0xFF));
        s.append(" |");
        for (byte x : a) { int c = x & 0xFF; s.append(c >= 0x20 && c < 0x7F ? (char) c : '.'); }
        return s.append('|').toString();
    }
}
