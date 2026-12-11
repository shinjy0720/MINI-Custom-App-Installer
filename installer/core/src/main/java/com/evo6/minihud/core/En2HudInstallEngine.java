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
            {"hud_lanes_strip", "차선을 아래 차선 칸에 (시험)"},
            {"hud_eta_off", "위 줄(남은 거리·도착 시간) 끄기"},
            {"hud_art_off", "그림 화살표 대신 선 화살표"},
            {"hud_scroll_off", "긴 도로명 흘려 보기 끄기"},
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
                + "for o in " + PORT + "/hud_bridge /tmp/hud_bridge; do [ -x \"$o\" ] && exec \"$o\"; done; exit 1'\n";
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
            throw new IOException("hud-bridge.service 가 없습니다 — 먼저 'EntryNav2 CarPlay HUD' 를 설치(RAM 또는 영구)하세요. "
                    + "HUD 고급설정은 그 자리에서 cerary 렌더러 대신 돕니다.");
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

    private void restartRenderer() throws IOException {
        run("rm -f " + TRIES + "; systemctl daemon-reload; systemctl restart hud-bridge.service 2>/dev/null; true");
    }

    // ------------------------------------------------------------------ 설치

    /** RAM 설치 — /tmp 와 /run 에만. 재부팅하면 cerary 렌더러로 돌아온다. */
    public boolean installRam(En2HudPayload p) throws IOException {
        checkUnit();
        say("RAM 설치 (플래시 안 건드림 · 재부팅하면 원래 렌더러로)…");
        putAtomic(p.miniHud, RAM_BIN, "0755", 600000);
        if (!ok("mkdir -p " + RUN_D)) throw new IOException(RUN_D + " 생성 실패.");
        putText(dropin(), RUN_D + "/" + DROPIN);
        seedSettings();
        restartRenderer();
        return afterStart(p.version);
    }

    /** 영구 설치 — RAM 설치로 확인한 뒤. 루트를 잠깐 쓰기 가능으로 바꿔 /opt/hud-port 와 /etc 에 둔다. */
    public boolean installPersistent(En2HudPayload p) throws IOException {
        checkUnit();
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
        return b.toString();
    }

    public boolean reboot() throws IOException { checkUnit(); return rebootLinux(); }
}
