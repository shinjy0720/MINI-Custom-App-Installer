package com.evo6.minihud.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 예전 HUD 흔적 찾기·정리 (12/20). 예전 CarPlay HUD(1.6 계열, Wide View 0.1) 위에 Wide View 2.0 을 덮어 설치한 차에서, 예전 것이
 * 남아 HUD 에 따로 그림을 보내 차가 순간이동하고 다른 화면이 잠깐 끼어드는 일이 있었다(실차 영상 12/20).
 *
 * 찾는 것(읽기만):
 *  1) 지금 플러그인 폴더 밖에 있는 HUD 프로그램 파일(librghook*, libCarPlayMenu*, libclusterhud*) — /fs/sda1/opt, /var/opt
 *  2) Plugins 안의 다른 폴더인데 manifest 가 CarPlayMenu 인 것(같은 메뉴 플러그인이 두 번 뜸)
 *  3) 돌고 있는 프로세스가 지금 플러그인 폴더 밖의 HUD 프로그램을 물고 있는지, Wide View(librghook-chs)를 둘 이상이 물고 있는지
 * 정리(clean): 1)·2) 를 지우지 않고 백업 폴더(/var/opt/carplay-advanced-backups/old-hud-시각)로 옮긴다. 3) 은 알리기만(재부팅하면
 * 옮긴 파일은 다시 안 뜬다). 우리 안드로이드 오토 Wide View(NbtAad 의 libaahud)는 /opt 아래라 건드리지 않는다.
 */
public final class OldHudScan extends HuEngine {

    static final String PLUGIN_RW = "/var/opt/hmi/data/rw/Plugins/CarPlayMenu";
    static final String PLUGIN_DISK = "/fs/sda1/opt/hmi/data/ID5/Plugins/CarPlayMenu";
    static final String BACKUPS = "/var/opt/carplay-advanced-backups";
    static final String STAGE = InstallEngine.STAGE;

    /** 찾은 것. */
    public static final class Report {
        public final List<String> stray = new ArrayList<>();     // 옮길 파일·폴더(지금 플러그인 밖)
        public final List<String> notes = new ArrayList<>();     // 알림(프로세스 등)
        public boolean clean() { return stray.isEmpty() && notes.isEmpty(); }
    }

    public OldHudScan(ShellExec hu, Log log) { super(hu, log, 180000); }

    /** /var/opt/hmi/data/rw 와 /fs/sda1/opt/hmi/data/ID5 는 같은 폴더(런처가 이은 것): 한 이름으로. */
    static String norm(String p) {
        p = p.trim();
        if (p.startsWith("/var/opt/hmi/data/rw/")) p = "/fs/sda1/opt/hmi/data/ID5/" + p.substring("/var/opt/hmi/data/rw/".length());
        while (p.endsWith("/") && p.length() > 1) p = p.substring(0, p.length() - 1);
        return p;
    }

    /** 지금 설치(우리 것)로 쓰는 자리: CarPlay Wide View 플러그인·백업·업로드, 안드로이드 오토 Wide View(/var/opt/aahud 의 clusterhud
     *  서비스 사본, Plugins/AaHudMenu, 업로드 폴더). 여기 있는 것은 찾지도 옮기지도 않는다. */
    static final String[] OURS = {PLUGIN_DISK, BACKUPS, STAGE, "/fs/sda1/opt/carplay-advanced-backups", "/var/opt/aahud",
            "/fs/sda1/opt/hmi/data/ID5/Plugins/AaHudMenu", NbtAaHudInstallEngine.STAGE};

    static boolean ours(String p) {
        String n = norm(p);
        for (String o : OURS) {
            String k = norm(o);
            if (n.equals(k) || n.startsWith(k + "/")) return true;
        }
        return false;
    }

    static boolean hudLib(String name) {
        String b = name.substring(name.lastIndexOf('/') + 1);
        return b.startsWith("librghook") || b.startsWith("libCarPlayMenu") || b.startsWith("libclusterhud");
    }

    public Report scan() throws IOException {
        Report r = new Report();
        detectEvoNode(false, true);
        say("예전 HUD 흔적 찾는 중(읽기만)…");
        // 1) HUD 프로그램 파일
        HuShell.Result f = omap("for d in /fs/sda1/opt /var/opt; do [ -d $d ] && find $d \\( -name 'librghook*' -o -name 'libCarPlayMenu*'"
                + " -o -name 'libclusterhud*' \\) -print 2>/dev/null; done; echo @END", 240000);
        Set<String> seen = new LinkedHashSet<>();
        Set<String> dirs = new LinkedHashSet<>();
        for (String l : f.text().split("\n")) {
            l = l.trim();
            if (!l.startsWith("/") || ours(l)) continue;
            String n = norm(l);
            if (!seen.add(n)) continue;
            String dir = n.substring(0, n.lastIndexOf('/'));
            // 예전 플러그인 폴더 통째로(CarPlayMenu.old 같은 것)면 폴더를, 아니면 파일만
            if (dir.startsWith("/fs/sda1/opt/hmi/data/ID5/Plugins/")) dirs.add(dir);
            else r.stray.add(n);
        }
        // 2) Plugins 안의 다른 폴더인데 manifest 가 CarPlayMenu
        HuShell.Result m = omap("for f in /fs/sda1/opt/hmi/data/ID5/Plugins/*/*.manifest; do [ -f \"$f\" ] && grep -l 'CarPlayMenu' \"$f\" 2>/dev/null;"
                + " done; echo @END", 60000);
        for (String l : m.text().split("\n")) {
            l = l.trim();
            if (!l.startsWith("/") || ours(l)) continue;
            dirs.add(norm(l.substring(0, l.lastIndexOf('/'))));
        }
        for (String d : dirs) if (!ours(d)) r.stray.add(d);
        // 3) 프로세스가 무는 HUD 프로그램
        HuShell.Result p = omap("pidin mem 2>/dev/null; echo @END", 120000);
        String pid = null, name = null;
        int chs = 0;
        Set<String> chsProcs = new LinkedHashSet<>();
        for (String l : p.text().split("\n")) {
            String t = l.trim();
            if (t.isEmpty()) continue;
            String[] w = t.split("\\s+");
            // 프로세스 줄: "pid tid name prio STATE ..." / 그 아래 줄: 물고 있는 프로그램 "libx.so @주소 ..."(이름만 또는 경로)
            if (w.length >= 3 && w[0].matches("\\d+") && w[1].matches("\\d+")) { pid = w[0]; name = w[2]; continue; }
            for (String tok : w) {
                if (!hudLib(tok)) continue;
                String who = (name == null ? "?" : name.substring(name.lastIndexOf('/') + 1)) + "(" + pid + ")";
                if (tok.contains("librghook-chs") && chsProcs.add(who)) chs++;
                if (tok.startsWith("/") && !ours(tok) && !tok.startsWith("/opt/")) r.notes.add(who + " 가 예전 HUD 프로그램을 쓰는 중: " + tok);
            }
        }
        if (chs > 1) r.notes.add("Wide View(librghook-chs)를 " + chs + "곳이 같이 쓰는 중: " + String.join(", ", chsProcs));
        if (r.clean()) say("  예전 HUD 흔적 없음.");
        for (String s : r.stray) say("  찾음(옮길 것): " + s);
        for (String s : r.notes) say("  알림: " + s);
        return r;
    }

    /**
     * 12/21 (사용자: "HUD 플러그인 제거할 때 이전 것까지 제거"): 되돌리기(제거) 때는 옮기지 않고 지운다 — 찾은 예전 HUD 파일·폴더와,
     * 예전에 설치하면서 옮겨 둔 old-hud-* 백업까지. 순정 원본 백업(originals)과 지금 플러그인 자리(OURS)는 건드리지 않는다. 지운 개수.
     */
    public int remove(Report r) throws IOException {
        StringBuilder c = new StringBuilder();
        for (int i = 0; i < r.stray.size(); i++) {
            String s = r.stray.get(i);
            if (ours(s)) continue;   // 혹시라도 지금 설치 자리는 지우지 않음
            c.append("{ [ -e ").append(q(s)).append(" ] && rm -rf ").append(q(s)).append(" && echo @RM").append(i).append("; } ; ");
        }
        c.append("for d in ").append(BACKUPS).append("/old-hud-*; do [ -d \"$d\" ] && rm -rf \"$d\" && echo @OLD; done; echo @END");
        HuShell.Result res = omap(c.toString(), 120000);
        int n = 0, old = 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("@RM(\\d+)\\b").matcher(res.text());
        while (m.find()) { n++; say("  지움: " + r.stray.get(Integer.parseInt(m.group(1)))); }
        java.util.regex.Matcher o = java.util.regex.Pattern.compile("@OLD\\b").matcher(res.text());
        while (o.find()) old++;
        if (n > 0) say("  예전 HUD 흔적 " + n + "개를 지웠습니다. 재부팅 뒤 완전히 빠집니다.");
        if (old > 0) say("  예전에 옮겨 둔 HUD 흔적 백업 " + old + "개도 지웠습니다.");
        if (n == 0 && old == 0) say("  예전 HUD 흔적이 없습니다.");
        return n;
    }

    /** 찾은 파일·폴더를 백업 폴더로 옮긴다(지우지 않음). 옮긴 개수. */
    public int clean(Report r) throws IOException {
        if (r.stray.isEmpty()) return 0;
        String dst = BACKUPS + "/old-hud-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date());
        int n = 0;
        StringBuilder c = new StringBuilder("mkdir -p " + q(dst) + " && ");
        for (int i = 0; i < r.stray.size(); i++) {
            String s = r.stray.get(i);
            c.append("{ [ -e ").append(q(s)).append(" ] && mkdir -p ").append(q(dst + "/" + i)).append(" && mv ").append(q(s)).append(' ')
             .append(q(dst + "/" + i + "/")).append(" && echo ").append(q(s)).append(" >> ").append(q(dst + "/moved.txt"))
             .append(" && echo @MV").append(i).append("; } ; ");
        }
        // 예전 흔적 백업은 최근 2개만 남긴다(정리할 때마다 쌓여 공간을 먹지 않도록). 원본 백업(originals)은 건드리지 않음.
        c.append("i=0; for d in `ls -1d ").append(BACKUPS).append("/old-hud-* 2>/dev/null | sort -r`; do i=$((i+1)); ")
         .append("[ $i -gt 2 ] && rm -rf \"$d\"; done; ");
        c.append("echo @END");
        HuShell.Result res = omap(c.toString(), 120000);
        java.util.regex.Matcher mv = java.util.regex.Pattern.compile("@MV(\\d+)\\b").matcher(res.text());
        while (mv.find()) n++;
        say("  예전 HUD 흔적 " + n + "개를 " + dst + " 로 옮겼습니다(지우지 않음 — 되돌리려면 그 폴더에서 다시 옮기면 됨). 재부팅 뒤 적용됩니다.");
        return n;
    }

}
