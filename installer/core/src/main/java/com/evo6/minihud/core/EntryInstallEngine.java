package com.evo6.minihud.core;

import java.nio.charset.StandardCharsets;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * EntryNav2 Android Auto (Jiraiya43/EntryNav2-Android-Auto) 설치 엔진 — BMW/MINI EntryNav2(EntryEVO, 리눅스) 전용.
 * 개발자 설치 안내 docs/INSTALLATION.md (0.13.0-rc.17) 의 명령을 순서 그대로 실행한다.
 *
 *  1. 아카이브를 /tmp 로 올림(메모리, 플래시에 아무것도 안 씀) → md5 로 다시 확인
 *  2. 차량 확인(아무것도 안 바꿈): 풀기 → md5sum -c MD5SUMS → 남은 공간 16 MB → 로더로 라이브러리·함수 확인 →
 *     aa-supervisor --compat. "@block" 이 하나라도 있으면 설치하지 않는다(alps/uuid/spp 의 "wireless only" 는 USB 모드만 가능 — 경고)
 *  3. 설치: 시스템을 잠깐 쓰기 가능으로 → 두 폴더 비우고 복사 → chmod → .installed-by-entryaad 표시 → sync → 읽기 전용 →
 *     md5sum -c 로 다시 읽어 확인
 *  재시작: reboot (안내 3단계 끝과 같음).  제거: 안내의 "Uninstalling" 그대로(두 폴더 + /var/local/data/AA).
 */
public final class EntryInstallEngine extends HuEngine {

    private static final String L = "/usr/local/lib:/opt/hmi/lib:/usr/lib:/lib";
    private static final String AA = EntryPayload.AA_DIR, PLUGIN = EntryPayload.PLUGIN_DIR, DATA = "/var/local/data/AA";
    private static final String PLUGINS_PARENT = "/opt/hmi/data/ro/Plugins";
    /** 설치 때 Plugins 폴더를 이 앱이 새로 만들었으면 남기는 표시(제거 때 비었으면 그 폴더도 지움 — 안내의 주의 사항). */
    private static final String MADE_PLUGINS = DATA + "/.plugins-dir-made-by-installer";
    private static final String VERSION_NOTE = DATA + "/.installed-version-by-mini-installer";
    private static final String KEEP = "/tmp/aahud-keep";   // AA 업데이트 동안 Android Auto HUD 래퍼·shim 을 잠깐 두는 곳

    public EntryInstallEngine(ShellExec hu, Log log) { super(hu, log, 180000); }

    /** 리눅스 EntryNav2 인지 확인(QNX 인 NBT / NBT Evo 에는 실행하지 않음). 첫 줄 /etc/version 을 돌려준다. */
    public String checkUnit() throws IOException {
        String t = text(run("uname -s; uname -n; head -n 1 /etc/version 2>/dev/null; test -d /opt/hmi && echo @hmi"));
        String[] ln = t.split("\n");
        if (ln.length == 0 || !ln[0].trim().equals("Linux"))
            throw new IOException("EntryNav2(리눅스) 헤드유닛이 아닙니다 (uname: " + (ln.length > 0 ? ln[0].trim() : "?")
                    + "). NBT Evo 는 앞의 탭들, 구형 NBT 는 NBT AA/CP 탭을 쓰세요.");
        if (!t.contains("@hmi")) throw new IOException("iDrive 폴더(/opt/hmi)가 없습니다 — EntryNav2 가 아닌 것 같습니다.");
        String ver = ln.length > 2 && !ln[2].startsWith("@") ? ln[2].trim() : "?";
        say("시스템: Linux " + (ln.length > 1 ? ln[1].trim() : "") + " · iDrive 소프트웨어 " + ver);
        return ver;
    }

    private String tmpDir(EntryPayload p) { return "/tmp/" + p.top; }

    private String tmpTar(EntryPayload p) { return "/tmp/" + p.fileName; }

    /** 1단계: 아카이브를 /tmp 로 올리고 md5 로 확인. */
    private void upload(EntryPayload p) throws IOException {
        say(String.format("아카이브 올리는 중: %s (%,d 바이트) → /tmp", p.fileName, p.tar.length));
        HuShell.Result w = hu.exec("cat > " + q(tmpTar(p)), p.tar, null, 0, 600000);
        if (!w.ok()) throw new IOException("/tmp 에 쓰지 못했습니다: " + text(w));
        String got = text(run("md5sum " + q(tmpTar(p))));
        if (!got.toLowerCase().startsWith(p.md5)) {
            run("rm -f " + q(tmpTar(p)));
            throw new IOException("올린 아카이브가 다릅니다(md5) — 연결을 확인하고 다시 해 보세요.");
        }
        say("  올림 확인 (md5 " + p.md5.substring(0, 12) + "…)");
    }

    /** 2단계 결과. */
    public static final class Check {
        public boolean ok = true, wirelessOnlyBlock = false;
        public final List<String> problems = new ArrayList<>();
    }

    /** 2단계: 차량 확인(아무것도 안 바꿈). 아카이브를 올리고 풀어 둔 채로 끝난다. */
    public Check check(EntryPayload p) throws IOException {
        checkUnit();
        upload(p);
        Check c = new Check();
        String dir = tmpDir(p);
        say("차량 확인 (아무것도 바꾸지 않음)…");
        HuShell.Result x = run("cd /tmp && rm -rf " + q(p.top) + " && tar -xf " + q(p.fileName) + " && cd " + q(p.top)
                + " && md5sum -c MD5SUMS");
        String sums = text(x);
        int okCount = 0;
        for (String ln : sums.split("\n")) if (ln.trim().endsWith(": OK")) okCount++;
        if (!x.ok()) {
            say(sums);
            throw new IOException("풀기 또는 md5sum -c 가 실패했습니다.");
        }
        say("  파일 " + okCount + "개 OK (md5sum -c)");
        String df = text(run("df -k / | tail -n 1"));
        String[] cols = df.trim().split("\\s+");
        long avail = -1;
        try { if (cols.length >= 4) avail = Long.parseLong(cols[3]); } catch (NumberFormatException ignored) {}
        if (avail >= 0 && avail < 16384) {
            c.ok = false;
            c.problems.add("남은 공간 " + avail + " KB (16 MB 이상 필요)");
        }
        say("  남은 공간: " + (avail < 0 ? df : (avail / 1024) + " MB"));
        String loop = text(run("cd " + q(dir) + " && L=" + L + "; for f in opt/aa/entry-aad opt/aa/aa-supervisor "
                + "opt/hmi/data/ro/Plugins/EntryAad/libEntryAad.so; do LD_TRACE_LOADED_OBJECTS=1 LD_WARN=yes LD_BIND_NOW=yes "
                + "LD_LIBRARY_PATH=$L /lib/ld-linux-armhf.so.3 ./$f 2>&1 | grep -E 'not found|undefined symbol|not defined in file'; "
                + "done; true"));
        if (!loop.isEmpty()) {
            c.ok = false;
            for (String ln : loop.split("\n")) { c.problems.add("라이브러리/함수 없음: " + ln.trim()); }
            say("  로더 확인: 없는 라이브러리·함수가 있습니다");
            for (String ln : loop.split("\n")) say("    " + ln.trim());
        } else say("  로더 확인: 모든 라이브러리·함수 있음");
        String compat = text(run("cd " + q(dir) + " && LD_LIBRARY_PATH=" + L
                + " XDG_RUNTIME_DIR=/run/system/0 WAYLAND_DISPLAY=wayland-0 HOME=/tmp busybox timeout -t 60 ./opt/aa/aa-supervisor --compat; true"));
        say("  aa-supervisor --compat:");
        for (String ln : compat.split("\n")) {
            String t = ln.trim();
            if (t.isEmpty()) continue;
            say("    " + t);
            if (t.startsWith("@block|")) {
                String low = t.toLowerCase();
                boolean wl = low.contains("wireless only") && (low.startsWith("@block|alps") || low.startsWith("@block|uuid") || low.startsWith("@block|spp"));
                if (wl) c.wirelessOnlyBlock = true;
                else { c.ok = false; c.problems.add("차단: " + t); }
            }
        }
        if (!compat.contains("@ok|") && !compat.contains("@warn|") && !compat.contains("@block|")) {
            c.ok = false;
            c.problems.add("aa-supervisor --compat 가 결과를 내지 않았습니다");
        }
        if (c.wirelessOnlyBlock)
            say("  주의: 이 차의 블루투스로는 무선이 안 됩니다(alps/uuid/spp). 설치는 되지만 USB 케이블 모드로만 씁니다"
                    + " — 첫 'Start Android Auto' 전에 메뉴에서 'USB cable instead of wireless' 를 켜세요.");
        say(c.ok ? "차량 확인: 설치 가능" : "차량 확인: 설치하면 안 됩니다 — " + String.join(" / ", c.problems));
        return c;
    }

    /** 확인 → 설치. 끝나면 '재부팅'을 눌러야 iDrive 가 새 앱을 읽는다. */
    public boolean install(EntryPayload p) throws IOException {
        Check c = check(p);
        if (!c.ok) {
            cleanupTmp(p);
            throw new IOException("차량 확인에서 막혀 설치하지 않았습니다(아무것도 바뀌지 않음).");
        }
        if (!text(run("pidof aa-supervisor entry-aad; true")).isEmpty())
            throw new IOException("Android Auto 가 실행 중입니다. iDrive 에서 Media → Android Auto → 'Stop Android Auto' 를 누른 뒤 다시 설치하세요.");
        boolean pluginsExisted = ok("test -d " + q(PLUGINS_PARENT));
        String dir = tmpDir(p);
        // Android Auto HUD(aahud)가 깔려 있으면 /opt/aa/entry-aad 는 우리 래퍼, 진짜는 entry-aad.orig 다.
        // 예전에는 아래 'rm -f /opt/aa/*' 가 래퍼·shim·원본을 함께 지워 AA 를 업데이트하면 HUD 가 말없이 꺼졌다.
        // → 래퍼와 shim 을 /tmp 에 잠깐 옮겨 두고, 새 파일을 md5 로 확인한 뒤 새 entry-aad 를 .orig 로 다시 감싼다.
        boolean hud = ok("test -f " + AA + "/entry-aad.orig && grep -q aa-hud-shim " + AA + "/entry-aad 2>/dev/null"
                + " && test -f " + AA + "/aa-hud-shim.so");
        if (hud) {
            say("  Android Auto HUD 가 설치돼 있습니다 — 업데이트 뒤 HUD 연결(래퍼)을 그대로 다시 붙입니다.");
            if (!ok("rm -rf " + KEEP + " && mkdir -p " + KEEP + " && cd " + AA + " && cp -p entry-aad aa-hud-shim.so " + KEEP + "/"
                    + " && for f in .aahud-installed .aahud-version; do [ -f $f ] && cp -p $f " + KEEP + "/; done; true"))
                throw new IOException("Android Auto HUD 래퍼를 잠깐 옮겨 두지 못해 설치하지 않았습니다(아무것도 바뀌지 않음).");
        }
        say("설치: 시스템을 잠깐 쓰기 가능으로 바꾸고 두 폴더를 복사합니다 (시동 끄지 마세요)…");
        HuShell.Result r = run("cd " + q(dir) + " && mount -o remount,rw / && "
                + "mkdir -p " + PLUGIN + " " + AA + " && "
                + "rm -f " + PLUGIN + "/* " + AA + "/* && "
                + "cp opt/hmi/data/ro/Plugins/EntryAad/* " + PLUGIN + "/ && "
                + "cp opt/aa/* " + AA + "/ && "
                + "chmod 755 " + AA + "/entry-aad " + AA + "/aa-supervisor " + PLUGIN + "/libEntryAad.so && "
                + "touch " + AA + "/.installed-by-entryaad " + PLUGIN + "/.installed-by-entryaad && sync; "
                + "e=$?; mount -o remount,ro / || echo '@ro-failed'; exit $e");
        String out = text(r);
        if (out.contains("@ro-failed")) say("  참고: 읽기 전용으로 되돌리지 못했습니다 — 재부팅하면 읽기 전용으로 돌아갑니다.");
        if (!r.ok()) throw new IOException("복사 실패: " + out + " — 재부팅 후 다시 설치하세요.");
        HuShell.Result v = run("cd / && md5sum -c " + q(dir + "/MD5SUMS"));
        int bad = 0, good = 0;
        for (String ln : text(v).split("\n")) {
            String t = ln.trim();
            if (t.startsWith("opt/")) { if (t.endsWith(": OK")) good++; else bad++; }
        }
        if (bad > 0 || !v.ok()) { say(text(v)); throw new IOException("설치한 파일을 다시 읽어 보니 다릅니다(md5) — 다시 설치하세요."); }
        say("  설치 파일 " + good + "개 다시 읽어 확인 (md5sum -c)");
        if (hud) rewrapHud();
        setFlags(p);
        run("mkdir -p " + DATA + " && echo " + q(p.version) + " > " + VERSION_NOTE
                + (pluginsExisted ? "" : " && touch " + MADE_PLUGINS));
        cleanupTmp(p);
        say("완료. 이제 '재부팅'을 누르세요. 그다음 iDrive → Media → Android Auto → Start Android Auto, 폰에서 차를 허용.");
        say("크레딧: EntryNav2 Android Auto (c) 2026 Jiraiya43 · PolyForm Noncommercial 1.0.0 (무료·판매 금지) · "
                + "https://github.com/Jiraiya43/EntryNav2-Android-Auto");
        return true;
    }

    /**
     * 한글판(en2aa-)의 set-flags.txt: 설치 때 /var/local/data/AA 에 만들 설정 파일 이름(한 줄에 하나).
     * 2026-12-27 (사용자): EntryNav2 HUD 는 우리 Wide View 가 그리므로 원작자 계기판·HUD 길안내를 끈다(kombi-off).
     * 원작자 원본 아카이브에는 이 파일이 없어 아무것도 하지 않는다.
     */
    private void setFlags(EntryPayload p) throws IOException {
        byte[] f = p.files.get("set-flags.txt");
        if (f == null) return;
        StringBuilder names = new StringBuilder();
        for (String ln : new String(f, StandardCharsets.UTF_8).split("\n")) {
            String n = ln.trim();
            if (n.isEmpty() || n.startsWith("#")) continue;
            if (!n.matches("[a-z0-9][a-z0-9-]{0,40}")) { say("  설정 파일 이름이 이상해서 건너뜀: " + n); continue; }
            names.append(' ').append(DATA).append('/').append(n);
        }
        if (names.length() == 0) return;
        if (ok("mkdir -p " + DATA + " && touch" + names))
            say("  계기판·HUD 길안내는 끔 (HUD 는 EntryNav2 Wide View 가 그림):" + names.toString().replace(DATA + "/", ""));
        else
            say("  주의: 계기판·HUD 길안내 끄기 설정을 만들지 못했습니다.");
    }

    /** 새 entry-aad 를 entry-aad.orig 로 옮기고 Android Auto HUD 래퍼·shim 을 되돌린다(실패해도 AA 자체는 동작). */
    private void rewrapHud() throws IOException {
        HuShell.Result r = run("mount -o remount,rw / && cd " + AA + " && head -c4 entry-aad | grep -q ELF"
                + " && mv -f entry-aad entry-aad.orig && cp -p " + KEEP + "/entry-aad " + KEEP + "/aa-hud-shim.so ./"
                + " && for f in .aahud-installed .aahud-version; do [ -f " + KEEP + "/$f ] && cp -p " + KEEP + "/$f ./; done;"
                + " chmod 755 entry-aad entry-aad.orig aa-hud-shim.so && grep -q aa-hud-shim entry-aad && sync;"
                + " e=$?; mount -o remount,ro / || echo '@ro-failed'; exit $e");
        if (r.ok()) {
            run("rm -rf " + KEEP);
            say("  Android Auto HUD 연결을 다시 붙였습니다 (새 entry-aad → entry-aad.orig, 래퍼·shim 그대로).");
        } else {
            say("  주의: Android Auto HUD 연결을 다시 붙이지 못했습니다 — Android Auto 는 그대로 되고, HUD 만 'EntryNav2 Android Auto HUD' 탭에서 다시 설치하세요. ("
                    + text(r) + ")");
        }
    }

    private void cleanupTmp(EntryPayload p) {
        try { run("rm -rf " + q(tmpDir(p)) + " " + q(tmpTar(p))); } catch (IOException ignored) {}
    }

    /** 재시작: 안내 3단계 끝과 같은 reboot. 연결이 끊기면 재시작 중으로 본다. */
    public boolean reboot() throws IOException {
        checkUnit();
        return rebootLinux();
    }

    /** 제거: 안내의 "Uninstalling" 그대로. Android Auto 를 먼저 멈춰야 한다. */
    public boolean uninstall() throws IOException {
        checkUnit();
        if (!text(run("pidof aa-supervisor entry-aad; true")).isEmpty())
            throw new IOException("Android Auto 가 실행 중입니다. iDrive 에서 Media → Android Auto → 'Stop Android Auto' 를 누른 뒤 다시 하세요.");
        if (!ok("test -e " + AA + " -o -e " + PLUGIN)) { say("설치돼 있지 않습니다."); return true; }
        if (!ok("test -f " + AA + "/.installed-by-entryaad -o -f " + PLUGIN + "/.installed-by-entryaad"))
            throw new IOException("폴더에 .installed-by-entryaad 표시가 없어 이 프로젝트가 설치한 것인지 알 수 없습니다 — 건드리지 않았습니다.");
        boolean madePlugins = ok("test -f " + MADE_PLUGINS);
        say("제거: 시스템을 잠깐 쓰기 가능으로 바꾸고 두 폴더를 지웁니다…");
        HuShell.Result r = run("mount -o remount,rw / || exit 1; rm -rf " + PLUGIN + " " + AA + "; e=$?; "
                + (madePlugins ? "rmdir " + PLUGINS_PARENT + " 2>/dev/null; " : "")
                + "sync; mount -o remount,ro / || echo '@ro-failed'; exit $e");
        if (!r.ok()) throw new IOException("지우지 못했습니다: " + text(r));
        run("rm -rf " + DATA);
        say("제거했습니다 (설정 " + DATA + " 포함). '재부팅'을 누르면 iDrive 메뉴에서 사라집니다.");
        return true;
    }

    public String status() throws IOException {
        String ver = checkUnit();
        StringBuilder b = new StringBuilder();
        boolean a = ok("test -x " + AA + "/entry-aad"), pl = ok("test -f " + PLUGIN + "/libEntryAad.so");
        String note = a ? text(run("cat " + VERSION_NOTE + " 2>/dev/null; true")) : "";
        b.append("EntryNav2 Android Auto: ").append(a && pl ? "설치됨" : a || pl ? "일부만 있음 — 다시 설치하세요" : "설치 안 됨");
        if (!note.isEmpty()) b.append(" (이 앱으로 설치한 버전 ").append(note).append(" — USB 로 업데이트했다면 다를 수 있음)");
        b.append('\n');
        if (a || pl) {
            b.append("표시(.installed-by-entryaad): ").append(ok("test -f " + AA + "/.installed-by-entryaad") ? "있음" : "없음").append('\n');
            String pid = text(run("pidof aa-supervisor entry-aad; true"));
            b.append("실행 중: ").append(pid.isEmpty() ? "아니오" : "예").append('\n');
            String loaded = text(run("p=$(pidof HmiMain3D); [ -n \"$p\" ] && grep -c libEntryAad /proc/$p/maps; true"));
            b.append("iDrive 가 앱을 읽음: ").append(loaded.matches("[1-9][0-9]*") ? "예" : "아니오(설치 후 재부팅 필요)").append('\n');
            if (ok("test -f " + DATA + "/app.disable")) b.append("app.disable 있음: 앱이 꺼져 있습니다\n");
            if (ok("test -f " + DATA + "/update-pending")) b.append("USB 업데이트가 중간에 끊긴 기록(update-pending)이 있습니다\n");
        }
        b.append("iDrive 소프트웨어: ").append(ver);
        return b.toString();
    }
}
