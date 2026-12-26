package com.evo6.minihud.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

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
 *   1) uname 으로 노드 확인 → sshd 가 hu-jacinto 면 "on -f hu-omap " 접두사 사용
 *   2) rm -rf STAGE; mkdir -p STAGE/CarPlayMenu
 *   3) carplay-advanced.sh → STAGE/carplay-advanced.sh (업로드 후 바이트 재검증)
 *   4) FILES_HUD 각 파일 → STAGE/CarPlayMenu/<name> (업로드 후 바이트 재검증)
 *   5) /bin/sh STAGE/carplay-advanced.sh install --payload STAGE/CarPlayMenu --kind id6 --mode hud --yes
 *   6) rm -rf STAGE
 *
 * 주의: 이 엔진은 실차 없이는 검증이 불가능하다. 반드시 정차·시동 상태에서,
 * 되돌리기(uninstall)가 가능함을 확인한 뒤 사용한다.
 */
public final class InstallEngine extends HuEngine {

    /** hu-omap 의 업로드 폴더(스크립트와 동일). 설치 후 삭제된다. */
    public static final String STAGE = "/fs/sda1/opt/carplay-advanced-upload";

    /** HUD 모드 파일 집합 (carplay-advanced.sh 의 FILES_HUD 와 동일, 순서·이름 일치).
     *  주의: restart.sh 가 반드시 포함되어야 한다. 빠지면 설치 스크립트가 "No complete plugin"으로 실패한다. */
    public static final String[] FILES_HUD = {
            "librghook.so", "librghook-kombi.so", "librghook-most.so", "librghook-both.so",
            "libcpprobe.so", "libcpreboot.so", "boot.sh", "restart.sh",
            "CarPlayMenu.manifest", "CarPlayMenu-hud.xml", "CarPlayMenu_ALL_Texts.zip", "libCarPlayMenu-hud.so"
    };

    /** 2.0 계열(st1ng 2.0.0-beta.13~, Wide View 0.2~) 파일 집합: carplay-advanced.sh 의 FILES 와 같음. 메뉴는 하나(-hud 변형 없음),
     *  MOST 그리기는 clusterhud 서비스(libclusterhud-svc.so)가 맡고 CarPlay 쪽은 librghook-chs.so. payload 에 librghook-chs.so 가
     *  있으면 이 집합으로 올린다. */
    public static final String[] FILES_20 = {
            "CarPlayMenu.manifest", "CarPlayMenu.xml", "CarPlayMenu_ALL_Texts.zip", "CarPlayMenu_ALL_Images.zip", "libCarPlayMenu.so",
            "librghook.so", "librghook-kombi.so", "librghook-chs.so", "libcppinch.so", "libcppip.so", "libcpreboot.so", "libcpprobe.so",
            "boot.sh", "restart.sh", "wifi_ssh.sh", "libclusterhud-svc.so", "clusterhud.version"
    };

    /** 이 payload 의 파일 집합: 2.0 계열이면 FILES_20, 아니면 1.6 의 FILES_HUD. */
    public static String[] filesFor(File carplayDir) {
        return new File(carplayDir, "librghook-chs.so").isFile() ? FILES_20 : FILES_HUD;
    }

    private final File payloadCarplayDir;   // OTA 로 받은 payload 안의 carplay/ 폴더

    public InstallEngine(ShellExec hu, File payloadCarplayDir, Log log) {
        super(hu, log, 180000);
        this.payloadCarplayDir = payloadCarplayDir;
    }

    /** 노드를 확인하고 on 접두사를 정한다(NBT Evo 가 아니면 막음). */
    public void detectNode() throws IOException { detectEvoNode(false, true); }

    private HuShell.Result omap(String inner) throws IOException { return omap(inner, 180000); }

    // ------------------------------------------------------------------ 디버그 로그

    /** 플러그인 스위치 폴더(HMI). */
    private static final String SW_DIR = "/var/opt/hmi/data/rw/carplaymenu";
    /**
     * 렌더러가 "파일 존재 = 켬"으로 읽는 스위치(readSwitch). 레이아웃 기본값에서 이들의 값이 "0" 이면 파일을 지운다.
     * 예전에는 에뮬레이터가 낸 "hud_adas 0", "hud_canvas 0" 을 그대로 써서 끄려던 기능이 오히려 켜졌다.
     */
    static final java.util.Set<String> FLAG_SWITCHES = new java.util.HashSet<>(java.util.Arrays.asList(
            "hud_canvas", "hud_zoned", "hud_lanes_yield", "hud_lanes_free", "hud_lanes_large", "hud_lane_pref_off",
            "hud_oem_dist_off", "hud_glyph_lite", "hud_eta_off", "hud_next", "hud_street_ruler", "hud_comma",
            "hud_convex", "hud_blink",
            "hud_adas", "hud_adas_cam_follow", "hud_adas_over_fill", "hud_font_stroke", "hud_lanes_strip",
            "hud_bar", "hud_adas_oem", "hud_strip_info_off", "hud_strip_info", "hud_gps_log", "hud_calib"));
    /** 플러그인 HUD 그리기 로그(헤드유닛 RAM). 시동 끄면 지워짐. */
    private static final String LOG_PATH = "/dev/shmem/carplaymenu.log";
    /** 카플레이 길안내 데이터 로그(mm-ipod/librghook). 턴·차로·ETA·카메라 등 들어오는 데이터. */
    private static final String RGLOG_PATH = "/var/iap/rghook.log";
    private static final String MOSTLOG_PATH = "/dev/shmem/carplaymenu-most.log";  // Wide View 0.2 메뉴 'MOST 기록' (공조 찾기)

    /** 디버그 로그 켜기: debug_log + hud_debug 스위치 파일 생성 + 기존 로그 초기화(새 캡처 깨끗하게). */
    public boolean enableDebugLog() throws IOException {
        detectNode();
        HuShell.Result r = omap("mkdir -p " + SW_DIR + "; : > " + SW_DIR + "/debug_log; echo " + (System.currentTimeMillis() % 1000000000L)
                + " > " + SW_DIR + "/hud_debug; echo DONE");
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
        try { omap(": > " + LOG_PATH + " 2>/dev/null; : > " + RGLOG_PATH + " 2>/dev/null; echo OK", 60000); } catch (Exception ignored) {}
    }

    /** 디버그 로그 끄기(스위치 파일 삭제). */
    public boolean disableDebugLog() throws IOException {
        detectNode();
        HuShell.Result r = omap("rm -f " + SW_DIR + "/debug_log " + SW_DIR + "/hud_debug; echo DONE");
        boolean ok = r.text().contains("DONE");
        if (ok) say("디버그 로그 OFF.");
        return ok;
    }

    /** 두 로그(HUD 그리기 + 카플레이 데이터)를 헤더와 함께 하나로 묶어 가져온다. 둘 다 없으면 예외.
     *  scenario: 이 캡처가 "순정 내비" 인지 "카플레이" 인지(로그 맨 앞 배너로 기록). */
    public byte[] fetchLog(String scenario) throws IOException {
        HuDiag.enter("로그 가져오기");  // not alongside 차량 데이터 찾기 / HMI 프로세스 수집 on the same connection (12/16)
        try {
            return fetchLog0(scenario);
        } finally {
            HuDiag.exit();
        }
    }

    private byte[] fetchLog0(String scenario) throws IOException {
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
        got += appendLog(bos, MOSTLOG_PATH, "MOST 기록 (carplaymenu-most.log, 메뉴 'MOST 기록'을 켰을 때만)");
        // 2026-12-18 (Wide View 0.2.0-beta.50): 메뉴 '진단 연결 시험'의 기록(읽기만, 공조·열선·기어 찾기, 통신 원문 포함)과
        // 헤드유닛에 CAN 장치가 있는지(K-CAN 을 직접 들을 수 있는지)
        got += appendLog(bos, "/dev/shmem/carplaymenu-diag.log", "진단 연결 시험 (carplaymenu-diag.log, 카플레이 메뉴 '진단 연결 시험')");
        got += appendLog(bos, "/dev/shmem/aahud-diag.log", "진단 연결 시험 (aahud-diag.log, 안드로이드 오토 메뉴 '진단 연결 시험')");
        got += appendCmd(bos, true, "CAN 장치 확인 (hu-omap, 읽기만)",
                "echo '--- /dev 에서 can'; ls /dev 2>&1 | grep -iE 'can|kcan|vcan'; echo '--- /dev 전체'; ls /dev 2>&1 | tr '\\n' ' '; echo; "
                + "echo '--- CAN 관련 프로그램'; pidin -f an 2>&1 | grep -iE 'can|kcan|vehicle|vdm|body|clim|ihk|hvac'");
        got += appendCmd(bos, false, "CAN 장치 확인 (hu-jacinto, 읽기만)",
                "echo '--- /dev 에서 can'; ls /dev 2>&1 | grep -iE 'can|kcan|vcan'; "
                + "echo '--- CAN 관련 프로그램'; pidin -f an 2>&1 | grep -iE 'can|kcan|vehicle|vdm|body|clim|ihk|hvac'");
        // 2026-12-16 (car: the clusterhud service stopped answering 6 min in, its reason not in this log): the service's own log, whether
        // it still runs (it is a /bin/cat with the service preloaded), and the system log's lines about it
        got += appendLog(bos, "/dev/shmem/clusterhud.log", "clusterhud 서비스 로그 (clusterhud.log, Wide View 0.2·2.0)");
        // 2026-12-24 (CP Wide View 1.0.22 '앱 화면 캡처 시험'): Connectivity 안 시험 라이브러리의 로그(그림·키프레임 수, 걸린 시간)
        got += appendLog(bos, "/dev/shmem/cppinch.log", "Connectivity 로그 (cppinch.log, 앱 화면 캡처 시험)");
        got += appendCmd(bos, true, "clusterhud 서비스: 살아 있는지 (hu-omap pidin)",
                "pidin -f anA 2>&1 | grep -iE 'clusterhud|bin/cat' | grep -v grep; echo '--- 환경에 clusterhud 가 있는 프로세스'; "
                + "pidin env 2>/dev/null | grep -i 'clusterhud' | tail -n 20; echo '--- 서비스 폴더'; ls -l /var/opt/hmi/data/rw/clusterhud 2>&1");
        got += appendCmd(bos, true, "시스템 로그: clusterhud·비정상 종료 (hu-omap sloginfo)",
                "sloginfo 2>&1 | grep -iE 'clusterhud|chs|SIGSEGV|SIGBUS|SIGABRT|fault|terminat|dumper|core' | tail -n 200");
        // 폰 연결 진단(읽기만): Wi-Fi 장치·연결 프로그램·시스템 로그. CarPlay/AA 가 안 붙을 때 원인(무선 모듈, Connectivity, mm-ipod)을 본다.
        got += appendCmd(bos, true, "네트워크 장치 (hu-omap ifconfig)", "ifconfig 2>&1");
        got += appendCmd(bos, true, "연결 관련 프로그램 (hu-omap pidin)",
                "pidin -f an 2>&1 | grep -iE 'wlan|wifi|hostapd|wpa|dhcp|io-pkt|ipod|carplay|aad|conn|bt|blue'");
        got += appendCmd(bos, true, "시스템 로그: Wi-Fi·CarPlay (hu-omap sloginfo)",
                "sloginfo 2>&1 | grep -iE 'wlan|wifi|wi-fi|hostapd|wpa|firmware|carplay|airplay|iap|ipod|bluetooth|aad' | tail -n 400");
        got += appendCmd(bos, true, "시스템 로그 전체 끝부분 (hu-omap sloginfo, 마지막 800줄)", "sloginfo 2>&1 | tail -n 800");
        got += appendCmd(bos, true, "CarPlay 실행 파일 (원본과 보관본)",
                "ls -l /opt/conn/bin/carplay/ /var/opt/carplay-advanced-backups/originals/ 2>&1; "
                + "O=/var/opt/carplay-advanced-backups/originals; "
                + "echo '--- 원래 위치 (.path)'; for f in $O/*.path; do echo \"$f -> $(cat $f)\"; done; "
                + "echo '--- 지금 파일 (링크면 -> 표시)'; ls -l /opt/conn/bin/Connectivity /opt/conn/data/carplay/carplay.ini "
                + "/opt/conn/bin/Connectivity.orig /var/opt/hmi/data/rw/carplaymenu 2>&1; "
                + "echo '--- 체크섬 (지금 / 보관본)'; cksum /opt/conn/bin/Connectivity $O/Connectivity "
                + "/opt/conn/bin/carplay/mm-ipod $O/mm-ipod /opt/conn/data/carplay/carplay.ini $O/carplay.ini 2>&1; "
                + "echo '--- carplay.ini 차이'; diff $O/carplay.ini /opt/conn/data/carplay/carplay.ini 2>&1 | tail -n 60; "
                + "echo '--- 부팅 훅'; ls -l /var/opt/hmi/data/rw/carplaymenu/boot.sh /fs/sda1/opt/hmi/data/ID5/carplaymenu 2>&1");
        got += appendCmd(bos, true, "Wi-Fi 칩·드라이버 (hu-omap, 읽기만)",
                "echo '--- 드라이버 로그'; sloginfo 2>&1 | grep -iE 'uap|mlan|sdio|sd8|fw|firmware|wlan|wifi|marvell|802' | tail -n 200; "
                + "echo '--- io-pkt 에 붙은 드라이버'; pidin -p io-pkt-v6-hc mem 2>&1 | grep -iE 'devnp|\\.so' | tail -n 40; "
                + "echo '--- Wi-Fi 관련 파일'; ls -l /lib/dll 2>&1 | grep -iE 'mlan|uap|wlan|wifi|sd8|marvell'; "
                + "find /lib /etc /opt/conn /usr/lib -iname '*sd8*' -o -iname '*mlan*' -o -iname '*uap*' -o -iname '*wlan*' 2>/dev/null | tail -n 40; "
                + "echo '--- 저장된 설정 (persistence, 최근 바뀐 순)'; ls -lt /var/opt/sys/persistence/normal 2>&1 | tail -n 40; "
                + "ls -l /var/opt/sys/persistence/early /var/opt/sys/persistence/normal 2>&1 | grep -iE 'wlan|wifi|conn|carplay|a4a|blue|phone|device' ; "
                + "echo '--- conn 설정 폴더'; ls -lR /var/opt/conn 2>&1 | tail -n 80");
        got += appendCmd(bos, false, "연결 관련 프로그램 (hu-jacinto pidin)",
                "pidin -f an 2>&1 | grep -iE 'bt|blue|iap|carplay|aad|conn|wlan|wifi'");
        got += appendCmd(bos, false, "네트워크 장치 (hu-jacinto ifconfig)", "ifconfig 2>&1");
        got += appendCmd(bos, false, "시스템 로그: Wi-Fi (hu-jacinto sloginfo)",
                "sloginfo 2>&1 | grep -iE 'wlan|wifi|wi-fi|hostapd|wpa|firmware|carplay|bluetooth' | tail -n 300");
        if (got == 0)
            throw new IOException("로그가 비어 있습니다. 디버그 로그를 켠 뒤 안내를 시작하고(턴을 몇 번 지나가야 기록됨), 시동 끄기 전에 가져오세요.");
        byte[] all = stripNul(bos.toByteArray());
        say("로그 " + String.format("%,d", all.length) + " 바이트 가져옴(" + got + "개 파일, 시나리오: " + scenario + ").");
        return all;
    }

    /** CP Wide View 1.0.22 '앱 화면 캡처 시험'이 헤드유닛 RAM 에 남긴 영상 파일들(H.264 그대로): CarPlay 화면 키프레임
     *  (mainscreen.h264), 계기판 화면(cluster.h264, 앱이 지원할 때만). 없으면 빈 목록. 이름 → 바이트, 받은 순서.
     *  12/26 실차: '로그 가져오기 중'이 10분 멈춤 — 카플레이가 켜져 있으면 파일이 계속 자라고(2초마다 키프레임, 24 MB 에서
     *  처음부터) 느린 연결(hu-jacinto → on -f hu-omap)에선 cat 이 끝을 못 따라잡음. 그래서 먼저 헤드유닛 안에서 복사본을
     *  만들고(그 순간 크기 고정) 그 복사본만, 진행률(10 %마다)을 보이며 받는다. */
    public java.util.LinkedHashMap<String, byte[]> fetchScreenFiles() {
        java.util.LinkedHashMap<String, byte[]> out = new java.util.LinkedHashMap<>();
        for (String name : new String[] { "mainscreen.h264", "cluster.h264" }) {
            final String src = "/dev/shmem/" + name, snap = "/dev/shmem/." + name + ".snap";
            try {
                HuShell.Result st = omap("[ -s " + src + " ] && cp " + src + " " + snap + " && ls -l " + snap, 60000);
                long size = -1;
                if (st.ok() && st.out != null) {
                    String[] f = new String(st.out, "ISO-8859-1").trim().split("\\s+");
                    if (f.length >= 5) try { size = Long.parseLong(f[4]); } catch (NumberFormatException ignore) { }
                }
                if (size <= 0) continue;   // 없음(시험 꺼짐)
                final String label = name;
                final long total = size;
                say("· 앱 화면 캡처 " + name + ": " + String.format("%,d", size) + " 바이트 받는 중…");
                final int[] shown = { 0 };
                final long t0 = System.currentTimeMillis();
                HuShell.Result r = hu.exec(omapCmd("cat " + snap), null, (done, all) -> {
                    int pct = all > 0 ? (int) (done * 100 / all) : 0;
                    if (pct >= shown[0] + 10 && pct < 100) {
                        shown[0] = pct - pct % 10;
                        long sec = Math.max(1, (System.currentTimeMillis() - t0) / 1000);
                        say("  " + label + " " + shown[0] + " % (" + String.format("%,d", done / 1024 / sec) + " KB/s)");
                    }
                }, total, 120000);
                if (r.ok() && r.out != null && r.out.length > 0) {
                    out.put(name, r.out);
                    long sec = Math.max(1, (System.currentTimeMillis() - t0) / 1000);
                    say("· 앱 화면 캡처 " + name + ": " + String.format("%,d", r.out.length) + " 바이트 (" + sec + "초)");
                }
            } catch (Exception e) {
                say("· 앱 화면 캡처 " + name + ": 받기 실패 (" + e.getMessage() + ")");
            } finally {
                try { omap("rm -f " + snap, 30000); } catch (Exception ignore) { }
            }
        }
        return out;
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
            HuShell.Result r = hu.exec(omapCmd("cat " + q(path)), null, null, 0, 120000);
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

    /** 명령 하나의 출력을 헤더와 함께 bos 에 덧붙인다(omap: hu-omap 에서, 아니면 접속한 노드 hu-jacinto 에서). 성공 1, 비면 0. */
    private int appendCmd(java.io.ByteArrayOutputStream bos, boolean omap, String title, String cmd) {
        try {
            HuShell.Result r = hu.exec(omap ? omapCmd(cmd) : cmd, null, null, 0, 60000);
            if (r.out == null || r.out.length == 0) { say("· " + title + ": 없음"); return 0; }
            String hdr = "\n==================== " + title + " (" + String.format("%,d", r.out.length) + " 바이트) ====================\n";
            bos.write(hdr.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            bos.write(r.out, 0, Math.min(r.out.length, 512 * 1024));
            bos.write('\n');
            say("· " + title + ": " + String.format("%,d", r.out.length) + " 바이트");
            return 1;
        } catch (Exception e) {
            say("· " + title + ": 실패 (" + e.getMessage() + ")");
            return 0;
        }
    }

    /** 파일 업로드 후 바이트 단위 재검증(cmp 대응). */
    private void send(byte[] data, String remotePath, String label) throws IOException {
        say("업로드: " + label + " (" + String.format("%,d", data.length) + " 바이트)");
        sendVerified(data, remotePath, label, 180000);
    }

    // ------------------------------------------------------------------ 설치

    /** HUD 플러그인 설치. 성공 시 true. */
    public boolean install() throws IOException {
        File script = new File(payloadCarplayDir, "carplay-advanced.sh");
        if (!script.isFile()) throw new IOException("payload 에 carplay-advanced.sh 가 없습니다: " + script);
        final String[] files = filesFor(payloadCarplayDir);
        if (files == FILES_20) say("2.0 계열 payload (clusterhud 서비스 포함)");
        for (String f : files) {
            File src = new File(payloadCarplayDir, f);
            if (!src.isFile()) throw new IOException("payload 에 " + f + " 가 없습니다. 릴리스가 손상됐을 수 있습니다.");
        }

        detectNode();

        // 12/20: 예전 CarPlay HUD(1.6 계열, 다른 앱 설치분) 흔적이 남아 있으면 HUD 에 따로 그림을 보내 화면이 끼어들고 깨진다 → 설치 전에 찾아 백업 폴더로 옮김
        cleanOldHud();

        say("업로드 폴더 준비…");
        HuShell.Result mk = omap("rm -rf " + STAGE + "; mkdir -p " + STAGE + "/CarPlayMenu");
        if (!mk.ok()) throw new IOException(STAGE + " 를 만들 수 없습니다: " + mk.text());

        send(readFile(script), STAGE + "/carplay-advanced.sh", "carplay-advanced.sh");
        for (String f : files)
            send(readFile(new File(payloadCarplayDir, f)), STAGE + "/CarPlayMenu/" + f, f);
        say("업로드 및 검증 완료 — 모든 파일이 원본과 일치합니다.");

        String args = "install --payload " + STAGE + "/CarPlayMenu --kind id6 --mode hud --yes";
        say("헤드유닛에서 설치 실행 중…");
        HuShell.Result run = omap("/bin/sh " + STAGE + "/carplay-advanced.sh " + args);
        for (String ln : run.text().split("\n")) if (!ln.isEmpty()) say("  │ " + ln);

        say("업로드 폴더 정리…");
        try { omap("rm -rf " + STAGE); } catch (Exception ignored) {}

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
                    if ("0".equals(val) && FLAG_SWITCHES.contains(name)) {
                        // 켜고 끄는 스위치는 파일이 "있으면 켬"(렌더러 readSwitch). "0" 을 써 두면 오히려 켜지므로 지운다.
                        omap("rm -f " + q(SW_DIR + "/" + name));
                    } else {
                        send(val.getBytes(java.nio.charset.StandardCharsets.UTF_8), SW_DIR + "/" + name, name);
                    }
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

    /** 설치 전: 예전 HUD 흔적을 찾아 있으면 백업 폴더로 옮긴다(자동, 사용자가 따로 누를 필요 없음; 되돌리기는 uninstall 에서 지움). 실패해도 계속. */
    private void cleanOldHud() {
        try {
            OldHudScan os = new OldHudScan(hu, log);
            OldHudScan.Report rep = os.scan();
            if (!rep.stray.isEmpty()) os.clean(rep);
            if (!rep.notes.isEmpty()) say("  위 알림은 재부팅하면 사라져야 합니다(끝나면 재부팅 권장).");
        } catch (IOException e) {
            say("예전 HUD 흔적 찾기 건너뜀: " + e.getMessage());
        }
    }

    /** 되돌리기(복구). carplay-advanced.sh uninstall 을 온유닛에서 실행. */
    public boolean uninstall() throws IOException {
        File script = new File(payloadCarplayDir, "carplay-advanced.sh");
        if (!script.isFile()) throw new IOException("payload 에 carplay-advanced.sh 가 없습니다.");
        detectNode();
        // 12/21: 되돌리기(제거) 때는 예전 HUD 흔적(다른 앱·예전 버전이 남긴 HUD 프로그램)과 예전에 옮겨 둔 백업까지 지운다
        try {
            OldHudScan os = new OldHudScan(hu, log);
            os.remove(os.scan());
        } catch (IOException e) {
            say("예전 HUD 흔적 지우기 건너뜀: " + e.getMessage());
        }
        HuShell.Result mk = omap("rm -rf " + STAGE + "; mkdir -p " + STAGE);
        if (!mk.ok()) throw new IOException(STAGE + " 를 만들 수 없습니다: " + mk.text());
        send(readFile(script), STAGE + "/carplay-advanced.sh", "carplay-advanced.sh");
        say("헤드유닛에서 되돌리기 실행 중…");
        HuShell.Result run = omap("/bin/sh " + STAGE + "/carplay-advanced.sh uninstall --yes");
        for (String ln : run.text().split("\n")) if (!ln.isEmpty()) say("  │ " + ln);
        try { omap("rm -rf " + STAGE); } catch (Exception ignored) {}
        if (run.ok()) say("되돌리기 완료.");
        return run.ok();
    }

    /** 상태 조회(status). 설치 여부 확인용. */
    public String status() throws IOException {
        File script = new File(payloadCarplayDir, "carplay-advanced.sh");
        detectNode();
        omap("rm -rf " + STAGE + "; mkdir -p " + STAGE);
        send(readFile(script), STAGE + "/carplay-advanced.sh", "carplay-advanced.sh");
        HuShell.Result run = omap("/bin/sh " + STAGE + "/carplay-advanced.sh status");
        try { omap("rm -rf " + STAGE); } catch (Exception ignored) {}
        return run.text();
    }

    /** 헤드유닛 재부팅(HUD 메뉴 반영). 성공 시 true. 안심주행 패처와 동일한 방식. */
    public boolean reboot() throws IOException {
        say("재부팅 명령 전송…");
        return appReset("재부팅 요청됨: %s", "연결이 끊겼습니다 — 재부팅이 시작된 것으로 봅니다.",
                "SSH 재부팅 명령이 모두 실패했습니다.", 20000, false);
    }

    // ------------------------------------------------------------------ 유틸

    private static byte[] readFile(File f) throws IOException { return Files.readAllBytes(f.toPath()); }
}
