package com.evo6.minihud;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Network;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.evo6.minihud.core.AaInstallEngine;
import com.evo6.minihud.core.AaPayload;
import com.evo6.minihud.core.HuShell;
import com.evo6.minihud.core.SafetyEngine;
import com.evo6.minihud.core.SafetyPatch;
import com.evo6.minihud.core.InstallEngine;
import com.evo6.minihud.core.LocalPayload;
import com.evo6.minihud.core.Ota;
import com.evo6.minihud.core.HudLayoutEngine;

import java.io.File;
import java.net.Socket;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * MINI Custom App Installer 설치 앱 (안드로이드).
 *
 * 흐름: 유선/무선 선택 → 헤드유닛 IP·포트 → 연결 →
 *   [설치] 최신 릴리스 OTA 다운로드(SHA-256 검증) → SSH 업로드(바이트 재검증) → 온유닛 설치 → 재부팅 안내
 *   [되돌리기] uninstall, [재부팅], [상태확인]
 *
 * 앱은 그대로 두고 설치파일만 매번 GitHub 최신 릴리스에서 받는다(OTA).
 *
 * 화면: 위쪽 [시작 전 확인]·[연결]은 공통, 그 아래 탭 두 개.
 *   - CarPlay HUD  : HUD 플러그인 릴리스(MINI용 커스텀 / bugfinderx 원본 / Wide View) + 설치·되돌리기·진단 로그
 *   - Android Auto : NBT-AAD 릴리스(우리 재포장 / Sq00ky 공식) + 설치·재부팅·되돌리기·상태확인
 *   - NBT AA/CP    : JayJay3071/nbt-android-auto (구형 NBT 용) + 설치·재시작·되돌리기·상태확인
 *   - EntryNav2    : Jiraiya43/EntryNav2-Android-Auto (EntryNav2 용) + 차량확인·설치·재부팅·되돌리기·상태확인
 */
public class MainActivity extends Activity {

    private static final int BG = 0xFF0E1B2E, CARD = 0xFF16273F, CARD2 = 0xFF26374F, ACCENT = 0xFF2E7DFF,
            TEXT = 0xFFE8EEF6, SUB = 0xFF9FB2C8, WARN = 0xFFFFB34D, OK = 0xFF46D17B, BAD = 0xFFFF6B6B;

    private static final String DEFAULT_PASS = "ts&SK412";   // 헤드유닛 기본 SSH 비밀번호
    private static final String ENTRY_PASS = "Entry0?Evo!1"; // EntryNav2 기본 SSH 비밀번호
    /** 어떤 헤드유닛을 찾는지(자동 탐색·확인): NBT Evo(hu-*), 구형 NBT(QNX), EntryNav2(리눅스). */
    private static final int KIND_EVO = 0, KIND_NBT = 1, KIND_ENTRY = 2;
    private static final String ENTRY_DEFAULT_IP = "169.254.1.0";
    private EditText ipField, portField, passField;
    private volatile boolean wasAlive;  // 직전 확인 때 접속돼 있었는지(끊김 순간에 IP 칸 비우기)
    private RadioGroup modeGroup;
    private CheckBox ck1, ck2;
    private TextView logView;
    private ScrollView logScroll;
    private Button btnInstall, btnUninstall, btnReboot, btnStatus, btnConnect, btnLoadReleases, btnPrefetch, btnLogOn, btnLogGetOem, btnLogGetCp;
    private Spinner releaseSpinner;
    private RadioGroup sourceGroup;
    private View connDot;
    private TextView connPill;
    // 펼친 폴드·태블릿(가로 700dp 이상): PC 처럼 왼쪽 작업 화면 + 오른쪽 진행 로그 고정. 접으면 원래 한 줄(로그는 아래)로
    private LinearLayout colRef, logCardRef, logSide;
    private View logBoxRef;
    private int logIndex = -1;          // 스크롤해서 위쪽 원이 안 보일 때 오른쪽 위에 떠 있는 '연결됨/연결 안 됨'
    private View headRow;
    private boolean connOn;
    private volatile List<Ota.Release> releases = new ArrayList<>();

    // --- 탭 ---
    private static final int TAB_HUD = 0, TAB_AA = 1, TAB_NBT = 2, TAB_ENTRY = 3, TAB_GAUGE = 4, TAB_CPHUD = 5, TAB_SAFETY = 6, TAB_AAHUD = 7, TAB_NAH = 8, TAB_EN2 = 9;
    private Button tabHud, tabAa, tabNbt, tabEntry, tabGauge, tabCphud, tabAahud;
    private LinearLayout hudPane, aaPane, nbtPane, entryPane, gaugePane, cphudPane, safetyPane, aahudPane, nahPane, en2Pane;
    private SafetyEngine safety;         // CarPlay 안심주행 패치 엔진
    private CheckBox safetyUsb;
    private TextView subView, connHelp;
    private int curTab = -1;

    // --- 차 고르기(HOME) → 대화형 마법사(WORK) ---
    private static final int CAR_NBT = 0, CAR_NBTEVO = 1, CAR_ENTRY = 2;
    private int curCar = -1;
    private boolean expertMode;
    private boolean testMode;            // 실제 차량 연결 없이 대화 흐름만 연습(가짜 연결·설치)
    private int wizStep = -1;
    private LinearLayout homeView, workView, c1Ref, c2Ref, installBox, featureBar, chatArea, actionRow, stepChips, choicesRow;
    private ScrollView rootScroll;
    private TextView workHeadLabel;
    private Button tabBeginner, tabExpert, tabTest;
    private TextView[] chipNums, chipTexts;
    private static final String[] STEP_NAMES = {"준비", "연결", "기능 설치", "마무리"};

    // --- EntryNav2 탭 ---
    private Spinner entryReleaseSpinner;
    private Button btnEntryLoad, btnEntryPrefetch, btnEntryCheck, btnEntryInstall, btnEntryReboot, btnEntryUninstall, btnEntryStatus;
    private volatile List<Ota.Release> entryReleases = new ArrayList<>();

    // --- EntryNav2 HUD(CarPlay 길안내, cerary) 탭 ---
    private Spinner cphudReleaseSpinner;
    private Button btnCpLoad, btnCpPrefetch, btnCpInstallRam, btnCpVerify, btnCpTestDraw, btnCpPersist, btnCpUninstall, btnCpReboot, btnCpStatus;
    private volatile List<Ota.Release> cphudReleases = new ArrayList<>();
    private volatile List<Ota.Release> en2Releases = new ArrayList<>();   // 커스텀(en2hud-*)
    private Spinner en2ReleaseSpinner;
    private RadioGroup en2SourceGroup;   // 기존(en2hud) / Wide View(MINI_EN2_CP_Wide_View) — 같은 설치 경로
    private final java.util.Map<String, CheckBox> en2Toggles = new java.util.LinkedHashMap<>();

    // --- EntryNav2 Android Auto HUD(미니 커스텀 브리지) 탭 ---
    private Spinner aahudReleaseSpinner;
    private Button btnAhLoad, btnAhPrefetch, btnAhInstall, btnAhVerify, btnAhUninstall, btnAhReboot, btnAhStatus;
    private volatile List<Ota.Release> aahudReleases = new ArrayList<>();

    // --- NBT Evo Android Auto HUD(nbt-aahud, 별개 플러그인) 탭 ---
    private Spinner nahReleaseSpinner;
    private RadioGroup nahSourceGroup;   // 기존(nbt-aahud) / Wide View(MINI_AA_Wide_View) — 같은 설치 경로, 둘 중 하나만
    private volatile List<Ota.Release> nahReleases = new ArrayList<>();
    private volatile java.io.File nahDir;   // 받아 둔 nbtaahud/ 폴더(설치·제거·상태에 필요)

    // --- iDrive 게이지 탭 (ID6 Apps · NBT Evo) ---
    private Spinner gaugeReleaseSpinner;
    private RadioGroup gaugeSourceGroup;
    private RadioButton rbGaugeUpstream, rbGaugeKo, rbGaugeBmw;
    private Button btnGaugeLoad, btnGaugePrefetch, btnGaugeInstall, btnGaugeRestart, btnGaugeUninstall, btnGaugeStatus, btnGaugeDiag;
    private volatile List<Ota.Release> gaugeReleasesKo = new ArrayList<>();   // 소스별 캐시(토글 시 네트워크 없이 즉시 표시)
    private volatile List<Ota.Release> gaugeReleasesUp = new ArrayList<>();
    private volatile List<Ota.Release> gaugeReleasesBmw = new ArrayList<>();   // 1/2: BMW용(BMW APPS)

    // --- Android Auto 탭 ---
    private RadioGroup aaSourceGroup;
    private Spinner aaReleaseSpinner;
    private Button btnAaLoad, btnAaDownload, btnAaInstall, btnAaReboot, btnAaUninstall, btnAaStatus, btnAaScan, btnAaClean, btnCpScan, btnCpClean, btnAllScan, btnAllClean;
    private volatile List<Ota.Release> aaReleases = new ArrayList<>();

    // --- NBT AA/CP 탭 ---
    private Spinner nbtReleaseSpinner;
    private Button btnNbtLoad, btnNbtPrefetch, btnNbtGwSearch, btnNbtInstall, btnNbtRestart, btnNbtUninstall, btnNbtStatus;
    private EditText nbtGatewayField;
    private volatile List<Ota.Release> nbtReleases = new ArrayList<>();

    private volatile HuShell hu;        // 열린 세션

    // --- 텔레그램 승인 잠금 ---
    private com.evo6.minihud.core.AccessGate gate;
    private TextView lockBanText, lockHelpText;
    private LinearLayout body, lockCard;
    private TextView accessLabel, lockStatus;
    private EditText lockNick;
    private Button btnLockRequest;
    private volatile String pollingId;
    private volatile boolean busy;
    private volatile String lastHuIp;   // 이번 실행에서 마지막으로 성공한 헤드유닛 IP(저장 안 함 — 끊겼다 다시 붙을 때 먼저 재시도)
    private volatile String lastError;   // 직전 비동기 작업 실패 사유(성공이면 null) — 대화형 흐름 제어용

    // 2026-12-17 (the user: on older phones such as the Galaxy Note 20 some texts did not show whole): the layout is made for about 380 dp
    // of width at the normal font size. With the phone's font size above normal, or a narrower screen (a large display size), texts in
    // the fixed rows (tabs, step chips, feature buttons) were cut. Here: the app's font scale at most 1.0, and on a screen narrower than
    // 380 dp the app's density lowered so it lays out as 380 dp (everything a little smaller, nothing cut). Only this app, not the phone.
    static final int FIT_DP = 380;
    @Override protected void attachBaseContext(android.content.Context base) {
        android.content.res.Configuration c = new android.content.res.Configuration(base.getResources().getConfiguration());
        boolean ch = false;
        if (c.fontScale > 1.0f) {
            c.fontScale = 1.0f;
            ch = true;
        }
        int w = Math.min(c.screenWidthDp, c.screenHeightDp);  // the portrait width
        if (w > 0 && w < FIT_DP && c.densityDpi > 0) {
            c.densityDpi = c.densityDpi * w / FIT_DP;
            c.screenWidthDp = c.screenWidthDp * FIT_DP / w;
            c.screenHeightDp = c.screenHeightDp * FIT_DP / w;
            c.smallestScreenWidthDp = FIT_DP;
            ch = true;
        }
        super.attachBaseContext(ch ? base.createConfigurationContext(c) : base);
    }

    /** a one-line text that shrinks to fit its width (down to 8 sp) instead of being cut */
    private static void fitOneLine(TextView t, float maxSp) {
        t.setSingleLine(true);
        t.setAutoSizeTextTypeUniformWithConfiguration(8, Math.max(9, Math.round(maxSp)), 1, android.util.TypedValue.COMPLEX_UNIT_SP);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // GitHub 다운로드: OBD Wi-Fi(인터넷 없음)에 붙어 있어도 인터넷 되는 네트워크(모바일 데이터)로
        com.evo6.minihud.core.Ota.opener = NetTools.internetOpener(getApplicationContext());
        buildUi();
        if (b == null) {   // 부팅화면(어두운 배경 + 빨간 Musthav 붓글씨가 써짐) — 화면 회전 등으로 다시 만들 때는 생략
            SplashView splash = new SplashView(this);
            addContentView(splash, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            splash.start();
        }
        // 연결 유지 알림(KeepAliveService)을 보이게: Android 13+ 는 알림 권한을 한 번 묻는다(거절해도 연결 유지는 동작)
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED
                && !getSharedPreferences("minihud", MODE_PRIVATE).getBoolean("asked_notif", false)) {
            getSharedPreferences("minihud", MODE_PRIVATE).edit().putBoolean("asked_notif", true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 77);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        updateKeepAlive();   // 백그라운드에선 서비스를 새로 못 띄우므로, 화면에 돌아오면 다시 맞춘다
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        closeSession();
        KeepAliveService.stop(this);
        NetTools.releaseCellular(getApplicationContext());
    }

    // ------------------------------------------------------------------ 연결 유지(화면 꺼짐·앱 전환)

    private boolean keepAliveOn, screenOnHeld;

    /** 연결돼 있거나 작업 중이면 KeepAliveService(포그라운드 서비스 + CPU/Wi-Fi 잠금 + OBD Wi-Fi 유지), 작업 중이면 화면도 켜 둔다. */
    private void updateKeepAlive() {
        runOnUiThread(() -> {
            HuShell x = hu;
            boolean connected = x != null && x.alive();
            boolean need = busy || connected;
            if (need && !keepAliveOn) {
                KeepAliveService.start(this, busy ? "작업 중 — 화면이 꺼져도 계속됩니다" : "헤드유닛 연결 유지 중");
                keepAliveOn = true;
            } else if (!need && keepAliveOn) {
                KeepAliveService.stop(this);
                keepAliveOn = false;
            }
            if (busy != screenOnHeld) {
                if (busy) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                screenOnHeld = busy;
            }
        });
    }

    // ------------------------------------------------------------------ UI

    private void buildUi() {
        ScrollView root = new ScrollView(this);
        rootScroll = root;
        root.setBackgroundColor(BG);
        root.setVerticalScrollBarEnabled(false);
        LinearLayout col = vbox();
        int pad = dp(14);
        col.setPadding(pad, pad, pad + dp(8), pad);   // 오른쪽은 스크롤바 자리 확보

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView appTitle = title("MINI Custom App Installer");
        appTitle.setTextSize(17f);
        head.addView(appTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // 상단 초보용/전문가용 전환(항상 보임)
        Button btnUpd = button("업데이트 확인", CARD2, v -> { log("· 앱 업데이트 확인 중…"); checkAppUpdate(true); });
        btnUpd.setTextSize(12f);
        btnUpd.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.rightMargin = dp(4);
        btnUpd.setLayoutParams(ulp);
        head.addView(btnUpd);
        tabBeginner = modeButton("초보용", false);
        tabExpert = modeButton("전문가용", true);
        head.addView(tabBeginner);
        head.addView(tabExpert);
        View headGap = new View(this);
        head.addView(headGap, new LinearLayout.LayoutParams(dp(8), dp(1)));
        // 연결 상태 표시 원 (빨강=끊김, 초록=연결)
        connDot = new View(this);
        android.graphics.drawable.GradientDrawable dot = new android.graphics.drawable.GradientDrawable();
        dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        dot.setColor(BAD);
        connDot.setBackground(dot);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(14), dp(14));
        dlp.gravity = Gravity.CENTER_VERTICAL;
        connDot.setLayoutParams(dlp);
        head.addView(connDot);
        col.addView(head);
        headRow = head;
        TextView by = new TextView(this);
        by.setText("Made by 'I LOVE MINI' Musthav");
        by.setTextColor(ACCENT);
        by.setTextSize(11f);
        by.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        col.addView(by);
        subView = sub(SUB_HUD);
        col.addView(subView);
        buildUpdateCard(col);   // 새 앱 버전이 있을 때만 보임
        accessLabel = sub("");
        accessLabel.setTextColor(OK);
        accessLabel.setVisibility(View.GONE);
        col.addView(accessLabel);
        col.addView(buildLockCard());   // 승인 전에는 이것만 보임(잠금)
        body = vbox();
        col.addView(body);

        // ===== 차 고르기(HOME) =====
        homeView = vbox();
        homeView.addView(sectionLabel("어떤 차를 작업할까요?"));
        homeView.addView(sub("차에 달린 헤드유닛(내비 화면)에 맞는 것을 고르세요. 고르면 그 차에서 할 수 있는 기능만 보여줍니다."));
        homeView.addView(carCardView(CAR_NBTEVO, "NBT Evo (iDrive 5·6)", "CarPlay HUD 길안내 · Android Auto(NBT-AAD) · iDrive 게이지 · CarPlay 안심주행"));
        homeView.addView(carCardView(CAR_ENTRY, "EntryNav2 (iDrive 5·6 · 리눅스)", "EntryNav2 Android Auto · EntryNav2 CarPlay HUD 길안내"));
        homeView.addView(carCardView(CAR_NBT, "NBT (구형 iDrive)", "Android Auto · CarPlay (NBT AA/CP)"));
        body.addView(homeView);

        // ===== 작업(WORK) — 대화형 마법사 =====
        workView = vbox();
        body.addView(workView);

        // 머리말: 내 차 + 처음으로
        LinearLayout workHead = new LinearLayout(this);
        workHead.setOrientation(LinearLayout.HORIZONTAL);
        workHead.setGravity(Gravity.CENTER_VERTICAL);
        workHeadLabel = new TextView(this);
        workHeadLabel.setText("내 차");
        workHeadLabel.setTextColor(TEXT);
        workHeadLabel.setTextSize(16f);
        workHeadLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        workHead.addView(workHeadLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabTest = testToggleButton();      // 테스트 모드(실제 차량 없이 연습)
        tabTest.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        workHead.addView(tabTest);
        View whGap = new View(this); workHead.addView(whGap, new LinearLayout.LayoutParams(dp(6), dp(1)));
        Button btnHome = button("← 처음으로", CARD2, v -> showHome());
        btnHome.setTextSize(12f);
        btnHome.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));   // 가로줄에서 WRAP(과하게 넓어지지 않게)
        workHead.addView(btnHome);
        LinearLayout.LayoutParams whlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        whlp.topMargin = dp(10);           // 아래 블록과 닿지 않게 간격
        workView.addView(workHead, whlp);

        // 진행 단계 칩 + 대화형 챗(둥근 카드 안에서 위→아래로 늘고, 길어지면 전체 페이지 스크롤)
        workView.addView(buildStepChips());
        chatArea = vbox();
        chatArea.setPadding(dp(10), dp(10), dp(10), dp(10));
        android.graphics.drawable.GradientDrawable chatBg = new android.graphics.drawable.GradientDrawable();
        chatBg.setColor(CARD); chatBg.setCornerRadius(dp(16));
        chatArea.setBackground(chatBg);
        LinearLayout.LayoutParams calp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        calp.topMargin = dp(8);
        calp.bottomMargin = dp(8);
        workView.addView(chatArea, calp);

        // --- 시작 전 확인 (준비 단계) ---
        LinearLayout c1 = card();
        c1Ref = c1;
        c1.addView(sectionLabel("시작 전 확인"));
        ck1 = check("이 작업은 헤드유닛 고장의 위험이 있고, 작업의 책임은 본인에게 있습니다.");
        ck2 = check("차량은 정차 상태에서 시동이 걸려 있어야 합니다.");
        c1.addView(ck1);
        c1.addView(ck2);
        View.OnClickListener refresh = v -> refreshButtons();
        ck1.setOnClickListener(refresh);
        ck2.setOnClickListener(refresh);
        workView.addView(c1);

        // --- 연결 (연결 단계) ---
        LinearLayout c2 = card();
        c2Ref = c2;
        c2.addView(sectionLabel("연결"));
        modeGroup = new RadioGroup(this);
        modeGroup.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton rbWired = radio("유선 (ENET/USB)");
        RadioButton rbWireless = radio("무선 (Wi-Fi OBD)");
        rbWired.setId(View.generateViewId());
        rbWireless.setId(View.generateViewId());
        modeGroup.addView(rbWired);
        modeGroup.addView(rbWireless);
        rbWired.setChecked(true);
        c2.addView(modeGroup);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        ipField = input("헤드유닛 IP (비워두면 자동 탐색)", 3f);
        portField = input("포트", 1f);
        portField.setText("22");
        row.addView(ipField);
        row.addView(portField);
        c2.addView(row);
        passField = input("비밀번호", 1f);
        passField.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passField.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        passField.setLayoutParams(plp);
        c2.addView(passField);
        connHelp = sub("");   // 기능마다 연결 방법(selectTab)
        connHelp.setTextColor(TEXT);
        c2.addView(connHelp);

        btnConnect = button("연결 / 상태확인", ACCENT, v -> onConnectStatus());
        c2.addView(btnConnect);
        workView.addView(c2);

        // --- 기능 설치 (설치 단계): 기능 버튼 + 기능별 본문 ---
        installBox = vbox();
        featureBar = vbox();
        installBox.addView(featureBar);
        hudPane = vbox();
        aaPane = vbox();
        nbtPane = vbox();
        entryPane = vbox();
        gaugePane = vbox();
        cphudPane = vbox();
        en2Pane = vbox();
        aahudPane = vbox();
        nahPane = vbox();
        safetyPane = vbox();
        installBox.addView(hudPane);
        installBox.addView(aaPane);
        installBox.addView(nbtPane);
        installBox.addView(entryPane);
        installBox.addView(gaugePane);
        installBox.addView(cphudPane);
        installBox.addView(en2Pane);
        installBox.addView(aahudPane);
        installBox.addView(nahPane);
        installBox.addView(safetyPane);
        buildSafetyPane(safetyPane);
        workView.addView(installBox);

        // 단계 액션 버튼
        actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arlp.topMargin = dp(6);
        workView.addView(actionRow, arlp);

        // ================= CarPlay HUD 탭 =================
        // --- 설치 버전 ---
        LinearLayout c3 = card();
        c3.addView(sectionLabel("설치 버전 (릴리스)"));
        c3.addView(sub("소스를 고르고 '릴리스 불러오기'를 누르면 버전 목록이 나옵니다. 맨 위가 최신입니다."));
        sourceGroup = new RadioGroup(this);
        sourceGroup.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton rbOurs = radio("MINI용 커스텀");
        RadioButton rbUp = radio("bugfinderx 원본");
        RadioButton rbWide = radio("Wide View");
        rbOurs.setId(View.generateViewId());
        rbUp.setId(View.generateViewId());
        rbWide.setId(View.generateViewId());
        sourceGroup.addView(rbOurs);
        sourceGroup.addView(rbUp);
        sourceGroup.addView(rbWide);
        // 12/20 (the user): CarPlay HUD 는 Wide View 만 보임(MINI용 커스텀·bugfinderx 원본은 숨김, 코드 경로는 그대로)
        rbOurs.setVisibility(View.GONE);
        rbUp.setVisibility(View.GONE);
        rbWide.setChecked(true);
        sourceGroup.setOnCheckedChangeListener((g, id) -> setReleaseNames(new String[]{"(릴리스 불러오기를 누르세요)"}));
        c3.addView(sourceGroup);
        releaseSpinner = new Spinner(this);
        setReleaseNames(new String[]{"(릴리스 불러오기를 누르세요)"});
        c3.addView(releaseSpinner);
        btnLoadReleases = button("릴리스 불러오기", CARD2, v -> onLoadReleases());
        c3.addView(btnLoadReleases);
        btnPrefetch = button("미리 받기 (캐시)", CARD2, v -> onPrefetch());
        c3.addView(btnPrefetch);
        c3.addView(button("최신 빌드 전부 미리 받기", CARD2, v -> prefetchAllLatest()));
        c3.addView(sub("인터넷 될 때 미리 받아두면, 차에서 인터넷 없이도(무선 OBD) 바로 설치됩니다."));
        // 12/21: 릴리스 대신 설치 파일(zip)을 직접 고르기 — 예: BMW F 바디용 별도 빌드
        c3.addView(button("설치 파일 직접 선택 (zip)", CARD2, v -> pickLocalPayload()));
        btnLocalClear = button("직접 선택 해제 (릴리스로 설치)", CARD2, v -> clearLocalPayload());
        c3.addView(btnLocalClear);
        localPayloadInfo = sub("");
        c3.addView(localPayloadInfo);
        showLocalPayload();
        hudPane.addView(c3);

        // --- 동작 ---
        LinearLayout c4 = card();
        c4.addView(sectionLabel("동작"));
        btnInstall = button("HUD 플러그인 설치", OK, v -> onInstall());
        btnReboot = button("헤드유닛 재부팅", ACCENT, v -> onReboot());
        btnUninstall = button("되돌리기 (제거)", WARN, v -> onUninstall());
        btnStatus = button("상태확인", CARD2, v -> onConnectStatus());
        c4.addView(btnInstall);
        c4.addView(btnReboot);
        c4.addView(btnUninstall);
        // 2027-01-02: CarPlay HUD 클린 삭제 — 제거 + 그 제거가 남기는 백업·잠금·올린 파일까지 (CpCleanEngine). Android Auto 는 안 건드림
        btnCpScan = button("남은 것 점검 (읽기만)", CARD2, v -> onCpClean(false));
        btnCpClean = button("클린 삭제 (CarPlay HUD + 백업까지)", WARN, v -> onCpCleanAsk());
        c4.addView(btnCpScan);
        c4.addView(btnCpClean);
        // 2027-01-02: 전체 클린 삭제 — iDrive 앱·테마(PlCleanEngine) → CarPlay HUD(CpCleanEngine) → Android Auto·NBTApps(AaCleanEngine)
        btnAllScan = button("전체 남은 것 점검 (읽기만)", CARD2, v -> onAllClean(false));
        btnAllClean = button("전체 클린 삭제 (이 차에 설치된 것 전부)", WARN, v -> onAllCleanAsk());
        c4.addView(btnAllScan);
        c4.addView(btnAllClean);
        c4.addView(sub("전체 클린 삭제: 이 앱으로 설치한 것과 다른 프로그램(NBTApps, ID6 Apps 등)으로 설치한 것을 모두 지우고 순정으로 되돌립니다 — iDrive 앱·테마, CarPlay HUD, Android Auto·AA HUD·홈 타일, NBTApps. 안심주행 패치는 그 탭의 '복원'으로 따로."));
        c4.addView(btnStatus);
        c4.addView(button("예전 HUD 흔적 찾아 정리", CARD2, v -> onOldHud()));   // 12/20
        c4.addView(sub("예전 CarPlay HUD 위에 덮어 설치한 차에서 예전 것이 남아 HUD 화면이 잠깐씩 끼어들 때. 찾은 파일은 지우지 않고 백업 폴더로 옮깁니다(설치할 때도 자동으로 함). 끝나면 재부팅."));
        hudPane.addView(c4);

        // 12/27 (사용자 "안 쓰는 테스트·기능은 빼라"): 과속카메라 DB(CarPlay 는 앱 화면 카메라만), 순정 HUD 로그, HMI 프로세스 수집,
        // 차량 데이터 찾기, 순정 MOST 덤프, MOST 실시간·진단 연결 시험 보기를 뺌. 남은 것: 카플레이 HUD 로그.
        LinearLayout c6 = card();
        c6.addView(sectionLabel("로그 (문제 생겼을 때)"));
        c6.addView(sub("디버그 로그 켜기(초기화) → 카플레이로 안내 시작 → 턴 몇 번 지난 뒤 '카플레이 HUD 로그 가져오기'(시동 끄기 전). 받은 파일을 채팅에 올려주세요."));
        btnLogOn = button("디버그 로그 켜기(초기화)", CARD2, v -> onLogOn());
        btnLogGetOem = button("순정 HUD 로그 가져오기", CARD2, v -> onLogGet("순정 내비", "oem"));
        btnLogGetCp = button("카플레이 HUD 로그 가져오기", CARD2, v -> onLogGet("카플레이", "carplay"));
        c6.addView(btnLogOn);
        c6.addView(btnLogGetCp);
        hudPane.addView(c6);

        // ================= Android Auto 탭 =================
        buildAaPane();

        // ================= NBT AA/CP 탭 =================
        buildNbtPane();

        // ================= EntryNav2 탭 =================
        buildEntryPane();
        // ================= EntryNav2 HUD 탭 =================
        buildCpHudPane();
        buildEn2Pane();

        // ================= EntryNav2 Android Auto HUD 탭 =================
        buildAaHudPane();

        // ================= NBT Evo Android Auto HUD 탭 =================
        buildNahPane();

        // ================= iDrive 게이지 탭 =================
        buildGaugePane();

        // --- 진행 로그 ---
        LinearLayout c5 = card();
        LinearLayout logHead = new LinearLayout(this);
        logHead.setOrientation(LinearLayout.HORIZONTAL);
        logHead.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView logLbl = sectionLabel("진행 로그");
        logHead.addView(logLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button btnLogCopy = button("로그 복사", CARD2, v -> copyLogNow());
        Button btnLogSave = button("로그 저장", CARD2, v -> saveLogNow());
        LinearLayout.LayoutParams lhb = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lhb.leftMargin = dp(6); lhb.topMargin = 0;
        btnLogCopy.setLayoutParams(lhb);
        btnLogSave.setLayoutParams(lhb);
        logHead.addView(btnLogCopy);
        logHead.addView(btnLogSave);
        c5.addView(logHead);
        // 파일 받기·올리기 진행(안심주행 등): 평소엔 숨김, 전송 중에만 "받는 중 12.3 / 20.1 MB (61%)" + 막대
        progBox = new LinearLayout(this);
        progBox.setOrientation(LinearLayout.VERTICAL);
        progBox.setVisibility(View.GONE);
        progText = new TextView(this);
        progText.setTextColor(TEXT);
        progText.setTextSize(13f);
        progBar = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progBar.setMax(1000);
        progBox.addView(progText);
        progBox.addView(progBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams pbl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbl.topMargin = dp(6);
        c5.addView(progBox, pbl);
        logView = new TextView(this);
        logView.setTextColor(TEXT);
        logView.setTextSize(12.5f);
        logView.setTypeface(android.graphics.Typeface.MONOSPACE);
        logView.setPadding(dp(10), dp(10), dp(10), dp(10));
        logScroll = new ScrollView(this);
        // 페이지(바깥 ScrollView)가 손가락을 먼저 가져가지 않게: 로그를 만지는 동안은 로그만 스크롤
        logScroll.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            boolean canScroll = v.canScrollVertically(1) || v.canScrollVertically(-1);
            if (a == android.view.MotionEvent.ACTION_DOWN || a == android.view.MotionEvent.ACTION_MOVE)
                v.getParent().requestDisallowInterceptTouchEvent(canScroll);
            else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL)
                v.getParent().requestDisallowInterceptTouchEvent(false);
            return false;
        });
        logScroll.setBackgroundColor(BG);   // 카드 안에서 로그 영역을 더 어둡게 구분
        logScroll.addView(logView);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(240));
        lp.topMargin = dp(6);
        logBoxRef = withScrollbar(logScroll);
        c5.addView(logBoxRef, lp);
        col.addView(c5);
        colRef = col;
        logCardRef = c5;

        TextView ver = new TextView(this);
        ver.setText("버전 " + com.evo6.minihud.BuildConfig.VERSION_NAME + "  ·  by. Musthav");
        ver.setTextColor(SUB);
        ver.setTextSize(11f);
        ver.setGravity(Gravity.CENTER);
        ver.setPadding(0, dp(12), 0, dp(4));
        ver.setOnClickListener(v -> { log("· 앱 업데이트 확인 중…"); checkAppUpdate(true); });   // 버전 글자를 누르면 직접 확인
        col.addView(ver);

        root.addView(col);
        FrameLayout frame = withScrollbar(root);   // 메인 화면에도 파란 스크롤바 고정
        // 연결 상태 배지: 위쪽 줄(초록/빨강 원)이 스크롤로 가려지면 화면 오른쪽 위에 떠서 따라온다
        connPill = new TextView(this);
        connPill.setTextSize(12f);
        connPill.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        connPill.setPadding(dp(10), dp(5), dp(12), dp(5));
        connPill.setElevation(dp(6));
        connPill.setVisibility(View.GONE);
        connPill.setOnClickListener(v -> root.smoothScrollTo(0, 0));   // 누르면 맨 위로
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        pillLp.topMargin = dp(8);
        pillLp.rightMargin = dp(16);
        frame.addView(connPill, pillLp);
        paintPill();
        root.getViewTreeObserver().addOnScrollChangedListener(this::updatePill);
        LinearLayout split = new LinearLayout(this);
        split.setOrientation(LinearLayout.HORIZONTAL);
        split.setBackgroundColor(BG);
        split.addView(frame, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.7f));
        logSide = new LinearLayout(this);
        logSide.setOrientation(LinearLayout.VERTICAL);
        logSide.setPadding(0, dp(14), dp(14), dp(14));
        logSide.setVisibility(View.GONE);
        split.addView(logSide, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        setContentView(split);
        applyWide(isWide(getResources().getConfiguration()));
        startConnPoll();
        loadPrefs();
        selectTab(TAB_HUD);   // 첫 기능 준비(설치 단계에서 보일 패널)
        showHome();           // 처음엔 차 고르기 화면
        checkAppUpdate(false);
        initGate();
        log("준비됨. 먼저 '어떤 차를 작업할까요?'에서 차를 고르세요. 그 차에서 할 수 있는 기능만 보여줍니다.");
        refreshButtons();
    }

    private static final String SUB_HUD = "CarPlay 길안내를 계기판·HUD에 표시하는 플러그인을 설치합니다. MINI 전용 · iDrive5/6, 아날로그/디지털 계기판 공용.";
    private static final String SUB_NBT = "구형 BMW NBT(2013–2016)에 유선 Android Auto · CarPlay(JayJay3071)를 설치합니다. NBT Evo 미지원.";
    private static final String SUB_ENTRY = "BMW/MINI EntryNav2(EntryEVO) 헤드유닛에 무선·유선 Android Auto(Jiraiya43)를 설치합니다. NBT·NBT Evo 미지원.";
    private static final String SUB_CPHUD = "EntryNav2 에서 CarPlay 길안내를 순정 계기판/HUD에 그려줍니다(cerary). 먼저 RAM 설치→검증, 좋으면 영구 설치. EntryNav2 전용.";
    private static final String SUB_EN2 = "EntryNav2 에서 CarPlay 길안내를 NBT Evo 'HUD 고급설정'과 같은 화면(화살표 그림·글자·배치·차선)으로 그립니다(미니 커스텀 빌드). "
            + "원작자 렌더러를 바탕으로 함께 깔고 그 자리에서 돕니다. 시험 단계.";
    private static final String SUB_AAHUD = "EntryNav2 에서 Android Auto 길안내를 우리 Wide View 그림으로 HUD 에 띄웁니다(미니 커스텀). AA 전용 렌더러·iDrive 메뉴('AA HUD 고급설정', 커넥티드)를 함께 깔아 이 탭 하나로 끝나고, CarPlay HUD 와 따로 돕니다. 시험 단계.";
    private static final String SUB_NAH = "NBT Evo 의 Android Auto(NBT-AAD) 길안내를 HUD·계기판에 그립니다. iDrive Connected 메뉴에 'AA HUD 고급설정'이 생기고 설정은 따로 저장됩니다. "
            + "별개 플러그인: NBT-AAD 와 CarPlay HUD 고급설정은 그대로 두고 따로 설치·제거됩니다. 시험 단계.";
    private static final String SUB_GAUGE = "iDrive 8.8\" 센터 화면에 실시간 게이지(ID6 Apps)를 설치합니다. OBD 동글 없이 헤드유닛 내부 진단(HSFZ/UDS)으로 값을 읽습니다. NBT Evo 전용.";

    // 탭마다 연결 방법
    private static final String CONN_EVO = "연결 방법 (NBT Evo · iDrive6): 유선 ENET 케이블(고정 IP 169.254.199.99) 또는 무선 Wi-Fi OBD. "
            + "아이디는 root 로 자동 접속되고, 비밀번호는 한 번 넣으면 기억됩니다(기본 ts&SK412). IP는 비워두면 자동으로 찾습니다.";
    private static final String CONN_NBT = "연결 방법 (구형 NBT): 유선 ENET 케이블 권장(기본 169.254.199.99) 또는 무선 Wi-Fi OBD. "
            + "아이디는 root 로 자동 접속되고, 비밀번호는 한 번 넣으면 기억됩니다. IP는 비워두면 자동으로 찾습니다. SSH 가 먼저 열려 있어야 합니다.";
    private static final String CONN_ENTRY = "연결 방법 (EntryNav2): 유선 ENET 케이블(기본 169.254.1.0) 또는 무선 Wi-Fi OBD. "
            + "아이디는 root 로 자동 접속되고, 비밀번호는 EntryNav2 기본값(Entry0?Evo!1)이 자동으로 들어갑니다(다르면 고쳐 넣으면 기억됨). "
            + "IP는 비워두면 자동으로 찾습니다. SSH 가 먼저 열려 있어야 합니다.";
    // 12/20: 안심주행 탭에 CarPlay HUD 설명이 나오던 것
    private static final String SUB_SAFETY = "CarPlay 길안내를 목적지 없이 쓸 때도 안내음이 나오게 헤드유닛 Connectivity 를 패치합니다. 원본은 자동으로 백업되고 되돌릴 수 있습니다. NBT Evo(EVO ID6) 전용.";
    private static final String SUB_AA = "NBT Evo 에서 Android Auto 를 쓰게 해주는 NBT-AAD 를 설치합니다. 길안내는 계기판·HUD 에도 표시됩니다. MINI 전용 · iDrive6.";

    // ------------------------------------------------------------------ 텔레그램 승인 잠금

    private LinearLayout buildLockCard() {
        lockCard = card();
        lockCard.setVisibility(View.GONE);
        lockCard.addView(sectionLabel("접속 승인이 필요합니다"));
        lockBanText = sub("⛔ 이 기기는 사용할 수 없습니다. 관리자가 이 기기를 차단했습니다.");
        lockBanText.setTextColor(0xFFE5484D);
        lockBanText.setVisibility(View.GONE);
        lockCard.addView(lockBanText);
        lockCard.addView(lockHelpText = sub("닉네임을 넣고 '승인 요청'을 누르세요. 관리자가 승인하면 바로 열립니다. "
                + "무선 OBD 에 연결하면 인터넷이 끊기니, 차에 연결하기 전에 미리 승인을 받아 두세요."));
        lockNick = input("닉네임", 1f);
        lockNick.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        lockCard.addView(lockNick);
        btnLockRequest = button("승인 요청", ACCENT, v -> onAccessRequest());
        lockCard.addView(btnLockRequest);
        lockStatus = sub("");
        lockStatus.setTextColor(TEXT);
        lockCard.addView(lockStatus);
        return lockCard;
    }

    private void initGate() {
        if (!com.evo6.minihud.core.AccessGate.enabled()) return;   // 서버 설정 전: 잠금 없음
        try {   // 12/20 차단용: 앱을 지웠다 깔아도 같은 폰 ID (공장 초기화 때만 바뀜)
            com.evo6.minihud.core.AccessGate.setHardwareId("a-",
                    android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.ANDROID_ID));
        } catch (Exception ignored) { }
        // v3.2.26: Widevine(DRM) 기기 ID — 앱 재설치는 물론 대부분 기종에서 공장 초기화해도 같음. 못 읽는 기종은 건너뜀.
        // 12/21: DRM 을 여는 데 기종에 따라 수백 ms 걸려 첫 화면이 멈칫하던 것 → 따로(승인 요청·확인은 그 뒤라 대개 이미 준비됨)
        new Thread(() -> {
            android.media.MediaDrm drm = null;
            try {
                drm = new android.media.MediaDrm(new java.util.UUID(0xEDEF8BA979D64ACEL, 0xA3C827DCD51D21EDL));
                com.evo6.minihud.core.AccessGate.setHardwareId2("m-", drm.getPropertyByteArray(android.media.MediaDrm.PROPERTY_DEVICE_UNIQUE_ID));
            } catch (Throwable ignored) {
            } finally {
                if (drm != null) {
                    try { if (android.os.Build.VERSION.SDK_INT >= 28) drm.close(); else drm.release(); } catch (Throwable ignored) { }
                }
            }
        }, "minihud-hwid").start();
        final android.content.SharedPreferences sp = getSharedPreferences("minihud_access", MODE_PRIVATE);
        gate = new com.evo6.minihud.core.AccessGate(new com.evo6.minihud.core.AccessGate.Store() {
            @Override public String get(String k) { return sp.getString(k, null); }
            @Override public void put(String k, String v) {
                if (v == null) sp.edit().remove(k).commit(); else sp.edit().putString(k, v).commit();
            }
        }, "android", BuildConfig.VERSION_NAME);
        lockNick.setText(gate.lastNick());
        applyGate();
        // 인터넷이 되면 취소 여부 확인
        new Thread(() -> {
            try {
                if (gate.banned()) { if (!gate.refreshBan()) runOnUiThread(this::applyGate); }   // 차단이 풀렸으면 다시 요청 가능
                else if (!gate.revalidate()) {
                    if (!gate.banned()) log("· 승인이 취소되었습니다. 다시 요청하세요.");
                    runOnUiThread(this::applyGate);
                }
            } catch (Exception ignored) { }
        }, "access-check").start();
        // 남은 시간 표시 + 끝나면 잠금 (30초마다)
        final android.os.Handler h = new android.os.Handler(getMainLooper());
        h.postDelayed(new Runnable() {
            @Override public void run() { if (!busy) applyGate(); else updateAccessLabel(); h.postDelayed(this, 30000); }
        }, 30000);
        // 앱을 다시 열었을 때 기다리던 요청이 있으면 이어서 확인
        String pending = sp.getString("acc_req", null);
        if (pending != null && gate.current() == null && !gate.banned()) startPolling(pending);
    }

    /** 승인 상태에 맞춰 잠금 화면 / 본 화면을 보인다. */
    private void applyGate() {
        if (gate == null) return;
        boolean ok = gate.current() != null;
        boolean ban = gate.banned();
        lockCard.setVisibility(ok ? View.GONE : View.VISIBLE);
        // 12/20 차단된 기기: 요청 칸·업데이트 칸을 숨기고 안내만
        lockNick.setVisibility(ban ? View.GONE : View.VISIBLE);
        btnLockRequest.setVisibility(ban ? View.GONE : View.VISIBLE);
        if (lockBanText != null) lockBanText.setVisibility(ban ? View.VISIBLE : View.GONE);
        if (lockHelpText != null) lockHelpText.setVisibility(ban ? View.GONE : View.VISIBLE);
        if (ban) { lockStatus.setText(""); pollingId = null; }
        if (updateCard != null && ban) updateCard.setVisibility(View.GONE);
        body.setVisibility(ok ? View.VISIBLE : View.GONE);
        updateAccessLabel();
        if (!ok && hu != null) closeSession();
        if (expertMode && !expertAllowed()) setMode(false);   // 무제한이 아니면 전문가용 닫기
        if (curCar >= 0 && curCar != CAR_NBTEVO && !expertAllowed()) showHome();   // EntryNav2·NBT 도 무제한만
        if (curCar >= 0 && curTab == TAB_GAUGE && !expertAllowed()) selectTab(TAB_HUD);   // 2026-12-20: iDrive 게이지도 무제한만
        if (expertAllowed() != lastFullAccess) { lastFullAccess = expertAllowed(); rebuildFeatureButtons(); }   // 승인 종류가 바뀌면 기능 버튼(게이지)도 다시
        // 2026-12-19 사용자: 무제한 승인이면 기본은 전문가용(앱을 켜고 처음 한 번, 사용자가 직접 고르지 않았을 때만)
        if (!modeDefaulted && ok && expertAllowed()) { modeDefaulted = true; if (!modeChosen && !expertMode) setMode(true); }
    }

    private void updateAccessLabel() {
        if (gate == null) return;
        com.evo6.minihud.core.AccessGate.Grant g = gate.current();
        accessLabel.setVisibility(g == null ? View.GONE : View.VISIBLE);
        if (g != null) accessLabel.setText("승인됨: " + g.label(System.currentTimeMillis()));
    }

    private void onAccessRequest() {
        if (gate == null) return;
        final String nick = lockNick.getText().toString().trim();
        if (nick.isEmpty()) { lockStatus.setText("닉네임을 넣으세요."); return; }
        btnLockRequest.setEnabled(false);
        lockStatus.setText("요청 보내는 중…");
        new Thread(() -> {
            try {
                String id = gate.request(nick);
                startPolling(id);
            } catch (Exception e) {
                if (gate.banned()) { runOnUiThread(this::applyGate); return; }
                runOnUiThread(() -> { lockStatus.setText("요청 실패: " + e.getMessage() + " (인터넷 연결을 확인하세요)"); btnLockRequest.setEnabled(true); });
            }
        }, "access-request").start();
    }

    /** 관리자 응답을 3초마다 확인(최대 15분). */
    private void startPolling(final String id) {
        pollingId = id;
        runOnUiThread(() -> { btnLockRequest.setEnabled(false); lockStatus.setText("관리자 승인을 기다리는 중… 승인 후 열리기까지 최대 1분쯤 걸릴 수 있어요(이 화면을 열어 두세요)"); });
        new Thread(() -> {
            long until = System.currentTimeMillis() + 15 * 60 * 1000L;
            String last = null;
            while (id.equals(pollingId) && System.currentTimeMillis() < until) {
                try {
                    String st = gate.poll(id);
                    if (st.equals("approved")) {
                        pollingId = null;
                        runOnUiThread(() -> { lockStatus.setText(""); btnLockRequest.setEnabled(true); applyGate(); });
                        com.evo6.minihud.core.AccessGate.Grant g = gate.current();
                        log("· 승인되었습니다: " + (g == null ? "" : g.label(System.currentTimeMillis())));
                        return;
                    }
                    if (st.equals("banned")) {
                        pollingId = null;
                        runOnUiThread(this::applyGate);
                        return;
                    }
                    if (st.equals("rejected") || st.equals("expired")) {
                        pollingId = null;
                        final String msg = st.equals("rejected") ? "거절되었습니다." : "요청이 만료되었습니다. 다시 요청하세요.";
                        runOnUiThread(() -> { lockStatus.setText(msg); btnLockRequest.setEnabled(true); });
                        return;
                    }
                    last = null;
                } catch (Exception e) {
                    if (last == null) { last = e.getMessage(); final String m = last;
                        runOnUiThread(() -> lockStatus.setText("확인 중 오류(다시 시도 중): " + m)); }
                }
                try { Thread.sleep(3000); } catch (InterruptedException ie) { return; }
            }
            if (id.equals(pollingId)) {
                pollingId = null;
                runOnUiThread(() -> { lockStatus.setText("응답이 없습니다. 다시 요청하세요."); btnLockRequest.setEnabled(true); });
            }
        }, "access-poll").start();
    }

    // ------------------------------------------------------------------ 앱 자체 업데이트 (GitHub 공개 릴리스, 로그인 불필요)

    private static final String ACTION_INSTALL_STATUS = "com.evo6.minihud.INSTALL_STATUS";
    private LinearLayout updateCard;
    private TextView updateText;
    private Button btnUpdate;
    private volatile com.evo6.minihud.core.AppUpdate.Info pendingUpdate;

    private void buildUpdateCard(LinearLayout col) {
        updateCard = card();
        updateCard.setVisibility(View.GONE);
        updateCard.addView(sectionLabel("새 버전이 있습니다"));
        updateText = sub("");
        updateCard.addView(updateText);
        btnUpdate = button("지금 업데이트", OK, v -> onAppUpdate());
        updateCard.addView(btnUpdate);
        col.addView(updateCard);
    }

    /** 새 앱 버전 확인(백그라운드). manual=true 면 결과를 로그에 남긴다. */
    private void checkAppUpdate(final boolean manual) {
        if (gate != null && gate.banned()) { if (manual) log("· 이 기기는 사용이 차단되었습니다."); return; }
        new Thread(() -> {
            try {
                final com.evo6.minihud.core.AppUpdate.Info i = com.evo6.minihud.core.AppUpdate.check(
                        Ota.Source.APP_ANDROID, BuildConfig.VERSION_CODE, ".apk", null, null);
                if (i == null) {
                    if (manual) log("· 최신 버전입니다 (v" + BuildConfig.VERSION_NAME + ").");
                    return;
                }
                pendingUpdate = i;
                runOnUiThread(() -> {
                    updateText.setText("v" + i.version() + " 이 나왔습니다 (지금 v" + BuildConfig.VERSION_NAME
                            + "). '지금 업데이트'를 누르면 바로 받아서 설치합니다.");
                    updateCard.setVisibility(View.VISIBLE);
                    askUpdate(i);
                });
                log("· 새 앱 버전 v" + i.version() + " 이 있습니다 — 맨 위 '지금 업데이트'를 누르세요.");
            } catch (Exception e) {
                if (manual) log("· 업데이트 확인 실패: " + e.getMessage());
            }
        }, "update-check").start();
    }

    private volatile int askedBuild = -1;   // 이번 실행에서 이미 물어본 새 버전(같은 버전은 한 번만)

    /** 2026-12-19 사용자: 새 버전이 있으면 바로 확인 창. 위쪽 카드도 그대로 남는다. */
    private void askUpdate(com.evo6.minihud.core.AppUpdate.Info i) {
        if (askedBuild == i.build || isFinishing()) return;
        askedBuild = i.build;
        new android.app.AlertDialog.Builder(this)
                .setTitle("새 버전이 있습니다")
                .setMessage("v" + i.version() + " 이 나왔습니다 (지금 v" + BuildConfig.VERSION_NAME + ").\n지금 업데이트할까요?")
                .setPositiveButton("업데이트", (d, w) -> onAppUpdate())
                .setNegativeButton("나중에", null).show();
    }

    private void onAppUpdate() {
        if (gate != null && gate.banned()) { log("· 이 기기는 사용이 차단되었습니다."); return; }
        if (busy) return;
        final com.evo6.minihud.core.AppUpdate.Info i = pendingUpdate;
        if (i == null) { checkAppUpdate(true); return; }
        if (!getPackageManager().canRequestPackageInstalls()) {
            log("· 처음 한 번만: 다음 화면에서 이 앱의 '출처를 알 수 없는 앱 설치'를 허용하고, 돌아와서 '지금 업데이트'를 다시 누르세요.");
            startActivity(new android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    android.net.Uri.parse("package:" + getPackageName())));
            return;
        }
        bg("앱 업데이트", () -> {
            log("· 새 버전 v" + i.version() + " 받는 중…");
            byte[] apk = com.evo6.minihud.core.AppUpdate.download(i, this::log);
            File f = new File(getCacheDir(), "update.apk");
            try (java.io.FileOutputStream os = new java.io.FileOutputStream(f)) { os.write(apk); }
            // 받은 파일이 정말 이 앱의 더 높은 버전인지 확인
            android.content.pm.PackageInfo pi = getPackageManager().getPackageArchiveInfo(f.getAbsolutePath(), 0);
            if (pi == null || !getPackageName().equals(pi.packageName))
                throw new Exception("받은 파일이 이 앱의 설치 파일이 아닙니다.");
            long vc = android.os.Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            if (vc <= BuildConfig.VERSION_CODE) throw new Exception("받은 버전이 지금보다 높지 않습니다.");
            installApk(f);
            log("· 설치 화면이 뜨면 '업데이트'를 누르세요. 끝나면 새 버전으로 다시 열면 됩니다.");
        });
    }

    /** 안드로이드 PackageInstaller 로 설치(사용자 확인 화면은 시스템이 띄움). */
    private void installApk(File f) throws Exception {
        android.content.pm.PackageInstaller pkgi = getPackageManager().getPackageInstaller();
        android.content.pm.PackageInstaller.SessionParams sp = new android.content.pm.PackageInstaller.SessionParams(
                android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(getPackageName());
        int id = pkgi.createSession(sp);
        try (android.content.pm.PackageInstaller.Session s = pkgi.openSession(id)) {
            try (java.io.OutputStream out = s.openWrite("update.apk", 0, f.length());
                 java.io.InputStream in = new java.io.FileInputStream(f)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                s.fsync(out);
            }
            android.content.Intent cb = new android.content.Intent(this, MainActivity.class).setAction(ACTION_INSTALL_STATUS);
            int fl = android.app.PendingIntent.FLAG_UPDATE_CURRENT
                    | (android.os.Build.VERSION.SDK_INT >= 31 ? android.app.PendingIntent.FLAG_MUTABLE : 0);
            android.app.PendingIntent p = android.app.PendingIntent.getActivity(this, 0, cb, fl);
            s.commit(p.getIntentSender());
        }
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        if (intent == null || !ACTION_INSTALL_STATUS.equals(intent.getAction())) return;
        int st = intent.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, -999);
        if (st == android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @SuppressWarnings("deprecation")
            android.content.Intent confirm = intent.getParcelableExtra(android.content.Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(confirm);
            }
        } else if (st == android.content.pm.PackageInstaller.STATUS_SUCCESS) {
            log("· 업데이트 설치 완료.");
        } else {
            log("· 업데이트가 설치되지 않았습니다: " + intent.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE)
                    + " (취소했거나, 지금 앱과 서명이 다른 경우입니다)");
        }
    }

    /** 탭 한 줄(버튼 3개 균등 분할). */
    private LinearLayout tabRow(Button[] btns, int topMargin) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = topMargin;
        row.setLayoutParams(rlp);
        for (int i = 0; i < btns.length; i++) {
            Button t = btns[i];
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = i == btns.length - 1 ? 0 : dp(4);
            lp.leftMargin = i == 0 ? 0 : dp(4);
            t.setTextSize(13f);
            fitOneLine(t, 13f);
            t.setPadding(dp(6), t.getPaddingTop(), dp(6), t.getPaddingBottom());
            t.setLayoutParams(lp);
            row.addView(t);
        }
        return row;
    }

    private static boolean isEntryClass(int tab) { return tab == TAB_ENTRY || tab == TAB_CPHUD || tab == TAB_AAHUD || tab == TAB_EN2; }

    private void selectTab(int tab) {
        if (tab != TAB_AA && tab != TAB_NBT && tab != TAB_ENTRY && tab != TAB_GAUGE && tab != TAB_CPHUD && tab != TAB_SAFETY && tab != TAB_AAHUD && tab != TAB_NAH && tab != TAB_EN2) tab = TAB_HUD;
        if (tab == TAB_GAUGE && !expertAllowed()) { toast("iDrive 게이지는 무제한 승인을 받은 분만 쓸 수 있어요."); tab = TAB_HUD; }   // 2026-12-20 사용자
        // 비밀번호: EntryNav2·EntryNav2 HUD 는 따로 기억(기본 Entry0?Evo!1), 나머지 탭은 공통(기본 ts&SK412)
        boolean wasEntry = isEntryClass(curTab), isEntry = isEntryClass(tab);
        android.content.SharedPreferences sp = getSharedPreferences("minihud", MODE_PRIVATE);
        if (curTab < 0 || wasEntry != isEntry) {
            if (curTab >= 0) sp.edit().putString(wasEntry ? "pass_entry" : "pass", passField.getText().toString()).apply();
            passField.setText(isEntry ? sp.getString("pass_entry", ENTRY_PASS) : sp.getString("pass", DEFAULT_PASS));
        }
        curTab = tab;
        hudPane.setVisibility(tab == TAB_HUD ? View.VISIBLE : View.GONE);
        aaPane.setVisibility(tab == TAB_AA ? View.VISIBLE : View.GONE);
        nbtPane.setVisibility(tab == TAB_NBT ? View.VISIBLE : View.GONE);
        entryPane.setVisibility(tab == TAB_ENTRY ? View.VISIBLE : View.GONE);
        gaugePane.setVisibility(tab == TAB_GAUGE ? View.VISIBLE : View.GONE);
        cphudPane.setVisibility(tab == TAB_CPHUD ? View.VISIBLE : View.GONE);
        if (en2Pane != null) en2Pane.setVisibility(tab == TAB_EN2 ? View.VISIBLE : View.GONE);
        if (aahudPane != null) aahudPane.setVisibility(tab == TAB_AAHUD ? View.VISIBLE : View.GONE);
        if (nahPane != null) nahPane.setVisibility(tab == TAB_NAH ? View.VISIBLE : View.GONE);
        if (safetyPane != null) safetyPane.setVisibility(tab == TAB_SAFETY ? View.VISIBLE : View.GONE);
        rebuildFeatureButtons();   // 기능 버튼 색(선택=파랑) 갱신
        subView.setText(tab == TAB_AA ? SUB_AA : tab == TAB_NBT ? SUB_NBT : tab == TAB_ENTRY ? SUB_ENTRY
                : tab == TAB_GAUGE ? SUB_GAUGE : tab == TAB_CPHUD ? SUB_CPHUD : tab == TAB_EN2 ? SUB_EN2 : tab == TAB_AAHUD ? SUB_AAHUD
                : tab == TAB_NAH ? SUB_NAH : tab == TAB_SAFETY ? SUB_SAFETY : SUB_HUD);
        connHelp.setText(tab == TAB_NBT ? CONN_NBT : isEntryClass(tab) ? CONN_ENTRY : CONN_EVO);
        sp.edit().putInt("tab", tab).apply();
        // 자동 로드 없음: 릴리스는 '릴리스 불러오기'를 눌렀을 때만 받는다(GitHub API 한도 보호).
    }

    // ------------------------------------------------------------------ 차 고르기 / 대화형 마법사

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

    /** 차 카드 한 장. '이 차예요'를 누르면 그 차의 작업(마법사) 화면으로. */
    private View carCardView(int car, String name, String canDo) {
        LinearLayout c = card();
        TextView t = new TextView(this);
        t.setText(name); t.setTextColor(TEXT); t.setTextSize(17f);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        c.addView(t);
        TextView can = new TextView(this);
        can.setText("할 수 있는 일: " + canDo);
        can.setTextColor(ACCENT); can.setTextSize(12f);
        can.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.topMargin = dp(4); cl.bottomMargin = dp(8);
        c.addView(can, cl);
        c.addView(button("이 차예요  →", ACCENT, v -> selectCar(car)));
        return c;
    }

    /** 진행 단계 칩(준비·연결·기능 설치·마무리). */
    private LinearLayout buildStepChips() {
        stepChips = new LinearLayout(this);
        stepChips.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10); lp.bottomMargin = dp(2);
        stepChips.setLayoutParams(lp);
        int n = STEP_NAMES.length;
        chipNums = new TextView[n]; chipTexts = new TextView[n];
        for (int i = 0; i < n; i++) {
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            TextView num = new TextView(this);
            num.setText(String.valueOf(i + 1));
            num.setTextColor(0xFFFFFFFF); num.setTextSize(11f);
            num.setGravity(Gravity.CENTER);
            num.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL); g.setColor(CARD2);
            num.setBackground(g);
            chip.addView(num, new LinearLayout.LayoutParams(dp(22), dp(22)));
            TextView txt = new TextView(this);
            txt.setText(" " + STEP_NAMES[i]);
            txt.setTextColor(SUB); txt.setTextSize(11f); fitOneLine(txt, 11f);
            chip.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));  // a width to fit into (autosize)
            chipNums[i] = num; chipTexts[i] = txt;
            stepChips.addView(chip, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        return stepChips;
    }

    private void updateStepChips(int n) {
        if (chipNums == null) return;
        for (int i = 0; i < chipNums.length; i++) {
            boolean active = i == n, done = i < n;
            int col = active ? ACCENT : done ? OK : CARD2;
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL); g.setColor(col);
            chipNums[i].setBackground(g);
            chipNums[i].setText(done ? "✓" : String.valueOf(i + 1));
            chipTexts[i].setTextColor(active ? TEXT : SUB);
        }
    }

    /** 현재 차의 기능 버튼(선택=파랑). */
    private void rebuildFeatureButtons() {
        if (featureBar == null || curCar < 0) return;
        featureBar.removeAllViews();
        int[] fs = carFeatures(curCar);
        LinearLayout rowB = new LinearLayout(this);
        rowB.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < fs.length; i++) {
            final int idx = fs[i];
            boolean on = idx == curTab || (idx == TAB_CPHUD && curTab == TAB_EN2);   // 원작자/커스텀은 한 기능
            Button b = button(featureName(idx), on ? ACCENT : CARD2, v -> selectTab(idx == TAB_CPHUD ? cpHudTab() : idx));
            b.setTextSize(13f); fitOneLine(b, 13f);
            b.setPadding(dp(4), dp(10), dp(4), dp(10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = i == fs.length - 1 ? 0 : dp(4);
            lp.topMargin = dp(6);
            b.setLayoutParams(lp);
            rowB.addView(b);
        }
        featureBar.addView(rowB);
    }

    private Button modeButton(String label, boolean forExpert) {
        Button b = button(label, (forExpert == expertMode) ? ACCENT : CARD2, v -> { modeChosen = true; setMode(forExpert); });
        b.setTextSize(12f);
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(4);
        b.setLayoutParams(lp);
        return b;
    }

    private void updateModeButtons() {
        if (tabBeginner != null) roundBg(tabBeginner, expertMode ? CARD2 : ACCENT);
        if (tabExpert != null) roundBg(tabExpert, expertMode ? ACCENT : CARD2);
    }

    /** 차 고르기 화면으로. */
    private void showHome() {
        curCar = -1;
        if (workView != null) workView.setVisibility(View.GONE);
        if (homeView != null) homeView.setVisibility(View.VISIBLE);
        if (subView != null) subView.setVisibility(View.VISIBLE);   // 홈에선 설명 보임
    }

    /** 프로그램 종료(확인 후). */
    private void quitApp() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("종료").setMessage("프로그램을 종료할까요?")
                .setPositiveButton("종료", (d, w) -> { try { closeSession(); } catch (Exception ignored) {} finishAffinity(); System.exit(0); })
                .setNegativeButton("취소", null).show();
    }

    // ===================== 최신 빌드 전부 미리 받기 (버튼) =====================

    /** '최신 빌드 전부 미리 받기' 버튼: 인터넷(유선/Wi-Fi) 확인 후 모든 기능의 최신 빌드를 미리 받아둔다(무선 OBD 대비). */
    private void prefetchAllLatest() { prefetchAll(true); }

    // 초보용 대화의 '최신 릴리스 미리 다운로드' 결과(2026-12-19): 받은 수, 못 받은 수, 인터넷 없음
    private volatile int pfOk, pfFail;
    private volatile boolean pfNoNet;

    /** retryDialog: 인터넷이 없을 때 다시 시도 창을 띄울지(버튼). 대화에서는 대화가 직접 묻는다. */
    private void prefetchAll(boolean retryDialog) {
        if (busy) { log("· 다른 작업이 끝난 뒤 다시 시도하세요."); toast("다른 작업이 진행 중이에요. 끝난 뒤 다시 눌러 주세요."); return; }
        pfOk = pfFail = 0; pfNoNet = false;
        bg("최신 빌드 미리 받기", () -> {
            if (!internetOk()) {
                pfNoNet = true;
                log("✗ 인터넷에 연결돼 있지 않아요. 유선 또는 Wi-Fi로 연결한 뒤 다시 받아 주세요.");
                if (retryDialog) runOnUiThread(this::showPrefetchRetry);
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
        new android.app.AlertDialog.Builder(this)
                .setTitle("인터넷 확인")
                .setMessage("인터넷에 연결돼 있지 않습니다.\n유선 또는 Wi-Fi로 연결한 뒤 다시 시도할까요?")
                .setPositiveButton("다시 시도", (d, w) -> prefetchAllLatest())
                .setNegativeButton("취소", null).show();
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

    /** 차를 골라 작업(마법사) 화면으로. 첫 기능을 준비하고 1단계부터 안내. */
    private void selectCar(int car) {
        if (car != CAR_NBTEVO && !expertAllowed()) { toast("엔트리내비2·NBT 는 무제한 승인을 받은 분만 쓸 수 있어요."); return; }   // 2026-12-19 사용자: EntryNav2·NBT 는 무제한 승인만
        curCar = car;
        workHeadLabel.setText("내 차: " + carName(car));
        int[] fs = carFeatures(car);
        selectTab(fs.length > 0 ? fs[0] : TAB_HUD);   // 첫 기능 준비(+기능 버튼 갱신)
        if (chatArea != null) chatArea.removeAllViews();
        homeView.setVisibility(View.GONE);
        workView.setVisibility(View.VISIBLE);
        if (subView != null) subView.setVisibility(View.GONE);   // 작업 화면에선 상단 설명 숨김(위쪽 여백 줄이기)
        wizStep = -1;
        setMode(expertMode);   // 초보면 setMode(false)가 빈 채팅을 보고 convStart() 시작
    }

    /** 초보(대화) ↔ 전문가(한 화면) 전환. 안드로이드는 보이기/숨기기로. */
    /** 전문가용(2026-12-19 사용자): 무제한 승인만. 승인 잠금이 꺼진 빌드(gate 없음)는 그대로 쓸 수 있다. */
    private boolean modeChosen, modeDefaulted;   // 모드 버튼을 직접 눌렀는지 / 무제한 기본값을 이미 적용했는지

    private boolean lastFullAccess = true;   // 기능 버튼을 마지막으로 그린 때의 무제한 승인 여부

    private boolean expertAllowed() {
        if (gate == null) return true;
        com.evo6.minihud.core.AccessGate.Grant g = gate.current();
        return g != null && g.exp == 0 && !g.once();
    }

    private void setMode(boolean expert) {
        if (expert && !expertAllowed()) { toast("전문가용은 무제한 승인을 받은 분만 쓸 수 있어요. 초보용으로 진행해 주세요."); expert = false; }
        expertMode = expert;
        updateModeButtons();
        if (curCar < 0) return;   // 홈에선 모드만 기억(들어갈 때 적용)
        boolean beg = !expert;
        stepChips.setVisibility(beg ? View.VISIBLE : View.GONE);
        chatArea.setVisibility(beg ? View.VISIBLE : View.GONE);
        actionRow.setVisibility(View.GONE);                    // 대화형에선 하단 액션바 미사용
        c1Ref.setVisibility(expert ? View.VISIBLE : View.GONE);
        c2Ref.setVisibility(expert ? View.VISIBLE : View.GONE);
        installBox.setVisibility(expert ? View.VISIBLE : View.GONE);
        if (beg && chatArea != null && chatArea.getChildCount() == 0) convStart();
    }

    // ===================== 대화형 챗 엔진 =====================

    private static final class Choice { final String label; final Runnable act; Choice(String l, Runnable a){ label=l; act=a; } }
    private Choice ch(String label, Runnable act) { return new Choice(label, act); }

    private void aiSay(String text) { addBubble(com.evo6.minihud.core.Ota.hideUrls(text), true); }   // 오류 글의 주소도 안 보이게

    /** 말풍선 추가: ai=true 왼쪽(아바타+스틸블루), false 오른쪽(파란 내 말풍선). */
    private void addBubble(String text, boolean ai) {
        if (chatArea == null) return;
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dp(6);
        line.setLayoutParams(llp);
        if (ai) {
            TextView av = new TextView(this);
            av.setText("AI"); av.setTextColor(0xFFFFFFFF); av.setTextSize(10f);
            av.setGravity(Gravity.CENTER);
            av.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            android.graphics.drawable.GradientDrawable ag = new android.graphics.drawable.GradientDrawable();
            ag.setShape(android.graphics.drawable.GradientDrawable.OVAL); ag.setColor(ACCENT);
            av.setBackground(ag);
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(dp(26), dp(26));
            al.rightMargin = dp(8); al.topMargin = dp(2);
            line.addView(av, al);
        } else {
            View glue = new View(this);
            line.addView(glue, new LinearLayout.LayoutParams(0, dp(1), 1f));   // 오른쪽으로 밀기
        }
        TextView bubble = new TextView(this);
        bubble.setText(text); bubble.setTextColor(ai ? TEXT : 0xFFFFFFFF); bubble.setTextSize(13.5f);
        bubble.setPadding(dp(12), dp(10), dp(12), dp(10));
        bubble.setMaxWidth(dp(260));
        android.graphics.drawable.GradientDrawable bgd = new android.graphics.drawable.GradientDrawable();
        bgd.setCornerRadius(dp(14)); bgd.setColor(ai ? 0xFF27405F : ACCENT);   // AI=스틸블루, 나=파랑
        bubble.setBackground(bgd);
        line.addView(bubble, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        chatArea.addView(line);
        chatScrollToBottom();
    }

    /** 선택지(오른쪽에 쌓인 파란 말풍선). 하나 누르면 그 선택을 내 말풍선으로 남기고 다음으로. */
    private void choices(Choice... cs) {
        if (chatArea == null) return;
        choicesRow = vbox();
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        choicesRow.setLayoutParams(rlp);
        final LinearLayout box = choicesRow;
        for (final Choice c : cs) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = dp(6);
            line.setLayoutParams(llp);
            View glue = new View(this);
            line.addView(glue, new LinearLayout.LayoutParams(0, dp(1), 1f));
            TextView b = new TextView(this);
            b.setText(c.label); b.setTextColor(0xFFFFFFFF); b.setTextSize(13.5f);
            b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            b.setPadding(dp(14), dp(11), dp(14), dp(11));
            b.setMaxWidth(dp(280));
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setCornerRadius(dp(14)); g.setColor(ACCENT);
            b.setBackground(g);
            b.setOnClickListener(v -> {
                if (choicesRow == box && chatArea != null) chatArea.removeView(box);
                choicesRow = null;
                addBubble(c.label, false);     // 고른 답을 내 말풍선으로
                c.act.run();
            });
            line.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            box.addView(line);
        }
        chatArea.addView(box);
        chatScrollToBottom();
    }

    private void chatScrollToBottom() {
        if (rootScroll != null) rootScroll.post(() -> rootScroll.fullScroll(View.FOCUS_DOWN));
    }

    /** 비동기 작업(trigger)이 끝날 때까지 기다렸다가 onDone 실행(busy 폴링). */
    private void convRun(Runnable trigger, Runnable onDone) {
        lastError = null;
        trigger.run();
        final android.os.Handler h = new android.os.Handler(getMainLooper());
        h.postDelayed(new Runnable() {
            @Override public void run() { if (busy) h.postDelayed(this, 150); else onDone.run(); }
        }, 350);
    }

    // ===================== 대화 흐름 =====================

    /** 초보용 시작(2026-12-19 사용자): 시작할 때마다(처음 화면에서 돌아와도) 최신 릴리스를 모두 미리 받을지 먼저 묻는다(차에서 무선 OBD 는 인터넷이 없을 수 있음). */
    private void convStart() {
        updateStepChips(0);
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
        updateStepChips(0);
        aiSay(carName(curCar) + " 작업을 시작할게요. 이 작업은 헤드유닛 고장 위험이 있고 책임은 본인에게 있어요. "
                + "차는 정차한 채로 시동(ACC)을 켜 주세요. (SSH 는 이미 열려 있어야 해요.) 준비됐나요?");
        choices(
                ch("네, 확인했어요", () -> { ck1.setChecked(true); ck2.setChecked(true); refreshButtons(); convConnMethod(); }),
                ch("아니요 (처음으로)", this::showHome)
        );
    }

    private void convConnMethod() {
        updateStepChips(1);
        aiSay("헤드유닛에 어떻게 연결할까요?");
        choices(
                ch("유선 (ENET/USB 케이블)", () -> { setConnMode(0); convConnect(); }),
                ch("무선 (Wi-Fi OBD)", () -> { setConnMode(1); convConnect(); })
        );
    }

    private void setConnMode(int which) {
        if (modeGroup != null && modeGroup.getChildAt(which) instanceof RadioButton)
            ((RadioButton) modeGroup.getChildAt(which)).setChecked(true);
    }

    private void convConnect() {
        if (testMode) {
            aiSay("테스트 모드예요. 실제 차량에는 연결하지 않고 연결된 것처럼 진행해요. 잠깐만요…");
            convRun(() -> bg("테스트 연결", () -> { Thread.sleep(400); log("· (테스트) 헤드유닛 탐색…"); Thread.sleep(500); log("· (테스트) 연결 성공"); }),
                    () -> { setDot(true); aiSay("연결됐어요 ✓ (테스트)"); convPickFeature(); });
            return;
        }
        aiSay("연결할게요. IP·포트·비밀번호는 자동으로 맞춰요. 잠깐만요…");
        if (ipField != null) ipField.setText("");   // 자동 탐색
        convRun(() -> { if (curTab == TAB_CPHUD) onCpStatus(); else if (curTab == TAB_EN2) onEn2Status(); else if (curTab == TAB_AAHUD) onAhStatus(); else onConnectStatus(); }, () -> {
            boolean ok = lastError == null && hu != null && hu.alive();
            setDot(ok);
            if (ok) { aiSay("연결됐어요 ✓"); convPickFeature(); }
            else {
                aiSay("연결이 안 됐어요" + (lastError != null ? " (" + lastError + ")" : "") + ". 어떻게 할까요?");
                choices(ch("다시 연결", this::convConnect),
                        ch("연결 방법 다시 고르기", this::convConnMethod),
                        ch("처음으로", this::showHome));
            }
        });
    }

    private void setDot(boolean on) {
        if (connDot != null && connDot.getBackground() instanceof android.graphics.drawable.GradientDrawable)
            ((android.graphics.drawable.GradientDrawable) connDot.getBackground()).setColor(on ? OK : BAD);
        connOn = on;
        paintPill();
    }

    private static boolean isWide(android.content.res.Configuration c) { return c.screenWidthDp >= 700; }

    /** 폴드를 펴고 접을 때(액티비티는 다시 만들지 않음: configChanges) 로그 카드를 오른쪽 칸 ↔ 원래 자리로 옮긴다. */
    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        applyWide(isWide(c));
    }

    private void applyWide(boolean wide) {
        if (logCardRef == null || colRef == null || logSide == null) return;
        if (wide && logCardRef.getParent() == colRef) {
            logIndex = colRef.indexOfChild(logCardRef);
            colRef.removeView(logCardRef);
            logSide.addView(logCardRef, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            lp.topMargin = dp(6);
            logBoxRef.setLayoutParams(lp);   // 로그가 오른쪽 칸 높이를 다 씀
            logSide.setVisibility(View.VISIBLE);
        } else if (!wide && logCardRef.getParent() == logSide) {
            logSide.removeView(logCardRef);
            colRef.addView(logCardRef, logIndex >= 0 && logIndex <= colRef.getChildCount() ? logIndex : colRef.getChildCount());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(240));
            lp.topMargin = dp(6);
            logBoxRef.setLayoutParams(lp);
            logSide.setVisibility(View.GONE);
        }
    }

    /** 떠 있는 연결 배지의 글자·색(원과 같은 초록/빨강). */
    private void paintPill() {
        if (connPill == null) return;
        connPill.setText(connOn ? "●  연결됨" : "●  연결 안 됨");
        connPill.setTextColor(0xFF08121F);   // 밝은 초록·빨강 위에서 잘 보이게 어두운 글자
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(((connOn ? OK : BAD) & 0x00FFFFFF) | 0xE6000000);   // 원과 같은 색, 살짝 투명
        connPill.setBackground(bg);
    }

    /** 위쪽 줄이 화면 밖으로 나가면 배지를 보이고, 다시 보이면 숨긴다. */
    private void updatePill() {
        if (connPill == null || headRow == null || rootScroll == null) return;
        boolean hidden = rootScroll.getScrollY() > headRow.getBottom();
        int vis = hidden ? View.VISIBLE : View.GONE;
        if (connPill.getVisibility() != vis) connPill.setVisibility(vis);
    }

    private void convPickFeature() {
        updateStepChips(2);
        aiSay("무엇을 설치할까요?");
        int[] fs = carFeatures(curCar);
        Choice[] cs = new Choice[fs.length + 2];
        for (int i = 0; i < fs.length; i++) {
            final int idx = fs[i];
            if (idx == TAB_SAFETY) {
                cs[i] = ch("CarPlay 안심주행 패치", () -> { selectTab(idx); convSafetyStart(); });
            } else {
                cs[i] = ch(featureName(idx) + " 설치", () -> { selectTab(idx == TAB_CPHUD ? cpHudTab() : idx); convLoadRelease(); });
            }
        }
        cs[fs.length] = ch("문제가 있어요 → 복구(되돌리기)", this::convPickRestore);   // 12/21: 설치 없이 복구만
        cs[fs.length + 1] = ch("처음으로", this::showHome);
        choices(cs);
    }

    /** 12/21 (사용자): 초보용에서도 설치 없이 바로 복구 — 기능을 고르면 전문가용 '되돌리기'와 같은 동작. */
    private void convPickRestore() {
        updateStepChips(2);
        aiSay("어떤 기능을 순정으로 되돌릴까요? (전문가용 '되돌리기'와 같아요)");
        int[] fs = carFeatures(curCar);
        Choice[] cs = new Choice[fs.length + 1];
        for (int i = 0; i < fs.length; i++) {
            final int idx = fs[i];
            if (idx == TAB_SAFETY) {
                cs[i] = ch("CarPlay 안심주행 패치 복구", () -> { selectTab(idx); convConfirmRestore(true); });
            } else {
                cs[i] = ch(featureName(idx) + " 복구", () -> { selectTab(idx == TAB_CPHUD ? cpHudTab() : idx); convConfirmRestore(false); });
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
                cs[i] = ch(r.label() + (i == 0 ? "  (최신)" : ""), () -> { convSetReleaseIndex(idx); convConfirmInstall(r.tag); });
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
        afterLocalPick = this::convAfterLocalPick;
        pickLocalPayload();
    }

    private void convAfterLocalPick() {
        if (localPayloadOn()) convAskLocal();
        else {
            aiSay("설치 파일을 고르지 않았거나 CarPlay HUD 설치 파일이 아니에요" + (lastError != null ? " (" + lastError + ")" : "") + ". 어떻게 할까요?");
            choices(ch("다시 고르기", this::convPickLocal), ch("릴리스로 설치", () -> { convSkipLocal = true; convLoadRelease(); }), ch("다른 기능", this::convPickFeature));
        }
    }

    private void convConfirmInstall(String tag) {
        aiSay(featureName(curTab) + " · " + tag + " 을(를) 설치할까요?");
        choices(
                ch("설치할게요", this::convInstall),
                ch("다른 버전", this::convLoadRelease),
                ch("취소", this::convPickFeature)
        );
    }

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
            updateStepChips(2);
            aiSay("설치를 시작할게요. (테스트라 실제로는 아무것도 바뀌지 않아요) 아래 '진행 로그'를 보세요…");
            convRun(() -> bg("테스트 설치", () -> {
                String[] steps = {"· (테스트) 내려받기…", "· (테스트) 검증…", "· (테스트) 적용…", "· (테스트) 마무리…"};
                for (String s : steps) { Thread.sleep(600); log(s); }
                log("✓ (테스트) 설치 완료");
            }), () -> {
                updateStepChips(3);
                aiSay("설치가 끝났어요! ✓ (테스트) 이제 어떻게 할까요?");
                choices(ch("완료(재부팅)", this::convReboot), ch("복구(문제시)", this::convUninstall),
                        ch("추가 설치", this::convPickFeature), ch("프로그램 종료", this::quitApp));
            });
            return;
        }
        updateStepChips(2);
        aiSay("설치를 시작할게요. 아래 '진행 로그'에 진행 상황이 나와요…");
        convRun(this::convInstallForTab, () -> {
            if (lastError == null) {
                updateStepChips(3);
                aiSay("설치가 끝났어요! ✓ 이제 어떻게 할까요?");
                choices(ch("완료(재부팅)", this::convReboot), ch("복구(문제시)", this::convUninstall),
                        ch("추가 설치", this::convPickFeature), ch("프로그램 종료", this::quitApp));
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

    private SafetyEngine safety() {
        if (safety == null) {
            java.io.File dir = new java.io.File(getFilesDir(), "safety-backups");
            safety = new SafetyEngine(new SafetyEngine.Ui() {
                public void log(String line) { MainActivity.this.log(line); }
                public void step(String title) { MainActivity.this.log("── " + title); }
                public void progress(String label, long done, long total) { showProgress(label, done, total); }
                public boolean confirm(String message) {
                    final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
                    final boolean[] r = {false};
                    runOnUiThread(() -> new android.app.AlertDialog.Builder(MainActivity.this)
                            .setTitle("확인").setMessage(message)
                            .setPositiveButton("예", (d, w) -> { r[0] = true; latch.countDown(); })
                            .setNegativeButton("아니요", (d, w) -> { r[0] = false; latch.countDown(); })
                            .setOnCancelListener(d -> latch.countDown())
                            .show());
                    try { latch.await(); } catch (InterruptedException ignored) {}
                    return r[0];
                }
            }, dir);
        }
        return safety;
    }

    /** 전문가용 안심주행 패널. */
    private void buildSafetyPane(LinearLayout root) {
        root.addView(sectionLabel("CarPlay 안심주행 (무목적지 안내음)"));
        root.addView(sub("목적지를 넣지 않아도 길안내 음성이 나오게 Connectivity 를 패치합니다. 원본은 자동 백업되어 언제든 복원할 수 있어요. NBT Evo(EVO ID6) 전용."));
        safetyUsb = new CheckBox(this);
        safetyUsb.setText("USB에도 원본 백업 (t_Connectivity.orig)");
        safetyUsb.setTextColor(TEXT);
        root.addView(safetyUsb);
        root.addView(button("진단", CARD2, v -> safetyRun("안심주행 진단", () -> safety().diagnose())));
        root.addView(button("패치", OK, v -> safetyRun("안심주행 패치", () -> safety().patch(safetyUsb.isChecked()))));
        root.addView(button("상태 확인", CARD2, v -> safetyRun("안심주행 상태", () -> safety().status())));
        root.addView(button("재부팅", CARD2, v -> safetyRun("안심주행 재부팅", () -> safety().rebootViaSsh(false))));
        root.addView(button("원본 복원(.orig)", WARN, v -> safetyRun("안심주행 복원", () -> safety().restoreFromOrig())));
        root.addView(button("원본파일 저장", ACCENT, v -> onSafetySaveOrig()));
        root.addView(sub("'원본파일 저장'은 차량의 원본 Connectivity(백업 .orig, 없으면 원본 상태의 라이브 파일)를 원하는 위치에 저장합니다 — 개인 백업용."));
    }

    private static final int REQ_SAVE_ORIG = 4701;

    /** 원본 파일을 원하는 위치에 저장(SAF 문서 생성 → 받은 뒤 그 위치에 기록). */
    private void onSafetySaveOrig() {
        if (busy) { log("· 다른 작업이 끝난 뒤 다시 시도하세요."); toast("다른 작업이 진행 중이에요. 끝난 뒤 다시 눌러 주세요."); return; }
        if (hu == null || !hu.alive()) { log("· 먼저 '연결 / 상태확인'으로 헤드유닛에 연결하세요."); return; }
        android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT);
        it.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        it.setType("application/octet-stream");
        it.putExtra(android.content.Intent.EXTRA_TITLE, safety().originalFileName());
        try { startActivityForResult(it, REQ_SAVE_ORIG); }
        catch (Exception e) { log("· 저장 위치 선택 화면을 열 수 없습니다: " + e.getMessage()); }
    }

    @Override
    protected void onActivityResult(int req, int res, android.content.Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_LOCAL_PAYLOAD) {
            Runnable after = afterLocalPick;
            afterLocalPick = null;
            if (res == RESULT_OK && data != null && data.getData() != null) {
                final android.net.Uri u = data.getData();
                if (after != null) convRun(() -> onLocalPayloadPicked(u), after);
                else onLocalPayloadPicked(u);
            } else if (after != null) after.run();
            return;
        }
        if (req == REQ_TILE_IMG) {
            if (res == RESULT_OK && data != null && data.getData() != null) onTileImagePicked(data.getData());
            else tilePending = null;
            return;
        }
        if (req != REQ_SAVE_ORIG || res != RESULT_OK || data == null || data.getData() == null) return;
        final android.net.Uri uri = data.getData();
        if (hu == null || !hu.alive()) { log("· 연결이 끊겼습니다. 다시 연결 후 시도하세요."); return; }
        safety().attach(hu);
        bg("안심주행 원본 저장", () -> {
            byte[] d = safety().fetchOriginal();
            try (java.io.OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new java.io.IOException("저장 위치에 쓸 수 없습니다.");
                os.write(d);
            }
            log("· 원본 저장 완료 (" + String.format("%,d", d.length) + " 바이트)");
        });
    }

    private void safetyRun(String what, Task t) {
        if (busy) { log("· 다른 작업이 끝난 뒤 다시 시도하세요."); toast("다른 작업이 진행 중이에요. 끝난 뒤 다시 눌러 주세요."); return; }
        if (hu == null || !hu.alive()) { log("· 먼저 '연결 / 상태확인'으로 헤드유닛에 연결하세요."); return; }
        safety().attach(hu);
        bg(what, t);
    }

    private void convSafetyStart() {
        updateStepChips(2);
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
        aiSay("패치를 시작할게요. 아래 '진행 로그'를 봐 주세요…");
        convRun(() -> bg("안심주행 패치", () -> safety().patch(false)), () -> {
            if (lastError == null) { aiSay("패치가 끝났어요! ✓ 재부팅하면 적용돼요."); convSafetyDone(); }
            else { aiSay("패치 중 멈췄어요: " + lastError); choices(ch("다시 시도", this::convSafetyStart), ch("다른 기능", this::convPickFeature), ch("처음으로", this::showHome)); }
        });
    }

    private void convSafetyDone() {
        updateStepChips(3);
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

    // ---------- 탭별 디스패치(기존 핸들러 재사용) ----------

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
        Spinner s = curTab == TAB_AA ? aaReleaseSpinner : curTab == TAB_NBT ? nbtReleaseSpinner
                : curTab == TAB_ENTRY ? entryReleaseSpinner : curTab == TAB_GAUGE ? gaugeReleaseSpinner
                : curTab == TAB_CPHUD ? cphudReleaseSpinner : curTab == TAB_EN2 ? en2ReleaseSpinner : curTab == TAB_AAHUD ? aahudReleaseSpinner
                : curTab == TAB_NAH ? nahReleaseSpinner : releaseSpinner;
        if (s != null && i >= 0 && i < s.getCount()) s.setSelection(i);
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
            default:        onReboot(); break;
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

    // ---------- 테스트 모드 토글 ----------

    private Button testToggleButton() {
        Button b = button("테스트", testMode ? WARN : CARD2, v -> toggleTest());
        b.setTextSize(12f);
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private void toggleTest() {
        testMode = !testMode;
        if (tabTest != null) { tabTest.setText(testMode ? "테스트 종료" : "테스트"); roundBg(tabTest, testMode ? WARN : CARD2); tabTest.setTextColor(testMode ? 0xFF08121F : 0xFFFFFFFF); }
        log(testMode ? "· 테스트 모드 켜짐 — 실제 차량 연결 없이 연습만 합니다(아무것도 바뀌지 않음)."
                     : "· 테스트 모드 꺼짐 — 이제부터 실제로 동작합니다.");
        if (curCar >= 0 && !expertMode && chatArea != null) {
            aiSay(testMode ? "테스트 모드를 켰어요. 실제 차량에 연결하지 않고 연결·설치를 흉내만 내며 끝까지 연습할 수 있어요. 아무것도 실제로 바뀌지 않아요."
                           : "테스트 모드를 껐어요. 이제부터는 실제로 동작하니 차량 연결을 확인하세요.");
        }
    }

    // ------------------------------------------------------------------ EntryNav2 탭 (Jiraiya43)

    private void buildEntryPane() {
        LinearLayout e1 = card();
        e1.addView(sectionLabel("EntryNav2 Android Auto 버전 (Jiraiya43)"));
        e1.addView(sub("'릴리스 불러오기'로 버전 목록을 받고 버전을 고르세요. 맨 위가 최신이고, [프리릴리스]는 시험판입니다. 설치는 그 버전의 entrynav2-android-auto-…-armhf.tar 를 씁니다."));
        entryReleaseSpinner = new Spinner(this);
        setReleaseNames(entryReleaseSpinner, new String[]{"(릴리스 불러오기를 누르세요)"});
        e1.addView(entryReleaseSpinner);
        btnEntryLoad = button("릴리스 불러오기", CARD2, v -> onEntryLoadReleases());
        btnEntryPrefetch = button("미리 받기 (캐시)", CARD2, v -> onEntryPrefetch());
        e1.addView(btnEntryLoad);
        e1.addView(btnEntryPrefetch);
        e1.addView(sub("인터넷 될 때 미리 받아두면 차에서 인터넷 없이도 설치됩니다. 아카이브는 SHA-256, 안의 파일은 MD5SUMS 로 검증합니다."));
        entryPane.addView(e1);

        LinearLayout e2 = card();
        e2.addView(sectionLabel("동작"));
        btnEntryCheck = button("차량 확인 (설치 안 함)", CARD2, v -> onEntryCheck());
        btnEntryInstall = button("EntryNav2 설치", OK, v -> onEntryInstall());
        btnEntryReboot = button("헤드유닛 재부팅", ACCENT, v -> onEntryReboot());
        btnEntryUninstall = button("되돌리기 (제거)", WARN, v -> onEntryUninstall());
        btnEntryStatus = button("상태확인", CARD2, v -> onEntryStatus());
        e2.addView(btnEntryCheck);
        e2.addView(btnEntryInstall);
        e2.addView(btnEntryReboot);
        e2.addView(btnEntryUninstall);
        e2.addView(btnEntryStatus);
        e2.addView(sub("설치는 먼저 차량 확인(라이브러리·함수 확인, aa-supervisor --compat)을 하고, 막히는 항목(@block)이 있으면 아무것도 바꾸지 않고 멈춥니다. 설치 후 '헤드유닛 재부팅'을 해야 Media → Android Auto 메뉴가 나타납니다. 이미 설치돼 있으면 iDrive 에서 'Stop Android Auto' 를 먼저 누르세요."));
        entryPane.addView(e2);

        LinearLayout e3 = card();
        e3.addView(sectionLabel("알아둘 것"));
        e3.addView(sub("· BMW/MINI EntryNav2(EntryEVO) 헤드유닛 전용입니다(1280×480, 800×480, 1440×540 화면). NBT·NBT Evo 에는 설치하지 않습니다(연결하면 확인 후 중단)."));
        e3.addView(sub("· 개발자 설치 안내(docs/INSTALLATION.md)의 명령을 그대로 실행합니다. 건드리는 곳은 /opt/aa 와 /opt/hmi/data/ro/Plugins/EntryAad 두 폴더뿐이고, 시스템은 복사하는 동안만 쓰기 가능이 됩니다. 제거하면 두 폴더와 설정(/var/local/data/AA)을 지웁니다."));
        e3.addView(sub("· 처음 쓸 때: Media → Android Auto → Start Android Auto, 폰을 블루투스로 연결하고 폰에서 차를 허용. 무선이 안 되는 차는 메뉴의 'USB cable instead of wireless' 로 케이블 연결."));
        e3.addView(sub("· 한 번 설치한 뒤에는 새 버전을 USB 메모리로도 업데이트할 수 있습니다(메뉴의 Update from USB stick)."));
        e3.addView(sub("· 시험 단계(1.0 이전)이며 개발자 차량 한 대와 사용자 보고로만 확인됐습니다. github.com/Jiraiya43/EntryNav2-Android-Auto 를 꼭 읽으세요. 라이선스: PolyForm Noncommercial 1.0.0 (무료·판매 금지)."));
        entryPane.addView(e3);
    }

    private void onEntryLoadReleases() {
        if (busy) return;
        bg("EntryNav2 릴리스", () -> {
            log("· EntryNav2 릴리스 (한글판 MINI_EN2_Android_Auto, 없으면 Jiraiya43 원본)");
            List<Ota.Release> rs = Ota.listEntryLatest(this::log);
            this.entryReleases = rs;
            final String[] names = new String[Math.max(1, rs.size())];
            if (rs.isEmpty()) names[0] = "(릴리스 없음)";
            else for (int i = 0; i < rs.size(); i++) names[i] = rs.get(i).label() + (i == 0 ? "  (최신)" : "");
            runOnUiThread(() -> setReleaseNames(entryReleaseSpinner, names));
        });
    }

    private com.evo6.minihud.core.EntryPayload ensureEntryPayload() throws Exception {
        Ota.Release r = Ota.pickOrLatest(entryReleases, entryReleaseSpinner != null ? entryReleaseSpinner.getSelectedItemPosition() : -1, Ota.Source.ENTRY_OURS, this::log);
        return com.evo6.minihud.core.EntryPayload.ensure(r, cacheDir(), this::log);
    }

    private void onEntryPrefetch() {
        if (busy) return;
        bg("EntryNav2 미리받기", () -> {
            ensureEntryPayload();
            log("· 미리 받기 완료 — 이제 인터넷 없이도 설치할 수 있습니다.");
        });
    }

    /** EntryNav2 에 연결된 세션으로 일을 한다(IP 자동 탐색은 EntryNav2 만 고름). */
    private interface EntryJob { void run(com.evo6.minihud.core.EntryInstallEngine e) throws Exception; }

    /** 탭 공통 작업 흐름: (필요하면) 설치 파일 먼저 받기 → 차 찾기 → SSH 연결 → 엔진으로 작업. 인터넷이 차보다 먼저(무선 OBD 는 인터넷이 없음). */
    private interface Prep { void run() throws Exception; }
    private interface EngineJob<E> { void run(E engine) throws Exception; }
    private interface EngineMake<E> { E make(HuShell h) throws Exception; }
    private <E> void huTask(final String what, final Prep prep, final int kind,
                            final EngineMake<E> make, final EngineJob<E> job) {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg(what, () -> {
            if (prep != null) prep.run();
            String ip = resolveIp(typed, mode, port, pw, kind);
            connect(ip, port, mode, pw);
            job.run(make.make(hu));
        });
    }

    private void entryTask(String what, boolean needPayloadFirst, EntryJob job) {
        huTask(what, needPayloadFirst ? this::ensureEntryPayload : null, KIND_ENTRY, h -> new com.evo6.minihud.core.EntryInstallEngine(h, this::log), job::run);
    }

    private void onEntryCheck() {
        entryTask("EntryNav2 차량 확인", true, e -> {
            com.evo6.minihud.core.EntryPayload p = ensureEntryPayload();
            com.evo6.minihud.core.EntryInstallEngine.Check c = e.check(p);
            log(c.ok ? "· 이 차에 설치할 수 있습니다." : "· 이 차에는 설치하면 안 됩니다.");
        });
    }

    private void onEntryInstall() {
        if (!ck1.isChecked() || !ck2.isChecked()) { log("· 시작 전 확인 두 항목에 모두 체크하세요."); return; }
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

    /** EntryNav2 CarPlay HUD 기능을 열 때: 지난번 고른 빌드(원작자/커스텀) 쪽. */
    private int cpHudTab() {
        return TAB_EN2;   // 2026-12-27 (사용자): EntryNav2 CarPlay HUD 는 커스텀 Wide View 만 남김(원작자 cerary 빌드·기존 en2hud 는 목록에서 뺌)
    }

    /** 맨 위 '빌드 고르기': 원작자(cerary) / 커스텀(HUD 고급설정). 고르면 그 밑 릴리스·설치 화면이 바뀐다. */
    private LinearLayout cpSourceCard(boolean custom) {
        LinearLayout c = card();
        c.addView(sectionLabel("빌드 고르기"));
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        Button bo = button("원작자 빌드 (cerary)", custom ? CARD2 : ACCENT, v -> cpSwitchSource(false));
        Button bc = button("커스텀 빌드 (HUD 고급설정)", custom ? ACCENT : CARD2, v -> cpSwitchSource(true));
        for (Button b : new Button[]{bo, bc}) {
            b.setTextSize(12.5f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = b == bo ? dp(4) : 0;
            b.setLayoutParams(lp);
            r.addView(b);
        }
        c.addView(r);
        c.addView(sub(custom ? "커스텀: NBT Evo 'HUD 고급설정'과 같은 화면(화살표 그림·글자·배치·차선). 원작자 렌더러를 바탕으로 함께 깔고 그 자리에서 돕니다. 시험 단계."
                : "원작자: cerary 빌드 그대로(실차 확인됨)."));
        return c;
    }

    private void cpSwitchSource(boolean custom) {
        getSharedPreferences("minihud", MODE_PRIVATE).edit().putString("cphud_src", custom ? "custom" : "cerary").apply();
        selectTab(custom ? TAB_EN2 : TAB_CPHUD);
    }

    private void buildCpHudPane() {
        cphudPane.addView(cpSourceCard(false));
        LinearLayout c1 = card();
        c1.addView(sectionLabel("EntryNav2 CarPlay HUD (cerary)"));
        c1.addView(sub("CarPlay 길안내(티맵·카카오내비·애플지도 등)의 방향·거리·차선을 EntryNav2 순정 계기판/HUD 에 그려줍니다. "
                + "'릴리스 불러오기'로 버전을 받고 고르세요. 맨 위가 최신이며 [프리릴리스]로 올라옵니다."));
        cphudReleaseSpinner = new Spinner(this);
        setReleaseNames(cphudReleaseSpinner, new String[]{"(릴리스 불러오기를 누르세요)"});
        c1.addView(cphudReleaseSpinner);
        btnCpLoad = button("릴리스 불러오기", CARD2, v -> onCpLoadReleases());
        btnCpPrefetch = button("미리 받기 (캐시)", CARD2, v -> onCpPrefetch());
        c1.addView(btnCpLoad);
        c1.addView(btnCpPrefetch);
        c1.addView(sub("인터넷 될 때 미리 받아두면 차에서 인터넷 없이도 설치됩니다. zip 은 SHA-256, 실행 파일은 32비트 ARM 인지 다시 확인합니다."));
        cphudPane.addView(c1);

        LinearLayout c2 = card();
        c2.addView(sectionLabel("① 먼저 시험 설치 (안전 · 재부팅하면 원복)"));
        btnCpInstallRam = button("RAM 설치", OK, v -> onCpInstallRam());
        btnCpVerify = button("검증", CARD2, v -> onCpVerify());
        btnCpTestDraw = button("화면 테스트 (8초)", CARD2, v -> onCpTestDraw());
        c2.addView(btnCpInstallRam);
        c2.addView(btnCpVerify);
        c2.addView(btnCpTestDraw);
        c2.addView(sub("'RAM 설치'는 실행 파일을 /tmp, 설정은 /run 에만 써서 플래시를 안 건드립니다 — 잘못돼도 시동만 껐다 켜면 순정으로 돌아옵니다. "
                + "설치 후 '검증'으로 MOST 연결·HUD 장치·브리지 상태를 확인하고, '화면 테스트'로 폰 없이 8초간 계기판/HUD 에 직접 떠보세요."));
        cphudPane.addView(c2);

        LinearLayout c3 = card();
        c3.addView(sectionLabel("② 잘 되면 영구 설치"));
        btnCpPersist = button("영구 설치", OK, v -> onCpPersist());
        btnCpUninstall = button("복구 (되돌리기)", WARN, v -> onCpUninstall());
        btnCpReboot = button("헤드유닛 재부팅", ACCENT, v -> onCpReboot());
        btnCpStatus = button("상태확인", CARD2, v -> onCpStatus());
        c3.addView(btnCpPersist);
        c3.addView(btnCpUninstall);
        c3.addView(btnCpReboot);
        c3.addView(btnCpStatus);
        c3.addView(sub("'영구 설치'는 루트를 잠깐 쓰기 가능으로 바꿔 /opt/hud-port 와 /etc/systemd/system 에 옮겨 재부팅해도 유지합니다(시작 전 확인 두 항목 체크 필요). "
                + "CARPLAY 가 한 부팅에 3번 이상 재시작하면 자동으로 순정으로 되돌아가는 안전장치가 들어 있습니다. '복구'는 이 앱이 설치한 파일만 지우고 순정으로 되돌립니다."));
        cphudPane.addView(c3);

        LinearLayout c4 = card();
        c4.addView(sectionLabel("알아둘 것"));
        c4.addView(sub("· BMW/MINI EntryNav2(EntryEVO) 전용 — CarPlay(/usr/local/bin/CARPLAY)와 OEM 라이브러리(/usr/local/lib/libvmost*)가 있어야 하며, 연결하면 확인 후 없으면 중단합니다. NBT·NBT Evo 미지원."));
        c4.addView(sub("· 표시 내용은 숫자(거리)와 미터법 km/m, 그리고 폰에서 받은 도로명·목적지뿐이라 한글 내비를 쓰면 그대로 한글로 나옵니다. 헤드유닛에 설정 메뉴를 추가하지 않습니다."));
        c4.addView(sub("· 중규 내비(apnl6)가 있으면 과속카메라 예고 때 순정 화면에 자리를 양보합니다(읽기 전용 관찰). 없으면 이 기능만 건너뜁니다."));
        c4.addView(sub("· OEM 라이브러리(libvmost*)는 포함하지 않고 실행 시 헤드유닛 /usr/local/lib 에서 찾습니다. 크레딧: CarPlay→OEM MOST HUD core (c) 2026 cerary · PolyForm Noncommercial 1.0.0 (무료·판매 금지) · github.com/cerary/mini-entrynav2-carplay-hud."));
        cphudPane.addView(c4);

        LinearLayout cl = card();
        cl.addView(sectionLabel("로그 수집 (문제 생겼을 때)"));
        cl.addView(button("로그 수집 (파일로 저장)", OK, v -> onCpCollectLogs()));
        cl.addView(sub("폰에서 길안내를 켜고 문제 장면을 재현한 뒤, 재부팅하기 전에 누르세요. 서비스 상태·설치 파일·지금 도는 렌더러·원작자 렌더러 로그(메모리)·"
                + "systemd 기록을 한 파일로 다운로드 폴더에 저장합니다(읽기만 함)."));
        cphudPane.addView(cl);
    }

    private void onCpLoadReleases() {
        if (busy) return;
        bg("EntryNav2 HUD 릴리스", () -> {
            log("· EntryNav2 HUD 릴리스 (cphud-*)");
            List<Ota.Release> rs = Ota.listLatestOnly(Ota.Source.CPHUD, this::log);
            this.cphudReleases = rs;
            final String[] names = new String[Math.max(1, rs.size())];
            if (rs.isEmpty()) names[0] = "(릴리스 없음)";
            else for (int i = 0; i < rs.size(); i++) names[i] = rs.get(i).label() + (i == 0 ? "  (최신)" : "");
            runOnUiThread(() -> setReleaseNames(cphudReleaseSpinner, names));
        });
    }

    private com.evo6.minihud.core.CpHudPayload ensureCpHudPayload() throws Exception {
        Ota.Release r = Ota.pickOrLatest(cphudReleases, cphudReleaseSpinner != null ? cphudReleaseSpinner.getSelectedItemPosition() : -1, Ota.Source.CPHUD, this::log);
        return com.evo6.minihud.core.CpHudPayload.ensure(r, cacheDir(), this::log);
    }

    private void onCpPrefetch() {
        if (busy) return;
        bg("EntryNav2 HUD 미리받기", () -> {
            ensureCpHudPayload();
            log("· 미리 받기 완료 — 이제 인터넷 없이도 설치할 수 있습니다.");
        });
    }

    private interface CpJob { void run(com.evo6.minihud.core.CpHudInstallEngine e) throws Exception; }

    private void cpTask(String what, boolean needPayloadFirst, CpJob job) {
        huTask(what, needPayloadFirst ? this::ensureCpHudPayload : null, KIND_ENTRY, h -> new com.evo6.minihud.core.CpHudInstallEngine(h, this::log), job::run);
    }

    private void onCpInstallRam() {
        cpTask("EntryNav2 HUD RAM 설치", true, e -> { e.installRam(ensureCpHudPayload()); cpUseCerary(); });
    }

    private void onCpVerify() {
        cpTask("EntryNav2 HUD 검증", false, e -> {
            com.evo6.minihud.core.CpHudInstallEngine.Verify v = e.verify();
            log(v.ok ? "· 검증 통과 — '화면 테스트'로 눈으로도 확인하거나 '영구 설치'하세요."
                    : "· 검증 미통과 — 위 안내를 확인하세요.");
        });
    }

    private void onCpTestDraw() { cpTask("EntryNav2 HUD 화면 테스트", false, e -> e.testDraw()); }

    private void onCpPersist() {
        if (!ck1.isChecked() || !ck2.isChecked()) { log("· 영구 설치 전 '시작 전 확인' 두 항목에 모두 체크하세요."); return; }
        cpTask("EntryNav2 HUD 영구 설치", true, e -> { e.installPersistent(ensureCpHudPayload()); cpUseCerary(); });
    }

    private void onCpUninstall() {
        cpTask("EntryNav2 HUD 복구", false, e -> { new com.evo6.minihud.core.En2HudInstallEngine(hu, this::log).uninstallIfPresent(); e.uninstall(); });
    }

    /** 원작자 탭에서 설치하면 원작자 렌더러로(커스텀이 깔려 있으면 끄기만 — 커스텀 탭에서 다시 켤 수 있음). */
    private void cpUseCerary() throws Exception {
        com.evo6.minihud.core.En2HudInstallEngine en2 = new com.evo6.minihud.core.En2HudInstallEngine(hu, this::log);
        if (en2.isInstalled()) { log("· 커스텀 렌더러가 깔려 있어 원작자 렌더러로 돌립니다(커스텀 탭에서 다시 켤 수 있음)."); en2.useRenderer(false); }
    }

    private void onCpCollectLogs() {
        huTask("EntryNav2 HUD 로그 수집", null, KIND_ENTRY, h -> new com.evo6.minihud.core.En2HudInstallEngine(h, this::log), e -> {
            log("· EntryNav2 CarPlay HUD 로그 수집 중… (읽기만 함, 몇 초~1분)");
            String s = e.collectLogs();
            String where = saveToDownloads("cp-hud-entrynav2-log-" + logStamp() + ".txt", "text/plain", s.getBytes("UTF-8"));
            log("· 로그 저장 (" + String.format("%,d", s.length()) + "자): " + where);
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

    private void buildEn2Pane() {
        LinearLayout c1 = card();
        c1.addView(sectionLabel("EntryNav2 CarPlay HUD — 커스텀 Wide View"));
        c1.addView(sub("CarPlay HUD Wide View 그림(교차로 칸 한 장: 화살표·거리·도로명·도착시간·차선)의 EntryNav2 판입니다. "
                + "바탕 패키지(CarPlay 연결·서비스)가 함께 들어 있어 이 탭 하나로 설치됩니다."));
        en2SourceGroup = new RadioGroup(this);
        en2SourceGroup.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton rbEn2Old = radio("기존");
        RadioButton rbEn2Wide = radio("Wide View");
        rbEn2Old.setId(View.generateViewId());
        rbEn2Wide.setId(View.generateViewId());
        en2SourceGroup.addView(rbEn2Old);
        en2SourceGroup.addView(rbEn2Wide);
        rbEn2Wide.setChecked(true);
        en2SourceGroup.setVisibility(View.GONE);   // Wide View 만 — 고를 것이 없음
        en2SourceGroup.setOnCheckedChangeListener((g, id) -> { en2Releases = new ArrayList<>(); setReleaseNames(en2ReleaseSpinner, new String[]{"(릴리스 불러오기를 누르세요)"}); });
        c1.addView(en2SourceGroup);
        en2ReleaseSpinner = new Spinner(this);
        setReleaseNames(en2ReleaseSpinner, new String[]{"(릴리스 불러오기를 누르세요)"});
        c1.addView(en2ReleaseSpinner);
        c1.addView(button("릴리스 불러오기", CARD2, v -> onEn2LoadReleases()));
        c1.addView(button("미리 받기 (캐시)", CARD2, v -> onEn2Prefetch()));
        c1.addView(sub("미리 받기는 커스텀 + 바탕이 되는 원작자 최신 빌드를 함께 받아 둡니다(차에서 인터넷 없이 설치)."));
        en2Pane.addView(c1);

        LinearLayout c2 = card();
        c2.addView(sectionLabel("① 먼저 시험 설치 (재부팅하면 원래대로)"));
        c2.addView(button("RAM 설치", OK, v -> onEn2InstallRam()));
        c2.addView(sub("원작자 렌더러가 아직 없으면 RAM 으로 함께 깔고, 커스텀을 /tmp 에 올려 그 자리에서 돌립니다. 플래시는 안 건드립니다."));
        en2Pane.addView(c2);

        LinearLayout c3 = card();
        c3.addView(sectionLabel("② 잘 되면 영구 설치"));
        c3.addView(button("영구 설치", OK, v -> onEn2Persist()));
        c3.addView(button("커스텀만 제거 (원작자 렌더러로)", WARN, v -> onEn2Uninstall()));
        c3.addView(button("전체 복구 (순정으로)", WARN, v -> onEn2UninstallAll()));
        c3.addView(button("헤드유닛 재부팅", ACCENT, v -> onCpReboot()));
        c3.addView(button("상태확인", CARD2, v -> onEn2Status()));
        c3.addView(sub("영구 설치는 원작자 렌더러가 영구로 없으면 그것부터 영구로 깔고 커스텀을 /opt/hud-port 에 둡니다(시작 전 확인 두 항목 체크 필요)."));
        en2Pane.addView(c3);

        LinearLayout cm = card();
        cm.addView(sectionLabel("③ iDrive 메뉴 'CP HUD 고급설정' (시험 · Wide View 판 · 재부팅)"));
        cm.addView(button("메뉴 켜기 (커넥티드)", OK, v -> onEn2Menu("connected")));
        cm.addView(button("메뉴 끄기", WARN, v -> en2Task("iDrive 메뉴 끄기", false, x -> x.menuOff())));
        cm.addView(sub("NBT Evo 와 같은 줄(Wide View 화면·도착시간·차로·곡·깜빡임·카메라·경로 없을 때 가운데 화면·차종)을 iDrive 에서 바로 바꿉니다. "
                + "커넥티드 메뉴에 'CP HUD 고급설정'으로 들어갑니다. 이상하면 '메뉴 끄기'."));
        en2Pane.addView(cm);

        LinearLayout c5 = card();
        c5.addView(sectionLabel("설정 (몇 초 안에 반영 · 재시작 불필요)"));
        en2Toggles.clear();
        for (String[] tg : com.evo6.minihud.core.En2HudInstallEngine.TOGGLES) {
            CheckBox cb = check(tg[1]);
            en2Toggles.put(tg[0], cb);
            c5.addView(cb);
        }
        c5.addView(button("현재 설정 불러오기", CARD2, v -> onEn2ReadSettings()));
        c5.addView(button("설정 적용", OK, v -> onEn2ApplySettings()));
        en2Pane.addView(c5);

        LinearLayout cl = card();
        cl.addView(sectionLabel("로그 수집 (문제 생겼을 때)"));
        cl.addView(button("① 디버그 로그 켜기", CARD2, v -> en2Task("HUD 디버그 로그 켜기", false, e -> e.debugOn())));
        cl.addView(button("② 로그 수집 (파일로 저장)", OK, v -> onCpCollectLogs()));
        cl.addView(button("디버그 로그 끄기", CARD2, v -> en2Task("HUD 디버그 로그 끄기", false, e -> e.debugOff())));
        cl.addView(sub("① 을 누르고 길안내를 켠 뒤 문제 장면을 재현하고, 재부팅하기 전에 ② 를 누르세요. 커스텀 로그·디코더 로그·설정·서비스 상태·systemd 기록을 한 파일로 저장합니다(읽기만 함)."));
        en2Pane.addView(cl);

        LinearLayout cpr = card();
        cpr.addView(sectionLabel("순정 CarPlay 엔진 조사 (개발용)"));
        cpr.addView(button("CarPlay 엔진 조사 (파일로 저장)", OK, v -> onEn2ProbeCarplay()));
        cpr.addView(button("화면 캡처 시험 (파일로 저장)", OK, v -> onEn2CaptureTest()));
        cpr.addView(sub("CarPlay 나 안드로이드 오토 화면에 내비(단속카메라 안내가 보이면 더 좋음)를 띄운 채 누르세요. 지금 화면을 세 가지 방법으로 떠서 "
                + "그림 파일과 걸린 시간을 저장합니다. /tmp(RAM)에 잠깐 만들었다가 받은 뒤 지웁니다."));
        cpr.addView(sub("아이폰을 CarPlay 로 연결한 채 누르세요. 순정 CarPlay 프로그램이 쓰는 라이브러리와 그 안의 함수 이름(길안내·영상·디코더), 장치 목록을 텍스트로 저장합니다. "
                + "차에는 아무것도 쓰지 않습니다(읽기만 함, 1~3분). 우리 CarPlay 연결 프로그램(길안내 다시 요청·화면 읽기)을 만드는 데 씁니다."));
        en2Pane.addView(cpr);
    }

    private void onEn2CaptureTest() {
        huTask("화면 캡처 시험", null, KIND_ENTRY, h -> new com.evo6.minihud.core.En2CarplayProbe(h, this::log), e -> {
            log("· 화면 캡처 시험 중… (1~2분)");
            String st = logStamp();
            for (java.util.Map.Entry<String, byte[]> f : e.captureTest().entrySet()) {
                String mime = f.getKey().endsWith(".txt") ? "text/plain" : "application/octet-stream";
                String where = saveToDownloads("en2-capture-" + st + "-" + f.getKey(), mime, f.getValue());
                log("· 저장 (" + String.format("%,d", f.getValue().length) + " 바이트): " + where);
            }
            log("· 저장된 파일을 모두 채팅에 올려주세요.");
        });
    }

    private void onEn2ProbeCarplay() {
        huTask("CarPlay 엔진 조사", null, KIND_ENTRY, h -> new com.evo6.minihud.core.En2CarplayProbe(h, this::log), e -> {
            log("· 순정 CarPlay 엔진 조사 중… (읽기만 함, 1~3분)");
            String s = e.probe();
            String where = saveToDownloads("en2-carplay-probe-" + logStamp() + ".txt", "text/plain", s.getBytes("UTF-8"));
            log("· 조사 결과 저장 (" + String.format("%,d", s.length()) + "자): " + where);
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
            final String[] names = new String[Math.max(1, rs.size())];
            if (rs.isEmpty()) names[0] = src == Ota.Source.EN2HUD_WIDE ? "(Wide View 릴리스 아직 없음)" : "(릴리스 없음)";
            else for (int i = 0; i < rs.size(); i++) names[i] = rs.get(i).label() + (i == 0 ? "  (최신)" : "");
            runOnUiThread(() -> setReleaseNames(en2ReleaseSpinner, names));
        });
    }

    private volatile com.evo6.minihud.core.En2HudPayload en2Payload;
    private volatile com.evo6.minihud.core.CpHudPayload en2Base;
    private Ota.Source en2Source() { return Ota.Source.EN2HUD_WIDE; }

    private void ensureEn2Payload() throws Exception {
        try {
            Ota.Release r = Ota.pickOrLatest(en2Releases, en2ReleaseSpinner != null ? en2ReleaseSpinner.getSelectedItemPosition() : -1, en2Source(), this::log);
            en2Payload = com.evo6.minihud.core.En2HudPayload.ensure(r, cacheDir(), this::log);
        } catch (Exception e) {
            com.evo6.minihud.core.En2HudPayload c = com.evo6.minihud.core.En2HudPayload.latestCached(cacheDir(), this::log);
            if (c == null) throw new Exception(e.getMessage() + " — 받아 둔 버전도 없습니다. 인터넷 될 때 '미리 받기'를 먼저 누르세요.");
            log("· 고른 버전을 받지 못해 받아 둔 버전으로 진행합니다: " + c.version);
            en2Payload = c;
        }
    }

    /** 바탕이 되는 원작자 빌드: 원작자 탭에서 고른 것, 없으면 최신. */
    private void ensureEn2Base() throws Exception {
        if (en2Payload != null && en2Payload.base != null) { en2Base = null; return; }   // 12/26: Wide View 에 들어 있음(엔진이 깜)
        log("· 바탕 원작자 렌더러(cphud) 준비…");
        en2Base = ensureCpHudPayload();
    }

    private void prepEn2Install() throws Exception { ensureEn2Payload(); ensureEn2Base(); }

    private void onEn2Prefetch() {
        if (busy) return;
        bg("커스텀 미리받기", () -> { prepEn2Install(); log("· 미리 받기 완료 — 이제 인터넷 없이도 설치할 수 있습니다."); });
    }

    private interface En2Job { void run(com.evo6.minihud.core.En2HudInstallEngine e) throws Exception; }

    private void en2Task(String what, boolean needPayload, En2Job job) {
        huTask(what, needPayload ? this::prepEn2Install : null, KIND_ENTRY, h -> new com.evo6.minihud.core.En2HudInstallEngine(h, this::log), job::run);
    }

    /** 원작자 렌더러(바탕)가 필요한 방식으로 없으면 먼저 깐다. */
    private void en2EnsureBase(com.evo6.minihud.core.En2HudInstallEngine e, boolean persist) throws Exception {
        if (en2Payload != null && en2Payload.base != null) return;   // 12/26: 같이 든 기본 패키지는 엔진(installRam/Persistent)이 버전까지 맞춰 깜
        boolean have = persist ? e.unitPersistent() : e.unitExists();
        if (have) { log("· 바탕 원작자 렌더러가 이미 " + (persist ? "영구로 " : "") + "설치돼 있습니다 — 그대로 씁니다."); return; }
        log("· 바탕 원작자 렌더러를 " + (persist ? "영구" : "RAM") + "로 먼저 깝니다…");
        com.evo6.minihud.core.CpHudInstallEngine cp = new com.evo6.minihud.core.CpHudInstallEngine(hu, this::log);
        if (persist) cp.installPersistent(en2Base); else cp.installRam(en2Base);
    }

    private void onEn2InstallRam() {
        en2Task("커스텀 RAM 설치", true, e -> { en2EnsureBase(e, false); e.installRam(en2Payload); });
    }

    private void onEn2Persist() {
        if (!ck1.isChecked() || !ck2.isChecked()) { log("· 영구 설치 전 '시작 전 확인' 두 항목에 모두 체크하세요."); return; }
        en2Task("커스텀 영구 설치", true, e -> { en2EnsureBase(e, true); e.installPersistent(en2Payload); });
    }

    private void onEn2Uninstall() { en2Task("커스텀 제거", false, e -> e.uninstall()); }

    /** iDrive 메뉴 켜기(시험): 고른 릴리스(Wide View 판)의 메뉴 플러그인을 넣고 재부팅. */
    private void onEn2Menu(String place) {
        en2Task("iDrive 메뉴 켜기", true, e -> e.menuOn(en2Payload, place));
    }

    private void onEn2UninstallAll() {
        huTask("전체 복구", null, KIND_ENTRY, h -> new com.evo6.minihud.core.CpHudInstallEngine(h, this::log),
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
            runOnUiThread(() -> { for (java.util.Map.Entry<String, Boolean> en : m.entrySet()) { CheckBox cb = en2Toggles.get(en.getKey()); if (cb != null) cb.setChecked(en.getValue()); } });
            log("· 현재 설정을 불러왔습니다.");
        });
    }

    private void onEn2ApplySettings() {
        final java.util.Map<String, Boolean> want = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, CheckBox> en : en2Toggles.entrySet()) want.put(en.getKey(), en.getValue().isChecked());
        en2Task("커스텀 설정 적용", false, e -> {
            java.util.Map<String, Boolean> cur = e.readToggles();
            if (cur.isEmpty()) { log("· 설정 폴더가 없습니다 — 먼저 설치하세요."); return; }
            int n = 0;
            for (java.util.Map.Entry<String, Boolean> w : want.entrySet())
                if (!w.getValue().equals(cur.get(w.getKey()))) { e.setToggle(w.getKey(), w.getValue()); n++; }
            log(n == 0 ? "· 바뀐 설정이 없습니다." : "· 설정 " + n + "개를 적용했습니다.");
        });
    }

    private void buildAaHudPane() {
        LinearLayout c1 = card();
        c1.addView(sectionLabel("EntryNav2 AA HUD (미니 커스텀)"));
        c1.addView(sub("Android Auto 길안내(구글지도·티맵 등)의 방향·거리·도로명·차선·도착시간을 카플레이와 같은 Wide View 그림으로 HUD 에 띄웁니다. "
                + "Android Auto 가 휴대폰에서 받는 길안내를 읽어 AA 전용 렌더러가 그립니다. CarPlay HUD 와 파일·설정·서비스가 겹치지 않고, 따로 깔 필요도 없습니다."));
        aahudReleaseSpinner = new Spinner(this);
        setReleaseNames(aahudReleaseSpinner, new String[]{"(릴리스 불러오기를 누르세요)"});
        c1.addView(aahudReleaseSpinner);
        btnAhLoad = button("릴리스 불러오기", CARD2, v -> onAhLoadReleases());
        btnAhPrefetch = button("미리 받기 (캐시)", CARD2, v -> onAhPrefetch());
        c1.addView(btnAhLoad);
        c1.addView(btnAhPrefetch);
        aahudPane.addView(c1);

        LinearLayout c2 = card();
        c2.addView(sectionLabel("① 설치 / 검증"));
        btnAhInstall = button("설치", OK, v -> onAhInstall());
        btnAhVerify = button("검증", CARD2, v -> onAhVerify());
        btnAhStatus = button("상태확인", CARD2, v -> onAhStatus());
        c2.addView(btnAhInstall);
        c2.addView(btnAhVerify);
        c2.addView(btnAhStatus);
        c2.addView(sub("'설치'는 /opt/aa/entry-aad 를 래퍼로 교체해(원본은 entry-aad.orig 보관) shim 을 LD_PRELOAD 합니다. AA 전용 렌더러(/opt/aa-hud, 서비스 en2-aa-hud)와 iDrive 메뉴(커넥티드 'AA HUD 고급설정', 재부팅 뒤 보임)도 함께 올립니다. "
                + "폰에서 Android Auto 를 다시 연결하면 적용됩니다."));
        aahudPane.addView(c2);

        LinearLayout c3 = card();
        c3.addView(sectionLabel("② 복구 / 재부팅"));
        btnAhUninstall = button("복구 (되돌리기)", WARN, v -> onAhUninstall());
        btnAhReboot = button("헤드유닛 재부팅", ACCENT, v -> onAhReboot());
        c3.addView(btnAhUninstall);
        c3.addView(btnAhReboot);
        c3.addView(sub("아직 시험 단계: HUD 에 길안내가 안 뜨면 '검증'을 누르고, 로그 받기로 /tmp/aa-hud-shim.log 를 보내 주세요."));
        aahudPane.addView(c3);

        LinearLayout cs = card();
        cs.addView(sectionLabel("설정 (몇 초 안에 반영 · iDrive 'AA HUD 고급설정'과 같은 파일, CarPlay HUD 와 따로)"));
        ahToggles.clear();
        for (String[] tg : com.evo6.minihud.core.AahudInstallEngine.TOGGLES) {
            CheckBox cb = check(tg[1]);
            ahToggles.put(tg[0], cb);
            cs.addView(cb);
        }
        cs.addView(button("현재 설정 불러오기", CARD2, v -> onAhReadSettings()));
        cs.addView(button("설정 적용", OK, v -> onAhApplySettings()));
        aahudPane.addView(cs);

        LinearLayout cl = card();
        cl.addView(sectionLabel("로그 수집 (문제 생겼을 때)"));
        cl.addView(button("① 디버그 로그 켜기", CARD2, v -> ahTask("AA HUD 디버그 로그 켜기", false, e -> e.debugOn())));
        cl.addView(button("② 로그 수집 (파일로 저장)", OK, v -> onAhCollectLogs()));
        cl.addView(button("디버그 로그 끄기", CARD2, v -> ahTask("AA HUD 디버그 로그 끄기", false, e -> e.debugOff())));
        aahudPane.addView(cl);

        LinearLayout ct = card();
        ct.addView(sectionLabel("홈 화면 Android Auto 타일 (NBT Evo 처럼) — 가능 여부 확인"));
        ct.addView(button("타일 가능 여부 확인 (읽기만, 파일 저장)", CARD2, v -> onAhTileCheck()));
        ct.addView(sub("NBT Evo 의 타일은 메인 메뉴의 CarLife 타일 자리를 빌리는 QNX 전용 프로그램이라 EntryNav2(리눅스)에는 그대로 못 씁니다. "
                + "이 버튼은 이 차의 메인 메뉴에 그 자리·그림·라이브러리가 있는지만 읽어 파일로 저장합니다 — 그 파일을 보내 주시면 EntryNav2 판을 만들 수 있는지 봅니다."));
        aahudPane.addView(ct);

        LinearLayout c4 = card();
        c4.addView(sectionLabel("알아둘 것"));
        c4.addView(sub("· BMW/MINI EntryNav2(EntryEVO) 전용. entry-aad(Android Auto)가 있어야 합니다. 설정은 /var/local/data/aahud 에 따로(처음엔 CarPlay HUD 설정에서 시작). '복구'는 AA HUD 것만 지웁니다. 전제: 광학 HUD 하드웨어 · root SSH · 동작하는 Android Auto."));
        c4.addView(sub("· entry-aad 는 수정하지 않고 LD_PRELOAD 로만 붙습니다(상류 read-only). shim 은 미니 커스텀 자작 코드이며 OEM/상류 바이너리를 포함하지 않습니다."));
        c4.addView(sub("· 크레딧: Android Auto 서비스 Jiraiya43/EntryNav2-Android-Auto · PolyForm Noncommercial 1.0.0 (무료·판매 금지)."));
        aahudPane.addView(c4);
    }

    private void onAhLoadReleases() {
        if (busy) return;
        bg("EntryNav2 AA HUD 릴리스", () -> {
            log("· EntryNav2 AA HUD 릴리스 (en2aawv-*)");
            List<Ota.Release> rs = Ota.listLatestOnly(Ota.Source.AAHUD, this::log);
            this.aahudReleases = rs;
            final String[] names = new String[Math.max(1, rs.size())];
            if (rs.isEmpty()) names[0] = "(릴리스 없음)";
            else for (int i = 0; i < rs.size(); i++) names[i] = rs.get(i).label() + (i == 0 ? "  (최신)" : "");
            runOnUiThread(() -> setReleaseNames(aahudReleaseSpinner, names));
        });
    }

    private com.evo6.minihud.core.AahudPayload ensureAahudPayload() throws Exception {
        Ota.Release r = Ota.pickOrLatest(aahudReleases, aahudReleaseSpinner != null ? aahudReleaseSpinner.getSelectedItemPosition() : -1, Ota.Source.AAHUD, this::log);
        return com.evo6.minihud.core.AahudPayload.ensure(r, cacheDir(), this::log);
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

    private interface AhJob { void run(com.evo6.minihud.core.AahudInstallEngine e) throws Exception; }

    private void ahTask(String what, boolean needPayloadFirst, AhJob job) {
        huTask(what, needPayloadFirst ? this::ensureAahudPayload : null, KIND_ENTRY, h -> new com.evo6.minihud.core.AahudInstallEngine(h, this::log), job::run);
    }

    private final java.util.Map<String, CheckBox> ahToggles = new java.util.LinkedHashMap<>();

    private void onAhReadSettings() {
        ahTask("AA HUD 설정 불러오기", false, e -> {
            java.util.Map<String, Boolean> m = e.readToggles();
            if (m.isEmpty()) { log("· AA HUD 설정 폴더가 없습니다 — 먼저 설치하세요."); return; }
            runOnUiThread(() -> { for (java.util.Map.Entry<String, Boolean> en : m.entrySet()) { CheckBox cb = ahToggles.get(en.getKey()); if (cb != null) cb.setChecked(en.getValue()); } });
            log("· AA HUD 현재 설정을 불러왔습니다.");
        });
    }

    private void onAhApplySettings() {
        final java.util.Map<String, Boolean> want = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, CheckBox> en : ahToggles.entrySet()) want.put(en.getKey(), en.getValue().isChecked());
        ahTask("AA HUD 설정 적용", false, e -> {
            java.util.Map<String, Boolean> cur = e.readToggles();
            if (cur.isEmpty()) { log("· AA HUD 설정 폴더가 없습니다 — 먼저 설치하세요."); return; }
            int n = 0;
            for (java.util.Map.Entry<String, Boolean> w : want.entrySet())
                if (!w.getValue().equals(cur.get(w.getKey()))) { e.setToggle(w.getKey(), w.getValue()); n++; }
            log(n == 0 ? "· 바뀐 설정이 없습니다." : "· AA HUD 설정 " + n + "개를 적용했습니다.");
        });
    }

    private void onAhCollectLogs() {
        ahTask("AA HUD 로그 수집", false, e -> {
            log("· EntryNav2 AA HUD 로그 수집 중… (읽기만 함)");
            String s = e.collectLogs();
            log("· 로그 저장 (" + String.format("%,d", s.length()) + "자): " + saveToDownloads("aa-hud-entrynav2-log-" + logStamp() + ".txt", "text/plain", s.getBytes("UTF-8")));
            log("· 이 파일을 채팅에 올려주세요.");
        });
    }

    private void onAhTileCheck() {
        ahTask("홈 화면 타일 가능 여부 확인", false, e -> {
            log("· 홈 화면 타일 가능 여부 확인 중… (읽기만 함)");
            String s = e.tileCheck();
            log("· 저장 (" + String.format("%,d", s.length()) + "자): " + saveToDownloads("aa-tile-check-entrynav2-" + logStamp() + ".txt", "text/plain", s.getBytes("UTF-8")));
            log("· 이 파일을 채팅에 올려주세요.");
        });
    }

    private void onAhInstall() {
        huTask("EntryNav2 AA HUD 설치", this::prepAhInstall, KIND_ENTRY, h -> new com.evo6.minihud.core.AahudInstallEngine(h, this::log),
                e -> e.installStandalone(ensureAahudPayload(), ahWideView));
    }

    private void onAhVerify() {
        ahTask("EntryNav2 AA HUD 검증", false, e -> {
            com.evo6.minihud.core.AahudInstallEngine.Verify v = e.verify();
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

    private void buildNahPane() {
        LinearLayout c1 = card();
        c1.addView(sectionLabel("Android Auto HUD (NBT Evo · 미니 커스텀)"));
        c1.addView(sub("Android Auto 길안내(구글지도·티맵 등)의 방향·거리·도로명·차선을 HUD·계기판에 띄웁니다. "
                + "NBT-AAD 가 받는 길안내를 읽어, CarPlay HUD 고급설정과 같은 그리기 코드로 nbt-aad 안에서 직접 그립니다(6WA·6WB). CarPlay HUD 고급설정이 없어도 됩니다."));
        c1.addView(sub("소스: 기존 = 지금까지의 AA HUD, Wide View = CarPlay HUD Wide View 그림(교차로 뷰·공조·무경로 차)의 Android Auto 판. "
                + "같은 메뉴('AA HUD 고급설정')·같은 자리에 설치되어 둘 중 하나만 들어갑니다(다른 쪽을 설치하면 바뀜)."));
        nahSourceGroup = new RadioGroup(this);
        nahSourceGroup.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton rbNahOld = radio("기존");
        RadioButton rbNahWide = radio("Wide View");
        rbNahOld.setId(View.generateViewId());
        rbNahWide.setId(View.generateViewId());
        nahSourceGroup.addView(rbNahOld);
        nahSourceGroup.addView(rbNahWide);
        rbNahOld.setVisibility(View.GONE);   // 12/20: Android Auto HUD 는 Wide View 만
        rbNahWide.setChecked(true);
        nahSourceGroup.setOnCheckedChangeListener((g, id) -> { nahReleases = new ArrayList<>(); setReleaseNames(nahReleaseSpinner, new String[]{"(릴리스 불러오기를 누르세요)"}); });
        c1.addView(nahSourceGroup);
        nahReleaseSpinner = new Spinner(this);
        setReleaseNames(nahReleaseSpinner, new String[]{"(릴리스 불러오기를 누르세요)"});
        c1.addView(nahReleaseSpinner);
        c1.addView(button("릴리스 불러오기", CARD2, v -> onNahLoadReleases()));
        c1.addView(button("미리 받기 (캐시)", CARD2, v -> onNahPrefetch()));
        nahPane.addView(c1);

        LinearLayout c2 = card();
        c2.addView(sectionLabel("설치 / 제거"));
        c2.addView(button("설치", OK, v -> onNahInstall()));
        c2.addView(button("상태확인", CARD2, v -> onNahStatus()));
        c2.addView(button("제거 (되돌리기)", WARN, v -> onNahUninstall()));
        c2.addView(button("헤드유닛 재부팅", ACCENT, v -> onNahReboot()));
        c2.addView(button("iDrive 메뉴 켜기", CARD2, v -> onNahMenuOn()));
        c2.addView(button("iDrive 메뉴 끄기", WARN, v -> onNahMenuOff()));
        c2.addView(sub("'설치'하고 재부팅하면 HUD 그리기와 함께 Connected 메뉴 'AA HUD 고급설정'이 생깁니다. 메뉴만 빼려면 'iDrive 메뉴 끄기', 다시 넣으려면 'iDrive 메뉴 켜기'. "
                + "Android Auto 가 안 켜지거나 화면이 반복해서 꺼졌다 켜지면 '제거'를 누르세요."));
        c2.addView(sub("수동 시작·자동시작 모두 동작합니다. "
                + "iDrive 의 Android Auto 설정에서 'Turn arrows in cluster/HUD' 는 꺼 두세요(원작자 HUD 그리기와 겹치지 않게)."));
        nahPane.addView(c2);

        LinearLayout cl = card();
        cl.addView(sectionLabel("로그 가져오기 (문제 생겼을 때 · AA 화면 읽기 시험)"));
        cl.addView(button("① 디버그 로그 켜기", CARD2, v -> onNahDebugOn()));
        cl.addView(button("② 로그 가져오기 (로그 + AA 화면 녹화)", OK, v -> onNahCollectLogs()));
        cl.addView(button("디버그 로그 끄기", CARD2, v -> onNahDebugOff()));
        cl.addView(button("AA 화면 전체 녹화 켜기", CARD2, v -> nahTask("AA 화면 전체 녹화 켜기", false, e -> e.screenRecordAll(true))));
        cl.addView(button("AA 화면 전체 녹화 끄기", CARD2, v -> nahTask("AA 화면 전체 녹화 끄기", false, e -> e.screenRecordAll(false))));
        cl.addView(sub("AA 화면 녹화: AA HUD(Wide View 1.2.0~)가 길안내 중 센터 화면을 1초마다 읽어 과속·구간단속 경고를 HUD 에 띄우고, 경고 앞뒤·30초마다 한 장을 "
                + "메모리에 남깁니다(전체 녹화를 켜면 전부, 24 MB 까지). ② 가 로그와 함께 .yuv 파일로 받습니다 — 둘 다 채팅에 올려주세요."));
        cl.addView(sub("① 을 누르고 Android Auto 로 연결해 길안내를 켠 뒤 문제 장면(안 뜸·잘못 뜸·화면 꺼짐 등)을 재현하고, 재부팅하기 전에 ② 를 누르세요. "
                + "설치 상태·nbt-aad 실행 여부·nbt-aad.env·설정값·길안내 기록·로그(aahud.log, aahud-rghook.log, clusterhud.log, nbt-aad-app.log, nbt-aad.log)를 한 파일로 다운로드 폴더에 저장합니다. "
                + "읽기만 하고 아무것도 바꾸지 않습니다(① 은 설정 폴더에 hud_debug 한 개만 씀). 로그는 메모리에 있어 재부팅하면 지워집니다."));
        nahPane.addView(cl);

        // 2026-12-17: 차선 칸·거리 바·단속 카메라·색 번호 실험 버튼과 홈 화면 타일 따로 시험·설치 칸은 삭제
        // (타일은 위의 Android Auto HUD 설치·제거 때 같이 설치·제거됨)
        LinearLayout cx = card();
        cx.addView(sectionLabel("CarPlay HUD 설정 가져오기"));
        cx.addView(sub("CarPlay HUD 도 쓴다면 그쪽 메뉴 설정을 Android Auto HUD 로 그대로 복사합니다(2초 안에 반영)."));
        cx.addView(button("CarPlay HUD 설정 가져오기", OK, v -> onNahCopyCp()));
        nahPane.addView(cx);

        LinearLayout c3 = card();
        c3.addView(sectionLabel("다른 기능과 함께 쓰기"));
        c3.addView(sub("· NBT-AAD(Android Auto 탭): 파일을 바꾸지 않고 NBT-AAD 설정 파일(nbt-aad.env)에 두 줄만 넣었다 뺍니다. NBT-AAD 를 업데이트해도 유지되고, 수동 설치·NBTApps 설치 모두 됩니다."));
        c3.addView(sub("· CarPlay HUD 고급설정: 아무 파일도 공유하지 않습니다. 메뉴 옵션은 같고, 처음 설치할 때 CarPlay 쪽 설정값으로 시작한 뒤 'AA HUD 고급설정'에 따로 저장됩니다. CarPlay 로 연결하면 CarPlay 안내, Android Auto 로 연결하면 AA 안내가 나옵니다."));
        c3.addView(sub("· 둘은 서로 의존하지 않아 어느 쪽을 먼저 설치·제거해도 됩니다. iDrive6 는 차가 앱(A4A) 코딩돼 있어야 Connected 메뉴가 보입니다(CarPlay HUD 고급설정과 같음)."));
        c3.addView(sub("· 크레딧: Android Auto 코어 NBT-AAD (c) 2026 nanaisu (Sq00ky) · PolyForm Noncommercial 1.0.0 (무료·판매 금지). shim(libaahud.so)은 미니 커스텀 자작 코드입니다."));
        nahPane.addView(c3);
    }

    private void onNahLoadReleases() {
        if (busy) return;
        bg("Android Auto HUD 릴리스", () -> {
            Ota.Source src = nahSource();
            log("· Android Auto HUD 릴리스 (" + (src == Ota.Source.NBTAAHUD_WIDE ? "Wide View, aawide-*" : "nbt-aahud-*") + ")");
            List<Ota.Release> rs = Ota.listLatestOnly(src, this::log);
            this.nahReleases = rs;
            final String[] names = new String[Math.max(1, rs.size())];
            if (rs.isEmpty()) names[0] = src == Ota.Source.NBTAAHUD_WIDE ? "(Wide View 릴리스 아직 없음)" : "(릴리스 없음)";
            else for (int i = 0; i < rs.size(); i++) names[i] = rs.get(i).label() + (i == 0 ? "  (최신)" : "");
            runOnUiThread(() -> setReleaseNames(nahReleaseSpinner, names));
        });
    }

    /** Android Auto HUD 소스: 라디오 순서대로 기존(nbt-aahud) / Wide View. */
    private Ota.Source nahSource() {
        return nahSourceGroup != null && isChecked(nahSourceGroup, 1) ? Ota.Source.NBTAAHUD_WIDE : Ota.Source.NBTAAHUD;
    }

    private java.io.File ensureNahPayload() throws Exception {
        Ota.Release r = Ota.pickOrLatest(nahReleases, nahReleaseSpinner != null ? nahReleaseSpinner.getSelectedItemPosition() : -1, nahSource(), this::log);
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
            if (c == null) throw new Exception(e.getMessage() + " — 받아 둔 버전도 없습니다. 휴대폰을 인터넷에 연결한 상태에서 '미리 받기'를 먼저 누르세요.");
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

    private void onNahUninstall() { nahTask("Android Auto HUD 제거", true, true, e -> e.uninstall()); }

    private void onNahReboot() { nahTask("Android Auto HUD 재부팅", false, e -> e.reboot()); }

    // ===================== 홈 화면 타일 그림 고르기 (AA HUD 설치 전·타일 카드) =====================
    // 기본 아이콘(설치 파일) / 앱에 들어 있는 그림(assets/tile-images/*.zip, 저장소 주인이 넣은 것) / 저장해 둔 내 그림 /
    // 내 그림 zip 고르기(이 기기에 저장, 다음부터 목록에) / 순정 그대로. zip 안은 헤드유닛 경로대로 된 PNG(mini/… bmw/…).
    private static final int REQ_TILE_IMG = 4702;
    private interface TilePicked { void run(java.io.File own, boolean factory); }
    private TilePicked tilePending;

    private java.io.File tileSavedZip() { return new java.io.File(getFilesDir(), "tile-own-images.zip"); }

    private void pickTileThen(TilePicked k) {
        if (busy) { log("· 다른 작업이 끝난 뒤 다시 시도하세요."); toast("다른 작업이 진행 중이에요. 끝난 뒤 다시 눌러 주세요."); return; }
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<Runnable> acts = new java.util.ArrayList<>();
        labels.add("기본 아이콘 (설치 파일 그림)");
        acts.add(() -> k.run(null, false));
        String[] bundled;
        try { bundled = getAssets().list("tile-images"); } catch (java.io.IOException e) { bundled = new String[0]; }
        for (String n : bundled != null ? bundled : new String[0]) {
            if (!n.toLowerCase().endsWith(".zip")) continue;
            labels.add("앱에 들어 있는 그림: " + n.substring(0, n.length() - 4));
            acts.add(() -> {
                java.io.File f = new java.io.File(getCacheDir(), "tile-bundled.zip");
                try (java.io.InputStream in = getAssets().open("tile-images/" + n); java.io.OutputStream os = new java.io.FileOutputStream(f)) {
                    byte[] b = new byte[8192];
                    for (int r; (r = in.read(b)) > 0; ) os.write(b, 0, r);
                } catch (java.io.IOException e) { log("· 앱에 들어 있는 그림을 꺼내지 못했습니다: " + e.getMessage()); return; }
                k.run(f, false);
            });
        }
        java.io.File saved = tileSavedZip();
        if (saved.isFile()) {
            labels.add("저장해 둔 내 그림: " + getSharedPreferences("minihud", MODE_PRIVATE).getString("tile_own_name", "내 그림"));
            acts.add(() -> k.run(saved, false));
        }
        labels.add("내 그림 zip 고르기… (이 기기에 저장)");
        acts.add(() -> {
            tilePending = k;
            android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            it.setType("*/*");
            try { startActivityForResult(it, REQ_TILE_IMG); }
            catch (Exception e) { tilePending = null; log("· 파일 선택 화면을 열 수 없습니다: " + e.getMessage()); }
        });
        labels.add("순정 그림 그대로 (이름만 Android Auto)");
        acts.add(() -> k.run(null, true));
        new android.app.AlertDialog.Builder(this).setTitle("홈 화면 Android Auto 타일 그림")
                .setItems(labels.toArray(new String[0]), (d, w) -> acts.get(w).run())
                .setNegativeButton("취소", null).show();
    }

    /** 고른 zip 을 이 기기(앱 저장 공간)에 저장하고 이름 기억 → 기다리던 설치를 이어서. */
    private void onTileImagePicked(android.net.Uri uri) {
        java.io.File f = tileSavedZip();
        try (java.io.InputStream in = getContentResolver().openInputStream(uri); java.io.OutputStream os = new java.io.FileOutputStream(f)) {
            if (in == null) throw new java.io.IOException("파일을 열 수 없습니다.");
            byte[] b = new byte[8192];
            for (int r; (r = in.read(b)) > 0; ) os.write(b, 0, r);
        } catch (java.io.IOException e) { log("· 고른 파일을 읽지 못했습니다: " + e.getMessage()); tilePending = null; return; }
        String name = "내 그림";
        try (android.database.Cursor c = getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) name = c.getString(0).replaceAll("(?i)\\.zip$", "");
        } catch (Exception ignored) { }
        getSharedPreferences("minihud", MODE_PRIVATE).edit().putString("tile_own_name", name).apply();
        log("· 타일 그림 '" + name + "' 을 이 기기에 저장했습니다(다음부터 목록에 나옴).");
        TilePicked k = tilePending;
        tilePending = null;
        if (k != null) k.run(f, false);
    }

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
            String stamp = logStamp();
            String where = saveToDownloads("aa-hud-log-" + stamp + ".txt", "text/plain", s.getBytes("UTF-8"));
            log("· AA HUD 로그 저장 (" + String.format("%,d", s.length()) + "자): " + where);
            byte[] scr = e.fetchScreenRecording();
            if (scr != null) log("· AA 화면 녹화 저장: " + saveToDownloads("aa-hud-screen-" + stamp + ".yuv", "application/octet-stream", scr));
            else log("· AA 화면 녹화: 없음(AA HUD 1.2.0 이상 + Android Auto 길안내 중에 생김)");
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

    private void buildGaugePane() {
        LinearLayout g1 = card();
        g1.addView(sectionLabel("설치할 패키지"));
        g1.addView(sub("MINI 한글 커스텀(게이지 4종: 실시간 게이지·변속 게이지·런치/가속 타이머·엔진 고장 코드 + 엠비언트 조명 — gauge-v33 부터)(바탕·칸 투명이라 iDrive 테마와 어울림) '릴리스 불러오기'로 버전을 받아 고르세요."));
        gaugeSourceGroup = new RadioGroup(this);
        gaugeSourceGroup.setOrientation(LinearLayout.VERTICAL);
        rbGaugeKo = radio("MINI 한글 커스텀 (게이지 4종 + 엠비언트)");
        rbGaugeUpstream = radio("원작자 전체 (영문, ID6 Apps 전부)");
        rbGaugeBmw = radio("BMW용 — BMW APPS (F바디 10.25인치, 시험판)");   // 1/2 (사용자: "iDrive 게이지 탭에 BMW용을 추가, 선택하게")
        // radio() 는 가로 그룹용(너비 0 + weight) 파라미터라 세로 그룹에선 폭이 0이 됨 → 전체 폭으로 교정
        rbGaugeKo.setLayoutParams(new RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rbGaugeUpstream.setLayoutParams(new RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rbGaugeKo.setId(View.generateViewId());
        rbGaugeUpstream.setId(View.generateViewId());
        rbGaugeBmw.setLayoutParams(new RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rbGaugeBmw.setId(View.generateViewId());
        gaugeSourceGroup.addView(rbGaugeKo);
        gaugeSourceGroup.addView(rbGaugeBmw);
        gaugeSourceGroup.addView(rbGaugeUpstream);
        gaugeSourceGroup.check(rbGaugeKo.getId());
        rbGaugeUpstream.setVisibility(View.GONE);   // 12/20: iDrive 게이지는 MINI 한글 커스텀만
        // 소스를 바꾸면 그 소스의 릴리스를 다시 불러온다(각자의 릴리스). check() 뒤에 등록해 초기 1회는 안 터지게.
        gaugeSourceGroup.setOnCheckedChangeListener((grp, id) -> showGaugeReleases());   // 캐시만 표시(네트워크 X). 없으면 '불러오기' 안내
        g1.addView(gaugeSourceGroup);
        gaugeReleaseSpinner = new Spinner(this);
        setReleaseNames(gaugeReleaseSpinner, new String[]{"(릴리스 불러오기를 누르세요)"});
        g1.addView(gaugeReleaseSpinner);
        btnGaugeLoad = button("릴리스 불러오기", CARD2, v -> onGaugeLoadReleases());
        btnGaugePrefetch = button("미리 받기 (캐시)", CARD2, v -> onGaugePrefetch());
        g1.addView(btnGaugeLoad);
        g1.addView(btnGaugePrefetch);
        g1.addView(sub("인터넷 될 때 미리 받아두면 차에서 인터넷 없이도 설치됩니다. zip 은 GitHub SHA-256 과 패키지 SHA256SUMS 로 검증합니다."));
        gaugePane.addView(g1);

        LinearLayout g2 = card();
        g2.addView(sectionLabel("동작"));
        btnGaugeInstall = button("게이지 설치", OK, v -> onGaugeInstall());
        btnGaugeRestart = button("HMI 리셋 (앱 로드)", ACCENT, v -> onGaugeRestart());
        btnGaugeUninstall = button("되돌리기 (제거)", WARN, v -> onGaugeUninstall());
        btnGaugeStatus = button("상태확인", CARD2, v -> onGaugeStatus());
        btnGaugeDiag = button("게이지 진단", CARD2, v -> onGaugeDiagnose());
        g2.addView(btnGaugeInstall);
        g2.addView(btnGaugeRestart);
        g2.addView(btnGaugeUninstall);
        g2.addView(btnGaugeStatus);
        g2.addView(btnGaugeDiag);
        g2.addView(button("풀스크린 기록 받기", CARD2, v -> onGaugeFsLogs()));
        g2.addView(button("테마 파일 받기 (읽기만)", CARD2, v -> onGaugeTheme()));
        // 12/30 (사용자: "bdc 엠비언트 조사 쪽은 없애줄래"): 게이트웨이 주소 칸과 BDC·엠비언트 조사 버튼 네 개를 화면에서 뺌
        g2.addView(sectionLabel("엔진 (게이지 눈금·변속 알림)"));
        for (String[] en : com.evo6.minihud.core.GaugeInstallEngine.ENGINES) {
            final String code = en[0], label = en[1];
            g2.addView(button(label, CARD2, v -> gaugeTask("엔진 설정", false, e -> e.setEngine(code))));
        }
        g2.addView(sub("설치 후 'HMI 리셋'을 눌러야 iDrive 메뉴(차량 정보)에 앱이 나타납니다. 재부팅/시동 끄기가 아니라 HMI 앱만 다시 뜹니다(appreset)."));
        g2.addView(sub("· '게이지 진단'은 값이 안 뜰 때: 시동 켜고 게이지 화면은 닫은 채로 누른 뒤, 앱에 '지금 여세요'가 나오면 게이지(부스트) 화면을 여세요(약 2분). 로그를 채팅에 올려주세요."));
        g2.addView(sub("· '풀스크린 기록 받기'는 MINI APPS 풀스크린 판(gauge-v0.9~)에서 화면·타이어·정비 값이 이상할 때: 문제가 보인 뒤 누르세요(gauge-v0.9.5 부터 기록은 재부팅해도 남습니다)."));
        gaugePane.addView(g2);

        LinearLayout g3 = card();
        g3.addView(sectionLabel("알아둘 것"));
        g3.addView(sub("· BMW/MINI NBT Evo(QNX, hu-omap/hu-jacinto) 전용입니다. 플러그인은 /var/opt/hmi/data/ID5/Plugins 에 설치됩니다. 연결은 위쪽 공통 영역(NBT Evo · 169.254.199.99)을 씁니다."));
        g3.addView(sub("· OBD 동글 없이 헤드유닛 내부 HSFZ/UDS(service 22)로 값을 읽습니다. 표준 OBD PID(RPM·차속·수온 등)는 어느 엔진이든 맞고, 일부 BMW 전용 DID(부스트 목표 등)는 MINI(B38/B46/B48)에서 다를 수 있어 차에서 확인이 필요합니다."));
        g3.addView(sub("· 각 게이지는 화면에 떠 있을 때만 진단을 읽고, 빠져나오면 멈춥니다."));
        g3.addView(sub("· 센터 화면에 한글이 보이려면 헤드유닛에 한글 폰트가 있어야 합니다(한국 사양이면 보통 OK, 아니면 □ 로 보일 수 있음)."));
        g3.addView(sub("· 설치해도 상태에서 '로드 안 됨'이면 펌웨어 프레임워크가 맞지 않을 수 있습니다(HMI 리셋을 먼저 해 보세요)."));
        g3.addView(sub("· 크레딧: ID6 Apps (inotbarnacle/ID6_apps_prerelease), MIT. 한글 커스텀은 화면 XML·이미지를 MINI GP 스타일로 바꿨고 프로그램은 원본과 같습니다. 설치 때 차에 설정이 없으면 MINI 기본값(bar·km/h·°C 등)을 써 줍니다."));
        gaugePane.addView(g3);
    }

    /** 선택된 소스: 원작자(inotbarnacle 릴리스 직접) vs MINI 한글 커스텀(우리 gauge- 릴리스). */
    private Ota.Source gaugeSource() {
        if (rbGaugeBmw != null && rbGaugeBmw.isChecked()) return Ota.Source.GAUGE_BMW;
        return (rbGaugeUpstream != null && rbGaugeUpstream.isChecked()) ? Ota.Source.GAUGE_UP : Ota.Source.GAUGE_KO;
    }

    private List<Ota.Release> gaugeCache(Ota.Source src) {
        return src == Ota.Source.GAUGE_UP ? gaugeReleasesUp : src == Ota.Source.GAUGE_BMW ? gaugeReleasesBmw : gaugeReleasesKo;
    }

    /** 현재 소스의 캐시 목록을 드롭다운에 표시(네트워크 없음). */
    private void showGaugeReleases() {
        boolean up = gaugeSource() == Ota.Source.GAUGE_UP;
        List<Ota.Release> rs = gaugeCache(gaugeSource());
        final String[] names = new String[Math.max(1, rs.size())];
        if (rs.isEmpty()) names[0] = "(릴리스 불러오기를 누르세요)";
        else for (int i = 0; i < rs.size(); i++) names[i] = rs.get(i).label() + (i == 0 ? "  (최신)" : "");
        runOnUiThread(() -> setReleaseNames(gaugeReleaseSpinner, names));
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
                if (gaugeSource() == src) showGaugeReleases();   // 그새 소스 안 바뀌었으면 표시
            } catch (Exception e) {
                log("· 게이지 릴리스 불러오기 실패: " + e.getMessage());
            }
        }, "gauge-releases").start();
    }

    private com.evo6.minihud.core.GaugePayload ensureGaugePayload() throws Exception {
        Ota.Source src = gaugeSource();
        Ota.Release r = Ota.pickOrLatest(gaugeCache(src), gaugeReleaseSpinner != null ? gaugeReleaseSpinner.getSelectedItemPosition() : -1, src, this::log);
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
        if (!ck1.isChecked() || !ck2.isChecked()) { log("· 시작 전 확인 두 항목에 모두 체크하세요."); return; }
        // BMW용에는 테마가 없다: 고르는 창 없이 그대로 설치
        if (gaugeSource() == Ota.Source.GAUGE_UP || gaugeSource() == Ota.Source.GAUGE_BMW) { gaugeTask("게이지 설치", true, e -> e.install(ensureGaugePayload(), null)); return; }
        // 12/31: 설치할 iDrive 화면 테마를 고르게 한다(테마 하나에 약 4 MB). 마지막에 고른 것을 기억.
        final String[][] T = com.evo6.minihud.core.GaugePayload.THEMES;
        final android.content.SharedPreferences sp = getSharedPreferences("minihud", MODE_PRIVATE);
        final java.util.Set<String> last = new java.util.HashSet<>(java.util.Arrays.asList(sp.getString("gauge_themes", "").split(",")));
        final String[] names = new String[T.length]; final boolean[] on = new boolean[T.length];
        for (int i = 0; i < T.length; i++) { names[i] = T[i][1]; on[i] = last.contains(T[i][0]); }
        // 12/31 (사용자: "설치할 때 앱에서 테마를 보여 주게"): 테마마다 체크 칸과 그림(왼쪽 일반 바탕, 오른쪽 스포츠 바탕)
        android.widget.LinearLayout list = new android.widget.LinearLayout(this);
        list.setOrientation(android.widget.LinearLayout.VERTICAL);
        list.setPadding(dp(20), dp(8), dp(20), dp(4));
        android.widget.TextView note = new android.widget.TextView(this);
        note.setText("테마 하나에 약 4 MB 라 고른 만큼 설치 시간이 늘어납니다. 고르지 않은 테마는 차에서 지웁니다. 그림: 왼쪽 일반 바탕, 오른쪽 스포츠 바탕.");
        note.setTextSize(13); list.addView(note);
        for (int i = 0; i < T.length; i++) {
            final int k = i;
            final android.widget.CheckBox cb = new android.widget.CheckBox(this);
            cb.setText(names[i]); cb.setChecked(on[i]); cb.setTextSize(16);
            cb.setOnCheckedChangeListener((v, checked) -> on[k] = checked);
            list.addView(cb);
            try (java.io.InputStream in = getAssets().open("theme-previews/" + T[i][0] + ".jpg")) {
                android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(in);
                if (bm != null) {
                    android.widget.ImageView pic = new android.widget.ImageView(this);
                    pic.setImageBitmap(bm); pic.setAdjustViewBounds(true);
                    pic.setPadding(dp(32), 0, 0, dp(8));
                    pic.setOnClickListener(v -> cb.toggle());
                    list.addView(pic, new android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
                }
            } catch (java.io.IOException | RuntimeException ignored) {}
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(list);
        new android.app.AlertDialog.Builder(this)
                .setTitle("설치할 테마 고르기")
                .setView(scroll)
                .setNegativeButton("취소", null)
                .setPositiveButton("설치", (d, w) -> {
                    final java.util.Set<String> themes = new java.util.LinkedHashSet<>();
                    for (int i = 0; i < T.length; i++) if (on[i]) themes.add(T[i][0]);
                    sp.edit().putString("gauge_themes", android.text.TextUtils.join(",", themes)).apply();
                    gaugeTask("게이지 설치", true, e -> e.install(ensureGaugePayload(), null, themes));
                }).show();
    }

    private void onGaugeRestart() { gaugeTask("HMI 리셋", false, e -> e.restartHmi()); }

    private void onGaugeUninstall() { gaugeTask("게이지 되돌리기", false, e -> e.uninstall(null)); }

    private void onGaugeStatus() {
        gaugeTask("게이지 상태", false, e -> {
            log("· 게이지 상태:");
            for (String ln : e.status().split("\n")) if (!ln.isEmpty()) log("  │ " + ln);
        });
    }

    private void onGaugeDiagnose() {
        gaugeTask("게이지 진단", false, e -> {
            String diag = e.diagnose();
            String where = saveToDownloads("gauge-diag-" + System.currentTimeMillis() + ".log", "text/plain",
                                           diag.getBytes("UTF-8"));
            log("· 진단 로그 저장됨: " + where);
            log("· 이 파일을 채팅에 올려주세요 — 게이트웨이를 찾았는지, 컬렉터가 값을 받는지 봅니다.");
        });
    }

    /** 12/30: MINI APPS 풀스크린 시험판의 기록 세 개(창·타이어·정비/기어)를 한 파일로. 읽기만. */
    private void onGaugeFsLogs() {
        gaugeTask("풀스크린 기록 받기", false, e -> {
            log("· 풀스크린 기록 받는 중…");
            String t = e.fullscreenLogs();
            String where = saveToDownloads("mini-apps-fullscreen-" + logStamp() + ".log", "text/plain", t.getBytes("UTF-8"));
            log("· 풀스크린 기록 저장됨: " + where);
            log("· 이 파일을 채팅에 올려주세요.");
        });
    }

    private void onGaugeTheme() {
        gaugeTask("테마 파일 받기", false, e -> {
            log("· iDrive 화면 테마 파일 받는 중… (읽기만 함, 1~3분)");
            String stamp = logStamp();
            String list = e.themeListing();
            log("· 테마 목록 저장 (" + String.format("%,d", list.length()) + "자): "
                    + saveToDownloads("mini-theme-list-" + stamp + ".txt", "text/plain", list.getBytes("UTF-8")));
            byte[] tar = e.themeFiles();
            if (tar != null) log("· 테마 파일 묶음 저장: " + saveToDownloads("mini-theme-" + stamp + ".tar", "application/octet-stream", tar));
            else log("· 테마 파일 묶음: 못 만듦(헤드유닛에 묶음 도구가 없음)");
            byte[] bg = e.themeBackground();   // 12/30: 바탕 그림 원본(라운지·스포츠)과 그 설정 — 테마를 만들 때 쓸 자료
            if (bg != null) log("· 테마 바탕 저장: " + saveToDownloads("mini-theme-background-" + stamp + ".zip", "application/zip", bg));
            else log("· 테마 바탕: 못 받음");
            byte[] mm = e.themeMainMenu();     // 12/31 17:30: 가운데 틀 뒤의 둥근 원과 앨범아트 쪽 그림
            if (mm != null) log("· 메인 화면 원 · 앨범아트 저장: " + saveToDownloads("mini-theme-mainmenu-" + stamp + ".zip", "application/zip", mm));
            else log("· 메인 화면 원 · 앨범아트: 못 받음");
            byte[] ic = e.themeIcons();
            if (ic != null) log("· 테마 아이콘 저장: " + saveToDownloads("mini-theme-icons-" + stamp + ".zip", "application/zip", ic));
            else log("· 테마 아이콘: 못 받음");
            byte[] co = e.themeColours();      // 12/31: 색 등록표·상수표·변형표 — 커서·패널 색이 어디 있는지 보려고
            if (co != null) log("· 테마 색 표 저장: " + saveToDownloads("mini-theme-colours-" + stamp + ".zip", "application/zip", co));
            else log("· 테마 색 표: 못 받음");
            log("· 이 파일들을 채팅에 올려주세요.");
        });
    }

    // ------------------------------------------------------------------ ADAS (과속카메라/제한속도)

    private void onMostDump() {
        if (!adasReady()) return;
        log("· 순정 MOST 덤프 중… (1~2분, 읽기만 함)");
        new Thread(() -> {
            try {
                byte[] z = new com.evo6.minihud.core.MostDumpEngine(hu, this::log).dump(10);
                String where = saveToDownloads("most-dump-" + System.currentTimeMillis() + ".zip", "application/zip", z);
                log("· 순정 MOST 덤프 저장: " + where);
                log("· 이 파일을 채팅에 올려주세요.");
            } catch (Exception ex) { log("· 순정 MOST 덤프 실패: " + ex.getMessage()); }
        }).start();
    }

    private void onVehicleProbe() {
        if (!adasReady()) return;
        log("· 차량 데이터 찾기 시작 (읽기만 함)");
        new Thread(() -> {
            try {
                byte[] z = new com.evo6.minihud.core.VehicleProbeEngine(hu, this::log).collect(90);
                String where = saveToDownloads("vehicle-probe-" + System.currentTimeMillis() + ".zip", "application/zip", z);
                log("· 차량 데이터 찾기 저장: " + where);
                log("· 이 파일을 채팅에 올려주세요.");
            } catch (Exception ex) { log("· 차량 데이터 찾기 실패: " + ex.getMessage()); }
        }).start();
    }

    // ------------------------------------------------------------------ MOST 실시간 보기 (2026-12-17)
    private volatile com.evo6.minihud.core.MostLive mostLive;
    private Button btnLive, btnDiagLive;
    private TextView liveView;
    private ScrollView liveScroll;
    private EditText liveMarkText;
    private volatile boolean liveShowAll, liveRunning;
    private final java.util.ArrayDeque<String> liveLines = new java.util.ArrayDeque<>();

    private void liveAppend(java.util.List<String> lines) {
        runOnUiThread(() -> {
            for (String l : lines) {
                liveLines.addLast(l);
                while (liveLines.size() > 400) liveLines.removeFirst();
            }
            StringBuilder b = new StringBuilder();
            for (String l : liveLines) b.append(l).append('\n');
            liveView.setText(b);
            liveScroll.post(() -> liveScroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    private void onMostLive(boolean diag) {
        com.evo6.minihud.core.MostLive m = mostLive;
        if (liveRunning && m != null) {  // running (either kind): stop
            m.stop();
            return;
        }
        if (!adasReady()) return;
        com.evo6.minihud.core.MostLive nm = diag ? com.evo6.minihud.core.MostLive.diag(hu, this::log)
                : new com.evo6.minihud.core.MostLive(hu, this::log);
        nm.setShowAll(liveShowAll);
        mostLive = nm;
        liveRunning = true;
        (diag ? btnDiagLive : btnLive).setText(diag ? "진단 연결 시험 보기 끝" : "실시간 보기 끝");
        liveLines.clear();
        liveView.setText("");
        new Thread(() -> {
            try {
                nm.run(this::liveAppend);
            } catch (Exception ex) {
                log("· " + (diag ? "진단 연결 시험 보기" : "MOST 실시간 보기") + " 실패: " + ex.getMessage());
            } finally {
                liveRunning = false;
                runOnUiThread(() -> { btnLive.setText("실시간 보기 시작"); btnDiagLive.setText("진단 연결 시험 보기 시작"); });
                // the last session stays for '저장' until a new one starts
            }
        }, "most-live").start();
    }

    private void onMostLiveMark() {
        com.evo6.minihud.core.MostLive m = mostLive;
        if (m == null || !liveRunning) { log("· 먼저 '실시간 보기 시작'을 누르세요."); return; }
        String line = m.mark(liveMarkText.getText().toString());
        liveAppend(java.util.Collections.singletonList(line));
    }

    private void onMostLiveSave() {
        com.evo6.minihud.core.MostLive m = mostLive;
        if (m == null || m.count() == 0) { log("· 저장할 내용이 없습니다. 실시간 보기를 먼저 하세요."); return; }
        new Thread(() -> {
            try {
                String where = saveToDownloads((m.isDiag() ? "diag-live-" : "most-live-") + System.currentTimeMillis() + ".txt", "text/plain", m.saved());
                log("· " + (m.isDiag() ? "진단 연결 시험 보기" : "MOST 실시간 보기") + " 저장: " + where + " (" + m.count() + "줄) — 채팅에 올려주세요.");
            } catch (Exception ex) { log("· 저장 실패: " + ex.getMessage()); }
        }).start();
    }

    private void onHmiProbe() {
        if (!adasReady()) return;
        log("· HMI 프로세스 수집 중… (1~3분, 읽기만 함)");
        new Thread(() -> {
            try {
                String s = new com.evo6.minihud.core.HmiProbeEngine(hu, this::log).collect();
                String where = saveToDownloads("hmi-probe-" + System.currentTimeMillis() + ".txt", "text/plain", s.getBytes("UTF-8"));
                log("· HMI 프로세스 수집 저장: " + where);
                log("· 이 파일을 채팅에 올려주세요.");
            } catch (Exception ex) { log("· HMI 프로세스 수집 실패: " + ex.getMessage()); }
        }).start();
    }

    private boolean adasReady() {
        if (hu == null || !hu.alive()) { log("· 먼저 '연결 / 상태확인'으로 헤드유닛에 연결하세요."); return false; }
        return true;
    }

    private void onAdasDbUpdate() {
        if (!adasReady()) return;
        log("· 과속카메라 DB: 최신본 받는 중… (인터넷 필요)");
        new Thread(() -> {
            try { com.evo6.minihud.core.AdasDb.update(hu, this::log); }
            catch (Exception ex) { log("· 과속카메라 DB 업데이트 실패: " + ex.getMessage()); }
        }).start();
    }

    // ------------------------------------------------------------------ NBT AA/CP 탭 (JayJay3071, 구형 NBT)

    private void buildNbtPane() {
        LinearLayout n1 = card();
        n1.addView(sectionLabel("NBT AA/CP 버전 (JayJay3071)"));
        n1.addView(sub("'릴리스 불러오기'로 버전 목록을 받고 버전을 고르세요. 맨 위가 최신이고, [프리릴리스]는 시험판입니다. 설치는 그 버전의 Python 패키지(…Python….zip)를 씁니다."));
        nbtReleaseSpinner = new Spinner(this);
        setReleaseNames(nbtReleaseSpinner, new String[]{"(릴리스 불러오기를 누르세요)"});
        n1.addView(nbtReleaseSpinner);
        btnNbtLoad = button("릴리스 불러오기", CARD2, v -> onNbtLoadReleases());
        btnNbtPrefetch = button("미리 받기 (캐시)", CARD2, v -> onNbtPrefetch());
        n1.addView(btnNbtLoad);
        n1.addView(btnNbtPrefetch);
        n1.addView(sub("인터넷 될 때 미리 받아두면 차에서 인터넷 없이도 설치됩니다. 패키지의 모든 파일을 manifest 의 SHA-256 으로 검증합니다."));
        nbtPane.addView(n1);

        LinearLayout n3 = card();
        n3.addView(sectionLabel("게이트웨이 (NBT 재시작용)"));
        n3.addView(sub("NBT 재시작은 차량 게이트웨이(ZGW)를 거쳐 보냅니다. 비워두면 설치·재시작 때 자동으로 찾습니다(유선 ENET 연결일 때). 못 찾으면 ISTA·E-Sys 등에 나오는 주소를 넣으세요."));
        nbtGatewayField = new EditText(this);
        nbtGatewayField.setHint("예: 169.254.x.x (비우면 자동)");
        nbtGatewayField.setSingleLine(true);
        nbtGatewayField.setTextColor(TEXT);
        nbtGatewayField.setHintTextColor(SUB);
        nbtGatewayField.setText(getSharedPreferences("minihud", MODE_PRIVATE).getString("nbt_gateway", ""));
        n3.addView(nbtGatewayField);
        btnNbtGwSearch = button("게이트웨이 찾기", CARD2, v -> onNbtGatewaySearch());
        n3.addView(btnNbtGwSearch);
        nbtPane.addView(n3);

        LinearLayout n4 = card();
        n4.addView(sectionLabel("동작"));
        btnNbtInstall = button("NBT 설치", OK, v -> onNbtInstall());
        btnNbtRestart = button("NBT 재시작", ACCENT, v -> onNbtRestart());
        btnNbtUninstall = button("되돌리기 (제거)", WARN, v -> onNbtUninstall());
        btnNbtStatus = button("상태확인", CARD2, v -> onNbtStatus());
        n4.addView(btnNbtInstall);
        n4.addView(btnNbtRestart);
        n4.addView(btnNbtUninstall);
        n4.addView(btnNbtStatus);
        n4.addView(sub("설치 후 'NBT 재시작'을 해야 Multimedia → Android Auto / CarPlay 메뉴가 나타납니다. 재시작은 설치된 패키지의 nbt_reset 으로 게이트웨이를 거쳐 보냅니다(헤드유닛을 끄는 명령은 절대 쓰지 않음 — 부팅이 잠길 수 있음)."));
        nbtPane.addView(n4);

        LinearLayout n2 = card();
        n2.addView(sectionLabel("알아둘 것"));
        n2.addView(sub("· 구형 BMW NBT(2013–2016, CIC 다음 세대) 용 유선 Android Auto · 유선 CarPlay 입니다. NBT Evo 에는 설치하지 않습니다(연결하면 확인 후 중단) — MINI 의 NBT Evo 에는 앞의 두 탭을 쓰세요."));
        n2.addView(sub("· 헤드유닛 SSH root 접속이 먼저 열려 있어야 합니다(개발자 안내: FeatureInstaller). 기본 주소 169.254.199.99, 유선 ENET 연결 권장."));
        n2.addView(sub("· 이 앱은 개발자 설치 프로그램(nbt_aa_installer.py)과 같은 파일을 같은 방법으로 씁니다. 건드리는 곳은 /var/opt/hmi/data/rw 의 NbtAndroidAutoRT · Plugins/NbtAndroidAuto 두 폴더뿐이고, 제거하면 그 둘만 지웁니다."));
        n2.addView(sub("· 소리는 폰을 블루투스로도 연결해야 나옵니다(아이폰은 차에서 '오디오'만 켜기). NBT 시계가 틀리면 Android Auto 연결이 끊깁니다."));
        n2.addView(sub("· 시험 단계(프리릴리스)이며 개발자 차량 몇 대에서만 확인됐습니다. github.com/JayJay3071/nbt-android-auto 를 꼭 읽으세요."));
        n2.addView(sub("· 크레딧: Android Auto 코어 NBT-AAD (c) 2026 nanaisu · 선명한 화면/하드웨어 디코딩(nbt_decoder), CarPlay(nbt_carplay), 헤드유닛 리셋(nbt_reset) Copyright (c) 2026 Valentin Radu <valentin.radu@valinet.ro> · 소스: https://github.com/JayJay3071/nbt-android-auto · 바이너리 릴리스는 PolyForm Noncommercial 1.0.0 (무료·판매 금지). 권한 전문은 설치 때 진행 로그에 표시됩니다."));
        nbtPane.addView(n2);
    }

    private void onNbtLoadReleases() {
        if (busy) return;
        bg("NBT 릴리스", () -> {
            log("· NBT AA/CP 릴리스 (JayJay3071/nbt-android-auto)");
            List<Ota.Release> rs = Ota.listLatestOnly(Ota.Source.NBT_JJ, this::log);
            this.nbtReleases = rs;
            final String[] names = new String[Math.max(1, rs.size())];
            if (rs.isEmpty()) names[0] = "(릴리스 없음)";
            else for (int i = 0; i < rs.size(); i++) names[i] = rs.get(i).label() + (i == 0 ? "  (최신)" : "");
            runOnUiThread(() -> setReleaseNames(nbtReleaseSpinner, names));
        });
    }

    /** 선택 릴리스(없으면 최신)의 NBT payload — 캐시에 없으면 받아 둔다. */
    private com.evo6.minihud.core.NbtPayload ensureNbtPayload() throws Exception {
        Ota.Release r = Ota.pickOrLatest(nbtReleases, nbtReleaseSpinner != null ? nbtReleaseSpinner.getSelectedItemPosition() : -1, Ota.Source.NBT_JJ, this::log);
        return com.evo6.minihud.core.NbtPayload.ensure(r, cacheDir(), this::log);
    }

    private void onNbtPrefetch() {
        if (busy) return;
        bg("NBT 미리받기", () -> {
            ensureNbtPayload();
            log("· 미리 받기 완료 — 이제 인터넷 없이도 설치할 수 있습니다.");
        });
    }

    /** 게이트웨이 검색 UDP 소켓을 선택한 네트워크(유선 USB 이더넷 등)에 묶는다. 못 찾으면 기본 경로. */
    private com.evo6.minihud.core.NbtInstallEngine.SocketBinder nbtBinder(int mode) {
        final Network net = NetTools.find(this, mode);
        return net == null ? null : sock -> net.bindSocket(sock);
    }

    private String nbtGateway() {
        String g = nbtGatewayField.getText().toString().trim();
        getSharedPreferences("minihud", MODE_PRIVATE).edit().putString("nbt_gateway", g).apply();
        return g;
    }

    private void onNbtGatewaySearch() {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int mode = selectedMode();
        bg("게이트웨이 찾기", () -> {
            String host = typed.isEmpty() ? NetTools.HU_LINK_LOCAL_PREFIX + "99" : typed;
            log("· 차량 게이트웨이 찾는 중… (헤드유닛 " + host + " 쪽 네트워크)");
            String g = com.evo6.minihud.core.NbtInstallEngine.findGateway(host, 3000, nbtBinder(mode));
            if (g == null) { log("· 게이트웨이를 찾지 못했습니다. 유선 연결·시동을 확인하거나 주소를 직접 넣으세요."); return; }
            log("· 게이트웨이 찾음: " + g);
            runOnUiThread(() -> { nbtGatewayField.setText(g); nbtGateway(); });
        });
    }

    private void onNbtInstall() {
        if (busy) return;
        if (!ck1.isChecked() || !ck2.isChecked()) { log("· 시작 전 확인 두 항목에 모두 체크하세요."); return; }
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        final String gw = nbtGateway();
        bg("NBT 설치", () -> {
            com.evo6.minihud.core.NbtPayload p = ensureNbtPayload();
            String ip = resolveIp(typed, mode, port, pw, true);
            connect(ip, port, mode, pw);
            new com.evo6.minihud.core.NbtInstallEngine(hu, ip, this::log).withBinder(nbtBinder(mode)).install(p, gw);
        });
    }

    private void onNbtRestart() {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        final String gw = nbtGateway();
        bg("NBT 재시작", () -> {
            String ip = resolveIp(typed, mode, port, pw, true);
            connect(ip, port, mode, pw);
            new com.evo6.minihud.core.NbtInstallEngine(hu, ip, this::log).withBinder(nbtBinder(mode)).restart(gw);
        });
    }

    private void onNbtUninstall() {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg("NBT 되돌리기", () -> {
            String ip = resolveIp(typed, mode, port, pw, true);
            connect(ip, port, mode, pw);
            new com.evo6.minihud.core.NbtInstallEngine(hu, ip, this::log).withBinder(nbtBinder(mode)).uninstall();
        });
    }

    private void onNbtStatus() {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg("NBT 상태", () -> {
            String ip = resolveIp(typed, mode, port, pw, true);
            connect(ip, port, mode, pw);
            log("· NBT AA/CP 상태:");
            for (String ln : new com.evo6.minihud.core.NbtInstallEngine(hu, ip, s -> {}).status().split("\n"))
                if (!ln.isEmpty()) log("  │ " + ln);
        });
    }

    private void buildAaPane() {
        LinearLayout a1 = card();
        a1.addView(sectionLabel("Android Auto 버전 (릴리스)"));
        a1.addView(sub("소스를 고르고 '릴리스 불러오기'를 누르면 버전 목록이 나옵니다. 맨 위가 최신이고, [프리릴리스]는 시험판입니다."));
        aaSourceGroup = new RadioGroup(this);
        aaSourceGroup.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton rbAaOurs = radio("MINI용 커스텀");
        RadioButton rbAaOfficial = radio("Sq00ky 공식");
        rbAaOurs.setId(View.generateViewId());
        rbAaOfficial.setId(View.generateViewId());
        aaSourceGroup.addView(rbAaOurs);
        aaSourceGroup.addView(rbAaOfficial);
        rbAaOurs.setChecked(true);
        rbAaOfficial.setVisibility(View.GONE);   // 12/20: Android Auto 는 MINI용 커스텀만
        aaSourceGroup.setOnCheckedChangeListener((g, id) -> {
            aaReleases = new ArrayList<>();
            setReleaseNames(aaReleaseSpinner, new String[]{"(릴리스 불러오기를 누르세요)"});
        });
        a1.addView(aaSourceGroup);
        aaReleaseSpinner = new Spinner(this);
        setReleaseNames(aaReleaseSpinner, new String[]{"(릴리스 불러오기를 누르세요)"});
        a1.addView(aaReleaseSpinner);
        btnAaLoad = button("릴리스 불러오기", CARD2, v -> onAaLoadReleases());
        btnAaDownload = button("미리 받기 (캐시)", CARD2, v -> onAaDownload());
        a1.addView(btnAaLoad);
        a1.addView(btnAaDownload);
        a1.addView(sub("인터넷 될 때 미리 받아두면, 차에서 인터넷 없이도(무선 OBD) 바로 설치됩니다. 공식은 GitHub 가 기록한 SHA-256, MINI용 커스텀은 SHA256SUMS 로 검증합니다."));
        aaPane.addView(a1);

        LinearLayout a3 = card();
        a3.addView(sectionLabel("동작"));
        btnAaInstall = button("Android Auto 설치", OK, v -> onAaInstall());
        btnAaReboot = button("헤드유닛 재부팅", ACCENT, v -> onReboot());
        btnAaUninstall = button("되돌리기 (제거)", WARN, v -> onAaUninstall());
        btnAaStatus = button("상태확인", CARD2, v -> onAaStatus());
        a3.addView(btnAaInstall);
        a3.addView(btnAaReboot);
        a3.addView(btnAaUninstall);
        a3.addView(btnAaStatus);
        // 2027-01-02: Android Auto + AA Wide View + 홈 타일을 한 번에, 남는 것 없이 (AaCleanEngine). CarPlay HUD 는 안 건드림
        btnAaScan = button("남은 것 점검 (읽기만)", CARD2, v -> onAaClean(false));
        btnAaClean = button("클린 삭제 (Android Auto + AA HUD + 홈 타일 + NBTApps)", WARN, v -> onAaCleanAsk());
        a3.addView(btnAaScan);
        a3.addView(btnAaClean);
        a3.addView(sub("클린 삭제: Android Auto, Android Auto HUD(Wide View), 홈 화면 타일, 방화벽 규칙, 설정을 한 번에 지우고 남은 것이 없는지 다시 확인합니다. 설치 파일이 없어도 됩니다. NBTApps 도 통째로 지웁니다(에이전트와 그걸로 설치한 앱 전부 — 이 차의 SSH 가 NBTApps 의 SSH 앱이면 그 뒤로는 연결할 수 없습니다). CarPlay HUD 는 그대로 둡니다."));
        a3.addView(sub("설치·업데이트 후 재부팅해야 iDrive 의 미디어/라디오 메뉴에 Android Auto 가 나타납니다. 업데이트 때 이전 버전은 헤드유닛에 백업(.old)으로 남습니다."));
        aaPane.addView(a3);

        LinearLayout av = card();
        av.addView(sectionLabel("화면 화질 / 최적화 (무선 버벅임)"));
        av.addView(button("화질 우선 (1280×720, 기본)", CARD2, v -> onAaVideo(false)));
        av.addView(button("최적화 우선 (800×480 · 빠릿)", ACCENT, v -> onAaVideo(true)));
        av.addView(sub("무선 Android Auto 가 버벅이면 '최적화 우선'을 고르세요. 화면을 800×480 으로 낮춰 전송량을 약 2.4배 줄이고(화질은 조금 낮아짐), 버퍼를 작게(5프레임, 기본 15) 둬서 반응을 최대한 빠릿하게 합니다. 안드로이드 오토는 800×480 / 1280×720 / 1920×1080 세 가지만 지원해 그 사이 값은 없습니다. 적용 후 폰을 다시 연결하거나 재부팅하세요."));
        aaPane.addView(av);

        LinearLayout a2 = card();
        a2.addView(sectionLabel("알아둘 것"));
        a2.addView(sub("· Android Auto 를 쓰려면 코딩이 필요합니다: 3000 HMI 의 REMOTE_HMI · A4A · A4A_REMOTE_APS → aktiv. 무선은 Wi-Fi Direct 항목도 필요합니다(원본 coding-requirements.md 참고)."));
        a2.addView(sub("· 처음 쓸 때는 폰을 차에 블루투스로 새로 페어링해야 하는 경우가 많습니다. AAIdrive 앱이 깔려 있으면 지우세요."));
        a2.addView(sub("· 원본은 Supra/BMW 기준이며 MINI 는 공식 검증 대상이 아닙니다. NBT-AAD 는 PolyForm Noncommercial 1.0.0 (무료·판매 금지)."));
        aaPane.addView(a2);
    }

    /** 항상 보이는 파란 스크롤바 오버레이로 ScrollView를 감싼다. */
    private FrameLayout withScrollbar(final ScrollView sv) {
        sv.setVerticalScrollBarEnabled(false);
        final FrameLayout fl = new FrameLayout(this);
        fl.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        final View bar = new View(this) {
            { setWillNotDraw(false); }
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                if (sv.getChildCount() == 0) return;
                int content = sv.getChildAt(0).getHeight();
                int view = sv.getHeight();
                if (content <= view || view == 0) return;
                int w = getWidth();
                p.setColor(0x33FFFFFF);
                c.drawRect(0, 0, w, getHeight(), p);
                float ratio = (float) view / content;
                float thumb = Math.max(dp(24), getHeight() * ratio);
                float max = getHeight() - thumb;
                float pos = max * ((float) sv.getScrollY() / (content - view));
                p.setColor(ACCENT);
                c.drawRoundRect(0, pos, w, pos + thumb, w / 2f, w / 2f, p);
            }
        };
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(5), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        fl.addView(bar, blp);
        sv.getViewTreeObserver().addOnScrollChangedListener(bar::invalidate);
        sv.getViewTreeObserver().addOnGlobalLayoutListener(bar::invalidate);
        return fl;
    }

    // ------------------------------------------------------------------ 동작

    private int selectedMode() {
        // 첫 라디오=유선(ETHERNET), 둘째=무선(WIFI)
        return modeGroup.getChildAt(0) != null && ((RadioButton) modeGroup.getChildAt(0)).isChecked()
                ? NetTools.MODE_ETHERNET : NetTools.MODE_WIFI;
    }

    private void onConnectStatus() {
        if (busy) return;
        if (curTab == TAB_ENTRY) { onEntryStatus(); return; }
        if (curTab == TAB_NBT) { onNbtStatus(); return; }
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg("연결", () -> {
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
            log("· 상태 조회 중…");
            InstallEngine eng = new InstallEngine(hu, null, this::log);
            try {
                String st = eng.status();
                for (String ln : st.split("\n")) if (!ln.isEmpty()) log("  │ " + ln);
            } catch (Exception e) {
                // status 는 payload(스크립트)가 필요하므로, payload 없으면 노드 확인만.
                eng.detectNode();
                log("· 연결 OK (상태 상세는 설치 payload가 있을 때 표시됩니다).");
            }
        });
    }

    /** CarPlay HUD 소스: 라디오 순서대로 MINI용 커스텀 / bugfinderx 원본 / Wide View. */
    private Ota.Source selectedSource() {
        if (sourceGroup == null) return Ota.Source.OURS;
        if (isChecked(sourceGroup, 1)) return Ota.Source.UPSTREAM;
        if (isChecked(sourceGroup, 2)) return Ota.Source.WIDEVIEW;
        return Ota.Source.OURS;
    }

    private static boolean isChecked(RadioGroup g, int i) {
        return g.getChildAt(i) instanceof RadioButton && ((RadioButton) g.getChildAt(i)).isChecked();
    }

    private void onLoadReleases() {
        if (busy) return;
        final Ota.Source src = selectedSource();
        bg("릴리스", () -> {
            List<Ota.Release> rs = Ota.listLatestOnly(src, this::log);
            this.releases = rs;
            final String[] names = new String[Math.max(1, rs.size())];
            if (rs.isEmpty()) names[0] = src == Ota.Source.WIDEVIEW ? "(Wide View 릴리스 아직 없음)" : "(릴리스 없음)";
            else for (int i = 0; i < rs.size(); i++) names[i] = rs.get(i).label() + (i == 0 ? "  (최신)" : "");
            runOnUiThread(() -> setReleaseNames(names));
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

    /** 선택 버전의 payload(carplay 폴더)를 돌려준다. 캐시에 있으면 그대로, 없으면 받아서 캐시에 저장.
     *  두 소스(우리/업스트림)의 서로 다른 압축 구조를 normalizePayload 로 통일한다. */
    // ---- 12/21: 직접 고른 설치 파일(zip) — 있으면 설치·되돌리기는 릴리스 대신 이걸 쓴다
    private static final int REQ_LOCAL_PAYLOAD = 4703;
    private TextView localPayloadInfo;
    private Runnable afterLocalPick;   // 12/21: 초보용 대화가 고르기 뒤에 이어갈 것
    private Button btnLocalClear;

    private File localPayloadFile() { return new File(getFilesDir(), "local/" + LocalPayload.SAVED_NAME); }

    private boolean localPayloadOn() { return localPayloadFile().isFile(); }

    private String localPayloadName() { return getSharedPreferences("minihud", MODE_PRIVATE).getString("local_cp_name", LocalPayload.SAVED_NAME); }

    private void showLocalPayload() {
        boolean on = localPayloadOn();
        String nm = localPayloadName();
        runOnUiThread(() -> {
            if (localPayloadInfo != null)
                localPayloadInfo.setText(on ? "직접 고른 설치 파일: " + nm + " — 설치·되돌리기는 위 릴리스 대신 이 파일로 합니다."
                        : "릴리스 대신 설치 파일(zip)을 직접 고를 수 있습니다(예: BMW F 바디용 빌드).");
            if (btnLocalClear != null) btnLocalClear.setVisibility(on ? View.VISIBLE : View.GONE);
        });
    }

    private void pickLocalPayload() {
        if (busy) { lastError = "다른 작업이 진행 중입니다"; localPickAbort(); return; }
        android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
        it.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        it.setType("*/*");
        try { startActivityForResult(it, REQ_LOCAL_PAYLOAD); }
        catch (Exception e) { lastError = "파일 선택 화면을 열 수 없습니다"; log("· 파일 선택 화면을 열 수 없습니다: " + e.getMessage()); localPickAbort(); }
    }

    /** 12/21 정리: 고르기 화면이 안 열렸을 때 초보용 대화가 멈춰 있지 않게 바로 이어간다. */
    private void localPickAbort() {
        Runnable after = afterLocalPick;
        afterLocalPick = null;
        if (after != null) runOnUiThread(after);
    }

    private void onLocalPayloadPicked(final android.net.Uri uri) {
        String nm = "설치 파일.zip";
        try (android.database.Cursor c = getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) nm = c.getString(0);
        } catch (Exception ignored) {}
        final String name = nm;
        bg("설치 파일 확인", () -> {
            File tmp = new File(getFilesDir(), "local/picked.tmp");
            //noinspection ResultOfMethodCallIgnored
            tmp.getParentFile().mkdirs();
            try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                 java.io.OutputStream os = new java.io.FileOutputStream(tmp)) {
                if (in == null) throw new java.io.IOException("파일을 열 수 없습니다.");
                byte[] b = new byte[65536]; int n;
                while ((n = in.read(b)) > 0) os.write(b, 0, n);
            }
            try {
                LocalPayload.prepare(tmp, new File(getFilesDir(), "cache"), this::log);   // 형식 확인
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                throw e;
            }
            File dst = localPayloadFile();
            //noinspection ResultOfMethodCallIgnored
            dst.delete();
            if (!tmp.renameTo(dst)) throw new java.io.IOException("고른 파일을 저장하지 못했습니다.");
            getSharedPreferences("minihud", MODE_PRIVATE).edit().putString("local_cp_name", name).apply();
            log("· 설치 파일을 골랐습니다: " + name + " — 이제 '설치'를 누르면 이 파일로 설치합니다.");
            showLocalPayload();
        });
    }

    private void clearLocalPayload() {
        if (busy) return;
        //noinspection ResultOfMethodCallIgnored
        localPayloadFile().delete();
        LocalPayload.dropCache(new File(getFilesDir(), "cache"), null);
        log("· 직접 고른 설치 파일을 해제했습니다 — 다시 릴리스로 설치합니다.");
        showLocalPayload();
    }

    /** 설치·되돌리기에 쓸 carplay 폴더: 직접 고른 파일이 있으면 그것, 없으면 고른 릴리스. */
    private File hudPayload() throws Exception {
        if (localPayloadOn()) return LocalPayload.prepare(localPayloadFile(), new File(getFilesDir(), "cache"), this::log);
        return ensurePayload(pickRelease());
    }

    private File ensurePayload(Ota.Release r) throws Exception {
        File base = new File(getFilesDir(), "cache/" + selectedSource().name() + "_" + safeTag(r.tag));
        File done = new File(base, ".done");
        if (!done.isFile()) {
            log("· 다운로드: " + r.tag);
            byte[] zip = Ota.download(r, this::log);
            deleteRec(base);
            //noinspection ResultOfMethodCallIgnored
            base.mkdirs();
            Ota.unzipTo(zip, base, this::log);
            //noinspection ResultOfMethodCallIgnored
            done.createNewFile();
        } else {
            log("· 캐시 사용: " + r.tag + " (다운로드 생략)");
        }
        return Ota.normalizePayload(base, this::log);
    }

    private String safeTag(String t) { return t == null ? "latest" : t.replaceAll("[^A-Za-z0-9._-]", "_"); }

    /** 스피너에서 고른 릴리스. 목록이 없으면 최신을 받아 쓴다. */
    private Ota.Release pickRelease() throws Exception {
        List<Ota.Release> rs = releases;
        int idx = releaseSpinner != null ? releaseSpinner.getSelectedItemPosition() : -1;
        return Ota.pickOrLatest(rs, idx, selectedSource(), this::log);
    }

    private void setReleaseNames(String[] names) { setReleaseNames(releaseSpinner, names); }

    private void setReleaseNames(Spinner sp, String[] names) {
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, names) {
            @Override public View getView(int pos, View cv, android.view.ViewGroup parent) {
                TextView t = (TextView) super.getView(pos, cv, parent);
                t.setTextColor(TEXT); return t;
            }
        };
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
    }

    // ------------------------------------------------------------------ Android Auto 탭

    private Ota.Source aaSource() {
        return aaSourceGroup != null && aaSourceGroup.getChildAt(1) != null
                && ((RadioButton) aaSourceGroup.getChildAt(1)).isChecked() ? Ota.Source.AA_OFFICIAL : Ota.Source.AA_OURS;
    }

    private void onAaLoadReleases() {
        if (busy) return;
        final Ota.Source src = aaSource();
        bg("AA 릴리스", () -> {
            log("· Android Auto 릴리스 (" + (src == Ota.Source.AA_OFFICIAL ? "Sq00ky 공식" : "MINI용 커스텀") + ")");
            List<Ota.Release> rs = Ota.listLatestOnly(src, this::log);
            this.aaReleases = rs;
            final String[] names = new String[Math.max(1, rs.size())];
            if (rs.isEmpty()) names[0] = src == Ota.Source.AA_OURS ? "(MINI용 커스텀 릴리스 없음 — 공식을 고르세요)" : "(릴리스 없음)";
            else for (int i = 0; i < rs.size(); i++) names[i] = rs.get(i).label() + (i == 0 ? "  (최신)" : "");
            runOnUiThread(() -> setReleaseNames(aaReleaseSpinner, names));
        });
    }

    private Ota.Release pickAaRelease(Ota.Source src) throws Exception {
        List<Ota.Release> rs = aaReleases;
        int idx = aaReleaseSpinner != null ? aaReleaseSpinner.getSelectedItemPosition() : -1;
        return Ota.pickOrLatest(rs, idx, src, this::log);
    }

    /** 선택한 AA 릴리스의 androidauto/ 폴더(캐시에 없으면 받아서 저장). */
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
        if (!ck1.isChecked() || !ck2.isChecked()) { log("· 시작 전 확인 두 항목에 모두 체크하세요."); return; }
        final Ota.Source src = aaSource();
        // 공통 흐름(huTask): 설치 파일 먼저 받기(인터넷) → 차 찾기 → 연결 → 엔진. KIND_EVO = resolveIp 4인자와 동일.
        huTask("AA 설치", () -> ensureAaPayload(src), KIND_EVO,
                h -> new AaInstallEngine(h, ensureAaPayload(src), this::log),
                e -> {
                    if (e.install()) log("· Android Auto 설치 완료. '헤드유닛 재부팅'을 누르면 미디어/라디오 메뉴에 Android Auto 가 나타납니다.");
                    else log("· 설치가 완료되지 않았습니다. 로그를 확인하세요(중간에 실패하면 이전 상태로 되돌려 둡니다).");
                });
    }

    private void onAaUninstall() {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg("AA 되돌리기", () -> {
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
            if (new AaInstallEngine(hu, null, this::log).uninstall())
                log("· Android Auto 제거 완료. '헤드유닛 재부팅'으로 iDrive 메뉴에서도 사라집니다.");
        });
    }

    private void onAaCleanAsk() {
        if (busy) return;
        new android.app.AlertDialog.Builder(this)
                .setTitle("클린 삭제")
                .setMessage("이 차의 Android Auto, Android Auto HUD(Wide View), 홈 화면 타일을 모두 지웁니다(설정 포함).\nNBTApps 도 통째로 지웁니다: 에이전트, 짝지은 휴대폰, 그걸로 설치한 앱 전부.\n※ 이 차에 SSH 로 들어가는 길이 NBTApps 의 SSH 앱뿐이면, 지운 뒤에는 이 앱으로 다시 연결할 수 없습니다. CarPlay HUD 는 그대로 둡니다.\n\n정차·시동 상태에서 하세요. 계속할까요?")
                .setPositiveButton("지우기", (d, w) -> onAaClean(true))
                .setNegativeButton("취소", null)
                .show();
    }

    /** clean=false: 읽기만(남은 것 점검). true: Android Auto + AA Wide View + 홈 타일 전부 지우고 다시 점검. */
    private void onAaClean(boolean clean) {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        final File nd = nahDir;
        final File rs = nd == null ? null : new File(nd, "aatile/aa-menu-look/restore.sh");
        bg(clean ? "AA 클린 삭제" : "AA 남은 것 점검", () -> {
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
            com.evo6.minihud.core.AaCleanEngine e = new com.evo6.minihud.core.AaCleanEngine(hu, rs, this::log);
            com.evo6.minihud.core.AaCleanEngine.Result r = clean ? e.clean() : e.scan();
            if (r.left < 0) { if (clean) log("· NBTApps 를 지우는 중에 iDrive 가 다시 시작되면 여기서 끊길 수 있습니다 — 다시 연결해 '남은 것 점검'을 눌러 보세요."); return; }
            if (!clean) log(r.left == 0 ? "· 점검: 남은 것이 없습니다." : "· 점검: " + r.left + "가지가 있습니다(위 목록). 아무것도 바꾸지 않았습니다.");
            else if (r.left == 0) log("· 클린 삭제 완료 — 남은 것이 없습니다. '헤드유닛 재부팅'을 누르면 iDrive 메뉴에서도 사라집니다.");
            else log("· 클린 삭제를 했지만 " + r.left + "가지가 남았습니다(위 '지운 뒤' 목록). 재부팅 뒤 한 번 더 눌러 보고, 그래도 남으면 이 로그를 보내 주세요.");
        });
    }

    private void onAaVideo(boolean optimize) {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg(optimize ? "AA 최적화 우선" : "AA 화질 우선", () -> {
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
            new AaInstallEngine(hu, null, this::log).videoProfile(optimize);
        });
    }

    private void onAaStatus() {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg("AA 상태", () -> {
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
            log("· Android Auto 상태:");
            for (String ln : new AaInstallEngine(hu, null, this::log).status().split("\n"))
                if (!ln.isEmpty()) log("  │ " + ln);
        });
    }

    private void onInstall() {
        if (busy) return;
        if (!ck1.isChecked() || !ck2.isChecked()) { log("· 시작 전 확인 두 항목에 모두 체크하세요."); return; }
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg("설치", () -> {
            File carplay = hudPayload();
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
            InstallEngine eng = new InstallEngine(hu, carplay, this::log);
            boolean ok = eng.install();
            if (ok) log("· 설치 완료. HUD 메뉴 반영을 위해 '헤드유닛 재부팅'을 눌러주세요(길안내는 다음 CarPlay 연결부터 바로 표시).");
            else log("· 설치가 완료되지 않았습니다. 로그를 확인하세요.");
        });
    }

    private void onUninstall() {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg("되돌리기", () -> {
            File carplay = hudPayload();
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
            new InstallEngine(hu, carplay, this::log).uninstall();
        });
    }

    private void onAllCleanAsk() {
        if (busy) return;
        new android.app.AlertDialog.Builder(this)
                .setTitle("전체 클린 삭제")
                .setMessage("이 차에 설치된 것을 전부 지웁니다.\n· iDrive 앱과 테마(MINI APPS, 게이지, 다른 프로그램으로 넣은 ID6 Apps 등) — 테마는 순정 화면으로 되돌림\n· CarPlay HUD(백업 포함)\n· Android Auto, Android Auto HUD, 홈 타일\n· NBTApps 와 그걸로 설치한 앱 전부\n\n※ 이 차의 SSH 가 NBTApps 의 SSH 앱으로만 열려 있으면, 지운 뒤에는 다시 연결할 수 없습니다.\n※ 안심주행 패치는 그 탭의 '복원'으로 따로 되돌립니다.\n\n정차·시동 상태에서 하세요. 계속할까요?")
                .setPositiveButton("전부 지우기", (d, w) -> onAllClean(true))
                .setNegativeButton("취소", null)
                .show();
    }

    /** 전체: iDrive 앱·테마 → CarPlay HUD → Android Auto·NBTApps(맨 마지막: NBTApps 가 iDrive 를 다시 시작하거나 SSH 를 끊을 수 있다). */
    private void onAllClean(boolean clean) {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        final File nd = nahDir;
        final File rs = nd == null ? null : new File(nd, "aatile/aa-menu-look/restore.sh");
        bg(clean ? "전체 클린 삭제" : "전체 남은 것 점검", () -> {
            File carplay = null;
            if (clean) { try { carplay = hudPayload(); } catch (Exception ex) { log("· CarPlay HUD 설치 파일을 받지 못했습니다: " + ex.getMessage()); } }
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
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
            else if (left == 0) log("· 전체 클린 삭제 완료 — 남은 것이 없습니다. '헤드유닛 재부팅'을 눌러 주세요.");
            else log("· 전체 클린 삭제를 했지만 " + left + "가지가 남았습니다(위 목록). 재부팅 뒤 한 번 더 눌러 보고, 그래도 남으면 이 로그를 보내 주세요.");
        });
    }

    private void onCpCleanAsk() {
        if (busy) return;
        new android.app.AlertDialog.Builder(this)
                .setTitle("CarPlay HUD 클린 삭제")
                .setMessage("이 차의 CarPlay HUD(Wide View, 예전 HUD 흔적 포함)를 제거하고, 제거 뒤 남는 백업 폴더(순정 사본 포함)·설정·올린 파일까지 지웁니다. Android Auto 쪽은 그대로 둡니다.\n\n정차·시동 상태에서 하세요. 계속할까요?")
                .setPositiveButton("지우기", (d, w) -> onCpClean(true))
                .setNegativeButton("취소", null)
                .show();
    }

    /** clean=false: 읽기만(남은 것 점검). true: CarPlay HUD 제거 + 남는 백업·잠금·올린 파일까지 지우고 다시 점검. */
    private void onCpClean(boolean clean) {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg(clean ? "CarPlay HUD 클린 삭제" : "CarPlay HUD 남은 것 점검", () -> {
            File carplay = clean ? hudPayload() : null;
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
            com.evo6.minihud.core.CpCleanEngine e = new com.evo6.minihud.core.CpCleanEngine(hu, carplay, this::log);
            com.evo6.minihud.core.AaCleanEngine.Result r = clean ? e.clean() : e.scan();
            if (r.left < 0) return;
            if (!clean) log(r.left == 0 ? "· 점검: 남은 것이 없습니다." : "· 점검: " + r.left + "가지가 있습니다(위 목록). 아무것도 바꾸지 않았습니다.");
            else if (r.left == 0) log("· CarPlay HUD 클린 삭제 완료 — 남은 것이 없습니다. '헤드유닛 재부팅'을 눌러 주세요.");
            else log("· 클린 삭제를 했지만 " + r.left + "가지가 남았습니다(위 목록). 재부팅 뒤 한 번 더 눌러 보고, 그래도 남으면 이 로그를 보내 주세요.");
        });
    }

    private void onOldHud() {   // 12/20: 예전 HUD 흔적 찾기·정리
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg("예전 HUD 흔적 정리", () -> {
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
            com.evo6.minihud.core.OldHudScan os = new com.evo6.minihud.core.OldHudScan(hu, this::log);
            com.evo6.minihud.core.OldHudScan.Report r = os.scan();
            if (!r.stray.isEmpty()) { os.clean(r); log("· 정리했습니다. '헤드유닛 재부팅'을 눌러 주세요."); }
            else if (!r.notes.isEmpty()) log("· 옮길 파일은 없지만 위 알림이 있습니다. 재부팅 뒤에도 계속되면 'HMI 프로세스 수집' 결과를 보내 주세요.");
            else log("· 예전 HUD 흔적이 없습니다.");
        });
    }

    private void onLogOn() {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg("로그켜기", () -> {
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
            new InstallEngine(hu, null, this::log).enableDebugLog();
        });
    }

    private void onLogGet(String scenario, String prefix) {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg("로그가져오기(" + scenario + ")", () -> {
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
            InstallEngine eng = new InstallEngine(hu, null, this::log);
            byte[] data = eng.fetchLog(scenario);
            String where = saveLog(data, prefix);
            log("· [" + scenario + "] 로그 저장됨: " + where);
            // CP Wide View 1.0.22 '앱 화면 캡처 시험'을 켰을 때만 있음: 영상 파일도 같은 폴더에
            long ts = System.currentTimeMillis();
            for (java.util.Map.Entry<String, byte[]> e : eng.fetchScreenFiles().entrySet())
                log("· 앱 화면 캡처 저장됨: " + saveToDownloads(prefix + "-screen-" + ts + "-" + e.getKey(), "application/octet-stream", e.getValue()));
            log("· 이 파일을 채팅에 올려주세요.");
        });
    }

    /** 로그를 다운로드 폴더에 저장(가능하면), 아니면 앱 폴더에. 사용자용 위치 문자열 반환. */
    private String saveLog(byte[] data, String prefix) throws Exception {
        return saveToDownloads(prefix + "-hud-" + System.currentTimeMillis() + ".log", "text/plain", data);
    }

    /** 현재 진행 로그 전체를 다운로드 폴더에 .log 파일로 저장. */
    private void saveLogNow() {
        final String text = logView == null ? "" : logView.getText().toString();
        if (text.trim().isEmpty()) { toast("저장할 로그가 없습니다."); return; }
        new Thread(() -> {
            try {
                String name = "mini-installer-" + logStamp() + ".log";
                String where = saveToDownloads(name, "text/plain", text.getBytes("UTF-8"));
                runOnUiThread(() -> { log("· 로그 저장됨: " + where); toast("로그 저장: " + where); });
            } catch (Exception ex) {
                runOnUiThread(() -> { log("· 로그 저장 실패: " + ex.getMessage()); toast("로그 저장 실패: " + ex.getMessage()); });
            }
        }).start();
    }

    /** 현재 진행 로그 전체를 클립보드에 복사. */
    private void copyLogNow() {
        String text = logView == null ? "" : logView.getText().toString();
        if (text.trim().isEmpty()) { toast("복사할 로그가 없습니다."); return; }
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("MINI 설치 로그", text));
            toast("로그를 복사했습니다.");
        } catch (Exception ex) { toast("복사 실패: " + ex.getMessage()); }
    }

    private String logStamp() {
        return new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(new java.util.Date());
    }

    private void toast(String m) {
        runOnUiThread(() -> android.widget.Toast.makeText(this, m, android.widget.Toast.LENGTH_SHORT).show());
    }

    /** 파일을 다운로드 폴더에 저장(가능하면), 아니면 앱 폴더에. 사용자용 위치 문자열 반환. */
    private String saveToDownloads(String name, String mime, byte[] data) throws Exception {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name);
            cv.put(android.provider.MediaStore.Downloads.MIME_TYPE, mime);
            cv.put(android.provider.MediaStore.Downloads.IS_PENDING, 1);
            android.net.Uri col = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            android.net.Uri uri = getContentResolver().insert(col, cv);
            if (uri != null) {
                try (java.io.OutputStream os = getContentResolver().openOutputStream(uri)) {
                    if (os != null) os.write(data);
                }
                cv.clear();
                cv.put(android.provider.MediaStore.Downloads.IS_PENDING, 0);
                getContentResolver().update(uri, cv, null, null);
                return "다운로드/" + name;
            }
        }
        File dir = new File(getExternalFilesDir(null), name.endsWith(".log") ? "logs" : "downloads");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File f = new File(dir, name);
        try (java.io.OutputStream os = new java.io.FileOutputStream(f)) { os.write(data); }
        return f.getAbsolutePath();
    }

    private void onReboot() {
        if (busy) return;
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg("재부팅", () -> {
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
            new InstallEngine(hu, null, this::log).reboot();
        });
    }

    // ------------------------------------------------------------------ 연결/백그라운드

    /** 입력칸이 비어 있으면 자동 탐색해 IP를 찾아 칸에 채우고 돌려준다. 입력돼 있으면 그대로. */
    private String resolveIp(String typed, int mode, int port, String pw) throws Exception {
        return resolveIp(typed, mode, port, pw, false);
    }

    /** nbt=true: 구형 NBT 도 찾는다(uname -s 가 QNX 면 헤드유닛으로 봄). */
    private String resolveIp(String typed, int mode, int port, String pw, boolean nbt) throws Exception {
        return resolveIp(typed, mode, port, pw, nbt ? KIND_NBT : KIND_EVO);
    }

    private String resolveIp(String typed, int mode, int port, String pw, int kind) throws Exception {
        if (!typed.isEmpty()) {
            // 저장된 IP 가 이번엔 응답 없으면(OBD 어댑터가 IP 를 새로 배정 등) 자동 탐색으로 넘어간다.
            Network net = NetTools.find(this, mode);
            try { NetTools.open(net, typed, port, 3000).close(); return typed; }   // 열리기만 확인하고 바로 닫음
            catch (java.io.IOException e) { log("· " + typed + " 응답 없음(" + e.getMessage() + ") → 자동 탐색으로 다시 찾습니다."); }
        }
        // 끊긴 뒤 다시 붙을 때: 지난 번 성공한 헤드유닛 IP 를 먼저 다시 시도(최대 ~20초). 헤드유닛이 재시작 중이면 SSH 가 잠깐
        // 안 열리고 전체 스캔이 그 순간을 놓친다 — 보통 같은 IP 로 돌아온다(PC 프로그램과 같은 규칙).
        final String last = lastHuIp;
        if (typed.isEmpty() && last != null) {
            log("· 지난 번 헤드유닛(" + last + ") 다시 시도… (최대 ~20초)");
            Network lnet = NetTools.find(this, mode);
            for (int i = 0; i < 5; i++) {
                boolean open;
                try { NetTools.open(lnet, last, port, 2500).close(); open = true; } catch (java.io.IOException e) { open = false; }
                if (open && verifyHu(lnet, last, port, pw, kind)) {
                    runOnUiThread(() -> ipField.setText(last));
                    log("· 헤드유닛 찾음: " + last + " (지난 IP)");
                    return last;
                }
                try { Thread.sleep(2500); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
            }
            log("·   지난 IP 로 응답 없음 → 전체 탐색으로 넘어갑니다.");
        }
        log("· 헤드유닛 IP 자동 탐색…");
        String ip = autoFindIp(mode, port, pw, kind);
        final String f = ip;
        runOnUiThread(() -> ipField.setText(f));
        log("· 헤드유닛 찾음: " + ip);
        return ip;
    }

    /** 유선: 고정 IP 우선. 둘 다: SSH 열린 기기 중 '진짜 헤드유닛'(uname=hu-*)만 고른다(패처와 동일). */
    private String autoFindIp(int mode, int port, String pw, int kind) throws Exception {
        android.net.Network net = NetTools.find(this, mode);
        if (kind == KIND_ENTRY && verifyHu(net, ENTRY_DEFAULT_IP, port, pw, kind)) return ENTRY_DEFAULT_IP;
        if (mode == NetTools.MODE_ETHERNET && kind != KIND_ENTRY && verifyHu(net, NetTools.HU_LINK_LOCAL_PREFIX + "99", port, pw, kind))
            return NetTools.HU_LINK_LOCAL_PREFIX + "99";
        List<String> own = NetTools.ipv4(this, net);
        List<String> pref = NetTools.prefixes(own, kind == KIND_ENTRY ? "169.254.1." : null);
        log("· 스캔 중… (" + pref.size() + "개 대역, 몇 초~십여 초)");
        LinkedHashMap<String, NetTools.Host> res =
                NetTools.scan(net, pref, own, port, 800, (d, t) -> { if (d == t) log("· 스캔 완료 " + d + "/" + t); });
        if (res.isEmpty())
            throw new Exception("SSH(22) 열린 기기를 찾지 못했습니다. 폰이 차량 OBD 와이파이에 연결됐는지 확인하거나 IP를 직접 입력하세요.");
        // SSH 열린 각 기기에 접속해 헤드유닛(hu-*)인지 검증 — 공유기/어댑터는 건너뜀
        log("· 헤드유닛 확인 중…");
        for (String h : res.keySet()) {
            if (verifyHu(net, h, port, pw, kind)) return h;
            log("·   " + h + " 는 헤드유닛이 아님(건너뜀)");
        }
        throw new Exception("SSH 열린 기기는 찾았지만(예: 공유기 " + res.keySet().iterator().next()
                + ") 헤드유닛이 아닙니다. 헤드유닛 IP를 직접 입력하거나, 폰이 차량 OBD 네트워크에 연결됐는지 확인하세요.");
    }

    /** 해당 IP에 접속해 uname 이 hu-* 면 헤드유닛으로 판정(패처의 'HU 파일 확인'에 대응). */
    private boolean verifyHu(android.net.Network net, String ip, int port, String pw, int kind) {
        HuShell t = null;
        try {
            t = HuShell.connect(ip, port, "root", pw == null ? "" : pw, NetTools.jsch(net, 8000), 8000);
            if (kind == KIND_NBT) return t.exec("uname -s").text().startsWith("QNX");
            if (kind == KIND_ENTRY)
            {
                String r = t.exec("uname -s; test -d /opt/hmi && test -f /etc/version && echo @entry").text();
                return r.startsWith("Linux") && r.contains("@entry");
            }
            String node = t.exec("uname -n").text();
            return node.startsWith("hu");
        } catch (Exception e) {
            return false;
        } finally {
            if (t != null) t.close();
        }
    }

    /** 연결 상태 원 색상(초록=연결, 빨강=끊김). */
    private void setConn(boolean on) {
        runOnUiThread(() -> {
            if (connDot != null && connDot.getBackground() instanceof android.graphics.drawable.GradientDrawable)
                ((android.graphics.drawable.GradientDrawable) connDot.getBackground()).setColor(on ? OK : BAD);
            connOn = on;
            paintPill();
        });
        updateKeepAlive();
    }

    /** 2.5초마다 세션이 살아있는지 확인해 원 색을 갱신. */
    private void startConnPoll() {
        final android.os.Handler h = new android.os.Handler(getMainLooper());
        h.postDelayed(new Runnable() {
            @Override public void run() {
                HuShell x = hu;
                boolean a = x != null && x.alive();
                setConn(a);
                // 접속이 끊기면 IP 칸을 비운다(다음 접속은 자동 탐색 — 다른 차량에 이전 IP 가 남지 않게)
                if (wasAlive && !a && ipField != null) {
                    ipField.setText("");
                    log("· 연결 끊김 → IP 칸을 비웠습니다.");
                }
                wasAlive = a;
                h.postDelayed(this, 2500);
            }
        }, 1000);
    }


    private void connect(String ip, int port, int mode, String pass) throws Exception {
        closeSession();
        Network net = NetTools.find(this, mode);
        if (net == null && mode != NetTools.MODE_DEFAULT)
            log("· 선택한 네트워크를 찾지 못해 기본 경로로 시도합니다.");
        log("· 접속: " + ip + ":" + port + (mode == NetTools.MODE_ETHERNET ? " (유선)" : " (무선)"));
        hu = HuShell.connect(ip, port, "root", pass == null ? "" : pass, NetTools.jsch(net, 15000), 20000);
        log("· SSH 연결됨.");
        lastHuIp = ip;   // 끊겼다 다시 붙을 때 먼저 재시도(이번 실행 동안만)
        setConn(true);
        final String shown = ip;
        runOnUiThread(() -> ipField.setText(shown));  // 접속 중에는 지금 차량의 IP 를 보여 준다
        savePrefs(mode, pass);
    }

    /** IP 는 저장하지 않는다(차량마다 달라서, 앱을 열면 항상 빈칸 = 자동 탐색). */
    private void savePrefs(int mode, String pass) {
        getSharedPreferences("minihud", MODE_PRIVATE).edit()
                .remove("ip")
                .putString(curTab == TAB_ENTRY ? "pass_entry" : "pass", pass == null ? "" : pass)
                .putInt("mode", mode).apply();
    }

    private void loadPrefs() {
        android.content.SharedPreferences sp = getSharedPreferences("minihud", MODE_PRIVATE);
        ipField.setText("");
        if (sp.contains("ip")) sp.edit().remove("ip").apply();  // 예전 버전이 저장한 IP 지우기
        passField.setText(sp.getString("pass", DEFAULT_PASS));   // selectTab 이 탭에 맞게 다시 채움
        int m = sp.getInt("mode", NetTools.MODE_ETHERNET);
        RadioButton rb = (RadioButton) modeGroup.getChildAt(m == NetTools.MODE_WIFI ? 1 : 0);
        if (rb != null) rb.setChecked(true);
    }

    private void closeSession() {
        HuShell h = hu;
        hu = null;
        // 12/20: 끊기는 화면(UI) 스레드에서 부르면 안드로이드가 네트워크 쓰기를 막아(NetworkOnMainThreadException) 반쯤만 닫혔다 → 따로 닫음
        if (h != null) new Thread(h::close, "minihud-close").start();
        setConn(false);
    }

    private interface Task { void run() throws Exception; }

    /** 받은 설치 파일 보관 폴더(모든 탭 공용). */
    private File cacheDir() { return new File(getFilesDir(), "cache"); }

    private void bg(final String what, final Task task) {
        if (gate != null && gate.banned()) { log("· 이 기기는 사용이 차단되었습니다."); applyGate(); return; }
        if (!"앱 업데이트".equals(what) && gate != null && gate.current() == null) {   // 승인이 끝났으면 새 작업은 막는다
            log("· 승인 시간이 끝났습니다. 다시 승인을 요청하세요.");
            applyGate();
            return;
        }
        if (busy) { lastError = "다른 작업이 진행 중입니다"; log("· 다른 작업이 끝난 뒤 다시 시도하세요."); return; }   // 12/20: 두 번 눌러 작업 두 개가 겹치던 것
        busy = true; lastError = null;
        refreshButtons();
        updateKeepAlive();   // 작업 시작(화면에서 누른 순간): 연결 유지 + 화면 켜 둠
        new Thread(() -> {
            try {
                task.run();
            } catch (Exception e) {
                lastError = e.getMessage() == null ? e.toString() : e.getMessage();
                log("✗ " + what + " 실패: " + lastError);
            } finally {
                busy = false;
                hideProgress();
                runOnUiThread(() -> {
                    if (pressedBtn != null) { pressedBtn.setText(pressedText); pressedBtn = null; pressedText = null; }
                    refreshButtons();
                });
                updateKeepAlive();
            }
        }, "minihud-" + what).start();
    }

    // ------------------------------------------------------------------ 헬퍼

    private int parsePort() {
        try { return Integer.parseInt(portField.getText().toString().trim()); } catch (Exception e) { return 22; }
    }

    private void refreshButtons() {
        runOnUiThread(() -> {
            boolean ready = ck1.isChecked() && ck2.isChecked() && !busy;
            for (Button b : new Button[]{btnInstall, btnAaInstall, btnNbtInstall, btnEntryInstall}) {
                b.setEnabled(ready);
                b.setAlpha(ready ? 1f : 0.5f);
            }
            for (Button b : new Button[]{btnConnect, btnReboot, btnUninstall, btnStatus, btnLoadReleases, btnPrefetch, btnLogOn, btnLogGetOem, btnLogGetCp,
                    btnAaLoad, btnAaDownload, btnAaReboot, btnAaUninstall, btnAaStatus, btnAaScan, btnAaClean, btnCpScan, btnCpClean, btnAllScan, btnAllClean, btnNbtLoad,
                    btnNbtPrefetch, btnNbtGwSearch, btnNbtRestart, btnNbtUninstall, btnNbtStatus, btnUpdate,
                    btnEntryLoad, btnEntryPrefetch, btnEntryCheck, btnEntryReboot, btnEntryUninstall, btnEntryStatus}) {
                b.setEnabled(!busy);
                b.setAlpha(busy ? 0.5f : 1f);
            }
        });
    }

    // ------------------------------------------------------------------ 전송 진행 표시

    private LinearLayout progBox;
    private TextView progText;
    private android.widget.ProgressBar progBar;
    private volatile long progLastMs;
    private volatile String progLabel;

    private static String mb(long b) { return String.format(java.util.Locale.US, "%.1f", b / 1048576.0); }

    /** 받기·올리기 진행. 화면 갱신은 0.2초에 한 번(끝은 바로). 끝나면 로그에 한 줄 남기고 막대를 숨긴다. */
    private void showProgress(final String label, final long done, final long total) {
        long now = android.os.SystemClock.uptimeMillis();
        boolean end = total > 0 && done >= total;
        if (!end && label.equals(progLabel) && now - progLastMs < 200) return;
        progLastMs = now; progLabel = label;
        final String t = total > 0
                ? String.format(java.util.Locale.US, "%s  %s / %s MB (%d%%)", label, mb(done), mb(total), (int) (done * 100 / total))
                : String.format(java.util.Locale.US, "%s  %s MB", label, mb(done));
        final int p = total > 0 ? (int) Math.min(1000, done * 1000 / total) : 0;
        runOnUiThread(() -> {
            if (progBox == null) return;
            progBox.setVisibility(View.VISIBLE);
            progText.setText(t);
            progBar.setIndeterminate(total <= 0);
            progBar.setProgress(p);
        });
        if (end) {
            log("· " + label + " 완료 (" + mb(total) + " MB)");
            progLabel = null;
            hideProgress();
        }
    }

    private void hideProgress() {
        runOnUiThread(() -> { if (progBox != null) progBox.setVisibility(View.GONE); });
    }

    private void log(final String s0) {
        final String s = com.evo6.minihud.core.Ota.hideUrls(s0);   // 릴리스 받는 주소 등은 로그에 안 보이게
        runOnUiThread(() -> {
            logView.append(s + "\n");
            logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    private void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) { File[] ch = f.listFiles(); if (ch != null) for (File c : ch) deleteRec(c); }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    // --- 위젯 팩토리 ---
    private LinearLayout vbox() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }

    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    /** 섹션 블록(둥근 카드). */
    private LinearLayout card() {
        LinearLayout l = vbox();
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(14));
        l.setBackground(g);
        int p = dp(12);
        l.setPadding(p, dp(10), p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        l.setLayoutParams(lp);
        return l;
    }

    private TextView title(String s) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextColor(TEXT); t.setTextSize(20f);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }
    private TextView sub(String s) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextColor(SUB); t.setTextSize(12.5f);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }
    private TextView sectionLabel(String s) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextColor(ACCENT); t.setTextSize(13.5f);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setPadding(0, 0, 0, dp(6));
        return t;
    }
    private CheckBox check(String s) {
        CheckBox c = new CheckBox(this);
        c.setText(s); c.setTextColor(TEXT); c.setTextSize(13f);
        c.setPadding(dp(6), dp(4), 0, dp(4));
        return c;
    }
    private RadioButton radio(String s) {
        RadioButton r = new RadioButton(this);
        r.setText(s); r.setTextColor(TEXT); r.setTextSize(13f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        r.setLayoutParams(lp);
        return r;
    }
    private EditText input(String hint, float weight) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setTextColor(TEXT); e.setHintTextColor(SUB); e.setTextSize(13f);
        e.setSingleLine(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.rightMargin = dp(6);
        e.setLayoutParams(lp);
        return e;
    }
    private static boolean isDark(int c) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        return (0.299 * r + 0.587 * g + 0.114 * b) < 140;   // 어두운 배경이면 true
    }

    private Button button(String s, int color, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(s); b.setAllCaps(false);
        b.setTextColor(isDark(color) ? 0xFFFFFFFF : 0xFF08121F); b.setTextSize(14f);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setMinHeight(0); b.setMinimumHeight(0);          // 기본 48dp 최소높이 제거(과도한 높이 방지)
        b.setMinWidth(0); b.setMinimumWidth(0);
        b.setPadding(dp(16), dp(11), dp(16), dp(11));       // 콤팩트한 패딩
        b.setStateListAnimator(null);                       // 그림자/엘리베이션 제거
        roundBg(b, color);                                  // 둥근 모서리 + 누르면 물결
        b.setHapticFeedbackEnabled(true);
        b.setOnClickListener(v -> {
            // 눌렸다는 걸 바로 알 수 있게: 진동 한 번, 작업이 시작되면 버튼 글자에 "⏳ … 중" (끝나면 원래대로)
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            boolean wasBusy = busy;
            onClick.onClick(v);
            if (!wasBusy && busy && pressedBtn == null) {
                pressedBtn = (Button) v;
                pressedText = ((Button) v).getText();
                ((Button) v).setText("⏳ " + pressedText + " 중…");
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    /** 뷰에 둥근 배경색을 입힌다(버튼 토글 색 바꿀 때도 사용). 누를 수 있는 뷰는 눌린 동안 물결(ripple)이 퍼진다. */
    private void roundBg(View v, int color) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(12));
        android.graphics.drawable.GradientDrawable mask = new android.graphics.drawable.GradientDrawable();
        mask.setColor(0xFFFFFFFF); mask.setCornerRadius(dp(12));
        int ripple = isDark(color) ? 0x66FFFFFF : 0x40000000;   // 어두운 버튼엔 흰 물결, 밝은 버튼엔 검은 물결
        v.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ripple), g, mask));
    }

    /** 작업을 시작시킨 버튼과 원래 글자(작업이 끝나면 되돌림). */
    private Button pressedBtn;
    private CharSequence pressedText;
}
