package org.delivery.overlaytest;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;


/** One user-triggered, read-only snapshot kept in memory for the diagnostic build. */
final class PickupNodeProbe {
    static final int WAIT_MS = 12_000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable TICK = PickupNodeProbe::updateCountdown;
    private static WindowManager countdownWindow;
    private static TextView countdownView;
    private static long captureAt;
    private static Object countdownOwner;
    private static String countdownLabel;

    static boolean showCountdown(Object owner, String label, long startAt) {
        hideCountdown();
        var service = DeliveryService.current;
        if (service == null) return false;
        var window = service.getSystemService(WindowManager.class);
        if (window == null) return false;

        float density = service.getResources().getDisplayMetrics().density;
        var view = new TextView(service);
        view.setTextColor(Color.WHITE);
        view.setTextSize(15);
        view.setGravity(Gravity.CENTER);
        int horizontal = Math.round(density * 16);
        int vertical = Math.round(density * 10);
        view.setPadding(horizontal, vertical, horizontal, vertical);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        var background = new GradientDrawable();
        background.setColor(0xFF152634);
        background.setCornerRadius(density * 16);
        view.setBackground(background);
        var params = new WindowManager.LayoutParams(-2, -2,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                android.graphics.PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        params.y = Math.round(density * 56);
        countdownOwner = owner;
        countdownLabel = label;
        captureAt = startAt;
        view.setText(label + "까지 12초");
        try {
            window.addView(view, params);
        } catch (RuntimeException unavailable) {
            countdownOwner = null;
            countdownLabel = null;
            return false;
        }
        countdownWindow = window;
        countdownView = view;
        updateCountdown();
        return true;
    }

    private static void updateCountdown() {
        if (countdownView == null) return;
        long remaining = captureAt - SystemClock.uptimeMillis();
        if (remaining <= 0) {
            hideCountdown();
            return;
        }
        countdownView.setText(countdownLabel + "까지 " + ((remaining + 999) / 1000) + "초");
        MAIN.postDelayed(TICK, (remaining - 1) % 1000 + 1);
    }

    private static void hideCountdown() {
        MAIN.removeCallbacks(TICK);
        if (countdownView == null) return;
        try {
            countdownWindow.removeViewImmediate(countdownView);
        } catch (IllegalArgumentException alreadyDetached) {
            // Android already removed the window with the accessibility connection.
        } finally {
            countdownView = null;
            countdownWindow = null;
            countdownOwner = null;
            countdownLabel = null;
        }
    }

    static void hideCountdown(Object owner) {
        if (countdownOwner == owner) hideCountdown();
    }

    private PickupNodeProbe() {}
}
