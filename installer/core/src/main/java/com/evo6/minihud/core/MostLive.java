package com.evo6.minihud.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MOST 실시간 보기(2026-12-17): 헤드유닛 HMI 의 MOST 기록(/dev/shmem/carplaymenu-most.log, Wide View 0.2.0-beta.44~)을 1초마다
 * 새 줄만 받아 화면에 보여 주고, 받은 줄 전부(표시 줄 포함)를 파일로 저장할 수 있게 모은다. 읽기만 한다.
 *
 * 메뉴 'MOST 기록'을 켜지 않아도 된다: 보는 동안 2초마다 /dev/shmem/carplaymenu-most-live 에 새 숫자를 써 두면 Wide View 가 기록을
 * 켜고(재시작 없이), 10초 동안 숫자가 안 바뀌면(앱이 끝났거나 끊김) 끈다. 실시간 보기 중에는 2 MB 가 차면 기록 파일이 처음부터 다시
 * 쓰인다(줄 수가 줄면 처음부터 다시 받음).
 *
 * 한 줄: "<ms> <fb>.<inst> <fkt> <op> <len>: <hex ...>". 화면에는 값이 바뀐 칸만 "03→06" 처럼, 아는 값은 뜻을 붙여 보여 준다.
 * 1초에 여러 번 바뀌는 차속·거리·GPS·카운터 줄은 기본으로 숨긴다(저장 파일에는 다 들어감).
 */
public final class MostLive extends HuEngine {
    public static final String LOG_FILE = "/dev/shmem/carplaymenu-most.log";
    public static final String LIVE_FILE = "/dev/shmem/carplaymenu-most-live";

    /** 화면에 새로 보일 줄들(이미 걸러지고 풀이된 것). UI 스레드로 옮기는 것은 받는 쪽 몫. */
    public interface Sink { void show(List<String> lines); }

    private volatile boolean stop;
    private volatile boolean showAll;
    private final List<String> raw = new ArrayList<>();   // 저장용: 받은 줄 전부 + 표시 줄
    private final Map<String, String> last = new HashMap<>();  // "fb.inst fkt op" -> 마지막 hex
    private int marks;
    private long nextLine = 1;
    private int word;

    /** 2026-12-18 (Wide View 0.2.0-beta.50): 진단 연결 시험 보기. 보는 동안 메뉴 줄 '진단 연결 시험'의 스위치 파일을 앱이 켜고(끝나면 끔),
     *  기록 /dev/shmem/carplaymenu-diag.log(AA 는 aahud-diag.log)을 같은 방식으로 1초마다 받는다. 통신 원문(tx/rx) 줄은 '자주 바뀌는 줄도
     *  보기'를 켜야 화면에 보인다(저장에는 다 들어감). */
    private final boolean diag;
    static final String DIAG_LOG_CP = "/dev/shmem/carplaymenu-diag.log", DIAG_LOG_AA = "/dev/shmem/aahud-diag.log";
    static final String RW = "/var/opt/hmi/data/rw/";

    public MostLive(ShellExec hu, Log log) { this(hu, log, false); }

    public MostLive(ShellExec hu, Log log, boolean diag) { super(hu, log, 60000); this.diag = diag; }

    public static MostLive diag(ShellExec hu, Log log) { return new MostLive(hu, log, true); }

    public boolean isDiag() { return diag; }

    private String title() { return diag ? "진단 연결 시험 보기" : "MOST 실시간 보기"; }

    public void stop() { stop = true; }
    public boolean stopped() { return stop; }
    public void setShowAll(boolean on) { showAll = on; }

    /** 표시 줄 하나(버튼 누르기 직전에). 화면에 보일 줄을 돌려준다. */
    public synchronized String mark(String what) {
        marks++;
        String t = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String line = "## ▶ " + marks + (what == null || what.trim().isEmpty() ? "" : ": " + what.trim()) + "  (" + t + ")";
        raw.add(line);
        return line;
    }

    /** 저장할 내용(받은 줄 전부, 표시 줄 포함). */
    public synchronized byte[] saved() {
        StringBuilder b = new StringBuilder();
        b.append("# ").append(title()).append(" (").append(new Date()).append(")\n");
        b.append(diag ? "# 한 줄: <헤드유닛 ms> <내용> (ecu 제어기 주소, 4자리 번호, 값 / change 바뀜 / tx rx 통신 원문)  /  ## 는 앱의 '표시'\n"
                      : "# 한 줄: <헤드유닛 ms> <FBlock.inst> <기능> <op> <길이>: <데이터>  /  ## 는 앱의 '표시'\n");
        for (String l : raw) b.append(l).append('\n');
        return b.toString().getBytes(StandardCharsets.UTF_8);
    }

    public synchronized int count() { return raw.size(); }

    /** stop() 까지 1초마다 새 줄을 받아 sink 로. 끝나면 live 파일을 지워 기록을 바로 끈다(메뉴 'MOST 기록'이 켜져 있으면 그대로). */
    public void run(Sink sink) throws IOException {
        HuDiag.enter(title());  // one diagnostic at a time on one connection
        try {
            detectEvoNode(false, false);
            if (diag) {
                // the old record goes, then the menu row's switch (CarPlay's plugin if installed, else Android Auto's)
                omap("rm -f " + DIAG_LOG_CP + " " + DIAG_LOG_AA + "; if [ -d " + RW + "carplaymenu ]; then : > " + RW + "carplaymenu/diag_probe; "
                        + "elif [ -d " + RW + "aahudmenu ]; then : > " + RW + "aahudmenu/diag_probe; fi", 30000);
                say("· 진단 연결 시험 보기: 헤드유닛에서 시험을 켰습니다(읽기만). 첫 바퀴 1~2분 뒤부터 버튼을 하나씩 누르세요. (Wide View 0.2.0-beta.50 이상)");
            } else
            say("· MOST 실시간 보기: 헤드유닛에 기록을 켜는 중… (Wide View 0.2.0-beta.44 이상, 2~4초 걸림)");
            boolean first = true;
            int quiet = 0;
            while (!stop) {
                long t0 = System.currentTimeMillis();
                word++;
                HuShell.Result r = diag
                        ? omap("L=" + DIAG_LOG_CP + "; [ -f $L ] || L=" + DIAG_LOG_AA + "; if [ -f $L ]; then wc -l < $L; tail -n +" + nextLine
                                + " $L; else echo none; fi", 30000)
                        : omap("echo " + word + " > " + LIVE_FILE + "; if [ -f " + LOG_FILE + " ]; then wc -l < " + LOG_FILE
                        + "; tail -n +" + nextLine + " " + LOG_FILE + "; else echo none; fi", 30000);
                String out = r.out == null ? "" : new String(r.out, StandardCharsets.UTF_8);  // not trimmed: the last line's newline counts
                int nl = out.indexOf('\n');
                String head = (nl < 0 ? out : out.substring(0, nl)).trim();
                if (head.equals("none") || !head.matches("\\d+")) {
                    if (++quiet == 5)
                        say(diag ? "· 아직 진단 기록이 없습니다. Wide View(또는 AA HUD Wide View)가 0.2.0-beta.50 이상인지, 시동이 켜져 있는지 보세요."
                                 : "· 아직 기록 파일이 없습니다. Wide View 가 0.2.0-beta.44 이상인지, CarPlay/HUD 가 켜져 있는지 보세요.");
                } else {
                    long total = Long.parseLong(head);
                    if (total + 1 < nextLine) {  // the file started again (2 MB): from its first line
                        nextLine = 1;
                        continue;
                    }
                    if (!diag && first && total > 300) {  // the menu's capture already ran a while: the last 300 lines only
                        nextLine = total - 299;
                        first = false;
                        continue;
                    }
                    first = false;
                    String body = nl < 0 ? "" : out.substring(nl + 1);
                    List<String> shown = new ArrayList<>();
                    int got = 0;
                    int s = 0;
                    while (true) {
                        int e = body.indexOf('\n', s);
                        if (e < 0) break;  // a part line (being written): next time
                        String l = body.substring(s, e).trim();
                        s = e + 1;
                        got++;
                        if (l.isEmpty()) continue;
                        synchronized (this) { raw.add(l); }
                        String v = view(l);
                        if (v != null) shown.add(v);
                    }
                    nextLine += got;
                    if (!shown.isEmpty()) sink.show(shown);
                }
                long wait = 1000 - (System.currentTimeMillis() - t0);
                if (wait > 0) try { Thread.sleep(wait); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
            }
        } finally {
            try {
                omap(diag ? "rm -f " + RW + "carplaymenu/diag_probe " + RW + "aahudmenu/diag_probe" : "rm -f " + LIVE_FILE, 15000);
            } catch (IOException ignored) { }
            HuDiag.exit();
            say("· " + title() + " 끝 (받은 줄 " + count() + "개)" + (diag ? ", 헤드유닛의 시험도 껐습니다" : ""));
        }
    }

    // ---------------------------------------------------------------- 한 줄 풀이

    /** 화면에 보일 한 줄(숨길 줄이면 null). */
    String view(String l) {
        if (diag) return diagView(l);
        String[] f = l.split(" ");
        if (f.length < 5 || !f[1].contains(".")) return l;
        String fb = f[1], fkt = f[2], op = f[3];
        int c = l.indexOf(':');
        String hex = c < 0 ? "" : l.substring(c + 1).trim();
        if (!showAll && busy(fb, fkt)) return null;
        String key = fb + " " + fkt + " " + op;
        String before = last.put(key, hex);
        String name = fb.replace('.', '/') + " " + fkt + (op.equals("c") ? "" : " op " + op);
        String what = meaning(fb, fkt, hex);
        String sec = secs(f[0]);
        if (before == null)
            return sec + "  " + name + "  = " + shorten(hex) + (what.isEmpty() ? "" : "   " + what);
        if (before.equals(hex)) return null;
        return sec + "  " + name + "  " + diff(before, hex) + (what.isEmpty() ? "" : "   " + what);
    }

    /** 진단 기록 한 줄: "<ms> <내용>" → "  12.3  <내용>". 통신 원문(tx/rx)은 '자주 바뀌는 줄도 보기'일 때만. 바뀜은 ★. */
    String diagView(String l) {
        int sp = l.indexOf(' ');
        if (sp < 0 || !l.substring(0, sp).matches("\\d+")) return l;
        String text = l.substring(sp + 1);
        String t = text.trim();
        if (!showAll && (t.startsWith("tx ") || t.startsWith("rx "))) return null;
        String sec = secs(l.substring(0, sp));
        return sec + "  " + (t.startsWith("change ") ? "★ " + text : text);
    }

    private static String secs(String ms) {
        try {
            long v = Long.parseLong(ms);
            return String.format(Locale.US, "%7.1f", v / 1000.0);
        } catch (NumberFormatException e) { return ms; }
    }

    private static String shorten(String hex) {
        return hex.length() > 60 ? hex.substring(0, 60) + " …" : hex;
    }

    /** 바뀐 칸만: "[8] 03→06 [10] 34→36" (칸 수가 다르면 통째로). */
    static String diff(String a, String b) {
        String[] x = a.split(" "), y = b.split(" ");
        if (x.length != y.length) return shorten(a) + " → " + shorten(b);
        StringBuilder s = new StringBuilder();
        int n = 0;
        for (int i = 0; i < x.length; i++)
            if (!x[i].equals(y[i])) {
                if (n++ >= 6) { s.append(" …"); break; }
                s.append(s.length() == 0 ? "" : " ").append('[').append(i).append("] ").append(x[i]).append('→').append(y[i]);
            }
        return s.toString();
    }

    /** 1초에도 여러 번 바뀌는 줄(차속·거리·GPS·카운터·시계): 기본으로 숨김. */
    static boolean busy(String fb, String fkt) {
        switch (fb) {
            case "05.00":
                return fkt.equals("001") || fkt.matches("62[0-8]") || fkt.equals("c01") || fkt.equals("ca1") || fkt.equals("ca2")
                        || fkt.equals("cc3") || fkt.equals("cb8") || fkt.equals("cd0");
            case "52.00": return fkt.equals("c17") || fkt.equals("c18") || fkt.equals("001");
            case "24.71": case "24.70": case "d1.50": case "c0.03": return true;
            case "cc.00": return fkt.equals("412") || fkt.equals("416") || fkt.equals("420");
            case "cd.01": return fkt.equals("c00");
            case "e5.0f": return true;
            case "d1.07": return fkt.equals("c22");
            case "e0.00": case "e0.01": return fkt.equals("506") || fkt.equals("515") || fkt.equals("512");
            case "71.00": return fkt.equals("255") || fkt.equals("001");
            case "40.01": return fkt.equals("c02");
            default: return false;
        }
    }

    /** 이미 아는 값의 뜻. */
    static String meaning(String fb, String fkt, String hex) {
        String[] b = hex.split(" ");
        try {
            if (fb.equals("71.00") && (fkt.equals("222") || fkt.equals("223")) && b.length >= 11) {
                int fan = Integer.parseInt(b[8], 16), t = Integer.parseInt(b[10], 16), auto = Integer.parseInt(b[9], 16);
                String temp = t == 0 ? "LO" : t == 0xff ? "HI" : (t % 2 == 0 ? String.valueOf(t / 2) : (t / 2) + ".5") + "°";
                return "(" + (fkt.equals("222") ? "운전석" : "조수석") + " 온도 " + temp + ", 송풍 " + (fan / 3) + "단" + (auto == 1 ? ", AUTO" : "") + ")";
            }
            if (fb.equals("05.00") && fkt.equals("228") && b.length >= 1) {
                int g = Integer.parseInt(b[0], 16);
                return "(기어 " + (g == 1 ? "N" : g == 2 ? "R" : g == 3 ? "P" : g == 5 ? "D" : "값 " + g) + ")";
            }
            if (fb.equals("05.00") && fkt.equals("c73") && b.length >= 1) {
                int m = Integer.parseInt(b[0], 16);
                return "(주행 모드 " + (m == 4 ? "Sport" : m == 7 ? "Green" : m == 3 ? "Mid" : "값 " + m) + ")";
            }
            if (fb.equals("e0.00") && fkt.equals("702") && b.length >= 2)
                return "(계기판 선택 " + b[0] + b[1] + ")";
        } catch (NumberFormatException ignored) { }
        return "";
    }
}
