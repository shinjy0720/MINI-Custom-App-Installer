package com.evo6.minihud.core;

import java.io.IOException;

/**
 * CarPlay HUD 캔버스/구역 스위치를 헤드유닛(QNX NBT Evo)에 live 로 쓰고 읽는다.
 * 드래그 편집기의 "차에 적용" / "현재값 불러오기" 가 이걸 쓴다. 플러그인 워커가 ~2초마다 스위치를 다시 읽으므로
 * 쓰기만 하면 HUD 에 바로 반영된다(재연결·재시작 불필요).
 *
 * 스위치 폴더: {@value #DIR}. 값 형식은 플러그인 readNums/readSwitch 와 동일("x y size", "dx dy", 존재=켬).
 * 스위치 폴더는 hu-omap 쪽이다. SSH 가 hu-jacinto 에 붙는 차에서는 설치 엔진처럼 "on -f hu-omap" 으로 들어가야 한다
 * (예전에는 그대로 실행해 jacinto 에서 폴더를 찾지 못하고 "먼저 플러그인을 설치하세요"로 막혔다).
 */
public final class HudLayoutEngine extends HuEngine {
    public static final String DIR = "/var/opt/hmi/data/rw/carplaymenu/";
    /** AA HUD 고급설정(nbt-aahud)의 스위치 폴더 — 같은 스위치 이름, 따로 저장. */
    public static final String AA_DIR = "/var/opt/hmi/data/rw/aahudmenu/";

    private final String dir;

    public HudLayoutEngine(ShellExec hu) { this(hu, null); }
    public HudLayoutEngine(ShellExec hu, Log log) { this(hu, log, DIR); }
    public HudLayoutEngine(ShellExec hu, Log log, String dir) { super(hu, log, 120000); this.dir = dir; }

    private String what() { return dir.equals(AA_DIR) ? "AA HUD(aahudmenu)" : "carplaymenu"; }

    /**
     * 다른 스위치 폴더(예: CarPlay 의 carplaymenu)의 설정을 이 폴더로 그대로 복사한다. 그 폴더만의 것(배운 핸들, 디버그 표식,
     * 전송 방식 기록, 로그, 플러그인 파일)은 빼고. 이 폴더에만 있는 스위치는 남는다. 복사한 개수를 돌려준다.
     */
    public int copySwitchesFrom(String srcDir) throws IOException {
        if (!available()) throw new IOException(what() + " 스위치 폴더가 없습니다 — 먼저 설치하세요.");
        if (!sw("test -d " + q(srcDir)).ok()) throw new IOException("가져올 폴더가 없습니다: " + srcDir);
        HuShell.Result r = sw("n=0; for f in " + srcDir + "*; do b=${f##*/}; case $b in hud_handles*|hud_debug|hud_adas_gps|hud_adas_test|hud_texts_seen|hud_tx_found|*.log|*.so|*.zip|*.bak|*.tab|'*') ;; "
                + "*) [ -f \"$f\" ] && cp \"$f\" " + q(dir) + " && n=$((n+1)) ;; esac; done; echo \"@copied $n\"");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("@copied (\\d+)").matcher(text(r));
        if (!m.find()) throw new IOException("복사 실패: " + text(r));
        return Integer.parseInt(m.group(1));
    }

    /** 스위치 폴더 쪽(hu-omap)에서 실행. 노드는 처음 한 번만 확인. */
    private HuShell.Result sw(String inner) throws IOException {
        ensureEvoNode();
        return exec(omapCmd(inner), 120000);
    }

    /** 헤드유닛에 carplaymenu 스위치 폴더가 있는지(=플러그인 설치됨) */
    public boolean available() throws IOException {
        return sw("test -d " + q(dir)).ok();
    }

    /** 모델을 스위치 파일로 적용. size≤0 또는 꺼짐은 파일 삭제. */
    public void apply(HudLayout m) throws IOException {
        m.clampAll();
        if (!available()) throw new IOException(what() + " 스위치 폴더가 없습니다 — 먼저 CarPlay HUD 플러그인을 설치하세요.");
        flag("hud_canvas", m.canvas);
        flag("hud_zoned", m.zoned);
        flag("hud_lanes_yield", m.lanesYield);
        // ADAS: 켜면 hud_adas 생성 + (좌표 미설정 시) 데모 좌표를 넣어 실차에서 바로 표지가 뜨는지 확인되게 한다.
        if (m.adas) {
            put("hud_adas", "1");
            if (!exists("hud_adas_gps")) put("hud_adas_gps", "3756650 12697800 0 60");  // 데모(서울 북향) — 890m 제한60 표지
            place("hud_adas_limit", m.adasLimit);   // 요소별 위치(드래그)
            place("hud_adas_cam", m.adasCam);
            place("hud_adas_sec", m.adasSec);
        } else {
            rm("hud_adas");
        }
        place("hud_canvas_dist", m.dist);
        place("hud_canvas_eta", m.eta);
        place("hud_canvas_rem", m.rem);
        place("hud_canvas_next", m.next);
        if (m.boxDx == 0 && m.boxDy == 0) rm("hud_box_nudge");
        else put("hud_box_nudge", m.boxDx + " " + m.boxDy);
        put("hud_lanes_geom", m.lane[0] + " " + m.lane[1] + " " + m.lane[2] + " " + m.lane[3] + " " + m.lane[4]);
        if (m.arrowScale == 100) rm("hud_arrow_scale");
        else put("hud_arrow_scale", String.valueOf(m.arrowScale));
        if (m.divider[3] <= 0 || m.divider[2] <= m.divider[0]) rm("hud_divider");
        else put("hud_divider", m.divider[0] + " " + m.divider[1] + " " + m.divider[2] + " " + m.divider[3]);
        say("HUD 레이아웃 적용 완료 (플러그인이 2초 안에 반영)");
    }

    /** 헤드유닛의 현재 스위치 값을 읽어 모델로. 파일이 없으면 기본값 유지. */
    public HudLayout read() throws IOException {
        HudLayout m = new HudLayout();
        m.canvas = exists("hud_canvas");
        m.zoned = exists("hud_zoned");
        m.lanesYield = exists("hud_lanes_yield");
        m.adas = exists("hud_adas");
        readPlace("hud_adas_limit", m.adasLimit);
        readPlace("hud_adas_cam", m.adasCam);
        readPlace("hud_adas_sec", m.adasSec);
        readPlace("hud_canvas_dist", m.dist);
        readPlace("hud_canvas_eta", m.eta);
        readPlace("hud_canvas_rem", m.rem);
        readPlace("hud_canvas_next", m.next);
        int[] nb = nums(cat("hud_box_nudge"), 2);
        if (nb != null) { m.boxDx = nb[0]; m.boxDy = nb[1]; }
        int[] lg = nums(cat("hud_lanes_geom"), 5);
        if (lg == null) lg = nums(cat("hud_lanes_geom"), 4);
        if (lg != null) System.arraycopy(lg, 0, m.lane, 0, lg.length);
        int[] as = nums(cat("hud_arrow_scale"), 1);
        if (as != null && as[0] >= 30 && as[0] <= 300) m.arrowScale = as[0];
        int[] dv = nums(cat("hud_divider"), 4);
        if (dv != null) System.arraycopy(dv, 0, m.divider, 0, 4);
        return m;
    }

    // ---- helpers ----
    private void flag(String name, boolean on) throws IOException {
        if (on) put(name, "1");
        else rm(name);
    }

    private void place(String name, int[] p) throws IOException {
        if (p[2] <= 0) rm(name);
        else put(name, p[0] + " " + p[1] + " " + p[2]);
    }

    private void put(String name, String text) throws IOException {
        putBytes(name, text.getBytes());
    }

    /** 임의 바이트를 스위치 폴더의 파일로 업로드(업로드 후 다시 읽어 바이트 일치 검증). cameras.bin 같은 바이너리에도 사용. */
    private void putBytes(String name, byte[] data) throws IOException {
        ensureEvoNode();
        putAtomic(data, dir + name, "0644", data.length > 64 * 1024 ? 300000 : 120000);   // 큰 DB 는 넉넉히
    }

    // ── 실험 칸(실차 시험용 스위치) ─────────────────────────────────────────
    /** 실험 스위치 켜기/끄기: hud_lanes_strip(차선 칸 9/10), hud_bar(거리 바 0x16), hud_strip_info(차선 칸 정보 줄). 다음 그림부터 반영. */
    public void setExperimental(String name, boolean on) throws IOException {
        if (!name.equals("hud_lanes_strip") && !name.equals("hud_bar") && !name.equals("hud_strip_info") && !name.equals("hud_gps_log") && !name.equals("hud_calib")
                && !name.equals("hud_strip_y"))
            throw new IOException("알 수 없는 실험 스위치: " + name);
        if (!available()) throw new IOException(what() + " 스위치 폴더가 없습니다 — 먼저 HUD 플러그인을 설치하세요.");
        // hud_strip_y: 차선 칸 안 y 시작. 켜기 = "0"(예전 칸 자기 좌표 y 0..16), 끄기 = 지움(기본 73, 그림 칸 아래로 이어지는 좌표)
        if (name.equals("hud_strip_y")) { if (on) put(name, "0"); else rm(name); return; }
        flag(name, on);
    }
    /** 실험 스위치 상태 한 줄. */
    public String experimentalStatus() throws IOException {
        return "차선 칸 9/10: " + (exists("hud_lanes_strip") ? "켜짐" : "꺼짐")
             + " · 거리 바: " + (exists("hud_bar") ? "켜짐" : "꺼짐")
             + " · 차선 칸 정보 줄: " + (exists("hud_strip_info") ? "켜짐" : "꺼짐")
             + " · 위치 기록: " + (exists("hud_gps_log") ? "켜짐" : "꺼짐")
             + " · 눈금: " + (exists("hud_calib") ? "켜짐" : "꺼짐")
             + " · 차선 칸 좌표: " + (exists("hud_strip_y") ? "예전(y 0)" : "기본(y 73)");
    }

    // ── ADAS(과속카메라/제한속도, hud_adas) ──────────────────────────────────
    /** ADAS 오버레이 on/off (hud_adas 스위치 존재 여부). 플러그인이 2초 안에 반영. */
    public void setAdas(boolean on) throws IOException {
        if (!available()) throw new IOException(what() + " 스위치 폴더가 없습니다 — 먼저 HUD 플러그인을 설치하세요.");
        flag("hud_adas", on);
        if (!on) rm("hud_adas_gps");  // 데모 좌표가 남아 카메라 경고가 길안내를 계속 덮던 것(실차 2026-12-10)
    }
    public boolean adasOn() throws IOException { return exists("hud_adas"); }

    /**
     * 단속 카메라(ADAS) 켜기/끄기 — 데모 좌표 없이(위치는 순정 내비 GPS). 켤 때 이 폴더에 카메라 DB(cameras.bin)가 없으면
     * db(앱이 받아 둔 설치 파일의 전국 DB)를 올리고, 그것도 없으면 CarPlay 폴더의 것을 복사한다 — CarPlay HUD 없이 Android Auto HUD
     * 만 깐 차도 이것만으로 된다. 상태 한 줄을 돌려준다.
     */
    public String setCameras(boolean on, byte[] db) throws IOException {
        if (!available()) throw new IOException(what() + " 스위치 폴더가 없습니다 — 먼저 설치하세요.");
        if (on) {
            if (!exists("cameras.bin")) {
                if (db != null && db.length >= 64) { say("카메라 DB 가 없어 설치 파일의 전국 DB 를 올립니다…"); pushCameraDb(db); }
                else if (!dir.equals(DIR) && sw("test -f " + q(DIR + "cameras.bin")).ok())
                    sw("cp " + q(DIR + "cameras.bin") + " " + q(dir + "cameras.bin"));
            }
            put("hud_adas", "1");
        } else {
            rm("hud_adas");
        }
        rm("hud_adas_gps");   // 앱 데모 좌표가 남아 있으면 실제 위치 대신 쓰지 않게
        return "단속 카메라 " + (exists("hud_adas") ? "켜짐" : "꺼짐") + " · 카메라 DB " + (exists("cameras.bin") ? "있음" : "없음(카메라 경고 안 뜸)");
    }
    public boolean adasDbPresent() throws IOException { return exists("cameras.bin"); }

    /** ADAS 켜기 + 좌표 미설정 시 데모 좌표(서울 북향) 주입 → 실차에서 그리기 동작을 바로 확인(= "A 해보기"). */
    public void enableAdasDemo() throws IOException {
        if (!available()) throw new IOException(what() + " 스위치 폴더가 없습니다 — 먼저 HUD 플러그인을 설치하세요.");
        put("hud_adas", "1");
        if (!exists("hud_adas_gps")) put("hud_adas_gps", "3756650 12697800 0 60");  // 데모(서울 북향) 890m 제한60
        say("ADAS 켜짐 — 좌표가 없으면 데모(서울)로 표지가 한 번 뜹니다. 실데이터는 신호 캡쳐 후.");
    }

    /** 위치/방위 주입(hud_adas_gps "lat_e5 lon_e5 heading [speed]"). 실차 GPS 피드가 쓰기 전까지 수동/테스트용. */
    public void setAdasGps(int latE5, int lonE5, int headingDeg, int speedKmh) throws IOException {
        put("hud_adas_gps", latE5 + " " + lonE5 + " " + headingDeg + " " + speedKmh);
    }
    public void clearAdasGps() throws IOException { rm("hud_adas_gps"); }

    /** 카메라 DB(cameras.bin)를 스위치 폴더에 올린다(렌더러가 거기서 읽음). 설치 엔진이 못 올렸을 때 앱에서 직접 쓰는 경로. */
    public void pushCameraDb(byte[] db) throws IOException {
        if (!available()) throw new IOException(what() + " 스위치 폴더가 없습니다 — 먼저 HUD 플러그인을 설치하세요.");
        if (db == null || db.length < 64) throw new IOException("cameras.bin 이 비었거나 너무 작습니다.");
        putBytes("cameras.bin", db);
        say("과속카메라 DB 적용 완료 (" + db.length + " bytes)");
    }

    // ── HUD 색 번호 찾기 ─────────────────────────────────────────────────────
    /**
     * HUD 색 시험: 그림 칸에 색 번호 first..last 를 차례로(번호마다 secs 초) 네모로 칠하고, 거리 칸에 그 번호를 띄운다.
     * 계기판 색표는 주간/야간·차마다 달라(MINI 실차: 2 는 낮·밤 초록) 낮·밤 주황인 번호를 차에서 찾는 용도.
     * 플러그인의 시험 통로(/dev/shmem/…-hudcmd, 한 줄에 HUDTerminal 호출 하나) 로 보낸다 — 길안내를 끄고(정차) 보세요.
     */
    public void colourTest(int first, int last, int secs) throws IOException {
        ensureEvoNode();
        int buf = 7;   // 그림 칸: 배운 hud_handles 의 다섯째 값(이 차 7/8), 없으면 7
        String[] hv = cat("hud_handles").trim().split("\\s+");
        if (hv.length >= 5) try { int b = Integer.parseInt(hv[4]); if (b > 0 && b < 0x40 && b != 9 && b != 10) buf = b; } catch (NumberFormatException ignored) {}
        String cmd = dir.equals(AA_DIR) ? "/dev/shmem/aahud-hudcmd" : "/dev/shmem/carplaymenu-hudcmd";
        String b = String.format("%04x", buf);
        StringBuilder s = new StringBuilder();
        s.append(send(cmd, "204 000101\n204 " + b + "01\n204 000301\n")).append("sleep 1\n");
        for (int c = first; c <= last; c++) {
            StringBuilder txt = new StringBuilder("00");
            for (char ch : Integer.toString(c).toCharArray()) txt.append(String.format("%04x", (int) ch));
            s.append(send(cmd, "220 " + b + "\n21b " + b + String.format("%02x", c) + "\n219 " + b + "00\n"
                    + "21d " + b + "0000030400280014005000140050003f0028003f\n210 0003" + txt + "0000\n"));
            s.append("sleep ").append(secs).append("\n");
        }
        s.append(send(cmd, "220 " + b + "\n210 0003000000\n"));
        say("HUD 색 시험: 그림 칸 " + buf + ", 색 " + first + "~" + last + " 을 " + secs + "초씩 — HUD 거리 자리에 번호가 뜹니다");
        sw(s.toString());
    }

    /**
     * 글자 칸 색 시험(정차·길안내 끈 상태): 0x21B 는 글자 칸에 안 먹음(2026-12-13 실차). 이름만 알려진 스타일 설정
     * 0x218·0x21C [칸][u8], 글자 칸 형식 0x211 [칸][5바이트](펌웨어 길이 검사 211:7; JayJay3071 표는 u8×6,
     * 아무도 써 본 적 없음). 0x218 은 SetLineColor(선 색), 0x21C 는 SetFillMode(nguyentoron findings)을 도로명·거리·단위 칸(2·3·4)에 차례로 보내고, 도로명 칸에 시험 이름·거리 칸에 번호를 다시 씀.
     * 글자 색이 바뀌는 번호를 찾는 용도. 형식이 흐트러지면 길안내를 다시 시작하거나 시동을 껐다 켜면 순정 상태로.
     */
    public static final String[][] TEXT_TESTS = textTests();

    private static String[][] textTests() {
        java.util.List<String[]> t = new java.util.ArrayList<>();
        for (String f : new String[]{"218", "21c"})
            for (String c : new String[]{"02", "05", "0b"}) t.add(new String[]{f, c, f + " " + Integer.parseInt(c, 16)});
        // 0x211 길이: KOMBI 펌웨어의 길이 검사표는 211:7(칸 u16 + 5바이트, nguyentoron/nbtevo-hud-sport docs/findings.md)
        // — JayJay3071 표의 u8×6(8바이트)은 길이에서 거절될 수 있어 5바이트를 먼저, 6바이트는 '전부'만 덤으로.
        for (int i = 0; i < 5; i++) {
            StringBuilder b = new StringBuilder();
            for (int j = 0; j < 5; j++) b.append(j == i ? "0b" : "00");
            t.add(new String[]{"211", b.toString(), "211 #" + (i + 1)});
        }
        t.add(new String[]{"211", "0b0b0b0b0b", "211 all5"});
        t.add(new String[]{"211", "0b0b0b0b0b0b", "211 all6"});
        return t.toArray(new String[0][]);
    }

    public void textColourTest(int secs) throws IOException {
        ensureEvoNode();
        String cmd = dir.equals(AA_DIR) ? "/dev/shmem/aahud-hudcmd" : "/dev/shmem/carplaymenu-hudcmd";
        StringBuilder s = new StringBuilder();
        s.append(send(cmd, "204 000101\n204 000201\n204 000301\n204 000401\n")).append("sleep 1\n");
        for (int k = 0; k < TEXT_TESTS.length; k++) {
            String[] t = TEXT_TESTS[k];
            StringBuilder l = new StringBuilder();
            for (String h : new String[]{"0002", "0003", "0004"}) l.append(t[0]).append(' ').append(h).append(t[1]).append('\n');
            l.append("210 0002").append(u16(t[2] + " 가나 ABC")).append('\n');
            l.append("210 0003").append(u16(Integer.toString(k + 1))).append('\n');
            l.append("210 0004").append(u16("m")).append('\n');
            s.append(send(cmd, l.toString())).append("sleep ").append(secs).append("\n");
        }
        s.append(send(cmd, "210 0002000000\n210 0003000000\n210 0004000000\n"));
        say("글자 칸 색 시험: " + TEXT_TESTS.length + "가지를 " + secs + "초씩 — 도로명 칸에 시험 이름, 거리 칸에 번호. 글자 색이 바뀐 번호를 알려 주세요");
        sw(s.toString());
    }

    private static String u16(String text) {
        StringBuilder b = new StringBuilder("00");
        for (char ch : text.toCharArray()) b.append(String.format("%04x", (int) ch));
        return b.append("0000").toString();
    }

    /** 시험 통로 파일을 통째로 바꿔 씀(플러그인이 반쯤 쓴 파일을 읽지 않게 .tmp 에 쓰고 mv). */
    private static String send(String cmd, String lines) {
        return "cat > " + cmd + ".tmp <<'EOF'\n" + lines + "EOF\nmv -f " + cmd + ".tmp " + cmd + "\n";
    }

    /** CarPlay HUD·Android Auto HUD 스위치 폴더 중 있는 곳 모두에 카메라 색 번호. 반환: 적용한 곳 수. */
    public int setCamColourAll(int n) throws IOException {
        int k = 0;
        for (String d : new String[]{DIR, AA_DIR}) {
            HudLayoutEngine e = new HudLayoutEngine(hu, log, d);
            if (!e.sw("test -d " + q(d)).ok()) continue;
            e.setCamColour(n);
            k++;
        }
        if (k == 0) throw new IOException("CarPlay HUD·Android Auto HUD 설정 폴더가 없습니다(HUD 를 먼저 설치하세요)");
        return k;
    }

    /** 제한을 넘을 때 단속 카메라 아이콘·글자·제한속도 테두리 색 번호(hud_cam_colour, hud_adas_colour "<n> 4 <n>"). 안 넘을 때는 hud_cam_ok_colour(기본 2 초록). 2초 안에 반영. */
    public void setCamColour(int n) throws IOException {
        if (n < 0 || n > 31) throw new IOException("색 번호는 0~31");
        put("hud_cam_colour", Integer.toString(n));
        put("hud_adas_colour", n + " 4 " + n);
        say(what() + ": 제한 넘을 때 카메라·제한속도 색 번호 " + n);
    }

    private void rm(String name) throws IOException {
        sw("rm -f " + q(dir + name));
    }

    private boolean exists(String name) throws IOException {
        return sw("test -f " + q(dir + name)).ok();
    }

    private String cat(String name) throws IOException {
        HuShell.Result r = sw("cat " + q(dir + name) + " 2>/dev/null; true");
        return r.text();
    }

    private void readPlace(String name, int[] out) throws IOException {
        int[] v = nums(cat(name), 3);
        if (v != null) { out[0] = v[0]; out[1] = v[1]; out[2] = v[2]; }
    }

    /** "x y z" 또는 "0x1a .." 를 정수 n개로. 부호(-) 지원. 개수가 맞지 않으면 null. */
    static int[] nums(String s, int n) {
        if (s == null) return null;
        int[] out = new int[n];
        int k = 0, i = 0, len = s.length();
        while (i < len && k < n) {
            char c = s.charAt(i);
            boolean neg = false;
            if (c == '-' && i + 1 < len && Character.isDigit(s.charAt(i + 1))) { neg = true; i++; c = s.charAt(i); }
            if (Character.isDigit(c)) {
                int x = 0;
                if (c == '0' && i + 1 < len && (s.charAt(i + 1) == 'x' || s.charAt(i + 1) == 'X')) {
                    i += 2;
                    while (i < len && isHex(s.charAt(i))) { x = x * 16 + hv(s.charAt(i)); i++; }
                } else {
                    while (i < len && Character.isDigit(s.charAt(i))) { x = x * 10 + (s.charAt(i) - '0'); i++; }
                }
                out[k++] = neg ? -x : x;
            } else i++;
        }
        return k == n ? out : null;
    }

    private static boolean isHex(char c) { return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'); }
    private static int hv(char c) { return c <= '9' ? c - '0' : (Character.toLowerCase(c) - 'a' + 10); }
}
