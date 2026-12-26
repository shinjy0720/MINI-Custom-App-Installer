package com.evo6.minihud.core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * "EntryNav2 HUD 고급설정"(en2hud) payload 받기 + 캐시. 안드로이드·PC 공용.
 *
 * 우리 저장소의 en2hud- 프리릴리스 zip(mini-en2hud-payload-V&lt;버전&gt;.zip):
 * <pre>
 *   en2hud/
 *     bin/mini_hud     ← NBT Evo 'CarPlay HUD 고급설정'과 같은 그리기 코드(hud.h + MINI 패치)를 EntryNav2 용으로 빌드한 렌더러
 *     VERSION.txt  LICENSE  NOTICE.txt  README.md
 * </pre>
 * mini_hud 는 cerary hud_bridge 자리에서 돈다(hud-bridge.service 에 drop-in). 32비트 ARM ELF 인지 다시 확인한다.
 */
public final class En2HudPayload {

    public final String version;
    public final byte[] miniHud;
    /**
     * Wide View 판(en2wv 0.1.0-beta.3~)의 iDrive 메뉴 'CP HUD 고급설정'(MiniHudMenu): 자리별 파일 이름 → 내용.
     * 키 "connected"(NBT Evo 와 같은 커넥티드 자리), "media"(미디어 메뉴, entry-aad 자리). 없으면 비어 있음(예전 판).
     */
    public final java.util.Map<String, java.util.Map<String, byte[]>> menu;
    public static final String[] MENU_FILES = { "libMiniHudMenu.so", "MiniHudMenu.xml", "MiniHudMenu.manifest",
            "MiniHudMenu_ALL_Texts.zip", "MiniHudMenu_ALL_Images.zip" };

    /** 과속·구간단속 카메라 DB(en2hud/cameras.bin, 'ACDB'). en2wv 0.1.0-beta.8~(12/19: 차의 GPS 로 카메라 안내). 없으면 null. */
    public final byte[] cameras;

    /**
     * 12/26: 기본 패키지(cerary CarPlay HUD — CARPLAY 쪽 shim·systemd 유닛·원작 렌더러)를 같은 zip 의 cphud/ 에 넣은 판(en2wv V1.1.2~).
     * 있으면 설치 때 기본 패키지가 없거나 버전이 다르면 먼저 깐다 → Wide View 하나만 설치하면 됨. 없으면 null(예전 판).
     */
    public final CpHudPayload base;
    private En2HudPayload(String version, byte[] miniHud, java.util.Map<String, java.util.Map<String, byte[]>> menu, byte[] cameras,
                          CpHudPayload base) {
        this.version = version; this.miniHud = miniHud; this.menu = menu; this.cameras = cameras; this.base = base;
    }

    public boolean hasMenu() { return !menu.isEmpty(); }

    private static File dir(Ota.Release r, File cacheRoot) { return new File(cacheRoot, "EN2HUD_" + AaPayload.safe(r.tag)); }

    public static boolean isCached(Ota.Release r, File cacheRoot) { return new File(dir(r, cacheRoot), ".done").isFile(); }

    /** 선택 릴리스의 payload 를 cacheRoot/EN2HUD_&lt;태그&gt;/ 에 받아(있으면 재사용) 읽고 검증한다. */
    public static En2HudPayload ensure(Ota.Release r, File cacheRoot, Ota.Log log) throws IOException {
        if (r.payloadUrl == null)
            throw new IOException("이 릴리스에 설치 zip(mini-en2hud-payload-…zip)이 없습니다. 다른 버전을 고르세요.");
        File base = dir(r, cacheRoot), done = new File(base, ".done"), unz = new File(base, "u");
        if (!done.isFile() || !unz.isDirectory()) {
            AaPayload.deleteRec(base);
            if (!base.mkdirs() && !base.isDirectory()) throw new IOException("폴더를 만들 수 없습니다: " + base);
            say(log, "EntryNav2 HUD 고급설정 다운로드: " + r.tag);
            byte[] zip = Ota.download(r, log);          // sha256(자산) 또는 SHA256SUMS.txt 로 검증
            Ota.unzipTo(zip, unz, log);
            //noinspection ResultOfMethodCallIgnored
            done.createNewFile();
        } else {
            say(log, "캐시 사용: " + r.tag + " (다운로드 생략)");
        }
        return load(unz, log);
    }

    /** 받아 둔 payload 중 가장 높은 버전(없으면 null) — 인터넷 없이(OBD Wi-Fi 만) 설치·상태확인할 때. */
    public static En2HudPayload latestCached(File cacheRoot, Ota.Log log) {
        File[] ds = cacheRoot == null ? null : cacheRoot.listFiles();
        if (ds == null) return null;
        File best = null; long bestV = -1;
        for (File d : ds) {
            if (!d.isDirectory() || !d.getName().startsWith("EN2HUD_") || !new File(d, ".done").isFile()) continue;
            long v = NbtAaHudPayload.versionOf(d.getName());
            if (v > bestV) { bestV = v; best = d; }
        }
        if (best == null) return null;
        try { return load(new File(best, "u"), log); } catch (IOException e) { return null; }
    }

    static En2HudPayload load(File root, Ota.Log log) throws IOException {
        File d = find(root);
        if (d == null) throw new IOException("payload 에 en2hud/bin/mini_hud 가 없습니다.");
        byte[] b = Files.readAllBytes(new File(d, "bin/mini_hud").toPath());
        checkArmElf(b);
        File vf = new File(d, "VERSION.txt");
        String ver = vf.isFile() ? new String(Files.readAllBytes(vf.toPath()), StandardCharsets.UTF_8).trim() : "en2hud";
        java.util.Map<String, java.util.Map<String, byte[]>> menu = new java.util.LinkedHashMap<>();
        for (String place : new String[]{"connected", "media"}) {
            File md = new File(d, "menu/MiniHudMenu-" + place);
            java.util.Map<String, byte[]> files = new java.util.LinkedHashMap<>();
            for (String f : MENU_FILES) {
                File x = new File(md, f);
                if (x.isFile()) files.put(f, Files.readAllBytes(x.toPath()));
            }
            if (files.size() == MENU_FILES.length) {
                checkArmElf(files.get("libMiniHudMenu.so"));
                menu.put(place, files);
            }
        }
        File cf = new File(d, "cameras.bin");
        byte[] cam = cf.isFile() ? Files.readAllBytes(cf.toPath()) : null;
        if (cam != null && (cam.length < 64 || cam[0] != 'A' || cam[1] != 'C' || cam[2] != 'D' || cam[3] != 'B')) cam = null;  // 'ACDB' 만
        CpHudPayload base = null;
        File top = d.getParentFile() != null ? d.getParentFile() : root;   // en2hud/ 옆의 cphud/
        if (new File(top, "cphud/bin/hud_bridge").isFile()) {
            try { base = CpHudPayload.load(top, log); }
            catch (IOException e) { say(log, "같이 들어 있는 기본 패키지(cphud/)를 못 읽었습니다 — 따로 설치한 것을 씁니다: " + e.getMessage()); }
        }
        say(log, "EntryNav2 HUD 고급설정 " + ver + ": mini_hud " + (b.length / 1024) + " KB (32비트 ARM 확인)"
                + (menu.isEmpty() ? "" : ", iDrive 메뉴 플러그인 있음") + (cam == null ? "" : ", 카메라 DB " + (cam.length / 1024) + " KB")
                + (base == null ? "" : ", 기본 패키지 " + base.version + " 포함"));
        return new En2HudPayload(ver, b, menu, cam, base);
    }

    static File find(File root) {
        File direct = new File(root, "en2hud");
        if (new File(direct, "bin/mini_hud").isFile()) return direct;
        if (new File(root, "bin/mini_hud").isFile()) return root;
        File[] kids = root.listFiles();
        if (kids != null) for (File k : kids) if (k.isDirectory()) {
            File n = new File(k, "en2hud");
            if (new File(n, "bin/mini_hud").isFile()) return n;
        }
        return null;
    }

    static void checkArmElf(byte[] d) throws IOException {
        if (d.length < 20 || d[0] != 0x7f || d[1] != 'E' || d[2] != 'L' || d[3] != 'F')
            throw new IOException("mini_hud / 메뉴 플러그인이 ELF 파일이 아닙니다.");
        boolean arm32le = d[4] == 1 && d[5] == 1 && (d[18] & 0xff) == 40 && d[19] == 0;
        if (!arm32le) throw new IOException("mini_hud / 메뉴 플러그인이 헤드유닛용(32비트 ARM)이 아닙니다.");
    }

    private static void say(Ota.Log log, String s) { if (log != null) log.line(s); }
}
