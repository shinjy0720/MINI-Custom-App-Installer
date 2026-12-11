package com.evo6.minihud.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * NBT EVO Android Auto HUD 설치/제거 엔진.
 *
 * 구조: 프리빌드 nbt-aad 데몬에 libaahud.so 를 LD_PRELOAD 해서, 그 안의 SSL_read 를 후킹 → Android Auto
 *   채널10 길안내를 디코드 → carplay-advanced 가 읽는 /dev/shmem/carplaymenu-routeguidance 로 발행한다.
 *   그러면 (이 payload 가 함께 올리는) CarPlay HUD 렌더러가 그대로 그린다. nbt-aad 는 shadow(NBT_HUDTERM=log)
 *   로 돌려 자기 HUD 는 끈다. nbt-aad 를 재빌드하지 않고, QNX SDP 도 필요 없다(libaahud.so 는 clang freestanding).
 *
 * 자체완결: payload 가 렌더러(CarPlayMenu, carplay-advanced.sh)를 동봉하므로 CarPlay HUD 선설치가 필요 없다.
 *   실제 작업은 헤드유닛에서 install.sh(ksh)가 한다. nbt-aad 바이너리는 건드리지 않고 NBT-AAD 의 nbt-aad.env 에
 *   LD_PRELOAD/NBT_HUDTERM 두 줄만 넣고 뺀다(수동 시작·자동시작·NBT-AAD 업데이트 후에도 유지, 수동/패키지 설치 모두).
 *   렌더러는 HUD 고급설정과 공유: 없을 때만 설치하고, AA 가 설치한 경우에만 제거한다. 완전 가역(uninstall).
 *   실차 없이는 검증할 수 없다.
 */
public final class NbtAaHudInstallEngine extends HuEngine {

    /** hu-omap 업로드 폴더(작업 후 삭제하지 않음 — uninstall 도 같은 폴더의 install.sh/렌더러를 쓴다). */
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
        return runScript("install", "설치");
    }

    public boolean uninstall() throws IOException {
        if (dir == null) throw new IOException("설치 파일(payload)이 없습니다 — 제거에도 install.sh 가 필요합니다.");
        validate(dir);
        detectNode();
        stage();
        return runScript("uninstall", "제거");
    }

    /** 설치 상태(install.sh status): 적용된 NBT-AAD 설치, shim, 렌더러 소유. */
    public String status() throws IOException {
        if (dir == null) throw new IOException("설치 파일(payload)이 없습니다 — 상태확인에도 install.sh 가 필요합니다.");
        File script = new File(dir, "install.sh");
        if (!script.isFile()) throw new IOException("payload 에 install.sh 가 없습니다.");
        detectNode();
        // 상태확인은 install.sh 만 올린다(렌더러까지 올릴 필요 없음).
        HuShell.Result mk = omap("mkdir -p " + STAGE);
        if (!mk.ok()) throw new IOException(STAGE + " 를 만들 수 없습니다: " + utf8(mk));
        send(read(script), STAGE + "/install.sh", "install.sh", false);
        HuShell.Result run = omap("AADIR=" + STAGE + " /bin/ksh " + STAGE + "/install.sh status");
        return utf8(run);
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
        File rdr = new File(dir, "renderer");
        if (!new File(rdr, "carplay-advanced.sh").isFile() || !new File(rdr, "libCarPlayMenu-hud.so").isFile())
            throw new IOException("payload 에 렌더러(renderer/)가 없습니다.");
    }

    /** payload 전체(렌더러 포함)를 STAGE 아래로 업로드. install.sh 는 AADIR=STAGE 로 이걸 읽는다. */
    private void stage() throws IOException {
        say("업로드 폴더 준비: " + STAGE);
        HuShell.Result mk = omap("rm -rf " + STAGE + "; mkdir -p " + STAGE + "/renderer");
        if (!mk.ok()) throw new IOException(STAGE + " 를 만들 수 없습니다: " + utf8(mk));
        for (File f : listFiles(dir)) {
            String rel = dir.toPath().relativize(f.toPath()).toString().replace('\\', '/');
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
        // install.sh: #!/bin/ksh, S=${AADIR:-...}. AADIR 로 STAGE 를 가리키게 해서 렌더러까지 같은 폴더에서 읽게 한다.
        HuShell.Result run = omap("AADIR=" + STAGE + " /bin/ksh " + STAGE + "/install.sh " + action);
        for (String ln : utf8(run).split("\n")) if (!ln.isEmpty()) say("  │ " + ln);
        boolean ok = run.ok();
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
