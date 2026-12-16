package org.delivery.overlaytest;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

final class DashboardUi {
    static final int NAVY = 0xFF152634;
    static final int GREEN = 0xFF22C55E;
    static final int ON_NAVY = 0xFFE0E8EF;
    final Activity activity;
    final int background, surface, ink, muted, outline, tonal, accent, info, warning;

    DashboardUi(Activity activity) {
        this.activity = activity;
        background = activity.getColor(R.color.dashboard_background);
        surface = activity.getColor(R.color.dashboard_surface);
        ink = activity.getColor(R.color.dashboard_ink);
        muted = activity.getColor(R.color.dashboard_muted);
        outline = activity.getColor(R.color.dashboard_outline);
        tonal = activity.getColor(R.color.dashboard_tonal);
        accent = activity.getColor(R.color.dashboard_accent);
        info = activity.getColor(R.color.dashboard_info);
        warning = activity.getColor(R.color.dashboard_warning);
        boolean night = (activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        activity.getWindow().setStatusBarColor(background);
        activity.getWindow().setNavigationBarColor(background);
        activity.getWindow().getDecorView().setSystemUiVisibility(night ? 0
                : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    int dp(int size) {
        return Math.round(size * activity.getResources().getDisplayMetrics().density);
    }

    GradientDrawable shape(int color, int radius, boolean outlined) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (outlined) shape.setStroke(dp(1), outline);
        return shape;
    }

    Drawable icon(int resource, int tint) {
        Drawable icon = activity.getDrawable(resource).mutate();
        icon.setTint(tint);
        return icon;
    }

    Drawable smallIcon(int resource, int tint, int size) {
        Drawable drawable = icon(resource, tint);
        drawable.setBounds(0, 0, dp(size), dp(size));
        return drawable;
    }

    void input(EditText field) {
        field.setTextSize(16);
        field.setTextColor(ink);
        field.setHintTextColor(muted);
        field.setMinHeight(dp(48));
        field.setBackgroundTintList(new ColorStateList(
                new int[][] {{android.R.attr.state_focused}, {}}, new int[] {accent, outline}));
    }

    LinearLayout dialogField(EditText field) {
        input(field);
        LinearLayout container = new LinearLayout(activity);
        container.setPadding(dp(24), dp(4), dp(24), dp(4));
        container.addView(field, new LinearLayout.LayoutParams(-1, -2));
        return container;
    }

    void action(Button button, int foreground, int fill, boolean outlined) {
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(foreground);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinimumWidth(0);
        button.setMinWidth(0);
        button.setPadding(dp(12), dp(8), dp(12), dp(8));
        button.setStateListAnimator(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(foreground & 0x00FFFFFF | 0x22000000),
                shape(fill, 16, outlined), shape(Color.WHITE, 16, false)));
    }

    /** On and off states use the design-system green and grey, never the brand red. */
    void toggle(android.widget.Switch control) {
        int[][] states = {{android.R.attr.state_checked}, {}};
        control.setThumbTintList(new ColorStateList(states, new int[]{0xFF15803D, 0xFF64748B}));
        control.setTrackTintList(new ColorStateList(states, new int[]{0xFF86EFAC, 0xFFCBD5E1}));
        control.setTextColor(ink);
        control.setMinHeight(dp(48));
    }

    /** A setting that opens a picker: its name, the current value below it, and a trailing chevron. */
    void choice(Button button) {
        action(button, ink, surface, true);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setPadding(dp(14), dp(8), dp(12), dp(8));
        button.setCompoundDrawablePadding(dp(8));
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, icon(R.drawable.ui_chevron_right, muted), null);
    }

    void setChoice(Button button, String title, String value) {
        var text = new android.text.SpannableStringBuilder(title).append('\n');
        int start = text.length();
        text.append(value);
        text.setSpan(new android.text.style.ForegroundColorSpan(info), start, text.length(), 0);
        text.setSpan(new android.text.style.RelativeSizeSpan(0.93f), start, text.length(), 0);
        button.setText(text);
        button.setContentDescription(title + ", " + value);
    }

    void row(Button button, int icon, int tint) {
        action(button, ink, surface, false);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setCompoundDrawablePadding(dp(12));
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon(icon, tint), null, null, null);
    }

    void tile(LinearLayout grid, Button button, int icon, int tint, int fill) {
        action(button, ink, fill, false);
        button.setTextSize(14);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(4), dp(6), dp(4), dp(6));
        button.setCompoundDrawablePadding(dp(4));
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(null, icon(icon, tint), null, null);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
        if (grid.getChildCount() > 0) params.setMarginStart(dp(6));
        grid.addView(button, params);
    }

    // Sub-pages follow the 택배 접수 layout: a blue "뒤로" text action, a centered title, blue
    // full-width actions, bordered list cards and an illustrated empty state.

    void subpageHeader(LinearLayout page, String title) {
        pageHeader(page, title, null, 0, null);
    }

    LinearLayout pageHeader(LinearLayout page, String title, String action, int icon, Runnable run) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        Button back = headerAction(row, "뒤로", R.drawable.ui_back, activity::finish);
        back.setContentDescription("뒤로 가기");
        TextView heading = new TextView(activity);
        heading.setText(title);
        heading.setTextSize(22);
        heading.setTextColor(ink);
        heading.setGravity(Gravity.CENTER);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setMaxLines(1);
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        row.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        if (action != null) headerAction(row, action, icon, run);
        else {
            // Keeps the title centered without adding a second focusable control.
            Button balance = headerAction(row, "뒤로", R.drawable.ui_back, null);
            balance.setVisibility(View.INVISIBLE);
            balance.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        page.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private Button headerAction(LinearLayout row, String label, int icon, Runnable run) {
        Button button = new Button(activity);
        button.setText(label);
        styleAction(button, info, android.graphics.Color.TRANSPARENT, icon);
        if (run != null) button.setOnClickListener(view -> run.run());
        row.addView(button, new LinearLayout.LayoutParams(-2, -2));
        return button;
    }

    /** Full-width page action. Primary is filled blue; otherwise a bordered surface with colored text. */
    Button pageAction(LinearLayout parent, String label, int icon, boolean primary, Runnable run) {
        return pageAction(parent, label, icon, primary ? surface : info, primary ? info : surface, run);
    }

    Button pageAction(LinearLayout parent, String label, int icon, int color, int fill, Runnable run) {
        Button button = new Button(activity);
        button.setText(label);
        styleAction(button, color, fill, icon);
        if (run != null) button.setOnClickListener(view -> run.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(4), 0, dp(4));
        parent.addView(button, params);
        return button;
    }

    void styleAction(Button button, int color, int fill, int icon) {
        action(button, color, fill, false);
        button.setTextSize(15);
        button.setPadding(dp(12), dp(8), dp(12), dp(8));
        button.setCompoundDrawablePadding(dp(6));
        if (icon != 0) button.setCompoundDrawablesRelative(smallIcon(icon, color, 18), null, null, null);
        GradientDrawable shape = shape(fill, 12, false);
        if (fill == surface) shape.setStroke(dp(1), outline);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(color & 0x00FFFFFF | 0x22000000),
                shape, shape(Color.WHITE, 12, false)));
    }

    TextView listTitle(LinearLayout parent, String title) {
        TextView view = new TextView(activity);
        view.setText(title);
        view.setTextSize(17);
        view.setTextColor(ink);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setPadding(dp(2), dp(12), 0, dp(4));
        if (android.os.Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
        parent.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return view;
    }

    /** A bordered list card: a bold first line and muted detail lines. Without an action it is read-only. */
    View listItem(LinearLayout parent, String title, String detail, Runnable run) {
        var text = new android.text.SpannableStringBuilder(title);
        text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, text.length(), 0);
        if (detail != null && !detail.isEmpty()) {
            text.append('\n');
            int start = text.length();
            text.append(detail);
            text.setSpan(new android.text.style.ForegroundColorSpan(muted), start, text.length(), 0);
            text.setSpan(new android.text.style.RelativeSizeSpan(0.9f), start, text.length(), 0);
        }
        TextView view = run == null ? new TextView(activity) : new Button(activity);
        view.setAllCaps(false);
        view.setText(text);
        view.setTextSize(16);
        view.setTextColor(ink);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setLineSpacing(dp(2), 1f);
        view.setMinHeight(dp(48));
        view.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable shape = shape(surface, 12, false);
        shape.setStroke(dp(1), outline);
        if (run != null) {
            ((Button) view).setStateListAnimator(null);
            view.setCompoundDrawablePadding(dp(8));
            view.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, icon(R.drawable.ui_chevron_right, muted), null);
            view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x222563EB), shape, shape(Color.WHITE, 12, false)));
            view.setOnClickListener(v -> run.run());
        } else view.setBackground(shape);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(4), 0, dp(4));
        parent.addView(view, params);
        return view;
    }

    void emptyState(LinearLayout parent, int icon, String title, String hint) {
        var image = new android.widget.ImageView(activity);
        image.setImageDrawable(icon(icon, info));
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        var params = new LinearLayout.LayoutParams(dp(40), dp(40));
        params.gravity = Gravity.CENTER_HORIZONTAL;
        params.topMargin = dp(48);
        params.bottomMargin = dp(8);
        parent.addView(image, params);
        for (int i = 0; i < 2; i++) {
            TextView line = new TextView(activity);
            line.setText(i == 0 ? title : hint);
            line.setTextSize(i == 0 ? 16 : 14);
            line.setTextColor(i == 0 ? ink : muted);
            line.setGravity(Gravity.CENTER);
            line.setPadding(dp(16), dp(3), dp(16), dp(3));
            parent.addView(line, new LinearLayout.LayoutParams(-1, -2));
        }
    }
}
