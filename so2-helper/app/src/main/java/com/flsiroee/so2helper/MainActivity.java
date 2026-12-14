package com.flsiroee.so2helper;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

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
            if (m.getPhysicalWidth() == current.getPhysicalWidth() && m.getRefreshRate() > best.getRefreshRate()) {
                best = m;
            }
        }
        WindowManager.LayoutParams params = getWindow().getAttributes();
        params.preferredDisplayModeId = best.getModeId();
        getWindow().setAttributes(params);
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
                        .put("battery", h.battery)
                        .put("charging", h.charging)
                        .put("level", h.level)
                        .put("advice", h.advice())
                        .put("monitor", MonitorService.running)
                        .put("max", MonitorService.maxTemp)
                        .toString();
            } catch (JSONException e) {
                return "{}";
            }
        }

        @JavascriptInterface public void monitor(boolean on) {
            runOnUiThread(() -> {
                Intent service = new Intent(MainActivity.this, MonitorService.class);
                if (!on) {
                    stopService(service);
                    return;
                }
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                }
                MonitorService.maxTemp = 0;
                startForegroundService(service);
            });
        }
    }
}
