package com.evo6.minihud.core;

import com.jcraft.jsch.ChannelDirectTCPIP;
import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SocketFactory;
import com.jcraft.jsch.UIKeyboardInteractive;
import com.jcraft.jsch.UserInfo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Properties;

/**
 * 헤드유닛 SSH 세션. 명령 실행, 파일 받기(cat), 파일 보내기(cat >).
 * 패처(안심주행)의 검증된 HuShell에서 바이트 패치용 코드(readBlocks 등)만 제거한 사본.
 */
public final class HuShell implements ShellExec {

    public static final class Result {
        public final int exit;
        public final byte[] out;
        public final String err;
        public Result(int exit, byte[] out, String err) { this.exit = exit; this.out = out; this.err = err; }
        public String text() { return latin1(out).trim(); }
        public boolean ok() { return exit == 0; }
    }

    public static String latin1(byte[] b) {
        try { return new String(b, "ISO-8859-1"); } catch (Exception e) { return new String(b); }
    }

    /** 연결이 끊긴 경우. 위험 구간(설치)에서는 상위에서 따로 처리한다. */
    public static final class Disconnected extends IOException {
        private static final long serialVersionUID = 1L;
        public Disconnected(String m, Throwable c) { super(m, c); }
    }

    public interface Progress { void bytes(long done, long total); }

    public interface Backend {
        Result run(String cmd, byte[] stdin, Progress prog, long expectOut, long idleTimeoutMs) throws IOException;
        boolean alive();
        void close();
    }

    private final Backend be;
    public final String host;

    public HuShell(Backend be, String host) { this.be = be; this.host = host; }

    public static HuShell connect(String host, int port, String user, final String pass,
                                  SocketFactory sf, int timeoutMs) throws JSchException {
        return connect(host, port, user, pass, null, sf, timeoutMs);
    }

    public static HuShell connect(String host, int port, String user, final String pass, java.util.List<byte[]> privateKeys,
                                  SocketFactory sf, int timeoutMs) throws JSchException {
        JSch jsch = new JSch();
        if (privateKeys != null) {
            int i = 0;
            for (byte[] k : privateKeys) jsch.addIdentity("key" + (i++), k.clone(), null, null);
        }
        Session s = jsch.getSession(user, host, port);
        boolean havePass = pass != null && !pass.isEmpty();
        if (havePass) { s.setPassword(pass); s.setUserInfo(new PwInfo(pass)); }
        Properties p = new Properties();
        p.put("StrictHostKeyChecking", "no");
        p.put("PreferredAuthentications", havePass
                ? "none,publickey,keyboard-interactive,password"
                : "none,publickey,keyboard-interactive");
        p.put("enable_auth_none", "yes");
        p.put("PubkeyAcceptedAlgorithms", JSch.getConfig("PubkeyAcceptedAlgorithms") + ",ssh-rsa");
        p.put("kex", JSch.getConfig("kex") + ",diffie-hellman-group14-sha1,diffie-hellman-group-exchange-sha1,diffie-hellman-group1-sha1");
        p.put("server_host_key", JSch.getConfig("server_host_key") + ",ssh-rsa,ssh-dss");
        String ciphers = ",aes128-cbc,aes192-cbc,aes256-cbc,3des-cbc";
        p.put("cipher.s2c", JSch.getConfig("cipher.s2c") + ciphers);
        p.put("cipher.c2s", JSch.getConfig("cipher.c2s") + ciphers);
        p.put("mac.s2c", JSch.getConfig("mac.s2c") + ",hmac-sha1,hmac-md5");
        p.put("mac.c2s", JSch.getConfig("mac.c2s") + ",hmac-sha1,hmac-md5");
        s.setConfig(p);
        if (sf != null) s.setSocketFactory(sf);
        s.setServerAliveInterval(5000);
        s.setServerAliveCountMax(4);
        s.connect(timeoutMs);
        s.setTimeout(30000);
        return new HuShell(new JschBackend(s), host);
    }

    /**
     * 같은 세션으로 다른 노드에서 명령을 실행하는 보기(on -f node /bin/sh -c '…'). NBT Evo 에서 SSH 가 hu-jacinto 에 붙고
     * 파일은 hu-omap 에 있을 때. close() 는 세션을 닫으므로 보기는 닫지 말고 원래 HuShell 을 닫을 것.
     */
    public HuShell onNode(final String node) {
        final Backend b = be;
        return new HuShell(new Backend() {
            public Result run(String cmd, byte[] stdin, Progress prog, long expectOut, long idleTimeoutMs) throws IOException {
                return b.run("on -f " + node + " /bin/sh -c " + q(cmd), stdin, prog, expectOut, idleTimeoutMs);
            }
            public boolean alive() { return b.alive(); }
            public void close() { b.close(); }
        }, host);
    }

    /** 12/19: a TCP connection made by the head unit (SSH direct-tcpip), e.g. to the car's diagnostic gateway. close() drops it. */
    public static final class Tunnel implements java.io.Closeable {
        public final InputStream in;
        public final OutputStream out;
        private final ChannelDirectTCPIP ch;
        Tunnel(ChannelDirectTCPIP ch, InputStream in, OutputStream out) { this.ch = ch; this.in = in; this.out = out; }
        public void close() { ch.disconnect(); }
    }

    /** Opens host:port from the head unit through this SSH session (needs the server to allow forwarding). */
    public Tunnel openTcp(String host, int port, int timeoutMs) throws IOException {
        if (!(be instanceof JschBackend)) throw new IOException("이 연결로는 헤드유닛을 거친 TCP 연결을 열 수 없습니다.");
        try {
            ChannelDirectTCPIP ch = (ChannelDirectTCPIP) ((JschBackend) be).session.openChannel("direct-tcpip");
            ch.setHost(host);
            ch.setPort(port);
            InputStream in = ch.getInputStream();
            OutputStream out = ch.getOutputStream();
            ch.connect(timeoutMs);
            return new Tunnel(ch, in, out);
        } catch (JSchException e) {
            throw new IOException("헤드유닛을 거쳐 " + host + ":" + port + " 에 연결하지 못했습니다: " + e.getMessage(), e);
        }
    }

    public boolean alive() { return be.alive(); }
    public void close() { try { be.close(); } catch (Exception ignored) {} }

    public Result exec(String cmd) throws IOException { return exec(cmd, null, null, 0, 60000); }
    public Result exec(String cmd, long idleTimeoutMs) throws IOException { return exec(cmd, null, null, 0, idleTimeoutMs); }
    @Override
    public Result exec(String cmd, byte[] stdin, Progress prog, long expectOut, long idleTimeoutMs) throws IOException {
        return be.run(cmd, stdin, prog, expectOut, idleTimeoutMs);
    }

    private static final class JschBackend implements Backend {
        private final Session session;
        JschBackend(Session s) { session = s; }
        public boolean alive() { return session.isConnected(); }
        public void close() { session.disconnect(); }
        public Result run(String cmd, byte[] stdin, Progress prog, long expectOut, long idleTimeoutMs) throws IOException {
            if (!session.isConnected()) throw new Disconnected("헤드유닛에 연결되어 있지 않습니다.", null);
            ChannelExec ch = null;
            try {
                ch = (ChannelExec) session.openChannel("exec");
                ch.setCommand(cmd);
                ByteArrayOutputStream err = new ByteArrayOutputStream();
                ch.setErrStream(err);
                InputStream in = ch.getInputStream();
                OutputStream os = stdin != null ? ch.getOutputStream() : null;
                ch.connect(15000);
                if (stdin != null) {
                    int off = 0;
                    while (off < stdin.length) {
                        int n = Math.min(32768, stdin.length - off);
                        os.write(stdin, off, n);
                        off += n;
                        if (prog != null) prog.bytes(off, stdin.length);
                    }
                    os.flush();
                    os.close();
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream(expectOut > 0 ? (int) expectOut + 64 : 1024);
                byte[] buf = new byte[32768];
                long last = System.currentTimeMillis();
                while (true) {
                    boolean got = false;
                    while (in.available() > 0) {
                        int n = in.read(buf);
                        if (n < 0) break;
                        out.write(buf, 0, n);
                        got = true;
                        if (prog != null && expectOut > 0) prog.bytes(out.size(), expectOut);
                    }
                    if (got) last = System.currentTimeMillis();
                    if (ch.isClosed()) {
                        if (in.available() > 0) continue;
                        break;
                    }
                    if (!session.isConnected()) throw new Disconnected("명령 도중 연결이 끊겼습니다.", null);
                    if (System.currentTimeMillis() - last > idleTimeoutMs) throw new IOException("시간 초과: " + shortCmd(cmd));
                    try { Thread.sleep(got ? 1 : 20); } catch (InterruptedException e) { throw new IOException("중단됨", e); }
                }
                return new Result(ch.getExitStatus(), out.toByteArray(), err.toString("ISO-8859-1").trim());
            } catch (JSchException e) {
                if (!session.isConnected()) throw new Disconnected("연결이 끊겼습니다: " + e.getMessage(), e);
                throw new IOException("통신 오류: " + e.getMessage(), e);
            } catch (IOException e) {
                if (e instanceof Disconnected) throw e;
                if (!session.isConnected()) throw new Disconnected("연결이 끊겼습니다: " + e.getMessage(), e);
                throw e;
            } finally {
                if (ch != null) ch.disconnect();
            }
        }
    }

    /** 파일 전체를 cat 으로 받는다. 크기가 맞지 않으면 실패. */
    public byte[] download(String path, long expectSize, Progress prog) throws IOException {
        Result r = exec("cat " + q(path), null, prog, expectSize, 30000);
        if (!r.ok()) throw new IOException("파일 읽기 실패: " + path + " (" + r.err + ")");
        if (expectSize > 0 && r.out.length != expectSize)
            throw new IOException(String.format("전송 크기 불일치: %s 받은 %,d / 예상 %,d 바이트", path, r.out.length, expectSize));
        return r.out;
    }

    /** 데이터를 cat > path 로 보낸다. */
    public void upload(String path, byte[] data, Progress prog) throws IOException {
        Result r = exec("cat > " + q(path), data, prog, 0, 30000);
        if (!r.ok()) throw new IOException("파일 쓰기 실패: " + path + " (" + r.err + ")");
    }

    public long size(String path) throws IOException {
        Result r = exec("ls -l " + q(path) + " 2>/dev/null");
        if (!r.ok()) return -1;
        String[] f = r.text().split("\\s+");
        if (f.length >= 5) { try { return Long.parseLong(f[4]); } catch (NumberFormatException ignored) {} }
        for (String t : f) if (t.matches("\\d{4,}")) return Long.parseLong(t);
        throw new IOException("파일 크기를 읽을 수 없습니다: " + r.text());
    }

    public boolean exists(String path) throws IOException {
        return exec("ls " + q(path) + " >/dev/null 2>&1").ok();
    }

    /** 파일의 특정 4바이트 블록 구간만 읽는다(안심주행 바이트 패치 검증용). */
    public byte[] readBlocks(String path, int skipBlocks, int count) throws IOException {
        Result r = exec("dd if=" + q(path) + " bs=4 skip=" + skipBlocks + " count=" + count + " 2>/dev/null | sed -n l");
        byte[] b = SafetyPatch.parseSedL(SafetyPatch.latin1(r.out), count * 4);
        if (b == null) throw new IOException("바이트를 읽을 수 없습니다: " + r.text());
        return b;
    }

    public static String q(String s) { return "'" + s.replace("'", "'\\''") + "'"; }

    private static String shortCmd(String c) { return c.length() > 60 ? c.substring(0, 60) + "…" : c; }

    private static final class PwInfo implements UserInfo, UIKeyboardInteractive {
        private final String pw;
        PwInfo(String pw) { this.pw = pw; }
        public String getPassphrase() { return null; }
        public String getPassword() { return pw; }
        public boolean promptPassword(String m) { return true; }
        public boolean promptPassphrase(String m) { return false; }
        public boolean promptYesNo(String m) { return true; }
        public void showMessage(String m) {}
        public String[] promptKeyboardInteractive(String d, String n, String i, String[] prompt, boolean[] echo) {
            String[] r = new String[prompt.length];
            for (int k = 0; k < r.length; k++) r[k] = pw;
            return r;
        }
    }
}
