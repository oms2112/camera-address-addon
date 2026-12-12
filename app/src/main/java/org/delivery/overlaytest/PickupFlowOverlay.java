package org.delivery.overlaytest;

import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

final class PickupFlowOverlay {
    private static WindowManager manager;
    private static WindowManager.LayoutParams params;
    private static LinearLayout root, controls;
    private static TextView header, message;
    private static Button pause;
    private static boolean collapsed;

    static boolean show() {
        if (root != null) return true;
        var service = DeliveryService.current;
        if (service == null) return false;
        manager = service.getSystemService(WindowManager.class);
        if (manager == null) return false;
        float density = service.getResources().getDisplayMetrics().density;
        root = new LinearLayout(service);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(8 * density);
        root.setPadding(pad, 0, pad, pad);
        var background = new GradientDrawable();
        background.setColor(0xFF152634);
        background.setCornerRadius(16 * density);
        root.setBackground(background);
        header = new TextView(service);
        header.setTextColor(0xFF6EE7B7);
        header.setTextSize(14);
        header.setMinHeight(Math.round(48 * density));
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setOnClickListener(view -> {
            collapsed = !collapsed;
            update();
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
                        moving |= Math.abs(dx) + Math.abs(dy) > 8 * density;
                        if (moving && manager != null && root != null) {
                            var screen = service.getResources().getDisplayMetrics();
                            params.x = Math.max(0, Math.min(screen.widthPixels - root.getWidth(), originX + Math.round(dx)));
                            params.y = Math.max(0, Math.min(screen.heightPixels - root.getHeight(), originY + Math.round(dy)));
                            try { manager.updateViewLayout(root, params); }
                            catch (IllegalArgumentException detached) { hide(); }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moving) view.performClick();
                        return true;
                    default: return true;
                }
            }
        });
        root.addView(header);
        message = new TextView(service);
        message.setTextColor(0xFFE0E8EF);
        message.setTextSize(13);
        root.addView(message);
        controls = new LinearLayout(service);
        pause = new Button(service);
        pause.setText("일시정지");
        pause.setOnClickListener(view -> {
            if (PickupFlow.paused()) PickupFlow.resume();
            else PickupFlow.pause("기사님이 일시정지했습니다. 같은 화면에서 재개하세요.");
        });
        Button stop = new Button(service);
        stop.setText("중단");
        stop.setOnClickListener(view -> PickupFlow.stop());
        controls.addView(pause, new LinearLayout.LayoutParams(0, -2, 1));
        controls.addView(stop, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(controls);
        params = new WindowManager.LayoutParams(Math.round(240 * density), -2,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = Math.round(12 * density);
        params.y = Math.round(92 * density);
        collapsed = true;
        update();
        try {
            manager.addView(root, params);
            return true;
        } catch (RuntimeException unavailable) {
            hide();
            return false;
        }
    }

    static void update() {
        if (root == null) return;
        header.setText(PickupFlow.stageLabel() + "  " + PickupFlow.completed() + "/7 · "
                + Math.round(PickupFlow.completed() * 100f / 7) + "%  " + (collapsed ? "펼치기" : "접기"));
        if (PickupFlow.paused()) collapsed = false;
        message.setText(PickupFlow.status());
        message.setVisibility(collapsed ? View.GONE : View.VISIBLE);
        controls.setVisibility(collapsed ? View.GONE : View.VISIBLE);
        pause.setText(PickupFlow.paused() ? "재개" : "일시정지");
    }

    static void hide() {
        if (manager != null && root != null) {
            try { manager.removeViewImmediate(root); }
            catch (IllegalArgumentException alreadyDetached) { /* The system removed the service window. */ }
        }
        root = controls = null;
        header = message = null;
        pause = null;
        params = null;
        manager = null;
    }

    private PickupFlowOverlay() {}
}
