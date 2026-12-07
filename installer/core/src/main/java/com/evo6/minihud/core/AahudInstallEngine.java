package com.evo6.minihud.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * "EntryNav2 Android Auto → 윈드실드 HUD" 설치 엔진 — BMW/MINI EntryNav2(EntryEVO, 리눅스) 전용.
 *
 * 구조: entry-aad(Jiraiya43)가 이미 디코드하는 Android Auto 길안내(SOME/IP 0xB006)를, entry-aad 에
 *   LD_PRELOAD 된 aa-hud-shim.so 가 가로채 cerary HUD 가 읽는 iAP2 RGD 로 바꿔 /tmp/carplay_rgd.sock 으로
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
public final class AahudInstallEngine {

    public interface Log { void line(String s); }

    private static final String AA = "/opt/aa";
    private static final String ENTRY = AA + "/entry-aad";
    private static final String ORIG = AA + "/entry-aad.orig";
    private static final String SHIM = AA + "/aa-hud-shim.so";
    private static final String MARKER = AA + "/.aahud-installed";
    private static final String VERNOTE = AA + "/.aahud-version";

    private static final String DATA = "/var/local/data/AA";
    private static final String OFF = DATA + "/aa-hud-off";
    private static final String CAP = DATA + "/aa-hud-capture";
    private static final String CAPLOG = DATA + "/aa-hud-capture.log";
    private static final String SHIMLOG = "/tmp/aa-hud-shim.log";
    private static final String RGD_SOCK = "/tmp/carplay_rgd.sock";

    private final ShellExec hu;
    private final Log log;

    public AahudInstallEngine(ShellExec hu, Log log) {
        this.hu = hu;
        this.log = log == null ? s -> {} : log;
    }

    private void say(String s) { log.line(s); }
    private HuShell.Result run(String cmd) throws IOException { return hu.exec(cmd, null, null, 0, 180000); }
    private boolean ok(String cmd) throws IOException { return run(cmd).ok(); }
    private static String q(String s) { return HuShell.q(s); }

    private static String text(HuShell.Result r) {
        String o = r.out == null ? "" : new String(r.out, StandardCharsets.UTF_8);
        String e = r.err == null ? "" : r.err;
        return (o + (e.isEmpty() ? "" : "\n" + e)).trim();
    }

    // ------------------------------------------------------------------ 차량 확인

    /** EntryNav2(리눅스) + entry-aad + cerary HUD 렌더러 전제 확인. */
    public void checkUnit() throws IOException {
        String t = text(run("uname -s; "
                + "test -x " + ENTRY + " && echo @entry; "
                + "test -x " + ORIG + " && echo @orig; "
                + "test -x /opt/hud-port/hud_bridge && echo @hudpersist; "
                + "test -x /tmp/hud_bridge && echo @hudram; "
                + "pidof hud_bridge >/dev/null 2>&1 && echo @hudrun; "
                + "command -v systemctl >/dev/null && echo @systemctl"));
        String[] ln = t.split("\n");
        if (ln.length == 0 || !ln[0].trim().equals("Linux"))
            throw new IOException("EntryNav2(리눅스) 헤드유닛이 아닙니다 (uname: " + (ln.length > 0 ? ln[0].trim() : "?")
                    + "). 이 기능은 EntryNav2 전용입니다.");
        if (!t.contains("@entry") && !t.contains("@orig"))
            throw new IOException(ENTRY + " 가 없습니다 — 먼저 'EntryNav2 AA'(Android Auto)를 설치하세요.");
        boolean renderer = t.contains("@hudpersist") || t.contains("@hudram") || t.contains("@hudrun");
        if (!renderer)
            throw new IOException("윈드실드 렌더러(cerary hud_bridge)가 없습니다 — 먼저 'EntryNav2 CarPlay HUD' 탭에서 설치하세요. "
                    + "AA HUD 는 그 위에 얹혀 같은 HUD 로 그립니다.");
        say("시스템: Linux · entry-aad 있음 · CarPlay HUD 렌더러 "
                + (t.contains("@hudrun") ? "동작 중" : t.contains("@hudpersist") ? "영구 설치됨" : "RAM 설치됨"));
    }

    private boolean isWrapperInstalled() throws IOException {
        // 래퍼 설치됨 = entry-aad.orig 가 있고(=원본 보관) entry-aad 가 우리 래퍼(스크립트)인 경우
        return ok("test -f " + ORIG) && ok("grep -q aa-hud-shim " + q(ENTRY) + " 2>/dev/null");
    }

    private void putText(String content, String path) throws IOException {
        HuShell.Result w = hu.exec("cat > " + q(path), content.getBytes(StandardCharsets.UTF_8), null, 0, 60000);
        if (!w.ok()) throw new IOException(path + " 쓰기 실패: " + text(w));
    }
    private void putBin(byte[] d, String path) throws IOException {
        HuShell.Result w = hu.exec("cat > " + q(path), d, null, 0, 600000);
        if (!w.ok()) throw new IOException(path + " 쓰기 실패: " + text(w));
    }

    // ------------------------------------------------------------------ 설치

    /** 래퍼 설치: /opt/aa 를 잠깐 쓰기 가능으로 → 원본 보관 → shim·래퍼 설치 → 읽기 전용. */
    public boolean install(AahudPayload p) throws IOException {
        checkUnit();
        boolean reinstall = isWrapperInstalled();
        say(reinstall ? "다시 설치: 기존 래퍼를 새 shim 으로 갱신합니다…" : "설치: /opt/aa/entry-aad 를 래퍼로 교체합니다…");

        say("  루트를 잠깐 쓰기 가능으로…");
        if (!ok("mount -o remount,rw / 2>/dev/null || mount -o remount,rw " + AA))
            throw new IOException("쓰기 모드로 바꾸지 못했습니다(remount rw 실패).");

        boolean failed = false; String err = "";
        try {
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

        say("  Android Auto 서비스를 재시작합니다(다음 실행부터 래퍼 적용)…");
        run("pkill -x entry-aad 2>/dev/null; pkill -x aa-supervisor 2>/dev/null; true");
        rm(SHIMLOG);
        say("설치 완료 (버전 " + p.version + "). 폰에서 Android Auto 를 다시 연결하고 길안내를 켜 보세요.");
        say("안 보이면: ① CarPlay HUD 가 돌고 있는지 ② 아래 '검증'/'캡처'로 확인하세요.");
        say("끄기: '복구'(완전 제거) 또는 " + OFF + " 파일 하나로 임시 비활성.");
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
        v.rendererUp = !text(run("pidof hud_bridge; true")).isEmpty();
        v.rgdSock = ok("test -S " + RGD_SOCK);

        say("검증:");
        say("  래퍼 설치: " + (v.wrapper ? "예" : "아니오"));
        say("  shim 주입(entry-aad): " + (v.shimLoaded ? "확인(active)" : "미확인 — AA 를 한 번 실행했는지 보세요"));
        say("  CarPlay HUD 렌더러: " + (v.rendererUp ? "동작 중" : "멈춤 — 먼저 그 기능을 켜세요"));
        say("  길안내 소켓(" + RGD_SOCK + "): " + (v.rgdSock ? "준비됨" : "없음"));

        if (!v.wrapper) v.notes.add("래퍼가 설치되지 않았습니다 — '설치'를 먼저 하세요.");
        if (!v.shimLoaded) v.notes.add("shim 이 아직 안 붙었습니다 — 폰에서 Android Auto 를 한 번 연결하면 entry-aad 가 새로 떠 붙습니다.");
        if (!v.rendererUp) v.notes.add("CarPlay HUD(hud_bridge)가 멈춰 있습니다 — 'EntryNav2 CarPlay HUD' 탭에서 켜세요.");
        v.ok = v.wrapper && v.shimLoaded && v.rendererUp;
        say(v.ok ? "검증 통과: 경로가 연결됐습니다. 길안내가 HUD 에 안 뜨면 '캡처'로 샘플을 모아 주세요(그래프 해독 보정용)."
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
        boolean renderer = !text(run("pidof hud_bridge; true")).isEmpty();
        b.append("EntryNav2 AA HUD: ").append(wrap ? ("설치됨" + (ver.isEmpty() ? "" : " (" + ver + ")")) : "설치 안 됨").append('\n');
        if (wrap && off) b.append("임시 비활성: 예(" + OFF + " 있음)\n");
        b.append("shim 주입: ").append(ok("grep -q active " + SHIMLOG + " 2>/dev/null") ? "확인" : "미확인(AA 실행 필요)").append('\n');
        b.append("CarPlay HUD 렌더러: ").append(renderer ? "동작 중" : "멈춤").append('\n');
        b.append("길안내 소켓: ").append(ok("test -S " + RGD_SOCK) ? "준비됨" : "없음").append('\n');
        b.append("그래프 캡처: ").append(cap ? "켜짐" : "꺼짐");
        return b.toString();
    }

    public boolean reboot() throws IOException {
        checkUnit();
        say("헤드유닛을 재시작합니다 (화면이 꺼졌다가 돌아옵니다)…");
        try { hu.exec("sync; (sleep 1; reboot) >/dev/null 2>&1 &", null, null, 0, 15000); }
        catch (IOException ex) { say("연결이 끊겼습니다: 재시작 중입니다."); }
        return true;
    }

    private void rm(String path) throws IOException { run("rm -f " + path + " 2>/dev/null; true"); }
}
