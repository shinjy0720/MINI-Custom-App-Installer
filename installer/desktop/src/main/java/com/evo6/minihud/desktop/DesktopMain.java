package com.evo6.minihud.desktop;

import com.evo6.minihud.core.AaInstallEngine;
import com.evo6.minihud.core.AaPayload;
import com.evo6.minihud.core.EntryInstallEngine;
import com.evo6.minihud.core.EntryPayload;
import com.evo6.minihud.core.AahudInstallEngine;
import com.evo6.minihud.core.AahudPayload;
import com.evo6.minihud.core.CpHudInstallEngine;
import com.evo6.minihud.core.CpHudPayload;
import com.evo6.minihud.core.HuShell;
import com.evo6.minihud.core.SafetyEngine;
import com.evo6.minihud.core.SafetyPatch;
import com.evo6.minihud.core.NbtInstallEngine;
import com.evo6.minihud.core.NbtPayload;
import com.evo6.minihud.core.InstallEngine;
import com.evo6.minihud.core.LocalPayload;
import com.evo6.minihud.core.Ota;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * MINI Custom App Installer 설치 앱 (Windows/PC, Swing).
 *
 * 안드로이드판과 동일한 흐름: 유선/무선 선택 → IP·포트 → 연결 →
 *   설치(OTA 다운로드+검증 → SSH 업로드+재검증 → 온유닛 설치) / 되돌리기 / 재부팅 / 상태확인.
 *
 * 화면: [시작 전 확인]·[연결]은 공통, 그 아래 탭 두 개(CarPlay HUD / Android Auto), 맨 아래 진행 로그.
 */
public class DesktopMain {

    private static final Color CARDFILL = new Color(0x15273F);   // 블록(카드) 배경
    private static final Color BTN = new Color(0x2B4568);         // 보조 버튼(카드 위에서 또렷이 보이는 스틸블루)
    private static final Color TAB_SEL = new Color(0x2E7DFF), TAB_UNSEL = new Color(0x22364F);  // 탭 선택/비선택
    private static final Color BG = new Color(0x0E1B2E), CARD = new Color(0x16273F), ACCENT = new Color(0x2E7DFF),
            TEXT = new Color(0xE8EEF6), SUB = new Color(0x9FB2C8), OK = new Color(0x46D17B), WARN = new Color(0xFFB34D),
            BAD = new Color(0xFF6B6B);

    private javax.swing.JComponent connDot;
    private JFrame frame;              // 다이얼로그 부모(시작 시 미리받기 안내 등)
    private volatile boolean connected;
    private volatile String lastHuIp;   // 이번 실행에서 마지막으로 성공한 헤드유닛 IP(재부팅 후 먼저 재시도)

    private static final String DEFAULT_PASS = "ts&SK412";   // 헤드유닛 기본 SSH 비밀번호
    private static final String ENTRY_PASS = "Entry0?Evo!1"; // EntryNav2 기본 SSH 비밀번호
    private static final int KIND_EVO = 0, KIND_NBT = 1, KIND_ENTRY = 2;
    private static final int TAB_HUD = 0, TAB_AA = 1, TAB_NBT = 2, TAB_ENTRY = 3, TAB_GAUGE = 4, TAB_CPHUD = 5, TAB_SAFETY = 6, TAB_AAHUD = 7, TAB_NAH = 8, TAB_EN2 = 9;
    private static final String ENTRY_DEFAULT_IP = "169.254.1.0";
    private volatile int curTab = -1;
    private JLabel connHelp;

    // --- EntryNav2 탭 ---
    private JComboBox<String> entryReleaseCombo;
    private JButton btnEntryLoad, btnEntryPrefetch, btnEntryCheck, btnEntryInstall, btnEntryReboot, btnEntryUninstall, btnEntryStatus;
    private volatile List<Ota.Release> entryReleases = new ArrayList<>();

    // --- EntryNav2 HUD(CarPlay 길안내, cerary) 탭 ---
    private JComboBox<String> cphudReleaseCombo;
    private JButton btnCpLoad, btnCpPrefetch, btnCpInstallRam, btnCpVerify, btnCpTestDraw, btnCpPersist, btnCpUninstall, btnCpReboot, btnCpStatus;
    private volatile List<Ota.Release> cphudReleases = new ArrayList<>();
    private volatile List<Ota.Release> en2Releases = new ArrayList<>();   // 커스텀(en2hud-*)
    private JComboBox<String> en2ReleaseCombo;
    private JRadioButton rbEn2Old, rbEn2Wide;   // 기존(en2hud) / Wide View(MINI_EN2_CP_Wide_View) — 같은 설치 경로
    private final java.util.Map<String, JCheckBox> en2Toggles = new java.util.LinkedHashMap<>();

    // --- EntryNav2 Android Auto HUD(미니 커스텀 브리지) 탭 ---
    private JComboBox<String> aahudReleaseCombo;
    private JButton btnAhLoad, btnAhPrefetch, btnAhInstall, btnAhVerify, btnAhUninstall, btnAhReboot, btnAhStatus;
    private volatile List<Ota.Release> aahudReleases = new ArrayList<>();

    // --- NBT Evo Android Auto HUD(nbt-aahud, 별개 플러그인) 탭 ---
    private JComboBox<String> nahReleaseCombo;
    private JRadioButton rbNahOld, rbNahWide;   // 기존(nbt-aahud) / Wide View(MINI_AA_Wide_View) — 같은 설치 경로, 둘 중 하나만
    private volatile List<Ota.Release> nahReleases = new ArrayList<>();
    private volatile java.io.File nahDir;   // 받아 둔 nbtaahud/ 폴더(설치·제거·상태에 필요)

    // --- iDrive 게이지 탭 (ID6 Apps · NBT Evo) ---
    private JComboBox<String> gaugeReleaseCombo;
    private JRadioButton rbGaugeUpstream, rbGaugeKo, rbGaugeBmw;
    private JButton btnGaugeLoad, btnGaugePrefetch, btnGaugeInstall, btnGaugeRestart, btnGaugeUninstall, btnGaugeStatus, btnGaugeDiag;
    private volatile List<Ota.Release> gaugeReleasesKo = new ArrayList<>();   // 소스별 캐시(토글 시 네트워크 없이 즉시 표시)
    private volatile List<Ota.Release> gaugeReleasesUp = new ArrayList<>();
    private volatile List<Ota.Release> gaugeReleasesBmw = new ArrayList<>();   // 1/2: BMW용(BMW APPS)
    private JTextField ipField, portField;
    private boolean wasAlive;  // 직전 확인 때 접속돼 있었는지(끊김 순간에 IP 칸 비우기, EDT 에서만 사용)
    private JPasswordField passField;
    private JRadioButton rbWired, rbWireless;
    private JCheckBox ck1, ck2;
    private JTextArea logArea;
    private JButton btnConnect, btnInstall, btnReboot, btnUninstall, btnStatus, btnLoadReleases, btnPrefetch, btnLogOn, btnLogGetOem, btnLogGetCp;
    private JComboBox<String> releaseCombo;
    private JRadioButton rbSrcOurs, rbSrcUp, rbSrcWide;
    private volatile List<Ota.Release> releases = new ArrayList<>();

    // --- Android Auto 탭 ---
    private JRadioButton rbAaOurs, rbAaOfficial;
    private JComboBox<String> aaReleaseCombo;
    private JButton btnAaLoad, btnAaDownload, btnAaInstall, btnAaReboot, btnAaUninstall, btnAaStatus, btnAaScan, btnAaClean, btnCpScan, btnCpClean, btnAllScan, btnAllClean;
    private volatile List<Ota.Release> aaReleases = new ArrayList<>();
    private JLabel subLabel;

    // --- NBT AA/CP 탭 ---
    private JComboBox<String> nbtReleaseCombo;
    private JButton btnNbtLoad, btnNbtPrefetch, btnNbtGwSearch, btnNbtInstall, btnNbtRestart, btnNbtUninstall, btnNbtStatus;
    private JTextField nbtGatewayField;
    private volatile List<Ota.Release> nbtReleases = new ArrayList<>();
    // 화면 전환: 차 고르기(home) ↔ 작업(work)
    private CardLayout mainLayout;
    private JPanel mainStack;
    private CardLayout featLayout;
    private JPanel featPanes, featureBar, logSection;
    private JLabel workHeaderLabel;
    private int curCar = -1;
    // 대화형 마법사
    private JPanel chatArea, actionRow, stepHolder;
    private JScrollPane chatScroll, centerScroll;
    private int wizStep = -1;
    private JPanel[] stepRows;
    private JLabel[] stepNums, stepTexts;
    private static final String[] STEP_NAMES = {"준비 (SSH 확인)", "연결", "기능 설치", "마무리"};
    // 초보/전문가 모드 전환 + 재배치용 참조
    private JPanel startCardRef, connCardRef, installStepRef, sidebarRef, beginnerView, expertView, modeStack;
    private CardLayout modeLayout;
    private boolean expertMode;
    private boolean testMode;          // 실제 차량 연결 없이 대화 흐름만 연습(가짜 연결·설치)
    private JButton tabBeginner, tabExpert, tabTest;
    private static final int CAR_NBT = 0, CAR_NBTEVO = 1, CAR_ENTRY = 2;
    private volatile HuShell hu;
    private SafetyEngine safety;   // CarPlay 안심주행(무목적지 안내음) 패치 엔진

    // --- 텔레그램 승인 잠금 ---
    private com.evo6.minihud.core.AccessGate gate;
    private JPanel lockPanel, lockRoot;
    private int lockedFrom, lockedTo;
    private JLabel accessLabel, lockStatus;
    private JTextField lockNick;
    private JButton btnLockRequest;
    private volatile String pollingId;
    private JLabel lockBanText;
    private Component lockHelpText, lockReqRow;

    /** v3.2.26 차단용: 메인보드(BIOS) UUID. 제조사가 비워 둔 값(전부 0·F, 흔한 가짜 값)은 버림. 못 읽으면 null. */
    private static String biosUuid() {
        String[][] cmds = {
            { "powershell", "-NoProfile", "-NonInteractive", "-Command", "(Get-CimInstance Win32_ComputerSystemProduct).UUID" },
            { "wmic", "csproduct", "get", "uuid" },   // 예전 윈도우(파워셸 CIM 없음)
        };
        for (String[] c : cmds) {
            try {
                Process pr = new ProcessBuilder(c).redirectErrorStream(true).start();
                String out = new String(pr.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                pr.waitFor(10, java.util.concurrent.TimeUnit.SECONDS);
                java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                        "[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}").matcher(out);
                if (!m.find()) continue;
                String u = m.group().toUpperCase();
                String digits = u.replace("-", "");
                if (digits.matches("0+") || digits.matches("F+") || u.equals("03000200-0400-0500-0006-000700080009")) return null;
                return u;
            } catch (Exception ignored) { }
        }
        return null;
    }

    /** 12/20 차단용: 윈도우 MachineGuid(윈도우를 다시 깔 때만 바뀜). 못 읽으면 null. */
    private static String machineGuid() {
        try {
            Process pr = new ProcessBuilder("reg", "query", "HKLM\\SOFTWARE\\Microsoft\\Cryptography", "/v", "MachineGuid")
                    .redirectErrorStream(true).start();
            String out = new String(pr.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            pr.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("MachineGuid\\s+REG_SZ\\s+([0-9A-Fa-f-]{16,})").matcher(out);
            return m.find() ? m.group(1) : null;
        } catch (Exception e) { return null; }
    }

    private JPanel buildLockPanel() {
        lockPanel = new JPanel();
        lockPanel.setLayout(new BoxLayout(lockPanel, BoxLayout.Y_AXIS));
        lockPanel.setBackground(BG);
        lockPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        lockPanel.setVisible(false);
        lockPanel.add(section("접속 승인이 필요합니다"));
        lockBanText = new JLabel("⛔ 이 기기는 사용할 수 없습니다. 관리자가 이 기기를 차단했습니다.");
        lockBanText.setForeground(new Color(0xE5484D));
        lockBanText.setAlignmentX(Component.LEFT_ALIGNMENT);
        lockBanText.setBorder(new EmptyBorder(6, 0, 6, 0));
        lockBanText.setVisible(false);
        lockPanel.add(lockBanText);
        lockPanel.add(lockHelpText = sub("닉네임을 넣고 '승인 요청'을 누르세요. 관리자가 승인하면 바로 열립니다. "
                + "무선 OBD 에 연결하면 인터넷이 끊기니, 차에 연결하기 전에 미리 승인을 받아 두세요."));
        JPanel r = row();
        lockNick = field("", 220);
        btnLockRequest = button("승인 요청", ACCENT, e -> onAccessRequest());
        r.add(label("닉네임 "));
        r.add(lockNick);
        r.add(Box.createHorizontalStrut(8));
        r.add(btnLockRequest);
        r.add(Box.createHorizontalGlue());
        lockPanel.add(r);
        lockReqRow = r;
        lockStatus = new JLabel(" ");
        lockStatus.setForeground(TEXT);
        lockStatus.setAlignmentX(Component.LEFT_ALIGNMENT);
        lockStatus.setBorder(new EmptyBorder(6, 0, 6, 0));
        lockPanel.add(lockStatus);
        return lockPanel;
    }

    private void initGate() {
        if (!com.evo6.minihud.core.AccessGate.enabled()) return;   // 서버 설정 전: 잠금 없음
        if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
            // 12/21: reg·파워셸 실행에 1~3초 걸려 첫 화면이 멈추던 것 → 따로(승인 요청·확인은 그 뒤라 대개 이미 준비됨)
            new Thread(() -> {
                com.evo6.minihud.core.AccessGate.setHardwareId("w-", machineGuid());
                String bu = biosUuid();   // v3.2.26: 윈도우를 다시 깔아도 같은 메인보드 UUID
                if (bu != null) com.evo6.minihud.core.AccessGate.setHardwareId2("b-", bu.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            }, "minihud-hwid").start();
        }
        final java.util.prefs.Preferences p = java.util.prefs.Preferences.userRoot().node("minihud-access");
        gate = new com.evo6.minihud.core.AccessGate(new com.evo6.minihud.core.AccessGate.Store() {
            @Override public String get(String k) { return p.get(k, null); }
            @Override public void put(String k, String v) {
                if (v == null) p.remove(k); else p.put(k, v);
                try { p.flush(); } catch (Exception ignored) {}
            }
        }, "pc", System.getProperty("app.version", "dev"));
        lockNick.setText(gate.lastNick());
        applyGate();
        new Thread(() -> {
            try {
                if (gate.banned()) { if (!gate.refreshBan()) SwingUtilities.invokeLater(this::applyGate); }   // 차단이 풀렸으면 다시 요청 가능
                else if (!gate.revalidate()) {
                    if (!gate.banned()) log("· 승인이 취소되었습니다. 다시 요청하세요.");
                    SwingUtilities.invokeLater(this::applyGate);
                }
            } catch (Exception ignored) { }
        }, "access-check").start();
        new javax.swing.Timer(30000, e -> { if (!busy) applyGate(); else updateAccessLabel(); }).start();
        String pending = p.get("acc_req", null);
        if (pending != null && gate.current() == null && !gate.banned()) startPolling(pending);
    }

    private void applyGate() {
        if (gate == null) return;
        boolean ok = gate.current() != null;
        boolean ban = gate.banned();
        lockPanel.setVisible(!ok);
        // 12/20 차단된 기기: 요청 칸·업데이트 칸을 숨기고 안내만
        lockBanText.setVisible(ban);
        lockHelpText.setVisible(!ban);
        lockReqRow.setVisible(!ban);
        if (ban) { lockStatus.setText(" "); pollingId = null; if (updatePanel != null) updatePanel.setVisible(false); }
        for (int i = lockedFrom; i < lockedTo && i < lockRoot.getComponentCount(); i++) lockRoot.getComponent(i).setVisible(ok);
        updateAccessLabel();
        lockRoot.revalidate();
        lockRoot.repaint();
        if (!ok && hu != null) closeSession();
        if (expertMode && !expertAllowed()) setMode(false);   // 무제한이 아니면 전문가용 닫기
        if (curCar >= 0 && curCar != CAR_NBTEVO && !expertAllowed()) showHome();   // EntryNav2·NBT 도 무제한만
        if (curCar >= 0 && curTab == TAB_GAUGE && !expertAllowed()) selectFeature(TAB_HUD);   // 2026-12-20: iDrive 게이지도 무제한만
        if (expertAllowed() != lastFullAccess) { lastFullAccess = expertAllowed(); rebuildFeatureBar(); }   // 승인 종류가 바뀌면 기능 버튼(게이지)도 다시
        // 2026-12-19 사용자: 무제한 승인이면 기본은 전문가용(앱을 켜고 처음 한 번, 사용자가 직접 고르지 않았을 때만)
        if (!modeDefaulted && ok && expertAllowed()) { modeDefaulted = true; if (!modeChosen && !expertMode) setMode(true); }
    }

    private void updateAccessLabel() {
        if (gate == null) return;
        com.evo6.minihud.core.AccessGate.Grant g = gate.current();
        accessLabel.setVisible(g != null);
        if (g != null) accessLabel.setText("승인됨: " + g.label(System.currentTimeMillis()));
    }

    private void onAccessRequest() {
        if (gate == null) return;
        String nick = lockNick.getText().trim();
        if (nick.isEmpty()) { lockStatus.setText("닉네임을 넣으세요."); return; }
        btnLockRequest.setEnabled(false);
        lockStatus.setText("요청 보내는 중…");
        new Thread(() -> {
            try { startPolling(gate.request(nick)); }
            catch (Exception e) {
                if (gate.banned()) { SwingUtilities.invokeLater(this::applyGate); return; }
                SwingUtilities.invokeLater(() -> { lockStatus.setText("요청 실패: " + e.getMessage() + " (인터넷 연결을 확인하세요)"); btnLockRequest.setEnabled(true); });
            }
        }, "access-request").start();
    }

    private void startPolling(String id) {
        pollingId = id;
        SwingUtilities.invokeLater(() -> { btnLockRequest.setEnabled(false); lockStatus.setText("관리자 승인을 기다리는 중… 승인 후 열리기까지 최대 1분쯤 걸릴 수 있어요(이 창을 열어 두세요)"); });
        new Thread(() -> {
            long until = System.currentTimeMillis() + 15 * 60 * 1000L;
            boolean errShown = false;
            while (id.equals(pollingId) && System.currentTimeMillis() < until) {
                try {
                    String st = gate.poll(id);
                    if (st.equals("approved")) {
                        pollingId = null;
                        SwingUtilities.invokeLater(() -> { lockStatus.setText(" "); btnLockRequest.setEnabled(true); applyGate(); });
                        com.evo6.minihud.core.AccessGate.Grant g = gate.current();
                        log("· 승인되었습니다: " + (g == null ? "" : g.label(System.currentTimeMillis())));
                        return;
                    }
                    if (st.equals("banned")) { pollingId = null; SwingUtilities.invokeLater(this::applyGate); return; }
                    if (st.equals("rejected") || st.equals("expired")) {
                        pollingId = null;
                        String msg = st.equals("rejected") ? "거절되었습니다." : "요청이 만료되었습니다. 다시 요청하세요.";
                        SwingUtilities.invokeLater(() -> { lockStatus.setText(msg); btnLockRequest.setEnabled(true); });
                        return;
                    }
                    errShown = false;
                } catch (Exception e) {
                    if (!errShown) { errShown = true; String m = e.getMessage();
                        SwingUtilities.invokeLater(() -> lockStatus.setText("확인 중 오류(다시 시도 중): " + m)); }
                }
                try { Thread.sleep(3000); } catch (InterruptedException ie) { return; }
            }
            if (id.equals(pollingId)) {
                pollingId = null;
                SwingUtilities.invokeLater(() -> { lockStatus.setText("응답이 없습니다. 다시 요청하세요."); btnLockRequest.setEnabled(true); });
            }
        }, "access-poll").start();
    }
    private volatile boolean busy;
    private volatile String lastError;   // 직전 비동기 작업 실패 사유(성공이면 null) — 대화형 흐름 제어용

    private static String UI_FONT = null;   // 번들 글꼴(마루부리) 로드되면 그 패밀리 이름

    public static void main(String[] args) {
        try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) {}
        installBundledFont();
        bumpFonts(1.3f);
        // 탭 본문의 흰 테두리를 없애 블록(둥근 카드)이 깔끔히 보이게 한다.
        UIManager.put("TabbedPane.contentBorderInsets", new Insets(0, 0, 0, 0));
        UIManager.put("TabbedPane.tabsOverlapBorder", Boolean.TRUE);
        UIManager.put("TabbedPane.contentAreaColor", BG);
        // 부팅화면(어두운 남색 배경 + 빨간 Musthav 붓글씨가 써짐) 뒤에 본 창
        SwingUtilities.invokeLater(() -> DesktopSplash.show(() -> new DesktopMain().build()));
    }

    /** 앱에 포함된 마루부리(.ttf)를 등록한다. 없으면 기본 글꼴로 동작(안전). */
    /** 창(제목표시줄·작업표시줄) 아이콘을 앱 아이콘으로. */
    private static void applyIcon(JFrame f) {
        java.util.List<Image> imgs = new java.util.ArrayList<>();
        for (String r : new String[]{"/icons/app-256.png", "/icons/app-64.png", "/icons/app-32.png"}) {
            try (java.io.InputStream in = DesktopMain.class.getResourceAsStream(r)) {
                if (in != null) imgs.add(javax.imageio.ImageIO.read(in));
            } catch (Exception ignored) {}
        }
        if (!imgs.isEmpty()) f.setIconImages(imgs);
    }

    private static void installBundledFont() {
        try {
            GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
            String fam = null;
            for (String res : new String[]{"/fonts/MaruBuri-Regular.ttf", "/fonts/MaruBuri-Bold.ttf"}) {
                try (java.io.InputStream in = DesktopMain.class.getResourceAsStream(res)) {
                    if (in == null) continue;
                    Font f = Font.createFont(Font.TRUETYPE_FONT, in);
                    ge.registerFont(f);
                    if (fam == null) fam = f.getFamily();
                }
            }
            UI_FONT = fam;
        } catch (Exception e) { UI_FONT = null; }
    }

    /** 기본 글꼴을 번들 글꼴(있으면)로 바꾸고 비율만큼 키운다. 고정폭 로그창은 따로 지정하므로 영향 없음. */
    private static void bumpFonts(float scale) {
        for (Object key : java.util.Collections.list(UIManager.getDefaults().keys())) {
            Object val = UIManager.get(key);
            if (val instanceof javax.swing.plaf.FontUIResource) {
                javax.swing.plaf.FontUIResource fr = (javax.swing.plaf.FontUIResource) val;
                String fam = (UI_FONT != null) ? UI_FONT : fr.getFamily();
                UIManager.put(key, new javax.swing.plaf.FontUIResource(
                        fam, fr.getStyle(), Math.round(fr.getSize() * scale)));
            }
        }
    }

    private static Color brighten(Color c) {
        return new Color(Math.min(255, c.getRed() + 24), Math.min(255, c.getGreen() + 24), Math.min(255, c.getBlue() + 24));
    }

    private static Color blend(Color a, Color b, float t) {
        return new Color(
                Math.round(a.getRed() * (1 - t) + b.getRed() * t),
                Math.round(a.getGreen() * (1 - t) + b.getGreen() * t),
                Math.round(a.getBlue() * (1 - t) + b.getBlue() * t));
    }

    /** 둥근 모서리 테두리(블록을 둥글게). */
    private static javax.swing.border.Border roundBorder(Color color, int arc, int thickness, int pad) {
        return new javax.swing.border.AbstractBorder() {
            @Override public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(color);
                g2.setStroke(new BasicStroke(thickness));
                g2.drawRoundRect(x + thickness / 2, y + thickness / 2, w - thickness, h - thickness, arc, arc);
                g2.dispose();
            }
            @Override public Insets getBorderInsets(Component c) { return new Insets(pad, pad, pad, pad); }
            @Override public Insets getBorderInsets(Component c, Insets i) { i.left = i.right = i.top = i.bottom = pad; return i; }
        };
    }

    private void build() {
        JFrame f = new JFrame("MINI Custom App Installer  v" + System.getProperty("app.version", "dev"));
        applyIcon(f);
        f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        JPanel root = new ScrollablePanel();
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setBackground(BG);
        root.setBorder(new EmptyBorder(16, 16, 16, 16));

        JPanel head = row();
        JLabel t = title("MINI Custom App Installer");
        JLabel by = new JLabel("  Made by 'I LOVE MINI' Musthav");
        by.setForeground(ACCENT);
        by.setFont(by.getFont().deriveFont(Font.BOLD, 14f));
        head.add(t);
        head.add(by);
        head.add(Box.createHorizontalGlue());
        // 상단 초보용/전문가용 전환(항상 보임)
        tabBeginner = modeButton("초보용", false);
        tabExpert = modeButton("전문가용", true);
        head.add(tabBeginner);
        head.add(Box.createHorizontalStrut(6));
        head.add(tabExpert);
        head.add(Box.createHorizontalStrut(12));
        connDot = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int d = Math.min(getWidth(), getHeight()) - 2;
                g2.setColor(connected ? OK : BAD);
                g2.fillOval((getWidth() - d) / 2, (getHeight() - d) / 2, d, d);
                g2.dispose();
            }
        };
        connDot.setPreferredSize(new Dimension(16, 16));
        connDot.setMaximumSize(new Dimension(16, 16));
        head.add(connDot);
        root.add(head);
        new javax.swing.Timer(2500, e -> {
            HuShell x = hu;
            connected = x != null && x.alive();
            connDot.repaint();
            // 접속이 끊기면 IP 칸을 비운다(다음 접속은 자동 탐색 — 다른 차량에 이전 IP 가 남지 않게)
            if (wasAlive && !connected) { ipField.setText(""); log("· 연결 끊김 → IP 칸을 비웠습니다."); }
            wasAlive = connected;
        }).start();
        subLabel = sub(SUB_HUD);         // 선택한 기능 설명(작업 화면에 들어감)
        root.add(buildUpdatePanel());   // 새 앱 버전이 있을 때만 보임
        accessLabel = new JLabel(" ");
        accessLabel.setForeground(OK);
        accessLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        accessLabel.setVisible(false);
        root.add(accessLabel);
        root.add(buildLockPanel());     // 승인 전에는 이것만 보임(잠금)
        lockedFrom = root.getComponentCount();
        lockRoot = root;

        JPanel startCard = card();
        startCard.add(section("시작 전 확인"));
        ck1 = check("이 작업은 헤드유닛 고장의 위험이 있고, 작업의 책임은 본인에게 있습니다.");
        ck2 = check("차량은 정차 상태에서 시동이 걸려 있어야 합니다.");
        ck1.addActionListener(e -> refresh());
        ck2.addActionListener(e -> refresh());
        startCard.add(ck1);
        startCard.add(ck2);
        // startCard 는 아래 작업(work) 화면에 들어간다

        JPanel connCard = card();
        connCard.add(section("연결"));
        JPanel modeRow = row();
        rbWired = radio("유선 (ENET/USB)");
        rbWireless = radio("무선 (Wi-Fi OBD)");
        ButtonGroup bg = new ButtonGroup();
        bg.add(rbWired); bg.add(rbWireless);
        rbWired.setSelected(true);
        modeRow.add(rbWired); modeRow.add(rbWireless);
        modeRow.add(Box.createHorizontalGlue());
        connCard.add(modeRow);

        JPanel ipRow = row();
        ipField = field("", 220);
        portField = field("22", 70);
        JLabel ipLbl = label("IP(비워두면 자동 탐색)"), passLbl = label("비밀번호");
        Dimension lw = new Dimension(Math.max(ipLbl.getPreferredSize().width, passLbl.getPreferredSize().width), ipLbl.getPreferredSize().height);
        ipLbl.setPreferredSize(lw); ipLbl.setMaximumSize(lw); passLbl.setPreferredSize(lw); passLbl.setMaximumSize(lw);   // 두 입력칸의 왼쪽 끝을 맞춤
        ipRow.add(ipLbl);
        ipRow.add(Box.createHorizontalStrut(10));
        ipRow.add(ipField);
        ipRow.add(Box.createHorizontalStrut(16));
        ipRow.add(label("포트"));
        ipRow.add(Box.createHorizontalStrut(10));
        ipRow.add(portField);
        ipRow.add(Box.createHorizontalGlue());
        connCard.add(ipRow);

        JPanel passRow = row();
        passField = new JPasswordField();
        passField.setMaximumSize(new Dimension(220, 36));
        passField.setPreferredSize(new Dimension(220, 34));
        passRow.add(passLbl);
        passRow.add(Box.createHorizontalStrut(10));
        passRow.add(passField);
        passRow.add(Box.createHorizontalGlue());
        connCard.add(passRow);
        connHelp = sub("");   // 탭마다 연결 방법(applyTab)
        connHelp.setForeground(TEXT);
        connCard.add(connHelp);
        JPanel connRow = row();
        btnConnect = button("연결 / 상태확인", ACCENT, e -> onConnectStatus());
        connRow.add(btnConnect);
        connRow.add(Box.createHorizontalGlue());
        connCard.add(connRow);
        // connCard 도 작업(work) 화면에 들어간다

        // ================= 기능 패널들(차 선택 후 보임) =================
        JPanel hud = pane();
        JPanel aa = pane();
        JPanel outer = root;          // 아래 HUD 위젯은 hud 패널에 쌓는다
        root = hud;

        root.add(section("설치 버전 (릴리스)"));
        root.add(sub("소스를 고르고 '릴리스 불러오기'를 누르면 버전 목록이 나옵니다. 맨 위가 최신."));
        JPanel srcRow = row();
        rbSrcOurs = radio("MINI용 커스텀");
        rbSrcUp = radio("bugfinderx 원본");
        rbSrcWide = radio("Wide View");
        ButtonGroup sg = new ButtonGroup();
        sg.add(rbSrcOurs); sg.add(rbSrcUp); sg.add(rbSrcWide);
        rbSrcWide.setSelected(true);   // 12/20 (the user): CarPlay HUD 는 Wide View 만(나머지 숨김)
        rbSrcOurs.setVisible(false); rbSrcUp.setVisible(false);
        srcRow.add(rbSrcOurs); srcRow.add(rbSrcUp); srcRow.add(rbSrcWide);
        srcRow.add(Box.createHorizontalGlue());
        root.add(srcRow);
        JPanel relRow = row();
        releaseCombo = new JComboBox<>(new String[]{"(릴리스 불러오기를 누르세요)"});
        releaseCombo.setMaximumSize(new Dimension(360, 36));
        releaseCombo.setPreferredSize(new Dimension(360, 34));
        btnLoadReleases = button("릴리스 불러오기", BTN, e -> onLoadReleases());
        btnPrefetch = button("미리 받기(캐시)", BTN, e -> onPrefetch());
        relRow.add(releaseCombo);
        relRow.add(Box.createHorizontalStrut(8));
        relRow.add(btnLoadReleases);
        relRow.add(Box.createHorizontalStrut(6));
        relRow.add(btnPrefetch);
        relRow.add(Box.createHorizontalStrut(6));
        relRow.add(button("최신 빌드 전부 미리 받기", BTN, e -> prefetchAllLatest()));
        relRow.add(Box.createHorizontalGlue());
        root.add(relRow);
        root.add(sub("인터넷 될 때 미리 받아두면, 차에서 인터넷 없이도(무선 OBD) 바로 설치됩니다."));
        // 12/21: 릴리스 대신 설치 파일(zip)을 직접 고르기 — 예: BMW F 바디용 별도 빌드
        JPanel locRow = row();
        locRow.add(button("설치 파일 직접 선택 (zip)", BTN, e -> pickLocalPayload()));
        locRow.add(Box.createHorizontalStrut(6));
        btnLocalClear = button("직접 선택 해제", BTN, e -> clearLocalPayload());
        locRow.add(btnLocalClear);
        locRow.add(Box.createHorizontalGlue());
        root.add(locRow);
        localPayloadInfo = sub("");
        root.add(localPayloadInfo);
        showLocalPayload();

        root.add(section("동작"));
        JPanel actions = row();
        btnInstall = button("HUD 설치", OK, e -> onInstall());
        btnReboot = button("재부팅", ACCENT, e -> onReboot());
        btnUninstall = button("되돌리기", WARN, e -> onUninstall());
        btnStatus = button("상태확인", BTN, e -> onConnectStatus());
        actions.add(btnInstall); actions.add(btnReboot);
        actions.add(btnUninstall); actions.add(btnStatus);
        actions.add(button("예전 HUD 흔적 정리", BTN, e -> onOldHud()));   // 12/20
        actions.add(Box.createHorizontalGlue());
        root.add(actions);
        // 2027-01-02: CarPlay HUD 클린 삭제 — 제거 + 그 제거가 남기는 백업·잠금·올린 파일까지 (CpCleanEngine). Android Auto 는 안 건드림
        JPanel cpCleanRow = row();
        btnCpScan = button("남은 것 점검 (읽기만)", BTN, e -> onCpClean(false));
        btnCpClean = button("클린 삭제 (CarPlay HUD + 백업까지)", WARN, e -> onCpCleanAsk());
        cpCleanRow.add(btnCpScan); cpCleanRow.add(btnCpClean);
        cpCleanRow.add(Box.createHorizontalGlue());
        root.add(cpCleanRow);
        // 2027-01-02: 전체 클린 삭제 — iDrive 앱·테마(PlCleanEngine) → CarPlay HUD(CpCleanEngine) → Android Auto·NBTApps(AaCleanEngine)
        JPanel allCleanRow = row();
        btnAllScan = button("전체 남은 것 점검 (읽기만)", BTN, e -> onAllClean(false));
        btnAllClean = button("전체 클린 삭제 (이 차에 설치된 것 전부)", WARN, e -> onAllCleanAsk());
        allCleanRow.add(btnAllScan); allCleanRow.add(btnAllClean);
        allCleanRow.add(Box.createHorizontalGlue());
        root.add(allCleanRow);
        root.add(sub("· 전체 클린 삭제: 이 앱으로 설치한 것과 다른 프로그램(NBTApps, ID6 Apps 등)으로 설치한 것을 모두 지우고 순정으로 되돌립니다 — iDrive 앱·테마, CarPlay HUD, Android Auto·AA HUD·홈 타일, NBTApps. 안심주행 패치는 그 탭의 '복원'으로 따로."));
        root.add(sub("· '예전 HUD 흔적 정리': 예전 CarPlay HUD 위에 덮어 설치해 HUD 화면이 잠깐씩 끼어들 때. 찾은 파일은 백업 폴더로 옮김(설치할 때도 자동). 끝나면 재부팅."));

        // 2026-12-17: 예전 ADAS 실험 버튼은 삭제 (Wide View 는 iDrive 메뉴 '과속·구간단속 카메라'로 켜고 끔)
        // 12/27 (사용자 "안 쓰는 테스트·기능은 빼라"): 과속카메라 DB(CarPlay 는 앱 화면 카메라만, 1.1.10~), 순정 HUD 로그, HMI 프로세스 수집,
        // 순정 MOST 덤프, 차량 데이터 찾기, MOST·진단 실시간 보기를 뺌. 남은 것: 카플레이 HUD 로그.
        root.add(section("로그 (문제 생겼을 때)"));
        root.add(sub("디버그 로그 켜기(초기화) → 카플레이로 안내 시작 → 턴 몇 번 지난 뒤 '카플레이 HUD 로그 가져오기'(시동 끄기 전). 저장된 파일을 채팅에 올려주세요."));
        JPanel logRow = row();
        btnLogOn = button("디버그 로그 켜기", BTN, e -> onLogOn());
        btnLogGetOem = button("순정 HUD 로그 가져오기", BTN, e -> onLogGet("순정 내비", "oem"));
        btnLogGetCp = button("카플레이 HUD 로그 가져오기", BTN, e -> onLogGet("카플레이", "carplay"));
        logRow.add(btnLogOn); logRow.add(btnLogGetCp);
        logRow.add(Box.createHorizontalGlue());
        root.add(logRow);

        buildAaPane(aa);
        JPanel nbt = pane();
        buildNbtPane(nbt);
        JPanel entry = pane();
        buildEntryPane(entry);
        JPanel gauge = pane();
        buildGaugePane(gauge);
        JPanel cphud = pane();
        buildCpHudPane(cphud);
        JPanel en2P = pane();
        buildEn2Pane(en2P);
        JPanel aahud = pane();
        buildAaHudPane(aahud);
        JPanel nahP = pane();
        buildNahPane(nahP);
        JPanel safetyP = pane();
        buildSafetyPane(safetyP);
        root = outer;

        // ====== 작업(WORK) 화면: [진행단계] | [마법사/전문가] | [실시간 로그] 가로 3단 ======
        // 오른쪽 로그 패널 — 먼저 만들어 EAST 에 둔다
        logArea = new JTextArea(16, 36);
        logArea.setEditable(false);
        logArea.setLineWrap(true);          // 박스 폭에 맞춰 줄바꿈(가로 스크롤 없음)
        logArea.setWrapStyleWord(false);
        logArea.setBackground(CARD);
        logArea.setForeground(TEXT);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        logArea.setMargin(new Insets(8, 8, 8, 8));
        JScrollPane logSp = new JScrollPane(logArea);
        logSp.setBorder(roundBorder(new Color(0x264463), 16, 2, 4));
        logSp.getViewport().setBackground(CARD);
        logSp.setBackground(CARD);
        logSection = new JPanel(new BorderLayout(0, 6));
        logSection.setOpaque(false);
        logSection.add(section("실시간 로그"), BorderLayout.NORTH);
        logSection.add(logSp, BorderLayout.CENTER);
        JPanel logBtns = row();
        logBtns.setBorder(new EmptyBorder(6, 0, 0, 0));
        logBtns.add(button("로그 저장", BTN, e -> saveLog()));
        logBtns.add(Box.createHorizontalStrut(8));
        logBtns.add(button("로그 지우기", BTN, e -> { if (logArea != null) logArea.setText(""); }));
        logBtns.add(Box.createHorizontalGlue());
        // 파일 받기·올리기 진행(안심주행 등): 평소엔 숨김, 전송 중에만 "받는 중 12.3 / 20.1 MB (61%)"
        progBar = new JProgressBar(0, 1000);
        progBar.setStringPainted(true);
        progBar.setVisible(false);
        JPanel logSouth = new JPanel(new BorderLayout(0, 6));
        logSouth.setOpaque(false);
        logSouth.add(progBar, BorderLayout.NORTH);
        logSouth.add(logBtns, BorderLayout.CENTER);
        logSection.add(logSouth, BorderLayout.SOUTH);
        logSection.setPreferredSize(new Dimension(360, 500));
        logSection.setMinimumSize(new Dimension(300, 200));

        JPanel workCol = new JPanel(new BorderLayout(16, 0));
        workCol.setOpaque(false);
        workCol.setAlignmentX(Component.LEFT_ALIGNMENT);

        // 머리말: 내 차 + 처음으로 + 초보/전문가 토글
        JPanel workHead = row();
        workHead.setMaximumSize(new Dimension(Integer.MAX_VALUE, 50));
        workHead.setBorder(new EmptyBorder(0, 0, 12, 0));   // 아래 블록(진행 단계·채팅)과 닿지 않게 간격
        workHeaderLabel = new JLabel("내 차");
        workHeaderLabel.setForeground(TEXT);
        workHeaderLabel.setFont(workHeaderLabel.getFont().deriveFont(Font.BOLD, 17f));
        JButton btnHome = button("← 처음으로", BTN, e -> showHome());
        workHead.add(workHeaderLabel);
        workHead.add(Box.createHorizontalStrut(14));
        workHead.add(btnHome);
        workHead.add(Box.createHorizontalGlue());
        workCol.add(workHead, BorderLayout.NORTH);

        // 왼쪽: 진행 단계
        sidebarRef = buildStepsSidebar();
        workCol.add(sidebarRef, BorderLayout.WEST);
        // 오른쪽: 실시간 로그
        workCol.add(logSection, BorderLayout.EAST);

        // 가운데(초보): 대화형 챗만. 설치 컨트롤(시작전확인·연결·릴리스·동작)은 전문가 뷰에 상주(대화가 뒤에서 조작).
        // 채팅 패널은 가운데를 꽉 채우고(고정 배경), 메시지는 그 안에서 위→아래로 쌓이며 넘칠 때만 내부 스크롤.
        chatArea = new JPanel();
        chatArea.setLayout(new BoxLayout(chatArea, BoxLayout.Y_AXIS));
        chatArea.setOpaque(false);
        chatArea.setBorder(new EmptyBorder(14, 14, 14, 14));
        // 채팅처럼 아래에서부터 쌓여 위로 올라감: 내용이 적으면 하단에 붙고, 넘치면 위로 밀리며 스크롤.
        ChatView chatTop = new ChatView(chatArea);
        chatScroll = new JScrollPane(chatTop, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        chatScroll.setBorder(null);
        chatScroll.setOpaque(false);
        chatScroll.getViewport().setOpaque(false);
        chatScroll.getVerticalScrollBar().setUnitIncrement(24);
        JPanel chatBox = new JPanel(new BorderLayout());   // 가운데를 채우는 채팅 패널(배경+테두리)
        chatBox.setBorder(roundBorder(new Color(0x264463), 16, 2, 4));
        chatBox.setBackground(CARD);
        chatBox.add(chatScroll, BorderLayout.CENTER);
        beginnerView = chatBox;

        // 설치 컨트롤(전문가 뷰에 상주) = 기능바 + 기능 본문
        JPanel installStep = new JPanel();
        installStepRef = installStep;
        installStep.setLayout(new BoxLayout(installStep, BoxLayout.Y_AXIS));
        installStep.setOpaque(false);
        installStep.setAlignmentX(Component.LEFT_ALIGNMENT);
        featureBar = row();
        installStep.add(featureBar);
        installStep.add(subLabel);
        installStep.add(Box.createVerticalStrut(6));
        featLayout = new CardLayout();
        featPanes = new JPanel(featLayout) {
            @Override public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                for (Component c : getComponents()) if (c.isVisible()) {
                    Insets in = getInsets();
                    return new Dimension(d.width, c.getPreferredSize().height + in.top + in.bottom);
                }
                return d;
            }
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        featPanes.setOpaque(false);
        featPanes.setAlignmentX(Component.LEFT_ALIGNMENT);
        featPanes.add(hud, String.valueOf(TAB_HUD));
        featPanes.add(aa, String.valueOf(TAB_AA));
        featPanes.add(nbt, String.valueOf(TAB_NBT));
        featPanes.add(entry, String.valueOf(TAB_ENTRY));
        featPanes.add(gauge, String.valueOf(TAB_GAUGE));
        featPanes.add(cphud, String.valueOf(TAB_CPHUD));
        featPanes.add(en2P, String.valueOf(TAB_EN2));
        featPanes.add(aahud, String.valueOf(TAB_AAHUD));
        featPanes.add(nahP, String.valueOf(TAB_NAH));
        featPanes.add(safetyP, String.valueOf(TAB_SAFETY));
        installStep.add(featPanes);

        startCardRef = startCard; connCardRef = connCard;
        expertView = new JPanel();
        expertView.setLayout(new BoxLayout(expertView, BoxLayout.Y_AXIS));
        expertView.setOpaque(false);
        expertView.setBorder(new EmptyBorder(10, 0, 0, 0));
        expertView.add(startCard);
        expertView.add(Box.createVerticalStrut(10));
        expertView.add(connCard);
        expertView.add(Box.createVerticalStrut(12));
        expertView.add(installStep);

        // 전문가 뷰는 위쪽 고정 + 자체 스크롤(NBT처럼 길어질 때만)
        JPanel expertTop = new JPanel(new BorderLayout());
        expertTop.setOpaque(false);
        expertTop.add(expertView, BorderLayout.NORTH);
        centerScroll = new JScrollPane(expertTop, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        centerScroll.setBorder(null);
        centerScroll.setOpaque(false);
        centerScroll.getViewport().setOpaque(false);
        centerScroll.getVerticalScrollBar().setUnitIncrement(24);

        modeLayout = new CardLayout();
        modeStack = new JPanel(modeLayout);
        modeStack.setOpaque(false);
        modeStack.add(beginnerView, "beginner");   // 채팅 패널(자체 내부 스크롤)
        modeStack.add(centerScroll, "expert");     // 전문가 뷰(자체 스크롤)
        workCol.add(modeStack, BorderLayout.CENTER);

        // ====== 차 고르기(HOME) 화면: 카드 선택 ======
        JPanel homeCol = new JPanel();
        homeCol.setLayout(new BoxLayout(homeCol, BoxLayout.Y_AXIS));
        homeCol.setOpaque(false);
        homeCol.setAlignmentX(Component.LEFT_ALIGNMENT);
        homeCol.add(section("어떤 차를 작업할까요?"));
        homeCol.add(sub("차에 달린 헤드유닛(내비 화면)에 맞는 것을 고르세요. 고르면 그 차에서 할 수 있는 기능만 보여줍니다. 작업 중에도 '처음으로'로 돌아올 수 있어요."));
        homeCol.add(Box.createVerticalStrut(6));
        homeCol.add(carCard(CAR_NBTEVO, "NBT Evo (iDrive 5·6)",
                "2016~2019년식 전후 · G30/G11/G01, F바디 LCI 등 · QNX",
                "CarPlay HUD 길안내 · Android Auto(NBT-AAD) · iDrive 게이지 · CarPlay 안심주행"));
        homeCol.add(Box.createVerticalStrut(10));
        homeCol.add(carCard(CAR_ENTRY, "EntryNav2 (iDrive 5·6 · 리눅스)",
                "EntryEVO 헤드유닛 · 네비 빠진 보급형 · 임베디드 리눅스",
                "EntryNav2 Android Auto · EntryNav2 CarPlay HUD 길안내"));
        homeCol.add(Box.createVerticalStrut(10));
        homeCol.add(carCard(CAR_NBT, "NBT (구형 iDrive)",
                "2013~2016년식 전후 · F10/F30/F15/F25 등 · 구형 NBT(QNX)",
                "Android Auto · CarPlay (NBT AA/CP)"));

        // ====== 두 화면을 겹쳐 담고 전환 ======
        mainLayout = new CardLayout();
        mainStack = new JPanel(mainLayout) {
            @Override public Dimension getPreferredSize() {
                for (Component c : getComponents()) if (c.isVisible()) return c.getPreferredSize();
                return super.getPreferredSize();
            }
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        mainStack.setOpaque(false);
        mainStack.setAlignmentX(Component.LEFT_ALIGNMENT);
        mainStack.add(homeCol, "home");
        mainStack.add(workCol, "work");
        root.add(Box.createVerticalStrut(6));
        root.add(mainStack);

        lockedTo = root.getComponentCount();
        // (로그 패널은 이제 작업 화면 오른쪽(workCol EAST)에 있음)
        JLabel ver = new JLabel("버전 " + System.getProperty("app.version", "dev") + "  ·  by. Musthav");
        ver.setForeground(SUB);
        ver.setAlignmentY(Component.CENTER_ALIGNMENT);
        ver.setToolTipText("눌러서 업데이트 확인");
        ver.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        ver.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) { log("· 앱 업데이트 확인 중…"); checkAppUpdate(true); }
        });
        JButton btnCheckUpdate = button("업데이트 확인", BTN, e -> { log("· 앱 업데이트 확인 중…"); checkAppUpdate(true); });
        btnCheckUpdate.setAlignmentY(Component.CENTER_ALIGNMENT);
        tabTest = testToggleButton();
        JPanel bottomRow = row();
        bottomRow.setBorder(new EmptyBorder(10, 0, 2, 0));   // 위아래 여백(상하), 좌우는 카드와 같은 가장자리에 맞춤
        bottomRow.add(ver);
        bottomRow.add(Box.createHorizontalGlue());
        bottomRow.add(tabTest);                             // 업데이트 확인 왼편: 테스트 모드 ↔ 종료
        bottomRow.add(Box.createHorizontalStrut(8));
        bottomRow.add(btnCheckUpdate);
        root.add(Box.createVerticalGlue());   // 하단 바를 창 맨 밑으로 밀기
        root.add(bottomRow);

        f.setContentPane(root);   // 전체 창은 스크롤 없음(가운데·로그만 내부 스크롤)
        f.pack();
        // 스크롤 없이 한눈에 보이도록 화면 안에서 적당히 키운다.
        Dimension pref = f.getPreferredSize();
        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        // 창을 전반적으로 크게: 내용을 한눈에 담도록. 로그는 박스 스크롤, 가운데는 창보다 길 때만 스크롤.
        f.setSize(Math.min(Math.max(pref.width + 20, 1340), screen.width - 40),
                Math.min(Math.max(pref.height + 10, 900), screen.height - 56));
        f.setLocationRelativeTo(null);
        this.frame = f;
        f.setVisible(true);

        loadPrefs();
        checkAppUpdate(false);
        initGate();
        showHome();   // 처음엔 차 고르기 화면
        log("준비됨. 먼저 '어떤 차를 작업할까요?'에서 차를 고르세요. 그 차에서 할 수 있는 기능만 보여줍니다.");
        refresh();
    }

    // ------------------------------------------------------------------ 차 고르기 / 기능 화면 전환

    /** 차(헤드유닛) 카드 한 장. '이 차예요'를 누르면 그 차의 작업 화면으로 들어간다. */
    private JPanel carCard(int car, String name, String era, String canDo) {
        JPanel c = card();
        JLabel t = new JLabel(name);
        t.setForeground(TEXT);
        t.setFont(t.getFont().deriveFont(Font.BOLD, 19f));
        t.setAlignmentX(Component.LEFT_ALIGNMENT);
        t.setBorder(new EmptyBorder(4, 0, 2, 0));
        JPanel left = new JPanel();
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        left.setOpaque(false);
        left.add(t);
        // 년식·차종 줄(era)은 표시하지 않음 — 제목 + '할 수 있는 일'만
        JLabel can = new JLabel("할 수 있는 일: " + canDo);
        can.setForeground(ACCENT);
        can.setFont(can.getFont().deriveFont(Font.BOLD, 13f));
        can.setAlignmentX(Component.LEFT_ALIGNMENT);
        can.setBorder(new EmptyBorder(4, 0, 0, 0));
        left.add(can);
        JPanel r = row();
        r.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        r.setBorder(new EmptyBorder(8, 0, 0, 0));   // 카드 위 여백(6)과 아래 여백(14)을 맞춤
        r.add(left);
        r.add(Box.createHorizontalGlue());
        r.add(button("이 차예요  →", ACCENT, e -> selectCar(car)));
        c.add(r);
        return c;
    }

    private int[] carFeatures(int car) {
        switch (car) {
            case CAR_NBT:    return new int[]{TAB_NBT};
            // 2026-12-20 사용자: iDrive 게이지는 무제한 승인만
            case CAR_NBTEVO: return expertAllowed() ? new int[]{TAB_HUD, TAB_AA, TAB_NAH, TAB_GAUGE, TAB_SAFETY}
                                                     : new int[]{TAB_HUD, TAB_AA, TAB_NAH, TAB_SAFETY};
            case CAR_ENTRY:  return new int[]{TAB_ENTRY, TAB_CPHUD, TAB_AAHUD};
            default:         return new int[0];
        }
    }

    private static String carName(int car) {
        return car == CAR_NBT ? "NBT (구형 iDrive)"
             : car == CAR_NBTEVO ? "NBT Evo (iDrive 5·6)"
             : "EntryNav2 (iDrive 5·6)";
    }

    private static String featureName(int idx) {
        switch (idx) {
            case TAB_HUD:   return "CarPlay HUD";
            case TAB_AA:    return "Android Auto";
            case TAB_NBT:   return "NBT AA/CP";
            case TAB_ENTRY: return "EntryNav2 AA";
            case TAB_GAUGE: return "iDrive 게이지";
            case TAB_CPHUD: return "EntryNav2 CarPlay HUD";
            case TAB_EN2:   return "EntryNav2 CarPlay HUD";
            case TAB_AAHUD: return "EntryNav2 AA HUD";
            case TAB_NAH:   return "Android Auto HUD";
            case TAB_SAFETY: return "CarPlay 안심주행";
            default:        return "";
        }
    }

    /** 차 고르기 화면으로. */
    private void showHome() {
        curCar = -1;
        if (logSection != null) logSection.setVisible(false);
        mainLayout.show(mainStack, "home");
        restack();
    }

    /** 실시간 로그를 텍스트 파일로 저장. */
    private void saveLog() {
        if (logArea == null) return;
        String ts = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date());
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("로그 저장");
        fc.setSelectedFile(new File("mini-installer-log-" + ts + ".txt"));
        if (fc.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        try {
            java.nio.file.Files.write(f.toPath(), logArea.getText().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            log("· 로그를 저장했습니다: " + f.getAbsolutePath());
        } catch (Exception ex) {
            log("· 로그 저장 실패: " + ex.getMessage());
            JOptionPane.showMessageDialog(frame, "로그 저장 실패: " + ex.getMessage(), "오류", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** 프로그램 종료(확인 후). */
    private void quitApp() {
        int r = JOptionPane.showConfirmDialog(frame, "프로그램을 종료할까요?", "종료",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (r == JOptionPane.YES_OPTION) { try { closeSession(); } catch (Exception ignored) {} System.exit(0); }
    }

    // ===================== 최신 빌드 전부 미리 받기 (버튼) =====================

    /** '최신 빌드 전부 미리 받기' 버튼: 인터넷(유선/Wi-Fi) 확인 후 모든 기능의 최신 빌드를 미리 받아둔다(무선 OBD 대비). */
    private void prefetchAllLatest() { prefetchAll(true); }

    // 초보용 대화의 '최신 릴리스 미리 다운로드' 결과(2026-12-19): 받은 수, 못 받은 수, 인터넷 없음
    private volatile int pfOk, pfFail;
    private volatile boolean pfNoNet;

    /** retryDialog: 인터넷이 없을 때 다시 시도 창을 띄울지(버튼). 대화에서는 대화가 직접 묻는다. */
    private void prefetchAll(boolean retryDialog) {
        if (busy) { log("· 다른 작업이 끝난 뒤 다시 시도하세요."); return; }
        pfOk = pfFail = 0; pfNoNet = false;
        bg("최신 빌드 미리 받기", () -> {
            if (!internetOk()) {
                pfNoNet = true;
                log("✗ 인터넷에 연결돼 있지 않아요. 유선 또는 Wi-Fi로 연결한 뒤 다시 받아 주세요.");
                if (retryDialog) SwingUtilities.invokeLater(this::showPrefetchRetry);
                return;
            }
            log("· 인터넷 연결 확인됨(유선/Wi-Fi). 최신 빌드 미리 받기를 시작합니다…");
            int ok = 0, fail = 0;
            if (prefetchOne("CarPlay HUD", () -> ensurePayload(pickRelease()))) ok++; else fail++;
            if (prefetchOne("Android Auto", () -> ensureAaPayload(aaSource()))) ok++; else fail++;
            if (prefetchOne("NBT AA/CP", this::ensureNbtPayload)) ok++; else fail++;
            if (prefetchOne("EntryNav2 AA", this::ensureEntryPayload)) ok++; else fail++;
            if (expertAllowed()) { if (prefetchOne("iDrive 게이지", this::ensureGaugePayload)) ok++; else fail++; }   // 무제한 승인만
            if (prefetchOne("EntryNav2 CarPlay HUD Wide View", this::ensureEn2Payload)) ok++; else fail++;
            if (prefetchOne("EntryNav2 AA HUD", this::ensureAahudPayload)) ok++; else fail++;
            if (prefetchOne("Android Auto HUD", this::ensureNahPayload)) ok++; else fail++;
            pfOk = ok; pfFail = fail;
            log("· 미리 받기 완료 — 성공 " + ok + ", 실패 " + fail + ". 이제 무선 OBD로 차에 연결해도 바로 설치할 수 있어요.");
            if (fail > 0) log("· 일부는 못 받았어요. 인터넷을 확인하고 각 기능에서 '미리 받기'로 다시 받을 수 있어요.");
        });
    }

    private interface PrefetchJob { void run() throws Exception; }
    private boolean prefetchOne(String name, PrefetchJob job) {
        try { log("· [" + name + "] 최신 빌드 받는 중…"); job.run(); log("  ✓ " + name + " 준비됨"); return true; }
        catch (Exception e) { log("  ✗ " + name + " 실패: " + (e.getMessage() == null ? e.toString() : e.getMessage())); return false; }
    }

    private void showPrefetchRetry() {
        int r = JOptionPane.showConfirmDialog(frame,
                "인터넷에 연결돼 있지 않습니다.\n유선 또는 Wi-Fi로 연결한 뒤 다시 시도할까요?",
                "인터넷 확인", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (r == JOptionPane.YES_OPTION) prefetchAllLatest();
    }

    /** 유선/Wi-Fi 상관없이 인터넷(GitHub)에 닿는지 빠르게 확인. */
    private boolean internetOk() {
        for (String host : new String[]{"api.github.com", "github.com"}) {
            try (java.net.Socket s = new java.net.Socket()) {
                s.connect(new java.net.InetSocketAddress(host, 443), 3000);
                return true;
            } catch (Exception ignored) {}
        }
        return false;
    }

    /** 차를 골라 작업 화면으로. 초보=대화 시작, 전문가=컨트롤 화면. */
    private void selectCar(int car) {
        if (car != CAR_NBTEVO && !expertAllowed()) { JOptionPane.showMessageDialog(frame, "엔트리내비2·NBT 는 무제한 승인을 받은 분만 쓸 수 있어요.", "승인 필요", JOptionPane.INFORMATION_MESSAGE); return; }   // 2026-12-19 사용자: EntryNav2·NBT 는 무제한 승인만
        curCar = car;
        workHeaderLabel.setText("내 차: " + carName(car));
        int[] fs = carFeatures(car);
        if (logSection != null) logSection.setVisible(true);
        selectFeature(fs.length > 0 ? fs[0] : TAB_HUD);   // 기본 기능 준비(전문가 뷰 + curTab)
        if (chatArea != null) chatArea.removeAll();       // 새 대화 시작
        mainLayout.show(mainStack, "work");
        if (expertMode && expertAllowed()) setMode(true);
        else { expertMode = false; if (tabBeginner != null) tabBeginner.repaint(); if (tabExpert != null) tabExpert.repaint(); sidebarRef.setVisible(true); modeLayout.show(modeStack, "beginner"); convStart(); }
    }

    /** 왼쪽 진행 단계 사이드바(준비 → 연결 → 기능 설치 → 마무리). */
    private JPanel buildStepsSidebar() {
        JPanel side = new JPanel();
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setOpaque(false);
        side.setBorder(new EmptyBorder(10, 0, 0, 6));
        side.setPreferredSize(new Dimension(172, 10));
        side.setMaximumSize(new Dimension(172, Integer.MAX_VALUE));
        JLabel head = new JLabel("진행 단계");
        head.setForeground(SUB);
        head.setFont(head.getFont().deriveFont(Font.BOLD, 13f));
        head.setAlignmentX(Component.LEFT_ALIGNMENT);
        head.setBorder(new EmptyBorder(0, 2, 8, 0));
        side.add(head);
        int n = STEP_NAMES.length;
        stepRows = new JPanel[n];
        stepNums = new JLabel[n];
        stepTexts = new JLabel[n];
        for (int i = 0; i < n; i++) {
            JPanel r = new JPanel();
            r.setLayout(new BoxLayout(r, BoxLayout.X_AXIS));
            r.setOpaque(false);
            r.setAlignmentX(Component.LEFT_ALIGNMENT);
            r.setBorder(new EmptyBorder(5, 0, 5, 0));
            JLabel num = new JLabel(String.valueOf(i + 1), SwingConstants.CENTER);
            num.setOpaque(true);
            num.setBackground(TAB_UNSEL);
            num.setForeground(Color.WHITE);
            num.setPreferredSize(new Dimension(26, 26));
            num.setMaximumSize(new Dimension(26, 26));
            num.setMinimumSize(new Dimension(26, 26));
            num.setFont(num.getFont().deriveFont(Font.BOLD, 13f));
            num.setBorder(roundBorder(TAB_UNSEL, 13, 0, 0));
            JLabel txt = new JLabel("  " + STEP_NAMES[i]);
            txt.setForeground(SUB);
            txt.setFont(txt.getFont().deriveFont(Font.BOLD, 13f));
            r.add(num);
            r.add(txt);
            r.add(Box.createHorizontalGlue());
            stepRows[i] = r; stepNums[i] = num; stepTexts[i] = txt;
            side.add(r);
        }
        side.add(Box.createVerticalGlue());
        return side;
    }

    /** 사이드바 진행 단계 강조(0 준비 · 1 연결 · 2 기능 설치 · 3 마무리). */
    private void updateSidebar(int n) {
        wizStep = n;
        if (stepRows == null) return;
        for (int i = 0; i < stepRows.length; i++) {
            boolean active = i == n, done = i < n;
            Color c = active ? ACCENT : done ? OK : TAB_UNSEL;
            stepNums[i].setBackground(c);
            stepNums[i].setBorder(roundBorder(c, 13, 0, 0));
            stepNums[i].setText(done ? "✓" : String.valueOf(i + 1));
            stepTexts[i].setForeground(active ? TEXT : SUB);
        }
    }

    // ===================== 대화형(초보) 엔진 =====================

    private static final class Choice { final String label; final Runnable act; Choice(String l, Runnable a) { label = l; act = a; } }
    private Choice ch(String label, Runnable act) { return new Choice(label, act); }

    /** 고를 수 있는 답 말풍선들(오른쪽). 하나 누르면 그 줄은 사라지고, 내 답 말풍선이 찍힌 뒤 동작 실행. */
    private void choices(Choice... cs) {
        if (chatArea == null) return;
        final JPanel group = new JPanel();
        group.setLayout(new BoxLayout(group, BoxLayout.Y_AXIS));
        group.setOpaque(false);
        group.setAlignmentX(Component.LEFT_ALIGNMENT);
        for (Choice c : cs) {
            final Choice cc = c;
            JButton b = choiceBubble(c.label);
            b.addActionListener(e -> {
                if (busy) return;
                chatArea.remove(group);
                addBubble(cc.label, false);     // 내가 고른 답(오른쪽)
                chatArea.revalidate(); chatArea.repaint();
                cc.act.run();
            });
            JPanel line = new JPanel();
            line.setLayout(new BoxLayout(line, BoxLayout.X_AXIS));
            line.setOpaque(false);
            line.setAlignmentX(Component.LEFT_ALIGNMENT);
            line.setBorder(new EmptyBorder(3, 0, 3, 0));
            line.add(Box.createHorizontalGlue());
            line.add(b);
            group.add(line);
        }
        int bw = 0;   // 선택지 버튼은 모두 같은 폭(가장 긴 것)으로 — 오른쪽 끝과 왼쪽 끝이 함께 맞도록
        for (Component l : group.getComponents()) for (Component k : ((Container) l).getComponents())
            if (k instanceof JButton) bw = Math.max(bw, k.getPreferredSize().width);
        for (Component l : group.getComponents()) for (Component k : ((Container) l).getComponents())
            if (k instanceof JButton) { Dimension d = new Dimension(bw, k.getPreferredSize().height); k.setPreferredSize(d); k.setMaximumSize(d); }
        chatArea.add(group);
        chatArea.revalidate();
        chatArea.repaint();
        chatScrollToBottom();
    }

    /** 선택지 말풍선(누를 수 있는 파란 둥근 버튼). */
    private JButton choiceBubble(String label) {
        final int arc = 16;
        JButton b = new JButton(label) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                Color fill = TAB_SEL;
                if (getModel().isPressed()) fill = fill.darker();
                else if (getModel().isRollover()) fill = brighten(fill);
                g2.setColor(fill);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
                g2.setColor(Color.WHITE);
                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(getText(), (getWidth() - fm.stringWidth(getText())) / 2, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
                g2.dispose();
            }
        };
        b.setContentAreaFilled(false); b.setBorderPainted(false); b.setFocusPainted(false); b.setOpaque(false);
        b.setFont(b.getFont().deriveFont(Font.BOLD, 14f));
        b.setBorder(new EmptyBorder(10, 18, 10, 18));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setMaximumSize(new Dimension(520, 60));
        return b;
    }

    /** 비동기 작업(연결·설치 등)을 돌리고, 끝나면(busy=false) onDone 실행. lastError 로 성공/실패 구분. */
    private void convRun(Runnable trigger, Runnable onDone) {
        lastError = null;
        trigger.run();                       // bg(...) 가 busy=true 로 만든다
        final javax.swing.Timer[] t = new javax.swing.Timer[1];
        t[0] = new javax.swing.Timer(150, e -> {
            if (!busy) { t[0].stop(); onDone.run(); }
        });
        t[0].setInitialDelay(300);
        t[0].start();
    }

    // ===================== 대화 흐름 =====================

    /** 초보용 시작(2026-12-19 사용자): 시작할 때마다(처음 화면에서 돌아와도) 최신 릴리스를 모두 미리 받을지 먼저 묻는다(차에서 무선 OBD 는 인터넷이 없을 수 있음). */
    private void convStart() {
        updateSidebar(0);
        aiSay("시작하기 전에, 최신 릴리스를 모두 미리 다운로드할까요? 차에 무선 OBD 로 연결하면 인터넷이 끊길 수 있어서, "
                + "지금 받아 두면 차에서 바로 설치할 수 있어요.");
        choices(
                ch("확인 (다운로드)", this::convPrefetch),
                ch("건너뛰기", this::convSafety)
        );
    }

    private void convPrefetch() {
        if (busy) { aiSay("다른 작업이 끝나면 다시 받을게요. 우선 다음으로 넘어갈게요."); convSafety(); return; }
        aiSay("최신 릴리스를 받을게요. 몇 분 걸릴 수 있어요. 잠깐만요…");
        convRun(() -> prefetchAll(false), () -> {
            if (pfNoNet) {
                aiSay("인터넷에 연결돼 있지 않아요. 유선이나 Wi-Fi 로 인터넷에 연결한 뒤 다시 받을까요?");
                choices(ch("다시 받기", this::convPrefetch), ch("건너뛰고 시작", this::convSafety));
                return;
            }
            if (pfFail == 0) aiSay("모두 받았어요 ✓ (" + pfOk + "개)");
            else aiSay(pfOk + "개는 받았고 " + pfFail + "개는 못 받았어요. 못 받은 건 인터넷이 될 때 다시 받을 수 있어요.");
            convSafety();
        });
    }

    private void convSafety() {
        updateSidebar(0);
        aiSay(carName(curCar) + " 작업을 시작할게요. 이 작업은 헤드유닛 고장 위험이 있고 책임은 본인에게 있어요. "
                + "차는 정차한 채로 시동(ACC)을 켜 주세요. (SSH 는 이미 열려 있어야 해요.) 준비됐나요?");
        choices(
                ch("네, 확인했어요", () -> { ck1.setSelected(true); ck2.setSelected(true); refresh(); convConnMethod(); }),
                ch("아니요 (처음으로)", this::showHome)
        );
    }

    private void convConnMethod() {
        updateSidebar(1);
        aiSay("헤드유닛에 어떻게 연결할까요?");
        choices(
                ch("유선 (ENET/USB 케이블)", () -> { if (rbWired != null) rbWired.setSelected(true); convConnect(); }),
                ch("무선 (Wi-Fi OBD)", () -> { if (rbWireless != null) rbWireless.setSelected(true); convConnect(); })
        );
    }

    private void convConnect() {
        if (testMode) {
            aiSay("테스트 모드예요. 실제 차량에는 연결하지 않고 연결된 것처럼 진행해요. 잠깐만요…");
            convRun(() -> bg("테스트 연결", () -> { Thread.sleep(400); log("· (테스트) 헤드유닛 탐색…"); Thread.sleep(500); log("· (테스트) 연결 성공"); }),
                    () -> { connected = true; if (connDot != null) connDot.repaint(); aiSay("연결됐어요 ✓ (테스트)"); convPickFeature(); });
            return;
        }
        aiSay("연결할게요. IP·포트·비밀번호는 자동으로 맞춰요. 잠깐만요…");
        ipField.setText("");   // 자동 탐색
        convRun(() -> { if (curTab == TAB_CPHUD) onCpStatus(); else if (curTab == TAB_EN2) onEn2Status(); else if (curTab == TAB_AAHUD) onAhStatus(); else onConnectStatus(); }, () -> {
            boolean ok = lastError == null && hu != null && hu.alive();
            connected = ok; if (connDot != null) connDot.repaint();
            if (ok) { aiSay("연결됐어요 ✓"); convPickFeature(); }
            else {
                aiSay("연결이 안 됐어요" + (lastError != null ? " (" + lastError + ")" : "") + ". 어떻게 할까요?");
                choices(ch("다시 연결", this::convConnect),
                        ch("연결 방법 다시 고르기", this::convConnMethod),
                        ch("처음으로", this::showHome));
            }
        });
    }

    private void convPickFeature() {
        updateSidebar(2);
        aiSay("무엇을 설치할까요?");
        int[] fs = carFeatures(curCar);
        Choice[] cs = new Choice[fs.length + 2];
        for (int i = 0; i < fs.length; i++) {
            final int idx = fs[i];
            if (idx == TAB_SAFETY) {
                cs[i] = ch("CarPlay 안심주행 패치", () -> { selectFeature(idx); convSafetyStart(); });
            } else {
                cs[i] = ch(featureName(idx) + " 설치", () -> { selectFeature(idx); convLoadRelease(); });
            }
        }
        cs[fs.length] = ch("문제가 있어요 → 복구(되돌리기)", this::convPickRestore);   // 12/21: 설치 없이 복구만
        cs[fs.length + 1] = ch("처음으로", this::showHome);
        choices(cs);
    }

    /** 12/21 (사용자): 초보용에서도 설치 없이 바로 복구 — 기능을 고르면 전문가용 '되돌리기'와 같은 동작. */
    private void convPickRestore() {
        updateSidebar(2);
        aiSay("어떤 기능을 순정으로 되돌릴까요? (전문가용 '되돌리기'와 같아요)");
        int[] fs = carFeatures(curCar);
        Choice[] cs = new Choice[fs.length + 1];
        for (int i = 0; i < fs.length; i++) {
            final int idx = fs[i];
            if (idx == TAB_SAFETY) {
                cs[i] = ch("CarPlay 안심주행 패치 복구", () -> { selectFeature(idx); convConfirmRestore(true); });
            } else {
                cs[i] = ch(featureName(idx) + " 복구", () -> { selectFeature(idx); convConfirmRestore(false); });
            }
        }
        cs[fs.length] = ch("취소", this::convPickFeature);
        choices(cs);
    }

    private void convConfirmRestore(boolean safetyPatch) {
        aiSay((safetyPatch ? "CarPlay 안심주행 패치" : featureName(curTab)) + " 을(를) 순정으로 되돌릴까요?"
                + (safetyPatch ? "" : " (CarPlay HUD 는 예전에 남은 HUD 프로그램까지 같이 지워요)"));
        choices(ch("되돌릴게요", safetyPatch ? this::convSafetyRestoreStart : this::convUninstall), ch("취소", this::convPickFeature));
    }

    private void convLoadRelease() {
        if (testMode) {
            aiSay(featureName(curTab) + " 의 설치할 버전을 불러올게요… (테스트)");
            convRun(() -> bg("테스트 버전", () -> { Thread.sleep(500); log("· (테스트) 버전 목록 불러옴"); }),
                    () -> {
                        aiSay("어떤 버전으로 설치할까요? (테스트라 실제 버전은 아니에요)");
                        String[] fake = {"v9.9.9  (최신·테스트)", "v9.9.8  (테스트)", "v9.9.7  (테스트)"};
                        Choice[] cs = new Choice[fake.length + 1];
                        for (int i = 0; i < fake.length; i++) { final String fl = fake[i]; cs[i] = ch(fl, () -> convConfirmInstallTest(fl)); }
                        cs[fake.length] = ch("다른 기능", this::convPickFeature);
                        choices(cs);
                    });
            return;
        }
        if (curTab == TAB_HUD && localPayloadOn() && !convSkipLocal) { convAskLocal(); return; }   // 12/21: 직접 고른 파일이 있으면 먼저 알림
        convSkipLocal = false;
        aiSay(featureName(curTab) + " 의 설치할 버전을 불러올게요…");
        convRun(this::convLoadReleasesForTab, () -> {
            java.util.List<Ota.Release> rs = convReleaseList();
            if (rs == null || rs.isEmpty()) {
                aiSay("불러온 버전이 없어요" + (lastError != null ? " (" + lastError + ")" : "") + ". 인터넷을 확인하고 다시 해볼까요?");
                if (curTab == TAB_HUD) choices(ch("다시 불러오기", this::convLoadRelease), ch("설치 파일 직접 선택 (zip)", this::convPickLocal), ch("다른 기능", this::convPickFeature), ch("처음으로", this::showHome));
                else choices(ch("다시 불러오기", this::convLoadRelease), ch("다른 기능", this::convPickFeature), ch("처음으로", this::showHome));
                return;
            }
            aiSay("어떤 버전으로 설치할까요? (맨 위가 최신)");
            int n = Math.min(rs.size(), 6);
            Choice[] cs = new Choice[n + 1];
            for (int i = 0; i < n; i++) {
                final int idx = i;
                final Ota.Release r = rs.get(i);
                cs[i] = ch(r.label() + (i == 0 ? "  (최신)" : ""), () -> { convSetReleaseIndex(idx); convConfirmInstall(r); });
            }
            cs[n] = ch("다른 기능", this::convPickFeature);
            if (curTab == TAB_HUD) {   // 12/21: 릴리스 대신 설치 파일(zip) 직접 고르기
                Choice[] c2 = java.util.Arrays.copyOf(cs, n + 2);
                c2[n] = ch("설치 파일 직접 선택 (zip)", this::convPickLocal);
                c2[n + 1] = cs[n];
                cs = c2;
            }
            choices(cs);
        });
    }

    // ---- 12/21: 초보용에서 설치 파일 직접 고르기 (전문가용 '설치 파일 직접 선택'과 같은 파일·같은 저장)
    private boolean convSkipLocal;

    private void convAskLocal() {
        aiSay("직접 고른 설치 파일이 있어요: " + localPayloadName() + "\n이 파일로 설치할까요? (릴리스 대신 이 파일이 들어가요)");
        choices(ch("이 파일로 설치할게요", this::convInstall), ch("다른 파일 고르기", this::convPickLocal),
                ch("릴리스로 설치 (선택 해제)", () -> { clearLocalPayload(); convSkipLocal = true; convLoadRelease(); }),
                ch("다른 기능", this::convPickFeature));
    }

    private void convPickLocal() {
        aiSay("설치 파일(mini-hud-payload-V….zip)을 골라 주세요.");
        convRun(this::pickLocalPayload, this::convAfterLocalPick);
    }

    private void convAfterLocalPick() {
        if (localPayloadOn()) convAskLocal();
        else {
            aiSay("설치 파일을 고르지 않았거나 CarPlay HUD 설치 파일이 아니에요" + (lastError != null ? " (" + lastError + ")" : "") + ". 어떻게 할까요?");
            choices(ch("다시 고르기", this::convPickLocal), ch("릴리스로 설치", () -> { convSkipLocal = true; convLoadRelease(); }), ch("다른 기능", this::convPickFeature));
        }
    }

    private void convConfirmInstall(Ota.Release r) {
        aiSay(featureName(curTab) + " · " + r.tag + " 을(를) 설치할까요?");
        choices(
                ch("설치할게요", this::convInstall),
                ch("다른 버전", this::convLoadRelease),
                ch("취소", this::convPickFeature)
        );
    }

    /** 테스트 모드 설치 확인(가짜 버전 라벨). */
    private void convConfirmInstallTest(String label) {
        aiSay(featureName(curTab) + " · " + label + " 을(를) 설치할까요? (테스트라 실제로는 설치되지 않아요)");
        choices(
                ch("설치할게요", this::convInstall),
                ch("다른 버전", this::convLoadRelease),
                ch("취소", this::convPickFeature)
        );
    }

    private void convInstall() {
        if (testMode) {
            updateSidebar(2);
            aiSay("설치를 시작할게요. (테스트라 실제로는 아무것도 바뀌지 않아요) 오른쪽 '실시간 로그'를 보세요…");
            convRun(() -> bg("테스트 설치", () -> {
                String[] steps = {"· (테스트) 내려받기…", "· (테스트) 검증…", "· (테스트) 적용…", "· (테스트) 마무리…"};
                for (String s : steps) { Thread.sleep(600); log(s); }
                log("✓ (테스트) 설치 완료");
            }), () -> {
                updateSidebar(3);
                aiSay("설치가 끝났어요! ✓ (테스트) 이제 어떻게 할까요?");
                choices(
                        ch("완료(재부팅)", this::convReboot),
                        ch("복구(문제시)", this::convUninstall),
                        ch("추가 설치", this::convPickFeature),
                        ch("프로그램 종료", this::quitApp)
                );
            });
            return;
        }
        updateSidebar(2);
        aiSay("설치를 시작할게요. 오른쪽 '실시간 로그'에 진행 상황이 나와요…");
        convRun(this::convInstallForTab, () -> {
            if (lastError == null) {
                updateSidebar(3);
                aiSay("설치가 끝났어요! ✓ 이제 어떻게 할까요?");
                choices(
                        ch("완료(재부팅)", this::convReboot),
                        ch("복구(문제시)", this::convUninstall),
                        ch("추가 설치", this::convPickFeature),
                        ch("프로그램 종료", this::quitApp)
                );
            } else {
                aiSay("설치 중 문제가 있었어요: " + lastError + ". 어떻게 할까요?");
                choices(ch("다시 설치", this::convInstall), ch("다른 기능", this::convPickFeature), ch("처음으로", this::showHome));
            }
        });
    }

    private void convReboot() {
        if (testMode) {
            aiSay("헤드유닛을 재부팅할게요… (테스트)");
            convRun(() -> bg("테스트 재부팅", () -> { Thread.sleep(700); log("· (테스트) 재부팅 신호 전송"); }),
                    () -> { aiSay("재부팅을 보냈어요(테스트). 화면이 꺼졌다 돌아오면 끝이에요. 더 할까요?"); choices(ch("다른 기능 설치", this::convPickFeature), ch("처음으로", this::showHome)); });
            return;
        }
        aiSay("헤드유닛을 재부팅할게요…");
        convRun(this::convRebootForTab, () -> {
            aiSay("재부팅을 보냈어요. 화면이 꺼졌다 돌아오면 끝이에요. 더 할까요?");
            choices(ch("다른 기능 설치", this::convPickFeature), ch("처음으로", this::showHome));
        });
    }

    private void convUninstall() {
        if (testMode) {
            aiSay("방금 설치한 걸 되돌릴게요… (테스트)");
            convRun(() -> bg("테스트 복원", () -> { Thread.sleep(700); log("· (테스트) 순정 복원 신호 전송"); }),
                    () -> { aiSay("순정으로 되돌렸어요 ✓ (테스트) 더 할까요?"); choices(ch("다른 기능 설치", this::convPickFeature), ch("처음으로", this::showHome)); });
            return;
        }
        aiSay("설치된 걸 순정으로 되돌릴게요…");
        convRun(this::convUninstallForTab, () -> {
            aiSay(lastError == null ? "순정으로 되돌렸어요 ✓ 더 할까요?" : "되돌리는 중 문제가 있었어요: " + lastError);
            choices(ch("다른 기능 설치", this::convPickFeature), ch("처음으로", this::showHome));
        });
    }

    // ===================== CarPlay 안심주행(무목적지 안내음) 패치 =====================

    private JCheckBox safetyUsb;

    /** 전문가용 안심주행 패널. */
    private void buildSafetyPane(JPanel root) {
        root.add(section("CarPlay 안심주행 (무목적지 안내음)"));
        root.add(sub("목적지를 넣지 않아도 길안내 음성이 나오게 Connectivity 를 패치합니다. 원본은 자동 백업되어 언제든 복원할 수 있어요. NBT Evo(EVO ID6) 전용."));
        safetyUsb = new JCheckBox("USB에도 원본 백업 (t_Connectivity.orig)");
        safetyUsb.setOpaque(false);
        safetyUsb.setForeground(TEXT);
        safetyUsb.setAlignmentX(Component.LEFT_ALIGNMENT);
        root.add(safetyUsb);
        root.add(Box.createVerticalStrut(10));
        JPanel grid = new JPanel(new GridLayout(2, 3, 10, 10));   // 2행 3열 · 가로세로 균일 간격
        grid.setOpaque(false);
        grid.setAlignmentX(Component.LEFT_ALIGNMENT);
        grid.add(button("진단", BTN, e -> safetyRun("안심주행 진단", () -> safety().diagnose())));
        grid.add(button("패치", OK, e -> safetyRun("안심주행 패치", () -> safety().patch(safetyUsb.isSelected()))));
        grid.add(button("상태 확인", BTN, e -> safetyRun("안심주행 상태", () -> safety().status())));
        grid.add(button("재부팅", BTN, e -> safetyRun("안심주행 재부팅", () -> safety().rebootViaSsh(false))));
        grid.add(button("원본 복원(.orig)", WARN, e -> safetyRun("안심주행 복원", () -> safety().restoreFromOrig())));
        grid.add(button("원본파일 저장", ACCENT, e -> onSafetySaveOrig()));
        grid.setMaximumSize(new Dimension(560, 96));
        root.add(grid);
        root.add(sub("'원본파일 저장'은 차량의 원본 Connectivity(백업 .orig, 없으면 원본 상태의 라이브 파일)를 원하는 위치에 저장합니다 — 만일을 대비한 개인 백업용."));
    }

    /** 원본 Connectivity 파일을 PC 의 원하는 위치에 저장. 위치를 먼저 고른 뒤 백그라운드로 받아 쓴다. */
    /** ADAS 칸 버튼: 0 켜기(데모) 1 끄기 2 DB 업데이트 3 신호 스캔 4 캡쳐 시작 5 캡쳐 로그 받기
     *  6 구간 표시 76/80 7 표시 88/80 8 표시 끄기 9 재생 시험 10 재생 중지 11 HMI 프로세스 수집 12 순정 MOST 덤프 */
    private void onAdas(int what) {
        if (hu == null || !hu.alive()) { log("· 먼저 '상태확인'으로 헤드유닛에 연결하세요."); return; }
        new Thread(() -> {
            try {
                com.evo6.minihud.core.AdasTestEngine t = new com.evo6.minihud.core.AdasTestEngine(hu, this::log);
                com.evo6.minihud.core.AdasCaptureEngine cap = new com.evo6.minihud.core.AdasCaptureEngine(hu, this::log);
                switch (what) {
                    case 0: new com.evo6.minihud.core.HudLayoutEngine(hu, this::log).enableAdasDemo(); break;
                    case 1: new com.evo6.minihud.core.HudLayoutEngine(hu, this::log).setAdas(false); log("· ADAS 껐습니다."); break;
                    case 2: log("· 과속카메라 DB: 최신본 받는 중… (인터넷 필요)"); com.evo6.minihud.core.AdasDb.update(hu, this::log); break;
                    case 3: { log("· ADAS 신호 후보 스캔 중…"); String r = cap.scan(); for (String ln : r.split("\n")) log("  │ " + ln); break; }
                    case 4: cap.startLog(180); break;
                    case 5: {
                        log("· ADAS 캡쳐 로그 받는 중…");
                        final String r = cap.fetchLog();
                        SwingUtilities.invokeLater(() -> {
                            JFileChooser fc = new JFileChooser();
                            fc.setSelectedFile(new java.io.File("adas-capture-" + System.currentTimeMillis() + ".log"));
                            if (fc.showSaveDialog(featPanes) != JFileChooser.APPROVE_OPTION) return;
                            try {
                                java.nio.file.Files.write(fc.getSelectedFile().toPath(), r.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                                log("· 캡쳐 로그 저장: " + fc.getSelectedFile().getAbsolutePath());
                            } catch (Exception w) { log("· 저장 실패: " + w.getMessage()); }
                        });
                        break;
                    }
                    case 6: t.sectionShow(76, 1200, 80); break;
                    case 7: t.sectionShow(88, 1200, 80); break;
                    case 8: t.sectionHide(); break;
                    case 9: t.replayStart(); break;
                    case 13: {
                        log("· 차량 데이터 찾기 시작 (읽기만 함)");
                        final byte[] z = new com.evo6.minihud.core.VehicleProbeEngine(hu, this::log).collect(90);
                        File f = new File(downloadsDir(), "vehicle-probe-" + System.currentTimeMillis() + ".zip");
                        try (java.io.OutputStream os = new java.io.FileOutputStream(f)) { os.write(z); }
                        log("· 차량 데이터 찾기 저장: " + f.getAbsolutePath() + " — 채팅에 올려주세요.");
                        break;
                    }
                    case 11: {
                        log("· HMI 프로세스 수집 중… (1~3분, 읽기만 함)");
                        final String r = new com.evo6.minihud.core.HmiProbeEngine(hu, this::log).collect();
                        SwingUtilities.invokeLater(() -> {
                            JFileChooser fc = new JFileChooser();
                            fc.setSelectedFile(new java.io.File("hmi-probe-" + System.currentTimeMillis() + ".txt"));
                            if (fc.showSaveDialog(featPanes) != JFileChooser.APPROVE_OPTION) return;
                            try {
                                java.nio.file.Files.write(fc.getSelectedFile().toPath(), r.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                                log("· HMI 프로세스 수집 저장: " + fc.getSelectedFile().getAbsolutePath() + " — 채팅에 올려주세요.");
                            } catch (Exception w) { log("· 저장 실패: " + w.getMessage()); }
                        });
                        break;
                    }
                    case 12: {
                        log("· 순정 MOST 덤프 중… (1~2분, 읽기만 함, 순정 내비 길안내를 켠 상태에서)");
                        final byte[] z = new com.evo6.minihud.core.MostDumpEngine(hu, this::log).dump(10);
                        SwingUtilities.invokeLater(() -> {
                            JFileChooser fc = new JFileChooser();
                            fc.setSelectedFile(new java.io.File("most-dump-" + System.currentTimeMillis() + ".zip"));
                            if (fc.showSaveDialog(featPanes) != JFileChooser.APPROVE_OPTION) return;
                            try {
                                java.nio.file.Files.write(fc.getSelectedFile().toPath(), z);
                                log("· 순정 MOST 덤프 저장: " + fc.getSelectedFile().getAbsolutePath() + " — 채팅에 올려주세요.");
                            } catch (Exception w) { log("· 저장 실패: " + w.getMessage()); }
                        });
                        break;
                    }
                    default: t.replayStop(); break;
                }
            } catch (Exception ex) { log("· ADAS 작업 실패: " + ex.getMessage()); }
        }, "adas-" + what).start();
    }

    private void onSafetySaveOrig() {
        if (busy) { log("· 다른 작업이 끝난 뒤 다시 시도하세요."); return; }
        if (hu == null || !hu.alive()) { log("· 먼저 '연결 / 상태확인'으로 헤드유닛에 연결하세요."); return; }
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("원본 파일 저장 위치 선택");
        fc.setSelectedFile(new File(safety().originalFileName()));
        if (fc.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        final File dest = fc.getSelectedFile();
        safety().attach(hu);
        bg("안심주행 원본 저장", () -> {
            byte[] d = safety().fetchOriginal();
            java.nio.file.Files.write(dest.toPath(), d);
            log("· 원본 저장 완료: " + dest.getAbsolutePath() + String.format(" (%,d 바이트)", d.length));
        });
    }

    /** 전문가용 안심주행 버튼 공통: 연결 확인 후 엔진에 붙여 백그라운드 실행. */
    private void safetyRun(String what, Task t) {
        if (busy) { log("· 다른 작업이 끝난 뒤 다시 시도하세요."); return; }
        if (hu == null || !hu.alive()) { log("· 먼저 '연결 / 상태확인'으로 헤드유닛에 연결하세요."); return; }
        safety().attach(hu);
        bg(what, t);
    }

    private SafetyEngine safety() {
        if (safety == null) {
            File dir = new File(System.getProperty("user.home", "."), ".mini-installer/safety-backups");
            safety = new SafetyEngine(new SafetyEngine.Ui() {
                public void log(String line) { DesktopMain.this.log(line); }
                public void step(String title) { DesktopMain.this.log("── " + title); }
                public void progress(String label, long done, long total) { showProgress(label, done, total); }
                public boolean confirm(String message) {
                    final boolean[] r = {false};
                    try { SwingUtilities.invokeAndWait(() -> r[0] =
                            JOptionPane.showConfirmDialog(frame, message, "확인", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION); }
                    catch (Exception ignored) {}
                    return r[0];
                }
            }, dir);
        }
        return safety;
    }

    /** 대화형 안심주행 시작: 연결된 세션을 엔진에 붙이고 진단부터. */
    private void convSafetyStart() {
        updateSidebar(2);
        if (testMode) {
            aiSay("CarPlay 안심주행 패치예요. (테스트) 목적지를 넣지 않아도 길안내 음성이 나오게 해드려요. 먼저 상태를 볼게요.");
            convRun(() -> bg("테스트 진단", () -> { Thread.sleep(600); log("· (테스트) Connectivity 분석…"); log("· (테스트) 원본 상태 확인"); }),
                    () -> { aiSay("지금은 원본 상태예요(테스트). 패치하면 목적지 없이도 안내음이 나와요. 패치할까요?");
                            choices(ch("패치할게요", this::convSafetyPatch), ch("취소", this::convPickFeature)); });
            return;
        }
        safety().attach(hu);
        aiSay("CarPlay 안심주행 패치예요. 목적지를 넣지 않아도 길안내 음성이 나오게 해드려요. 먼저 헤드유닛 상태를 확인할게요…");
        convRun(() -> bg("안심주행 진단", () -> safety().diagnose()), this::convSafetyAfterDiagnose);
    }

    private void convSafetyAfterDiagnose() {
        if (lastError != null) {
            aiSay("상태를 확인하지 못했어요: " + lastError + ". 연결을 확인하고 다시 해볼까요?");
            choices(ch("다시 확인", this::convSafetyStart), ch("다른 기능", this::convPickFeature), ch("처음으로", this::showHome));
            return;
        }
        SafetyPatch.Analysis a = safety().lastDiagnosis();
        SafetyPatch.State st = a != null ? a.state : null;
        if (st == SafetyPatch.State.ORIGINAL) {
            aiSay("원본 상태예요. 패치하면 목적지 없이도 안내음이 나와요. 패치할까요? (원본은 자동 백업돼서 언제든 되돌릴 수 있어요.)");
            choices(ch("패치할게요", this::convSafetyPatch), ch("취소", this::convPickFeature));
        } else if (st == SafetyPatch.State.PATCHED) {
            aiSay("이미 패치돼 있어요. 안내음이 안 나오면 재부팅만 하면 돼요. 어떻게 할까요?");
            choices(ch("재부팅", this::convSafetyReboot), ch("원래대로 복원", this::convSafetyRestore),
                    ch("다른 기능", this::convPickFeature), ch("프로그램 종료", this::quitApp));
        } else if (st == SafetyPatch.State.WRONG_PATCH) {
            aiSay("이전 버전이 잘못 패치한 파일이에요(안내음이 안 나오는 원인). 먼저 원래대로 복원한 뒤 다시 패치하는 게 좋아요.");
            choices(ch("복원하기", this::convSafetyRestore), ch("다른 기능", this::convPickFeature), ch("처음으로", this::showHome));
        } else {
            aiSay("이 헤드유닛 펌웨어는 아직 지원하지 않거나 상태를 확정할 수 없어요. 무리하게 건드리지 않을게요.");
            choices(ch("다시 확인", this::convSafetyStart), ch("다른 기능", this::convPickFeature), ch("처음으로", this::showHome));
        }
    }

    private void convSafetyPatch() {
        if (testMode) {
            aiSay("패치할게요. (테스트라 실제로는 아무것도 바뀌지 않아요)");
            convRun(() -> bg("테스트 패치", () -> { String[] s = {"· (테스트) 백업…","· (테스트) NOP 적용…","· (테스트) 교체…","· (테스트) 확인…"};
                        for (String x : s) { Thread.sleep(500); log(x); } log("✓ (테스트) 패치 완료"); }),
                    () -> { aiSay("패치가 끝났어요! ✓ (테스트) 재부팅하면 적용돼요."); convSafetyDone(); });
            return;
        }
        aiSay("패치를 시작할게요. 오른쪽 '실시간 로그'를 봐 주세요…");
        convRun(() -> bg("안심주행 패치", () -> safety().patch(false)), () -> {
            if (lastError == null) { aiSay("패치가 끝났어요! ✓ 재부팅하면 적용돼요."); convSafetyDone(); }
            else { aiSay("패치 중 멈췄어요: " + lastError); choices(ch("다시 시도", this::convSafetyStart), ch("다른 기능", this::convPickFeature), ch("처음으로", this::showHome)); }
        });
    }

    private void convSafetyDone() {
        updateSidebar(3);
        choices(ch("완료(재부팅)", this::convSafetyReboot), ch("복구(문제시)", this::convSafetyRestore),
                ch("추가 설치", this::convPickFeature), ch("프로그램 종료", this::quitApp));
    }

    private void convSafetyReboot() {
        if (testMode) {
            aiSay("헤드유닛을 재부팅할게요… (테스트)");
            convRun(() -> bg("테스트 재부팅", () -> { Thread.sleep(700); log("· (테스트) 앱 리셋 신호 전송"); }),
                    () -> { aiSay("재부팅을 보냈어요(테스트). 화면이 꺼졌다 돌아오면 끝이에요. 더 할까요?"); choices(ch("다른 기능", this::convPickFeature), ch("처음으로", this::showHome)); });
            return;
        }
        aiSay("헤드유닛을 재부팅할게요…");
        convRun(() -> bg("안심주행 재부팅", () -> safety().rebootViaSsh(true)), () -> {
            aiSay(lastError == null ? "재부팅을 보냈어요. 화면이 꺼졌다 돌아오면 끝이에요. 더 할까요?" : "재부팅에 문제가 있었어요: " + lastError);
            choices(ch("다른 기능", this::convPickFeature), ch("처음으로", this::showHome));
        });
    }

    private void convSafetyRestoreStart() {   // 12/21: 초보용 '복구' 에서 바로(진단 없이 차 안의 원본으로)
        if (!testMode) safety().attach(hu);
        convSafetyRestore();
    }

    private void convSafetyRestore() {
        if (testMode) {
            aiSay("원래대로 되돌릴게요… (테스트)");
            convRun(() -> bg("테스트 복원", () -> { Thread.sleep(700); log("· (테스트) 원본(.orig) 복원"); }),
                    () -> { aiSay("원본으로 되돌렸어요 ✓ (테스트) 더 할까요?"); choices(ch("다른 기능", this::convPickFeature), ch("처음으로", this::showHome)); });
            return;
        }
        aiSay("차량 안에 보관된 원본(.orig)으로 되돌릴게요…");
        convRun(() -> bg("안심주행 복원", () -> safety().restoreFromOrig()), () -> {
            aiSay(lastError == null ? "원본으로 되돌렸어요 ✓ 재부팅하면 반영돼요. 더 할까요?" : "복원 중 문제가 있었어요: " + lastError);
            choices(ch("재부팅", this::convSafetyReboot), ch("다른 기능", this::convPickFeature), ch("처음으로", this::showHome));
        });
    }

    // ===================== 탭별 디스패치(기존 핸들러 재사용) =====================

    private void convLoadReleasesForTab() {
        switch (curTab) {
            case TAB_AA:    onAaLoadReleases(); break;
            case TAB_NBT:   onNbtLoadReleases(); break;
            case TAB_ENTRY: onEntryLoadReleases(); break;
            case TAB_GAUGE: onGaugeLoadReleases(); break;
            case TAB_CPHUD: onCpLoadReleases(); break;
            case TAB_EN2:   onEn2LoadReleases(); break;
            case TAB_AAHUD: onAhLoadReleases(); break;
            case TAB_NAH:   onNahLoadReleases(); break;
            default:        onLoadReleases(); break;
        }
    }

    private java.util.List<Ota.Release> convReleaseList() {
        switch (curTab) {
            case TAB_AA:    return aaReleases;
            case TAB_NBT:   return nbtReleases;
            case TAB_ENTRY: return entryReleases;
            case TAB_GAUGE: return gaugeReleasesKo;
            case TAB_CPHUD: return cphudReleases;
            case TAB_EN2:   return en2Releases;
            case TAB_AAHUD: return aahudReleases;
            case TAB_NAH:   return nahReleases;
            default:        return releases;
        }
    }

    private void convSetReleaseIndex(int i) {
        JComboBox<String> c = curTab == TAB_AA ? aaReleaseCombo : curTab == TAB_NBT ? nbtReleaseCombo
                : curTab == TAB_ENTRY ? entryReleaseCombo : curTab == TAB_GAUGE ? gaugeReleaseCombo
                : curTab == TAB_CPHUD ? cphudReleaseCombo : curTab == TAB_EN2 ? en2ReleaseCombo : curTab == TAB_AAHUD ? aahudReleaseCombo
                : curTab == TAB_NAH ? nahReleaseCombo : releaseCombo;
        if (c != null && i >= 0 && i < c.getItemCount()) c.setSelectedIndex(i);
    }

    private void convInstallForTab() {
        switch (curTab) {
            case TAB_AA:    onAaInstall(); break;
            case TAB_NBT:   onNbtInstall(); break;
            case TAB_ENTRY: onEntryInstall(); break;
            case TAB_GAUGE: onGaugeInstall(); break;
            case TAB_CPHUD: onCpInstallRam(); break;
            case TAB_EN2:   onEn2InstallRam(); break;
            case TAB_AAHUD: onAhInstall(); break;
            case TAB_NAH:   onNahInstall(); break;
            default:        onInstall(); break;
        }
    }

    private void convRebootForTab() {
        switch (curTab) {
            case TAB_NBT:   onNbtRestart(); break;
            case TAB_ENTRY: onEntryReboot(); break;
            case TAB_GAUGE: onGaugeRestart(); break;
            case TAB_CPHUD: onCpReboot(); break;
            case TAB_EN2:   onCpReboot(); break;
            case TAB_AAHUD: onAhReboot(); break;
            case TAB_NAH:   onNahReboot(); break;
            default:        onReboot(); break;   // HUD·AA(NBT Evo)
        }
    }

    private void convUninstallForTab() {
        switch (curTab) {
            case TAB_AA:    onAaUninstall(); break;
            case TAB_NBT:   onNbtUninstall(); break;
            case TAB_ENTRY: onEntryUninstall(); break;
            case TAB_GAUGE: onGaugeUninstall(); break;
            case TAB_CPHUD: onCpUninstall(); break;
            case TAB_EN2:   onEn2UninstallAll(); break;
            case TAB_AAHUD: onAhUninstall(); break;
            case TAB_NAH:   onNahUninstall(); break;
            default:        onUninstall(); break;
        }
    }

    /** AI 안내 말풍선 추가. */
    private void aiSay(String text) { addBubble(com.evo6.minihud.core.Ota.hideUrls(text), true); }   // 오류 글의 주소도 안 보이게

    private void addBubble(String text, boolean ai) {
        if (chatArea == null) return;
        JPanel line = new JPanel();
        line.setLayout(new BoxLayout(line, BoxLayout.X_AXIS));
        line.setOpaque(false);
        line.setAlignmentX(Component.LEFT_ALIGNMENT);
        line.setBorder(new EmptyBorder(4, 0, 4, 0));

        final Color fill = ai ? new Color(0x27405F) : new Color(0x2E7DFF);   // AI=또렷한 스틸블루 말풍선(패널 배경과 구분), 나=파란 말풍선
        JPanel bubble = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(fill);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
                g2.dispose();
            }
        };
        bubble.setOpaque(false);
        bubble.setBorder(new EmptyBorder(9, 13, 9, 13));
        bubble.setMaximumSize(new Dimension(600, Integer.MAX_VALUE));
        JTextArea ta = new JTextArea(text);
        ta.setLineWrap(true);
        ta.setWrapStyleWord(true);
        ta.setEditable(false);
        ta.setOpaque(false);
        ta.setForeground(ai ? TEXT : Color.WHITE);
        ta.setFont(ta.getFont().deriveFont(14f));
        ta.setColumns(40);
        bubble.add(ta, BorderLayout.CENTER);

        if (ai) {
            JComponent av = new JComponent() {
                @Override protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    int d = Math.min(getWidth(), getHeight()) - 1;
                    g2.setColor(ACCENT);
                    g2.fillOval((getWidth() - d) / 2, (getHeight() - d) / 2, d, d);
                    g2.setColor(Color.WHITE);
                    g2.setFont(getFont());
                    FontMetrics fm = g2.getFontMetrics();
                    g2.drawString("AI", (getWidth() - fm.stringWidth("AI")) / 2, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
                    g2.dispose();
                }
            };
            av.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
            av.setPreferredSize(new Dimension(30, 30));
            av.setMinimumSize(new Dimension(30, 30));
            av.setMaximumSize(new Dimension(30, 30));
            av.setAlignmentY(Component.TOP_ALIGNMENT);
            bubble.setAlignmentY(Component.TOP_ALIGNMENT);
            line.add(av);
            line.add(Box.createHorizontalStrut(8));
            line.add(bubble);
            line.add(Box.createHorizontalGlue());
        } else {
            bubble.setAlignmentY(Component.TOP_ALIGNMENT);
            line.add(Box.createHorizontalGlue());
            line.add(bubble);
        }
        chatArea.add(line);
        chatArea.revalidate();
        chatArea.repaint();
        chatScrollToBottom();
    }

    /** 채팅처럼 아래부터 채우는 뷰: 내용이 짧으면 하단 정렬, 길면 위로 밀리며 스크롤. */
    private static final class ChatView extends JPanel implements Scrollable {
        ChatView(Component content) {
            super(new BorderLayout());
            setOpaque(false);
            add(content, BorderLayout.SOUTH);   // 아래에 붙여 새 말풍선이 아래에서 올라오게
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle v, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle v, int o, int d) {
            return o == SwingConstants.VERTICAL ? v.height : v.width;
        }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() {
            Container p = getParent();   // 내용이 뷰포트보다 짧으면 뷰포트 높이에 맞춰 하단 정렬이 되게
            return (p instanceof JViewport) && p.getHeight() > getPreferredSize().height;
        }
    }

    /** 새 말풍선이 쌓이면 레이아웃을 확정한 뒤 맨 아래로 스크롤(한 박자 늦게 두 번 시도). */
    private void chatScrollToBottom() {
        if (chatScroll == null) return;
        Runnable toBottom = () -> {
            chatScroll.getViewport().revalidate();
            JScrollBar v = chatScroll.getVerticalScrollBar();
            v.setValue(v.getMaximum());
        };
        SwingUtilities.invokeLater(() -> { toBottom.run(); SwingUtilities.invokeLater(toBottom); });
    }

    /** 초보/전문가 토글 버튼(선택된 쪽이 파란색). */
    private JButton modeButton(String label, boolean forExpert) {
        final int arc = 16;
        JButton b = new JButton(label) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                boolean on = expertMode == forExpert;
                Color fill = on ? ACCENT : TAB_UNSEL;
                if (getModel().isRollover() && !on) fill = brighten(fill);
                int w = getWidth(), h = getHeight();
                g2.setColor(fill);
                g2.fillRoundRect(0, 0, w, h, arc, arc);
                g2.setColor(Color.WHITE);
                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(getText(), (w - fm.stringWidth(getText())) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
                g2.dispose();
            }
        };
        b.setContentAreaFilled(false); b.setBorderPainted(false); b.setFocusPainted(false); b.setOpaque(false);
        b.setFont(b.getFont().deriveFont(Font.BOLD, 13f));
        b.setBorder(new EmptyBorder(8, 16, 8, 16));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(e -> { modeChosen = true; setMode(forExpert); });
        return b;
    }

    /** 우측 하단 '테스트 모드' 토글(켜지면 호박색 + 라벨이 '테스트 모드 종료'). */
    private JButton testToggleButton() {
        final int arc = 16;
        JButton b = new JButton("🧪 테스트 모드") {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                Color fill = testMode ? WARN : TAB_UNSEL;
                if (getModel().isRollover()) fill = brighten(fill);
                int w = getWidth(), h = getHeight();
                g2.setColor(fill);
                g2.fillRoundRect(0, 0, w, h, arc, arc);
                g2.setColor(testMode ? BG : Color.WHITE);   // 호박색 위에선 어두운 글자
                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                String s = getText();
                g2.drawString(s, (w - fm.stringWidth(s)) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
                g2.dispose();
            }
        };
        b.setContentAreaFilled(false); b.setBorderPainted(false); b.setFocusPainted(false); b.setOpaque(false);
        b.setFont(b.getFont().deriveFont(Font.BOLD, 14f));
        b.setBorder(new EmptyBorder(0, 18, 0, 18));
        b.setAlignmentY(Component.CENTER_ALIGNMENT);
        Dimension td = b.getPreferredSize();
        b.setPreferredSize(new Dimension(td.width, BTN_H)); b.setMaximumSize(new Dimension(td.width, BTN_H));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setToolTipText("실제 차량에 연결하지 않고 대화 흐름만 연습합니다.");
        b.addActionListener(e -> toggleTest());
        return b;
    }

    /** 테스트 모드 On/Off. 실제 연결·설치 없이 대화 흐름을 연습하게 한다. */
    private void toggleTest() {
        testMode = !testMode;
        if (tabTest != null) { tabTest.setText(testMode ? "테스트 모드 종료" : "🧪 테스트 모드"); tabTest.repaint(); }
        log(testMode ? "· 테스트 모드 켜짐 — 실제 차량 연결 없이 연습만 합니다(아무것도 바뀌지 않음)."
                     : "· 테스트 모드 꺼짐 — 이제부터 실제로 동작합니다.");
        if (curCar >= 0 && !expertMode && chatArea != null) {
            aiSay(testMode ? "테스트 모드를 켰어요. 실제 차량에 연결하지 않고 연결·설치를 흉내만 내며 끝까지 연습할 수 있어요. 아무것도 실제로 바뀌지 않아요."
                           : "테스트 모드를 껐어요. 이제부터는 실제로 동작하니 차량 연결을 확인하세요.");
        }
    }

    /** 초보(대화) ↔ 전문가(컨트롤 한 화면) 전환. 컨트롤은 전문가 뷰에 상주하므로 카드만 바꾼다. */
    /** 전문가용(2026-12-19 사용자): 무제한 승인만. 승인 잠금이 꺼진 빌드(gate 없음)는 그대로 쓸 수 있다. */
    private boolean modeChosen, modeDefaulted;   // 모드 버튼을 직접 눌렀는지 / 무제한 기본값을 이미 적용했는지

    private boolean lastFullAccess = true;   // 기능 버튼을 마지막으로 그린 때의 무제한 승인 여부

    private boolean expertAllowed() {
        if (gate == null) return true;
        com.evo6.minihud.core.AccessGate.Grant g = gate.current();
        return g != null && g.exp == 0 && !g.once();
    }

    private void setMode(boolean expert) {
        if (expert && !expertAllowed()) { JOptionPane.showMessageDialog(frame, "전문가용은 무제한 승인을 받은 분만 쓸 수 있어요. 초보용으로 진행해 주세요.", "전문가용", JOptionPane.INFORMATION_MESSAGE); expert = false; }
        expertMode = expert;
        if (tabBeginner != null) tabBeginner.repaint();
        if (tabExpert != null) tabExpert.repaint();
        if (modeStack == null || curCar < 0) return;   // 홈에선 모드만 기억
        sidebarRef.setVisible(!expert);                 // 사이드바는 초보(대화)에서만
        modeLayout.show(modeStack, expert ? "expert" : "beginner");
        restack();
    }

    /** 현재 차의 기능 하나를 연다(기능 버튼 다시 그림 + 본문 전환 + 설명/릴리스 갱신). */
    private void selectFeature(int idx) {
        if (idx == TAB_GAUGE && !expertAllowed()) {   // 2026-12-20 사용자: iDrive 게이지는 무제한 승인만
            JOptionPane.showMessageDialog(frame, "iDrive 게이지는 무제한 승인을 받은 분만 쓸 수 있어요.", "승인 필요", JOptionPane.INFORMATION_MESSAGE);
            idx = TAB_HUD;
        }
        featLayout.show(featPanes, String.valueOf(idx));
        applyTab(idx);          // 설명·연결안내·비밀번호·릴리스 콤보 갱신(curTab=idx)
        rebuildFeatureBar();
        restack();
    }

    /** 현재 차의 기능 버튼을 다시 그린다(선택한 것은 파란색). */
    private void rebuildFeatureBar() {
        if (featureBar == null || curCar < 0) return;
        featureBar.removeAll();
        int[] fs = carFeatures(curCar);
        for (int i = 0; i < fs.length; i++) {
            final int idx = fs[i];
            boolean on = idx == curTab || (idx == TAB_CPHUD && curTab == TAB_EN2);   // 원작자/커스텀은 한 기능
            JButton b = button(featureName(idx), on ? ACCENT : BTN, e -> selectFeature(idx == TAB_CPHUD ? cpHudTab() : idx));
            featureBar.add(b);
            featureBar.add(Box.createHorizontalStrut(6));
        }
        featureBar.add(Box.createHorizontalGlue());
        featureBar.revalidate();
        featureBar.repaint();
    }

    /** 레이아웃 다시 계산(스크롤 높이 맞춤). */
    private void restack() {
        if (mainStack == null) return;
        mainStack.revalidate();
        Container anc = mainStack.getParent();
        while (anc != null) { anc.revalidate(); anc.repaint(); anc = anc.getParent(); }
    }

    // ------------------------------------------------------------------ 앱 자체 업데이트 (GitHub 공개 릴리스, 로그인 불필요)

    private static final String EXE_NAME = "MINI-Carplay-HUD-AndroidAuto.exe";
    private JPanel updatePanel;
    private JLabel updateLabel;
    private JButton btnUpdate;
    private volatile com.evo6.minihud.core.AppUpdate.Info pendingUpdate;

    private JPanel buildUpdatePanel() {
        updatePanel = row();
        updatePanel.setBorder(new EmptyBorder(8, 0, 4, 0));
        updateLabel = new JLabel("");
        updateLabel.setForeground(OK);
        btnUpdate = button("지금 업데이트", OK, e -> onAppUpdate());
        updatePanel.add(updateLabel);
        updatePanel.add(Box.createHorizontalStrut(10));
        updatePanel.add(btnUpdate);
        updatePanel.add(Box.createHorizontalGlue());
        updatePanel.setVisible(false);
        return updatePanel;
    }

    /** 설치된(jpackage) 실행 파일로 돌 때의 빌드 번호. 개발 실행이면 -1(자동 업데이트 안 함). */
    private static int appBuild() {
        if (System.getProperty("jpackage.app-path") == null) return -1;
        String b = System.getProperty("app.build");   // 2.0 부터: 빌드 번호를 따로 받음(app.version 은 2.0.P)
        return com.evo6.minihud.core.AppUpdate.buildOf(b != null ? b : System.getProperty("app.version", ""));
    }

    private void checkAppUpdate(boolean manual) {
        if (gate != null && gate.banned()) { if (manual) log("· 이 기기는 사용이 차단되었습니다."); return; }
        final int cur = appBuild();
        if (cur <= 0) { if (manual) log("· 개발 실행(설치된 exe 아님)이라 자동 업데이트를 하지 않습니다."); return; }
        new Thread(() -> {
            try {
                com.evo6.minihud.core.AppUpdate.Info i = com.evo6.minihud.core.AppUpdate.check(
                        Ota.Source.APP_PC, cur, ".zip", "win64", null);
                if (i == null) { if (manual) log("· 최신 버전입니다 (v" + System.getProperty("app.version") + ")."); return; }
                pendingUpdate = i;
                SwingUtilities.invokeLater(() -> {
                    updateLabel.setText("새 버전 v" + i.version() + " 이 나왔습니다 (지금 v" + System.getProperty("app.version") + ").");
                    updatePanel.setVisible(true);
                    updatePanel.revalidate();
                    askUpdate(i);
                });
                log("· 새 앱 버전 v" + i.version() + " 이 있습니다 — 위의 '지금 업데이트'를 누르세요.");
            } catch (Exception e) {
                if (manual) log("· 업데이트 확인 실패: " + e.getMessage());
            }
        }, "update-check").start();
    }

    private volatile int askedBuild = -1;   // 이번 실행에서 이미 물어본 새 버전(같은 버전은 한 번만)

    /** 2026-12-19 사용자: 새 버전이 있으면 바로 확인 창. 위쪽 안내도 그대로 남는다. */
    private void askUpdate(com.evo6.minihud.core.AppUpdate.Info i) {
        if (askedBuild == i.build) return;
        askedBuild = i.build;
        Object[] opts = {"업데이트", "나중에"};
        int r = JOptionPane.showOptionDialog(frame,
                "v" + i.version() + " 이 나왔습니다 (지금 v" + System.getProperty("app.version") + ").\n지금 업데이트할까요?",
                "새 버전이 있습니다", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null, opts, opts[0]);
        if (r == 0) onAppUpdate();
    }

    private void onAppUpdate() {
        if (gate != null && gate.banned()) { log("· 이 기기는 사용이 차단되었습니다."); return; }
        if (busy) return;
        final com.evo6.minihud.core.AppUpdate.Info i = pendingUpdate;
        if (i == null) { checkAppUpdate(true); return; }
        String appPath = System.getProperty("jpackage.app-path");
        if (appPath == null) { log("· 설치된 exe 로 실행할 때만 업데이트할 수 있습니다."); return; }
        bg("앱 업데이트", () -> {
            File appDir = new File(appPath).getAbsoluteFile().getParentFile();
            log("· 새 버전 v" + i.version() + " 받는 중…");
            byte[] zip = com.evo6.minihud.core.AppUpdate.download(i, this::log);
            File tmpRoot = Files.createTempDirectory("minihud-update-").toFile();
            Ota.unzipTo(zip, new File(tmpRoot, "new"), this::log);
            File newDir = findExeDir(new File(tmpRoot, "new"));
            if (newDir == null) throw new Exception("받은 zip 에 " + EXE_NAME + " 가 없습니다.");
            File bat = new File(tmpRoot, "update.bat");
            Files.write(bat.toPath(), updaterScript(ProcessHandle.current().pid(), newDir, appDir, tmpRoot)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            log("· 받기 완료. 프로그램을 닫고 새 버전으로 바꾼 뒤 다시 엽니다…");
            new ProcessBuilder("cmd", "/c", "start", "", "/min", bat.getAbsolutePath())
                    .directory(tmpRoot).start();
            Thread.sleep(800);
            System.exit(0);
        });
    }

    private static File findExeDir(File dir) {
        File[] ch = dir.listFiles();
        if (ch == null) return null;
        for (File f : ch) if (f.isFile() && f.getName().equalsIgnoreCase(EXE_NAME)) return dir;
        for (File f : ch) if (f.isDirectory()) { File r = findExeDir(f); if (r != null) return r; }
        return null;
    }

    /** 지금 프로그램이 끝나기를 기다렸다가 새 파일로 덮어쓰고 다시 실행하는 배치 파일. */
    static String batPath(File f) { return f.getAbsolutePath().replace("%", "%%"); }

    static String updaterScript(long pid, File newDir, File appDir, File tmpRoot) {
        // 배치 파일 안에서는 큰따옴표 속 % 도 변수로 풀린다 → 경로의 % 는 %% 로(예: 사용자 폴더 이름에 % 가 있을 때 복사 실패)
        String src = batPath(newDir), dst = batPath(appDir), tmp = batPath(tmpRoot);
        return String.join("\r\n",
                "@echo off",
                "chcp 65001 >nul",
                "title MINI Carplay HUD ^& Android Auto update",
                "set /a n=0",
                ":wait",
                "tasklist /FI \"PID eq " + pid + "\" /FO CSV /NH 2>nul | findstr /C:\"\\\"" + pid + "\\\"\" >nul",
                "if not errorlevel 1 (",
                "  set /a n+=1",
                "  if %n% GEQ 60 goto copy",
                "  timeout /t 1 /nobreak >nul",
                "  goto wait",
                ")",
                ":copy",
                "robocopy \"" + src + "\" \"" + dst + "\" /E /R:10 /W:1 /NFL /NDL /NJH /NJS /NP >nul",
                "if errorlevel 8 (",
                "  echo Update copy failed. Check that the folder is writable, then run the update again.",
                "  pause",
                "  exit /b 1",
                ")",
                "start \"\" \"" + dst + "\\" + EXE_NAME + "\"",
                "rmdir /s /q \"" + tmp + "\\new\"",
                "(goto) 2>nul & del \"%~f0\"",
                "");
    }

    private static final String SUB_HUD = "CarPlay 길안내를 계기판·HUD에 표시하는 플러그인을 설치합니다. MINI 전용 · iDrive5/6, 아날로그/디지털 계기판 공용.";
    // 12/20: 안심주행 탭에 CarPlay HUD 설명이 나오던 것
    private static final String SUB_SAFETY = "CarPlay 길안내를 목적지 없이 쓸 때도 안내음이 나오게 헤드유닛 Connectivity 를 패치합니다. 원본은 자동으로 백업되고 되돌릴 수 있습니다. NBT Evo(EVO ID6) 전용.";
    private static final String SUB_AA = "NBT Evo 에서 Android Auto 를 쓰게 해주는 NBT-AAD 를 설치합니다. 길안내는 계기판·HUD 에도 표시됩니다. MINI 전용 · iDrive6.";

    // ------------------------------------------------------------------ NBT AA/CP 탭 (JayJay3071, 구형 NBT)

    private static final String SUB_ENTRY = "BMW/MINI EntryNav2(EntryEVO) 헤드유닛에 무선·유선 Android Auto(Jiraiya43)를 설치합니다. NBT·NBT Evo 미지원.";
    private static final String SUB_CPHUD = "EntryNav2 에서 CarPlay 길안내를 순정 계기판/HUD에 그려줍니다(cerary). 먼저 RAM 설치→검증, 좋으면 영구 설치. EntryNav2 전용.";
    private static final String SUB_EN2 = "EntryNav2 에서 CarPlay 길안내를 NBT Evo 'HUD 고급설정'과 같은 화면으로 그립니다(미니 커스텀 빌드). 원작자 렌더러를 바탕으로 함께 깔고 그 자리에서 돕니다. 시험 단계.";
    private static final String SUB_AAHUD = "EntryNav2 에서 Android Auto 길안내를 우리 Wide View 그림으로 HUD 에 띄웁니다(미니 커스텀). AA 전용 렌더러·iDrive 메뉴('AA HUD 고급설정', 커넥티드)를 함께 깔아 이 탭 하나로 끝나고, CarPlay HUD 와 따로 돕니다. 시험 단계.";
    private static final String SUB_NAH = "NBT Evo 의 Android Auto(NBT-AAD) 길안내를 HUD·계기판에 그립니다. iDrive Connected 메뉴에 'AA HUD 고급설정'이 생기고 설정은 따로 저장됩니다. "
            + "별개 플러그인: NBT-AAD 와 CarPlay HUD 고급설정은 그대로 두고 따로 설치·제거됩니다. 시험 단계.";
    private static final String SUB_GAUGE = "iDrive 8.8\" 센터 화면에 실시간 게이지(ID6 Apps)를 설치합니다. OBD 동글 없이 헤드유닛 내부 진단(HSFZ/UDS)으로 값을 읽습니다. NBT Evo 전용.";
    private static final String CONN_EVO = "연결 방법 (NBT Evo · iDrive6): 유선 ENET 케이블(고정 IP 169.254.199.99) 또는 무선 Wi-Fi OBD. "
            + "아이디는 root 로 자동 접속됩니다. IP는 비워두면 자동으로 찾습니다.";
    private static final String CONN_NBT = "연결 방법 (구형 NBT): 유선 ENET 케이블 권장(기본 169.254.199.99) 또는 무선 Wi-Fi OBD. "
            + "아이디는 root 로 자동 접속됩니다. IP는 비워두면 자동으로 찾습니다. SSH 가 먼저 열려 있어야 합니다.";
    private static final String CONN_ENTRY = "연결 방법 (EntryNav2): 유선 ENET 케이블(기본 169.254.1.0) 또는 무선 Wi-Fi OBD. "
            + "아이디는 root 로 자동 접속됩니다. IP는 비워두면 자동으로 찾습니다. SSH 가 먼저 열려 있어야 합니다.";

    private static boolean isEntryClass(int ti) { return ti == TAB_ENTRY || ti == TAB_CPHUD || ti == TAB_AAHUD || ti == TAB_EN2; }

    /** 탭 바뀜: 설명·연결 방법·비밀번호(EntryNav2·EntryNav2 HUD 는 EntryNav2 비밀번호를 따로 기억). */
    private void applyTab(int ti) {
        java.util.prefs.Preferences p = java.util.prefs.Preferences.userRoot().node("minihud-installer");
        boolean wasEntry = isEntryClass(curTab), isEntry = isEntryClass(ti);
        if (curTab < 0 || wasEntry != isEntry) {
            if (curTab >= 0) p.put(wasEntry ? "pass_entry" : "pass", new String(passField.getPassword()));
            passField.setText(isEntry ? p.get("pass_entry", ENTRY_PASS) : p.get("pass", DEFAULT_PASS));
        }
        curTab = ti;
        subLabel.setText(subHtml(ti == TAB_AA ? SUB_AA : ti == TAB_NBT ? SUB_NBT : ti == TAB_ENTRY ? SUB_ENTRY
                : ti == TAB_GAUGE ? SUB_GAUGE : ti == TAB_CPHUD ? SUB_CPHUD : ti == TAB_EN2 ? SUB_EN2 : ti == TAB_AAHUD ? SUB_AAHUD
                : ti == TAB_NAH ? SUB_NAH : ti == TAB_SAFETY ? SUB_SAFETY : SUB_HUD));
        connHelp.setText(subHtml(ti == TAB_NBT ? CONN_NBT : isEntryClass(ti) ? CONN_ENTRY : CONN_EVO));
        p.putInt("tab", ti);
        // 자동 로드 없음: 릴리스는 '릴리스 불러오기'를 눌렀을 때만 받는다(GitHub API 한도 보호).
        refreshReleaseCombo(ti);
    }

    /** 탭 전환 시: 이미 받아둔 목록이 있으면 콤보에 다시 채우고, 없으면 '불러오기' 안내만. 네트워크 호출 없음. */
    private void refreshReleaseCombo(int ti) {
        switch (ti) {
            case TAB_HUD:   fillCombo(releaseCombo, releases); break;
            case TAB_AA:    fillCombo(aaReleaseCombo, aaReleases); break;
            case TAB_NBT:   fillCombo(nbtReleaseCombo, nbtReleases); break;
            case TAB_ENTRY: fillCombo(entryReleaseCombo, entryReleases); break;
            case TAB_GAUGE: showGaugeReleases(); break;
            case TAB_CPHUD: fillCombo(cphudReleaseCombo, cphudReleases); break;
            case TAB_EN2:   fillCombo(en2ReleaseCombo, en2Releases); break;
            case TAB_AAHUD: fillCombo(aahudReleaseCombo, aahudReleases); break;
            case TAB_NAH:   fillCombo(nahReleaseCombo, nahReleases); break;
        }
    }

    private static void fillCombo(JComboBox<String> combo, List<Ota.Release> rs) {
        if (combo == null) return;
        combo.removeAllItems();
        if (rs == null || rs.isEmpty()) { combo.addItem("(릴리스 불러오기를 누르세요)"); return; }
        for (int i = 0; i < rs.size(); i++) combo.addItem(rs.get(i).label() + (i == 0 ? "  (최신)" : ""));
    }

    /** 탭을 열 때마다 그 탭의 최신 릴리스를 자동으로 다시 불러온다(로딩 중이면 건너뜀). */

    // ------------------------------------------------------------------ EntryNav2 탭 (Jiraiya43)

    private void buildEntryPane(JPanel root) {
        root.add(section("EntryNav2 Android Auto 버전 (Jiraiya43)"));
        root.add(sub("'릴리스 불러오기'로 버전 목록을 받고 버전을 고르세요. 맨 위가 최신이고, [프리릴리스]는 시험판입니다. 설치는 그 버전의 entrynav2-android-auto-…-armhf.tar 를 씁니다."));
        JPanel relRow = row();
        entryReleaseCombo = new JComboBox<>(new String[]{"(릴리스 불러오기를 누르세요)"});
        entryReleaseCombo.setMaximumSize(new Dimension(420, 36));
        entryReleaseCombo.setPreferredSize(new Dimension(420, 34));
        btnEntryLoad = button("릴리스 불러오기", BTN, e -> onEntryLoadReleases());
        btnEntryPrefetch = button("미리 받기(캐시)", BTN, e -> onEntryPrefetch());
        relRow.add(entryReleaseCombo);
        relRow.add(Box.createHorizontalStrut(8));
        relRow.add(btnEntryLoad);
        relRow.add(Box.createHorizontalStrut(6));
        relRow.add(btnEntryPrefetch);
        relRow.add(Box.createHorizontalGlue());
        root.add(relRow);
        root.add(sub("인터넷 될 때 미리 받아두면 차에서 인터넷 없이도 설치됩니다. 아카이브는 SHA-256, 안의 파일은 MD5SUMS 로 검증합니다."));

        root.add(section("동작"));
        JPanel actions = row();
        btnEntryCheck = button("차량 확인", BTN, e -> onEntryCheck());
        btnEntryInstall = button("EntryNav2 설치", OK, e -> onEntryInstall());
        btnEntryReboot = button("재부팅", ACCENT, e -> onEntryReboot());
        btnEntryUninstall = button("되돌리기", WARN, e -> onEntryUninstall());
        btnEntryStatus = button("상태확인", BTN, e -> onEntryStatus());
        actions.add(btnEntryCheck); actions.add(btnEntryInstall); actions.add(btnEntryReboot);
        actions.add(btnEntryUninstall); actions.add(btnEntryStatus);
        actions.add(Box.createHorizontalGlue());
        root.add(actions);
        root.add(sub("설치는 먼저 차량 확인(라이브러리·함수 확인, aa-supervisor --compat)을 하고, 막히는 항목(@block)이 있으면 아무것도 바꾸지 않고 멈춥니다. "
                + "설치 후 '재부팅'을 해야 Media → Android Auto 메뉴가 나타납니다. 이미 설치돼 있으면 iDrive 에서 'Stop Android Auto' 를 먼저 누르세요."));
        root.add(section("알아둘 것"));
        root.add(sub("· BMW/MINI EntryNav2(EntryEVO) 전용(1280×480, 800×480, 1440×540 화면). NBT·NBT Evo 에는 설치하지 않습니다(연결하면 확인 후 중단)."));
        root.add(sub("· 개발자 설치 안내(docs/INSTALLATION.md)의 명령을 그대로 실행합니다. 건드리는 곳은 /opt/aa 와 /opt/hmi/data/ro/Plugins/EntryAad 두 폴더뿐이고, 제거하면 두 폴더와 설정(/var/local/data/AA)을 지웁니다."));
        root.add(sub("· 처음 쓸 때: Media → Android Auto → Start Android Auto, 폰을 블루투스로 연결하고 폰에서 차를 허용. 한 번 설치한 뒤에는 USB 메모리로도 업데이트할 수 있습니다."));
        root.add(sub("· 시험 단계(1.0 이전). github.com/Jiraiya43/EntryNav2-Android-Auto 를 꼭 읽으세요. 라이선스: PolyForm Noncommercial 1.0.0 (무료·판매 금지)."));
    }

    private void onEntryLoadReleases() {
        if (busy) return;
        bg("EntryNav2 릴리스", () -> {
            log("· EntryNav2 릴리스 (한글판 MINI_EN2_Android_Auto, 없으면 Jiraiya43 원본)");
            List<Ota.Release> rs = Ota.listEntryLatest(this::log);
            this.entryReleases = rs;
            SwingUtilities.invokeLater(() -> {
                entryReleaseCombo.removeAllItems();
                if (rs.isEmpty()) entryReleaseCombo.addItem("(릴리스 없음)");
                else for (int i = 0; i < rs.size(); i++) entryReleaseCombo.addItem(rs.get(i).label() + (i == 0 ? "  (최신)" : ""));
            });
        });
    }

    private EntryPayload ensureEntryPayload() throws Exception {
        Ota.Release r = Ota.pickOrLatest(entryReleases, entryReleaseCombo != null ? entryReleaseCombo.getSelectedIndex() : -1, Ota.Source.ENTRY_OURS, this::log);
        return EntryPayload.ensure(r, cacheDir(), this::log);
    }

    private void onEntryPrefetch() {
        if (busy) return;
        bg("EntryNav2 미리받기", () -> {
            ensureEntryPayload();
            log("· 미리 받기 완료 — 이제 인터넷 없이도 설치할 수 있습니다.");
        });
    }

    private interface EntryJob { void run(EntryInstallEngine e) throws Exception; }

    /** 탭 공통 작업 흐름: (필요하면) 설치 파일 먼저 받기 → 차 찾기 → SSH 연결 → 엔진으로 작업. 인터넷이 차보다 먼저(무선 OBD 는 인터넷이 없음). */
    private interface Prep { void run() throws Exception; }
    private interface EngineJob<E> { void run(E engine) throws Exception; }
    private <E> void huTask(String what, Prep prep, int kind,
                            java.util.function.Function<HuShell, E> make, EngineJob<E> job) {
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        int port = port();
        bg(what, () -> {
            if (prep != null) prep.run();
            String ip = resolveIp(typed, port, pw, kind);
            connect(ip, port, pw);
            job.run(make.apply(hu));
        });
    }

    private void entryTask(String what, boolean needPayloadFirst, EntryJob job) {
        huTask(what, needPayloadFirst ? this::ensureEntryPayload : null, KIND_ENTRY, h -> new com.evo6.minihud.core.EntryInstallEngine(h, this::log), job::run);
    }

    private void onEntryCheck() {
        entryTask("EntryNav2 차량 확인", true, e -> {
            EntryInstallEngine.Check c = e.check(ensureEntryPayload());
            log(c.ok ? "· 이 차에 설치할 수 있습니다." : "· 이 차에는 설치하면 안 됩니다.");
        });
    }

    private void onEntryInstall() {
        if (!ck1.isSelected() || !ck2.isSelected()) { log("· 시작 전 확인 두 항목에 모두 체크하세요."); return; }
        entryTask("EntryNav2 설치", true, e -> e.install(ensureEntryPayload()));
    }

    private void onEntryReboot() { entryTask("EntryNav2 재부팅", false, e -> e.reboot()); }

    private void onEntryUninstall() { entryTask("EntryNav2 되돌리기", false, e -> e.uninstall()); }

    private void onEntryStatus() {
        entryTask("EntryNav2 상태", false, e -> {
            log("· EntryNav2 상태:");
            for (String ln : e.status().split("\n")) if (!ln.isEmpty()) log("  │ " + ln);
        });
    }

    // ------------------------------------------------------------------ EntryNav2 HUD 탭 (CarPlay 길안내, cerary)

    private int cpHudTab() {
        return TAB_EN2;   // 2026-12-27 (사용자): EntryNav2 CarPlay HUD 는 커스텀 Wide View 만 남김(원작자 cerary 빌드·기존 en2hud 는 목록에서 뺌)
    }

    /** 맨 위 '빌드 고르기': 원작자(cerary) / 커스텀(HUD 고급설정). 고르면 그 밑 릴리스·설치 화면이 바뀐다. */
    private void addCpSource(JPanel root, boolean custom) {
        root.add(section("빌드 고르기"));
        JPanel r = row();
        r.add(button("원작자 빌드 (cerary)", custom ? BTN : ACCENT, e -> cpSwitchSource(false)));
        r.add(Box.createHorizontalStrut(6));
        r.add(button("커스텀 빌드 (HUD 고급설정)", custom ? ACCENT : BTN, e -> cpSwitchSource(true)));
        r.add(Box.createHorizontalGlue());
        root.add(r);
        root.add(sub(custom ? "커스텀: NBT Evo 'HUD 고급설정'과 같은 화면. 원작자 렌더러를 바탕으로 함께 깔고 그 자리에서 돕니다. 시험 단계."
                : "원작자: cerary 빌드 그대로(실차 확인됨)."));
    }

    private void cpSwitchSource(boolean custom) {
        java.util.prefs.Preferences.userRoot().node("minihud-installer").put("cphud_src", custom ? "custom" : "cerary");
        selectFeature(custom ? TAB_EN2 : TAB_CPHUD);
    }

    private void buildCpHudPane(JPanel root) {
        addCpSource(root, false);
        root.add(section("EntryNav2 CarPlay HUD (cerary)"));
        root.add(sub("CarPlay 길안내(티맵·카카오내비·애플지도 등)의 방향·거리·차선을 EntryNav2 순정 계기판/HUD 에 그려줍니다. "
                + "'릴리스 불러오기'로 버전을 받고 고르세요. 맨 위가 최신이며 [프리릴리스]로 올라옵니다."));
        JPanel relRow = row();
        cphudReleaseCombo = new JComboBox<>(new String[]{"(릴리스 불러오기를 누르세요)"});
        cphudReleaseCombo.setMaximumSize(new Dimension(420, 36));
        cphudReleaseCombo.setPreferredSize(new Dimension(420, 34));
        btnCpLoad = button("릴리스 불러오기", BTN, e -> onCpLoadReleases());
        btnCpPrefetch = button("미리 받기(캐시)", BTN, e -> onCpPrefetch());
        relRow.add(cphudReleaseCombo);
        relRow.add(Box.createHorizontalStrut(8));
        relRow.add(btnCpLoad);
        relRow.add(Box.createHorizontalStrut(6));
        relRow.add(btnCpPrefetch);
        relRow.add(Box.createHorizontalGlue());
        root.add(relRow);
        root.add(sub("인터넷 될 때 미리 받아두면 차에서 인터넷 없이도 설치됩니다. zip 은 SHA-256, 실행 파일은 32비트 ARM 인지 다시 확인합니다."));

        root.add(section("① 먼저 시험 설치 (안전 · 재부팅하면 원복)"));
        JPanel a1 = row();
        btnCpInstallRam = button("RAM 설치", OK, e -> onCpInstallRam());
        btnCpVerify = button("검증", BTN, e -> onCpVerify());
        btnCpTestDraw = button("화면 테스트(8초)", BTN, e -> onCpTestDraw());
        a1.add(btnCpInstallRam); a1.add(btnCpVerify); a1.add(btnCpTestDraw);
        a1.add(Box.createHorizontalGlue());
        root.add(a1);
        root.add(sub("'RAM 설치'는 실행 파일을 /tmp, 설정은 /run 에만 써서 플래시를 안 건드립니다 — 잘못돼도 시동만 껐다 켜면 순정으로 돌아옵니다. "
                + "설치 후 '검증'으로 MOST 연결·HUD 장치·브리지 상태를 확인하고, '화면 테스트'로 폰 없이 8초간 계기판/HUD 에 직접 떠보세요."));

        root.add(section("② 잘 되면 영구 설치"));
        JPanel a2 = row();
        btnCpPersist = button("영구 설치", OK, e -> onCpPersist());
        btnCpUninstall = button("복구(되돌리기)", WARN, e -> onCpUninstall());
        btnCpReboot = button("재부팅", ACCENT, e -> onCpReboot());
        btnCpStatus = button("상태확인", BTN, e -> onCpStatus());
        a2.add(btnCpPersist); a2.add(btnCpUninstall); a2.add(btnCpReboot); a2.add(btnCpStatus);
        a2.add(Box.createHorizontalGlue());
        root.add(a2);
        root.add(sub("'영구 설치'는 루트를 잠깐 쓰기 가능으로 바꿔 /opt/hud-port 와 /etc/systemd/system 에 옮겨 재부팅해도 유지합니다(시작 전 확인 두 항목 체크 필요). "
                + "CARPLAY 가 한 부팅에 3번 이상 재시작하면 자동으로 순정으로 되돌아가는 안전장치가 들어 있습니다. '복구'는 이 앱이 설치한 파일만 지우고 순정으로 되돌립니다."));

        root.add(section("알아둘 것"));
        root.add(sub("· BMW/MINI EntryNav2(EntryEVO) 전용 — CarPlay(/usr/local/bin/CARPLAY)와 OEM 라이브러리(/usr/local/lib/libvmost*)가 있어야 하며, 연결하면 확인 후 없으면 중단합니다. NBT·NBT Evo 미지원."));
        root.add(sub("· 표시 내용은 숫자(거리)와 미터법 km/m, 그리고 폰에서 받은 도로명·목적지뿐이라 한글 내비를 쓰면 그대로 한글로 나옵니다. 헤드유닛에 설정 메뉴를 추가하지 않습니다."));
        root.add(sub("· 중규 내비(apnl6)가 있으면 과속카메라 예고 때 순정 화면에 자리를 양보합니다(읽기 전용 관찰). 없으면 이 기능만 건너뜁니다."));
        root.add(sub("· OEM 라이브러리(libvmost*)는 포함하지 않고 실행 시 헤드유닛 /usr/local/lib 에서 찾습니다. 크레딧: CarPlay→OEM MOST HUD core (c) 2026 cerary · PolyForm Noncommercial 1.0.0 (무료·판매 금지) · github.com/cerary/mini-entrynav2-carplay-hud."));

        root.add(section("로그 수집 (문제 생겼을 때)"));
        JPanel lg = row();
        lg.add(button("로그 수집(파일 저장)", OK, e -> onCpCollectLogs()));
        lg.add(Box.createHorizontalGlue());
        root.add(lg);
        root.add(sub("길안내를 켜고 문제 장면을 재현한 뒤, 재부팅하기 전에 누르세요. 서비스 상태·설치 파일·렌더러 로그·systemd 기록을 한 파일로 다운로드 폴더에 저장합니다(읽기만 함)."));
    }

    private void onCpLoadReleases() {
        if (busy) return;
        bg("EntryNav2 HUD 릴리스", () -> {
            log("· EntryNav2 HUD 릴리스 (cphud-*)");
            List<Ota.Release> rs = Ota.listLatestOnly(Ota.Source.CPHUD, this::log);
            this.cphudReleases = rs;
            SwingUtilities.invokeLater(() -> {
                cphudReleaseCombo.removeAllItems();
                if (rs.isEmpty()) cphudReleaseCombo.addItem("(릴리스 없음)");
                else for (int i = 0; i < rs.size(); i++) cphudReleaseCombo.addItem(rs.get(i).label() + (i == 0 ? "  (최신)" : ""));
            });
        });
    }

    private CpHudPayload ensureCpHudPayload() throws Exception {
        Ota.Release r = Ota.pickOrLatest(cphudReleases, cphudReleaseCombo != null ? cphudReleaseCombo.getSelectedIndex() : -1, Ota.Source.CPHUD, this::log);
        return CpHudPayload.ensure(r, cacheDir(), this::log);
    }

    private void onCpPrefetch() {
        if (busy) return;
        bg("EntryNav2 HUD 미리받기", () -> {
            ensureCpHudPayload();
            log("· 미리 받기 완료 — 이제 인터넷 없이도 설치할 수 있습니다.");
        });
    }

    private interface CpJob { void run(CpHudInstallEngine e) throws Exception; }

    private void cpTask(String what, boolean needPayloadFirst, CpJob job) {
        huTask(what, needPayloadFirst ? this::ensureCpHudPayload : null, KIND_ENTRY, h -> new com.evo6.minihud.core.CpHudInstallEngine(h, this::log), job::run);
    }

    private void onCpInstallRam() {
        cpTask("EntryNav2 HUD RAM 설치", true, e -> { e.installRam(ensureCpHudPayload()); cpUseCerary(); });
    }

    private void onCpVerify() {
        cpTask("EntryNav2 HUD 검증", false, e -> {
            CpHudInstallEngine.Verify v = e.verify();
            log(v.ok ? "· 검증 통과 — '화면 테스트'로 눈으로도 확인하거나 '영구 설치'하세요."
                    : "· 검증 미통과 — 위 안내를 확인하세요.");
        });
    }

    private void onCpTestDraw() {
        cpTask("EntryNav2 HUD 화면 테스트", false, e -> e.testDraw());
    }

    private void onCpPersist() {
        if (!ck1.isSelected() || !ck2.isSelected()) { log("· 영구 설치 전 '시작 전 확인' 두 항목에 모두 체크하세요."); return; }
        cpTask("EntryNav2 HUD 영구 설치", true, e -> { e.installPersistent(ensureCpHudPayload()); cpUseCerary(); });
    }

    private void onCpUninstall() {
        cpTask("EntryNav2 HUD 복구", false, e -> { new com.evo6.minihud.core.En2HudInstallEngine(hu, this::log).uninstallIfPresent(); e.uninstall(); });
    }

    private void cpUseCerary() throws Exception {
        com.evo6.minihud.core.En2HudInstallEngine en2 = new com.evo6.minihud.core.En2HudInstallEngine(hu, this::log);
        if (en2.isInstalled()) { log("· 커스텀 렌더러가 깔려 있어 원작자 렌더러로 돌립니다(커스텀 탭에서 다시 켤 수 있음)."); en2.useRenderer(false); }
    }

    private void onCpCollectLogs() {
        huTask("EntryNav2 HUD 로그 수집", null, KIND_ENTRY, h -> new com.evo6.minihud.core.En2HudInstallEngine(h, this::log), e -> {
            log("· EntryNav2 CarPlay HUD 로그 수집 중… (읽기만 함, 몇 초~1분)");
            String s = e.collectLogs();
            File f = new File(downloadsDir(), "cp-hud-entrynav2-log-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date()) + ".txt");
            java.nio.file.Files.write(f.toPath(), s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            log("· 로그 저장 (" + String.format("%,d", s.length()) + "자): " + f.getAbsolutePath());
            log("· 이 파일을 채팅에 올려주세요.");
        });
    }

    private void onCpReboot() { cpTask("EntryNav2 HUD 재부팅", false, e -> e.reboot()); }

    private void onCpStatus() {
        cpTask("EntryNav2 HUD 상태", false, e -> {
            log("· EntryNav2 HUD 상태:");
            for (String ln : e.status().split("\n")) if (!ln.isEmpty()) log("  │ " + ln);
        });
    }

    // ---- EntryNav2 CarPlay HUD 커스텀 탭 (mini_hud: NBT Evo 'HUD 고급설정' 그리기 코드의 EntryNav2 빌드)

    private void buildEn2Pane(JPanel root) {
        root.add(section("EntryNav2 CarPlay HUD — 커스텀 Wide View"));
        root.add(sub("CarPlay HUD Wide View 그림(교차로 칸 한 장: 화살표·거리·도로명·도착시간·차선)의 EntryNav2 판입니다. "
                + "바탕 패키지(CarPlay 연결·서비스)가 함께 들어 있어 이 탭 하나로 설치됩니다."));
        JPanel es = row();
        rbEn2Old = radio("기존");
        rbEn2Wide = radio("Wide View");
        ButtonGroup esg = new ButtonGroup();
        esg.add(rbEn2Old); esg.add(rbEn2Wide);
        rbEn2Wide.setSelected(true);
        java.awt.event.ActionListener esReset = e -> { en2Releases = new ArrayList<>(); if (en2ReleaseCombo != null) { en2ReleaseCombo.removeAllItems(); en2ReleaseCombo.addItem("(릴리스 불러오기를 누르세요)"); } };
        rbEn2Old.addActionListener(esReset); rbEn2Wide.addActionListener(esReset);
        es.add(rbEn2Old); es.add(rbEn2Wide);
        es.add(Box.createHorizontalGlue());
        // Wide View 만 — 고를 것이 없어 줄을 넣지 않음
        JPanel r0 = row();
        en2ReleaseCombo = new JComboBox<>(new String[]{"(릴리스 불러오기를 누르세요)"});
        en2ReleaseCombo.setMaximumSize(new Dimension(420, 36));
        en2ReleaseCombo.setPreferredSize(new Dimension(420, 34));
        r0.add(en2ReleaseCombo);
        r0.add(Box.createHorizontalStrut(8));
        r0.add(button("릴리스 불러오기", BTN, e -> onEn2LoadReleases()));
        r0.add(Box.createHorizontalStrut(6));
        r0.add(button("미리 받기(캐시)", BTN, e -> onEn2Prefetch()));
        r0.add(Box.createHorizontalGlue());
        root.add(r0);
        root.add(section("① 먼저 시험 설치 (재부팅하면 원래대로)"));
        JPanel r1 = row();
        r1.add(button("RAM 설치", OK, e -> onEn2InstallRam()));
        r1.add(Box.createHorizontalGlue());
        root.add(r1);
        root.add(section("② 잘 되면 영구 설치"));
        JPanel r2 = row();
        r2.add(button("영구 설치", OK, e -> onEn2Persist()));
        r2.add(button("커스텀만 제거", WARN, e -> onEn2Uninstall()));
        r2.add(button("전체 복구(순정)", WARN, e -> onEn2UninstallAll()));
        r2.add(button("재부팅", ACCENT, e -> onCpReboot()));
        r2.add(button("상태확인", BTN, e -> onEn2Status()));
        r2.add(Box.createHorizontalGlue());
        root.add(r2);
        root.add(sub("원작자 렌더러가 (영구로) 없으면 먼저 함께 깝니다. 영구 설치는 시작 전 확인 두 항목 체크가 필요합니다."));
        root.add(section("③ iDrive 메뉴 'CP HUD 고급설정' (시험 · Wide View 판 · 재부팅)"));
        JPanel rm = row();
        rm.add(button("메뉴 켜기 (커넥티드)", OK, e -> onEn2Menu("connected")));
        rm.add(button("메뉴 끄기", WARN, e -> en2Task("iDrive 메뉴 끄기", false, x -> x.menuOff())));
        rm.add(Box.createHorizontalGlue());
        root.add(rm);
        root.add(sub("NBT Evo 와 같은 줄(Wide View 화면·도착시간·차로·곡·깜빡임·카메라·경로 없을 때 가운데 화면·차종)을 iDrive 에서 바로 바꿉니다. "
                + "커넥티드 메뉴에 'CP HUD 고급설정'으로 들어갑니다. 이상하면 '메뉴 끄기'."));
        root.add(section("설정 (몇 초 안에 반영)"));
        en2Toggles.clear();
        for (String[] tg : com.evo6.minihud.core.En2HudInstallEngine.TOGGLES) {
            JCheckBox cb = check(tg[1]);
            en2Toggles.put(tg[0], cb);
            root.add(cb);
        }
        JPanel r3 = row();
        r3.add(button("현재 설정 불러오기", BTN, e -> onEn2ReadSettings()));
        r3.add(button("설정 적용", OK, e -> onEn2ApplySettings()));
        r3.add(Box.createHorizontalGlue());
        root.add(r3);
        root.add(section("로그 수집 (문제 생겼을 때)"));
        JPanel r4 = row();
        r4.add(button("① 디버그 로그 켜기", BTN, e -> en2Task("HUD 디버그 로그 켜기", false, x -> x.debugOn())));
        r4.add(button("② 로그 수집(파일 저장)", OK, e -> onCpCollectLogs()));
        r4.add(button("디버그 로그 끄기", BTN, e -> en2Task("HUD 디버그 로그 끄기", false, x -> x.debugOff())));
        r4.add(Box.createHorizontalGlue());
        root.add(r4);
        root.add(section("순정 CarPlay 엔진 조사 (개발용)"));
        JPanel r5 = row();
        r5.add(button("CarPlay 엔진 조사(파일 저장)", OK, e -> onEn2ProbeCarplay()));
        r5.add(button("화면 캡처 시험(파일 저장)", OK, e -> onEn2CaptureTest()));
        r5.add(Box.createHorizontalGlue());
        root.add(r5);
        root.add(sub("엔진 조사: 아이폰을 CarPlay 로 연결한 채 — 순정 CarPlay·AA 프로그램의 라이브러리·함수 이름·화면 구성을 텍스트로(읽기만 함, 1~3분). "
                + "화면 캡처 시험: 내비 화면을 띄운 채 — 지금 화면을 세 가지 방법으로 떠서 그림과 걸린 시간을 저장(/tmp 에 잠깐 만들었다 지움)."));
    }

    private void onEn2CaptureTest() {
        huTask("화면 캡처 시험", null, KIND_ENTRY, h -> new com.evo6.minihud.core.En2CarplayProbe(h, this::log), e -> {
            log("· 화면 캡처 시험 중… (1~2분)");
            String st = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date());
            for (java.util.Map.Entry<String, byte[]> f : e.captureTest().entrySet()) {
                File out = new File(downloadsDir(), "en2-capture-" + st + "-" + f.getKey());
                java.nio.file.Files.write(out.toPath(), f.getValue());
                log("· 저장 (" + String.format("%,d", f.getValue().length) + " 바이트): " + out.getAbsolutePath());
            }
            log("· 저장된 파일을 모두 채팅에 올려주세요.");
        });
    }

    private void onEn2ProbeCarplay() {
        huTask("CarPlay 엔진 조사", null, KIND_ENTRY, h -> new com.evo6.minihud.core.En2CarplayProbe(h, this::log), e -> {
            log("· 순정 CarPlay 엔진 조사 중… (읽기만 함, 1~3분)");
            String s = e.probe();
            File f = new File(downloadsDir(), "en2-carplay-probe-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date()) + ".txt");
            java.nio.file.Files.write(f.toPath(), s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            log("· 조사 결과 저장 (" + String.format("%,d", s.length()) + "자): " + f.getAbsolutePath());
            log("· 이 파일을 채팅에 올려주세요.");
        });
    }

    private void onEn2LoadReleases() {
        if (busy) return;
        bg("커스텀 릴리스", () -> {
            Ota.Source src = en2Source();
            log("· EntryNav2 CarPlay HUD 커스텀 릴리스 (" + (src == Ota.Source.EN2HUD_WIDE ? "Wide View, en2wv-*" : "en2hud-*") + ")");
            List<Ota.Release> rs = Ota.listLatestOnly(src, this::log);
            this.en2Releases = rs;
            SwingUtilities.invokeLater(() -> {
                en2ReleaseCombo.removeAllItems();
                if (rs.isEmpty()) en2ReleaseCombo.addItem(src == Ota.Source.EN2HUD_WIDE ? "(Wide View 릴리스 아직 없음)" : "(릴리스 없음)");
                else for (int i = 0; i < rs.size(); i++) en2ReleaseCombo.addItem(rs.get(i).label() + (i == 0 ? "  (최신)" : ""));
            });
        });
    }

    private volatile com.evo6.minihud.core.En2HudPayload en2Payload;
    private volatile CpHudPayload en2Base;
    private Ota.Source en2Source() { return Ota.Source.EN2HUD_WIDE; }

    private void ensureEn2Payload() throws Exception {
        try {
            Ota.Release r = Ota.pickOrLatest(en2Releases, en2ReleaseCombo != null ? en2ReleaseCombo.getSelectedIndex() : -1, en2Source(), this::log);
            en2Payload = com.evo6.minihud.core.En2HudPayload.ensure(r, cacheDir(), this::log);
        } catch (Exception e) {
            com.evo6.minihud.core.En2HudPayload c = com.evo6.minihud.core.En2HudPayload.latestCached(cacheDir(), this::log);
            if (c == null) throw new Exception(e.getMessage() + " — 받아 둔 버전도 없습니다. 인터넷 될 때 '미리 받기'를 먼저 누르세요.");
            log("· 고른 버전을 받지 못해 받아 둔 버전으로 진행합니다: " + c.version);
            en2Payload = c;
        }
    }

    private void prepEn2Install() throws Exception {
        ensureEn2Payload();
        if (en2Payload != null && en2Payload.base != null) { en2Base = null; return; }   // 12/26: Wide View 에 들어 있음(엔진이 깜)
        log("· 바탕 원작자 렌더러(cphud) 준비…");
        en2Base = ensureCpHudPayload();
    }

    private void onEn2Prefetch() {
        if (busy) return;
        bg("커스텀 미리받기", () -> { prepEn2Install(); log("· 미리 받기 완료 — 이제 인터넷 없이도 설치할 수 있습니다."); });
    }

    private interface En2Job { void run(com.evo6.minihud.core.En2HudInstallEngine e) throws Exception; }

    private void en2Task(String what, boolean needPayload, En2Job job) {
        huTask(what, needPayload ? this::prepEn2Install : null, KIND_ENTRY, h -> new com.evo6.minihud.core.En2HudInstallEngine(h, this::log), job::run);
    }

    private void en2EnsureBase(com.evo6.minihud.core.En2HudInstallEngine e, boolean persist) throws Exception {
        if (en2Payload != null && en2Payload.base != null) return;   // 12/26: 같이 든 기본 패키지는 엔진(installRam/Persistent)이 버전까지 맞춰 깜
        boolean have = persist ? e.unitPersistent() : e.unitExists();
        if (have) { log("· 바탕 원작자 렌더러가 이미 " + (persist ? "영구로 " : "") + "설치돼 있습니다 — 그대로 씁니다."); return; }
        log("· 바탕 원작자 렌더러를 " + (persist ? "영구" : "RAM") + "로 먼저 깝니다…");
        CpHudInstallEngine cp = new CpHudInstallEngine(hu, this::log);
        if (persist) cp.installPersistent(en2Base); else cp.installRam(en2Base);
    }

    private void onEn2InstallRam() {
        en2Task("커스텀 RAM 설치", true, e -> { en2EnsureBase(e, false); e.installRam(en2Payload); });
    }

    private void onEn2Persist() {
        if (!ck1.isSelected() || !ck2.isSelected()) { log("· 영구 설치 전 '시작 전 확인' 두 항목에 모두 체크하세요."); return; }
        en2Task("커스텀 영구 설치", true, e -> { en2EnsureBase(e, true); e.installPersistent(en2Payload); });
    }

    private void onEn2Uninstall() { en2Task("커스텀 제거", false, e -> e.uninstall()); }

    /** iDrive 메뉴 켜기(시험): 고른 릴리스(Wide View 판)의 메뉴 플러그인을 넣고 재부팅. */
    private void onEn2Menu(String place) {
        en2Task("iDrive 메뉴 켜기", true, e -> e.menuOn(en2Payload, place));
    }

    private void onEn2UninstallAll() {
        huTask("전체 복구", null, KIND_ENTRY, h -> new CpHudInstallEngine(h, this::log),
                e -> { new com.evo6.minihud.core.En2HudInstallEngine(hu, this::log).uninstallIfPresent(); e.uninstall(); });
    }

    private void onEn2Status() {
        en2Task("커스텀 상태", false, e -> {
            log("· EntryNav2 CarPlay HUD 커스텀 상태:");
            for (String ln : e.status().split("\n")) if (!ln.isEmpty()) log("  │ " + ln);
        });
    }

    private void onEn2ReadSettings() {
        en2Task("커스텀 설정 불러오기", false, e -> {
            java.util.Map<String, Boolean> m = e.readToggles();
            if (m.isEmpty()) { log("· 설정 폴더가 없습니다 — 먼저 설치하세요."); return; }
            SwingUtilities.invokeLater(() -> { for (java.util.Map.Entry<String, Boolean> en : m.entrySet()) { JCheckBox cb = en2Toggles.get(en.getKey()); if (cb != null) cb.setSelected(en.getValue()); } });
            log("· 현재 설정을 불러왔습니다.");
        });
    }

    private void onEn2ApplySettings() {
        final java.util.Map<String, Boolean> want = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, JCheckBox> en : en2Toggles.entrySet()) want.put(en.getKey(), en.getValue().isSelected());
        en2Task("커스텀 설정 적용", false, e -> {
            java.util.Map<String, Boolean> cur = e.readToggles();
            if (cur.isEmpty()) { log("· 설정 폴더가 없습니다 — 먼저 설치하세요."); return; }
            int n = 0;
            for (java.util.Map.Entry<String, Boolean> w : want.entrySet())
                if (!w.getValue().equals(cur.get(w.getKey()))) { e.setToggle(w.getKey(), w.getValue()); n++; }
            log(n == 0 ? "· 바뀐 설정이 없습니다." : "· 설정 " + n + "개를 적용했습니다.");
        });
    }

    // ------------------------------------------------------------------ EntryNav2 Android Auto HUD 탭 (미니 커스텀 브리지)

    private void buildAaHudPane(JPanel root) {
        root.add(section("EntryNav2 AA HUD (미니 커스텀)"));
        root.add(sub("Android Auto 길안내(구글지도·티맵 등)의 방향·거리·도로명·차선·도착시간을 카플레이와 같은 Wide View 그림으로 HUD 에 띄웁니다. "
                + "Android Auto 가 휴대폰에서 받는 길안내를 읽어 AA 전용 렌더러가 그립니다. CarPlay HUD 와 파일·설정·서비스가 겹치지 않고, 따로 깔 필요도 없습니다. "
                + "'릴리스 불러오기'로 버전을 받고 고르세요."));
        JPanel relRow = row();
        aahudReleaseCombo = new JComboBox<>(new String[]{"(릴리스 불러오기를 누르세요)"});
        aahudReleaseCombo.setMaximumSize(new Dimension(420, 36));
        aahudReleaseCombo.setPreferredSize(new Dimension(420, 34));
        btnAhLoad = button("릴리스 불러오기", BTN, e -> onAhLoadReleases());
        btnAhPrefetch = button("미리 받기(캐시)", BTN, e -> onAhPrefetch());
        relRow.add(aahudReleaseCombo);
        relRow.add(Box.createHorizontalStrut(8));
        relRow.add(btnAhLoad);
        relRow.add(Box.createHorizontalStrut(6));
        relRow.add(btnAhPrefetch);
        relRow.add(Box.createHorizontalGlue());
        root.add(relRow);

        root.add(section("① 설치 / 검증"));
        JPanel a1 = row();
        btnAhInstall = button("설치", OK, e -> onAhInstall());
        btnAhVerify = button("검증", BTN, e -> onAhVerify());
        btnAhStatus = button("상태확인", BTN, e -> onAhStatus());
        a1.add(btnAhInstall); a1.add(btnAhVerify); a1.add(btnAhStatus);
        a1.add(Box.createHorizontalGlue());
        root.add(a1);
        root.add(sub("'설치'는 /opt/aa/entry-aad 를 래퍼로 교체해(원본은 entry-aad.orig 보관) shim 을 LD_PRELOAD 합니다. AA 전용 렌더러(/opt/aa-hud, 서비스 en2-aa-hud)와 iDrive 메뉴(커넥티드 'AA HUD 고급설정', 재부팅 뒤 보임)도 함께 올립니다. "
                + "폰에서 Android Auto 를 다시 연결하면 적용됩니다. '복구'로 원본을 되돌리면 완전히 원상복구됩니다."));

        root.add(section("② 복구 / 재부팅"));
        JPanel a2 = row();
        btnAhUninstall = button("복구(되돌리기)", WARN, e -> onAhUninstall());
        btnAhReboot = button("재부팅", ACCENT, e -> onAhReboot());
        a2.add(btnAhUninstall); a2.add(btnAhReboot);
        a2.add(Box.createHorizontalGlue());
        root.add(a2);
        root.add(sub("아직 시험 단계입니다: HUD 에 길안내가 안 뜨면 '검증'을 누르고, 로그 받기로 /tmp/aa-hud-shim.log 를 보내 주세요. "
                + "전제: 광학 HUD 하드웨어 · root SSH · 동작하는 Android Auto."));

        root.add(section("설정 (몇 초 안에 반영 · iDrive 커넥티드 'AA HUD 고급설정'과 같은 파일, CarPlay HUD 와 따로)"));
        ahToggles.clear();
        for (String[] tg : AahudInstallEngine.TOGGLES) {
            JCheckBox cb = check(tg[1]);
            ahToggles.put(tg[0], cb);
            root.add(cb);
        }
        JPanel s1 = row();
        s1.add(button("현재 설정 불러오기", BTN, e -> onAhReadSettings()));
        s1.add(button("설정 적용", OK, e -> onAhApplySettings()));
        s1.add(Box.createHorizontalGlue());
        root.add(s1);

        root.add(section("로그 수집 (문제 생겼을 때)"));
        JPanel s3 = row();
        s3.add(button("① 디버그 로그 켜기", BTN, e -> ahTask("AA HUD 디버그 로그 켜기", false, x -> x.debugOn())));
        s3.add(button("② 로그 수집(파일 저장)", OK, e -> onAhCollectLogs()));
        s3.add(button("디버그 로그 끄기", BTN, e -> ahTask("AA HUD 디버그 로그 끄기", false, x -> x.debugOff())));
        s3.add(Box.createHorizontalGlue());
        root.add(s3);

        root.add(section("홈 화면 Android Auto 타일 (NBT Evo 처럼) — 가능 여부 확인"));
        JPanel s4 = row();
        s4.add(button("타일 가능 여부 확인 (읽기만, 파일 저장)", BTN, e -> onAhTileCheck()));
        s4.add(Box.createHorizontalGlue());
        root.add(s4);
        root.add(sub("NBT Evo 의 타일은 메인 메뉴의 CarLife 타일 자리를 빌리는 QNX 전용 프로그램이라 EntryNav2(리눅스)에는 그대로 못 씁니다. "
                + "이 버튼은 이 차의 메인 메뉴에 그 자리·그림·라이브러리가 있는지만 읽어 파일로 저장합니다 — 그 파일을 보내 주시면 EntryNav2 판을 만들 수 있는지 봅니다."));

        root.add(section("알아둘 것"));
        root.add(sub("· BMW/MINI EntryNav2(EntryEVO) 전용. entry-aad(Android Auto)가 있어야 합니다. 설정은 /var/local/data/aahud 에 따로(처음엔 CarPlay HUD 설정에서 시작). '복구'는 AA HUD 것만 지웁니다."));
        root.add(sub("· entry-aad 는 수정하지 않고 LD_PRELOAD 로만 붙습니다(상류 read-only). shim 은 미니 커스텀 자작 코드이며 OEM/상류 바이너리를 포함하지 않습니다."));
        root.add(sub("· 크레딧: Android Auto 서비스 Jiraiya43/EntryNav2-Android-Auto · PolyForm Noncommercial 1.0.0 (무료·판매 금지)."));
    }

    private void onAhLoadReleases() {
        if (busy) return;
        bg("EntryNav2 AA HUD 릴리스", () -> {
            log("· EntryNav2 AA HUD 릴리스 (en2aawv-*)");
            List<Ota.Release> rs = Ota.listLatestOnly(Ota.Source.AAHUD, this::log);
            this.aahudReleases = rs;
            SwingUtilities.invokeLater(() -> {
                aahudReleaseCombo.removeAllItems();
                if (rs.isEmpty()) aahudReleaseCombo.addItem("(릴리스 없음)");
                else for (int i = 0; i < rs.size(); i++) aahudReleaseCombo.addItem(rs.get(i).label() + (i == 0 ? "  (최신)" : ""));
            });
        });
    }

    private AahudPayload ensureAahudPayload() throws Exception {
        Ota.Release r = Ota.pickOrLatest(aahudReleases, aahudReleaseCombo != null ? aahudReleaseCombo.getSelectedIndex() : -1, Ota.Source.AAHUD, this::log);
        return AahudPayload.ensure(r, cacheDir(), this::log);
    }

    /** 단독 설치용: 그리기를 맡는 EntryNav2 Wide View 최신 판(받지 못하면 받아 둔 것). */
    private volatile com.evo6.minihud.core.En2HudPayload ahWideView;
    private void ensureAhWideView() {
        try {
            ahWideView = com.evo6.minihud.core.En2HudPayload.ensure(Ota.fetchLatest(Ota.Source.EN2HUD_WIDE, this::log), cacheDir(), this::log);
        } catch (Exception e) {
            ahWideView = com.evo6.minihud.core.En2HudPayload.latestCached(cacheDir(), this::log);
            log("· EntryNav2 Wide View 최신 판을 받지 못했습니다" + (ahWideView != null ? " — 받아 둔 " + ahWideView.version + " 를 씁니다." : " (차에 이미 있으면 괜찮습니다).") );
        }
    }
    private void prepAhInstall() throws Exception {
        if (!ensureAahudPayload().standalone()) ensureAhWideView();   // 단독 판(자기 렌더러)은 Wide View 가 필요 없음
    }

    private void onAhPrefetch() {
        if (busy) return;
        bg("EntryNav2 AA HUD 미리받기", () -> {
            prepAhInstall();
            log("· 미리 받기 완료 — 이제 인터넷 없이도 설치할 수 있습니다.");
        });
    }

    private interface AhJob { void run(AahudInstallEngine e) throws Exception; }

    private void ahTask(String what, boolean needPayloadFirst, AhJob job) {
        huTask(what, needPayloadFirst ? this::ensureAahudPayload : null, KIND_ENTRY, h -> new com.evo6.minihud.core.AahudInstallEngine(h, this::log), job::run);
    }

    private final java.util.Map<String, JCheckBox> ahToggles = new java.util.LinkedHashMap<>();

    private void onAhReadSettings() {
        ahTask("AA HUD 설정 불러오기", false, e -> {
            java.util.Map<String, Boolean> m = e.readToggles();
            if (m.isEmpty()) { log("· AA HUD 설정 폴더가 없습니다 — 먼저 설치하세요."); return; }
            SwingUtilities.invokeLater(() -> { for (java.util.Map.Entry<String, Boolean> en : m.entrySet()) { JCheckBox cb = ahToggles.get(en.getKey()); if (cb != null) cb.setSelected(en.getValue()); } });
            log("· AA HUD 현재 설정을 불러왔습니다.");
        });
    }

    private void onAhApplySettings() {
        final java.util.Map<String, Boolean> want = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, JCheckBox> en : ahToggles.entrySet()) want.put(en.getKey(), en.getValue().isSelected());
        ahTask("AA HUD 설정 적용", false, e -> {
            java.util.Map<String, Boolean> cur = e.readToggles();
            if (cur.isEmpty()) { log("· AA HUD 설정 폴더가 없습니다 — 먼저 설치하세요."); return; }
            int n = 0;
            for (java.util.Map.Entry<String, Boolean> w : want.entrySet())
                if (!w.getValue().equals(cur.get(w.getKey()))) { e.setToggle(w.getKey(), w.getValue()); n++; }
            log(n == 0 ? "· 바뀐 설정이 없습니다." : "· AA HUD 설정 " + n + "개를 적용했습니다.");
        });
    }

    private void saveAhText(String prefix, String s) throws Exception {
        File f = new File(downloadsDir(), prefix + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date()) + ".txt");
        java.nio.file.Files.write(f.toPath(), s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        log("· 저장 (" + String.format("%,d", s.length()) + "자): " + f.getAbsolutePath());
        log("· 이 파일을 채팅에 올려주세요.");
    }

    private void onAhCollectLogs() {
        ahTask("AA HUD 로그 수집", false, e -> { log("· EntryNav2 AA HUD 로그 수집 중… (읽기만 함)"); saveAhText("aa-hud-entrynav2-log-", e.collectLogs()); });
    }

    private void onAhTileCheck() {
        ahTask("홈 화면 타일 가능 여부 확인", false, e -> { log("· 홈 화면 타일 가능 여부 확인 중… (읽기만 함)"); saveAhText("aa-tile-check-entrynav2-", e.tileCheck()); });
    }

    private void onAhInstall() {
        huTask("EntryNav2 AA HUD 설치", this::prepAhInstall, KIND_ENTRY, h -> new AahudInstallEngine(h, this::log),
                e -> e.installStandalone(ensureAahudPayload(), ahWideView));
    }

    private void onAhVerify() {
        ahTask("EntryNav2 AA HUD 검증", false, e -> {
            AahudInstallEngine.Verify v = e.verify();
            log(v.ok ? "· 검증 통과 — 폰에서 Android Auto 길안내를 켜 보세요."
                    : "· 검증 미통과 — 위 안내를 확인하세요.");
        });
    }

    private void onAhUninstall() { ahTask("EntryNav2 AA HUD 복구", false, e -> e.uninstall()); }

    private void onAhReboot() { ahTask("EntryNav2 AA HUD 재부팅", false, e -> e.reboot()); }

    private void onAhStatus() {
        ahTask("EntryNav2 AA HUD 상태", false, e -> {
            log("· EntryNav2 AA HUD 상태:");
            for (String ln : e.status().split("\n")) if (!ln.isEmpty()) log("  │ " + ln);
        });
    }

    // ------------------------------------------------------------------ NBT Evo Android Auto HUD 탭 (nbt-aahud, 별개 플러그인)

    private void buildNahPane(JPanel root) {
        root.add(section("Android Auto HUD (NBT Evo · 미니 커스텀)"));
        root.add(sub("Android Auto 길안내(구글지도·티맵 등)의 방향·거리·도로명·차선을 HUD·계기판에 띄웁니다. "
                + "NBT-AAD 가 받는 길안내를 읽어, CarPlay HUD 고급설정과 같은 그리기 코드로 nbt-aad 안에서 직접 그립니다(6WA·6WB). CarPlay HUD 고급설정이 없어도 됩니다. '릴리스 불러오기'로 버전을 받고 고르세요."));
        root.add(sub("소스: 기존 = 지금까지의 AA HUD, Wide View = CarPlay HUD Wide View 그림(교차로 뷰·공조·무경로 차)의 Android Auto 판. "
                + "같은 메뉴('AA HUD 고급설정')·같은 자리에 설치되어 둘 중 하나만 들어갑니다(다른 쪽을 설치하면 바뀜)."));
        JPanel nsRow = row();
        rbNahOld = radio("기존");
        rbNahWide = radio("Wide View");
        ButtonGroup nsg = new ButtonGroup();
        nsg.add(rbNahOld); nsg.add(rbNahWide);
        rbNahWide.setSelected(true);   // 12/20: Android Auto HUD 는 Wide View 만
        rbNahOld.setVisible(false);
        java.awt.event.ActionListener nsReset = e -> { nahReleases = new ArrayList<>(); if (nahReleaseCombo != null) { nahReleaseCombo.removeAllItems(); nahReleaseCombo.addItem("(릴리스 불러오기를 누르세요)"); } };
        rbNahOld.addActionListener(nsReset); rbNahWide.addActionListener(nsReset);
        nsRow.add(rbNahOld); nsRow.add(rbNahWide);
        nsRow.add(Box.createHorizontalGlue());
        root.add(nsRow);
        JPanel relRow = row();
        nahReleaseCombo = new JComboBox<>(new String[]{"(릴리스 불러오기를 누르세요)"});
        nahReleaseCombo.setMaximumSize(new Dimension(420, 36));
        nahReleaseCombo.setPreferredSize(new Dimension(420, 34));
        relRow.add(nahReleaseCombo);
        relRow.add(Box.createHorizontalStrut(8));
        relRow.add(button("릴리스 불러오기", BTN, e -> onNahLoadReleases()));
        relRow.add(Box.createHorizontalStrut(6));
        relRow.add(button("미리 받기(캐시)", BTN, e -> onNahPrefetch()));
        relRow.add(Box.createHorizontalGlue());
        root.add(relRow);

        root.add(section("설치 / 제거"));
        JPanel a1 = row();
        a1.add(button("설치", OK, e -> onNahInstall()));
        a1.add(button("상태확인", BTN, e -> onNahStatus()));
        a1.add(button("제거(되돌리기)", WARN, e -> onNahUninstall()));
        a1.add(button("재부팅", ACCENT, e -> onNahReboot()));
        a1.add(Box.createHorizontalGlue());
        root.add(a1);
        JPanel a2 = row();
        a2.add(button("iDrive 메뉴 켜기", BTN, e -> onNahMenuOn()));
        a2.add(button("iDrive 메뉴 끄기", WARN, e -> onNahMenuOff()));
        a2.add(Box.createHorizontalGlue());
        root.add(a2);
        root.add(section("로그 가져오기 (문제 생겼을 때 · AA 화면 읽기 시험)"));
        JPanel a3 = row();
        a3.add(button("① 디버그 로그 켜기", BTN, e -> onNahDebugOn()));
        a3.add(button("② 로그 가져오기(로그 + AA 화면 녹화)", OK, e -> onNahCollectLogs()));
        a3.add(button("디버그 로그 끄기", BTN, e -> onNahDebugOff()));
        a3.add(Box.createHorizontalGlue());
        root.add(a3);
        JPanel a4 = row();
        a4.add(button("AA 화면 전체 녹화 켜기", BTN, e -> nahTask("AA 화면 전체 녹화 켜기", false, x -> x.screenRecordAll(true))));
        a4.add(button("AA 화면 전체 녹화 끄기", BTN, e -> nahTask("AA 화면 전체 녹화 끄기", false, x -> x.screenRecordAll(false))));
        a4.add(Box.createHorizontalGlue());
        root.add(a4);
        root.add(sub("AA 화면 녹화: AA HUD(Wide View 1.2.0~)가 길안내 중 센터 화면을 1초마다 읽어 과속·구간단속 경고를 HUD 에 띄우고, 경고 앞뒤·30초마다 한 장을 "
                + "메모리에 남깁니다(전체 녹화를 켜면 전부, 24 MB 까지). ② 가 로그와 함께 .yuv 파일로 받습니다 — 둘 다 채팅에 올려주세요."));
        root.add(sub("① 을 누르고 Android Auto 로 연결해 길안내를 켠 뒤 문제 장면을 재현하고, 재부팅하기 전에 ② 를 누르세요. 설치 상태·nbt-aad.env·설정값·길안내 기록·로그(HUD 서비스 로그 포함)를 "
                + "한 파일로 다운로드 폴더에 저장합니다(읽기만 함). 로그는 메모리에 있어 재부팅하면 지워집니다."));
        // 2026-12-17: 차선 칸·거리 바·단속 카메라·색 번호 실험 버튼 삭제
        root.add(section("CarPlay HUD 설정 가져오기"));
        root.add(sub("CarPlay HUD 도 쓴다면 그쪽 메뉴 설정을 Android Auto HUD 로 그대로 복사합니다(2초 안에 반영)."));
        JPanel x1 = row();
        x1.add(button("CarPlay HUD 설정 가져오기", OK, e -> onNahCopyCp()));
        x1.add(Box.createHorizontalGlue());
        root.add(x1);
        root.add(sub("'설치'하고 재부팅하면 HUD 그리기와 함께 Connected 메뉴 'AA HUD 고급설정'이 생깁니다. 메뉴만 빼려면 'iDrive 메뉴 끄기', 다시 넣으려면 'iDrive 메뉴 켜기'. "
                + "Android Auto 가 안 켜지거나 화면이 반복해서 꺼졌다 켜지면 '제거'를 누르세요."));
        root.add(sub("수동 시작·자동시작 모두 동작합니다. "
                + "iDrive 의 Android Auto 설정에서 'Turn arrows in cluster/HUD' 는 꺼 두세요(원작자 HUD 그리기와 겹치지 않게)."));

        // 2026-12-17: 홈 화면 타일 따로 시험·설치 칸 삭제 (타일은 위의 Android Auto HUD 설치·제거 때 같이 설치·제거됨)

        root.add(section("다른 기능과 함께 쓰기"));
        root.add(sub("· NBT-AAD(Android Auto 탭): 파일을 바꾸지 않고 NBT-AAD 설정 파일(nbt-aad.env)에 두 줄만 넣었다 뺍니다. "
                + "NBT-AAD 를 업데이트해도 유지되고, 수동 설치·NBTApps 설치 모두 됩니다."));
        root.add(sub("· CarPlay HUD 고급설정: 아무 파일도 공유하지 않습니다. 메뉴 옵션은 같고, 처음 설치할 때 CarPlay 쪽 설정값으로 시작한 뒤 'AA HUD 고급설정'에 따로 저장됩니다. "
                + "CarPlay 로 연결하면 CarPlay 안내, Android Auto 로 연결하면 AA 안내가 나옵니다."));
        root.add(sub("· 둘은 서로 의존하지 않아 어느 쪽을 먼저 설치·제거해도 됩니다. iDrive6 는 차가 앱(A4A) 코딩돼 있어야 Connected 메뉴가 보입니다(CarPlay HUD 고급설정과 같음)."));
        root.add(sub("· 크레딧: Android Auto 코어 NBT-AAD (c) 2026 nanaisu (Sq00ky) · PolyForm Noncommercial 1.0.0 (무료·판매 금지). shim(libaahud.so)은 미니 커스텀 자작 코드입니다."));
    }

    /** Android Auto HUD 소스: 기존(nbt-aahud) / Wide View. */
    private Ota.Source nahSource() { return rbNahWide != null && rbNahWide.isSelected() ? Ota.Source.NBTAAHUD_WIDE : Ota.Source.NBTAAHUD; }

    private void onNahLoadReleases() {
        if (busy) return;
        bg("Android Auto HUD 릴리스", () -> {
            Ota.Source src = nahSource();
            log("· Android Auto HUD 릴리스 (" + (src == Ota.Source.NBTAAHUD_WIDE ? "Wide View, aawide-*" : "nbt-aahud-*") + ")");
            List<Ota.Release> rs = Ota.listLatestOnly(src, this::log);
            this.nahReleases = rs;
            SwingUtilities.invokeLater(() -> {
                nahReleaseCombo.removeAllItems();
                if (rs.isEmpty()) nahReleaseCombo.addItem(src == Ota.Source.NBTAAHUD_WIDE ? "(Wide View 릴리스 아직 없음)" : "(릴리스 없음)");
                else for (int i = 0; i < rs.size(); i++) nahReleaseCombo.addItem(rs.get(i).label() + (i == 0 ? "  (최신)" : ""));
            });
        });
    }

    private java.io.File ensureNahPayload() throws Exception {
        Ota.Release r = Ota.pickOrLatest(nahReleases, nahReleaseCombo != null ? nahReleaseCombo.getSelectedIndex() : -1, nahSource(), this::log);
        java.io.File d = com.evo6.minihud.core.NbtAaHudPayload.ensure(r, cacheDir(), this::log);
        nahDir = d;
        return d;
    }

    private void onNahPrefetch() {
        if (busy) return;
        bg("Android Auto HUD 미리받기", () -> {
            ensureNahPayload();
            log("· 미리 받기 완료 — 이제 인터넷 없이도 설치할 수 있습니다.");
        });
    }

    /** 상태확인·제거·메뉴 끄기: 고른 버전을 못 받으면(인터넷 없음) 받아 둔 버전 중 최신으로 한다. */
    private java.io.File ensureNahPayloadOrCached() throws Exception {
        try { return ensureNahPayload(); }
        catch (Exception e) {
            java.io.File c = com.evo6.minihud.core.NbtAaHudPayload.latestCached(cacheDir(), nahSource().tagPrefix);
            if (c == null) throw new Exception(e.getMessage() + " — 받아 둔 버전도 없습니다. 인터넷에 연결한 상태에서 '미리 받기'를 먼저 누르세요.");
            log("· 고른 버전을 받지 못해(" + e.getMessage() + ") 받아 둔 버전으로 진행합니다: " + c.getParentFile().getParentFile().getName().replace("NBTAAHUD_", ""));
            nahDir = c;
            return c;
        }
    }

    private interface NahJob { void run(com.evo6.minihud.core.NbtAaHudInstallEngine e) throws Exception; }

    /** needPayload: 설치·제거·상태는 payload(install.sh)가 필요 — 먼저 받아 두고 그 폴더로 엔진을 만든다. */
    private void nahTask(String what, boolean needPayload, NahJob job) { nahTask(what, needPayload, false, job); }

    private void nahTask(String what, boolean needPayload, boolean cachedOk, NahJob job) {
        huTask(what, needPayload ? (cachedOk ? this::ensureNahPayloadOrCached : this::ensureNahPayload) : null, KIND_EVO,
                h -> new com.evo6.minihud.core.NbtAaHudInstallEngine(h, needPayload ? nahDir : null, this::log), job::run);
    }

    private void onNahInstall() {
        pickTileThen((own, factory) -> nahTask("Android Auto HUD 설치", true, e -> {
            e.ownImages = own;
            e.factoryImages = factory;
            e.install();
        }));
    }

    // ===================== 홈 화면 타일 그림 고르기 (AA HUD 설치 전·타일 카드) =====================
    // 기본 아이콘 / 앱에 들어 있는 그림(jar 의 /tile-images/index.txt 에 적힌 zip — 빌드가 installer/app/src/main/assets/tile-images 에서 넣음) /
    // 저장해 둔 내 그림(~/.minihud) / 내 그림 zip 고르기 / 순정 그대로.
    private interface TilePicked { void run(java.io.File own, boolean factory); }

    private static java.io.File tileSavedZip() { return new java.io.File(System.getProperty("user.home"), ".minihud/tile-own-images.zip"); }

    private void pickTileThen(TilePicked k) {
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<Runnable> acts = new java.util.ArrayList<>();
        labels.add("기본 아이콘 (설치 파일 그림)");
        acts.add(() -> k.run(null, false));
        try (java.io.InputStream ix = DesktopMain.class.getResourceAsStream("/tile-images/index.txt")) {
            if (ix != null)
                for (String n : new String(ix.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\\R")) {
                    if (!n.toLowerCase().endsWith(".zip")) continue;
                    labels.add("앱에 들어 있는 그림: " + n.substring(0, n.length() - 4));
                    acts.add(() -> {
                        try (java.io.InputStream in = DesktopMain.class.getResourceAsStream("/tile-images/" + n)) {
                            if (in == null) throw new java.io.IOException("없음");
                            java.io.File f = java.io.File.createTempFile("tile-bundled", ".zip");
                            java.nio.file.Files.copy(in, f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                            k.run(f, false);
                        } catch (java.io.IOException e) { log("· 앱에 들어 있는 그림을 꺼내지 못했습니다: " + e.getMessage()); }
                    });
                }
        } catch (java.io.IOException ignored) { }
        java.io.File saved = tileSavedZip();
        if (saved.isFile()) {
            labels.add("저장해 둔 내 그림: " + java.util.prefs.Preferences.userNodeForPackage(DesktopMain.class).get("tile_own_name", "내 그림"));
            acts.add(() -> k.run(saved, false));
        }
        labels.add("내 그림 zip 고르기… (이 PC 에 저장)");
        acts.add(() -> {
            JFileChooser fc = new JFileChooser();
            fc.setDialogTitle("타일 그림 zip 고르기 (mini/… 경로의 PNG)");
            if (fc.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
            try {
                saved.getParentFile().mkdirs();
                java.nio.file.Files.copy(fc.getSelectedFile().toPath(), saved.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                String nm = fc.getSelectedFile().getName().replaceAll("(?i)\\.zip$", "");
                java.util.prefs.Preferences.userNodeForPackage(DesktopMain.class).put("tile_own_name", nm);
                log("· 타일 그림 '" + nm + "' 을 이 PC 에 저장했습니다(다음부터 목록에 나옴).");
                k.run(saved, false);
            } catch (java.io.IOException e) { log("· 고른 파일을 저장하지 못했습니다: " + e.getMessage()); }
        });
        labels.add("순정 그림 그대로 (이름만 Android Auto)");
        acts.add(() -> k.run(null, true));
        Object pick = JOptionPane.showInputDialog(frame, "홈 화면 Android Auto 타일 그림", "타일 그림", JOptionPane.QUESTION_MESSAGE,
                null, labels.toArray(), labels.get(0));
        if (pick != null) acts.get(labels.indexOf(pick)).run();
    }

    private void onNahUninstall() { nahTask("Android Auto HUD 제거", true, true, e -> e.uninstall()); }

    private void onNahReboot() { nahTask("Android Auto HUD 재부팅", false, e -> e.reboot()); }

    private void onNahMenuOn() { nahTask("AA HUD iDrive 메뉴 켜기", true, e -> e.menuOn()); }

    private void onNahMenuOff() { nahTask("AA HUD iDrive 메뉴 끄기", true, true, e -> e.menuOff()); }

    private void onNahCopyCp() {
        huTask("CarPlay HUD 설정 → AA HUD", null, KIND_EVO, h -> new com.evo6.minihud.core.HudLayoutEngine(h, this::log, com.evo6.minihud.core.HudLayoutEngine.AA_DIR), e -> {
            int n = e.copySwitchesFrom(com.evo6.minihud.core.HudLayoutEngine.DIR);
            log("· CarPlay HUD 고급설정의 스위치 " + n + "개를 AA HUD 로 복사했습니다(2초 안에 반영).");
            log("· AA HUD: " + e.experimentalStatus());
        });
    }

    private void onNahDebugOn() { nahTask("AA HUD 디버그 로그 켜기", false, e -> e.debugOn()); }

    private void onNahDebugOff() { nahTask("AA HUD 디버그 로그 끄기", false, e -> e.debugOff()); }

    private void onNahCollectLogs() {
        nahTask("AA HUD 로그 수집", false, e -> {
            log("· Android Auto HUD 로그 수집 중… (읽기만 함, 몇 초~1분)");
            String s = e.collectLogs();
            String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date());
            File f = new File(downloadsDir(), "aa-hud-log-" + stamp + ".txt");
            java.nio.file.Files.write(f.toPath(), s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            log("· AA HUD 로그 저장 (" + String.format("%,d", s.length()) + "자): " + f.getAbsolutePath());
            byte[] scr = e.fetchScreenRecording();
            if (scr != null) {
                File v = new File(downloadsDir(), "aa-hud-screen-" + stamp + ".yuv");
                java.nio.file.Files.write(v.toPath(), scr);
                log("· AA 화면 녹화 저장: " + v.getAbsolutePath());
            } else log("· AA 화면 녹화: 없음(AA HUD 1.2.0 이상 + Android Auto 길안내 중에 생김)");
            log("· 이 파일들을 채팅에 올려주세요.");
        });
    }

    private void onNahStatus() {
        nahTask("Android Auto HUD 상태", true, true, e -> {
            log("· Android Auto HUD 상태:");
            for (String ln : e.status().split("\n")) if (!ln.isEmpty()) log("  │ " + ln);
        });
    }

    // ------------------------------------------------------------------ iDrive 게이지 탭 (ID6 Apps, NBT Evo)

    private void buildGaugePane(JPanel root) {
        root.add(section("설치할 패키지"));
        root.add(sub("MINI 한글 커스텀(게이지 4종: 실시간 게이지·변속 게이지·런치/가속 타이머·엔진 고장 코드 + 엠비언트 조명 — gauge-v33 부터)(바탕·칸 투명) '릴리스 불러오기'로 버전을 받으세요."));
        JPanel srcRow = row();
        rbGaugeKo = radio("MINI 한글 (게이지 4종 + 엠비언트)");
        rbGaugeUpstream = radio("원작자 전체 (영문)");
        rbGaugeBmw = radio("BMW용 — BMW APPS (F바디 10.25인치, 시험판)");   // 1/2 (사용자: "iDrive 게이지 탭에 BMW용을 추가, 선택하게")
        ButtonGroup gg = new ButtonGroup();
        gg.add(rbGaugeKo); gg.add(rbGaugeUpstream); gg.add(rbGaugeBmw);
        rbGaugeKo.setSelected(true);
        rbGaugeUpstream.setVisible(false);   // 12/20: iDrive 게이지는 MINI 한글 커스텀만
        // 소스를 바꾸면 그 소스의 릴리스를 다시 불러온다(각자의 릴리스).
        java.awt.event.ItemListener gl = e -> {
            if (e.getStateChange() != java.awt.event.ItemEvent.SELECTED) return;
            showGaugeReleases();   // 캐시만 표시(네트워크 X). 없으면 '불러오기' 안내 → 버튼으로 받는다.
        };
        rbGaugeKo.addItemListener(gl); rbGaugeUpstream.addItemListener(gl); rbGaugeBmw.addItemListener(gl);
        srcRow.add(rbGaugeKo); srcRow.add(rbGaugeBmw); srcRow.add(rbGaugeUpstream);
        srcRow.add(Box.createHorizontalGlue());
        root.add(srcRow);
        JPanel relRow = row();
        gaugeReleaseCombo = new JComboBox<>(new String[]{"(릴리스 불러오기를 누르세요)"});
        gaugeReleaseCombo.setMaximumSize(new Dimension(420, 36));
        gaugeReleaseCombo.setPreferredSize(new Dimension(420, 34));
        btnGaugeLoad = button("릴리스 불러오기", BTN, e -> onGaugeLoadReleases());
        btnGaugePrefetch = button("미리 받기(캐시)", BTN, e -> onGaugePrefetch());
        relRow.add(gaugeReleaseCombo);
        relRow.add(Box.createHorizontalStrut(8));
        relRow.add(btnGaugeLoad);
        relRow.add(Box.createHorizontalStrut(6));
        relRow.add(btnGaugePrefetch);
        relRow.add(Box.createHorizontalGlue());
        root.add(relRow);
        root.add(sub("인터넷 될 때 미리 받아두면 차에서 인터넷 없이도 설치됩니다. zip 은 GitHub SHA-256 과 패키지 SHA256SUMS 로 검증합니다."));

        root.add(section("동작"));
        JPanel actions = row();
        btnGaugeInstall = button("게이지 설치", OK, e -> onGaugeInstall());
        btnGaugeRestart = button("HMI 리셋", ACCENT, e -> onGaugeRestart());
        btnGaugeUninstall = button("되돌리기", WARN, e -> onGaugeUninstall());
        btnGaugeStatus = button("상태확인", BTN, e -> onGaugeStatus());
        btnGaugeDiag = button("게이지 진단", BTN, e -> onGaugeDiagnose());
        actions.add(btnGaugeInstall); actions.add(btnGaugeRestart);
        actions.add(btnGaugeUninstall); actions.add(btnGaugeStatus);
        actions.add(btnGaugeDiag);
        actions.add(button("풀스크린 기록 받기", BTN, e -> onGaugeFsLogs()));
        actions.add(button("테마 파일 받기", BTN, e -> onGaugeTheme()));
        actions.add(Box.createHorizontalGlue());
        root.add(actions);
        // 12/20: 한 줄에 다 넣어 창 오른쪽으로 잘리던 것 → 엔진 맞추기·엠비언트 조사는 줄을 나눔(엔진 버튼은 짧은 이름 + 풍선 도움말)
        root.add(section("엔진에 맞추기"));
        JPanel engines = row();
        for (String[] en : com.evo6.minihud.core.GaugeInstallEngine.ENGINES) {
            final String code = en[0];
            int cut = en[1].indexOf(" (");
            JButton b = button(cut > 0 ? en[1].substring(0, cut) : en[1], BTN, e -> gaugeEngine(code));
            b.setToolTipText(en[1]);
            engines.add(b);
        }
        engines.add(Box.createHorizontalGlue());
        root.add(engines);
        root.add(sub("· 차 엔진을 고르면 부스트 막대 끝값과 변속 알림 RPM 을 맞춥니다(마우스를 올리면 값이 보임). 'HMI 리셋' 뒤에 반영."));
        // 12/30 (사용자: "bdc 엠비언트 조사 쪽은 없애줄래"): 게이트웨이 주소 칸과 BDC·엠비언트 조사 버튼들을 화면에서 뺌
        root.add(sub("· '게이지 진단'은 값이 안 뜰 때 쓰세요. 컬렉터를 잠깐 돌려 미니 DME 응답(값/NRC)을 로그로 뽑아 Downloads 에 저장합니다. 엔진 켠 상태에서 누르고, 저장된 로그를 채팅에 올려주세요."));
        root.add(sub("설치 후 'HMI 리셋'을 눌러야 iDrive 메뉴(차량 정보)에 앱이 나타납니다. 재부팅/시동 끄기가 아니라 HMI 앱만 다시 뜹니다(appreset)."));

        root.add(section("알아둘 것"));
        root.add(sub("· BMW/MINI NBT Evo(QNX, hu-omap/hu-jacinto) 전용. 플러그인은 /var/opt/hmi/data/ID5/Plugins 에 설치됩니다. 연결은 위 공통 영역(169.254.199.99)을 씁니다."));
        root.add(sub("· OBD 동글 없이 헤드유닛 내부 HSFZ/UDS(service 22)로 읽습니다. 표준 OBD PID 는 어느 엔진이든 맞고, 일부 BMW 전용 DID 는 MINI(B38/B46/B48)에서 다를 수 있어 차에서 확인이 필요합니다."));
        root.add(sub("· 각 게이지는 화면에 떠 있을 때만 진단을 읽고, 빠져나오면 멈춥니다. 센터 화면 한글 표시는 헤드유닛에 한글 폰트가 있어야 합니다."));
        root.add(sub("· 크레딧: ID6 Apps (inotbarnacle/ID6_apps_prerelease), MIT. 한글 커스텀은 화면 XML·이미지를 MINI GP 스타일로 변경(프로그램 동일). 설치 때 차에 설정이 없으면 MINI 기본값(bar·km/h·°C 등)을 씀."));
    }

    /** 선택된 소스: 원작자(inotbarnacle 릴리스 직접) vs MINI 한글 커스텀(우리 gauge- 릴리스). */
    private Ota.Source gaugeSource() {
        if (rbGaugeBmw != null && rbGaugeBmw.isSelected()) return Ota.Source.GAUGE_BMW;
        return (rbGaugeUpstream != null && rbGaugeUpstream.isSelected()) ? Ota.Source.GAUGE_UP : Ota.Source.GAUGE_KO;
    }

    private List<Ota.Release> gaugeCache(Ota.Source src) {
        return src == Ota.Source.GAUGE_UP ? gaugeReleasesUp : src == Ota.Source.GAUGE_BMW ? gaugeReleasesBmw : gaugeReleasesKo;
    }

    /** 현재 소스의 캐시 목록을 콤보에 표시(네트워크 없음). */
    private void showGaugeReleases() {
        boolean up = gaugeSource() == Ota.Source.GAUGE_UP;
        List<Ota.Release> rs = gaugeCache(gaugeSource());
        SwingUtilities.invokeLater(() -> {
            gaugeReleaseCombo.removeAllItems();
            if (rs.isEmpty()) gaugeReleaseCombo.addItem("(릴리스 불러오기를 누르세요)");
            else for (int i = 0; i < rs.size(); i++) gaugeReleaseCombo.addItem(rs.get(i).label() + (i == 0 ? "  (최신)" : ""));
        });
    }

    /** 릴리스 목록 조회는 읽기 전용이라 busy 와 무관하게 별도 스레드로(토글/탭 전환 시 항상 로드됨). */
    private void onGaugeLoadReleases() {
        final Ota.Source src = gaugeSource();
        final boolean up = src == Ota.Source.GAUGE_UP;
        new Thread(() -> {
            try {
                log(up ? "· 원작자 릴리스 (inotbarnacle/ID6_apps_prerelease)"
                       : src == Ota.Source.GAUGE_BMW ? "· BMW APPS 릴리스 (" + Ota.OWNER + "/" + Ota.BMW_APPS_REPO + ", 태그 gauge-)"
                       : "· MINI 한글 커스텀 릴리스 (" + Ota.OWNER + "/" + Ota.IDRIVE_DECK_REPO + ", 태그 gauge-)");
                List<Ota.Release> rs = Ota.listLatestOnly(src, this::log);
                if (up) gaugeReleasesUp = rs; else if (src == Ota.Source.GAUGE_BMW) gaugeReleasesBmw = rs; else gaugeReleasesKo = rs;
                if (gaugeSource() == src) showGaugeReleases();
            } catch (Exception e) {
                log("· 게이지 릴리스 불러오기 실패: " + e.getMessage());
            }
        }, "gauge-releases").start();
    }

    private com.evo6.minihud.core.GaugePayload ensureGaugePayload() throws Exception {
        Ota.Source src = gaugeSource();
        Ota.Release r = Ota.pickOrLatest(gaugeCache(src), gaugeReleaseCombo != null ? gaugeReleaseCombo.getSelectedIndex() : -1, src, this::log);
        java.io.File cache = cacheDir();
        if (src == Ota.Source.GAUGE_UP) {
            log("· 패키지: 원작자 전체(영문)");
            return com.evo6.minihud.core.GaugePayload.ensureUpstream(r, cache, this::log);
        }
        final boolean bmw = src == Ota.Source.GAUGE_BMW;
        log(bmw ? "· 패키지: BMW용 BMW APPS (F바디 10.25인치, 시험판)" : "· 패키지: MINI 한글 커스텀");
        Ota.Asset a = com.evo6.minihud.core.GaugePayload.pickByName(r, bmw ? com.evo6.minihud.core.GaugePayload.ASSET_BMW : com.evo6.minihud.core.GaugePayload.ASSET_KO);
        if (a == null) a = com.evo6.minihud.core.GaugePayload.pickZip(r);
        return com.evo6.minihud.core.GaugePayload.ensure(r, a, cache, this::log);
    }

    private void onGaugePrefetch() {
        if (busy) return;
        bg("게이지 미리받기", () -> { ensureGaugePayload(); log("· 미리 받기 완료 — 이제 인터넷 없이도 설치할 수 있습니다."); });
    }

    private interface GaugeJob { void run(com.evo6.minihud.core.GaugeInstallEngine e) throws Exception; }

    private void gaugeTask(String what, boolean needPayloadFirst, GaugeJob job) {
        huTask(what, needPayloadFirst ? this::ensureGaugePayload : null, KIND_EVO, h -> new com.evo6.minihud.core.GaugeInstallEngine(h, this::log), job::run);
    }

    private void onGaugeInstall() {
        if (!ck1.isSelected() || !ck2.isSelected()) { log("· 시작 전 확인 두 항목에 모두 체크하세요."); return; }
        final boolean plain = gaugeSource() == Ota.Source.GAUGE_UP || gaugeSource() == Ota.Source.GAUGE_BMW;   // BMW용에는 테마가 없다
        final java.util.Set<String> themes = plain ? null : askGaugeThemes();
        if (!plain && themes == null) { log("· 설치를 취소했습니다."); return; }
        gaugeTask("게이지 설치", true, e -> e.install(ensureGaugePayload(), null, themes));
    }

    /** 12/31: 설치할 iDrive 화면 테마를 고르게 한다(테마 하나에 약 4 MB). 마지막에 고른 것을 기억. 취소하면 null. */
    private java.util.Set<String> askGaugeThemes() {
        java.util.prefs.Preferences p = java.util.prefs.Preferences.userRoot().node("minihud-installer");
        java.util.Set<String> last = new java.util.HashSet<>(java.util.Arrays.asList(p.get("gauge_themes", "").split(",")));
        JPanel panel = new JPanel(); panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.add(new JLabel("<html>설치할 iDrive 화면 테마를 고르세요 (MINI APPS 의 '테마' 화면에서 쓰는 것).<br>"
                + "테마 하나에 약 4 MB 라 고른 만큼 설치 시간이 늘어납니다. 고르지 않은 테마는 차에서 지웁니다.<br>"
                + "테마가 없는 판(0.9.16 이하)을 설치할 때는 상관없습니다. 그림: 왼쪽 일반 바탕, 오른쪽 스포츠 바탕.<br>&nbsp;</html>"));
        java.util.List<JCheckBox> boxes = new java.util.ArrayList<>();
        for (String[] t : com.evo6.minihud.core.GaugePayload.THEMES) {
            JCheckBox cb = new JCheckBox(t[1], last.contains(t[0])); boxes.add(cb);
            JPanel row = new JPanel(new BorderLayout(10, 0)); row.setAlignmentX(Component.LEFT_ALIGNMENT);
            row.setBorder(BorderFactory.createEmptyBorder(3, 0, 3, 0));
            cb.setPreferredSize(new Dimension(170, 90)); row.add(cb, BorderLayout.WEST);
            // 12/31 (사용자: "설치할 때 앱에서 테마를 보여 주게"): 왼쪽 일반 바탕, 오른쪽 스포츠 바탕
            try (java.io.InputStream in = DesktopMain.class.getResourceAsStream("/theme-previews/" + t[0] + ".jpg")) {
                if (in != null) {
                    JLabel pic = new JLabel(new ImageIcon(javax.imageio.ImageIO.read(in)));
                    pic.addMouseListener(new java.awt.event.MouseAdapter() { @Override public void mouseClicked(java.awt.event.MouseEvent e) { cb.setSelected(!cb.isSelected()); } });
                    row.add(pic, BorderLayout.CENTER);
                }
            } catch (java.io.IOException | RuntimeException ignored) {}
            panel.add(row);
        }
        if (JOptionPane.showConfirmDialog(frame, panel, "설치할 테마 고르기", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return null;
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (int i = 0; i < boxes.size(); i++) if (boxes.get(i).isSelected()) out.add(com.evo6.minihud.core.GaugePayload.THEMES[i][0]);
        p.put("gauge_themes", String.join(",", out));
        return out;
    }

    private void onGaugeRestart() { gaugeTask("HMI 리셋", false, e -> e.restartHmi()); }

    private void onGaugeUninstall() { gaugeTask("게이지 되돌리기", false, e -> e.uninstall(null)); }

    private void onGaugeStatus() {
        gaugeTask("게이지 상태", false, e -> {
            log("· 게이지 상태:");
            for (String ln : e.status().split("\n")) if (!ln.isEmpty()) log("  │ " + ln);
        });
    }

    private void gaugeEngine(String code) { gaugeTask("엔진 설정", false, e -> e.setEngine(code)); }

    /** 12/30: MINI APPS 풀스크린 시험판의 기록 세 개(창·타이어·정비/기어)를 한 파일로. 읽기만. */
    private void onGaugeFsLogs() {
        gaugeTask("풀스크린 기록 받기", false, e -> {
            log("· 풀스크린 기록 받는 중…");
            String t = e.fullscreenLogs();
            File f = new File(downloadsDir(), "mini-apps-fullscreen-" + System.currentTimeMillis() + ".log");
            try (java.io.OutputStream os = new java.io.FileOutputStream(f)) {
                os.write(t.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            log("· 풀스크린 기록 저장됨: " + f.getAbsolutePath());
            log("· 이 파일을 채팅에 올려주세요.");
        });
    }

    private void onGaugeTheme() {
        gaugeTask("테마 파일 받기", false, e -> {
            log("· iDrive 화면 테마 파일 받는 중… (읽기만 함, 1~3분)");
            long stamp = System.currentTimeMillis();
            File f = new File(downloadsDir(), "mini-theme-list-" + stamp + ".txt");
            try (java.io.OutputStream os = new java.io.FileOutputStream(f)) {
                os.write(e.themeListing().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            log("· 테마 목록 저장: " + f.getAbsolutePath());
            byte[] tar = e.themeFiles();
            if (tar != null) {
                File t = new File(downloadsDir(), "mini-theme-" + stamp + ".tar");
                try (java.io.OutputStream os = new java.io.FileOutputStream(t)) { os.write(tar); }
                log("· 테마 파일 묶음 저장: " + t.getAbsolutePath());
            } else log("· 테마 파일 묶음: 못 만듦(헤드유닛에 묶음 도구가 없음)");
            byte[] bg = e.themeBackground();   // 12/30: 바탕 그림 원본(라운지·스포츠)과 그 설정 — 테마를 만들 때 쓸 자료
            if (bg != null) {
                File b = new File(downloadsDir(), "mini-theme-background-" + stamp + ".zip");
                try (java.io.OutputStream os = new java.io.FileOutputStream(b)) { os.write(bg); }
                log("· 테마 바탕 저장: " + b.getAbsolutePath());
            } else log("· 테마 바탕: 못 받음");
            byte[] mm = e.themeMainMenu();     // 12/31 17:30: 가운데 틀 뒤의 둥근 원과 앨범아트 쪽 그림
            if (mm != null) {
                File b4 = new File(downloadsDir(), "mini-theme-mainmenu-" + stamp + ".zip");
                try (java.io.OutputStream os = new java.io.FileOutputStream(b4)) { os.write(mm); }
                log("· 메인 화면 원 · 앨범아트 저장: " + b4.getAbsolutePath());
            } else log("· 메인 화면 원 · 앨범아트: 못 받음");
            byte[] ic = e.themeIcons();
            if (ic != null) {
                File b2 = new File(downloadsDir(), "mini-theme-icons-" + stamp + ".zip");
                try (java.io.OutputStream os = new java.io.FileOutputStream(b2)) { os.write(ic); }
                log("· 테마 아이콘 저장: " + b2.getAbsolutePath());
            } else log("· 테마 아이콘: 못 받음");
            byte[] co = e.themeColours();      // 12/31: 색 등록표·상수표·변형표 — 커서·패널 색이 어디 있는지 보려고
            if (co != null) {
                File b3 = new File(downloadsDir(), "mini-theme-colours-" + stamp + ".zip");
                try (java.io.OutputStream os = new java.io.FileOutputStream(b3)) { os.write(co); }
                log("· 테마 색 표 저장: " + b3.getAbsolutePath());
            } else log("· 테마 색 표: 못 받음");
            log("· 이 파일들을 채팅에 올려주세요.");
        });
    }

    private void onGaugeDiagnose() {
        gaugeTask("게이지 진단", false, e -> {
            String diag = e.diagnose();
            File f = new File(downloadsDir(), "gauge-diag-" + System.currentTimeMillis() + ".log");
            try (java.io.OutputStream os = new java.io.FileOutputStream(f)) {
                os.write(diag.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            log("· 진단 로그 저장됨: " + f.getAbsolutePath());
            log("· 이 파일을 채팅에 올려주세요 — 게이트웨이를 찾았는지, 컬렉터가 값을 받는지 봅니다.");
        });
    }

    private static final String SUB_NBT = "구형 BMW NBT(2013–2016)에 유선 Android Auto · CarPlay(JayJay3071)를 설치합니다. NBT Evo 미지원.";

    private void buildNbtPane(JPanel root) {
        root.add(section("NBT AA/CP 버전 (JayJay3071)"));
        root.add(sub("'릴리스 불러오기'로 버전 목록을 받고 버전을 고르세요. 맨 위가 최신이고, [프리릴리스]는 시험판입니다. 설치는 그 버전의 Python 패키지(…Python….zip)를 씁니다."));
        JPanel relRow = row();
        nbtReleaseCombo = new JComboBox<>(new String[]{"(릴리스 불러오기를 누르세요)"});
        nbtReleaseCombo.setMaximumSize(new Dimension(420, 36));
        nbtReleaseCombo.setPreferredSize(new Dimension(420, 34));
        btnNbtLoad = button("릴리스 불러오기", BTN, e -> onNbtLoadReleases());
        btnNbtPrefetch = button("미리 받기(캐시)", BTN, e -> onNbtPrefetch());
        relRow.add(nbtReleaseCombo);
        relRow.add(Box.createHorizontalStrut(8));
        relRow.add(btnNbtLoad);
        relRow.add(Box.createHorizontalStrut(6));
        relRow.add(btnNbtPrefetch);
        relRow.add(Box.createHorizontalGlue());
        root.add(relRow);

        root.add(section("게이트웨이 (NBT 재시작용)"));
        root.add(sub("NBT 재시작은 차량 게이트웨이(ZGW)를 거쳐 보냅니다. 비워두면 설치·재시작 때 자동으로 찾습니다(유선 ENET). 못 찾으면 ISTA·E-Sys 등에 나오는 주소를 넣으세요."));
        JPanel gwRow = row();
        nbtGatewayField = new JTextField(java.util.prefs.Preferences.userRoot().node("minihud-installer").get("nbt_gateway", ""), 16);
        nbtGatewayField.setMaximumSize(new Dimension(200, 34));
        btnNbtGwSearch = button("찾기", BTN, e -> onNbtGatewaySearch());
        gwRow.add(nbtGatewayField);
        gwRow.add(Box.createHorizontalStrut(8));
        gwRow.add(btnNbtGwSearch);
        gwRow.add(Box.createHorizontalGlue());
        root.add(gwRow);

        root.add(section("동작"));
        JPanel actions = row();
        btnNbtInstall = button("NBT 설치", OK, e -> onNbtInstall());
        btnNbtRestart = button("NBT 재시작", ACCENT, e -> onNbtRestart());
        btnNbtUninstall = button("되돌리기", WARN, e -> onNbtUninstall());
        btnNbtStatus = button("상태확인", BTN, e -> onNbtStatus());
        actions.add(btnNbtInstall); actions.add(btnNbtRestart); actions.add(btnNbtUninstall); actions.add(btnNbtStatus);
        actions.add(Box.createHorizontalGlue());
        root.add(actions);
        root.add(sub("설치 후 'NBT 재시작'을 해야 Multimedia → Android Auto / CarPlay 메뉴가 나타납니다. 재시작은 설치된 패키지의 nbt_reset 으로 게이트웨이를 거쳐 보냅니다(헤드유닛을 끄는 명령은 절대 쓰지 않음 — 부팅이 잠길 수 있음)."));

        root.add(section("알아둘 것"));
        root.add(sub("· 구형 BMW NBT(2013–2016, CIC 다음 세대) 용 유선 Android Auto · 유선 CarPlay 입니다. NBT Evo 에는 설치하지 않습니다(연결하면 확인 후 중단) — MINI 의 NBT Evo 에는 앞의 두 탭을 쓰세요."));
        root.add(sub("· 헤드유닛 SSH root 접속이 먼저 열려 있어야 합니다(개발자 안내: FeatureInstaller). 기본 주소 169.254.199.99, 유선 ENET 연결 권장."));
        root.add(sub("· 개발자 설치 프로그램(nbt_aa_installer.py)과 같은 파일을 같은 방법으로 씁니다. 건드리는 곳은 /var/opt/hmi/data/rw 의 NbtAndroidAutoRT · Plugins/NbtAndroidAuto 두 폴더뿐이고, 제거하면 그 둘만 지웁니다."));
        root.add(sub("· 소리는 폰을 블루투스로도 연결해야 나옵니다(아이폰은 차에서 '오디오'만 켜기). NBT 시계가 틀리면 Android Auto 연결이 끊깁니다."));
        root.add(sub("· 시험 단계(프리릴리스)이며 개발자 차량 몇 대에서만 확인됐습니다. github.com/JayJay3071/nbt-android-auto 를 꼭 읽으세요."));
        root.add(sub("· 크레딧: Android Auto 코어 NBT-AAD (c) 2026 nanaisu · 선명한 화면/하드웨어 디코딩(nbt_decoder), CarPlay(nbt_carplay), 헤드유닛 리셋(nbt_reset) Copyright (c) 2026 Valentin Radu &lt;valentin.radu@valinet.ro&gt; · 소스: https://github.com/JayJay3071/nbt-android-auto · 바이너리 릴리스는 PolyForm Noncommercial 1.0.0 (무료·판매 금지). 권한 전문은 설치 때 진행 로그에 표시됩니다."));
    }

    private void onNbtLoadReleases() {
        if (busy) return;
        bg("NBT 릴리스", () -> {
            log("· NBT AA/CP 릴리스 (JayJay3071/nbt-android-auto)");
            List<Ota.Release> rs = Ota.listLatestOnly(Ota.Source.NBT_JJ, this::log);
            this.nbtReleases = rs;
            SwingUtilities.invokeLater(() -> {
                nbtReleaseCombo.removeAllItems();
                if (rs.isEmpty()) nbtReleaseCombo.addItem("(릴리스 없음)");
                else for (int i = 0; i < rs.size(); i++) nbtReleaseCombo.addItem(rs.get(i).label() + (i == 0 ? "  (최신)" : ""));
            });
        });
    }

    private NbtPayload ensureNbtPayload() throws Exception {
        Ota.Release r = Ota.pickOrLatest(nbtReleases, nbtReleaseCombo != null ? nbtReleaseCombo.getSelectedIndex() : -1, Ota.Source.NBT_JJ, this::log);
        return NbtPayload.ensure(r, cacheDir(), this::log);
    }

    private void onNbtPrefetch() {
        if (busy) return;
        bg("NBT 미리받기", () -> {
            ensureNbtPayload();
            log("· 미리 받기 완료 — 이제 인터넷 없이도 설치할 수 있습니다.");
        });
    }

    private String nbtGateway() {
        String g = nbtGatewayField.getText().trim();
        java.util.prefs.Preferences.userRoot().node("minihud-installer").put("nbt_gateway", g);
        return g;
    }

    private void onNbtGatewaySearch() {
        if (busy) return;
        String typed = ipField.getText().trim();
        bg("게이트웨이 찾기", () -> {
            String host = typed.isEmpty() ? DesktopNet.HU_LINK_LOCAL_PREFIX + "99" : typed;
            log("· 차량 게이트웨이 찾는 중… (헤드유닛 " + host + " 쪽 네트워크)");
            String g = NbtInstallEngine.findGateway(host, 3000);
            if (g == null) { log("· 게이트웨이를 찾지 못했습니다. 유선 연결·시동을 확인하거나 주소를 직접 넣으세요."); return; }
            log("· 게이트웨이 찾음: " + g);
            SwingUtilities.invokeLater(() -> { nbtGatewayField.setText(g); nbtGateway(); });
        });
    }

    private void onNbtInstall() {
        if (busy) return;
        if (!ck1.isSelected() || !ck2.isSelected()) { log("· 시작 전 확인 두 항목에 모두 체크하세요."); return; }
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        String gw = nbtGateway();
        bg("NBT 설치", () -> {
            NbtPayload p = ensureNbtPayload();
            String ip = resolveIp(typed, port(), pw, true);
            connect(ip, port(), pw);
            new NbtInstallEngine(hu, ip, this::log).install(p, gw);
        });
    }

    private void onNbtRestart() {
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        String gw = nbtGateway();
        bg("NBT 재시작", () -> {
            String ip = resolveIp(typed, port(), pw, true);
            connect(ip, port(), pw);
            new NbtInstallEngine(hu, ip, this::log).restart(gw);
        });
    }

    private void onNbtUninstall() {
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        bg("NBT 되돌리기", () -> {
            String ip = resolveIp(typed, port(), pw, true);
            connect(ip, port(), pw);
            new NbtInstallEngine(hu, ip, this::log).uninstall();
        });
    }

    private void onNbtStatus() {
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        bg("NBT 상태", () -> {
            String ip = resolveIp(typed, port(), pw, true);
            connect(ip, port(), pw);
            log("· NBT AA/CP 상태:");
            for (String ln : new NbtInstallEngine(hu, ip, s -> {}).status().split("\n"))
                if (!ln.isEmpty()) log("  │ " + ln);
        });
    }

    private void buildAaPane(JPanel root) {
        root.add(section("Android Auto 버전 (릴리스)"));
        root.add(sub("소스를 고르고 '릴리스 불러오기'를 누르면 버전 목록이 나옵니다. 맨 위가 최신이고, [프리릴리스]는 시험판입니다."));
        JPanel srcRow = row();
        rbAaOurs = radio("MINI용 커스텀");
        rbAaOfficial = radio("Sq00ky 공식");
        ButtonGroup g = new ButtonGroup();
        g.add(rbAaOurs); g.add(rbAaOfficial);
        rbAaOurs.setSelected(true);
        rbAaOfficial.setVisible(false);   // 12/20: Android Auto 는 MINI용 커스텀만
        java.awt.event.ActionListener reset = e -> {
            aaReleases = new ArrayList<>();
            aaReleaseCombo.removeAllItems();
            aaReleaseCombo.addItem("(릴리스 불러오기를 누르세요)");
        };
        rbAaOurs.addActionListener(reset);
        rbAaOfficial.addActionListener(reset);
        srcRow.add(rbAaOurs); srcRow.add(rbAaOfficial);
        srcRow.add(Box.createHorizontalGlue());
        root.add(srcRow);
        JPanel relRow = row();
        aaReleaseCombo = new JComboBox<>(new String[]{"(릴리스 불러오기를 누르세요)"});
        aaReleaseCombo.setMaximumSize(new Dimension(420, 36));
        aaReleaseCombo.setPreferredSize(new Dimension(420, 34));
        btnAaLoad = button("릴리스 불러오기", BTN, e -> onAaLoadReleases());
        btnAaDownload = button("미리 받기(캐시)", BTN, e -> onAaDownload());
        relRow.add(aaReleaseCombo);
        relRow.add(Box.createHorizontalStrut(8));
        relRow.add(btnAaLoad);
        relRow.add(Box.createHorizontalStrut(6));
        relRow.add(btnAaDownload);
        relRow.add(Box.createHorizontalGlue());
        root.add(relRow);
        root.add(sub("인터넷 될 때 미리 받아두면, 차에서 인터넷 없이도(무선 OBD) 바로 설치됩니다. 공식은 GitHub 가 기록한 SHA-256, MINI용 커스텀은 SHA256SUMS 로 검증합니다."));

        root.add(section("동작"));
        JPanel actions = row();
        btnAaInstall = button("Android Auto 설치", OK, e -> onAaInstall());
        btnAaReboot = button("재부팅", ACCENT, e -> onReboot());
        btnAaUninstall = button("되돌리기", WARN, e -> onAaUninstall());
        btnAaStatus = button("상태확인", BTN, e -> onAaStatus());
        actions.add(btnAaInstall); actions.add(btnAaReboot); actions.add(btnAaUninstall); actions.add(btnAaStatus);
        actions.add(Box.createHorizontalGlue());
        root.add(actions);
        root.add(sub("설치·업데이트 후 재부팅해야 iDrive 의 미디어/라디오 메뉴에 Android Auto 가 나타납니다. 업데이트 때 이전 버전은 헤드유닛에 백업(.old)으로 남습니다."));
        // 2027-01-02: Android Auto + AA Wide View + 홈 타일을 한 번에, 남는 것 없이 (AaCleanEngine). CarPlay HUD 는 안 건드림
        JPanel cleanRow = row();
        btnAaScan = button("남은 것 점검 (읽기만)", BTN, e -> onAaClean(false));
        btnAaClean = button("클린 삭제 (Android Auto + AA HUD + 홈 타일 + NBTApps)", WARN, e -> onAaCleanAsk());
        cleanRow.add(btnAaScan); cleanRow.add(btnAaClean);
        cleanRow.add(Box.createHorizontalGlue());
        root.add(cleanRow);
        root.add(sub("클린 삭제: Android Auto, Android Auto HUD(Wide View), 홈 화면 타일, 방화벽 규칙, 설정을 한 번에 지우고 남은 것이 없는지 다시 확인합니다. 설치 파일이 없어도 됩니다. NBTApps 도 통째로 지웁니다(에이전트와 그걸로 설치한 앱 전부 — 이 차의 SSH 가 NBTApps 의 SSH 앱이면 그 뒤로는 연결할 수 없습니다). CarPlay HUD 는 그대로 둡니다."));

        root.add(section("화면 화질 / 최적화 (무선 버벅임)"));
        JPanel aaVid = row();
        aaVid.add(button("화질 우선 (1280×720, 기본)", BTN, e -> onAaVideo(false)));
        aaVid.add(button("최적화 우선 (800×480 · 빠릿)", ACCENT, e -> onAaVideo(true)));
        aaVid.add(Box.createHorizontalGlue());
        root.add(aaVid);
        root.add(sub("무선 Android Auto 가 버벅이면 '최적화 우선'을 고르세요. 화면을 800×480 으로 낮춰 전송량을 약 2.4배 줄이고(화질은 조금 낮아짐), 버퍼를 작게(5프레임, 기본 15) 둬서 반응을 최대한 빠릿하게 합니다. 안드로이드 오토는 800×480 / 1280×720 / 1920×1080 세 가지만 지원해 그 사이 값은 없습니다. 적용 후 폰을 다시 연결하거나 재부팅하세요."));

        root.add(section("알아둘 것"));
        root.add(sub("· Android Auto 를 쓰려면 코딩이 필요합니다: 3000 HMI 의 REMOTE_HMI · A4A · A4A_REMOTE_APS → aktiv. 무선은 Wi-Fi Direct 항목도 필요합니다(원본 coding-requirements.md 참고)."));
        root.add(sub("· 처음 쓸 때는 폰을 차에 블루투스로 새로 페어링해야 하는 경우가 많습니다. AAIdrive 앱이 깔려 있으면 지우세요."));
        root.add(sub("· 원본은 Supra/BMW 기준이며 MINI 는 공식 검증 대상이 아닙니다. NBT-AAD 는 PolyForm Noncommercial 1.0.0 (무료·판매 금지)."));
    }

    private Ota.Source aaSource() { return rbAaOfficial != null && rbAaOfficial.isSelected() ? Ota.Source.AA_OFFICIAL : Ota.Source.AA_OURS; }

    private void onAaLoadReleases() {
        if (busy) return;
        final Ota.Source src = aaSource();
        bg("AA 릴리스", () -> {
            log("· Android Auto 릴리스 (" + (src == Ota.Source.AA_OFFICIAL ? "Sq00ky 공식" : "MINI용 커스텀") + ")");
            List<Ota.Release> rs = Ota.listLatestOnly(src, this::log);
            this.aaReleases = rs;
            SwingUtilities.invokeLater(() -> {
                aaReleaseCombo.removeAllItems();
                if (rs.isEmpty()) aaReleaseCombo.addItem(src == Ota.Source.AA_OURS ? "(MINI용 커스텀 릴리스 없음 — 공식을 고르세요)" : "(릴리스 없음)");
                else for (int i = 0; i < rs.size(); i++) aaReleaseCombo.addItem(rs.get(i).label() + (i == 0 ? "  (최신)" : ""));
            });
        });
    }

    private Ota.Release pickAaRelease(Ota.Source src) throws Exception {
        List<Ota.Release> rs = aaReleases;
        int idx = aaReleaseCombo != null ? aaReleaseCombo.getSelectedIndex() : -1;
        return Ota.pickOrLatest(rs, idx, src, this::log);
    }

    private File ensureAaPayload(Ota.Source src) throws Exception {
        return AaPayload.ensure(pickAaRelease(src), src, cacheDir(), this::log);
    }

    private void onAaDownload() {
        if (busy) return;
        final Ota.Source src = aaSource();
        bg("AA 미리받기", () -> {
            ensureAaPayload(src);
            log("· 미리 받기 완료 — 이제 인터넷 없이도 설치할 수 있습니다.");
        });
    }

    private void onAaInstall() {
        if (busy) return;
        if (!ck1.isSelected() || !ck2.isSelected()) { log("· 시작 전 확인 두 항목에 모두 체크하세요."); return; }
        final Ota.Source src = aaSource();
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        bg("AA 설치", () -> {
            File aa = ensureAaPayload(src);
            String ip = resolveIp(typed, port(), pw);
            connect(ip, port(), pw);
            boolean ok = new AaInstallEngine(hu, aa, this::log).install();
            if (ok) log("· Android Auto 설치 완료. '재부팅'을 누르면 미디어/라디오 메뉴에 Android Auto 가 나타납니다.");
            else log("· 설치가 완료되지 않았습니다. 로그를 확인하세요(중간에 실패하면 이전 상태로 되돌려 둡니다).");
        });
    }

    private void onAaUninstall() {
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        bg("AA 되돌리기", () -> {
            String ip = resolveIp(typed, port(), pw);
            connect(ip, port(), pw);
            if (new AaInstallEngine(hu, null, this::log).uninstall())
                log("· Android Auto 제거 완료. '재부팅'으로 iDrive 메뉴에서도 사라집니다.");
        });
    }

    private void onAaCleanAsk() {
        if (busy) return;
        int r = JOptionPane.showConfirmDialog(frame,
                "이 차의 Android Auto, Android Auto HUD(Wide View), 홈 화면 타일을 모두 지웁니다(설정 포함).\nNBTApps 도 통째로 지웁니다: 에이전트, 짝지은 휴대폰, 그걸로 설치한 앱 전부.\n※ 이 차에 SSH 로 들어가는 길이 NBTApps 의 SSH 앱뿐이면, 지운 뒤에는 이 앱으로 다시 연결할 수 없습니다.\nCarPlay HUD 는 그대로 둡니다.\n\n정차·시동 상태에서 하세요. 계속할까요?",
                "클린 삭제", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (r == JOptionPane.YES_OPTION) onAaClean(true);
    }

    /** clean=false: 읽기만(남은 것 점검). true: Android Auto + AA Wide View + 홈 타일 전부 지우고 다시 점검. */
    private void onAaClean(boolean clean) {
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        final java.io.File nd = nahDir;
        final java.io.File rs = nd == null ? null : new java.io.File(nd, "aatile/aa-menu-look/restore.sh");
        bg(clean ? "AA 클린 삭제" : "AA 남은 것 점검", () -> {
            String ip = resolveIp(typed, port(), pw);
            connect(ip, port(), pw);
            com.evo6.minihud.core.AaCleanEngine e = new com.evo6.minihud.core.AaCleanEngine(hu, rs, this::log);
            com.evo6.minihud.core.AaCleanEngine.Result r = clean ? e.clean() : e.scan();
            if (r.left < 0) { if (clean) log("· NBTApps 를 지우는 중에 iDrive 가 다시 시작되면 여기서 끊길 수 있습니다 — 다시 연결해 '남은 것 점검'을 눌러 보세요."); return; }
            if (!clean) log(r.left == 0 ? "· 점검: 남은 것이 없습니다." : "· 점검: " + r.left + "가지가 있습니다(위 목록). 아무것도 바꾸지 않았습니다.");
            else if (r.left == 0) log("· 클린 삭제 완료 — 남은 것이 없습니다. '재부팅'을 누르면 iDrive 메뉴에서도 사라집니다.");
            else log("· 클린 삭제를 했지만 " + r.left + "가지가 남았습니다(위 '지운 뒤' 목록). 재부팅 뒤 한 번 더 눌러 보고, 그래도 남으면 이 로그를 보내 주세요.");
        });
    }

    private void onAaVideo(boolean optimize) {
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        bg(optimize ? "AA 최적화 우선" : "AA 화질 우선", () -> {
            String ip = resolveIp(typed, port(), pw);
            connect(ip, port(), pw);
            new AaInstallEngine(hu, null, this::log).videoProfile(optimize);
        });
    }

    private void onAaStatus() {
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        bg("AA 상태", () -> {
            String ip = resolveIp(typed, port(), pw);
            connect(ip, port(), pw);
            log("· Android Auto 상태:");
            for (String ln : new AaInstallEngine(hu, null, this::log).status().split("\n"))
                if (!ln.isEmpty()) log("  │ " + ln);
        });
    }

    private static File downloadsDir() {
        File dir = new File(System.getProperty("user.home"), "Downloads");
        return dir.isDirectory() ? dir : new File(System.getProperty("user.home"));
    }

    // ------------------------------------------------------------------ 동작

    private int mode() { return rbWired.isSelected() ? DesktopNet.MODE_WIRED : DesktopNet.MODE_WIRELESS; }
    private int port() { try { return Integer.parseInt(portField.getText().trim()); } catch (Exception e) { return 22; } }

    private void onConnectStatus() {
        if (busy) return;
        if (curTab == TAB_ENTRY) { onEntryStatus(); return; }
        if (curTab == TAB_NBT) { onNbtStatus(); return; }
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        bg("연결", () -> {
            String ip = resolveIp(typed, port(), pw);
            connect(ip, port(), pw);
            InstallEngine eng = new InstallEngine(hu, null, this::log);
            eng.detectNode();
            log("· 연결 OK.");
        });
    }

    private void onInstall() {
        if (busy) return;
        if (!ck1.isSelected() || !ck2.isSelected()) { log("· 시작 전 확인 두 항목에 모두 체크하세요."); return; }
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        bg("설치", () -> {
            File carplay = hudPayload();
            String ip = resolveIp(typed, port(), pw);
            connect(ip, port(), pw);
            boolean ok = new InstallEngine(hu, carplay, this::log).install();
            if (ok) log("· 설치 완료. HUD 메뉴 반영을 위해 '재부팅'을 눌러주세요(길안내는 다음 CarPlay 연결부터).");
        });
    }

    private void onUninstall() {
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        bg("되돌리기", () -> {
            File carplay = hudPayload();
            String ip = resolveIp(typed, port(), pw);
            connect(ip, port(), pw);
            new InstallEngine(hu, carplay, this::log).uninstall();
        });
    }

    private void onAllCleanAsk() {
        if (busy) return;
        int r = JOptionPane.showConfirmDialog(frame,
                "이 차에 설치된 것을 전부 지웁니다.\n· iDrive 앱과 테마(MINI APPS, 게이지, 다른 프로그램으로 넣은 ID6 Apps 등) — 테마는 순정 화면으로 되돌림\n· CarPlay HUD(백업 포함)\n· Android Auto, Android Auto HUD, 홈 타일\n· NBTApps 와 그걸로 설치한 앱 전부\n\n※ 이 차의 SSH 가 NBTApps 의 SSH 앱으로만 열려 있으면, 지운 뒤에는 다시 연결할 수 없습니다.\n※ 안심주행 패치는 그 탭의 '복원'으로 따로 되돌립니다.\n\n정차·시동 상태에서 하세요. 계속할까요?",
                "전체 클린 삭제", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (r == JOptionPane.YES_OPTION) onAllClean(true);
    }

    /** 전체: iDrive 앱·테마 → CarPlay HUD → Android Auto·NBTApps(맨 마지막: NBTApps 가 iDrive 를 다시 시작하거나 SSH 를 끊을 수 있다). */
    private void onAllClean(boolean clean) {
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        final java.io.File nd = nahDir;
        final java.io.File rs = nd == null ? null : new java.io.File(nd, "aatile/aa-menu-look/restore.sh");
        bg(clean ? "전체 클린 삭제" : "전체 남은 것 점검", () -> {
            File carplay0 = null;
            if (clean) { try { carplay0 = hudPayload(); } catch (Exception ex) { log("· CarPlay HUD 설치 파일을 받지 못했습니다: " + ex.getMessage()); } }
            final File carplay = carplay0;
            String ip = resolveIp(typed, port(), pw);
            connect(ip, port(), pw);
            com.evo6.minihud.core.AaCleanEngine.Result r;
            int left = 0; boolean cut = false;
            log("━ 1/3 iDrive 앱·테마 (이 앱과 다른 프로그램으로 설치한 것)");
            r = clean ? new com.evo6.minihud.core.PlCleanEngine(hu, this::log).clean() : new com.evo6.minihud.core.PlCleanEngine(hu, this::log).scan();
            if (r.left < 0) cut = true; else left += r.left;
            log("━ 2/3 CarPlay HUD");
            try {
                com.evo6.minihud.core.CpCleanEngine ce = new com.evo6.minihud.core.CpCleanEngine(hu, carplay, this::log);
                r = clean ? ce.clean() : ce.scan();
                if (r.left < 0) cut = true; else left += r.left;
            } catch (java.io.IOException ex) { log("· CarPlay HUD 는 건너뜀: " + ex.getMessage()); cut = true; }
            log("━ 3/3 Android Auto · AA HUD · 홈 타일 · NBTApps");
            com.evo6.minihud.core.AaCleanEngine ae = new com.evo6.minihud.core.AaCleanEngine(hu, rs, this::log);
            r = clean ? ae.clean() : ae.scan();
            if (r.left < 0) cut = true; else left += r.left;
            if (cut) log("· 끝까지 확인하지 못한 단계가 있습니다(위 로그). NBTApps 를 지우는 중에 iDrive 가 다시 시작되면 끊길 수 있습니다 — 다시 연결해 '전체 남은 것 점검'을 눌러 보세요.");
            else if (!clean) log(left == 0 ? "· 전체 점검: 남은 것이 없습니다." : "· 전체 점검: " + left + "가지가 있습니다(위 목록). 아무것도 바꾸지 않았습니다.");
            else if (left == 0) log("· 전체 클린 삭제 완료 — 남은 것이 없습니다. '재부팅'을 눌러 주세요.");
            else log("· 전체 클린 삭제를 했지만 " + left + "가지가 남았습니다(위 목록). 재부팅 뒤 한 번 더 눌러 보고, 그래도 남으면 이 로그를 보내 주세요.");
        });
    }

    private void onCpCleanAsk() {
        if (busy) return;
        int r = JOptionPane.showConfirmDialog(frame,
                "이 차의 CarPlay HUD(Wide View, 예전 HUD 흔적 포함)를 제거하고, 제거 뒤 남는 백업 폴더(순정 사본 포함)·설정·올린 파일까지 지웁니다.\nAndroid Auto 쪽은 그대로 둡니다.\n\n정차·시동 상태에서 하세요. 계속할까요?",
                "CarPlay HUD 클린 삭제", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (r == JOptionPane.YES_OPTION) onCpClean(true);
    }

    /** clean=false: 읽기만(남은 것 점검). true: CarPlay HUD 제거 + 남는 백업·잠금·올린 파일까지 지우고 다시 점검. */
    private void onCpClean(boolean clean) {
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        bg(clean ? "CarPlay HUD 클린 삭제" : "CarPlay HUD 남은 것 점검", () -> {
            File carplay = clean ? hudPayload() : null;
            String ip = resolveIp(typed, port(), pw);
            connect(ip, port(), pw);
            com.evo6.minihud.core.CpCleanEngine e = new com.evo6.minihud.core.CpCleanEngine(hu, carplay, this::log);
            com.evo6.minihud.core.AaCleanEngine.Result r = clean ? e.clean() : e.scan();
            if (r.left < 0) return;
            if (!clean) log(r.left == 0 ? "· 점검: 남은 것이 없습니다." : "· 점검: " + r.left + "가지가 있습니다(위 목록). 아무것도 바꾸지 않았습니다.");
            else if (r.left == 0) log("· CarPlay HUD 클린 삭제 완료 — 남은 것이 없습니다. '재부팅'을 눌러 주세요.");
            else log("· 클린 삭제를 했지만 " + r.left + "가지가 남았습니다(위 목록). 재부팅 뒤 한 번 더 눌러 보고, 그래도 남으면 이 로그를 보내 주세요.");
        });
    }

    private void onOldHud() {   // 12/20: 예전 HUD 흔적 찾기·정리
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        bg("예전 HUD 흔적 정리", () -> {
            String ip = resolveIp(typed, port(), pw);
            connect(ip, port(), pw);
            com.evo6.minihud.core.OldHudScan os = new com.evo6.minihud.core.OldHudScan(hu, this::log);
            com.evo6.minihud.core.OldHudScan.Report r = os.scan();
            if (!r.stray.isEmpty()) { os.clean(r); log("· 정리했습니다. '재부팅'을 눌러 주세요."); }
            else if (!r.notes.isEmpty()) log("· 옮길 파일은 없지만 위 알림이 있습니다. 재부팅 뒤에도 계속되면 'HMI 프로세스 수집' 결과를 보내 주세요.");
            else log("· 예전 HUD 흔적이 없습니다.");
        });
    }

    private Ota.Source selectedSource() {
        if (rbSrcUp != null && rbSrcUp.isSelected()) return Ota.Source.UPSTREAM;
        if (rbSrcWide != null && rbSrcWide.isSelected()) return Ota.Source.WIDEVIEW;
        return Ota.Source.OURS;
    }

    private void onLoadReleases() {
        if (busy) return;
        final Ota.Source src = selectedSource();
        bg("릴리스", () -> {
            List<Ota.Release> rs = Ota.listLatestOnly(src, this::log);
            this.releases = rs;
            SwingUtilities.invokeLater(() -> {
                releaseCombo.removeAllItems();
                if (rs.isEmpty()) releaseCombo.addItem(src == Ota.Source.WIDEVIEW ? "(Wide View 릴리스 아직 없음)" : "(릴리스 없음)");
                else for (int i = 0; i < rs.size(); i++) releaseCombo.addItem(rs.get(i).label() + (i == 0 ? "  (최신)" : ""));
            });
        });
    }

    private void onPrefetch() {
        if (busy) return;
        bg("미리받기", () -> {
            Ota.Release r = pickRelease();
            ensurePayload(r);
            log("· 미리 받기 완료: " + r.tag + " — 이제 인터넷 없이도 설치할 수 있습니다.");
        });
    }

    /** 선택 버전의 payload(carplay 폴더). 캐시에 있으면 그대로, 없으면 받아서 캐시에 저장. */
    // ---- 12/21: 직접 고른 설치 파일(zip) — 있으면 설치·되돌리기는 릴리스 대신 이걸 쓴다
    private JLabel localPayloadInfo;
    private JButton btnLocalClear;

    private static File localPayloadFile() { return new File(System.getProperty("user.home"), ".minihud/local/" + LocalPayload.SAVED_NAME); }

    private static boolean localPayloadOn() { return localPayloadFile().isFile(); }

    private static String localPayloadName() { return java.util.prefs.Preferences.userNodeForPackage(DesktopMain.class).get("local_cp_name", LocalPayload.SAVED_NAME); }

    private void showLocalPayload() {
        boolean on = localPayloadOn();
        String nm = localPayloadName();
        SwingUtilities.invokeLater(() -> {
            if (localPayloadInfo != null)
                localPayloadInfo.setText(subHtml(on ? "직접 고른 설치 파일: " + nm + " — 설치·되돌리기는 위 릴리스 대신 이 파일로 합니다."
                        : "릴리스 대신 설치 파일(zip)을 직접 고를 수 있습니다(예: BMW F 바디용 빌드)."));
            if (btnLocalClear != null) btnLocalClear.setVisible(on);
        });
    }

    private void pickLocalPayload() {
        if (busy) return;
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("CarPlay HUD 설치 파일 고르기 (mini-hud-payload-V….zip)");
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("zip 파일", "zip"));
        if (fc.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        final File picked = fc.getSelectedFile();
        bg("설치 파일 확인", () -> {
            LocalPayload.prepare(picked, cacheDir(), this::log);   // 형식 확인(아니면 여기서 멈춤)
            File dst = localPayloadFile();
            dst.getParentFile().mkdirs();
            java.nio.file.Files.copy(picked.toPath(), dst.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            java.util.prefs.Preferences.userNodeForPackage(DesktopMain.class).put("local_cp_name", picked.getName());
            log("· 설치 파일을 골랐습니다: " + picked.getName() + " — 이제 '설치'를 누르면 이 파일로 설치합니다.");
            showLocalPayload();
        });
    }

    private void clearLocalPayload() {
        if (busy) return;
        //noinspection ResultOfMethodCallIgnored
        localPayloadFile().delete();
        LocalPayload.dropCache(cacheDir(), null);
        log("· 직접 고른 설치 파일을 해제했습니다 — 다시 릴리스로 설치합니다.");
        showLocalPayload();
    }

    /** 설치·되돌리기에 쓸 carplay 폴더: 직접 고른 파일이 있으면 그것, 없으면 고른 릴리스. */
    private File hudPayload() throws Exception {
        if (localPayloadOn()) return LocalPayload.prepare(localPayloadFile(), cacheDir(), this::log);
        return ensurePayload(pickRelease());
    }

    private File ensurePayload(Ota.Release r) throws Exception {
        File base = new File(cacheDir(),
                selectedSource().name() + "_" + safeTag(r.tag));
        File done = new File(base, ".done");
        if (!done.isFile()) {
            log("· 다운로드: " + r.tag);
            byte[] zip = Ota.download(r, this::log);
            deleteRec(base);
            base.mkdirs();
            Ota.unzipTo(zip, base, this::log);
            done.createNewFile();
        } else {
            log("· 캐시 사용: " + r.tag + " (다운로드 생략)");
        }
        return Ota.normalizePayload(base, this::log);
    }

    private static String safeTag(String t) { return t == null ? "latest" : t.replaceAll("[^A-Za-z0-9._-]", "_"); }

    private static void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) { File[] ch = f.listFiles(); if (ch != null) for (File c : ch) deleteRec(c); }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    /** 콤보에서 고른 릴리스. 목록이 없으면 최신을 받아 쓴다. */
    private Ota.Release pickRelease() throws Exception {
        List<Ota.Release> rs = releases;
        int idx = releaseCombo != null ? releaseCombo.getSelectedIndex() : -1;
        return Ota.pickOrLatest(rs, idx, selectedSource(), this::log);
    }

    private void onReboot() {
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        bg("재부팅", () -> {
            String ip = resolveIp(typed, port(), pw);
            connect(ip, port(), pw);
            new InstallEngine(hu, null, this::log).reboot();
        });
    }

    private void onLogOn() {
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        bg("로그켜기", () -> {
            String ip = resolveIp(typed, port(), pw);
            connect(ip, port(), pw);
            new InstallEngine(hu, null, this::log).enableDebugLog();
        });
    }

    private void onLogGet(String scenario, String prefix) {
        if (busy) return;
        String typed = ipField.getText().trim();
        String pw = new String(passField.getPassword());
        bg("로그가져오기(" + scenario + ")", () -> {
            String ip = resolveIp(typed, port(), pw);
            connect(ip, port(), pw);
            InstallEngine eng = new InstallEngine(hu, null, this::log);
            byte[] data = eng.fetchLog(scenario);
            long ts = System.currentTimeMillis();
            File f = new File(downloadsDir(), prefix + "-hud-" + ts + ".log");
            try (java.io.OutputStream os = new java.io.FileOutputStream(f)) { os.write(data); }
            log("· [" + scenario + "] 로그 저장됨: " + f.getAbsolutePath());
            // CP Wide View 1.0.22 '앱 화면 캡처 시험'을 켰을 때만 있음: 영상 파일도 같은 폴더에
            for (java.util.Map.Entry<String, byte[]> e : eng.fetchScreenFiles().entrySet()) {
                File v = new File(downloadsDir(), prefix + "-screen-" + ts + "-" + e.getKey());
                try (java.io.OutputStream os = new java.io.FileOutputStream(v)) { os.write(e.getValue()); }
                log("· 앱 화면 캡처 저장됨: " + v.getAbsolutePath());
            }
            log("· 이 파일을 채팅에 올려주세요.");
        });
    }

    /** 입력칸이 비어 있으면 자동 탐색해 IP를 찾아 칸에 채우고 돌려준다. */
    private String resolveIp(String typed, int port, String pw) throws Exception {
        return resolveIp(typed, port, pw, false);
    }

    /** nbt=true: 구형 NBT 도 찾는다(uname -s 가 QNX 면 헤드유닛으로 봄). */
    private String resolveIp(String typed, int port, String pw, boolean nbt) throws Exception {
        return resolveIp(typed, port, pw, nbt ? KIND_NBT : KIND_EVO);
    }

    private String resolveIp(String typed, int port, String pw, int kind) throws Exception {
        if (mode() == DesktopNet.MODE_WIRED) {
            java.net.InetAddress b = DesktopNet.setBindForMode(DesktopNet.MODE_WIRED);
            log("· 유선 연결: ENET 어댑터(" + (b != null ? b.getHostAddress() : "주소 없음")
                    + ")로 보냅니다 — 테더링과 대역이 겹쳐도 차 쪽으로 갑니다.");
        } else {
            DesktopNet.setBindForMode(DesktopNet.MODE_WIRELESS);
        }
        if (!typed.isEmpty()) {
            // 저장된 IP 가 이번엔 응답 없으면(어댑터가 IP 를 새로 배정 등) 자동 탐색으로 넘어간다.
            try { DesktopNet.open(typed, port, 3000).close(); return typed; }   // 열리기만 확인하고 바로 닫음
            catch (java.io.IOException e) { log("· " + typed + " 응답 없음(" + e.getMessage() + ") → 자동 탐색으로 다시 찾습니다."); }
        }
        // 재부팅 후: 지난 번 성공한 헤드유닛 IP 를 먼저 다시 시도(부팅/SSH 복구를 최대 ~15초 기다림). 보통 같은 IP 로 돌아온다.
        if (typed.isEmpty() && lastHuIp != null) {
            log("· 지난 번 헤드유닛(" + lastHuIp + ") 다시 시도… (최대 ~15초)");
            for (int i = 0; i < 6; i++) {
                if (verifyHu(lastHuIp, port, pw, kind)) {
                    final String ll = lastHuIp;
                    SwingUtilities.invokeLater(() -> ipField.setText(ll));
                    log("· 헤드유닛 찾음: " + ll + " (지난 IP)");
                    return ll;
                }
                try { Thread.sleep(2500); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
            }
            log("·   지난 IP 로 응답 없음 → 전체 탐색으로 넘어갑니다.");
        }
        log("· 헤드유닛 IP 자동 탐색…");
        String ip = autoFindIp(port, pw, kind);
        SwingUtilities.invokeLater(() -> ipField.setText(ip));
        log("· 헤드유닛 찾음: " + ip);
        return ip;
    }

    /** SSH 열린 기기 중 '진짜 헤드유닛'(uname=hu-*)만 고른다(패처와 동일). 공유기/어댑터는 건너뜀. */
    private String autoFindIp(int port, String pw, int kind) throws Exception {
        if (kind == KIND_ENTRY && verifyHu(ENTRY_DEFAULT_IP, port, pw, kind)) return ENTRY_DEFAULT_IP;
        if (mode() == DesktopNet.MODE_WIRED && kind != KIND_ENTRY && verifyHu(DesktopNet.HU_LINK_LOCAL_PREFIX + "99", port, pw, kind))
            return DesktopNet.HU_LINK_LOCAL_PREFIX + "99";
        boolean wired = mode() == DesktopNet.MODE_WIRED;
        if (wired) {
            java.util.List<String> ifs = DesktopNet.ifaceIPv4();
            log("· 현재 어댑터 주소: " + (ifs.isEmpty() ? "(없음)" : String.join(", ", ifs)));
        }
        java.util.List<String> own = DesktopNet.localIPv4(mode());
        java.util.LinkedHashSet<String> prefSet = new java.util.LinkedHashSet<>();
        // ENET 어댑터가 속한 대역(차 ENET 이 192.168.x DHCP 를 주기도 함) + 링크로컬을 모두 스캔.
        // 바인딩(BIND)이 걸려 있어 같은 192.168.x 라도 테더링이 아니라 차 쪽으로 나간다.
        for (String ip : own) { String p = DesktopNet.prefixOf(ip); if (p != null) prefSet.add(p); }
        prefSet.add(DesktopNet.HU_LINK_LOCAL_PREFIX);
        if (kind == KIND_ENTRY) prefSet.add("169.254.1.");
        java.util.List<String> pref = new java.util.ArrayList<>(prefSet);
        log("· 스캔 중… (" + pref.size() + "개 대역, 몇 초~십여 초)");
        java.util.LinkedHashMap<String, String> res = DesktopNet.scan(pref, own, port, 800);
        if (res.isEmpty())
            throw new Exception("SSH(22) 열린 기기를 찾지 못했습니다. 차량 네트워크(ENET) 연결을 확인하거나 IP를 직접 입력하세요.");
        log("· 헤드유닛 확인 중…");
        for (String h : res.keySet()) {
            if (verifyHu(h, port, pw, kind)) return h;
            log("·   " + h + " 는 헤드유닛이 아님(건너뜀)");
        }
        throw new Exception("SSH 열린 기기는 찾았지만 헤드유닛이 아닙니다. "
                + "방금 재부팅했다면: 헤드유닛이 다시 켜질 때까지 30~60초 기다리세요. "
                + "그리고 재부팅 후에는 SSH 가 꺼질 수 있어 Bavarian 으로 다시 'Enable SSH' 한 뒤 연결해야 할 수 있습니다. "
                + "(팁: 설치할 앱을 모두 설치한 뒤 마지막에 한 번만 재부팅하세요.) "
                + "또는 헤드유닛 IP를 직접 입력하세요.");
    }

    /** 접속해 uname 이 hu-* 면 헤드유닛으로 판정. */
    private boolean verifyHu(String ip, int port, String pw, int kind) {
        HuShell t = null;
        try {
            t = HuShell.connect(ip, port, "root", pw == null ? "" : pw, DesktopNet.jsch(8000), 8000);
            if (kind == KIND_NBT) return t.exec("uname -s").text().startsWith("QNX");
            if (kind == KIND_ENTRY) {
                String r = t.exec("uname -s; test -d /opt/hmi && test -f /etc/version && echo @entry").text();
                return r.startsWith("Linux") && r.contains("@entry");
            }
            return t.exec("uname -n").text().startsWith("hu");
        } catch (Exception e) {
            return false;
        } finally {
            if (t != null) t.close();
        }
    }

    private void connect(String ip, int port, String pass) throws Exception {
        closeSession();
        DesktopNet.setBindForMode(mode());   // 유선이면 ENET 어댑터로 바인딩(세션 소켓도)
        log("· 접속: " + ip + ":" + port + (mode() == DesktopNet.MODE_WIRED ? " (유선)" : " (무선)"));
        hu = HuShell.connect(ip, port, "root", pass == null ? "" : pass, DesktopNet.jsch(15000), 20000);
        log("· SSH 연결됨.");
        lastHuIp = ip;   // 재부팅 후 같은 IP 로 다시 올 때가 많아 기억해 둔다
        connected = true; if (connDot != null) connDot.repaint();
        SwingUtilities.invokeLater(() -> ipField.setText(ip));  // 접속 중에는 지금 차량의 IP 를 보여 준다
        savePrefs(mode(), pass);
    }

    /** IP 는 저장하지 않는다(차량마다 달라서, 프로그램을 열면 항상 빈칸 = 자동 탐색). */
    private void savePrefs(int mode, String pass) {
        java.util.prefs.Preferences p = java.util.prefs.Preferences.userRoot().node("minihud-installer");
        p.remove("ip");
        p.put(curTab == TAB_ENTRY ? "pass_entry" : "pass", pass == null ? "" : pass);
        p.putInt("mode", mode);
    }

    private void loadPrefs() {
        java.util.prefs.Preferences p = java.util.prefs.Preferences.userRoot().node("minihud-installer");
        ipField.setText("");
        p.remove("ip");  // 예전 버전이 저장한 IP 지우기
        passField.setText(p.get("pass", DEFAULT_PASS));
        if (p.getInt("mode", DesktopNet.MODE_WIRED) == DesktopNet.MODE_WIRELESS) rbWireless.setSelected(true);
        else rbWired.setSelected(true);
    }

    private void closeSession() { HuShell h = hu; hu = null; if (h != null) h.close(); connected = false; if (connDot != null) connDot.repaint(); }

    private interface Task { void run() throws Exception; }

    /** 받은 설치 파일 보관 폴더(모든 탭 공용). */
    private static File cacheDir() { return new File(System.getProperty("user.home"), ".minihud/cache"); }

    private void bg(String what, Task task) {
        if (gate != null && gate.banned()) { log("· 이 기기는 사용이 차단되었습니다."); applyGate(); return; }
        if (!"앱 업데이트".equals(what) && gate != null && gate.current() == null) {   // 승인이 끝났으면 새 작업은 막는다
            log("· 승인 시간이 끝났습니다. 다시 승인을 요청하세요.");
            SwingUtilities.invokeLater(this::applyGate);
            return;
        }
        if (busy) { lastError = "다른 작업이 진행 중입니다"; log("· 다른 작업이 끝난 뒤 다시 시도하세요."); return; }   // 12/20: 두 번 눌러 작업 두 개가 겹치던 것
        busy = true; lastError = null; refresh();
        new Thread(() -> {
            try { task.run(); }
            catch (Exception e) { lastError = e.getMessage() == null ? e.toString() : e.getMessage(); log("✗ " + what + " 실패: " + lastError); }
            finally {
                busy = false; progLabel = null;
                SwingUtilities.invokeLater(() -> {
                    if (progBar != null) progBar.setVisible(false);   // 중간에 실패해도 막대는 숨김
                    if (pressedBtn != null) { pressedBtn.setText(pressedText); pressedBtn = null; pressedText = null; }
                    refresh();
                });
            }
        }, "minihud-" + what).start();
    }

    private void refresh() {
        SwingUtilities.invokeLater(() -> {
            boolean ready = ck1.isSelected() && ck2.isSelected() && !busy;
            btnInstall.setEnabled(ready);
            btnAaInstall.setEnabled(ready);
            btnNbtInstall.setEnabled(ready);
            btnEntryInstall.setEnabled(ready);
            for (JButton b : new JButton[]{btnConnect, btnReboot, btnUninstall, btnStatus, btnLoadReleases, btnPrefetch, btnLogOn, btnLogGetOem, btnLogGetCp,
                    btnAaLoad, btnAaDownload, btnAaReboot, btnAaUninstall, btnAaStatus, btnAaScan, btnAaClean, btnCpScan, btnCpClean, btnAllScan, btnAllClean, btnNbtLoad,
                    btnNbtPrefetch, btnNbtGwSearch, btnNbtRestart, btnNbtUninstall, btnNbtStatus, btnUpdate,
                    btnEntryLoad, btnEntryPrefetch, btnEntryCheck, btnEntryReboot, btnEntryUninstall, btnEntryStatus}) b.setEnabled(!busy);
        });
    }

    // --- 전송 진행 표시 ---
    private JProgressBar progBar;
    private volatile long progLastMs;
    private volatile String progLabel;

    private static String mb(long b) { return String.format(java.util.Locale.US, "%.1f", b / 1048576.0); }

    /** 받기·올리기 진행. 화면 갱신은 0.2초에 한 번(끝은 바로). 끝나면 로그에 한 줄 남기고 막대를 숨긴다. */
    private void showProgress(String label, long done, long total) {
        long now = System.currentTimeMillis();
        boolean end = total > 0 && done >= total;
        if (!end && label.equals(progLabel) && now - progLastMs < 200) return;
        progLastMs = now; progLabel = label;
        final String t = total > 0
                ? String.format(java.util.Locale.US, "%s  %s / %s MB (%d%%)", label, mb(done), mb(total), (int) (done * 100 / total))
                : String.format(java.util.Locale.US, "%s  %s MB", label, mb(done));
        final int p = total > 0 ? (int) Math.min(1000, done * 1000 / total) : 0;
        SwingUtilities.invokeLater(() -> {
            if (progBar == null) return;
            progBar.setVisible(true);
            progBar.setIndeterminate(total <= 0);
            progBar.setValue(p);
            progBar.setString(t);
        });
        if (end) {
            log("· " + label + " 완료 (" + mb(total) + " MB)");
            progLabel = null;
            SwingUtilities.invokeLater(() -> { if (progBar != null) progBar.setVisible(false); });
        }
    }

    private void log(String s0) {
        final String s = com.evo6.minihud.core.Ota.hideUrls(s0);   // 릴리스 받는 주소 등은 로그에 안 보이게
        SwingUtilities.invokeLater(() -> {
            logArea.append(s + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    // --- 위젯 ---
    private JLabel title(String s) { JLabel l = new JLabel(s); l.setForeground(TEXT); l.setFont(l.getFont().deriveFont(Font.BOLD, 22f)); l.setAlignmentX(Component.LEFT_ALIGNMENT); return l; }
    private static String subHtml(String s) { return "<html><body style='width:560px'>" + s + "</body></html>"; }
    private JPanel pane() {
        JPanel p = new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);   // BG 채움(모서리는 창 배경과 동일)
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(CARDFILL);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
                g2.dispose();
            }
        };
        p.setOpaque(true);
        p.setBackground(BG);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(new EmptyBorder(12, 14, 14, 14));
        return p;
    }
    private JLabel sub(String s) { JLabel l = new JLabel(subHtml(s)); l.setForeground(SUB); l.setAlignmentX(Component.LEFT_ALIGNMENT); l.setBorder(new EmptyBorder(4, 0, 8, 0)); return l; }
    private JLabel section(String s) { JLabel l = new JLabel(s); l.setForeground(ACCENT); l.setFont(l.getFont().deriveFont(Font.BOLD, 15f)); l.setAlignmentX(Component.LEFT_ALIGNMENT); l.setBorder(new EmptyBorder(12, 0, 4, 0)); return l; }
    private JLabel label(String s) { JLabel l = new JLabel(s); l.setForeground(TEXT); return l; }
    private JCheckBox check(String s) { JCheckBox c = new JCheckBox(s); c.setForeground(TEXT); c.setOpaque(false); c.setAlignmentX(Component.LEFT_ALIGNMENT); return c; }
    private JRadioButton radio(String s) { JRadioButton r = new JRadioButton(s); r.setForeground(TEXT); r.setOpaque(false); return r; }
    /** 버튼·입력칸·콤보 공통 높이(한 줄에 놓이면 위아래가 맞도록). */
    private static final int BTN_H = 38;

    /**
     * 가로 한 줄. 넣는 것들을 세로 가운데로 맞추고(BoxLayout 은 alignmentY 가 다르면 위아래가 어긋남), 입력칸·콤보는 버튼과 같은
     * 높이로, 바로 붙는 두 칸 사이엔 8px 간격을 자동으로 둔다(직접 넣은 strut·glue 가 있으면 그대로).
     */
    private JPanel row() {
        JPanel p = new JPanel() {
            @Override protected void addImpl(Component c, Object cons, int index) {
                if (index < 0 && getComponentCount() > 0 && !(c instanceof Box.Filler)
                        && !(getComponent(getComponentCount() - 1) instanceof Box.Filler))
                    super.addImpl(Box.createHorizontalStrut(8), null, -1);
                if (c instanceof JComponent) ((JComponent) c).setAlignmentY(Component.CENTER_ALIGNMENT);
                if (c instanceof JTextField || c instanceof JComboBox) {
                    Dimension d = c.getPreferredSize();
                    c.setPreferredSize(new Dimension(d.width, BTN_H));
                    c.setMaximumSize(new Dimension(c.getMaximumSize().width, BTN_H));
                }
                super.addImpl(c, cons, index);
            }
            // 창이 내용보다 낮을 때 BoxLayout 이 줄을 눌러 버튼이 잘리지 않게: 높이는 줄이지 않는다
            @Override public Dimension getMinimumSize() { return new Dimension(super.getMinimumSize().width, getPreferredSize().height); }
            // 테두리(위아래 여백)가 있어도 버튼이 잘리지 않게: 최대 높이는 48 과 자기 높이 중 큰 쪽
            @Override public Dimension getMaximumSize() {
                Dimension m = super.getMaximumSize();
                return isMaximumSizeSet() && m.height != 48 ? m : new Dimension(m.width, Math.max(48, getPreferredSize().height));
            }
        };
        p.setLayout(new BoxLayout(p, BoxLayout.X_AXIS)); p.setOpaque(false); p.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.setBorder(new EmptyBorder(4, 0, 4, 0));   // 줄이 겹쳐 쌓여도 줄 사이 8px(가로 간격과 같게). 직접 setBorder 하면 그것을 씀
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
        return p;
    }

    /** 둥근 블록(카드): 안에 섹션/행을 쌓는다. 자식은 투명이라 카드 배경이 비친다. */
    private JPanel card() {
        JPanel p = new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(CARDFILL);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
                g2.dispose();
                super.paintComponent(g);
            }
            @Override public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(new EmptyBorder(6, 14, 14, 14));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }
    private JTextField field(String val, int w) { JTextField t = new JTextField(val); t.setMaximumSize(new Dimension(w, 36)); t.setPreferredSize(new Dimension(w, 34)); return t; }
    private static boolean isDark(Color c) {
        return (0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue()) < 140;
    }
    // ------------------------------------------------------------------ MOST 실시간 보기 (2026-12-17)
    private volatile com.evo6.minihud.core.MostLive mostLive;
    private volatile boolean liveRunning;
    private JFrame liveFrame;

    private void openMostLive() {
        if (liveFrame != null) { liveFrame.toFront(); return; }
        JFrame f = new JFrame("MOST 실시간 보기");
        JTextArea area = new JTextArea();
        area.setEditable(false);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        area.setBackground(new Color(0x10, 0x14, 0x1a));
        area.setForeground(new Color(0xe6, 0xe6, 0xe6));
        JScrollPane sp = new JScrollPane(area);
        JButton start = new JButton("실시간 보기 시작");
        JButton diagStart = new JButton("진단 연결 시험 보기 시작");  // 2026-12-18 (Wide View 0.2.0-beta.50)
        diagStart.setToolTipText("헤드유닛 메뉴 '진단 연결 시험'(읽기만)을 켜고 결과를 바로 봅니다. 1~2분 뒤 버튼을 하나씩. 바뀐 값은 ★, 통신 원문은 '자주 바뀌는 줄도 보기'.");
        JTextField markText = new JTextField(22);
        markText.setToolTipText("표시에 붙일 말 (예: 운전석 열선 3단)");
        JButton mark = new JButton("표시");
        JCheckBox all = new JCheckBox("자주 바뀌는 줄도 보기");
        JButton save = new JButton("저장");
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(start); top.add(diagStart); top.add(new JLabel("표시 글:")); top.add(markText); top.add(mark); top.add(all); top.add(save);
        f.getContentPane().add(top, BorderLayout.NORTH);
        f.getContentPane().add(sp, BorderLayout.CENTER);
        java.util.function.Consumer<java.util.List<String>> append = lines -> SwingUtilities.invokeLater(() -> {
            for (String l : lines) area.append(l + "\n");
            int over = area.getLineCount() - 2000;  // the last 2000 lines on screen (all of them in '저장')
            if (over > 0) {
                try { area.replaceRange("", 0, area.getLineEndOffset(over - 1)); } catch (Exception ignored) { }
            }
            area.setCaretPosition(area.getDocument().getLength());
        });
        java.util.function.Consumer<Boolean> go = diag -> {
            com.evo6.minihud.core.MostLive m = mostLive;
            if (liveRunning && m != null) { m.stop(); return; }
            if (hu == null || !hu.alive()) { log("· 먼저 '상태확인'으로 헤드유닛에 연결하세요."); return; }
            com.evo6.minihud.core.MostLive nm = diag ? com.evo6.minihud.core.MostLive.diag(hu, this::log)
                    : new com.evo6.minihud.core.MostLive(hu, this::log);
            nm.setShowAll(all.isSelected());
            mostLive = nm;
            liveRunning = true;
            area.setText("");
            (diag ? diagStart : start).setText(diag ? "진단 연결 시험 보기 끝" : "실시간 보기 끝");
            new Thread(() -> {
                try { nm.run(append::accept); }
                catch (Exception ex) { log("· " + (diag ? "진단 연결 시험 보기" : "MOST 실시간 보기") + " 실패: " + ex.getMessage()); }
                finally {
                    liveRunning = false;
                    SwingUtilities.invokeLater(() -> { start.setText("실시간 보기 시작"); diagStart.setText("진단 연결 시험 보기 시작"); });
                }
            }, "most-live").start();
        };
        start.addActionListener(e -> go.accept(false));
        diagStart.addActionListener(e -> go.accept(true));
        mark.addActionListener(e -> {
            com.evo6.minihud.core.MostLive m = mostLive;
            if (m == null || !liveRunning) { log("· 먼저 '실시간 보기 시작'을 누르세요."); return; }
            append.accept(java.util.Collections.singletonList(m.mark(markText.getText())));
        });
        all.addActionListener(e -> { com.evo6.minihud.core.MostLive m = mostLive; if (m != null) m.setShowAll(all.isSelected()); });
        save.addActionListener(e -> {
            com.evo6.minihud.core.MostLive m = mostLive;
            if (m == null || m.count() == 0) { log("· 저장할 내용이 없습니다. 실시간 보기를 먼저 하세요."); return; }
            JFileChooser fc = new JFileChooser();
            fc.setSelectedFile(new File((m.isDiag() ? "diag-live-" : "most-live-") + System.currentTimeMillis() + ".txt"));
            if (fc.showSaveDialog(f) != JFileChooser.APPROVE_OPTION) return;
            try {
                Files.write(fc.getSelectedFile().toPath(), m.saved());
                log("· MOST 실시간 보기 저장: " + fc.getSelectedFile().getAbsolutePath() + " (" + m.count() + "줄) — 채팅에 올려주세요.");
            } catch (Exception ex) { log("· 저장 실패: " + ex.getMessage()); }
        });
        f.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) {
                com.evo6.minihud.core.MostLive m = mostLive;
                if (liveRunning && m != null) m.stop();
                liveFrame = null;
            }
        });
        f.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        f.setSize(1000, 640);
        f.setLocationRelativeTo(frame);
        liveFrame = f;
        f.setVisible(true);
    }

    private JButton button(String s, Color c, java.awt.event.ActionListener a) {
        final Color base = c;
        final int arc = 18, gap = 0;   // 버튼 사이 간격은 row() 가 넣는다(예전엔 버튼 오른쪽에 6px 를 붙여 오른쪽 정렬이 어긋났음)
        // 룩앤필이 배경·글자색을 무시해도 확실히 보이도록 배경과 글자를 모두 직접 그린다.
        JButton b = new JButton(s) {
            @Override public Dimension getPreferredSize() { Dimension d = super.getPreferredSize(); return new Dimension(d.width, BTN_H); }
            @Override public Dimension getMaximumSize() { return getPreferredSize(); }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                ButtonModel m = getModel();
                boolean dis = !isEnabled();
                Color fill = base;
                if (dis) fill = blend(base, BG, 0.45f);          // 비활성: 배경쪽으로 흐리게
                else if (m.isPressed()) fill = base.darker();
                else if (m.isRollover()) fill = brighten(base);
                int w = Math.max(0, getWidth() - gap), h = getHeight();
                g2.setColor(fill);
                g2.fillRoundRect(0, 0, w, h, arc, arc);
                // 버튼임을 알 수 있게 살짝 밝은 테두리
                g2.setStroke(new BasicStroke(1.5f));
                g2.setColor(dis ? fill : brighten(brighten(fill)));
                g2.drawRoundRect(1, 1, w - 2, h - 2, arc - 2, arc - 2);
                // 글자색은 "실제 채워진 색"의 밝기로 정해 항상 대비 확보(녹색/비활성 포함)
                Color fg = isDark(fill) ? Color.WHITE : new Color(0x08121F);
                if (dis) fg = blend(fg, fill, 0.30f);
                g2.setColor(fg);
                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                String txt = getText();
                int tx = (w - fm.stringWidth(txt)) / 2;
                int ty = (h - fm.getHeight()) / 2 + fm.getAscent();
                g2.drawString(txt, tx, ty);
                g2.dispose();
            }
        };
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setOpaque(false);
        b.setFont(b.getFont().deriveFont(Font.BOLD, 14f));
        b.setBorder(new EmptyBorder(0, 18, 0, 18));
        b.setAlignmentY(Component.CENTER_ALIGNMENT);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(e -> {
            // 눌렸다는 걸 알 수 있게: 작업이 시작되면 버튼 글자에 "⏳ … 중" (끝나면 원래대로)
            boolean wasBusy = busy;
            a.actionPerformed(e);
            if (!wasBusy && busy && pressedBtn == null) {
                pressedBtn = b;
                pressedText = b.getText();
                b.setText("⏳ " + pressedText + " 중…");
            }
        });
        return b;
    }

    /** 작업을 시작시킨 버튼과 원래 글자(작업이 끝나면 되돌림). */
    private JButton pressedBtn;
    private String pressedText;

    /** 창 전체를 세로 스크롤에 담되, 내용이 짧으면 세로로 늘려(로그가 하단을 채우게) 빈 공간을 없앤다. */
    private static class ScrollablePanel extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 220; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    /** 모바일처럼 둥글고 선이 분명한 탭. 흰 테두리 없음. */
    private static class RoundTabsUI extends javax.swing.plaf.basic.BasicTabbedPaneUI {
        @Override protected void installDefaults() {
            super.installDefaults();
            tabInsets = new Insets(9, 18, 9, 18);
            selectedTabPadInsets = new Insets(0, 0, 0, 0);
            tabAreaInsets = new Insets(4, 2, 8, 2);
            contentBorderInsets = new Insets(0, 0, 0, 0);
            lightHighlight = shadow = darkShadow = highlight = BG;
        }
        @Override protected int calculateTabHeight(int tabPlacement, int tabIndex, int fontHeight) {
            return super.calculateTabHeight(tabPlacement, tabIndex, fontHeight) + 6;
        }
        @Override protected void paintTabArea(Graphics g, int tabPlacement, int selectedIndex) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setColor(BG);
            g2.fillRect(0, 0, tabPane.getWidth(), calculateTabAreaHeight(tabPlacement, runCount, maxTabHeight));
            g2.dispose();
            super.paintTabArea(g, tabPlacement, selectedIndex);
        }
        @Override protected void paintTabBackground(Graphics g, int tabPlacement, int tabIndex, int x, int y, int w, int h, boolean isSelected) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(isSelected ? TAB_SEL : TAB_UNSEL);
            g2.fillRoundRect(x + 2, y + 2, w - 4, h - 4, 16, 16);
            g2.dispose();
        }
        @Override protected void paintTabBorder(Graphics g, int tabPlacement, int tabIndex, int x, int y, int w, int h, boolean isSelected) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setStroke(new BasicStroke(1.5f));
            g2.setColor(isSelected ? brighten(TAB_SEL) : new Color(0x33496A));
            g2.drawRoundRect(x + 2, y + 2, w - 4, h - 4, 16, 16);
            g2.dispose();
        }
        @Override protected void paintContentBorder(Graphics g, int tabPlacement, int selectedIndex) { /* 흰 테두리 제거 */ }
        @Override protected void paintFocusIndicator(Graphics g, int tabPlacement, Rectangle[] rects, int tabIndex, Rectangle iconRect, Rectangle textRect, boolean isSelected) { /* 없음 */ }
        @Override protected void paintText(Graphics g, int tabPlacement, Font font, FontMetrics metrics, int tabIndex, String title, Rectangle textRect, boolean isSelected) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setFont(font);
            g2.setColor(isSelected ? Color.WHITE : TEXT);
            g2.drawString(title, textRect.x, textRect.y + metrics.getAscent());
            g2.dispose();
        }
    }
}
