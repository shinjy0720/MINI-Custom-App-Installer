package com.evo6.minihud.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 게이지 진단 v4 (12/19): 헤드유닛에서 진단 게이트웨이(HSFZ, TCP 6801)를 찾는다.
 *
 * v3 실차 로그: gateway-ip 파일 없음, 컬렉터 auto/169.254.21.3 모두 무응답, MOST 라이브러리 없음 → 게이트웨이 주소를 모름.
 * 후보 = 헤드유닛의 이웃 주소(arp)·라우트 게이트웨이·각 망의 첫 주소. 후보마다 헤드유닛을 거쳐(SSH direct-tcpip) 6801 에 붙어
 * 읽기만 하는 UDS 0x22 F190(VIN)을 DME(0x12)·게이트웨이(0x10)에 보내 HSFZ 로 답하는지 본다. 쓰기 없음.
 */
final class GatewayScan {
    static final int PORT = 6801, TESTER = 0xF4;

    private static final Pattern IP = Pattern.compile("\\b(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\b");
    private static final Pattern INET = Pattern.compile("inet (?:alias )?(\\d+\\.\\d+\\.\\d+\\.\\d+) netmask 0x([0-9a-fA-F]{8})");

    /** 후보 주소: arp/route 출력의 주소 + ifconfig 의 각 망 첫 주소. 자기 주소·브로드캐스트·루프백·폰 Wi-Fi 망은 뺀다. */
    static List<String> candidates(String ifconfig, String arpRoute, String saved) {
        Set<String> own = new LinkedHashSet<>(), out = new LinkedHashSet<>();
        List<long[]> nets = new ArrayList<>();
        Matcher m = INET.matcher(ifconfig == null ? "" : ifconfig);
        while (m.find()) {
            long a = ip(m.group(1)), mask = Long.parseLong(m.group(2), 16);
            own.add(m.group(1));
            if ((a >>> 24) == 127 || (a >>> 16) == 0xAC10) continue;   // loopback, 172.16.x (the phone's Wi-Fi / shim)
            nets.add(new long[]{a & mask, mask});
        }
        if (saved != null && !saved.trim().isEmpty()) out.add(saved.trim());
        out.add("169.254.21.3");
        Matcher n = IP.matcher(arpRoute == null ? "" : arpRoute);
        while (n.find()) {
            String s = n.group();
            long a = ip(s);
            if (a < 0 || own.contains(s) || (a >>> 24) == 127 || (a >>> 24) == 0 || (a >>> 24) >= 224 || (a >>> 16) == 0xAC10) continue;
            boolean local = false;
            for (long[] nt : nets) if ((a & nt[1]) == nt[0] && a != (nt[0] | (~nt[1] & 0xFFFFFFFFL)) && a != nt[0]) local = true;
            if (local) out.add(s);
        }
        for (long[] nt : nets) if (nt[1] != 0xFFFF0000L && !own.contains(str(nt[0] + 1))) out.add(str(nt[0] + 1));   // first host of each small net (not the /16 link-local)
        List<String> r = new ArrayList<>(out);
        return r.size() > 32 ? r.subList(0, 32) : r;
    }

    static long ip(String s) {
        String[] p = s.split("\\.");
        if (p.length != 4) return -1;
        long v = 0;
        for (String x : p) {
            int k = Integer.parseInt(x);
            if (k > 255) return -1;
            v = (v << 8) | k;
        }
        return v;
    }

    static String str(long v) { return ((v >> 24) & 255) + "." + ((v >> 16) & 255) + "." + ((v >> 8) & 255) + "." + (v & 255); }

    /** 그냥 TCP 가 열리는지만(우회 연결 확인용). 열리면 첫 바이트(SSH 인사)도 조금 읽어 본다. */
    static String openOnly(HuShell hu, String host, int port) {
        HuShell.Tunnel t;
        try {
            t = hu.openTcp(host, port, 2500);
        } catch (IOException e) {
            String m = e.getMessage();
            return "막힘" + (m == null || m.isEmpty() ? "" : " (" + (m.length() > 80 ? m.substring(0, 80) : m) + ")");
        }
        try {
            long end = System.currentTimeMillis() + 1500;
            StringBuilder b = new StringBuilder();
            while (System.currentTimeMillis() < end && b.length() < 24) {
                if (t.in.available() > 0) {
                    int c = t.in.read();
                    if (c < 0 || c == '\n' || c == '\r') break;
                    b.append(c >= 0x20 && c < 0x7F ? (char) c : '.');
                } else try { Thread.sleep(10); } catch (InterruptedException e) { break; }
            }
            return "열림" + (b.length() > 0 ? " (" + b + ")" : "");
        } catch (IOException e) {
            return "열림";
        } finally {
            t.close();
        }
    }

    /** One candidate: "" = no TCP, else a line of what came back. ok[0] = a HSFZ answer came. */
    static String probe(HuShell hu, String host, boolean[] ok) {
        HuShell.Tunnel t = null;
        try {
            t = hu.openTcp(host, PORT, 2500);
        } catch (IOException e) {
            return "";
        }
        try {
            StringBuilder b = new StringBuilder("TCP 6801 열림");
            for (int ecu : new int[]{0x12, 0x10}) {
                String a = ask(t.in, t.out, ecu, new byte[]{0x22, (byte) 0xF1, (byte) 0x90}, 2000);
                b.append(String.format(" · %02X: ", ecu)).append(a == null ? "답 없음" : a);
                // v6: DME 가 진짜 답했을 때만(거절 HSFZ004x·ack 만은 아님 — v5 가 jacinto 자기 창구를 게이트웨이로 잘못 저장)
                if (ecu == 0x12 && a != null && (a.startsWith("VIN") || a.startsWith("UDS "))) ok[0] = true;
            }
            return b.toString();
        } catch (IOException e) {
            return "TCP 6801 열림 · 오류 " + e.getMessage();
        } finally {
            t.close();
        }
    }

    /** HSFZ request; returns a short text of the first HSFZ frame that is not the plain ack, null on silence. */
    static String ask(InputStream in, OutputStream out, int ecu, byte[] uds, int ms) throws IOException {
        byte[] f = new byte[8 + uds.length];
        int len = 2 + uds.length;
        f[0] = (byte) (len >>> 24); f[1] = (byte) (len >>> 16); f[2] = (byte) (len >>> 8); f[3] = (byte) len;
        f[4] = 0; f[5] = 1; f[6] = (byte) TESTER; f[7] = (byte) ecu;
        System.arraycopy(uds, 0, f, 8, uds.length);
        out.write(f);
        out.flush();
        long end = System.currentTimeMillis() + ms;
        boolean acked = false;
        while (true) {
            byte[] h = readN(in, 6, end);
            if (h == null) return acked ? "확인(ack)만, 답 없음" : null;
            int l = ((h[0] & 0xFF) << 24) | ((h[1] & 0xFF) << 16) | ((h[2] & 0xFF) << 8) | (h[3] & 0xFF);
            if (l < 0 || l > 70000) return "HSFZ 아닌 응답";
            byte[] p = readN(in, l, end + 2000);
            if (p == null) return "응답이 끊김";
            int ctrl = ((h[4] & 0xFF) << 8) | (h[5] & 0xFF);
            if (ctrl == 0x0002 || (ctrl == 0x0001 && p.length >= 1 && (p[0] & 0xFF) == TESTER)) { acked = true; continue; }  // ack / our echo
            if (ctrl >= 0x0040 && ctrl <= 0x0045) return String.format("게이트웨이 거절 HSFZ%04X", ctrl);
            if (ctrl == 0x0001 && p.length >= 3) {
                byte[] u = java.util.Arrays.copyOfRange(p, 2, p.length);
                if ((u[0] & 0xFF) == 0x7F && u.length >= 3 && (u[2] & 0xFF) == 0x78) { end = System.currentTimeMillis() + 5000; continue; }
                if ((u[0] & 0xFF) == 0x62 && u.length > 3) {
                    StringBuilder s = new StringBuilder("VIN ");
                    for (int i = 3; i < u.length; i++) s.append(u[i] >= 0x20 && u[i] < 0x7F ? (char) u[i] : '.');
                    return s.toString();
                }
                return "UDS " + BdcProbe.show(u);
            }
            return String.format("HSFZ ctrl %04X", ctrl);
        }
    }

    private static byte[] readN(InputStream in, int n, long end) throws IOException {
        byte[] b = new byte[n];
        int got = 0;
        while (got < n) {
            if (in.available() > 0) {
                int k = in.read(b, got, n - got);
                if (k < 0) return got == 0 ? null : null;
                got += k;
            } else {
                if (System.currentTimeMillis() > end) return null;
                try { Thread.sleep(3); } catch (InterruptedException e) { throw new IOException("멈춤", e); }
            }
        }
        return b;
    }
}
