package com.evo6.minihud.desktop;

import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 데스크톱용 네트워크 유틸. PC는 어댑터 바인딩이 필요 없어 일반 소켓만 쓴다. */
final class DesktopNet {
    private DesktopNet() {}

    static final String HU_LINK_LOCAL_PREFIX = "169.254.199.";
    static final int MODE_WIRED = 0, MODE_WIRELESS = 1;

    /** 유선일 때 묶을 로컬 주소(ENET 어댑터). 테더링과 같은 대역이 겹쳐도 차 쪽으로 보내려고 바인딩한다. null=바인딩 안 함. */
    static volatile InetAddress BIND;

    /** 유선이면 ENET(비무선) 인터페이스의 IPv4 에 바인딩 설정, 무선이면 해제. 고른 주소를 돌려준다(없으면 null). */
    static InetAddress setBindForMode(int mode) {
        if (mode != MODE_WIRED) { BIND = null; return null; }
        InetAddress best = null;
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || isWireless(ni)) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address)) continue;
                    if (best == null) best = a;
                    // 실주소(192.168·10·172 등)를 링크로컬보다 우선(차 ENET 이 DHCP 주소를 받는 경우가 있음)
                    if (!a.getHostAddress().startsWith("169.254.")) best = a;
                }
            }
        } catch (Exception ignored) {}
        BIND = best;
        return best;
    }

    /** "192.168.1.23" → "192.168.1." */
    static String prefixOf(String ip) {
        String[] p = ip.split("\\.");
        if (p.length < 4) return null;
        return p[0] + "." + p[1] + "." + p[2] + ".";
    }

    /** SSH 식별 문자열(접속 직후 서버가 보냄). 못 읽으면 "". */
    static String banner(java.net.Socket s, int timeoutMs) {
        try {
            s.setSoTimeout(timeoutMs);
            java.io.InputStream in = s.getInputStream();
            StringBuilder b = new StringBuilder();
            int c;
            while (b.length() < 200 && (c = in.read()) >= 0) {
                if (c == '\n') break;
                if (c >= 0x20 && c < 0x7f) b.append((char) c);
            }
            return b.toString().trim();
        } catch (IOException e) { return ""; }
    }

    static boolean looksLikeOtherDevice(String banner) {
        String b = banner.toLowerCase(java.util.Locale.ROOT);
        return b.contains("ubuntu") || b.contains("debian") || b.contains("raspbian") || b.contains("synology")
                || b.contains("windows") || b.contains("freebsd") || b.contains("openwrt");
    }

    /** 대역들의 .1~.254 port 를 동시에 두드려 열린 호스트를 찾는다(169.254.199.x 우선). */
    static java.util.LinkedHashMap<String, String> scan(List<String> prefixes, List<String> exclude,
                                                        int port, int timeoutMs) throws InterruptedException {
        final java.util.Map<String, String> open = new java.util.concurrent.ConcurrentHashMap<>();
        java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newFixedThreadPool(64);
        for (String p : prefixes) for (int i = 1; i <= 254; i++) {
            final String h = p + i;
            if (exclude.contains(h)) continue;
            ex.execute(() -> {
                try (java.net.Socket s = open(h, port, timeoutMs)) {
                    open.put(h, banner(s, Math.max(1500, timeoutMs * 2)));
                } catch (IOException ignored) {}
            });
        }
        ex.shutdown();
        if (!ex.awaitTermination(5, java.util.concurrent.TimeUnit.MINUTES)) ex.shutdownNow();
        List<String> keys = new ArrayList<>(open.keySet());
        keys.sort((a, b) -> {
            boolean la = a.startsWith(HU_LINK_LOCAL_PREFIX), lb = b.startsWith(HU_LINK_LOCAL_PREFIX);
            if (la != lb) return la ? -1 : 1;
            return Long.compare(ipKey(a), ipKey(b));
        });
        java.util.LinkedHashMap<String, String> r = new java.util.LinkedHashMap<>();
        for (String k : keys) r.put(k, open.get(k));
        return r;
    }

    private static long ipKey(String ip) {
        long v = 0;
        for (String p : ip.split("\\.")) { try { v = v * 256 + Integer.parseInt(p); } catch (NumberFormatException e) { v *= 256; } }
        return v;
    }

    static boolean isWireless(NetworkInterface ni) {
        String s;
        try { s = (ni.getName() + " " + ni.getDisplayName()).toLowerCase(); }
        catch (Exception e) { s = ni.getName().toLowerCase(); }
        return s.contains("wi-fi") || s.contains("wifi") || s.contains("wlan")
                || s.contains("wireless") || s.contains("802.11");
    }

    /** 진단용: 현재 올라온 모든 인터페이스의 IPv4 를 "이름=IP(유/무선)" 로. */
    static List<String> ifaceIPv4() {
        List<String> out = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                String nm;
                try { nm = ni.getDisplayName(); } catch (Exception e) { nm = ni.getName(); }
                if (nm == null || nm.isEmpty()) nm = ni.getName();
                if (nm.length() > 28) nm = nm.substring(0, 28);
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address)
                        out.add(nm + "=" + a.getHostAddress() + (isWireless(ni) ? "(무선)" : "(유선)"));
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    static List<String> localIPv4(int mode) {
        List<String> match = new ArrayList<>(), all = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                boolean wl = isWireless(ni);
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address)) continue;
                    String ip = a.getHostAddress();
                    all.add(ip);
                    if ((mode == MODE_WIRELESS) == wl) match.add(ip);
                }
            }
        } catch (Exception ignored) {}
        return match.isEmpty() ? all : match;
    }

    static Socket open(String host, int port, int timeoutMs) throws IOException {
        Socket s = new Socket();
        try {
            InetAddress b = BIND;
            if (b != null) {
                try { s.bind(new InetSocketAddress(b, 0)); } catch (IOException ignored) {}
            }
            s.connect(new InetSocketAddress(host, port), timeoutMs);
        } catch (IOException e) {
            try { s.close(); } catch (IOException ignored) {}
            throw e;
        }
        s.setTcpNoDelay(true);
        s.setKeepAlive(true);
        return s;
    }

    /** JSch가 쓸 소켓 팩토리 (일반 소켓). */
    static com.jcraft.jsch.SocketFactory jsch(final int timeoutMs) {
        return new com.jcraft.jsch.SocketFactory() {
            @Override public Socket createSocket(String host, int port) throws IOException { return open(host, port, timeoutMs); }
            @Override public InputStream getInputStream(Socket s) throws IOException { return s.getInputStream(); }
            @Override public java.io.OutputStream getOutputStream(Socket s) throws IOException { return s.getOutputStream(); }
        };
    }
}
