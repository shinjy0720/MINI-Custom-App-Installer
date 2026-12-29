package com.evo6.minihud.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * NBT EVO Android Auto HUD(AA HUD 고급설정) 설치/제거 엔진.
 *
 * 구조: 프리빌드 nbt-aad 데몬에 libaahud.so 를 LD_PRELOAD 해서, 그 안의 SSL_read 를 후킹 → Android Auto 채널10 길안내를
 *   디코드 → AA 전용 기록(/dev/shmem/aahud-routeguidance). libaahud.so 안에 CarPlay HUD 고급설정과 같은 그리기 코드(hud.h,
 *   MINI 패치 전부, AA 사본)가 들어 있어 nbt-aad 안에서 직접 HUD 에 그린다(CarPlay 가 mm-ipod 안에서 그리는 것과 같은 구조).
 *   iDrive Connected 메뉴에는 별도 플러그인 'AA HUD 고급설정'(Plugins/AaHudMenu)이 생기고, 설정은 rw/aahudmenu 에 따로 저장된다.
 *
 * 무충돌: nbt-aad 바이너리는 건드리지 않고 NBT-AAD 의 nbt-aad.env 에 LD_PRELOAD/NBT_HUDTERM 두 줄만 넣고 뺀다(수동 시작·자동시작·
 *   NBT-AAD 업데이트 후에도 유지, 수동/패키지 설치 모두). CarPlay HUD 고급설정과는 아무 파일도 공유하지 않는다(처음 설정값만 읽어
 *   복사). 실제 작업은 헤드유닛에서 install.sh(ksh)가 한다. 완전 가역(uninstall). 실차 없이는 검증할 수 없다.
 */
public final class NbtAaHudInstallEngine extends HuEngine {

    /** hu-omap 업로드 폴더(작업 후 삭제하지 않음 — uninstall 도 같은 폴더의 install.sh 를 쓴다). */
    public static final String STAGE = "/fs/sda1/opt/mini-nbt-aahud-upload";

    private final File dir;      // Ota 가 푼 nbtaahud/ 폴더 (상태 조회는 null 가능)

    public NbtAaHudInstallEngine(ShellExec hu, File dir, Log log) {
        super(hu, log, 300000);
        this.dir = dir;
    }

    /** 노드 확인 — sshd 가 hu-jacinto 면 "on -f hu-omap " 로 들어간다(다른 엔진과 같음). */
    public void detectNode() throws IOException { detectEvoNode(false, true); }

    private HuShell.Result omap(String inner) throws IOException { return omap(inner, 300000); }

    // ------------------------------------------------------------------ 동작

    public boolean install() throws IOException {
        if (dir == null) throw new IOException("설치 파일(payload)이 없습니다.");
        validate(dir);
        detectNode();
        stage();
        if (!runScript("install", "설치")) return false;
        // 홈 화면 Android Auto 타일도 같이(V0.5.25~): follow = 폰이 Android Auto 로 연결됐을 때만 메인 메뉴에 뜸.
        // 타일이 안 돼도 HUD 설치는 성공으로 둔다(타일은 HMI 빌드마다 다를 수 있음).
        if (new File(dir, "aatile/aa-tile.sh").isFile()) {
            say("· 홈 화면 Android Auto 타일도 설치합니다 (Android Auto 연결됐을 때만 표시).");
            try { if (!tile("install", "follow")) say("※ 타일 설치는 안 됐습니다 — HUD 는 설치됐습니다. 타일 카드의 '상태'로 원인을 볼 수 있어요."); }
            catch (IOException e) { say("※ 타일 설치 중 오류: " + e.getMessage() + " — HUD 는 설치됐습니다."); }
        }
        return true;
    }

    public boolean uninstall() throws IOException {
        if (dir == null) throw new IOException("설치 파일(payload)이 없습니다 — 제거에도 install.sh 가 필요합니다.");
        validate(dir);
        detectNode();
        stage();
        // HUD 본체 먼저, 타일은 나중(설치와 같은 순서). tile() 과 runScript() 는 끝나면 STAGE 를 통째로 지우는데, 타일은 제 파일을
        // 다시 올리지만 install.sh 는 stage() 만 올린다 — 타일을 먼저 하면 install.sh 가 없어 제거가 안 된다(실차 12/23, 코드 1).
        boolean ok = runScript("uninstall", "제거");
        if (new File(dir, "aatile/aa-tile.sh").isFile()) {
            say("· 홈 화면 Android Auto 타일도 뺍니다(이름 원래대로).");
            try { tile("remove", null); } catch (IOException e) { say("※ 타일 제거 중 오류: " + e.getMessage()); }
        }
        return ok;
    }

    /** iDrive Connected 메뉴 'AA HUD 고급설정'(AaHudMenu) 넣기 — 0.4.3: AA 가 정상인 걸 확인한 뒤 따로. */
    public boolean menuOn() throws IOException {
        if (dir == null) throw new IOException("설치 파일(payload)이 없습니다.");
        validate(dir);
        detectNode();
        stage();
        return runScript("menu-on", "iDrive 메뉴 켜기");
    }

    /** iDrive 메뉴만 빼기(HUD 그리기는 그대로). install.sh 만 올린다. */
    public boolean menuOff() throws IOException {
        if (dir == null) throw new IOException("설치 파일(payload)이 없습니다.");
        stageScriptOnly();
        return runScript("menu-off", "iDrive 메뉴 끄기");
    }

    private void stageScriptOnly() throws IOException {
        File script = new File(dir, "install.sh");
        if (!script.isFile()) throw new IOException("payload 에 install.sh 가 없습니다.");
        detectNode();
        HuShell.Result mk = omap("mkdir -p " + STAGE);
        if (!mk.ok()) throw new IOException(STAGE + " 를 만들 수 없습니다: " + utf8(mk));
        send(read(script), STAGE + "/install.sh", "install.sh", false);
    }

    /** 설치 상태(install.sh status): 적용된 NBT-AAD 설치, shim, iDrive 메뉴, 설정. */
    public String status() throws IOException {
        if (dir == null) throw new IOException("설치 파일(payload)이 없습니다 — 상태확인에도 install.sh 가 필요합니다.");
        stageScriptOnly();   // 상태확인은 install.sh 만 올린다(메뉴 플러그인까지 올릴 필요 없음)
        HuShell.Result run = omap("AADIR=" + STAGE + " /bin/ksh " + STAGE + "/install.sh status");
        return utf8(run);
    }

    // ------------------------------------------------------------------ 홈 화면 Android Auto 타일 (nbt-aa-tile)

    /**
     * 홈 화면(메인 메뉴) Android Auto 타일 — deathwalker80/nbt-aa-tile(PolyForm Noncommercial 1.0.0)을 AA HUD 설치 파일
     * (aatile/, V0.5.16 부터)에 같이 넣어 둔 것. HMI 의 중국용 CarLife 타일 자리를 빌려 씀(타일 자체는 헤드유닛 파일을 안 고침).
     * action: test [follow|always](120초 RAM 시험, 설치 안 함) · install(부팅 시작 + 이름 'Android Auto' 고정, text.db 백업 후) ·
     * remove(이름까지 되돌림) · status. 헤드유닛에서 aatile/aa-tile.sh 가 원작 스크립트를 그대로 부른다(업로드 폴더를 USB 대신).
     */
    /**
     * 내 그림(이 차에만): PNG 를 헤드유닛 경로대로 넣은 zip(mini/…, bmw/…, common/…, 앞에 images/ 있어도 됨).
     * 설정돼 있으면 tile() 이 설치 파일의 그림 위에 덮어 올린다. 크기가 순정과 다르면 aa-menu-look 이 거절 → 이름만(설치 파일 동작 그대로).
     */
    public File ownImages;
    /** true = 타일 그림은 순정(CarLife) 그대로, 이름만 'Android Auto'. */
    public boolean factoryImages;

    private void uploadOwnImages(String imgDir) throws IOException {
        int n = 0;
        java.util.Set<String> made = new java.util.HashSet<>();
        try (java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new java.io.FileInputStream(ownImages))) {
            for (java.util.zip.ZipEntry e; (e = z.getNextEntry()) != null; ) {
                String rel = e.getName().replace('\\', '/');
                if (rel.startsWith("images/")) rel = rel.substring(7);
                if (e.isDirectory() || !rel.toLowerCase().endsWith(".png") || rel.contains("..")
                        || !(rel.startsWith("mini/") || rel.startsWith("bmw/") || rel.startsWith("common/"))) continue;
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[8192];
                for (int r; (r = z.read(b)) > 0; ) bo.write(b, 0, r);
                int k = rel.lastIndexOf('/');
                if (made.add(rel.substring(0, k))) omap("mkdir -p " + imgDir + "/" + rel.substring(0, k));
                send(bo.toByteArray(), imgDir + "/" + rel, "내 그림 " + rel.substring(k + 1), false);
                n++;
            }
        }
        if (n == 0) throw new IOException("zip 에 넣을 PNG 가 없습니다(mini/… 처럼 헤드유닛 경로로 된 .png 필요).");
        say("· 내 그림 " + n + "개를 올렸습니다(이 차에만 — 설치 파일의 아이콘 대신).");
    }

    public boolean tile(String action, String arg) throws IOException {
        if (dir == null) throw new IOException("설치 파일(payload)이 없습니다.");
        File sh = new File(dir, "aatile/aa-tile.sh");
        if (!sh.isFile()) throw new IOException("고른 AA HUD 설치 파일에 홈 화면 타일이 없습니다 — V0.5.16 이상을 고르세요.");
        detectNode();
        String tdir = STAGE + "/aatile";
        say("홈 화면 타일 파일 올리기: " + tdir);
        HuShell.Result mk = omap("rm -rf " + tdir + "; mkdir -p " + tdir);
        if (!mk.ok()) throw new IOException(tdir + " 를 만들 수 없습니다: " + utf8(mk));
        File root = new File(dir, "aatile");
        java.util.Set<String> made = new java.util.HashSet<>();
        for (File f : listFiles(root)) {
            String rel = root.toPath().relativize(f.toPath()).toString().replace('\\', '/');
            int k = rel.lastIndexOf('/');
            if (k > 0 && made.add(rel.substring(0, k))) omap("mkdir -p " + tdir + "/" + rel.substring(0, k));
            send(read(f), tdir + "/" + rel, rel, false);
        }
        if (factoryImages)   // 순정 그림 그대로: 설치 파일의 아이콘 대신 원작 키트 그림(투명 배터리)만 → 이름만 바뀜
            omap("rm -rf " + tdir + "/aa-menu-look/images; cp -r " + tdir + "/aa-menu-look/images.base " + tdir + "/aa-menu-look/images");
        else if (ownImages != null) uploadOwnImages(tdir + "/aa-menu-look/images");
        say("헤드유닛에서 타일 " + action + " 실행 중…" + ("test".equals(action) ? " (2분 동안 iDrive 메인 메뉴에서 타일을 확인하세요)" : ""));
        HuShell.Result run = omap("/bin/sh " + tdir + "/aa-tile.sh " + action + (arg != null ? " " + arg : ""), 400000);
        for (String ln : utf8(run).split("\n")) if (!ln.isEmpty()) say("  │ " + ln);
        boolean ok = run.ok();
        if (!ok) say("타일 " + action + " 이(가) 끝까지 되지 않았습니다 (코드 " + run.exit + "). 위 로그를 확인하세요.");
        // 설치는 /opt/aa-tile 로 복사돼서 업로드 폴더가 필요 없다. 'test' 는 2분 동안 여기서 돌 수 있어 남겨 둔다(다음 업로드 때 지워짐).
        if (!"test".equals(action)) try { omap("rm -rf " + STAGE); } catch (Exception ignored) {}
        return ok;
    }

    // ------------------------------------------------------------------ 로그 수집 (payload 필요 없음 — 헤드유닛 명령만, 읽기 전용)

    private static final String SW = "/var/opt/hmi/data/rw/aahudmenu";

    /**
     * 'HUD 디버그 로그' 켜기: 설정 폴더 hud_debug 에 새 표식을 쓴다 → AA 그리기(hud.h)가 5초 안에 HUD 통신을 자세히(최대 5000줄)
     * /dev/shmem/aahud.log 에 남긴다. 표식이 바뀔 때마다 한도가 새로 시작된다.
     */
    public void debugOn() throws IOException {
        detectNode();
        String tok = "cap" + (System.currentTimeMillis() / 1000);
        HuShell.Result r = omap("test -d " + SW + " || { echo '@nosw'; exit 1; }; echo " + tok + " > " + SW + "/hud_debug && echo '@ok'", 60000);
        if (utf8(r).contains("@nosw")) throw new IOException("설정 폴더(" + SW + ")가 없습니다 — 먼저 Android Auto HUD 를 설치하세요.");
        if (!utf8(r).contains("@ok")) throw new IOException("hud_debug 쓰기 실패: " + utf8(r));
        say("HUD 디버그 로그 켬 (" + tok + ") — 이제 Android Auto 로 연결해 길안내를 켜고 문제 장면을 재현한 뒤 '로그 수집'을 누르세요.");
        say("※ 로그는 메모리(/dev/shmem)에 있어서 헤드유닛을 재부팅하면 지워집니다. 재부팅 전에 수집하세요.");
    }

    public void debugOff() throws IOException {
        detectNode();
        omap("rm -f " + SW + "/hud_debug", 60000);
        say("HUD 디버그 로그 끔.");
    }

    /**
     * Android Auto HUD 진단 묶음: 설치 상태, nbt-aad 실행 여부, nbt-aad.env, 설정 스위치 값, 길안내 기록, 로그 3개 전체.
     * QNX 헤드유닛에 있는 명령(cat·ls·pidin·grep)만 쓰고 아무것도 바꾸지 않는다.
     */
    public String collectLogs() throws IOException {
        detectNode();
        StringBuilder b = new StringBuilder(64 * 1024);
        b.append("=== MINI Custom App Installer — Android Auto HUD 로그 수집 ===\n");
        b.append("수집 시각(휴대폰/PC): ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date())).append('\n');
        section(b, "헤드유닛", "uname -a; date; ls -l /dev/shmem/aahud* /dev/shmem/nbt-aad* 2>&1", 64 * 1024);
        section(b, "nbt-aad 프로세스", "pidin 2>/dev/null | grep -i nbt-aad", 32 * 1024);
        section(b, "설치 파일", "ls -l /var/opt/aahud " + RW_MENU + " 2>&1", 32 * 1024);
        section(b, "nbt-aad.env (수동 설치 /opt/aa)", "cat /opt/aa/nbt-aad.env 2>&1", 32 * 1024);
        section(b, "nbt-aad.env (NBTApps 패키지)", "cat /var/opt/nbtapp/data/com.github.sq00ky.android-auto/nbt-aad.env 2>&1", 32 * 1024);
        section(b, "AA HUD 설정 스위치 (" + SW + ")",
                "if [ -d " + SW + " ]; then for f in " + SW + "/*; do case $f in *.bin|*.zip|*.so) echo \"$f (바이너리)\";; "
                        + "*) v=$(cat \"$f\" 2>/dev/null); echo \"${f##*/} = $v\";; esac; done; else echo '설정 폴더 없음'; fi", 64 * 1024);
        // AA Wide View 1.2.0: the Android Auto screen reader (센터 화면을 1초마다 읽어 카메라 경고)
        section(b, "AA 화면 리더 결과 /dev/shmem/aahud-screencam", "cat /dev/shmem/aahud-screencam 2>&1; ls -l /dev/shmem/aahud-screen.yuv 2>&1", 8 * 1024);
        section(b, "AA 화면 리더 기록 (scam:)", "grep 'scam' /dev/shmem/aahud-rghook.log 2>&1 | tail -n 300", 64 * 1024);
        section(b, "길안내 기록 /dev/shmem/aahud-routeguidance", "cat /dev/shmem/aahud-routeguidance 2>&1", 16 * 1024);
        section(b, "AA HUD 그리기 로그 /dev/shmem/aahud.log", "cat /dev/shmem/aahud.log 2>&1", 2 * 1024 * 1024);
        // 12/23(실차: HUD 만 계속 깜빡임, 원인 로그가 빠져 있었음): 그림 쪽(nbt-aad 안 Wide View)과 HUD 서비스(clusterhud)의 로그·설정·생존 여부
        section(b, "Wide View 그림 로그 /dev/shmem/aahud-rghook.log", "cat /dev/shmem/aahud-rghook.log 2>&1", 1024 * 1024);
        section(b, "HUD 서비스 로그 /dev/shmem/clusterhud.log", "cat /dev/shmem/clusterhud.log 2>&1", 1024 * 1024);
        section(b, "HUD 서비스 상태", "echo \"pid: $(cat /dev/shmem/clusterhud-pid 2>&1)\"; pidin 2>/dev/null | grep 'bin/cat'; "
                + "for d in /var/opt/aahud /var/opt/hmi/data/rw/clusterhud; do echo \"[$d]\"; ls -l $d 2>&1; "
                + "for f in $d/clusterhud.version $d/version $d/prefs/* $d/state/*; do [ -f \"$f\" ] && echo \"$f = $(cat \"$f\" 2>/dev/null)\"; done; done; "
                + "cat /dev/shmem/aahud-hudsetup /dev/shmem/aahud-wvowner /dev/shmem/aahud-wvstart 2>&1", 64 * 1024);
        section(b, "NBT-AAD 앱 로그 /dev/shmem/nbt-aad-app.log", "cat /dev/shmem/nbt-aad-app.log 2>&1", 1024 * 1024);
        section(b, "nbt-aad 로그 /dev/shmem/nbt-aad.log", "cat /dev/shmem/nbt-aad.log 2>&1", 3 * 1024 * 1024);
        section(b, "시스템 로그: HUD 서비스·비정상 종료", "sloginfo 2>&1 | grep -iE 'clusterhud|nbt-aad|SIGSEGV|SIGBUS|SIGABRT|terminat'", 128 * 1024);
        b.append("\n=== 끝 ===\n");
        return b.toString();
    }

    private static final String RW_MENU = "/var/opt/hmi/data/rw/Plugins/AaHudMenu";

    /**
     * AA Wide View 1.2.0 화면 리더가 RAM 에 남긴 AA 화면 그림(/dev/shmem/aahud-screen.yuv, 24 MB 마다 .old 로 돌려 최대 48 MB: 경고 앞뒤·빨강이 많은데 못 읽은
     * 장면·30초마다 한 장, 메뉴 'AA 화면 전체 녹화'를 켜면 전부). 없으면 null.
     */
    public byte[] fetchScreenRecording() throws IOException {
        detectNode();
        // 12/29 (AA Wide View 1.1.14): 리더가 aahud-screen.yuv 와 .old 두 파일을 번갈아 씀(가득 차면 다른 쪽을 비우고 이어 씀).
        // 어느 쪽이 먼저인지는 정해져 있지 않아 첫 그림의 시각(머리글 "AAS1 w h ms")으로 앞뒤를 정해 한 파일로 붙임.
        // (1.1.12/1.1.13 은 .old 로 rename 했는데 QNX /dev/shmem 에선 rename 이 안 돼 .old 가 생기지 않았다.)
        byte[] a = fetchOmapSnapshot("/dev/shmem/aahud-screen.yuv", "AA 화면 녹화");
        byte[] b = fetchOmapSnapshot("/dev/shmem/aahud-screen.yuv.old", "AA 화면 녹화 (두 번째 파일)");
        return joinRecordings(a, b);
    }

    /** 두 녹화 파일을 첫 그림 시각 순으로 붙임. 한쪽만 있으면 그쪽. */
    static byte[] joinRecordings(byte[] a, byte[] b) {
        if (a == null || a.length == 0) return (b == null || b.length == 0) ? null : b;
        if (b == null || b.length == 0) return a;
        long ta = firstPictureMs(a), tb = firstPictureMs(b);
        byte[] first = a, second = b;
        if (tb >= 0 && (ta < 0 || tb < ta)) { first = b; second = a; }
        byte[] j = new byte[first.length + second.length];
        System.arraycopy(first, 0, j, 0, first.length);
        System.arraycopy(second, 0, j, first.length, second.length);
        return j;
    }

    /** 녹화 첫 머리글 "AAS1 <w> <h> <ms> ..." 의 ms, 없으면 -1. */
    static long firstPictureMs(byte[] d) {
        if (d.length < 32) return -1;
        String[] p = new String(d, 0, 32, java.nio.charset.StandardCharsets.US_ASCII).trim().split("\\s+");
        if (p.length < 4 || !p[0].equals("AAS1")) return -1;
        try { return Long.parseLong(p[3]); } catch (NumberFormatException e) { return -1; }
    }

    /** 메뉴 'AA 화면 전체 녹화 (로그용)'과 같은 스위치(screen_probe): 켜면 리더가 읽는 그림(1초마다)을 전부 남김. */
    public void screenRecordAll(boolean on) throws IOException {
        detectNode();
        HuShell.Result r = omap("test -d " + SW + " || { echo '@nosw'; exit 1; }; " + (on ? ": > " : "rm -f ") + SW + "/screen_probe && echo '@ok'", 60000);
        if (utf8(r).contains("@nosw")) throw new IOException("설정 폴더(" + SW + ")가 없습니다 — 먼저 Android Auto HUD 를 설치하세요.");
        if (!utf8(r).contains("@ok")) throw new IOException("screen_probe 쓰기 실패: " + utf8(r));
        say(on ? "AA 화면 전체 녹화 켬 — 1초마다 한 장(RAM 24 MB 마다 .old 로 돌려 ~48 MB 보관). 문제 장면 뒤 '로그 가져오기'." : "AA 화면 전체 녹화 끔(경고 앞뒤·30초마다 한 장만).");
    }

    /** 한 구역: 명령 출력(NUL 은 빼고), 너무 길면 끝부분만. */
    private void section(StringBuilder b, String title, String cmd, int cap) {
        b.append("\n----- ").append(title).append(" -----\n");
        try {
            HuShell.Result r = omap(cmd, 180000);
            String s = utf8(r).replace("\u0000", "");
            if (s.length() > cap) {
                b.append("(앞부분 ").append(String.format("%,d", s.length() - cap)).append("자 생략 — 끝 ").append(String.format("%,d", cap)).append("자)\n");
                s = s.substring(s.length() - cap);
            }
            b.append(s.isEmpty() ? "(비어 있음)\n" : s);
            if (!s.endsWith("\n")) b.append('\n');
        } catch (IOException e) {
            b.append("(읽기 실패: ").append(e.getMessage()).append(")\n");
        }
    }

    public boolean reboot() throws IOException {
        return new InstallEngine(hu, null, log).reboot();
    }

    // ------------------------------------------------------------------ 내부

    /** payload 필수 파일 확인(워크플로 assemble 과 동일 집합). */
    public static void validate(File dir) throws IOException {
        String[] top = { "libaahud.so", "install.sh" };
        for (String f : top)
            if (!new File(dir, f).isFile()) throw new IOException("payload 에 " + f + " 가 없습니다.");
        File menu = new File(dir, "AaHudMenu");
        for (String f : new String[]{ "AaHudMenu.manifest", "AaHudMenu.xml", "AaHudMenu_ALL_Texts.zip", "libAaHudMenu.so" })
            if (!new File(menu, f).isFile()) throw new IOException("payload 에 iDrive 메뉴(AaHudMenu/" + f + ")가 없습니다.");
    }

    /** payload 전체(iDrive 메뉴 포함)를 STAGE 아래로 업로드. install.sh 는 AADIR=STAGE 로 이걸 읽는다. */
    private void stage() throws IOException {
        say("업로드 폴더 준비: " + STAGE);
        HuShell.Result mk = omap("rm -rf " + STAGE + "; mkdir -p " + STAGE + "/AaHudMenu");
        if (!mk.ok()) throw new IOException(STAGE + " 를 만들 수 없습니다: " + utf8(mk));
        for (File f : listFiles(dir)) {
            String rel = dir.toPath().relativize(f.toPath()).toString().replace('\\', '/');
            if (rel.startsWith("aatile/")) continue;   // 홈 화면 타일은 tile() 이 따로 올린다(V0.5.16~: 하위 폴더가 있어 여기선 안 만듦)
            send(read(f), STAGE + "/" + rel, rel, f.getName().endsWith(".so") || f.getName().endsWith(".zip"));
        }
        say("업로드 및 검증 완료 — 모든 파일이 원본과 일치합니다.");
    }

    private static List<File> listFiles(File root) {
        List<File> out = new ArrayList<>();
        collect(root, out);
        return out;
    }
    private static void collect(File d, List<File> out) {
        File[] kids = d.listFiles();
        if (kids == null) return;
        // File.listFiles() 순서는 OS/파일시스템마다 달라 업로드 순서가 비결정적이 된다.
        // 이름순으로 정렬해 어느 환경에서나 같은 순서로 올린다(기록 시험 재현성).
        java.util.Arrays.sort(kids, (a, b) -> a.getName().compareTo(b.getName()));
        for (File k : kids) { if (k.isDirectory()) collect(k, out); else out.add(k); }
    }

    private boolean runScript(String action, String label) throws IOException {
        say("헤드유닛에서 안드로이드 오토 HUD " + label + " 실행 중…");
        // install.sh: #!/bin/ksh, S=${AADIR:-...}. AADIR 로 STAGE 를 가리키게 해서 메뉴 플러그인까지 같은 폴더에서 읽게 한다.
        HuShell.Result run = omap("AADIR=" + STAGE + " /bin/ksh " + STAGE + "/install.sh " + action);
        for (String ln : utf8(run).split("\n")) if (!ln.isEmpty()) say("  │ " + ln);
        boolean ok = run.ok();
        try { omap("rm -rf " + STAGE); } catch (Exception ignored) {}   // 업로드 폴더는 실행 뒤 바로 정리(USB/저장 공간)
        if (!ok) say(label + "이(가) 끝까지 되지 않았습니다 (코드 " + run.exit + "). 위 로그를 확인하세요.");
        return ok;
    }

    /** 업로드 후 바이트 재검증(다른 엔진과 같은 방식). */
    private void send(byte[] data, String remotePath, String label, boolean verbose) throws IOException {
        if (verbose) say("업로드: " + label + " (" + String.format("%,d", data.length) + " 바이트)");
        sendVerified(data, remotePath, label, 300000);
    }
    private static byte[] read(File f) throws IOException { return Files.readAllBytes(f.toPath()); }
}
