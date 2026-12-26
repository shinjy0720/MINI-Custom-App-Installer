package com.evo6.minihud.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * "EntryNav2 HUD 고급설정" 설치 엔진 — BMW/MINI EntryNav2(EntryEVO, 리눅스) 전용.
 *
 * 무엇: NBT Evo 'CarPlay HUD 고급설정'과 같은 그리기 코드(hud.h + MINI 패치, 같은 커밋)를 EntryNav2 용으로 빌드한 렌더러 mini_hud.
 *   CarPlay(또는 EntryNav2 AA HUD 의 shim)가 보내는 길안내(/tmp/carplay_rgd.sock)를 받아, NBT 와 같은 화살표·글자·배치로
 *   HUD 에 그린다. 연결(OEM libvmostclient, 인스턴스 만들기, 순정 내비 양보)은 cerary hud_bridge 가 실차에서 확인한 순서 그대로.
 *
 * 설치 방식(완전 가역): cerary 렌더러(hud_bridge)가 도는 hud-bridge.service 에 drop-in 하나를 얹어 ExecStart 만 mini_hud 로 바꾼다.
 *   drop-in 을 지우면 cerary 렌더러로 돌아간다. 그래서 먼저 'EntryNav2 CarPlay HUD'(또는 'EntryNav2 Android Auto HUD')가 설치돼
 *   있어야 한다(CarPlay 쪽 shim·서비스를 그쪽이 깐다).
 *   · RAM 설치: /tmp/mini_hud + /run/systemd/system/hud-bridge.service.d/minihud.conf — 재부팅하면 원래대로.
 *   · 영구 설치: /opt/hud-port/mini_hud + /etc/systemd/system/hud-bridge.service.d/minihud.conf (루트를 잠깐 쓰기 가능으로).
 *   · 안전장치: 한 부팅에 mini_hud 가 5번 시작되면(죽고 재시작 반복) 자동으로 cerary 렌더러로 돌아간다. 설정 폴더에
 *     renderer-off 파일이 있어도 cerary 렌더러를 쓴다.
 * 설정: /var/local/data/minihud/ 의 스위치 파일(NBT 플러그인과 같은 이름: hud_guidance, hud_lanes_strip …). mini_hud 가 몇 초마다
 *   다시 읽으므로 재시작 없이 적용된다.
 * 크레딧: 그리기 st1ng/nbtevo-carplay-advanced + MINI 패치, HUD 연결 연구 (c) 2026 cerary — 둘 다 PolyForm Noncommercial 1.0.0.
 */
public final class En2HudInstallEngine extends HuEngine {

    public static final String SW = "/var/local/data/minihud";
    private static final String RUN_D = "/run/systemd/system/hud-bridge.service.d";
    private static final String ETC_D = "/etc/systemd/system/hud-bridge.service.d";
    private static final String DROPIN = "minihud.conf";
    private static final String PORT = "/opt/hud-port";
    private static final String RAM_BIN = "/tmp/mini_hud";
    private static final String PERSIST_BIN = PORT + "/mini_hud";
    private static final String MANIFEST = PORT + "/.minihud-installed";
    private static final String TRIES = "/tmp/.minihud_tries";
    private static final String LOG = "/tmp/minihud.log";
    private static final String STATE = "/tmp/minihud.state";
    private static final String LIB = "/usr/local/lib";

    /** 앱에서 켜고 끄는 스위치(이름 → 설명). 값이 있는 것은 {@link #setSwitch} 로. */
    public static final String[][] TOGGLES = {
            {"hud_guidance", "HUD 길안내 표시"},
            {"hud_en2_idle", "경로 없을 때 화면 (시험: 주행 시간·그림·곡 제목)"},
            {"hud_adas", "과속·구간단속 카메라 (차에 GPS 가 있는 EntryNav2)"},
            {"hud_lanes_strip", "차선을 아래 차선 칸에 (시험)"},
            {"hud_eta_off", "위 줄(남은 거리·도착 시간) 끄기"},
            {"hud_art_off", "그림 화살표 대신 선 화살표"},
            {"hud_scroll_off", "긴 도로명 흘려 보기 끄기"},
            {"hud_arrow_warn_off", "단속 중 과속 때 화살표 주황 끄기"},
            {"hud_debug", "HUD 디버그 로그"},
            {"renderer-off", "우리 렌더러 끄기 (cerary 렌더러 사용)"},
    };

    public En2HudInstallEngine(ShellExec hu, Log log) { super(hu, log, 180000); }

    /** hud-bridge.service 의 ExecStart 를 mini_hud 로(없거나 안전장치에 걸리면 cerary hud_bridge). */
    static String dropin() {
        return "# MINI Custom App Installer: EntryNav2 HUD 고급설정 (mini_hud). 이 파일을 지우면 cerary 렌더러(hud_bridge)로 돌아갑니다.\n"
                + "[Service]\n"
                + "ExecStart=\n"
                + "ExecStart=/bin/sh -c 'M=" + RAM_BIN + "; [ -x \"$M\" ] || M=" + PERSIST_BIN + "; "
                + "n=$(wc -l 2>/dev/null < " + TRIES + "); case \"$n\" in \"\"|*[!0-9]*) n=0 ;; esac; "
                + "if [ -x \"$M\" ] && [ ! -f " + SW + "/renderer-off ] && [ \"$n\" -lt 5 ]; then echo 1 >> " + TRIES + "; exec \"$M\"; fi; "
                + "for o in /tmp/hud_bridge " + PORT + "/hud_bridge; do [ -x \"$o\" ] && exec \"$o\"; done; exit 1'\n";
    }

    // ------------------------------------------------------------------ 확인

    /** EntryNav2(리눅스) + systemd + OEM 라이브러리 + hud-bridge.service(cerary 렌더러) 확인. */
    public void checkUnit() throws IOException {
        String t = text(run("uname -s; command -v systemctl >/dev/null && echo @systemctl; "
                + "test -e " + LIB + "/libvmostclient.so.1 && echo @vmost; "
                + "test -e /etc/systemd/system/hud-bridge.service && echo @unit-etc; "
                + "test -e /run/systemd/system/hud-bridge.service && echo @unit-run; "
                + "test -x " + PORT + "/hud_bridge && echo @bridge-port; test -x /tmp/hud_bridge && echo @bridge-tmp"));
        String[] ln = t.split("\n");
        if (ln.length == 0 || !ln[0].trim().equals("Linux"))
            throw new IOException("EntryNav2(리눅스) 헤드유닛이 아닙니다 (uname: " + (ln.length > 0 ? ln[0].trim() : "?")
                    + "). NBT Evo 는 'CarPlay HUD' 탭의 HUD 고급설정을 쓰세요.");
        if (!t.contains("@systemctl")) throw new IOException("systemd(systemctl)가 없습니다 — 지원하지 않는 헤드유닛입니다.");
        if (!t.contains("@vmost"))
            throw new IOException("OEM 라이브러리(" + LIB + "/libvmostclient.so.1)가 없습니다 — HUD 에 그릴 수 없는 구성입니다.");
        if (!t.contains("@unit-etc") && !t.contains("@unit-run"))
            throw new IOException("hud-bridge.service 가 없습니다 — 이 버전엔 기본 패키지가 안 들어 있습니다. 최신 Wide View 를 고르거나 "
                    + "먼저 'EntryNav2 CarPlay HUD' 를 설치(RAM 또는 영구)하세요.");
        say("시스템: Linux · OEM 라이브러리 있음 · hud-bridge.service " + (t.contains("@unit-etc") ? "영구 설치" : "RAM 설치")
                + " · cerary 렌더러 " + (t.contains("@bridge-port") || t.contains("@bridge-tmp") ? "있음(되돌릴 곳)" : "없음"));
    }

    private void putText(String content, String path) throws IOException {
        sendVerified(content.getBytes(StandardCharsets.UTF_8), path, path, 60000);
    }

    /** 처음 설치 때만 설정 폴더와 기본값(MINI + HUD, 6WA 배치, 전송 방식 0, 길안내 켜짐). 있으면 손대지 않는다. */
    private void seedSettings() throws IOException {
        if (ok("test -d " + SW)) { say("  설정 폴더가 이미 있습니다 — 설정은 그대로 둡니다 (" + SW + ")."); return; }
        HuShell.Result r = run("mkdir -p " + SW + " && : > " + SW + "/hud_guidance && echo mini_hud > " + SW + "/hud_car && "
                + "echo 6wa > " + SW + "/hud_layout && echo 0 > " + SW + "/hud_tx");
        if (!r.ok()) throw new IOException("설정 폴더를 만들 수 없습니다(" + SW + "): " + text(r));
        say("  설정 폴더를 만들고 기본값을 넣었습니다 (" + SW + ").");
    }

    /**
     * 12/19: 과속·구간단속 카메라 DB. GPS 가 있는 EntryNav2 는 mini_hud 가 /dev/shm/Shm_GnsssvGpsInfo(읽기만)로 위치를 잡아
     * 카메라를 띄운다. DB 를 처음 올릴 때는 카메라(hud_adas)도 켠다 — 그 뒤로는 메뉴에서 끈 걸 존중한다.
     * NBT 쪽 '시험 좌표'(hud_adas_gps 데모)가 남아 있으면 차 GPS 보다 먼저 쓰이므로 그 데모 줄만 지운다.
     */
    private void putCameras(En2HudPayload p) throws IOException {
        if (p.cameras == null) return;
        boolean first = !ok("test -f " + SW + "/cameras.bin");
        putAtomic(p.cameras, SW + "/cameras.bin", "0644", 300000);
        if (first) run("echo 1 > " + SW + "/hud_adas");
        run("f=" + SW + "/hud_adas_gps; [ -f $f ] && [ \"$(cat $f)\" = '3756650 12697800 0 60' ] && rm -f $f; true");
        say("  과속카메라 DB 설치 (" + (p.cameras.length / 1024) + " KB)" + (first ? " · 카메라 안내 켬" : "")
                + " — 차에 GPS 가 있는 EntryNav2 에서만 위치가 잡힙니다(없으면 아무것도 안 뜸).");
    }

    private void restartRenderer() throws IOException {
        run("rm -f " + TRIES + "; systemctl daemon-reload; systemctl restart hud-bridge.service 2>/dev/null; true");
    }

    // ------------------------------------------------------------------ 설치

    /**
     * 12/26 (사용자 "Wide View 만 설치해도 되게"): payload 에 기본 패키지(cphud/)가 들어 있으면 먼저 그것부터.
     *  · 영구 설치: 영구 기본 패키지가 없거나 버전(/opt/hud-port/.version)이 다르면 영구로 깐다.
     *  · RAM 설치: hud-bridge.service 가 아예 없을 때만 RAM 으로 깐다(이미 영구로 깔린 차는 플래시를 안 건드리는 RAM 시험 그대로).
     */
    private void ensureBase(En2HudPayload p, boolean persistent) throws IOException {
        if (p.base == null) return;
        CpHudInstallEngine cp = new CpHudInstallEngine(hu, log);
        if (persistent) {
            String have = text(run("cat " + PORT + "/.version 2>/dev/null; true")).trim();
            boolean etc = ok("test -e /etc/systemd/system/hud-bridge.service");
            if (etc && have.equals(p.base.version)) { say("기본 패키지 " + have + " 이미 영구 설치됨."); return; }
            say("기본 패키지(CarPlay 연결·서비스) " + p.base.version + " 를 먼저 영구 설치합니다"
                    + (etc ? " (지금 " + (have.isEmpty() ? "버전 모름" : have) + ")" : "") + "…");
            cp.installPersistent(p.base);
        } else {
            if (unitExists()) { say("기본 패키지 이미 있음 — 그대로 씁니다(RAM 시험은 플래시를 안 건드림)."); return; }
            say("기본 패키지(CarPlay 연결·서비스) " + p.base.version + " 를 먼저 RAM 에 설치합니다…");
            cp.installRam(p.base);
        }
    }

    /** RAM 설치 — /tmp 와 /run 에만. 재부팅하면 cerary 렌더러로 돌아온다. */
    public boolean installRam(En2HudPayload p) throws IOException {
        ensureBase(p, false);
        checkUnit();
        refuseIfF57v5();
        say("RAM 설치 (플래시 안 건드림 · 재부팅하면 원래 렌더러로)…");
        putAtomic(p.miniHud, RAM_BIN, "0755", 600000);
        if (!ok("mkdir -p " + RUN_D)) throw new IOException(RUN_D + " 생성 실패.");
        putText(dropin(), RUN_D + "/" + DROPIN);
        seedSettings();
        putCameras(p);
        run("rm -f " + SW + "/renderer-off");   // 커스텀을 깔면 커스텀으로(원작자 쪽에서 꺼 둔 표식 정리)
        restartRenderer();
        return afterStart(p.version);
    }

    /** 영구 설치 — RAM 설치로 확인한 뒤. 루트를 잠깐 쓰기 가능으로 바꿔 /opt/hud-port 와 /etc 에 둔다. */
    public boolean installPersistent(En2HudPayload p) throws IOException {
        ensureBase(p, true);
        checkUnit();
        refuseIfF57v5();
        say("영구 설치: 루트를 잠깐 쓰기 가능으로 바꿉니다 (시동 끄지 마세요)…");
        HuShell.Result mk = run("mount -o remount,rw / && mkdir -p " + PORT + " " + ETC_D);
        if (!mk.ok()) { run("mount -o remount,ro / || true"); throw new IOException("쓰기 모드/폴더 생성 실패: " + text(mk)); }
        boolean failed = false; String err = "";
        try {
            putAtomic(p.miniHud, PERSIST_BIN, "0755", 600000);
            putText(dropin(), ETC_D + "/" + DROPIN);
            putText(p.version + "\n", MANIFEST);
        } catch (IOException e) { failed = true; err = e.getMessage(); }
        HuShell.Result ro = run("sync; mount -o remount,ro / || echo '@ro-failed'");
        if (text(ro).contains("@ro-failed")) say("  참고: 읽기 전용으로 되돌리지 못했습니다 — 재부팅하면 돌아갑니다.");
        if (failed) {
            say("  복사 중 오류 — 되돌립니다: " + err);
            uninstall();
            throw new IOException("영구 설치 실패(되돌림): " + err);
        }
        run("rm -f " + RUN_D + "/" + DROPIN + " " + RAM_BIN + "; rmdir " + RUN_D + " 2>/dev/null; true");
        seedSettings();
        putCameras(p);
        run("rm -f " + SW + "/renderer-off");
        restartRenderer();
        return afterStart(p.version);
    }

    private boolean afterStart(String ver) throws IOException {
        boolean up = false;
        for (int i = 0; i < 8 && !up; i++) {
            try { Thread.sleep(500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            up = !text(run("pidof mini_hud; true")).isEmpty();
        }
        if (up) {
            say("설치 완료 (" + ver + "): HUD 고급설정 렌더러가 돌고 있습니다. 폰에서 길안내를 켜면 HUD 에 나옵니다.");
            say("되돌리기: '제거' (RAM 설치는 재부팅만 해도 원래대로).");
        } else {
            say("설치는 됐지만 mini_hud 가 아직 안 보입니다 — '상태확인'의 로그를 보세요. 계속 죽으면 5번째에 cerary 렌더러로 자동 복귀합니다.");
        }
        return up;
    }

    // ------------------------------------------------------------------ 제거

    /** drop-in·실행 파일·설정을 지우고 cerary 렌더러로 되돌린다. */
    public boolean uninstall() throws IOException {
        checkUnit();
        say("제거: HUD 고급설정을 지우고 cerary 렌더러로 되돌립니다…");
        run("rm -f " + RUN_D + "/" + DROPIN + " " + RAM_BIN + " " + TRIES + "; rmdir " + RUN_D + " 2>/dev/null; true");
        if (ok("test -e " + ETC_D + "/" + DROPIN + " -o -e " + PERSIST_BIN)) {
            HuShell.Result r = run("mount -o remount,rw / || exit 1; rm -f " + ETC_D + "/" + DROPIN + " " + PERSIST_BIN + " " + MANIFEST
                    + "; rmdir " + ETC_D + " 2>/dev/null; e=$?; sync; mount -o remount,ro / || echo '@ro-failed'; exit 0");
            if (text(r).contains("@ro-failed")) say("  참고: 읽기 전용으로 되돌리지 못했습니다 — 재부팅하면 돌아갑니다.");
            if (!r.ok()) throw new IOException("영구 파일 삭제 실패: " + text(r));
        }
        run("rm -rf " + SW + " /tmp/minihud* 2>/dev/null; true");
        restartRenderer();
        say("제거 완료: cerary 렌더러(hud_bridge)로 돌아갔습니다.");
        return true;
    }

    // ------------------------------------------------------------------ 설정

    /** 스위치 파일 하나: value null = 지움(끔), "" = 빈 파일(켬), 그 밖 = 내용. */
    public void setSwitch(String name, String value) throws IOException {
        if (!name.matches("[a-z0-9_\\-]{2,40}")) throw new IOException("이상한 스위치 이름: " + name);
        if (!ok("test -d " + SW)) throw new IOException("설정 폴더가 없습니다 — 먼저 HUD 고급설정을 설치하세요.");
        String f = SW + "/" + name;
        HuShell.Result r = value == null ? run("rm -f " + q(f))
                : value.isEmpty() ? run(": > " + q(f)) : run("printf '%s\\n' " + q(value) + " > " + q(f));
        if (!r.ok()) throw new IOException(name + " 쓰기 실패: " + text(r));
        if (name.equals("renderer-off")) restartRenderer();   // 렌더러 선택은 시작할 때 정해진다
    }

    /** 앱 토글 켜고 끄기(차선 칸은 EntryNav2 차선 인스턴스 자기 좌표 hud_strip_y 0 과 함께). */
    public void setToggle(String name, boolean on) throws IOException {
        if (name.equals("hud_lanes_strip")) {
            setSwitch("hud_lanes_strip", on ? "1" : null);
            setSwitch("hud_strip_y", on ? "0" : null);
        } else {
            setSwitch(name, on ? "" : null);
        }
        say("  " + name + ": " + (on ? "켬" : "끔") + " (몇 초 안에 반영)");
    }

    /** 경로 없을 때 그림(hud_offart): 0 나침반(EntryNav2 는 GPS 있을 때만, 없으면 비움), 1 MINI, 2 MINI S, 3 MINI JCW, 4 없음(단속 안내만).
     *  NBT 차 메뉴 'HUD 효과 > 경로 없음'과 같은 스위치. */
    public static final String[] OFFART = {"나침반", "MINI", "MINI S", "MINI JCW", "없음"};

    public void setOffArt(int k) throws IOException {
        if (k < 0 || k >= OFFART.length) throw new IOException("그림 번호: " + k);
        setSwitch("hud_offart", String.valueOf(k));
        say("  경로 없을 때 그림: " + OFFART[k] + " (몇 초 안에 반영, '경로 없을 때 화면'이 켜져 있어야 보임)");
    }

    /** 경로 없을 때 아래 칸(hud_offstrip): 0 방위표(GPS 있을 때만), 1 NOT NORMAL, 2 BIG LOVE, 3 없음. NBT 차 메뉴 'HUD 효과 > 경로 없음 — 아래 칸'과 같은 스위치. */
    public static final String[] OFFSTRIP = {"방위표", "NOT NORMAL", "BIG LOVE", "없음"};

    public void setOffStrip(int k) throws IOException {
        if (k < 0 || k >= OFFSTRIP.length) throw new IOException("아래 칸 번호: " + k);
        setSwitch("hud_offstrip", String.valueOf(k));
        say("  경로 없을 때 아래 칸: " + OFFSTRIP[k] + " (몇 초 안에 반영)");
    }

    /** 토글들의 현재 상태(설정 폴더가 없으면 빈 맵). */
    public Map<String, Boolean> readToggles() throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String[] t : TOGGLES) sb.append("test -e ").append(SW).append('/').append(t[0]).append(" && echo @").append(t[0]).append("; ");
        java.util.Set<String> on = new java.util.HashSet<>();
        for (String l : text(run(sb.append("true").toString())).split("\n")) on.add(l.trim());
        Map<String, Boolean> m = new LinkedHashMap<>();
        if (!ok("test -d " + SW)) return m;
        for (String[] t : TOGGLES) m.put(t[0], on.contains("@" + t[0]));
        return m;
    }

    // ------------------------------------------------------------------ 렌더러 고르기 (원작자 cerary / 내 빌드)

    /** 내 빌드(mini_hud) drop-in 이 깔려 있는지(RAM 또는 영구). */
    public boolean isInstalled() throws IOException {
        return ok("test -f " + RUN_D + "/" + DROPIN + " -o -f " + ETC_D + "/" + DROPIN);
    }

    /** hud-bridge.service 가 있는지(RAM 또는 영구 — 원작자 렌더러가 깔려 있는지). */
    public boolean unitExists() throws IOException {
        return ok("test -e /etc/systemd/system/hud-bridge.service -o -e /run/systemd/system/hud-bridge.service");
    }

    /** hud-bridge.service 가 영구 설치인지(내 빌드도 같은 방식으로 맞춘다). */
    public boolean unitPersistent() throws IOException { return ok("test -e /etc/systemd/system/hud-bridge.service"); }

    /** 깔린 상태에서 렌더러만 바꾸기: true = 내 빌드, false = 원작자(cerary). renderer-off 파일 하나 + 재시작. */
    public void useRenderer(boolean mine) throws IOException {
        if (mine) run("rm -f " + SW + "/renderer-off");
        else run("mkdir -p " + SW + " && : > " + SW + "/renderer-off");
        restartRenderer();
        String now = "";
        for (int i = 0; i < 8; i++) {
            try { Thread.sleep(500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            now = !text(run("pidof mini_hud; true")).isEmpty() ? "mini_hud" : !text(run("pidof hud_bridge; true")).isEmpty() ? "hud_bridge" : "";
            if (now.equals(mine ? "mini_hud" : "hud_bridge")) break;
        }
        say("렌더러: " + (now.equals("mini_hud") ? "내 빌드(HUD 고급설정, mini_hud)" : now.equals("hud_bridge") ? "원작자 빌드(cerary hud_bridge)" : "아직 안 보임 — 상태확인으로 확인하세요"));
    }

    /** 복구 전에: 깔려 있으면 지운다(없으면 조용히). */
    public void uninstallIfPresent() {
        try { if (isInstalled() || ok("test -e " + PERSIST_BIN + " -o -d " + SW)) uninstall(); }
        catch (IOException e) { say("  (내 빌드 정리 건너뜀: " + e.getMessage() + ")"); }
    }

    /** HUD 디버그 로그(내 빌드): hud_debug 에 새 표식 → mini_hud 가 HUD 통신을 자세히(최대 5000줄). */
    public void debugOn() throws IOException {
        String tok = "cap" + (System.currentTimeMillis() / 1000);
        HuShell.Result r = run("mkdir -p " + SW + " && echo " + tok + " > " + SW + "/hud_debug");
        if (!r.ok()) throw new IOException("hud_debug 쓰기 실패: " + text(r));
        say("HUD 디버그 로그 켬 (" + tok + ", 내 빌드에 적용) — 폰에서 길안내를 켜고 문제 장면을 재현한 뒤 '로그 수집'을 누르세요.");
        say("※ 로그는 메모리(/tmp)에 있어 재부팅하면 지워집니다. 재부팅 전에 수집하세요.");
    }

    public void debugOff() throws IOException {
        run("rm -f " + SW + "/hud_debug");
        say("HUD 디버그 로그 끔.");
    }

    /**
     * EntryNav2 CarPlay HUD 진단 묶음(원작자 빌드·내 빌드 공통, 읽기 전용): 시스템, 서비스 상태, drop-in, 설치 파일, 지금 렌더러,
     * cerary 렌더러 로그(hud_probe --stream-logs 로 64KB 메모리 링을 3초 받음), 내 빌드 상태·로그·디코더 로그·설정, systemd 기록.
     */
    public String collectLogs() throws IOException {
        StringBuilder b = new StringBuilder(64 * 1024);
        b.append("=== MINI Custom App Installer — EntryNav2 CarPlay HUD 로그 수집 ===\n");
        b.append("수집 시각(휴대폰/PC): ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date())).append('\n');
        section(b, "헤드유닛", "uname -a; head -n 3 /etc/version 2>/dev/null; date; uptime", 16 * 1024);
        section(b, "지금 도는 렌더러", "pidof mini_hud >/dev/null && echo 'mini_hud (내 빌드)'; pidof hud_bridge >/dev/null && echo 'hud_bridge (원작자)'; "
                + "ls -l /tmp/carplay_rgd.sock /tmp/hud_oem_obs.sock /tmp/hud_log.sock 2>&1; echo \"시작 횟수(내 빌드): $(wc -l 2>/dev/null < " + TRIES + ")\"; "
                + "echo \"CARPLAY shim 시도: $(wc -l 2>/dev/null < /tmp/.hud_shim_tries)\"; echo \"apnl6 shim 시도: $(wc -l 2>/dev/null < /tmp/.hud_apnl6_tries)\"", 16 * 1024);
        section(b, "서비스 상태", "systemctl --no-pager status hud-bridge.service CARPLAY.service apnl6.service 2>&1 | head -n 80", 32 * 1024);
        section(b, "drop-in / 유닛", "for f in /run/systemd/system/hud-bridge.service /etc/systemd/system/hud-bridge.service "
                + RUN_D + "/" + DROPIN + " " + ETC_D + "/" + DROPIN + " /run/systemd/system/CARPLAY.service.d/hud-shim.conf "
                + "/etc/systemd/system/CARPLAY.service.d/hud-shim.conf /run/systemd/system/apnl6.service.d/hud-oem-obs.conf "
                + "/etc/systemd/system/apnl6.service.d/hud-oem-obs.conf; do [ -f \"$f\" ] && { echo \"## $f\"; cat \"$f\"; }; done; true", 32 * 1024);
        section(b, "설치 파일", "ls -l " + PORT + " /tmp/mini_hud /tmp/hud_bridge /tmp/carplay-shim.so /tmp/apnl6-hud-shim.so /tmp/hud_probe 2>&1; "
                + "cat " + PORT + "/.version " + MANIFEST + " 2>/dev/null", 16 * 1024);
        section(b, "원작자 렌더러 로그 (hud_bridge 메모리 링, 3초)",
                "P=" + PORT + "/hud_probe; [ -x $P ] || P=/tmp/hud_probe; if pidof hud_bridge >/dev/null && [ -x $P ]; then "
                        + "LD_LIBRARY_PATH=" + LIB + " $P --stream-logs > /tmp/.cphud-logcap 2>&1 & p=$!; sleep 3; kill $p 2>/dev/null; "
                        + "cat /tmp/.cphud-logcap; rm -f /tmp/.cphud-logcap; else echo '(hud_bridge 가 안 돌거나 hud_probe 없음)'; fi", 256 * 1024);
        section(b, "내 빌드 상태 " + STATE, "cat " + STATE + " 2>&1", 8 * 1024);
        section(b, "내 빌드 설정 " + SW, "if [ -d " + SW + " ]; then for f in " + SW + "/*; do v=$(head -c 80 \"$f\" 2>/dev/null); echo \"${f##*/} = $v\"; done; "
                + "else echo '설정 폴더 없음'; fi", 16 * 1024);
        section(b, "내 빌드 길안내 기록 /tmp/minihud-routeguidance", "cat /tmp/minihud-routeguidance 2>&1", 8 * 1024);
        section(b, "내 빌드 로그 " + LOG, "cat " + LOG + " 2>&1", 1024 * 1024);
        section(b, "내 빌드 디코더 로그 /tmp/minihud-rg.log", "cat /tmp/minihud-rg.log 2>&1", 512 * 1024);
        section(b, "iDrive 메뉴 (MiniHudMenu)", "ls -l " + MENU_DIR + " 2>&1; cat " + MENU_DIR + "/.minihud-menu 2>/dev/null; "
                + "echo \"menu_starts=$(cat " + SW + "/menu_starts 2>/dev/null)\"; cat " + MENU_LOG + " 2>&1", 64 * 1024);
        section(b, "systemd 기록 (이번 부팅, hud-bridge·CARPLAY·apnl6)",
                "journalctl -b --no-pager -u hud-bridge.service -u CARPLAY.service -u apnl6.service 2>&1 | tail -n 400", 128 * 1024);
        b.append("\n=== 끝 ===\n");
        return b.toString();
    }

    private void section(StringBuilder b, String title, String cmd, int cap) {
        b.append("\n----- ").append(title).append(" -----\n");
        try {
            String s = text(run(cmd)).replace("\u0000", "");
            if (s.length() > cap) {
                b.append("(앞부분 ").append(String.format("%,d", s.length() - cap)).append("자 생략)\n");
                s = s.substring(s.length() - cap);
            }
            b.append(s.isEmpty() ? "(비어 있음)\n" : s);
            if (!s.endsWith("\n")) b.append('\n');
        } catch (IOException e) {
            b.append("(읽기 실패: ").append(e.getMessage()).append(")\n");
        }
    }

    // ------------------------------------------------------------------ 상태

    public String status() throws IOException {
        checkUnit();
        StringBuilder b = new StringBuilder();
        boolean persist = ok("test -f " + MANIFEST);
        boolean ram = ok("test -f " + RUN_D + "/" + DROPIN);
        String ver = persist ? text(run("cat " + MANIFEST + " 2>/dev/null; true")).trim() : "";
        boolean mini = !text(run("pidof mini_hud; true")).isEmpty();
        boolean cer = !text(run("pidof hud_bridge; true")).isEmpty();
        b.append("HUD 고급설정: ").append(persist ? "영구 설치됨" + (ver.isEmpty() ? "" : " (" + ver + ")") : ram ? "RAM 설치됨(재부팅하면 사라짐)" : "설치 안 됨").append('\n');
        b.append("지금 도는 렌더러: ").append(mini ? "mini_hud (HUD 고급설정)" : cer ? "hud_bridge (cerary)" : "없음").append('\n');
        if (ok("test -f " + SW + "/renderer-off")) b.append("renderer-off 켜짐: cerary 렌더러를 씁니다\n");
        int tries = 0;
        try { tries = Integer.parseInt(text(run("wc -l < " + TRIES + " 2>/dev/null; true")).trim()); } catch (NumberFormatException ignored) { }
        if (tries > 1)
            b.append("이번 부팅 시작 횟수: ").append(tries).append(tries >= 5 ? " (안전장치: cerary 렌더러로 복귀)" : "").append('\n');
        String st = text(run("cat " + STATE + " 2>/dev/null; true"));
        if (!st.isEmpty()) b.append("--- mini_hud 상태\n").append(st.trim()).append('\n');
        String lg = text(run("tail -n 40 " + LOG + " 2>/dev/null; true"));
        if (!lg.isEmpty()) b.append("--- mini_hud 로그(끝 40줄)\n").append(lg.trim()).append('\n');
        b.append(menuStatus()).append('\n');
        return b.toString();
    }

    public boolean reboot() throws IOException { checkUnit(); return rebootLinux(); }

    // ------------------------------------------------------------------ iDrive 메뉴 (Wide View 판, 시험)

    /** iDrive 메뉴 'CP HUD 고급설정'(MiniHudMenu)이 들어가는 HMI 플러그인 폴더(entry-aad 의 EntryAad 옆). */
    public static final String MENU_DIR = "/opt/hmi/data/ro/Plugins/MiniHudMenu";
    public static final String MENU_LOG = "/tmp/minihud-menu.log";

    /**
     * iDrive 메뉴 켜기(시험): 루트를 잠깐 쓰기 가능으로 바꿔 플러그인 5개 파일을 MENU_DIR 에 두고 재부팅한다(HMI 는 시작할 때
     * 플러그인을 읽음). place = "connected"(NBT Evo 와 같은 커넥티드 자리) 또는 "media"(미디어 메뉴). 메뉴의 각 줄은 mini_hud 가
     * 읽는 설정 파일(SW)을 바꾼다 — 앱의 설정과 같은 파일. 안전장치: 플러그인이 60초를 못 넘기고 3번 연속 시작되면 줄을 등록하지
     * 않는다(SW/menu_starts). 끄기는 {@link #menuOff}.
     */
    public boolean menuOn(En2HudPayload p, String place) throws IOException {
        checkUnit();
        java.util.Map<String, byte[]> files = p.menu.get(place);
        if (files == null)
            throw new IOException("이 릴리스(" + p.version + ")에는 iDrive 메뉴가 없습니다 — 소스 'Wide View' 의 최신 릴리스를 고르세요.");
        say("iDrive 메뉴 켜기 (시험, 자리: " + ("media".equals(place) ? "미디어" : "커넥티드") + "): 루트를 잠깐 쓰기 가능으로…");
        HuShell.Result mk = run("mount -o remount,rw / && mkdir -p " + MENU_DIR);
        if (!mk.ok()) { run("mount -o remount,ro / || true"); throw new IOException("쓰기 모드/폴더 생성 실패: " + text(mk)); }
        boolean failed = false; String err = "";
        try {
            for (java.util.Map.Entry<String, byte[]> f : files.entrySet())
                putAtomic(f.getValue(), MENU_DIR + "/" + f.getKey(), f.getKey().endsWith(".so") ? "0755" : "0644", 120000);
            putText(p.version + " " + place + "\n", MENU_DIR + "/.minihud-menu");
        } catch (IOException e) { failed = true; err = e.getMessage(); }
        if (failed) run("rm -rf " + MENU_DIR);
        HuShell.Result ro = run("sync; mount -o remount,ro / || echo '@ro-failed'");
        if (text(ro).contains("@ro-failed")) say("  참고: 읽기 전용으로 되돌리지 못했습니다 — 재부팅하면 돌아갑니다.");
        if (failed) throw new IOException("메뉴 복사 실패(지움): " + err);
        run("mkdir -p " + SW + " && chmod 0777 " + SW + "; rm -f " + SW + "/menu_starts " + MENU_LOG);
        say("  메뉴 플러그인을 넣었습니다. 헤드유닛을 재부팅합니다 — 다시 켜지면 iDrive "
                + ("media".equals(place) ? "미디어" : "커넥티드") + " 메뉴에 'CP HUD 고급설정' 이 생깁니다.");
        say("  메뉴가 안 보이거나 iDrive 가 이상하면 'iDrive 메뉴 끄기' 를 누르세요(같은 방법으로 지우고 재부팅).");
        return rebootLinux();
    }

    /** iDrive 메뉴 끄기: MENU_DIR 을 지우고 재부팅. 설정 파일은 그대로(mini_hud·앱 설정은 계속 씀). */
    public boolean menuOff() throws IOException {
        checkUnit();
        if (!ok("test -d " + MENU_DIR)) { say("iDrive 메뉴가 깔려 있지 않습니다."); run("rm -f " + SW + "/menu_starts"); return true; }
        say("iDrive 메뉴 끄기: 루트를 잠깐 쓰기 가능으로…");
        HuShell.Result r = run("mount -o remount,rw / && rm -rf " + MENU_DIR + "; sync; mount -o remount,ro / || echo '@ro-failed'");
        if (ok("test -d " + MENU_DIR)) throw new IOException("메뉴 폴더를 지우지 못했습니다: " + text(r));
        run("rm -f " + SW + "/menu_starts");
        say("  지웠습니다. 헤드유닛을 재부팅합니다.");
        return rebootLinux();
    }

    /** iDrive 메뉴 상태: 설치 여부·자리·버전, 시작 횟수(안전장치), 메뉴 로그 끝. */
    public String menuStatus() throws IOException {
        String t = text(run("cat " + MENU_DIR + "/.minihud-menu 2>/dev/null || echo '@none'; echo \"starts=$(cat " + SW
                + "/menu_starts 2>/dev/null)\"; tail -n 20 " + MENU_LOG + " 2>/dev/null; true"));
        if (t.contains("@none")) return "iDrive 메뉴: 깔려 있지 않음";
        return "iDrive 메뉴: " + t.trim();
    }
}
