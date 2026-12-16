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

    void subpageHeader(LinearLayout page, String title) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        Button back = new Button(activity);
        action(back, ink, surface, true);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setCompoundDrawablesRelativeWithIntrinsicBounds(icon(R.drawable.ui_back, ink), null, null, null);
        back.setContentDescription("뒤로");
        back.setOnClickListener(view -> activity.finish());
        row.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView heading = new TextView(activity);
        heading.setText(title);
        heading.setTextSize(22);
        heading.setTextColor(ink);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        heading.setPadding(dp(12), 0, 0, 0);
        row.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(row);
    }
}
