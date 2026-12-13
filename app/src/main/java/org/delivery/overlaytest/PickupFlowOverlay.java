package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;

final class PickupFlowOverlay {
    private static final int FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
    private static final int START_MARGIN_DP = 6, BANNER_WIDTH_DP = 244;
    private static final String TOP_LEFT_MIGRATION = "top_left_position_v1";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable DISMISS = PickupFlowOverlay::hide;
    private static final DisplayManager.DisplayListener DISPLAY_CHANGES = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) {}
        @Override public void onDisplayRemoved(int id) {}
        @Override public void onDisplayChanged(int id) {
            if (root != null && root.getDisplay() != null && root.getDisplay().getDisplayId() == id) place();
        }
    };
    private static WindowManager manager;
    private static DisplayManager displayManager;
    private static WindowManager.LayoutParams params;
    private static int preferredX, preferredY;
    private static LinearLayout root, controls;
    private static TextView header, message;
    private static ProgressBar gauge;
    private static Button pause, skip;
    private static boolean collapsed, wasPaused, pauseError, finished;

    static boolean show() {
        if (finished) hide();
        if (root != null) return true;
        var service = DeliveryService.current;
        if (service == null) return false;
        manager = service.getSystemService(WindowManager.class);
        if (manager == null) return false;
        root = new LinearLayout(service);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(service, 10), 0, dp(service, 10), dp(service, 8));
        applyOpacity();
        header = new TextView(service);
        header.setTextSize(13);
        header.setMinHeight(dp(service, 48));
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setCompoundDrawablePadding(dp(service, 6));
        header.setOnClickListener(view -> {
            if (!finished) {
                collapsed = !collapsed;
                update();
            }
        });
        header.setOnTouchListener(new View.OnTouchListener() {
            float x, y;
            int originX, originY;
            boolean moving;

            @Override public boolean onTouch(View view, MotionEvent event) {
                if (params == null) return false;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x = event.getRawX();
                        y = event.getRawY();
                        originX = params.x;
                        originY = params.y;
                        moving = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - x, dy = event.getRawY() - y;
                        moving |= Math.hypot(dx, dy) > android.view.ViewConfiguration.get(service).getScaledTouchSlop();
                        if (moving) {
                            preferredX = originX + Math.round(dx);
                            preferredY = originY + Math.round(dy);
                            place();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moving) view.performClick();
                        else {
                            preferredX = params.x;
                            preferredY = params.y;
                            settings(service).edit().putInt("x", preferredX).putInt("y", preferredY).apply();
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        if (moving) {
                            preferredX = originX;
                            preferredY = originY;
                            place();
                        }
                        return true;
                    default: return true;
                }
            }
        });
        root.addView(header);
        gauge = new ProgressBar(service, null, android.R.attr.progressBarStyleHorizontal);
        gauge.setMax(100);
        gauge.setProgressBackgroundTintList(ColorStateList.valueOf(0xFFDDE3EA));
        root.addView(gauge, new LinearLayout.LayoutParams(-1, dp(service, 6)));
        message = new TextView(service);
        message.setTextColor(0xFF152634);
        message.setTextSize(13);
        message.setPadding(0, dp(service, 6), 0, 0);
        root.addView(message);
        controls = new LinearLayout(service);
        pause = new Button(service);
        pause.setOnClickListener(view -> {
            if (PickupBatchFlow.active()) PickupBatchFlow.togglePause();
            else if (PickupFlow.paused()) PickupFlow.resume();
            else PickupFlow.pause("기사님이 일시정지했습니다. 같은 화면에서 재개하세요.", false);
        });
        Button stop = new Button(service);
        stop.setText("중단");
        stop.setOnClickListener(view -> {
            if (PickupBatchFlow.active()) PickupBatchFlow.stop();
            else PickupFlow.stop();
        });
        controls.addView(pause, new LinearLayout.LayoutParams(0, -2, 1));
        controls.addView(stop, new LinearLayout.LayoutParams(0, -2, 1));
        skip = new Button(service);
        skip.setText("건너뛰기");
        skip.setOnClickListener(view -> PickupBatchFlow.skip());
        root.addView(skip);
        root.addView(controls);
        params = new WindowManager.LayoutParams(dp(service, BANNER_WIDTH_DP), -2,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, FLAGS, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 28)
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
        if (Build.VERSION.SDK_INT >= 30) {
            params.setFitInsetsTypes(safeInsetsTypes());
            params.setFitInsetsIgnoringVisibility(true);
        }
        var prefs = settings(service);
        // Upgrade the coordinate defaults once without touching any other overlay preferences.
        if (!prefs.getBoolean(TOP_LEFT_MIGRATION, false))
            prefs.edit().remove("x").remove("y").putBoolean(TOP_LEFT_MIGRATION, true).apply();
        preferredX = prefs.getInt("x", dp(service, START_MARGIN_DP));
        preferredY = prefs.getInt("y", dp(service, START_MARGIN_DP));
        collapsed = true;
        wasPaused = false;
        root.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (root == view && (r - l != oldR - oldL || b - t != oldB - oldT)) place();
        });
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.post(() -> { if (root == view) place(); });
            return insets;
        });
        update();
        try {
            place();
            manager.addView(root, params);
            displayManager = service.getSystemService(DisplayManager.class);
            if (displayManager != null) displayManager.registerDisplayListener(DISPLAY_CHANGES, MAIN);
            return true;
        } catch (RuntimeException unavailable) {
            hide();
            return false;
        }
    }

    private static void place() {
        if (root == null || params == null || manager == null) return;
        int width, height;
        if (Build.VERSION.SDK_INT >= 30) {
            var metrics = manager.getCurrentWindowMetrics();
            var bounds = metrics.getBounds();
            var insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(safeInsetsTypes());
            width = bounds.width() - insets.left - insets.right;
            height = bounds.height() - insets.top - insets.bottom;
        } else {
            // Without layout-in-screen flags, the window manager applies the legacy bar/cutout layout.
            var frame = new android.graphics.Rect();
            if (root.isAttachedToWindow()) root.getWindowVisibleDisplayFrame(frame);
            if (frame.isEmpty()) manager.getDefaultDisplay().getRectSize(frame);
            width = frame.width();
            height = frame.height();
        }
        int bannerWidth = Math.max(1, Math.min(dp(root.getContext(), BANNER_WIDTH_DP), width));
        // Params offsets are relative to the fitted frame, not raw screen coordinates.
        int x = Math.max(0, Math.min(width - bannerWidth, preferredX));
        int y = Math.max(0, Math.min(height - root.getHeight(), preferredY));
        if (params.width == bannerWidth && params.x == x && params.y == y) return;
        params.width = bannerWidth;
        params.x = x;
        params.y = y;
        relayout();
    }

    private static int safeInsetsTypes() {
        return WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout();
    }

    private static void relayout() {
        if (root != null && root.isAttachedToWindow()) {
            try { manager.updateViewLayout(root, params); }
            catch (IllegalArgumentException detached) { hide(); }
        }
    }

    static void passGestures(boolean passThrough) {
        if (params == null) return;
        params.flags = FLAGS | (passThrough || finished ? WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE : 0);
        relayout();
    }

    static void setPauseError(boolean error) { pauseError = error; }

    static void update() {
        if (root == null) return;
        boolean batch = PickupBatchFlow.active();
        boolean batchWait = batch && (PickupBatchFlow.awaitingUserOrResult() || PickupBatchFlow.succeeded());
        boolean review = batch && PickupBatchFlow.review();
        boolean paused = PickupFlow.paused() || review;
        if (paused != wasPaused) collapsed = !paused;
        wasPaused = paused;
        int count = finished || batchWait ? 7 : PickupFlow.completed();
        int percent = Math.round(count * 100f / 7);
        int color = finished || batch && PickupBatchFlow.succeeded() && !review ? 0xFF15803D
                : batchWait && !review ? 0xFFB45309 : paused ? (pauseError ? 0xFFB91C1C : 0xFFB45309) : 0xFF1D4ED8;
        int icon = finished ? R.drawable.ui_check : paused ? R.drawable.ui_warning : R.drawable.ui_activity_line;
        String label = finished ? "자동 입력 완료" : batchWait
                ? (PickupBatchFlow.succeeded() ? "접수 성공" : PickupBatchFlow.submitLabel())
                : paused
                ? (pauseError ? "오류 · " : "일시정지 · ") + PickupFlow.stageLabel() : PickupFlow.stageLabel();
        header.setText((batch ? PickupBatchFlow.banner() + "\n" : "") + label + "\n입력 " + count + "/7 · " + percent + "%"
                + (finished ? " · 접수 대기" : ""));
        header.setTextColor(color);
        var drawable = root.getContext().getDrawable(icon).mutate();
        drawable.setTint(color);
        int size = dp(root.getContext(), 16);
        drawable.setBounds(0, 0, size, size);
        header.setCompoundDrawables(drawable, null, null, null);
        gauge.setProgressTintList(ColorStateList.valueOf(color));
        gauge.setProgress(percent, !finished);
        message.setText(batch && (batchWait || review) ? PickupBatchFlow.reason() : PickupFlow.status());
        message.setVisibility(collapsed || finished ? View.GONE : View.VISIBLE);
        controls.setVisibility(collapsed || finished ? View.GONE : View.VISIBLE);
        pause.setText(paused ? "재개" : "일시정지");
        skip.setVisibility(!collapsed && PickupBatchFlow.maySkip() ? View.VISIBLE : View.GONE);
    }

    static void complete() {
        if (root == null) return;
        finished = true;
        passGestures(true);
        update();
        MAIN.removeCallbacks(DISMISS);
        MAIN.postDelayed(DISMISS, 2_000);
    }

    static void editOpacity(Activity activity) {
        var layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(activity, 20);
        layout.setPadding(pad, pad, pad, 0);
        var label = new TextView(activity);
        var slider = new SeekBar(activity);
        slider.setMax(50);
        slider.setProgress(settings(activity).getInt("opacity", 75) - 50);
        label.setText((slider.getProgress() + 50) + "%");
        layout.addView(label);
        layout.addView(slider, new LinearLayout.LayoutParams(-1, dp(activity, 48)));
        slider.setContentDescription("진행 배너 배경 불투명도");
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                label.setText((progress + 50) + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        new AlertDialog.Builder(activity).setTitle("진행 배너 불투명도").setView(layout)
                .setNegativeButton("취소", null).setPositiveButton("저장", (dialog, which) -> {
                    settings(activity).edit().putInt("opacity", slider.getProgress() + 50).apply();
                    applyOpacity();
                }).show();
    }

    private static android.content.SharedPreferences settings(Context context) {
        return context.getSharedPreferences("pickup_flow_overlay", Context.MODE_PRIVATE);
    }

    private static void applyOpacity() {
        if (root == null) return;
        int opacity = settings(root.getContext()).getInt("opacity", 75);
        var background = new GradientDrawable();
        background.setColor((Math.round(opacity * 255f / 100) << 24) | 0xFFFFFF);
        background.setCornerRadius(dp(root.getContext(), 12));
        root.setBackground(background);
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static void hide() {
        MAIN.removeCallbacks(DISMISS);
        if (displayManager != null) {
            displayManager.unregisterDisplayListener(DISPLAY_CHANGES);
            displayManager = null;
        }
        if (manager != null && root != null) {
            try { manager.removeViewImmediate(root); }
            catch (IllegalArgumentException alreadyDetached) { /* The system removed the service window. */ }
        }
        root = controls = null;
        header = message = null;
        pause = skip = null;
        gauge = null;
        params = null;
        manager = null;
        finished = false;
    }

    private PickupFlowOverlay() {}
}
