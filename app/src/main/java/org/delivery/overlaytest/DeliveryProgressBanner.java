package org.delivery.overlaytest;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Non-modal overlay restricted to the gap between the card strip and the footer. */
final class DeliveryProgressBanner {
    private static final int INK = 0xFF152634, MUTED = 0xFF425563, RED = 0xFFC8202C;
    private final Context context;
    private final WindowManager manager;
    private LinearLayout window, header;
    private ScrollView scroll;
    private TextView compact, detail;
    private ImageView arrow;
    private Gauge gauge;
    private WindowManager.LayoutParams params;
    private DeliveryProgressReader.Box safe, position;
    private DeliveryProgressText.Banner data;
    private Integer x, y;
    private boolean expanded;
    private boolean installed;

    DeliveryProgressBanner(Context context) {
        this.context = context;
        manager = context.getSystemService(WindowManager.class);
    }

    void show(DeliveryProgressText.Banner data, DeliveryProgressReader.Box viewport, int cardBottom, int controlsTop) {
        safe = DeliveryProgressPlacement.safe(viewport, cardBottom, controlsTop, dp(6));
        if (safe == null || safe.height() < dp(48) || safe.width() < dp(130)) { hide(); return; }
        this.data = data;
        if (window == null) makeView();
        apply();
    }

    void hide() {
        safe = null;
        position = null;
        data = null;
        if (window != null) {
            window.setVisibility(View.GONE);
            try { if (installed) manager.removeViewImmediate(window); }
            catch (RuntimeException ignored) { /* Hidden view does not receive touches. */ }
            window = null;
            installed = false;
        }
    }

    private void makeView() {
        window = new LinearLayout(context);
        window.setOrientation(LinearLayout.VERTICAL);
        var shape = new GradientDrawable();
        shape.setColor(0xEEFFFFFF);
        shape.setCornerRadius(dp(16));
        shape.setStroke(dp(1), 0xFFDDE3EA);
        window.setBackground(shape);
        window.setElevation(dp(3));
        header = new LinearLayout(context);
        header.setPadding(dp(12), 0, dp(10), 0);
        header.setGravity(Gravity.CENTER_VERTICAL);
        window.addView(header, new LinearLayout.LayoutParams(-1, dp(48)));
        gauge = new Gauge();
        header.addView(gauge, new LinearLayout.LayoutParams(dp(20), dp(20)));
        compact = label(14, INK);
        compact.setPadding(dp(8), 0, dp(6), 0);
        compact.setTypeface(null, android.graphics.Typeface.BOLD);
        compact.setSingleLine(true);
        compact.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(compact, new LinearLayout.LayoutParams(0, -2, 1));
        arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.ui_chevron);
        arrow.setColorFilter(INK);
        header.addView(arrow, new LinearLayout.LayoutParams(dp(18), dp(18)));
        header.setOnClickListener(view -> {
            expanded = !expanded;
            apply();
        });
        header.setOnTouchListener(new View.OnTouchListener() {
            float startX, startY;
            int left, top;
            boolean dragging;
            @Override public boolean onTouch(View view, MotionEvent event) {
                if (position == null) return false;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = event.getRawX();
                        startY = event.getRawY();
                        left = position.left();
                        top = position.top();
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - startX, dy = event.getRawY() - startY;
                        int slop = ViewConfiguration.get(context).getScaledTouchSlop();
                        dragging |= Math.abs(dx) > slop || Math.abs(dy) > slop;
                        if (dragging) {
                            x = left + Math.round(dx);
                            y = top + Math.round(dy);
                            apply();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragging) view.performClick();
                        return true;
                    case MotionEvent.ACTION_CANCEL: return true;
                    default: return false;
                }
            }
        });
        scroll = new ScrollView(context);
        scroll.setFillViewport(false);
        detail = label(13, MUTED);
        detail.setPadding(dp(14), 0, dp(14), dp(12));
        detail.setLineSpacing(dp(3), 1f);
        scroll.addView(detail);
        window.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        params = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 30) {
            params.setFitInsetsTypes(0);
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
    }

    private void apply() {
        if (window == null || safe == null || data == null) return;
        int width = Math.min(safe.width(), dp(expanded ? 326 : data.compact().contains("일시정지") ? 218 : 146));
        boolean showDetails = expanded && safe.height() >= dp(78);
        compact.setText(data.compact());
        header.setContentDescription(data.compact() + (showDetails ? " · 배너 접기" : " · 배너 펼치기"));
        arrow.setRotation(showDetails ? 180 : 0);
        gauge.value = data.gauge();
        gauge.invalidate();
        scroll.setVisibility(showDetails ? View.VISIBLE : View.GONE);
        detail.setText(String.join("\n", data.details()));
        detail.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = dp(48);
        if (showDetails) {
            int visible = Math.min(detail.getMeasuredHeight(), safe.height() - height);
            scroll.getLayoutParams().height = visible;
            height += visible;
        }
        var target = DeliveryProgressPlacement.place(safe, width, height, x, y);
        if (target == null) { hide(); return; }
        if (target.equals(position) && installed) return;
        position = target;
        params.x = target.left();
        params.y = target.top();
        params.width = target.width();
        params.height = target.height();
        try {
            if (installed) manager.updateViewLayout(window, params);
            else { manager.addView(window, params); installed = true; }
        } catch (RuntimeException failed) { hide(); }
    }

    private TextView label(int size, int color) {
        TextView value = new TextView(context);
        value.setTextSize(size);
        value.setTextColor(color);
        return value;
    }

    private int dp(int n) { return Math.round(n * context.getResources().getDisplayMetrics().density); }

    private final class Gauge extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Double value;
        Gauge() { super(context); }
        @Override protected void onDraw(Canvas canvas) {
            float inset = dp(2);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(0xFFD6E0E6);
            canvas.drawOval(inset, inset, getWidth() - inset, getHeight() - inset, paint);
            if (value == null) return;
            paint.setColor(RED);
            canvas.drawArc(inset, inset, getWidth() - inset, getHeight() - inset, -90,
                    (float)(360 * Math.max(0, Math.min(1, value))), false, paint);
        }
    }
}
