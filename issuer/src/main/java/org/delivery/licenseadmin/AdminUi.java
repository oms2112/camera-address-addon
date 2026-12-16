package org.delivery.licenseadmin;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Shared look of the administrator screens, following the delivery app's design system. */
final class AdminUi {
    static final int BACKGROUND = 0xfff7f8fa, BORDER = 0xffe5e7eb, INK = 0xff152634;
    static final int MUTED = 0xff5d6877, RED = 0xffc8202c, GREEN = 0xff15803d, WHITE = Color.WHITE;
    static final int BLUE = 0xff2563eb, ORANGE = 0xffad500b, SELECTED = 0xffeaf1ff;
    static final int PRIMARY = 0, SECONDARY = 1, DANGER = 2;
    private final Activity activity;

    AdminUi(Activity activity) { this.activity = activity; }

    int dp(int value) { return Math.round(value*activity.getResources().getDisplayMetrics().density); }

    LinearLayout column() {
        var column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    LinearLayout row() {
        var row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    void add(LinearLayout parent,View child,int margin) {
        var params = new LinearLayout.LayoutParams(-1,-2);
        params.topMargin = dp(margin);
        parent.addView(child,params);
    }

    GradientDrawable shape(int color,int stroke) {
        var shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(12));
        if (stroke != 0) shape.setStroke(dp(1),stroke);
        return shape;
    }

    TextView text(LinearLayout parent,String value,int size,int color) {
        var label = new TextView(activity);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        if (parent != null) add(parent,label,5);
        return label;
    }

    TextView heading(LinearLayout parent,String value,int size) {
        var heading = text(parent,value,size,INK);
        heading.setTypeface(null,Typeface.BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        return heading;
    }

    /** Small bold title above a group of controls. */
    TextView section(LinearLayout parent,String value) {
        var title = heading(null,value,15);
        title.setTextColor(MUTED);
        add(parent,title,14);
        return title;
    }

    LinearLayout card(LinearLayout parent) {
        var card = column();
        card.setPadding(dp(16),dp(14),dp(16),dp(14));
        card.setBackground(shape(WHITE,BORDER));
        add(parent,card,12);
        return card;
    }

    EditText field(LinearLayout parent,String name,int inputType) {
        var view = new EditText(activity);
        view.setId(View.generateViewId());
        TextView label = text(parent,name,14,INK);
        label.setLabelFor(view.getId());
        view.setSingleLine(true);
        view.setInputType(inputType);
        view.setTextColor(INK);
        view.setHintTextColor(MUTED);
        view.setTextSize(15);
        view.setMinHeight(dp(48));
        view.setPadding(dp(12),dp(6),dp(12),dp(6));
        view.setBackground(shape(BACKGROUND,BORDER));
        add(parent,view,4);
        return view;
    }

    Button button(LinearLayout parent,String label,int kind,View.OnClickListener click) {
        var button = new Button(activity);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(15);
        button.setStateListAnimator(null);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        style(button,kind);
        button.setOnClickListener(click);
        if (parent != null) add(parent,button,8);
        return button;
    }

    void style(Button button,int kind) {
        button.setTextColor(kind == PRIMARY ? WHITE : kind == DANGER ? RED : BLUE);
        button.setTypeface(null,kind == PRIMARY ? Typeface.BOLD : Typeface.NORMAL);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33253043),
                kind == PRIMARY ? shape(BLUE,0) : shape(WHITE,kind == DANGER ? 0xfffecaca : BORDER),null));
    }

    /** Borderless text button for the header, such as 로그아웃. */
    Button link(String label,int color,View.OnClickListener click) {
        var button = new Button(activity);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(15);
        button.setTextColor(color);
        button.setStateListAnimator(null);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(10),0,dp(10),0);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22253043),null,shape(WHITE,0)));
        button.setOnClickListener(click);
        return button;
    }

    /** Page title with an optional text action on the right. */
    LinearLayout header(LinearLayout parent,String title) {
        var header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        add(parent,header,0);
        var heading = heading(null,title,20);
        header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        return header;
    }

    /** Two tabs of the administrator: online passes and offline codes. */
    void tabs(LinearLayout parent,boolean online,Runnable openOnline,Runnable openOffline) {
        var tabs = row();
        add(parent,tabs,8);
        tab(tabs,"온라인 이용권 관리",online,openOnline,true);
        tab(tabs,"오프라인 코드 관리",!online,openOffline,false);
    }

    private void tab(LinearLayout tabs,String label,boolean selected,Runnable open,boolean first) {
        var tab = new Button(activity);
        tab.setAllCaps(false);
        tab.setText(label);
        tab.setTextSize(15);
        tab.setStateListAnimator(null);
        tab.setMinHeight(dp(48));
        tab.setMinimumHeight(dp(48));
        tab.setTextColor(selected ? BLUE : MUTED);
        tab.setTypeface(null,selected ? Typeface.BOLD : Typeface.NORMAL);
        tab.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22253043),
                shape(selected ? SELECTED : 0xfff0f2f5,0),null));
        tab.setSelected(selected);
        tab.setContentDescription(label+(selected ? " · 선택됨" : ""));
        tab.setOnClickListener(view -> { if (!selected) open.run(); });
        var params = new LinearLayout.LayoutParams(0,-2,1);
        if (first) params.rightMargin = dp(6);
        tabs.addView(tab,params);
    }

    /** One row of quick-value chips that set a number field and show which value it holds. */
    void chips(LinearLayout parent,EditText field,String[] values,String suffix) {
        var line = row();
        add(parent,line,8);
        var buttons = new Button[values.length];
        for (int i=0;i<values.length;i++) {
            String value = values[i];
            var chip = new Button(activity);
            chip.setAllCaps(false);
            chip.setText(suffix+value+"일");
            chip.setTextSize(14);
            chip.setStateListAnimator(null);
            chip.setMinHeight(dp(48));
            chip.setMinimumHeight(dp(48));
            chip.setMinWidth(0);
            chip.setMinimumWidth(0);
            chip.setPadding(0,0,0,0);
            chip.setOnClickListener(view -> { field.setText(value); field.setSelection(field.length()); });
            buttons[i] = chip;
            var params = new LinearLayout.LayoutParams(0,-2,1);
            if (i<values.length-1) params.rightMargin = dp(6);
            line.addView(chip,params);
        }
        Runnable refresh = () -> {
            String current = field.getText().toString().strip();
            for (int i=0;i<values.length;i++) {
                boolean on = values[i].equals(current);
                buttons[i].setTextColor(on ? BLUE : INK);
                buttons[i].setTypeface(null,on ? Typeface.BOLD : Typeface.NORMAL);
                buttons[i].setSelected(on);
                buttons[i].setBackground(new RippleDrawable(ColorStateList.valueOf(0x22253043),
                        shape(on ? SELECTED : WHITE,on ? BLUE : BORDER),null));
            }
        };
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) {}
            @Override public void afterTextChanged(Editable s) { refresh.run(); }
        });
        refresh.run();
    }

    /** Two buttons side by side. */
    LinearLayout pair(LinearLayout parent,Button left,Button right) {
        var line = row();
        add(parent,line,8);
        var first = new LinearLayout.LayoutParams(0,-2,1);
        first.rightMargin = dp(6);
        line.addView(left,first);
        line.addView(right,new LinearLayout.LayoutParams(0,-2,1));
        return line;
    }

    /** Green when on and grey when off, as in the delivery app. */
    Switch toggle(Switch control) {
        int[][] states = {{android.R.attr.state_checked},{}};
        control.setThumbTintList(new ColorStateList(states,new int[]{GREEN,0xff64748b}));
        control.setTrackTintList(new ColorStateList(states,new int[]{0xff86efac,0xffcbd5e1}));
        control.setTextColor(INK);
        control.setTextSize(15);
        control.setMinHeight(dp(48));
        return control;
    }
}
