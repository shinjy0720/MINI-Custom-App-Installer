package com.evo6.minihud.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * EntryNav2 CarPlay HUD(cerary/mini-entrynav2-carplay-hud) 설치 엔진 — BMW/MINI EntryNav2(EntryEVO, 리눅스) 전용.
 *
 * 안전 설계(원작자 README 의 배포 순서를 그대로 따름):
 *  1) 먼저 'RAM 설치' — 실행 파일은 /tmp, systemd drop-in 은 /run 에만 쓴다. 둘 다 메모리라
 *     재부팅하면 아무 흔적 없이 원래대로 돌아간다. 플래시(루트)는 건드리지 않는다.
 *  2) '검증' — hud_probe 로 MOST 연결·HUD 장치(0x82/0x00)·브리지 동작을 확인하고,
 *     원하면 8초짜리 HUD 자체 그리기(--test-draw)로 폰 없이 화면에 직접 떠보게 한다.
 *  3) 검증이 좋으면 '영구 설치' — 루트를 잠깐 쓰기 가능으로 바꿔 /opt/hud-port 와
 *     /etc/systemd/system 에 옮긴다. CARPLAY drop-in 에는 '한 부팅에 3번 이상 재시작하면
 *     자동으로 순정 CARPLAY 로 되돌아가는' 부팅 루프 가드가 들어 있다.
 *  4) '복구' — 설치한 파일만(설치 기록으로 추적) 지우고 순정으로 되돌린다. RAM 설치는 재부팅만 해도 원복.
 *
 * 포함하지 않는 것: 헤드유닛의 OEM 라이브러리(libvmost*). 실행 시 /usr/local/lib 에서 찾는다.
 * 크레딧: CarPlay→OEM MOST HUD core (c) 2026 cerary · PolyForm Noncommercial 1.0.0(무료·판매 금지).
 */
public final class CpHudInstallEngine {

    public interface Log { void line(String s); }

    // 헤드유닛 경로
    private static final String RUN = "/run/systemd/system";
    private static final String ETC = "/etc/systemd/system";
    private static final String PORT = "/opt/hud-port";                 // 영구 설치 위치(실행 가능 파티션)
    private static final String LIB = "/usr/local/lib";                 // OEM 런타임 라이브러리 위치
    private static final String CARPLAY_BIN = "/usr/local/bin/CARPLAY";
    private static final String APNL6_BIN = "/opt/navi/asia_navi/apnl6";
    private static final String RGD_SOCK = "/tmp/carplay_rgd.sock";
    private static final String MANIFEST = PORT + "/.installed-by-mini";   // 영구 설치 기록(복구 때 이 목록만 지움)
    private static final String VERSION_NOTE = PORT + "/.version";

    private final ShellExec hu;
    private final Log log;

    public CpHudInstallEngine(ShellExec hu, Log log) {
        this.hu = hu;
        this.log = log == null ? s -> {} : log;
    }

    private void say(String s) { log.line(s); }

    private HuShell.Result run(String cmd) throws IOException { return hu.exec(cmd, null, null, 0, 180000); }

    private boolean ok(String cmd) throws IOException { return run(cmd).ok(); }

    private static String text(HuShell.Result r) {
        String o = r.out == null ? "" : new String(r.out, StandardCharsets.UTF_8);
        String e = r.err == null ? "" : r.err;
        return (o + (e.isEmpty() ? "" : "\n" + e)).trim();
    }

    private static String q(String s) { return HuShell.q(s); }

    // ------------------------------------------------------------------ 차량 확인

    /** 리눅스 EntryNav2 이고 CarPlay·런타임 라이브러리가 있는지 확인. 첫 줄 /etc/version 을 돌려준다. */
    public String checkUnit() throws IOException {
        String t = text(run("uname -s; head -n 1 /etc/version 2>/dev/null; "
                + "test -x " + CARPLAY_BIN + " && echo @carplay; "
                + "test -e " + LIB + "/libvmostclient.so.1 && echo @vmostclient; "
                + "test -e " + LIB + "/libvmost.so.1 && echo @vmost; "
                + "test -x " + APNL6_BIN + " && echo @apnl6; "
                + "command -v systemctl >/dev/null && echo @systemctl"));
        String[] ln = t.split("\n");
        if (ln.length == 0 || !ln[0].trim().equals("Linux"))
            throw new IOException("EntryNav2(리눅스) 헤드유닛이 아닙니다 (uname: " + (ln.length > 0 ? ln[0].trim() : "?")
                    + "). 이 기능은 EntryNav2 전용입니다 — NBT Evo/NBT 는 다른 탭을 쓰세요.");
        if (!t.contains("@systemctl")) throw new IOException("systemd(systemctl)가 없습니다 — 지원하지 않는 헤드유닛입니다.");
        if (!t.contains("@carplay"))
            throw new IOException(CARPLAY_BIN + " 가 없습니다 — 이 헤드유닛에 CarPlay 가 깔려 있어야 합니다(EntryNav2 CarPlay).");
        if (!t.contains("@vmostclient") || !t.contains("@vmost"))
            throw new IOException("OEM 라이브러리(" + LIB + "/libvmost*.so.1)가 없습니다 — 이 HUD 는 그 라이브러리를 실행 시 사용합니다. "
                    + "EntryNav2 가 아니거나 내비 구성이 달라 설치할 수 없습니다.");
        String ver = ln.length > 1 && !ln[1].startsWith("@") ? ln[1].trim() : "?";
        say("시스템: Linux · iDrive 소프트웨어 " + ver + " · CarPlay 있음" + (t.contains("@apnl6") ? " · 중규 내비(apnl6) 있음" : " · 중규 내비 없음(과속카메라 양보 기능은 건너뜀)"));
        return ver;
    }

    private boolean hasApnl6() throws IOException { return ok("test -x " + APNL6_BIN); }

    // ------------------------------------------------------------------ 올리기

    private void putBin(CpHudPayload p, String name, String dir) throws IOException {
        byte[] d = p.bin(name);
        HuShell.Result w = hu.exec("cat > " + q(dir + "/" + name), d, null, 0, 600000);
        if (!w.ok()) throw new IOException(dir + "/" + name + " 쓰기 실패: " + text(w));
    }

    private void putText(String content, String path) throws IOException {
        HuShell.Result w = hu.exec("cat > " + q(path), content.getBytes(StandardCharsets.UTF_8), null, 0, 60000);
        if (!w.ok()) throw new IOException(path + " 쓰기 실패: " + text(w));
    }

    // ------------------------------------------------------------------ RAM 설치(재부팅하면 원복)

    /**
     * RAM 설치 — 실행 파일은 /tmp, drop-in 은 /run 에만. 플래시는 안 건드린다.
     * 재부팅하면 전부 사라지므로, 잘못돼도 시동만 껐다 켜면 순정으로 돌아온다.
     */
    public boolean installRam(CpHudPayload p) throws IOException {
        checkUnit();
        if (!text(run("pidof hud_bridge; true")).isEmpty()) {
            say("이미 브리지가 돌고 있습니다 — 먼저 정리합니다.");
            cleanupRam();
        }
        say("RAM 설치 (플래시 안 건드림 · 재부팅하면 원복)…");

        say("  실행 파일을 /tmp 로 올리는 중…");
        for (String b : CpHudPayload.BINS) putBin(p, b, "/tmp");
        if (!ok("chmod 0755 /tmp/hud_bridge /tmp/carplay-shim.so /tmp/apnl6-hud-shim.so /tmp/rgd_listen /tmp/hud_probe"))
            throw new IOException("실행 권한 설정 실패(/tmp).");

        say("  systemd drop-in 을 /run 에 쓰는 중…");
        if (!ok("mkdir -p " + RUN + " " + RUN + "/CARPLAY.service.d"))
            throw new IOException("폴더 생성 실패(" + RUN + ").");
        putText(p.unit("hud-bridge.service"), RUN + "/hud-bridge.service");
        putText(p.unit("CARPLAY.service.d/hud-shim.conf"), RUN + "/CARPLAY.service.d/hud-shim.conf");
        boolean apnl6 = hasApnl6();
        if (apnl6) {
            ok("mkdir -p " + RUN + "/apnl6.service.d");
            putText(p.unit("apnl6.service.d/hud-oem-obs.conf"), RUN + "/apnl6.service.d/hud-oem-obs.conf");
        }

        say("  systemd 다시 읽고 브리지 시작, CarPlay 재시작…");
        run("systemctl daemon-reload");
        rm("/tmp/.hud_shim_tries /tmp/.hud_apnl6_tries");
        HuShell.Result s = run("systemctl start hud-bridge.service");
        if (!s.ok()) {
            say("  브리지 시작 실패: " + text(s));
            cleanupRam();
            throw new IOException("hud-bridge 를 시작하지 못했습니다 — 설치를 되돌렸습니다(아무것도 안 바뀜).");
        }
        run("systemctl restart CARPLAY.service");
        if (apnl6) run("systemctl try-restart apnl6.service");
        Thread.yield();
        say("RAM 설치 완료. 이제 '검증'을 눌러 확인하세요. 폰에서 CarPlay 길안내를 켜면 계기판/HUD 에 떠야 합니다.");
        say("되돌리려면: 그냥 재부팅하거나 '복구'를 누르세요.");
        return true;
    }

    // ------------------------------------------------------------------ 검증

    public static final class Verify {
        public boolean ok = false;           // 핵심 통과 여부(브리지 동작 + MOST 연결)
        public boolean vmost = false;         // vmostd 연결 + own_addr
        public boolean bridgeActive = false;  // hud-bridge.service active
        public boolean sockReady = false;     // /tmp/carplay_rgd.sock
        public boolean hudDevice = false;     // 0x82/0x00 HUDTerminal 레지스트리 확인
        public String ownAddr = "?";
        public final List<String> notes = new ArrayList<>();
    }

    /** 설치 후 점검: hud_probe --status(+ --probe-read)로 MOST·HUD·브리지 상태를 본다. */
    public Verify verify() throws IOException {
        checkUnit();
        Verify v = new Verify();
        String probe = probeBin();
        if (probe == null) throw new IOException("hud_probe 가 헤드유닛에 없습니다 — 먼저 설치(RAM 또는 영구)하세요.");

        say("검증: hud_probe --status (MOST 연결·주소 확인)…");
        String st = text(run("cd /tmp && LD_LIBRARY_PATH=" + LIB + " " + probe + " --status 2>&1; true"));
        for (String ln : st.split("\n")) if (!ln.trim().isEmpty()) say("    " + ln.trim());
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("own_addr=0x([0-9a-fA-F]+)").matcher(st);
        if (m.find()) {
            v.ownAddr = "0x" + m.group(1);
            v.vmost = !m.group(1).replaceAll("0", "").isEmpty();   // 0x0000 이 아니면 연결됨
        }
        v.hudDevice = st.contains("0x82") || st.toLowerCase().contains("hud");

        say("검증: hud_probe --probe-read (HUD 장치 0x82/0x00 조회)…");
        String pr = text(run("cd /tmp && LD_LIBRARY_PATH=" + LIB + " " + probe + " --probe-read 2>&1; true"));
        for (String ln : pr.split("\n")) if (!ln.trim().isEmpty()) say("    " + ln.trim());
        if (pr.contains("0x82") || pr.toLowerCase().contains("visible") || pr.toLowerCase().contains("frame")) v.hudDevice = true;

        v.bridgeActive = text(run("systemctl is-active hud-bridge.service 2>/dev/null; true")).startsWith("active");
        v.sockReady = ok("test -S " + RGD_SOCK);
        say("  hud-bridge.service: " + (v.bridgeActive ? "동작 중" : "멈춤") + " · 길안내 소켓: " + (v.sockReady ? "준비됨" : "없음")
                + " · MOST own_addr: " + v.ownAddr + " · HUD 장치(0x82/0x00): " + (v.hudDevice ? "확인" : "미확인"));

        v.ok = v.vmost && v.bridgeActive;
        if (!v.vmost) v.notes.add("MOST(vmostd) 연결이 안 됩니다 — 시동이 완전히 켜진 상태에서 다시 해 보세요.");
        if (!v.bridgeActive) v.notes.add("hud-bridge 가 멈춰 있습니다 — 다시 설치하거나 로그를 확인하세요.");
        if (!v.sockReady) v.notes.add("길안내 소켓이 아직 없습니다 — 폰에서 CarPlay 길안내를 한 번 켜면 생깁니다(없어도 설치는 정상일 수 있음).");
        if (!v.hudDevice) v.notes.add("HUD 장치(0x82/0x00)를 레지스트리에서 못 봤습니다 — 아날로그 계기판이거나 아직 준비 전일 수 있습니다. '화면 테스트'로 눈으로 확인해 보세요.");

        say(v.ok ? "검증 통과: 브리지가 MOST 에 붙어 동작 중입니다. '화면 테스트'로 눈으로도 확인하거나, 좋으면 '영구 설치'하세요."
                : "검증 미통과: " + String.join(" / ", v.notes));
        return v;
    }

    /** 폰 없이 눈으로 확인: 8초 동안 HUD 에 화살표+글자 테스트를 그린다(자동 정리). 그동안 브리지는 잠깐 멈춘다. */
    public boolean testDraw() throws IOException {
        checkUnit();
        String probe = probeBin();
        if (probe == null) throw new IOException("hud_probe 가 없습니다 — 먼저 설치하세요.");
        boolean wasActive = text(run("systemctl is-active hud-bridge.service 2>/dev/null; true")).startsWith("active");
        say("화면 테스트: 8초 동안 계기판/HUD 에 테스트 그림을 그립니다 (끝나면 자동으로 지웁니다)…");
        if (wasActive) run("systemctl stop hud-bridge.service");
        try {
            String d = text(run("cd /tmp && LD_LIBRARY_PATH=" + LIB + " " + probe + " --test-draw 2>&1; true"));
            for (String ln : d.split("\n")) if (!ln.trim().isEmpty()) say("    " + ln.trim());
        } finally {
            if (wasActive) run("systemctl start hud-bridge.service");
        }
        say("화면 테스트 끝. 계기판/HUD 에 화살표와 글자가 잠깐 떴다면 전체 경로가 정상입니다.");
        return true;
    }

    private String probeBin() throws IOException {
        if (ok("test -x " + PORT + "/hud_probe")) return PORT + "/hud_probe";
        if (ok("test -x /tmp/hud_probe")) return "/tmp/hud_probe";
        return null;
    }

    // ------------------------------------------------------------------ 영구 설치

    /**
     * 영구 설치 — RAM 검증이 좋을 때만. 루트를 잠깐 쓰기 가능으로 바꿔 /opt/hud-port 와 /etc/systemd/system 에 옮긴다.
     * 설치한 파일 목록을 {@link #MANIFEST} 에 적어 두어 '복구' 때 그 파일만 지운다.
     */
    public boolean installPersistent(CpHudPayload p) throws IOException {
        checkUnit();
        boolean apnl6 = hasApnl6();
        List<String> created = new ArrayList<>();
        // 영구 설치가 만들 파일 목록(복구 기준)
        created.add(ETC + "/hud-bridge.service");
        created.add(ETC + "/CARPLAY.service.d/hud-shim.conf");
        if (apnl6) created.add(ETC + "/apnl6.service.d/hud-oem-obs.conf");

        say("영구 설치 전 현재 상태를 기록합니다(복구용)…");
        backupNote(created);

        say("루트를 잠깐 쓰기 가능으로 바꾸고 " + PORT + " 로 복사합니다 (시동 끄지 마세요)…");
        // 1) 바이너리 → /opt/hud-port
        StringBuilder sb = new StringBuilder();
        sb.append("mount -o remount,rw / && mkdir -p ").append(PORT).append(" ")
          .append(ETC).append("/CARPLAY.service.d");
        if (apnl6) sb.append(" ").append(ETC).append("/apnl6.service.d");
        HuShell.Result mk = run(sb.toString());
        if (!mk.ok()) { run("mount -o remount,ro / || true"); throw new IOException("쓰기 모드/폴더 생성 실패: " + text(mk)); }

        boolean failed = false; String err = "";
        try {
            for (String b : CpHudPayload.BINS) putBin(p, b, PORT);
            if (!ok("chmod 0755 " + PORT + "/hud_bridge " + PORT + "/carplay-shim.so " + PORT + "/apnl6-hud-shim.so "
                    + PORT + "/rgd_listen " + PORT + "/hud_probe")) throw new IOException("실행 권한 설정 실패.");
            // 2) systemd 템플릿(영구 버전) → /etc
            putText(p.unit("hud-bridge-persist.service"), ETC + "/hud-bridge.service");
            putText(p.unit("CARPLAY.service.d/hud-shim-persist.conf"), ETC + "/CARPLAY.service.d/hud-shim.conf");
            if (apnl6) putText(p.unit("apnl6.service.d/hud-oem-obs-persist.conf"), ETC + "/apnl6.service.d/hud-oem-obs.conf");
            // 3) 설치 기록 + 버전
            putText(String.join("\n", created) + "\n", MANIFEST);
            putText(p.version + "\n", VERSION_NOTE);
        } catch (IOException e) { failed = true; err = e.getMessage(); }

        say("  flash 동기화하고 루트를 다시 읽기 전용으로…");
        HuShell.Result ro = run("sync; mount -o remount,ro / || echo '@ro-failed'");
        if (text(ro).contains("@ro-failed")) say("  참고: 읽기 전용으로 되돌리지 못했습니다 — 재부팅하면 읽기 전용으로 돌아갑니다.");
        if (failed) {
            say("  복사 중 오류 — 영구 설치를 되돌립니다: " + err);
            uninstall();
            throw new IOException("영구 설치 실패(되돌림): " + err);
        }

        // 4) RAM drop-in 정리(이름이 같은 영구 유닛이 우선되도록) 후 적용
        say("  RAM drop-in 정리하고 영구 유닛 적용…");
        rm(RUN + "/hud-bridge.service " + RUN + "/CARPLAY.service.d/hud-shim.conf " + RUN + "/apnl6.service.d/hud-oem-obs.conf");
        run("systemctl daemon-reload");
        run("systemctl enable hud-bridge.service 2>/dev/null; true");
        run("systemctl restart hud-bridge.service");
        run("systemctl restart CARPLAY.service");
        if (apnl6) run("systemctl try-restart apnl6.service");

        say("영구 설치 완료 (버전 " + p.version + "). 재부팅해도 유지됩니다.");
        say("안전장치: CARPLAY 가 한 부팅에 3번 이상 재시작하면 자동으로 순정 CARPLAY 로 되돌아갑니다.");
        say("크레딧: CarPlay→OEM MOST HUD core (c) 2026 cerary · PolyForm Noncommercial 1.0.0(무료·판매 금지) · "
                + "https://github.com/cerary/mini-entrynav2-carplay-hud");
        return true;
    }

    private void backupNote(List<String> willCreate) throws IOException {
        for (String f : willCreate) {
            boolean exists = ok("test -e " + q(f));
            say("    " + f + " : " + (exists ? "이미 있음(이전 설치로 보임 — 덮어씀)" : "새로 만듦"));
        }
        boolean port = ok("test -d " + PORT);
        if (port) say("    " + PORT + " : 이미 있음(이전 설치)");
    }

    // ------------------------------------------------------------------ 복구 / 제거

    /** 복구 = 이 앱이 설치한 것만 지우고 순정으로. RAM(재부팅으로도 원복) + 영구 둘 다 정리한다. */
    public boolean uninstall() throws IOException {
        checkUnit();
        say("복구: 이 앱이 설치한 HUD 파일만 지우고 순정 CarPlay 로 되돌립니다…");
        run("systemctl stop hud-bridge.service 2>/dev/null; true");
        run("systemctl disable hud-bridge.service 2>/dev/null; true");

        cleanupRam();

        boolean hadPersist = ok("test -f " + MANIFEST);
        if (hadPersist) {
            say("  영구 설치 흔적을 지웁니다(루트 쓰기 모드)…");
            HuShell.Result r = run("mount -o remount,rw / || exit 1; "
                    + "rm -f " + ETC + "/hud-bridge.service " + ETC + "/CARPLAY.service.d/hud-shim.conf "
                    + ETC + "/apnl6.service.d/hud-oem-obs.conf; "
                    + "rmdir " + ETC + "/CARPLAY.service.d 2>/dev/null; rmdir " + ETC + "/apnl6.service.d 2>/dev/null; "
                    + "rm -rf " + PORT + "; e=$?; sync; mount -o remount,ro / || echo '@ro-failed'; exit $e");
            if (text(r).contains("@ro-failed")) say("  참고: 읽기 전용으로 되돌리지 못했습니다 — 재부팅하면 돌아갑니다.");
            if (!r.ok()) throw new IOException("영구 파일 삭제 실패: " + text(r));
        } else {
            say("  영구 설치 기록이 없습니다 — RAM 설치만 정리했습니다.");
        }

        run("systemctl daemon-reload");
        run("systemctl restart CARPLAY.service");
        if (hasApnl6()) run("systemctl try-restart apnl6.service");
        say("복구 완료. 순정 CarPlay 로 돌아갔습니다" + (hadPersist ? " (영구 설치 제거됨)." : " (RAM 설치는 재부팅으로도 사라집니다)."));
        return true;
    }

    private void cleanupRam() throws IOException {
        rm(RUN + "/hud-bridge.service " + RUN + "/CARPLAY.service.d/hud-shim.conf " + RUN + "/apnl6.service.d/hud-oem-obs.conf");
        run("rmdir " + RUN + "/CARPLAY.service.d 2>/dev/null; rmdir " + RUN + "/apnl6.service.d 2>/dev/null; true");
        rm("/tmp/hud_bridge /tmp/carplay-shim.so /tmp/apnl6-hud-shim.so /tmp/rgd_listen /tmp/hud_probe");
        rm("/tmp/.hud_shim_tries /tmp/.hud_apnl6_tries " + RGD_SOCK + " /tmp/hud_log.sock /tmp/hud_log_ingest.sock /tmp/hud_oem_obs.sock");
        run("systemctl daemon-reload");
    }

    private void rm(String paths) throws IOException { run("rm -f " + paths + " 2>/dev/null; true"); }

    // ------------------------------------------------------------------ 상태 / 재부팅

    public String status() throws IOException {
        String ver = checkUnit();
        StringBuilder b = new StringBuilder();
        boolean persist = ok("test -f " + MANIFEST);
        boolean ramBin = ok("test -x /tmp/hud_bridge");
        boolean active = text(run("systemctl is-active hud-bridge.service 2>/dev/null; true")).startsWith("active");
        boolean running = !text(run("pidof hud_bridge; true")).isEmpty();
        String note = persist ? text(run("cat " + VERSION_NOTE + " 2>/dev/null; true")) : "";

        b.append("EntryNav2 HUD: ");
        if (persist) b.append("영구 설치됨").append(note.isEmpty() ? "" : " (" + note + ")");
        else if (ramBin || active || running) b.append("RAM 설치됨(재부팅하면 사라짐)");
        else b.append("설치 안 됨");
        b.append('\n');
        b.append("브리지 동작: ").append(running || active ? "예" : "아니오").append('\n');
        b.append("길안내 소켓: ").append(ok("test -S " + RGD_SOCK) ? "준비됨" : "없음(폰 길안내 켜면 생김)").append('\n');
        b.append("중규 내비(apnl6): ").append(hasApnl6() ? "있음(과속카메라 양보 연동)" : "없음").append('\n');
        b.append("iDrive 소프트웨어: ").append(ver);
        return b.toString();
    }

    /** 재시작: 연결이 끊기면 재시작 중으로 본다. */
    public boolean reboot() throws IOException {
        checkUnit();
        say("헤드유닛을 재시작합니다 (화면이 꺼졌다가 돌아옵니다)…");
        try {
            hu.exec("sync; (sleep 1; reboot) >/dev/null 2>&1 &", null, null, 0, 15000);
        } catch (IOException e) {
            say("연결이 끊겼습니다: 재시작 중입니다.");
        }
        return true;
    }
}
