package com.evo6.minihud.core;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NBT AA/CP (JayJay3071/nbt-android-auto) 설치 엔진 — 구형 BMW NBT(QNX 6.5) 전용.
 * 개발자 설치 프로그램 installer/nbt_aa_installer.py (2026.11.28) 의 install / uninstall / restart 를 그대로 옮겼다.
 *
 *  설치: 확인(preflight) → 각 파일을 <이름>.tmp 로 쓰고 다시 읽어 바이트 비교 → chmod → 제자리로 mv
 *        (플러그인 .manifest 는 맨 마지막: HMI 가 반쪽 패키지를 보지 않게) → vid.dpi 기본값, disabled 삭제,
 *        iap.off 삭제(소리 켬), 첫 설치면 decoder.hw(하드웨어 디코더), 게이트웨이 주소 저장, VERSION
 *  제거: disabled 표시 → 서비스·보조 프로그램 종료 → 두 폴더만 삭제
 *  재시작: 패키지의 nbt_reset 으로 차량 게이트웨이(ZGW)를 거쳐 진단 리셋. 절대 /sbin/shutdown 을 쓰지 않는다
 *        (부팅이 잠겨 배터리를 떼야 풀림 — 개발자 경고).
 *  상태: 설치 버전·파일·실행 여부·NBT 버전·시계(2020년 이전이면 경고).
 *
 * 건드리는 곳은 개발자 설치 프로그램과 같은 두 폴더뿐: NbtPayload.RT_DIR, NbtPayload.PLUGIN_DIR.
 * NBT Evo(hu-jacinto / hu-omap)에서는 실행하지 않는다.
 */
public final class NbtInstallEngine extends HuEngine {

    /** UDP 소켓을 특정 네트워크에 묶는 훅(안드로이드: Network.bindSocket — USB 이더넷과 Wi-Fi/LTE 가 같이 있을 때). */
    public interface SocketBinder { void bind(DatagramSocket s) throws IOException; }

    private static final String RT = NbtPayload.RT_DIR, PLUGIN = NbtPayload.PLUGIN_DIR;
    private static final Pattern IPV4 = Pattern.compile("(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})");

    private final String host;      // 연결한 NBT 주소(게이트웨이 검색에 씀)
    private SocketBinder binder;

    /** 게이트웨이 검색 소켓을 묶을 네트워크(없으면 기본 경로). */
    public NbtInstallEngine withBinder(SocketBinder b) { this.binder = b; return this; }

    public NbtInstallEngine(ShellExec hu, String host, Log log) {
        super(hu, log, 120000);
        this.host = host;
    }

    // ------------------------------------------------------------------ 공통

    /** QNX 인지, NBT Evo 가 아닌지 확인. */
    private void checkUnit() throws IOException {
        HuShell.Result r = run("uname -s; uname -n; uname -r");
        String[] info = utf8(r).split("\\s+");
        say("시스템: " + String.join(" ", info));
        if (info.length == 0 || !info[0].equals("QNX")) throw new IOException("QNX 헤드유닛이 아닙니다 (uname: " + String.join(" ", info) + ").");
        if (info.length > 1 && (info[1].startsWith("hu-jacinto") || info[1].startsWith("hu-omap")))
            throw new IOException("이 헤드유닛은 NBT Evo(" + info[1] + ") 입니다. NBT AA/CP 는 구형 NBT 전용이라 설치하지 않습니다 — MINI 는 Android Auto 탭을 쓰세요.");
    }

    // ------------------------------------------------------------------ 설치

    public boolean install(NbtPayload p, String gatewayTyped) throws IOException {
        String gateway = checkedGateway(gatewayTyped);
        say("패키지 " + p.version + ", " + p.files.size() + "개 파일");
        checkUnit();
        preflight();
        versions();
        run("chmod 700 " + q(RT));
        boolean hadDecoder = ok("test -f " + q(RT + "/nbt_decoder"));
        // 플러그인 manifest 는 맨 마지막(HMI 가 반쪽 패키지를 보지 않게)
        List<NbtPayload.Entry> files = new ArrayList<>(p.files);
        files.sort((a, b) -> Boolean.compare(a.target.endsWith(".manifest"), b.target.endsWith(".manifest")));
        for (NbtPayload.Entry e : files) {
            say(String.format("  쓰기 %-40s %,10d 바이트", e.leaf(), e.data.length));
            put(e.data, e.target, e.mode);
        }
        String dpi = RT + "/vid.dpi";
        run("test -f " + q(dpi) + " || echo 100 > " + q(dpi));
        run("rm -f " + q(RT + "/disabled"));
        if (has(files, "/iap.sh")) {
            run("rm -f " + q(RT + "/iap.off"));   // 소리("iPod over Bluetooth")는 설치·업데이트마다 켬
            say("소리: Multimedia 에 Apple 기기 \"Android Auto\" 로 나옵니다. 폰을 USB 로 꽂은 뒤 블루투스로도 연결하세요"
                    + "(이미 연결돼 있었다면 폰의 블루투스를 한 번 껐다 켜기).");
        }
        if (has(files, "/nbt_decoder")) {
            if (!hadDecoder) run("touch " + q(RT + "/decoder.hw"));   // 첫 설치만 하드웨어 디코더, 이후엔 화면의 선택 유지
            say("화면: 1280 폭, 차량 하드웨어 디코더. 소프트웨어로 바꾸려면 화면의 \"Decoder\" 버튼(NBT 재시작 후 적용).");
        }
        if (has(files, "/nbt_carplay"))
            say("CarPlay: 아이폰을 USB 로 꽂고 \"신뢰\"를 누르세요. 소리는 아이폰을 블루투스로도 연결하고 차에서 \"오디오\"만 켜기"
                    + "(전화 1·2 끔).");
        if (has(files, "/nbt_reset")) {
            // 입력한 주소가 우선(저장된 것도 바꿈) → 저장된 게 있으면 유지 → 없으면 검색
            String gwFile = RT + "/gateway";
            if (!gateway.isEmpty()) {
                put((gateway + "\n").getBytes(StandardCharsets.US_ASCII), gwFile, "644");
                say("게이트웨이 저장(NBT 재시작용): " + gateway);
            } else if (!ok("test -s " + q(gwFile))) {
                String found = findGateway(host, 3000, binder);
                if (found != null) {
                    put((found + "\n").getBytes(StandardCharsets.US_ASCII), gwFile, "644");
                    say("차량 게이트웨이를 찾아 저장했습니다(NBT 재시작용): " + found);
                } else {
                    say("차량 게이트웨이를 찾지 못했습니다: 'NBT 재시작'은 게이트웨이 주소를 넣고(ISTA·E-Sys 등에서 확인) 다시 설치해야 됩니다.");
                }
            }
        }
        run("echo " + q(p.version) + " > " + q(RT + "/VERSION"));
        say(utf8(run("ls -l " + q(RT) + " " + q(PLUGIN))));
        if (p.permission != null) {
            say("— 크레딧 / 라이선스 —");
            say("Required Notice: Copyright (c) 2026 Valentin Radu <valentin.radu@valinet.ro>");
            for (String ln : p.permission.split("\n")) say(ln);
            say("Source: https://github.com/JayJay3071/nbt-android-auto");
        }
        say("완료. 이제 'NBT 재시작'을 누르세요. 그다음 Multimedia → Android Auto / CarPlay.");
        return true;
    }

    private static boolean has(List<NbtPayload.Entry> files, String suffix) {
        for (NbtPayload.Entry e : files) if (e.target.endsWith(suffix)) return true;
        return false;
    }

    private void preflight() throws IOException {
        String[][] checks = {
                {"test -d /var/opt/hmi/data/rw", "HMI 데이터 폴더 /var/opt/hmi/data/rw", "1"},
                {"test -x /opt/mm/bin/NmeCmdLine", "Cinemo NmeCmdLine (영상 디코더)", "1"},
                {"test -f /opt/mm/lib/cinemo/cinemo_classes.xml", "Cinemo 설정", "1"},
                {"test -f /opt/sys/lib/libsys_dsi_colibry.so.3", "DSI 라이브러리 (iDrive 컨트롤러)", "0"},
                {"test -e /dev/DisplayManager:0", "DisplayManager", "0"},
        };
        for (String[] c : checks) {
            boolean good = ok(c[0]);
            boolean required = c[2].equals("1");
            say((good ? "  확인   " : required ? "  없음   " : "  경고   ") + c[1]);
            if (required && !good) throw new IOException("지원하지 않는 헤드유닛: " + c[1] + " 이(가) 없습니다. 구형 NBT 만 지원합니다.");
        }
        if (ok("test -d /opt/hmi/ID5/data/ro/Plugins/NbtAad -o -d /var/opt/hmi/data/rw/Plugins/NbtAad"))
            say("  경고   다른 Android Auto(NbtAad)가 설치돼 있습니다 — 둘을 동시에 쓰지 마세요.");
        run("mkdir -p " + q(RT) + " " + q(PLUGIN));
        String probe = RT + "/.write-test";
        if (!ok("touch " + q(probe) + " && rm -f " + q(probe))) throw new IOException("HMI 데이터 폴더가 읽기 전용입니다.");
    }

    /** 쓰기: target.tmp → 다시 읽어 비교 → chmod → mv (개발자 설치 프로그램과 같음). */
    private void put(byte[] data, String target, String mode) throws IOException {
        putAtomic(data, target, mode, 300000);
    }

    // ------------------------------------------------------------------ 제거

    public boolean uninstall() throws IOException {
        checkUnit();
        if (!ok("test -d /var/opt/hmi/data/rw")) throw new IOException("HMI 데이터 폴더가 없습니다.");
        run("test -d " + q(RT) + " && touch " + q(RT + "/disabled"));
        say("  Android Auto 서비스 종료");
        run("slay -f -Q -s TERM native_service");
        run("slay -f -Q -s TERM nbt_cluster");     // 끝날 때 계기판 그래픽을 지움
        try { Thread.sleep(3000); } catch (InterruptedException ignored) {}
        for (String name : new String[]{"nbt_aa_ipod", "nbt_ipod_tap", "nbt_a2i_play"}) run("slay -f -Q -s KILL " + name);
        for (String dir : new String[]{PLUGIN, RT}) {
            run("rm -r " + q(dir));
            boolean still = ok("test -e " + q(dir));
            say("  " + (still ? "지우지 못함 " : "삭제 ") + dir);
            if (still) throw new IOException(dir + " 를 지우지 못했습니다.");
        }
        say("제거했습니다. 다음 iDrive 재시작(또는 'NBT 재시작') 후 메뉴에서 사라집니다.");
        return true;
    }

    // ------------------------------------------------------------------ 재시작

    /** 패키지의 nbt_reset 으로 게이트웨이를 거쳐 리셋. 설치돼 있어야 한다. */
    public boolean restart(String gatewayTyped) throws IOException {
        checkUnit();
        String tool = RT + "/nbt_reset";
        if (!ok("test -x " + q(tool)))
            throw new IOException("재시작할 수 없습니다: 그 프로그램(nbt_reset)이 NBT 에 없습니다. 먼저 'NBT 설치'를 하세요.");
        String gateway = checkedGateway(gatewayTyped);
        if (gateway.isEmpty()) {
            try { gateway = checkedGateway(utf8(run("cat " + q(RT + "/gateway")))); } catch (IOException e) { gateway = ""; }
        }
        if (gateway.isEmpty()) {
            say("차량 게이트웨이 찾는 중…");
            String found = findGateway(host, 3000, binder);
            gateway = found == null ? "" : found;
        }
        if (gateway.isEmpty())
            throw new IOException("게이트웨이를 찾지 못했습니다. 케이블·시동을 확인하거나 게이트웨이 주소를 직접 넣으세요.");
        say("게이트웨이 " + gateway + " 로 재시작 명령을 보냅니다…");
        HuShell.Result r;
        try {
            r = exec("LD_LIBRARY_PATH=/lib:/usr/lib:/opt/sys/lib:/boot/lib:/opt/hmi/lib " + q(tool) + " " + gateway, 30000);
        } catch (IOException e) {
            say("보내는 중 연결이 끊겼습니다: NBT 가 재시작하는 중일 가능성이 큽니다.");
            return true;
        }
        String out = (utf8(r) + " " + (r.err == null ? "" : r.err)).trim();
        if (!out.isEmpty()) say(out);
        if (!r.ok()) throw new IOException("NBT 가 재시작을 받아들이지 않았습니다. 게이트웨이 주소가 맞나요?");
        say("NBT 가 재시작합니다(화면이 잠깐 꺼지고 라디오·내비가 1분쯤 멈춤). 그다음 Multimedia → Android Auto / CarPlay.");
        return true;
    }

    // ------------------------------------------------------------------ 상태

    public String status() throws IOException {
        checkUnit();
        StringBuilder b = new StringBuilder();
        boolean installed = ok("test -f " + q(RT + "/native_service"));
        String ver = installed ? utf8(run("cat " + q(RT + "/VERSION") + " 2>/dev/null")) : "";
        b.append("NBT AA/CP: ").append(installed ? "설치됨" + (ver.isEmpty() ? "" : " (" + ver + ")") : "설치 안 됨").append('\n');
        b.append("iDrive 메뉴 플러그인: ").append(ok("test -f " + q(PLUGIN + "/NbtAndroidAuto.manifest")) ? "있음" : "없음").append('\n');
        if (installed) {
            String ps = utf8(run("pidin 2>/dev/null | grep -e native_service -e nbt_cluster -e nbt_carplay"));
            b.append("실행 중: ").append(ps.contains("native_service") ? "예" : "아니오").append('\n');
            if (ok("test -f " + q(RT + "/disabled"))) b.append("꺼짐 표시(disabled) 있음 — 다시 설치하면 켜집니다\n");
            b.append("소리(iPod over Bluetooth): ").append(ok("test -f " + q(RT + "/iap.off")) ? "꺼짐(iap.off)" : "켜짐").append('\n');
            b.append("디코더: ").append(ok("test -f " + q(RT + "/decoder.hw")) ? "하드웨어" : "소프트웨어").append('\n');
            String gw = utf8(run("cat " + q(RT + "/gateway") + " 2>/dev/null"));
            b.append("게이트웨이(재시작용): ").append(gw.isEmpty() ? "없음" : gw).append('\n');
        }
        if (ok("test -d /opt/hmi/ID5/data/ro/Plugins/NbtAad -o -d /var/opt/hmi/data/rw/Plugins/NbtAad"))
            b.append("참고: 다른 Android Auto(NbtAad)도 설치돼 있습니다\n");
        for (String ln : versions().split("\n")) b.append(ln).append('\n');
        return b.toString().trim();
    }

    /** NBT 소프트웨어 버전·HMI 버전·시계(로그에도 남김). 시계가 2020년 이전이면 Android Auto TLS 가 실패하므로 경고. */
    private String versions() throws IOException {
        String text = utf8(run("echo \"@date `date`\"; echo \"@year `date +%Y`\"; "
                + "sloginfo 2>/dev/null | grep 'Application Version' | sed 3q; "
                + "echo '@hmi'; cat /opt/hmi/data/ro/version.txt 2>/dev/null | sed 3q"));
        Matcher av = Pattern.compile("Application Version:\\s*(\\S+)").matcher(text);
        Matcher dt = Pattern.compile("(?m)^@date (.*)$").matcher(text);
        Matcher yr = Pattern.compile("(?m)^@year (\\d{4})").matcher(text);
        int hi = text.indexOf("@hmi");
        String hmi = hi >= 0 ? text.substring(hi + 4).trim().replaceAll("\\s+", " ") : "";
        if (hmi.length() > 160) hmi = hmi.substring(0, 160);
        List<String> lines = new ArrayList<>();
        lines.add("NBT 버전: " + (av.find() ? av.group(1) : "알 수 없음(시스템 로그에서 지워짐 — NBT 재시작 후 다시 나옴)"));
        lines.add("HMI 버전: " + (hmi.isEmpty() ? "?" : hmi));
        String date = dt.find() ? dt.group(1).trim() : "?";
        lines.add("NBT 시계: " + date);
        if (yr.find() && Integer.parseInt(yr.group(1)) < 2020)
            lines.add("경고: NBT 시계가 " + date + " 입니다. 날짜가 틀리면 Android Auto 가 폰 연결을 끊습니다 — iDrive 에서 날짜·시간을 맞추세요.");
        for (String l : lines) say(l);
        return String.join("\n", lines);
    }

    // ------------------------------------------------------------------ 게이트웨이

    /** 게이트웨이 입력값: 비었으면 "", IPv4 면 정규화, 아니면 예외(헤드유닛 화면이 프로그램 인자로 넘기는 파일에 들어감). */
    public static String checkedGateway(String text) throws IOException {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) return "";
        Matcher m = IPV4.matcher(t);
        if (!m.matches()) throw new IOException("게이트웨이 주소가 IPv4 가 아닙니다: " + t);
        for (int i = 1; i <= 4; i++) if (Integer.parseInt(m.group(i)) > 255) throw new IOException("게이트웨이 주소가 이상합니다: " + t);
        return Integer.parseInt(m.group(1)) + "." + Integer.parseInt(m.group(2)) + "." + Integer.parseInt(m.group(3)) + "." + Integer.parseInt(m.group(4));
    }

    /**
     * 차량 게이트웨이(ZGW) IP: ENET 링크에 HSFZ 차량 식별 UDP 브로드캐스트(포트 6811)를 보내 "DIAGADR" 응답을 찾는다
     * (개발자 설치 프로그램의 find_gateway 와 같음). 헤드유닛은 브로드캐스트 경로가 없어 스스로 못 찾으므로 폰/PC 에서 묻는다.
     */
    public static String findGateway(String nbtHost, int timeoutMs) { return findGateway(nbtHost, timeoutMs, null); }

    public static String findGateway(String nbtHost, int timeoutMs, SocketBinder binder) {
        InetAddress local;
        try (DatagramSocket probe = new DatagramSocket()) {
            if (binder != null) binder.bind(probe);
            probe.connect(InetAddress.getByName(nbtHost), 9);   // 패킷은 안 보냄: 차 쪽 인터페이스만 고름
            local = probe.getLocalAddress();
        } catch (Exception e) {
            return null;
        }
        try (DatagramSocket s = new DatagramSocket(new InetSocketAddress(local, 0))) {
            if (binder != null) binder.bind(s);
            s.setBroadcast(true);
            byte[] req = {0, 0, 0, 0, 0x00, 0x11};
            String bcast = local.getHostAddress().startsWith("169.254.") ? "169.254.255.255" : "255.255.255.255";
            s.send(new DatagramPacket(req, req.length, InetAddress.getByName(bcast), 6811));
            long deadline = System.currentTimeMillis() + timeoutMs;
            byte[] buf = new byte[512];
            while (System.currentTimeMillis() < deadline) {
                s.setSoTimeout((int) Math.max(100, deadline - System.currentTimeMillis()));
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try { s.receive(p); } catch (java.net.SocketTimeoutException e) { break; }
                String sender = p.getAddress().getHostAddress();
                String data = new String(p.getData(), 0, p.getLength(), StandardCharsets.ISO_8859_1);
                if (p.getLength() >= 6 && data.contains("DIAGADR") && !sender.equals(nbtHost)) return sender;
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}
