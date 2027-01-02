package com.evo6.minihud.core;

import java.io.File;
import java.io.IOException;

/**
 * CarPlay HUD 클린 삭제 (2027-01-02, 사용자: "카플레이 hud도 클린삭제 추가") — NBT EVO.
 *
 *  1) 예전 HUD 흔적 지우기 + 릴리스 자신의 제거(carplay-advanced.sh uninstall) — InstallEngine.uninstall() 그대로.
 *     부팅 줄·바꿔 끼운 파일·플러그인·설정을 순정으로 되돌리는 일은 전부 그 스크립트가 한다(여기서 다시 만들지 않는다).
 *  2) 그 제거가 남기는 것 지우기(아래 스크립트): 백업 폴더(순정 사본 포함), 잠금 파일, 올린 폴더, 임시 기록.
 *     제거 스크립트가 "이미 제거됨"으로 보는 조건(플러그인·설정·부팅 줄·링크·HUD 서비스 등록이 모두 없음)일 때만 지운다 —
 *     하나라도 남아 있으면 백업이 되돌리는 데 쓰이므로 아무것도 지우지 않고 남음으로 알린다.
 *  3) 다시 점검.
 *
 * Android Auto / AA Wide View 는 건드리지 않는다(AaCleanEngine). scan 은 읽기만. tools/qa/cp-clean-test.sh 가 스크립트를
 * 임시 폴더에서 bash·dash·mksh·ksh 로 돌려 본다. 실차 없이는 끝까지 검증할 수 없다 — 정차·시동 상태에서 사용.
 */
public final class CpCleanEngine extends HuEngine {

    /** hu-omap 업로드 폴더(작업 후 삭제). */
    public static final String STAGE = "/fs/sda1/opt/mini-cp-clean";

    private final File payloadCarplayDir;   // 받아 둔 CP Wide View 설치 파일의 carplay/ (carplay-advanced.sh 가 있는 곳). scan 은 null 가능

    public CpCleanEngine(ShellExec hu, File payloadCarplayDir, Log log) {
        super(hu, log, 300000);
        this.payloadCarplayDir = payloadCarplayDir;
    }

    public void detectNode() throws IOException { detectEvoNode(false, true); }

    private HuShell.Result omap(String inner) throws IOException { return omap(inner, 300000); }

    /** 읽기만: 차에 남아 있는 CarPlay HUD. */
    public AaCleanEngine.Result scan() throws IOException { detectNode(); return go("scan", "점검"); }

    /** 제거 → 뒷정리 → 다시 점검. */
    public AaCleanEngine.Result clean() throws IOException {
        if (payloadCarplayDir == null || !new File(payloadCarplayDir, "carplay-advanced.sh").isFile())
            throw new IOException("설치 파일(payload)이 없습니다 — CarPlay HUD 제거에는 릴리스의 carplay-advanced.sh 가 필요합니다.");
        detectNode();
        if (!new InstallEngine(hu, payloadCarplayDir, log).uninstall())
            say("제거 스크립트가 끝까지 되지 않았습니다 — 남은 것을 점검합니다(걸려 있는 것이 있으면 백업은 지우지 않습니다).");
        return go("clean", "클린 삭제 뒷정리");
    }

    private AaCleanEngine.Result go(String action, String label) throws IOException {
        HuShell.Result mk = omap("rm -rf " + STAGE + "; mkdir -p " + STAGE);
        if (!mk.ok()) throw new IOException(STAGE + " 를 만들 수 없습니다: " + utf8(mk));
        try {
            sendVerified(SCRIPT.getBytes("UTF-8"), STAGE + "/cpclean.sh", "cpclean.sh", 300000);
            say("헤드유닛에서 CarPlay HUD " + label + " 실행 중…");
            HuShell.Result run = omap("/bin/ksh " + STAGE + "/cpclean.sh " + action);
            int left = -1;
            StringBuilder sb = new StringBuilder();
            for (String ln : utf8(run).split("\n")) {
                String t = ln.trim();
                if (t.equals("CP_CLEAN_OK")) { left = 0; continue; }
                if (t.startsWith("CP_CLEAN_LEFT ")) {
                    try { left = Integer.parseInt(t.substring(14).trim()); } catch (NumberFormatException e) { left = -1; }
                    continue;
                }
                if (!ln.isEmpty()) { say("  │ " + ln); sb.append(ln).append('\n'); }
            }
            if (left < 0) say(label + "이(가) 끝까지 되지 않았습니다 (코드 " + run.exit + "). 위 로그를 확인하세요.");
            return new AaCleanEngine.Result(left, sb.toString());
        } finally {
            try { omap("rm -rf " + STAGE); } catch (Exception ignored) {}
        }
    }

    // ------------------------------------------------------------------ 헤드유닛 스크립트 (hu-omap, ksh)

    /** cpclean.sh <scan|clean>. 마지막 줄: CP_CLEAN_OK 또는 CP_CLEAN_LEFT <개수>. */
    static final String SCRIPT = String.join("\n",
            "#!/bin/ksh",
            "# MINI Custom Installer - CarPlay HUD clean removal, the part after the plugin's own uninstall (hu-omap, ksh).",
            "#   cpclean.sh scan       read only: what of CarPlay HUD (CP Wide View / the older HUD) is on this unit",
            "#   cpclean.sh clean      what the uninstall leaves behind goes: its backup folders (the kept factory copies too), the lock,",
            "#                         the upload folder, the temporary records. Only when the unit is back to stock by the uninstall's own",
            "#                         test (no plugin, no settings, no boot line, no replaced file, not in the HUD service): with any of",
            "#                         those still there nothing is deleted - the backups are what puts them back.",
            "# The uninstall itself is carplay-advanced.sh uninstall (the release's own script), run by the app before this.",
            "# Android Auto / AA Wide View are not touched. Only ksh built-ins + rm grep (no awk, sed, tail on the head unit).",
            "# Last line: CP_CLEAN_OK (nothing left) or CP_CLEAN_LEFT <n>.",
            "ACT=$1",
            "PLUGIN=/var/opt/hmi/data/rw/Plugins/CarPlayMenu",
            "PLUGIN_DISK=/fs/sda1/opt/hmi/data/ID5/Plugins/CarPlayMenu",
            "SETTINGS=/var/opt/hmi/data/rw/carplaymenu",
            "SETTINGS_DISK=/fs/sda1/opt/hmi/data/ID5/carplaymenu",
            "START_SCREEN=/bin/start_screen.sh",
            "MARK='CarPlayMenu boot hook'",
            "MMIPOD=/opt/conn/bin/carplay/mm-ipod",
            "CONNECTIVITY=/opt/conn/bin/Connectivity",
            "CARPLAY_INI=/opt/conn/data/carplay/carplay.ini",
            "LAYOUTS='/opt/hmi/data/ro/mini/id5/widget/generated/Spec_State_Merged.pbw /opt/hmi/ID5/data/ro/mini/id5/widget/generated/Spec_State_Merged.pbw /opt/hmi/data/ro/common/widget/generated/Spec_State_Merged.pbw /opt/hmi/ID5/data/ro/common/widget/generated/Spec_State_Merged.pbw'",
            "CHS_USER=/var/opt/hmi/data/rw/clusterhud/users/carplay",
            "BACKUPS=/var/opt/carplay-advanced-backups",
            "BACKUPS_DISK=/fs/sda1/opt/carplay-advanced-backups",
            "LOCK=/var/opt/carplay-advanced.lock",
            "UPLOAD=/fs/sda1/opt/carplay-advanced-upload",
            "SHM=/dev/shmem",
            "",
            "say(){ echo \"$*\"; }",
            "here(){ [ -e \"$1\" ] || [ -L \"$1\" ]; }",
            "N=0; CORE=0",
            "found(){ N=$((N+1)); say \"  있음: $1\"; }",
            "core(){ CORE=$((CORE+1)); found \"$1\"; }",
            "scan(){",
            "  N=0; CORE=0",
            "  if here \"$PLUGIN\"; then core \"CarPlay HUD 플러그인 ($PLUGIN)\"; elif here \"$PLUGIN_DISK\"; then core \"CarPlay HUD 플러그인 ($PLUGIN_DISK)\"; fi",
            "  if here \"$SETTINGS\"; then core \"CarPlay HUD 설정 ($SETTINGS)\"; elif here \"$SETTINGS_DISK\"; then core \"CarPlay HUD 설정 ($SETTINGS_DISK)\"; fi",
            "  if [ -f \"$START_SCREEN\" ] && grep \"$MARK\" \"$START_SCREEN\" >/dev/null 2>&1; then core \"부팅 파일의 CarPlay HUD 줄 ($START_SCREEN)\"; fi",
            "  for f in \"$MMIPOD\" \"$CONNECTIVITY\" \"$CARPLAY_INI\" $LAYOUTS; do [ -L \"$f\" ] && core \"바꿔 끼운 파일(링크): $f\"; done",
            "  here \"$CHS_USER\" && core \"HUD 서비스에 등록된 CarPlay ($CHS_USER)\"",
            "  here \"$BACKUPS\" && found \"백업 폴더 ($BACKUPS)\"",
            "  here \"$BACKUPS_DISK\" && found \"백업 폴더 ($BACKUPS_DISK)\"",
            "  here \"$LOCK\" && found \"잠금 파일 ($LOCK)\"",
            "  here \"$UPLOAD\" && found \"설치 때 올린 파일 ($UPLOAD)\"",
            "  for f in \"$SHM\"/carplaymenu-* \"$SHM\"/carplay-screencam* \"$SHM\"/cppinch.log \"$SHM\"/mainscreen.h264; do",
            "    if here \"$f\"; then say \"  참고: 임시 기록이 남아 있습니다($SHM, 재부팅하면 사라짐)\"; break; fi",
            "  done",
            "  return 0",
            "}",
            "end(){ if [ $N = 0 ]; then say \"$1\"; say CP_CLEAN_OK; else say \"CP_CLEAN_LEFT $N\"; fi; }",
            "",
            "case \"$ACT\" in",
            "  scan) scan; end \"CarPlay HUD 가 없습니다.\" ;;",
            "  clean)",
            "    say \"지우기 전:\"; scan",
            "    if [ $N = 0 ]; then say \"이미 깨끗합니다 - 지울 것이 없습니다.\"; say CP_CLEAN_OK; exit 0; fi",
            "    if [ $CORE -gt 0 ]; then",
            "      say \"CarPlay HUD 가 아직 차에 걸려 있어(위 목록) 백업은 지우지 않았습니다 - 그 백업이 순정으로 되돌리는 데 쓰입니다.\"",
            "      say \"CP_CLEAN_LEFT $N\"; exit 0",
            "    fi",
            "    here \"$BACKUPS\" && rm -rf \"$BACKUPS\" && say \"백업 폴더 제거: $BACKUPS\"",
            "    here \"$BACKUPS_DISK\" && rm -rf \"$BACKUPS_DISK\" && say \"백업 폴더 제거: $BACKUPS_DISK\"",
            "    rm -rf \"$LOCK\" \"$UPLOAD\" 2>/dev/null",
            "    for f in \"$SHM\"/carplaymenu-* \"$SHM\"/carplay-screencam* \"$SHM\"/cppinch.log \"$SHM\"/mainscreen.h264; do here \"$f\" && rm -rf \"$f\"; done",
            "    sync 2>/dev/null",
            "    say \"지운 뒤:\"; scan; end \"깨끗합니다 - CarPlay HUD 가 남아 있지 않습니다.\" ;;",
            "  *) say \"usage: cpclean.sh scan|clean\"; exit 2 ;;",
            "esac",
            "");
}
