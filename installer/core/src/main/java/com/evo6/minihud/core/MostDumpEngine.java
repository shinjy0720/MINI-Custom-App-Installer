package com.evo6.minihud.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 순정 내비 MOST 텔레그램 공유 메모리 덤프(읽기만).
 *
 * HMI 프로세스 수집(실차 2026-12-10): 순정 내비 엔진 apnnavk 와 apnl6 만 /dev/shmem/APN_Shm_MostTelSend(524K) 와
 * APN_Shm_MostTelRecv(140K) 를 함께 올린다. 내비가 보낼 MOST 명령(HUD 글자·그림·막대 포함 추정)을 담는 곳으로 보여,
 * 순정 길안내 중에 몇 번 복사해 와서 PC 에서 HUDTerminal(FBlock 0x82) 명령을 찾는다. 프로세스는 건드리지 않는다.
 * hu-omap 의 /tmp(안 되면 /var/tmp, /dev/shmem)에 1초 간격으로 복사한 뒤 받아서 zip 하나로 돌려주고, 유닛의 복사본은 지운다.
 */
public final class MostDumpEngine extends HuEngine {
    private static final String[] SRC = { "/dev/shmem/APN_Shm_MostTelSend", "/dev/shmem/APN_Shm_MostTelRecv",
                                          "/dev/shmem/APN_Shm_Name", "/dev/shmem/NAVIStarter_Shm_Name" };
    private static final String[] TAG = { "send", "recv", "name", "navistarter" };

    public MostDumpEngine(ShellExec hu, Log log) { super(hu, log, 120000); }

    /** shots 번(1초 간격) 복사 → zip 바이트. 순정 내비 길안내를 켠 상태에서. */
    public byte[] dump(int shots) throws IOException {
        if (shots < 1) shots = 1;
        if (shots > 20) shots = 20;
        detectEvoNode(false, false);
        say("· 순정 MOST 공유 메모리 복사 중 (" + shots + "번, 1초 간격, 읽기만)…");
        // 복사할 폴더: /tmp 가 안 되는 노드가 있다(hu-jacinto: mkdir 실패, 실차 2026-12-10) → /var/tmp, /dev/shmem 순서로
        StringBuilder sb = new StringBuilder("D=; for d in /tmp/apndump /var/tmp/apndump /dev/shmem/apndump; do rm -rf $d; "
                + "if mkdir -p $d 2>/dev/null && : > $d/.w 2>/dev/null; then D=$d; rm -f $d/.w; break; fi; done; "
                + "[ -n \"$D\" ] || { echo 'no writable dir'; exit 1; }; echo OUTDIR=$D; i=1; while [ $i -le " + shots + " ]; do ");
        for (int k = 0; k < SRC.length; k++)
            sb.append("cat ").append(SRC[k]).append(" > $D/").append(TAG[k]).append("_$i.bin 2>/dev/null; ");
        sb.append("sleep 1; i=$((i+1)); done; ls -l $D");
        HuShell.Result r = omap(sb.toString(), 60000L + shots * 5000L);
        String list = text(r);
        String dir = null;
        for (String ln : list.split("\n")) {
            ln = ln.trim();
            if (ln.startsWith("OUTDIR=") && ln.substring(7).matches("/[A-Za-z0-9_/.-]+/apndump")) dir = ln.substring(7);
        }
        if (!r.ok() || dir == null) throw new IOException("복사 실패: " + list);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        long total = 0;
        try {
            ZipOutputStream zip = new ZipOutputStream(bos);
            zip.putNextEntry(new ZipEntry("list.txt"));
            zip.write(list.getBytes("UTF-8"));
            zip.closeEntry();
            for (int i = 1; i <= shots; i++) {
                for (int k = 0; k < SRC.length; k++) {
                    String f = dir + "/" + TAG[k] + "_" + i + ".bin";
                    HuShell.Result c = omap("cat " + f + " 2>/dev/null", 120000);
                    if (!c.ok() || c.out.length == 0) continue;
                    zip.putNextEntry(new ZipEntry(TAG[k] + "_" + (i < 10 ? "0" : "") + i + ".bin"));
                    zip.write(c.out);
                    zip.closeEntry();
                    total += c.out.length;
                }
                say("· 받는 중 " + i + "/" + shots);
            }
            zip.close();
        } finally {
            try { omap("rm -rf " + dir, 30000); } catch (IOException ignored) { }  // 중간에 실패해도 유닛의 복사본은 지운다
        }
        if (total == 0) throw new IOException("받은 데이터가 없습니다(공유 메모리를 못 읽음): " + list);
        say(String.format("· 순정 MOST 덤프 완료 (%,d 바이트)", total));
        return bos.toByteArray();
    }
}
