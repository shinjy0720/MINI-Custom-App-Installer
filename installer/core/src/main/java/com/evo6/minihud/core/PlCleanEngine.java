package com.evo6.minihud.core;

import java.io.IOException;

/**
 * iDrive 앱 클린 삭제 (2027-01-02, 사용자: "내 앱에서 설치한 모든것 그리고 다른 사람이 다른프로그램으로 설치한 모든것 다 클린하게") — NBT EVO.
 *
 * HMI 의 플러그인 폴더(/var/opt/hmi/data/ID5/Plugins)에 있는 앱을 전부 지운다 — 이 설치 앱의 것(MINI APPS, 예전 게이지)과 다른
 * 프로그램의 것(ID6 Apps, iDriveDeck 등). CarPlayMenu·AaHudMenu 는 CpCleanEngine·AaCleanEngine 이 제 방식으로 지우므로 여기서는 안 건드린다.
 * 그 전에, 순정 화면 파일을 바꿔 둔 테마·강조색은 바꾼 도구로 되돌린다(MINI APPS 의 mini-theme-qnx --restore, ID6 Apps 의
 * deck-accent-qnx --restore). 되돌리지 못하면 그 도구가 든 앱과 순정 사본은 남기고 남음으로 알린다(그것이 순정으로 가는 유일한 길).
 * 앱 데이터 파일(이름이 정해진 것만)도 지운다. scan 은 읽기만. tools/qa/pl-clean-test.sh 가 bash·dash·mksh·ksh 로 돌려 본다.
 */
public final class PlCleanEngine extends HuEngine {

    public static final String STAGE = "/fs/sda1/opt/mini-pl-clean";

    public PlCleanEngine(ShellExec hu, Log log) { super(hu, log, 600000); }

    public void detectNode() throws IOException { detectEvoNode(false, true); }

    public AaCleanEngine.Result scan() throws IOException { return go("scan", "점검"); }

    public AaCleanEngine.Result clean() throws IOException { return go("clean", "클린 삭제"); }

    private AaCleanEngine.Result go(String action, String label) throws IOException {
        detectNode();
        HuShell.Result mk = omap("rm -rf " + STAGE + "; mkdir -p " + STAGE, 300000);
        if (!mk.ok()) throw new IOException(STAGE + " 를 만들 수 없습니다: " + utf8(mk));
        try {
            sendVerified(SCRIPT.getBytes("UTF-8"), STAGE + "/plclean.sh", "plclean.sh", 300000);
            say("헤드유닛에서 iDrive 앱 " + label + " 실행 중…");
            HuShell.Result run = omap("/bin/ksh " + STAGE + "/plclean.sh " + action, 600000);
            int left = -1;
            StringBuilder sb = new StringBuilder();
            for (String ln : utf8(run).split("\n")) {
                String t = ln.trim();
                if (t.equals("PL_CLEAN_OK")) { left = 0; continue; }
                if (t.startsWith("PL_CLEAN_LEFT ")) {
                    try { left = Integer.parseInt(t.substring(14).trim()); } catch (NumberFormatException e) { left = -1; }
                    continue;
                }
                if (!ln.isEmpty()) { say("  │ " + ln); sb.append(ln).append('\n'); }
            }
            if (left < 0) say(label + "이(가) 끝까지 되지 않았습니다 (코드 " + run.exit + "). 위 로그를 확인하세요.");
            return new AaCleanEngine.Result(left, sb.toString());
        } finally {
            try { omap("rm -rf " + STAGE, 300000); } catch (Exception ignored) {}
        }
    }

    /** plclean.sh <scan|clean>. 마지막 줄: PL_CLEAN_OK 또는 PL_CLEAN_LEFT <개수>. */
    static final String SCRIPT = String.join("\n",
            "#!/bin/ksh",
            "# MINI Custom Installer - iDrive apps clean removal on the NBT EVO head unit (hu-omap, ksh).",
            "#   plclean.sh scan      read only: the apps in the HMI's plugin folder, the themes applied, their data",
            "#   plclean.sh clean     1) a theme or accent colour that replaced factory screen files is put back by the tool that",
            "#                           applied it (MINI APPS' mini-theme-qnx --restore, ID6 Apps / iDriveDeck's deck-accent-qnx --restore);",
            "#                        2) every app folder in the plugin folder goes - this installer's (MINI APPS, the older gauges) and",
            "#                           anyone else's (ID6 Apps, iDriveDeck and the like) - but CarPlayMenu and AaHudMenu, which the",
            "#                           CarPlay HUD / Android Auto clean removals take out their own way;",
            "#                        3) those apps' data files go; 4) the same scan again.",
            "# When factory files could not be put back (no tool, or it says no), that tool's app and its saved factory copies stay",
            "# and are reported: they are the only way back. Only ksh built-ins + rm grep pidin (no awk, sed, tail on the head unit).",
            "# Last line: PL_CLEAN_OK (nothing left) or PL_CLEAN_LEFT <n>.",
            "ACT=$1",
            "ID5=/var/opt/hmi/data/ID5",
            "P=$ID5/Plugins",
            "OURS_MARK=.installed-by-mini-installer",
            "SKIP='CarPlayMenu AaHudMenu'",
            "# saved factory copies, and the tool that puts them back:  <folder under ID5>:<tool's file name>",
            "SAVES='MINITheme:mini-theme-qnx DeckAppearance-accent:deck-accent-qnx'",
            "DATA='MINIDeck.* MINIApps.* MINIAmbient.* LaunchDeck.* BoostDeck.* ShiftDeck.* WarmDeck.* DPFDeck.* ID6LibraryLab.* ID6FullShiftDeck.* ID6DctTemperature.* sportdeck-prefs.bin DeckAppearance-snow.on gateway-ip.txt PluginBackups'",
            "SHM=/dev/shmem",
            "HOLD=\"\"       # app folders that must stay (their tool is the way back to the factory files)",
            "",
            "say(){ echo \"$*\"; }",
            "here(){ [ -e \"$1\" ] || [ -L \"$1\" ]; }",
            "skipped(){ for x in $SKIP; do [ \"$x\" = \"$1\" ] && return 0; done; return 1; }",
            "held(){ for x in $HOLD; do [ \"$x\" = \"$1\" ] && return 0; done; return 1; }",
            "tool_of(){   # tool_of <file name>: the first app folder that has it, as TOOL (empty when none)",
            "  TOOL=",
            "  for t in \"$P\"/*/\"$1\"; do if [ -z \"$TOOL\" ] && [ -f \"$t\" ]; then TOOL=$t; fi; done",
            "  return 0",
            "}",
            "N=0",
            "found(){ N=$((N+1)); say \"  있음: $1\"; }",
            "scan(){",
            "  N=0",
            "  for d in \"$P\"/*; do",
            "    here \"$d\" || continue",
            "    n=${d##*/}; skipped \"$n\" && continue",
            "    if [ -f \"$d/$OURS_MARK\" ]; then found \"iDrive 앱 (이 설치 앱): $n\"; else found \"iDrive 앱 (다른 프로그램): $n\"; fi",
            "  done",
            "  for s in $SAVES; do",
            "    here \"$ID5/${s%%:*}\" && found \"테마·색이 바꾼 순정 화면 파일의 사본 ($ID5/${s%%:*})\"",
            "  done",
            "  for g in $DATA; do for f in \"$ID5\"/$g; do here \"$f\" && found \"앱 데이터 ($f)\"; done; done",
            "  return 0",
            "}",
            "end(){ if [ $N = 0 ]; then say \"$1\"; say PL_CLEAN_OK; else say \"PL_CLEAN_LEFT $N\"; fi; }",
            "",
            "do_clean(){",
            "  say \"지우기 전:\"; scan",
            "  if [ $N = 0 ]; then say \"이미 깨끗합니다 - 지울 것이 없습니다.\"; say PL_CLEAN_OK; return 0; fi",
            "  # 1) factory screen files back, by the tool that replaced them",
            "  for s in $SAVES; do",
            "    dir=$ID5/${s%%:*}; name=${s##*:}",
            "    tool_of \"$name\"",
            "    if [ -n \"$TOOL\" ]; then",
            "      chmod 755 \"$TOOL\" 2>/dev/null",
            "      say \"순정 화면으로 되돌립니다: $TOOL --restore\"",
            "      O=$SHM/mini-pl-clean.out",
            "      \"$TOOL\" --restore > \"$O\" 2>&1; rc=$?",
            "      while IFS= read -r l; do say \"  $l\"; done < \"$O\"; rm -f \"$O\"",
            "      if [ $rc = 0 ] || [ $rc = 17 ]; then",
            "        here \"$dir\" && rm -rf \"$dir\" && say \"순정 사본 제거: $dir\"",
            "      else",
            "        say \"경고: 순정 화면으로 되돌리지 못했습니다(코드 $rc) - 그 도구가 든 앱과 순정 사본($dir)은 남깁니다.\"",
            "        t=${TOOL%/*}; HOLD=\"$HOLD ${t##*/}\"",
            "      fi",
            "    elif here \"$dir\"; then",
            "      say \"경고: 순정 사본($dir)은 있는데 되돌릴 도구($name)가 차에 없습니다 - 사본은 지우지 않고 남깁니다. 그 앱을 다시 설치한 뒤 되돌리세요.\"",
            "    fi",
            "  done",
            "  # 2) the app folders",
            "  pidin 2>/dev/null | grep 'ID5/Plugins/' | grep -v grep | while read p r; do kill \"$p\" 2>/dev/null; done",
            "  for d in \"$P\"/*; do",
            "    here \"$d\" || continue",
            "    n=${d##*/}; skipped \"$n\" && continue",
            "    if held \"$n\"; then say \"남김: $n (순정으로 되돌리는 도구)\"; continue; fi",
            "    if rm -rf \"$d\" 2>/dev/null && ! here \"$d\"; then say \"iDrive 앱 제거: $n\"; else say \"경고: 지우지 못했습니다: $d (재부팅 뒤 다시 눌러 보세요)\"; fi",
            "  done",
            "  # 3) their data",
            "  for g in $DATA; do for f in \"$ID5\"/$g; do here \"$f\" && rm -rf \"$f\"; done; done",
            "  for f in \"$SHM\"/miniapps-* \"$SHM\"/mini-apps-* \"$SHM\"/mini-ambient-*; do here \"$f\" && rm -rf \"$f\"; done",
            "  sync 2>/dev/null",
            "  say \"지운 뒤:\"; scan; end \"깨끗합니다 - iDrive 앱과 테마가 남아 있지 않습니다.\"",
            "}",
            "",
            "case \"$ACT\" in",
            "  scan) scan; end \"iDrive 앱과 테마가 없습니다.\" ;;",
            "  clean) do_clean ;;",
            "  *) say \"usage: plclean.sh scan|clean\"; exit 2 ;;",
            "esac",
            "");
}
