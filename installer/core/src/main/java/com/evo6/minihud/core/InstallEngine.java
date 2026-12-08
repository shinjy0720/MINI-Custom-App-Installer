package com.evo6.minihud.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * HUD 설치 엔진 — MINI 전용, HUD 모드(HMI 패치 없음)로 고정.
 *
 * 설계 원칙(브릭 위험 최소화):
 *  - 브릭 위험이 있는 실제 설치 로직은 전혀 다시 구현하지 않는다. 제작자의 검증된
 *    carplay-advanced.sh 를 헤드유닛에 그대로 올려 "온유닛 모드"로 실행한다.
 *  - 이 엔진이 하는 일은 컴퓨터측 오케스트레이션(업로드 + 스크립트 호출)뿐이며,
 *    carplay-advanced.sh 의 컴퓨터측 흐름과 동일하게 맞춘다.
 *  - HUD 모드는 HMI 코드(HmiMain3D)를 건드리지 않으므로 id5/id6, 아날로그/디지털
 *    클러스터 구분 없이 동작하고, 되돌리기는 uninstall 로 한다.
 *
 * 흐름(= carplay-advanced.sh 컴퓨터측):
 *   1) uname -n 으로 노드 확인 → sshd 가 hu-jacinto 면 "on -f hu-omap " 접두사 사용
 *   2) rm -rf STAGE; mkdir -p STAGE/CarPlayMenu
 *   3) carplay-advanced.sh → STAGE/carplay-advanced.sh (업로드 후 바이트 재검증)
 *   4) FILES_HUD 각 파일 → STAGE/CarPlayMenu/<name> (업로드 후 바이트 재검증)
 *   5) /bin/sh STAGE/carplay-advanced.sh install --payload STAGE/CarPlayMenu --kind id6 --mode hud --yes
 *   6) rm -rf STAGE
 *
 * 주의: 이 엔진은 실차 없이는 검증이 불가능하다. 반드시 정차·시동 상태에서,
 * 되돌리기(uninstall)가 가능함을 확인한 뒤 사용한다.
 */
public final class InstallEngine {

    /** hu-omap 의 업로드 폴더(스크립트와 동일). 설치 후 삭제된다. */
    public static final String STAGE = "/fs/sda1/opt/carplay-advanced-upload";

    /** HUD 모드 파일 집합 (carplay-advanced.sh 의 FILES_HUD 와 동일, 순서·이름 일치).
     *  주의: restart.sh 가 반드시 포함되어야 한다. 빠지면 설치 스크립트가 "No complete plugin"으로 실패한다. */
    public static final String[] FILES_HUD = {
            "librghook.so", "librghook-kombi.so", "librghook-most.so", "librghook-both.so",
            "libcpprobe.so", "libcpreboot.so", "boot.sh", "restart.sh",
            "CarPlayMenu.manifest", "CarPlayMenu-hud.xml", "CarPlayMenu_ALL_Texts.zip", "libCarPlayMenu-hud.so"
    };

    /** 헤드유닛 재부팅 명령 후보(안심주행 패처에서 검증됨). */
    private static final String[] REBOOT_CMDS = {
            "on -f hu-jacinto /opt/car/bin/OnOffDSICommander appreset",
            "/opt/car/bin/OnOffDSICommander appreset",
            "/opt/core/bin/OnOffDSICommander appreset",
            "on -f hu-omap /opt/core/bin/OnOffDSICommander appreset"
    };

    public interface Log { void line(String s); }

    private final HuShell hu;
    private final File payloadCarplayDir;   // OTA 로 받은 payload 안의 carplay/ 폴더
    private final Log log;
    private String on = "";                 // "" (hu-omap) 또는 "on -f hu-omap "

    public InstallEngine(HuShell hu, File payloadCarplayDir, Log log) {
        this.hu = hu;
        this.payloadCarplayDir = payloadCarplayDir;
        this.log = log == null ? s -> {} : log;
    }

    // ------------------------------------------------------------------ 공통

    private void say(String s) { log.line(s); }

    /** uname -n 으로 노드를 확인하고 on 접두사를 정한다. */
    public void detectNode() throws IOException {
        HuShell.Result r = hu.exec("uname -n");
        if (!r.ok()) throw new IOException("헤드유닛이 SSH 연결에 응답하지 않습니다.");
        String node = r.text();
        if (node.startsWith("hu-omap")) { on = ""; say("노드: hu-omap (직접)"); }
        else if (node.startsWith("hu-jacinto")) { on = "on -f hu-omap "; say("노드: hu-jacinto → on -f hu-omap 로 진입"); }
        else throw new IOException("예상치 못한 노드 '" + node + "' — NBT Evo(hu-jacinto/hu-omap)가 아닙니다.");
    }

    /** hu-omap 에서 명령 실행(필요하면 on -f 접두사). 합쳐진 출력 + 종료코드. */
    private HuShell.Result omap(String cmd) throws IOException {
        return hu.exec(on + cmd + " 2>&1", null, null, 0, 180000);
    }

    // ------------------------------------------------------------------ 디버그 로그

    /** 플러그인 스위치 폴더(HMI). */
    private static final String SW_DIR = "/var/opt/hmi/data/rw/carplaymenu";
    /** 플러그인 HUD 그리기 로그(헤드유닛 RAM). 시동 끄면 지워짐. */
    private static final String LOG_PATH = "/dev/shmem/carplaymenu.log";
    /** 카플레이 길안내 데이터 로그(mm-ipod/librghook). 턴·차로·ETA·카메라 등 들어오는 데이터. */
    private static final String RGLOG_PATH = "/var/iap/rghook.log";

    /** 디버그 로그 켜기: debug_log + hud_debug 스위치 파일 생성 + 기존 로그 초기화(새 캡처 깨끗하게). */
    public boolean enableDebugLog() throws IOException {
        detectNode();
        HuShell.Result r = omap("/bin/ksh -c 'mkdir -p " + SW_DIR + "; : > " + SW_DIR + "/debug_log; echo " + (System.currentTimeMillis() % 1000000000L)
                + " > " + SW_DIR + "/hud_debug; echo DONE'");
        // hud_debug 에 매번 새 값: 이미 켜져 있어도 HUD 가 바뀐 값을 보고 600줄 한도를 다시 연다(두 번째 캡처에도 HUD 줄이 남음)
        boolean ok = r.text().contains("DONE");
        if (ok) {
            clearLogs();
            say("디버그 로그 ON + 기존 로그 초기화. 이제 한 가지만 골라 안내를 시작하세요(순정 내비 또는 카플레이), 턴 몇 번 지난 뒤 해당 버튼으로 가져오기.");
        } else say("로그 켜기 실패: " + r.text());
        return ok;
    }

    /** 두 로그 파일 비우기(실패 무시). 캡처를 깨끗하게 시작하기 위함. */
    public void clearLogs() {
        try { hu.exec(on + "/bin/ksh -c ': > " + LOG_PATH + " 2>/dev/null; : > " + RGLOG_PATH + " 2>/dev/null; echo OK'",
                null, null, 0, 60000); } catch (Exception ignored) {}
    }

    /** 디버그 로그 끄기(스위치 파일 삭제). */
    public boolean disableDebugLog() throws IOException {
        detectNode();
        HuShell.Result r = omap("/bin/ksh -c 'rm -f " + SW_DIR + "/debug_log " + SW_DIR + "/hud_debug; echo DONE'");
        boolean ok = r.text().contains("DONE");
        if (ok) say("디버그 로그 OFF.");
        return ok;
    }

    /** 두 로그(HUD 그리기 + 카플레이 데이터)를 헤더와 함께 하나로 묶어 가져온다. 둘 다 없으면 예외.
     *  scenario: 이 캡처가 "순정 내비" 인지 "카플레이" 인지(로그 맨 앞 배너로 기록). */
    public byte[] fetchLog(String scenario) throws IOException {
        detectNode();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try {
            String banner = "#################### 캡처 시나리오: " + scenario
                    + " #################### (" + new java.util.Date() + ")\n";
            bos.write(banner.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException ignored) {}
        int got = 0;
        got += appendLog(bos, LOG_PATH,   "HUD 그리기 로그 (carplaymenu.log)");
        got += appendLog(bos, RGLOG_PATH, "카플레이 데이터 로그 (rghook.log)");
        if (got == 0)
            throw new IOException("로그가 비어 있습니다. 디버그 로그를 켠 뒤 안내를 시작하고(턴을 몇 번 지나가야 기록됨), 시동 끄기 전에 가져오세요.");
        byte[] all = stripNul(bos.toByteArray());
        say("로그 " + String.format("%,d", all.length) + " 바이트 가져옴(" + got + "개 파일, 시나리오: " + scenario + ").");
        return all;
    }

    /** 저장용: NUL(0) 바이트 제거 + 맨 앞 UTF-8 BOM. 로그를 비운 뒤 플러그인이 이전 위치부터 이어 쓰면 앞부분이 0으로
     *  채워져 편집기가 UTF-16 으로 잘못 읽어 글자가 깨졌다(1.6.5 이하 플러그인). */
    static byte[] stripNul(byte[] in) {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(in.length + 3);
        o.write(0xEF); o.write(0xBB); o.write(0xBF);
        for (byte b : in) if (b != 0) o.write(b);
        return o.toByteArray();
    }

    /** 로그 파일 하나를 헤더와 함께 bos 에 덧붙인다. 성공 1, 없거나 비면 0. */
    private int appendLog(java.io.ByteArrayOutputStream bos, String path, String title) {
        try {
            HuShell.Result r = hu.exec(on + "/bin/cat " + HuShell.q(path), null, null, 0, 120000);
            if (!r.ok() || r.out == null || r.out.length == 0) { say("· " + title + ": 없음/비어 있음"); return 0; }
            String hdr = "\n==================== " + title + " : " + path
                    + " (" + String.format("%,d", r.out.length) + " 바이트) ====================\n";
            bos.write(hdr.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            bos.write(r.out);
            bos.write('\n');
            say("· " + title + ": " + String.format("%,d", r.out.length) + " 바이트");
            return 1;
        } catch (Exception e) {
            say("· " + title + ": 읽기 실패 (" + e.getMessage() + ")");
            return 0;
        }
    }

    /** 파일 업로드 후 바이트 단위 재검증(cmp 대응). */
    private void send(byte[] data, String remotePath, String label) throws IOException {
        say("업로드: " + label + " (" + String.format("%,d", data.length) + " 바이트)");
        HuShell.Result w = hu.exec(on + "/bin/ksh -c 'cat > " + shq(remotePath) + "'", data, null, 0, 180000);
        if (!w.ok()) throw new IOException(label + " 업로드 실패: " + w.err);
        // 바이트 재검증(cmp 대응): stderr 병합 없이 raw 로 다시 읽어 비교한다.
        HuShell.Result rb = hu.exec(on + "/bin/cat " + HuShell.q(remotePath), null, null, data.length, 60000);
        if (!rb.ok()) throw new IOException(label + " 검증 읽기 실패: " + rb.err);
        if (!Arrays.equals(rb.out, data))
            throw new IOException(label + " 업로드 검증 실패(원본과 다름). 설치를 중단합니다.");
    }

    // ------------------------------------------------------------------ 설치

    /** HUD 플러그인 설치. 성공 시 true. */
    public boolean install() throws IOException {
        File script = new File(payloadCarplayDir, "carplay-advanced.sh");
        if (!script.isFile()) throw new IOException("payload 에 carplay-advanced.sh 가 없습니다: " + script);
        for (String f : FILES_HUD) {
            File src = new File(payloadCarplayDir, f);
            if (!src.isFile()) throw new IOException("payload 에 " + f + " 가 없습니다. 릴리스가 손상됐을 수 있습니다.");
        }

        detectNode();

        say("업로드 폴더 준비…");
        HuShell.Result mk = omap("/bin/ksh -c 'rm -rf " + STAGE + "; mkdir -p " + STAGE + "/CarPlayMenu'");
        if (!mk.ok()) throw new IOException(STAGE + " 를 만들 수 없습니다: " + mk.text());

        send(readFile(script), STAGE + "/carplay-advanced.sh", "carplay-advanced.sh");
        for (String f : FILES_HUD)
            send(readFile(new File(payloadCarplayDir, f)), STAGE + "/CarPlayMenu/" + f, f);
        say("업로드 및 검증 완료 — 모든 파일이 원본과 일치합니다.");

        String args = "install --payload " + STAGE + "/CarPlayMenu --kind id6 --mode hud --yes";
        say("헤드유닛에서 설치 실행 중…");
        HuShell.Result run = omap("/bin/sh " + STAGE + "/carplay-advanced.sh " + args);
        for (String ln : run.text().split("\n")) if (!ln.isEmpty()) say("  │ " + ln);

        say("업로드 폴더 정리…");
        try { omap("/bin/ksh -c 'rm -rf " + STAGE + "'"); } catch (Exception ignored) {}

        if (!run.ok()) {
            say("설치 스크립트가 0이 아닌 코드(" + run.exit + ")로 끝났습니다.");
            return false;
        }

        // ADAS 과속카메라 DB(cameras.bin): payload 에 있으면 스위치 폴더로 올린다(렌더러가 거기서 읽음). 없으면 건너뜀.
        File camdb = new File(payloadCarplayDir, "cameras.bin");
        if (camdb.isFile()) {
            try {
                send(readFile(camdb), SW_DIR + "/cameras.bin", "cameras.bin");
                say("과속카메라 DB(cameras.bin) 설치 완료 — ADAS 는 hud_adas 스위치로 켭니다.");
            } catch (Exception e) {
                say("과속카메라 DB 설치 건너뜀: " + e.getMessage());
            }
        }

        // 레이아웃 기본값: payload 에 carplaymenu-defaults 가 있으면(에뮬레이터/빌드 입력) 각 줄을 스위치로 적용.
        File defs = new File(payloadCarplayDir, "carplaymenu-defaults");
        if (defs.isFile()) {
            try {
                int n = 0;
                for (String ln : new String(readFile(defs), java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
                    ln = ln.trim();
                    if (ln.isEmpty() || ln.startsWith("#")) continue;
                    int sp = ln.indexOf(' ');
                    String name = sp < 0 ? ln : ln.substring(0, sp);
                    String val = sp < 0 ? "1" : ln.substring(sp + 1).trim();
                    if (!name.matches("[a-zA-Z0-9_]+")) continue;      // 안전한 스위치 이름만
                    send(val.getBytes(java.nio.charset.StandardCharsets.UTF_8), SW_DIR + "/" + name, name);
                    n++;
                }
                say("레이아웃 기본값 적용 완료 (" + n + "개 스위치).");
            } catch (Exception e) {
                say("레이아웃 기본값 적용 건너뜀: " + e.getMessage());
            }
        }

        say("설치 완료. 길안내는 다음 CarPlay 연결부터 표시됩니다. HUD 메뉴는 재부팅 후 표시됩니다.");
        return true;
    }

    /** 되돌리기(복구). carplay-advanced.sh uninstall 을 온유닛에서 실행. */
    public boolean uninstall() throws IOException {
        File script = new File(payloadCarplayDir, "carplay-advanced.sh");
        if (!script.isFile()) throw new IOException("payload 에 carplay-advanced.sh 가 없습니다.");
        detectNode();
        HuShell.Result mk = omap("/bin/ksh -c 'rm -rf " + STAGE + "; mkdir -p " + STAGE + "'");
        if (!mk.ok()) throw new IOException(STAGE + " 를 만들 수 없습니다: " + mk.text());
        send(readFile(script), STAGE + "/carplay-advanced.sh", "carplay-advanced.sh");
        say("헤드유닛에서 되돌리기 실행 중…");
        HuShell.Result run = omap("/bin/sh " + STAGE + "/carplay-advanced.sh uninstall --yes");
        for (String ln : run.text().split("\n")) if (!ln.isEmpty()) say("  │ " + ln);
        try { omap("/bin/ksh -c 'rm -rf " + STAGE + "'"); } catch (Exception ignored) {}
        if (run.ok()) say("되돌리기 완료.");
        return run.ok();
    }

    /** 상태 조회(status). 설치 여부 확인용. */
    public String status() throws IOException {
        File script = new File(payloadCarplayDir, "carplay-advanced.sh");
        detectNode();
        omap("/bin/ksh -c 'rm -rf " + STAGE + "; mkdir -p " + STAGE + "'");
        send(readFile(script), STAGE + "/carplay-advanced.sh", "carplay-advanced.sh");
        HuShell.Result run = omap("/bin/sh " + STAGE + "/carplay-advanced.sh status");
        try { omap("/bin/ksh -c 'rm -rf " + STAGE + "'"); } catch (Exception ignored) {}
        return run.text();
    }

    /** 헤드유닛 재부팅(HUD 메뉴 반영). 성공 시 true. 안심주행 패처와 동일한 방식. */
    public boolean reboot() throws IOException {
        say("재부팅 명령 전송…");
        for (String cmd : REBOOT_CMDS) {
            try {
                HuShell.Result r = hu.exec(cmd, 20000);
                if (r.ok()) { say("재부팅 요청됨: " + cmd); return true; }
            } catch (HuShell.Disconnected d) {
                say("연결이 끊겼습니다 — 재부팅이 시작된 것으로 봅니다.");
                return true;
            } catch (IOException ignored) {}
        }
        say("SSH 재부팅 명령이 모두 실패했습니다.");
        return false;
    }

    // ------------------------------------------------------------------ 유틸

    private static byte[] readFile(File f) throws IOException { return Files.readAllBytes(f.toPath()); }

    /** 작은따옴표 셸 인용. */
    private static String shq(String s) { return s.replace("'", "'\\''"); }
}
