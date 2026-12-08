package com.evo6.minihud.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 강제 정리 — 페이로드 없이 헤드유닛(NBT EVO/QNX)에서 각 카테고리를 직접 제거/원복.
 *
 * 일반 '되돌리기'(각 탭의 버튼)는 해당 릴리스 payload 의 스크립트를 쓴다. 그게 실패하거나
 * (예: /opt 읽기전용) 릴리스가 없을 때를 위해, 이 엔진은 tools/purge-all.sh 와 같은 로직을
 * SSH 로 바로 실행한다. 안전원칙: 백업/마커가 있을 때만 복원·삭제, /opt 는 remount rw→ro.
 * (EntryNav2/Linux 카테고리는 각 탭의 복구 버튼을 쓸 것 — 여긴 NBT EVO 전용.)
 */
public final class PurgeEngine {
    public interface Log { void line(String s); }

    private final ShellExec hu;
    private final Log log;
    private String on = "";   // "" (hu-omap 직접) 또는 "on -f hu-omap "

    public PurgeEngine(ShellExec hu, Log log) {
        this.hu = hu;
        this.log = log == null ? s -> {} : log;
    }

    private void say(String s) { log.line(s); }

    private static String text(HuShell.Result r) {
        String o = r.out == null ? "" : new String(r.out, StandardCharsets.UTF_8);
        String e = r.err == null ? "" : r.err;
        return (o + (e.isEmpty() ? "" : "\n" + e)).trim();
    }

    public void detectNode() throws IOException {
        HuShell.Result r = hu.exec("uname -s; uname -n", null, null, 0, 60000);
        String[] ln = text(r).split("\n");
        String node = ln.length > 1 ? ln[1].trim() : "";
        if (node.startsWith("hu-omap")) { on = ""; say("노드: hu-omap"); }
        else if (node.startsWith("hu-jacinto")) { on = "on -f hu-omap "; say("노드: hu-jacinto → on -f hu-omap"); }
        else say("노드: '" + node + "' (그대로 시도)");
    }

    private String sh(String inner) throws IOException {
        String cmd = on.isEmpty() ? inner : "on -f hu-omap /bin/sh -c " + HuShell.q(inner);
        return text(hu.exec(cmd + " 2>&1", null, null, 0, 180000));
    }

    // /opt 를 rw 로 열고(snippet 실행)… 다시 ro.
    private String wrapRw(String body) {
        return "MP=`df /opt/aa 2>/dev/null|tail -1|awk '{print $NF}'`; [ -n \"$MP\" ]||MP=/opt; "
             + "mount -o remount rw \"$MP\" 2>/dev/null; "
             + body
             + " mount -o remount ro \"$MP\" 2>/dev/null; true";
    }

    // ── 카테고리별 ─────────────────────────────────────────────────────────
    private static final String AAHUD =
        "if [ -f /opt/aa/nbt-aad.real ]; then "
      +   "pidin 2>/dev/null|grep -q nbt-aad && { slay -f nbt-aad >/dev/null 2>&1; sleep 1; }; "
      +   "rm -f /opt/aa/nbt-aad; mv /opt/aa/nbt-aad.real /opt/aa/nbt-aad; "
      +   "rm -f /opt/aa/libaahud.so /opt/aa/aa-hud-off /var/opt/hmi/data/rw/carplaymenu/.owner-aahud; "
      +   "grep -q libaahud.so /opt/aa/nbt-aad 2>/dev/null && echo 'AA HUD: 아직 래퍼(실패)' || echo 'AA HUD: 순정 복원됨'; "
      + "elif [ -f /opt/aa/libaahud.so ]; then rm -f /opt/aa/libaahud.so /opt/aa/aa-hud-off; echo 'AA HUD: shim 제거(백업 없음)'; "
      + "else echo 'AA HUD: 없음'; fi; ";

    private static final String CARPLAY_HUD =
        "if [ -d /var/opt/hmi/data/rw/Plugins/CarPlayMenu ]; then rm -rf /var/opt/hmi/data/rw/Plugins/CarPlayMenu; echo 'CarPlay HUD: 렌더러 제거'; else echo 'CarPlay HUD: 없음'; fi; "
      + "[ -d /var/opt/hmi/data/rw/carplaymenu ] && { rm -rf /var/opt/hmi/data/rw/carplaymenu; echo 'HUD 스위치: 제거'; }; ";

    private static final String AACP =
        "if [ -d /opt/hmi/ID5/data/ro/Plugins/NbtAad ] || [ -d /var/opt/hmi/data/rw/Plugins/NbtAad ]; then "
      +   "[ -f /opt/aa/pf_aa ] && /bin/ksh /opt/aa/pf_aa --uninstall >/dev/null 2>&1; "
      +   "rm -rf /opt/hmi/ID5/data/ro/Plugins/NbtAad /var/opt/hmi/data/rw/Plugins/NbtAad /var/opt/aa; "
      +   "rm -f /opt/aa/NbtAad.old /opt/aa/nbt-aad.old; echo 'AA/CP(NbtAad): 제거'; "
      + "else echo 'AA/CP(NbtAad): 없음'; fi; ";

    private static final String GAUGE =
        "P=/var/opt/hmi/data/ID5/Plugins; n=0; "
      + "if [ -d \"$P\" ]; then for d in \"$P\"/*; do [ -d \"$d\" ] || continue; "
      +   "if [ -f \"$d/.installed-by-mini-installer\" ]; then rm -rf \"$d\"; echo \"게이지: $d 제거\"; n=1; fi; done; fi; "
      + "[ \"$n\" = 0 ] && echo '게이지: 우리 설치분 없음'; ";

    private static final String SAFETY =
        "if [ -f /opt/conn/bin/Connectivity.orig ]; then "
      +   "cp /opt/conn/bin/Connectivity.orig /opt/conn/bin/Connectivity && chmod 755 /opt/conn/bin/Connectivity; "
      +   "rm -f /opt/conn/bin/Connectivity.new /opt/conn/bin/Connectivity.rst; echo '안심주행: Connectivity 순정 복원'; "
      + "else echo '안심주행: 백업(.orig) 없음'; fi; ";

    /** AA HUD(shim) 제거/원복. */
    public String purgeAaHud() throws IOException { detectNode(); return sh(wrapRw(AAHUD)); }
    /** CarPlay HUD 렌더러 + 스위치 제거. */
    public String purgeCarplayHud() throws IOException { detectNode(); return sh(wrapRw(CARPLAY_HUD)); }
    /** NBT AA/CP(NbtAad) 플러그인 + 방화벽 복구. */
    public String purgeAaCp() throws IOException { detectNode(); return sh(wrapRw(AACP)); }
    /** 게이지(우리 설치 표시 있는 것만) 제거. */
    public String purgeGauge() throws IOException { detectNode(); return sh(wrapRw(GAUGE)); }
    /** 안심주행 패치 Connectivity 순정 복원. */
    public String purgeSafety() throws IOException { detectNode(); return sh(wrapRw(SAFETY)); }
    /** 전 카테고리 한 번에. */
    public String purgeAll() throws IOException {
        detectNode();
        return sh(wrapRw(AAHUD + CARPLAY_HUD + AACP + GAUGE + SAFETY + "echo '=== 완료: 재부팅하세요 ==='; "));
    }
}
