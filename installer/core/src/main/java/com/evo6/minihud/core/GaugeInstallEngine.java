package com.evo6.minihud.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * iDrive 게이지(ID6 Apps) 설치 엔진 — BMW/MINI NBT Evo(QNX, ID5/ID6 HMI) 전용.
 *
 * 설치 대상: /var/opt/hmi/data/ID5/Plugins/&lt;App&gt;/  (OMAP 노드).
 * 분할노드(hu-jacinto↔hu-omap)면 'on -f hu-omap' 로 OMAP 에서 실행한다(HUD 엔진과 동일).
 * 재시작은 OnOffDSICommander appreset(HMI 앱 리셋)으로만 — 절대 shutdown/reboot 하지 않는다.
 *
 * 흐름(안내): 연결 확인 → Plugins 쓰기 가능 확인 → 앱별 파일 업로드(cat&gt;) → 다시 읽어 내용 검증 → chmod →
 *            설치 표시 파일 → 'HMI 리셋' 눌러 로드. 로드 여부는 상태에서 HmiMain3D /proc 맵으로 확인.
 */
public final class GaugeInstallEngine extends HuEngine {

    private static final String ROOT = GaugePayload.ID5_ROOT;       // /var/opt/hmi/data/ID5
    private static final String PLUGINS = GaugePayload.PLUGINS;      // …/Plugins
    private static final String MARKER = ".installed-by-mini-installer";

    public GaugeInstallEngine(ShellExec hu, Log log) { super(hu, log, 180000); }

    private HuShell.Result sh(String inner) throws IOException { return omap(inner, 180000); }

    private boolean okSh(String inner) throws IOException { return sh(inner).ok(); }

    /** 올리고 다시 읽어 바이트 비교(예전에는 크기만 봤음 — ls 출력에서 날짜를 크기로 읽는 경우도 있었다). */
    private void put(String path, byte[] data) throws IOException { put(path, data, "644"); }

    /**
     * 12/27: 'channel is broken' — 차에서 돌고 있는 컬렉터 실행 파일(또는 로드된 .so)에 cat > 로 덮어쓰면 QNX 가 거절(사용 중)하고
     * cat 이 바로 끝나 SSH 채널이 닫혔다. 이제 임시 이름(.tmp)으로 올려 다시 읽어 비교한 뒤 mv 로 바꿔 끼운다(돌고 있는 파일도
     * 이름만 바뀌고 새 파일이 제자리에 옴, 다음 실행부터 새 것). 이미 같은 내용이면 건너뛴다.
     */
    private void put(String path, byte[] data, String mode) throws IOException {
        if (data.length >= BIG_FILE && sumCommand() != null) { putBig(path, data, mode); return; }
        HuShell.Result cur = hu.exec(omapCmd("test -f " + q(path) + " && cat " + q(path)), null, null, data.length + 1, 120000);
        if (cur.ok() && java.util.Arrays.equals(cur.out, data)) {
            sh("chmod " + mode + " " + q(path));
            return;
        }
        putAtomic(data, path, mode, 600000);
    }

    // ---- 12/31: 큰 파일(테마 파일 등)은 차에서 체크섬을 계산해 비교한다.
    // 예전에는 파일마다 세 번 오갔다(차의 파일을 통째로 읽어 비교 → 올림 → 통째로 다시 읽어 비교). 0.9.17 의 테마 여섯 개(23 MB)로
    // 설치가 20분쯤 걸렸다(사용자 12/31). 차의 cksum(POSIX CRC + 크기)을 쓰면 올리는 한 번만 오간다. 차에 cksum 이 없거나
    // 값이 우리 계산과 다르게 나오면 예전 방식 그대로.
    static final int BIG_FILE = 256 * 1024;
    // 12/31 16:40 실차(ID4 → ID6 로 올린 차): 차의 cksum 을 쓸 수 없어 예전 방식으로 돌아가 여전히 20분. 그래서 게이지 0.9.21 부터
    // 패키지의 테마 도구(MINIApps/mini-theme-qnx --sum <파일>)가 같은 두 숫자를 계산한다. 차의 cksum 이 안 되면 이 도구로 비교한다.
    // 도구는 작은 파일이라 다시 읽어 비교하는 예전 방식으로 먼저 올라간다(설치 순서: 작은 파일 → 큰 파일).
    static final String SUM_TOOL = "mini-theme-qnx";
    private String sumCmd, sumTool;
    private boolean cksumTried, toolTried;

    private static boolean sumOfAbc(long[] c) {
        return c != null && c[0] == posixCksum("abc\n".getBytes(StandardCharsets.US_ASCII)) && c[1] == 4;
    }

    /** 차에서 "<CRC> <크기>" 를 내는 명령(뒤에 파일 경로를 붙임). 없으면 null = 큰 파일도 다시 읽어 비교. */
    private String sumCommand() throws IOException {
        if (!cksumTried) {
            cksumTried = true;
            String out = text(sh("echo abc | cksum 2>&1; true")).trim();
            if (sumOfAbc(parseCksum(out))) { sumCmd = "cksum "; say("  큰 파일은 차에서 체크섬(cksum)으로 비교합니다"); }
            else say("  이 헤드유닛의 cksum 을 쓸 수 없음 (답: '" + (out.length() > 60 ? out.substring(0, 60) + "…" : out) + "')");
        }
        if (sumCmd == null && !toolTried && sumTool != null) {
            toolTried = true;
            String t = sumTool + ".sumtest";
            String out = text(sh("echo abc > " + q(t) + " && " + q(sumTool) + " --sum " + q(t) + " 2>&1; rm -f " + q(t) + "; true")).trim();
            if (sumOfAbc(parseCksum(out))) { sumCmd = q(sumTool) + " --sum "; say("  큰 파일은 테마 도구로 차에서 체크섬을 계산해 비교합니다"); }
            else say("  테마 도구로도 체크섬을 못 구함 (답: '" + (out.length() > 60 ? out.substring(0, 60) + "…" : out) + "') — 큰 파일도 다시 읽어 비교합니다(오래 걸림)");
        }
        return sumCmd;
    }

    /** cksum 출력 "<CRC> <크기> [이름]" → {CRC, 크기}. 모양이 다르면 null. */
    static long[] parseCksum(String out) {
        String[] f = out.trim().split("\\s+");
        if (f.length < 2) return null;
        try { return new long[]{Long.parseLong(f[0]), Long.parseLong(f[1])}; } catch (NumberFormatException e) { return null; }
    }

    /** POSIX 1003.2 cksum 의 CRC(다항식 04C11DB7, 뒤집지 않음, 길이를 뒤에 붙임, 끝에 보수). */
    static long posixCksum(byte[] d) {
        int crc = 0;
        for (byte b : d) crc = crcStep(crc, b & 0xff);
        for (long n = d.length; n != 0; n >>>= 8) crc = crcStep(crc, (int) (n & 0xff));
        return (~crc) & 0xffffffffL;
    }

    private static int crcStep(int crc, int b) {
        crc ^= b << 24;
        for (int i = 0; i < 8; i++) crc = (crc & 0x80000000) != 0 ? (crc << 1) ^ 0x04C11DB7 : crc << 1;
        return crc;
    }

    private boolean sameOnCar(String path, byte[] data, long crc) throws IOException {
        long[] c = parseCksum(text(sh(sumCmd + q(path) + " 2>/dev/null; true")));
        return c != null && c[0] == crc && c[1] == data.length;
    }

    /** 큰 파일: 차의 것과 체크섬·크기가 같으면 건너뛰고, 다르면 임시 이름으로 올려 차에서 체크섬을 확인한 뒤 제자리로. */
    private void putBig(String path, byte[] data, String mode) throws IOException {
        long crc = posixCksum(data);
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (sameOnCar(path, data, crc)) {
            sh("chmod " + mode + " " + q(path));
            say("  그대로: " + name + " (차에 같은 파일이 있음)");
            return;
        }
        say(String.format("  올리는 중: %s (%.1f MB)…", name, data.length / 1048576.0));
        String tmp = path + ".tmp";
        HuShell.Result w = hu.exec(omapCmd("cat > " + q(tmp)), data, null, 0, 600000);
        if (!w.ok()) throw new IOException(path + " 쓰기 실패: " + text(w));
        if (!sameOnCar(tmp, data, crc)) {
            sh("rm -f " + q(tmp));
            throw new IOException("올린 파일의 체크섬이 다릅니다: " + path);
        }
        if (!okSh("chmod " + mode + " " + q(tmp) + " && mv " + q(tmp) + " " + q(path)))
            throw new IOException(path + " 자리 옮기기 실패");
    }

    // ---- 12/31: iDrive 화면 테마는 고른 것만 설치한다(사용자: "내가 골라서 선택하는 걸로"). 테마 하나 = themes/<키>.mth(바탕·상태 줄)와
    // themes/<키>.icons.mth(아이콘, gauge-v0.9.18~) — 파일을 나눈 것은 업데이트 때 바뀐 파일만 올라가게 하려는 것. 합쳐 약 4 MB.
    static String themeKey(String rel) {
        if (!rel.startsWith("themes/") || !rel.endsWith(".mth") || rel.indexOf('/', 7) >= 0) return null;
        String name = rel.substring(7, rel.length() - 4);
        int dot = name.indexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }

    /** 고르지 않은 테마 파일을 뺀 앱. themes == null 이면 전부(그대로). 빠진 테마는 pruneStale 이 차에서도 지운다. */
    static GaugePayload.App withThemes(GaugePayload.App a, java.util.Set<String> themes) {
        if (themes == null) return a;
        java.util.Map<String, byte[]> m = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, byte[]> f : a.files.entrySet()) {
            String k = themeKey(f.getKey());
            if (k == null || themes.contains(k)) m.put(f.getKey(), f.getValue());
        }
        return m.size() == a.files.size() ? a : new GaugePayload.App(a.name, m);
    }

    public void detectNode() throws IOException { detectEvoNode(true, true); }

    public void checkUnit() throws IOException {
        detectNode();
        String chk = "test -d " + ROOT + " && test ! -L " + ROOT + " && test -w " + ROOT
                + " && test ! -L " + PLUGINS + " && { test ! -e " + PLUGINS + " || { test -d " + PLUGINS + " && test -w " + PLUGINS + "; }; } && echo OKWRITE";
        if (!text(sh(chk)).contains("OKWRITE"))
            throw new IOException("쓰기 가능한 ID5/Plugins 폴더가 없습니다 — 이 노드/펌웨어에서는 설치할 수 없습니다(심링크이거나 읽기전용).");
        say("ID5/Plugins 쓰기 가능 확인");
    }

    private String appDir(String app) { return PLUGINS + "/" + app; }

    private static boolean isExec(String rel) {
        return rel.endsWith(".so") || rel.endsWith("-qnx") || rel.contains("collector");
    }

    /** 앱 폴더에서 새 패키지에 없는 파일을 지운다. 사용자가 차에서 바꾼 것(gateway-ip.txt, *.prefs, *.signals)과 설치 표시는 둔다.
     *  우리가 설치한 폴더(설치 표시가 있는 폴더)만 손댄다. */
    private void pruneStale(GaugePayload.App a) throws IOException {
        String dir = appDir(a.name);
        if (!okSh("test -f " + q(dir + "/" + MARKER))) return;
        String list = text(sh("cd " + q(dir) + " && find . -type f 2>/dev/null"));
        int n = 0; long kb = 0;
        for (String ln : list.split("\n")) {
            String rel = ln.trim();
            if (!rel.startsWith("./")) continue;
            rel = rel.substring(2);
            if (rel.isEmpty() || rel.contains("..") || a.files.containsKey(rel) || keep(rel)) continue;
            String path = dir + "/" + rel;
            if (okSh("rm -f " + q(path))) { n++; say("  옛 파일 지움: " + a.name + "/" + rel); }
        }
        if (n > 0) say("  " + a.name + ": 이전 버전에만 있던 파일 " + n + "개 정리");
    }

    /** 12/31 (사용자: "예전 버전 따로 실행했던 게이지들은 안 합쳐지네"): MINI APPS(한 앱에 게이지 넷을 합친 판)를 설치할 때,
     *  예전 판이 따로 설치했던 네 앱 폴더를 지운다 — 내 MINI 메뉴에 옛 항목이 남지 않게. 우리가 설치한 폴더(설치 표시)만,
     *  그리고 이번에 설치하는 앱이 아닌 것만. 원작 영문판(앱이 따로인 판)을 설치할 때는 아무것도 안 지운다. */
    static final String MERGED = "MINIApps";
    static final String[] MERGED_OLD = {"BoostDeck", "ShiftDeck", "LaunchDeck", "EngineCodes"};
    private void removeMergedApps(List<GaugePayload.App> targets) throws IOException {
        java.util.Set<String> names = new java.util.HashSet<>();
        for (GaugePayload.App a : targets) names.add(a.name);
        if (!names.contains(MERGED)) return;
        int n = 0;
        for (String old : MERGED_OLD) {
            if (names.contains(old)) continue;
            String dir = appDir(old);
            if (!okSh("test -f " + q(dir + "/" + MARKER))) continue;
            if (okSh("rm -rf " + q(dir))) { n++; say("  예전에 따로 설치된 게이지 지움: " + old + " (MINI APPS 에 들어 있음)"); }
            else say("  예전 게이지를 지우지 못함: " + old);
        }
        if (n > 0) say("  예전 게이지 앱 " + n + "개 정리 — 'HMI 리셋' 뒤 내 MINI 메뉴에서 사라집니다.");
    }

    private static boolean keep(String rel) {
        String name = rel.substring(rel.lastIndexOf('/') + 1);
        return name.equals(MARKER) || name.equals("gateway-ip.txt") || name.endsWith(".prefs") || name.endsWith(".signals");
    }

    /** 폴더가 있는 파일시스템의 남은 공간(KB). 모르면 -1. */
    private long freeKb(String path) {
        try {
            String df = text(sh("df -k " + q(path) + " 2>/dev/null | tail -n 1"));
            String[] c = df.trim().split("\\s+");
            if (c.length >= 4) return Long.parseLong(c[3]);
        } catch (Exception ignored) {}
        return -1;
    }

    /** payload 안의 앱 전부(또는 only 에 든 이름만) 설치. */
    public boolean install(GaugePayload p, List<String> only) throws IOException { return install(p, only, null); }

    /** themes: 설치할 iDrive 화면 테마의 키(gp, tailored, spring …). null = 패키지에 든 것 전부. */
    public boolean install(GaugePayload p, List<String> only, java.util.Set<String> themes) throws IOException {
        checkUnit();
        List<GaugePayload.App> targets = new ArrayList<>();
        for (GaugePayload.App a : p.apps) if (only == null || only.contains(a.name)) {
            GaugePayload.App t = withThemes(a, themes);
            java.util.Set<String> hadK = new java.util.TreeSet<>(), keptK = new java.util.TreeSet<>();
            for (String rel : a.files.keySet()) if (themeKey(rel) != null) hadK.add(themeKey(rel));
            for (String rel : t.files.keySet()) if (themeKey(rel) != null) keptK.add(themeKey(rel));
            int had = hadK.size(), kept = keptK.size();
            if (had > 0 && themes != null)
                say("iDrive 화면 테마: " + had + "개 중 " + kept + "개 설치" + (kept < had ? " (고르지 않은 테마는 올리지 않고, 차에 있으면 지웁니다)" : ""));
            targets.add(t);
        }
        if (targets.isEmpty()) throw new IOException("설치할 앱이 없습니다.");

        long need = 0; for (GaugePayload.App a : targets) need += a.bytes();
        say(String.format("설치 대상 %d개 앱, 약 %,d 바이트", targets.size(), need));
        // 옛 파일 먼저 정리(이전 버전에만 있던 그림 묶음 등) → 그다음 남은 공간 확인
        for (GaugePayload.App a : targets) pruneStale(a);
        removeMergedApps(targets);
        long freeKb = freeKb(ROOT);
        long needKb = need / 1024 + 1024;   // 덮어쓰는 동안 잠깐 두 벌 + 여유 1 MB
        if (freeKb >= 0) {
            say("  남은 공간: " + (freeKb / 1024) + " MB");
            if (freeKb < needKb)
                throw new IOException("헤드유닛 저장 공간이 부족합니다(남은 " + freeKb + " KB, 필요 약 " + needKb + " KB). "
                        + "쓰지 않는 게이지를 '제거'한 뒤 다시 설치해 주세요.");
        }

        for (GaugePayload.App a : targets) {
            say("· " + a.name + " 설치 중…");
            String dir = appDir(a.name);
            // 앱 폴더 안 하위 폴더까지 만들기 위해 각 파일의 부모를 만든다
            if (!okSh("mkdir -p " + q(dir)))
                throw new IOException(a.name + ": 폴더 생성 실패 " + dir);
            // 12/31: 작은 파일을 먼저(그 안의 테마 도구가 큰 파일의 체크섬을 계산해 줄 수 있게), 큰 파일은 그 뒤에. 각각 패키지 순서대로.
            java.util.List<java.util.Map.Entry<String, byte[]>> order = new java.util.ArrayList<>();
            for (java.util.Map.Entry<String, byte[]> f : a.files.entrySet()) if (f.getValue().length < BIG_FILE) order.add(f);
            int small = order.size();
            for (java.util.Map.Entry<String, byte[]> f : a.files.entrySet()) if (f.getValue().length >= BIG_FILE) order.add(f);
            int done = 0;
            for (java.util.Map.Entry<String, byte[]> f : order) {
                if (done++ == small && a.files.containsKey(SUM_TOOL)) sumTool = dir + "/" + SUM_TOOL;
                String rel = f.getKey();
                byte[] data = f.getValue();
                String path = dir + "/" + rel;
                int slash = rel.lastIndexOf('/');
                if (slash >= 0) {
                    if (!okSh("mkdir -p " + q(dir + "/" + rel.substring(0, slash))))
                        throw new IOException(a.name + ": 하위 폴더 생성 실패 " + rel);
                }
                put(path, data, isExec(rel) ? "755" : "644");
            }
            // 설치 표시(제거 때 우리 설치분만 지우도록)
            put(dir + "/" + MARKER, (p.variant + " " + nowTag() + "\n").getBytes(StandardCharsets.UTF_8));
            say("  " + a.name + " · 파일 " + a.files.size() + "개 설치·내용 검증 완료");
        }
        // MINI 기본 설정(bar·km/h·°C, MINI 게이지 배치 등): 차에 이미 설정 파일이 있으면 그대로 둔다
        for (java.util.Map.Entry<String, byte[]> d : p.defaults.entrySet()) {
            String path = ROOT + "/" + d.getKey();
            if (okSh("test -e " + q(path))) { say("  기본 설정 유지(이미 있음): " + d.getKey()); continue; }
            put(path, d.getValue());
            say("  기본 설정 씀: " + d.getKey());
        }
        for (GaugePayload.App a : targets)
            if (a.name.equals("MINIAmbient"))
                say("  엠비언트 조명: 토글 칸별 색 고르기·저장까지 — 차 조명에 실제로 쓰는 기능은 BDC 컬러 표 확인 뒤 추가됩니다.");
        say("설치 완료. 이제 'HMI 리셋'을 누르세요(화면이 잠깐 꺼졌다 켜지며 메뉴에 앱이 생깁니다).");
        say("크레딧: ID6 Apps (inotbarnacle/ID6_apps_prerelease), MIT"
                + (p.variant.equals("KO") ? " · MINI GP 한글판(화면 XML·이미지 변경)" : ""));
        return true;
    }

    /** HMI 앱 리셋으로 플러그인을 로드시킨다(재부팅/셧다운 아님). */
    public boolean restartHmi() throws IOException {
        detectNode();
        say("HMI 를 리셋합니다(앱 리셋 — 차량 전원은 그대로)…");
        return appReset("  appreset 전송: %s", "  연결이 끊겼습니다 — HMI 리셋 중입니다.",
                "  자동 리셋에 실패했습니다. iDrive 볼륨 노브를 길게 눌러 수동으로 리셋하세요.", 15000, true);
    }

    /** 우리 설치 표시가 있는 앱만 제거. only=null 이면 표시된 전부. */
    public boolean uninstall(List<String> only) throws IOException {
        checkUnit();
        HuShell.Result ls = sh("ls " + PLUGINS + " 2>/dev/null");
        if (!ls.ok()) { say("설치된 플러그인이 없습니다."); return true; }
        int removed = 0;
        for (String app : text(ls).split("\\s+")) {
            app = app.trim();
            if (app.isEmpty()) continue;
            if (only != null && !only.contains(app)) continue;
            if (!okSh("test -f " + q(appDir(app) + "/" + MARKER))) continue;  // 우리 설치분만
            if (okSh("rm -rf " + q(appDir(app)))) { say("제거: " + app); removed++; }
            else say("제거 실패: " + app);
        }
        say(removed == 0 ? "이 앱으로 설치한 게이지가 없어 아무것도 지우지 않았습니다." : removed + "개 제거. 'HMI 리셋'을 누르면 메뉴에서 사라집니다.");
        return true;
    }

    /**
     * 게이지 진단: 설치된 컬렉터를 --trace 로 잠깐(각 ~7초) 돌려 미니 DME 가 각 PID 에
     * 무엇으로 응답하는지(값 / NRC / 통신실패)를 수집해 원문 로그로 돌려준다.
     * EngineCodes(정상 동작)를 대조군으로 함께 돌려 (A) 통신 자체 불가 vs
     * (B) 340i 신호맵 불일치 를 가른다. 차량 전원/엔진은 켜 둔 상태에서 실행할 것.
     * 설치/제거 아님 — 읽기전용. HMI 가 돌리는 컬렉터와 잠깐 공존하므로 짧게만 돈다.
     */
    public String diagnose() throws IOException {
        detectNode();
        say("게이지 진단 v11 — 약 2분. 시동 켜고, 처음엔 게이지 화면을 '닫아' 두세요. 중간에 '지금 여세요' 가 나오면 게이지(부스트) 화면을 여세요.");
        // 12/20 실차(안드오토 깔린 차, gauge-v21): 게이지 화면 숫자 없음. v9 는 omap 에 env 가 없어 실행조차 안 됐음(판정도 'RAW 0 줄' 글자를 잘못 셈).
        // v10: (1) 깔린 컬렉터가 v21(안드오토 고정 해제)인지, (2) 게이지와 같은 인자로 셸에서 20초,
        // (3) 컬렉터 자리에 잠깐 기록용 껍데기를 두고 게이지가 '실제로' 띄운 컬렉터의 환경·출력(--trace)을 받은 뒤 원래대로.
        String LD = "/lib:/usr/lib:/boot/lib:/opt/sys/lib:/opt/hmi/lib";
        String B = "/var/opt/hmi/data/ID5/Plugins/BoostDeck/boostdeck-collector-qnx";
        String pre =
            "B=" + B + "; [ -f $B.real ] && mv -f $B.real $B; "   // 지난번에 중간에 끊겼으면 원래대로
          + "echo \"### gauge-diag v11 node=`uname -n 2>/dev/null` `date 2>/dev/null`\"; "
          + "echo '### 깔린 파일'; ls -l $B /var/opt/hmi/data/ID5/Plugins/BoostDeck/libBoostDeck.so 2>&1; "
          + "if command -v grep >/dev/null 2>&1; then echo \"안드오토 확인 경로 남음(0 이어야 v21): `grep -c NbtAad $B 2>&1`\"; "
          +   "echo \"되돌리기 스위치 글자(1 이어야 v21): `grep -c MINIDeck.aahsfz $B 2>&1`\"; fi; "
          + "for f in /opt/aa/nbt-aad /var/opt/hmi/data/ID5/Plugins/NbtAad/NbtAad.manifest /var/opt/hmi/data/ID5/MINIDeck.aahsfz /var/opt/hmi/data/ID5/MINIDeck.engine; do [ -e $f ] && echo \"있음: $f\" || echo \"없음: $f\"; done; "
          + "echo '### 돌고 있는 게이지 컬렉터'; pidin -f an 2>/dev/null | grep -E 'boostdeck-collector|shift-deck' | while read pid name; do echo \"@pid $pid $name\"; pidin -p $pid arg 2>/dev/null; done";
        String i1 = text(omap(pre, 60000));
        StringBuilder out = new StringBuilder(i1);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("--signals\\s+(\\d+)").matcher(i1);
        String mask = m.find() ? m.group(1) : "11919";
        java.util.List<String> pids = new java.util.ArrayList<>();
        java.util.regex.Matcher pm = java.util.regex.Pattern.compile("@pid (\\d+) \\S*(boostdeck-collector|shift-deck)").matcher(i1);
        while (pm.find()) pids.add(pm.group(1));
        String args = "--host auto --session --signals " + mask + " --transport most --trace";

        // (2) 셸에서 같은 인자로 20초 (게이지 화면 닫힌 상태)
        say("  ① 게이지와 같은 인자로 셸에서 20초 돌립니다(게이지 화면은 닫아 두세요)…");
        String shellRun =
            "B=" + B + "; for p in " + String.join(" ", pids) + "; do kill $p 2>/dev/null; done; sleep 1; "
          + "echo; echo '### ① 셸에서 같은 인자 20초 :: '$B' " + args + "'; "
          + "( LD_LIBRARY_PATH=" + LD + "; export LD_LIBRARY_PATH; $B " + args + " > /tmp/gd.$$ 2>&1 & p=$!; sleep 20; kill $p 2>/dev/null; sleep 1; kill -9 $p 2>/dev/null; "
          +   "n=`wc -l < /tmp/gd.$$ 2>/dev/null`; echo \"(출력 $n 줄)\"; cat /tmp/gd.$$ 2>/dev/null; rm -f /tmp/gd.$$ )";
        String r1 = text(omap(shellRun, 90000));
        out.append(r1);

        // (3) 기록용 껍데기: 게이지가 띄우는 그 자리에서 환경과 --trace 출력을 /tmp 로. 끝나면 반드시 원래대로.
        say("  ② 지금 iDrive 게이지(부스트) 화면을 여세요 — 45초 동안 게이지가 띄우는 컬렉터의 출력을 받습니다.");
        String wrap =
            "#!/bin/sh\n"
          + "{ echo \"=== 게이지가 띄움 `date 2>/dev/null` 인자: $*\"; echo '--- 환경'; export; echo '--- 출력'; } >> /tmp/bd-plugin.log 2>&1\n"
          + "exec " + B + ".real \"$@\" --trace 2>> /tmp/bd-plugin.log\n";
        putAtomic(wrap.getBytes(java.nio.charset.StandardCharsets.UTF_8), "/tmp/bd-wrap.sh", "0755", 60000);
        String capture =
            "B=" + B + "; rm -f /tmp/bd-plugin.log; "
          + "pidin -f an 2>/dev/null | grep boostdeck-collector | while read pid name; do kill $pid 2>/dev/null; done; "
          + "mv -f $B $B.real && cp /tmp/bd-wrap.sh $B && chmod 755 $B && echo '(껍데기 둠)'; "
          + "sleep 45; "
          + "pidin -f an 2>/dev/null | grep -E 'boostdeck-collector' | while read pid name; do kill $pid 2>/dev/null; done; sleep 1; "
          + "mv -f $B.real $B && echo '(원래 컬렉터로 되돌림)'; ls -l $B; "
          + "echo; echo '### ② 게이지가 실제로 띄운 컬렉터 (환경·출력)'; "
          + "if [ -f /tmp/bd-plugin.log ]; then n=`wc -l < /tmp/bd-plugin.log`; echo \"(기록 $n 줄)\"; cat /tmp/bd-plugin.log; else echo '(기록 없음 — 45초 안에 게이지가 컬렉터를 안 띄웠거나 껍데기를 못 띄움)'; fi; "
          + "rm -f /tmp/bd-wrap.sh; "
          + "echo; echo '### ③ 게이지 플러그인이 받는 쪽 상태 (gauge-v23 부터, /tmp/boostdeck-status.txt)'; "
          + "if [ -f /tmp/boostdeck-status.txt ]; then cat /tmp/boostdeck-status.txt; else echo '(상태 파일 없음 — gauge-v23 이 아니거나 게이지 화면을 안 열었음)'; fi; "
          + "echo; echo '### done'";
        String r2;
        try {
            r2 = text(omap(capture, 150000));
        } finally {
            sh("B=" + B + "; [ -f $B.real ] && mv -f $B.real $B; true");   // 무슨 일이 있어도 원래대로
        }
        out.append(r2);

        int raw1 = count(r1, "RAW mono_ms="), raw2 = count(r2, "RAW mono_ms=");
        boolean launched = r2.contains("=== 게이지가 띄움");
        boolean most2 = r2.contains("transport: MOST") || r2.contains("[dsi] connected");
        String verdict = !launched ? "게이지가 컬렉터를 안 띄움(또는 껍데기 실행 안 됨) — 화면을 열었는지 확인"
                : raw2 > 0 ? "게이지가 띄운 컬렉터도 값을 받음(RAW " + raw2 + ") → 플러그인이 값을 받거나 그리는 쪽 문제"
                : raw1 > 0 ? "셸에선 값(RAW " + raw1 + ")이 오는데 게이지가 띄우면 안 옴" + (most2 ? "(MOST 는 붙음)" : "(MOST 도 못 붙음)") + " → 띄우는 환경 차이"
                : "셸에서도 값 없음 → 이 인자/차에서 MOST 가 안 됨";
        java.util.regex.Matcher sm = java.util.regex.Pattern.compile("packets=(\\d+) accepted=(\\d+) parse_fail=(\\d+) demo=(\\d+) future=(\\d+) older=(\\d+)").matcher(r2);
        if (sm.find()) {
            long pk = Long.parseLong(sm.group(1)), ok = Long.parseLong(sm.group(2));
            verdict += pk == 0 ? " / 플러그인이 패킷을 하나도 못 받음(UDP 길)"
                    : ok > 0 ? " / 플러그인은 값을 받아들임(" + ok + ") → 화면에 그리는 쪽"
                    : " / 패킷은 오는데 전부 거절(해석 " + sm.group(3) + ", 시각 " + sm.group(5) + ", 순서 " + sm.group(6) + ")";
        }
        out.append("\n→ ").append(verdict).append('\n');
        say("결과: " + verdict + " — 로그를 올려 주세요.");
        return out.toString();
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) n++;
        return n;
    }

    /** 미니 엔진 3종(12/19 사용자: "B48 / B46 / 3기통 3개 트림에 맞춰"): 코드, 이름, 변속 알림 칸(6000 + 100×칸). */
    public static final String[][] ENGINES = {
            {"b38", "3기통 B38 1.5 (부스트 막대 1.5 bar · 변속 알림 6,200)", "2"},
            {"b46", "4기통 B46 2.0 (부스트 막대 1.7 bar · 변속 알림 6,300)", "3"},
            {"b48", "4기통 B48 2.0 (부스트 막대 2.1 bar · 변속 알림 6,500)", "5"},
    };

    /**
     * 엔진에 맞춘 게이지: /var/opt/hmi/data/ID5/MINIDeck.engine(부스트 막대 끝값·RPM 7,000 — 한글 BoostDeck 이 시작할 때 읽음)
     * + ShiftDeck.v2.prefs(변속 알림 RPM, km/h). 'HMI 리셋' 뒤에 반영. 값을 읽는 방법(DID·OBD)은 세 엔진 모두 같다.
     */
    public void setEngine(String code) throws IOException {
        String[] e = null;
        for (String[] x : ENGINES) if (x[0].equals(code)) e = x;
        if (e == null) throw new IOException("모르는 엔진: " + code);
        detectNode();
        String id5 = "/var/opt/hmi/data/ID5";
        // hu-omap 에는 printf 가 없다 → cat 으로 바이트 그대로 쓰고 다시 읽어 확인(putAtomic)
        putAtomic((e[0] + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII), id5 + "/MINIDeck.engine", "0644", 60000);
        putAtomic(new byte[]{'G', 1, (byte) Integer.parseInt(e[2]), 1}, id5 + "/ShiftDeck.v2.prefs", "0644", 60000);
        say("엔진: " + e[1] + " — 'HMI 리셋'을 누르면 게이지에 반영됩니다.");
    }

    /** 지금 설정된 엔진 코드(없으면 ""). */
    public String engine() throws IOException {
        detectNode();
        String t = text(sh("cat /var/opt/hmi/data/ID5/MINIDeck.engine 2>/dev/null; true")).trim();
        for (String[] x : ENGINES) if (t.startsWith(x[0])) return x[0];
        return "";
    }

    // ---- 12/30: iDrive 화면 테마 파일(읽기만) — MINI 테마에서 색·그림이 어디 있는지 보려고
    private static final String THEME_RO = "/fs/sda0/opt/hmi/ID5/data/ro";
    private static final String THEME_LST = "/dev/shmem/.mini-theme.lst", THEME_TAR = "/dev/shmem/mini-theme.tar";

    /** 테마 폴더 목록(이름·크기)과 헤드유닛에 있는 묶음 도구. 읽기만. */
    public String themeListing() throws IOException {
        detectNode();
        return "ro=" + THEME_RO + "\n" + text(sh("echo '== tools'; for t in pax tar cpio gzip dd find du; do printf '%s: ' $t; which $t 2>&1; done;"
                + " echo '== top'; ls -l " + THEME_RO + " 2>&1; echo '== size (KB)'; du -sk " + THEME_RO + "/* 2>&1;"
                + " echo '== all files'; ls -lR " + THEME_RO + " 2>&1"));
    }

    /**
     * 테마의 작은 파일들(화면 구성 .pbx, 셰이더 .shd, 등록표, 100 kB 미만 그림)을 한 묶음으로. 플러그인 폴더는 뺌.
     * 헤드유닛 RAM 에 최대 32 MB 까지만 만들고 받은 뒤 지움. 묶음 도구(pax/cpio)가 없으면 null — 목록만으로 다음을 정함.
     */
    public byte[] themeFiles() throws IOException {
        detectNode();
        String find = "cd " + THEME_RO + " && find . -type f \\( -name '*.pbx' -o -name '*.shd' -o -name '*.pbvar' -o -name '*.ptr'"
                + " -o -name '*.xml' -o -name '*.txt' -o -name '*.json' -o -name '*.png' -size -200 \\)"
                + " ! -path './Plugins/*' ! -path './hmiplugins/*' > " + THEME_LST + " 2>/dev/null; wc -l < " + THEME_LST;
        say("· 테마 파일 고르는 중… (" + text(sh(find)).trim() + "개)");
        sh("cd " + THEME_RO + " && { pax -w < " + THEME_LST + " 2>/dev/null || cpio -o < " + THEME_LST + " 2>/dev/null; }"
                + " | dd bs=1024k count=32 of=" + THEME_TAR + " 2>/dev/null; true");
        byte[] out = fetchOmapSnapshot(THEME_TAR, "테마 파일 묶음");
        sh("rm -f " + THEME_LST + " " + THEME_TAR + " /dev/shmem/.mini-theme.tar.snap; true");
        return out != null && out.length > 2048 ? out : null;
    }

    private static final String THEME_BG = "/dev/shmem/mini-theme-bg.bin", THEME_MARK = "@@MINITHEME@@";

    /**
     * 12/30: 테마 바탕 원본을 zip 으로 — 목록(12/30 실차)에서 찾은 자리: MINI ID6 의 바탕은 그림 파일이다
     * (mini/id6l/widgetasset/deliveries/Background/id6light_background/bitmaps: backgroundglobal = 라운지, backgroundgokart = 스포츠).
     * 그 폴더 전부 + 바탕을 고르는 스크립트(script/*.lua) + 자원 찾는 순서(res_hierarchy.config) + 색상 세계 미리보기. 약 4 MB, 읽기만.
     * 이 헤드유닛에는 pax/cpio/printf/head 가 없어 묶음을 ls·cat·echo 만으로 만든다: 파일마다 표식 줄, ls -l 줄(크기), 내용.
     * 못 받으면 null.
     */
    public byte[] themeBackground() throws IOException {
        String d = "mini/id6l/widgetasset/deliveries", pv = "mini/id6l/assetDB/2D/08_Content_Previews/Farbwelten";
        // 12/30 (사용자: "바꿀 수 있는 것을 다 보여줘"): 바탕만이 아니라 꾸밈 묶음 23개 전부(상태 줄·커서·패널·컨트롤러·막대 등, 약 6.5 MB)
        return themeBundle(d + "/*/* " + d + "/*/*/* " + d + "/*/*/*/* " + d + "/*/*/*/*/*"
                + " mini/id6l/script/*.lua mini/id5/script/*.lua mini/id6l/res_hierarchy.config mini/id5/res_hierarchy.config "
                + pv + "/*/* mini/font/* version.txt", "테마 꾸밈 묶음");
    }

    /** 12/30: 메인 메뉴·내 차량 아이콘(약 5 MB). 읽기만. */
    public byte[] themeIcons() throws IOException {
        String m = "mini/id6l/assetDB/Main", v = "mini/id6l/assetDB/MyVehicle";
        return themeBundle(m + "/* " + m + "/*/* " + m + "/*/*/* " + m + "/*/*/*/* " + v + "/* " + v + "/*/* " + v + "/*/*/* " + v + "/*/*/*/*", "테마 아이콘 묶음");
    }

    /**
     * 12/31: 색 표로 보이는 파일들(약 3 MB). 읽기만.
     * 커서·패널 색은 꾸밈 묶음(그림·셰이더·화면 구성) 안에서 못 찾았다. 12/30 목록에 색 등록표가 따로 있다:
     * mini/id6l/widget/colorregistry.pbc(17,940 B)·CID_colorregistry.pbc, 상수표 constregistry.pbconst, 변형표 variantregistry*.pbvar.
     * MINI 것 전부(id6l·id5·공통)와, 맞춰 볼 공통(common)·BMW 것(원작 ID6 Apps 가 BMW 에서 바꾸는 색과 비교).
     */
    public byte[] themeColours() throws IOException {
        String a = "mini/id6l/widget", b = "mini/id5/widget", c = "bmw/id6l/widget";
        return themeBundle(a + "/* " + a + "/*/* " + a + "/*/*/* mini/widget/* mini/widget/*/* " + b + "/* " + b + "/*/* "
                + "common/widget/*.pbc common/widget/*.pbconst common/widget/*.pbvar " + c + "/* " + c + "/*/* bmw/widget/*.pbvar"
                + " bmwm/id6l/widget/*.pbc bmwm/id6l/widget/*.pbconst version.txt", "테마 색 표 묶음");
    }

    /**
     * 12/31 17:30: 메인 화면의 가운데 틀 뒤 둥근 원과 미디어 위젯의 앨범아트(약 7 MB). 읽기만.
     * 실차 사진(테마 0.9.20): 틀 그림 넷을 바꿔도 뒤에 같은 크기의 회색 원이 남고, 앨범아트는 둥글게 잘려 틀 오른쪽 위에 겹친다.
     * 12/31 목록에서 찾은 자리(꾸밈 묶음 deliveries 밖이라 지금까지 안 받았음): mainmenu_lens_background(mainmenumask_overlay.png),
     * mainmenupreviewbg / fg / mask(main_menu_mask_background_gokart.png, mask_mainmenu_lupe_gokart.png, main_menu_mask_alpha.png),
     * layer_mask_*, cover*, 앨범아트가 없을 때의 자리 그림(assetDB/Entertainment/DefaultCover).
     * 1/1: 메인 메뉴 카드의 그림과 메뉴 아이콘(assetDB/2D/Baukasten/MainMenu, assetDB/2D/Icons)도 같이.
     */
    public byte[] themeMainMenu() throws IOException {
        String w = "mini/id6l/widgetasset", e = "mini/id6l/assetDB/Entertainment";
        StringBuilder l = new StringBuilder();
        for (String n : new String[]{"mainmenu_lens_background", "mainmenupreviewbg", "mainmenupreviewfg", "mainmenupreviewmask",
                "mainmenu_functionbar_cursor", "layer_mask_startmenu", "layer_mask_panel", "layer_mask_panel_cut", "layer_replacement", "lens",
                "cover", "coverArtBackground", "coverArtForeground", "cover_default", "cover_vertical_default", "coverflow", "MediaTextflat",
                "padIconBackplate", "calendarPadBg", "background", "panel", "iconandtitle", "homebutton"})
            l.append(w).append('/').append(n).append("/* ").append(w).append('/').append(n).append("/*/* ").append(w).append('/').append(n).append("/*/*/* ");
        // 1/1 (사용자: "메인 카드들 아이콘 정도는 수정하면 좋겠다 — 받아올 수 있게"): 메인 메뉴 카드의 그림(지구본 · CarPlay 타일 · MINI Connected ·
        // 카드 안의 32×32 아이콘)과 메뉴 아이콘(카드 위의 작은 아이콘 · 모두 보기 · 왼쪽 메뉴 바). 12/31 목록: 166장, 약 1 MB. 읽기만.
        String k = "mini/id6l/assetDB/2D/Baukasten/MainMenu", ic = "mini/id6l/assetDB/2D/Icons";
        l.append(k).append("/* ").append(k).append("/*/* ").append(k).append("/*/*/* ").append(k).append("/*/*/*/* ")
         .append(ic).append("/*/* ").append(ic).append("/*/*/* ").append(ic).append("/*/*/*/* ");
        l.append(e).append("/DefaultCover/* ").append(e).append("/DefaultCover/*/* ").append(e).append("/Common_EntMedia/* ")
         .append("mini/id5/widgetasset/mainmenu/* mini/id5/widgetasset/mainmenu/*/* mini/id5/widgetasset/mainmenu/*/*/* version.txt");
        return themeBundle(l.toString(), "메인 화면 원 · 앨범아트 묶음");
    }

    private byte[] themeBundle(String list, String label) throws IOException {
        detectNode();
        sh("cd " + THEME_RO + " && for f in " + list + "; do [ -f \"$f\" ] || continue; echo '" + THEME_MARK + "'; ls -l \"$f\"; cat \"$f\"; echo; done"
                + " > " + THEME_BG + " 2>/dev/null; true");
        byte[] raw = fetchOmapSnapshot(THEME_BG, label);
        sh("rm -f " + THEME_BG + " /dev/shmem/.mini-theme-bg.bin.snap; true");
        return raw == null ? null : themeBundleToZip(raw);
    }

    /** themeBackground 의 묶음 → zip. 형식이 어긋나면 거기까지 읽은 파일만(하나도 없으면 null). */
    static byte[] themeBundleToZip(byte[] raw) throws IOException {
        byte[] mark = (THEME_MARK + "\n").getBytes("ISO-8859-1");
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        int n = 0, pos = 0;
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(bo)) {
            java.util.Set<String> seen = new java.util.HashSet<>();
            while (pos + mark.length < raw.length) {
                boolean at = true;
                for (int i = 0; i < mark.length; i++) if (raw[pos + i] != mark[i]) { at = false; break; }
                if (!at) break;
                int eol = pos + mark.length;
                while (eol < raw.length && raw[eol] != '\n') eol++;
                if (eol >= raw.length) break;
                String[] f = new String(raw, pos + mark.length, eol - pos - mark.length, "ISO-8859-1").trim().split("\\s+");
                long size;
                try { size = Long.parseLong(f[4]); } catch (RuntimeException e) { break; }
                String name = f[f.length - 1];
                int from = eol + 1;
                if (size < 0 || from + size > raw.length) break;
                if (seen.add(name)) {
                    z.putNextEntry(new java.util.zip.ZipEntry(name));
                    z.write(raw, from, (int) size);
                    z.closeEntry();
                    n++;
                }
                pos = from + (int) size + 1;               // the newline echo wrote after the content
            }
            if (n == 0) z.putNextEntry(new java.util.zip.ZipEntry("empty"));
        }
        return n == 0 ? null : bo.toByteArray();
    }

    /**
     * 12/30 (사용자: "기록 받기 해줘"): MINI APPS 풀스크린 시험판(gauge-v0.9.x)이 헤드유닛 RAM 에 남기는 기록 세 개를 한 글로.
     * 읽기만 함. gauge-v0.9.5 부터 기록은 헤드유닛을 껐다 켜도 남는다(파일마다 프로그램이 120 kB 안쪽으로 유지).
     */
    public String fullscreenLogs() throws IOException {
        detectNode();
        String dir = PLUGINS + "/MINIApps";
        // 12/30: 첫 실차(hu-omap)에는 head 가 없어 '화면 층' 줄이 실패했다 → 헤드유닛에 꼭 있는 것만 쓴다(ls, cat, echo, pidin).
        // gauge-v0.9.5 부터 기록은 재부팅해도 남는 곳(ROOT/MINIApps.*.log)에 있다. 예전 자리(/dev/shmem)도 같이 본다.
        StringBuilder c = new StringBuilder("echo \"### mini-apps fullscreen logs v2 node=`uname -n 2>/dev/null` `date 2>/dev/null`\"; ");
        c.append("echo; echo '### 설치된 파일'; ls -l ").append(dir).append(" 2>&1; ");
        c.append("echo; echo '### 돌고 있는 프로그램'; pidin ar 2>/dev/null | grep -e mini-apps-screen -e mini-most-vehicle -e mini-car-info -e mini-most-collector -e boostdeck-collector -e shift-deck -e engine-codes; ");
        // 12/30 실차: ssh 에서 그냥 부르면 "Could not load library libilmClient.cpp-ne.so.1" → HMI 가 쓰는 라이브러리 경로를 준다.
        String lmc = "LD_LIBRARY_PATH=/opt/hmi/lib:/opt/sys/lib:/lib:/usr/lib:/boot/lib /opt/sys/bin/LayerManagerControl";
        c.append("echo; echo '### 화면 층'; ").append(lmc).append(" get layer 0x80000000 2>&1; ");
        c.append("echo; echo '### 화면'; ").append(lmc).append(" get screen 0 2>&1; ");
        c.append("echo; echo '### 우리 창(1290)'; ").append(lmc).append(" get surface 1290 2>&1; ");
        c.append("echo; echo '### iDrive 창(256)'; ").append(lmc).append(" get surface 256 2>&1; ");
        c.append("echo; echo '### 화면 라이브러리'; ls -l /lib/libscreen.so* /usr/lib/libscreen.so* /opt/hmi/lib/libscreen.so* /opt/sys/lib/libscreen.so* /fs/sda0/lib/libscreen.so* /opt/sys/lib/libilmClient* /opt/hmi/lib/libilmClient* 2>/dev/null; ");
        c.append("echo; echo '### 차 그림 설정'; cat ").append(ROOT).append("/MINIApps.car 2>&1; ");
        c.append("echo; echo '### 기어 파일'; cat /dev/shmem/miniapps-gear 2>&1; ");
        // 12/30: 시동이 걸려 있는데 실시간 값이 하나도 안 나옴 — 실시간 덱이 2초마다 쓰는 상태 파일(보임·수집기 pid·받은 묶음 수)과 화면 크기 설정
        c.append("echo; echo '### 실시간 덱 상태'; cat /tmp/boostdeck-status.txt 2>&1; ls -l /tmp/boostdeck-status.txt 2>&1; ");
        // 12/30: 수집기는 도는데 엔진 값이 0개 — 수집기 자신의 통계(요청·답·거절·무응답 수, 마지막 답)
        c.append("echo; echo '### 실시간 수집기 통계'; cat /tmp/minimost-status.txt 2>&1; ls -l /tmp/minimost-status.txt 2>&1; ");
        c.append("echo; echo '### 화면 크기 설정'; cat ").append(ROOT).append("/MINIApps.fit 2>&1; ");
        c.append("echo; echo '### 게이트웨이 설정'; ls -l ").append(ROOT).append("/Plugins/MINIApps/gateway-ip.txt 2>&1; cat ").append(ROOT).append("/Plugins/MINIApps/gateway-ip.txt 2>&1; ");
        // 12/31 22:38 (실차: 테마 적용이 "이 차의 iDrive 버전에는 맞지 않습니다"): 테마 도구가 어느 파일에서 멈췄는지는 도구의 기록에만 있다
        c.append("echo; echo '### 테마 도구 기록'; cat ").append(ROOT).append("/MINITheme/applied 2>&1; ls -l ").append(ROOT).append("/MINITheme 2>&1; ")
         .append("if [ -f ").append(ROOT).append("/MINITheme/log.txt ]; then tail -n 120 ").append(ROOT).append("/MINITheme/log.txt; else echo '(기록 없음)'; fi; ")
         .append("ls -l ").append(ROOT).append("/Plugins/MINIApps/themes 2>&1; ");
        for (String f : new String[]{ROOT + "/MINIApps.host.log", ROOT + "/MINIApps.screen.log", ROOT + "/MINIApps.vehicle.log",
                ROOT + "/MINIApps.carinfo.log", "/dev/shmem/mini-apps-screen.log", "/dev/shmem/mini-most-vehicle.log", "/dev/shmem/mini-car-info.log"}) {
            c.append("echo; echo '### ").append(f).append("'; if [ -f ").append(f).append(" ]; then ls -l ").append(f)
             .append("; cat ").append(f).append("; else echo '(파일 없음)'; fi; ");
        }
        c.append("true");
        return text(sh(c.toString()));
    }

    /** 설치 상태: 각 앱 존재 여부 + HmiMain3D 가 로드했는지. */
    public String status() throws IOException {
        checkUnit();
        StringBuilder b = new StringBuilder();
        HuShell.Result ls = sh("ls " + PLUGINS + " 2>/dev/null");
        String[] apps = ls.ok() ? text(ls).split("\\s+") : new String[0];
        String maps = text(sh("p=$(pidof HmiMain3D 2>/dev/null); test -n \"$p\" && cat /proc/$p/pmap 2>/dev/null /proc/$p/maps 2>/dev/null; true"));
        boolean any = false;
        for (String app : apps) {
            app = app.trim();
            if (app.isEmpty()) continue;
            boolean so = okSh("test -f " + q(appDir(app) + "/lib" + app + ".so"));
            if (!so) continue;
            any = true;
            boolean ours = okSh("test -f " + q(appDir(app) + "/" + MARKER));
            boolean loaded = maps.contains("lib" + app + ".so") || maps.contains("lib" + app);
            b.append("· ").append(app).append(": 설치됨")
             .append(ours ? "(이 앱)" : "")
             .append(loaded ? " · HMI 로드됨" : " · 로드 안 됨(HMI 리셋 필요/프레임워크 불일치 의심)")
             .append('\n');
        }
        if (!any) b.append("설치된 게이지 앱이 없습니다.\n");
        return b.toString().trim();
    }

    private static String nowTag() {
        return new java.text.SimpleDateFormat("yyyyMMdd-HHmm").format(new java.util.Date());
    }
}
