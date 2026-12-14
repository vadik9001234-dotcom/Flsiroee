package com.flsiroee.so2helper;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.app.ActivityManager;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import android.os.Build;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Toast;

import org.json.JSONArray;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

public class MainActivity extends Activity {
    private WebView web;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        preferHighRefreshRate();
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setBackgroundColor(0xff0b0c10);
        // Страница только из самого APK: мост недоступен чужим сайтам, интернет не используется.
        web.addJavascriptInterface(new Bridge(), "Android");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override protected void onResume() {
        super.onResume();
        web.onResume();
        // Вернулись из настроек с выданным разрешением: сразу показываем индикатор.
        if (Overlay.wanted(this) && !MonitorService.running) startMonitor();
    }

    @Override protected void onPause() {
        web.onPause();
        super.onPause();
    }

    private Display display() {
        return getWindowManager().getDefaultDisplay();
    }

    private void preferHighRefreshRate() {
        Display.Mode current = display().getMode();
        Display.Mode best = current;
        for (Display.Mode m : display().getSupportedModes()) {
            if (m.getPhysicalWidth() == current.getPhysicalWidth()
                    && m.getPhysicalHeight() == current.getPhysicalHeight()
                    && m.getRefreshRate() > best.getRefreshRate()) {
                best = m;
            }
        }
        WindowManager.LayoutParams params = getWindow().getAttributes();
        params.preferredDisplayModeId = best.getModeId();
        getWindow().setAttributes(params);
    }

    /** Запускает слежение только если уведомления разрешены: иначе предупреждение о перегреве не дойдёт. */
    private void startMonitor() {
        if (!getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            Toast.makeText(this, "Включите уведомления для SO2 Helper в настройках телефона", Toast.LENGTH_LONG).show();
            return;
        }
        MonitorService.clearHistory();
        startForegroundService(new Intent(this, MonitorService.class));
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == 1 && results.length > 0) startMonitor();
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Откройте настройки телефона вручную", Toast.LENGTH_LONG).show();
        }
    }

    private static long cpuMaxKhz() {
        long max = 0;
        for (int i = 0; i < 16; i++) {
            String path = "/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq";
            try (BufferedReader r = new BufferedReader(new FileReader(path))) {
                max = Math.max(max, Long.parseLong(r.readLine().trim()));
            } catch (IOException | NumberFormatException | NullPointerException ignored) {
                // Ядра нет или система не даёт читать частоту.
            }
        }
        return max;
    }

    private final class Bridge {
        @JavascriptInterface public String device() {
            ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
            getSystemService(ActivityManager.class).getMemoryInfo(memory);
            DisplayMetrics metrics = new DisplayMetrics();
            display().getRealMetrics(metrics);
            float hz = 0;
            for (Display.Mode m : display().getSupportedModes()) hz = Math.max(hz, m.getRefreshRate());
            try {
                return new JSONObject()
                        .put("brand", Build.MANUFACTURER)
                        .put("model", Build.MODEL)
                        .put("soc", Build.VERSION.SDK_INT >= 31 ? Build.SOC_MODEL : Build.HARDWARE)
                        .put("android", Build.VERSION.RELEASE)
                        .put("ram", memory.totalMem / 1073741824.0)
                        .put("ghz", cpuMaxKhz() / 1000000.0)
                        .put("hz", Math.round(hz))
                        .put("w", Math.max(metrics.widthPixels, metrics.heightPixels))
                        .put("h", Math.min(metrics.widthPixels, metrics.heightPixels))
                        .toString();
            } catch (JSONException e) {
                return "{}";
            }
        }

        @JavascriptInterface public String heat() {
            Heat h = Heat.read(MainActivity.this);
            try {
                return new JSONObject()
                        .put("temp", Float.isNaN(h.temp) ? JSONObject.NULL : Double.valueOf(h.temp))
                        .put("thermal", h.thermal)
                        .put("headroom", Float.isNaN(h.headroom) ? JSONObject.NULL : Double.valueOf(h.headroom))
                        .put("battery", h.battery)
                        .put("charging", h.charging)
                        .put("level", h.level)
                        .put("advice", h.advice())
                        .put("monitor", MonitorService.running)
                        .put("overlay", MonitorService.running && Overlay.wanted(MainActivity.this))
                        .put("max", MonitorService.maxTemp)
                        .toString();
            } catch (JSONException e) {
                return "{}";
            }
        }

        @JavascriptInterface public String history() {
            JSONArray list = new JSONArray();
            for (float[] sample : MonitorService.history()) {
                try {
                    list.put(new JSONObject().put("temp", (double) sample[0]).put("level", (int) sample[1]));
                } catch (JSONException ignored) {
                    // Нечисловые значения не записываются, сюда попасть нельзя.
                }
            }
            return list.toString();
        }

        @JavascriptInterface public void overlay(boolean on) {
            runOnUiThread(() -> {
                Overlay.prefs(MainActivity.this).edit().putBoolean("on", on).apply();
                if (on && !Settings.canDrawOverlays(MainActivity.this)) {
                    Toast.makeText(MainActivity.this, "Разрешите SO2 Helper показ поверх других приложений",
                            Toast.LENGTH_LONG).show();
                    open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())));
                } else if (MonitorService.running) {
                    startForegroundService(new Intent(MainActivity.this, MonitorService.class));
                } else if (on) {
                    startMonitor();
                }
            });
        }

        @JavascriptInterface public void displaySettings() {
            runOnUiThread(() -> open(new Intent(Settings.ACTION_DISPLAY_SETTINGS)));
        }

        @JavascriptInterface public void monitor(boolean on) {
            runOnUiThread(() -> {
                if (!on) {
                    stopService(new Intent(MainActivity.this, MonitorService.class));
                    return;
                }
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                    return;
                }
                startMonitor();
            });
        }
    }
}
