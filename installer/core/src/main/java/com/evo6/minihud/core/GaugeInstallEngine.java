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
 * 흐름(안내): 연결 확인 → Plugins 쓰기 가능 확인 → 앱별 파일 업로드(cat&gt;) → 크기 검증 → chmod →
 *            설치 표시 파일 → 'HMI 리셋' 눌러 로드. 로드 여부는 상태에서 HmiMain3D /proc 맵으로 확인.
 */
public final class GaugeInstallEngine {

    public interface Log { void line(String s); }

    private static final String ROOT = GaugePayload.ID5_ROOT;       // /var/opt/hmi/data/ID5
    private static final String PLUGINS = GaugePayload.PLUGINS;      // …/Plugins
    private static final String MARKER = ".installed-by-mini-installer";

    /** HMI 앱 리셋 명령 후보(안심주행 패처·HUD 엔진에서 검증). shutdown 아님. */
    private static final String[] APPRESET_CMDS = {
            "on -f hu-jacinto /opt/car/bin/OnOffDSICommander appreset",
            "/opt/car/bin/OnOffDSICommander appreset",
            "/opt/core/bin/OnOffDSICommander appreset",
            "on -f hu-omap /opt/core/bin/OnOffDSICommander appreset"
    };

    private final HuShell hu;
    private final Log log;
    private String on = "";   // "" (hu-omap 직접) 또는 "on -f hu-omap "

    public GaugeInstallEngine(HuShell hu, Log log) {
        this.hu = hu;
        this.log = log == null ? s -> {} : log;
    }

    private void say(String s) { log.line(s); }
    private static String q(String s) { return HuShell.q(s); }

    private static String text(HuShell.Result r) {
        String o = r.out == null ? "" : new String(r.out, StandardCharsets.UTF_8);
        String e = r.err == null ? "" : r.err;
        return (o + (e.isEmpty() ? "" : "\n" + e)).trim();
    }

    /** OMAP 에서 셸 명령 실행(필요하면 on -f 로 진입). stdin 없음. */
    private HuShell.Result sh(String inner) throws IOException {
        String cmd = on.isEmpty() ? inner : "on -f hu-omap /bin/sh -c " + q(inner);
        return hu.exec(cmd + " 2>&1", null, null, 0, 180000);
    }

    private boolean okSh(String inner) throws IOException { return sh(inner).ok(); }

    /** OMAP 에 파일 쓰기(cat &gt;). 분할노드면 on -f 안의 sh 로 리다이렉트가 OMAP 에서 일어나게 한다. */
    private void put(String path, byte[] data) throws IOException {
        String inner = "umask 022; cat > " + q(path);
        String cmd = on.isEmpty() ? inner : "on -f hu-omap /bin/sh -c " + q(inner);
        HuShell.Result r = hu.exec(cmd, data, null, 0, 600000);
        if (!r.ok()) throw new IOException("파일 쓰기 실패: " + path + " (" + text(r) + ")");
    }

    /** ls -l 로 파일 크기 조회(없으면 -1). OMAP 기준. */
    private long size(String path) throws IOException {
        HuShell.Result r = sh("ls -l " + q(path) + " 2>/dev/null");
        if (!r.ok()) return -1;
        for (String tok : text(r).split("\\s+")) if (tok.matches("\\d{2,}")) {
            try { return Long.parseLong(tok); } catch (NumberFormatException ignored) {}
        }
        return -1;
    }

    /** QNX·노드 확인 → on 접두사 결정. NBT Evo(hu-omap/hu-jacinto)가 아니면 예외. */
    public void detectNode() throws IOException {
        HuShell.Result r = hu.exec("uname -s; uname -n", null, null, 0, 60000);
        if (!r.ok()) throw new IOException("헤드유닛이 SSH 에 응답하지 않습니다.");
        String[] ln = r.text().split("\n");
        String os = ln.length > 0 ? ln[0].trim() : "";
        String node = ln.length > 1 ? ln[1].trim() : "";
        if (!os.equals("QNX"))
            throw new IOException("QNX(NBT Evo) 헤드유닛이 아닙니다 (uname: " + os + "). EntryNav2 는 리눅스라 다른 탭을 쓰세요.");
        if (node.startsWith("hu-omap")) { on = ""; say("노드: hu-omap (직접)"); }
        else if (node.startsWith("hu-jacinto")) { on = "on -f hu-omap "; say("노드: hu-jacinto → on -f hu-omap 로 진입"); }
        else throw new IOException("예상치 못한 노드 '" + node + "' — NBT Evo(hu-jacinto/hu-omap)가 아닙니다.");
    }

    /** Plugins 폴더가 쓰기 가능하고 심링크가 아님을 확인(원작 설치기와 동일한 검사). */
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

    /** payload 안의 앱 전부(또는 only 에 든 이름만) 설치. */
    public boolean install(GaugePayload p, List<String> only) throws IOException {
        checkUnit();
        List<GaugePayload.App> targets = new ArrayList<>();
        for (GaugePayload.App a : p.apps) if (only == null || only.contains(a.name)) targets.add(a);
        if (targets.isEmpty()) throw new IOException("설치할 앱이 없습니다.");

        long need = 0; for (GaugePayload.App a : targets) need += a.bytes();
        say(String.format("설치 대상 %d개 앱, 약 %,d 바이트", targets.size(), need));

        for (GaugePayload.App a : targets) {
            say("· " + a.name + " 설치 중…");
            String dir = appDir(a.name);
            // 앱 폴더 안 하위 폴더까지 만들기 위해 각 파일의 부모를 만든다
            if (!okSh("mkdir -p " + q(dir)))
                throw new IOException(a.name + ": 폴더 생성 실패 " + dir);
            for (java.util.Map.Entry<String, byte[]> f : a.files.entrySet()) {
                String rel = f.getKey();
                byte[] data = f.getValue();
                String path = dir + "/" + rel;
                int slash = rel.lastIndexOf('/');
                if (slash >= 0) {
                    if (!okSh("mkdir -p " + q(dir + "/" + rel.substring(0, slash))))
                        throw new IOException(a.name + ": 하위 폴더 생성 실패 " + rel);
                }
                put(path, data);
                long got = size(path);
                if (got != data.length)
                    throw new IOException(a.name + "/" + rel + " 크기 불일치: 올린 " + data.length + " / 확인 " + got + " — 다시 설치하세요.");
                sh("chmod " + (isExec(rel) ? "755 " : "644 ") + q(path));
            }
            // 설치 표시(제거 때 우리 설치분만 지우도록)
            put(dir + "/" + MARKER, (p.variant + " " + nowTag() + "\n").getBytes(StandardCharsets.UTF_8));
            say("  " + a.name + " · 파일 " + a.files.size() + "개 설치·크기 검증 완료");
        }
        say("설치 완료. 이제 'HMI 리셋'을 누르세요(화면이 잠깐 꺼졌다 켜지며 메뉴에 앱이 생깁니다).");
        say("크레딧: ID6 Apps (inotbarnacle/ID6_apps_prerelease), MIT"
                + (p.variant.equals("KO") ? " · 한글화: MINI 커스텀(표시 문자열만 변경)" : ""));
        return true;
    }

    /** HMI 앱 리셋으로 플러그인을 로드시킨다(재부팅/셧다운 아님). */
    public boolean restartHmi() throws IOException {
        detectNode();
        say("HMI 를 리셋합니다(앱 리셋 — 차량 전원은 그대로)…");
        for (String cmd : APPRESET_CMDS) {
            try {
                HuShell.Result r = hu.exec(cmd + " 2>&1", null, null, 0, 15000);
                if (r.ok()) { say("  appreset 전송: " + cmd); return true; }
            } catch (HuShell.Disconnected d) {
                say("  연결이 끊겼습니다 — HMI 리셋 중입니다.");
                return true;
            } catch (IOException ignored) { /* 다음 후보 */ }
        }
        say("  자동 리셋에 실패했습니다. iDrive 볼륨 노브를 길게 눌러 수동으로 리셋하세요.");
        return false;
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
        say("게이지 진단 — 컬렉터를 잠깐 실행해 차량 응답을 수집합니다(약 25초, 엔진 켠 상태 권장)…");
        String s =
            "ID5=/var/opt/hmi/data/ID5; PL=$ID5/Plugins; "
          + "GW=`cat $ID5/gateway-ip.txt 2>/dev/null`; "
          + "[ -z \"$GW\" ] && GW=`cat $PL/EngineCodes/gateway-ip.txt 2>/dev/null`; "
          + "[ -z \"$GW\" ] && GW=`cat $PL/BoostDeck/gateway-ip.txt 2>/dev/null`; "
          + "[ -z \"$GW\" ] && GW=169.254.21.3; "
          + "echo \"### gauge-diag node=`uname -n 2>/dev/null` gw=$GW `date 2>/dev/null`\"; "
          + "runc() { nm=$1; bin=$2; shift 2; echo; echo \"### $nm :: $bin $*\"; "
          +   "if [ ! -f \"$bin\" ]; then echo \"(collector 파일 없음)\"; return; fi; "
          +   "\"$bin\" \"$@\" > /tmp/gd.$$ 2>&1 & p=$!; sleep 7; kill $p 2>/dev/null; sleep 1; kill -9 $p 2>/dev/null; "
          +   "head -140 /tmp/gd.$$ 2>/dev/null; rm -f /tmp/gd.$$; }; "
          + "runc EngineCodes $PL/EngineCodes/engine-codes-qnx --host $GW --transport auto --codes --trace; "
          + "runc BoostDeck $PL/BoostDeck/boostdeck-collector-qnx --host $GW --transport auto --trace --cycles 3; "
          + "runc WarmDeck $PL/WarmDeck/warmdeck-collector-qnx --host $GW --transport auto --trace --cycles 3; "
          + "echo; echo \"### done\"";
        String out = text(sh(s));
        say(out.contains("### done") ? "진단 수집 완료 — 로그를 저장합니다." : "진단이 중간에 끝났을 수 있습니다(로그 확인).");
        return out;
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
