package org.delivery.overlaytest;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

final class DashboardSheet extends Dialog {
    static final int BLUE = 0xFF2563EB, RED = 0xFFC8202C;
    final DashboardUi ui;
    final LinearLayout body;
    final ScrollView scroll;
    private final LinearLayout panel;
    private final TextView handle;
    private Runnable save = () -> {};
    private java.util.function.BooleanSupplier dirty = () -> false;
    private float dragStart;

    DashboardSheet(DashboardUi ui, String title, int icon, int tint) {
        super(ui.activity);
        this.ui = ui;
        setOwnerActivity(ui.activity);
        getWindow().requestFeature(android.view.Window.FEATURE_NO_TITLE);
        getWindow().setFlags(ui.activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE);
        setCanceledOnTouchOutside(false);
        panel = column();
        panel.setFocusableInTouchMode(true);
        panel.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8));
        setContentView(panel);
        handle = new TextView(ui.activity);
        handle.setBackground(ui.shape(ui.outline, 3, false));
        var grab = new LinearLayout.LayoutParams(ui.dp(32), ui.dp(4));
        grab.gravity = Gravity.CENTER_HORIZONTAL;
        grab.bottomMargin = ui.dp(6);
        panel.addView(handle, grab);
        LinearLayout header = new LinearLayout(ui.activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(header);
        TextView heading = text(title, 20);
        heading.setTypeface(null, Typeface.BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        heading.setCompoundDrawablePadding(ui.dp(10));
        heading.setCompoundDrawablesRelative(ui.smallIcon(icon, tint, 24), null, null, null);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        Button close = button("", ui.ink, ui.surface, this::requestClose);
        close.setContentDescription("닫기");
        close.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        close.setCompoundDrawablesRelative(ui.smallIcon(R.drawable.ui_close, ui.ink, 24), null, null, null);
        header.addView(close, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        header.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                dragStart = event.getRawY();
                return true;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_UP && event.getRawY() - dragStart > ui.dp(72)) requestClose();
            return true;
        });
        scroll = new ScrollView(ui.activity);
        scroll.setFillViewport(false);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        body = column();
        body.setPadding(0, ui.dp(8), 0, ui.dp(12));
        scroll.addView(body);
        Button complete = button("수정 완료", Color.WHITE, DashboardUi.NAVY, () -> save.run());
        panel.addView(complete, new LinearLayout.LayoutParams(-1, -2));
        panel.requestFocus();
    }

    void open(Runnable save, java.util.function.BooleanSupplier dirty) {
        this.save = save;
        this.dirty = dirty;
        var configuration = ui.activity.getResources().getConfiguration();
        boolean full = configuration.screenHeightDp < 580 || configuration.fontScale >= 1.25f;
        handle.setVisibility(full ? View.GONE : View.VISIBLE);
        GradientDrawable shape = ui.shape(ui.surface, 0, false);
        int corner = full ? 0 : ui.dp(24);
        shape.setCornerRadii(new float[]{corner, corner, corner, corner, 0, 0, 0, 0});
        panel.setBackground(shape);
        var window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        window.setNavigationBarColor(ui.surface);
        show();
        int height = full ? -1 : Math.round(ui.dp(configuration.screenHeightDp) * .88f);
        window.setLayout(-1, height);
        if (!full) {
            panel.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                android.graphics.Rect visible = new android.graphics.Rect();
                panel.getWindowVisibleDisplayFrame(visible);
                int target = Math.min(height, visible.height());
                if (target > 0 && window.getAttributes().height != target) window.setLayout(-1, target);
            });
        }
    }

    @Override public void onBackPressed() { requestClose(); }

    void requestClose() {
        if (!dirty.getAsBoolean()) { dismiss(); return; }
        new AlertDialog.Builder(ui.activity).setTitle("변경 내용을 저장할까요?")
                .setNegativeButton("계속 편집", null).setNeutralButton("저장 안 함", (d, w) -> dismiss())
                .setPositiveButton("저장", (d, w) -> save.run()).show();
    }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(ui.activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    TextView text(String value, int size) {
        TextView label = new TextView(ui.activity);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(ui.ink);
        return label;
    }

    Button button(String value, int ink, int fill, Runnable click) {
        Button view = new Button(ui.activity);
        view.setText(value);
        ui.action(view, ink, fill, false);
        view.setOnClickListener(v -> click.run());
        return view;
    }

    LinearLayout group(LinearLayout parent) {
        LinearLayout group = column();
        var slot = new LinearLayout.LayoutParams(-1, -2);
        slot.bottomMargin = ui.dp(12);
        parent.addView(group, slot);
        return group;
    }

    TextView caption(LinearLayout group, String title, boolean required, String provenance) {
        LinearLayout row = new LinearLayout(ui.activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, ui.dp(5));
        group.addView(row);
        TextView label = text(title + (required ? " *" : ""), 14);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(label, new LinearLayout.LayoutParams(-2, -2));
        TextView state = text(provenance, 12);
        state.setTextColor(ui.muted);
        state.setPadding(ui.dp(8), 0, 0, 0);
        row.addView(state, new LinearLayout.LayoutParams(0, -2, 1));
        return state;
    }

    EditText input(LinearLayout group, String title, int type, int lines) {
        EditText input = new EditText(ui.activity);
        input.setSingleLine(lines == 1);
        input.setInputType(type);
        input.setMinLines(lines);
        input.setSaveEnabled(false);
        input.setTextSize(16);
        input.setTextColor(ui.ink);
        input.setMinHeight(ui.dp(52));
        input.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8));
        input.setContentDescription(title);
        input.setOnFocusChangeListener((view, focused) -> outline(input, Boolean.TRUE.equals(input.getTag())));
        outline(input, false);
        group.addView(input, new LinearLayout.LayoutParams(-1, -2));
        return input;
    }

    void outline(EditText input, boolean error) {
        input.setTag(error);
        var shape = ui.shape(ui.surface == Color.WHITE ? 0xFFF5F7FA : ui.tonal, 12, false);
        shape.setStroke(ui.dp(error || input.hasFocus() ? 2 : 1), error ? RED
                : input.hasFocus() ? BLUE : ui.surface == Color.WHITE ? 0xFFDDE3EA : ui.outline);
        input.setBackground(shape);
    }

    void suffix(EditText input, String value) {
        LinearLayout group = (LinearLayout) input.getParent();
        int position = group.indexOfChild(input);
        group.removeView(input);
        var frame = new android.widget.FrameLayout(ui.activity);
        group.addView(frame, position, new LinearLayout.LayoutParams(-1, -2));
        input.setPaddingRelative(ui.dp(12), ui.dp(8), ui.dp(52), ui.dp(8));
        frame.addView(input, new android.widget.FrameLayout.LayoutParams(-1, -2));
        TextView unit = text(value, 14);
        unit.setTextColor(ui.muted);
        unit.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        var slot = new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL);
        slot.setMarginEnd(ui.dp(12));
        frame.addView(unit, slot);
    }

    android.widget.Switch toggle(LinearLayout group, String title, int icon, boolean enabled) {
        var control = new android.widget.Switch(ui.activity);
        control.setText(title);
        control.setTextColor(ui.ink);
        control.setTextSize(15);
        control.setMinHeight(ui.dp(48));
        control.setCompoundDrawablePadding(ui.dp(10));
        control.setCompoundDrawablesRelative(ui.smallIcon(icon, ui.muted, 20), null, null, null);
        int[][] states = {{android.R.attr.state_checked}, {}};
        control.setThumbTintList(new ColorStateList(states, new int[]{0xFF15803D, 0xFF64748B}));
        control.setTrackTintList(new ColorStateList(states, new int[]{0xFF86EFAC, 0xFFCBD5E1}));
        control.setChecked(enabled);
        group.addView(control, new LinearLayout.LayoutParams(-1, -2));
        return control;
    }
}
