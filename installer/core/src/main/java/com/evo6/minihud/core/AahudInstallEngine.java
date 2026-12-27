package com.evo6.minihud.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * "EntryNav2 Android Auto → 윈드실드 HUD" 설치 엔진 — BMW/MINI EntryNav2(EntryEVO, 리눅스) 전용.
 *
 * 구조: entry-aad(Jiraiya43)가 이미 디코드하는 Android Auto 길안내(SOME/IP 0xB006)를, entry-aad 에
 *   LD_PRELOAD 된 aa-hud-shim.so 가 가로채 cerary HUD 가 읽는 iAP2 RGD 로 바꿔 /tmp/carplay_rgd.sock 으로
 *   (2026-12-27 Wide View 판 en2aawv-: shim 이 휴대폰 길안내를 직접 읽어 iAP2 로 보내고, 그리기는 EntryNav2 Wide View(mini_hud) —
 *   렌더러를 올리지 않는다. 아래는 예전 aahud- 판 설명.)
 *   보낸다. 윈드실드 렌더링은 cerary hud_bridge("EntryNav2 CarPlay HUD" 탭)를 재사용하므로, 그 기능이
 *   먼저 설치돼 돌고 있어야 한다.
 *
 * 주입: entry-aad 는 systemd 서비스가 아니라 aa-supervisor 가 posix_spawn(…, environ) 으로 띄운다.
 *   그래서 /opt/aa/entry-aad 를 래퍼로 교체한다(원본은 entry-aad.orig 로 보관, 래퍼가 LD_PRELOAD 후 exec).
 *   /opt/aa 는 플래시 → 설치/복구 때 잠깐 remount rw. '복구'로 원본을 되돌리면 순정 동작(완전 가역).
 *
 * 안전: shim 은 send/sendto 를 원본 그대로 통과시키고 0xB006(client 0x7E01)만 들여다본다. 끄려면
 *   /var/local/data/AA/aa-hud-off 파일 하나면 되고(래퍼가 확인), '복구'로 완전히 제거한다.
 */
public final class AahudInstallEngine extends HuEngine {

    private static final String AA = "/opt/aa";
    private static final String ENTRY = AA + "/entry-aad";
    private static final String ORIG = AA + "/entry-aad.orig";
    private static final String SHIM = AA + "/aa-hud-shim.so";
    private static final String MARKER = AA + "/.aahud-installed";
    private static final String VERNOTE = AA + "/.aahud-version";

    private static final String LIB = "/usr/local/lib";
    private static final String PORT = "/opt/hud-port";                     // 렌더러(hud_bridge) 위치(cphud 와 공용)
    private static final String BRIDGE = PORT + "/hud_bridge";
    private static final String BRIDGE_UNIT = "/etc/systemd/system/hud-bridge.service";
    private static final String CPHUD_MANIFEST = PORT + "/.installed-by-mini";  // CarPlay HUD(cphud)가 설치한 표식
    private static final String RENDERER_OURS = PORT + "/.aahud-renderer";      // 렌더러를 우리가 설치한 표식

    private static final String DATA = "/var/local/data/AA";
    private static final String OFF = DATA + "/aa-hud-off";
    private static final String CAP = DATA + "/aa-hud-capture";
    private static final String CAPLOG = DATA + "/aa-hud-capture.log";
    private static final String SHIMLOG = "/tmp/aa-hud-shim.log";
    private static final String RGD_SOCK = "/tmp/carplay_rgd.sock";
    // Wide View 판: 그리는 것은 EntryNav2 Wide View 렌더러(mini_hud, En2HudInstallEngine) — 영구 설치 또는 RAM 설치
    private static final String WV_BIN = PORT + "/mini_hud", WV_RAM = "/tmp/mini_hud";

    public AahudInstallEngine(ShellExec hu, Log log) { super(hu, log, 180000); }

    // ------------------------------------------------------------------ 차량 확인

    /** EntryNav2(리눅스) + entry-aad + OEM 라이브러리(렌더러 실행용) 확인. 그리기는 EntryNav2 Wide View(설치 때 확인). */
    public void checkUnit() throws IOException {
        String t = text(run("uname -s; "
                + "test -x " + ENTRY + " && echo @entry; "
                + "test -x " + ORIG + " && echo @orig; "
                + "test -e " + LIB + "/libvmostclient.so.1 && echo @vmostclient; "
                + "test -e " + LIB + "/libvmost.so.1 && echo @vmost; "
                + "test -x " + BRIDGE + " && echo @bridge; "
                + "pidof hud_bridge >/dev/null 2>&1 && echo @hudrun; "
                + "{ test -x " + WV_BIN + " || test -x " + WV_RAM + "; } && echo @wv; "
                + "pidof mini_hud >/dev/null 2>&1 && echo @wvrun; "
                + "command -v systemctl >/dev/null && echo @systemctl"));
        String[] ln = t.split("\n");
        if (ln.length == 0 || !ln[0].trim().equals("Linux"))
            throw new IOException("EntryNav2(리눅스) 헤드유닛이 아닙니다 (uname: " + (ln.length > 0 ? ln[0].trim() : "?")
                    + "). 이 기능은 EntryNav2 전용입니다.");
        if (!t.contains("@systemctl")) throw new IOException("systemd(systemctl)가 없습니다 — 지원하지 않는 헤드유닛입니다.");
        if (!t.contains("@entry") && !t.contains("@orig"))
            throw new IOException(ENTRY + " 가 없습니다 — 먼저 'EntryNav2 AA'(Android Auto)를 설치하세요.");
        if (!t.contains("@vmostclient") || !t.contains("@vmost"))
            throw new IOException("OEM 라이브러리(" + LIB + "/libvmost*.so.1)가 없습니다 — 광학 HUD 렌더러가 실행 시 이 라이브러리를 씁니다. EntryNav2 가 아니거나 구성이 달라 설치할 수 없습니다.");
        say("시스템: Linux · entry-aad 있음 · EntryNav2 Wide View " + (t.contains("@wvrun") ? "동작 중" : t.contains("@wv") ? "설치됨(멈춤)" : "없음 — 설치할 때 함께 깝니다"));
    }

    private boolean isWrapperInstalled() throws IOException {
        // 래퍼 설치됨 = entry-aad.orig 가 있고(=원본 보관) entry-aad 가 우리 래퍼(스크립트)인 경우
        return ok("test -f " + ORIG) && ok("grep -q aa-hud-shim " + q(ENTRY) + " 2>/dev/null");
    }

    /** 올리고 다시 읽어 확인(예전에는 쓰기만 하고 확인하지 않았다 — 잘린 실행 파일이 그대로 남을 수 있었음). */
    private void putText(String content, String path) throws IOException {
        sendVerified(content.getBytes(StandardCharsets.UTF_8), path, path, 60000);
    }
    private void putBin(byte[] d, String path) throws IOException {
        sendVerified(d, path, path, 600000);
    }

    // ------------------------------------------------------------------ 설치

    /** 그리기를 맡는 EntryNav2 Wide View(mini_hud)가 영구 또는 RAM 으로 깔려 있는지. */
    public boolean hasWideView() throws IOException { return ok("test -x " + WV_BIN + " || test -x " + WV_RAM); }

    /**
     * 단독 설치(2026-12-27 사용자: 'EntryNav2 CarPlay HUD' 를 따로 깔지 않아도 되게): Wide View 판이고 EntryNav2 Wide View 가 없으면
     * 함께 받은 Wide View(wv, 그 안의 기본 패키지 포함)를 먼저 영구 설치한 뒤 shim 을 올린다. 이미 있으면 그대로 쓴다.
     */
    public boolean installStandalone(AahudPayload p, En2HudPayload wv) throws IOException {
        checkUnit();
        if (p.hudBridge == null && !hasWideView()) {
            if (wv == null) throw new IOException("EntryNav2 Wide View 를 받지 못했습니다 — 인터넷 될 때 '미리 받기'를 먼저 누르세요.");
            say("그리기를 맡을 EntryNav2 Wide View(" + wv.version + ")를 먼저 설치합니다 (CarPlay HUD 를 따로 깔 필요 없음)…");
            new En2HudInstallEngine(hu, log).installPersistent(wv);
            if (!hasWideView()) throw new IOException("EntryNav2 Wide View 설치를 확인하지 못했습니다 — 위 로그를 보세요.");
        }
        return install(p);
    }

    /** 자체완결 설치: 렌더러(hud_bridge) + shim 래퍼를 함께 올린다. /opt 를 잠깐 쓰기 가능으로. */
    public boolean install(AahudPayload p) throws IOException {
        checkUnit();
        boolean reinstall = isWrapperInstalled();
        say(reinstall ? "다시 설치: 기존 래퍼를 새 shim 으로 갱신합니다…"
                : p.hudBridge == null ? "설치: shim 래퍼를 올립니다(그리기는 EntryNav2 Wide View)…" : "설치: 렌더러와 shim 래퍼를 함께 올립니다…");

        say("  루트를 잠깐 쓰기 가능으로…");
        if (!ok("mount -o remount,rw / 2>/dev/null || mount -o remount,rw " + AA))
            throw new IOException("쓰기 모드로 바꾸지 못했습니다(remount rw 실패).");

        boolean failed = false; String err = "";
        try {
            // 0) 렌더러. Wide View 판(payload 에 렌더러 없음): EntryNav2 Wide View(mini_hud)가 있어야 함 — 없으면 멈춤.
            if (p.hudBridge == null) {
                if (!ok("test -x " + WV_BIN + " || test -x " + WV_RAM))
                    throw new IOException("EntryNav2 Wide View 가 설치돼 있지 않습니다 — 'EntryNav2 AA HUD' 탭의 설치(Wide View 를 함께 깜)를 쓰세요. "
                            + "Android Auto 길안내도 그 Wide View 가 그립니다.");
                say("  그리기: EntryNav2 Wide View(mini_hud) — 이미 설치돼 있음.");
            }
            // 예전 판: 렌더러(hud_bridge) — 없으면 함께 설치(CarPlay HUD 선설치 불필요). 이미 있으면 재사용.
            boolean bridgePresent = p.hudBridge != null && ok("test -x " + BRIDGE);
            boolean cphudOwns = ok("test -f " + CPHUD_MANIFEST);
            if (p.hudBridge == null) {
                // Wide View 판: 렌더러를 올리지 않음
            } else if (bridgePresent) {
                say("  렌더러(hud_bridge)가 이미 있습니다 — 그대로 재사용합니다" + (cphudOwns ? " (CarPlay HUD 설치본)." : "."));
            } else {
                say("  렌더러(hud_bridge)를 함께 설치합니다…");
                if (!ok("mkdir -p " + PORT)) throw new IOException(PORT + " 생성 실패.");
                putBin(p.hudBridge, BRIDGE);
                if (!ok("chmod 0755 " + q(BRIDGE))) throw new IOException("렌더러 실행 권한 설정 실패.");
                putText(p.bridgeUnitPersist, BRIDGE_UNIT);
                putText("installed by MINI AA HUD\n", RENDERER_OURS);
            }
            if (!reinstall) {
                // 현재 entry-aad 가 진짜 바이너리(ELF)인지 확인 후 orig 로 이동(래퍼를 orig 로 덮지 않도록)
                boolean curIsElf = ok("head -c4 " + q(ENTRY) + " 2>/dev/null | grep -q ELF");
                if (ok("test -f " + ORIG)) {
                    say("  이전 원본(entry-aad.orig)이 이미 있습니다 — 유지합니다.");
                } else if (curIsElf) {
                    if (!ok("mv -f " + q(ENTRY) + " " + q(ORIG))) throw new IOException("원본 보관(mv) 실패.");
                    say("  원본을 entry-aad.orig 로 보관했습니다.");
                } else {
                    throw new IOException("현재 " + ENTRY + " 가 정상 바이너리가 아닙니다 — 설치를 멈춥니다(수동 확인 필요).");
                }
            }
            putBin(p.shim, SHIM);
            putText(p.wrapper, ENTRY);
            if (!ok("chmod 0755 " + q(SHIM) + " " + q(ENTRY))) throw new IOException("실행 권한 설정 실패.");
            putText(p.version + "\n", VERNOTE);
            putText("installed by MINI Custom App Installer\n", MARKER);
        } catch (IOException e) { failed = true; err = e.getMessage(); }

        say("  flash 동기화하고 읽기 전용으로…");
        HuShell.Result ro = run("sync; mount -o remount,ro / 2>/dev/null || mount -o remount,ro " + AA + " || echo '@ro-failed'");
        if (text(ro).contains("@ro-failed")) say("  참고: 읽기 전용 복귀 실패 — 재부팅하면 돌아갑니다.");
        if (failed) { say("  설치 중 오류 — 복구를 시도합니다: " + err); try { uninstall(); } catch (IOException ignore) {} throw new IOException("설치 실패(되돌림): " + err); }

        if (p.hudBridge != null) {
            say("  렌더러(hud_bridge)를 켜고 Android Auto 서비스를 재시작합니다…");
            run("systemctl daemon-reload");
            run("systemctl enable hud-bridge.service 2>/dev/null; true");
            run("systemctl restart hud-bridge.service 2>/dev/null; true");
        } else {
            say("  Android Auto 서비스를 재시작합니다(그리기는 지금 도는 Wide View 그대로)…");
        }
        run("pkill -x entry-aad 2>/dev/null; pkill -x aa-supervisor 2>/dev/null; true");
        rm(SHIMLOG);
        say("설치 완료 (버전 " + p.version + "). 폰에서 Android Auto 를 다시 연결하고 길안내를 켜 보세요.");
        say("안 보이면 '검증'으로 확인하세요. 끄기: '복구'(완전 제거) 또는 " + OFF + " 파일 하나로 임시 비활성.");
        return true;
    }

    // ------------------------------------------------------------------ 검증

    public static final class Verify {
        public boolean ok = false;
        public boolean wrapper = false;     // 래퍼 설치됨
        public boolean shimLoaded = false;  // shim 로그에 active
        public boolean rendererUp = false;  // hud_bridge 동작
        public boolean rgdSock = false;     // /tmp/carplay_rgd.sock
        public final java.util.List<String> notes = new java.util.ArrayList<>();
    }

    public Verify verify() throws IOException {
        checkUnit();
        Verify v = new Verify();
        v.wrapper = isWrapperInstalled();
        v.shimLoaded = ok("grep -q active " + SHIMLOG + " 2>/dev/null");
        v.rendererUp = !text(run("pidof mini_hud hud_bridge; true")).isEmpty();
        v.rgdSock = ok("test -S " + RGD_SOCK);

        say("검증:");
        say("  래퍼 설치: " + (v.wrapper ? "예" : "아니오"));
        say("  shim 주입(entry-aad): " + (v.shimLoaded ? "확인(active)" : "미확인 — AA 를 한 번 실행했는지 보세요"));
        say("  렌더러(EntryNav2 Wide View): " + (v.rendererUp ? "동작 중" : "멈춤"));
        say("  길안내 소켓(" + RGD_SOCK + "): " + (v.rgdSock ? "준비됨" : "없음"));

        if (!v.wrapper) v.notes.add("래퍼가 설치되지 않았습니다 — '설치'를 먼저 하세요.");
        if (!v.shimLoaded) v.notes.add("shim 이 아직 안 붙었습니다 — 폰에서 Android Auto 를 한 번 연결하면 entry-aad 가 새로 떠 붙습니다.");
        if (!v.rendererUp) v.notes.add("렌더러(EntryNav2 Wide View)가 멈춰 있습니다 — 'EntryNav2 CarPlay HUD' 탭에서 Wide View 를 설치·확인하거나 재부팅해 보세요(시동이 완전히 켜진 상태 필요).");
        v.ok = v.wrapper && v.shimLoaded && v.rendererUp;
        say(v.ok ? "검증 통과: 경로가 연결됐습니다. 폰에서 Android Auto 길안내를 켜 보세요(로그: " + SHIMLOG + ")."
                : "검증 미통과: " + String.join(" / ", v.notes));
        return v;
    }

    // ------------------------------------------------------------------ 캡처(실차 그래프 샘플)

    /** 0xB006 그래프 본문 캡처 켜기/끄기. 켜면 길안내 중 샘플이 쌓이고, '캡처 가져오기'로 받는다. */
    public boolean setCapture(boolean on) throws IOException {
        checkUnit();
        if (on) {
            ok("mkdir -p " + DATA);
            putText("", CAP);
            say("캡처 켬: 폰에서 Android Auto 길안내를 켜고 2~3분 주행/경로안내하면 샘플이 쌓입니다. 끝나면 '캡처 가져오기'.");
        } else {
            rm(CAP);
            say("캡처 끔.");
        }
        return true;
    }

    /** 캡처 로그를 텍스트로 가져온다(그래프 해독 보정용으로 개발자에게 전달). */
    public String pullCapture() throws IOException {
        if (!ok("test -s " + CAPLOG)) { say("아직 캡처가 없습니다 — '캡처 켜기' 후 길안내를 한 번 돌려 보세요."); return ""; }
        String t = text(run("cat " + CAPLOG + " 2>/dev/null; true"));
        int lines = t.isEmpty() ? 0 : t.split("\n").length;
        say("캡처 " + lines + "줄을 가져왔습니다. 이 내용을 개발자에게 전달하면 그래프 해독을 맞춥니다.");
        return t;
    }

    // ------------------------------------------------------------------ 복구

    /** 복구 = 원본(entry-aad.orig)으로 되돌리고 shim·래퍼·표식을 지운다. 완전 가역. */
    public boolean uninstall() throws IOException {
        checkUnit();
        say("복구: 순정 entry-aad 로 되돌리고 HUD 연동을 제거합니다…");
        if (!ok("mount -o remount,rw / 2>/dev/null || mount -o remount,rw " + AA))
            throw new IOException("쓰기 모드로 바꾸지 못했습니다(remount rw 실패).");
        String e = "";
        boolean failed = false;
        try {
            if (ok("test -f " + ORIG)) {
                if (!ok("mv -f " + q(ORIG) + " " + q(ENTRY))) throw new IOException("원본 복원(mv) 실패.");
                say("  원본 entry-aad 를 되돌렸습니다.");
            } else {
                say("  보관된 원본이 없습니다 — 래퍼만 정리합니다(이미 순정일 수 있음).");
            }
            run("rm -f " + q(SHIM) + " " + q(MARKER) + " " + q(VERNOTE) + " 2>/dev/null; true");
            // 렌더러: 우리가 설치했고(RENDERER_OURS) CarPlay HUD(cphud)가 쓰지 않을 때만 함께 제거
            boolean ours = ok("test -f " + RENDERER_OURS);
            boolean cphudOwns = ok("test -f " + CPHUD_MANIFEST);
            if (ours && !cphudOwns) {
                say("  함께 설치했던 렌더러(hud_bridge)도 정리합니다…");
                run("systemctl stop hud-bridge.service 2>/dev/null; systemctl disable hud-bridge.service 2>/dev/null; true");
                run("rm -f " + q(BRIDGE_UNIT) + " " + q(BRIDGE) + " " + q(RENDERER_OURS) + " 2>/dev/null; rmdir " + PORT + " 2>/dev/null; true");
            } else if (cphudOwns) {
                say("  렌더러는 CarPlay HUD 설치본이라 그대로 둡니다.");
            }
        } catch (IOException ex) { failed = true; e = ex.getMessage(); }
        HuShell.Result ro = run("sync; mount -o remount,ro / 2>/dev/null || mount -o remount,ro " + AA + " || echo '@ro-failed'");
        if (text(ro).contains("@ro-failed")) say("  참고: 읽기 전용 복귀 실패 — 재부팅하면 돌아갑니다.");
        if (failed) throw new IOException("복구 실패: " + e);

        rm(OFF); // 임시 비활성 플래그도 정리(원본으로 돌아갔으므로 불필요)
        run("pkill -x entry-aad 2>/dev/null; pkill -x aa-supervisor 2>/dev/null; true");
        say("복구 완료. 순정 Android Auto 로 돌아갔습니다. 폰을 다시 연결하면 반영됩니다.");
        return true;
    }

    // ------------------------------------------------------------------ 상태 / 재부팅

    public String status() throws IOException {
        checkUnit();
        StringBuilder b = new StringBuilder();
        boolean wrap = isWrapperInstalled();
        String ver = wrap ? text(run("cat " + VERNOTE + " 2>/dev/null; true")) : "";
        boolean cap = ok("test -f " + CAP);
        boolean off = ok("test -f " + OFF);
        boolean renderer = !text(run("pidof mini_hud hud_bridge; true")).isEmpty();
        b.append("EntryNav2 AA HUD: ").append(wrap ? ("설치됨" + (ver.isEmpty() ? "" : " (" + ver + ")")) : "설치 안 됨").append('\n');
        if (wrap && off) b.append("임시 비활성: 예(" + OFF + " 있음)\n");
        b.append("shim 주입: ").append(ok("grep -q active " + SHIMLOG + " 2>/dev/null") ? "확인" : "미확인(AA 실행 필요)").append('\n');
        b.append("렌더러(EntryNav2 Wide View): ").append(renderer ? "동작 중" : "멈춤").append('\n');
        b.append("길안내 소켓: ").append(ok("test -S " + RGD_SOCK) ? "준비됨" : "없음");
        if (cap) b.append('\n').append("그래프 캡처: 켜짐(예전 판 기능)");
        return b.toString();
    }

    public boolean reboot() throws IOException {
        checkUnit();
        return rebootLinux();
    }

    private void rm(String path) throws IOException { run("rm -f " + path + " 2>/dev/null; true"); }
}
