package com.evo6.minihud.core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * "EntryNav2 Android Auto → 윈드실드 HUD" 브리지 payload 받기 + 캐시. 안드로이드·PC 공용.
 *
 * 우리 저장소의 aahud- 프리릴리스에 올라온 zip(mini-aahud-payload-&lt;sha&gt;.zip):
 *   aahud/
 *     bin/aa-hud-shim.so     ← entry-aad 에 LD_PRELOAD 되어 AA 길안내(0xB006) → iAP2 RGD 로 변환
 *     entry-aad.wrapper      ← /opt/aa/entry-aad 자리에 들어갈 래퍼(원본은 entry-aad.orig 로 보관)
 *     LICENSE  NOTICE.txt  VERSION.txt
 *
 * 윈드실드 렌더링(hud_bridge)은 "EntryNav2 CarPlay HUD"(cerary) payload 를 재사용한다 — 여기엔 없다.
 * shim 은 미니 커스텀 자작 코드이며 OEM/상류 바이너리를 포함하지 않는다.
 */
public final class AahudPayload {

    public static final String SHIM = "aa-hud-shim.so";
    public static final String HUD_BRIDGE = "hud_bridge";   // cerary 렌더러(동봉, 자체완결 설치용)

    public final String version;         // VERSION.txt (예: aahud-abc1234)
    public final String notice;          // NOTICE.txt
    public final byte[] shim;            // aa-hud-shim.so (32비트 ARM)
    public final byte[] hudBridge;       // hud_bridge (32비트 ARM) — 예전 aahud- 판의 렌더러, Wide View 판은 null
    public final String wrapper;         // entry-aad.wrapper (sh 스크립트)
    public final String bridgeUnitRam;     // hud-bridge.service (/tmp 실행)
    public final String bridgeUnitPersist; // hud-bridge-persist.service (/opt/hud-port 실행)
    // 단독 판(en2aawv-V1.0.1~): AA 전용 렌더러·서비스·iDrive 메뉴·카메라 DB. 없으면 null / 빈 것(V1.0.0 은 EntryNav2 Wide View 에 기댐)
    public byte[] renderer;              // bin/mini_hud_aa
    public String unit;                  // systemd/en2-aa-hud.service
    public final java.util.Map<String, byte[]> menu = new java.util.LinkedHashMap<>();   // menu/En2AaHudMenu/*
    public byte[] cameras;               // cameras.bin

    public boolean standalone() { return renderer != null; }

    private AahudPayload(String version, String notice, byte[] shim, byte[] hudBridge, String wrapper,
                         String bridgeUnitRam, String bridgeUnitPersist) {
        this.version = version; this.notice = notice; this.shim = shim; this.hudBridge = hudBridge;
        this.wrapper = wrapper; this.bridgeUnitRam = bridgeUnitRam; this.bridgeUnitPersist = bridgeUnitPersist;
    }

    private static File dir(Ota.Release r, File cacheRoot) { return new File(cacheRoot, "AAHUD_" + AaPayload.safe(r.tag)); }

    public static boolean isCached(Ota.Release r, File cacheRoot) {
        return new File(dir(r, cacheRoot), ".done").isFile();
    }

    /** 선택 릴리스의 payload 를 cacheRoot/AAHUD_&lt;태그&gt;/ 에 받아(있으면 재사용) 읽고 검증한다. */
    public static AahudPayload ensure(Ota.Release r, File cacheRoot, Ota.Log log) throws IOException {
        if (r.payloadUrl == null) throw new IOException("이 릴리스에 설치 zip(mini-en2aawv-payload-…zip)이 없습니다. 다른 버전을 고르세요.");
        File base = dir(r, cacheRoot), done = new File(base, ".done"), unz = new File(base, "u");
        if (!done.isFile() || !unz.isDirectory()) {
            AaPayload.deleteRec(base);
            if (!base.mkdirs() && !base.isDirectory()) throw new IOException("폴더를 만들 수 없습니다: " + base);
            say(log, "EntryNav2 AA HUD 다운로드: " + r.tag);
            byte[] zip = Ota.download(r, log);      // sha256(자산) 또는 SHA256SUMS.txt 로 검증
            Ota.unzipTo(zip, unz, log);
            //noinspection ResultOfMethodCallIgnored
            done.createNewFile();
        } else {
            say(log, "캐시 사용: " + r.tag + " (다운로드 생략)");
        }
        return load(unz, log);
    }

    /** aahud/ 폴더를 찾아 읽고 검증한다. */
    static AahudPayload load(File unzipRoot, Ota.Log log) throws IOException {
        File aa = findAahudDir(unzipRoot);
        if (aa == null) throw new IOException("payload 에 aahud/ 폴더가 없습니다.");
        File binDir = new File(aa, "bin");
        File shimFile = new File(binDir, SHIM);
        if (!shimFile.isFile()) throw new IOException("설치 파일이 없습니다: bin/" + SHIM);
        byte[] shim = Files.readAllBytes(shimFile.toPath());
        checkArmElf(SHIM, shim);

        // Wide View 판(en2aawv-, 2026-12-27~): 렌더러 없음 — EntryNav2 Wide View(mini_hud)가 그린다. 예전 aahud- 는 cerary hud_bridge 동봉.
        File bridgeFile = new File(binDir, HUD_BRIDGE);
        byte[] hudBridge = null;
        String unitRam = "", unitPersist = "";
        if (bridgeFile.isFile()) {
            hudBridge = Files.readAllBytes(bridgeFile.toPath());
            checkArmElf(HUD_BRIDGE, hudBridge);
            File sysDir = new File(aa, "systemd");
            unitRam = readText(new File(sysDir, "hud-bridge.service"), "");
            unitPersist = readText(new File(sysDir, "hud-bridge-persist.service"), "");
            if (unitRam.isEmpty() || unitPersist.isEmpty()) throw new IOException("systemd 유닛(hud-bridge*.service)이 없습니다.");
        }

        File wrapFile = new File(aa, "entry-aad.wrapper");
        if (!wrapFile.isFile()) throw new IOException("래퍼가 없습니다: entry-aad.wrapper");
        String wrapper = new String(Files.readAllBytes(wrapFile.toPath()), StandardCharsets.UTF_8);
        if (!wrapper.startsWith("#!")) throw new IOException("래퍼 형식이 올바르지 않습니다(#! 로 시작해야 함).");

        String ver = readText(new File(aa, "VERSION.txt"), "aahud");
        String notice = readText(new File(aa, "NOTICE.txt"), "");
        AahudPayload p = new AahudPayload(ver, notice, shim, hudBridge, wrapper, unitRam, unitPersist);
        File rf = new File(binDir, "mini_hud_aa");
        if (rf.isFile()) {   // 단독 판
            p.renderer = Files.readAllBytes(rf.toPath());
            checkArmElf("mini_hud_aa", p.renderer);
            p.unit = readText(new File(aa, "systemd/en2-aa-hud.service"), "");
            if (!p.unit.contains("ExecStart=")) throw new IOException("서비스 파일(systemd/en2-aa-hud.service)이 없습니다.");
            File md = new File(aa, "menu/En2AaHudMenu");
            File[] mf = md.listFiles();
            if (mf != null) java.util.Arrays.sort(mf);   // 같은 순서로 올리게(디렉터리 목록 순서는 파일 시스템마다 다름)
            if (mf != null) for (File f : mf) if (f.isFile()) p.menu.put(f.getName(), Files.readAllBytes(f.toPath()));
            if (!p.menu.containsKey("libEn2AaHudMenu.so") || !p.menu.containsKey("En2AaHudMenu.xml"))
                throw new IOException("iDrive 메뉴 플러그인(menu/En2AaHudMenu)이 빠졌습니다.");
            checkArmElf("libEn2AaHudMenu.so", p.menu.get("libEn2AaHudMenu.so"));
            File cf = new File(aa, "cameras.bin");
            if (cf.isFile()) p.cameras = Files.readAllBytes(cf.toPath());
        }
        say(log, "EntryNav2 AA HUD " + ver + ": shim 32비트 ARM 확인 + 래퍼"
                + (p.standalone() ? " + AA 전용 렌더러·서비스·iDrive 메뉴 " + p.menu.size() + "개 파일" + (p.cameras != null ? " + 카메라 DB" : "")
                   : hudBridge != null ? " + 렌더러(hud_bridge, 예전 판)" : " (그리기는 EntryNav2 Wide View)"));
        return p;
    }

    private static File findAahudDir(File root) {
        File direct = new File(root, "aahud");
        if (new File(direct, "bin").isDirectory()) return direct;
        File[] ch = root.listFiles();
        if (ch != null) for (File f : ch) if (f.isDirectory()) {
            File r = findAahudDir(f);
            if (r != null) return r;
        }
        return null;
    }

    /** 32비트 ARM(EM_ARM) ELF 인지. 헤드유닛(TI Jacinto6 Cortex-A15)에서만 실행된다. */
    private static void checkArmElf(String name, byte[] d) throws IOException {
        if (d.length < 20 || d[0] != 0x7f || d[1] != 'E' || d[2] != 'L' || d[3] != 'F')
            throw new IOException(name + " 가 ELF 가 아닙니다.");
        boolean arm32le = d[4] == 1 && d[5] == 1 && (d[18] & 0xff) == 40 && d[19] == 0;   // ELFCLASS32, LSB, EM_ARM
        if (!arm32le) throw new IOException(name + " 가 헤드유닛용(32비트 ARM) 프로그램이 아닙니다.");
    }

    private static String readText(File f, String dflt) throws IOException {
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim() : dflt;
    }

    private static void say(Ota.Log log, String s) { if (log != null) log.line(s); }
}
