package com.evo6.minihud.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.UUID;

/**
 * 텔레그램 승인 잠금(안드로이드·PC 공용).
 *
 * 흐름: 닉네임으로 승인 요청(POST /request) → 서버가 관리자 텔레그램에 [1시간][2시간][12시간][24시간][무제한][거절] 버튼을 보냄 →
 * 앱이 /status 를 몇 초마다 물어봄 → 승인되면 서버가 서명한 승인 증서(token)를 받아 저장.
 *
 * 증서 = base64url(JSON) "." base64url(ECDSA P-256 서명, r||s). JSON: {"d":기기,"n":닉네임,"t":"1h|2h|inf","iat":ms,"exp":ms|0,"rid":요청}
 * 앱은 저장된 증서를 내장 공개키로 확인하므로 인터넷이 없어도(무선 OBD) 승인 기간 동안 열린다. 증서는 이 기기 ID 에만 맞는다.
 * 기기 시계를 뒤로 돌리면(마지막으로 본 시각보다 10분 이상 이전) 잠근다. 인터넷이 되면 /check 로 취소 여부를 확인한다.
 *
 * 12/20 기기 차단: 요청·확인 때 하드웨어 ID(hw — 안드로이드 ANDROID_ID / 윈도우 MachineGuid, 앱을 지웠다 깔아도 같음)를 함께
 * 보낸다. 관리자가 차단하면 서버가 banned 로 답하고, 앱은 'acc_ban' 을 남겨 승인 요청·작업·앱 업데이트를 모두 막는다
 * (업데이트로 새로 깔아도 설정과 hw 가 같아 계속 막힘). 차단이 풀렸는지는 인터넷이 될 때 GET /ban 으로 확인(refreshBan).
 */
public final class AccessGate {

    /** 설정 저장소(안드로이드 SharedPreferences / PC Preferences). */
    public interface Store {
        String get(String key);
        void put(String key, String value);   // null 이면 지움
    }

    /** 확인된 승인. */
    public static final class Grant {
        public final String nick, type;
        public final long exp;   // 0 = 무제한
        Grant(String nick, String type, long exp) { this.nick = nick; this.type = type; this.exp = exp; }

        /** 1회성(이번 실행만, 앱 끄면 사라짐) 증서인지. */
        public boolean once() { return "once".equals(type); }

        /** 화면 표시: "1회성 승인 (닉네임)" / "무제한 승인 (닉네임)" / "1:23 남음 (닉네임)". */
        public String label(long now) {
            if (once()) return "1회성 승인 · 앱 끄면 해제 (" + nick + ")";
            if (exp == 0) return "무제한 승인 (" + nick + ")";
            long left = Math.max(0, exp - now) / 1000;
            return String.format("%d:%02d 남음 (%s)", left / 3600, (left / 60) % 60, nick);
        }
    }

    private static final long ROLLBACK_MS = 10 * 60 * 1000L;

    // 1회성(이번 실행만) 증서: 디스크에 저장하지 않고 프로세스 메모리에만 둔다.
    // static 이라 화면 회전·Activity 재생성·백그라운드 복귀에도 유지되고,
    // 앱 프로세스가 실제로 끝날 때(완전 종료·최근앱에서 제거·OS 종료)만 사라진다.
    private static volatile String sMemTok;
    private static volatile String sHw;   // 하드웨어 ID(플랫폼이 넣음), 없으면 null
    private static volatile String sHw2;  // v3.2.26: 더 질긴 ID — 폰 Widevine 기기 ID / PC 메인보드 UUID (해시), 없으면 null

    /** 플랫폼이 시작할 때 한 번: 폰/PC 의 바뀌지 않는 ID. 영문·숫자·'-' 만 남기고 8~80자일 때만 씀. */
    public static void setHardwareId(String prefix, String raw) {
        if (raw == null) return;
        String v = (prefix + raw).replaceAll("[^A-Za-z0-9-]", "");
        if (v.length() > 80) v = v.substring(0, 80);
        if (v.length() >= 8 + prefix.length()) sHw = v;
    }
    public static String hardwareId() { return sHw; }

    /** 두 번째 하드웨어 ID: 원래 값을 SHA-256 으로 줄여(앞 32자) 보낸다. 서버는 둘 중 하나라도 차단돼 있으면 막는다. */
    public static void setHardwareId2(String prefix, byte[] raw) {
        if (raw == null || raw.length < 4) return;
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(raw);
            StringBuilder b = new StringBuilder(prefix);
            for (int i = 0; i < 16; i++) b.append(String.format("%02x", h[i] & 0xff));
            sHw2 = b.toString();
        } catch (Exception ignored) { }
    }
    public static String hardwareId2() { return sHw2; }

    private static String hwJson() {
        return (sHw != null ? ",\"hw\":" + js(sHw) : "") + (sHw2 != null ? ",\"hw2\":" + js(sHw2) : "");
    }
    private static volatile long sMemSeen;

    private final Store store;
    private final String app;   // "android" / "pc"
    private final String ver;

    public AccessGate(Store store, String app, String ver) { this.store = store; this.app = app; this.ver = ver; }

    public static boolean enabled() { return !AccessConfig.URL.isEmpty() && !AccessConfig.PUBKEY.isEmpty(); }

    public String deviceId() {
        String d = store.get("acc_dev");
        if (d == null || !d.matches("[A-Za-z0-9-]{8,64}")) {
            d = UUID.randomUUID().toString();
            store.put("acc_dev", d);
        }
        return d;
    }

    public String lastNick() { String n = store.get("acc_nick"); return n == null ? "" : n; }

    /** 이 기기가 차단됐는지(서버가 한 번이라도 banned 로 답했고, 아직 풀린 걸 확인 못 함). */
    public boolean banned() { return enabled() && "1".equals(store.get("acc_ban")); }

    private void markBanned() { clear(); store.put("acc_req", null); store.put("acc_ban", "1"); }

    /** 차단 상태일 때 인터넷이 되면: 풀렸으면 표시를 지우고 false, 아직 차단이면 true. 연결 실패는 예외. */
    public boolean refreshBan() throws IOException {
        if (!banned()) return false;
        String q = "/ban?device=" + enc(deviceId()) + (sHw != null ? "&hw=" + enc(sHw) : "") + (sHw2 != null ? "&hw2=" + enc(sHw2) : "");
        String r = http("GET", q, null);
        if (r.contains("\"banned\":false")) { store.put("acc_ban", null); return false; }
        if (r.contains("\"banned\":true")) return true;
        throw new IOException(err(r, "확인 실패"));
    }

    /** 저장된 증서가 지금 유효하면 Grant, 아니면 null. 잠금이 꺼져 있으면 무제한으로 본다. 차단된 기기는 null. */
    public Grant current() {
        if (!enabled()) return new Grant("-", "inf", 0);
        if (banned()) return null;
        long now = System.currentTimeMillis();
        // 1회성(메모리 전용) 증서 우선
        String mem = sMemTok;
        if (mem != null) {
            if (sMemSeen > 0 && now < sMemSeen - ROLLBACK_MS) { sMemTok = null; return null; }
            Grant g = verify(mem, deviceId(), now);
            if (g != null) { if (now > sMemSeen) sMemSeen = now; return g; }
            sMemTok = null;   // 만료/무효
        }
        String tok = store.get("acc_tok");
        if (tok == null) return null;
        long seen = parseLong(store.get("acc_seen"));
        if (seen > 0 && now < seen - ROLLBACK_MS) return null;   // 시계를 뒤로 돌림
        Grant g = verify(tok, deviceId(), now);
        if (g == null) return null;
        if (now > seen) store.put("acc_seen", Long.toString(now));
        return g;
    }

    /** 승인 요청을 보내고 요청 ID 를 돌려준다. */
    public String request(String nick) throws IOException {
        String n = nick == null ? "" : nick.trim();
        if (n.isEmpty() || n.length() > 20) throw new IOException("닉네임을 1~20자로 넣으세요.");
        store.put("acc_nick", n);
        if (banned()) throw new IOException("이 기기는 사용이 차단되었습니다.");
        String body = "{\"device\":" + js(deviceId()) + hwJson() + ",\"nick\":" + js(n)
                + ",\"app\":" + js(app) + ",\"ver\":" + js(ver) + "}";
        String r = http("POST", "/request", body);
        if (r.contains("\"banned\":true")) { markBanned(); throw new IOException("이 기기는 사용이 차단되었습니다."); }
        String id = Ota.firstString(r, "id");
        if (id == null) throw new IOException(err(r, "요청을 보내지 못했습니다"));
        store.put("acc_req", id);
        return id;
    }

    /** 요청 상태: "pending" / "approved" / "rejected" / "expired" / "banned"(차단). 승인이면 증서를 확인해 저장한다. */
    public String poll(String id) throws IOException {
        String r = http("GET", "/status?id=" + enc(id) + "&device=" + enc(deviceId()), null);
        String state = Ota.firstString(r, "state");
        if (state == null) throw new IOException(err(r, "상태를 확인하지 못했습니다"));
        if (state.equals("approved")) {
            String tok = Ota.firstString(r, "token");
            long now = System.currentTimeMillis();
            Grant g = tok == null ? null : verify(tok, deviceId(), now);
            if (g == null) throw new IOException("승인 증서가 올바르지 않습니다(서버 공개키가 앱과 다름).");
            if (g.once()) {                      // 1회성: 저장하지 않고 메모리에만 — 앱 끄면 사라짐
                sMemTok = tok; sMemSeen = now;
                store.put("acc_tok", null);      // 이전에 저장된 영구 증서가 있으면 제거
                store.put("acc_seen", null);
            } else {
                sMemTok = null;
                store.put("acc_tok", tok);
                store.put("acc_seen", Long.toString(now));
            }
            store.put("acc_req", null);
        } else if (state.equals("rejected") || state.equals("expired")) {
            store.put("acc_req", null);
        } else if (state.equals("banned")) {
            markBanned();
        }
        return state;
    }

    /** 인터넷이 될 때: 서버에서 취소됐는지 확인. 취소/만료면 증서를 지우고 false. 연결 실패는 예외(그대로 둠). */
    public boolean revalidate() throws IOException {
        boolean mem = sMemTok != null;
        String tok = mem ? sMemTok : store.get("acc_tok");
        if (!enabled() || tok == null) return true;
        String r = http("POST", "/check", "{\"device\":" + js(deviceId()) + hwJson()
                + ",\"token\":" + js(tok) + "}");
        if (r.contains("\"ok\":true")) return true;
        if (r.contains("\"banned\"")) { markBanned(); return false; }
        if (r.contains("\"ok\":false")) { if (mem) sMemTok = null; else store.put("acc_tok", null); return false; }
        throw new IOException(err(r, "확인 실패"));
    }

    public void clear() { sMemTok = null; sMemSeen = 0; store.put("acc_tok", null); }

    // ------------------------------------------------------------------ 증서 확인

    static Grant verify(String tok, String device, long now) {
        try {
            int dot = tok.indexOf('.');
            if (dot <= 0) return null;
            byte[] payload = Base64.getUrlDecoder().decode(tok.substring(0, dot));
            byte[] sig = Base64.getUrlDecoder().decode(tok.substring(dot + 1));
            if (sig.length != 64) return null;
            PublicKey pk = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(AccessConfig.PUBKEY)));
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(pk);
            s.update(payload);
            if (!s.verify(der(sig))) return null;
            String j = new String(payload, StandardCharsets.UTF_8);
            if (!device.equals(Ota.firstString(j, "d"))) return null;
            long exp = num(j, "exp");
            if (exp != 0 && now >= exp) return null;
            String nick = Ota.firstString(j, "n"), type = Ota.firstString(j, "t");
            return new Grant(nick == null ? "?" : nick, type == null ? "?" : type, exp);
        } catch (Exception e) {
            return null;
        }
    }

    /** WebCrypto 의 r||s(64바이트)를 자바가 받는 DER 로. */
    static byte[] der(byte[] rs) {
        byte[] r = intDer(rs, 0), s = intDer(rs, 32);
        byte[] out = new byte[2 + r.length + s.length];
        out[0] = 0x30;
        out[1] = (byte) (r.length + s.length);
        System.arraycopy(r, 0, out, 2, r.length);
        System.arraycopy(s, 0, out, 2 + r.length, s.length);
        return out;
    }

    private static byte[] intDer(byte[] rs, int off) {
        int i = off, end = off + 32;
        while (i < end - 1 && rs[i] == 0) i++;
        boolean pad = (rs[i] & 0x80) != 0;
        int len = end - i + (pad ? 1 : 0);
        byte[] o = new byte[2 + len];
        o[0] = 0x02;
        o[1] = (byte) len;
        System.arraycopy(rs, i, o, 2 + (pad ? 1 : 0), end - i);
        return o;
    }

    // ------------------------------------------------------------------ HTTP / JSON

    private static String http(String method, String path, String body) throws IOException {
        // 12/20: Ota 와 같은 경로로 — 예전에는 폰이 인터넷 없는 OBD Wi-Fi 에 붙어 있으면 모바일 데이터가 있어도 승인 요청이 실패했다
        HttpURLConnection c = Ota.connect(AccessConfig.URL + path);
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestMethod(method);
        c.setRequestProperty("User-Agent", "MINI-Custom-App-Installer");
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
        }
        int code = c.getResponseCode();
        InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        if (in != null) try (InputStream x = in) { byte[] buf = new byte[4096]; int n; while ((n = x.read(buf)) > 0) b.write(buf, 0, n); }
        c.disconnect();
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String err(String r, String fallback) {
        String e = Ota.firstString(r, "error");
        return e != null ? e : fallback;
    }

    /** "key": 숫자. 같은 글자가 값으로 먼저 나와도(예: 닉네임이 "exp") 키 자리(뒤에 ':')만 본다 — 예전에는 그 경우 만료로 읽었다. */
    static long num(String j, String key) {
        String needle = "\"" + key + "\"";
        int from = 0, i;
        while ((i = j.indexOf(needle, from)) >= 0) {
            int k = i + needle.length();
            while (k < j.length() && j.charAt(k) == ' ') k++;
            if (k < j.length() && j.charAt(k) == ':') {
                k++;
                while (k < j.length() && j.charAt(k) == ' ') k++;
                int e = k;
                while (e < j.length() && Character.isDigit(j.charAt(e))) e++;
                return e > k ? Long.parseLong(j.substring(k, e)) : -1;
            }
            from = i + needle.length();
        }
        return -1;
    }

    private static long parseLong(String s) { try { return s == null ? 0 : Long.parseLong(s); } catch (NumberFormatException e) { return 0; } }

    private static String enc(String s) { try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; } }

    private static String js(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            if (ch == '"' || ch == '\\') b.append('\\').append(ch);
            else if (ch < 0x20) b.append(String.format("\\u%04x", (int) ch));
            else b.append(ch);
        }
        return b.append('"').toString();
    }
}
