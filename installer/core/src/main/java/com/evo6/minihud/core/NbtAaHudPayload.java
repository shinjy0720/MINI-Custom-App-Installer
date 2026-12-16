package com.evo6.minihud.core;

import java.io.File;
import java.io.IOException;

/**
 * "NBT EVO Android Auto HUD"(nbt-aahud) payload 받기 + 캐시. 안드로이드·PC 공용.
 *
 * 우리 저장소의 nbt-aahud- 프리릴리스 zip(mini-nbt-aahud-payload-V&lt;버전&gt;.zip):
 *   nbtaahud/
 *     libaahud.so         ← nbt-aad 에 LD_PRELOAD(nbt-aad.env): AA 길안내 읽기 + HUD 그리기(hud.h AA 사본)
 *     install.sh          ← 헤드유닛에서 설치/제거/상태(nbt-aad 바이너리는 건드리지 않음)
 *     AaHudMenu/          ← iDrive Connected 메뉴 'AA HUD 고급설정'(설정은 rw/aahudmenu 에 따로)
 *     cameras.bin  README.md  NOTICE.txt  VERSION.txt
 * NbtAaHudInstallEngine 은 nbtaahud/ 폴더(File)를 받는다.
 */
public final class NbtAaHudPayload {

    private NbtAaHudPayload() {}

    private static File dir(Ota.Release r, File cacheRoot) { return new File(cacheRoot, "NBTAAHUD_" + AaPayload.safe(r.tag)); }

    public static boolean isCached(Ota.Release r, File cacheRoot) {
        return new File(dir(r, cacheRoot), ".done").isFile();
    }

    /** 선택 릴리스의 payload 를 cacheRoot/NBTAAHUD_&lt;태그&gt;/ 에 받아(있으면 재사용) 검증하고 nbtaahud/ 폴더를 돌려준다. */
    public static File ensure(Ota.Release r, File cacheRoot, Ota.Log log) throws IOException {
        if (r.payloadUrl == null)
            throw new IOException("이 릴리스에 설치 zip(mini-nbt-aahud-payload-…zip)이 없습니다. 다른 버전을 고르세요.");
        File base = dir(r, cacheRoot), done = new File(base, ".done"), unz = new File(base, "u");
        if (!done.isFile() || !unz.isDirectory()) {
            AaPayload.deleteRec(base);
            if (!base.mkdirs() && !base.isDirectory()) throw new IOException("폴더를 만들 수 없습니다: " + base);
            say(log, "NBT Android Auto HUD 다운로드: " + r.tag);
            byte[] zip = Ota.download(r, log);      // sha256(자산) 또는 SHA256SUMS.txt 로 검증
            Ota.unzipTo(zip, unz, log);
            //noinspection ResultOfMethodCallIgnored
            done.createNewFile();
        } else {
            say(log, "캐시 사용: " + r.tag + " (다운로드 생략)");
        }
        File d = find(unz);
        if (d == null) throw new IOException("payload 에 nbtaahud/ 폴더가 없습니다.");
        NbtAaHudInstallEngine.validate(d);
        return d;
    }

    /**
     * 받아 둔 payload 중 가장 높은 버전의 nbtaahud/ 폴더(없으면 null). 인터넷이 없을 때(휴대폰이 OBD Wi-Fi 에만 붙음) 상태확인·제거·
     * 메뉴 끄기는 이것으로 한다 — install.sh 가 하는 정리는 버전과 상관없이 같다.
     */
    public static File latestCached(File cacheRoot) { return latestCached(cacheRoot, null); }

    /** 위와 같되 태그가 tagPrefix 로 시작하는 것만(기존 nbt-aahud- / Wide View aawide- 를 섞지 않게). null 이면 전부. */
    public static File latestCached(File cacheRoot, String tagPrefix) {
        File[] ds = cacheRoot == null ? null : cacheRoot.listFiles();
        if (ds == null) return null;
        File best = null; long bestV = -1;
        for (File d : ds) {
            if (!d.isDirectory() || !d.getName().startsWith("NBTAAHUD_") || !new File(d, ".done").isFile()) continue;
            if (tagPrefix != null && !d.getName().startsWith("NBTAAHUD_" + AaPayload.safe(tagPrefix))) continue;
            File n = find(new File(d, "u"));
            if (n == null || !new File(n, "install.sh").isFile()) continue;
            long v = versionOf(d.getName());
            if (v > bestV) { bestV = v; best = n; }
        }
        return best;
    }

    /** "NBTAAHUD_nbt-aahud-V0.4.3-26a3e43" → 0.4.3 를 비교용 숫자로(못 읽으면 0). */
    static long versionOf(String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("V(\\d+)\\.(\\d+)\\.(\\d+)").matcher(name);
        if (!m.find()) return 0;
        return Long.parseLong(m.group(1)) * 1_000_000L + Long.parseLong(m.group(2)) * 1_000L + Long.parseLong(m.group(3));
    }

    /** install.sh 가 있는 nbtaahud 폴더(최대 2단계 아래). */
    static File find(File root) {
        File direct = new File(root, "nbtaahud");
        if (new File(direct, "install.sh").isFile()) return direct;
        if (new File(root, "install.sh").isFile() && new File(root, "libaahud.so").isFile()) return root;
        File[] kids = root.listFiles();
        if (kids != null) for (File k : kids) {
            if (!k.isDirectory()) continue;
            File n = new File(k, "nbtaahud");
            if (new File(n, "install.sh").isFile()) return n;
        }
        return null;
    }

    private static void say(Ota.Log log, String s) { if (log != null) log.line(s); }
}
