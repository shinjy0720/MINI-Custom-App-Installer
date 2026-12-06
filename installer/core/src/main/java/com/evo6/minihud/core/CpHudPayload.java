package com.evo6.minihud.core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * EntryNav2 CarPlay HUD(cerary/mini-entrynav2-carplay-hud) payload 받기 + 캐시. 안드로이드·PC 공용.
 *
 * 우리 저장소의 cphud- 프리릴리스에 올라온 zip(mini-cphud-payload-&lt;sha&gt;.zip):
 * <pre>
 *   cphud/
 *     bin/
 *       hud_bridge            ← CarPlay iAP2 → EntryNav2 MOST HUD 브리지 (실행 파일)
 *       carplay-shim.so       ← CARPLAY 에 LD_PRELOAD 되어 길안내를 /tmp/carplay_rgd.sock 으로 흘려보냄
 *       apnl6-hud-shim.so     ← 중규 내비(apnl6) 관찰용 shim (원작자 과속카메라 예고 양보용, 읽기 전용)
 *       rgd_listen            ← 길안내 소켓 디코더 (검증용; hud_bridge 와 동시에 수신 불가)
 *       hud_probe             ← MOST 0x82/0x00 점검 / 8초 HUD 자체 그리기(--test-draw) (검증용)
 *     systemd/
 *       hud-bridge.service / hud-bridge-persist.service
 *       CARPLAY.service.d/{hud-shim.conf, hud-shim-persist.conf}
 *       apnl6.service.d/{hud-oem-obs.conf, hud-oem-obs-persist.conf}
 *     VERSION.txt  LICENSE  NOTICE.txt
 * </pre>
 *
 * cerary 코어를 그대로(수정 없이) 심볼 전용 스텁에 링크해 32비트 ARM 으로 크로스컴파일한 것이며,
 * 헤드유닛의 OEM 라이브러리(libvmost*)는 포함하지 않고 실행 시 /usr/local/lib 에서 찾는다.
 * PolyForm Noncommercial 1.0.0 — 무료, 판매 금지. NOTICE.txt/LICENSE 를 함께 둔다.
 *
 * 받을 때: GitHub 자산 sha256(없으면 릴리스의 SHA256SUMS.txt)로 zip 을 검증하고,
 * 안의 실행 파일 5개가 32비트 ARM ELF 인지 다시 확인한다.
 */
public final class CpHudPayload {

    /** bin/ 아래 실행 파일(헤드유닛에 올림). */
    public static final String[] BINS = {
            "hud_bridge", "carplay-shim.so", "apnl6-hud-shim.so", "rgd_listen", "hud_probe"
    };
    /** systemd/ 아래 설치 템플릿(RAM·영구 공용으로 다 들고 간다). */
    public static final String[] UNITS = {
            "hud-bridge.service", "hud-bridge-persist.service",
            "CARPLAY.service.d/hud-shim.conf", "CARPLAY.service.d/hud-shim-persist.conf",
            "apnl6.service.d/hud-oem-obs.conf", "apnl6.service.d/hud-oem-obs-persist.conf"
    };

    public final String version;              // VERSION.txt (예: cphud-409bd08)
    public final String notice;               // NOTICE.txt (크레딧 표기)
    public final Map<String, byte[]> bins;    // 이름 → 내용
    public final Map<String, String> units;   // systemd 상대 경로 → 내용

    private CpHudPayload(String version, String notice, Map<String, byte[]> bins, Map<String, String> units) {
        this.version = version; this.notice = notice; this.bins = bins; this.units = units;
    }

    public byte[] bin(String name) { return bins.get(name); }
    public String unit(String rel) { return units.get(rel); }

    private static File dir(Ota.Release r, File cacheRoot) { return new File(cacheRoot, "CPHUD_" + AaPayload.safe(r.tag)); }

    public static boolean isCached(Ota.Release r, File cacheRoot) {
        return new File(dir(r, cacheRoot), ".done").isFile();
    }

    /** 선택 릴리스의 payload 를 cacheRoot/CPHUD_&lt;태그&gt;/ 에 받아(있으면 재사용) 읽고 검증한다. */
    public static CpHudPayload ensure(Ota.Release r, File cacheRoot, Ota.Log log) throws IOException {
        if (r.payloadUrl == null) throw new IOException("이 릴리스에 설치 zip(mini-cphud-payload-…zip)이 없습니다. 다른 버전을 고르세요.");
        File base = dir(r, cacheRoot), done = new File(base, ".done"), unz = new File(base, "u");
        if (!done.isFile() || !unz.isDirectory()) {
            AaPayload.deleteRec(base);
            if (!base.mkdirs() && !base.isDirectory()) throw new IOException("폴더를 만들 수 없습니다: " + base);
            say(log, "EntryNav2 HUD 다운로드: " + r.tag);
            byte[] zip = Ota.download(r, log);          // sha256(자산) 또는 SHA256SUMS.txt 로 검증
            Ota.unzipTo(zip, unz, log);
            //noinspection ResultOfMethodCallIgnored
            done.createNewFile();
        } else {
            say(log, "캐시 사용: " + r.tag + " (다운로드 생략)");
        }
        return load(unz, log);
    }

    /** cphud/ 폴더를 찾아 읽고 검증한다. */
    static CpHudPayload load(File unzipRoot, Ota.Log log) throws IOException {
        File cp = findCphudDir(unzipRoot);
        if (cp == null) throw new IOException("payload 에 cphud/ 폴더가 없습니다.");
        File binDir = new File(cp, "bin"), sysDir = new File(cp, "systemd");

        Map<String, byte[]> bins = new LinkedHashMap<>();
        for (String name : BINS) {
            File f = new File(binDir, name);
            if (!f.isFile()) throw new IOException("설치 파일이 없습니다: bin/" + name);
            byte[] d = Files.readAllBytes(f.toPath());
            checkArmElf(name, d);
            bins.put(name, d);
        }
        Map<String, String> units = new LinkedHashMap<>();
        for (String rel : UNITS) {
            File f = new File(sysDir, rel);
            if (!f.isFile()) throw new IOException("설치 템플릿이 없습니다: systemd/" + rel);
            units.put(rel, new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        }
        String ver = readText(new File(cp, "VERSION.txt"), "cphud");
        String notice = readText(new File(cp, "NOTICE.txt"), "");
        say(log, "EntryNav2 HUD " + ver + ": 실행 파일 " + bins.size() + "개(32비트 ARM 확인) + 설치 템플릿 " + units.size() + "개");
        return new CpHudPayload(ver, notice, bins, units);
    }

    private static File findCphudDir(File root) {
        File direct = new File(root, "cphud");
        if (new File(direct, "bin").isDirectory()) return direct;
        File[] ch = root.listFiles();
        if (ch != null) for (File f : ch) if (f.isDirectory()) {
            File r = findCphudDir(f);
            if (r != null) return r;
        }
        return null;
    }

    /** 32비트 ARM(EM_ARM) ELF 인지. 헤드유닛(TI Jacinto6 Cortex-A15)에서만 실행된다. */
    private static void checkArmElf(String name, byte[] d) throws IOException {
        if (d.length < 20 || d[0] != 0x7f || d[1] != 'E' || d[2] != 'L' || d[3] != 'F')
            throw new IOException(name + " 가 ELF 실행 파일이 아닙니다.");
        boolean arm32le = d[4] == 1 && d[5] == 1 && (d[18] & 0xff) == 40 && d[19] == 0;   // ELFCLASS32, LSB, EM_ARM
        if (!arm32le) throw new IOException(name + " 가 헤드유닛용(32비트 ARM) 프로그램이 아닙니다.");
    }

    private static String readText(File f, String dflt) throws IOException {
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim() : dflt;
    }

    private static void say(Ota.Log log, String s) { if (log != null) log.line(s); }
}
