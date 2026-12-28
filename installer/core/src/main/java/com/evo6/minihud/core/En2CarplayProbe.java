package com.evo6.minihud.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * EntryNav2 순정 CarPlay 엔진 조사(읽기 전용) — 우리 CarPlay 연결 프로그램(길안내 다시 요청 + 화면 읽기)을 만들기 전에 차에서 알아야 할 것:
 *   1. /usr/local/bin/CARPLAY 프로세스: 명령줄, LD_PRELOAD, 스레드 이름, 열린 파일(소켓·장치), 실린 라이브러리
 *   2. 라이브러리마다 밖에서 부를 수 있는 함수 이름(ELF .dynsym) — 길안내 시작/멈춤, iAP2, 영상(H.264)·디코더·화면 관련만 골라서
 *   3. 장치(/dev 의 영상·디코더·화면), 도구(od, readelf, gst-inspect …)
 * 차에는 아무것도 쓰지 않는다(조각을 /tmp 에 잠깐 두지도 않음). 라이브러리 파일 자체는 받지 않고, 섹션 표와 심볼 표 구간만 읽어
 * 함수 이름만 텍스트로 남긴다.
 */
public final class En2CarplayProbe extends HuEngine {

    private static final String BIN = "/usr/local/bin/CARPLAY";
    /** 이 이름이 들어간 함수만 남긴다(대소문자 무시). ICinemoIAP_… 와 Cinemo… 는 전부. */
    private static final Pattern KEEP = Pattern.compile(
            "(?i)routeguid|rgd|iap2?|carplay|airplay|video|h264|h\\.264|avc|nal|decod|frame|sink|surface|screen|render|stream"
                    + "|display|egl|gst|omx|vpu|codec|buffer|layer|wayland|drm|fb|stop|start|session|cinemo|nme");
    private static final int MAX_NAMES_PER_LIB = 1500;
    private static final long MAX_TABLE = 8L * 1024 * 1024;   // 심볼·문자열 표 한 개 상한

    public En2CarplayProbe(ShellExec hu, Log log) { super(hu, log, 120000); }

    public String probe() throws IOException {
        StringBuilder b = new StringBuilder(256 * 1024);
        b.append("=== MINI Custom App Installer — EntryNav2 순정 CarPlay 엔진 조사 (읽기만 함) ===\n");
        b.append("수집 시각(휴대폰/PC): ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date())).append('\n');
        String uname = text(run("uname -a; head -n 3 /etc/version 2>/dev/null; true"));
        b.append(uname);
        if (!uname.contains("Linux")) b.append("(리눅스가 아님: EntryNav2 가 아닐 수 있음)\n");

        String pid = text(run("pidof CARPLAY 2>/dev/null | cut -d' ' -f1; true")).trim();
        section(b, "CARPLAY 프로세스", "echo \"pid=" + pid + "\"; ls -l " + BIN + " 2>&1; "
                + (pid.isEmpty() ? "echo '(CARPLAY 가 안 돎: 폰을 연결한 상태에서 다시 눌러 주세요)'"
                : "P=/proc/" + pid + "; tr '\\0' ' ' < $P/cmdline; echo; tr '\\0' '\\n' < $P/environ 2>/dev/null | grep -i '^LD_'; "
                + "grep -E '^(VmRSS|Threads)' $P/status; echo '## 스레드'; for t in $P/task/*; do printf '%s ' \"$(cat $t/comm 2>/dev/null)\"; done; echo; "
                + "echo '## 열린 파일'; ls -l $P/fd 2>/dev/null | sed 's/.*[0-9] \\([0-9]* ->\\)/\\1/' | grep -v ' -> /dev/null$' | head -n 200"), 64 * 1024);
        section(b, "도구", "for t in od hexdump readelf nm objdump strings strace gst-inspect-1.0 gst-launch-1.0 ldd; do "
                + "command -v $t >/dev/null 2>&1 && echo \"$t: 있음\" || echo \"$t: 없음\"; done", 4 * 1024);
        section(b, "장치 (영상·디코더·화면)", "ls -l /dev 2>/dev/null | grep -iE 'video|vpu|mxc|fb|dri|ipu|gpu|galcore|v4l|media|dsp|ivi|wl' | head -n 80; "
                + "ls /dev/dri 2>/dev/null; true", 16 * 1024);
        section(b, "GStreamer·영상 라이브러리 위치", "ls /usr/lib/gstreamer-1.0 /usr/local/lib/gstreamer-1.0 2>/dev/null | head -n 80; "
                + "ls " + "/usr/local/lib 2>/dev/null | grep -iE 'nme|cinemo|carplay|airplay|video|h264|avc|vpu|omx|gst|egl|wayland' | head -n 80; true", 16 * 1024);

        String aad = text(run("pidof entry-aad.orig entry-aad 2>/dev/null | tr ' ' '\\n' | head -n 1; true")).trim();
        section(b, "Android Auto 프로세스 (entry-aad)", aad.isEmpty() ? "echo '(안 돎: AA 를 연결하면 나옴)'"
                : "P=/proc/" + aad + "; tr '\\0' ' ' < $P/cmdline; echo; tr '\\0' '\\n' < $P/environ 2>/dev/null | grep -i '^LD_'; "
                + "awk '$6 ~ /\\.so/ {print $6}' $P/maps 2>/dev/null | sort -u", 16 * 1024);
        section(b, "화면 구성 (LayerManagerControl)", "L=$(command -v LayerManagerControl || echo /usr/bin/LayerManagerControl); "
                + "$L get screens 2>&1 | head -n 20; $L get scene 2>&1 | head -n 300; "
                + "for f in name virtual_size bits_per_pixel stride; do echo \"fb0 $f: $(cat /sys/class/graphics/fb0/$f 2>/dev/null)\"; done", 64 * 1024);

        List<String> libs = new ArrayList<>();
        libs.add(BIN);
        if (!pid.isEmpty()) {
            String maps = text(run("awk '$6 ~ /\\.so/ || $6 ~ /CARPLAY/ {print $6}' /proc/" + pid + "/maps 2>/dev/null | sort -u; true"));
            for (String l : maps.split("\n")) { l = l.trim(); if (l.startsWith("/") && !libs.contains(l)) libs.add(l); }
        } else {
            String ls = text(run("ls /usr/local/lib/libNme*.so* /usr/local/lib/libCinemo*.so* 2>/dev/null; true"));
            for (String l : ls.split("\n")) { l = l.trim(); if (l.startsWith("/") && !libs.contains(l)) libs.add(l); }
        }
        b.append("\n----- 실린 라이브러리 (").append(libs.size()).append("개) -----\n");
        for (String l : libs) b.append(l).append('\n');

        for (String lib : libs) {
            if (isSystemLib(lib)) continue;   // libc·libstdc++ 같은 시스템 라이브러리는 이름만
            b.append("\n----- 함수 이름: ").append(lib).append(" -----\n");
            try {
                b.append(symbols(lib));
            } catch (IOException e) {
                b.append("(읽기 실패: ").append(e.getMessage()).append(")\n");
            }
        }
        b.append("\n=== 끝 ===\n");
        return b.toString();
    }

    /**
     * 화면 캡처 시험: 지금 화면을 세 가지 길로 떠 본다 — LayerManagerControl 의 화면(screen) 덤프, 보이는 큰 surface 덤프(CarPlay·AA 가
     * 그리는 칸), /dev/fb0 그대로. 각각 걸린 시간을 적고, 파일은 /tmp(RAM)에 잠깐 만들었다가 받은 뒤 지운다. 이름 → 내용.
     * "capture-test.txt" 에 결과 요약.
     */
    public java.util.Map<String, byte[]> captureTest() throws IOException {
        java.util.Map<String, byte[]> out = new java.util.LinkedHashMap<>();
        StringBuilder b = new StringBuilder();
        b.append("=== EntryNav2 화면 캡처 시험 ===\n");
        b.append("수집 시각(휴대폰/PC): ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date())).append('\n');
        String L = text(run("command -v LayerManagerControl || { [ -x /usr/bin/LayerManagerControl ] && echo /usr/bin/LayerManagerControl; }; true")).trim();
        b.append("LayerManagerControl: ").append(L.isEmpty() ? "없음" : L).append('\n');
        String screens = L.isEmpty() ? "" : text(run(L + " get screens 2>&1; true"));
        String scene = L.isEmpty() ? "" : text(run(L + " get scene 2>&1; true"));
        b.append("\n--- get screens ---\n").append(screens).append("\n--- get scene ---\n").append(scene.length() > 60000 ? scene.substring(0, 60000) : scene).append('\n');
        run("rm -f /tmp/.en2cap-*; true");
        try {
            if (!L.isEmpty()) {
                java.util.List<String> ids = new java.util.ArrayList<>();
                java.util.regex.Matcher m = Pattern.compile("(?i)screen\\s*(?:id)?\\s*[:=]?\\s*(\\d+)").matcher(screens);
                while (m.find() && ids.size() < 3) if (!ids.contains(m.group(1))) ids.add(m.group(1));
                if (ids.isEmpty()) ids.add("0");
                for (String id : ids) grab(b, out, "screen" + id + ".bmp", L + " dump screen " + id + " to /tmp/.en2cap-screen" + id + ".bmp", "/tmp/.en2cap-screen" + id + ".bmp");
                for (String id : surfaces(scene)) grab(b, out, "surface-" + id + ".bmp", L + " dump surface " + id + " to /tmp/.en2cap-surf" + id + ".bmp", "/tmp/.en2cap-surf" + id + ".bmp");
            }
            String fb = text(run("for f in virtual_size bits_per_pixel stride; do printf '%s ' \"$(cat /sys/class/graphics/fb0/$f 2>/dev/null)\"; done; true")).trim();
            b.append("\nfb0 (virtual_size bpp stride): ").append(fb).append('\n');
            grab(b, out, "fb0-" + fb.replace(',', 'x').replace(' ', '_') + ".raw", "cat /dev/fb0 > /tmp/.en2cap-fb0.raw 2>/dev/null; true", "/tmp/.en2cap-fb0.raw");
        } finally {
            run("rm -f /tmp/.en2cap-*; true");
        }
        b.append("\n=== 끝 ===\n");
        java.util.Map<String, byte[]> all = new java.util.LinkedHashMap<>();
        all.put("capture-test.txt", b.toString().getBytes(StandardCharsets.UTF_8));
        all.putAll(out);
        return all;
    }

    /** get scene 에서 보이는(visibility 1) surface id, 큰 것부터 최대 4개. 모양을 모르면 surface 숫자만 최대 4개. */
    static java.util.List<String> surfaces(String scene) {
        java.util.List<String> ids = new java.util.ArrayList<>();
        java.util.List<long[]> vis = new java.util.ArrayList<>();
        String[] parts = scene.split("(?i)(?=\\bsurface\\s+\\d+)");
        for (String p : parts) {
            java.util.regex.Matcher id = Pattern.compile("(?i)^surface\\s+(\\d+)").matcher(p.trim());
            if (!id.find()) continue;
            boolean visible = !Pattern.compile("(?i)visibility\\s*[:=]\\s*0\\b").matcher(p).find();
            long area = 0;
            java.util.regex.Matcher wh = Pattern.compile("(?i)destination region:?\\s*x\\s*=\\s*-?\\d+,\\s*y\\s*=\\s*-?\\d+,\\s*w\\s*=\\s*(\\d+),\\s*h\\s*=\\s*(\\d+)").matcher(p);
            if (wh.find()) area = Long.parseLong(wh.group(1)) * Long.parseLong(wh.group(2));
            if (visible) vis.add(new long[] { Long.parseLong(id.group(1)), area });
        }
        vis.sort((x, y) -> Long.compare(y[1], x[1]));
        for (long[] v : vis) if (ids.size() < 4) ids.add(Long.toString(v[0]));
        return ids;
    }

    private void grab(StringBuilder b, java.util.Map<String, byte[]> out, String name, String cmd, String file) {
        long t0 = System.currentTimeMillis();
        try {
            HuShell.Result r = exec("a=$(cut -d' ' -f1 /proc/uptime); { " + cmd + "; } 2>&1; z=$(cut -d' ' -f1 /proc/uptime); echo \"@t $a $z\"", 30000);
            long ms = System.currentTimeMillis() - t0;
            String msg = text(r);
            java.util.regex.Matcher tm = Pattern.compile("@t ([0-9.]+) ([0-9.]+)").matcher(msg);
            String unit = "";
            if (tm.find()) {
                unit = "헤드유닛 안에서 " + Math.round((Double.parseDouble(tm.group(2)) - Double.parseDouble(tm.group(1))) * 1000) + " ms, ";
                msg = msg.substring(0, tm.start()).trim();
            }
            byte[] data = fetchOmapSnapshot(file, name);
            b.append(name).append(": ").append(unit).append("왕복 ").append(ms).append(" ms, ")
                    .append(data == null ? "파일 없음/빈 파일" : String.format("%,d", data.length) + " 바이트")
                    .append(msg.isEmpty() ? "" : " — " + (msg.length() > 300 ? msg.substring(0, 300) : msg)).append('\n');
            if (data != null) out.put(name, data);
        } catch (IOException e) {
            b.append(name).append(": 실패 (").append(e.getMessage()).append(")\n");
        }
    }

    static boolean isSystemLib(String p) {
        String n = p.substring(p.lastIndexOf('/') + 1);
        return n.matches("(ld-linux.*|libc[.-].*|libm[.-].*|libdl[.-].*|libpthread[.-].*|librt[.-].*|libstdc\\+\\+.*|libgcc_s.*|libz[.].*"
                + "|libcrypto.*|libssl.*|libgio-.*|libglib-.*|libgobject-.*|libgmodule-.*|libffi.*|libpcre.*|libsystemd.*|libudev.*|libexpat.*"
                + "|libdbus-.*|libresolv.*|libnsl.*|libutil[.-].*|libcap.*|liblzma.*|libattr.*)");
    }

    /** 파일의 [off, off+len) 를 읽는다: tail -c + head -c | od (없으면 hexdump). */
    private byte[] read(String path, long off, int len) throws IOException {
        if (len <= 0) return new byte[0];
        String cmd = "tail -c +" + (off + 1) + " " + HuShell.q(path) + " 2>/dev/null | head -c " + len
                + " | { od -An -v -tx1 2>/dev/null || hexdump -v -e '16/1 \"%02x \" \"\\n\"'; }";
        HuShell.Result res = exec(cmd, 60000 + len / 20);   // 표준출력만(오류 글자에 섞인 a-f 가 바이트로 읽히지 않게)
        byte[] out = hex(res.out == null ? "" : new String(res.out, StandardCharsets.ISO_8859_1));
        if (out.length < len) throw new IOException(path + ": " + off + "+" + len + " 중 " + out.length + "바이트만 읽힘");
        return out;
    }

    static byte[] hex(String s) {
        byte[] o = new byte[s.length() / 2 + 1];
        int n = 0, hi = -1;
        for (int i = 0; i < s.length(); i++) {
            int d = Character.digit(s.charAt(i), 16);
            if (d < 0) { hi = -1; continue; }
            if (hi < 0) hi = d;
            else { o[n++] = (byte) (hi << 4 | d); hi = -1; }
        }
        return java.util.Arrays.copyOf(o, n);
    }

    private String symbols(String path) throws IOException {
        byte[] h = read(path, 0, 52);
        return list(h, (off, len) -> read(path, off, len));
    }

    interface Reader { byte[] read(long off, int len) throws IOException; }

    /** ELF32 리틀엔디언의 .dynsym: 정의된 함수·객체 중 KEEP 에 맞는 이름, ICinemoIAP_… 와 Cinemo… 는 전부. 가져다 쓰는(정의 안 된) 것도 KEEP 에 맞으면. */
    static String list(byte[] h, Reader r) throws IOException {
        if (h.length < 52 || h[0] != 0x7f || h[1] != 'E' || h[2] != 'L' || h[3] != 'F') return "(ELF 아님)\n";
        if (h[4] != 1 || h[5] != 1) return "(32비트 리틀엔디언 ELF 가 아님: class " + h[4] + ", data " + h[5] + ")\n";
        long shoff = u32(h, 0x20);
        int shentsize = u16(h, 0x2E), shnum = u16(h, 0x30);
        if (shoff == 0 || shnum == 0 || shentsize < 40) return "(섹션 표 없음)\n";
        byte[] sh = r.read(shoff, shnum * shentsize);
        int dyn = -1;
        for (int i = 0; i < shnum; i++) if (u32(sh, i * shentsize + 4) == 11) { dyn = i; break; }   // SHT_DYNSYM
        if (dyn < 0) return "(.dynsym 없음)\n";
        long symOff = u32(sh, dyn * shentsize + 0x10), symSize = u32(sh, dyn * shentsize + 0x14);
        int link = (int) u32(sh, dyn * shentsize + 0x18);
        if (link >= shnum) return "(.dynstr 없음)\n";
        long strOff = u32(sh, link * shentsize + 0x10), strSize = u32(sh, link * shentsize + 0x14);
        if (symSize > MAX_TABLE || strSize > MAX_TABLE) return "(표가 너무 큼: " + symSize + " / " + strSize + ")\n";
        byte[] sym = r.read(symOff, (int) symSize), str = r.read(strOff, (int) strSize);
        Set<String> def = new LinkedHashSet<>(), imp = new LinkedHashSet<>();
        int total = 0;
        for (int p = 16; p + 16 <= sym.length; p += 16) {
            long name = u32(sym, p);
            int info = sym[p + 12] & 0xff, shndx = u16(sym, p + 14), type = info & 0xf;
            if (name == 0 || name >= str.length || (type != 1 && type != 2)) continue;   // OBJECT / FUNC
            String n = cstr(str, (int) name);
            total++;
            boolean all = n.startsWith("ICinemoIAP_") || n.startsWith("Cinemo");
            if (!all && !KEEP.matcher(n).find()) continue;
            (shndx == 0 ? imp : def).add(n + (type == 1 ? " (객체)" : ""));
        }
        StringBuilder o = new StringBuilder();
        o.append("정의된·가져다 쓰는 이름 전체 ").append(total).append("개, 그중 고른 것: 정의 ").append(def.size()).append(" / 가져다 씀 ").append(imp.size()).append('\n');
        int k = 0;
        for (String n : def) { if (k++ >= MAX_NAMES_PER_LIB) { o.append("(정의 ").append(def.size() - MAX_NAMES_PER_LIB).append("개 더 있음)\n"); break; } o.append("D ").append(n).append('\n'); }
        k = 0;
        for (String n : imp) { if (k++ >= MAX_NAMES_PER_LIB) { o.append("(가져다 씀 ").append(imp.size() - MAX_NAMES_PER_LIB).append("개 더 있음)\n"); break; } o.append("U ").append(n).append('\n'); }
        return o.toString();
    }

    private static long u32(byte[] b, int o) { return (b[o] & 0xffL) | (b[o + 1] & 0xffL) << 8 | (b[o + 2] & 0xffL) << 16 | (b[o + 3] & 0xffL) << 24; }
    private static int u16(byte[] b, int o) { return (b[o] & 0xff) | (b[o + 1] & 0xff) << 8; }
    private static String cstr(byte[] b, int o) {
        int e = o;
        while (e < b.length && b[e] != 0) e++;
        return new String(b, o, e - o, StandardCharsets.ISO_8859_1);
    }

    private void section(StringBuilder b, String title, String cmd, int cap) {
        b.append("\n----- ").append(title).append(" -----\n");
        try {
            String s = text(run(cmd)).replace("\u0000", "");
            if (s.length() > cap) s = s.substring(0, cap) + "\n(뒷부분 생략)";
            b.append(s.isEmpty() ? "(비어 있음)\n" : s);
            if (!s.endsWith("\n")) b.append('\n');
        } catch (IOException e) {
            b.append("(읽기 실패: ").append(e.getMessage()).append(")\n");
        }
    }
}
