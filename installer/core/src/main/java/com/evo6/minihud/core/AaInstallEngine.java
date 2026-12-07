package com.evo6.minihud.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * Android Auto(NBT-AAD) 설치 엔진 — 공식 install.md / updating.md 의 손 설치 절차를 그대로 자동화한다.
 *
 *  설치:  nbt-aad → /opt/aa/nbt-aad,  플러그인 5개 → /opt/hmi/ID5/data/ro/Plugins/NbtAad/
 *         · 쓰는 중인 파일은 덮어쓰지 않고 .old 로 옮긴 뒤 새로 복사(공식 "golden rule")
 *         · 이전 버전은 /opt/aa/nbt-aad.old, /opt/aa/NbtAad.old 로 남김(Plugins 밖 — iDrive 가 두 번 읽지 않게)
 *         · 중간에 실패하면 옮겨 둔 이전 버전을 원래대로 되돌림
 *         · pf_aa 가 들어 있는 (옛) 릴리스면 방화벽 규칙 설치. 최신 nbt-aad 는 첫 실행 때 스스로 설치
 *  제거:  방화벽 규칙 복구(nbt-aad --pf-uninstall 또는 pf_aa --uninstall) → 플러그인·/opt/aa·/var/opt/aa 삭제
 *  상태:  설치 여부·버전·플러그인 개수·실행 여부·마지막 로그의 Build 줄
 *  재부팅: HUD 와 같은 HMI 재시작(OnOffDSICommander appreset) — 플러그인 반영에 필요
 *
 * 업로드는 HUD 엔진과 같은 방식(SSH stdin → cat, 업로드 후 바이트 재검증). 실제 작업은 헤드유닛(hu-omap)에서
 * 아래 ksh 스크립트가 한다. 이 엔진은 실차 없이는 검증할 수 없다 — 정차·시동 상태에서 사용.
 */
public final class AaInstallEngine {

    /** hu-omap 업로드 폴더(작업 후 삭제). */
    public static final String STAGE = "/fs/sda1/opt/mini-aa-upload";

    public interface Log { void line(String s); }

    private final HuShell hu;
    private final File aaDir;      // AaPayload 가 만든 androidauto/ 폴더 (상태 조회는 null 가능)
    private final Log log;
    private String on = "";

    public AaInstallEngine(HuShell hu, File aaDir, Log log) {
        this.hu = hu;
        this.aaDir = aaDir;
        this.log = log == null ? s -> {} : log;
    }

    private void say(String s) { log.line(s); }

    /** uname -n 으로 노드 확인 — sshd 가 hu-jacinto 면 "on -f hu-omap " 로 들어간다(HUD 엔진과 같음). */
    public void detectNode() throws IOException {
        HuShell.Result r = hu.exec("uname -n");
        if (!r.ok()) throw new IOException("헤드유닛이 SSH 연결에 응답하지 않습니다.");
        String node = r.text();
        if (node.startsWith("hu-omap")) on = "";
        else if (node.startsWith("hu-jacinto")) on = "on -f hu-omap ";
        else throw new IOException("예상치 못한 노드 '" + node + "' — NBT Evo(hu-jacinto/hu-omap)가 아닙니다.");
    }

    private HuShell.Result omap(String cmd) throws IOException {
        return hu.exec(on + cmd + " 2>&1", null, null, 0, 300000);
    }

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
        // 옛 버전 방화벽 규칙 복구용으로 pf_aa 가 있으면 그것만 같이 올린다(데몬·플러그인은 불필요)
        stage(aaDir != null && new File(aaDir, Ota.AA_PF).isFile() ? Stage.PF_ONLY : Stage.SCRIPT_ONLY);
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
        return new InstallEngine(hu, null, log::line).reboot();
    }

    // ------------------------------------------------------------------ 내부

    private enum Stage { SCRIPT_ONLY, PF_ONLY, FULL }

    /** 업로드 폴더를 만들고 스크립트를 올린다. PF_ONLY 면 pf_aa 도, FULL 이면 payload 전부. */
    private void stage(Stage what) throws IOException {
        HuShell.Result mk = omap("/bin/ksh -c 'rm -rf " + STAGE + "; mkdir -p " + STAGE + "/plugin " + STAGE + "/extra'");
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
        try { omap("/bin/ksh -c 'rm -rf " + STAGE + "'"); } catch (Exception ignored) {}
    }

    /** 업로드 후 바이트 재검증(HUD 엔진과 같은 방식). */
    private void send(byte[] data, String remotePath, String label, boolean verbose) throws IOException {
        if (verbose) say("업로드: " + label + " (" + String.format("%,d", data.length) + " 바이트)");
        HuShell.Result w = hu.exec(on + "/bin/ksh -c 'cat > " + remotePath.replace("'", "'\\''") + "'", data, null, 0, 300000);
        if (!w.ok()) throw new IOException(label + " 업로드 실패: " + w.err);
        HuShell.Result rb = hu.exec(on + "/bin/cat " + HuShell.q(remotePath), null, null, data.length, 120000);
        if (!rb.ok()) throw new IOException(label + " 검증 읽기 실패: " + rb.err);
        if (!Arrays.equals(rb.out, data))
            throw new IOException(label + " 업로드 검증 실패(원본과 다름). 중단합니다.");
    }

    /** 스크립트 출력은 한글(UTF-8)이라 HuShell.text()(latin1) 대신 UTF-8 로 읽는다. */
    private static String utf8(HuShell.Result r) {
        return r.out == null ? "" : new String(r.out, java.nio.charset.StandardCharsets.UTF_8).trim();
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
            "      [ -f \"$f\" ] || continue; n=$(basename \"$f\")",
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
            "  sync 2>/dev/null",
            "  say AA_OK",
            "}",
            "",
            "do_uninstall() {",
            "  stop_aa",
            "  rw_for /fs/sda0",
            "  rw_for \"$PLROOT\"",
            "  # 방화벽 규칙 복구는 /opt/aa/pf.bak 이 지워지기 전에",
            "  if [ -f \"$AA/pf.bak\" ]; then",
            "    # 최신 nbt-aad 는 pf_aa 가 내장(--pf-uninstall). 이 문자열이 없는 옛 바이너리는 절대 인자로 실행하지 않는다(데몬이 떠버림)",
            "    if [ -f \"$AA/nbt-aad\" ] && grep -- '--pf-uninstall' \"$AA/nbt-aad\" >/dev/null 2>&1; then",
            "      o=$(\"$AA/nbt-aad\" --pf-uninstall 2>&1); rc=$?",
            "    elif [ -f \"$S/pf_aa\" ]; then",
            "      cp \"$S/pf_aa\" /dev/shmem/pf_aa && chmod 755 /dev/shmem/pf_aa",
            "      o=$(/dev/shmem/pf_aa --uninstall 2>&1); rc=$?",
            "    else",
            "      die '방화벽 규칙을 되돌릴 도구가 없습니다. pf_aa 가 들어 있는 릴리스를 골라 다시 시도하세요(아무것도 지우지 않았습니다).'",
            "    fi",
            "    echo \"$o\" | while read l; do [ -n \"$l\" ] && say \"  pf: $l\"; done",
            "    [ \"$rc\" = 0 ] || die \"방화벽 규칙 복구 실패(코드 $rc) — 아무것도 지우지 않았습니다.\"",
            "    say '방화벽 규칙을 원래대로 되돌렸습니다.'",
            "  fi",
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
            "  b=$(grep 'Build' /dev/shmem/nbt-aad.log 2>/dev/null | tail -1)",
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
