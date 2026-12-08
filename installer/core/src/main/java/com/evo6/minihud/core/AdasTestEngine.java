package com.evo6.minihud.core;

import java.io.IOException;

/**
 * 카메라·구간단속 HUD 표시 시험(주행 없이). 렌더러(hud_adas_oem, hud_adas_gpssec)가 스위치 파일만 읽으므로 그 파일을 써서 확인한다.
 *  - sectionShow(): hud_adas_section "1 평균 남은m 제한" 을 써서 순정식 구간단속 표시(2번 칸 "구간 80", 3/4번 남은 거리,
 *                   그림 칸 평균속도)를 바로 띄운다. sectionHide() 로 지움.
 *  - replayStart(): 데모 카메라 DB(서울 시청 북쪽, 구간단속 시작·끝 포함)를 cameras-test.bin 으로 올리고 hud_adas_test 를 켠 뒤,
 *                   가짜 GPS(hud_adas_gps)를 1초마다 북쪽으로 옮겨 쓰는 백그라운드 재생(약 80초). 구간 진입 → 평균속도 → 남은 거리
 *                   감소 → 종료가 차례로 보인다. 진짜 cameras.bin 은 건드리지 않으며, 끝나면 시험 파일을 모두 지운다.
 *  - replayStop():  재생 중지 + 시험 파일 정리.
 * CarPlay 길안내가 켜져 있어야 HUD 에 그림이 나온다(렌더러는 안내 중에만 그림).
 */
public final class AdasTestEngine extends HuEngine {
    static final String SW = "/var/opt/hmi/data/rw/carplaymenu";
    static final String DEMO_DB = SW + "/cameras-test.bin";
    static final String PID = "/tmp/adas_replay.pid";

    public AdasTestEngine(ShellExec hu, Log log) { super(hu, log, 120000); }

    private HuShell.Result sh(String inner, int timeoutMs) throws IOException { return omap(inner, timeoutMs); }

    /** 순정식 구간단속 표시를 고정값으로 띄운다(avg 평균, remainM 남은 거리 m, limit 제한). */
    public void sectionShow(int avg, int remainM, int limit) throws IOException {
        detectEvoNode(false, false);
        String v = "1 " + avg + " " + remainM + " " + limit;
        HuShell.Result r = sh("echo 1 > " + SW + "/hud_adas; echo 1 > " + SW + "/hud_adas_oem; echo '" + v + "' > " + SW
                + "/hud_adas_section && echo OK", 30000);
        if (!text(r).contains("OK")) throw new IOException("스위치 쓰기 실패: " + text(r));
        say("구간단속 표시 시험: 평균 " + avg + " / 남은 " + remainM + "m / 제한 " + limit
                + " — CarPlay 길안내 중이면 몇 초 안에 HUD 에 나옵니다(2번 칸 '구간 " + limit + "', 그림 칸 평균속도).");
    }

    /** 고정값 구간단속 표시를 지운다. */
    public void sectionHide() throws IOException {
        detectEvoNode(false, false);
        sh("rm -f " + SW + "/hud_adas_section; true", 30000);
        say("구간단속 표시 시험 끔.");
    }

    /** 데모 DB + 가짜 GPS 재생(백그라운드, 약 80초). */
    public void replayStart() throws IOException {
        detectEvoNode(false, false);
        replayStopQuiet();
        sendVerified(demoDb(), DEMO_DB, "데모 카메라 DB", 60000);
        // 시작: 구간 시작점(위도 +0.035)보다 약 390m 앞(+0.0315)에서 북쪽으로 초당 0.0003°(약 33m) 이동.
        // 속도값은 앞 40초 110, 뒤 90 → 평균이 제한(100)을 넘었다가 내려옴. 끝점(+0.050)은 약 62초에 지남.
        String inner =
            "echo 1 > " + SW + "/hud_adas; echo 1 > " + SW + "/hud_adas_oem; rm -f " + SW + "/hud_adas_section; echo 1 > " + SW + "/hud_adas_test; "
          + "( i=0; lat=3759800; while [ $i -lt 80 ]; do "
          +     "if [ $i -lt 40 ]; then spd=110; else spd=90; fi; "
          +     "echo \"$lat 12697800 0 $spd\" > " + SW + "/hud_adas_gps; "
          +     "lat=$((lat + 30)); i=$((i + 1)); sleep 1; done; "
          +   "rm -f " + SW + "/hud_adas_gps " + SW + "/hud_adas_test " + DEMO_DB + " " + PID + " ) >/dev/null 2>&1 & "
          + "echo $! > " + PID + "; echo started $!";
        String out = text(sh(inner, 60000));
        say("구간단속 재생 시험 시작(" + out.trim() + ", 약 80초): 카메라 경고 → 구간 진입(구간 100) → 평균속도 → 남은 거리 감소 → 종료. "
                + "CarPlay 길안내를 켠 상태에서 HUD 를 보세요.");
    }

    /** 재생 중지 + 시험 파일 정리. */
    public void replayStop() throws IOException {
        detectEvoNode(false, false);
        replayStopQuiet();
        say("구간단속 재생 시험 중지(시험 파일 정리됨).");
    }

    private void replayStopQuiet() throws IOException {
        sh("p=`cat " + PID + " 2>/dev/null`; [ -n \"$p\" ] && kill $p 2>/dev/null; rm -f " + PID + " " + SW + "/hud_adas_gps "
                + SW + "/hud_adas_test " + DEMO_DB + "; true", 30000);
    }

    /** build_camera_db.py --demo 와 같은 6개 카메라(서울 시청 기준), 같은 포맷. */
    static byte[] demoDb() {
        final int SEC_S = 4, SEC_E = 5, FIXED = 1, SIGNAL = 2, BRG_UNKNOWN = 65535;
        double baseLat = 37.5665, baseLon = 126.9780;
        // dlat, dlon, limit, type, bearing, len10
        double[][] c = {
            {0.008, 0.000, 60, FIXED, 0, 0},
            {0.020, 0.000, 80, SIGNAL, BRG_UNKNOWN, 0},
            {0.035, 0.000, 100, SEC_S, 0, 167},
            {0.050, 0.000, 100, SEC_E, 0, 167},
            {-0.010, 0.000, 70, FIXED, 0, 0},
            {0.000, 0.012, 50, FIXED, 90, 0},
        };
        int n = c.length;
        int[] lat = new int[n], lon = new int[n];
        for (int i = 0; i < n; i++) {
            lat[i] = (int) Math.round((baseLat + c[i][0]) * 1e5);
            lon[i] = (int) Math.round((baseLon + c[i][1]) * 1e5);
        }
        int minLat = Integer.MAX_VALUE, minLon = Integer.MAX_VALUE, maxLat = Integer.MIN_VALUE, maxLon = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            minLat = Math.min(minLat, lat[i]); maxLat = Math.max(maxLat, lat[i]);
            minLon = Math.min(minLon, lon[i]); maxLon = Math.max(maxLon, lon[i]);
        }
        int cell = 2000;  // 0.02°
        int cols = (maxLon - minLon) / cell + 1, rows = (maxLat - minLat) / cell + 1, ncell = cols * rows;
        Integer[] order = new Integer[n];
        int[] cellOf = new int[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
            cellOf[i] = ((lat[i] - minLat) / cell) * cols + (lon[i] - minLon) / cell;
        }
        java.util.Arrays.sort(order, (a, b) -> Integer.compare(cellOf[a], cellOf[b]));
        int[] grid = new int[ncell + 1];
        for (int i = 0; i < n; i++) grid[cellOf[i] + 1]++;
        for (int k = 0; k < ncell; k++) grid[k + 1] += grid[k];
        int hdr = 64, camOff = hdr + (ncell + 1) * 4;
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(camOff + n * 16).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x42444341).putInt(1).putInt(n).putInt(minLat).putInt(minLon)
         .putInt(cell).putInt(cols).putInt(rows).putInt(hdr).putInt(camOff);
        b.position(hdr);
        for (int g : grid) b.putInt(g);
        for (Integer i : order) {
            b.putInt(lat[i]).putInt(lon[i]);
            b.put((byte) (int) c[i][2]).put((byte) (int) c[i][3]);
            b.putShort((short) (int) c[i][4]).putShort((short) (int) c[i][5]).putShort((short) 0);
        }
        return b.array();
    }
}
