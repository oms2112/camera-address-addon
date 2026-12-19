package org.delivery.overlaytest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** 착불 관리: 착불 parcels registered from 화물추적, their collection, and reminders. */
public final class CodLedgerActivity extends Activity {
    private static final int BACKGROUND = 0xFFF7F8FA, SURFACE = 0xFFFFFFFF, OUTLINE = 0xFFE5E7EB,
            INK = 0xFF1F2937, MUTED = 0xFF4B5563, TONAL = 0xFFF3F4F6,
            SELECTED = 0xFFEAF1FF, RECORD = 0xFF2563EB, SUCCESS = 0xFF166534, SUCCESS_TINT = 0xFFE7F6EC,
            WARNING = 0xFF9A430B, WARNING_TINT = 0xFFFFF1E6;
    private static final int ALL = 0, OPEN = 1, PAID = 2, SETTINGS = 3;
    private DashboardUi ui;
    private CodStore store;
    private int tab = OPEN;
    private String query = "";
    private ScrollView pageScroll;
    private LinearLayout listBox;
    private final SharedPreferences.OnSharedPreferenceChangeListener changed = (prefs, key) -> {
        // 착불등록 on 화물추적 saves while this screen is open.
        if (CodStore.ENTRIES.equals(key)) {
            if (listBox != null) fillList(); else render(true);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new DashboardUi(this);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        store = CodStore.get(this);
        if (state != null) {
            tab = state.getInt("tab", OPEN);
            query = state.getString("query", "");
        }
    }

    @Override protected void onStart() {
        super.onStart();
        store.preferences().registerOnSharedPreferenceChangeListener(changed);
    }

    @Override protected void onStop() {
        store.preferences().unregisterOnSharedPreferenceChangeListener(changed);
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        render(true);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("tab", tab);
        state.putString("query", query);
    }

    private void render(boolean keepScroll) {
        int scrollY = keepScroll && pageScroll != null ? pageScroll.getScrollY() : 0;
        listBox = null;
        var root = column();
        root.setBackgroundColor(BACKGROUND);
        root.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), 0);
        var header = row(root);
        var back = headerText(header, "뒤로");
        back.setContentDescription("뒤로 가기");
        back.setOnClickListener(v -> finish());
        TextView title = text(header, "착불 관리", 22, INK);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        var balance = headerText(header, "뒤로");
        balance.setVisibility(View.INVISIBLE);
        balance.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        var tabs = row(root);
        tab(tabs, "전체", tab == ALL, () -> { tab = ALL; render(false); });
        tab(tabs, "미수금", tab == OPEN, () -> { tab = OPEN; render(false); });
        tab(tabs, "수금완료", tab == PAID, () -> { tab = PAID; render(false); });
        tab(tabs, "설정", tab == SETTINGS, () -> { tab = SETTINGS; render(false); });
        var scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        var page = column();
        page.setPadding(0, 0, 0, ui.dp(16));
        scroll.addView(page);
        pageScroll = scroll;
        setContentView(root);
        if (tab == SETTINGS) settings(page);
        else ledger(page);
        if (scrollY != 0) scroll.post(() -> scroll.scrollTo(0, scrollY));
    }

    // ---- 전체 / 미수금 / 수금완료 ----

    private void ledger(LinearLayout page) {
        var search = new EditText(this);
        search.setSingleLine();
        search.setHint("고객명, 주소, 전화번호, 운송장 검색");
        search.setText(query);
        search.setTextSize(15);
        search.setTextColor(INK);
        search.setHintTextColor(MUTED);
        search.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        var field = ui.shape(SURFACE, 12, false);
        field.setStroke(ui.dp(1), OUTLINE);
        search.setBackground(field);
        search.setCompoundDrawablePadding(ui.dp(8));
        search.setCompoundDrawablesRelative(ui.smallIcon(R.drawable.ui_scan_text, MUTED, 18), null, null, null);
        var searchSize = new LinearLayout.LayoutParams(-1, ui.dp(52));
        searchSize.bottomMargin = ui.dp(10);
        page.addView(search, searchSize);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString();
                fillList();
            }
        });
        listBox = column();
        page.addView(listBox, new LinearLayout.LayoutParams(-1, -2));
        fillList();
    }

    private void fillList() {
        if (listBox == null) return;
        listBox.removeAllViews();
        LocalDate today = CodStore.today();
        int days = store.overdueDays();
        var groups = CodLedger.groups(store.entries());

        int openCount = 0, openSum = 0, lateCount = 0, lateSum = 0;
        for (var g : groups) {
            if (g.paid()) continue;
            openCount += g.entries().size();
            openSum += g.total();
            if (CodLedger.overdue(g, today, days)) { lateCount += g.entries().size(); lateSum += g.total(); }
        }
        if (tab == ALL) monthly(listBox, today);
        if (tab != PAID) {
            var summary = card(listBox);
            var line = row(summary);
            var open = new TextView(this);
            open.setText("미수금 " + openCount + "건");
            open.setTextSize(17);
            open.setTypeface(null, Typeface.BOLD);
            open.setTextColor(INK);
            line.addView(open, new LinearLayout.LayoutParams(0, -2, 1));
            var sum = new TextView(this);
            sum.setText(CodLedger.won(openSum));
            sum.setTextSize(17);
            sum.setTypeface(null, Typeface.BOLD);
            sum.setTextColor(INK);
            line.addView(sum);
            var late = text(summary, lateCount == 0 ? days + "일 넘은 미입금은 없어요."
                    : days + "일 넘은 미입금 " + lateCount + "건 · " + CodLedger.won(lateSum), 14,
                    lateCount == 0 ? MUTED : WARNING);
            if (lateCount > 0) late.setTypeface(null, Typeface.BOLD);
        }

        var shown = new ArrayList<CodLedger.Group>();
        for (var g : groups) {
            if (tab == OPEN && g.paid() || tab == PAID && !g.paid()) continue;
            if (!CodLedger.matches(g, query)) continue;
            shown.add(g);
        }
        // Unpaid oldest first, so overdue cards come to the top; paid newest collection first.
        shown.sort((a, b) -> {
            if (a.paid() != b.paid()) return a.paid() ? 1 : -1;
            if (!a.paid()) return a.oldest().compareTo(b.oldest());
            return b.first().collected().compareTo(a.first().collected());
        });
        if (shown.isEmpty()) {
            var empty = card(listBox);
            text(empty, !query.trim().isEmpty() ? "검색한 착불이 없어요."
                    : tab == PAID ? "수금한 착불이 없어요."
                    : "등록한 착불이 없어요. 스마일마스터 화물추적 화면 오른쪽 위의 착불등록을 누르면 여기에 들어와요.", 14, MUTED);
        }
        for (var g : shown) groupCard(listBox, g, today, days);
        if (tab != OPEN) {
            var note = text(listBox, "수금완료 기록은 수금일로부터 " + CodStore.KEEP_PAID_DAYS + "일이 지나면 자동으로 삭제돼요.", 12, MUTED);
            note.setGravity(Gravity.CENTER);
        }
    }

    private boolean allMonths;

    /** 월별 정산 내역: this month first, earlier months behind 지난 달 보기. */
    private void monthly(LinearLayout parent, LocalDate today) {
        var months = CodLedger.months(store.entries());
        String current = today.toString().substring(0, 7);
        var box = card(parent);
        var head = row(box);
        var title = new TextView(this);
        title.setText("월별 정산 내역");
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(INK);
        title.setCompoundDrawablePadding(ui.dp(8));
        title.setCompoundDrawablesRelative(ui.smallIcon(R.drawable.ui_activity_line, INK, 18), null, null, null);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (months.isEmpty() || !months.get(0).month().equals(current))
            months.add(0, new CodLedger.Month(current, 0, 0, 0));
        int shown = allMonths ? months.size() : 1;
        for (int i = 0; i < shown; i++) monthBox(box, months.get(i), months.get(i).month().equals(current));
        if (months.size() > 1) {
            var more = new Button(this);
            ui.action(more, RECORD, Color.TRANSPARENT, false);
            more.setText(allMonths ? "지난 달 접기" : "지난 달 보기 (" + (months.size() - 1) + ")");
            more.setTextSize(14);
            more.setOnClickListener(v -> { allMonths = !allMonths; fillList(); });
            box.addView(more, new LinearLayout.LayoutParams(-1, ui.dp(48)));
        }
    }

    private void monthBox(LinearLayout parent, CodLedger.Month month, boolean current) {
        var box = column();
        box.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(12));
        var shape = ui.shape(current ? 0xFFFFF5F5 : TONAL, 12, false);
        if (current) shape.setStroke(ui.dp(1), 0xFFB42318);
        box.setBackground(shape);
        var slot = new LinearLayout.LayoutParams(-1, -2);
        slot.topMargin = ui.dp(8);
        parent.addView(box, slot);
        var head = row(box);
        var label = new TextView(this);
        label.setText(month.month());
        label.setTextSize(18);
        label.setTypeface(null, Typeface.BOLD);
        label.setTextColor(INK);
        head.addView(label);
        if (current) chip(head, "이번 달", 0xFFD92D20, Color.WHITE);
        var cells = row(box);
        cells.setPadding(0, ui.dp(8), 0, 0);
        monthCell(cells, "합계", month.total(), INK);
        monthCell(cells, "수금액", month.paid(), SUCCESS);
        monthCell(cells, "미수금", month.open(), month.open() > 0 ? 0xFFB42318 : MUTED);
    }

    private void monthCell(LinearLayout parent, String name, int amount, int color) {
        var cell = column();
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(8));
        cell.setBackground(ui.shape(SURFACE, 10, false));
        var label = new TextView(this);
        label.setText(name);
        label.setTextSize(13);
        label.setTextColor(MUTED);
        label.setGravity(Gravity.CENTER);
        cell.addView(label);
        var value = new TextView(this);
        value.setText(CodLedger.won(amount));
        value.setTextSize(16);
        value.setTypeface(null, Typeface.BOLD);
        value.setTextColor(color);
        value.setGravity(Gravity.CENTER);
        value.setSingleLine();
        value.setAutoSizeTextTypeUniformWithConfiguration(11, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        cell.addView(value, new LinearLayout.LayoutParams(-1, -2));
        var params = new LinearLayout.LayoutParams(0, -2, 1);
        if (parent.getChildCount() > 0) params.leftMargin = ui.dp(6);
        parent.addView(cell, params);
    }

    private void groupCard(LinearLayout parent, CodLedger.Group group, LocalDate today, int days) {
        boolean late = CodLedger.overdue(group, today, days);
        var outer = new LinearLayout(this);
        var accent = new View(this);
        accent.setBackground(ui.shape(group.paid() ? SUCCESS : late ? WARNING : RECORD, 3, false));
        outer.addView(accent, new LinearLayout.LayoutParams(ui.dp(4), -1));
        var box = column();
        box.setPadding(ui.dp(14), ui.dp(10), ui.dp(8), ui.dp(12));
        outer.addView(box, new LinearLayout.LayoutParams(0, -2, 1));
        var shape = ui.shape(SURFACE, 12, false);
        shape.setStroke(ui.dp(1), OUTLINE);
        outer.setBackground(shape);
        outer.setClipToOutline(true);
        var slot = new LinearLayout.LayoutParams(-1, -2);
        slot.bottomMargin = ui.dp(10);
        parent.addView(outer, slot);

        var first = group.first();
        var head = row(box);
        var name = new TextView(this);
        name.setText(first.name().isEmpty() ? "이름 없음" : first.name());
        name.setTextSize(18);
        name.setTypeface(null, Typeface.BOLD);
        name.setTextColor(INK);
        name.setSingleLine();
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(name, new LinearLayout.LayoutParams(-2, -2, 0));
        chip(head, group.entries().size() + "건", TONAL, INK);
        if (group.paid()) chip(head, "완료", SUCCESS_TINT, SUCCESS);
        else if (late) chip(head, CodLedger.age(group, today) + "일 지남", WARNING_TINT, WARNING);
        else chip(head, "미수금", SELECTED, RECORD);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        var amount = new TextView(this);
        amount.setText(CodLedger.won(group.total()));
        amount.setTextSize(18);
        amount.setTypeface(null, Typeface.BOLD);
        amount.setTextColor(group.paid() ? SUCCESS : late ? WARNING : INK);
        head.addView(amount);
        var delete = new ImageView(this);
        delete.setImageDrawable(ui.icon(R.drawable.ui_trash, MUTED));
        delete.setPadding(ui.dp(13), ui.dp(13), ui.dp(13), ui.dp(13));
        delete.setContentDescription(first.name() + " 착불 삭제");
        delete.setOnClickListener(v -> delete(group));
        head.addView(delete, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));

        if (!first.phone1().isEmpty() || !first.phone2().isEmpty()) {
            String phones = first.phone1() + (!first.phone1().isEmpty() && !first.phone2().isEmpty() ? " · " : "") + first.phone2();
            detail(box, R.drawable.ui_contact, phones);
        }
        if (!first.address().isEmpty()) detail(box, R.drawable.ui_pin, first.address());
        var waybills = new ArrayList<String>();
        for (var e : group.entries()) waybills.add(e.waybill());
        detail(box, R.drawable.ui_scan, String.join(", ", waybills));
        var dates = new TextView(this);
        String registered = "등록 " + group.oldest();
        dates.setText(group.paid() ? registered + "   수금 " + first.collected() : registered);
        dates.setTextSize(13);
        dates.setTextColor(MUTED);
        dates.setPadding(0, ui.dp(4), 0, ui.dp(6));
        box.addView(dates);

        var actions = row(box);
        action(actions, "수정", TONAL, INK, () -> edit(group));
        if (group.paid()) {
            action(actions, "수금 취소", TONAL, INK, () -> reopen(group));
        } else {
            action(actions, "문자", TONAL, INK, () -> remind(group));
            action(actions, "수금", RECORD, Color.WHITE, () -> collect(group));
        }
    }

    private void detail(LinearLayout parent, int icon, String value) {
        var line = new TextView(this);
        line.setText(value);
        line.setTextSize(15);
        line.setTextColor(INK);
        line.setPadding(0, ui.dp(3), ui.dp(6), ui.dp(3));
        line.setCompoundDrawablePadding(ui.dp(8));
        line.setCompoundDrawablesRelative(ui.smallIcon(icon, MUTED, 16), null, null, null);
        parent.addView(line, new LinearLayout.LayoutParams(-1, -2));
    }

    private void chip(LinearLayout parent, String label, int fill, int ink) {
        var view = new TextView(this);
        view.setText(label);
        view.setTextSize(12);
        view.setTypeface(null, Typeface.BOLD);
        view.setTextColor(ink);
        view.setGravity(Gravity.CENTER);
        view.setPadding(ui.dp(8), ui.dp(3), ui.dp(8), ui.dp(3));
        view.setBackground(ui.shape(fill, 10, false));
        var params = new LinearLayout.LayoutParams(-2, -2);
        params.leftMargin = ui.dp(6);
        parent.addView(view, params);
    }

    private void action(LinearLayout parent, String label, int fill, int ink, Runnable run) {
        var button = new Button(this);
        ui.action(button, ink, fill, false);
        button.setText(label);
        button.setTextSize(15);
        button.setOnClickListener(v -> run.run());
        var params = new LinearLayout.LayoutParams(0, ui.dp(48), 1);
        if (parent.getChildCount() > 0) params.leftMargin = ui.dp(6);
        parent.addView(button, params);
    }

    private List<CodLedger.Entry> replace(CodLedger.Group group, java.util.function.UnaryOperator<CodLedger.Entry> change) {
        var out = new ArrayList<CodLedger.Entry>();
        for (var e : store.entries()) out.add(group.entries().contains(e) ? change.apply(e) : e);
        return out;
    }

    private void collect(CodLedger.Group group) {
        var first = group.first();
        new AlertDialog.Builder(this).setTitle(first.name() + " " + group.entries().size() + "건 "
                        + CodLedger.won(group.total()) + " 수금할까요?")
                .setMessage("수금완료로 옮겨요. 고객 정보는 그대로 남아서 나중에 문의가 와도 찾아볼 수 있어요.")
                .setNegativeButton("취소", null)
                .setPositiveButton("수금", (d, w) -> {
                    LocalDate today = CodStore.today();
                    store.save(replace(group, e -> e.collect(today)));
                }).show();
    }

    /** Corrects a card: customer details for all its parcels, and each parcel's fare. */
    private void edit(CodLedger.Group group) {
        var first = group.first();
        var form = column();
        form.setPadding(ui.dp(20), ui.dp(4), ui.dp(20), 0);
        var name = labeled(form, "고객명", first.name(), InputType.TYPE_CLASS_TEXT);
        var phone1 = labeled(form, "전화번호1", first.phone1(), InputType.TYPE_CLASS_PHONE);
        var phone2 = labeled(form, "전화번호2", first.phone2(), InputType.TYPE_CLASS_PHONE);
        var address = labeled(form, "주소", first.address(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        address.setSingleLine(false);
        address.setMaxLines(3);
        var product = labeled(form, "상품명", first.product(), InputType.TYPE_CLASS_TEXT);
        var fares = new ArrayList<EditText>();
        for (var e : group.entries())
            fares.add(labeled(form, "운임 · " + e.waybill(), String.valueOf(e.fare()), InputType.TYPE_CLASS_NUMBER));
        var scroll = new ScrollView(this);
        scroll.addView(form);
        new AlertDialog.Builder(this).setTitle("착불 정보 수정")
                .setView(scroll)
                .setNegativeButton("취소", null)
                .setPositiveButton("저장", (d, w) -> {
                    var out = new ArrayList<CodLedger.Entry>();
                    for (var e : store.entries()) {
                        int index = group.entries().indexOf(e);
                        if (index < 0) { out.add(e); continue; }
                        out.add(e.edit(name.getText().toString(), phone1.getText().toString(),
                                phone2.getText().toString(), address.getText().toString(),
                                index == 0 || e.product().equals(first.product()) ? product.getText().toString() : e.product(),
                                CodLedger.money(fares.get(index).getText().toString())));
                    }
                    store.save(out);
                }).show();
    }

    private EditText labeled(LinearLayout parent, String label, String value, int type) {
        var title = new TextView(this);
        title.setText(label);
        title.setTextSize(13);
        title.setTextColor(MUTED);
        title.setPadding(0, ui.dp(10), 0, ui.dp(2));
        parent.addView(title);
        var field = new EditText(this);
        field.setSingleLine();
        field.setInputType(type);
        field.setText(value);
        field.setTextSize(16);
        field.setTextColor(INK);
        field.setMinHeight(ui.dp(48));
        parent.addView(field, new LinearLayout.LayoutParams(-1, -2));
        return field;
    }

    private void reopen(CodLedger.Group group) {
        new AlertDialog.Builder(this).setTitle("미수금으로 되돌릴까요?")
                .setMessage("미수금 목록으로 다시 옮겨요.")
                .setNegativeButton("취소", null)
                .setPositiveButton("되돌리기", (d, w) -> store.save(replace(group, CodLedger.Entry::reopen))).show();
    }

    private void delete(CodLedger.Group group) {
        new AlertDialog.Builder(this).setTitle(group.first().name() + " 착불 " + group.entries().size() + "건을 삭제할까요?")
                .setMessage("삭제하면 되돌릴 수 없어요.")
                .setNegativeButton("취소", null)
                .setPositiveButton("삭제", (d, w) -> {
                    var out = new ArrayList<CodLedger.Entry>();
                    for (var e : store.entries()) if (!group.entries().contains(e)) out.add(e);
                    store.save(out);
                }).show();
    }

    private void remind(CodLedger.Group group) {
        String phone = group.first().phone();
        if (store.account().isEmpty()) {
            Toast.makeText(this, "설정 탭에서 입금 계좌를 먼저 적어 주세요.", Toast.LENGTH_LONG).show();
            tab = SETTINGS;
            render(false);
            return;
        }
        String message = CodLedger.reminder(group, store.bank(), store.account(), store.holder());
        var builder = new AlertDialog.Builder(this).setTitle("입금 안내 문자")
                .setMessage(message)
                .setNegativeButton("취소", null)
                .setNeutralButton("복사", (d, w) -> {
                    var clip = ClipData.newPlainText("입금 안내 문자", message);
                    getSystemService(ClipboardManager.class).setPrimaryClip(clip);
                    Toast.makeText(this, "문자 내용을 복사했어요.", Toast.LENGTH_SHORT).show();
                });
        if (!phone.isEmpty()) builder.setPositiveButton("문자 앱 열기", (d, w) -> {
            // The driver reviews and sends it in their own messaging app.
            var intent = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + phone.replaceAll("[^\\d+]", "")));
            intent.putExtra("sms_body", message);
            try { startActivity(intent); }
            catch (ActivityNotFoundException none) {
                Toast.makeText(this, "문자 앱을 열 수 없어요. 복사해서 보내 주세요.", Toast.LENGTH_LONG).show();
            }
        });
        builder.show();
    }

    // ---- 설정 ----

    private void settings(LinearLayout page) {
        var register = card(page);
        bold(register, "착불등록 버튼", 17);
        var toggle = new Switch(this);
        toggle.setText("화물추적 화면에 착불등록 버튼 표시");
        ui.toggle(toggle);
        toggle.setTextColor(INK);
        toggle.setChecked(store.buttonEnabled());
        toggle.setOnCheckedChangeListener((b, checked) -> store.setButtonEnabled(checked));
        register.addView(toggle, new LinearLayout.LayoutParams(-1, ui.dp(56)));
        text(register, "스마일마스터 화물추적에서 송장을 조회하고 오른쪽 위의 착불등록을 누르면, 운임구분이 착불인 건만 "
                + "착불 관리에 등록돼요. 고객 정보는 이 폰에만 저장돼요.", 12, MUTED);

        var late = card(page);
        bold(late, "오래된 미입금", 17);
        var line = row(late);
        var label = new TextView(this);
        label.setTextSize(16);
        label.setTextColor(INK);
        line.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        Runnable show = () -> label.setText("등록하고 " + store.overdueDays() + "일이 지나면 표시");
        show.run();
        step(line, "−", "하루 줄이기", () -> { store.setOverdueDays(store.overdueDays() - 1); show.run(); });
        step(line, "+", "하루 늘리기", () -> { store.setOverdueDays(store.overdueDays() + 1); show.run(); });
        text(late, "지난 미수금은 주황색으로 표시되고, 미수금 목록 맨 위에 와요.", 12, MUTED);
        var alarm = new Switch(this);
        ui.toggle(alarm);
        alarm.setTextColor(INK);
        Runnable alarmLabel = () -> alarm.setText("매일 " + hourLabel(store.alarmHour()) + "에 착불 미입금 알림");
        alarmLabel.run();
        alarm.setChecked(store.alarmEnabled());
        alarm.setOnCheckedChangeListener((b, checked) -> {
            store.setAlarmEnabled(checked);
            if (checked && Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 21);
            CodReminder.schedule(this);
        });
        var alarmSize = new LinearLayout.LayoutParams(-1, ui.dp(56));
        alarmSize.topMargin = ui.dp(6);
        late.addView(alarm, alarmSize);
        var hours = row(late);
        var hourText = new TextView(this);
        hourText.setTextSize(16);
        hourText.setTextColor(INK);
        hours.addView(hourText, new LinearLayout.LayoutParams(0, -2, 1));
        Runnable showHour = () -> { hourText.setText("알림 시간 " + hourLabel(store.alarmHour())); alarmLabel.run(); };
        showHour.run();
        step(hours, "−", "한 시간 앞당기기", () -> { store.setAlarmHour(store.alarmHour() - 1); showHour.run(); CodReminder.schedule(this); });
        step(hours, "+", "한 시간 늦추기", () -> { store.setAlarmHour(store.alarmHour() + 1); showHour.run(); CodReminder.schedule(this); });
        text(late, "알림 시간에 " + "위 날수가 지난 미입금이 있을 때만 건수와 합계를 알려 줘요. 고객 이름은 알림에 나오지 않아요. "
                + "휴대폰 절전 상태에 따라 몇 분 늦게 올 수 있어요.", 12, MUTED);

        var payee = card(page);
        bold(payee, "입금 계좌", 17);
        var bank = input(payee, "은행 (예: 국민은행)", store.bank(), InputType.TYPE_CLASS_TEXT);
        var account = input(payee, "계좌번호", store.account(), InputType.TYPE_CLASS_PHONE);
        var holder = input(payee, "예금주 (선택)", store.holder(), InputType.TYPE_CLASS_TEXT);
        var preview = text(payee, "", 13, MUTED);
        preview.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
        preview.setBackground(ui.shape(TONAL, 10, false));
        Runnable update = () -> {
            var sample = new CodLedger.Entry("1234-5678-9012", "홍길동", "010-0000-0000", "", "", "상품명", 4000,
                    CodStore.today().toString(), "");
            preview.setText("미리보기\n" + CodLedger.reminder(new CodLedger.Group("sample", List.of(sample)),
                    bank.getText().toString(), account.getText().toString(), holder.getText().toString()));
        };
        update.run();
        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                update.run();
                store.setPayee(bank.getText().toString(), account.getText().toString(), holder.getText().toString());
            }
        };
        bank.addTextChangedListener(watcher);
        account.addTextChangedListener(watcher);
        holder.addTextChangedListener(watcher);
        text(payee, "적는 대로 저장돼요. 문자는 착불 카드의 문자 버튼을 누르면 문자 앱에 채워지고, 보내기는 직접 눌러요.", 12, MUTED);

        var keep = card(page);
        bold(keep, "기록 보관", 17);
        text(keep, "착불 기록은 이 폰에만 저장돼요. 수금완료 기록은 수금일로부터 " + CodStore.KEEP_PAID_DAYS
                + "일이 지나면 자동으로 삭제돼요. 미수금은 수금할 때까지 지워지지 않아요.", 13, MUTED);
    }

    private static String hourLabel(int hour) {
        return (hour < 12 ? "오전 " : "오후 ") + (hour % 12 == 0 ? 12 : hour % 12) + "시";
    }

    private EditText input(LinearLayout parent, String hint, String value, int type) {
        var field = new EditText(this);
        field.setSingleLine();
        field.setInputType(type);
        field.setHint(hint);
        field.setText(value);
        field.setTextSize(16);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        var shape = ui.shape(SURFACE, 10, false);
        shape.setStroke(ui.dp(1), OUTLINE);
        field.setBackground(shape);
        var size = new LinearLayout.LayoutParams(-1, ui.dp(52));
        size.topMargin = ui.dp(6);
        parent.addView(field, size);
        return field;
    }

    private void step(LinearLayout parent, String label, String description, Runnable run) {
        var button = new Button(this);
        ui.action(button, INK, TONAL, false);
        button.setText(label);
        button.setTextSize(20);
        button.setContentDescription(description);
        button.setOnClickListener(v -> run.run());
        var params = new LinearLayout.LayoutParams(ui.dp(52), ui.dp(48));
        params.leftMargin = ui.dp(6);
        parent.addView(button, params);
    }

    // ---- shared views (same light layout as 배송 현황) ----

    private LinearLayout card(LinearLayout parent) {
        var view = column();
        var shape = ui.shape(SURFACE, 12, false);
        shape.setStroke(ui.dp(1), OUTLINE);
        view.setBackground(shape);
        view.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        var slot = new LinearLayout.LayoutParams(-1, -2);
        slot.bottomMargin = ui.dp(10);
        parent.addView(view, slot);
        return view;
    }

    private TextView text(LinearLayout parent, String value, int size, int color) {
        var text = new TextView(this);
        text.setText(value);
        text.setTextColor(color);
        text.setTextSize(size);
        text.setPadding(0, ui.dp(4), 0, ui.dp(4));
        parent.addView(text, new LinearLayout.LayoutParams(-1, -2));
        return text;
    }

    private void bold(LinearLayout parent, String value, int size) {
        text(parent, value, size, INK).setTypeface(null, Typeface.BOLD);
    }

    private Button headerText(LinearLayout parent, String label) {
        var view = new Button(this);
        ui.action(view, RECORD, Color.TRANSPARENT, false);
        view.setText(label);
        view.setTextSize(15);
        view.setCompoundDrawablePadding(ui.dp(6));
        view.setCompoundDrawablesRelative(ui.smallIcon(R.drawable.ui_back, RECORD, 18), null, null, null);
        parent.addView(view, new LinearLayout.LayoutParams(-2, -2));
        return view;
    }

    private void tab(LinearLayout parent, String name, boolean active, Runnable action) {
        var tab = new Button(this);
        ui.action(tab, active ? RECORD : MUTED, active ? SELECTED : TONAL, false);
        if (active) tab.setTypeface(null, Typeface.BOLD);
        tab.setSelected(active);
        tab.setText(name);
        tab.setTextSize(14);
        tab.setOnClickListener(v -> action.run());
        var params = new LinearLayout.LayoutParams(0, -1, 1);
        params.setMargins(ui.dp(3), ui.dp(8), ui.dp(3), ui.dp(8));
        parent.addView(tab, params);
    }

    private LinearLayout row(LinearLayout parent) {
        var view = new LinearLayout(this);
        view.setBaselineAligned(false);
        view.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return view;
    }

    private LinearLayout column() {
        var layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }
}
