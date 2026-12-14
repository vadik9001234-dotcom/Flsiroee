package com.flsiroee.so2helper;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.ArrayDeque;

/** Следит за нагревом, пока идёт игра: постоянное уведомление и сигнал, когда пора включать кулер. */
public class MonitorService extends Service {
    static volatile boolean running = false;
    static volatile float maxTemp = 0;
    /** Замеры за время слежения: {температура, уровень}. Раз в 2 секунды, не больше 30 минут. */
    private static final ArrayDeque<float[]> history = new ArrayDeque<>();

    static synchronized void clearHistory() {
        history.clear();
        maxTemp = 0;
    }

    static synchronized float[][] history() {
        return history.toArray(new float[0][]);
    }

    private static synchronized void record(Heat h) {
        if (Float.isNaN(h.temp)) return;
        if (h.temp > maxTemp) maxTemp = h.temp;
        history.addLast(new float[]{h.temp, h.level});
        if (history.size() > 900) history.removeFirst();
    }

    private static final String QUIET = "monitor";
    private static final String ALERT = "alert";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Overlay overlay;
    private int alerted = 0;  // самый высокий уровень, о котором уже предупредили

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Heat h = Heat.read(MonitorService.this);
            record(h);
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.notify(1, build(QUIET, h));
            overlay.update(h);
            if (h.level >= 2 && h.level > alerted) {
                alerted = h.level;
                nm.cancel(2);
                nm.notify(2, build(ALERT, h));
            } else if (h.level <= 1) {
                alerted = 0;
                nm.cancel(2);
            }
            handler.postDelayed(this, 2000);
        }
    };

    private Notification build(String channel, Heat h) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, channel)
                .setSmallIcon(R.drawable.stat)
                .setContentTitle(Float.isNaN(h.temp) ? "Нет данных о температуре" : h.temp + " °C")
                .setContentText(h.advice())
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setOngoing(QUIET.equals(channel))
                .build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(QUIET, "Температура", NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel(ALERT, "Перегрев", NotificationManager.IMPORTANCE_HIGH));
        Notification first = build(QUIET, Heat.read(this));
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, first);
        }
        if (overlay == null) overlay = new Overlay(this);
        running = true;
        handler.removeCallbacks(tick);
        handler.post(tick);
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        handler.removeCallbacks(tick);
        if (overlay != null) overlay.hide();
        getSystemService(NotificationManager.class).cancel(2);
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
