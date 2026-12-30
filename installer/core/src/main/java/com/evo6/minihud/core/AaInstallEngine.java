package com.evo6.minihud.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * Android Auto(NBT-AAD) 설치 엔진 — 공식 install.md / updating.md 의 손 설치 절차를 그대로 자동화한다.
 *
 *  설치:  nbt-aad → /opt/aa/nbt-aad,  플러그인 5개 → /opt/hmi/ID5/data/ro/Plugins/NbtAad/
 *         · 쓰는 중인 파일은 덮어쓰지 않고 .old 로 옮긴 뒤 새로 복사(공식 "golden rule")
 *         · 이전 버전은 /opt/aa/nbt-aad.old, /opt/aa/NbtAad.old 로 남김(Plugins 밖 — iDrive 가 두 번 읽지 않게)
 *         · 중간에 실패하면 옮겨 둔 이전 버전을 원래대로 되돌림
 *         · pf_aa 가 들어 있는 (옛) 릴리스면 방화벽 규칙 설치. 최신 nbt-aad 는 첫 실행 때 스스로 설치
 *  제거:  방화벽 규칙 복구(순정 백업 /opt/aa/pf.bak → pf.conf, 스크립트가 직접) → 플러그인·/opt/aa·/var/opt/aa 삭제
 *  상태:  설치 여부·버전·플러그인 개수·실행 여부·마지막 로그의 Build 줄
 *  재부팅: HUD 와 같은 HMI 재시작(OnOffDSICommander appreset) — 플러그인 반영에 필요
 *
 * 업로드는 HUD 엔진과 같은 방식(SSH stdin → cat, 업로드 후 바이트 재검증). 실제 작업은 헤드유닛(hu-omap)에서
 * 아래 ksh 스크립트가 한다. 이 엔진은 실차 없이는 검증할 수 없다 — 정차·시동 상태에서 사용.
 */
public final class AaInstallEngine extends HuEngine {

    /** hu-omap 업로드 폴더(작업 후 삭제). */
    public static final String STAGE = "/fs/sda1/opt/mini-aa-upload";

    private final File aaDir;      // AaPayload 가 만든 androidauto/ 폴더 (상태 조회는 null 가능)

    public AaInstallEngine(ShellExec hu, File aaDir, Log log) {
        super(hu, log, 300000);
        this.aaDir = aaDir;
    }

    /** 노드 확인 — sshd 가 hu-jacinto 면 "on -f hu-omap " 로 들어간다(HUD 엔진과 같음). */
    public void detectNode() throws IOException { detectEvoNode(false, true); }

    private HuShell.Result omap(String inner) throws IOException { return omap(inner, 300000); }

    // ------------------------------------------------------------------ 동작

    public boolean install() throws IOException {
        if (aaDir == null) throw new IOException("설치 파일(payload)이 없습니다.");
        AaPayload.validate(aaDir, null);
        detectNode();
        stage(Stage.FULL);
        try {
            return runScript("install", "설치");
        } finally {
            cleanup();
        }
    }

    public boolean uninstall() throws IOException {
        detectNode();
        stage(Stage.SCRIPT_ONLY);   // 방화벽 복구도 스크립트가 pf.bak 으로 직접 한다 — 설치 파일(payload)이 필요 없다
        try {
            return runScript("uninstall", "제거");
        } finally {
            cleanup();
        }
    }

    public String status() throws IOException {
        detectNode();
        stage(Stage.SCRIPT_ONLY);
        try {
            HuShell.Result r = omap("/bin/ksh " + STAGE + "/aa.sh status " + STAGE);
            return utf8(r).replace("AA_OK", "").trim();
        } finally {
            cleanup();
        }
    }

    /** HMI 재시작(HUD 엔진과 같은 명령). */
    public boolean reboot() throws IOException {
        return new InstallEngine(hu, null, log).reboot();
    }

    /** 최적화 우선 때 버퍼(저지연). 800x480 은 대역폭 여유가 있어 작은 큐로 반응을 최대한 빠릿하게. 잔 지터로 미세하게 끊기면 올린다. */
    private static final int OPT_QUEUE = 5;

    /**
     * nbt-aad 영상 프로파일(무선 AA): 화질 우선(1280x720, 기본) ↔ 최적화 우선(800x480 + 저지연 버퍼).
     * 최적화 우선 = NBT_VID_RES=1(800x480) + NBT_VIDEO_QUEUE=5(기본 15보다 작게) → 대역폭↓ + 반응 빠릿.
     * nbt-aad 자기 설정 파일(nbt-aad.env)만 바꾼다 — HUD(aahud)와 무관하고 payload 도 필요 없다.
     * 수동 설치(/opt/aa)·NBTApps 패키지(/var/opt/nbtapp/data/...) 양쪽 env 를 모두 손본다.
     * 먼저 그대로 쓰기 시도 → 실패(읽기 전용 파티션)일 때만 rw_for 로 잠깐 쓰기 모드로 바꾸고, 그 경우에만 ro 로 복구한다
     * (원래 쓰기 가능한 /var 파티션을 ro 로 돌려 시스템을 깨뜨리지 않게). 빈 결과로 덮어쓰지 않도록 -s 로 막는다.
     * 적용은 nbt-aad 가 다음에 뜰 때(폰 재연결/재부팅) 반영된다.
     */
    public boolean videoProfile(boolean optimize) throws IOException {
        detectNode();
        String append = optimize
            ? "    echo 'NBT_VID_RES=1' >> \"$f.vtmp\"; echo 'NBT_VIDEO_QUEUE=" + OPT_QUEUE + "' >> \"$f.vtmp\""
            : "    :";
        String inner = String.join("\n",
            "rw_for() {",
            "  out=$(df -P \"$1\" 2>/dev/null); n=0; mp=",
            "  while read a b c d e g; do n=$((n+1)); [ $n -eq 2 ] && mp=$g; done <<EOF",
            "$out",
            "EOF",
            "  case \"$mp\" in /*) echo \"$mp\" ;; *) echo '' ;; esac",
            "}",
            "nf=0",
            "for f in /opt/aa/nbt-aad.env /var/opt/nbtapp/data/com.github.sq00ky.android-auto/nbt-aad.env; do",
            "  [ -f \"$f\" ] || continue; nf=$((nf+1))",
            "  [ -r \"$f\" ] || { echo \"@fail $f 읽기실패\"; continue; }",
            "  grep -v '^NBT_VID_RES=' \"$f\" | grep -v '^NBT_VIDEO_QUEUE=' > \"$f.vtmp\" 2>/dev/null",
            append,
            "  if [ ! -s \"$f.vtmp\" ]; then rm -f \"$f.vtmp\"; echo \"@fail $f 빈결과\"; continue; fi",
            "  if mv \"$f.vtmp\" \"$f\" 2>/dev/null; then echo \"@done $f\"; else",   // 그대로 쓰기 성공이면 끝
            "    mp=$(rw_for \"$f\")",                                                 // 실패 = 읽기 전용 → 그때만 remount
            "    if [ -n \"$mp\" ] && mount -o remount rw \"$mp\" 2>/dev/null; then",
            "      if mv \"$f.vtmp\" \"$f\" 2>/dev/null; then echo \"@done $f\"; else rm -f \"$f.vtmp\"; echo \"@fail $f 쓰기실패\"; fi",
            "      sync; mount -o remount ro \"$mp\" 2>/dev/null",                      // 우리가 바꾼 ro 파티션만 복구
            "    else rm -f \"$f.vtmp\"; echo \"@fail $f 쓰기실패(쓰기모드 전환 불가)\"; fi",
            "  fi",
            "  echo \"  $f :\"",
            "  grep '^NBT_VID' \"$f\" 2>/dev/null || echo '    NBT_VID_* 없음 = 1280x720 기본 버퍼 (화질 우선)'",
            "done",
            "[ $nf = 0 ] && echo '@none'");
        HuShell.Result r = omap(inner, 60000);
        String out = utf8(r);
        for (String ln : out.split("\n")) if (!ln.isEmpty() && !ln.startsWith("@")) say("  │ " + ln);
        if (out.contains("@none"))
            throw new IOException("nbt-aad.env 를 찾지 못했습니다 — 먼저 'Android Auto 설치'로 nbt-aad 가 깔려 있어야 합니다.");
        boolean fail = out.contains("@fail");
        if (optimize)
            say("최적화 우선 적용: 800×480 (NBT_VID_RES=1) + 저지연 버퍼 " + OPT_QUEUE + "프레임 (NBT_VIDEO_QUEUE). 대역폭↓ + 반응 빠릿. 미세하게 끊기면 값을 올리세요.");
        else
            say("화질 우선 적용: 1280×720 기본값 (NBT_VID_RES·NBT_VIDEO_QUEUE 제거, 버퍼 기본 15).");
        say("※ 지금 AA 연결 중이면 폰을 다시 연결(또는 헤드유닛 재부팅)해야 적용됩니다.");
        if (fail) say("※ 일부 파일 수정 실패 — 위 로그를 확인하세요.");
        return !fail;
    }

    // ------------------------------------------------------------------ 내부

    private enum Stage { SCRIPT_ONLY, FULL }

    /** 업로드 폴더를 만들고 스크립트를 올린다. FULL 이면 payload 전부. */
    private void stage(Stage what) throws IOException {
        HuShell.Result mk = omap("rm -rf " + STAGE + "; mkdir -p " + STAGE + "/plugin " + STAGE + "/extra");
        if (!mk.ok()) throw new IOException(STAGE + " 를 만들 수 없습니다: " + utf8(mk));
        send(SCRIPT.getBytes("UTF-8"), STAGE + "/aa.sh", "aa.sh (설치 스크립트)", false);
        if (what == Stage.SCRIPT_ONLY || aaDir == null) return;
        File pf = new File(aaDir, Ota.AA_PF);
        if (what == Stage.FULL) {
            send(read(new File(aaDir, Ota.AA_DAEMON)), STAGE + "/nbt-aad", "nbt-aad", true);
            for (String f : AaPayload.PLUGIN_FILES)
                send(read(new File(new File(aaDir, "plugin"), f)), STAGE + "/plugin/" + f, f, true);
            // 추가 /opt/aa 프로그램(kombi-player 등) — payload 에 있으면 전부 올린다
            for (File ex : AaPayload.extraBins(aaDir))
                send(read(ex), STAGE + "/extra/" + ex.getName(), ex.getName(), true);
            File ver = new File(aaDir, "VERSION.txt");
            if (ver.isFile()) send(read(ver), STAGE + "/VERSION.txt", "VERSION.txt", false);
            // MINI용 커스텀(MINI_Android_auto, 2026-12-16~): 메뉴에서 뺀 계기판·HUD 설정의 플래그 이름 — 설치 때 /var/opt/aa 에서 지워 기본(꺼짐)으로
            File cf = new File(aaDir, "clear-flags.txt");
            if (cf.isFile()) send(read(cf), STAGE + "/clear-flags.txt", "clear-flags.txt", false);
        }
        if (pf.isFile()) send(read(pf), STAGE + "/pf_aa", "pf_aa", true);
        say("업로드 및 검증 완료 — 모든 파일이 원본과 일치합니다.");
    }

    private boolean runScript(String action, String label) throws IOException {
        say("헤드유닛에서 Android Auto " + label + " 실행 중…");
        HuShell.Result run = omap("/bin/ksh " + STAGE + "/aa.sh " + action + " " + STAGE);
        boolean okMark = false;
        for (String ln : utf8(run).split("\n")) {
            if (ln.trim().equals("AA_OK")) { okMark = true; continue; }
            if (!ln.isEmpty()) say("  │ " + ln);
        }
        boolean ok = run.ok() && okMark;
        if (!ok) say(label + "이(가) 끝까지 되지 않았습니다 (코드 " + run.exit + "). 위 로그를 확인하세요.");
        return ok;
    }

    private void cleanup() {
        try { omap("rm -rf " + STAGE); } catch (Exception ignored) {}
    }

    /** 업로드 후 바이트 재검증(HUD 엔진과 같은 방식). */
    private void send(byte[] data, String remotePath, String label, boolean verbose) throws IOException {
        if (verbose) say("업로드: " + label + " (" + String.format("%,d", data.length) + " 바이트)");
        sendVerified(data, remotePath, label, 300000);
    }

    private static byte[] read(File f) throws IOException { return Files.readAllBytes(f.toPath()); }

    // ------------------------------------------------------------------ 헤드유닛 스크립트 (hu-omap, ksh)

    /**
     * aa.sh <install|uninstall|status> <업로드폴더>. 끝까지 성공하면 마지막 줄에 AA_OK.
     * 경로·순서는 공식 install.md / updating.md 와 같다.
     */
    static final String SCRIPT = String.join("\n",
            "#!/bin/ksh",
            "# MINI Carplay HUD & Android Auto — NBT-AAD install/uninstall/status (follows the official install.md / updating.md)",
            "ACT=$1; S=$2",
            "AA=/opt/aa",
            "AAFS=/fs/sda0/opt/aa",
            "PL=/opt/hmi/ID5/data/ro/Plugins/NbtAad",
            "PLROOT=/opt/hmi/ID5/data/ro/Plugins",
            "DATA=/var/opt/aa",
            "NBTAPP=/var/opt/nbtapp/apps/com.github.sq00ky.android-auto",
            "FILES='libNbtAad.so NbtAad.manifest NbtAad.xml NbtAad_ALL_Texts.zip NbtAad_ALL_Images.zip'",
            "MOVED_D=0; MOVED_P=0",
            "",
            "say() { echo \"$*\"; }",
            "restore() {",
            "  if [ $MOVED_P = 1 ]; then rm -rf \"$PL\"; mv \"$AA/NbtAad.old\" \"$PL\" && say '이전 플러그인으로 되돌렸습니다.'; fi",
            "  if [ $MOVED_D = 1 ]; then rm -f \"$AA/nbt-aad\"; mv \"$AA/nbt-aad.old\" \"$AA/nbt-aad\" && say '이전 nbt-aad 로 되돌렸습니다.'; fi",
            "}",
            "die() { say \"오류: $*\"; restore; exit 1; }",
            "",
            "# 경로가 있는 파티션을 쓰기 모드로(공식 가이드: mount -o remount rw)",
            "rw_for() {",
            "  out=$(df -P \"$1\" 2>/dev/null); n=0; mp=",
            "  while read a b c d e f; do n=$((n+1)); if [ $n -eq 2 ]; then mp=$f; fi; done <<EOF",
            "$out",
            "EOF",
            "  case \"$mp\" in /*) ;; *) mp=/fs/sda0 ;; esac",
            "  if mount -o remount rw \"$mp\" 2>/dev/null; then say \"쓰기 모드: $mp\"; else say \"참고: $mp 쓰기 모드 전환 명령 실패(이미 쓰기 가능일 수 있음)\"; fi",
            "}",
            "",
            "stop_aa() {",
            "  if pidin 2>/dev/null | grep nbt-aad >/dev/null 2>&1; then",
            "    slay -f nbt-aad >/dev/null 2>&1; sleep 1",
            "    say '실행 중이던 Android Auto 를 멈췄습니다.'",
            "  fi",
            "  # 계기판 지도 보조 프로그램(kombi-player 등)도 떠 있으면 멈춘다(파일 덮어쓰기 전)",
            "  if pidin 2>/dev/null | grep kombi-player >/dev/null 2>&1; then slay -f kombi-player >/dev/null 2>&1; sleep 1; fi",
            "}",
            "",
            "do_install() {",
            "  [ -d \"$NBTAPP\" ] && die 'NBTApps 로 설치된 Android Auto 가 있습니다. NBTApps 에서 먼저 제거하세요(겹치면 iDrive 에 두 번 나옵니다).'",
            "  [ -f \"$S/nbt-aad\" ] || die '업로드된 nbt-aad 가 없습니다.'",
            "  for f in $FILES; do [ -f \"$S/plugin/$f\" ] || die \"업로드된 플러그인 파일이 없습니다: $f\"; done",
            "  stop_aa",
            "  rw_for /fs/sda0",
            "  rw_for \"$PLROOT\"",
            "  mkdir -p \"$AAFS\" || die \"$AAFS 를 만들 수 없습니다.\"",
            "  : > \"$AA/.wtest\" 2>/dev/null || die '/opt/aa 에 쓸 수 없습니다(읽기 전용).'",
            "  rm -f \"$AA/.wtest\"",
            "  # 데몬: 쓰는 중인 파일을 덮어쓰지 않고 .old 로 옮긴 뒤 복사",
            "  rm -rf \"$AA/nbt-aad.old\"",
            "  if [ -f \"$AA/nbt-aad\" ]; then mv \"$AA/nbt-aad\" \"$AA/nbt-aad.old\" || die '기존 nbt-aad 를 옮기지 못했습니다.'; MOVED_D=1; fi",
            "  cp \"$S/nbt-aad\" \"$AA/nbt-aad\" || die 'nbt-aad 복사 실패'",
            "  chmod 755 \"$AA/nbt-aad\"",
            "  diff \"$S/nbt-aad\" \"$AA/nbt-aad\" >/dev/null 2>&1 || die 'nbt-aad 복사 검증 실패'",
            "  say \"데몬 설치: $AA/nbt-aad\"",
            "  # 플러그인: 폴더째 /opt/aa 로 옮기고 새로 만든다(Plugins 안에 남기면 iDrive 가 두 번 읽음)",
            "  rm -rf \"$AA/NbtAad.old\"",
            "  if [ -d \"$PL\" ]; then mv \"$PL\" \"$AA/NbtAad.old\" || die '기존 플러그인 폴더를 옮기지 못했습니다.'; MOVED_P=1; fi",
            "  mkdir -p \"$PL\" || die \"$PL 을 만들 수 없습니다.\"",
            "  for f in $FILES; do",
            "    cp \"$S/plugin/$f\" \"$PL/$f\" || die \"$f 복사 실패\"",
            "    chmod 644 \"$PL/$f\"",
            "    diff \"$S/plugin/$f\" \"$PL/$f\" >/dev/null 2>&1 || die \"$f 복사 검증 실패\"",
            "  done",
            "  say \"플러그인 설치: $PL (5개)\"",
            "  # 추가 /opt/aa 프로그램(kombi-player 등): payload extra/ 에 있으면 전부 설치(이전 것은 .old 로). 목록은 .mini-aa-extra 에 기록",
            "  rm -f \"$AA/.mini-aa-extra.new\"",
            "  if [ -d \"$S/extra\" ]; then",
            "    for f in \"$S\"/extra/*; do",
            "      [ -f \"$f\" ] || continue; n=${f##*/}   # 헤드유닛엔 basename 이 없다(실차 2026-12-11)",
            "      rm -f \"$AA/$n.old\"; [ -f \"$AA/$n\" ] && mv \"$AA/$n\" \"$AA/$n.old\"",
            "      cp \"$f\" \"$AA/$n\" || die \"$n 복사 실패\"; chmod 755 \"$AA/$n\"",
            "      diff \"$f\" \"$AA/$n\" >/dev/null 2>&1 || die \"$n 복사 검증 실패\"",
            "      echo \"$n\" >> \"$AA/.mini-aa-extra.new\"; say \"보조 프로그램 설치: $AA/$n\"",
            "    done",
            "  fi",
            "  if [ -f \"$AA/.mini-aa-extra.new\" ]; then mv \"$AA/.mini-aa-extra.new\" \"$AA/.mini-aa-extra\"; else : > \"$AA/.mini-aa-extra\"; fi",
            "  [ -f \"$S/VERSION.txt\" ] && cp \"$S/VERSION.txt\" \"$AA/VERSION.txt\"",
            "  MOVED_D=0; MOVED_P=0",
            "  [ -f \"$AA/nbt-aad.old\" ] && say '이전 버전은 /opt/aa/nbt-aad.old, /opt/aa/NbtAad.old 로 남겨 두었습니다.'",
            "  # 방화벽 규칙: 옛 릴리스(pf_aa 포함)만 손으로. 최신 nbt-aad 는 첫 실행 때 스스로 설치",
            "  if [ -f \"$S/pf_aa\" ]; then",
            "    cp \"$S/pf_aa\" /dev/shmem/pf_aa && chmod 755 /dev/shmem/pf_aa",
            "    /dev/shmem/pf_aa --install 2>&1 | while read l; do say \"  pf_aa: $l\"; done",
            "    if /dev/shmem/pf_aa --check >/dev/null 2>&1; then say '방화벽 규칙 확인됨.'; else say '경고: pf_aa --check 실패 — Android Auto 연결이 안 되면 로그를 확인하세요.'; fi",
            "  else",
            "    say '방화벽 규칙은 Android Auto 첫 실행 때 자동으로 설치됩니다.'",
            "  fi",
            "  # MINI 전용 앱: 차량 제조사 설정이 없으면 mini 로(Wi-Fi Direct 이름 등에 쓰임). 있으면 그대로 둠",
            "  mkdir -p \"$DATA\" 2>/dev/null",
            "  if [ ! -f \"$DATA/vehicle\" ]; then echo mini > \"$DATA/vehicle\" 2>/dev/null && say '차량 제조사 설정: mini'; fi",
            "  # MINI용 커스텀: 메뉴에서 뺀 계기판·HUD 설정(clear-flags.txt 의 이름)은 꺼짐으로 — HUD 는 'AA HUD 고급설정'이 그림",
            "  if [ -f \"$S/clear-flags.txt\" ]; then",
            "    n=0",
            "    while read f; do",
            "      case \"$f\" in ''|*[!a-z0-9-]*) continue ;; esac",
            "      if [ -f \"$DATA/$f\" ]; then rm -f \"$DATA/$f\" && n=$((n+1)); fi",
            "    done < \"$S/clear-flags.txt\"",
            "    say \"계기판·HUD 설정 끔(MINI용 커스텀): 켜져 있던 것 $n개 정리\"",
            "  fi",
            "  sync 2>/dev/null",
            "  say AA_OK",
            "}",
            "",
            "# 파일에 Android Auto 규칙(5277 을 여는 pass 줄, 주석 제외)이 있는가",
            "has_aa_rule() {",
            "  while IFS= read -r l || [ -n \"$l\" ]; do",
            "    l=${l%%#*}",
            "    case \"$l\" in *pass*5277*) return 0 ;; esac",
            "  done < \"$1\"",
            "  return 1",
            "}",
            "",
            "# 방화벽 되돌리기: nbt-aad --pf-uninstall 과 같은 순서를 여기서 직접 한다.",
            "# (예전엔 grep 으로 nbt-aad 안의 글자를 찾아 그 기능이 있는지 봤는데, 실차 12/23 헤드유닛 grep 이 실행 파일에서 못 찾아 제거가 막혔다)",
            "pf_restore() {",
            "  PF=/fs/sda0/etc/pf.conf; [ -f \"$PF\" ] || PF=/etc/pf.conf",
            "  [ -f \"$PF\" ] || die '방화벽 설정 파일(pf.conf)이 없습니다 — 아무것도 지우지 않았습니다.'",
            "  if [ ! -f \"$AA/pf.bak\" ]; then",
            "    has_aa_rule \"$PF\" && say \"참고: 순정 방화벽 백업이 없어 $PF 의 Android Auto 규칙은 그대로 둡니다.\"",
            "    return 0",
            "  fi",
            "  if ! has_aa_rule \"$PF\"; then say '방화벽: Android Auto 규칙이 없어 그대로 둡니다.'; return 0; fi",
            "  [ -s \"$AA/pf.bak\" ] || die '방화벽 백업(pf.bak)이 비어 있습니다 — 아무것도 지우지 않았습니다.'",
            "  has_aa_rule \"$AA/pf.bak\" && die '방화벽 백업(pf.bak)이 순정 파일이 아닙니다 — 아무것도 지우지 않았습니다.'",
            "  if [ -x /bin/pfctl ]; then",
            "    o=$(/bin/pfctl -n -f \"$AA/pf.bak\" 2>&1) || die \"방화벽 백업 문법 검사 실패: $o — 아무것도 지우지 않았습니다.\"",
            "  fi",
            "  T=/dev/shmem/mini-aa-pf.conf",
            "  cp \"$PF\" \"$T\" && diff \"$PF\" \"$T\" >/dev/null 2>&1 || die '지금 방화벽 설정을 보관하지 못했습니다 — 아무것도 지우지 않았습니다.'",
            "  if cp \"$AA/pf.bak\" \"$PF\" && diff \"$AA/pf.bak\" \"$PF\" >/dev/null 2>&1; then",
            "    rm -f \"$T\"; say \"방화벽 규칙을 순정으로 되돌렸습니다: $PF (재부팅 후 적용)\"",
            "  else",
            "    if cp \"$T\" \"$PF\" && diff \"$T\" \"$PF\" >/dev/null 2>&1; then rm -f \"$T\"; die '방화벽 설정을 쓰지 못해 원래대로 두었습니다 — 아무것도 지우지 않았습니다.'; fi",
            "    die \"방화벽 설정 쓰기에 실패했습니다. 재부팅하지 말고 다시 시도하세요(원래 내용: $T, 순정: $AA/pf.bak).\"",
            "  fi",
            "}",
            "",
            "do_uninstall() {",
            "  # 홈 화면 타일의 순정 그림·이름 백업이 /opt/aa 안에 있다 — 타일이 남은 채 지우면 되돌릴 수 없게 된다",
            "  if [ -f \"$AA/menu-look-backup/files.txt\" ] && [ -f \"$AA/menu-look-backup/brand\" ]; then",
            "    die \"홈 화면 Android Auto 타일이 아직 있습니다. 'Android Auto HUD' 탭에서 먼저 제거한 뒤 다시 누르세요(순정 그림 백업이 /opt/aa 에 있음). 아무것도 지우지 않았습니다.\"",
            "  fi",
            "  stop_aa",
            "  rw_for /fs/sda0",
            "  rw_for \"$PLROOT\"",
            "  pf_restore   # /opt/aa/pf.bak 이 지워지기 전에",
            "  rm -rf \"$PL\" && say \"플러그인 제거: $PL\"",
            "  rm -rf \"$AAFS\" && say \"데몬·백업 제거: $AA\"",
            "  rm -rf \"$DATA\" 2>/dev/null && say \"설정 제거: $DATA\"",
            "  [ -d \"$PL\" ] && die '플러그인 폴더가 남아 있습니다.'",
            "  [ -d \"$NBTAPP\" ] && say '참고: NBTApps 로 설치된 Android Auto 는 NBTApps 에서 따로 제거하세요.'",
            "  sync 2>/dev/null",
            "  say AA_OK",
            "}",
            "",
            "do_status() {",
            "  if [ -f \"$AA/nbt-aad\" ]; then",
            "    if [ -f \"$AA/VERSION.txt\" ]; then say \"Android Auto: 설치됨 ($(cat \"$AA/VERSION.txt\"))\"; else say 'Android Auto: 설치됨'; fi",
            "  else",
            "    say 'Android Auto: 설치 안 됨'",
            "  fi",
            "  n=0; for f in $FILES; do [ -f \"$PL/$f\" ] && n=$((n+1)); done",
            "  say \"iDrive 플러그인: $n/5 개\"",
            "  [ -f \"$AA/nbt-aad.old\" ] && say '이전 버전 백업: 있음 (/opt/aa/nbt-aad.old)'",
            "  if pidin 2>/dev/null | grep nbt-aad >/dev/null 2>&1; then say '실행 중: 예'; else say '실행 중: 아니오'; fi",
            "  b=; if [ -f /dev/shmem/nbt-aad.log ]; then while IFS= read -r l; do case \"$l\" in *Build*) b=$l;; esac; done < /dev/shmem/nbt-aad.log; fi   # tail 없음",
            "  [ -n \"$b\" ] && say \"마지막 실행: $b\"",
            "  [ -f \"$DATA/vehicle\" ] && say \"차량 제조사 설정: $(cat \"$DATA/vehicle\")\"",
            "  [ -d \"$NBTAPP\" ] && say '참고: NBTApps 로도 설치돼 있습니다.'",
            "  say AA_OK",
            "}",
            "",
            "case \"$ACT\" in",
            "  install) do_install ;;",
            "  uninstall) do_uninstall ;;",
            "  status) do_status ;;",
            "  *) say \"usage: aa.sh install|uninstall|status <stage>\"; exit 2 ;;",
            "esac",
            "");
}
