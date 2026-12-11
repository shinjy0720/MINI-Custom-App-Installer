package com.evo6.minihud;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Network;
import android.os.Bundle;
import android.text.method.ScrollingMovementMethod;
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
 *   - CarPlay HUD  : HUD 플러그인 릴리스(MINI용 커스텀 / bugfinderx 원본) + 설치·되돌리기·진단 로그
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
    private volatile List<Ota.Release> releases = new ArrayList<>();

    // --- 탭 ---
    private static final int TAB_HUD = 0, TAB_AA = 1, TAB_NBT = 2, TAB_ENTRY = 3, TAB_GAUGE = 4, TAB_CPHUD = 5, TAB_SAFETY = 6, TAB_AAHUD = 7, TAB_NAH = 8;
    private Button tabHud, tabAa, tabNbt, tabEntry, tabGauge, tabCphud, tabAahud;
    private LinearLayout hudPane, aaPane, nbtPane, entryPane, gaugePane, cphudPane, safetyPane, aahudPane, nahPane;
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
    private Spinner en2ReleaseSpinner;
    private RadioButton rbCpCerary, rbCpMine;
    private volatile List<Ota.Release> en2Releases = new ArrayList<>();
    private final java.util.Map<String, CheckBox> en2Toggles = new java.util.LinkedHashMap<>();

    // --- EntryNav2 Android Auto HUD(미니 커스텀 브리지) 탭 ---
    private Spinner aahudReleaseSpinner;
    private Button btnAhLoad, btnAhPrefetch, btnAhInstall, btnAhVerify, btnAhCapOn, btnAhCapPull, btnAhUninstall, btnAhReboot, btnAhStatus;
    private volatile List<Ota.Release> aahudReleases = new ArrayList<>();

    // --- NBT Evo Android Auto HUD(nbt-aahud, 별개 플러그인) 탭 ---
    private Spinner nahReleaseSpinner;
    private volatile List<Ota.Release> nahReleases = new ArrayList<>();
    private volatile java.io.File nahDir;   // 받아 둔 nbtaahud/ 폴더(설치·제거·상태에 필요)

    // --- iDrive 게이지 탭 (ID6 Apps · NBT Evo) ---
    private Spinner gaugeReleaseSpinner;
    private RadioGroup gaugeSourceGroup;
    private RadioButton rbGaugeUpstream, rbGaugeKo;
    private Button btnGaugeLoad, btnGaugePrefetch, btnGaugeInstall, btnGaugeRestart, btnGaugeUninstall, btnGaugeStatus, btnGaugeDiag;
    private volatile List<Ota.Release> gaugeReleasesKo = new ArrayList<>();   // 소스별 캐시(토글 시 네트워크 없이 즉시 표시)
    private volatile List<Ota.Release> gaugeReleasesUp = new ArrayList<>();

    // --- Android Auto 탭 ---
    private RadioGroup aaSourceGroup;
    private Spinner aaReleaseSpinner;
    private Button btnAaLoad, btnAaDownload, btnAaInstall, btnAaReboot, btnAaUninstall, btnAaStatus;
    private volatile List<Ota.Release> aaReleases = new ArrayList<>();

    // --- NBT AA/CP 탭 ---
    private Spinner nbtReleaseSpinner;
    private Button btnNbtLoad, btnNbtPrefetch, btnNbtGwSearch, btnNbtInstall, btnNbtRestart, btnNbtUninstall, btnNbtStatus;
    private EditText nbtGatewayField;
    private volatile List<Ota.Release> nbtReleases = new ArrayList<>();

    private volatile HuShell hu;        // 열린 세션

    // --- 텔레그램 승인 잠금 ---
    private com.evo6.minihud.core.AccessGate gate;
    private LinearLayout body, lockCard;
    private TextView accessLabel, lockStatus;
    private EditText lockNick;
    private Button btnLockRequest;
    private volatile String pollingId;
    private volatile boolean busy;
    private volatile String lastHuIp;   // 이번 실행에서 마지막으로 성공한 헤드유닛 IP(저장 안 함 — 끊겼다 다시 붙을 때 먼저 재시도)
    private volatile String lastError;   // 직전 비동기 작업 실패 사유(성공이면 null) — 대화형 흐름 제어용

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // GitHub 다운로드: OBD Wi-Fi(인터넷 없음)에 붙어 있어도 인터넷 되는 네트워크(모바일 데이터)로
        com.evo6.minihud.core.Ota.opener = NetTools.internetOpener(getApplicationContext());
        buildUi();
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
        aahudPane = vbox();
        nahPane = vbox();
        safetyPane = vbox();
        installBox.addView(hudPane);
        installBox.addView(aaPane);
        installBox.addView(nbtPane);
        installBox.addView(entryPane);
        installBox.addView(gaugePane);
        installBox.addView(cphudPane);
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
        rbOurs.setId(View.generateViewId());
        rbUp.setId(View.generateViewId());
        sourceGroup.addView(rbOurs);
        sourceGroup.addView(rbUp);
        rbOurs.setChecked(true);
        sourceGroup.setOnCheckedChangeListener((g, id) -> setReleaseNames(new String[]{"(릴리스 불러오기를 누르세요)"}));
        c3.addView(sourceGroup);
        releaseSpinner = new Spinner(this);
        setReleaseNames(new String[]{"(릴리스 불러오기를 누르세요)"});
        c3.addView(releaseSpinner);
        btnLoadReleases = button("릴리스 불러오기", CARD2, v -> onLoadReleases());
        c3.addView(btnLoadReleases);
        btnPrefetch = button("미리 받기 (캐시)", CARD2, v -> onPrefetch());
        c3.addView(btnPrefetch);
        c3.addView(sub("인터넷 될 때 미리 받아두면, 차에서 인터넷 없이도(무선 OBD) 바로 설치됩니다."));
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
        c4.addView(btnStatus);
        hudPane.addView(c4);

        // --- 실험 칸 (실차 시험) ---
        LinearLayout cExp = card();
        cExp.addView(sectionLabel("실험 칸 (실차 시험)"));
        cExp.addView(sub("순정에서 안 쓰던 칸이라 기본은 꺼짐입니다. 하나씩 켜서 시험하세요. 길안내 중 HUD 전체가 꺼졌다 켜지면 방금 켠 것을 끄세요. 2초 안에 반영(재부팅 불필요, v1.6.34 부터)."));
        cExp.addView(button("차선 칸(9/10) 켜기", CARD2, v -> onExp("hud_lanes_strip", true)));
        cExp.addView(button("차선 칸(9/10) 끄기", CARD2, v -> onExp("hud_lanes_strip", false)));
        cExp.addView(button("거리 바(0x16) 켜기", CARD2, v -> onExp("hud_bar", true)));
        cExp.addView(button("거리 바(0x16) 끄기", CARD2, v -> onExp("hud_bar", false)));
        cExp.addView(button("차선 칸 정보 줄 켜기", CARD2, v -> onExp("hud_strip_info", true)));
        cExp.addView(button("차선 칸 정보 줄 끄기", CARD2, v -> onExp("hud_strip_info", false)));
        cExp.addView(button("위치(MOST) 기록 켜기", CARD2, v -> onExp("hud_gps_log", true)));
        cExp.addView(button("위치(MOST) 기록 끄기", CARD2, v -> onExp("hud_gps_log", false)));
        cExp.addView(button("보이는 영역 눈금 켜기", CARD2, v -> onExp("hud_calib", true)));
        cExp.addView(button("보이는 영역 눈금 끄기", CARD2, v -> onExp("hud_calib", false)));
        cExp.addView(button("차선 칸 예전 좌표(y 0)로", CARD2, v -> onExp("hud_strip_y", true)));
        cExp.addView(button("차선 칸 기본 좌표(y 73)로", CARD2, v -> onExp("hud_strip_y", false)));
        cExp.addView(button("실험 칸 상태 보기", CARD2, v -> onExp(null, false)));
        hudPane.addView(cExp);

        // --- ADAS 과속카메라/제한속도 (실험) ---
        LinearLayout cAdas = card();
        cAdas.addView(sectionLabel("ADAS 과속카메라/제한속도 (실험)"));
        cAdas.addView(sub("공공데이터 카메라 + (캡쳐 후)GPS/KAFAS 로 전방 과속카메라·제한속도를 HUD 에 그립니다. '켜기'를 누르면 좌표가 없을 때 데모(서울)로 표지가 한 번 떠 동작을 확인할 수 있습니다. 실데이터는 아래 신호 캡쳐 후 연결됩니다."));
        cAdas.addView(button("ADAS 켜기 (데모 좌표로 확인)", ACCENT, v -> onAdasEnable()));
        cAdas.addView(button("ADAS 끄기", CARD2, v -> onAdasDisable()));
        cAdas.addView(button("과속카메라 DB 업데이트", CARD2, v -> onAdasDbUpdate()));
        cAdas.addView(sub("신호 캡쳐: ①정차 중 '신호 스캔' → ②'캡쳐 시작' 누르고 주행(정차→출발→제한속도구간→구간단속 시작/끝) → ③'캡쳐 로그 받기'. 받은 파일을 채팅에 올려주세요."));
        cAdas.addView(button("ADAS 신호 스캔", CARD2, v -> onAdasScan()));
        cAdas.addView(button("ADAS 캡쳐 시작 (180초)", CARD2, v -> onAdasCapStart()));
        cAdas.addView(button("ADAS 캡쳐 로그 받기", CARD2, v -> onAdasCapFetch()));
        cAdas.addView(sub("구간단속 표시 시험(주행 없이): CarPlay 길안내를 켠 상태에서 누르세요. '표시' 는 고정값(2번 칸 '구간 80', 남은 1.2km, 평균속도)을, '재생' 은 데모 지도 위 가짜 GPS 로 진입→평균속도→남은 거리→종료(약 80초)를 보여 줍니다. 진짜 카메라 DB 는 건드리지 않습니다."));
        cAdas.addView(button("구간단속 표시 시험 (평균 76/80)", CARD2, v -> onSecShow(76)));
        cAdas.addView(button("구간단속 표시 시험 (과속 88/80)", CARD2, v -> onSecShow(88)));
        cAdas.addView(button("구간단속 표시 끄기", CARD2, v -> onSecHide()));
        cAdas.addView(button("구간단속 재생 시험 (약 80초)", CARD2, v -> onSecReplay(true)));
        cAdas.addView(button("재생 시험 중지", CARD2, v -> onSecReplay(false)));
        hudPane.addView(cAdas);

        // --- 진단 로그 (풀레이아웃 분석용) ---
        LinearLayout c6 = card();
        c6.addView(sectionLabel("진단 로그 (풀레이아웃 분석용)"));
        c6.addView(sub("HUD 구성 로그를 떠서 분석에 씁니다. 한 번에 한 가지만: [로그 켜기](기존 로그 초기화) → 그 내비로만 안내 시작 → 턴 몇 번 지난 뒤 해당 버튼으로 가져오기(시동 끄기 전). 받은 파일을 채팅에 올려주세요."));
        btnLogOn = button("디버그 로그 켜기(초기화)", CARD2, v -> onLogOn());
        btnLogGetOem = button("순정 HUD 로그 가져오기", CARD2, v -> onLogGet("순정 내비", "oem"));
        btnLogGetCp = button("카플레이 HUD 로그 가져오기", CARD2, v -> onLogGet("카플레이", "carplay"));
        c6.addView(btnLogOn);
        c6.addView(btnLogGetOem);
        c6.addView(btnLogGetCp);
        c6.addView(sub("HMI 프로세스 수집: 순정 내비가 HUD 에 그리는 명령을 어느 프로세스가 보내는지 찾는 정보(프로세스·DSI 연결·바이너리 위치)를 모읍니다. 읽기만 합니다. 순정 내비 길안내를 켠 상태에서 누르세요(1~3분)."));
        c6.addView(button("HMI 프로세스 수집", CARD2, v -> onHmiProbe()));
        c6.addView(sub("순정 MOST 덤프: 순정 내비가 보낼 MOST 명령을 담는 공유 메모리(APN_Shm_MostTel…)를 1초 간격 10번 복사해 zip 으로 받습니다. 읽기만 합니다. 순정 내비 길안내를 켠 상태에서 누르세요(1~2분)."));
        c6.addView(button("순정 MOST 덤프", CARD2, v -> onMostDump()));
        hudPane.addView(c6);

        // ================= Android Auto 탭 =================
        buildAaPane();

        // ================= NBT AA/CP 탭 =================
        buildNbtPane();

        // ================= EntryNav2 탭 =================
        buildEntryPane();
        // ================= EntryNav2 HUD 탭 =================
        buildCpHudPane();

        // ================= EntryNav2 Android Auto HUD 탭 =================
        buildAaHudPane();

        // ================= NBT Evo Android Auto HUD 탭 =================
        buildNahPane();

        // ================= iDrive 게이지 탭 =================
        buildGaugePane();

        // --- 진행 로그 ---
        LinearLayout c5 = card();
        c5.addView(sectionLabel("내 빌드 설정 (몇 초 안에 반영 · 재시작 불필요)"));
        en2Toggles.clear();
        for (String[] tg : com.evo6.minihud.core.En2HudInstallEngine.TOGGLES) {
            if (tg[0].equals("renderer-off")) continue;   // 렌더러 고르기에서
            CheckBox cb = check(tg[1]);
            en2Toggles.put(tg[0], cb);
            c5.addView(cb);
        }
        c5.addView(button("현재 설정 불러오기", CARD2, v -> onEn2ReadSettings()));
        c5.addView(button("설정 적용", OK, v -> onEn2ApplySettings()));
        c5.addView(button("내 빌드만 제거 (원작자 렌더러로)", WARN, v -> onEn2Uninstall()));
        c5.addView(sub("순정 내비가 HUD 를 쓰면 양보했다가 다시 그립니다. 길안내가 없을 때는 HUD 를 순정 내비에 돌려줍니다(위치·나침반 화면은 EntryNav2 에서 꺼짐)."));
        cphudPane.addView(c5);

        LinearLayout cl = card();
        cl.addView(sectionLabel("로그 수집 (문제 생겼을 때)"));
        cl.addView(button("① 디버그 로그 켜기 (내 빌드)", CARD2, v -> onCpDebugOn()));
        cl.addView(button("② 로그 수집 (파일로 저장)", OK, v -> onCpCollectLogs()));
        cl.addView(button("디버그 로그 끄기", CARD2, v -> onCpDebugOff()));
        cl.addView(sub("폰에서 길안내를 켜고 문제 장면을 재현한 뒤, 재부팅하기 전에 ② 를 누르세요. 원작자·내 빌드 공통으로 서비스 상태·drop-in·설치 파일·지금 렌더러·"
                + "원작자 렌더러 로그(메모리)·내 빌드 로그·설정·systemd 기록을 한 파일로 다운로드 폴더에 저장합니다(읽기만 함)."));
        cphudPane.addView(cl);

        LinearLayout c4 = card();
        c4.addView(sectionLabel("알아둘 것"));
        c4.addView(sub("· BMW/MINI EntryNav2(EntryEVO) 전용 — CarPlay(/usr/local/bin/CARPLAY)와 OEM 라이브러리(/usr/local/lib/libvmost*)가 있어야 하며, 연결하면 확인 후 없으면 중단합니다. NBT·NBT Evo 미지원."));
        c4.addView(sub("· 표시 내용은 숫자(거리)와 미터법 km/m, 그리고 폰에서 받은 도로명·목적지뿐이라 한글 내비를 쓰면 그대로 한글로 나옵니다. 헤드유닛에 설정 메뉴를 추가하지 않습니다."));
        c4.addView(sub("· 중규 내비(apnl6)가 있으면 과속카메라 예고 때 순정 화면에 자리를 양보합니다(읽기 전용 관찰). 없으면 이 기능만 건너뜁니다."));
        c4.addView(sub("· OEM 라이브러리(libvmost*)는 포함하지 않고 실행 시 헤드유닛 /usr/local/lib 에서 찾습니다. 크레딧: CarPlay→OEM MOST HUD core (c) 2026 cerary · PolyForm Noncommercial 1.0.0 (무료·판매 금지) · github.com/cerary/mini-entrynav2-carplay-hud."));
        cphudPane.addView(c4);
    }

    private void onCpLoadReleases() {
        if (busy) return;
        bg("EntryNav2 HUD 릴리스", () -> {
            log("· EntryNav2 HUD 릴리스 (cphud-*)");
            List<Ota.Release> rs = Ota.listReleases(Ota.Source.CPHUD, this::log);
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

    private boolean cpMine() { return rbCpMine != null && rbCpMine.isChecked(); }

    /** 설치 준비: 원작자 payload + (내 빌드를 골랐으면) 내 빌드 payload. */
    private void prepCpInstall() throws Exception {
        ensureCpHudPayload();
        if (cpMine()) ensureEn2Payload();
    }

    /** 원작자 렌더러를 깐 다음 고른 렌더러로 맞춘다. */
    private void cpAfterInstall(boolean mine, boolean persist) throws Exception {
        com.evo6.minihud.core.En2HudInstallEngine en2 = new com.evo6.minihud.core.En2HudInstallEngine(hu, this::log);
        if (mine) {
            log("· 내 빌드(HUD 고급설정)를 원작자 렌더러 자리에 넣습니다…");
            if (persist) en2.installPersistent(en2Payload); else en2.installRam(en2Payload);
            en2.useRenderer(true);
        } else if (en2.isInstalled()) {
            en2.useRenderer(false);
        }
    }

    private void onCpInstallRam() {
        final boolean mine = cpMine();
        huTask("EntryNav2 HUD RAM 설치" + (mine ? " (내 빌드)" : ""), this::prepCpInstall, KIND_ENTRY,
                h -> new com.evo6.minihud.core.CpHudInstallEngine(h, this::log), e -> { e.installRam(ensureCpHudPayload()); cpAfterInstall(mine, false); });
    }

    private void onCpApplyRenderer() {
        final boolean mine = cpMine();
        huTask("렌더러 바꾸기 → " + (mine ? "내 빌드" : "원작자"), mine ? this::ensureEn2Payload : null, KIND_ENTRY,
                h -> new com.evo6.minihud.core.En2HudInstallEngine(h, this::log), e -> {
                    if (mine && !e.isInstalled()) {
                        boolean persist = e.unitPersistent();
                        log("· 내 빌드가 아직 없어 설치합니다 (" + (persist ? "영구" : "RAM") + " — 원작자 설치 방식에 맞춤)…");
                        if (persist) e.installPersistent(en2Payload); else e.installRam(en2Payload);
                    }
                    if (mine || e.isInstalled()) e.useRenderer(mine);
                    else log("· 이미 원작자 렌더러입니다.");
                });
    }

    private void onCpDebugOn() { en2Task("HUD 디버그 로그 켜기", false, e -> e.debugOn()); }

    private void onCpDebugOff() { en2Task("HUD 디버그 로그 끄기", false, e -> e.debugOff()); }

    private void onCpCollectLogs() {
        en2Task("EntryNav2 HUD 로그 수집", false, e -> {
            log("· EntryNav2 CarPlay HUD 로그 수집 중… (읽기만 함, 몇 초~1분)");
            String s = e.collectLogs();
            String where = saveToDownloads("cp-hud-entrynav2-log-" + logStamp() + ".txt", "text/plain", s.getBytes("UTF-8"));
            log("· 로그 저장 (" + String.format("%,d", s.length()) + "자): " + where);
            log("· 이 파일을 채팅에 올려주세요.");
        });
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
        final boolean mine = cpMine();
        huTask("EntryNav2 HUD 영구 설치" + (mine ? " (내 빌드)" : ""), this::prepCpInstall, KIND_ENTRY,
                h -> new com.evo6.minihud.core.CpHudInstallEngine(h, this::log), e -> { e.installPersistent(ensureCpHudPayload()); cpAfterInstall(mine, true); });
    }

    private void onCpUninstall() {
        cpTask("EntryNav2 HUD 복구", false, e -> { new com.evo6.minihud.core.En2HudInstallEngine(hu, this::log).uninstallIfPresent(); e.uninstall(); });
    }

    private void onCpReboot() { cpTask("EntryNav2 HUD 재부팅", false, e -> e.reboot()); }

    private void onCpStatus() {
        cpTask("EntryNav2 HUD 상태", false, e -> {
            log("· EntryNav2 HUD 상태:");
            for (String ln : e.status().split("\n")) if (!ln.isEmpty()) log("  │ " + ln);
            com.evo6.minihud.core.En2HudInstallEngine en2 = new com.evo6.minihud.core.En2HudInstallEngine(hu, this::log);
            if (en2.isInstalled()) {
                log("· 내 빌드(HUD 고급설정):");
                for (String ln : en2.status().split("\n")) if (!ln.isEmpty()) log("  │ " + ln);
            } else log("  │ 내 빌드: 설치 안 됨 (렌더러: 원작자)");
        });
    }

    // ---- EntryNav2 HUD 고급설정 (mini_hud: NBT 플러그인의 hud.h 를 EntryNav2 용으로)

    private void onEn2LoadReleases() {
        if (busy) return;
        bg("HUD 고급설정 릴리스", () -> {
            log("· EntryNav2 HUD 고급설정 릴리스 (en2hud-*)");
            List<Ota.Release> rs = Ota.listReleases(Ota.Source.EN2HUD, this::log);
            this.en2Releases = rs;
            final String[] names = new String[Math.max(1, rs.size())];
            if (rs.isEmpty()) names[0] = "(릴리스 없음)";
            else for (int i = 0; i < rs.size(); i++) names[i] = rs.get(i).label() + (i == 0 ? "  (최신)" : "");
            runOnUiThread(() -> setReleaseNames(en2ReleaseSpinner, names));
        });
    }

    private volatile com.evo6.minihud.core.En2HudPayload en2Payload;

    private void ensureEn2Payload() throws Exception {
        try {
            Ota.Release r = Ota.pickOrLatest(en2Releases, en2ReleaseSpinner != null ? en2ReleaseSpinner.getSelectedItemPosition() : -1, Ota.Source.EN2HUD, this::log);
            en2Payload = com.evo6.minihud.core.En2HudPayload.ensure(r, cacheDir(), this::log);
        } catch (Exception e) {
            com.evo6.minihud.core.En2HudPayload c = com.evo6.minihud.core.En2HudPayload.latestCached(cacheDir(), this::log);
            if (c == null) throw new Exception(e.getMessage() + " — 받아 둔 버전도 없습니다. 인터넷 될 때 '미리 받기'를 먼저 누르세요.");
            log("· 고른 버전을 받지 못해 받아 둔 버전으로 진행합니다: " + c.version);
            en2Payload = c;
        }
    }

    private void onEn2Prefetch() {
        if (busy) return;
        bg("HUD 고급설정 미리받기", () -> { ensureEn2Payload(); log("· 미리 받기 완료 — 이제 인터넷 없이도 설치할 수 있습니다."); });
    }

    private interface En2Job { void run(com.evo6.minihud.core.En2HudInstallEngine e) throws Exception; }

    private void en2Task(String what, boolean needPayload, En2Job job) {
        huTask(what, needPayload ? this::ensureEn2Payload : null, KIND_ENTRY, h -> new com.evo6.minihud.core.En2HudInstallEngine(h, this::log), job::run);
    }

    private void onEn2InstallRam() { en2Task("HUD 고급설정 RAM 설치", true, e -> e.installRam(en2Payload)); }

    private void onEn2Persist() {
        if (!ck1.isChecked() || !ck2.isChecked()) { log("· 영구 설치 전 '시작 전 확인' 두 항목에 모두 체크하세요."); return; }
        en2Task("HUD 고급설정 영구 설치", true, e -> e.installPersistent(en2Payload));
    }

    private void onEn2Uninstall() { en2Task("HUD 고급설정 제거", false, e -> e.uninstall()); }

    private void onEn2Status() {
        en2Task("HUD 고급설정 상태", false, e -> {
            log("· EntryNav2 HUD 고급설정 상태:");
            for (String ln : e.status().split("\n")) if (!ln.isEmpty()) log("  │ " + ln);
        });
    }

    private void onEn2ReadSettings() {
        en2Task("HUD 고급설정 설정 불러오기", false, e -> {
            java.util.Map<String, Boolean> m = e.readToggles();
            if (m.isEmpty()) { log("· 설정 폴더가 없습니다 — 먼저 설치하세요."); return; }
            runOnUiThread(() -> { for (java.util.Map.Entry<String, Boolean> en : m.entrySet()) { CheckBox cb = en2Toggles.get(en.getKey()); if (cb != null) cb.setChecked(en.getValue()); } });
            log("· 현재 설정을 불러왔습니다.");
        });
    }

    private void onEn2ApplySettings() {
        final java.util.Map<String, Boolean> want = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, CheckBox> en : en2Toggles.entrySet()) want.put(en.getKey(), en.getValue().isChecked());
        en2Task("HUD 고급설정 설정 적용", false, e -> {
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
        c1.addView(sectionLabel("EntryNav2 Android Auto HUD (미니 커스텀)"));
        c1.addView(sub("Android Auto 길안내(구글지도·티맵 등)의 방향·거리·차선을 EntryNav2 윈드실드 HUD 에 띄웁니다. "
                + "entry-aad(Jiraiya43)가 이미 뽑아내는 길안내를 가로채, 윈드실드 렌더러(cerary hud_bridge)로 그립니다. 렌더러를 함께 설치하므로 CarPlay HUD 선설치는 필요 없습니다."));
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
        c2.addView(sub("'설치'는 렌더러(hud_bridge)를 올리고, /opt/aa/entry-aad 를 래퍼로 교체해(원본은 entry-aad.orig 보관) shim 을 LD_PRELOAD 합니다. "
                + "폰에서 Android Auto 를 다시 연결하면 적용됩니다."));
        aahudPane.addView(c2);

        LinearLayout c3 = card();
        c3.addView(sectionLabel("② 그래프 캡처 (실차 보정용)"));
        btnAhCapOn = button("캡처 켜기/끄기", CARD2, v -> onAhCaptureToggle());
        btnAhCapPull = button("캡처 가져오기", CARD2, v -> onAhCapturePull());
        btnAhUninstall = button("복구 (되돌리기)", WARN, v -> onAhUninstall());
        btnAhReboot = button("헤드유닛 재부팅", ACCENT, v -> onAhReboot());
        c3.addView(btnAhCapOn);
        c3.addView(btnAhCapPull);
        c3.addView(btnAhUninstall);
        c3.addView(btnAhReboot);
        c3.addView(sub("아직 시험 단계: HUD 에 길안내가 안 뜨면 '캡처 켜기' 후 길안내를 2~3분 돌리고 '캡처 가져오기'로 샘플을 모아 개발자에게 전달하면 0xB006 그래프 해독을 맞춥니다."));
        aahudPane.addView(c3);

        LinearLayout c4 = card();
        c4.addView(sectionLabel("알아둘 것"));
        c4.addView(sub("· BMW/MINI EntryNav2(EntryEVO) 전용. entry-aad(Android Auto)가 있어야 하며 렌더러(hud_bridge)는 이 설치가 함께 올립니다. 전제: 광학 HUD 하드웨어 · root SSH · 동작하는 Android Auto."));
        c4.addView(sub("· entry-aad 는 수정하지 않고 LD_PRELOAD 로만 붙습니다(상류 read-only). shim 은 미니 커스텀 자작 코드이며 OEM/상류 바이너리를 포함하지 않습니다."));
        c4.addView(sub("· 크레딧: 윈드실드 렌더러 (c) 2026 cerary · Android Auto 서비스 Jiraiya43/EntryNav2-Android-Auto · 모두 PolyForm Noncommercial 1.0.0 (무료·판매 금지)."));
        aahudPane.addView(c4);
    }

    private void onAhLoadReleases() {
        if (busy) return;
        bg("EntryNav2 AA HUD 릴리스", () -> {
            log("· EntryNav2 AA HUD 릴리스 (aahud-*)");
            List<Ota.Release> rs = Ota.listReleases(Ota.Source.AAHUD, this::log);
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

    private void onAhPrefetch() {
        if (busy) return;
        bg("EntryNav2 AA HUD 미리받기", () -> {
            ensureAahudPayload();
            log("· 미리 받기 완료 — 이제 인터넷 없이도 설치할 수 있습니다.");
        });
    }

    private interface AhJob { void run(com.evo6.minihud.core.AahudInstallEngine e) throws Exception; }

    private void ahTask(String what, boolean needPayloadFirst, AhJob job) {
        huTask(what, needPayloadFirst ? this::ensureAahudPayload : null, KIND_ENTRY, h -> new com.evo6.minihud.core.AahudInstallEngine(h, this::log), job::run);
    }

    private void onAhInstall() { ahTask("EntryNav2 AA HUD 설치", true, e -> e.install(ensureAahudPayload())); }

    private void onAhVerify() {
        ahTask("EntryNav2 AA HUD 검증", false, e -> {
            com.evo6.minihud.core.AahudInstallEngine.Verify v = e.verify();
            log(v.ok ? "· 검증 통과 — 길안내가 HUD 에 안 뜨면 '캡처'로 샘플을 모아 주세요."
                    : "· 검증 미통과 — 위 안내를 확인하세요.");
        });
    }

    private void onAhCaptureToggle() {
        ahTask("EntryNav2 AA HUD 캡처 토글", false, e -> {
            boolean on = e.status().contains("그래프 캡처: 켜짐");
            e.setCapture(!on);
        });
    }

    private void onAhCapturePull() {
        ahTask("EntryNav2 AA HUD 캡처 가져오기", false, e -> {
            String t = e.pullCapture();
            if (!t.isEmpty()) for (String ln : t.split("\n")) if (!ln.isEmpty()) log("  │ " + ln);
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
        cl.addView(sectionLabel("로그 수집 (문제 생겼을 때)"));
        cl.addView(button("① 디버그 로그 켜기", CARD2, v -> onNahDebugOn()));
        cl.addView(button("② 로그 수집 (파일로 저장)", OK, v -> onNahCollectLogs()));
        cl.addView(button("디버그 로그 끄기", CARD2, v -> onNahDebugOff()));
        cl.addView(sub("① 을 누르고 Android Auto 로 연결해 길안내를 켠 뒤 문제 장면(안 뜸·잘못 뜸·화면 꺼짐 등)을 재현하고, 재부팅하기 전에 ② 를 누르세요. "
                + "설치 상태·nbt-aad 실행 여부·nbt-aad.env·설정값·길안내 기록·로그 3개(aahud.log, nbt-aad-app.log, nbt-aad.log)를 한 파일로 다운로드 폴더에 저장합니다. "
                + "읽기만 하고 아무것도 바꾸지 않습니다(① 은 설정 폴더에 hud_debug 한 개만 씀). 로그는 메모리에 있어 재부팅하면 지워집니다."));
        nahPane.addView(cl);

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
            log("· Android Auto HUD 릴리스 (nbt-aahud-*)");
            List<Ota.Release> rs = Ota.listReleases(Ota.Source.NBTAAHUD, this::log);
            this.nahReleases = rs;
            final String[] names = new String[Math.max(1, rs.size())];
            if (rs.isEmpty()) names[0] = "(릴리스 없음)";
            else for (int i = 0; i < rs.size(); i++) names[i] = rs.get(i).label() + (i == 0 ? "  (최신)" : "");
            runOnUiThread(() -> setReleaseNames(nahReleaseSpinner, names));
        });
    }

    private java.io.File ensureNahPayload() throws Exception {
        Ota.Release r = Ota.pickOrLatest(nahReleases, nahReleaseSpinner != null ? nahReleaseSpinner.getSelectedItemPosition() : -1, Ota.Source.NBTAAHUD, this::log);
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
            java.io.File c = com.evo6.minihud.core.NbtAaHudPayload.latestCached(cacheDir());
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

    private void onNahInstall() { nahTask("Android Auto HUD 설치", true, e -> e.install()); }

    private void onNahUninstall() { nahTask("Android Auto HUD 제거", true, true, e -> e.uninstall()); }

    private void onNahReboot() { nahTask("Android Auto HUD 재부팅", false, e -> e.reboot()); }

    private void onNahMenuOn() { nahTask("AA HUD iDrive 메뉴 켜기", true, e -> e.menuOn()); }

    private void onNahMenuOff() { nahTask("AA HUD iDrive 메뉴 끄기", true, true, e -> e.menuOff()); }

    private void onNahDebugOn() { nahTask("AA HUD 디버그 로그 켜기", false, e -> e.debugOn()); }

    private void onNahDebugOff() { nahTask("AA HUD 디버그 로그 끄기", false, e -> e.debugOff()); }

    private void onNahCollectLogs() {
        nahTask("AA HUD 로그 수집", false, e -> {
            log("· Android Auto HUD 로그 수집 중… (읽기만 함, 몇 초~1분)");
            String s = e.collectLogs();
            String where = saveToDownloads("aa-hud-log-" + logStamp() + ".txt", "text/plain", s.getBytes("UTF-8"));
            log("· AA HUD 로그 저장 (" + String.format("%,d", s.length()) + "자): " + where);
            log("· 이 파일을 채팅에 올려주세요.");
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
        g1.addView(sub("원작자 전체(영문)와 MINI 한글 커스텀(5종) 중 하나를 고르세요. 그다음 '릴리스 불러오기'로 버전을 받아 고르세요."));
        gaugeSourceGroup = new RadioGroup(this);
        gaugeSourceGroup.setOrientation(LinearLayout.VERTICAL);
        rbGaugeKo = radio("MINI 한글 커스텀 (5종: 실시간/변속/런치/워밍업/고장코드)");
        rbGaugeUpstream = radio("원작자 전체 (영문, ID6 Apps 전부)");
        // radio() 는 가로 그룹용(너비 0 + weight) 파라미터라 세로 그룹에선 폭이 0이 됨 → 전체 폭으로 교정
        rbGaugeKo.setLayoutParams(new RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rbGaugeUpstream.setLayoutParams(new RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rbGaugeKo.setId(View.generateViewId());
        rbGaugeUpstream.setId(View.generateViewId());
        gaugeSourceGroup.addView(rbGaugeKo);
        gaugeSourceGroup.addView(rbGaugeUpstream);
        gaugeSourceGroup.check(rbGaugeKo.getId());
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
        g2.addView(sub("설치 후 'HMI 리셋'을 눌러야 iDrive 메뉴(차량 정보)에 앱이 나타납니다. 재부팅/시동 끄기가 아니라 HMI 앱만 다시 뜹니다(appreset)."));
        g2.addView(sub("· '게이지 진단'은 값이 안 뜰 때: 컬렉터를 잠깐 돌려 미니 DME 응답(값/NRC)을 로그로 저장합니다. 엔진 켠 상태에서 누르고 로그를 채팅에 올려주세요."));
        gaugePane.addView(g2);

        LinearLayout g3 = card();
        g3.addView(sectionLabel("알아둘 것"));
        g3.addView(sub("· BMW/MINI NBT Evo(QNX, hu-omap/hu-jacinto) 전용입니다. 플러그인은 /var/opt/hmi/data/ID5/Plugins 에 설치됩니다. 연결은 위쪽 공통 영역(NBT Evo · 169.254.199.99)을 씁니다."));
        g3.addView(sub("· OBD 동글 없이 헤드유닛 내부 HSFZ/UDS(service 22)로 값을 읽습니다. 표준 OBD PID(RPM·차속·수온 등)는 어느 엔진이든 맞고, 일부 BMW 전용 DID(부스트 목표 등)는 MINI(B38/B46/B48)에서 다를 수 있어 차에서 확인이 필요합니다."));
        g3.addView(sub("· 각 게이지는 화면에 떠 있을 때만 진단을 읽고, 빠져나오면 멈춥니다."));
        g3.addView(sub("· 센터 화면에 한글이 보이려면 헤드유닛에 한글 폰트가 있어야 합니다(한국 사양이면 보통 OK, 아니면 □ 로 보일 수 있음)."));
        g3.addView(sub("· 설치해도 상태에서 '로드 안 됨'이면 펌웨어 프레임워크가 맞지 않을 수 있습니다(HMI 리셋을 먼저 해 보세요)."));
        g3.addView(sub("· 크레딧: ID6 Apps (inotbarnacle/ID6_apps_prerelease), MIT. 한글 커스텀은 화면 문자열만 변경하고 바이너리는 원본과 동일합니다."));
        gaugePane.addView(g3);
    }

    /** 선택된 소스: 원작자(inotbarnacle 릴리스 직접) vs MINI 한글 커스텀(우리 gauge- 릴리스). */
    private Ota.Source gaugeSource() {
        return (rbGaugeUpstream != null && rbGaugeUpstream.isChecked()) ? Ota.Source.GAUGE_UP : Ota.Source.GAUGE_KO;
    }

    private List<Ota.Release> gaugeCache(Ota.Source src) {
        return src == Ota.Source.GAUGE_UP ? gaugeReleasesUp : gaugeReleasesKo;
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
                       : "· MINI 한글 커스텀 릴리스 (" + Ota.OWNER + "/" + Ota.REPO + ", 태그 gauge-)");
                List<Ota.Release> rs = Ota.listReleases(src, this::log);
                if (up) gaugeReleasesUp = rs; else gaugeReleasesKo = rs;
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
        log("· 패키지: MINI 한글 커스텀");
        Ota.Asset a = com.evo6.minihud.core.GaugePayload.pickByName(r, com.evo6.minihud.core.GaugePayload.ASSET_KO);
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
        gaugeTask("게이지 설치", true, e -> e.install(ensureGaugePayload(), null));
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
            log("· 이 파일을 채팅에 올려주세요 — 어떤 PID 가 값/NRC 로 오는지 보고 미니용으로 맞춥니다.");
        });
    }

    // ------------------------------------------------------------------ ADAS (과속카메라/제한속도)

    private void onExp(String name, boolean on) {
        if (!adasReady()) return;
        new Thread(() -> {
            try {
                HudLayoutEngine e = new HudLayoutEngine(hu, this::log);
                if (name != null) e.setExperimental(name, on);
                log("· " + e.experimentalStatus());
            } catch (Exception ex) { log("· 실험 칸 설정 실패: " + ex.getMessage()); }
        }).start();
    }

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

    private void onAdasEnable() {
        if (!adasReady()) return;
        log("· ADAS 켜는 중…");
        new Thread(() -> {
            try { new HudLayoutEngine(hu, this::log).enableAdasDemo(); }
            catch (Exception ex) { log("· ADAS 켜기 실패: " + ex.getMessage()); }
        }).start();
    }

    private void onSecShow(int avg) {
        if (!adasReady()) return;
        new Thread(() -> {
            try { new com.evo6.minihud.core.AdasTestEngine(hu, this::log).sectionShow(avg, 1200, 80); }
            catch (Exception ex) { log("· 구간단속 표시 시험 실패: " + ex.getMessage()); }
        }).start();
    }

    private void onSecHide() {
        if (!adasReady()) return;
        new Thread(() -> {
            try { new com.evo6.minihud.core.AdasTestEngine(hu, this::log).sectionHide(); }
            catch (Exception ex) { log("· 구간단속 표시 끄기 실패: " + ex.getMessage()); }
        }).start();
    }

    private void onSecReplay(boolean start) {
        if (!adasReady()) return;
        new Thread(() -> {
            try {
                com.evo6.minihud.core.AdasTestEngine e = new com.evo6.minihud.core.AdasTestEngine(hu, this::log);
                if (start) e.replayStart(); else e.replayStop();
            } catch (Exception ex) { log("· 구간단속 재생 시험 실패: " + ex.getMessage()); }
        }).start();
    }

    private void onAdasDisable() {
        if (!adasReady()) return;
        new Thread(() -> {
            try { new HudLayoutEngine(hu, this::log).setAdas(false); log("· ADAS 껐습니다."); }
            catch (Exception ex) { log("· ADAS 끄기 실패: " + ex.getMessage()); }
        }).start();
    }

    private void onAdasDbUpdate() {
        if (!adasReady()) return;
        log("· 과속카메라 DB: 최신본 받는 중… (인터넷 필요)");
        new Thread(() -> {
            try { com.evo6.minihud.core.AdasDb.update(hu, this::log); }
            catch (Exception ex) { log("· 과속카메라 DB 업데이트 실패: " + ex.getMessage()); }
        }).start();
    }

    private void onAdasScan() {
        if (!adasReady()) return;
        log("· ADAS 신호 후보 스캔 중…");
        new Thread(() -> {
            try {
                String s = new com.evo6.minihud.core.AdasCaptureEngine(hu, this::log).scan();
                for (String ln : s.split("\n")) log("  │ " + ln);
            } catch (Exception ex) { log("· 신호 스캔 실패: " + ex.getMessage()); }
        }).start();
    }

    private void onAdasCapStart() {
        if (!adasReady()) return;
        log("· ADAS 캡쳐 시작 — 지금부터 주행하세요(정차→출발→제한속도구간→구간단속 시작/끝).");
        new Thread(() -> {
            try { new com.evo6.minihud.core.AdasCaptureEngine(hu, this::log).startLog(180); }
            catch (Exception ex) { log("· 캡쳐 시작 실패: " + ex.getMessage()); }
        }).start();
    }

    private void onAdasCapFetch() {
        if (!adasReady()) return;
        log("· ADAS 캡쳐 로그 받는 중…");
        new Thread(() -> {
            try {
                String s = new com.evo6.minihud.core.AdasCaptureEngine(hu, this::log).fetchLog();
                String where = saveToDownloads("adas-capture-" + System.currentTimeMillis() + ".log", "text/plain", s.getBytes("UTF-8"));
                log("· 캡쳐 로그 저장: " + where);
                log("· 이 파일을 채팅에 올려주세요 — 신호를 특정해 adas-feed.sh 에 연결합니다.");
            } catch (Exception ex) { log("· 캡쳐 로그 받기 실패: " + ex.getMessage()); }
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
            List<Ota.Release> rs = Ota.listReleases(Ota.Source.NBT_JJ, this::log);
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
        a3.addView(sub("설치·업데이트 후 재부팅해야 iDrive 의 미디어/라디오 메뉴에 Android Auto 가 나타납니다. 업데이트 때 이전 버전은 헤드유닛에 백업(.old)으로 남습니다."));
        aaPane.addView(a3);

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

    private Ota.Source selectedSource() {
        return sourceGroup != null && sourceGroup.getChildAt(1) != null
                && ((RadioButton) sourceGroup.getChildAt(1)).isChecked() ? Ota.Source.UPSTREAM : Ota.Source.OURS;
    }

    private void onLoadReleases() {
        if (busy) return;
        final Ota.Source src = selectedSource();
        bg("릴리스", () -> {
            List<Ota.Release> rs = Ota.listReleases(src, this::log);
            this.releases = rs;
            final String[] names = new String[Math.max(1, rs.size())];
            if (rs.isEmpty()) names[0] = "(릴리스 없음)";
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
            List<Ota.Release> rs = Ota.listReleases(src, this::log);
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
        final Ota.Source src = aaSource();
        final String typed = ipField.getText().toString().trim();
        final int port = parsePort();
        final int mode = selectedMode();
        final String pw = passField.getText().toString();
        bg("AA 되돌리기", () -> {
            // 옛 버전 방화벽 복구에 pf_aa 가 필요할 수 있어 선택 릴리스를 받아 두되, 못 받아도(오프라인) 진행
            File aa = null;
            try { aa = ensureAaPayload(src); } catch (Exception e) { log("· (릴리스를 받지 못해 설치 파일 없이 진행: " + e.getMessage() + ")"); }
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
            if (new AaInstallEngine(hu, aa, this::log).uninstall())
                log("· Android Auto 제거 완료. '헤드유닛 재부팅'으로 iDrive 메뉴에서도 사라집니다.");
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
            File carplay = ensurePayload(pickRelease());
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
            File carplay = ensurePayload(pickRelease());
            String ip = resolveIp(typed, mode, port, pw);
            connect(ip, port, mode, pw);
            new InstallEngine(hu, carplay, this::log).uninstall();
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
            byte[] data = new InstallEngine(hu, null, this::log).fetchLog(scenario);
            String where = saveLog(data, prefix);
            log("· [" + scenario + "] 로그 저장됨: " + where);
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
        if (h != null) h.close();
        setConn(false);
    }

    private interface Task { void run() throws Exception; }

    /** 받은 설치 파일 보관 폴더(모든 탭 공용). */
    private File cacheDir() { return new File(getFilesDir(), "cache"); }

    private void bg(final String what, final Task task) {
        if (!"앱 업데이트".equals(what) && gate != null && gate.current() == null) {   // 승인이 끝났으면 새 작업은 막는다
            log("· 승인 시간이 끝났습니다. 다시 승인을 요청하세요.");
            applyGate();
            return;
        }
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
                runOnUiThread(this::refreshButtons);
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
                    btnAaLoad, btnAaDownload, btnAaReboot, btnAaUninstall, btnAaStatus, btnNbtLoad,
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

    private void log(final String s) {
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
        roundBg(b, color);                                  // 둥근 모서리
        b.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    /** 뷰에 둥근 배경색을 입힌다(버튼 토글 색 바꿀 때도 사용). */
    private void roundBg(View v, int color) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(12));
        v.setBackground(g);
    }
}
