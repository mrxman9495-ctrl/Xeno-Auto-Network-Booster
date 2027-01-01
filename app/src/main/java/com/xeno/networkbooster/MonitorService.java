package com.xeno.networkbooster;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.TrafficStats;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.util.List;
import java.util.Locale;

public class MonitorService extends Service {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private long lastRx = -1, lastTx = -1, lastT = 0;
    private boolean running;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(new NotificationChannel("monitor", "Live speed monitor", NotificationManager.IMPORTANCE_LOW));
        Notification n = buildNotification("Monitoring network speed");
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(1, n);

        SharedPreferences p = getSharedPreferences("xeno_booster", MODE_PRIVATE);
        if (intent != null && intent.getBooleanExtra("apply_boost", false)
                && p.getBoolean("boot_autostart", false) && p.getBoolean("boost_active", false)) {
            new Thread(() -> {
                List<String> log = RootEngine.applyBoost(this);
                p.edit().putString("last_boot_log", String.join("\n", log)).apply();
            }).start();
        }
        if (!running) { running = true; handler.post(tick); }
        return START_STICKY;
    }

    private Notification buildNotification(String text) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, "monitor") : new Notification.Builder(this);
        return b.setContentTitle("XENO AUTO NETWORK BOOSTER")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true).build();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long rx = TrafficStats.getTotalRxBytes(), tx = TrafficStats.getTotalTxBytes(), now = System.currentTimeMillis();
            if (lastRx >= 0 && now > lastT) {
                double dt = (now - lastT) / 1000.0;
                double d = Math.max(0, rx - lastRx) * 8 / dt / 1e6;
                double u = Math.max(0, tx - lastTx) * 8 / dt / 1e6;
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                nm.notify(1, buildNotification(String.format(Locale.US, "Down %.2f Mbps  Up %.2f Mbps", d, u)));
            }
            lastRx = rx; lastTx = tx; lastT = now;
            handler.postDelayed(this, 2000);
        }
    };

    @Override public void onDestroy() { running = false; handler.removeCallbacks(tick); super.onDestroy(); }
}
