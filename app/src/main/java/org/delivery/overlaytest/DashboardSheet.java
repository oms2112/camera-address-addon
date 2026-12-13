package org.delivery.overlaytest;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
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
    private final LinearLayout footer;
    private final Button cancel, complete;
    private Runnable save = () -> {};
    private java.util.function.BooleanSupplier dirty = () -> false;

    DashboardSheet(DashboardUi ui, String title, int icon, int tint) {
        this(ui, title, icon, tint, "수정 완료");
    }

    DashboardSheet(DashboardUi ui, String title, int icon, int tint, String completeLabel) {
        super(ui.activity);
        this.ui = ui;
        setOwnerActivity(ui.activity);
        getWindow().requestFeature(android.view.Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(false);
        panel = column();
        panel.setFocusableInTouchMode(true);
        panel.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8));
        setContentView(panel);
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
        scroll = new ScrollView(ui.activity);
        scroll.setFillViewport(false);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        body = column();
        body.setPadding(0, ui.dp(8), 0, ui.dp(12));
        scroll.addView(body);
        footer = new LinearLayout(ui.activity);
        footer.setPadding(0, ui.dp(6), 0, 0);
        panel.addView(footer);
        cancel = button("취소", ui.ink, ui.tonal, this::requestClose);
        var cancelSize = new LinearLayout.LayoutParams(0, -2, 1);
        cancelSize.setMarginEnd(ui.dp(8));
        footer.addView(cancel, cancelSize);
        complete = button(completeLabel, Color.WHITE, DashboardUi.NAVY, () -> save.run());
        footer.addView(complete, new LinearLayout.LayoutParams(0, -2, 2));
        panel.requestFocus();
    }

    Button configureFooter(String secondaryLabel, Runnable secondary, int primaryFill, View summary) {
        cancel.setText(secondaryLabel);
        cancel.setOnClickListener(view -> secondary.run());
        ui.action(complete, Color.WHITE, primaryFill, false);
        panel.addView(summary, panel.indexOfChild(footer), new LinearLayout.LayoutParams(-1, -2));
        return complete;
    }

    void open(Runnable save, java.util.function.BooleanSupplier dirty) {
        this.save = save;
        this.dirty = dirty;
        panel.setBackgroundColor(ui.surface);
        var window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(ui.surface));
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        window.setStatusBarColor(ui.surface);
        window.setNavigationBarColor(ui.surface);
        window.getDecorView().setSystemUiVisibility(ui.activity.getWindow().getDecorView().getSystemUiVisibility());
        show();
        window.setLayout(-1, -1);
    }

    void openCompact(Runnable save, EditText focused, boolean immediate) {
        this.save = save;
        footer.setVisibility(immediate ? View.GONE : View.VISIBLE);
        panel.setBackground(ui.shape(ui.surface, 16, false));
        panel.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(12));
        scroll.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        var window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.CENTER);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | (focused == null ? WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                : WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE));
        if (focused != null) {
            focused.requestFocus();
            focused.setSelection(focused.length());
        }
        show();
        int width = Math.min(ui.activity.getResources().getDisplayMetrics().widthPixels - ui.dp(32), ui.dp(420));
        window.setLayout(width, -2);
        if (focused != null) {
            focused.postDelayed(() -> {
                if (!isShowing()) return;
                var keyboard = ui.activity.getSystemService(android.view.inputmethod.InputMethodManager.class);
                if (keyboard != null) keyboard.showSoftInput(focused, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }, 180);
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
