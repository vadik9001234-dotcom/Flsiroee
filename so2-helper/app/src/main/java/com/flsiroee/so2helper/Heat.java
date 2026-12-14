package com.flsiroee.so2helper;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;

/** Показания датчиков. Температура — датчик батареи; температуру процессора Android приложениям не отдаёт. */
final class Heat {
    final float temp;      // °C, NaN если датчик не ответил
    final int thermal;     // статус троттлинга 0..6, -1 если Android старше 10
    final int battery;     // заряд, %
    final boolean charging;
    final float headroom;  // нагрузка до сильного троттлинга: 1.0 = порог; NaN, если телефон не сообщает
    final int level;       // 0 норма, 1 тепло, 2 кулер желателен, 3 кулер нужен

    private static float cachedHeadroom = Float.NaN;
    private static long headroomAt = 0;

    /** Android отвечает NaN на слишком частые запросы, поэтому спрашиваем не чаще раза в 5 секунд. */
    private static synchronized float headroom(PowerManager pm) {
        if (Build.VERSION.SDK_INT < 30) return Float.NaN;
        long now = SystemClock.elapsedRealtime();
        if (headroomAt == 0 || now - headroomAt >= 5000) {
            headroomAt = now;
            cachedHeadroom = pm.getThermalHeadroom(0);
        }
        return cachedHeadroom;
    }

    private Heat(float temp, int thermal, int battery, boolean charging, float headroom) {
        this.headroom = headroom;
        this.temp = temp;
        this.thermal = thermal;
        this.battery = battery;
        this.charging = charging;
        int byTemp = temp >= 43 ? 3 : temp >= 40 ? 2 : temp >= 37 ? 1 : 0;
        int byStatus = thermal >= 3 ? 3 : thermal == 2 ? 2 : thermal == 1 ? 1 : 0;
        this.level = Math.max(byTemp, byStatus);
    }

    static Heat read(Context context) {
        Intent i = context.getApplicationContext()
                .registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        float temp = Float.NaN;
        int battery = -1;
        boolean charging = false;
        if (i != null) {
            int raw = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
            if (raw != Integer.MIN_VALUE) temp = raw / 10f;
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            battery = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / Math.max(1, scale);
            charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        }
        int thermal = -1;
        float headroom = Float.NaN;
        if (Build.VERSION.SDK_INT >= 29) {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            thermal = pm.getCurrentThermalStatus();
            headroom = headroom(pm);
        }
        return new Heat(temp, thermal, battery, charging, headroom);
    }

    String advice() {
        if (Float.isNaN(temp) && level == 0) return "Датчик не отвечает: нагрев неизвестен";
        String[] text = {"Нагрев в норме, кулер не нужен", "Тепло: снимите чехол",
                "Желательно включить кулер", "Нужен кулер! Сделайте паузу"};
        return text[level] + (level >= 2 && charging ? " и отключите зарядку" : "");
    }
}
