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
    private void put(String path, byte[] data) throws IOException {
        sendVerified(data, path, path, 600000);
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
                sh("chmod " + (isExec(rel) ? "755 " : "644 ") + q(path));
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
            sh("chmod 644 " + q(path));
            say("  기본 설정 씀: " + d.getKey());
        }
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
        say("게이지 진단 v7 — MOST 로 부스트·RPM 까지 길게 + 안드로이드 오토 설치 여부(약 2분, 시동 켠 상태, 게이지 화면은 닫고).");
        // 12/19 v5 실차: 우회 연결 정상, 차 쪽(.97/.186/.226) 6801 안 받음, 6801 응답은 jacinto 자기 창구(.99/.253)뿐 — DME 12 는 HSFZ0043 거절.
        // 컬렉터가 찾는 /opt/sys/lib/libsys_dsi_base.cpp-ne.so.4 는 있는데 "Library cannot be found" → 라이브러리 경로(/opt/sys/lib) 문제로 보고
        // LD_LIBRARY_PATH 를 붙여 MOST 로 돌려 본다. v5 가 잘못 저장한 gateway-ip(jacinto 주소)는 지운다.
        // hu-omap 에 head/awk/sed/printf 없음 → cat, grep 은 있을 때만.
        String LD = "/opt/sys/lib:/lib:/usr/lib:/opt/hmi/lib:/boot/lib";
        String info =
            "ID5=/var/opt/hmi/data/ID5; PL=$ID5/Plugins; "
          + "echo \"### gauge-diag v7 node=`uname -n 2>/dev/null` `date 2>/dev/null`\"; "
          + "echo '### gateway-ip 파일'; for f in $ID5/gateway-ip.txt $PL/*/gateway-ip.txt; do [ -f \"$f\" ] || continue; v=`cat $f`; "
          +   "case \"$v\" in 160.48.199.99|160.48.199.253) rm -f \"$f\"; echo \"$f: $v → 지움(헤드유닛 자기 창구, v5 가 잘못 저장)\";; *) echo \"$f: $v\";; esac; done; "
          + "echo '### 이웃 (arp -an)'; arp -an 2>&1; "
          + "echo '### 돌고 있는 게이지 프로그램'; if command -v grep >/dev/null 2>&1; then pidin -f na 2>/dev/null | grep -iE 'collector|engine-codes|launch|shift|deck'; "
          + "else pidin -f na 2>/dev/null; fi; "
          + "echo '### 안드로이드 오토(NbtAad) — 깔려 있으면 원작 컬렉터가 MOST 를 안 쓰고 HSFZ 로 고정'; "
          + "for f in /opt/aa/nbt-aad /opt/hmi/ID5/data/ro/Plugins/NbtAad/NbtAad.manifest /var/opt/hmi/data/ID5/Plugins/NbtAad/NbtAad.manifest; do "
          +   "[ -e $f ] && echo \"있음: $f\" || echo \"없음: $f\"; done; "
          + "echo '### 이 셸의 LD_LIBRARY_PATH'; echo \"[$LD_LIBRARY_PATH]\"; "
          + "echo '### HMI 의 환경(라이브러리 경로)'; for n in HmiMain3D HmiMain; do p=`pidof $n 2>/dev/null`; [ -n \"$p\" ] || continue; echo \"$n pid $p\"; "
          +   "if command -v grep >/dev/null 2>&1; then pidin -p $p env 2>/dev/null | grep -E 'LD_LIBRARY_PATH|PATH='; else pidin -p $p env 2>/dev/null; fi; done";
        StringBuilder out = new StringBuilder(text(omap(info, 60000)));

        String found = "";
        out.append("\n### 게이트웨이 다시 확인 (HSFZ 6801, 읽기만: 0x22 F190 → DME 12 / 게이트웨이 10 — DME 가 답해야 찾은 것)\n");
        if (hu instanceof HuShell) {
            String ifc = text(omap("ifconfig -a 2>/dev/null", 30000));
            java.util.List<String> cand = GatewayScan.candidates(ifc, out.toString(), "");
            for (String c : cand) {
                boolean[] ok = new boolean[1];
                String r = GatewayScan.probe((HuShell) hu, c, ok);
                out.append(c).append(": ").append(r.isEmpty() ? "연결 안 됨" : r).append('\n');
                if (ok[0] && found.isEmpty()) found = c;
            }
        } else out.append("(이 연결로는 헤드유닛을 거친 TCP 를 열 수 없음)\n");
        if (!found.isEmpty()) {
            out.append("→ DME 가 답한 게이트웨이: ").append(found).append(" (gateway-ip.txt 에 저장)\n");
            say("  게이트웨이를 찾았습니다: " + found + " — 게이지가 쓰도록 저장합니다.");
            sh("ID5=/var/opt/hmi/data/ID5; for d in $ID5 $ID5/Plugins/BoostDeck $ID5/Plugins/EngineCodes; do [ -d $d ] && echo " + found + " > $d/gateway-ip.txt; done; true");
        } else out.append("→ DME 가 답한 곳 없음 (HSFZ 길은 막힘)\n");

        say("  MOST 로 게이지 컬렉터를 돌려 봅니다(라이브러리 경로 붙여서)…");
        String s =
            "ID5=/var/opt/hmi/data/ID5; PL=$ID5/Plugins; GW=" + found + "; "
          + "runc() { nm=$1; secs=$2; bin=$3; shift 3; echo; echo \"### $nm ($secs s) :: LD_LIBRARY_PATH=[$LD_LIBRARY_PATH] $bin $*\"; "
          +   "if [ ! -f \"$bin\" ]; then echo \"(collector 파일 없음)\"; return; fi; "
          +   "\"$bin\" \"$@\" > /tmp/gd.$$ 2>&1 & p=$!; sleep $secs; kill $p 2>/dev/null; sleep 1; kill -9 $p 2>/dev/null; "
          +   "n=`wc -l < /tmp/gd.$$ 2>/dev/null`; echo \"(출력 $n 줄)\"; cat /tmp/gd.$$ 2>/dev/null; rm -f /tmp/gd.$$; }; "
          + "B=$PL/BoostDeck/boostdeck-collector-qnx; E=$PL/EngineCodes/engine-codes-qnx; "
          + "( export LD_LIBRARY_PATH=" + LD + "; "
          +   "runc 'BoostDeck MOST (경로 붙임)' 45 $B --host auto --transport most --trace --cycles 12; "
          +   "runc 'EngineCodes MOST (경로 붙임)' 15 $E --host auto --transport most --codes --trace ); "
          + "[ -n \"$GW\" ] && runc \"BoostDeck $GW HSFZ\" 18 $B --host $GW --transport hsfz --trace --cycles 3; "
          + "echo; echo \"### done\"";
        String mo = text(omap(s, 240000));   // on hu-omap, where the plugins and collectors run
        out.append(mo);
        boolean mostRaw = mo.contains("MOST (경로 붙임)") && mo.indexOf("RAW ", mo.indexOf("MOST (경로 붙임)")) >= 0;
        out.append(mostRaw ? "\n→ MOST 로 값이 들어옴 (RAW 줄 있음)\n" : "\n→ MOST 로도 값이 안 들어옴 (RAW 줄 없음)\n");
        say(mostRaw ? "MOST 로 엔진 값이 들어옵니다 — 로그를 올려 주세요." : "MOST 로도 값이 안 들어왔습니다 — 로그를 올려 주세요.");
        return out.toString();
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
