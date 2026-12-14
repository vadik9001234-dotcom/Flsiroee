package com.flsiroee.so2helper;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.TextView;

import java.util.Locale;

/** Маленький индикатор температуры поверх экрана. Его можно перетащить; место запоминается. */
final class Overlay {
    private static final int[] COLORS = {0xff3dff8b, 0xffffd23d, 0xffff8a3d, 0xffff3d5a};

    private final Context context;
    private final WindowManager windows;
    private TextView view;
    private WindowManager.LayoutParams params;

    Overlay(Context context) {
        this.context = context;
        this.windows = context.getSystemService(WindowManager.class);
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("overlay", Context.MODE_PRIVATE);
    }

    static boolean wanted(Context context) {
        return prefs(context).getBoolean("on", false) && Settings.canDrawOverlays(context);
    }

    void update(Heat h) {
        if (!wanted(context)) {
            hide();
            return;
        }
        if (view == null) show();
        if (view == null) return;
        view.setText(Float.isNaN(h.temp) ? "—°" : String.format(Locale.US, "%.1f°", h.temp));
        view.setTextColor(COLORS[h.level]);
    }

    void hide() {
        if (view != null) {
            windows.removeView(view);
            view = null;
        }
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private void show() {
        TextView text = new TextView(context);
        text.setTextSize(14);
        text.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xb3101218);
        background.setCornerRadius(dp(14));
        background.setStroke(dp(1), 0x33ffffff);
        text.setBackground(background);

        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = prefs(context).getInt("x", dp(12));
        params.y = prefs(context).getInt("y", dp(12));

        final float[] from = new float[4];
        text.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                from[0] = event.getRawX();
                from[1] = event.getRawY();
                from[2] = params.x;
                from[3] = params.y;
            } else if (event.getAction() == MotionEvent.ACTION_MOVE) {
                params.x = Math.round(from[2] + event.getRawX() - from[0]);
                params.y = Math.round(from[3] + event.getRawY() - from[1]);
                windows.updateViewLayout(v, params);
            } else if (event.getAction() == MotionEvent.ACTION_UP) {
                prefs(context).edit().putInt("x", params.x).putInt("y", params.y).apply();
            }
            return true;
        });
        try {
            windows.addView(text, params);
            view = text;
        } catch (RuntimeException e) {
            // Система не дала создать окно (разрешение отозвано): остаётся уведомление.
            view = null;
        }
    }
}
