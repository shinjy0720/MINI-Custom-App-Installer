package com.evo6.minihud.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * Android Auto 클린 삭제 (2027-01-02, 사용자: "안드오토랑 hud플러그인 둘다 클린삭제 가능하게") — NBT EVO.
 *
 * 탭마다 따로 있던 제거(Android Auto HUD 탭의 제거 → 홈 타일 → Android Auto 탭의 제거)를 한 번에, 잃는 것 없는 순서로 하고,
 * 끝나면 남은 것을 다시 찾아 알려 준다. 설치 파일(payload)이 없어도 된다 — 되돌릴 것(순정 방화벽, 순정 부팅 파일, 타일이 바꾼
 * 이름·그림의 순정 사본과 그 복구 스크립트)은 모두 차 안에 있다.
 *
 *  지우는 것: Android Auto(/opt/aa, Plugins/NbtAad, /var/opt/aa, 방화벽의 5277 규칙), AA Wide View(/var/opt/aahud,
 *            Plugins/AaHudMenu, rw/aahudmenu, NBTApps 판 nbt-aad.env 의 우리 줄), 홈 타일(부팅 줄, /opt/aa-tile, /var/opt/aa-tile,
 *            이름·그림 순정으로), 설치 때 올린 폴더와 임시 기록.
 *  NBTApps 로 설치된 Android Auto(1/2 사용자: "nbt app에서 설치한것도 지워버리게"): NBTApps 자신의 제거(nbtctl remove --delete-data
 *            com.github.sq00ky.android-auto)로 맨 마지막에 지운다 — NBTApps 의 기록과 어긋나지 않게. 에이전트가 꺼져 있으면
 *            손으로 지우지 않고 남음으로 알린다. NBTApps 자체(/var/opt/nbtapp 의 에이전트·다른 앱)는 건드리지 않는다.
 *  안 건드리는 것: CarPlay HUD(Plugins/CarPlayMenu, rw/carplaymenu 의 설정).
 *  되돌리지 못한 것이 있으면 그 순정 백업만 남기고(지우면 다시는 못 되돌린다) 나머지는 지운 뒤 "남음"으로 알린다.
 *
 * scan 은 읽기만 한다. 실제 작업은 헤드유닛(hu-omap)에서 아래 ksh 스크립트가 한다 — tools/qa/aa-clean-test.sh 가 임시 폴더에서
 * bash·dash·mksh·ksh 로 돌려 본다. 실차 없이는 끝까지 검증할 수 없다 — 정차·시동 상태에서 사용.
 */
public final class AaCleanEngine extends HuEngine {

    /** hu-omap 업로드 폴더(작업 후 삭제). */
    public static final String STAGE = "/fs/sda1/opt/mini-aa-clean";

    /** 결과: 남은 것 개수(0 = 깨끗함), -1 = 스크립트가 끝까지 못 감. */
    public static final class Result {
        public final int left;
        public final String text;
        Result(int left, String text) { this.left = left; this.text = text; }
        public boolean clean() { return left == 0; }
    }

    private final File restore;   // 받아 둔 AA Wide View 설치 파일의 aatile/aa-menu-look/restore.sh (없어도 됨: 차 안의 사본을 먼저 씀)

    public AaCleanEngine(ShellExec hu, File restore, Log log) {
        super(hu, log, 300000);
        this.restore = restore;
    }

    public void detectNode() throws IOException { detectEvoNode(false, true); }

    private HuShell.Result omap(String inner) throws IOException { return omap(inner, 300000); }

    /** 읽기만: 차에 남아 있는 Android Auto·AA Wide View·홈 타일. */
    public Result scan() throws IOException { return go("scan", "점검"); }

    /** 전부 지우고 다시 점검. */
    public Result clean() throws IOException { return go("clean", "클린 삭제"); }

    private Result go(String action, String label) throws IOException {
        detectNode();
        HuShell.Result mk = omap("rm -rf " + STAGE + "; mkdir -p " + STAGE);
        if (!mk.ok()) throw new IOException(STAGE + " 를 만들 수 없습니다: " + utf8(mk));
        try {
            sendVerified(SCRIPT.getBytes("UTF-8"), STAGE + "/clean.sh", "clean.sh", 300000);
            if (restore != null && restore.isFile() && action.equals("clean"))
                sendVerified(Files.readAllBytes(restore.toPath()), STAGE + "/restore.sh", "restore.sh", 300000);
            say("헤드유닛에서 Android Auto " + label + " 실행 중…");
            HuShell.Result run = omap("/bin/ksh " + STAGE + "/clean.sh " + action + " " + STAGE);
            int left = -1;
            StringBuilder sb = new StringBuilder();
            for (String ln : utf8(run).split("\n")) {
                String t = ln.trim();
                if (t.equals("AA_CLEAN_OK")) { left = 0; continue; }
                if (t.startsWith("AA_CLEAN_LEFT ")) {
                    try { left = Integer.parseInt(t.substring(14).trim()); } catch (NumberFormatException e) { left = -1; }
                    continue;
                }
                if (!ln.isEmpty()) { say("  │ " + ln); sb.append(ln).append('\n'); }
            }
            if (left < 0) say(label + "이(가) 끝까지 되지 않았습니다 (코드 " + run.exit + "). 위 로그를 확인하세요.");
            return new Result(left, sb.toString());
        } finally {
            try { omap("rm -rf " + STAGE); } catch (Exception ignored) {}
        }
    }

    /** HMI 재시작(다른 엔진과 같은 명령). */
    public boolean reboot() throws IOException { return new InstallEngine(hu, null, log).reboot(); }

    // ------------------------------------------------------------------ 헤드유닛 스크립트 (hu-omap, ksh)

    /** clean.sh <scan|clean> <업로드폴더>. 마지막 줄: AA_CLEAN_OK 또는 AA_CLEAN_LEFT <개수>. */
    static final String SCRIPT = String.join("\n",
            "#!/bin/ksh",
            "# MINI Custom Installer - Android Auto clean removal on the NBT EVO head unit (hu-omap, ksh).",
            "#   clean.sh scan  <stage>   read only: what of Android Auto / AA Wide View / the home tile is on this unit",
            "#   clean.sh clean <stage>   all of it out, in the one order that loses nothing, then the same scan again",
            "# Takes out: Android Auto (NBT-AAD hand install: /opt/aa, Plugins/NbtAad, /var/opt/aa, its firewall rule),",
            "# AA Wide View (/var/opt/aahud, Plugins/AaHudMenu, rw/aahudmenu, its lines in nbt-aad.env) and the home tile",
            "# (boot line, program, the factory name and pictures put back). An Android Auto that NBTApps installed is taken out by",
            "# NBTApps' own controller (nbtctl remove --delete-data), last, so its records stay true; with no agent running it is",
            "# left as it is and reported. CarPlay HUD (Plugins/CarPlayMenu) is not touched.",
            "# Needs no install file: everything it puts back is already on the unit. Only ksh built-ins + df mount cp mv rm",
            "# mkdir chmod diff grep pidin slay (the head unit has no awk, sed, tail, basename, printf).",
            "# Last line: AA_CLEAN_OK (nothing left) or AA_CLEAN_LEFT <n>.",
            "ACT=$1; S=$2",
            "AA=/opt/aa",
            "AAFS=/fs/sda0/opt/aa",
            "PLROOT=/opt/hmi/ID5/data/ro/Plugins",
            "PL=$PLROOT/NbtAad",
            "DATA=/var/opt/aa",
            "HUDHOME=/var/opt/aahud",
            "RW=/var/opt/hmi/data/rw",
            "MENU=$RW/Plugins/AaHudMenu",
            "SW=$RW/aahudmenu",
            "CP_SW=$RW/carplaymenu",
            "TILE=/opt/aa-tile",
            "TILEVAR=/var/opt/aa-tile",
            "WEB=/opt/conn/bin/start_webserver.sh",
            "WEBORIG=$TILE/start_webserver.sh.original",
            "LOOK=$AA/menu-look-backup",
            "PKG_ID=com.github.sq00ky.android-auto",
            "PKG_APP=/var/opt/nbtapp/apps/$PKG_ID",
            "PKG_CONF=/var/opt/nbtapp/data/$PKG_ID",
            "NBTAGENT=/var/opt/nbtapp/agent",
            "NBTSOCK=/tmp/nbtagent.sock",
            "UP_AA=/fs/sda1/opt/mini-aa-upload",
            "UP_HUD=/fs/sda1/opt/mini-nbt-aahud-upload",
            "TILELOG=/fs/sda1/opt/mini-aa-tile-test.log",
            "SHM=/dev/shmem",
            "TAG_BEGIN='# >>> aahud (MINI Custom App Installer: removed by AA HUD uninstall)'",
            "TAG_END='# <<< aahud'",
            "DIS='#aahud-off# '",
            "KEEP=\"\"        # names inside /opt/aa that must stay (a backup we could not put back)",
            "MP_DONE=\"\"",
            "",
            "if (print -r -- x) >/dev/null 2>&1; then put(){ print -r -- \"$1\"; }; else put(){ echo \"$1\"; }; fi",
            "say(){ echo \"$*\"; }",
            "here(){ [ -e \"$1\" ] || [ -L \"$1\" ]; }",
            "running(){ pidin 2>/dev/null | grep \"$1\" | grep -v grep >/dev/null 2>&1; }",
            "",
            "# ---- what is there (read only) ----------------------------------------------------------------------------------",
            "has_aa_rule(){   # the file has a line that opens 5277 (comments apart)",
            "  [ -f \"$1\" ] || return 1",
            "  while IFS= read -r l || [ -n \"$l\" ]; do",
            "    l=${l%%#*}",
            "    case \"$l\" in *pass*5277*) return 0 ;; esac",
            "  done < \"$1\"",
            "  return 1",
            "}",
            "pf_file(){ if [ -f /fs/sda0/etc/pf.conf ]; then echo /fs/sda0/etc/pf.conf; else echo /etc/pf.conf; fi; }",
            "tile_hook(){ [ -f \"$WEB\" ] && grep 'aa-tile-launcher' \"$WEB\" >/dev/null 2>&1; }",
            "env_touched(){   # AA Wide View's block, or a line it parked, is in the file",
            "  [ -f \"$1\" ] || return 1",
            "  while IFS= read -r l || [ -n \"$l\" ]; do",
            "    [ \"$l\" = \"$TAG_BEGIN\" ] && return 0",
            "    case \"$l\" in \"$DIS\"*) return 0 ;; esac",
            "  done < \"$1\"",
            "  return 1",
            "}",
            "N=0",
            "found(){ N=$((N+1)); say \"  있음: $1\"; }",
            "scan(){",
            "  N=0",
            "  here \"$AAFS\" && found \"Android Auto 프로그램·백업 ($AA)\"",
            "  here \"$PKG_APP\" && found \"NBTApps 로 설치된 Android Auto ($PKG_APP)\"",
            "  here \"$PKG_CONF\" && found \"NBTApps 판 Android Auto 설정 ($PKG_CONF)\"",
            "  here \"$PL\" && found \"Android Auto iDrive 플러그인 ($PL)\"",
            "  here \"$DATA\" && found \"Android Auto 설정 ($DATA)\"",
            "  has_aa_rule \"$(pf_file)\" && found \"방화벽의 Android Auto 규칙 ($(pf_file))\"",
            "  here \"$HUDHOME\" && found \"AA Wide View 본체 ($HUDHOME)\"",
            "  here \"$MENU\" && found \"iDrive 메뉴 'AA HUD 고급설정' ($MENU)\"",
            "  here \"$SW\" && found \"AA Wide View 설정 ($SW)\"",
            "  env_touched \"$PKG_CONF/nbt-aad.env\" && found \"NBTApps 판 Android Auto 설정 안의 AA Wide View 줄 ($PKG_CONF/nbt-aad.env)\"",
            "  for f in \"$CP_SW/.owner-aahud\" \"$CP_SW/.renderer-by-aahud\"; do here \"$f\" && found \"예전 AA HUD 표시 파일 ($f)\"; done",
            "  tile_hook && found \"홈 타일의 부팅 줄 ($WEB)\"",
            "  here \"$TILE\" && found \"홈 타일 프로그램 ($TILE)\"",
            "  here \"$TILEVAR\" && found \"홈 타일 설정 ($TILEVAR)\"",
            "  [ -f \"$LOOK/files.txt\" ] && found \"홈 타일이 바꾼 이름·그림 (순정 백업: $LOOK)\"",
            "  for f in \"$UP_AA\" \"$UP_HUD\" \"$TILELOG\"; do here \"$f\" && found \"설치 때 올린 파일 ($f)\"; done",
            "  for p in nbt-aad kombi-player aa-tile/aa-tile; do running \"$p\" && found \"실행 중인 프로그램 ($p)\"; done",
            "  for f in \"$SHM\"/aahud-* \"$SHM\"/aahud.log \"$SHM\"/nbt-aad*; do",
            "    if here \"$f\"; then say \"  참고: 임시 기록이 남아 있습니다($SHM, 재부팅하면 사라짐)\"; break; fi",
            "  done",
            "  return 0",
            "}",
            "",
            "# ---- writing ------------------------------------------------------------------------------------------------------",
            "mount_of(){",
            "  out=$(df -P \"$1\" 2>/dev/null); n=0; mp=",
            "  while read -r a b c d e f; do n=$((n+1)); if [ $n -eq 2 ]; then mp=$f; fi; done <<DFEND",
            "$out",
            "DFEND",
            "  case \"$mp\" in /*) ;; *) mp=/fs/sda0 ;; esac",
            "  echo \"$mp\"",
            "}",
            "can_write(){ t=\"$1/.aaclean-wtest.$$\"; if ( : > \"$t\" ) 2>/dev/null; then rm -f \"$t\"; return 0; fi; return 1; }",
            "rw_for(){   # make the partition holding <dir> writable (once); 1 when it still cannot be written",
            "  d=$1; [ -d \"$d\" ] || return 0",
            "  can_write \"$d\" && return 0",
            "  for mp in $(mount_of \"$d\") /fs/sda0; do",
            "    if mount -o remount rw \"$mp\" 2>/dev/null; then say \"쓰기 모드: $mp\"; MP_DONE=\"$MP_DONE $mp\"; fi",
            "    can_write \"$d\" && return 0",
            "  done",
            "  return 1",
            "}",
            "ro_back(){ for mp in $MP_DONE; do mount -o remount ro \"$mp\" 2>/dev/null; done; MP_DONE=\"\"; return 0; }",
            "# swap <new> <target> <mode>: the target's bytes become <new>'s, checked; on any failure the old bytes go back",
            "swap(){",
            "  K=$SHM/mini-aa-clean.keep",
            "  cp \"$2\" \"$K\" && diff \"$2\" \"$K\" >/dev/null 2>&1 || { rm -f \"$K\"; return 1; }",
            "  if cp \"$1\" \"$2\" && diff \"$1\" \"$2\" >/dev/null 2>&1; then [ -n \"$3\" ] && chmod \"$3\" \"$2\"; rm -f \"$K\"; return 0; fi",
            "  if cp \"$K\" \"$2\" && diff \"$K\" \"$2\" >/dev/null 2>&1; then [ -n \"$3\" ] && chmod \"$3\" \"$2\"; rm -f \"$K\"; return 1; fi",
            "  say \"경고: $2 를 쓰다 실패했습니다. 재부팅하지 말고 다시 시도하세요(원래 내용: $K).\"",
            "  return 2",
            "}",
            "",
            "stop_all(){",
            "  for p in nbt-aad kombi-player; do",
            "    if running \"$p\"; then slay -f \"$p\" >/dev/null 2>&1; sleep 1; say \"멈춤: $p\"; fi",
            "  done",
            "  if running 'aa-tile/aa-tile'; then",
            "    pidin 2>/dev/null | grep 'aa-tile/aa-tile' | grep -v grep | while read p r; do kill \"$p\" 2>/dev/null; done",
            "    sleep 1; say \"멈춤: 홈 타일\"",
            "  fi",
            "  # the running HUD service (shared with CarPlay HUD: /bin/cat with the service preloaded) ends and starts again",
            "  # from CarPlay's own copy at the next CarPlay session - as AA Wide View's own uninstall does",
            "  pf=$SHM/clusterhud-pid; [ -f \"$pf\" ] || return 0",
            "  sp=; read -r sp < \"$pf\" || :",
            "  case \"$sp\" in ''|0*|*[!0-9]*) return 0;; esac",
            "  kill -0 \"$sp\" 2>/dev/null || return 0",
            "  if [ -r \"/proc/$sp/exefile\" ]; then se=; read -r se < \"/proc/$sp/exefile\" || :; [ \"$se\" = /bin/cat ] || return 0; fi",
            "  kill \"$sp\" 2>/dev/null; k=0",
            "  while [ $k -lt 5 ] && kill -0 \"$sp\" 2>/dev/null; do sleep 1; k=$((k+1)); done",
            "  return 0",
            "}",
            "",
            "# ---- home tile ------------------------------------------------------------------------------------------------------",
            "tile_out(){",
            "  HOOK_LEFT=0",
            "  if tile_hook; then",
            "    T=$SHM/mini-aa-clean.web; rm -f \"$T\"; from=",
            "    if [ -s \"$WEBORIG\" ] && ! grep 'aa-tile-launcher' \"$WEBORIG\" >/dev/null 2>&1; then",
            "      cp \"$WEBORIG\" \"$T\" && from=\"순정 백업\"",
            "    else   # no factory copy: the same file without the tile's two lines",
            "      : > \"$T\"",
            "      while IFS= read -r l || [ -n \"$l\" ]; do",
            "        case \"$l\" in *'nbt-aa-tile hook'*|*'aa-tile-launcher'*) continue ;; esac",
            "        put \"$l\" >> \"$T\"",
            "      done < \"$WEB\"",
            "      from=\"타일 줄만 뺌\"",
            "    fi",
            "    if [ -s \"$T\" ] && sh -n \"$T\" 2>/dev/null && swap \"$T\" \"$WEB\" 755 && ! tile_hook; then",
            "      say \"홈 타일의 부팅 줄을 뺐습니다($from): $WEB\"",
            "    else",
            "      say \"경고: 홈 타일의 부팅 줄을 빼지 못했습니다 - $WEB 는 그대로이고 순정 사본($WEBORIG)도 남깁니다.\"",
            "      HOOK_LEFT=1",
            "    fi",
            "    rm -f \"$T\"",
            "  fi",
            "  if [ -f \"$LOOK/files.txt\" ]; then",
            "    R=; [ -f \"$LOOK/restore.sh\" ] && R=$LOOK/restore.sh",
            "    [ -z \"$R\" ] && [ -f \"$S/restore.sh\" ] && R=$S/restore.sh",
            "    if [ -n \"$R\" ]; then",
            "      say \"홈 타일이 바꾼 이름·그림을 순정으로 되돌립니다…\"",
            "      sh \"$R\" 2>&1 | while IFS= read -r l; do say \"  $l\"; done",
            "    fi",
            "    if [ -f \"$LOOK/files.txt\" ]; then",
            "      say \"경고: 이름·그림을 되돌리지 못했습니다 - 순정 백업($LOOK)은 지우지 않고 남깁니다.\"",
            "      KEEP=\"$KEEP menu-look-backup\"",
            "    fi",
            "  fi",
            "  if [ $HOOK_LEFT = 1 ]; then   # the boot line still starts the launcher: the program goes, the factory copy of the boot file stays",
            "    rm -f \"$TILE/aa-tile\" \"$TILE/aa-tile-launcher.sh\" \"$TILE/libpath\"",
            "  else",
            "    here \"$TILE\" && rm -rf \"$TILE\" && say \"홈 타일 프로그램 제거: $TILE\"",
            "  fi",
            "  rm -rf \"$TILEVAR\"; rm -f \"$TILELOG\"",
            "  return 0",
            "}",
            "",
            "# ---- AA Wide View ---------------------------------------------------------------------------------------------------",
            "env_strip(){   # our block out, a parked user line back (as AA Wide View's install.sh)",
            "  f=$1; tmp=\"$f.aaclean.$$\"; skip=0; keep=0",
            "  : > \"$tmp\" || return 1",
            "  while IFS= read -r line || [ -n \"$line\" ]; do",
            "    if [ \"$skip\" = 1 ]; then [ \"$line\" = \"$TAG_END\" ] && skip=0; continue; fi",
            "    if [ \"$line\" = \"$TAG_BEGIN\" ]; then skip=1; continue; fi",
            "    case \"$line\" in \"$DIS\"*) line=${line#\"$DIS\"} ;; esac",
            "    put \"$line\" >> \"$tmp\"; keep=1",
            "  done < \"$f\"",
            "  cat \"$tmp\" > \"$f\" && rm -f \"$tmp\"",
            "  [ \"$keep\" = 1 ] || rm -f \"$f\"",
            "  return 0",
            "}",
            "hud_out(){",
            "  if env_touched \"$PKG_CONF/nbt-aad.env\"; then",
            "    rw_for \"$PKG_CONF\"; env_strip \"$PKG_CONF/nbt-aad.env\" && say \"NBTApps 판 설정에서 AA Wide View 줄을 뺐습니다.\"",
            "  fi",
            "  here \"$HUDHOME\" && rm -rf \"$HUDHOME\" && say \"AA Wide View 제거: $HUDHOME\"",
            "  here \"$MENU\" && rm -rf \"$MENU\" && say \"iDrive 메뉴 'AA HUD 고급설정' 제거: $MENU\"",
            "  here \"$SW\" && rm -rf \"$SW\" && say \"AA Wide View 설정 제거: $SW\"",
            "  rm -f \"$CP_SW/.owner-aahud\" \"$CP_SW/.renderer-by-aahud\" 2>/dev/null",
            "  for f in \"$SHM\"/aahud-* \"$SHM\"/aahud.log \"$SHM\"/nbt-aad*; do here \"$f\" && rm -rf \"$f\"; done",
            "  rm -rf \"$UP_HUD\" \"$UP_AA\" 2>/dev/null",
            "  return 0",
            "}",
            "",
            "# ---- firewall -------------------------------------------------------------------------------------------------------",
            "pf_out(){",
            "  PF=$(pf_file)",
            "  has_aa_rule \"$PF\" || return 0",
            "  T=$SHM/mini-aa-clean.pf; rm -f \"$T\"; from=",
            "  BAK=",
            "  for b in \"$AA/pf.bak\" \"$PKG_CONF/pf.bak\"; do",
            "    if [ -z \"$BAK\" ] && [ -s \"$b\" ] && ! has_aa_rule \"$b\"; then BAK=$b; fi",
            "  done",
            "  if [ -n \"$BAK\" ]; then",
            "    cp \"$BAK\" \"$T\" && from=\"순정 백업\"",
            "  else   # no usable factory copy: the same file without the Android Auto rule",
            "    : > \"$T\"",
            "    while IFS= read -r l || [ -n \"$l\" ]; do",
            "      c=${l%%#*}",
            "      case \"$c\" in *pass*5277*) continue ;; esac",
            "      put \"$l\" >> \"$T\"",
            "    done < \"$PF\"",
            "    from=\"Android Auto 규칙만 뺌\"",
            "  fi",
            "  ok=1",
            "  [ -s \"$T\" ] || ok=0",
            "  if [ $ok = 1 ] && [ -x /bin/pfctl ]; then /bin/pfctl -n -f \"$T\" >/dev/null 2>&1 || ok=0; fi",
            "  if [ $ok = 1 ] && swap \"$T\" \"$PF\" \"\"; then",
            "    say \"방화벽을 순정으로 되돌렸습니다($from): $PF (재부팅 후 적용)\"",
            "  else",
            "    say \"경고: 방화벽의 Android Auto 규칙을 빼지 못했습니다 - $PF 는 그대로입니다.\"",
            "    [ -f \"$AA/pf.bak\" ] && KEEP=\"$KEEP pf.bak\"",
            "  fi",
            "  rm -f \"$T\"",
            "  return 0",
            "}",
            "",
            "# ---- Android Auto ---------------------------------------------------------------------------------------------------",
            "aa_out(){",
            "  # with an NBTApps install the plugin folder is that package's: its own removal takes it (nbtapps_out)",
            "  if ! here \"$PKG_APP\"; then here \"$PL\" && rm -rf \"$PL\" && say \"Android Auto iDrive 플러그인 제거: $PL\"; fi",
            "  if here \"$AAFS\"; then",
            "    if [ -z \"$KEEP\" ]; then",
            "      rm -rf \"$AAFS\" && say \"Android Auto 프로그램·백업 제거: $AA\"",
            "    else",
            "      for f in \"$AAFS\"/* \"$AAFS\"/.[!.]*; do",
            "        here \"$f\" || continue",
            "        n=${f##*/}; k=0",
            "        for x in $KEEP; do [ \"$x\" = \"$n\" ] && k=1; done",
            "        [ $k = 1 ] || rm -rf \"$f\"",
            "      done",
            "      say \"Android Auto 프로그램 제거: $AA (남긴 것:$KEEP)\"",
            "    fi",
            "  fi",
            "  here \"$DATA\" && rm -rf \"$DATA\" && say \"Android Auto 설정 제거: $DATA\"",
            "  return 0",
            "}",
            "",
            "# ---- an Android Auto that NBTApps installed: NBTApps' own removal, so that its records stay true -------------------------",
            "nbtapps_out(){",
            "  here \"$PKG_APP\" || here \"$PKG_CONF\" || return 0",
            "  if here \"$PKG_APP\"; then",
            "    CTL=; v=",
            "    [ -f \"$NBTAGENT/current\" ] && { read -r v < \"$NBTAGENT/current\" || :; }",
            "    [ -n \"$v\" ] && [ -x \"$NBTAGENT/$v/nbtctl\" ] && CTL=$NBTAGENT/$v/nbtctl",
            "    if [ -z \"$CTL\" ]; then for c in \"$NBTAGENT\"/*/nbtctl; do [ -x \"$c\" ] && CTL=$c; done; fi",
            "    if [ -n \"$CTL\" ] && here \"$NBTSOCK\"; then",
            "      say \"NBTApps 로 설치된 Android Auto 를 NBTApps 의 제거로 지웁니다(끝나면 NBTApps 가 iDrive 를 다시 시작할 수 있습니다)…\"",
            "      \"$CTL\" remove --delete-data \"$PKG_ID\" 2>&1 | while IFS= read -r l; do say \"  nbtctl: $l\"; done",
            "    fi",
            "    if here \"$PKG_APP\"; then",
            "      if [ -z \"$CTL\" ]; then say \"경고: NBTApps 의 nbtctl 을 찾지 못해 NBTApps 판 Android Auto 는 그대로 두었습니다.\"",
            "      elif ! here \"$NBTSOCK\"; then say \"경고: NBTApps 에이전트가 꺼져 있어 NBTApps 판 Android Auto 는 그대로 두었습니다 - iDrive 의 NBTApp 에서 에이전트를 시작한 뒤 다시 누르세요.\"",
            "      else say \"경고: NBTApps 가 Android Auto 를 지우지 못했습니다(위 nbtctl 줄).\"; fi",
            "      return 0",
            "    fi",
            "    say \"NBTApps 판 Android Auto 제거 완료.\"",
            "  fi",
            "  # the package is gone: what it left outside NBTApps' records",
            "  here \"$PKG_CONF\" && rm -rf \"$PKG_CONF\" && say \"NBTApps 판 Android Auto 설정 제거: $PKG_CONF\"",
            "  here \"$PL\" && rm -rf \"$PL\" && say \"Android Auto iDrive 플러그인 제거: $PL\"",
            "  return 0",
            "}",
            "",
            "do_clean(){",
            "  say \"지우기 전:\"; scan",
            "  if [ $N = 0 ]; then say \"이미 깨끗합니다 - 지울 것이 없습니다.\"; say AA_CLEAN_OK; return 0; fi",
            "  stop_all",
            "  need=\"\"",
            "  { here \"$AAFS\" || here \"$TILE\"; } && need=\"$need /fs/sda0/opt\"",
            "  here \"$PL\" && need=\"$need $PLROOT\"",
            "  tile_hook && need=\"$need /opt/conn/bin\"",
            "  if has_aa_rule \"$(pf_file)\"; then d=$(pf_file); need=\"$need ${d%/*}\"; fi",
            "  for d in $need; do",
            "    rw_for \"$d\" || { say \"오류: $d 에 쓸 수 없습니다(읽기 전용) - 아무것도 지우지 않았습니다.\"; ro_back; say \"AA_CLEAN_LEFT $N\"; exit 1; }",
            "  done",
            "  tile_out",
            "  hud_out",
            "  pf_out",
            "  aa_out",
            "  sync 2>/dev/null",
            "  ro_back",
            "  nbtapps_out   # last: NBTApps may restart the HMI when its job ends",
            "  sync 2>/dev/null",
            "  say \"지운 뒤:\"; scan",
            "  if [ $N = 0 ]; then say \"깨끗합니다 - Android Auto, AA Wide View, 홈 타일이 남아 있지 않습니다.\"; say AA_CLEAN_OK",
            "  else say \"AA_CLEAN_LEFT $N\"; fi",
            "}",
            "",
            "case \"$ACT\" in",
            "  scan) scan; if [ $N = 0 ]; then say \"Android Auto, AA Wide View, 홈 타일이 없습니다.\"; say AA_CLEAN_OK; else say \"AA_CLEAN_LEFT $N\"; fi ;;",
            "  clean) do_clean ;;",
            "  *) say \"usage: clean.sh scan|clean <stage>\"; exit 2 ;;",
            "esac",
            "");
}
