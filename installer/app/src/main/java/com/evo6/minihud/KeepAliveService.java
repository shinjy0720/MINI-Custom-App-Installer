package com.evo6.minihud;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * 헤드유닛 연결 유지(포그라운드 서비스). 앱이 헤드유닛에 연결돼 있거나 작업(다운로드·설치) 중일 때만 떠 있다.
 *
 * 화면이 꺼지거나 다른 앱으로 넘어가면 안드로이드가 백그라운드 앱의 CPU·네트워크를 줄이고, Wi-Fi 를 절전으로 돌리며,
 * 인터넷이 없는 Wi-Fi(OBD 어댑터)는 아무도 쓰지 않는다고 보고 놓아 버린다 → SSH 가 끊긴다. 이 서비스가 그동안
 *   · 포그라운드 서비스(알림 "헤드유닛 연결 유지 중") — 앱 프로세스를 앞쪽 우선순위로 유지
 *   · CPU 잠금(PARTIAL_WAKE_LOCK) — 화면이 꺼져도 작업 스레드가 돈다
 *   · Wi-Fi 고성능 잠금 — 화면이 꺼져도 Wi-Fi 절전으로 패킷이 늦어지지 않게(SSH keepalive 20초 안에)
 *   · 인터넷 없는 Wi-Fi 유지 요청(requestNetwork) — 시스템이 OBD Wi-Fi 를 떼어 내지 않게
 * 를 붙잡고, 연결이 끝나면 전부 놓는다. 종류 connectedDevice(외부 장치와 네트워크로 통신, Android 14+ 요건 충족).
 */
public final class KeepAliveService extends Service {

    private static final String CH = "keepalive";
    private static final int NID = 7001;
    private static final String EXTRA_TEXT = "text";

    private PowerManager.WakeLock cpu;
    private WifiManager.WifiLock wifi;
    private ConnectivityManager.NetworkCallback netCb;

    /** 시작(이미 떠 있으면 알림 문구만 바꿈). 앱이 화면에 있을 때 부른다(백그라운드 시작 제한). 실패해도 앱은 계속. */
    static void start(Context c, String text) {
        try {
            Intent i = new Intent(c, KeepAliveService.class).putExtra(EXTRA_TEXT, text);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception ignored) {
            // Android 12+: 앱이 백그라운드일 때는 포그라운드 서비스를 새로 띄울 수 없다 — 다음 화면 복귀 때 다시 시도된다
        }
    }

    static void stop(Context c) {
        try { c.stopService(new Intent(c, KeepAliveService.class)); } catch (Exception ignored) {}
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String text = intent != null && intent.getStringExtra(EXTRA_TEXT) != null ? intent.getStringExtra(EXTRA_TEXT) : "헤드유닛 연결 유지 중";
        Notification n = notification(text);
        if (Build.VERSION.SDK_INT >= 29) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else startForeground(NID, n);
        hold();
        return START_NOT_STICKY;   // 앱이 죽으면 연결도 없으니 다시 띄우지 않는다
    }

    private Notification notification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null) {
            NotificationChannel ch = new NotificationChannel(CH, "헤드유닛 연결 유지", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("화면이 꺼지거나 다른 앱으로 넘어가도 헤드유닛 연결과 설치가 끊기지 않게 합니다.");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("MINI Custom App Installer")
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(pi)
                .build();
    }

    private void hold() {
        try {
            if (cpu == null) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                cpu = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "minihud:keepalive");
                cpu.setReferenceCounted(false);
                cpu.acquire(6 * 60 * 60 * 1000L);   // 안전장치: 길어도 6시간이면 풀림
            }
        } catch (Exception ignored) {}
        try {
            if (wifi == null) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                int mode = Build.VERSION.SDK_INT >= 29 ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
                wifi = wm.createWifiLock(mode, "minihud:keepalive");
                wifi.setReferenceCounted(false);
                wifi.acquire();
            }
        } catch (Exception ignored) {}
        try {
            if (netCb == null) {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                NetworkRequest req = new NetworkRequest.Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)   // OBD Wi-Fi 는 인터넷이 없다
                        .build();
                netCb = new ConnectivityManager.NetworkCallback() {
                    @Override public void onAvailable(Network network) { }
                };
                cm.requestNetwork(req, netCb);
            }
        } catch (Exception ignored) { netCb = null; }
    }

    @Override public void onDestroy() {
        try { if (cpu != null && cpu.isHeld()) cpu.release(); } catch (Exception ignored) {}
        try { if (wifi != null && wifi.isHeld()) wifi.release(); } catch (Exception ignored) {}
        try {
            if (netCb != null) ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netCb);
        } catch (Exception ignored) {}
        cpu = null; wifi = null; netCb = null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
